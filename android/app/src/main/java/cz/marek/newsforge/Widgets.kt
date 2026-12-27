package cz.marek.newsforge

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import coil.imageLoader
import coil.request.ImageRequest
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Společný předek všech widgetů; druhy a jejich vzhled popisuje Draw.KINDS. */
abstract class Wid(val id: String) : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = later { Widgets.first(id); Widgets.draw(ids.toList()) }
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, w: Int, o: Bundle?) = later { Widgets.draw(listOf(w)) }
    override fun onDeleted(c: Context, ids: IntArray) { ids.forEach { WidgetPrefs.forget(it) }; Work.plan() }
    override fun onEnabled(c: Context) { Work.plan() }

    override fun onReceive(c: Context, i: Intent) {
        val w = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        when (i.action) {
            Widgets.STEP -> later { Widgets.step(id, w, i.getIntExtra("o", 1)) }
            Widgets.PLAY -> later { WidgetPrefs.toggle(w); Widgets.draw(listOf(w)) }
            Widgets.LOAD -> later { Widgets.reload(id, w) }
            else -> super.onReceive(c, i)
        }
    }

    private fun later(f: suspend () -> Unit) {
        val r = goAsync()
        App.scope.launch { try { withTimeoutOrNull(25_000) { f() } } catch (e: Exception) { Log.w("NewsForge", "widget $id", e) } finally { runCatching { r?.finish() } } }
    }
}

class WWHodiny : Wid("w_hodiny")
class WWHodin : Wid("w_hodin")
class WWDny : Wid("w_dny")
class WWVelke : Wid("w_velke")
class WWRadek : Wid("w_radek")
class WWMale : Wid("w_male")
class WWMini : Wid("w_mini")
class WWDetail : Wid("w_detail")
class WRMapa : Wid("r_mapa")
class WROkoli : Wid("r_okoli")
class WRPocasi : Wid("r_pocasi")
class WNSeznam : Wid("n_seznam")
class WNVelka : Wid("n_velka")
class WNTitulky : Wid("n_titulky")
class WNRadek : Wid("n_radek")
class WNMala : Wid("n_mala")
class WSSeznam : Wid("s_seznam")
class WSVelka : Wid("s_velka")
class WSTitulky : Wid("s_titulky")
class WSRadek : Wid("s_radek")
class WSMala : Wid("s_mala")
class WFPrehled : Wid("f_prehled")
class WFSeznam : Wid("f_seznam")
class WFVelke : Wid("f_velke")
class WFGraf : Wid("f_graf")
class WFRadek : Wid("f_radek")
class WFMala : Wid("f_mala")
class WMPrehled : Wid("m_prehled")

val CLASSES: Map<String, Class<out Wid>> = mapOf("w_hodiny" to WWHodiny::class.java, "w_hodin" to WWHodin::class.java, "w_dny" to WWDny::class.java, "w_velke" to WWVelke::class.java, "w_radek" to WWRadek::class.java, "w_male" to WWMale::class.java, "w_mini" to WWMini::class.java, "w_detail" to WWDetail::class.java, "r_mapa" to WRMapa::class.java, "r_okoli" to WROkoli::class.java, "r_pocasi" to WRPocasi::class.java, "n_seznam" to WNSeznam::class.java, "n_velka" to WNVelka::class.java, "n_titulky" to WNTitulky::class.java, "n_radek" to WNRadek::class.java, "n_mala" to WNMala::class.java, "s_seznam" to WSSeznam::class.java, "s_velka" to WSVelka::class.java, "s_titulky" to WSTitulky::class.java, "s_radek" to WSRadek::class.java, "s_mala" to WSMala::class.java, "f_prehled" to WFPrehled::class.java, "f_seznam" to WFSeznam::class.java, "f_velke" to WFVelke::class.java, "f_graf" to WFGraf::class.java, "f_radek" to WFRadek::class.java, "f_mala" to WFMala::class.java, "m_prehled" to WMPrehled::class.java)

