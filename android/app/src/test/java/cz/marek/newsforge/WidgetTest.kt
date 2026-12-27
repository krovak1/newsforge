package cz.marek.newsforge

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plocha, která nic nekreslí, jen si pamatuje, kde je jaký text a ikona. Šířky znaků odpovídají běžnému nebo širokému písmu. */
private class CheckPen(override val w: Float, override val h: Float, val font: Float) : Pen {
    class Box(val s: String, val x: Float, val y: Float, val x2: Float, val y2: Float, val icon: Boolean, val size: Float)
    val all = ArrayList<Box>()
    private var bottom = 1e9f
    private fun char(c: Char) = when (c) { in "ijlíI.,:;'|!·" -> .28f; in "frt()-– " -> .36f; in "mwMW%" -> .92f; '°' -> .38f; in 'A'..'Z', 'Č', 'Š', 'Ř', 'Ž', 'Ú' -> .73f; in '0'..'9', '−' -> .63f; else -> .6f }
    override fun measure(s: String, size: Float, bold: Boolean) = s.sumOf { char(it).toDouble() }.toFloat() * size * font * if (bold) 1.05f else 1f
    override fun text(s: String, x: Float, base: Float, size: Float, c: Int, bold: Boolean, align: Int, shadow: Boolean) {
        val m = measure(s, size, bold); val a = x - m * align / 2
        if (base <= bottom) all += Box(s, a, base - size * .74f, a + m, base + size * .04f, false, size)
    }
    override fun zone(name: String, x: Float, y: Float, w: Float, h: Float) { if (y + h <= bottom) all += Box("<$name>", x, y, x + w, y + h, true, 0f) }
    override fun clip(x: Float, y: Float, w: Float, h: Float, r: Float, f: () -> Unit) { val o = bottom; bottom = min(o, y + h); f(); bottom = o }
    override fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, f: Fill) {}
    override fun circle(x: Float, y: Float, r: Float, f: Fill) {}
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, c: Int) {}
    override fun poly(p: FloatArray, f: Fill?, stroke: Float, c: Int) {}
    override fun image(img: Any, x: Float, y: Float, w: Float, h: Float, r: Float) {}
    override fun stretch(img: Any, x: Float, y: Float, w: Float, h: Float, alpha: Float) {}

    fun faults(): List<String> {
        val out = ArrayList<String>()
        for (b in all) {
            if (b.x < 3 || b.x2 > w - 3 || b.y < 1.5f || b.y2 > h - 1.5f) out += "mimo okraj: ${b.s}"
            if (!b.icon && b.size < 7.4f) out += "malé písmo ${b.size}: ${b.s}"
            if (b.s.endsWith("…") && b.s.length < 4) out += "zbytek textu: ${b.s}"
        }
        for (i in all.indices) for (j in i + 1 until all.size) {
            val a = all[i]; val b = all[j]
            if (a.icon && b.icon) continue
            val dx = min(a.x2, b.x2) - max(a.x, b.x); val dy = min(a.y2, b.y2) - max(a.y, b.y)
            val slack = if (a.icon || b.icon) 2.5f else .6f
            if (dx > slack && dy > slack) out += "překryv: ${a.s} × ${b.s}"
        }
        return out
    }
}

/** Žádný widget nesmí mít v žádné velikosti texty přes sebe nebo mimo okraj. */
class WidgetTest {
    private val now = 1798378980000L
    private fun fc(t: Int, text: String) = Forecast("yr", t, text, "sleet", 14, 86, t - 7, List(30) { Hour(now / Core.HOUR * Core.HOUR + it * Core.HOUR, Math.round(t + 4 * sin(it / 3.0)).toInt(), "rain", if (it % 3 == 0) 1.4 else 0.0) },
        List(10) { Day(java.time.LocalDate.parse("2026-12-27").plusDays(it.toLong()).toString(), t + it % 4 + 1, t - 8 - it % 3, if (it % 2 == 0) 12.4 else 0.0, "snow", "") })
    private val more = mapOf("hours" to listOf(mapOf("h" to now, "w" to 14L, "dir" to 290L)), "days" to listOf(mapOf("d" to "2026-12-27", "p" to 100L)), "air" to mapOf("aqi" to 130L), "bio" to mapOf("level" to 2L))
    private val items = List(6) { Item(listOf("Sníh zasypal Vysočinu, silničáři vyjeli se všemi sypači a prosí řidiče o trpělivost", "Nejneobhospodařovávatelnější pole", "Krátká zpráva")[it % 3], listOf("Hospodářské noviny", "ČT24")[it % 2], "před 14 min", listOf("4,5", "")[it % 2], "sport", null, 4) }
    private fun ticks(long: Boolean) = List(12) { i -> Tick(listOf("CEZ.PR", "^GSPC", "BTC-USD", "AT0000A2STH3", "EURCZK=X", "HUSQ-B.ST")[i % 6], if (long) listOf("Philip Morris Česká republika", "Vanguard celý svět s dlouhým názvem", "Bitcoin")[i % 3] else "ČEZ",
        if (i == 5) null else Quote(listOf(1274.0, 25187.15, 1140471.0, 139.27, 24.416)[i % 5], -2.0 + i, listOf(-.157, 12.35, 0.0, 104.2)[i % 4], List(if (i == 4) 1 else 30) { 100 + 8 * sin(it / 3.0 + i) }, now, if (i % 6 == 3) "CZK" else null)) }
    private val alert = Alert("Silné sněžení a závěje", 3, now, now, "V polohách nad 400 metrů napadne 15 až 25 cm nového sněhu.", "", "")

