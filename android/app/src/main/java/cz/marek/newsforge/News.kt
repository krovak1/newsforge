package cz.marek.newsforge

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.URI
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Zdroje, stahování kanálů a události. */
object News {
    var stories by mutableStateOf<List<Story>>(emptyList())
        private set
    /** Události z okolí a obec, které se týkají. */
    var near by mutableStateOf<List<Pair<Story, String>>>(emptyList())
        private set
    private var places: Pair<String, Core.Places>? = null
    var arts by mutableStateOf<List<Article>>(emptyList())
        private set
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var last by mutableLongStateOf(0L)
        private set
    var ratings by mutableStateOf(Ratings())
        private set
    /** Kurzy ČNB: kód → Kč. */
    var rates by mutableStateOf<Map<String, Double>>(emptyMap())
        private set
    val errors = ConcurrentHashMap<String, String>()
    private var tags = ConcurrentHashMap<String, Pair<String, String>>()
    val builtin: List<Source> by lazy { ((App.json("zdroje.json") as? Map<*, *>)?.get("sources") as? List<*> ?: App.json("zdroje.json") as List<*>).map { Source.of(it as Map<*, *>) } }
    private val names: Map<String, Map<String, String>> by lazy { (App.json("svatky.json") as Map<*, *>).entries.associate { (k, v) -> "$k" to (v as Map<*, *>).entries.associate { "${it.key}" to "${it.value}" } } }
    private val loading = Mutex()
    private val work = Mutex()
    private var group: Job? = null

    // ------------------------------------------------------------ zdroje
    fun sources(): List<Source> = builtin + Store.keys("own").sortedBy { it.first }.mapNotNull { (u, v) ->
        val m = v as? Map<*, *> ?: return@mapNotNull null
        val cat = (m["cat"] as? String)?.takeIf { it in Core.CAT_NAME }.orEmpty()
        Source("own-" + Core.articleId(u), (m["name"] as? String)?.ifBlank { null }?.take(80) ?: u, if (m["lang"] == "sk") "sk" else "cs", u, "vlastni", true, listOf(Feed(u, cat)), url = u)
    }
    /** Zapnutý zdroj; krajské zdroje podle místa jsou zapnuté samy, dokud je uživatel nevypne. */
    fun isOn(s: Source) = Store.get("src:" + s.id, s.on || s.kraj.isNotEmpty() && s.kraj == Sky.city?.kraj)
    fun name(id: String) = sources().firstOrNull { it.id == id }?.name ?: id.removePrefix("own-")
    /** Hvězdičky zdroje (null = bez hodnocení) a vysvětlení; vlastní hodnocení má přednost. */
    fun rating(s: Source): Pair<Double?, String> = (Store.raw("star:" + s.id) as? Long)?.let { it.toDouble() to "Vaše hodnocení" }
        ?: if (s.rated) ratings.rate(Ratings.host(s.site)) else null to "Bez veřejného hodnocení"
    fun starText(id: String): String = sources().firstOrNull { it.id == id }?.let { rating(it).first }?.let { Ratings.text(it) }.orEmpty()
    fun poor(s: Source): Boolean { val low = Store.int("opt:stars", 0); return low > 0 && (rating(s).first ?: 9.0) < low }
    fun active() = sources().filter { isOn(it) && !poor(it) }
    fun error(s: Source): String = s.feeds.map { errors[it.url] }.let { e -> if (e.isNotEmpty() && e.all { it != null }) e[0]!! else "" }

    /** Zprávy ze zapnutých zdrojů bez skrytých slov a ve zvolených jazycích. */
    fun visible(): List<Article> {
        val on = active().map { it.id }.toSet()
        val lang = Store.get("opt:lang", "all")
        val mute = Store.keys("mute").map { Core.matcher(it.first) }
        return arts.filter { a -> a.src in on && (lang == "all" || a.lang == lang) && mute.none { it(a) } }
    }

    // ------------------------------------------------------------ čtení a zápis
    suspend fun load() = loading.withLock {
        if (ready) return@withLock
        withContext(Dispatchers.IO) {
            val d = Json.read(App.file("clanky.json")) as? Map<*, *>
            val r = Json.read(App.file("reputace.json"))
            val base = Ratings.of(App.json("reputace.json"))
            ratings = if (r != null) Ratings.of(r).let { Ratings(it.rating.ifEmpty { base.rating }, it.bad.ifEmpty { base.bad }, it.kon, it.at) } else base
            arts = (d?.get("arts") as? List<*>).orEmpty().mapNotNull { Article.of(it) }
            last = d?.get("last") as? Long ?: 0
            rates = (d?.get("rates") as? Map<*, *>).orEmpty().entries.mapNotNull { e -> (e.value as? Number)?.let { "${e.key}" to it.toDouble() } }.toMap()
            (d?.get("tags") as? Map<*, *>)?.forEach { (k, v) -> (v as? List<*>)?.let { tags["$k"] = "${it.getOrNull(0) ?: ""}" to "${it.getOrNull(1) ?: ""}" } }
        }
        regroup()
        ready = true
    }

