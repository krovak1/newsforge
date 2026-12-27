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
    /** Místo, které zabírá ikona nebo fotka; využívá ho jen zkouška překryvů. */
    fun zone(name: String, x: Float, y: Float, w: Float, h: Float) {}
}

/** Část plochy s vlastním počátkem. */
class Part(private val p: Pen, private val x0: Float, private val y0: Float, override val w: Float, override val h: Float) : Pen {
    private fun f(f: Fill) = Fill(f.a, f.b, f.x1 + x0, f.y1 + y0, f.x2 + x0, f.y2 + y0)
    override fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, f: Fill) = p.rect(x + x0, y + y0, w, h, r, f(f))
    override fun circle(x: Float, y: Float, r: Float, f: Fill) = p.circle(x + x0, y + y0, r, f(f))
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, c: Int) = p.line(x1 + x0, y1 + y0, x2 + x0, y2 + y0, width, c)
    override fun poly(p: FloatArray, f: Fill?, stroke: Float, c: Int) = this.p.poly(FloatArray(p.size) { p[it] + if (it % 2 == 0) x0 else y0 }, f?.let { f(it) }, stroke, c)
    override fun text(s: String, x: Float, base: Float, size: Float, c: Int, bold: Boolean, align: Int, shadow: Boolean) = p.text(s, x + x0, base + y0, size, c, bold, align, shadow)
    override fun measure(s: String, size: Float, bold: Boolean) = p.measure(s, size, bold)
    override fun image(img: Any, x: Float, y: Float, w: Float, h: Float, r: Float) = p.image(img, x + x0, y + y0, w, h, r)
    override fun stretch(img: Any, x: Float, y: Float, w: Float, h: Float, alpha: Float) = p.stretch(img, x + x0, y + y0, w, h, alpha)
    override fun clip(x: Float, y: Float, w: Float, h: Float, r: Float, f: () -> Unit) = p.clip(x + x0, y + y0, w, h, r, f)
    override fun zone(name: String, x: Float, y: Float, w: Float, h: Float) = p.zone(name, x + x0, y + y0, w, h)
}

/** Zpráva ve widgetu. */
class Item(val title: String, val source: String, val ago: String, val stars: String = "", val cat: String = "", val image: Any? = null, val more: Int = 0)

/** Podklad radaru: hranice jako body ve výřezu radaru, velká města a obce od největší pro bližší pohled. */
class RadarMap(val states: List<FloatArray>, val regions: List<FloatArray>, val cities: List<Triple<String, Float, Float>>, val towns: List<Triple<String, Float, Float>> = emptyList(),
               /** Hranice celé střední Evropy pro pohled nejvýš. */ val wide: List<FloatArray> = emptyList())

/** Obrázkový podklad radaru: barevná mapa nebo letecké snímky. Poloha a velikost v bodech radaru. */
class Base(val kind: String, val img: Any, val x: Float, val y: Float, val w: Float, val h: Float)

