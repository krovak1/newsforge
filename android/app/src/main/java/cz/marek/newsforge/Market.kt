package cz.marek.newsforge

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Finance: poslední kurzy drží na disku, takže jsou vidět hned a i bez sítě. Pravidla jsou v Burza.kt. */
object Market {
    var quotes by mutableStateOf<Map<String, Quote>>(emptyMap()); private set
    var at by mutableStateOf(0L); private set
    var error by mutableStateOf(""); private set
    var busy by mutableStateOf(false); private set
    private val stamp = HashMap<String, Long>()
    private var loaded = false
    private val lock = Mutex()
    val UA = "Mozilla/5.0 (compatible; NewsForge/${BuildConfig.VERSION_NAME}; +https://github.com/krovak1/newsforge)"
    private const val FUND_EVERY = 3 * Core.HOUR

    fun init() = Burza.init(App.json("burza.json"))
    /** Sledované kurzy, společné s počítačem. */
    val watch: List<Stock> get() { init(); return Burza.watched(Store.raw("opt:stocks")) }
    fun watched(sym: String) = watch.any { it.sym == sym }
    fun save(l: List<Stock>) = Store.put("opt:stocks", l.map { listOf(it.sym, it.name) })
    fun toggle(sym: String, name: String) { val l = watch; if (l.any { it.sym == sym }) save(l.filter { it.sym != sym }) else { save(l + Stock(sym, name)); App.scope.launch { update() } } }
    fun ticks(l: List<Stock>) = quotes.let { q -> l.map { Tick(it.sym, it.name, q[it.sym]) } }

    suspend fun load() = lock.withLock { withContext(Dispatchers.IO) { read() } }
    private fun read() {
        if (loaded) return
        loaded = true
        init()
        val d = Json.read(App.file("burza.json")) as? Map<*, *> ?: return
        quotes = (d["q"] as? Map<*, *>).orEmpty().entries.mapNotNull { e -> Quote.of(e.value)?.let { "${e.key}" to it } }.toMap()
        at = d["at"] as? Long ?: 0
    }

    /** Načte sledované kurzy, kurzy z widgetů a navíc [more]; jen ty, na které je čas. */
    suspend fun update(more: List<String> = emptyList(), force: Boolean = false): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            read()
            val t = System.currentTimeMillis()
            val every = Store.int("opt:fmin", 5).coerceAtLeast(1) * 60_000L - 5_000
            val want = (watch.map { it.sym } + Widgets.stocks() + more).distinct()
            val (funds, rest) = want.partition { Burza.isFund(it) }
            val syms = rest.filter { force || t - (stamp[it] ?: 0) > every }
            val due = funds.filter { force || t - (stamp[it] ?: 0) > FUND_EVERY }
            if (syms.isEmpty() && due.isEmpty()) return@withContext false
            busy = true
            val got = LinkedHashMap<String, Quote>()
            var err: Exception? = null
            for (l in syms.chunked(20)) try { got += Burza.spark(json(Burza.sparkUrl(l))); l.forEach { stamp[it] = t } } catch (e: Exception) { Log.i("NewsForge", "burza: $e"); err = e; break }
            for (s in due) try { fund(s, quotes[s])?.let { got[s] = it.second; stamp[s] = t } } catch (e: Exception) { Log.i("NewsForge", "fond $s: $e"); stamp[s] = t - FUND_EVERY + 1_800_000 }
            error = err?.let { Net.reason(it) }.orEmpty()
            if (got.isNotEmpty()) { quotes = quotes + got; at = t; Json.write(App.file("burza.json"), mapOf("at" to t, "q" to quotes.mapValues { it.value.map() })); Widgets.changed("f") }
            busy = false
            true
        }
    }

    fun json(url: String) = Json.parse(Net.fetch(url, agent = UA).bytes.decodeToString())
    private fun fund(isin: String, old: Quote? = null) = Burza.fund(Net.fetch(Burza.FUND + isin, agent = UA).bytes.decodeToString(), old)

    suspend fun detail(sym: String, range: String): Detail? = withContext(Dispatchers.IO) { Burza.chart(json(Burza.chartUrl(sym, range))) }

    /** Nejdřív přibalený seznam, pak fond podle ISIN a Yahoo. */
    suspend fun search(q: String): List<Found> = withContext(Dispatchers.IO) {
        init()
        val own = Burza.find(q)
        val isin = q.trim().uppercase()
        val fund = if (own.isEmpty() && Burza.isFund(isin)) runCatching { fund(isin)?.let { Found(isin, it.first, "Vídeňská burza", "Fond") } }.getOrNull() else null
        val net = try { Burza.found(json(Burza.searchUrl(q))) } catch (e: Exception) { if (own.isEmpty() && fund == null) throw e; emptyList() }
        (own + listOfNotNull(fund) + net).distinctBy { it.sym }
    }
}

