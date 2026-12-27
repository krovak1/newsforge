package cz.marek.newsforge

import java.awt.*
import java.awt.font.TextAttribute
import java.awt.geom.*
import java.awt.image.BufferedImage
import java.io.File
import java.time.LocalDate
import javax.imageio.ImageIO
import kotlin.math.sin

/** Náhledy widgetů kreslené stejným kódem jako v telefonu (Draw.kt), jen přes Java2D. Spouští ho nahledy.sh. Zprávy i počasí jsou smyšlené. */
class AwtPen(override val w: Float, override val h: Float, private val k: Float, private val face: Array<Font>) : Pen {
    val img = BufferedImage((w * k).toInt(), (h * k).toInt(), BufferedImage.TYPE_INT_ARGB)
    private val g: Graphics2D = img.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE); scale(k.toDouble(), k.toDouble())
    }
    private fun paint(f: Fill): Paint = if (f.a == f.b || f.x1 == f.x2 && f.y1 == f.y2) Color(f.a, true) else GradientPaint(f.x1, f.y1, Color(f.a, true), f.x2, f.y2, Color(f.b, true))
    private fun rr(x: Float, y: Float, w: Float, h: Float, r: Float) = RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2)
    override fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, f: Fill) { g.paint = paint(f); g.fill(rr(x, y, w, h, r)) }
    override fun circle(x: Float, y: Float, r: Float, f: Fill) { g.paint = paint(f); g.fill(Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r)) }
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, c: Int) { g.color = Color(c, true); g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(Line2D.Float(x1, y1, x2, y2)) }
    override fun poly(p: FloatArray, f: Fill?, stroke: Float, c: Int) {
        val s = Path2D.Float(); for (i in p.indices step 2) if (i == 0) s.moveTo(p[0], p[1]) else s.lineTo(p[i], p[i + 1])
        if (f != null) { s.closePath(); g.paint = paint(f); g.fill(s) } else { g.color = Color(c, true); g.stroke = BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(s) }
    }
    private fun f(size: Float, bold: Boolean) = face[if (bold) 1 else 0].deriveFont(size)
    override fun measure(s: String, size: Float, bold: Boolean) = f(size, bold).getStringBounds(s, g.fontRenderContext).width.toFloat()
    override fun text(s: String, x: Float, base: Float, size: Float, c: Int, bold: Boolean, align: Int, shadow: Boolean) {
        g.font = f(size, bold); val a = x - measure(s, size, bold) * align / 2
        if (shadow) { g.color = Color(0, 0, 0, 70); g.drawString(s, a + .5f, base + .9f); g.color = Color(0, 0, 0, 40); g.drawString(s, a, base + 1.6f) }
        g.color = Color(c, true); g.drawString(s, a, base)
    }
    override fun image(img: Any, x: Float, y: Float, w: Float, h: Float, r: Float) {
        img as BufferedImage; val z = maxOf(w / img.width, h / img.height)
        clip(x, y, w, h, r) { g.drawImage(img, AffineTransform(z, 0f, 0f, z, x + (w - img.width * z) / 2, y + (h - img.height * z) / 2), null) }
    }
    override fun stretch(img: Any, x: Float, y: Float, w: Float, h: Float, alpha: Float) {
        img as BufferedImage; g.composite = AlphaComposite.SrcOver.derive(alpha); g.drawImage(img, AffineTransform(w / img.width, 0f, 0f, h / img.height, x, y), null); g.composite = AlphaComposite.SrcOver
    }
    override fun clip(x: Float, y: Float, w: Float, h: Float, r: Float, f: () -> Unit) { val o = g.clip; g.clip(rr(x, y, w, h, r)); f(); g.clip = o 
        // ořez v Javě má zubaté rohy, u celého widgetu se proto vyhladí
        if (x == 0f && y == 0f && w == this.w && h == this.h) { g.composite = AlphaComposite.DstOut; g.color = Color.BLACK; g.fill(Area(Rectangle2D.Float(-1f, -1f, w + 2, h + 2)).apply { subtract(Area(rr(x, y, w, h, r))) }); g.composite = AlphaComposite.SrcOver }
    }
    fun put(o: AwtPen, x: Float, y: Float) = g.drawImage(o.img, AffineTransform(1 / k, 0f, 0f, 1 / k, x, y), null)
}

