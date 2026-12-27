package cz.marek.newsforge

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Podklady radaru: barevná mapa (OpenStreetMap) a letecké snímky (Sentinel-2 cloudless 2017 od EOX, CC BY 4.0).
 * Hotový výřez se drží v telefonu 30 dní, takže se dlaždice nestahují při každém překreslení.
 */
object Maps {
    val KINDS = listOf("mapa" to "Mapa", "letecka" to "Letecká", "seda" to "Šedá", "tmava" to "Tmavá")
    private const val KEEP = 30 * 24 * Core.HOUR
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val mem = LinkedHashMap<String, Base>()

    fun kind(own: String = ""): String = own.ifEmpty { Store.get("opt:map", "mapa") }.takeIf { k -> KINDS.any { it.first == k } } ?: "mapa"

    /** Kreslený podklad; šedý se ukáže i místo mapy, která se nepodařila načíst. */
    fun style(kind: String) = if (kind == "tmava") "tmava" else "seda"

    /** Proč se mapa teď neukazuje; prázdné = v pořádku. */
    var problem by mutableStateOf("")
        private set
    private val failed = ConcurrentHashMap<String, Long>()

    /** Podklad pro danou výšku pohledu (Draw.ZOOMS); null = kreslený, nebo se ho nepodařilo načíst. */
    suspend fun get(kind: String, home: Pair<Double, Double>?, zoom: Int): Base? {
        if (kind == "tmava" || kind == "seda") return null
        val near = zoom > 2 && home != null
        val z = if (zoom == 0) 7 else if (!near) 8 else if (zoom == 3) 9 else 10
        // výřez po větších krocích, aby se při malém posunu místa nestahoval znovu
        val r = if (zoom == 0) Draw.WIDE else if (!near) floatArrayOf(0f, 0f, Weather.RW.toFloat(), Weather.RH.toFloat()) else Weather.pixel(home!!.first, home.second).let { (x, y) ->
            val w = if (zoom == 3) 300f else 140f; val h = if (zoom == 3) 220f else 100f; val step = if (zoom == 3) 20f else 10f
            fun at(c: Double, len: Float, all: Float) = (floor((c.toFloat() - len / 2) / step) * step).coerceIn(0f, all - len)
            floatArrayOf(at(x, w, Weather.RW.toFloat()), at(y, h, Weather.RH.toFloat()), w, h)
        }
        val key = "$kind-$z-${r[0].toInt()}-${r[1].toInt()}-${r[2].toInt()}"
        return locks.getOrPut(key) { Mutex() }.withLock {
            synchronized(mem) { mem[key] } ?: withContext(Dispatchers.IO) {
                val f = App.file("podklad-$key.jpg")
                val old = f.exists() && System.currentTimeMillis() - f.lastModified() > KEEP
                var img = if (f.exists() && !old) BitmapFactory.decodeFile(f.path, RGB) else null
                if (img == null && System.currentTimeMillis() - (failed[key] ?: 0) < 30_000) return@withContext null
                if (img == null) {
                    img = try { (if (kind == "mapa") tiles(r, z) else photo(r, z)).also { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }; failed.remove(key); problem = "" } }
                        catch (e: java.io.IOException) {
                            Log.w("NewsForge", "podklad $key: $e"); failed[key] = System.currentTimeMillis()
                            (if (f.exists()) BitmapFactory.decodeFile(f.path, RGB) else null).also { if (it == null) problem = "Mapu se nepodařilo stáhnout: ${Net.reason(e)}. Zatím je tu šedá." }
                        }
                }
                // staré výřezy z jiných míst uklidit
                App.ctx.filesDir.listFiles { x -> x.name.startsWith("podklad-") && x != f && System.currentTimeMillis() - x.lastModified() > KEEP }?.forEach { it.delete() }
                img?.let { Base(kind, it, r[0], r[1], r[2], r[3]) }
            }?.also { synchronized(mem) { mem[key] = it; if (mem.size > 4) mem.remove(mem.keys.first()) } }
        }
    }

    private val RGB = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }

    /** Bod radaru → bod světové mapy daného přiblížení (dlaždice 256 × 256). */
    private fun world(x: Double, y: Double, z: Int): Pair<Double, Double> {
        val n = 256.0 * (1 shl z)
        val k = (Weather.EAST - Weather.WEST) / 360 * n / Weather.RW
        return (Weather.WEST + 180) / 360 * n + x * k to (1 - Weather.merc(Weather.NORTH) / PI) / 2 * n + y * ((Weather.merc(Weather.NORTH) - Weather.merc(Weather.SOUTH)) / (2 * PI) * n / Weather.RH)
    }

    private suspend fun tiles(r: FloatArray, z: Int): Bitmap {
        val (x0, y0) = world(r[0].toDouble(), r[1].toDouble(), z)
        val (x1, y1) = world((r[0] + r[2]).toDouble(), (r[1] + r[3]).toDouble(), z)
        val out = Bitmap.createBitmap((x1 - x0).toInt(), (y1 - y0).toInt(), Bitmap.Config.RGB_565)
        val list = (floor(x0 / 256).toInt()..floor(x1 / 256).toInt()).flatMap { x -> (floor(y0 / 256).toInt()..floor(y1 / 256).toInt()).map { x to it } }
        val got = coroutineScope { list.chunked(4).flatMap { l -> l.map { (x, y) -> async(Dispatchers.IO) { Triple(x, y, Net.fetch("https://tile.openstreetmap.org/$z/$x/$y.png").bytes) } }.awaitAll() } }
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        for ((x, y, b) in got) BitmapFactory.decodeByteArray(b, 0, b.size)?.let { c.drawBitmap(it, (x * 256 - x0).toFloat(), (y * 256 - y0).toFloat(), p) }
        return out
    }

    private fun photo(r: FloatArray, z: Int): Bitmap {
        val n = 256.0 * (1 shl z)
        val (x0, y0) = world(r[0].toDouble(), r[1].toDouble(), z)
        val (x1, y1) = world((r[0] + r[2]).toDouble(), (r[1] + r[3]).toDouble(), z)
        val e = 20_037_508.342789244
        fun mx(x: Double) = "%.1f".format(java.util.Locale.ROOT, (x / n * 2 - 1) * e)
        fun my(y: Double) = "%.1f".format(java.util.Locale.ROOT, (1 - y / n * 2) * e)
        val b = Net.fetch("https://tiles.maps.eox.at/wms?service=WMS&version=1.1.1&request=GetMap&layers=s2cloudless-2017_3857&styles=&srs=EPSG:3857&bbox=${mx(x0)},${my(y1)},${mx(x1)},${my(y0)}" +
            "&width=${(x1 - x0).toInt()}&height=${(y1 - y0).toInt()}&format=image/jpeg").bytes
        return BitmapFactory.decodeByteArray(b, 0, b.size, RGB) ?: throw java.io.IOException("snímek nejde přečíst")
    }
}
