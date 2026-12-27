package cz.marek.newsforge

import java.time.Instant
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Výplň: jedna barva nebo přechod mezi dvěma body. Barvy jsou ARGB. */
class Fill(val a: Int, val b: Int = a, val x1: Float = 0f, val y1: Float = 0f, val x2: Float = 0f, val y2: Float = 0f)

/** Kreslicí plocha v dp. V telefonu kreslí do obrázku widgetu (Pens.kt), při přípravě náhledů na počítači stejně kreslí Java2D (scripts/nahledy). */
interface Pen {
    val w: Float
    val h: Float
    fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, f: Fill)
    fun circle(x: Float, y: Float, r: Float, f: Fill)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, c: Int)
    /** Lomená čára nebo plocha; body x, y za sebou. */
    fun poly(p: FloatArray, f: Fill?, stroke: Float = 0f, c: Int = 0)
    fun text(s: String, x: Float, base: Float, size: Float, c: Int, bold: Boolean = false, align: Int = 0, shadow: Boolean = false)
    fun measure(s: String, size: Float, bold: Boolean = false): Float
    /** Obrázek vyplní obdélník a přesah se ořízne. */
    fun image(img: Any, x: Float, y: Float, w: Float, h: Float, r: Float)
    /** Celý obrázek roztažený do obdélníku (radar). */
    fun stretch(img: Any, x: Float, y: Float, w: Float, h: Float, alpha: Float)
    fun clip(x: Float, y: Float, w: Float, h: Float, r: Float, f: () -> Unit)
}

/** Zpráva ve widgetu. */
class Item(val title: String, val source: String, val ago: String, val stars: String = "", val cat: String = "", val image: Any? = null, val more: Int = 0)

/** Podklad radaru: hranice jako body ve výřezu radaru, velká města a obce od největší pro bližší pohled. */
class RadarMap(val states: List<FloatArray>, val regions: List<FloatArray>, val cities: List<Triple<String, Float, Float>>, val towns: List<Triple<String, Float, Float>> = emptyList())

/** Obrázkový podklad radaru: barevná mapa nebo letecké snímky. Poloha a velikost v bodech radaru. */
class Base(val kind: String, val img: Any, val x: Float, val y: Float, val w: Float, val h: Float)

class WData(val city: String = "", val fc: Forecast? = null, val alerts: List<Alert> = emptyList(), val items: List<Item> = emptyList(), val title: String = "Hlavní zprávy", val updated: String = "",
            val map: RadarMap? = null, val base: Base? = null, val home: Pair<Double, Double>? = null, val now: Long = 0, val index: Int = 0, val count: Int = 0,
            /** Kreslený podklad radaru: seda (jako Windy), nebo tmava. */ val style: String = "tmava", val sport: Boolean = false, /** Viz Weather.more. */ val more: Map<*, *>? = null)

/** Vzhled widgetu: podklad a krytí v procentech. */
class Look(val bg: String = "obloha", val opacity: Int = 100, val accent: Int = 0xFF14B8A6.toInt(), val accent2: Int = 0xFF0EA5E9.toInt()) {
    val light get() = bg == "svetly"
    val text get() = if (light) 0xFF141A22.toInt() else -1
    val dim get() = if (light) 0xFF5F6B7A.toInt() else if (bg == "tmavy") 0xFFA9B3C1.toInt() else 0xE0FFFFFF.toInt()
    val hair get() = if (light) 0x22000000 else 0x38FFFFFF
    val shadow get() = !light && bg != "tmavy"
}

/** Všechny druhy widgetů. Rozměry w × h jsou v buňkách plochy. */
class Kind(val id: String, val name: String, val desc: String, val w: Int, val h: Int, val group: String, val bg: String,
           /** Druh, podle kterého se kreslí. */ val draw: String = id, /** Výchozí kategorie zpráv. */ val cat: String = "")

object Draw {
    val KINDS = listOf(
        Kind("w_hodiny", "Počasí s hodinami", "Hodiny, počasí teď a šest dní", 4, 3, "pocasi", "obloha"),
        Kind("w_hodin", "Počasí po hodinách", "Teď a křivka teploty na dalších hodin", 4, 2, "pocasi", "obloha"),
        Kind("w_dny", "Počasí na týden", "Teď a sedm dní pod sebou", 4, 3, "pocasi", "tmavy"),
        Kind("w_velke", "Počasí velké", "Teď, po hodinách, dny a výstrahy", 4, 4, "pocasi", "obloha"),
        Kind("w_radek", "Počasí řádek", "Teď a tři dny v jednom řádku", 4, 1, "pocasi", "obloha"),
        Kind("w_male", "Počasí malé", "Teplota, ikona a dnešní rozsah", 2, 2, "pocasi", "obloha"),
        Kind("w_mini", "Počasí mini", "Jen ikona a teplota", 2, 1, "pocasi", "sklo"),
        Kind("w_detail", "Počasí podrobně", "Vítr, srážky, slunce, měsíc, ovzduší a biozátěž", 4, 3, "pocasi", "obloha"),
        Kind("r_mapa", "Radar", "Přehrávaný radar celého Česka", 4, 3, "radar", "puvodni"),
        Kind("r_okoli", "Radar okolí", "Radar přiblížený na vaše město", 2, 2, "radar", "puvodni"),
        Kind("r_pocasi", "Radar a počasí", "Radar a pod ním počasí teď a dny", 4, 4, "radar", "puvodni"),
        Kind("n_seznam", "Seznam zpráv", "Posuvný seznam s fotkami", 4, 4, "zpravy", "tmavy"),
        Kind("n_velka", "Velká zpráva", "Fotka s titulkem, šipkou další", 4, 3, "zpravy", "tmavy"),
        Kind("n_titulky", "Titulky", "Posuvný seznam jen s titulky", 4, 3, "zpravy", "tmavy"),
        Kind("n_radek", "Zpráva řádek", "Jedna zpráva s malou fotkou", 4, 1, "zpravy", "tmavy"),
        Kind("n_mala", "Zpráva malá", "Fotka s titulkem na čtverci", 2, 2, "zpravy", "tmavy"),
        Kind("s_seznam", "Sport", "Posuvný seznam sportu s fotkami", 4, 4, "sport", "tmavy", "n_seznam", "sport"),
        Kind("s_velka", "Sport velká zpráva", "Fotka s titulkem, šipkou další", 4, 3, "sport", "tmavy", "n_velka", "sport"),
        Kind("s_titulky", "Sport titulky", "Posuvný seznam jen s titulky", 4, 3, "sport", "tmavy", "n_titulky", "sport"),
        Kind("s_radek", "Sport řádek", "Jedna zpráva s malou fotkou", 4, 1, "sport", "tmavy", "n_radek", "sport"),
        Kind("s_mala", "Sport malý", "Fotka s titulkem na čtverci", 2, 2, "sport", "tmavy", "n_mala", "sport"),
        Kind("m_prehled", "Přehled", "Hodiny s počasím nahoře a zprávy pod nimi", 4, 5, "zpravy", "obloha"),
    )
    val KIND = KINDS.associateBy { it.id }
    val BGS = listOf("obloha" to "Obloha podle počasí", "tmavy" to "Tmavý", "svetly" to "Světlý", "sklo" to "Průhledné sklo", "barva" to "Barvy motivu")
    /** Podklady radaru: jak upravit zvolenou mapu. */
    val TONES = listOf("puvodni" to "Beze změny", "tmavy" to "Tmavý", "svetly" to "Světlý", "sklo" to "Průhledné sklo", "barva" to "Barvy motivu")
    /** Z jaké výšky se na radar díváme; od kraje níž kolem vybraného místa. */
    val ZOOMS = listOf("Nejvýš", "Celé Česko", "Kraj", "Okolí", "Město")
    const val R = 24f

