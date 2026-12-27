package cz.marek.newsforge

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/** Synchronizace stavu přes OneDrive nebo pCloud, stejná pravidla jako sync.py. */
object Sync {
    const val OFF = "off"
    var error by mutableStateOf(""); private set
    var running by mutableStateOf(false); private set
    /** Přihlašuje se tahle služba; null = nic. */
    var login by mutableStateOf<String?>(null); private set
    /** Roste po přihlášení a sladění, aby se obrazovka Cloud překreslila. */
    var rev by mutableStateOf(0); private set
    @Volatile private var cancel = false
    private val lock = Mutex()
    private var timer: Job? = null
    private val dir: File get() = App.file("ostatni").apply { mkdirs() }

    fun target(): Cloud? {
        val c = App.prefs.str("cloud")
        if (c == OFF) return null
        return Clouds.ALL.firstOrNull { it.id == c && it.logged() } ?: Clouds.ALL.firstOrNull { it.logged() }
    }

    fun choose(id: String) { App.prefs.put("cloud", id); rev++; App.scope.launch { run() } }

    /** Po změně chvíli počkat, ať se neposílá každé klepnutí zvlášť. */
    fun soon(wait: Long = 12_000) {
        timer?.cancel()
        timer = App.scope.launch { delay(wait); runCatching { run() } }
    }

    fun due(ms: Long) = System.currentTimeMillis() - App.prefs.str("synced", "0").toLong() > ms

    /** Stáhne změny ostatních a nahraje vlastní. Vrací text chyby, prázdný = v pořádku. */
    suspend fun run(): String {
        if (!lock.tryLock()) return ""
        running = true
        return try {
            withContext(Dispatchers.IO) { target()?.let { once(it) } }
            error = ""
            ""
        } catch (e: Exception) {
            Log.i("NewsForge", "synchronizace: $e")
            error = if (e is CloudError) e.message.orEmpty() else if (e is IOException) "Nejde se připojit k internetu nebo ke cloudu." else e.message ?: "Synchronizace se nepovedla."
            error
        } finally { running = false; rev++; lock.unlock() }
    }

    private fun once(c: Cloud) {
        val f = File(dir, "verze.json")
        var idx = Json.read(f) as? Map<*, *>
        val me = c.id + ":" + c.user
        if (idx?.get("cloud") != me) { dir.listFiles()?.forEach { it.delete() }; idx = null }      // jiný cloud: cizí soubory ze starého se zahodí
        val own = "stav-${Store.device}.json"
        val there = c.list()
        val seen = (idx?.get("v") as? Map<*, *>).orEmpty().entries.associate { "${it.key}" to "${it.value}" }.filterKeys { it in there }.toMutableMap()
        dir.listFiles()?.forEach { if (Rules.NAME.matches(it.name) && it.name !in there) it.delete() }
        for ((n, tag) in there) {
            if (n == own || !Rules.NAME.matches(n) || tag.isNotEmpty() && seen[n] == tag) continue
            val d = try { Json.parse(c.read(n).decodeToString()) } catch (e: IOException) { throw e } catch (_: Exception) { continue }        // poškozený soubor ostatní nezdrží
            Json.write(File(dir, n), d)
            seen[n] = tag
        }
        Store.take(others().map { Rules.parse(it) })
        // vlastní soubor obsahuje i převzaté změny: když jiné zařízení skončí, nic se neztratí
        val text = Json.wrap(Store.snapshot()).toString().toByteArray()
        val mark = Core.sha1(text)
        if (own !in there || idx?.get("sent") != mark) c.write(own, text)
        Json.write(f, mapOf("cloud" to me, "v" to seen, "sent" to mark))
        App.prefs.put("synced", "${System.currentTimeMillis()}")
    }

    private fun others(): List<Map<*, *>> = dir.listFiles().orEmpty().filter { Rules.NAME.matches(it.name) }.sortedBy { it.name }.mapNotNull { Json.read(it) as? Map<*, *> }
    /** Ostatní zařízení: jméno, je to mobil, čas poslední změny. */
    fun devices(): List<Triple<String, Boolean, Long>> = others().map { Triple("${it["device"] ?: "?"}", it["type"] == "android", it["ts"] as? Long ?: 0) }.sortedByDescending { it.third }

    // ------------------------------------------------------------ přihlášení
    fun signIn(c: Cloud, done: (String) -> Unit) {
        if (login != null) return
        login = c.id
        cancel = false
        LoginService.start()
        App.scope.launch(Dispatchers.IO) {
            val msg = try {
                c.login({ u -> App.ui { runCatching { App.ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { cancel = true } } }, { cancel })
                "${c.title} je připojený."
            } catch (e: CloudError) { e.message.orEmpty() } catch (e: Exception) { "Přihlášení se nepovedlo: ${Net.reason(e)}" }
            login = null
            rev++
            LoginService.stop()
            App.ui { done(msg) }
            if (c.logged()) run()
        }
    }

    fun stopLogin() { cancel = true }
    fun signOut(c: Cloud) { c.logout(); rev++ }
}
