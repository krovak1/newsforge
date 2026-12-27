package cz.marek.newsforge

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Místo pro počasí a místní zprávy: buď podle polohy telefonu, nebo vybrané. Poloha zůstává v telefonu, do cloudu se neposílá;
 * název obce se hledá v seznamu přibaleném k aplikaci a službám počasí jdou jen souřadnice obce, ne přesná poloha.
 */
object Where {
    val towns: List<Core.Town> by lazy { (App.json("obce.json") as List<*>).map { it as List<*> }.map { Core.Town(it[0] as String, (it[1] as Number).toDouble(), (it[2] as Number).toDouble(), it[3] as String, (it[4] as Number).toInt()) } }
    /** Obec, kde telefon naposledy byl. */
    var here by mutableStateOf<City?>(null); private set
    var error by mutableStateOf(""); private set
    var busy by mutableStateOf(false); private set
    val follow: Boolean get() = Store.get("mob:gps", false)
    private val man get() = App.ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val PERMS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun init() { here = City.of(Json.read(App.file("poloha.json"))) }

    private fun has(p: String) = App.ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    val allowed: Boolean get() = PERMS.any { has(it) }
    /** Smí se poloha zjišťovat, i když je aplikace zavřená (kvůli widgetům)? */
    val background: Boolean get() = Build.VERSION.SDK_INT < 29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun nearest(lat: Double, lon: Double): City {
        val t = towns.minBy { Core.km(lat, lon, it.lat, it.lon) }
        // mimo Česko a Slovensko jen zaokrouhlené souřadnice
        return if (Core.km(lat, lon, t.lat, t.lon) < 25) City(t.name, "", t.lat, t.lon, t.kraj) else City("Moje poloha", "", Math.round(lat * 100) / 100.0, Math.round(lon * 100) / 100.0, "")
    }

    /** Zjistí polohu a převezme obec. Vrací true, když se místo změnilo. */
    suspend fun update(force: Boolean = false): Boolean {
        if (!follow) return false
        if (!allowed) { error = "NewsForge nemá povolenou polohu."; return false }
        if (!force && !MainActivity.visible && !background) return false
        busy = true
        try {
            val l = withContext(Dispatchers.Main) { locate(force) }
            if (l == null) { error = "Polohu se teď nepodařilo zjistit. Zkontrolujte, že je v telefonu zapnutá."; return false }
            error = ""
            val c = withContext(Dispatchers.Default) { nearest(l.latitude, l.longitude) }
            val old = here
            if (old != null && old.lat == c.lat && old.lon == c.lon) return false
            here = c
            withContext(Dispatchers.IO) { Json.write(App.file("poloha.json"), c.map()) }
            return true
        } catch (e: SecurityException) { error = "NewsForge nemá povolenou polohu."; return false } finally { busy = false }
    }

    @SuppressLint("MissingPermission")
    private suspend fun locate(force: Boolean): Location? {
        val on = man.getProviders(true).filter { it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER || it == "fused" || it == LocationManager.PASSIVE_PROVIDER }
            .filter { it != LocationManager.GPS_PROVIDER || has(Manifest.permission.ACCESS_FINE_LOCATION) }
        val last = on.mapNotNull { runCatching { man.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (last != null && !force && System.currentTimeMillis() - last.time < 10 * 60_000) return last
        // síť a GPS naráz, vyhraje první odpověď
        val ask = on.filter { it != LocationManager.PASSIVE_PROVIDER }
        if (ask.isEmpty()) return last
        return withTimeoutOrNull(20_000) {
            suspendCancellableCoroutine<Location> { co ->
                val f = object : LocationListener {
                    override fun onLocationChanged(l: Location) { man.removeUpdates(this); if (co.isActive) co.resume(l) }
                    override fun onProviderDisabled(p: String) {}
                    override fun onProviderEnabled(p: String) {}
                    @Deprecated("do Androidu 9") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
                }
                ask.forEach { p -> runCatching { man.requestLocationUpdates(p, 0L, 0f, f, Looper.getMainLooper()) }.onFailure { Log.i("NewsForge", "poloha $p: $it") } }
                co.invokeOnCancellation { runCatching { man.removeUpdates(f) } }
            }
        } ?: last
    }
}
