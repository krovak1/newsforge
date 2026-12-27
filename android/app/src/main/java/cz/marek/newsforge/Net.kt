package cz.marek.newsforge

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request

class NotModified : IOException()
class HttpError(val code: Int) : IOException("server odpověděl chybou $code")
class Reply(val bytes: ByteArray, val type: String, val etag: String, val modified: String)

object Net {
    val UA = "NewsForge/${BuildConfig.VERSION_NAME} (Android; https://github.com/krovak1/newsforge)"
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()
    }
    /** Předpověď Yr žádá, aby se odpověď držela po dobu, kterou uvádí. */
    private val cached: OkHttpClient by lazy { http.newBuilder().cache(Cache(App.ctx.cacheDir.resolve("pocasi"), 8_000_000)).build() }

    fun fetch(url: String, etag: String = "", modified: String = "", accept: String = "", limit: Long = 25_000_000, cache: Boolean = false, agent: String = UA): Reply {
        val r = Request.Builder().url(url).header("User-Agent", agent)
        if (etag.isNotEmpty()) r.header("If-None-Match", etag)
        if (modified.isNotEmpty()) r.header("If-Modified-Since", modified)
        if (accept.isNotEmpty()) r.header("Accept", accept)
        (if (cache) cached else http).newCall(r.build()).execute().use { x ->
            if (x.code == 304) throw NotModified()
            if (!x.isSuccessful) throw HttpError(x.code)
            val b = x.body!!
            val s = b.source()
            if (s.request(limit + 1)) throw IOException("odpověď je příliš velká")
            return Reply(s.buffer.readByteArray(), x.header("Content-Type").orEmpty(), x.header("ETag").orEmpty(), x.header("Last-Modified").orEmpty())
        }
    }

    fun json(url: String, cache: Boolean = false): Any? = Json.parse(fetch(url, cache = cache).bytes.decodeToString())

    fun reason(e: Throwable): String = when (e) {
        is HttpError -> when (e.code) { 403, 401 -> "web přístup odmítl"; 404, 410 -> "kanál už neexistuje"; 429 -> "web chce chvíli počkat"; in 500..599 -> "web má teď potíže"; else -> e.message!! }
        is UnknownHostException -> "není připojení, nebo web neexistuje"
        is SocketTimeoutException -> "web neodpověděl včas"
        is javax.net.ssl.SSLException -> "web má neplatné zabezpečení"
        is IllegalArgumentException, is IllegalStateException -> e.message ?: "neplatná odpověď"
        else -> e.message?.take(120) ?: "nepodařilo se připojit"
    }
}