    private fun argb(a: Int, c: Int) = (a.coerceIn(0, 255) shl 24) or (c and 0xFFFFFF)
    private fun c(h: Long) = (0xFF000000 or h).toInt()
    private fun mix(a: Int, b: Int, t: Float): Int {
        fun k(s: Int) = (((a shr s) and 255) * (1 - t) + ((b shr s) and 255) * t).toInt()
        return (k(24) shl 24) or (k(16) shl 16) or (k(8) shl 8) or k(0)
    }
    fun deg(t: Int) = "${if (t < 0) "−" else ""}${kotlin.math.abs(t)}°"
    private fun mm(x: Double) = (if (x >= 10 || x % 1.0 == 0.0) "${x.toInt()}" else "$x").replace('.', ',')
    private val DAYS = listOf("Po", "Út", "St", "Čt", "Pá", "So", "Ne")
    private val LONG = listOf("Pondělí", "Úterý", "Středa", "Čtvrtek", "Pátek", "Sobota", "Neděle")
    private val MON = listOf("led", "úno", "bře", "dub", "kvě", "čvn", "čvc", "srp", "zář", "říj", "lis", "pro")
    fun dayShort(d: String) = DAYS[LocalDate.parse(d).dayOfWeek.value - 1]

    // ============================================================ text
    fun cut(p: Pen, s: String, w: Float, size: Float, bold: Boolean = false): String {
        if (p.measure(s, size, bold) <= w) return s
        var lo = 0
        var hi = s.length
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (p.measure(s.take(m).trimEnd() + "…", size, bold) <= w) lo = m else hi = m - 1 }
        return s.take(lo).trimEnd(' ', ',', '–', '-') + "…"
    }

    fun wrap(p: Pen, s: String, w: Float, size: Float, lines: Int, bold: Boolean = false): List<String> {
        val out = ArrayList<String>()
        val words = s.split(' ').filter { it.isNotEmpty() }
        var i = 0
        while (i < words.size && out.size < lines) {
            if (out.size == lines - 1) { out += cut(p, words.drop(i).joinToString(" "), w, size, bold); break }
            var l = words[i++]
            while (i < words.size && p.measure(l + " " + words[i], size, bold) <= w) l += " " + words[i++]
            // předložka nemá zůstat na konci řádku sama
            if (i < words.size && l.contains(' ') && l.substringAfterLast(' ').length == 1) { l = l.substringBeforeLast(' '); i-- }
            out += cut(p, l, w, size, bold)
        }
        return out
    }

    private fun Pen.lines(l: List<String>, x: Float, top: Float, size: Float, lh: Float, c: Int, bold: Boolean, shadow: Boolean = false) = l.forEachIndexed { i, s -> text(s, x, top + size * .95f + i * lh, size, c, bold, 0, shadow) }

    // ============================================================ ikony počasí
    private fun cloud(p: Pen, x: Float, y: Float, s: Float, front: Fill, back: Fill?) {
        // vzadu menší mrak, vpředu velký; obojí z kruhů nad společným spodkem
        if (back != null) { p.circle(x + s * .72f, y + s * .60f, s * .185f, back); p.rect(x + s * .45f, y + s * .56f, s * .47f, s * .225f, s * .11f, back) }
        p.circle(x + s * .37f, y + s * .47f, s * .27f, front)
        p.circle(x + s * .60f, y + s * .56f, s * .19f, front)
        p.rect(x + s * .08f, y + s * .50f, s * .74f, s * .27f, s * .135f, front)
    }

    private fun sun(p: Pen, x: Float, y: Float, r: Float, rays: Boolean) {
        if (rays) for (i in 0 until 8) { val a = i * PI / 4; p.line(x + (r * 1.32f * cos(a)).toFloat(), y + (r * 1.32f * sin(a)).toFloat(), x + (r * 1.62f * cos(a)).toFloat(), y + (r * 1.62f * sin(a)).toFloat(), r * .19f, c(0xFFC93C)) }
        p.circle(x, y, r, Fill(c(0xFFDD55), c(0xF9A01B), x - r * .6f, y - r, x + r * .6f, y + r))
    }

    private fun moon(p: Pen, x: Float, y: Float, r: Float) {
        // kruh, ze kterého ukusuje druhý, posunutý vpravo nahoru
        val pts = ArrayList<Float>()
        val d = r * .62f; val q = r * .86f; val dir = -.5
        val al = kotlin.math.acos(((r * r + d * d - q * q) / (2 * r * d)).toDouble()); val be = kotlin.math.acos(((q * q + d * d - r * r) / (2 * q * d)).toDouble())
        val cx = x + d * cos(dir).toFloat(); val cy = y + d * sin(dir).toFloat()
        for (i in 0..40) { val t = dir + al + (2 * PI - 2 * al) * i / 40; pts += x + (r * cos(t)).toFloat(); pts += y + (r * sin(t)).toFloat() }
        for (i in 0..30) { val t = dir + PI + be - 2 * be * i / 30; pts += cx + (q * cos(t)).toFloat(); pts += cy + (q * sin(t)).toFloat() }
        p.poly(pts.toFloatArray(), Fill(c(0xFFF4CF), c(0xE8CF8A), x - r, y - r, x + r, y + r))
    }

    /** Barevná ikona počasí do čtverce s × s. */
    fun icon(p: Pen, name: String, x: Float, y: Float, s: Float) {
        val front = Fill(c(0xF1F6FC), c(0xBCCDE0), x, y + s * .2f, x, y + s * .78f)
        val back = Fill(c(0xAFC1D6), c(0x8FA5BE), x, y + s * .4f, x, y + s * .78f)
        val grey = Fill(c(0xC6D0DC), c(0x8C9CAF), x, y + s * .1f, x, y + s * .7f)
        val greyB = Fill(c(0x8798AC), c(0x6E8096), x, y + s * .3f, x, y + s * .7f)
        fun drops(f: (Float, Float) -> Unit) { f(x + s * .25f, y + s * .80f); f(x + s * .45f, y + s * .88f); f(x + s * .65f, y + s * .80f) }
        fun drop(a: Float, b: Float) = p.line(a + s * .03f, b - s * .05f, a - s * .03f, b + s * .07f, s * .065f, c(0x3EA6F2))
        fun flake(a: Float, b: Float) { for (i in 0 until 3) { val t = i * PI / 3 + PI / 6; val dx = (s * .06f * cos(t)).toFloat(); val dy = (s * .06f * sin(t)).toFloat(); p.line(a - dx, b - dy, a + dx, b + dy, s * .03f, -1) } }
        when (name) {
            "sun" -> sun(p, x + s / 2, y + s / 2, s * .27f, true)
            "moon" -> moon(p, x + s / 2, y + s / 2, s * .34f)
            "partly" -> { sun(p, x + s * .62f, y + s * .36f, s * .21f, true); cloud(p, x - s * .02f, y + s * .10f, s * .92f, front, null) }
            "cloud" -> cloud(p, x, y, s, front, back)
            "fog" -> { cloud(p, x, y - s * .14f, s, front, back); for (i in 0 until 3) p.line(x + s * (.16f + i % 2 * .1f), y + s * (.72f + i * .1f), x + s * (.76f + i % 2 * .1f), y + s * (.72f + i * .1f), s * .05f, c(0xC4D0DD)) }
            "storm" -> { cloud(p, x, y - s * .1f, s, grey, greyB); p.poly(floatArrayOf(x + s * .50f, y + s * .56f, x + s * .33f, y + s * .82f, x + s * .46f, y + s * .82f, x + s * .38f, y + s * 1.0f, x + s * .64f, y + s * .73f, x + s * .50f, y + s * .73f, x + s * .60f, y + s * .56f), Fill(c(0xFFD23F))) }
            "snow" -> { cloud(p, x, y - s * .1f, s, grey, greyB); drops(::flake) }
            "sleet" -> { cloud(p, x, y - s * .1f, s, grey, greyB); drop(x + s * .25f, y + s * .80f); flake(x + s * .45f, y + s * .88f); drop(x + s * .65f, y + s * .80f) }
            else -> { cloud(p, x, y - s * .1f, s, grey, greyB); drops(::drop) }
        }
    }

    // ============================================================ podklad
    private fun rnd(i: Int, k: Int) = run {
        var x = i * 374_761_393 + k * 668_265_263
        x = (x xor (x ushr 13)) * 1_274_126_177
        x = (x xor (x ushr 16)) * 1_103_515_245
        ((x ushr 8) and 1023) / 1023f
    }

    fun back(p: Pen, look: Look, fc: Forecast?, now: Long) {
        val w = p.w; val h = p.h
        val o = look.opacity * 255 / 100
        fun g(a: Long, b: Long) = Fill(argb(o, a.toInt()), argb(o, b.toInt()), 0f, 0f, w * .25f, h)
        when (look.bg) {
            "tmavy" -> p.rect(0f, 0f, w, h, R, g(0x10182A, 0x0B111D))
            "svetly" -> p.rect(0f, 0f, w, h, R, g(0xFFFFFF, 0xEEF3F8))
            "sklo" -> p.rect(0f, 0f, w, h, R, Fill(argb(o * 42 / 100, 0x0D1014)))
            "barva" -> p.rect(0f, 0f, w, h, R, Fill(argb(o, mix(look.accent, c(0), .22f)), argb(o, mix(look.accent2, c(0), .38f)), 0f, 0f, w, h))
            else -> {
                val hour = Weather.local(now).second
                val night = fc?.icon == "moon" || hour < 6 || hour >= 20
                val ic = fc?.icon ?: "partly"
                p.rect(0f, 0f, w, h, R, when (ic) {
                    "sun", "moon" -> if (night) g(0x0F1B3D, 0x2B3A6B) else g(0x1E73C9, 0x6DB6EC)
                    "partly" -> if (night) g(0x141F3F, 0x3A4668) else g(0x2C76BE, 0x86B4D8)
                    "rain", "sleet" -> if (night) g(0x141C2A, 0x35445A) else g(0x3A4D63, 0x6C8399)
                    "snow" -> if (night) g(0x1C2740, 0x4F607C) else g(0x5A7391, 0x9FB3C8)
                    "storm" -> g(0x1E1B33, 0x4B4568)
                    "fog" -> if (night) g(0x272D36, 0x4F5760) else g(0x6F7A85, 0xA3ABB3)
                    else -> if (night) g(0x1D242E, 0x46505C) else g(0x4E5A68, 0x8A95A1)
                })
                p.clip(0f, 0f, w, h, R) {
                    if (night && ic in setOf("sun", "moon", "partly")) for (i in 0 until 46) p.circle(rnd(i, 1) * w, rnd(i, 2) * h * .8f, .5f + rnd(i, 3) * .7f, Fill(argb((90 + rnd(i, 4) * 150).toInt() * o / 255, 0xFFFFFF)))
                    if (ic !in setOf("sun", "moon")) for (i in 0 until 7) {
                        val r = h * (.28f + rnd(i, 5) * .3f)
                        val cx = rnd(i, 6) * w; val cy = h * (.05f + rnd(i, 7) * .9f)
                        for (k in 0 until 9) { val t = 1 - k / 10f; p.rect(cx - r * 2.2f * t, cy - r * .32f * t, r * 4.4f * t, r * .64f * t, r * .32f * t, Fill(argb(5 * o / 255, 0xFFFFFF))) }
                    }
                    if (ic == "rain" || ic == "sleet" || ic == "storm") for (i in 0 until 60) { val x = rnd(i, 8) * w * 1.1f; val y = rnd(i, 9) * h; p.line(x, y, x - 3f, y + 10f, .8f, argb(34, 0xFFFFFF)) }
                    if (ic == "snow" || ic == "sleet") for (i in 0 until 50) p.circle(rnd(i, 10) * w, rnd(i, 11) * h, .8f + rnd(i, 12) * 1.3f, Fill(argb(70, 0xFFFFFF)))
                }
            }
        }
    }

    // ============================================================ části počasí
    private fun col(name: String, l: Look, p: Pen, x: Float, y: Float, w: Float, d: Day, s: Float) {
        p.text(name, x + w / 2, y + 13 * s, 14 * s, l.text, false, 1, l.shadow)
        icon(p, d.icon, x + w / 2 - 16 * s, y + 18 * s, 32 * s)
        val hi = deg(d.hi); val lo = deg(d.lo)
        val a = p.measure(hi, 17 * s, true); val b = p.measure(lo, 12 * s)
        val x0 = x + (w - a - b - 2) / 2
        p.text(hi, x0, y + 68 * s, 17 * s, l.text, true, 0, l.shadow)
        p.text(lo, x0 + a + 2, y + 68 * s, 12 * s, l.dim, false, 0, l.shadow)
    }

    private fun days(p: Pen, l: Look, d: WData, x: Float, y: Float, w: Float, h: Float, from: Int, most: Int) {
        val f = d.fc ?: return
        val s = min(1.25f, h / 72f)
        val n = min(most, min(f.days.size - from, (w / (46 * s)).toInt()))
        if (n > 0) for (i in 0 until n) f.days[from + i].let { col(dayShort(it.d), l, p, x + i * w / n, y + (h - 72 * s) / 2, w / n, it, s) }
    }

    fun chart(p: Pen, l: Look, hs: List<Hour>, x: Float, y: Float, w: Float, h: Float) {
        val n = min(hs.size, max(4, (w / 40).toInt()))
        if (n < 2) return
        val step = w / n
        val v = hs.take(n)
        val lo = v.minOf { it.t }; val hi = v.maxOf { it.t }
        val top = y + (if (h > 74) 40 else 16); val bot = y + h - 18
        val pts = FloatArray(n * 2)
        v.forEachIndexed { i, q -> pts[i * 2] = x + (i + .5f) * step; pts[i * 2 + 1] = bot - 4 - (q.t - lo).toFloat() / max(1, hi - lo) * (bot - 4 - top) }
        val mx = max(2.0, v.maxOf { it.mm })
        v.forEachIndexed { i, q -> if (q.mm > 0) { val k = max(2.5f, (q.mm / mx).toFloat() * (bot - top) * .8f); p.rect(x + i * step + step * .28f, bot - k, step * .44f, k, 2.5f, Fill(argb(150, 0x4FB6F7))) } }
        val sm = FloatArray((n - 1) * 20 + 2)
        for (i in 0 until n - 1) for (k in 0 until 10) { val t = k / 10f; val e = t * t * (3 - 2 * t); sm[(i * 10 + k) * 2] = pts[i * 2] + step * t; sm[(i * 10 + k) * 2 + 1] = pts[i * 2 + 1] + (pts[i * 2 + 3] - pts[i * 2 + 1]) * e }
        sm[sm.size - 2] = pts[n * 2 - 2]; sm[sm.size - 1] = pts[n * 2 - 1]
        val area = sm + floatArrayOf(pts[n * 2 - 2], bot, pts[0], bot)
        val line = if (l.light) l.accent else -1
        p.poly(area, Fill(argb(60, line), argb(0, line), 0f, top, 0f, bot))
        p.poly(sm, null, 2f, line)
        v.forEachIndexed { i, q ->
            val cx = pts[i * 2]
            if (h > 74) icon(p, q.icon, cx - 11, y, 22f)
            p.text(deg(q.t), cx, pts[i * 2 + 1] - 6, 12f, l.text, true, 1, l.shadow)
            p.text("${Weather.local(q.h).second}", cx, y + h - 4, 11f, l.dim, false, 1, l.shadow)
        }
    }

    private fun nowRow(p: Pen, l: Look, d: WData, x: Float, y: Float, w: Float, s: Float, extra: Boolean) {
        val f = d.fc ?: return
        icon(p, f.icon, x, y, 48 * s)
        val t = deg(f.t)
        p.text(t, x + 52 * s, y + 36 * s, 38 * s, l.text, false, 0, l.shadow)
        val tx = x + 52 * s + p.measure(t, 38 * s) + 8 * s
        val right = if (extra) 62 * s else 0f
        p.text(cut(p, d.city, w - (tx - x) - right, 14.5f * s, true), tx, y + 20 * s, 14.5f * s, l.text, true, 0, l.shadow)
        val a = d.alerts.firstOrNull()
        val sub = a?.event ?: f.text.ifEmpty { "teď" }.replaceFirstChar { it.uppercase() }
        if (a != null) warn(p, tx, y + 26 * s, 13 * s, a.level)
        p.text(cut(p, sub, w - (tx - x) - right - if (a != null) 17 * s else 0f, 13.5f * s), tx + if (a != null) 17 * s else 0f, y + 38 * s, 13.5f * s, if (a != null && l.bg == "tmavy") LEVEL.getValue(a.level) else if (a != null) l.text else l.dim, a != null, 0, l.shadow)
        if (extra) {
            f.feels?.let { p.text("pocit ${deg(it)}", x + w, y + 20 * s, 12.5f * s, l.dim, false, 2, l.shadow) }
            f.wind?.let { p.text("vítr $it m/s", x + w, y + 38 * s, 12.5f * s, l.dim, false, 2, l.shadow) }
        }
    }

    val LEVEL = mapOf(2 to c(0xFACC15), 3 to c(0xFB923C), 4 to c(0xF87171))
    fun warn(p: Pen, x: Float, y: Float, s: Float, level: Int) {
        p.poly(floatArrayOf(x + s / 2, y, x + s, y + s * .92f, x, y + s * .92f), Fill(LEVEL[level] ?: LEVEL.getValue(2)))
        p.line(x + s / 2, y + s * .34f, x + s / 2, y + s * .6f, s * .1f, c(0x201000)); p.circle(x + s / 2, y + s * .76f, s * .06f, Fill(c(0x201000)))
    }

    private fun bars(p: Pen, l: Look, d: WData, x: Float, y: Float, w: Float, h: Float) {
        val f = d.fc ?: return
        val n = min(f.days.size, min(10, (h / 21).toInt()))
        if (n < 1) return
        val v = f.days.take(n)
        val lo = v.minOf { it.lo }; val hi = v.maxOf { it.hi }
        val rh = h / n
        v.forEachIndexed { i, q ->
            val b = y + i * rh + rh / 2 + 4.6f
            p.text(if (i == 0) "Dnes" else if (w > 230) LONG[LocalDate.parse(q.d).dayOfWeek.value - 1] else dayShort(q.d), x, b, 13f, l.text, i == 0, 0, l.shadow)
            val s = min(24f, rh)
            val ix = x + if (w > 230) 70 else 40
            icon(p, q.icon, ix, y + i * rh + (rh - s) / 2, s)
            if (q.mm > 0 && w > 200) p.text(mm(q.mm) + " mm", ix + 30, b, 11f, if (l.light) c(0x0284C7) else if (l.bg == "tmavy") c(0x7CC7FA) else c(0xE2F3FF), false, 0, l.shadow)
            val bx = ix + if (w > 200) 92 else 52
            val bw = x + w - 32 - bx
            p.text(deg(q.lo), bx - 6, b, 12.5f, l.dim, false, 2, l.shadow)
            if (bw > 10) {
                val r = max(1, hi - lo).toFloat()
                p.rect(bx, b - 7, bw, 5f, 2.5f, Fill(l.hair))
                val a = bx + (q.lo - lo) / r * bw; val e = bx + (q.hi - lo) / r * bw
                p.rect(a, b - 7, max(5f, e - a), 5f, 2.5f, Fill(tone(q.lo), tone(q.hi), a, 0f, max(a + 5, e), 0f))
            }
            p.text(deg(q.hi), x + w, b, 13f, l.text, true, 2, l.shadow)
        }
    }

    private val HEAT = listOf(-15 to c(0x818CF8), 0 to c(0x38BDF8), 10 to c(0x34D399), 20 to c(0xFBBF24), 32 to c(0xF97316))
    fun tone(t: Int): Int {
        if (t <= HEAT[0].first) return HEAT[0].second
        for ((a, b) in HEAT.zipWithNext()) if (t <= b.first) return mix(a.second, b.second, (t - a.first).toFloat() / (b.first - a.first))
        return HEAT.last().second
    }

    fun refresh(p: Pen, x: Float, y: Float, s: Float, col: Int) {
        val r = s * .36f
        val pts = FloatArray(50) { i -> val a = Math.toRadians(-20.0 + 300.0 * (i / 2) / 24); (if (i % 2 == 0) x + s / 2 + r * cos(a) else y + s / 2 + r * sin(a)).toFloat() }
        p.poly(pts, null, s * .095f, col)
        // šipka ve směru oblouku
        val a = Math.toRadians(280.0); val ex = pts[48]; val ey = pts[49]
        val tx = -sin(a).toFloat() * s; val ty = cos(a).toFloat() * s; val nx = cos(a).toFloat() * s; val ny = sin(a).toFloat() * s
        p.poly(floatArrayOf(ex + tx * .27f, ey + ty * .27f, ex + nx * .19f, ey + ny * .19f, ex - nx * .19f, ey - ny * .19f), Fill(col))
    }

    private fun empty(p: Pen, l: Look, s: String) = wrap(p, s, p.w - 40, 14f, 3).let { v -> v.forEachIndexed { i, t -> p.text(t, p.w / 2, p.h / 2 + 5 + (i - (v.size - 1) / 2f) * 19, 14f, l.text, false, 1, l.shadow) } }

    // ============================================================ vítr, slunce a měsíc
    /** Měsíc při úhlu fáze a (0 nov, 90 první čtvrť, 180 úplněk), jak ho vidíme od nás. */
    fun moon(p: Pen, x: Float, y: Float, r: Float, a: Int) {
        p.circle(x, y, r, Fill(c(0x3B4252)))
        val s = if (a < 180) r else -r
        val k = cos(a * PI / 180)
        p.poly(FloatArray(164) { i ->
            val n = i / 2; val t = if (n <= 40) -PI / 2 + PI * n / 40 else PI / 2 - PI * (n - 41) / 40
            (if (i % 2 == 0) x + s * (if (n <= 40) 1.0 else k) * cos(t) else y + r * sin(t)).toFloat()
        }, Fill(c(0xF1F0E4)))
    }

    /** Dráha slunce nad obzorem s dnešní polohou. */
    fun sunPath(p: Pen, l: Look, up: Long, down: Long, now: Long, x: Float, y: Float, w: Float, h: Float) {
        val low = y + h - 4; val top = h - 22
        fun at(k: Double) = (x + 14 + k * (w - 28)).toFloat() to (low - sin(PI * k) * top).toFloat()
        for (i in 0 until 40 step 2) { val (a, b) = at(i / 40.0); val (e, f) = at((i + 1) / 40.0); p.line(a, b, e, f, 1.8f, 0xC0FBBF24.toInt()) }
        p.line(x, low, x + w, low, 1.2f, l.hair)
        val k = (now - up).toDouble() / (down - up)
        if (k in 0.0..1.0) { val (a, b) = at(k); p.circle(a, b, 13f, Fill(0x40FBBF24)); p.circle(a, b, 8.5f, Fill(c(0xFBBF24))) }
    }

    /** Šipka ukazuje, kam vítr fouká. */
    fun arrow(p: Pen, x: Float, y: Float, s: Float, dir: Long, col: Int) {
        val t = (dir + 180) * PI / 180
        fun at(a: Float, b: Float) = (x + a * cos(t) - b * sin(t)).toFloat() to (y + a * sin(t) + b * cos(t)).toFloat()
        val (hx, hy) = at(0f, -s)
        for ((a, b) in listOf(0f to s, -s * .6f to -s * .3f, s * .6f to -s * .3f)) { val (q, w) = at(a, b); p.line(hx, hy, q, w, 1.8f, col) }
    }

    /** Pravděpodobnost srážek jako sloupce, pod nimi směr a rychlost větru. */
    fun windChart(p: Pen, l: Look, hours: List<*>, x: Float, y: Float, w: Float) {
        val s = w / hours.size
        hours.forEachIndexed { i, q ->
            q as Map<*, *>
            val m = x + i * s + s / 2; val v = (q["p"] as? Long ?: 0) / 100f
            p.rect(m - s * .28f, y + 15, s * .56f, 42f, 4f, Fill(0x3338BDF8))
            if (v > .02f) p.rect(m - s * .28f, y + 57 - 42 * v, s * .56f, 42 * v, min(4f, 21 * v), Fill(c(0x38BDF8)))
            (q["p"] as? Long)?.let { p.text("$it %", m, y + 10, 10f, l.dim, false, 1) }
            (q["w"] as? Long)?.let { b ->
                (q["dir"] as? Long)?.let { arrow(p, m, y + 72, 6f, it, mix(c(0x2DD4BF), c(0xF87171), (((q["g"] as? Long ?: b) - 6) / 14f).coerceIn(0f, 1f))) }
                p.text("$b", m, y + 95, 12f, l.text, true, 1)
            }
            p.text("${Weather.local(q["h"] as Long).second}", m, y + 110, 10.5f, l.dim, false, 1)
        }
    }

    /** Údaje pro widget s podrobnostmi: nadpis a hodnota. */
    private fun facts(d: WData): List<Triple<String, String, String>> {
        val m = d.more
        val hs = (m?.get("hours") as? List<*>).orEmpty().map { it as Map<*, *> }
        val h = hs.lastOrNull { (it["h"] as Long) <= d.now } ?: hs.firstOrNull()
        val day = (m?.get("days") as? List<*>).orEmpty().map { it as Map<*, *> }.firstOrNull { it["d"] == Weather.local(d.now).first }
        val air = (m?.get("air") as? Map<*, *>)?.get("aqi") as? Long
        val bio = ((m?.get("bio") as? Map<*, *>)?.get("level") as? Long)?.toInt()
        val sun = d.home?.let { Weather.sun(Weather.local(d.now).first, it.first, it.second) }
        fun hm(t: Long) = Instant.ofEpochMilli(t).atZone(Weather.PRAGUE).let { "%d:%02d".format(it.hour, it.minute) }
        return listOf(Triple("vitr", "Vítr", h?.get("w")?.let { "$it m/s" } ?: d.fc?.wind?.let { "$it m/s" } ?: "–"), Triple("dest", "Srážky", day?.get("p")?.let { "$it %" } ?: "–"),
            Triple("vzduch", "Ovzduší", air?.let { Weather.aqiName(it.toInt()) } ?: "–"), Triple("slunce", "Slunce", sun?.let { "${hm(it.first)}–${hm(it.second)}" } ?: "–"),
            Triple("mesic", "Měsíc", "${Weather.moon(d.now).lit} %"), Triple("bio", "Biozátěž", bio?.let { Weather.BIO[it] } ?: "–"))
    }

    private fun detail(p: Pen, l: Look, d: WData, y0: Float) {
        val hs = (d.more?.get("hours") as? List<*>).orEmpty().map { it as Map<*, *> }
        val wide = p.w > 300
        val a = d.alerts.firstOrNull()
        var y = y0
        if (a != null && p.h - y > 130) {
            p.rect(12f, y, p.w - 24, 26f, 9f, Fill(if (l.light) argb(60, LEVEL.getValue(a.level)) else 0x55000000)); warn(p, 20f, y + 6, 14f, a.level)
            p.text(cut(p, a.text.ifEmpty { a.event }, p.w - 62, 11.5f), 40f, y + 17.5f, 11.5f, l.text, false, 0, l.shadow); y += 32
        }
        val cols = if (wide) 3 else 2; val rows = 6 / cols
        val cw = (p.w - 24) / cols; val ch = min(64f, (p.h - y - 8) / rows)
        val gap = (p.h - y - 8 - ch * rows) / 2
        facts(d).forEachIndexed { i, (k, n, x) ->
            val cx = 12 + i % cols * cw; val cy = y + gap + i / cols * ch
            val s = min(26f, ch - 14); val m = cy + ch / 2; val q = cx + 6 + s / 2
            when (k) {
                "vitr" -> { p.circle(q, m, s / 2, Fill(if (l.light) 0x1A000000 else 0x33FFFFFF)); arrow(p, q, m, s * .3f, (hs.lastOrNull { (it["h"] as Long) <= d.now } ?: hs.firstOrNull())?.get("dir") as? Long ?: 270, l.text) }
                "dest" -> icon(p, "rain", q - s / 2, m - s / 2, s)
                "slunce" -> icon(p, "sun", q - s / 2, m - s / 2, s)
                "mesic" -> moon(p, q, m, s / 2 - 1, Weather.moon(d.now).a)
                "vzduch" -> { val v = ((d.more?.get("air") as? Map<*, *>)?.get("aqi") as? Long ?: 0).toInt(); p.circle(q, m, s / 2 - 1, Fill(c(if (v <= 20) 0x34D399 else if (v <= 40) 0xA3E635 else if (v <= 60) 0xFACC15 else if (v <= 80) 0xFB923C else 0xEF4444))) }
                else -> { val v = ((d.more?.get("bio") as? Map<*, *>)?.get("level") as? Long ?: 0).toInt(); for (z in 0..2) { val bh = s * (.35f + z * .28f); p.rect(q - s / 2 + 1 + z * s / 3, m + s / 2 - bh, s / 3 - 3, bh, 2f, Fill(if (z <= v) c(listOf(0x34D399, 0xFACC15, 0xEF4444)[v].toLong()) else if (l.light) 0x22000000 else 0x40FFFFFF)) } }
            }
            val tw = cw - s - 18
            p.text(cut(p, n, tw, 11f), cx + s + 13, m - 3, 11f, l.dim, false, 0, l.shadow)
            p.text(cut(p, x, tw, min(14f, 14f * tw / max(1f, p.measure(x, 14f, true))), true), cx + s + 13, m + 13, min(14f, 14f * tw / max(1f, p.measure(x, 14f, true))), l.text, true, 0, l.shadow)
        }
    }

    // ============================================================ radar
    /** Výřez radaru pro plochu w × h: levý horní roh a měřítko (dp na bod radaru). */
    fun view(w: Float, h: Float, home: Pair<Double, Double>?, zoom: Int): FloatArray {
        val at = home?.takeIf { zoom > 1 }?.let { Weather.pixel(it.first, it.second) }
        // bod radaru je zhruba kilometr
        val side = if (zoom == 2) 240f else if (zoom == 3) 130f else 60f
        val (cx, cy, bw, bh) = if (at != null) floatArrayOf(at.first.toFloat(), at.second.toFloat(), side, side)
            else if (zoom == 0) floatArrayOf(Weather.RW / 2f, Weather.RH / 2f, Weather.RW.toFloat(), Weather.RH.toFloat()) else floatArrayOf(301f, 184f, 500f, 296f)
        // nikdy neukázat prázdné okraje mimo data a mimo stažený výřez mapy
        val k = max(max(min(w / bw, h / bh), max(w / Weather.RW, h / Weather.RH)), if (at != null) max(w / (2 * bw), h / (1.5f * bh)) else 0f)
        fun fit(c: Float, len: Float, all: Float) = if (len >= all) (all - len) / 2 else (c - len / 2).coerceIn(0f, all - len)
        return floatArrayOf(fit(cx, w / k, Weather.RW.toFloat()), fit(cy, h / k, Weather.RH.toFloat()), k)
    }

    private val LANDS = listOf(Triple("ČESKO", 49.62, 15.2), Triple("SLOVENSKO", 48.68, 18.75), Triple("RAKOUSKO", 48.28, 14.9), Triple("NĚMECKO", 50.95, 12.1), Triple("POLSKO", 51.15, 17.3))

    /** Spodek radaru: podklad a hranice. */
    fun mapBase(p: Pen, l: Look, d: WData, zoom: Int) {
        val o = l.opacity * 255 / 100
        val v = view(p.w, p.h, d.home, zoom)
        d.base?.let { b ->
            val see = if (l.bg == "sklo") .5f else 1f
            p.clip(0f, 0f, p.w, p.h, R) { p.stretch(b.img, (b.x - v[0]) * v[2], (b.y - v[1]) * v[2], b.w * v[2], b.h * v[2], see * l.opacity / 100f) }
            fun veil(a: Int, c: Int) = Fill(argb(a * l.opacity / 100, c))
            // mapu i snímky trochu zesvětlit, ať vyniknou srážky; podklad ji ztmaví, vybělí, nebo obarví
            p.rect(0f, 0f, p.w, p.h, R, when (l.bg) {
                "tmavy" -> veil(if (b.kind == "mapa") 165 else 110, 0x0B1017)
                "svetly" -> veil(150, 0xFFFFFF)
                "sklo" -> veil(20, 0xFFFFFF)
                "barva" -> Fill(argb(130 * l.opacity / 100, l.accent), argb(130 * l.opacity / 100, l.accent2), 0f, 0f, p.w, p.h)
                else -> veil(if (b.kind == "mapa") 70 else 24, 0xFFFFFF)
            })
            return
        }
        val seda = d.style == "seda"
        p.rect(0f, 0f, p.w, p.h, R, when (l.bg) {
            "svetly" -> Fill(argb(o, if (seda) 0xC6CBD1 else 0xE6ECF2))
            "sklo" -> Fill(argb(o * 55 / 100, if (seda) 0x73777C else 0x2A313A))
            "tmavy" -> Fill(argb(o, if (seda) 0x44484E else 0x0D121A))
            "barva" -> (if (seda) 0xFF73777C.toInt() else 0xFF141B26.toInt()).let { g -> Fill(argb(o, mix(l.accent, g, .45f)), argb(o, mix(l.accent2, g, .45f)), 0f, 0f, p.w, p.h) }
            else -> Fill(argb(o, if (seda) 0x73777C else 0x141B26))
        })
        val m = d.map ?: return
        p.clip(0f, 0f, p.w, p.h, R) { for (q in m.regions) p.poly(shift(q, v), null, .7f, if (d.style == "seda") 0x2E000000 else if (l.light) 0x40000000 else 0x40FFFFFF) }
    }

    private fun shift(q: FloatArray, v: FloatArray) = FloatArray(q.size) { i -> (q[i] - v[i % 2]) * v[2] }

    fun mapFrame(p: Pen, img: Any, d: WData, zoom: Int) {
        val v = view(p.w, p.h, d.home, zoom)
        p.clip(0f, 0f, p.w, p.h, R) { p.stretch(img, -v[0] * v[2], -v[1] * v[2], Weather.RW * v[2], Weather.RH * v[2], .85f) }
    }

    /** Bílý okraj tmavých popisků, aby byly čitelné i přes srážky. */
    private fun halo(p: Pen, l: Look, s: String, x: Float, y: Float, size: Float, bold: Boolean) { if (l.light) for ((a, b) in listOf(-1f to 0f, 1f to 0f, 0f to -1f, 0f to 1f)) p.text(s, x + a * .9f, y + b * .9f, size, 0xD0FFFFFF.toInt(), bold) }

    /** Vrch radaru: státní hranice, města a poloha. */
    fun mapTop(p: Pen, l: Look, d: WData, zoom: Int) {
        val m = d.map ?: return
        val near = zoom > 1 && d.home != null
        val v = view(p.w, p.h, d.home, zoom)
        val map = d.base?.kind == "mapa"
        val grey = d.base == null && d.style == "seda"
        val ink = if (l.light) c(0x1F2937) else -1
        val boxes = ArrayList<FloatArray>()
        d.home?.let { h -> Weather.pixel(h.first, h.second).let { (x, y) -> val a = (x.toFloat() - v[0]) * v[2]; val b = (y.toFloat() - v[1]) * v[2]; boxes += floatArrayOf(a - 7, b - 7, a + 7, b + 7) } }
        // popisky se nesmějí překrývat, ani lézt pod čas a přes okraj
        boxes += floatArrayOf(p.w - 135, p.h - 42, p.w, p.h)
        if (d.base != null) boxes += floatArrayOf(0f, 0f, 190f, 18f)
        fun free(x: Float, y: Float, w: Float, h: Float): Boolean {
            if (x < 3 || y < 3 || x + w > p.w - 3 || y + h > p.h - 3 || boxes.any { x < it[2] && x + w > it[0] && y < it[3] && y + h > it[1] }) return false
            boxes += floatArrayOf(x, y, x + w, y + h)
            return true
        }
        p.clip(0f, 0f, p.w, p.h, R) {
            if (!map) for (q in m.states) p.poly(shift(q, v), null, 1.1f, if (grey) 0xC8303337.toInt() else argb(200, ink))
            if (grey && !near) for ((n, la, lo) in LANDS) {
                val (x, y) = Weather.pixel(la, lo); val z = if (p.w < 220) 10f else 13f; val tw = p.measure(n, z)
                val a = (x.toFloat() - v[0]) * v[2] - tw / 2; val b = (y.toFloat() - v[1]) * v[2]
                if (free(a, b - z, tw, z + 3)) halo(p, l, n, a, b, z, false); p.text(n, a, b, z, argb(200, ink))
            }
            var left = if (near) 14 else 99
            if (!map) for ((n, x, y) in if (near) m.cities + m.towns else m.cities) {
                if (left == 0) break
                val a = (x - v[0]) * v[2]; val b = (y - v[1]) * v[2]
                val tw = p.measure(n, 10.5f, d.base != null)
                if (!free(a - 2, b - 7, tw + 8, 13f)) continue
                left--
                p.circle(a, b, 1.6f, Fill(ink)); halo(p, l, n, a + 4, b + 4, 10.5f, d.base != null); p.text(n, a + 4, b + 4, 10.5f, argb(235, ink), d.base != null, 0, ink == -1)
            }
            d.home?.let { h -> Weather.pixel(h.first, h.second).let { (x, y) -> val a = (x.toFloat() - v[0]) * v[2]; val b = (y.toFloat() - v[1]) * v[2]; p.circle(a, b, 5.5f, Fill(-1)); p.circle(a, b, 3.8f, Fill(c(0xEF4444))) } }
            d.base?.let { b ->
                val s = if (b.kind == "mapa") "© OpenStreetMap contributors" else "Sentinel-2 cloudless 2017, EOX"
                val z = if (p.w < 220) 7f else 8.5f
                p.rect(0f, 0f, p.measure(s, z) + 26, z + 7, 0f, Fill(if (map) 0xA6FFFFFF.toInt() else 0x66000000)); p.text(s, 20f, z + 2.5f, z, if (map) c(0x333333) else -1)
            }
        }
    }

    fun chip(p: Pen, s: String, right: Float, y: Float, future: Boolean, play: Int) {
        val w = p.measure(s, 13f, true) + 20 + if (play > 0) 18 else 0
        p.rect(right - w, y, w, 26f, 13f, Fill(if (future) argb(235, 0xEA580C) else argb(190, 0x15181D)))
        if (play == 1) for (i in 0..1) p.rect(right - w + 10 + i * 6, y + 7.5f, 3.4f, 11f, 1f, Fill(-1))
        if (play == 2) p.poly(floatArrayOf(right - w + 10, y + 7, right - w + 20, y + 13, right - w + 10, y + 19), Fill(-1))
        p.text(s, right - 10, y + 17.6f, 13f, -1, true, 2)
    }

    // ============================================================ zprávy
    private val TILES = mapOf("cesko" to (0x3B82F6 to 0x1D4ED8), "slovensko" to (0x0EA5E9 to 0x4F46E5), "svet" to (0x06B6D4 to 0x0369A1), "ekonomika" to (0x22C55E to 0x0F766E), "sport" to (0xF97316 to 0xDC2626),
        "tech" to (0x8B5CF6 to 0x4338CA), "veda" to (0xA855F7 to 0x7E22CE), "kultura" to (0xEC4899 to 0x9D174D), "zdravi" to (0xF43F5E to 0x9F1239), "auto" to (0x64748B to 0x1E293B), "magazin" to (0xF59E0B to 0xB45309),
        "nazory" to (0x14B8A6 to 0x155E75), "region" to (0x84CC16 to 0x3F6212))
    fun tile(cat: String) = (TILES[cat] ?: (0x14B8A6 to 0x0EA5E9)).let { (0xFF shl 24 or it.first) to (0xFF shl 24 or it.second) }

    private fun photo(p: Pen, i: Item, x: Float, y: Float, w: Float, h: Float, r: Float) {
        if (i.image != null) return p.image(i.image, x, y, w, h, r)
        val (a, b) = tile(i.cat)
        p.rect(x, y, w, h, r, Fill(mix(a, c(0), .15f), mix(b, c(0), .15f), x, y, x + w, y + h))
        // znak novin
        val s = min(w, h) * .4f; val a0 = x + (w - s * 1.2f) / 2; val b0 = y + (min(h, w * .7f) - s) / 2
        p.rect(a0, b0, s * 1.2f, s, s * .12f, Fill(0x66FFFFFF)); p.rect(a0 + s * .14f, b0 + s * .16f, s * .92f, s * .16f, 1f, Fill(argb(150, b)))
        p.rect(a0 + s * .14f, b0 + s * .44f, s * .4f, s * .38f, 1f, Fill(argb(150, b))); for (k in 0..1) p.rect(a0 + s * .64f, b0 + s * (.46f + k * .2f), s * .42f, s * .1f, 1f, Fill(argb(150, b)))
    }

    fun star(p: Pen, cx: Float, cy: Float, r: Float, col: Int) =
        p.poly(FloatArray(20) { i -> val t = -PI / 2 + (i / 2) * PI / 5; val q = if (i / 2 % 2 == 0) r else r * .45f; (if (i % 2 == 0) cx + q * cos(t) else cy + q * sin(t)).toFloat() }, Fill(col))

    /** Zdroj s hvězdičkami a čas. */
    private fun meta(p: Pen, i: Item, src: Boolean, x: Float, base: Float, w: Float, size: Float, col: Int, shadow: Boolean) {
        val ago = i.ago
        if (!src) return p.text(cut(p, ago, w, size), x, base, size, col, false, 0, shadow)
        val st = if (i.stars.isEmpty()) 0f else size * 1.55f + p.measure(i.stars, size)
        val tail = "  ·  $ago"
        val n = cut(p, i.source, w - st - p.measure(tail, size), size)
        p.text(n, x, base, size, col, false, 0, shadow)
        var a = x + p.measure(n, size)
        if (st > 0) { star(p, a + size * .95f, base - size * .36f, size * .46f, if (i.stars == "1") LEVEL.getValue(4) else c(0xF5B301)); p.text(i.stars, a + size * 1.55f, base, size, col, false, 0, shadow); a += st }
        p.text(tail, a, base, size, col, false, 0, shadow)
    }

    const val ROW = 78f
    const val LINE = 48f

    /** Řádek posuvného seznamu: fotka vlevo, titulek na tři řádky, zdroj a čas. */
    fun row(p: Pen, l: Look, i: Item) {
        val x = 16f
        val iw = if (p.w < 300) 64f else 92f
        photo(p, i, x, 7f, iw, ROW - 14, 7f)
        val tx = x + iw + 12; val tw = p.w - tx - 14
        val t = wrap(p, i.title, tw, 14f, 3, true)
        val y = if (t.size == 3) 5f else 9f
        p.lines(t, tx, y, 14f, 17.2f, l.text, true, l.shadow)
        meta(p, i, true, tx, y + t.size * 17.2f + 11.5f, tw, 11.5f, l.dim, l.shadow)
    }

    fun line(p: Pen, l: Look, i: Item) {
        p.rect(16f, 10f, 3f, LINE - 20, 1.5f, Fill(tile(i.cat).first))
        p.text(cut(p, i.title, p.w - 42, 14f, true), 27f, 21f, 14f, l.text, true, 0, l.shadow)
        meta(p, i, true, 27f, 37f, p.w - 42, 11.5f, l.dim, l.shadow)
        p.line(27f, LINE - .5f, p.w - 16, LINE - .5f, .6f, l.hair)
    }

    /** Značka aplikace v rohu. */
    private fun mark(p: Pen, l: Look, right: Float, y: Float, sport: Boolean) {
        val s = 24f; val x = right - s
        if (sport) {
            val (a, b) = tile("sport"); val q = x + 12; val z = y + 12
            p.rect(x, y, s, s, 7f, Fill(a, b, x, y, x + s, y + s)); p.circle(q, z, 8f, Fill(-1))
            fun at(i: Int, r: Float) = (-PI / 2 + i * 2 * PI / 5).let { (q + r * cos(it)).toFloat() to (z + r * sin(it)).toFloat() }
            p.poly(FloatArray(10) { i -> at(i / 2, 3.1f).let { if (i % 2 == 0) it.first else it.second } }, Fill(b))
            for (i in 0..4) { val (x1, y1) = at(i, 3f); val (x2, y2) = at(i, 7.4f); p.line(x1, y1, x2, y2, 1.1f, b) }
            return
        }
        p.rect(x, y, s, s, 7f, Fill(l.accent, l.accent2, x, y, x + s, y + s))
        p.rect(x + 5.5f, y + 4f, 13f, 9f, 1.4f, Fill(-1)); p.rect(x + 7.2f, y + 5.8f, 9.6f, 1.5f, .5f, Fill(l.accent)); p.rect(x + 7.2f, y + 8.6f, 4f, 3f, .5f, Fill(l.accent)); p.rect(x + 12.4f, y + 8.8f, 4.4f, 1f, .5f, Fill(l.accent))
        p.poly(floatArrayOf(x + 3.5f, y + 14.6f, x + 20.5f, y + 14.6f, x + 20.5f, y + 16f, x + 15.4f, y + 18.4f, x + 17.6f, y + 20.6f, x + 7.6f, y + 20.6f, x + 10f, y + 18.4f, x + 5.6f, y + 17f), Fill(-1))
    }

    private fun story(p: Pen, i: Item, small: Boolean, layer: Int) {
        if (layer != TOP) {
            photo(p, i, 0f, 0f, p.w, p.h, R)
            p.rect(0f, 0f, p.w, p.h, R, Fill(0x14000000, 0xF0000000.toInt(), 0f, p.h * .18f, 0f, p.h))
        }
        if (layer == BACK) return
        val m = if (small) 12f else 18f
        val size = if (small) 13.5f else if (p.h < 150) 16f else 18.5f
        val t = wrap(p, i.title, p.w - 2 * m, size, if (small) 4 else 3, true)
        val foot = if (small) 24f else 40f
        p.lines(t, m, p.h - foot - t.size * size * 1.22f - 4, size, size * 1.22f, -1, true, true)
        if (!small) p.line(m, p.h - foot + 1, p.w - m, p.h - foot + 1, .7f, 0x55FFFFFF)
        meta(p, i, !small || p.w > 170, m, p.h - if (small) 11f else 15f, p.w - 2 * m - if (small) 0f else 60f, if (small) 11f else 13f, 0xEBFFFFFF.toInt(), true)
        if (!small) {
            for (k in 0..1) { val x = p.w - m - 38 + k * 28; val y = p.h - 20; val s = if (k == 0) -1 else 1; p.poly(floatArrayOf(x - 3.5f * s, y - 7, x + 3.5f * s, y, x - 3.5f * s, y + 7), null, 2.6f, -1) }
            if (i.more > 0) { val s = "+ " + Core.plural(i.more, "zdroj", "zdroje", "zdrojů"); val w = p.measure(s, 11.5f, true) + 18; p.rect(m, 14f, w, 22f, 11f, Fill(0x99000000.toInt())); p.text(s, m + w / 2, 29f, 11.5f, -1, true, 1) }
        }
    }

    // ============================================================ widgety
    /** Horní a dolní okraj místa pro posuvný seznam. */
    fun listArea(id: String): Pair<Float, Float> = if (id == "m_prehled") 118f to 36f else 50f to 36f

    /** Výška hodin; v rozložení widgetu je na jejich místě skutečné TextClock. */
    fun clock(id: String) = id == "w_hodiny" || id == "m_prehled"

    const val ALL = 0
    /** Jen podklad: ten se smí roztáhnout na skutečnou velikost widgetu. */
    const val BACK = 1
    /** Jen obsah na průhledném pozadí: ten se nesmí deformovat nikdy. */
    const val TOP = 2

    /** Nakreslí celý widget nebo jednu jeho vrstvu (u radaru podklad a vrch zvlášť, u seznamů bez řádků). */
    fun paint(id: String, p: Pen, l: Look, d: WData, layer: Int = ALL) {
        val w = p.w; val h = p.h
        if (id.startsWith("r_")) return
        val f = d.fc
        val i = d.items.getOrNull(d.index) ?: d.items.firstOrNull()
        if (id in setOf("n_velka", "n_mala") && i != null) return story(p, i, id == "n_mala", layer)
        if (layer != TOP) back(p, if (id.startsWith("n_") && l.bg == "obloha" && f == null) Look("tmavy", l.opacity, l.accent, l.accent2) else l, f, d.now)
        if (layer == BACK) return
        if (id.startsWith("w_") && f == null) return empty(p, l, if (d.city.isEmpty()) "Klepněte a vyberte město" else "Načítám počasí…")
        when (id) {
            "w_hodiny" -> {
                refresh(p, w - 38, 12f, 22f, l.text)
                val low = h < 190
                val y = if (low) 54f else 60f; val s = if (low) min(.85f, w / 320) else min(1.1f, w / 320)
                nowRow(p, l, d, 14f, y, w - 30, s, w > 280)
                val rest = h - y - 54 * s
                if (rest > 50) days(p, l, d, 6f, y + 52 * s, w - 12, rest - 2, 0, 7)
            }
            "m_prehled" -> {
                refresh(p, w - 38, 12f, 22f, l.text)
                nowRow(p, l, d, 14f, 58f, w - 30, 1f, w > 280)
                if (f == null) p.text(if (d.city.isEmpty()) "Klepněte a vyberte město pro počasí" else "Načítám počasí…", 16f, 88f, 14f, l.text, false, 0, l.shadow)
                p.rect(8f, 112f, w - 16, h - 112 - 32, 16f, Fill(if (l.light) 0x0D000000 else 0x40000000))
                p.text(d.updated, w / 2, h - 12, 12f, l.dim, false, 1, l.shadow)
                if (d.items.isEmpty()) p.text("Klepněte a zprávy se načtou", w / 2, 160f, 14f, l.text, false, 1, l.shadow)
            }
            "w_hodin" -> {
                val s = if (h < 120) .85f else 1f
                nowRow(p, l, d, 14f, 8f, w - 28, s, w > 280)
                chart(p, l, f!!.hours, 6f, 8 + 52 * s, w - 12, h - 14 - 52 * s)
            }
            "w_dny" -> { nowRow(p, l, d, 14f, 8f, w - 28, 1f, w > 280); p.line(16f, 62f, w - 16, 62f, .7f, l.hair); bars(p, l, d, 16f, 66f, w - 32, h - 74) }
            "w_velke" -> {
                var y = 8f
                nowRow(p, l, d, 14f, y, w - 28, 1.1f, w > 280); y += 60
                d.alerts.firstOrNull()?.takeIf { h > 260 }?.let { a ->
                    val c = LEVEL.getValue(a.level)
                    p.rect(12f, y, w - 24, 38f, 10f, Fill(if (l.light) argb(60, c) else 0x55000000)); warn(p, 21f, y + 11, 16f, a.level)
                    wrap(p, a.text.ifEmpty { a.event }, w - 24 - 46, 11.5f, 2).let { t -> p.lines(t, 45f, y + if (t.size > 1) 5f else 12f, 11.5f, 14f, l.text, false, l.shadow) }
                    y += 46
                }
                chart(p, l, f!!.hours, 6f, y, w - 12, 100f); y += 106
                p.line(16f, y, w - 16, y, .7f, l.hair)
                bars(p, l, d, 16f, y + 4, w - 32, h - y - 12)
            }
            "w_detail" -> { val s = if (h < 150) .85f else 1f; nowRow(p, l, d, 14f, 8f, w - 28, s, w > 280); p.line(16f, 12 + 50 * s, w - 16, 12 + 50 * s, .7f, l.hair); detail(p, l, d, 17 + 50 * s) }
            "w_radek" -> {
                val s = min(1f, h / 62)
                // dny jen tehdy, když vedle nich zbude místo na název
                val n = ((w - 24 - 60 * s - p.measure(deg(f!!.t), 38 * s) - 92 * s) / 46).toInt().coerceIn(0, 4)
                val dw = n * 46f
                nowRow(p, l, d, 10f, (h - 48 * s) / 2, w - 20 - dw, s, false)
                for (k in 0 until min(n, f.days.size - 1)) f.days[k + 1].let { q ->
                    val x = w - 8 - dw + k * 46
                    p.text(dayShort(q.d), x + 23, h / 2 - 15, 11f, l.dim, false, 1, l.shadow); icon(p, q.icon, x + 11, h / 2 - 13, 24f)
                    p.text("${deg(q.hi)} ${deg(q.lo)}", x + 23, h / 2 + 23, 11f, l.text, true, 1, l.shadow)
                }
            }
            "w_male" -> {
                val q = f!!.days[0]
                val a = d.alerts.firstOrNull()
                val low = h < 135
                val s = if (low) h / 120 else min(w / 150, 1.2f)
                val m = 14 * s
                val ic = if (low) 50 * s else if (h > w * 1.15f) 76 * s else 62 * s
                p.text(cut(p, d.city, w - 2 * m, 13.5f * s, true), m, 24 * s, 13.5f * s, l.text, true, 0, l.shadow)
                icon(p, f.icon, w - ic - 8 * s, if (low) 16 * s else 28 * s, ic)
                // ve vysokém widgetu je teplota pod ikonou, jinak vedle ní a zmenší se, aby se nepřekrývaly
                val tall = h > w * 1.15f
                val room = if (tall) w - 2 * m else w - ic - 8 * s - m
                val t = deg(f.t)
                val ts = min((if (low) 38f else 48f) * s, 48 * s * room / max(1f, p.measure(t, 48 * s)))
                p.text(t, m - 1, if (tall) max(142 * s, h - 66 * s) else if (low) 64 * s else 84 * s, ts, l.text, false, 0, l.shadow)
                if (a != null) warn(p, m, h - 44 * s, 13 * s, a.level)
                p.text(cut(p, a?.event ?: f.text.replaceFirstChar { it.uppercase() }, w - (if (a != null) 46 else 28) * s, 13 * s), (if (a != null) 32 else 14) * s, h - 33 * s, 13 * s, l.text, a != null, 0, l.shadow)
                p.text("${deg(q.hi)} / ${deg(q.lo)}", m, h - 14 * s, 13 * s, l.dim, false, 0, l.shadow)
            }
            "w_mini" -> {
                val t = deg(f!!.t)
                val s = min(min(h / 60, 1.8f), (w - 14) / (51 + p.measure(t, 32f)))
                val tw = p.measure(t, 32 * s)
                val x = (w - 46 * s - tw - 5) / 2
                icon(p, f.icon, x, h / 2 - 24 * s, 46 * s); p.text(t, x + 46 * s + 5, h / 2 + 11 * s, 32 * s, l.text, false, 0, l.shadow)
            }
            "n_seznam", "n_titulky" -> {
                p.text(cut(p, d.title, w - 70, 19f, true), 16f, 32f, 19f, l.text, true, 0, l.shadow)
                mark(p, l, w - 14, 13f, d.sport)
                p.line(0f, h - 35, w, h - 35, .7f, l.hair)
                p.text(d.updated, w / 2, h - 12, 13f, l.text, false, 1, l.shadow)
                refresh(p, w - 38, h - 28.5f, 22f, l.text)
                if (d.items.isEmpty()) empty(p, l, "Klepněte a zprávy se načtou")
            }
            else -> {
                if (i == null) return empty(p, l, "Klepněte a zprávy se načtou")
                val s = h - 16
                photo(p, i, 8f, 8f, s * 1.25f, s, 16f)
                val x = 8 + s * 1.25f + 11; val tw = w - x - 14
                val t = wrap(p, i.title, tw, 13.5f, if (h > 74) 3 else 2, true)
                val y = (h - t.size * 16.5f - 14) / 2
                p.lines(t, x, y - 1, 13.5f, 16.5f, l.text, true, l.shadow)
                meta(p, i, true, x, y + t.size * 16.5f + 10.5f, tw, 11.5f, l.dim, l.shadow)
            }
        }
    }

    /** Pruh pod radarem v kombinovaném widgetu. */
    fun strip(p: Pen, l: Look, d: WData, layer: Int = ALL) {
        if (layer != TOP) back(p, l, d.fc, d.now)
        if (layer == BACK) return
        if (d.fc == null) return empty(p, l, if (d.city.isEmpty()) "Klepněte a vyberte město" else "Načítám počasí…")
        nowRow(p, l, d, 12f, 6f, w = p.w - 26, s = .95f, extra = p.w > 280)
        if (p.h > 110) days(p, l, d, 4f, 54f, p.w - 8, p.h - 58, 0, 7)
    }

    fun date(now: Long): String = Instant.ofEpochMilli(now).atZone(Weather.PRAGUE).let { "${DAYS[it.dayOfWeek.value - 1].lowercase()} ${it.dayOfMonth}. ${MON[it.monthValue - 1]}" }
}
