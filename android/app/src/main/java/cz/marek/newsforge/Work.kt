package cz.marek.newsforge

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Obnovování na pozadí: zprávy, počasí, radar pro widgety, sladění a oznámení. Android ho nepouští častěji než po 15 minutách. */
class Work(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        // výpadek jedné části nesmí zastavit ostatní
        suspend fun part(name: String, f: suspend () -> Unit) = try { f() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Log.w("NewsForge", "na pozadí $name", e) }
        News.load()
        part("poloha") { Sky.locate() }
        if (Widgets.has("f_") || Store.has("opt:stocks")) part("kurzy") { Market.update() }
        part("počasí") { Sky.update() }
        if (Widgets.has("r_")) part("radar") { Sky.radar(); Widgets.changed("r") }
        val m = Store.int("opt:minutes", 20)
        if (m > 0 && System.currentTimeMillis() - News.last > (m - 5) * 60_000L) part("zprávy") { News.refresh() }
        if (Sync.target() != null && Sync.due(10 * 60_000)) part("cloud") { Sync.run() }
        part("oznámení") { Notes.check() }
        App.prefs.put("pozadi", "${System.currentTimeMillis()}")
        Widgets.flush()
        return Result.success()
    }

    companion object {
        /** Kdy naposledy proběhla obnova na pozadí; 0 = ještě ne. */
        val last: Long get() = App.prefs.str("pozadi", "0").toLong()
        /** Smí aplikace pracovat na pozadí i při šetření baterie? */
        fun free(): Boolean = App.ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(App.ctx.packageName)
        /** Jen pro zkoušku: obnova na pozadí hned. */
        fun now() { WorkManager.getInstance(App.ctx).enqueue(androidx.work.OneTimeWorkRequestBuilder<Work>().build()) }
        fun plan() = runCatching {
            val w = WorkManager.getInstance(App.ctx)
            val m = Store.int("opt:minutes", 20)
            val bg = Store.int("mob:bg", 0)                 // 0 = podle zpráv, -1 = vůbec
            if (bg < 0 || bg == 0 && m == 0 && !Widgets.has("")) { w.cancelUniqueWork("obnova"); return@runCatching }
            val every = if (bg > 0) maxOf(15, bg).toLong() else if (Widgets.has("r_") || Widgets.has("f_")) 15L else maxOf(15, if (m == 0) 60 else m).toLong()
            val net = if (Store.get("mob:wifi", false)) NetworkType.UNMETERED else NetworkType.CONNECTED
            w.enqueueUniquePeriodicWork("obnova", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<Work>(every, TimeUnit.MINUTES).setConstraints(Constraints.Builder().setRequiredNetworkType(net).build()).build())
        }
    }
}

object Notes {
    /** Oznámí událost, o které během krátké doby začalo psát hodně zdrojů, a novou výstrahu. Každou jednou. */
    fun check() {
        if (Build.VERSION.SDK_INT >= 33 && App.ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val done = App.prefs.str("notified").split('\n').filter { it.isNotEmpty() }
        val now = System.currentTimeMillis()
        val add = ArrayList<String>()
        if (Store.get("mob:warn", true)) Sky.alerts.firstOrNull { it.level >= 3 && "cap ${it.event} ${it.to}" !in done }?.let { a ->
            add += "cap ${a.event} ${a.to}"
            show("vystrahy", 2, a.event, a.text, Intent(App.ctx, MainActivity::class.java).putExtra("karta", "weather"))
        }
        for (r in Sky.risks) {
            val k = "risk ${r["kind"]} ${Weather.local(r["from"] as Long).first}"
            if (k in done) continue
            add += k
            show("vystrahy", 10 + Weather.RISK.keys.indexOf(r["kind"]), Weather.RISK.getValue(r["kind"] as String), Weather.riskText(r, now), Intent(App.ctx, MainActivity::class.java).putExtra("karta", "weather"))
        }
        if (Store.get("mob:notify", true) && !MainActivity.visible) News.stories.take(6).firstOrNull { s ->
            s.sources.size >= 5 && now - s.items.minOf { it.ts } < 3 * Core.HOUR && s.items.none { it.id in done } && !News.isRead(s.lead)
        }?.let { s -> add += s.items.map { it.id }; show("zpravy", 1, s.lead.title, "Píše o tom " + Core.plural(s.sources.size, "zdroj", "zdroje", "zdrojů"), OpenActivity.intent(s.lead)) }
        if (add.isNotEmpty()) App.prefs.put("notified", (done + add).takeLast(400).joinToString("\n"))
    }

    private fun show(ch: String, id: Int, title: String, text: String, i: Intent) = runCatching {
        val p = PendingIntent.getActivity(App.ctx, 100 + id, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        NotificationManagerCompat.from(App.ctx).notify(id, NotificationCompat.Builder(App.ctx, ch).setSmallIcon(R.drawable.ic_oznameni).setColor(0xFF14B8A6.toInt()).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (ch == "zpravy") "$title\n$text" else text)).setContentIntent(p).setAutoCancel(true).build())
    }
}
