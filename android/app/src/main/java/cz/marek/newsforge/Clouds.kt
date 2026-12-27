package cz.marek.newsforge

import android.net.Uri
import android.util.Base64
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class CloudError(msg: String, val code: Int = 0) : IOException(msg)

/**
 * OneDrive (Microsoft Graph) a pCloud: přihlášení v prohlížeči a soubory ve složce Databáze/newsforge.
 * Obě registrace patří Marku Chromému a jsou veřejné, bez tajného klíče; stejné má verze pro počítač i AudioForge. Volat mimo hlavní vlákno.
 */
object Clouds {
    const val DIR = "Databáze/newsforge"
    const val GONE = 404
    const val AUTH = 401
    val ALL: List<Cloud> = listOf(PCloud, OneDrive)
    /** Jen ladicí sestavení: zkouška v emulátoru proti náhradnímu serveru. */
    val test: String get() = if (BuildConfig.DEBUG) App.prefs.str("test") else ""

    private const val B64 = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
    fun random(n: Int): String = Base64.encodeToString(ByteArray(n).also { SecureRandom().nextBytes(it) }, B64)
    fun sha256(s: String): String = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(s.toByteArray()), B64)

    /** Počká na odpověď z prohlížeče na adrese localhost v tomto telefonu. port 0 = libovolný volný. */
    fun listen(port: Int, title: String, cancelled: () -> Boolean, start: (String) -> Unit): Uri {
        val srv = try { ServerSocket(port, 5, InetAddress.getByName("127.0.0.1")) } catch (_: IOException) { throw CloudError("Přihlášení teď nejde spustit, port $port používá jiná aplikace.") }
        srv.use {
            srv.soTimeout = 500
            val back = "http://localhost:${srv.localPort}"
            start(back)
            val end = System.currentTimeMillis() + 900_000
            var late = false                       // po probuzení uspané aplikace ještě vyřídit čekající spojení
            while (!cancelled()) {
                if (System.currentTimeMillis() > end) { if (late) break else late = true }
                val s = try { srv.accept() } catch (_: SocketTimeoutException) { continue }
                s.use {
                    it.soTimeout = 5000
                    val line = runCatching { it.getInputStream().bufferedReader().readLine() }.getOrNull().orEmpty()
                    val u = Uri.parse(back + line.split(' ').getOrElse(1) { "/ne" })
                    val ok = u.getQueryParameter("code") != null || u.getQueryParameter("access_token") != null
                    val done = ok || u.getQueryParameter("error") != null
                    val hash = !done && u.path == "/"      // pCloud vrací přihlášení za znakem #, který prohlížeč serveru neposílá; stránka ho předá sama
                    val text = if (ok) "Hotovo, $title je připojený." else if (hash) "Dokončuji přihlášení…" else "Přihlášení se nepovedlo."
                    val html = "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'><title>NewsForge</title>" +
                        "<body style='font:18px sans-serif;background:#0d1014;color:#e8ebf0;display:grid;place-items:center;height:90vh;text-align:center'>" +
                        "<div><h2>$text</h2><p><a style='color:#2dd4bf' href='newsforge://zpet'>Zpět do NewsForge</a></div>" +
                        if (hash) "<script>if(location.hash.length>1)location.replace('/cb?'+location.hash.substring(1))</script>" else ""
                    val body = (if (done || hash) html else "").toByteArray()
                    runCatching {
                        it.getOutputStream().apply {
                            write(("HTTP/1.1 ${if (done || hash) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\n" +
                                "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n").toByteArray())
                            write(body); flush()
                        }
                    }
                    if (done) return u
                }
            }
        }
        throw CloudError(if (cancelled()) "" else "Přihlášení vypršelo, zkuste to znovu.")
    }

    fun check(q: Uri, state: String) {
        if (q.getQueryParameter("state") != state) throw CloudError("Neplatná odpověď přihlášení.")
        if (q.getQueryParameter("error") != null) throw CloudError(q.getQueryParameter("error_description") ?: "Přístup nebyl povolen.")
    }

    /** Po návratu z prohlížeče může být aplikace ještě bez sítě → zkoušet, dokud se nepřipojí. */
    fun <T> online(cancelled: () -> Boolean, fn: () -> T): T {
        val end = System.currentTimeMillis() + 180_000
        while (true) {
            try { return fn() } catch (e: CloudError) { throw e } catch (e: IOException) {
                if (cancelled() || System.currentTimeMillis() > end) throw CloudError("Nejde se připojit k internetu.")
                Thread.sleep(1500)
            }
        }
    }

    fun call(r: Request): ByteArray = Net.http.newCall(r).execute().use { x ->
        if (!x.isSuccessful) {
            val m = runCatching { JSONObject(x.body!!.string()).let { o -> o.optString("error_description").ifEmpty { o.optJSONObject("error")?.optString("message") ?: o.optString("error") } } }.getOrNull().orEmpty()
            throw CloudError(m.lineSequence().first().ifEmpty { "Cloud odpověděl chybou ${x.code}." }, x.code)
        }
        x.body!!.bytes()
    }
}

