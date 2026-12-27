package cz.marek.newsforge

import android.Manifest
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Krátká zpráva dole na obrazovce. */
object Msg {
    var text by mutableStateOf<String?>(null)
    fun show(s: String) { if (s.isNotEmpty()) App.ui { text = s } }
}

/** Kde se uživatel v aplikaci nachází. */
object Nav {
    val TABS = listOf("home" to "Domů", "news" to "Zprávy", "sport" to "Sport", "weather" to "Počasí", "topics" to "Sledované", "saved" to "Uložené", "src" to "Zdroje")
    var tab by mutableStateOf("home")
    var query by mutableStateOf("")
    var search by mutableStateOf(false)
    var settings by mutableStateOf(false)
    var cat by mutableStateOf("")
    /** Odvětví na kartě Sport: sport, nebo sport:hokej. */
    var sport by mutableStateOf("sport")
    var src by mutableStateOf("")
    var newest by mutableStateOf(false)
    var topic by mutableStateOf("")
    var group by mutableStateOf("")
    /** Otevřené přehledy „kdo o tom píše“. */
    val stories = mutableStateListOf<Story>()
    var crash by mutableStateOf<String?>(null)

    /** Která karta je vidět; každá si pamatuje svůj vzhled. */
    val page: String get() = if (stories.isNotEmpty()) "story" else if (query.isNotBlank()) "search" else tab
    fun go(t: String) { stories.clear(); search = false; query = ""; settings = false; tab = t }
    fun news(c: String = "", new: Boolean = false, source: String = "") { newest = new; src = source; if (c.startsWith("sport")) { sport = c; go("sport") } else { cat = c; go("news") } }
    fun atHome() = tab == "home" && stories.isEmpty() && !settings && !search && query.isEmpty()
    fun back() {
        when {
            settings -> settings = false
            stories.isNotEmpty() -> stories.removeAt(stories.size - 1)
            search || query.isNotEmpty() -> { search = false; query = "" }
            else -> tab = "home"
        }
    }
}

/** Ikony stavového řádku čitelné na světlém i tmavém motivu aplikace, ať je telefon přepnutý jakkoli. */
fun ComponentActivity.bars(dark: Boolean) = Color.TRANSPARENT.let { t -> (if (dark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t)).let { enableEdgeToEdge(it, it) } }

class MainActivity : ComponentActivity() {
    private var clock: Job? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (b == null) { Nav.crash = App.crashFile().takeIf { it.exists() }?.readText(); open(intent) }
        enableEdgeToEdge()
        setContent {
            val mode = Store.get("mob:theme", "dark")
            val dark = isDark(mode)
            DisposableEffect(dark) { bars(dark); onDispose {} }
            ForgeTheme(mode) { Root() }
        }
        if (Build.VERSION.SDK_INT >= 33 && !App.prefs.bool("ptano", false)) { App.prefs.put("ptano", true); requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
    }

    private fun open(i: Intent?) {
        if (BuildConfig.DEBUG) i?.getStringExtra("test")?.let { App.prefs.put("test", it) }
        if (BuildConfig.DEBUG) i?.getStringExtra("ucet")?.split('|')?.let { (id, tok) -> Clouds.ALL.first { it.id == id }.inject(if (id == "pc") """{"token":"$tok","host":"x","user":"zkouska"}""" else """{"refresh":"$tok","user":"zkouska"}"""); App.prefs.put("cloud", id); App.scope.launch { Sync.run() } }
        if (BuildConfig.DEBUG) i?.getStringExtra("mesto")?.split('|')?.let { (n, a, o, k) -> Store.put("opt:city", City(n, "", a.toDouble(), o.toDouble(), k).map()) }
        if (BuildConfig.DEBUG && i?.hasExtra("gps") == true) Store.put("mob:gps", i.getBooleanExtra("gps", false))
        if (BuildConfig.DEBUG) i?.getStringExtra("widgety")?.let { g -> showWidgets(g) }
        i?.getStringExtra("karta")?.let { k -> if (k.startsWith("news:")) Nav.news(k.drop(5).let { c -> if (Core.catName(c) != null || c == "near") c else "" }, k == "news:nove") else if (k == "set") Nav.settings = true else if (k in Nav.TABS.map { it.first }) Nav.go(k) }
        i?.removeExtra("karta")
        i?.removeExtra("ucet")
        i?.removeExtra("widgety")
    }

    /** Jen ladicí sestavení: vloží widgety jedné skupiny do okna stejně, jako to dělá plocha, aby je zkouška v emulátoru viděla ve skutečné velikosti. */
    private fun showWidgets(group: String) = App.scope.launch {
        News.load(); Sky.load()
        if (group == "radar") Sky.radar()
        fun h(k: Kind) = listOf(0, 66, if (k.w == 4) 200 else 150, 220, 290, 330)[k.h]
        // hlášená velikost se od skutečné záměrně liší, jako u mnoha ploch
        val v = Draw.KINDS.filter { it.group == group }.mapIndexed { n, k -> Triple(k, Widgets.views(k, 900 + n, if (k.w == 4) 300f else 150f, h(k) * .9f), if (k.w == 4) 300 else 150) }
        App.ui {
            val d = resources.displayMetrics.density
            val all = android.appwidget.AppWidgetManager.getInstance(this@MainActivity).installedProviders
            val box = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF26334D.toInt()); setPadding(0, (30 * d).toInt(), 0, 0) }
            for ((k, r, w) in v) {
                val host = android.appwidget.AppWidgetHostView(this@MainActivity)
                host.setAppWidget(900, all.first { it.provider.className == CLASSES.getValue(k.id).name })
                host.setPadding(0, 0, 0, 0)
                host.updateAppWidget(r)
                box.addView(host, LinearLayout.LayoutParams((w * d).toInt(), (h(k) * d).toInt()).apply { setMargins((8 * d).toInt(), 10, 0, 10) })
            }
            Dialog(this@MainActivity, android.R.style.Theme_Black_NoTitleBar).apply { setContentView(ScrollView(this@MainActivity).apply { addView(box) }); show() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    override fun onStart() {
        super.onStart()
        visible = true
        App.scope.launch {
            News.load(); Sky.load()
            val m = Store.int("opt:minutes", 20)
            if (News.arts.isEmpty() || m > 0 && System.currentTimeMillis() - News.last > m * 60_000L) News.refresh()
        }
        App.scope.launch { Sky.locate(); Sky.update() }
        // otevřená aplikace se obnovuje sama
        clock?.cancel()
        clock = App.scope.launch {
            while (true) {
                delay(60_000)
                val m = Store.int("opt:minutes", 20)
                if (m > 0 && !News.busy && System.currentTimeMillis() - News.last > m * 60_000L) News.refresh()
                Sky.update()
            }
        }
        if (Sync.target() != null && Sync.due(60_000)) App.scope.launch { Sync.run() }          // třeba se mezitím něco změnilo v počítači
    }

    override fun onStop() {
        visible = false
        clock?.cancel()
        super.onStop()
    }

    companion object { @Volatile var visible = false }
}