val NAHLED: Map<String, Int> = mapOf("w_hodiny" to R.drawable.nahled_w_hodiny, "w_hodin" to R.drawable.nahled_w_hodin, "w_dny" to R.drawable.nahled_w_dny, "w_velke" to R.drawable.nahled_w_velke, "w_radek" to R.drawable.nahled_w_radek, "w_male" to R.drawable.nahled_w_male, "w_mini" to R.drawable.nahled_w_mini, "w_detail" to R.drawable.nahled_w_detail, "r_mapa" to R.drawable.nahled_r_mapa, "r_okoli" to R.drawable.nahled_r_okoli, "r_pocasi" to R.drawable.nahled_r_pocasi, "n_seznam" to R.drawable.nahled_n_seznam, "n_velka" to R.drawable.nahled_n_velka, "n_titulky" to R.drawable.nahled_n_titulky, "n_radek" to R.drawable.nahled_n_radek, "n_mala" to R.drawable.nahled_n_mala, "s_seznam" to R.drawable.nahled_s_seznam, "s_velka" to R.drawable.nahled_s_velka, "s_titulky" to R.drawable.nahled_s_titulky, "s_radek" to R.drawable.nahled_s_radek, "s_mala" to R.drawable.nahled_s_mala, "f_prehled" to R.drawable.nahled_f_prehled, "f_seznam" to R.drawable.nahled_f_seznam, "f_velke" to R.drawable.nahled_f_velke, "f_graf" to R.drawable.nahled_f_graf, "f_radek" to R.drawable.nahled_f_radek, "f_mala" to R.drawable.nahled_f_mala, "m_prehled" to R.drawable.nahled_m_prehled)

/** Nastavení jednoho widgetu na ploše. */
object WidgetPrefs {
    private fun k(w: Int, n: String) = "w${w}_$n"
    fun bg(w: Int, kind: Kind) = App.prefs.str(k(w, "bg"), kind.bg)
    fun opacity(w: Int) = App.prefs.int(k(w, "kryti"), 100)
    fun cat(w: Int, kind: Kind) = App.prefs.str(k(w, "kat"), kind.cat)
    fun index(w: Int) = App.prefs.int(k(w, "poradi"), 0)
    fun paused(w: Int) = App.prefs.bool(k(w, "stoji"), false)
    /** Výška pohledu na radar, viz Draw.ZOOMS. */
    fun zoom(w: Int, kind: Kind) = App.prefs.int(k(w, "vyska"), if (App.prefs.bool(k(w, "okoli"), kind.id == "r_okoli")) 3 else 1).coerceIn(0, Draw.ZOOMS.size - 1)
    /** Podklad radaru; prázdné = stejný jako v aplikaci. */
    fun map(w: Int) = App.prefs.str(k(w, "mapa"))
    /** Vlastní výběr kurzů; null = stejné jako v aplikaci. */
    fun stocks(w: Int): List<Stock>? = App.prefs.str(k(w, "akcie")).takeIf { it.isNotEmpty() }?.let { s -> runCatching { Burza.watched(Json.parse(s)) }.getOrNull() }
    fun setStocks(w: Int, l: List<Stock>?) = App.prefs.put(k(w, "akcie"), if (l == null) "" else Json.wrap(l.map { listOf(it.sym, it.name) }).toString())
    fun set(w: Int, bg: String, opacity: Int, cat: String, zoom: Int, stop: Boolean, map: String) { App.prefs.p.edit().putString(k(w, "bg"), bg).putInt(k(w, "kryti"), opacity).putString(k(w, "kat"), cat).putInt(k(w, "vyska"), zoom).putBoolean(k(w, "stoji"), stop).putString(k(w, "mapa"), map).putInt(k(w, "poradi"), 0).apply() }
    fun step(w: Int, o: Int, of: Int) = App.prefs.put(k(w, "poradi"), Math.floorMod(index(w) + o, maxOf(1, of)))
    fun toggle(w: Int) = App.prefs.put(k(w, "stoji"), !paused(w))
    fun forget(w: Int) = App.prefs.p.edit().apply { App.prefs.p.all.keys.filter { it.startsWith("w${w}_") }.forEach { remove(it) } }.apply()
}

object Widgets {
    const val STEP = "cz.marek.newsforge.DALSI"
    const val PLAY = "cz.marek.newsforge.RADAR"
    const val LOAD = "cz.marek.newsforge.NACIST"
    const val STORIES = 12
    private val man: AppWidgetManager? get() = AppWidgetManager.getInstance(App.ctx)
    private var job: Job? = null
    private var wanted = ""
    private val drawing = Mutex()
    private var busy = setOf<Int>()

    fun ids(kind: Kind): List<Int> = runCatching { man?.getAppWidgetIds(ComponentName(App.ctx, CLASSES.getValue(kind.id)))?.toList() }.getOrNull().orEmpty()
    /** Je na ploše widget, jehož druh začíná na [start]? */
    fun has(start: String) = Draw.KINDS.any { (it.id.startsWith(start) || start == "r_" && it.id == "r_pocasi") && ids(it).isNotEmpty() }

    /** Kurzy, které si uživatel vybral přímo ve widgetech. */
    fun stocks(): List<String> = Draw.KINDS.filter { it.id[0] == 'f' }.flatMap { ids(it) }.flatMap { WidgetPrefs.stocks(it).orEmpty() }.map { it.sym }.distinct()

    /** Změnily se údaje: n zprávy, w počasí, r radar, f finance, prázdné = všechno. Víc změn krátce po sobě se spojí. */
    fun changed(what: String = "") {
        synchronized(this) { wanted += what.ifEmpty { "nwrf" }; job?.cancel(); job = App.scope.launch { delay(400); flush() } }
    }