abstract class Cloud(val id: String, val title: String) {
    protected var acc: JSONObject
        get() = runCatching { JSONObject(App.prefs.secret("ucet_$id")) }.getOrDefault(JSONObject())
        set(v) { App.prefs.secret("ucet_$id", v.toString()) }
    val user: String get() = acc.optString("user")
    fun logged() = acc.length() > 0
    open fun logout() = App.prefs.secret("ucet_$id", null)
    fun inject(json: String) { if (BuildConfig.DEBUG) acc = JSONObject(json) }
    abstract fun login(open: (String) -> Unit, cancelled: () -> Boolean)
    /** Soubory ve složce: jméno → označení verze; složka, která ještě není, je prázdná. */
    abstract fun list(): Map<String, String>
    abstract fun read(name: String): ByteArray
    abstract fun write(name: String, data: ByteArray)
}

object PCloud : Cloud("pc", "pCloud") {
    private const val CLIENT = "FP1Y84oXQ18"
    private const val PORT = 53682          // návratová adresa je u registrace napevno
    private val HOSTS = listOf("api.pcloud.com", "eapi.pcloud.com")
    private fun base(a: JSONObject) = Clouds.test.ifEmpty { "https://" + a.optString("host").takeIf { it in HOSTS }.orEmpty().ifEmpty { HOSTS[0] } }

    override fun login(open: (String) -> Unit, cancelled: () -> Boolean) {
        val state = Clouds.random(16)
        val q = Clouds.listen(PORT, title, cancelled) { back ->
            open(Uri.parse("https://my.pcloud.com/oauth2/authorize").buildUpon().appendQueryParameter("client_id", CLIENT).appendQueryParameter("response_type", "token")
                .appendQueryParameter("redirect_uri", "$back/").appendQueryParameter("state", state).build().toString())
        }
        Clouds.check(q, state)
        val token = q.getQueryParameter("access_token") ?: throw CloudError("pCloud nevrátil přihlášení.")
        // účet je buď v Evropě, nebo v USA; token se nesmí poslat nikam jinam
        val host = q.getQueryParameter("hostname")?.takeIf { it in HOSTS } ?: HOSTS[if (q.getQueryParameter("locationid") == "2") 1 else 0]
        val a = JSONObject().put("token", token).put("host", host)
        acc = a.put("user", Clouds.online(cancelled) { api("userinfo", a) }.optString("email"))
    }

    private fun check(o: JSONObject): JSONObject? = when (val r = o.optInt("result", -1)) {
        0 -> o
        1000, 2000, 2094, 2095 -> throw CloudError("Přihlášení k pCloudu vypršelo, připojte ho znovu.", Clouds.AUTH)
        2002, 2005, 2009, 2010, 2055 -> throw CloudError("Soubor v cloudu není.", Clouds.GONE)
        2008 -> throw CloudError("V pCloudu není místo.")
        4000, 5000, 5001 -> null
        else -> throw CloudError(o.optString("error").ifEmpty { "pCloud: chyba $r" }, r)
    }

