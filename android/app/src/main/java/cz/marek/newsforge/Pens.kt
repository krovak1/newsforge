package cz.marek.newsforge

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

/** Kreslení Draw.kt do obrázku; souřadnice v dp, [k] = obrazových bodů na dp. */
class BitmapPen(override val w: Float, override val h: Float, private val k: Float, bmp: Bitmap? = null, canvas: Canvas? = null) : Pen {
    val bitmap: Bitmap? = bmp ?: if (canvas == null) Bitmap.createBitmap(maxOf(1, (w * k).toInt()), maxOf(1, (h * k).toInt()), Bitmap.Config.ARGB_8888) else null
    private val g = (canvas ?: Canvas(bitmap!!)).also { if (canvas == null) it.scale(k, k) }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.SUBPIXEL_TEXT_FLAG)

    private fun fill(f: Fill): Paint = p.apply {
        reset2(); style = Paint.Style.FILL
        if (f.a == f.b || f.x1 == f.x2 && f.y1 == f.y2) color = f.a else { color = -1; shader = LinearGradient(f.x1, f.y1, f.x2, f.y2, f.a, f.b, Shader.TileMode.CLAMP) }
    }
    private fun stroke(width: Float, c: Int): Paint = p.apply { reset2(); style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = c }
    private fun reset2() { p.shader = null; p.clearShadowLayer(); p.alpha = 255 }

    override fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, f: Fill) { g.drawRoundRect(x, y, x + w, y + h, r, r, fill(f)) }
    override fun circle(x: Float, y: Float, r: Float, f: Fill) { g.drawCircle(x, y, r, fill(f)) }
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, c: Int) { g.drawLine(x1, y1, x2, y2, stroke(width, c)) }
    override fun poly(p: FloatArray, f: Fill?, stroke: Float, c: Int) {
        val s = Path()
        for (i in p.indices step 2) if (i == 0) s.moveTo(p[0], p[1]) else s.lineTo(p[i], p[i + 1])
        if (f != null) { s.close(); g.drawPath(s, fill(f)) } else g.drawPath(s, stroke(stroke, c))
    }

    private fun font(size: Float, bold: Boolean) = p.apply { reset2(); style = Paint.Style.FILL; textSize = size; typeface = if (bold) BOLD else Typeface.DEFAULT }
    override fun measure(s: String, size: Float, bold: Boolean) = font(size, bold).measureText(s)
    override fun text(s: String, x: Float, base: Float, size: Float, c: Int, bold: Boolean, align: Int, shadow: Boolean) {
        val a = x - measure(s, size, bold) * align / 2
        p.color = c
        if (shadow) p.setShadowLayer(1.6f, .4f, .8f, 0x80000000.toInt())
        g.drawText(s, a, base, p)
        p.clearShadowLayer()
    }

    override fun image(img: Any, x: Float, y: Float, w: Float, h: Float, r: Float) {
        img as Bitmap
        val z = maxOf(w / img.width, h / img.height)
        val dw = img.width * z; val dh = img.height * z
        // u fotek na výšku je to podstatné nahoře
        val top = if (img.height > img.width) y + (h - dh) * .2f else y + (h - dh) / 2
        clip(x, y, w, h, r) { p.reset2p(); g.drawBitmap(img, null, RectF(x + (w - dw) / 2, top, x + (w + dw) / 2, top + dh), p) }
    }
    private fun Paint.reset2p() { reset2(); color = -1 }

    override fun stretch(img: Any, x: Float, y: Float, w: Float, h: Float, alpha: Float) { p.reset2p(); p.alpha = (alpha * 255).toInt(); g.drawBitmap(img as Bitmap, null, RectF(x, y, x + w, y + h), p); p.alpha = 255 }

    override fun clip(x: Float, y: Float, w: Float, h: Float, r: Float, f: () -> Unit) {
        // clipPath má zubaté okraje, proto se rohy odmažou až z hotové vrstvy
        val a = RectF(x, y, x + w, y + h)
        g.saveLayer(a, null); g.clipRect(a)
        f()
        fill(Fill(-1)); p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        g.drawPath(Path().apply { fillType = Path.FillType.EVEN_ODD; addRect(RectF(x - 1, y - 1, x + w + 1, y + h + 1), Path.Direction.CW); addRoundRect(a, r, r, Path.Direction.CW) }, p)
        p.xfermode = null
        g.restore()
    }

    companion object { private val BOLD: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
}