    suspend fun flush() {
        val w = synchronized(this) { wanted.also { wanted = "" } }
        if (w.isEmpty()) return
        draw(Draw.KINDS.filter { k -> k.draw[0] in w || k.id == "r_pocasi" && 'w' in w || k.id == "m_prehled" }.flatMap { ids(it) })
    }

    /** Údaje pro právě přidaný widget. */
    suspend fun first(id: String) {
        if (id[0] == 'f') { Market.load(); Market.update(); return }
        News.load(); Sky.load()
        if (id[0] !in "ns" && Sky.now == null) Sky.update()
        if (id[0] == 'r') Sky.radar()
        if (id[0] in "nms" && News.arts.isEmpty()) News.refresh()
    }

    /** Další nebo předchozí zpráva. */
    suspend fun step(id: String, w: Int, o: Int) {
        News.load()
        WidgetPrefs.step(w, o, if (id[0] == 'f') (WidgetPrefs.stocks(w) ?: Market.watch).size else News.pick(WidgetPrefs.cat(w, Draw.KIND.getValue(id)), STORIES).size)
        draw(listOf(w))
    }

    suspend fun reload(id: String, w: Int) {
        busy = busy + w
        draw(listOf(w))
        if (id[0] == 'f') { Market.load(); Market.update(force = true); busy = busy - w; draw(listOf(w)); return }
        News.load()
        if (id[0] !in "ns") Sky.update(true)
        if (id[0] == 'r') Sky.radar(true)
        if (id[0] in "nms") News.refresh()
        busy = busy - w
        draw(listOf(w))
    }

    private val map: RadarMap by lazy {
        val m = App.json("mapa.json") as Map<*, *>
        fun n(x: Any?) = (x as Number).toDouble()
        fun lines(k: String) = (m[k] as List<*>).map { l -> (l as List<*>).chunked(2).flatMap { (o, a) -> Weather.pixel(n(a), n(o)).let { listOf(it.first.toFloat(), it.second.toFloat()) } }.toFloatArray() }
        RadarMap(lines("staty"), lines("kraje"), (m["mesta"] as List<*>).map { it as List<*> }.map { c -> Weather.pixel(n(c[1]), n(c[2])).let { Triple(c[0] as String, it.first.toFloat(), it.second.toFloat()) } },
            Where.towns.filter { it.people > 800 }.sortedByDescending { it.people }.map { t -> Weather.pixel(t.lat, t.lon).let { Triple(t.name, it.first.toFloat(), it.second.toFloat()) } }, lines("evropa"))
    }
    fun radarMap() = map

