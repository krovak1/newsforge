package cz.marek.newsforge

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Čas změny v ms a hodnota; null = odebráno. Hodnoty jsou jen Boolean, Long, Double, String, List a Map. */
data class Opt(val ts: Long, val v: Any?)

/** JSON ↔ obyčejné hodnoty Kotlinu, které jde porovnávat. */
object Json {
    fun plain(x: Any?): Any? = when (x) {
        null, JSONObject.NULL -> null
        is JSONObject -> x.keys().asSequence().associateWith { plain(x.get(it)) }
        is JSONArray -> (0 until x.length()).map { plain(x.get(it)) }
        is Boolean, is String -> x
        is Int -> x.toLong()
        is Long -> x
        is Number -> x.toDouble()
        else -> x.toString()
    }

    fun wrap(x: Any?): Any = when (x) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().also { o -> x.forEach { (k, v) -> o.put("$k", wrap(v)) } }
        is List<*> -> JSONArray().also { a -> x.forEach { a.put(wrap(it)) } }
        else -> x
    }

    fun parse(s: String): Any? = plain(if (s.trimStart().startsWith("[")) JSONArray(s) else JSONObject(s))
    fun read(f: File): Any? = runCatching { parse(f.readText()) }.getOrNull()

    /** Zápis přes dočasný soubor, aby pád uprostřed nezničil původní data. */
    fun write(f: File, x: Any?) {
        val t = File(f.path + ".tmp")
        t.writeText(wrap(x).toString())
        if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
    }
}

/**
 * Pravidla společného stavu, stejná jako state.py v NewsForge pro počítač. Každé zařízení zapisuje do cloudu jen svůj soubor
 * stav-<zařízení>.json a čte všechny; u každého klíče vyhrává novější změna.
 *
 * Klíče: opt:<jméno> společné nastavení, mob:<jméno> jen pro mobily (v počítači pc:<jméno>), src:<id> zdroj zapnutý/vypnutý, own:<adresa> vlastní zdroj,
 * star:<id> vlastní hodnocení zdroje 1–5, save:<id> uložená zpráva, read:<id> přečtená zpráva, topic:<text> sledované téma, mute:<text> skryté slovo.
 */
object Rules {
    private const val DAY = 86_400_000L
    val NAME = Regex("stav-([A-Za-z0-9]{4,16})\\.json")

    private fun typed(k: String, v: Any): Boolean = if (k.startsWith("opt:view.")) v is String else when (k) {
        "opt:home", "opt:sky", "opt:fin", "opt:stocks" -> v is List<*>
        "opt:view", "opt:lang", "opt:wsrc", "opt:map", "pc:theme", "mob:theme" -> v is String
        "opt:city" -> v is Map<*, *>
        "opt:group", "opt:weather", "opt:fog", "opt:ice", "opt:snow", "pc:notify", "pc:images", "pc:warn", "mob:warn", "mob:tabs", "mob:gps", "mob:notify", "mob:images", "mob:wifi" -> v is Boolean
        "opt:minutes", "opt:wmin", "opt:fmin", "mob:bg", "opt:stars", "opt:near", "pc:scale" -> v is Long
        else -> when (k.substringBefore(':')) {
            "save" -> v is Map<*, *> && "itlcsk".all { "$it" in v.keys }
            "own" -> v is Map<*, *>
            "src" -> v is Boolean
            "star" -> v is Long && v in 1..5
            "read" -> v is List<*>
            else -> true
        }
    }

    /** Stav z cizího souboru; co nedává smysl, se vynechá. */
    fun parse(d: Any?): Map<String, Opt> {
        val items = (d as? Map<*, *>)?.get("items") as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, Opt>()
        for ((k, x) in items) {
            if (k !is String || ':' !in k || k.length >= 600 || x !is List<*> || x.size != 2) continue
            val ts = x[0] as? Long ?: continue
            val v = x[1]
            if (v == null || typed(k, v)) out[k] = Opt(ts, v)
        }
        return out
    }

    fun merge(maps: List<Map<String, Opt>>): Map<String, Opt> {
        val out = LinkedHashMap<String, Opt>()
        for (m in maps) for ((k, x) in m) { val o = out[k]; if (o == null || x.ts > o.ts || x.ts == o.ts && o.v == null && x.v != null) out[k] = x }
        return out
    }

    /** Zapomene staré přečtené zprávy a dávno odebrané věci, ať soubor neroste. */
    fun prune(m: Map<String, Opt>, now: Long) = m.filterNot { (k, x) -> k.startsWith("read:") && now - x.ts > 14 * DAY || x.v == null && now - x.ts > 120 * DAY }

    fun file(items: Map<String, Opt>, device: String, ts: Long): Map<String, Any?> =
        linkedMapOf("v" to 1L, "device" to device, "type" to "android", "ts" to ts, "items" to items.toSortedMap().mapValues { listOf(it.value.ts, it.value.v) })
}