    @Test fun nicSeNeprekryva() {
        val bad = LinkedHashMap<String, String>()
        var count = 0
        for (k in Draw.KINDS) if (k.id[0] != 'r' && k.id[0] != 's') for (font in listOf(.88f, 1f, 1.08f))
            for (w in if (k.w == 2) listOf(105, 120, 140, 160, 175, 200, 240, 300, 380) else listOf(175, 200, 225, 250, 280, 310, 333, 350, 381, 420, 520, 640))
                for (h in if (k.h == 1) listOf(40, 48, 56, 66, 80, 100, 130, 180) else listOf(105, 120, 140, 160, 180, 200, 229, 260, 300, 350, 420, 520))
                    for ((t, a) in listOf(7 to false, -12 to true, 21 to true)) {
                        val d = WData(if (a) "Brandýs nad Labem-Stará Boleslav" else "Lomnice", fc(t, if (a) "sněhové přeháňky" else "jasno"), if (a) listOf(alert) else emptyList(), items, "Hlavní zprávy", "Dnes 14:43", null, null, 49.4 to 16.4, now, if (k.id == "f_graf" && a) 3 else 0, 6, more = more, ticks = ticks(a))
                        val p = CheckPen(w.toFloat(), h.toFloat(), font)
                        Draw.paint(k.draw, p, Look("tmavy"), d)
                        count++
                        p.faults().firstOrNull()?.let { bad.putIfAbsent("${k.id} ${it.substringBefore(':')}", "${k.id} ${w}x$h písmo $font teplota $t: $it (celkem ${p.faults().size})") }
                    }
        println("widgety: $count kreseb")
        assertTrue(bad.values.joinToString("\n", "\n"), bad.isEmpty())
    }

    /** Hlavní widget musí ukázat celý týden na 4×2, i když plocha nahlásí kdeco. */
    @Test fun tydenNaHodinachVzdy() {
        val names = listOf("Ne", "Po", "Út", "St", "Čt", "Pá", "So")
        for (w in listOf(300, 316, 333, 357, 382, 400, 416)) for (h in listOf(152, 160, 180, 200, 229, 240, 280)) for (font in listOf(.88f, 1.08f)) for (t in listOf(3, 24)) {
            val p = CheckPen(w.toFloat(), h.toFloat(), font)
            Draw.paint("w_hodiny", p, Look("obloha"), WData("Lomnice", fc(t, "zataženo"), home = 49.4 to 16.4, now = now))
            val got = p.all.map { it.s }
            assertTrue("$w $h $font: $got", names.all { it in got })
        }
    }

    /** Každá výška pohledu musí v každém tvaru widgetu ukázat něco jiného: čím výš, tím větší kus mapy. */
    @Test fun vyskyRadaruSeLisi() {
        for (w in listOf(170, 333, 382, 416)) for (h in listOf(110, 150, 190, 240, 330, 420)) {
            val k = Draw.ZOOMS.indices.map { Draw.view(w.toFloat(), h.toFloat(), 49.4 to 16.4, it)[2] }
            assertTrue("$w $h $k", k[0] < k[1] * .85f && k.zipWithNext().all { (a, b) -> a <= b })
            val v = Draw.view(w.toFloat(), h.toFloat(), null, 0)
            assertTrue("okraj $w $h", v[0] >= Draw.WIDE[0] - 1 && v[1] >= Draw.WIDE[1] - 1 && v[0] + w / v[2] <= Draw.WIDE[0] + Draw.WIDE[2] + 1 && v[1] + h / v[2] <= Draw.WIDE[1] + Draw.WIDE[3] + 1)
        }
    }

    @Test fun radarMaPopiskyUvnitr() {
        for (w in listOf(110, 170, 250, 333, 381, 520)) for (h in listOf(110, 160, 200, 229, 320)) for (font in listOf(.88f, 1.08f)) for (kind in listOf("mapa", "letecka")) {
            val p = CheckPen(w.toFloat(), h.toFloat(), font)
            Draw.drawCredit(p, kind, p.w)
            assertTrue("$w $h ${p.faults()}", p.faults().none { "malé" !in it })
        }
        // města i státy na všech výškách pohledu: nic přes sebe a nic uříznuté okrajem
        val towns = List(400) { Triple("Městečko $it", (it * 37 % 598).toFloat(), (it * 91 % 378).toFloat()) }
        for (w in listOf(110, 170, 250, 333, 381, 520)) for (h in listOf(110, 160, 200, 229, 320)) for (z in Draw.ZOOMS.indices) for (style in listOf("seda", "tmava")) {
            val p = CheckPen(w.toFloat(), h.toFloat(), 1.08f)
            Draw.mapTop(p, Look("tmavy"), WData(map = RadarMap(emptyList(), emptyList(), towns.take(14), towns), home = 49.4 to 16.4, now = now, style = style), z)
            assertTrue("mapa $w $h $z ${p.faults()}", p.faults().isEmpty())
        }
    }
}