class WData(val city: String = "", val fc: Forecast? = null, val alerts: List<Alert> = emptyList(), val items: List<Item> = emptyList(), val title: String = "Hlavní zprávy", val updated: String = "",
            val map: RadarMap? = null, val base: Base? = null, val home: Pair<Double, Double>? = null, val now: Long = 0, val index: Int = 0, val count: Int = 0,
            /** Kreslený podklad radaru: seda (jako Windy), nebo tmava. */ val style: String = "tmava", val sport: Boolean = false, /** Viz Weather.more. */ val more: Map<*, *>? = null, /** Kurzy pro finanční widgety. */ val ticks: List<Tick> = emptyList())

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
        Kind("w_hodiny", "Počasí s hodinami", "Hodiny, počasí teď a týden", 4, 2, "pocasi", "obloha"),
        Kind("w_hodin", "Počasí po hodinách", "Teď a křivka teploty na dalších hodin", 4, 2, "pocasi", "obloha"),
        Kind("w_dny", "Počasí na týden", "Teď a sedm dní pod sebou", 4, 3, "pocasi", "tmavy"),
        Kind("w_velke", "Počasí velké", "Teď, po hodinách, dny a výstrahy", 4, 4, "pocasi", "obloha"),
        Kind("w_radek", "Počasí řádek", "Teď a tři dny v jednom řádku", 4, 1, "pocasi", "obloha"),
        Kind("w_male", "Počasí malé", "Teplota, ikona a dnešní rozsah", 2, 2, "pocasi", "obloha"),
        Kind("w_mini", "Počasí mini", "Jen ikona a teplota", 2, 1, "pocasi", "sklo"),
        Kind("w_detail", "Počasí podrobně", "Vítr, srážky, slunce, měsíc, ovzduší a biozátěž", 4, 3, "pocasi", "obloha"),
        Kind("r_mapa", "Radar", "Přehrávaný radar celého Česka", 4, 2, "radar", "puvodni"),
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
        Kind("f_prehled", "Burza přehled", "Kurzy v dlaždicích s průběhem dne", 4, 2, "finance", "tmavy"),
        Kind("f_seznam", "Burza seznam", "Kurzy pod sebou s průběhem dne", 4, 3, "finance", "tmavy"),
        Kind("f_velke", "Burza velká", "První kurz s grafem a další pod ním", 4, 4, "finance", "tmavy"),
        Kind("f_graf", "Graf kurzu", "Jeden kurz s velkým grafem, šipkami další", 4, 2, "finance", "tmavy"),
        Kind("f_radek", "Burza řádek", "Několik kurzů v jednom řádku", 4, 1, "finance", "tmavy"),
        Kind("f_mala", "Kurz malý", "Jeden kurz na čtverci", 2, 2, "finance", "tmavy"),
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
        p.zone("ikona", x + s * .1f, y + s * .12f, s * .8f, s * .78f)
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
        val v = f.days.drop(from)
        if (v.isEmpty()) return
        // sloupec musí pobrat obě teploty i v širokém písmu
        val one = max(38f, v.take(most).maxOf { p.measure(deg(it.hi), 17f, true) + p.measure(deg(it.lo), 12f) } + 9)
        val s0 = min(1.35f, h / 74f)
        // nízké místo: jen den, malá ikona a nejvyšší teplota ve dvou řádcích
        val hiW = v.take(most).maxOf { p.measure(deg(it.hi), 12.5f, true) }
        val all = min(most, v.size)
        if (h < 58 || w < all * one * .74f && w >= all * (hiW + 23) * .74f) {
            val n = min(min(most, v.size), max(1, (w / ((hiW + 23) * .74f)).toInt())); val z = min(min(1f, h / 36), w / n / (hiW + 23))
            for (i in 0 until n) { val cx = x + (i + .5f) * w / n; val t = y + (h - 34 * z) / 2
                p.text(dayShort(v[i].d), cx, t + 11 * z, 11.5f * z, l.dim, false, 1, l.shadow)
                icon(p, v[i].icon, cx - (hiW + 20) * z / 2, t + 14 * z, 18 * z); p.text(deg(v[i].hi), cx + (hiW + 20) * z / 2, t + 29 * z, 12.5f * z, l.text, true, 2, l.shadow) }
            return
        }
        // celý týden má přednost před velikostí písma, dokud zůstane čitelné
        val n = min(min(most, v.size), max(1, (w / (one * min(s0, .74f))).toInt()))
        val s = min(s0, w / n / one)
        // když je místa víc, přidá se řádek se srážkami
        val wet = h >= 90 * s && v.take(n).any { it.mm > 0 }
        val top = y + (h - (if (wet) 88 else 72) * s) / 2
        for (i in 0 until n) {
            val cx = x + i * w / n
            col(dayShort(v[i].d), l, p, cx, top, w / n, v[i], s)
            val r = mm(v[i].mm) + " mm"
            if (wet && v[i].mm > 0) p.text(cut(p, r, w / n - 2, 11 * s), cx + w / n / 2, top + 85 * s, min(11 * s, 11 * s * (w / n - 3) / p.measure(r, 11 * s)), if (l.light) c(0x0284C7) else if (l.bg == "tmavy") c(0x7CC7FA) else c(0xE2F3FF), false, 1, l.shadow)
        }
    }

    fun chart(p: Pen, l: Look, hs: List<Hour>, x: Float, y: Float, w: Float, h: Float) {
        val label = hs.take(24).maxOfOrNull { p.measure(deg(it.t), 12f, true) } ?: return
        val n = min(hs.size, max(3, (w / max(38f, label + 8)).toInt()))
        if (n < 2 || h < 34) return
        val step = w / n
        val v = hs.take(n)
        val lo = v.minOf { it.t }; val hi = v.maxOf { it.t }
        val icons = h > 74
        // nízký pruh: jen teploty a hodiny, na křivku není místo
        if (h < 52) return v.forEachIndexed { i, q -> val cx = x + (i + .5f) * step
            p.text(deg(q.t), cx, y + h / 2 - 1, 12.5f, l.text, true, 1, l.shadow); p.text("${Weather.local(q.h).second}", cx, y + h / 2 + 14, 11f, l.dim, false, 1, l.shadow) }
        val top = y + if (icons) 42 else 18; val bot = y + h - 18
        val pts = FloatArray(n * 2)
        v.forEachIndexed { i, q -> pts[i * 2] = x + (i + .5f) * step; pts[i * 2 + 1] = bot - 3 - (q.t - lo).toFloat() / max(1, hi - lo) * (bot - 3 - top) }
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
            if (icons) icon(p, q.icon, cx - 11, y, 22f)
            // popisek nad nejvyšším místem křivky pod sebou, aby ho čára neškrtala
            val half = p.measure(deg(q.t), 12f, true) / 2 + 1
            val ly = (0 until sm.size / 2).filter { kotlin.math.abs(sm[it * 2] - cx) <= half }.minOf { sm[it * 2 + 1] }
            p.text(deg(q.t), cx, ly - 6, 12f, l.text, true, 1, l.shadow)
            p.text("${Weather.local(q.h).second}", cx, y + h - 3, 11f, l.dim, false, 1, l.shadow)
        }
    }

    /** Počasí teď v jednom řádku vysokém 48·s. Údaje, na které není místo, se vynechají. */
    private fun nowRow(p: Pen, l: Look, d: WData, x: Float, y: Float, w: Float, s: Float, extra: Boolean) {
        val f = d.fc ?: return
        val t = deg(f.t)
        val used = 52 * s + p.measure(t, 38 * s)
        icon(p, f.icon, x, y, 48 * s)
        p.text(t, x + 52 * s, y + 38 * s, 38 * s, l.text, false, 0, l.shadow)
        val tx = x + used + 9 * s
        val side = listOfNotNull(f.feels?.let { "pocit ${deg(it)}" }, f.wind?.let { "vítr $it m/s" })
        val sideW = (side.maxOfOrNull { p.measure(it, 12.5f * s) } ?: 0f) + 10 * s
        val more = extra && side.isNotEmpty() && w - used - 9 * s - sideW > 84 * s
        val room = x + w - tx - if (more) sideW else 0f
        if (room < 34 * s) return
        val a = d.alerts.firstOrNull()
        val sub = a?.event ?: f.text.ifEmpty { "teď" }.replaceFirstChar { it.uppercase() }
        p.text(cut(p, d.city, room, 14.5f * s, true), tx, y + 20 * s, 14.5f * s, l.text, true, 0, l.shadow)
        val sx = if (a != null) 17 * s else 0f
        if (a != null) warn(p, tx, y + 27 * s, 13 * s, a.level)
        p.text(cut(p, sub, room - sx, 13.5f * s, a != null), tx + sx, y + 39 * s, 13.5f * s, if (a != null && l.bg == "tmavy") LEVEL.getValue(a.level) else if (a != null) l.text else l.dim, a != null, 0, l.shadow)
        if (more) side.forEachIndexed { i, v -> p.text(v, x + w, y + (20 + i * 19) * s, 12.5f * s, l.dim, false, 2, l.shadow) }
    }

    /** Měřítko řádku s počasím, aby se do šířky vešla ikona, teplota a aspoň kus názvu. */
    private fun fit(p: Pen, d: WData, w: Float, most: Float) = d.fc?.let { min(most, w / (61 + p.measure(deg(it.t), 38f) + p.measure(d.city, 14.5f, true).coerceIn(50f, 92f) + 2)) } ?: most

    val LEVEL = mapOf(2 to c(0xFACC15), 3 to c(0xFB923C), 4 to c(0xF87171))
    fun warn(p: Pen, x: Float, y: Float, s: Float, level: Int) {
        p.zone("výstraha", x, y, s, s)
        p.poly(floatArrayOf(x + s / 2, y, x + s, y + s * .92f, x, y + s * .92f), Fill(LEVEL[level] ?: LEVEL.getValue(2)))
        p.line(x + s / 2, y + s * .34f, x + s / 2, y + s * .6f, s * .1f, c(0x201000)); p.circle(x + s / 2, y + s * .76f, s * .06f, Fill(c(0x201000)))
    }

    private fun bars(p: Pen, l: Look, d: WData, x: Float, y: Float, w: Float, h: Float) {
        val f = d.fc ?: return
        val n = min(f.days.size, min(10, (h / 21).toInt()))
        if (n < 1) return
        val v = f.days.take(n)
        val lo = v.minOf { it.lo }; val hi = v.maxOf { it.hi }
        val rh = min(34f, h / n); val y0 = y + (h - rh * n) / 2
        val s = min(24f, rh)
        // sloupce podle skutečné šířky textu; když se nevejdou, ustoupí nejdřív dlouhé názvy, pak srážky a nakonec pruh
        fun names(long: Boolean) = v.mapIndexed { i, q -> if (i == 0) "Dnes" else if (long) LONG[LocalDate.parse(q.d).dayOfWeek.value - 1] else dayShort(q.d) }
        fun wide(l: List<String>, size: Float, bold: Boolean = false) = l.maxOf { p.measure(it, size, bold) }
        val rain = v.map { if (it.mm > 0) mm(it.mm) + " mm" else "" }
        val loW = wide(v.map { deg(it.lo) }, 12.5f); val hiW = wide(v.map { deg(it.hi) }, 13f, true)
        fun rest(long: Boolean, wet: Boolean) = w - max(wide(names(long), 13f), p.measure("Dnes", 13f, true)) - 8 - s - (if (wet) wide(rain, 11f) + 12 else 6f) - loW - hiW - 14
        val long = rest(true, true) >= 56
        val wet = long || rest(false, true) >= 40
        val bw = rest(long, wet)
        val name = names(long)
        val ix = x + max(wide(name, 13f), p.measure("Dnes", 13f, true)) + 8
        v.forEachIndexed { i, q ->
            val b = y0 + i * rh + rh / 2 + 4.6f
            p.text(name[i], x, b, 13f, l.text, i == 0, 0, l.shadow)
            icon(p, q.icon, ix, y0 + i * rh + (rh - s) / 2, s)
            if (wet && rain[i].isNotEmpty()) p.text(rain[i], ix + s + 6, b, 11f, if (l.light) c(0x0284C7) else if (l.bg == "tmavy") c(0x7CC7FA) else c(0xE2F3FF), false, 0, l.shadow)
            val bx = x + w - hiW - 7 - max(0f, bw)
            p.text(deg(q.lo), bx - 7, b, 12.5f, l.dim, false, 2, l.shadow)
            if (bw > 14) {
                val r = max(1, hi - lo).toFloat()
                p.rect(bx, b - 7, bw, 5f, 2.5f, Fill(l.hair))
                val a = bx + (q.lo - lo) / r * bw; val e = bx + (q.hi - lo) / r * bw
                p.rect(min(a, bx + bw - 5), b - 7, max(5f, e - a), 5f, 2.5f, Fill(tone(q.lo), tone(q.hi), a, 0f, max(a + 5, e), 0f))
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
        p.zone("obnovit", x + 2, y + 2, s - 4, s - 4)
        val r = s * .36f
        val pts = FloatArray(50) { i -> val a = Math.toRadians(-20.0 + 300.0 * (i / 2) / 24); (if (i % 2 == 0) x + s / 2 + r * cos(a) else y + s / 2 + r * sin(a)).toFloat() }
        p.poly(pts, null, s * .095f, col)
        // šipka ve směru oblouku
        val a = Math.toRadians(280.0); val ex = pts[48]; val ey = pts[49]
        val tx = -sin(a).toFloat() * s; val ty = cos(a).toFloat() * s; val nx = cos(a).toFloat() * s; val ny = sin(a).toFloat() * s
        p.poly(floatArrayOf(ex + tx * .27f, ey + ty * .27f, ex + nx * .19f, ey + ny * .19f, ex - nx * .19f, ey - ny * .19f), Fill(col))
    }

    private fun empty(p: Pen, l: Look, s: String) = wrap(p, s, p.w - 32, 14f, max(1, min(3, (p.h / 20).toInt()))).let { v -> v.forEachIndexed { i, t -> p.text(t, p.w / 2, p.h / 2 + 5 + (i - (v.size - 1) / 2f) * 19, 14f, l.text, false, 1, l.shadow) } }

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
        val a = d.alerts.firstOrNull()
        val v = facts(d)
        var y = y0
        // šířka políčka podle nejdelší hodnoty
        val one = 37f + max(v.maxOf { p.measure(it.third, 11.2f, true) }, v.maxOf { p.measure(it.second, 11f) })
        val cols = if (p.w - 24 >= 3 * one) 3 else if (p.w - 24 >= 2 * min(one, 104f)) 2 else 1
        if (a != null && p.h - y > 6 / cols * 38 + 40) {
            p.rect(12f, y, p.w - 24, 26f, 9f, Fill(if (l.light) argb(60, LEVEL.getValue(a.level)) else 0x55000000)); warn(p, 20f, y + 6, 14f, a.level)
            p.text(cut(p, a.text.ifEmpty { a.event }, p.w - 62, 11.5f), 40f, y + 17.5f, 11.5f, l.text, false, 0, l.shadow); y += 32
        }
        val rows = min(6 / cols, max(1, ((p.h - y - 8) / 34).toInt()))
        val cw = (p.w - 24) / cols; val ch = min(58f, (p.h - y - 8) / rows)
        val gap = (p.h - y - 8 - ch * rows) / 2
        if (ch < 26) return
        v.take(cols * rows).forEachIndexed { i, (k, n, x) ->
            val cx = 12 + i % cols * cw; val cy = y + gap + i / cols * ch
            val s = min(if (cw < 122) 22f else 26f, ch - 8); val m = cy + ch / 2; val q = cx + 4 + s / 2
            p.zone("ikona", q - s / 2 + 2, m - s / 2 + 2, s - 4, s - 4)
            when (k) {
                "vitr" -> { p.circle(q, m, s / 2, Fill(if (l.light) 0x1A000000 else 0x33FFFFFF)); arrow(p, q, m, s * .3f, (hs.lastOrNull { (it["h"] as Long) <= d.now } ?: hs.firstOrNull())?.get("dir") as? Long ?: 270, l.text) }
                "dest" -> icon(p, "rain", q - s / 2, m - s / 2, s)
                "slunce" -> icon(p, "sun", q - s / 2, m - s / 2, s)
                "mesic" -> moon(p, q, m, s / 2 - 1, Weather.moon(d.now).a)
                "vzduch" -> { val z = ((d.more?.get("air") as? Map<*, *>)?.get("aqi") as? Long ?: -1).toInt(); p.circle(q, m, s / 2 - 1, Fill(c(if (z < 0) 0x94A3B8 else if (z <= 20) 0x34D399 else if (z <= 40) 0xA3E635 else if (z <= 60) 0xFACC15 else if (z <= 80) 0xFB923C else 0xEF4444))) }
                else -> { val b = ((d.more?.get("bio") as? Map<*, *>)?.get("level") as? Long ?: 0).toInt(); for (z in 0..2) { val bh = s * (.35f + z * .28f); p.rect(q - s / 2 + 1 + z * s / 3, m + s / 2 - bh, s / 3 - 3, bh, 2f, Fill(if (z <= b) c(listOf(0x34D399, 0xFACC15, 0xEF4444)[b].toLong()) else if (l.light) 0x22000000 else 0x40FFFFFF)) } }
            }
            val tx = cx + s + 10; val tw = cw - s - 14
            val z = min(14f, 14f * tw / max(1f, p.measure(x, 14f, true)))
            p.text(cut(p, n, tw, 11f), tx, m - 3, 11f, l.dim, false, 0, l.shadow)
            max(10.5f, z).let { p.text(cut(p, x, tw + .5f, it, true), tx, m + 12, it, l.text, true, 0, l.shadow) }
        }
    }

    // ============================================================ radar
    /** Výřez radaru pro plochu w × h: levý horní roh a měřítko (dp na bod radaru). */
    fun view(w: Float, h: Float, home: Pair<Double, Double>?, zoom: Int): FloatArray {
        // nejvýš: střední Evropa, tedy i to, kam už české radary nedohlédnou
        if (zoom == 0) { val (x0, y0, ew, eh) = WIDE; val k = max(min(w / (Weather.RW * 1.5f), h / (Weather.RH * 1.5f)), max(w / ew, h / eh))
            return floatArrayOf((301f - w / k / 2).coerceIn(x0, x0 + ew - w / k), (184f - h / k / 2).coerceIn(y0, y0 + eh - h / k), k) }
        val at = home?.takeIf { zoom > 1 }?.let { Weather.pixel(it.first, it.second) }
        // bod radaru je zhruba kilometr
        val side = if (zoom == 2) 240f else if (zoom == 3) 130f else 60f
        val (cx, cy, bw, bh) = if (at != null) floatArrayOf(at.first.toFloat(), at.second.toFloat(), side, side)
            else floatArrayOf(301f, 184f, 500f, 296f)
        // nikdy neukázat prázdné okraje mimo data a mimo stažený výřez mapy
        val k = max(max(min(w / bw, h / bh), max(w / Weather.RW, h / Weather.RH)), if (at != null) max(w / (2 * bw), h / (1.5f * bh)) else 0f)
        fun fit(c: Float, len: Float, all: Float) = if (len >= all) (all - len) / 2 else (c - len / 2).coerceIn(0f, all - len)
        return floatArrayOf(fit(cx, w / k, Weather.RW.toFloat()), fit(cy, h / k, Weather.RH.toFloat()), k)
    }

    /** Mapa pro pohled nejvýš v bodech radaru: x, y, šířka, výška. */
    val WIDE = floatArrayOf(-359f, -227f, 1316f, 832f)
    private val WIDE_LANDS = listOf(Triple("ČESKO", 49.75, 15.4), Triple("SLOVENSKO", 48.72, 19.4), Triple("RAKOUSKO", 47.45, 14.1), Triple("NĚMECKO", 50.75, 9.9), Triple("POLSKO", 51.9, 19.0), Triple("MAĎARSKO", 46.9, 19.3))
    private val WIDE_CITIES = listOf(Triple("Praha", 50.088, 14.42), Triple("Brno", 49.195, 16.607), Triple("Vídeň", 48.208, 16.373), Triple("Berlín", 52.52, 13.405), Triple("Mnichov", 48.137, 11.575), Triple("Budapešť", 47.498, 19.04), Triple("Varšava", 52.23, 21.01),
        Triple("Vratislav", 51.11, 17.03), Triple("Krakov", 50.06, 19.94), Triple("Košice", 48.72, 21.26), Triple("Bratislava", 48.149, 17.107), Triple("Ostrava", 49.821, 18.263), Triple("Norimberk", 49.45, 11.08), Triple("Drážďany", 51.05, 13.74), Triple("Poznaň", 52.41, 16.93), Triple("Frankfurt", 50.11, 8.68))

    /** Pohled nejvýš: kam radary nedohlédnou, tam mapa ztmavne, ať je jasné, že tam srážky nejsou vidět, i kdyby byly. */
    private fun reach(p: Pen, l: Look, v: FloatArray) {
        val f = Fill(argb((if (l.bg == "svetly") 26 else 40) * l.opacity / 100, 0x000000))
        val x1 = -v[0] * v[2]; val y1 = -v[1] * v[2]; val x2 = x1 + Weather.RW * v[2]; val y2 = y1 + Weather.RH * v[2]
        p.clip(0f, 0f, p.w, p.h, R) {
            if (y1 > 0) p.rect(0f, 0f, p.w, y1, 0f, f)
            if (y2 < p.h) p.rect(0f, y2, p.w, p.h - y2, 0f, f)
            val a = max(0f, y1); val b = min(p.h, y2)
            if (x1 > 0) p.rect(0f, a, x1, b - a, 0f, f)
            if (x2 < p.w) p.rect(x2, a, p.w - x2, b - a, 0f, f)
        }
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
            if (zoom == 0) reach(p, l, v)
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
        if (zoom == 0) reach(p, l, v)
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
        if (d.base != null) boxes += floatArrayOf(0f, 0f, min(p.w, 200f), 24f)
        // plocha může ukázat výřez o něco užší nebo nižší, než jaký nahlásila
        val mx = p.w * .055f; val my = p.h * .055f
        fun free(x: Float, y: Float, w: Float, h: Float): Boolean {
            if (x < mx || y < my || x + w > p.w - mx || y + h > p.h - my || boxes.any { x < it[2] && x + w > it[0] && y < it[3] && y + h > it[1] }) return false
            boxes += floatArrayOf(x, y, x + w, y + h)
            return true
        }
        p.clip(0f, 0f, p.w, p.h, R) {
            if (!map) for (q in if (zoom == 0) m.wide else m.states) p.poly(shift(q, v), null, 1.1f, if (grey) 0xC8303337.toInt() else argb(200, ink))
            if (grey && !near) for ((n, la, lo) in if (zoom == 0) WIDE_LANDS else LANDS) {
                val (x, y) = Weather.pixel(la, lo); val z = if (p.w < 220) 10f else if (zoom == 0) 11.5f else 13f; val tw = p.measure(n, z)
                val a = (x.toFloat() - v[0]) * v[2] - tw / 2; val b = (y.toFloat() - v[1]) * v[2]
                if (free(a, b - z, tw, z + 3)) { halo(p, l, n, a, b, z, false); p.text(n, a, b, z, argb(200, ink)) }
            }
            var left = if (near) 14 else 99
            if (!map) for ((n, x, y) in if (zoom == 0) WIDE_CITIES.map { (n, la, lo) -> Weather.pixel(la, lo).let { Triple(n, it.first.toFloat(), it.second.toFloat()) } } else if (near) m.cities + m.towns else m.cities) {
                if (left == 0) break
                val a = (x - v[0]) * v[2]; val b = (y - v[1]) * v[2]
                val tw = p.measure(n, 10.5f, d.base != null)
                if (!free(a - 2, b - 7, tw + 8, 13f)) continue
                left--
                p.circle(a, b, 1.6f, Fill(ink)); halo(p, l, n, a + 4, b + 4, 10.5f, d.base != null); p.text(n, a + 4, b + 4, 10.5f, argb(235, ink), d.base != null, 0, ink == -1)
            }
            d.home?.let { h -> Weather.pixel(h.first, h.second).let { (x, y) -> val a = (x.toFloat() - v[0]) * v[2]; val b = (y.toFloat() - v[1]) * v[2]; p.circle(a, b, 5.5f, Fill(-1)); p.circle(a, b, 3.8f, Fill(c(0xEF4444))) } }
        }
    }

    /** Kdo je autorem mapy; ve widgetu má vlastní místo v rohu, aby ho nic neuřízlo. */
    fun credit(kind: String?) = when (kind) { "mapa" -> "© OpenStreetMap contributors"; "letecka" -> "Sentinel-2 cloudless 2017, EOX"; else -> "" }
    fun creditSize(p: Pen, kind: String, w: Float): Float { val s = credit(kind); return min(if (w < 220) 7.5f else 8.5f, 8.5f * (w - 34) / p.measure(s, 8.5f)) }
    fun drawCredit(p: Pen, kind: String?, w: Float) {
        val s = credit(kind)
        if (s.isEmpty()) return
        val z = creditSize(p, kind!!, w)
        p.rect(12f, 6f, p.measure(s, z) + 12, z + 7, (z + 7) / 2, Fill(if (kind == "mapa") 0xB3FFFFFF.toInt() else 0x73000000)); p.text(s, 18f, 6 + z + 2.2f, z, if (kind == "mapa") c(0x333333) else -1)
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
        if (w < p.w) p.zone("fotka", x, y, w, h)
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

    /** Zdroj s hvězdičkami a čas. V úzkém widgetu ustoupí nejdřív hvězdičky, pak zdroj. */
    private fun meta(p: Pen, i: Item, src: Boolean, x: Float, base: Float, w: Float, size: Float, col: Int, shadow: Boolean) {
        val tail = "  ·  ${i.ago}"
        val room = w - p.measure(tail, size)
        val star = if (i.stars.isEmpty()) 0f else size * 1.55f + p.measure(i.stars, size)
        val full = p.measure(i.source, size)
        if (!src || room < min(full, 44f)) return p.text(cut(p, i.ago, w, size), x, base, size, col, false, 0, shadow)
        val st = if (room - star >= min(full, 44f)) star else 0f
        val n = cut(p, i.source, room - st, size)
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
        val iw = if (p.w < 215) 0f else if (p.w < 300) 64f else 92f
        if (iw > 0) photo(p, i, x, 7f, iw, ROW - 14, 7f)
        val tx = if (iw > 0) x + iw + 12 else x; val tw = p.w - tx - 14
        val t = wrap(p, i.title, tw, 14f, 3, true)
        val y = (ROW - t.size * 17.2f - 15) / 2 - 1
        p.lines(t, tx, y, 14f, 17.2f, l.text, true, l.shadow)
        meta(p, i, true, tx, y + t.size * 17.2f + 12f, tw, 11.5f, l.dim, l.shadow)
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
        p.zone("značka", x, y, s, s)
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

    private fun story(p: Pen, i: Item, small0: Boolean, layer: Int) {
        if (layer != TOP) {
            photo(p, i, 0f, 0f, p.w, p.h, R)
            p.rect(0f, 0f, p.w, p.h, R, Fill(0x14000000, 0xF0000000.toInt(), 0f, p.h * .18f, 0f, p.h))
        }
        if (layer == BACK) return
        val small = small0 || p.w < 210
        val m = if (small) 13f else 18f
        val size = if (small) min(17f, max(13f, p.w / 12.5f)) else if (p.h < 150) 16f else min(22f, max(18f, p.w / 19))
        val foot = if (small0) 26f else 50f
        val lh = size * 1.22f
        val most = max(1, min(if (small) 5 else 4, ((p.h - foot - 16) / lh).toInt()))
        val t = wrap(p, i.title, p.w - 2 * m, size, most, true)
        val top = p.h - foot - t.size * lh - 4
        p.lines(t, m, top, size, lh, -1, true, true)
        if (!small) p.line(m, p.h - foot + 1, p.w - m, p.h - foot + 1, .7f, 0x55FFFFFF)
        meta(p, i, true, m, p.h - if (small0) 12f else 21f, if (small0) p.w - 2 * m else p.w - m - 102f, if (small) 11f else 13f, 0xEBFFFFFF.toInt(), true)
        if (!small0) {
            // na ploše jsou šipky skutečná tlačítka v rozložení widgetu (widget_platno), tady se kreslí jen do náhledu
            for (k in 0..1) { val x = p.w - 76 + k * 48; val y = p.h - 26; val z = if (k == 0) -1 else 1; p.zone("šipka", x - 18, y - 18, 36f, 36f)
                if (layer != TOP) { p.circle(x, y, 18f, Fill(0x59000000)); p.poly(floatArrayOf(x - 3.5f * z, y - 7, x + 3.5f * z, y, x - 3.5f * z, y + 7), null, 2.4f, -1) } }
            if (i.more > 0 && top > 44) { val s = "+ " + Core.plural(i.more, "zdroj", "zdroje", "zdrojů"); val w = p.measure(s, 11.5f, true) + 18; p.rect(m, 14f, w, 22f, 11f, Fill(0x99000000.toInt())); p.text(s, m + w / 2, 29f, 11.5f, -1, true, 1) }
        }
    }

    // ============================================================ finance
    /** Barva růstu a poklesu, čitelná na daném podkladu. */
    fun trend(q: Quote, l: Look) = if (kotlin.math.abs(q.c) < .005) l.dim else if (l.light) c(if (q.c > 0) 0x15803D else 0xDC2626) else if (l.bg == "tmavy") c(if (q.c > 0) 0x4ADE80 else 0xF87171) else c(if (q.c > 0) 0x86EFAC else 0xFECACA)

    /** Průběh kurzu; čárkovaně včerejší závěr [prev]. */
    fun spark(p: Pen, s: List<Double>, prev: Double?, x: Float, y: Float, w: Float, h: Float, col: Int, hair: Int, width: Float = 1.8f, fill: Boolean = true) {
        if (w < 12 || h < 6) return
        val v = if (s.size > 1) s else return p.line(x, y + h / 2, x + w, y + h / 2, 1.2f, hair)
        var lo = v.min(); var hi = v.max()
        if (prev != null) { lo = min(lo, prev); hi = max(hi, prev) }
        val r = (hi - lo).takeIf { it > 0 } ?: 1.0
        fun at(a: Double) = y + h - ((a - lo) / r).toFloat() * h
        if (prev != null) { val b = at(prev); var a = x; while (a < x + w) { p.line(a, b, min(a + 3, x + w), b, .8f, hair); a += 7 } }
        val pts = FloatArray(v.size * 2) { i -> if (i % 2 == 0) x + w * (i / 2) / (v.size - 1) else at(v[i / 2]) }
        if (fill) p.poly(pts + floatArrayOf(x + w, y + h, x, y + h), Fill(argb(70, col), argb(0, col), 0f, y, 0f, y + h))
        p.poly(pts, null, width, col)
    }

    /** Text zmenšený tak, aby se vešel celý. */
    private fun fitText(p: Pen, s: String, w: Float, size: Float, bold: Boolean) = min(size, size * w / max(1f, p.measure(s, size, bold)))
    private fun priceOf(t: Tick) = t.q?.let { Burza.money(it.p, t.sym, it.u) } ?: "–"

    private fun dayLine(p: Pen, l: Look, t: Tick, x: Float, y: Float, w: Float, h: Float, width: Float = 1.8f) = t.q?.let { q -> spark(p, q.s, if (q.s.size > 1 && !Burza.isFund(t.sym)) q.p - q.d else null, x, y, w, h, trend(q, l), l.hair, width) }

    /** Dlaždice kurzu: název, cena, změna a průběh. */
    private fun tile(p: Pen, l: Look, t: Tick, x: Float, y: Float, w: Float, h: Float) {
        p.rect(x, y, w, h, 12f, Fill(if (l.light) 0x0D000000 else 0x14FFFFFF))
        val m = 8f; val iw = w - 2 * m; val s = min(1.15f, h / 62f)
        val graph = h - 56 * s > 12
        val top = if (graph) y + 5 * s else y + (h - 50 * s) / 2 - 1
        p.text(cut(p, t.name, iw, 12 * s), x + m, top + 11 * s, 12 * s, l.dim, false, 0, l.shadow)
        val a = priceOf(t); val z = fitText(p, a, iw, 16 * s, true)
        p.text(a, x + m, top + 29 * s, z, l.text, true, 0, l.shadow)
        t.q?.let { q -> val e = Burza.percent(q.c); p.text(e, x + m, top + 45 * s, fitText(p, e, iw, 12.5f * s, true), trend(q, l), true, 0, l.shadow) }
        if (graph) dayLine(p, l, t, x + m, top + 52 * s, iw, y + h - 7 - top - 52 * s, 1.5f)
    }

    /** Řádek kurzu: název, průběh a vpravo cena se změnou. */
    private fun tickRow(p: Pen, l: Look, t: Tick, x: Float, y: Float, w: Float, h: Float) {
        val s = min(1.12f, h / 38f); val mid = y + h / 2
        val a = priceOf(t); val e = t.q?.let { Burza.percent(it.c) }.orEmpty()
        val r = min(w * .44f, max(p.measure(a, 14.5f * s, true), p.measure(e, 12 * s, true)) + 2)
        val za = fitText(p, a, r, 14.5f * s, true)
        p.text(a, x + w, mid - 2 * s, za, l.text, true, 2, l.shadow)
        t.q?.let { q -> p.text(e, x + w, mid + 13.5f * s, fitText(p, e, r, 12 * s, true), trend(q, l), true, 2, l.shadow) }
        val gw = if (w > 235) min(96f, w * .24f) else 0f
        val nw = w - r - 10 - if (gw > 0) gw + 12 else 0f
        val sub = if (Burza.isFund(t.sym)) "podílový fond" else t.sym.removePrefix("^").substringBefore("=")
        p.text(cut(p, t.name, nw, 14 * s, true), x, mid - 2 * s, 14 * s, l.text, true, 0, l.shadow)
        p.text(cut(p, sub, nw, 11 * s), x, mid + 13 * s, 11 * s, l.dim, false, 0, l.shadow)
        if (gw > 0) dayLine(p, l, t, x + nw + 8, y + h * .2f, gw, h * .6f, 1.5f)
    }

    /** Velký kurz s grafem. */
    private fun big(p: Pen, l: Look, t: Tick, x: Float, y: Float, w: Float, h: Float) {
        val s = min(1.2f, max(.8f, h / 130f))
        val a = priceOf(t)
        p.text(cut(p, t.name, w, 14 * s, true), x, y + 14 * s, 14 * s, l.dim, true, 0, l.shadow)
        val e = t.q?.let { Burza.change(it) + "   " + Burza.percent(it.c) }.orEmpty()
        val side = w > 250
        val z = fitText(p, a, if (side) w * .56f else w, 27 * s, true)
        p.text(a, x, y + 41 * s, z, l.text, true, 0, l.shadow)
        var top = y + 49 * s
        t.q?.let { q ->
            if (side) p.text(e, x + w, y + 40 * s, fitText(p, e, w * .4f, 14 * s, true), trend(q, l), true, 2, l.shadow)
            else { p.text(e, x, y + 58 * s, fitText(p, e, w, 13 * s, true), trend(q, l), true, 0, l.shadow); top += 16 * s }
        }
        if (y + h - top > 14) dayLine(p, l, t, x, top + 3, w, y + h - top - 5, 2.2f)
    }

    const val MARKET = 32f         // hlavička finančních widgetů
    private fun marketHead(p: Pen, l: Look, d: WData, name: String) {
        refresh(p, p.w - 34, 7f, 20f, l.text)
        val tw = if (d.updated.isEmpty()) 0f else p.measure(d.updated, 11.5f)
        val n = p.measure(name, 15f, true)
        if (tw > 0 && n + tw + 70 < p.w) p.text(d.updated, p.w - 40, 21.5f, 11.5f, l.dim, false, 2, l.shadow)
        p.text(cut(p, name, p.w - 58, 15f, true), 16f, 22f, 15f, l.text, true, 0, l.shadow)
    }

    private fun finance(id: String, p: Pen, l: Look, d: WData, layer: Int) {
        val w = p.w; val h = p.h; val v = d.ticks
        if (v.isEmpty()) return empty(p, l, "Klepněte a vyberte, co chcete sledovat")
        val one = v.getOrNull(d.index) ?: v[0]
        val head = if (id in setOf("f_prehled", "f_seznam", "f_velke") && h >= 118) MARKET else 0f
        if (head > 0) marketHead(p, l, d, "Burza")
        when (id) {
            "f_prehled" -> {
                val g = 6f; val m = 10f; val top = if (head > 0) head else m
                val cols = min(v.size, max(1, ((w - 2 * m + g) / (102 + g)).toInt()))
                val rows = min((v.size + cols - 1) / cols, max(1, ((h - top - m + g) / (62 + g)).toInt()))
                val cw = (w - 2 * m - g * (cols - 1)) / cols; val ch = min(150f, (h - top - m - g * (rows - 1)) / rows)
                v.take(cols * rows).forEachIndexed { i, t -> tile(p, l, t, m + i % cols * (cw + g), top + i / cols * (ch + g), cw, ch) }
            }
            "f_seznam" -> rows(p, l, v, 16f, if (head > 0) head else 6f, w - 32, h - 8)
            "f_velke" -> {
                val top = if (head > 0) head + 2 else 8f
                if (h - top < 150) return big(p, l, v[0], 16f, top, w - 32, h - top - 10)
                val bh = min(160f, (h - top) * .46f)
                big(p, l, v[0], 16f, top, w - 32, bh)
                if (v.size > 1) { p.line(16f, top + bh + 3, w - 16, top + bh + 3, .7f, l.hair); rows(p, l, v.drop(1), 16f, top + bh + 5, w - 32, h - 8) }
            }
            "f_graf" -> {
                val foot = if (h < 112) 0f else 50f
                big(p, l, one, 16f, 9f, w - 32, h - 14 - foot)
                if (foot > 0) {
                    p.line(16f, h - foot + 1, w - 16, h - foot + 1, .7f, l.hair)
                    p.text(cut(p, if (v.size > 1) "${d.index + 1} / ${v.size}" + if (d.updated.isEmpty()) "" else "  ·  ${d.updated}" else d.updated, w - 122, 12f), 16f, h - 21, 12f, l.dim, false, 0, l.shadow)
                    if (v.size > 1) for (k in 0..1) { val x = w - 76 + k * 48; val y = h - 26; val z = if (k == 0) -1 else 1; p.zone("šipka", x - 18, y - 18, 36f, 36f)
                        if (layer != TOP) { p.circle(x, y, 18f, Fill(0x59000000)); p.poly(floatArrayOf(x - 3.5f * z, y - 7, x + 3.5f * z, y, x - 3.5f * z, y + 7), null, 2.4f, -1) } }
                }
            }
            "f_radek" -> {
                val n = min(v.size, max(1, ((w - 16) / 92).toInt())); val cw = (w - 16) / n; val s = min(1.35f, h / 58f)
                v.take(n).forEachIndexed { i, t ->
                    val x = 8 + i * cw + 6; val iw = cw - 12; val y = (h - 48 * s) / 2
                    if (i > 0) p.line(8 + i * cw, h * .24f, 8 + i * cw, h * .76f, .7f, l.hair)
                    p.text(cut(p, t.name, iw, 11.5f * s), x, y + 11 * s, 11.5f * s, l.dim, false, 0, l.shadow)
                    val a = priceOf(t); p.text(a, x, y + 28 * s, fitText(p, a, iw, 15 * s, true), l.text, true, 0, l.shadow)
                    t.q?.let { q -> val e = Burza.percent(q.c); p.text(e, x, y + 43 * s, fitText(p, e, iw, 12 * s, true), trend(q, l), true, 0, l.shadow) }
                }
            }
            else -> {
                val s = min(min(w, h) / 150, 1.5f); val m = 14 * s; val a = priceOf(one)
                p.text(cut(p, one.name, w - 2 * m, 13.5f * s, true), m, 25 * s, 13.5f * s, l.dim, true, 0, l.shadow)
                p.text(a, m, 52 * s, fitText(p, a, w - 2 * m, 24 * s, true), l.text, true, 0, l.shadow)
                one.q?.let { q -> val e = Burza.percent(q.c); p.text(e, m, 71 * s, fitText(p, e, w - 2 * m, 14 * s, true), trend(q, l), true, 0, l.shadow) }
                dayLine(p, l, one, m, 82 * s, w - 2 * m, h - 82 * s - m, 2f)
            }
        }
    }

    private fun rows(p: Pen, l: Look, v: List<Tick>, x: Float, y: Float, w: Float, end: Float) {
        val n = min(v.size, max(1, ((end - y) / 36).toInt())); val rh = min(54f, (end - y) / n)
        v.take(n).forEachIndexed { i, t -> tickRow(p, l, t, x, y + i * rh, w, rh); if (i > 0) p.line(x, y + i * rh, x + w, y + i * rh, .6f, l.hair) }
    }

    // ============================================================ widgety
    const val CLOCK = 60f          // výška řádku s hodinami
    const val HEAD = 50f
    const val FOOT = 36f
    private const val NOW = 56f

    /** Horní a dolní okraj místa pro posuvný seznam; v nízkém widgetu ustoupí patička a počasí. */
    fun listArea(id: String, h: Float): Pair<Float, Float> = (if (id == "m_prehled") CLOCK + (if (h >= 210) NOW + 4 else 2f) else HEAD) to if (h >= 165) FOOT else 10f
    fun hasNow(h: Float) = h >= 210
    fun hasFoot(h: Float) = h >= 165

    /** Výška hodin; v rozložení widgetu je na jejich místě skutečné TextClock. */
    fun clock(id: String) = id == "w_hodiny" || id == "m_prehled"

    /** Velikost hodin a data, aby se vešly vedle tlačítka; podoba data: 0 celé, 1 jen den a měsíc, 2 žádné. */
    class ClockSize(val time: Float, val day: Float, val form: Int)
    fun clockSize(p: Pen, w: Float, now: Long): ClockSize {
        val room = w - 14 - 50
        val t = min(48f, 48f * room / p.measure("00:00", 48f))
        val left = room - p.measure("00:00", t) - 10
        val s = listOf(dateLong(now), dateShort(now))
        for ((i, q) in s.withIndex()) { val z = min(18f, 18f * left / (p.measure(q, 18f) * 1.06f)); if (z >= 13f) return ClockSize(t, z, i) }
        return ClockSize(t, 0f, 2)
    }

    /** Hodiny do náhledu, stejně velké jako skutečné. */
    private fun drawClock(p: Pen, l: Look, d: WData) {
        val c = clockSize(p, p.w, d.now)
        val t = Instant.ofEpochMilli(d.now).atZone(Weather.PRAGUE).let { "%d:%02d".format(it.hour, it.minute) }
        p.text(t, 14f, 48f, c.time, l.text, false, 0, l.shadow)
        if (c.form < 2) p.text(if (c.form == 0) dateLong(d.now) else dateShort(d.now), 14 + p.measure(t, c.time) + 9, 48f, c.day, l.text, false, 0, l.shadow)
        refresh(p, p.w - 38, 12f, 22f, l.text)
    }

    const val ALL = 0
    /** Jen podklad: ten se smí roztáhnout na skutečnou velikost widgetu. */
    const val BACK = 1
    /** Jen obsah na průhledném pozadí: ten se nesmí deformovat nikdy. */
    const val TOP = 2

    /** Hlavička seznamu, na ploše vysoká HEAD. */
    fun head(p: Pen, l: Look, d: WData) { p.text(cut(p, d.title, p.w - 66, 19f, true), 16f, 32f, 19f, l.text, true, 0, l.shadow); mark(p, l, p.w - 14, 13f, d.sport) }

    /** Patička seznamu, na ploše vysoká FOOT. */
    fun foot(p: Pen, l: Look, d: WData, line: Boolean) {
        if (line) p.line(0f, .7f, p.w, .7f, .7f, l.hair)
        p.text(cut(p, d.updated, p.w - 90, 13f), p.w / 2, FOOT - 13, 13f, l.text, false, 1, l.shadow)
        refresh(p, p.w - 38, FOOT - 29.5f, 22f, l.text)
    }

    /** Řádek s počasím pod hodinami, na ploše vysoký 56. */
    fun now(p: Pen, l: Look, d: WData) {
        if (d.fc == null) return p.text(cut(p, if (d.city.isEmpty()) "Klepněte a vyberte město" else "Načítám počasí…", p.w - 32, 14f), 16f, 32f, 14f, l.text, false, 0, l.shadow)
        val s = fit(p, d, p.w - 28, 1.05f)
        nowRow(p, l, d, 14f, (p.h - 50 * s) / 2, p.w - 28, s, true)
    }

    /** Dny pod řádkem s počasím. */
    fun week(p: Pen, l: Look, d: WData) { if (p.h > 32) days(p, l, d, 6f, 0f, p.w - 12, p.h - if (p.h < 64) 2 else 6, 0, 7) }

    /** Nakreslí celý widget nebo jednu jeho vrstvu (u radaru podklad a vrch zvlášť). Hodiny a seznam má plocha jako skutečné prvky, tady jsou jen v náhledu. */
    fun paint(id: String, p: Pen, l: Look, d: WData, layer: Int = ALL) {
        val w = p.w; val h = p.h
        if (id.startsWith("r_")) return
        if (id.startsWith("f_")) { if (layer != TOP) back(p, if (l.bg == "obloha") Look("tmavy", l.opacity, l.accent, l.accent2) else l, null, d.now); if (layer != BACK) finance(id, p, l, d, layer); return }
        val f = d.fc
        val i = d.items.getOrNull(d.index) ?: d.items.firstOrNull()
        if (id in setOf("n_velka", "n_mala") && i != null) return story(p, i, id == "n_mala", layer)
        val list = id in setOf("n_seznam", "n_titulky", "m_prehled")
        if (layer != TOP) {
            back(p, if (id.startsWith("n_") && l.bg == "obloha" && f == null) Look("tmavy", l.opacity, l.accent, l.accent2) else l, f, d.now)
            if (id == "m_prehled") listArea(id, h).let { (a, b) -> p.rect(8f, a - 4, w - 16, h - a - b + 6, 16f, Fill(if (l.light) 0x0D000000 else 0x40000000)) }
        }
        if (layer == BACK) return
        if (id.startsWith("w_") && f == null && !clock(id)) return empty(p, l, if (d.city.isEmpty()) "Klepněte a vyberte město" else "Načítám počasí…")
        if (list) {
            val (a, b) = listArea(id, h)
            if (id == "m_prehled") { drawClock(p, l, d); if (hasNow(h)) now(Part(p, 0f, CLOCK, w, NOW), l, d) } else head(p, l, d)
            if (hasFoot(h)) foot(Part(p, 0f, h - FOOT, w, FOOT), l, d, id != "m_prehled")
            val line = id == "n_titulky"; val rh = if (line) LINE else ROW
            val side = if (id == "m_prehled") 8f else 0f
            p.clip(side, a, w - 2 * side, h - a - b, 0f) { var y = a; for (q in d.items) { if (y > h - b) break; Part(p, side, y, w - 2 * side, rh).let { if (line) line(it, l, q) else row(it, l, q) }; y += rh } }
            if (d.items.isEmpty()) empty(Part(p, 0f, a, w, h - a - b), l, "Klepněte a zprávy se načtou")
            return
        }
        when (id) {
            "w_hodiny" -> { drawClock(p, l, d); now(Part(p, 0f, CLOCK, w, min(NOW, h - CLOCK)), l, d); week(Part(p, 0f, CLOCK + NOW, w, h - CLOCK - NOW), l, d) }
            "w_hodin" -> {
                val s = min(fit(p, d, w - 28, 1f), if (h < 120) .85f else 1f)
                if (h - 14 - 52 * s < 34) return nowRow(p, l, d, 14f, (h - 50 * s) / 2, w - 28, s, true)
                nowRow(p, l, d, 14f, 8f, w - 28, s, true)
                chart(p, l, f!!.hours, 6f, 10 + 52 * s, w - 12, min(150f, h - 18 - 52 * s))
            }
            "w_dny" -> { val s = fit(p, d, w - 28, 1f); nowRow(p, l, d, 14f, 8f, w - 28, s, true); p.line(16f, 12 + 50 * s, w - 16, 12 + 50 * s, .7f, l.hair); bars(p, l, d, 16f, 16 + 50 * s, w - 32, h - 24 - 50 * s) }
            "w_velke" -> {
                val s = fit(p, d, w - 28, 1.1f)
                var y = 8f
                nowRow(p, l, d, 14f, y, w - 28, s, true); y += 52 * s + 4
                d.alerts.firstOrNull()?.takeIf { h > 260 }?.let { a ->
                    val c = LEVEL.getValue(a.level)
                    p.rect(12f, y, w - 24, 38f, 10f, Fill(if (l.light) argb(60, c) else 0x55000000)); warn(p, 21f, y + 11, 16f, a.level)
                    wrap(p, a.text.ifEmpty { a.event }, w - 24 - 46, 11.5f, 2).let { t -> p.lines(t, 45f, y + if (t.size > 1) 5f else 12f, 11.5f, 14f, l.text, false, l.shadow) }
                    y += 46
                }
                val left = h - y - 8
                // na dny pod grafem musí zbýt místo aspoň na dva řádky
                if (left < 34) return
                if (left < 150) return chart(p, l, f!!.hours, 6f, y, w - 12, left)
                val ch = min(112f, left * .5f)
                chart(p, l, f!!.hours, 6f, y, w - 12, ch); y += ch + 6
                p.line(16f, y, w - 16, y, .7f, l.hair)
                bars(p, l, d, 16f, y + 4, w - 32, h - y - 12)
            }
            "w_detail" -> { val s = min(fit(p, d, w - 28, 1f), if (h < 150) .85f else 1f); nowRow(p, l, d, 14f, 8f, w - 28, s, true); p.line(16f, 12 + 50 * s, w - 16, 12 + 50 * s, .7f, l.hair); detail(p, l, d, 17 + 50 * s) }
            "w_radek" -> {
                val s = min(min(1.5f, h / 62), fit(p, d, w - 24, 9f))
                val v = f!!.days.drop(1)
                // dny jen tehdy, když vedle nich zbude místo na název
                val dw = max(40 * s, (v.maxOfOrNull { p.measure("${deg(it.hi)} ${deg(it.lo)}", 11 * s, true) } ?: 0f) + 10 * s)
                val n = if (s < .8f) 0 else ((w - 24 - 60 * s - p.measure(deg(f.t), 38 * s) - max(74 * s, min(120 * s, p.measure(d.city, 14.5f * s, true) + 6))) / dw).toInt().coerceIn(0, min(5, v.size))
                nowRow(p, l, d, 12f, (h - 49 * s) / 2, w - 24 - n * dw, s, false)
                for (k in 0 until n) v[k].let { q ->
                    val cx = w - 10 - n * dw + (k + .5f) * dw
                    p.text(dayShort(q.d), cx, h / 2 - 15 * s, 11 * s, l.dim, false, 1, l.shadow); icon(p, q.icon, cx - 12 * s, h / 2 - 13 * s, 24 * s)
                    p.text("${deg(q.hi)} ${deg(q.lo)}", cx, h / 2 + 23 * s, 11 * s, l.text, true, 1, l.shadow)
                }
            }
            "w_male" -> {
                val q = f!!.days[0]
                val a = d.alerts.firstOrNull()
                val low = h < 135 && w > h * 1.15f
                val s = if (low) min(h / 108, w / 150) else min(min(w, h) / 150, 1.5f)
                val m = 14 * s
                val t = deg(f.t)
                val y0 = 24 * s
                p.text(cut(p, d.city, w - 2 * m, 13.5f * s, true), m, y0, 13.5f * s, l.text, true, 0, l.shadow)
                // mezi názvem a spodními řádky je místo pro teplotu a ikonu; vedle sebe, ve vysokém widgetu pod sebou
                val top = 32 * s; val bot = h - 48 * s
                val tall = bot - top > 118 * s
                val ic = if (tall) min(w - 2 * m, (bot - top) * .5f) else min(bot - top + 8 * s, w * .42f)
                val room = if (tall) w - 2 * m else w - ic - 12 * s - m
                val ts = min(min(if (tall) 60 * s else 50 * s, (if (tall) (bot - top) * .4f else bot - top) * 1.2f), 48 * s * room / p.measure(t, 48 * s))
                if (tall) icon(p, f.icon, (w - ic) / 2, top, ic) else icon(p, f.icon, w - ic - 8 * s, top + (bot - top - ic) / 2, ic)
                p.text(t, m - 1, if (tall) bot - 8 * s else (top + bot) / 2 + ts * .36f, ts, l.text, false, 0, l.shadow)
                if (a != null) warn(p, m, h - 43 * s, 12 * s, a.level)
                val sx = if (a != null) 17 * s else 0f
                p.text(cut(p, a?.event ?: f.text.replaceFirstChar { it.uppercase() }, w - 2 * m - sx, 13 * s, a != null), m + sx, h - 32 * s, 13 * s, l.text, a != null, 0, l.shadow)
                p.text("${deg(q.hi)} / ${deg(q.lo)}", m, h - 14 * s, 13 * s, l.dim, false, 0, l.shadow)
            }
            "w_mini" -> {
                val t = deg(f!!.t)
                val s = min(min(h / 56, 2.4f), (w - 20) / (53 + p.measure(t, 32f)))
                val tw = p.measure(t, 32 * s)
                val x = (w - 47 * s - tw - 4) / 2
                icon(p, f.icon, x, h / 2 - 24 * s, 46 * s); p.text(t, x + 47 * s + 4, h / 2 + 11 * s, 32 * s, l.text, false, 0, l.shadow)
            }
            else -> {
                if (i == null) return empty(p, l, "Klepněte a zprávy se načtou")
                val s = h - 16
                // titulek musí mít aspoň 120 bodů šířky, jinak ustoupí fotka
                val pw = min(min(s * 1.25f, 150f), w - 8 - 25 - 120)
                val img = pw >= 40
                if (img) photo(p, i, 8f, 8f, pw, s, 16f)
                val x = if (img) 8 + pw + 11 else 16f; val tw = w - x - 14
                val z = if (h > 100) 16f else 13.5f; val lh = z * 1.22f
                val t = wrap(p, i.title, tw, z, max(1, min(4, ((h - 24) / lh).toInt())), true)
                val y = (h - t.size * lh - 14) / 2
                p.lines(t, x, y - 1, z, lh, l.text, true, l.shadow)
                meta(p, i, true, x, y + t.size * lh + 10.5f, tw, 11.5f, l.dim, l.shadow)
            }
        }
    }

    /** Pruh pod radarem v kombinovaném widgetu. */
    fun strip(p: Pen, l: Look, d: WData, layer: Int = ALL) {
        if (layer != TOP) back(p, l, d.fc, d.now)
        if (layer == BACK) return
        if (d.fc == null) return empty(p, l, if (d.city.isEmpty()) "Klepněte a vyberte město" else "Načítám počasí…")
        val s = fit(p, d, p.w - 26, .95f)
        nowRow(p, l, d, 12f, 6f, p.w - 26, s, true)
        if (p.h > 100) days(p, l, d, 4f, 8 + 48 * s, p.w - 8, p.h - 14 - 48 * s, 0, 7)
    }

    fun dateLong(now: Long): String = Instant.ofEpochMilli(now).atZone(Weather.PRAGUE).let { "${DAYS[it.dayOfWeek.value - 1].lowercase()} ${it.dayOfMonth}. ${MON[it.monthValue - 1]}" }
    fun dateShort(now: Long): String = Instant.ofEpochMilli(now).atZone(Weather.PRAGUE).let { "${it.dayOfMonth}. ${it.monthValue}." }
}
