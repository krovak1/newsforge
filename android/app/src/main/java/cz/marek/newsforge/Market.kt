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
    private val UA = "Mozilla/5.0 (compatible; NewsForge/${BuildConfig.VERSION_NAME}; +https://github.com/krovak1/newsforge)"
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

    private fun json(url: String) = Json.parse(Net.fetch(url, agent = UA).bytes.decodeToString())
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