/** Zprávy, výsledky a dividendy firem; drží se na disku, ať se nestahují při každém otevření. */
class Firm(val news: List<Article>, val res: Results?, val div: List<Pair<Long, Double>>, val at: Map<String, Long>) {
    fun map(): Map<String, Any?> = mapOf("news" to news.map { it.map() }, "res" to res?.map(), "div" to div.map { listOf(it.first, it.second) }, "at" to at)

    companion object {
        val NONE = Firm(emptyList(), null, emptyList(), emptyMap())
        fun of(x: Any?): Firm? {
            val m = x as? Map<*, *> ?: return null
            return Firm((m["news"] as? List<*>).orEmpty().mapNotNull { Article.of(it) }, Results.of(m["res"]), (m["div"] as? List<*>).orEmpty().mapNotNull { d -> (d as? List<*>)?.let { l -> ((l[0] as? Number)?.toLong() ?: return@let null) to ((l[1] as? Number)?.toDouble() ?: return@let null) } },
                (m["at"] as? Map<*, *>).orEmpty().entries.mapNotNull { e -> (e.value as? Long)?.let { "${e.key}" to it } }.toMap())
        }
    }
}

object Firms {
    var all by mutableStateOf<Map<String, Firm>>(emptyMap()); private set
    var error by mutableStateOf(""); private set
    var busy by mutableStateOf(false); private set
    private var loaded = false
    private val lock = Mutex()
    operator fun get(sym: String) = all[sym] ?: Firm.NONE

    /** Zprávy po hodině, výsledky a dividendy jednou za den. */
    suspend fun load(l: List<Stock>, onlyNews: Boolean = false, onlyResults: Boolean = false) = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!loaded) { loaded = true; Market.init(); all = (Json.read(App.file("firmy.json")) as? Map<*, *>).orEmpty().entries.mapNotNull { e -> Firm.of(e.value)?.let { "${e.key}" to it } }.toMap() }
            busy = true
            var err = ""; var ch = false
            try {
                for (s in l) {
                    var f = get(s.sym); val t = System.currentTimeMillis()
                    fun due(k: String, every: Long) = t - (f.at[k] ?: 0) > every
                    // jedna část nesmí shodit ostatní
                    fun part(k: String, every: Long, g: () -> Firm) { if (due(k, every)) try { f = g(); f = Firm(f.news, f.res, f.div, f.at + (k to t)); ch = true } catch (e: Exception) { Log.i("NewsForge", "$k ${s.sym}: $e"); err = Net.reason(e) } }
                    if (!onlyResults) part("news", Core.HOUR) { Firm(Burza.news(Net.fetch(Burza.newsUrl(s.sym, s.name), agent = Market.UA).bytes.decodeToString(), t).take(30), f.res, f.div, f.at) }
                    if (!onlyNews && Burza.isCompany(s.sym)) {
                        part("res", 24 * Core.HOUR) { Firm(f.news, Burza.results(Market.json(Burza.resultsUrl(s.sym, t))), f.div, f.at) }
                        part("div", 24 * Core.HOUR) { Firm(f.news, f.res, Burza.dividends(Market.json(Burza.dividendsUrl(s.sym))), f.at) }
                    }
                    if (f !== all[s.sym]) all = all + (s.sym to f)
                }
            } finally { busy = false; error = err; if (ch) Json.write(App.file("firmy.json"), all.mapValues { it.value.map() }) }
        }
    }

    /** Zprávy o firmě z vlastních zdrojů i z Bing Zpráv, od nejnovější. */
    fun news(s: Stock): List<Article> = (Burza.about(s.sym, s.name, News.visible()) + get(s.sym).news).distinctBy { it.id }.sortedByDescending { it.ts }
}
