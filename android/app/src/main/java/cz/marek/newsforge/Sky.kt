package cz.marek.newsforge

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class City(val name: String, val area: String, val lat: Double, val lon: Double, val kraj: String) {
    fun map(): Map<String, Any?> = mapOf("name" to name, "lat" to lat, "lon" to lon, "kraj" to kraj)

    companion object {
        fun of(x: Any?): City? {
            val m = x as? Map<*, *> ?: return null
            return City(m["name"] as? String ?: "", "", (m["lat"] as? Number)?.toDouble() ?: return null, (m["lon"] as? Number)?.toDouble() ?: return null, m["kraj"] as? String ?: "")
        }
    }
}

/** Snímek radaru; [future] = výpočet na příští hodinu. */
class Frame(val ts: Long, val img: Bitmap, val future: Boolean)

/** Počasí: předpovědi, výstrahy, slovní předpověď a radar. Poslední údaje drží na disku, takže jsou vidět hned a i bez sítě. */
object Sky {
    var now by mutableStateOf<Forecast?>(null); private set
    var all by mutableStateOf<Map<String, Forecast>>(emptyMap()); private set
    var words by mutableStateOf<List<Words>>(emptyList()); private set
    var error by mutableStateOf(""); private set
    var frames by mutableStateOf<List<Frame>>(emptyList()); private set
    var radarError by mutableStateOf(""); private set
    var at by mutableStateOf(0L); private set
    private var warnings by mutableStateOf<List<Alert>>(emptyList())
    /** Vítr, pravděpodobnost srážek, ovzduší, biozátěž a rizika, viz Weather.more. */
    var more by mutableStateOf<Map<*, *>?>(null); private set
    private var stamp = HashMap<String, Long>()
    private var place = ""
    private var want = ""
    private var etag = ""
    private var loaded = false
    private val lock = Mutex()
    private val rlock = Mutex()

    /** Vybrané místo, společné s počítačem. */
    val chosen: City? get() = City.of(Store.raw("opt:city"))
    /** Místo, pro které platí počasí i zprávy z okolí: poloha telefonu, nebo vybrané. */
    val city: City? get() = if (Where.follow) Where.here ?: chosen else chosen
    val source: String get() = Store.get("opt:wsrc", "yr").takeIf { it in Weather.NAME } ?: "yr"
    val alerts: List<Alert> get() = System.currentTimeMillis().let { n -> if (now == null) emptyList() else warnings.filter { it.to == 0L || it.to > n } }
    /** Mlha, ledovka a sníh z předpovědi, které si uživatel nevypnul. */
    val risks: List<Map<*, *>> get() = System.currentTimeMillis().let { n -> (more?.get("risk") as? List<*>).orEmpty().map { it as Map<*, *> }.filter { (it["to"] as Long) > n && Store.get("opt:${it["kind"]}", true) } }
    /** Pro widgety: výstrahy ČHMÚ, a když žádná není, rizika z předpovědi. */
    val notes: List<Alert> get() = alerts.ifEmpty { risks.map { Alert(Weather.RISK.getValue(it["kind"] as String), 2, it["from"] as Long, it["to"] as Long, Weather.riskText(it, System.currentTimeMillis()), "", "") } }
    private fun key(c: City) = "${c.lat},${c.lon}"

    suspend fun load() = lock.withLock { withContext(Dispatchers.IO) { read() } }

    private fun read() {
        if (loaded) return
        loaded = true
        val d = Json.read(App.file("pocasi.json")) as? Map<*, *> ?: return
        place = d["city"] as? String ?: ""
        if (city?.let { key(it) } != place) return
        want = d["want"] as? String ?: ""; at = d["at"] as? Long ?: 0; etag = d["etag"] as? String ?: ""
        now = Forecast.of(d["w"])
        more = d["more"] as? Map<*, *>
        warnings = (d["alerts"] as? List<*>).orEmpty().mapNotNull { Alert.of(it) }
        words = (d["words"] as? List<*>).orEmpty().mapNotNull { Words.of(it) }
        all = (d["all"] as? Map<*, *>).orEmpty().entries.mapNotNull { e -> Forecast.of(e.value)?.let { "${e.key}" to it } }.toMap()
        (d["stamp"] as? Map<*, *>)?.forEach { (k, v) -> (v as? Long)?.let { stamp["$k"] = it } }
    }

