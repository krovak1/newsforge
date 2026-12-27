package cz.marek.newsforge

import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Společný stav všech zařízení uložený v telefonu; pravidla jsou v State.kt. */
object Store {
    /** Roste s každou změnou; obrazovky, které stav čtou, se podle něj překreslí. */
    var rev by mutableIntStateOf(0)
        private set
    private val items = HashMap<String, Opt>()
    private var saver: Job? = null
    val file get() = App.file("stav.json")

    val device: String by lazy {
        App.prefs.str("device").ifEmpty { List(8) { "abcdefghijkmnpqrstuvwxyz23456789".random() }.joinToString("").also { App.prefs.put("device", it) } }
    }
    val name: String get() = runCatching { Settings.Global.getString(App.ctx.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

    fun init() { synchronized(items) { items += Rules.parse(Json.read(file)) } }

    fun raw(k: String): Any? { rev; return synchronized(items) { items[k]?.v } }
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(k: String, d: T): T = raw(k)?.takeIf { it::class == d::class } as T? ?: d
    fun has(k: String) = raw(k) != null
    fun int(k: String, d: Int) = get(k, d.toLong()).toInt()

    /** Klíče jednoho druhu od nejnovějšího: (jméno bez druhu, hodnota). */
    fun keys(kind: String): List<Pair<String, Any>> {
        rev
        return synchronized(items) { items.entries.filter { it.key.startsWith("$kind:") && it.value.v != null }.sortedWith(compareBy({ -it.value.ts }, { it.key })).map { it.key.substringAfter(':') to it.value.v!! } }
    }

    fun put(k: String, v: Any?) {
        val x = if (v is Int) v.toLong() else v
        synchronized(items) {
            if (items[k]?.v == x && (x != null || k in items)) return
            items[k] = Opt(maxOf(System.currentTimeMillis(), (items[k]?.ts ?: 0) + 1), x)
        }
        changed(setOf(k))
        Sync.soon()
    }

    /** Převezme novější změny z jiných zařízení. */
    fun take(maps: List<Map<String, Opt>>): Set<String> {
        val diff = HashSet<String>()
        synchronized(items) {
            val m = Rules.prune(Rules.merge(listOf(HashMap(items)) + maps), System.currentTimeMillis())
            for ((k, x) in m) if (items[k]?.v != x.v) diff += k
            items.clear(); items += m
        }
        if (diff.isNotEmpty()) changed(diff) else save()
        return diff
    }

    fun snapshot(): Map<String, Any?> = synchronized(items) { HashMap(items) }.let { m -> Rules.file(m, name, m.values.maxOfOrNull { it.ts } ?: 0) }

    private fun changed(ks: Set<String>) {
        rev++
        save()
        val kinds = ks.map { it.substringBefore(':') }.toSet()
        if (kinds.any { it in setOf("src", "own", "mute", "star") } || ks.any { it == "opt:lang" || it == "opt:group" || it == "opt:stars" || it == "opt:near" || it == "opt:city" || it == "mob:gps" }) News.filtersChanged("src" in kinds || "own" in kinds || "opt:city" in ks || "mob:gps" in ks)
        if ("mob:gps" in ks) App.scope.launch { Sky.locate(true); Sky.update() }
        if ("opt:city" in ks || "opt:wsrc" in ks) Sky.refresh()
        if ("opt:minutes" in ks || "mob:wifi" in ks || "mob:bg" in ks) Work.plan()
        if (ks.any { it.startsWith("mob:theme") }) Widgets.changed()
        if ("opt:map" in ks) Widgets.changed("r")
        if ("opt:stocks" in ks) Widgets.changed("f")
    }

    private fun save() {
        synchronized(this) {
            saver?.cancel()
            saver = App.scope.launch(Dispatchers.IO) { delay(400); synchronized(Store.file.path.intern()) { Json.write(file, snapshot()) } }
        }
    }
}
