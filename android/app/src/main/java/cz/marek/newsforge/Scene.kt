package cz.marek.newsforge

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Živé pozadí widgetů: obloha s krajinou podle počasí a denní doby. */
object Scene {
    private fun argb(a: Float, c: Int) = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or (c and 0xFFFFFF)
    private fun mix(a: Int, b: Int, t: Float): Int { fun k(s: Int) = (((a shr s) and 255) * (1 - t) + ((b shr s) and 255) * t).toInt()
        return (k(16) shl 16) or (k(8) shl 8) or k(0) }
    private fun rnd(i: Int, k: Int): Float {
        var x = i * 374_761_393 + k * 668_265_263
        x = (x xor (x ushr 13)) * 1_274_126_177; x = (x xor (x ushr 16)) * 1_103_515_245
        return ((x ushr 8) and 1023) / 1023f
    }

    private fun disc(p: Pen, x: Float, y: Float, r: Float, dusk: Boolean, o: Float) = p.circle(x, y, r, Fill(argb(o, 0xFFF6CF), argb(o, if (dusk) 0xFF9D42 else 0xFFCB45), x - r * .55f, y - r * .9f, x + r * .55f, y + r))

    /** Mrak z kruhů se společným přechodem, takže splynou v jeden tvar. */
    private fun cloud(p: Pen, x: Float, y: Float, s: Float, top: Int, low: Int, seed: Int) {
        val g = Fill(top, low, 0f, y - s * .42f, 0f, y + s * .2f)
        p.rect(x - s * .98f, y - s * .12f, s * 1.96f, s * .29f, s * .145f, g)
        for (i in 0..6) { val t = i / 6f; val a = sin(t * PI).toFloat()
            p.circle(x + (t - .5f) * s * 1.75f, y - s * .02f - a * s * (.10f + rnd(seed + i, 21) * .14f), s * (.15f + a * (.12f + rnd(seed + i, 22) * .11f)), g) }
    }

    /** Slunce nebo měsíc s mraky kolem, střed ve vodorovném místě x. Kreslí se zvlášť, protože krajina se smí roztáhnout, ale kotouč musí zůstat kulatý. */
    fun body(p: Pen, ic: String, part: Int, o: Float, moon: Int, x: Float, tight: Boolean) {
        if (ic != "sun" && ic != "moon" && ic != "partly") return
        val y = 34f
        when (part) {
            0 -> disc(p, x, y, 17f, false, o)
            2 -> {
                p.circle(x, y, 14.5f, Fill(argb(o, 0x24345F)))
                val s = if (moon < 180) 14.5f else -14.5f; val k = cos(moon * PI / 180)
                p.poly(FloatArray(164) { i -> val n = i / 2; val t = if (n <= 40) -PI / 2 + PI * n / 40 else PI / 2 - PI * (n - 41) / 40; (if (i % 2 == 0) x + s * (if (n <= 40) 1.0 else k) * cos(t) else y + 14.5 * sin(t)).toFloat() }, Fill(argb(o, 0xFFFBE8), argb(o, 0xE6DDBB), x - 14, y - 14, x + 14, y + 14))
            }
        }
        val (a, b) = when (part) { 0 -> 0xEDF4FA to 0x9DC1DF; 1 -> 0xF0BC95 to 0x9B5E7A; else -> 0x546289 to 0x23305A }
        if (ic == "partly") {
            if (!tight) cloud(p, x + 45, 60f, 26f, argb(o, mix(a, b, .35f)), argb(o, b), 11)
            cloud(p, x + (if (tight) 0 else 4), 53f, if (tight) 24f else 28f, argb(o, a), argb(o, b), 5)
        } else if (ic == "sun" && !tight) cloud(p, x + 38, 57f, 23f, argb(o, a), argb(o, b), 3)
    }

