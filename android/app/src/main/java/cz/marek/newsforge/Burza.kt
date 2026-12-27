package cz.marek.newsforge

import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/** Kurz: cena, změna, změna v %, průběh dne a čas. */
class Quote(val p: Double, val d: Double, val c: Double, val s: List<Double>, val t: Long, /** Měna, když se nepozná ze značky (fondy). */ val u: String? = null) {
    fun map(): Map<String, Any?> = listOfNotNull("p" to p, "d" to d, "c" to c, "s" to s, "t" to t, u?.let { "u" to it }).toMap()

    companion object {
        fun of(x: Any?): Quote? {
            val m = x as? Map<*, *> ?: return null
            fun n(k: String) = (m[k] as? Number)?.toDouble()
            return Quote(n("p") ?: return null, n("d") ?: 0.0, n("c") ?: 0.0, (m["s"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toDouble() }, (m["t"] as? Number)?.toLong() ?: 0, m["u"] as? String)
        }
    }
}

/** Značka s českým názvem. */
class Stock(val sym: String, val name: String)

/** Kurz ve widgetu a na kartě. */
class Tick(val sym: String, val name: String, val q: Quote?)

/** Výsledek hledání. */
class Found(val sym: String, val name: String, val place: String, val kind: String)

/** Podrobnosti a průběh za zvolené období. */
class Detail(val p: Double?, val d: Double?, val c: Double?, val prev: Double?, val hi: Double?, val lo: Double?, val hi52: Double?, val lo52: Double?, val vol: Double?, val t: Long, val cur: String, val place: String, val name: String, val kind: String, val s: List<Pair<Long, Double>>)

/** Finance z Yahoo Finance a fondy podle ISIN z Vídeňské burzy: stejná pravidla jako market.py v NewsForge pro počítač, obě hlídají příklady priklady.json. */
object Burza {
    const val FUND = "https://www.wienerborse.at/en/market-data/funds-data-provided-by-oekb/quote/?ISIN="
    private val ISIN = Regex("[A-Z]{2}[A-Z0-9]{9}[0-9]")
    fun isFund(sym: String) = ISIN.matches(sym)
    const val BASE = "https://query1.finance.yahoo.com/"
    class Group(val id: String, val name: String, val items: List<Stock>)
    var groups: List<Group> = emptyList(); private set
    var names: Map<String, String> = emptyMap(); private set
    var start: List<Stock> = emptyList(); private set

    @Synchronized
    fun init(d: Any?) {
        if (groups.isNotEmpty()) return
        val m = d as Map<*, *>
        val g = (m["groups"] as List<*>).map { it as Map<*, *> }.map { x -> Group(x["id"] as String, x["name"] as String, (x["items"] as List<*>).map { it as List<*> }.map { Stock(it[0] as String, it[1] as String) }) }
        names = g.flatMap { it.items }.associate { it.sym to it.name }
        start = (m["start"] as List<*>).map { Stock(it as String, names.getValue(it)) }
        groups = g
    }

    /** Klíč, popisek, krok pro Yahoo. */
    val RANGES = listOf(Triple("1d", "Den", "5m"), Triple("5d", "Týden", "30m"), Triple("1mo", "Měsíc", "1d"), Triple("6mo", "Půl roku", "1d"), Triple("1y", "Rok", "1d"), Triple("5y", "5 let", "1wk"), Triple("max", "Vše", "1mo"))
    private val SUFFIX = mapOf("PR" to "CZK", "DE" to "EUR", "F" to "EUR", "VI" to "EUR", "PA" to "EUR", "AS" to "EUR", "MI" to "EUR", "MC" to "EUR", "BR" to "EUR", "HE" to "EUR", "LS" to "EUR", "IR" to "EUR", "SW" to "CHF", "WA" to "PLN", "BD" to "HUF",
        "ST" to "SEK", "CO" to "DKK", "OL" to "NOK", "TO" to "CAD", "HK" to "HKD", "T" to "JPY", "AX" to "AUD")
    private val KINDS = mapOf("EQUITY" to "Akcie", "ETF" to "Fond ETF", "INDEX" to "Index", "CURRENCY" to "Měna", "CRYPTOCURRENCY" to "Kryptoměna", "FUTURE" to "Komodita", "MUTUALFUND" to "Fond")
    private val SIGN = mapOf("CZK" to "Kč", "EUR" to "€", "USD" to "$", "GBP" to "£", "GBp" to "p", "JPY" to "¥", "PLN" to "zł")
    private const val GAP = "\u00a0"