    private val HM = DateTimeFormatter.ofPattern("H:mm")
    fun time(ts: Long): String = Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault()).let { z ->
        val d = java.time.LocalDate.now().toEpochDay() - z.toLocalDate().toEpochDay()
        (if (d == 0L) "Dnes " else if (d == 1L) "Včera " else "${z.dayOfMonth}. ${z.monthValue}. ") + z.format(HM)
    }

    suspend fun picture(url: String, px: Int): Bitmap? = if (url.isEmpty() || !Store.get("mob:images", true)) null else withTimeoutOrNull(9_000) {
        val c = App.ctx
        (c.imageLoader.execute(ImageRequest.Builder(c).data(url).size(px).allowHardware(false).build()).drawable as? BitmapDrawable)?.bitmap
    }

    fun item(s: Story, img: Bitmap?) = Item(s.lead.title, News.name(s.lead.src), Core.ago(s.lead.ts, System.currentTimeMillis()), News.starText(s.lead.src), s.lead.cat, img, s.sources.size - 1)

    fun title(cat: String) = when (cat) { "" -> "Hlavní zprávy"; "nove" -> "Nejnovější"; "sledovane" -> "Sledované"; "near" -> "Z okolí"; else -> Core.catName(cat) ?: "Zprávy" }

    fun look(w: Int, kind: Kind) = resolve(Store.get("mob:theme", "dark")).let { p -> Look(WidgetPrefs.bg(w, kind), WidgetPrefs.opacity(w), p.first, p.second) }
    private fun resolve(k: String) = (PALETTES.firstOrNull { it.key == k } ?: PALETTES[0]).let { p -> argb(p.accent) to argb(p.accent2) }
    private fun argb(c: androidx.compose.ui.graphics.Color) = (c.alpha * 255).toInt() shl 24 or ((c.red * 255).toInt() shl 16) or ((c.green * 255).toInt() shl 8) or (c.blue * 255).toInt()

    fun data(items: List<Item>, cat: String, index: Int, busyNow: Boolean, base: Base? = null, style: String = "seda") = WData(Sky.city?.name.orEmpty(), Sky.now, Sky.notes, items, title(cat),
        if (busyNow) "Načítám…" else if (News.last > 0) time(News.last) else "", map, base, Sky.city?.let { it.lat to it.lon }, System.currentTimeMillis(), index, items.size, style, cat.startsWith("sport"), Sky.more)

    /** Údaje finančního widgetu. */
    fun market(l: List<Stock>, index: Int, busyNow: Boolean) = WData(ticks = Market.ticks(l), index = if (l.isEmpty()) 0 else Math.floorMod(index, l.size), now = System.currentTimeMillis(), updated = if (busyNow) "Načítám…" else if (Market.at > 0) time(Market.at) else Market.error)

    suspend fun draw(ids: List<Int>) = drawing.withLock {
        if (ids.isEmpty()) return@withLock
        News.load(); Sky.load(); Market.load()
        val m = man ?: return@withLock
        for (w in ids) try {
            val cls = m.getAppWidgetInfo(w)?.provider?.className ?: continue
            val kind = Draw.KINDS.first { CLASSES.getValue(it.id).name == cls }
            val (a, b) = size(m.getAppWidgetOptions(w), kind)
            // systém odmítne widget, jehož obrázky zaberou víc než jeden a půl obrazovky; pak to zkusit úsporněji
            for (q in listOf(1f, .6f, .35f)) try { m.updateAppWidget(w, views(kind, w, a, b, q)); break } catch (e: RuntimeException) { if (q < .5f) throw e; Log.w("NewsForge", "widget $w: menší obrázky, $e") }
            if (kind.id in LISTS) m.notifyAppWidgetViewDataChanged(w, R.id.w_list)
        } catch (e: Exception) { Log.w("NewsForge", "widget $w", e) }
    }

    /** Skutečná velikost widgetu v dp. */
    fun size(o: Bundle, kind: Kind): Pair<Float, Float> {
        val land = App.ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        // Android 12 a novější hlásí přesné velikosti pro každou polohu telefonu; nejužší je na výšku, nejširší naležato
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            @Suppress("DEPRECATION") val l = o.getParcelableArrayList<android.util.SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().filter { it.width > 30 && it.height > 25 }
            // některé plochy tu mají výšku moc malou; na výšku telefonu pak platí ta ze staršího údaje
            val high = if (land) 0f else o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
            (if (land) l.maxByOrNull { it.width } else l.minByOrNull { it.width })?.let { return it.width to maxOf(it.height, high) }
        }
        // dřív: na výšku platí nejmenší šířka a největší výška, naležato naopak
        val a = o.getInt(if (land) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
        val b = o.getInt(if (land) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
        return (if (a < 40) kind.w * 84f else a) to (if (b < 30) kind.h * 80f - 12 else b)
    }

    val LISTS = setOf("n_seznam", "n_titulky", "s_seznam", "s_titulky", "m_prehled")
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun tell(kind: Kind, w: Int, action: String, o: Int = 0): PendingIntent = PendingIntent.getBroadcast(App.ctx, w * 8 + o + 2,
        Intent(App.ctx, CLASSES.getValue(kind.id)).setAction(action).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, w).putExtra("o", o), FLAGS)
    private fun open(tab: String): PendingIntent = PendingIntent.getActivity(App.ctx, tab.hashCode(), Intent(App.ctx, MainActivity::class.java).setAction("karta.$tab").putExtra("karta", tab), FLAGS)

    /** Kolik bodů na dp použít, aby se obrázky vešly do limitu Androidu (jeden a půl obrazovky na widget). */
    private fun density(w: Float, h: Float, share: Float): Float {
        val d = App.ctx.resources.displayMetrics
        val most = d.widthPixels.toFloat() * d.heightPixels * 1.5f * .8f * share
        return minOf(d.density, kotlin.math.sqrt(most / (w * h)))
    }

    /** Velikosti, pro které se widget nakreslí. Plocha často hlásí jinou, než jakou widget má; Android 12 si z nich vybere podle skutečnosti, a to i během roztahování. */
    private fun sizes(a: Float, b: Float): List<Pair<Float, Float>> = if (android.os.Build.VERSION.SDK_INT < 31) listOf(a to b) else run {
        // hlášená šířka často počítá i okraje, které plocha kolem widgetu nechá, proto o 18 bodů míň; výška bývá mimo na obě strany
        val x = maxOf(a - 18, a * .85f)
        listOf(a * .78f to b * .62f, x to b * .78f, x to b * .94f, x to b * 1.12f, x to b * 1.34f)
    }

    suspend fun views(kind: Kind, w: Int, a: Float, b: Float, q: Float = 1f): RemoteViews = withContext(Dispatchers.Default) {
        val l = look(w, kind)
        if (kind.id.startsWith("r_")) return@withContext radar(kind, w, a, b, l, q)
        val cat = WidgetPrefs.cat(w, kind)
        val sts = if (kind.draw[0] in "nm") News.pick(cat, STORIES) else emptyList()
        val i = if (sts.isEmpty()) 0 else WidgetPrefs.index(w) % sts.size
        val single = kind.draw in setOf("n_velka", "n_mala", "n_radek")
        val px = (a * density(a, b, .3f * q)).toInt().coerceAtMost(900)
        // fotky sousedních zpráv stáhnout dopředu, aby šipka přepnula hned
        if (kind.draw == "n_velka" && sts.size > 1) App.scope.launch { for (o in listOf(1, -1)) runCatching { picture(sts[Math.floorMod(i + o, sts.size)].lead.image, px) } }
        val items = if (single && sts.isNotEmpty()) listOf(item(sts[i], picture(sts[i].lead.image, px))) else sts.map { item(it, null) }
        val d = if (kind.id[0] == 'f') market(WidgetPrefs.stocks(w) ?: Market.watch, WidgetPrefs.index(w), w in busy) else data(items, cat, 0, w in busy)
        // seznam drží pohromadě rozložení samo: hlavička, řádky a patička mají pevnou výšku
        if (kind.id in LISTS) return@withContext list(kind, w, a, b, l, d, sts, q)
        val v = sizes(a, b)
        // podklad mají všechny velikosti společný, takže se do limitu paměti počítá jen jednou a na text zbude plná ostrost
        val photo = single && kind.draw != "n_radek" && sts.isNotEmpty()
        val back = density(a, b, .2f * q).let { k -> pen(a, b, if (photo) k else minOf(k, 1.2f)) { Draw.paint(kind.draw, it, l, d, Draw.BACK) } }
        // jeden obrázek pro všechny výšky; nejužší velikost ho nemá, slunce by tam zasáhlo do data
        val wide = if (v.size == 1) a else v[1].first
        val sun = if (Draw.clock(kind.id)) sun(kind, wide, l, d, q) else null
        val share = if (v.size == 1) .5f * q else .22f * q
        if (v.size == 1) one(kind, w, a, b, l, d, sts.getOrNull(i), back, photo, share, sun) else RemoteViews(v.associate { (x, y) -> android.util.SizeF(x, y) to one(kind, w, x, y, l, d, sts.getOrNull(i), back, photo, share, sun.takeIf { x >= wide }) })
    }

    private fun pen(a: Float, b: Float, k: Float, f: (BitmapPen) -> Unit) = BitmapPen(a, b, k).also(f).bitmap

    /** Slunce nebo měsíc do pravého horního rohu widgetu širokého a. Počítá se do limitu paměti, proto i on ustupuje podle q. */
    private fun sun(kind: Kind, a: Float, l: Look, d: WData, q: Float) = pen(160f, 90f, minOf(2.5f, density(160f, 90f, .06f * q))) { Draw.body(kind.draw, it, l, d, a, a - 160) }

    /** Hodiny s datem v takové velikosti, aby nelezly přes tlačítko ani v širokém písmu telefonu. */
    private fun clock(v: RemoteViews, a: Float, l: Look, sun: Bitmap?) {
        v.setImageViewBitmap(R.id.w_slunce, sun)
        val c = Draw.clockSize(MEASURE, a, System.currentTimeMillis())
        v.setTextViewTextSize(R.id.w_cas, TypedValue.COMPLEX_UNIT_DIP, c.time)
        v.setViewVisibility(R.id.w_den, if (c.form < 2) View.VISIBLE else View.GONE)
        if (c.form < 2) { v.setTextViewTextSize(R.id.w_den, TypedValue.COMPLEX_UNIT_DIP, c.day); for (m in listOf("setFormat24Hour", "setFormat12Hour")) v.setCharSequence(R.id.w_den, m, if (c.form == 0) "EEE d. MMM" else "d. M.") }
        v.setTextColor(R.id.w_cas, l.text); v.setTextColor(R.id.w_den, l.text)
        v.setImageViewBitmap(R.id.w_znovu, pen(22f, 22f, 3f) { Draw.refresh(it, 0f, 0f, 22f, l.text) })
    }
    private val MEASURE by lazy { BitmapPen(1f, 1f, 1f) }

    /** Widget z jednoho obrázku; podklad se smí roztáhnout, fotka oříznout a obsah drží poměr stran. */
    private fun one(kind: Kind, w: Int, a: Float, b: Float, l: Look, d: WData, s: Story?, back: Bitmap?, photo: Boolean, share: Float, sun: Bitmap?): RemoteViews {
        val clock = Draw.clock(kind.id)
        val v = RemoteViews(App.ctx.packageName, if (clock) R.layout.widget_hodiny else R.layout.widget_platno)
        val k = density(a, b, share)
        v.setImageViewBitmap(if (photo) R.id.w_foto else R.id.w_podklad, back)
        if (!clock) { v.setViewVisibility(R.id.w_foto, if (photo) View.VISIBLE else View.GONE); v.setViewVisibility(R.id.w_podklad, if (photo) View.GONE else View.VISIBLE) }
        val tap = if (s != null) PendingIntent.getActivity(App.ctx, w * 8, OpenActivity.intent(s.lead), FLAGS) else open(if (kind.draw[0] == 'n') "home" else if (kind.draw[0] == 'f') "finance" else "weather")
        val name = s?.lead?.title ?: if (kind.id[0] == 'f') kind.name + d.ticks.joinToString("") { t -> t.q?.let { ", ${t.name} ${Burza.money(it.p, t.sym, it.u)} ${Burza.percent(it.c)}" }.orEmpty() } else (kind.name + (Sky.now?.let { if (kind.draw[0] != 'n') ", ${it.t} °C, ${it.text}" else "" } ?: ""))
        if (clock) {
            clock(v, a, l, sun)
            v.setImageViewBitmap(R.id.w_ted, pen(a, 56f, k) { Draw.now(it, l, d) })
            // týden je vidět vždycky: když ho systém dostane do jiné výšky, obrázek se jen zvětší nebo zmenší
            v.setImageViewBitmap(R.id.w_img, pen(a, (b - Draw.CLOCK - 56).coerceIn(36f, 190f), k) { Draw.week(it, l, d) })
            v.setOnClickPendingIntent(R.id.w_ted, tap); v.setOnClickPendingIntent(R.id.w_podklad, tap); v.setContentDescription(R.id.w_ted, name); v.setContentDescription(R.id.w_img, "Předpověď na týden")
            v.setOnClickPendingIntent(R.id.w_vpravo_nahore, tell(kind, w, LOAD))
        } else {
            // titulek přes fotku drží u spodního okraje i ve widgetu, který je ve skutečnosti vyšší
            val pic = if (photo) R.id.w_titulek else R.id.w_img
            v.setViewVisibility(R.id.w_titulek, if (photo) View.VISIBLE else View.GONE)
            v.setImageViewBitmap(pic, pen(a, b, k) { Draw.paint(kind.draw, it, l, d, Draw.TOP) })
            if (photo) v.setImageViewBitmap(R.id.w_img, null)
        }
        v.setOnClickPendingIntent(R.id.w_img, tap)
        if (!clock) {
            v.setContentDescription(R.id.w_img, name)
            val more = kind.draw == "n_velka" && s != null || kind.id == "f_graf" && d.ticks.size > 1 && b >= 112
            val head = kind.id in setOf("f_prehled", "f_seznam", "f_velke")
            v.setViewVisibility(R.id.w_obnovit, if (head) View.VISIBLE else View.GONE)
            if (head) v.setOnClickPendingIntent(R.id.w_obnovit, tell(kind, w, LOAD))
            for (x in listOf(R.id.w_vpravo_dole, R.id.w_vedle)) v.setViewVisibility(x, if (more) View.VISIBLE else View.GONE)
            if (more) { v.setOnClickPendingIntent(R.id.w_vpravo_dole, tell(kind, w, STEP, 1)); v.setOnClickPendingIntent(R.id.w_vedle, tell(kind, w, STEP, -1)) }
        }
        return v
    }

    /** Posuvný seznam: hlavička nahoře, patička dole a mezi nimi skutečné řádky. */
    private fun list(kind: Kind, w: Int, a: Float, b: Float, l: Look, d: WData, sts: List<Story>, q: Float): RemoteViews {
        val over = kind.id == "m_prehled"
        val v = RemoteViews(App.ctx.packageName, if (over) R.layout.widget_prehled else R.layout.widget_seznam)
        val k = density(a, b, .5f * q)
        val dp = App.ctx.resources.displayMetrics.density
        val (top, end) = Draw.listArea(kind.draw, b)
        val foot = Draw.hasFoot(b)
        v.setImageViewBitmap(R.id.w_podklad, pen(a, b, minOf(k, 1.5f)) { Draw.back(it, if (!over && l.bg == "obloha" && d.fc == null) Look("tmavy", l.opacity, l.accent, l.accent2) else l, d.fc, d.now, d.home, Draw.place(kind.draw, a, it, d)) })
        val cat = WidgetPrefs.cat(w, kind)
        if (over) {
            clock(v, a, l, sun(kind, a, l, d, q))
            v.setViewVisibility(R.id.w_ted, if (Draw.hasNow(b)) View.VISIBLE else View.GONE)
            v.setImageViewBitmap(R.id.w_ted, pen(a, 56f, k) { Draw.now(it, l, d) })
            v.setOnClickPendingIntent(R.id.w_ted, open("weather")); v.setContentDescription(R.id.w_ted, "Počasí")
            v.setOnClickPendingIntent(R.id.w_vpravo_nahore, tell(kind, w, LOAD))
            v.setInt(R.id.w_ramec, "setBackgroundResource", if (l.light) R.drawable.w_ramec_svetly else R.drawable.w_ramec)
        } else {
            v.setImageViewBitmap(R.id.w_img, pen(a, Draw.HEAD, k) { Draw.head(it, l, d) })
            v.setOnClickPendingIntent(R.id.w_img, open("news:$cat")); v.setContentDescription(R.id.w_img, d.title)
        }
        v.setViewVisibility(R.id.w_pata, if (foot) View.VISIBLE else View.GONE)
        v.setImageViewBitmap(R.id.w_pata, pen(a, Draw.FOOT, k) { Draw.foot(it, l, d, !over) })
        v.setContentDescription(R.id.w_pata, "Načíst nové")
        v.setOnClickPendingIntent(R.id.w_pata, tell(kind, w, LOAD))
        val side = if (over) (8 * dp).toInt() else 0
        v.setViewPadding(R.id.w_misto, side, (top * dp).toInt(), side, (end * dp).toInt())
        v.setViewVisibility(R.id.w_prazdno, if (sts.isEmpty()) View.VISIBLE else View.GONE)
        v.setTextColor(R.id.w_prazdno, l.text); v.setOnClickPendingIntent(R.id.w_prazdno, tell(kind, w, LOAD))
        v.setRemoteAdapter(R.id.w_list, Intent(App.ctx, ListService::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, w).putExtra("druh", kind.id).setData(Uri.parse("newsforge://widget/$w")))
        v.setPendingIntentTemplate(R.id.w_list, PendingIntent.getActivity(App.ctx, w * 8 + 1, Intent(App.ctx, OpenActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
        v.setViewVisibility(R.id.w_list, if (sts.isEmpty()) View.GONE else View.VISIBLE)
        return v
    }

    /** Radar ve víc velikostech, aby mapu neořízla plocha, která hlásí jinou výšku. Animovaný je větší, proto jen ve dvou. */
    private suspend fun radar(kind: Kind, w: Int, a: Float, b: Float, l: Look, q: Float): RemoteViews {
        val stop = WidgetPrefs.paused(w)
        val v = sizes(a, b).let { if (it.size == 1) it else if (stop) it.drop(1) else listOf(it[2], it[4]) }
        return if (v.size == 1) radarOne(kind, w, a, b, l, q) else RemoteViews(v.map { (x, y) -> android.util.SizeF(x, y) to radarOne(kind, w, x, y, l, q / v.size * 1.15f) }.toMap())
    }

    private suspend fun radarOne(kind: Kind, w: Int, a: Float, b: Float, l: Look, q: Float): RemoteViews {
        val c = App.ctx
        val v = RemoteViews(c.packageName, R.layout.widget_radar)
        val both = kind.id == "r_pocasi"
        val low = if (both && b >= 240) 132f else 0f
        val h = b - low
        val zoom = WidgetPrefs.zoom(w, kind)
        val city = Sky.city
        val mk = Maps.kind(WidgetPrefs.map(w))
        val base = Maps.get(mk, city?.let { it.lat to it.lon }, zoom)
        val d = data(emptyList(), "", 0, false, base, Maps.style(mk))
        val k = density(a, b, .24f * q)
        fun pic(f: (BitmapPen) -> Unit) = BitmapPen(a, h, k).also(f).bitmap
        v.setImageViewBitmap(R.id.w_dole, pic { Draw.mapBase(it, l, d, zoom) })
        v.setImageViewBitmap(R.id.w_vrch, pic { Draw.mapTop(it, l, d, zoom) })
        // autor mapy má vlastní místo v rohu, aby ho ořez mapy nikdy neuřízl
        v.setViewVisibility(R.id.w_autor, if (base != null) View.VISIBLE else View.GONE)
        if (base != null) v.setImageViewBitmap(R.id.w_autor, BitmapPen(minOf(a, 240f), 26f, minOf(3f, c.resources.displayMetrics.density)).also { Draw.drawCredit(it, base.kind, it.w) }.bitmap)
        v.setViewPadding(R.id.w_mapa, 0, 0, 0, (low * c.resources.displayMetrics.density).toInt())
        v.removeAllViews(R.id.w_film)
        v.removeAllViews(R.id.w_stop)
        val all = Sky.frames
        val stop = WidgetPrefs.paused(w)
        val still = all.lastOrNull { !it.future }
        val list = if (stop) listOfNotNull(still) else all.filterIndexed { i, _ -> i % 2 == all.indexOf(still) % 2 || all[i].future || all.size - i < 9 }
        val fk = minOf(k, density(a, h, .35f * q / maxOf(1, list.size + 2)))
        val small = a < 220
        fun one(f: Frame): RemoteViews = RemoteViews(c.packageName, R.layout.widget_snimek).apply {
            setImageViewBitmap(R.id.w_snimek, BitmapPen(a, h, fk).also { Draw.mapFrame(it, f.img, d, zoom) }.bitmap)
            val t = Instant.ofEpochMilli(f.ts).atZone(java.time.ZoneId.systemDefault()).format(HM) + if (f.future) " výhled" else ""
            setImageViewBitmap(R.id.w_popis, BitmapPen(130f, 28f, minOf(2f, c.resources.displayMetrics.density)).also { Draw.chip(it, t, 129f, 1f, f.future, if (small) 0 else if (stop) 2 else 1) }.bitmap)
        }
        if (list.size < 2) list.forEach { v.addView(R.id.w_stop, one(it)) } else {
            val l2 = list.map { one(it) }
            l2.forEach { v.addView(R.id.w_film, it) }
            repeat(2) { v.addView(R.id.w_film, l2.last()) }             // na konci chvíli počkat
        }
        v.setViewVisibility(R.id.w_film, if (list.size < 2) View.GONE else View.VISIBLE)
        v.setViewVisibility(R.id.w_prazdno, if (list.isEmpty()) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.w_prazdno, Sky.radarError.ifEmpty { if (w in busy) "Načítám radar…" else "Klepněte sem a radar se načte" })
        v.setTextColor(R.id.w_prazdno, l.dim)
        v.setOnClickPendingIntent(R.id.w_prazdno, tell(kind, w, LOAD))
        v.setOnClickPendingIntent(R.id.w_vrch, open("weather"))
        v.setOnClickPendingIntent(R.id.w_hraj, if (small) tell(kind, w, LOAD) else tell(kind, w, PLAY))
        v.setContentDescription(R.id.w_hraj, if (small) "Načíst radar" else if (stop) "Přehrát radar" else "Pozastavit radar")
        v.setViewVisibility(R.id.w_pruh, if (low > 0) View.VISIBLE else View.GONE)
        if (low > 0) {
            val sl = Look(if (l.bg == "puvodni") "obloha" else l.bg, l.opacity, l.accent, l.accent2)
            v.setImageViewBitmap(R.id.w_pruh_dole, BitmapPen(a, low - 6, minOf(k, 1.5f)).also { Draw.strip(it, sl, d, Draw.BACK) }.bitmap)
            v.setImageViewBitmap(R.id.w_pruh_vrch, BitmapPen(a, low - 6, k).also { Draw.strip(it, sl, d, Draw.TOP) }.bitmap)
            v.setOnClickPendingIntent(R.id.w_pruh, open("weather"))
        }
        return v
    }
}

/** Řádky posuvného seznamu. */
class ListService : RemoteViewsService() {
    override fun onGetViewFactory(i: Intent): RemoteViewsFactory = Rows(i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0), i.getStringExtra("druh") ?: "n_seznam")
}

private class Rows(val w: Int, val id: String) : RemoteViewsService.RemoteViewsFactory {
    private var l: List<Story> = emptyList()
    private val kind = Draw.KIND.getValue(id)
    override fun onCreate() {}
    override fun onDataSetChanged() { runBlocking { News.load() }; l = News.pick(WidgetPrefs.cat(w, kind), 25) }
    override fun onDestroy() {}
    override fun getCount() = l.size
    override fun getViewAt(i: Int): RemoteViews {
        val v = RemoteViews(App.ctx.packageName, R.layout.widget_radek)
        val s = l.getOrNull(i) ?: return v
        val a = Widgets.size(AppWidgetManager.getInstance(App.ctx).getAppWidgetOptions(w), kind).first - if (id == "m_prehled") 16 else 0
        val k = minOf(3f, App.ctx.resources.displayMetrics.density)
        val line = kind.draw == "n_titulky"
        val p = BitmapPen(a, if (line) Draw.LINE else Draw.ROW, k)
        val look = Widgets.look(w, kind)
        val it = Widgets.item(s, if (line) null else runBlocking { Widgets.picture(s.lead.image, (92 * k).toInt()) })
        if (line) Draw.line(p, look, it) else Draw.row(p, look, it)
        v.setImageViewBitmap(R.id.w_radek, p.bitmap)
        v.setContentDescription(R.id.w_radek, "${it.title}, ${it.source}, ${it.ago}")
        v.setOnClickFillInIntent(R.id.w_radek, OpenActivity.fill(s.lead))
        return v
    }
    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount() = 1
    override fun getItemId(i: Int) = l.getOrNull(i)?.lead?.id?.hashCode()?.toLong() ?: i.toLong()
    override fun hasStableIds() = true
}