    private fun api(method: String, a: JSONObject = acc, vararg q: Pair<String, String>): JSONObject {
        if (a.length() == 0) throw CloudError("pCloud není připojený.", Clouds.AUTH)
        for (n in 0..3) {
            val b = FormBody.Builder().add("access_token", a.getString("token"))
            q.forEach { (k, v) -> b.add(k, v) }
            check(JSONObject(Clouds.call(Request.Builder().url("${base(a)}/$method").post(b.build()).build()).decodeToString()))?.let { return it }
            if (n < 3) Thread.sleep(1000L shl n)
        }
        throw CloudError("pCloud neodpovídá.")
    }

    override fun list(): Map<String, String> = try {
        val v = api("listfolder", acc, "path" to "/" + Clouds.DIR).getJSONObject("metadata").optJSONArray("contents")
        (0 until (v?.length() ?: 0)).map { v!!.getJSONObject(it) }.filter { !it.optBoolean("isfolder") }.associate { it.getString("name") to it.optString("hash").ifEmpty { it.optString("modified") } }
    } catch (e: CloudError) { if (e.code != Clouds.GONE) throw e; emptyMap() }

    override fun read(name: String): ByteArray {
        val o = api("getfilelink", acc, "path" to "/${Clouds.DIR}/$name")
        return Clouds.call(Request.Builder().url((if (Clouds.test.isEmpty()) "https://" else "http://") + o.getJSONArray("hosts").getString(0) + o.getString("path")).build())
    }

    override fun write(name: String, data: ByteArray) {
        val a = acc
        var cur = ""
        var id = 0L
        for (part in Clouds.DIR.split('/')) { cur += "/$part"; id = api("createfolderifnotexists", a, "path" to cur).getJSONObject("metadata").getLong("folderid") }
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", name, data.toRequestBody("application/octet-stream".toMediaType())).build()
        // parametry v adrese: pCloud je potřebuje znát dřív, než začne číst obsah
        val u = Uri.parse("${base(a)}/uploadfile").buildUpon().appendQueryParameter("folderid", "$id").appendQueryParameter("filename", name).appendQueryParameter("nopartial", "1")
            .appendQueryParameter("access_token", a.getString("token")).build().toString()
        check(JSONObject(Clouds.call(Request.Builder().url(u).post(form).build()).decodeToString())) ?: throw CloudError("pCloud neodpovídá.")
    }
}

object OneDrive : Cloud("od", "OneDrive") {
    private const val CLIENT = "e42f2a6e-a6ac-4eb8-8a51-2e8083291ecc"
    private const val SCOPE = "Files.ReadWrite offline_access"
    private val JSON = "application/json".toMediaType()
    private val auth get() = Clouds.test.let { if (it.isEmpty()) "https://login.microsoftonline.com/common/oauth2/v2.0" else "$it/auth" }
    private val graph get() = Clouds.test.let { if (it.isEmpty()) "https://graph.microsoft.com/v1.0" else "$it/graph" }
    private var access = "" to 0L

    override fun logout() { access = "" to 0L; super.logout() }

    override fun login(open: (String) -> Unit, cancelled: () -> Boolean) {
        val ver = Clouds.random(48)
        val state = Clouds.random(16)
        var back = ""
        val q = Clouds.listen(0, title, cancelled) {
            back = it
            open(Uri.parse("$auth/authorize").buildUpon().appendQueryParameter("client_id", CLIENT).appendQueryParameter("response_type", "code").appendQueryParameter("redirect_uri", back)
                .appendQueryParameter("response_mode", "query").appendQueryParameter("scope", SCOPE).appendQueryParameter("state", state).appendQueryParameter("code_challenge", Clouds.sha256(ver))
                .appendQueryParameter("code_challenge_method", "S256").appendQueryParameter("prompt", "select_account").build().toString())
        }
        Clouds.check(q, state)
        val t = Clouds.online(cancelled) { token("grant_type" to "authorization_code", "code" to q.getQueryParameter("code").orEmpty(), "redirect_uri" to back, "code_verifier" to ver) }
        acc = JSONObject().put("refresh", t.getString("refresh_token"))
        runCatching { api("$graph/me/drive?\$select=owner").optJSONObject("owner")?.optJSONObject("user") }.getOrNull()?.let { u ->
            acc = acc.put("user", u.optString("email").ifEmpty { u.optString("displayName") })
        }
    }