val NOW = Core.date("2026-12-27T14:43:00+01:00")

fun forecast(icon: String, text: String, t: Int): Forecast {
    val h0 = NOW / Core.HOUR * Core.HOUR
    val ic = listOf("cloud", "cloud", "rain", "rain", "sleet", "moon", "moon", "partly", "sun", "partly")
    val d = listOf(Triple("cloud", 7 to 0, 0.0), Triple("cloud", 6 to 0, .3), Triple("partly", 6 to 1, 0.0), Triple("sun", 7 to 1, 0.0), Triple("rain", 5 to 2, 6.4), Triple("snow", 1 to -4, 5.1), Triple("partly", -1 to -8, 0.0), Triple("storm", 9 to 3, 12.0), Triple("fog", 4 to 0, 0.0), Triple("sleet", 2 to -1, 2.2))
    return Forecast("yr", t, text, icon, 4, 86, t - 5, List(30) { Hour(h0 + it * Core.HOUR, Math.round(t - 2 + 3 * sin((it + 2) / 3.6)).toInt(), ic[it / 2 % 10], if (it in 4..9) (it - 3) * .4 else 0.0) },
        d.mapIndexed { i, x -> Day(LocalDate.parse("2026-12-27").plusDays(i.toLong()).toString(), x.second.first, x.second.second, x.third, x.first, "") })
}

/** Smyšlené fotky: hory, město, moře, les. */
fun photo(n: Int): BufferedImage {
    val b = BufferedImage(640, 420, BufferedImage.TYPE_INT_RGB); val g = b.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    val sky = listOf(0xF7B267 to 0x6D597A, 0x8EC5FC to 0xE0F0FF, 0x355C7D to 0xF67280, 0xBFD7EA to 0x6B8F9C)[n % 4]
    g.paint = GradientPaint(0f, 0f, Color(sky.first), 0f, 420f, Color(sky.second)); g.fillRect(0, 0, 640, 420)
    val r = java.util.Random(n * 31L + 5)
    for (k in 0..3) {
        val base = 170 + k * 62; g.color = Color(listOf(0x5B6B8C, 0x44546E, 0x2F3E52, 0x1D2835)[k])
        val p = Path2D.Float(); p.moveTo(0f, 420f); var x = 0f; p.lineTo(0f, base.toFloat())
        if (n % 2 == 1) while (x < 660) { val w = 34 + r.nextInt(50); val h = r.nextInt(100); p.lineTo(x, base - h.toFloat()); p.lineTo(x + w, base - h.toFloat()); x += w }
        else while (x < 700) { x += 40 + r.nextInt(70); p.lineTo(x, base - r.nextInt(100).toFloat()) }
        p.lineTo(700f, 420f); p.closePath(); g.fill(p)
    }
    if (n % 2 == 0) { g.color = Color(255, 244, 214, 220); g.fillOval(430, 60, 64, 64) }
    return b
}

val ITEMS = listOf(Item("Sníh zasypal Vysočinu, silničáři vyjeli se všemi sypači a prosí řidiče o trpělivost", "Denní listy", "před 14 min", "5", "cesko", photo(0), 4),
    Item("Severské země otevřely nejdelší podmořský tunel pro vlaky", "Ranní kurýr", "před 35 min", "4,5", "svet", photo(1), 2), Item("Hokejisté otočili zápas ze stavu 0:3 a slaví postup", "Sportovní archa", "před 1 h", "", "sport", null, 1),
    Item("Domácnosti loni ušetřily víc než kdykoli za deset let, hlavně díky levnější energii", "Zprávy 7", "před 1 h", "4", "ekonomika", photo(3)), Item("Den na nově objevené planetě trvá tři hodiny", "Technika dnes", "před 2 h", "", "veda", photo(2)),
    Item("Z Tišnova pojede od jara nová cyklostezka podél Svratky", "Moravský den", "před 3 h", "3", "region", null))