    /** Měna podle značky; prázdné = body indexu, nebo se to ze značky nepozná. */
    fun currency(sym: String): String = when {
        sym.startsWith("^") || sym == "WIG20.WA" -> ""
        isFund(sym) -> if ("CZK" in names[sym].orEmpty()) "CZK" else ""
        sym == "TTF=F" -> "EUR"
        sym.endsWith("=X") -> if (sym.length == 8) sym.substring(3, 6) else ""
        sym.endsWith("=F") -> "USD"
        '.' in sym -> SUFFIX[sym.substringAfterLast('.')].orEmpty()
        '-' in sym && sym.substringAfterLast('-') in setOf("USD", "EUR", "GBP", "CZK") -> sym.substringAfterLast('-')
        else -> "USD"
    }

    fun number(x: Double, places: Int): String {
        val k = 10.0.pow(places).toLong()
        val q = floor(abs(x) * k + .5 + 1e-9).toLong()
        val a = (q / k).toString().reversed().chunked(3).joinToString(GAP).reversed()
        return (if (x < 0 && q > 0) "−" else "") + a + if (places > 0) "," + (q % k).toString().padStart(places, '0') else ""
    }
    private fun places(x: Double) = abs(x).let { if (it >= 10_000) 0 else if (it >= 1000) 1 else if (it >= 1) 2 else 4 }
    fun price(x: Double, sym: String = "") = number(x, if (sym.endsWith("=X") && abs(x) >= 1 && abs(x) < 1000) 3 else places(x))
    fun money(x: Double, sym: String, cur: String? = null) = (cur ?: currency(sym)).let { SIGN[it] ?: it }.let { price(x, sym) + if (it.isEmpty()) "" else GAP + it }
    fun percent(c: Double) = (if (c >= .005) "+" else "") + number(c, 2) + GAP + "%"
    fun change(q: Quote) = (if (q.d > 0) "+" else "") + number(q.d, if (abs(q.d) >= .01 || q.p < 1) places(q.p) else 3)

    private fun num(x: Any?) = (x as? Number)?.toDouble()?.takeIf { it.isFinite() }

    /** Hromadný dotaz; co nemá cenu, se vynechá. */
    fun spark(d: Any?): Map<String, Quote> {
        val out = LinkedHashMap<String, Quote>()
        for ((k, v) in (d as? Map<*, *>).orEmpty()) {
            val x = v as? Map<*, *> ?: continue
            val s = (x["timestamp"] as? List<*>).orEmpty().zip((x["close"] as? List<*>).orEmpty()).mapNotNull { (t, c) -> num(c)?.let { (t as Number).toLong() to it } }
            val prev = num(x["previousClose"])?.takeIf { it != 0.0 } ?: num(x["chartPreviousClose"])?.takeIf { it != 0.0 }
            val p = num(x["fulldayPrice"])?.takeIf { it != 0.0 } ?: s.lastOrNull()?.second ?: continue
            if (p == 0.0) continue
            val diff = num(x["fulldayChange"]) ?: if (prev != null) p - prev else 0.0
            val c = num(x["fulldayChangePercent"]) ?: if (prev != null) diff / prev * 100 else 0.0
            out["$k"] = Quote(p, diff, c, thin(s, 60).map { it.second }, (s.lastOrNull()?.first ?: 0) * 1000)
        }
        return out
    }