    /** part: 0 den, 1 svítání nebo soumrak, 2 noc. moon: úhel fáze měsíce. at: kde v šířce je místo na slunce nebo měsíc, 0 nikde (zůstane jen záře). */
    fun paint(p: Pen, ic: String, part: Int, o: Float, r: Float, moon: Int, at: Float) {
        val w = p.w; val h = p.h; val u = min(h, 220f) / 200f
        val night = part == 2; val dusk = part == 1
        val wet = ic == "rain" || ic == "sleet" || ic == "storm"
        val clear = ic == "sun" || ic == "moon" || ic == "partly"
        // horní, střední a dolní barva oblohy
        val sky = when {
            ic == "storm" -> if (night) intArrayOf(0x0B0D1C, 0x1B1C36, 0x33304F) else intArrayOf(0x1C2036, 0x393C5C, 0x6A6484)
            wet -> if (night) intArrayOf(0x0D1420, 0x1B2736, 0x2F3E50) else intArrayOf(0x34465A, 0x52677D, 0x7D92A5)
            ic == "snow" -> if (night) intArrayOf(0x141D33, 0x2B3957, 0x52637F) else intArrayOf(0x57718F, 0x7F98B3, 0xB4C6D7)
            ic == "fog" -> if (night) intArrayOf(0x1B2129, 0x333B45, 0x535C66) else intArrayOf(0x66747F, 0x87949E, 0xA9B3BA)
            ic == "cloud" -> if (night) intArrayOf(0x131A26, 0x263140, 0x404C5C) else if (dusk) intArrayOf(0x3A4160, 0x7A6479, 0xBE8674) else intArrayOf(0x47607C, 0x6C87A2, 0x9BB0C2)
            night -> intArrayOf(0x070D24, 0x13204A, 0x2C3F78)
            dusk -> intArrayOf(0x2A2F6B, 0xA0527F, 0xF59A57)
            else -> intArrayOf(0x1160B8, 0x3E92DE, 0x8CCAF3)
        }
        val mid = h * .42f
        // barvy krajiny lehce ztlumené, aby byl text vždy čitelný; slunce, měsíc a blesk zůstávají jasné
        val dim = if (night) 0f else if (ic == "snow" || ic == "fog") .17f else .09f
        fun ff(c: Int, a: Float = 1f) = argb(a * o, c)
        fun f(c: Int, a: Float = 1f) = argb(a * o, mix(c, 0x0A1626, dim))
        p.rect(0f, 0f, w, h, r, Fill(f(sky[1]), f(sky[2]), 0f, mid, 0f, h * .8f))
        p.clip(0f, 0f, w, h, r) {
            p.rect(0f, 0f, w, mid, 0f, Fill(f(sky[0]), f(sky[1]), 0f, 0f, 0f, mid))
            fun glow(x: Float, y: Float, rr: Float, c: Int, a: Float) { for (i in 0 until 56) p.circle(x, y, rr * (1 - i / 56f), Fill(ff(c, a / 56 * (.45f + 1.5f * i / 56)))) }
            val sx = w * (if (at > 0) at else .74f); val sy = if (dusk) h * .50f else 34f * u
            if (night && clear) {
                for (i in 0 until (w * h / 700).toInt()) { val b = rnd(i, 4); p.circle(rnd(i, 1) * w, rnd(i, 2) * h * .62f, .35f + b * b * .95f, Fill(f(0xFFFFFF, .35f + rnd(i, 3) * .6f))) }
                glow(sx, sy, 62f * u, 0xBFD0FF, .32f)
            } else if (clear) {
                glow(sx, sy, (if (dusk) 130f else 100f) * u, if (dusk) 0xFFC070 else 0xFFF3C4, if (dusk) .55f else .6f)
                if (!dusk) for (i in 0 until 12) { val a = i * PI / 6 + .2; val q = .035; val l = (if (i % 2 == 0) 190f else 130f) * u
                    p.poly(floatArrayOf(sx, sy, sx + (l * cos(a - q)).toFloat(), sy + (l * sin(a - q)).toFloat(), sx + (l * cos(a + q)).toFloat(), sy + (l * sin(a + q)).toFloat()), Fill(ff(0xFFFFFF, .055f))) }
                // zapadající slunce je napůl za kopcem, proto patří do krajiny; jinak ho kreslí body()
                if (dusk && at > 0) disc(p, sx, sy, 17f * u, true, o)
            }
            fun cloud(x: Float, y: Float, s: Float, top: Int, low: Int, seed: Int) = cloud(p, x, y, s, f(top), f(low), seed)
            val ct: Int; val cl: Int
            when {
                ic == "storm" -> { ct = if (night) 0x34354F else 0x5B5E7C; cl = if (night) 0x16172A else 0x2A2C46 }
                wet -> { ct = if (night) 0x3C4B5E else 0x8495A6; cl = if (night) 0x1B2634 else 0x4B5E72 }
                ic == "snow" -> { ct = if (night) 0x4F6080 else 0xB9C8D7; cl = if (night) 0x293653 else 0x7E95AE }
                ic == "fog" -> { ct = if (night) 0x4A535E else 0xB3BCC3; cl = if (night) 0x323A44 else 0x8B98A2 }
                night -> { ct = if (ic == "partly") 0x546289 else 0x4B596C; cl = if (ic == "partly") 0x23305A else 0x253040 }
                dusk -> { ct = 0xFFC79B; cl = 0xA3617F }
                ic == "partly" -> { ct = 0xFFFFFF; cl = 0xA9CDEB }
                else -> { ct = 0xC0CEDB; cl = 0x71899F }
            }
            when (ic) {
                "sun", "moon", "partly" -> {}
                else -> for (i in 0 until (w / 34).toInt() + 3) { val back = i % 2 == 0; cloud(w * (i + .2f) / ((w / 34).toInt() + 2), (if (back) 6f else 20f + rnd(i, 31) * 18f) * u, (56f + rnd(i, 32) * 26f) * u, if (back) mix(ct, cl, .55f) else mix(ct, cl, .12f), if (back) mix(cl, sky[0], .4f) else cl, i * 9) }
            }
            if (ic == "storm") {
                glow(w * .72f, 58f * u, 95f * u, 0xD9D4FF, .5f)
                val b = floatArrayOf(.735f, 42f, .705f, 68f, .724f, 71f, .69f, 96f, .708f, 98f, .682f, 124f)
                val q = FloatArray(b.size) { if (it % 2 == 0) b[it] * w else b[it] * u }
                p.poly(q, null, 5.5f * u, f(0xC9C2FF, .4f)); p.poly(q, null, 2.1f * u, ff(0xFFFBE0))
                p.poly(floatArrayOf(q[6], q[7], q[6] - 17 * u, q[7] + 10 * u, q[6] - 14 * u, q[7] + 17 * u), null, 1.2f * u, f(0xFFFBE0, .8f))
            }
            // krajina: tři hřebeny, v zimě bílé
            val white = ic == "snow"
            val hill = when {
                white -> if (night) intArrayOf(0x51617F, 0x3F4E6C, 0x2E3B57) else intArrayOf(0xC3D2E0, 0xA3B7CB, 0x7891AB)
                night -> intArrayOf(0x1A2850, 0x111C3B, 0x0A122A).let { v -> if (clear) v else IntArray(3) { mix(v[it], 0x151B22, .6f) } }
                dusk -> intArrayOf(0x8A4A73, 0x57355F, 0x33264A)
                ic == "fog" -> intArrayOf(0x8E9AA2, 0x73818A, 0x5B6972)
                wet -> intArrayOf(0x4C6470, 0x36505A, 0x263D46).let { v -> if (ic == "storm") IntArray(3) { mix(v[it], 0x1F2038, .55f) } else v }
                ic == "cloud" -> intArrayOf(0x6B8794, 0x4C6F6F, 0x355557)
                else -> intArrayOf(0x5FA3B8, 0x3C8A72, 0x23694F)
            }
            fun ridge(k: Int, x: Float): Float { val b = floatArrayOf(.555f, .60f, .74f)[k]; val a = floatArrayOf(.045f, .035f, .04f)[k]
                return h * (b + a * sin(x / w * floatArrayOf(7.2f, 5.1f, 3.7f)[k] + floatArrayOf(.6f, 2.6f, 5.2f)[k]) + a * .45f * sin(x / w * floatArrayOf(17f, 13f, 9f)[k] + k)) }
            fun tree(x: Float, y: Float, s: Float, c: Int) { for (j in 0..2) { val t = y - s * (.25f * j); val z = s * (.27f - .06f * j); p.poly(floatArrayOf(x - z, t, x + z, t, x, t - s * .48f), Fill(f(c))) }
                if (white) for (j in 0..2) { val t = y - s * (.25f * j); val z = s * (.27f - .06f * j); p.poly(floatArrayOf(x - z * .55f, t - s * .20f, x + z * .55f, t - s * .20f, x, t - s * .48f), Fill(f(if (night) 0x9FB0CC else 0xF4F8FC, .9f))) } }
            for (k in 0..2) {
                val n = 60; val pts = FloatArray((n + 3) * 2)
                for (i in 0..n) { val x = w * i / n; pts[i * 2] = x; pts[i * 2 + 1] = ridge(k, x) }
                pts[n * 2 + 2] = w; pts[n * 2 + 3] = h; pts[n * 2 + 4] = 0f; pts[n * 2 + 5] = h
                val tc = if (white) (if (night) 0x26344C else 0x4F6B80) else mix(hill[k], 0x000000, .22f)
                if (k > 0) for (i in 0 until (w / (if (k == 1) 9 else 15)).toInt()) { if (rnd(i, 40 + k) < .55f) { val x = rnd(i, 42 + k) * w; tree(x, ridge(k, x) + 2, (if (k == 1) 9f else 15f) * u * (.75f + rnd(i, 44 + k) * .5f), tc) } }
                p.poly(pts, Fill(f(hill[k]), f(mix(hill[k], 0, if (white && !night) .10f else .22f)), 0f, h * (.55f + k * .08f), 0f, h))
                // vesnice s kostelem na prostředním hřebeni
                if (k == 1) for (i in 0 until 6) {
                    val x = w * .545f + i * 9.5f * u; val y = ridge(1, x) + 2.5f * u; val s = 6.2f * u
                    val wall = if (white && !night) 0x7D7470 else mix(hill[1], if (night) 0x0A0F1C else 0xF3EEE2, if (night) .45f else if (clear) .72f else .45f); val roof = if (white) (if (night) 0xA3B3CF else 0xF6FAFD) else mix(hill[1], if (night) 0x000000 else 0xB4543A, if (night) .5f else if (clear) .85f else .5f)
                    if (i == 2) { p.rect(x + 1, y - s * 2, s * .62f, s * 2, 0f, Fill(f(wall))); p.poly(floatArrayOf(x + .3f, y - s * 2, x + 1.7f + s * .62f, y - s * 2, x + 1 + s * .31f, y - s * 3.1f), Fill(f(roof))) }
                    p.rect(x, y - s * .7f, s * 1.15f, s * .75f, 0f, Fill(f(wall))); p.poly(floatArrayOf(x - .8f, y - s * .7f, x + s * 1.15f + .8f, y - s * .7f, x + s * .9f, y - s * 1.25f, x + s * .25f, y - s * 1.25f), Fill(f(roof)))
                    if (night || wet || dusk || ic == "fog") { p.rect(x + s * .2f, y - s * .5f, 1.5f * u, 1.7f * u, 0f, Fill(f(0xFFD479))); p.rect(x + s * .68f, y - s * .5f, 1.5f * u, 1.7f * u, 0f, Fill(f(0xFFD479, .85f))) }
                }
                if (ic == "fog") for (i in 0 until 6) { val y = ridge(k, w / 2) + (rnd(i, 50 + k) - .35f) * 30 * u; val x = rnd(i, 53 + k) * w; for (j in 0 until 8) { val t = 1 - j / 9f; p.rect(x - 120 * t, y - 9 * t * u, 240 * t, 18 * t * u, 9 * t * u, Fill(f(if (night) 0x8D99A6 else 0xE3E9ED, .045f))) } }
            }
            if (wet) {
                val n = (w * h / (if (ic == "storm") 420 else if (ic == "sleet") 900 else 560)).toInt()
                for (i in 0 until n) { val d = rnd(i, 60); val x = rnd(i, 61) * w * 1.15f; val y = rnd(i, 62) * h * 1.05f; val l = (7 + 10 * d) * u; val s = if (ic == "storm") .5f else .24f; p.line(x, y, x - l * s, y + l, .5f + .6f * d, f(0xDCEBFA, .16f + .26f * d)) }
            }
            if (white || ic == "sleet") for (i in 0 until (w * h / (if (white) 420 else 950)).toInt()) { val y = rnd(i, 72) * h; val low = y > h * .58f; val d = rnd(i, 70) * (if (low) .55f else 1f); p.circle(rnd(i, 71) * w, y, (.6f + 1.7f * d * d) * u, Fill(ff(0xFFFFFF, (if (low) .22f else .35f) + .45f * d))) }
        }
    }
}