fun rain(): BufferedImage {
    val b = BufferedImage(Weather.RW, Weather.RH, BufferedImage.TYPE_INT_ARGB); val g = b.createGraphics()
    for ((r, c) in listOf(1f to 0x3000A8, .8f to 0x006CC0, .6f to 0x00A000, .4f to 0x34D800, .18f to 0xE0DC00)) { g.color = Color(c); val q = java.util.Random(4)
        for (i in 0 until 70) { val t = i / 70f; val x = 90 + t * 260 + q.nextInt(70); val y = 360 - t * 330 + q.nextInt(50); val s = (10 + q.nextInt(36)) * r; g.fill(Ellipse2D.Float(x - s, y - s * .7f, 2 * s, 1.4f * s)) } }
    return b
}

/** Smyšlené kurzy do náhledů. */
val TICKS = listOf(listOf("HBH.DE", "Hornbach Holding", 96.4, 2.7, 1), listOf("VOW3.DE", "Volkswagen", 69.44, 1.12, 2), listOf("HUSQ-B.ST", "Husqvarna", 32.31, .47, 3), listOf("AT0000A2STH3", "Erste Stock Value CZK", 139.27, -.01, 4), listOf("CEZ.PR", "ČEZ", 1274.0, -2.0, 5),
    listOf("BZ=F", "Ropa Brent", 87.94, -.28, 6), listOf("RB=F", "Benzin (galon)", 2.4259, .0036, 7), listOf("EURCZK=X", "Euro", 24.416, .0045, 8), listOf("BTC-USD", "Bitcoin", 49947.3, 598.4, 9)).map { (s, n, c, d, k) ->
    val r = java.util.Random((k as Int).toLong()); var x = (c as Double) - (d as Double); val step = Math.max(Math.abs(d), c * .002) / 6
    val v = List(34) { i -> x += (r.nextDouble() - .5) * step * 2 + (c - x) / (34 - i); x }
    Tick(s as String, n as String, Quote(c, d, d / (c - d) * 100, v + c, NOW, if (s.startsWith("AT")) "CZK" else null)) }