    private val TAGS = Regex("<(script|style)\\b.*?</\\1\\s*>|<!--.*?-->|<[^<>]*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val NAV = Regex("Net Asset Value .{0,60}?Date, Time \\D{0,12}?([\\d,]+\\.\\d+|\\d+) ([+-]?[\\d,.]+) ?% ([+-]?[\\d,.]+) (\\d\\d)/(\\d\\d)/(\\d{4})")
    private val H1 = Regex("<h1[^>]*>(.*?)</h1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val CUR = Regex("\\b(CZK|EUR|USD|HUF|PLN|RON|CHF|GBP)\\b")
    private fun plain(s: String) = Core.unescape(TAGS.replace(s, " ")).split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    /** Stránka fondu na Vídeňské burze → název a kurz. Fond má jednu cenu denně, průběh se proto skládá z dřívějších cen. */
    fun fund(page: String, old: Quote? = null): Pair<String, Quote>? {
        val m = NAV.find(plain(page))?.groupValues ?: return null
        val name = H1.find(page)?.let { plain(it.groupValues[1]).replace("Price data", "").trim() }.orEmpty()
        fun n(i: Int) = m[i].replace(",", "").toDouble()
        val p = n(1); val d = n(3)
        val day = java.time.LocalDate.of(m[6].toInt(), m[4].toInt(), m[5].toInt()).toEpochDay() * 86_400_000 + 43_200_000
        val s = if (old != null && old.t == day) old.s else (old?.s?.ifEmpty { null } ?: listOf(Math.round((p - d) * 1e6) / 1e6)) + p
        return name to Quote(p, d, n(2), s.takeLast(60), day, CUR.findAll(name).lastOrNull()?.value ?: "EUR")
    }

    private fun <T> thin(s: List<T>, most: Int) = if (s.size <= most) s else List(most) { s[it * (s.size - 1) / (most - 1)] }

    fun chart(d: Any?): Detail? {
        val r = (((d as? Map<*, *>)?.get("chart") as? Map<*, *>)?.get("result") as? List<*>)?.firstOrNull() as? Map<*, *> ?: return null
        val m = (r["meta"] as? Map<*, *>).orEmpty()
        val q = ((r["indicators"] as? Map<*, *>)?.get("quote") as? List<*>)?.firstOrNull() as? Map<*, *>
        val pts = (r["timestamp"] as? List<*>).orEmpty().zip((q?.get("close") as? List<*>).orEmpty()).mapNotNull { (t, c) -> num(c)?.let { (t as Number).toLong() * 1000 to it } }
        fun s(k: String) = m[k] as? String ?: ""
        return Detail(num(m["regularMarketPrice"]), num(m["fulldayChange"]), num(m["fulldayChangePercent"]), num(m["chartPreviousClose"]), num(m["regularMarketDayHigh"]), num(m["regularMarketDayLow"]), num(m["fiftyTwoWeekHigh"]), num(m["fiftyTwoWeekLow"]),
            num(m["regularMarketVolume"]), ((m["regularMarketTime"] as? Number)?.toLong() ?: 0) * 1000, s("currency"), s("fullExchangeName"), s("longName").ifEmpty { s("shortName") }, KINDS[s("instrumentType")].orEmpty(), thin(pts, 400))
    }

    fun found(d: Any?): List<Found> = ((d as? Map<*, *>)?.get("quotes") as? List<*>).orEmpty().mapNotNull { x ->
        val m = x as? Map<*, *> ?: return@mapNotNull null
        fun s(k: String) = (m[k] as? String)?.ifEmpty { null }
        val y = s("symbol") ?: return@mapNotNull null
        if (m["isYahooFinance"] == false) null else Found(y, names[y] ?: s("longname") ?: s("shortname") ?: y, s("exchDisp").orEmpty(), KINDS[s("quoteType")] ?: s("typeDisp").orEmpty())
    }

    /** Hledání v přibaleném seznamu, i bez háčků; Yahoo české názvy většinou nezná. */
    fun find(q: String): List<Found> {
        val w = Core.fold(q).split(' ').filter { it.isNotBlank() }
        return if (w.isEmpty()) emptyList() else groups.flatMap { g -> g.items.filter { s -> Core.fold("${s.name} ${s.sym} ${g.name}").let { t -> w.all { it in t } } }.map { Found(it.sym, it.name, g.name, "") } }
    }

    /** Seznam [[značka, název]] z nastavení; bez nastavení výchozí výběr. */
    fun watched(saved: Any?): List<Stock> = if (saved !is List<*>) start else saved.mapNotNull { x -> (x as? List<*>)?.takeIf { l -> l.size == 2 && l.all { it is String && it.isNotEmpty() } }?.let { Stock(it[0] as String, it[1] as String) } }.distinctBy { it.sym }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    fun sparkUrl(l: List<String>) = BASE + "v8/finance/spark?range=1d&interval=15m&symbols=" + l.joinToString(",") { enc(it) }
    fun chartUrl(sym: String, range: String) = BASE + "v8/finance/chart/${enc(sym)}?range=$range&interval=${RANGES.first { it.first == range }.third}"
    fun searchUrl(q: String) = BASE + "v1/finance/search?quotesCount=12&newsCount=0&q=" + enc(q)
}
