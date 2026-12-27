package cz.marek.newsforge

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Společné součásti aplikace. Pád zapíše do crash.txt a příští spuštění chybu ukáže. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ctx = this
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                crashFile().writeText("NewsForge ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                    "Čas: ${SimpleDateFormat("d. M. yyyy HH:mm:ss", Locale("cs", "CZ")).format(Date())}\n" +
                    "Zařízení: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                    "Vlákno: ${t.name}\n\n" + e.stackTraceToString().take(60_000))
            }
            previous?.uncaughtException(t, e)
        }
        prefs = Prefs(this)
        Store.init()
        Where.init()
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel("zpravy", "Důležité zprávy", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel("vystrahy", "Výstrahy ČHMÚ", NotificationManager.IMPORTANCE_HIGH)))
        Work.plan()
    }

    companion object {
        lateinit var ctx: App
        lateinit var prefs: Prefs
        /** Práce, která má běžet, i když se obrazovka zavře. Nečekaná chyba na pozadí aplikaci neshodí. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.w("NewsForge", "práce na pozadí", e) })
        private val main = Handler(Looper.getMainLooper())
        fun ui(f: () -> Unit) { main.post(f) }
        fun crashFile() = File(ctx.filesDir, "crash.txt")
        fun json(asset: String): Any? = ctx.assets.open(asset).use { Json.parse(it.readBytes().decodeToString()) }
        fun file(n: String) = File(ctx.filesDir, n)
    }
}