fun main(a: Array<String>) {
    val out = File(a[0]); val res = File(a[1])
    val face = arrayOf(Font.createFont(Font.TRUETYPE_FONT, File(a[2])), Font.createFont(Font.TRUETYPE_FONT, File(a[3])))
    val m = Json.parse(File(a[4]).readText()) as Map<*, *>
    fun lines(k: String) = (m[k] as List<*>).map { l -> (l as List<*>).map { (it as Number).toDouble() }.chunked(2).flatMap { (o, la) -> Weather.pixel(la, o).let { listOf(it.first.toFloat(), it.second.toFloat()) } }.toFloatArray() }
    val map = RadarMap(lines("staty"), lines("kraje"), (m["mesta"] as List<*>).map { it as List<*> }.map { c -> Weather.pixel((c[1] as Number).toDouble(), (c[2] as Number).toDouble()).let { Triple(c[0] as String, it.first.toFloat(), it.second.toFloat()) } }, wide = lines("evropa"))
    val alert = Alert("Silné sněžení", 3, NOW, NOW, "V polohách nad 400 metrů napadne 15 až 25 cm nového sněhu.", "", "")
    val more = mapOf("hours" to List(24) { i -> mapOf("h" to NOW + i * Core.HOUR, "p" to 60L, "w" to 5L, "g" to 11L, "dir" to 290L) }, "days" to listOf(mapOf("d" to Weather.local(NOW).first, "p" to 65L)), "air" to mapOf("aqi" to 27L), "bio" to mapOf("level" to 1L))
    fun data(ic: String, text: String, t: Int, al: Boolean = false) = WData("Lomnice", forecast(ic, text, t), if (al) listOf(alert) else emptyList(), ITEMS, "Hlavní zprávy", "Dnes 14:43", map, null, 49.405 to 16.414, NOW, 0, 6, more = more, ticks = TICKS)
    val img = rain()
    fun sportItems() = listOf(Item("Hokejisté otočili zápas ze stavu 0:3 a slaví postup", "Sportovní archa", "před 20 min", "5", "sport", photo(1), 3), Item("Fotbalový klub otevřel nový stadion dětem", "Ranní kurýr", "před 50 min", "4,5", "sport", photo(3)),
        Item("Biatlonistka ujela soupeřkám v posledním kole", "Sportovní archa", "před 1 h", "5", "sport", photo(2), 1), Item("Tenisový turnaj v Brně zná finalisty", "Zprávy 7", "před 2 h", "4", "sport", null), Item("Závodník z Tišnova vyrazil na rallye", "Moravský den", "před 3 h", "3", "sport", photo(0)))

    /** Zkušební podklad místo stažené mapy: hranice musejí přesně sedět na ty kreslené. */
    val fake = BufferedImage(1196, 756, BufferedImage.TYPE_INT_RGB).also { b ->
        val g = b.createGraphics(); g.paint = GradientPaint(0f, 0f, Color(0x4F6B3C), 1196f, 756f, Color(0x8A8455)); g.fillRect(0, 0, 1196, 756); g.scale(2.0, 2.0); g.color = Color(0xFF5577); g.stroke = BasicStroke(2.4f)
        for (q in map.states) { val s = Path2D.Float(); for (i in q.indices step 2) if (i == 0) s.moveTo(q[0], q[1]) else s.lineTo(q[i], q[i + 1]); g.draw(s) }
    }
    fun widget(id0: String, l: Look, dd: WData, w: Float, h: Float, k: Float): AwtPen {
        val id = Draw.KIND.getValue(id0).draw; val sport = id0[0] == 's'; val rowsOf = if (sport) sportItems() else ITEMS
        val d0 = if (sport) WData(dd.city, dd.fc, dd.alerts, rowsOf, "Sport", dd.updated, dd.map, null, dd.home, NOW, 0, 5, sport = true) else dd
        val p = AwtPen(w, h, k, face)
        val d = if (l.accent2 == 1) WData(d0.city, d0.fc, d0.alerts, map = map, base = Base("letecka", fake, 0f, 0f, 598f, 378f), home = d0.home, now = NOW) else if (id.startsWith("r_") && l.accent2 != 2) WData(d0.city, d0.fc, d0.alerts, map = map, home = d0.home, now = NOW, style = "seda") else d0
        if (id.startsWith("r_")) {
            val mh = if (id == "r_pocasi" && h >= 240) h - 132 else h
            val q = AwtPen(w, mh, k, face); val zoom = if (id == "r_okoli") 3 else 1
            Draw.mapBase(q, l, d, zoom); Draw.mapFrame(q, img, d, zoom); Draw.mapTop(q, l, d, zoom); Draw.drawCredit(q, d.base?.kind, w); Draw.chip(q, "14:40", w - 10, mh - 36, false, if (w < 220) 0 else 1)
            p.put(q, 0f, 0f)
            if (mh < h) { val s = AwtPen(w, 126f, k, face); Draw.strip(s, Look("obloha"), d); p.put(s, 0f, mh + 6) }
            return p
        }
        Draw.paint(id, p, l, d)
        return p
    }
    fun size(k: Kind) = (if (k.w == 4) 350f else 168f) to when (k.h) { 1 -> 70f; 2 -> if (k.w == 4) 200f else 168f; 3 -> 230f; 4 -> 310f; else -> 400f }

    // náhledy do nabídky widgetů v telefonu
    res.mkdirs()
    for (k in Draw.KINDS) { val (w, h) = size(k); ImageIO.write(widget(k.id, Look(k.bg), data(if (k.id == "w_velke") "snow" else "partly", if (k.id == "w_velke") "sněžení" else "polojasno", if (k.id == "w_velke") -1 else 7, k.id == "w_velke"), w, h, 1.7f).img, "png", File(res, "nahled_${k.id}.png")) }

    // pozadí podle počasí a denní doby
    val sky = listOf("Slunečno|sun|jasno|24|2026-07-10T13:20", "Polojasno|partly|polojasno|17|2026-05-10T11:05", "Zataženo|cloud|zataženo|7|2026-12-27T14:43", "Déšť|rain|déšť|9|2026-10-12T10:30", "Bouřka|storm|bouřky|21|2026-07-18T17:10", "Sněžení|snow|sněžení|-2|2026-12-27T11:15", "Mlha|fog|mlha|3|2026-11-08T09:40", "Západ slunce|sun|jasno|19|2026-08-20T19:55", "Jasná noc|moon|jasno|2|2026-12-27T22:18", "Sněžení v noci|snow|sněžení|-6|2026-12-27T21:05")
    val o = AwtPen(752f, 5 * 236f + 16, 2f, face)
    o.rect(0f, 0f, o.w, o.h, 0f, Fill(0xFF1B2130.toInt()))
    sky.forEachIndexed { i, s -> val v = s.split('|'); val now = Core.date(v[4] + ":00+02:00")!!.let { if (v[4][5] == '1' && v[4][6] != '0') it + 3600_000 else it }
        val p = AwtPen(350f, 200f, 2f, face)
        Draw.paint("w_hodiny", p, Look("obloha"), WData("Lomnice", forecast(v[1], v[2], v[3].toInt()), home = 49.405 to 16.414, now = now))
        val x = 17f + i % 2 * 367; val y = 14f + i / 2 * 236
        o.text(v[0], x + 4, y + 11, 13f, -1); o.put(p, x, y + 18) }
    ImageIO.write(o.img, "png", File(out, "widgety-pozadi.png"))

    fun sheet(name: String, cols: Int, cw: Float, list: List<Pair<String, AwtPen>>) {
        val rows = ArrayList<ArrayList<Pair<String, AwtPen>>>(); var x = 0f
        for (e in list) { val sp = e.second.w + 16; if (rows.isEmpty() || x + sp > cols * cw + 16) { rows += ArrayList<Pair<String, AwtPen>>(); x = 0f }; rows.last() += e; x += sp }
        val total = rows.sumOf { r -> r.maxOf { it.second.h }.toDouble() + 42 }.toFloat() + 14
        val s = AwtPen(cols * cw + 32, total, 1.6f, face)
        s.rect(0f, 0f, s.w, s.h, 0f, Fill(0xFF1B2A6B.toInt(), 0xFF1E7F8C.toInt(), 0f, 0f, s.w * .4f, s.h))
        var y = 8f
        for (r in rows) { var q = 16f; for ((n, p) in r) { s.text(n, q + 4, y + 18, 13f, -1, true, 0, true); s.put(p, q, y + 26); q += p.w + 16 }; y += r.maxOf { it.second.h } + 42 }
        ImageIO.write(s.img, "png", File(out, name))
    }
    // zkouška všech druhů v různých poměrech stran, jak je umí roztáhnout plocha
    if (a.size > 5) for ((g, l) in Draw.KINDS.groupBy { it.group }) {
        val sizes = mapOf(1 to listOf(357f to 58f, 300f to 92f, 260f to 66f), 2 to listOf(382f to 240f, 382f to 180f, 333f to 200f, 382f to 155f), 3 to listOf(357f to 214f, 357f to 160f, 250f to 260f), 4 to listOf(357f to 322f, 357f to 240f, 250f to 330f), 5 to listOf(357f to 430f, 280f to 330f))
        val small = listOf(170f to 106f, 170f to 214f, 120f to 120f)
        val o = "obloha"
        sheet("zkouska-$g.png", 3, 366f, l.flatMap { k -> (if (k.w == 2) (if (k.h == 1) listOf(170f to 60f, 170f to 106f, 84f to 60f) else small) else sizes.getValue(k.h)).map { (x, y) -> "${k.id} ${x.toInt()}x${y.toInt()}" to widget(k.id, Look(if (k.id[0] == 'w') o else k.bg), data("rain", "déšť se sněhem", -12, k.id != "w_hodiny"), x, y, 1.6f) } })
    }
    if (a.size > 5) sheet("zkouska-podklad.png", 2, 366f, listOf(357f to 214f, 250f to 260f, 170f to 170f, 357f to 108f).map { (x, y) -> "podklad" to widget(if (x < 200) "r_okoli" else "r_mapa", Look("tmavy", 100, 0, 1), data("rain", "", 5), x, y, 1.6f) })
    fun w(id: String, l: Look, d: WData) = Draw.KIND.getValue(id).let { k -> size(k).let { (a, b) -> k.name to widget(id, l, d, a, b, 1.6f) } }
    val day = data("partly", "polojasno", 7)
    sheet("widgety-pocasi.png", 2, 366f, listOf(w("w_hodiny", Look("obloha"), data("cloud", "zataženo", 7)), w("w_velke", Look("obloha"), data("snow", "sněžení", -1, true)), w("w_dny", Look("tmavy"), day), w("w_hodin", Look("obloha"), day),
        w("w_radek", Look("svetly"), day), w("w_radek", Look("sklo"), data("moon", "jasno", 2)), w("w_male", Look("obloha"), data("moon", "jasno", 2)), w("w_male", Look("obloha"), data("sun", "jasno", 21)), w("w_male", Look("barva"), data("rain", "přeháňky", 9, true)), w("w_mini", Look("sklo"), day), w("w_detail", Look("obloha"), day), w("w_detail", Look("svetly"), data("rain", "déšť", 5, true))))
    val fin = data("cloud", "", 5)
    sheet("widgety-finance.png", 2, 366f, listOf(w("f_prehled", Look("tmavy"), fin), w("f_graf", Look("barva"), fin), w("f_velke", Look("tmavy"), fin), w("f_seznam", Look("svetly"), fin), w("f_seznam", Look("sklo"), fin), w("f_radek", Look("tmavy"), fin), w("f_mala", Look("tmavy"), fin), w("f_mala", Look("svetly"), fin)))
    sheet("widgety-sport.png", 2, 366f, listOf(w("s_seznam", Look("tmavy"), day), w("s_seznam", Look("svetly"), day), w("s_velka", Look("tmavy"), day), w("s_titulky", Look("barva"), day), w("s_radek", Look("tmavy"), day), w("s_mala", Look("tmavy"), day)))
    // stejný radar na všech podkladech a z různých výšek
    fun rad(z: Int, bg: String, style: String, b: Boolean, w: Float = 350f, h: Float = 210f): AwtPen {
        val q = AwtPen(w, h, 1.6f, face); val l = Look(bg)
        val towns = (Json.parse(File(a[4]).resolveSibling("obce.json").readText()) as List<*>).map { it as List<*> }.filter { (it[4] as Number).toInt() > 800 }.sortedByDescending { (it[4] as Number).toInt() }
            .map { t -> Weather.pixel((t[1] as Number).toDouble(), (t[2] as Number).toDouble()).let { Triple(t[0] as String, it.first.toFloat(), it.second.toFloat()) } }
        val d = WData(map = RadarMap(map.states, map.regions, map.cities, towns, map.wide), base = if (b) Base("letecka", fake, 0f, 0f, 598f, 378f) else null, home = 49.405 to 16.414, now = NOW, style = style)
        Draw.mapBase(q, l, d, z); Draw.mapFrame(q, img, d, z); Draw.mapTop(q, l, d, z); Draw.drawCredit(q, d.base?.kind, w); Draw.chip(q, "14:40", w - 10, h - 36, false, 1)
        return q
    }
    sheet("widgety-radar.png", 2, 366f, listOf("Šedá, nejvýš" to rad(0, "puvodni", "seda", false), "Šedá, celé Česko" to rad(1, "puvodni", "seda", false), "Tmavá, kraj" to rad(2, "puvodni", "tmava", false), "Šedá světlá, okolí" to rad(3, "svetly", "seda", false), "Šedá, město" to rad(4, "puvodni", "seda", false), w("r_pocasi", Look("puvodni"), day)))
    if (a.size > 5) sheet("zkouska-vyska.png", 2, 382f, listOf(382f to 240f, 382f to 150f, 180f to 180f).flatMap { (x, y) -> listOf("nejvýš" to rad(0, "puvodni", "seda", false, x, y), "nejvýš tmavá" to rad(0, "puvodni", "tmava", false, x, y), "Česko" to rad(1, "puvodni", "seda", false, x, y)) })
    if (a.size > 5) sheet("zkouska-tony.png", 3, 366f, Draw.TONES.flatMap { (k, n) -> listOf("$n snímek" to rad(1, k, "seda", true), "$n šedá" to rad(0, k, "seda", false), "$n tmavá" to rad(3, k, "tmava", false)) })
    sheet("widgety-zpravy.png", 2, 366f, listOf(w("n_seznam", Look("tmavy"), day), w("n_seznam", Look("svetly"), day), w("n_velka", Look("tmavy"), day), w("n_titulky", Look("barva"), day), w("m_prehled", Look("obloha"), data("rain", "déšť", 5)), w("n_mala", Look("tmavy"), day), w("n_radek", Look("tmavy"), day), w("n_radek", Look("svetly"), day)))
}