    private fun token(vararg f: Pair<String, String>): JSONObject {
        val b = FormBody.Builder().add("client_id", CLIENT).add("scope", SCOPE)
        f.forEach { (k, v) -> b.add(k, v) }
        val t = JSONObject(Clouds.call(Request.Builder().url("$auth/token").post(b.build()).build()).decodeToString())
        access = t.getString("access_token") to System.currentTimeMillis() + (t.optLong("expires_in", 3600) - 120) * 1000
        return t
    }

    @Synchronized
    private fun bearer(): String {
        val a = acc
        if (a.length() == 0) throw CloudError("OneDrive není připojený.", Clouds.AUTH)
        if (System.currentTimeMillis() > access.second) {
            val t = try { token("grant_type" to "refresh_token", "refresh_token" to a.getString("refresh")) } catch (e: CloudError) {
                throw if (e.code == 400) CloudError("Přihlášení k OneDrivu vypršelo, připojte ho znovu.", Clouds.AUTH) else e
            }
            t.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { acc = a.put("refresh", it) }
        }
        return access.first
    }

    private fun api(url: String, method: String = "GET", body: RequestBody? = null): JSONObject {
        for (n in 0..3) try {
            val b = Clouds.call(Request.Builder().url(url).header("Authorization", "Bearer " + bearer()).method(method, body).build())
            return if (b.isEmpty()) JSONObject() else JSONObject(b.decodeToString())
        } catch (e: CloudError) {
            if (e.code == 401 && n == 0 && logged()) access = "" to 0L
            else if (e.code in setOf(429, 503, 504) && n < 3) Thread.sleep(1500L shl n)
            else throw e
        }
        throw CloudError("OneDrive neodpovídá.")
    }

    private fun p(path: String) = "$graph/me/drive/root:/" + Uri.encode(path, "/") + ":"

    override fun list(): Map<String, String> {
        val out = HashMap<String, String>()
        var url = p(Clouds.DIR) + "/children?\$top=200&\$select=name,cTag,file"
        try {
            while (url.isNotEmpty()) {
                val d = api(url)
                val v = d.optJSONArray("value")
                for (i in 0 until (v?.length() ?: 0)) v!!.getJSONObject(i).let { if (it.has("file")) out[it.getString("name")] = it.optString("cTag") }
                url = d.optString("@odata.nextLink")
            }
        } catch (e: CloudError) { if (e.code != Clouds.GONE) throw e }
        return out
    }

    override fun read(name: String): ByteArray {
        val u = api(p("${Clouds.DIR}/$name")).optString("@microsoft.graph.downloadUrl").ifEmpty { throw CloudError("Soubor se nepodařilo stáhnout.") }
        return Clouds.call(Request.Builder().url(u).build())
    }

    override fun write(name: String, data: ByteArray) {
        var cur = ""
        for (part in Clouds.DIR.split('/')) {
            val top = if (cur.isEmpty()) "$graph/me/drive/root" else p(cur)
            cur = "$cur/$part".trim('/')
            try { api(p(cur) + "?\$select=id") } catch (e: CloudError) {
                if (e.code != Clouds.GONE) throw e
                val b = JSONObject().put("name", part).put("folder", JSONObject()).put("@microsoft.graph.conflictBehavior", "fail").toString().toRequestBody(JSON)
                try { api("$top/children", "POST", b) } catch (x: CloudError) { if (x.code != 409) throw x }        // 409: mezitím ji založilo jiné zařízení
            }
        }
        api(p("${Clouds.DIR}/$name") + "/content", "PUT", data.toRequestBody(JSON))
    }
}