    private fun grouped(): List<Story> = Core.stories(visible(), sources().withIndex().associate { it.value.id to it.index }, System.currentTimeMillis(), Store.get("opt:group", true))

    private fun around(sts: List<Story>): List<Pair<Story, String>> {
        val c = Sky.city ?: return emptyList()
        val r = Store.int("opt:near", 25)
        val k = "${c.lat},${c.lon},$r"
        val p = places?.takeIf { it.first == k } ?: (k to Core.Places(Where.towns, c.lat, c.lon, r)).also { places = it }
        return Core.near(sts, p.second, c.kraj, builtin.associate { it.id to it.kraj })
    }

    private suspend fun regroup() = withContext(Dispatchers.Default) { val l = grouped(); val n = around(l); stories = l; near = n }

    private fun save() = Json.write(App.file("clanky.json"), mapOf("last" to last, "rates" to rates, "tags" to tags.mapValues { listOf(it.value.first, it.value.second) }, "arts" to arts.map { it.map() }))

    fun filtersChanged(fetch: Boolean) {
        group?.cancel()
        group = App.scope.launch {
            delay(250)
            if (!ready) return@launch
            regroup()
            Widgets.changed("n")
            if (fetch) { delay(1500); val have = arts.map { it.src }.toSet(); if (active().any { it.id !in have }) refresh() }
        }
    }

    /** Stáhne zapnuté kanály. Vrací počet nových zpráv; -1 = nic se nepodařilo načíst. */
    suspend fun refresh(): Int {
        load()
        if (!work.tryLock()) return 0
        busy = true
        try {
            val now = System.currentTimeMillis()
            val have = arts.map { it.src }.toSet()
            val jobs = active().flatMap { s -> s.feeds.map { s to it } }
            val gate = Semaphore(8)
            val got = coroutineScope {
                jobs.map { (s, f) -> async(Dispatchers.IO) { gate.withPermit { one(s, f, now, s.id !in have) } } }.awaitAll().flatten()
            }
            val old = arts.map { it.id }.toSet()
            arts = Core.merge(arts, got, now)
            val failed = jobs.count { errors.containsKey(it.second.url) }
            if (failed < jobs.size) last = now
            withContext(Dispatchers.IO) { extras(now); save() }
            regroup()
            Widgets.changed("n")
            return if (jobs.isNotEmpty() && failed == jobs.size) -1 else arts.count { it.id !in old }
        } finally {
            busy = false
            work.unlock()
        }
    }

    private fun one(s: Source, f: Feed, now: Long, fresh: Boolean): List<Article> = try {
        val t = if (fresh) null else tags[f.url]
        val r = Net.fetch(f.url, t?.first.orEmpty(), t?.second.orEmpty(), "application/rss+xml, application/atom+xml, application/xml;q=0.9, text/xml;q=0.9, */*;q=0.5")
        val l = Core.parse(Core.decode(r.bytes, r.type), s, f, now)
        require(l.isNotEmpty()) { "na adrese není RSS kanál se zprávami" }
        tags[f.url] = r.etag to r.modified
        errors.remove(f.url)
        l
    } catch (_: NotModified) {
        errors.remove(f.url)
        emptyList()
    } catch (e: Exception) {                // jeden rozbitý web nesmí zdržet ostatní
        Log.i("NewsForge", "${f.url}: $e")
        errors[f.url] = Net.reason(e)
        emptyList()
    }