    private fun save() = Json.write(App.file("pocasi.json"), mapOf("city" to place, "want" to want, "at" to at, "etag" to etag, "w" to now?.map(), "more" to more, "alerts" to warnings.map { it.map() }, "words" to words.map { it.map() },
        "all" to all.mapValues { it.value.map() }, "stamp" to stamp))

    fun refresh() { App.scope.launch { update() } }

    /** Zjistí polohu, a když se místo změnilo, načte pro něj počasí a zprávy z okolí. */
    suspend fun locate(force: Boolean = false) {
        if (Where.update(force)) { update(); News.filtersChanged(true); Widgets.changed("wr") }
    }

    private fun forecast(k: String, c: City) = Weather.parse(k, Net.json(Weather.url(k, c.lat, c.lon), cache = true), System.currentTimeMillis())

    /** Předpověď jednou za hodinu, výstrahy po půl hodině. */
    suspend fun update(force: Boolean = false): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            read()
            val c = city ?: run { now = null; return@withContext false }
            val t = System.currentTimeMillis()
            var ch = false
            if (place != key(c)) { place = key(c); now = null; more = null; all = emptyMap(); words = emptyList(); warnings = emptyList(); stamp.clear(); etag = ""; at = 0; ch = true }
            if (force || now == null || want != source || t - at > (Store.int("opt:wmin", 60) - 5) * 60_000L) {
                var err: Exception? = null
                // vybraný zdroj, a když nejde, další v pořadí
                val f = (listOf(source) + Weather.NAME.keys.filter { it != source }).firstNotNullOfOrNull { k -> try { forecast(k, c) } catch (e: Exception) { Log.i("NewsForge", "počasí $k: $e"); if (err == null) err = e; null } }
                if (f != null) { now = f; at = t; want = source; error = "" } else error = Net.reason(err!!)
                ch = true
            }
            val every = (Store.int("opt:wmin", 60) - 5) * 60_000L
            if (force || t - (stamp["more"] ?: 0) > every) {
                // jedna z částí může chybět; pak to zkusit dřív
                val got = Weather.moreUrls(c.lat, c.lon).map { u -> try { Net.json(u) } catch (e: Exception) { Log.i("NewsForge", "podrobnosti: $e"); null } }
                if (got.any { it != null }) runCatching { more = Weather.more(got[0], got[1], t) }.onFailure { Log.w("NewsForge", "podrobnosti", it) }
                stamp["more"] = if (got.all { it != null }) t else t - every + 10 * 60_000L
                ch = true
            }
            if (c.kraj.isNotEmpty() && t - (stamp["alerts"] ?: 0) > 28 * 60_000L) try {
                stamp["alerts"] = t
                val b = try {
                    Net.fetch("https://vystrahy-cr.chmi.cz/data2/XOCZ50_OKPR.xml", etag).also { etag = it.etag }.bytes
                } catch (e: NotModified) { throw e } catch (_: Exception) {        // jinak oficiální archiv otevřených dat
                    val base = Weather.OPEN + "alerts/cap/"
                    Net.fetch(base + Weather.newest(Net.fetch(base).bytes.decodeToString(), "alert_cap_50_\\d+\\.xml")).bytes
                }
                warnings = Weather.cap(b.decodeToString(), c.kraj, t)
                ch = true
            } catch (_: NotModified) {} catch (e: Exception) { stamp["alerts"] = t - 25 * 60_000L; Log.i("NewsForge", "výstrahy: $e") }
            if (ch) { save(); Widgets.changed("w") }
            ch
        }
    }

    /** Údaje jen pro kartu Počasí: ostatní předpovědi a slovní předpověď. */
    suspend fun more() {
        update()
        val c = city ?: return
        val t = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            if (all.isEmpty() || t - (stamp["all"] ?: 0) > Core.HOUR) {
                val l = coroutineScope { Weather.NAME.keys.map { k -> async { runCatching { k to forecast(k, c) }.getOrNull() } }.awaitAll().filterNotNull().toMap() }
                if (l.isNotEmpty()) { all = l; stamp["all"] = t }
            }
            if (c.kraj.isNotEmpty() && t - (stamp["words"] ?: 0) > 3 * Core.HOUR) runCatching {
                val base = Weather.OPEN + "forecast/now/"
                val idx = Net.fetch(base).bytes.decodeToString()
                words = (0..4).map { Weather.newest(idx, "web_pCK${it}tx_${c.kraj}_\\d+(?:_[A-Z]+)?\\.json") }.filter { it.isNotEmpty() }
                    .mapNotNull { runCatching { Weather.words(Net.json(base + it)) }.getOrNull() }.filter { it.parts.isNotEmpty() && (it.to == 0L || it.to > t) }
                stamp["words"] = t
            }
            save()
        }
    }

    fun cities(q: String): List<City> {
        val d = Net.json("https://geocoding-api.open-meteo.com/v1/search?count=8&language=cs&format=json&name=" + URLEncoder.encode(q, "UTF-8")) as? Map<*, *>
        return (d?.get("results") as? List<*>).orEmpty().map { it as Map<*, *> }.map { r ->
            fun s(k: String) = r[k] as? String ?: ""
            val la = Math.round((r["latitude"] as Number).toDouble() * 1000) / 1000.0; val lo = Math.round((r["longitude"] as Number).toDouble() * 1000) / 1000.0
            City(s("name"), listOf(s("admin2").ifEmpty { s("admin1") }, s("country")).filter { it.isNotEmpty() }.joinToString(", "), la, lo, if (s("country_code") == "CZ") Weather.region(s("admin1"), la, lo) else "")
        }
    }

    // ------------------------------------------------------------ radar
    private fun decode(b: ByteArray): Bitmap? {
        val src = BitmapFactory.decodeByteArray(b, 0, b.size) ?: return null
        if (src.width < Weather.RW || src.height < Weather.TOP + Weather.RH) return null
        val p = IntArray(Weather.RW * Weather.RH)
        src.getPixels(p, 0, Weather.RW, 0, Weather.TOP, Weather.RW, Weather.RH)
        // černé popisky a šedý okraj mimo dosah radarů pryč
        for (i in p.indices) { val c = p[i] and 0xFFFFFF; if (c == 0 || c == 0xC4C4C4 || c == 0xFFFFFF) p[i] = 0 }
        return Bitmap.createBitmap(p, Weather.RW, Weather.RH, Bitmap.Config.ARGB_8888)
    }

    private val cache = HashMap<String, Bitmap>()
    private var future: Pair<String, List<Bitmap>> = "" to emptyList()
    private var radarAt = 0L

    /** Snímky za poslední dvě hodiny po deseti minutách a výhled na hodinu. */
    suspend fun radar(force: Boolean = false) = rlock.withLock {
        val t = System.currentTimeMillis()
        if (!force && frames.isNotEmpty() && t - radarAt < 4 * 60_000) return@withLock
        withContext(Dispatchers.IO) {
            fun get(s: String): Bitmap? = cache[s] ?: runCatching { decode(Net.fetch(Weather.frameUrl(s)).bytes) }.getOrNull()?.also { synchronized(cache) { cache[s] = it } }
            val back = listOf(0, 5, 10, 15, 20, 30).firstOrNull { get(Weather.slot(t, it)) != null }
            if (back == null) { radarError = "Radar se teď nepodařilo načíst."; return@withContext }
            val want = (12 downTo 0).map { back + it * 10 }
            val past = coroutineScope { want.map { b -> async { get(Weather.slot(t, b))?.let { Frame(Weather.slotTime(t, b), it, false) } } }.awaitAll().filterNotNull() }
            val s = Weather.slot(t, back)
            if (future.first != s) future = s to (runCatching { Weather.untar(Net.fetch(Weather.futureUrl(s)).bytes).mapNotNull { decode(it) } }.getOrDefault(emptyList()))
            val end = Weather.slotTime(t, back)
            val keep = want.map { Weather.slot(t, it) }.toSet()
            synchronized(cache) { cache.keys.retainAll(keep) }
            frames = past + future.second.take(6).mapIndexed { i, b -> Frame(end + (i + 1) * 600_000L, b, true) }
            radarError = ""
            radarAt = t
        }
    }
}