    /** Kurzy ČNB a jednou za měsíc nová hodnocení médií. */
    private fun extras(now: Long) {
        if (now - App.prefs.str("kurzy", "0").toLong() > 3 * Core.HOUR) runCatching {
            rates = Rates.parse(Net.fetch(Rates.URL).bytes.decodeToString()).filterKeys { it in setOf("EUR", "USD", "PLN", "GBP") }
            App.prefs.put("kurzy", "$now")
        }
        if (now - ratings.at > 30 * 24 * Core.HOUR) {
            val a = runCatching { Ratings.parseRating(Net.json(Ratings.RAW + "media_rating.json")) }.getOrNull()?.takeIf { it.isNotEmpty() }
            val b = runCatching { Ratings.parseBad(Net.json(Ratings.RAW + "konspiracni-a-dezinformacni-weby.json")) }.getOrNull()?.takeIf { it.isNotEmpty() }
            val k = runCatching { Ratings.parseKon(Net.fetch(Ratings.KON).bytes.decodeToString()) }.getOrNull()?.takeIf { it.isNotEmpty() }
            if (a != null || b != null || k != null) { ratings = Ratings(a ?: ratings.rating, b ?: ratings.bad, k ?: ratings.kon, now); Json.write(App.file("reputace.json"), ratings.map()) }
        }
    }

    // ------------------------------------------------------------ svátky
    fun nameday(d: LocalDate, lang: String = "cs") = names[lang]?.get("%02d-%02d".format(d.monthValue, d.dayOfMonth)).orEmpty()

    // ------------------------------------------------------------ přečtené a uložené
    fun isRead(a: Article) = Store.has("read:" + a.id)
    fun markRead(a: Article) = Store.put("read:" + a.id, listOf(a.title, a.cat, a.src))
    fun isSaved(a: Article) = Store.has("save:" + a.id)
    fun toggleSave(a: Article) = Store.put("save:" + a.id, if (isSaved(a)) null else a.map())
    fun history() = Store.keys("read").take(300).mapNotNull { (_, v) -> (v as? List<*>)?.takeIf { l -> l.size == 3 && l.all { it is String } }?.let { Triple(it[0] as String, it[1] as String, it[2] as String) } }

    /** Zprávy pro widget nebo kategorii. */
    fun pick(cat: String, n: Int): List<Story> = when {
        cat.isEmpty() -> Core.top(stories, n)
        cat == "near" -> near.take(n).map { it.first }
        cat == "nove" -> stories.sortedByDescending { it.lead.ts }.take(n)
        cat == "sledovane" -> Store.keys("topic").map { Core.matcher(it.first) }.let { m -> stories.filter { s -> m.any { f -> s.items.any(f) } }.sortedByDescending { it.lead.ts }.take(n) }
        else -> stories.filter { Core.inCat(it.lead, cat) }.take(n)
    }

    // ------------------------------------------------------------ vlastní zdroj
    private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val TITLE = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** Z adresy webu nebo kanálu zjistí adresu kanálu a název. */
    fun discover(input: String): Pair<String, String> {
        val url = input.trim().let { if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "https://$it" }.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
        val r = Net.fetch(url)
        val text = Core.decode(r.bytes, r.type)
        val fake = Source("x", "", "cs")
        val now = System.currentTimeMillis()
        fun title(t: String) = TITLE.find(t)?.groupValues?.get(1)?.replace("<![CDATA[", "")?.replace("]]>", "")?.let { Core.clean(it, 60) }.orEmpty()
        if (Core.parse(text, fake, Feed(url), now).isNotEmpty()) return url to title(text.split(Regex("<(?:item|entry)\\b", RegexOption.IGNORE_CASE), 2)[0]).ifEmpty { Ratings.host(url) }
        for (m in LINK.findAll(text)) {
            val a = Core.attrs(m.value)
            val h = a["href"].orEmpty()
            if (h.isEmpty() || !Regex("(rss|atom)\\+xml").containsMatchIn(a["type"].orEmpty())) continue
            val u = URI(url).resolve(h.replace(" ", "%20")).toString().replaceFirst("http://", "https://")
            val x = runCatching { Net.fetch(u) }.getOrNull() ?: continue
            if (Core.parse(Core.decode(x.bytes, x.type), fake, Feed(u), now).isNotEmpty()) return u to title(text).ifEmpty { a["title"].orEmpty().ifEmpty { u } }
        }
        throw IllegalArgumentException("Na téhle adrese jsem žádný RSS kanál nenašel.")
    }
}

object Rates {
    const val URL = "https://www.cnb.cz/cs/financni-trhy/devizovy-trh/kurzy-devizoveho-trhu/kurzy-devizoveho-trhu/denni_kurz.txt"
    /** Denní kurz ČNB → Kč za jednotku. */
    fun parse(t: String): Map<String, Double> = t.lines().drop(2).map { it.split('|') }.filter { it.size == 5 }
        .mapNotNull { p -> val a = p[2].toIntOrNull(); val k = p[4].trim().replace(',', '.').toDoubleOrNull(); if (a == null || k == null) null else p[3] to k / a }.toMap()
}
