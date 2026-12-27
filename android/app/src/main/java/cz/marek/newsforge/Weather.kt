package cz.marek.newsforge

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.tan

data class Hour(val h: Long, val t: Int, val icon: String, val mm: Double)
data class Day(val d: String, val hi: Int, val lo: Int, val mm: Double, val icon: String, val text: String)

/** Předpověď jednoho zdroje ve společném tvaru. */
data class Forecast(val src: String, val t: Int, val text: String, val icon: String, val wind: Int?, val hum: Int?, val feels: Int?, val hours: List<Hour>, val days: List<Day>) {
    fun map(): Map<String, Any?> = mapOf("src" to src, "t" to t.toLong(), "text" to text, "icon" to icon, "wind" to wind?.toLong(), "hum" to hum?.toLong(), "feels" to feels?.toLong(),
        "hours" to hours.map { mapOf("h" to it.h, "t" to it.t.toLong(), "icon" to it.icon, "mm" to it.mm) },
        "days" to days.map { mapOf("d" to it.d, "hi" to it.hi.toLong(), "lo" to it.lo.toLong(), "mm" to it.mm, "icon" to it.icon, "text" to it.text) })

    companion object {
        fun of(x: Any?): Forecast? = runCatching {
            val m = x as Map<*, *>
            fun i(k: String) = (m[k] as? Number)?.toInt()
            Forecast(m["src"] as String, i("t")!!, m["text"] as String, m["icon"] as String, i("wind"), i("hum"), i("feels"),
                (m["hours"] as List<*>).map { it as Map<*, *> }.map { Hour((it["h"] as Number).toLong(), (it["t"] as Number).toInt(), it["icon"] as String, (it["mm"] as Number).toDouble()) },
                (m["days"] as List<*>).map { it as Map<*, *> }.map { Day(it["d"] as String, (it["hi"] as Number).toInt(), (it["lo"] as Number).toInt(), (it["mm"] as Number).toDouble(), it["icon"] as String, it["text"] as String) })
        }.getOrNull()
    }
}

/** Výstraha ČHMÚ: stupeň 2 žlutá, 3 oranžová, 4 červená. */
data class Alert(val event: String, val level: Int, val from: Long, val to: Long, val text: String, val what: String, val area: String) {
    fun map(): Map<String, Any?> = mapOf("event" to event, "level" to level.toLong(), "from" to from, "to" to to, "text" to text, "what" to what, "area" to area)

    companion object {
        fun of(x: Any?): Alert? = runCatching {
            val m = x as Map<*, *>
            Alert(m["event"] as String, (m["level"] as Number).toInt(), (m["from"] as Number).toLong(), (m["to"] as Number).toLong(), m["text"] as String, m["what"] as String, m["area"] as String)
        }.getOrNull()
    }
}

/** Slovní předpověď meteorologa pro kraj. */
data class Words(val title: String, val from: Long, val to: Long, val sent: Long, val who: String, val parts: List<List<String>>) {
    fun map(): Map<String, Any?> = mapOf("title" to title, "from" to from, "to" to to, "sent" to sent, "who" to who, "parts" to parts)

    companion object {
        fun of(x: Any?): Words? = runCatching {
            val m = x as Map<*, *>
            Words(m["title"] as String, (m["from"] as Number).toLong(), (m["to"] as Number).toLong(), (m["sent"] as Number).toLong(), m["who"] as String, (m["parts"] as List<*>).map { p -> (p as List<*>).map { "$it" } })
        }.getOrNull()
    }
}

/**
 * Čtení odpovědí meteorologických služeb, bez Androidu a bez sítě. Dvojče weather.py z NewsForge pro počítač; obě verze hlídá priklady.json.
 */
object Weather {
    val SOURCES = listOf(Triple("yr", "Yr", "Norský meteorologický ústav"), Triple("chmi", "ČHMÚ", "model ALADIN, přes Open-Meteo"), Triple("om", "Open-Meteo", "nejlepší model pro dané místo"),
        Triple("dwd", "DWD", "německý model ICON, přes Open-Meteo"), Triple("ecmwf", "ECMWF", "evropský model, přes Open-Meteo"))
    val NAME = SOURCES.associate { it.first to it.second }
    private val MODEL = mapOf("chmi" to "chmi_aladin_seamless", "dwd" to "icon_seamless", "ecmwf" to "ecmwf_ifs025")
    const val OPEN = "https://opendata.chmi.cz/meteorology/weather/"
    val PRAGUE: ZoneId = ZoneId.of("Europe/Prague")

    fun wmo(c: Int): Pair<String, String> = when (c) {
        0 -> "jasno" to "sun"; 1 -> "skoro jasno" to "sun"; 2 -> "polojasno" to "partly"; 3 -> "zataženo" to "cloud"; 45 -> "mlha" to "fog"; 48 -> "mrznoucí mlha" to "fog"
        in 51..55 -> "mrholení" to "rain"; in 56..57 -> "mrznoucí mrholení" to "sleet"; in 61..65 -> "déšť" to "rain"; in 66..67 -> "mrznoucí déšť" to "sleet"; in 71..77 -> "sněžení" to "snow"
        in 80..82 -> "přeháňky" to "rain"; in 85..86 -> "sněhové přeháňky" to "snow"; in 95..99 -> "bouřky" to "storm"; else -> "" to "cloud"
    }

    /** Značka počasí Yr → česky a ikona. */
    fun symbol(code: String): Pair<String, String> {
        val b = code.substringBefore('_')
        val sh = "showers" in b
        val light = b.startsWith("light")
        val heavy = b.startsWith("heavy")
        return when {
            b == "clearsky" -> "jasno" to "sun"
            b == "fair" -> "skoro jasno" to "sun"
            b == "partlycloudy" -> "polojasno" to "partly"
            b == "cloudy" -> "zataženo" to "cloud"
            b == "fog" -> "mlha" to "fog"
            "thunder" in b -> "bouřky" to "storm"
            "sleet" in b -> (if (sh) "smíšené přeháňky" else "déšť se sněhem") to "sleet"
            "snow" in b -> (if (sh) "sněhové přeháňky" else if (light) "slabé sněžení" else if (heavy) "husté sněžení" else "sněžení") to "snow"
            "rain" in b -> (if (sh) "přeháňky" else if (light) "slabý déšť" else if (heavy) "silný déšť" else "déšť") to "rain"
            else -> "" to "cloud"
        }
    }

    /** Místní datum a hodina ve střední Evropě. */
    fun local(ts: Long): Pair<String, Int> = Instant.ofEpochMilli(ts).atZone(PRAGUE).let { it.toLocalDate().toString() to it.hour }

    private fun r(x: Double) = floor(x + .5).toInt()
    private fun mm(x: Double) = floor(x * 10 + .5) / 10
    private fun num(x: Any?) = (x as? Number)?.toDouble()
    private fun Any?.obj(k: String): Any? = (this as? Map<*, *>)?.get(k)

    private class Sum(val d: String, var hi: Double, var lo: Double) { var mm = 0.0; var icon = ""; var text = ""; var at = 99 }

    /** Odpověď Locationforecast 2.0. */
    fun yr(d: Any?, now: Long): Forecast {
        val days = LinkedHashMap<String, Sum>()
        val hours = ArrayList<Hour>()
        var cur: Forecast? = null
        for (x in d.obj("properties").obj("timeseries") as List<*>) {
            val ts = Core.date(x.obj("time") as String)
            val i = x.obj("data").obj("instant").obj("details")
            val n1 = x.obj("data").obj("next_1_hours")
            val n6 = x.obj("data").obj("next_6_hours")
            val t = num(i.obj("air_temperature")) ?: continue
            val (day, h) = local(ts)
            val n = n1 ?: n6
            val code = n.obj("summary").obj("symbol_code") as? String ?: ""
            val (text, ic0) = symbol(code)
            val rain = num(n.obj("details").obj("precipitation_amount")) ?: 0.0
            val q = days.getOrPut(day) { Sum(day, t, t) }
            q.hi = maxOf(q.hi, t); q.lo = minOf(q.lo, t)
            if (n1 == null && n6 != null && h <= 18) {             // delší krok: krajní teploty za šest hodin
                q.hi = maxOf(q.hi, num(n6.obj("details").obj("air_temperature_max")) ?: t)
                q.lo = minOf(q.lo, num(n6.obj("details").obj("air_temperature_min")) ?: t)
            }
            q.mm += rain
            val c6 = (n6 ?: n).obj("summary").obj("symbol_code") as? String ?: ""
            if (c6.isNotEmpty() && abs(h - 11) < q.at) { q.at = abs(h - 11); symbol(c6).let { q.text = it.first; q.icon = it.second } }    // den vystihuje předpověď od dopoledne do odpoledne
            if (ts + Core.HOUR <= now) continue
            val ic = if (ic0 == "sun" && code.endsWith("_night")) "moon" else ic0
            if (cur == null) cur = Forecast("yr", r(t), text, ic, num(i.obj("wind_speed"))?.let { r(it) }, num(i.obj("relative_humidity"))?.let { r(it) }, num(i.obj("apparent_air_temperature"))?.let { r(it) }, emptyList(), emptyList())
            if (hours.size < 48 && n1 != null) hours += Hour(ts, r(t), ic, mm(rain))
        }
        return pack("yr", cur, hours, days.values.map { Day(it.d, r(it.hi), r(it.lo), mm(it.mm), it.icon.ifEmpty { "cloud" }, it.text) }, now)
    }

    /** Odpověď Open-Meteo. */
    fun om(key: String, d: Any?, now: Long): Forecast {
        val hh = d.obj("hourly")
        val dd = d.obj("daily")
        val c = d.obj("current")
        fun l(o: Any?, k: String) = o.obj(k) as List<*>
        val hours = ArrayList<Hour>()
        l(hh, "time").forEachIndexed { i, s ->
            val ts = Core.date(s as String)
            val t = num(l(hh, "temperature_2m").getOrNull(i))
            val w = num(l(hh, "weather_code").getOrNull(i))
            if (t == null || w == null || ts + Core.HOUR <= now || hours.size >= 48) return@forEachIndexed
            val h = local(ts).second
            hours += Hour(ts, r(t), wmo(w.toInt()).second.let { if (it == "sun" && (h < 6 || h >= 20)) "moon" else it }, mm(num(l(hh, "precipitation").getOrNull(i)) ?: 0.0))
        }
        val days = l(dd, "time").mapIndexedNotNull { i, s ->
            val w = num(l(dd, "weather_code").getOrNull(i)); val hi = num(l(dd, "temperature_2m_max").getOrNull(i)); val lo = num(l(dd, "temperature_2m_min").getOrNull(i))
            if (w == null || hi == null || lo == null) null
            else wmo(w.toInt()).let { Day(s as String, r(hi), r(lo), mm(num(l(dd, "precipitation_sum").getOrNull(i)) ?: 0.0), it.second, it.first) }
        }
        val t = num(c.obj("temperature_2m")); val w = num(c.obj("weather_code"))
        val cur = if (t == null || w == null) null else wmo(w.toInt()).let { (text, ic) ->
            Forecast(key, r(t), text, if (ic == "sun" && num(c.obj("is_day")) == 0.0) "moon" else ic, num(c.obj("wind_speed_10m"))?.let { r(it) }, num(c.obj("relative_humidity_2m"))?.let { r(it) },
                num(c.obj("apparent_temperature"))?.let { r(it) }, emptyList(), emptyList())
        }
        return pack(key, cur, hours, days, now)
    }

    private fun pack(key: String, cur: Forecast?, hours: List<Hour>, days: List<Day>, now: Long): Forecast {
        val today = local(now).first
        val l = days.filter { it.d >= today }.take(16)
        val c = cur ?: hours.firstOrNull()?.let { Forecast(key, it.t, "", it.icon, null, null, null, emptyList(), emptyList()) }
        require(c != null && l.isNotEmpty()) { "předpověď je prázdná" }
        return c.copy(hours = hours, days = l)
    }

    fun parse(key: String, d: Any?, now: Long) = if (key == "yr") yr(d, now) else om(key, d, now)

    fun url(key: String, lat: Double, lon: Double): String {
        val la = "%.3f".format(java.util.Locale.ROOT, lat)
        val lo = "%.3f".format(java.util.Locale.ROOT, lon)
        if (key == "yr") return "https://api.met.no/weatherapi/locationforecast/2.0/complete?lat=$la&lon=$lo"
        val n = when (key) { "chmi" -> 4; "dwd" -> 7; "ecmwf" -> 10; else -> 16 }
        return "https://api.open-meteo.com/v1/forecast?latitude=$la&longitude=$lo&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day" +
            "&hourly=temperature_2m,weather_code,precipitation&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum" +
            "&wind_speed_unit=ms&timezone=Europe%2FPrague&forecast_days=$n" + (MODEL[key]?.let { "&models=$it" } ?: "")
    }

    // ------------------------------------------------------------ vítr, srážky, ovzduší, biozátěž a rizika
    private val AQI = listOf(20 to "dobré", 40 to "přijatelné", 60 to "zhoršené", 80 to "špatné", 100 to "velmi špatné")
    val POLLEN = listOf("alder" to "olše", "birch" to "bříza", "grass" to "trávy", "mugwort" to "pelyněk", "ragweed" to "ambrozie")
    val BIO = listOf("mírná", "střední", "vysoká")
    private val WINDS = listOf("severní", "severovýchodní", "východní", "jihovýchodní", "jižní", "jihozápadní", "západní", "severozápadní")
    val RISK = mapOf("fog" to "Mlha", "ice" to "Ledovka a náledí", "snow" to "Sněžení")
    fun aqiName(x: Int) = AQI.firstOrNull { x <= it.first }?.second ?: "extrémně špatné"
    fun windName(d: Int) = WINDS[floor((d + 22.5) / 45).toInt() % 8]

    fun moreUrls(lat: Double, lon: Double): List<String> {
        val q = "latitude=%.3f&longitude=%.3f&timezone=Europe%%2FPrague".format(java.util.Locale.ROOT, lat, lon)
        return listOf("https://api.open-meteo.com/v1/forecast?$q&hourly=temperature_2m,precipitation,precipitation_probability,snowfall,weather_code,wind_speed_10m,wind_gusts_10m,wind_direction_10m,visibility,pressure_msl" +
            "&daily=precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant,snowfall_sum&wind_speed_unit=ms&past_days=1&forecast_days=7",
            "https://air-quality-api.open-meteo.com/v1/air-quality?$q&current=european_aqi,pm10,pm2_5,nitrogen_dioxide,ozone&hourly=uv_index," + POLLEN.joinToString(",") { it.first + "_pollen" } + "&forecast_days=2")
    }

    private fun il(x: Double?) = x?.let { r(it).toLong() }

    /** Vítr, pravděpodobnost srážek, rizika na 24 hodin, ovzduší a vlastní odhad biozátěže. fc nebo air může chybět. */
    fun more(fc: Any?, air: Any?, now: Long): Map<String, Any?> {
        val hours = ArrayList<Any?>(); val days = ArrayList<Any?>(); val risk = ArrayList<Any?>()
        var airOut: Map<String, Any?>? = null
        if (air != null) {
            val c = air.obj("current"); val hh = air.obj("hourly")
            val nxt = (hh.obj("time") as? List<*>).orEmpty().mapIndexedNotNull { i, s -> i.takeIf { (Core.date(s as String) + Core.HOUR).let { it > now && it <= now + 25 * Core.HOUR } } }
            fun top(k: String) = (hh.obj(k) as? List<*>).orEmpty().let { l -> nxt.mapNotNull { num(l.getOrNull(it)) }.maxOrNull() ?: 0.0 }
            airOut = mapOf("aqi" to il(num(c.obj("european_aqi"))), "pm10" to il(num(c.obj("pm10"))), "pm25" to il(num(c.obj("pm2_5"))), "no2" to il(num(c.obj("nitrogen_dioxide"))), "o3" to il(num(c.obj("ozone"))),
                "uv" to il(top("uv_index")), "pollen" to POLLEN.map { (k, _) -> listOf(k, il(top(k + "_pollen"))) }.filter { it[1] != 0L })
        }
        fun out(bio: Any?) = mapOf("hours" to hours, "days" to days, "risk" to risk, "air" to airOut, "bio" to bio)
        if (fc == null) return out(null)
        val hh = fc.obj("hourly"); val dd = fc.obj("daily")
        val ts = (hh.obj("time") as List<*>).map { Core.date(it as String) }
        fun at(k: String, i: Int): Double? = num((hh.obj(k) as? List<*>)?.getOrNull(i))
        val i0 = ts.indexOfFirst { it + Core.HOUR > now }.let { if (it < 0) ts.size else it }
        for (i in i0 until minOf(ts.size, i0 + 48)) hours += mapOf("h" to ts[i], "p" to il(at("precipitation_probability", i)), "w" to il(at("wind_speed_10m", i)), "g" to il(at("wind_gusts_10m", i)), "dir" to il(at("wind_direction_10m", i)))
        val today = local(now).first
        (dd.obj("time") as List<*>).forEachIndexed { i, d ->
            fun v(k: String) = num((dd.obj(k) as? List<*>)?.getOrNull(i))
            if (d as String >= today) days += mapOf("d" to d, "p" to il(v("precipitation_probability_max")), "w" to il(v("wind_speed_10m_max")), "g" to il(v("wind_gusts_10m_max")), "dir" to il(v("wind_direction_10m_dominant")), "snow" to mm(v("snowfall_sum") ?: 0.0))
        }
        // rizika na příštích 24 hodin
        val span = i0 until minOf(ts.size, i0 + 24)
        val hit = mapOf("ice" to ArrayList<Int>(), "snow" to ArrayList(), "fog" to ArrayList())
        fun code(i: Int) = (at("weather_code", i) ?: 0.0).toInt()
        for (i in span) {
            val c = code(i); val t = at("temperature_2m", i) ?: 9.0
            if (c == 45 || c == 48 || (at("visibility", i) ?: 99999.0) < 1000) hit.getValue("fog") += i
            val wet = (maxOf(0, i - 6) until i).any { j -> (at("precipitation", j) ?: 0.0) - (at("snowfall", j) ?: 0.0) / .7 > .15 && (at("temperature_2m", j) ?: 9.0) > 0 }
            if (c in setOf(56, 57, 66, 67) || t <= 0 && (c in 51..65 || c in 80..82 || wet)) hit.getValue("ice") += i
            if ((at("snowfall", i) ?: 0.0) > 0) hit.getValue("snow") += i
        }
        val cm = mm(span.sumOf { at("snowfall", it) ?: 0.0 })
        for ((k, all) in hit) {
            // první souvislý úsek, mezera do tří hodin se nepočítá
            val l = ArrayList<Int>()
            for (i in all) if (l.isEmpty() || i - l.last() <= 3 || k == "snow") l += i
            if (l.isNotEmpty() && (k != "snow" || cm >= .5)) risk += mapOf("kind" to k, "from" to ts[l.first()], "to" to ts[l.last()] + Core.HOUR, "cm" to if (k == "snow") cm else 0.0)
        }
        // odhad biozátěže: body za rychlou změnu tlaku a teploty, extrémy, vítr, bouřky a špatné ovzduší
        var pts = 0
        val why = ArrayList<String>()
        fun add(n: Int, s: String) { if (n > 0) { pts += n; why += s } }
        val pr = (maxOf(0, i0 - 12) until minOf(ts.size, i0 + 24)).map { at("pressure_msl", it) }
        val jump = (0 until pr.size - 12).mapNotNull { i -> pr[i]?.let { a -> pr[i + 12]?.let { b -> abs(b - a) } } }.maxOrNull() ?: 0.0
        add(if (jump >= 12) 3 else if (jump >= 8) 2 else if (jump >= 5) 1 else 0, "rychle se mění tlak vzduchu")
        val dt = (maxOf(24, i0) until minOf(ts.size, i0 + 24)).mapNotNull { i -> at("temperature_2m", i)?.let { a -> at("temperature_2m", i - 24)?.let { b -> abs(a - b) } } }.maxOrNull() ?: 0.0
        add(if (dt >= 9) 2 else if (dt >= 6) 1 else 0, "výrazně se mění teplota")
        val tt = span.mapNotNull { at("temperature_2m", it) }
        if (tt.isNotEmpty()) {
            val hi = tt.max(); val lo = tt.min()
            add(if (hi >= 34) 3 else if (hi >= 30) 2 else if (hi >= 27) 1 else 0, "je horko")
            add(if (lo <= -15) 2 else if (lo <= -8) 1 else 0, "mrzne")
        }
        add(if (span.any { (at("wind_gusts_10m", it) ?: 0.0) >= 14 }) 1 else 0, "silně fouká")
        add(if (span.any { code(it) >= 95 }) 1 else 0, "hrozí bouřky")
        val q = airOut?.get("aqi") as? Long ?: 0
        add(if (q > 60) 2 else if (q > 40) 1 else 0, "je horší vzduch")
        return out(mapOf("level" to if (pts >= 6) 2L else if (pts >= 3) 1L else 0L, "why" to why))
    }

    fun riskText(x: Map<*, *>, now: Long): String {
        val s = whenText(x["from"] as Long, x["to"] as Long, now)
        if (x["kind"] == "snow") return "Má napadnout asi ${"${x["cm"]}".replace('.', ',').removeSuffix(",0")} cm sněhu, $s."
        return (if (x["kind"] == "fog") "Dohlednost může klesnout pod kilometr" else "Silnice a chodníky mohou klouzat") + ", $s."
    }

    private fun whenText(a: Long, b: Long, now: Long): String {
        val d0 = local(now).first; val (d1, h1) = local(maxOf(a, now)); val (d2, h) = local(b - 1); val h2 = h + 1
        return if (d1 == d2) "${if (d1 == d0) "dnes" else "zítra"} od $h1 do $h2 h" else "od dneška $h1 h do zítřka $h2 h"
    }

    private fun rad(x: Double) = x * PI / 180

    /** Východ a západ slunce (ms) pro datum RRRR-MM-DD, s přesností na minutu až dvě. */
    fun sun(day: String, lat: Double, lon: Double): Pair<Long, Long> {
        val n = java.time.LocalDate.parse(day).toEpochDay() - 10957 - lon / 360
        val m = (357.5291 + .98560028 * n).mod(360.0)
        val la = (m + 1.9148 * sin(rad(m)) + .02 * sin(rad(2 * m)) + .0003 * sin(rad(3 * m)) + 282.9372).mod(360.0)
        val noon = n + .0053 * sin(rad(m)) - .0069 * sin(rad(2 * la))
        val sd = sin(rad(la)) * sin(rad(23.4397))
        val w = acos(((sin(rad(-.833)) - sin(rad(lat)) * sd) / (cos(rad(lat)) * cos(asin(sd)))).coerceIn(-1.0, 1.0)) * 180 / PI / 360
        fun ms(x: Double) = ((946728000 + (noon + x) * 86400) * 1000).toLong()
        return ms(-w) to ms(w)
    }

    fun angle(ts: Long) = r(phase(ts))
    private fun phase(ts: Long): Double {
        val t = (ts / 1000.0 - 946728000) / 86400 / 36525
        val d = 297.8501921 + 445267.1114034 * t; val m = 357.5291092 + 35999.0502909 * t; val q = 134.9633964 + 477198.8675055 * t
        return (d + 6.289 * sin(rad(q)) - 2.1 * sin(rad(m)) + 1.274 * sin(rad(2 * d - q)) + .658 * sin(rad(2 * d)) + .214 * sin(rad(2 * q)) + .11 * sin(rad(d))).mod(360.0)
    }

    /** Měsíc: úhel fáze (0 nov, 180 úplněk), osvětlená část v procentech, název, datum příštího úplňku a novu. */
    data class Moon(val a: Int, val lit: Int, val name: String, val full: String, val new: String)
    fun moon(ts: Long): Moon {
        val a = phase(ts)
        val lit = r((1 - cos(rad(a))) * 50)
        val name = if (lit <= 1) "nov" else if (lit >= 99) "úplněk" else if (abs(a - 90) < 6) "první čtvrť" else if (abs(a - 270) < 6) "poslední čtvrť" else if (a < 90) "dorůstající srpek" else if (a < 180) "dorůstající měsíc" else if (a < 270) "couvající měsíc" else "ubývající srpek"
        var full = ""; var new = ""; var p = a
        for (i in 1..31 * 24) {
            val t = ts + i * Core.HOUR; val q = phase(t)
            if (p < 180 && q >= 180 && full.isEmpty()) full = local(t).first
            if (q < p && new.isEmpty()) new = local(t).first
            p = q
        }
        return Moon(r(a), lit, name, full, new)
    }

    // ------------------------------------------------------------ kraje
    class Region(val code: String, val name: String, val keys: List<String>, val lat: Double, val lon: Double)
    val REGIONS = listOf(Region("RPPH", "Hlavní město Praha", listOf("praha"), 50.08, 14.43), Region("RPSC", "Středočeský kraj", listOf("stredoc", "central boh"), 49.88, 14.9),
        Region("RPCB", "Jihočeský kraj", listOf("jihoc", "south boh"), 49.05, 14.45), Region("RPPL", "Plzeňský kraj", listOf("plzen"), 49.6, 13.25), Region("RPKV", "Karlovarský kraj", listOf("karlov"), 50.2, 12.75),
        Region("RPUL", "Ústecký kraj", listOf("ustec", "usti"), 50.55, 13.85), Region("RPLB", "Liberecký kraj", listOf("liber"), 50.7, 14.95), Region("RPHK", "Královéhradecký kraj", listOf("hrade"), 50.35, 15.9),
        Region("RPPU", "Pardubický kraj", listOf("pardub"), 49.9, 16.2), Region("RPVY", "Kraj Vysočina", listOf("vysoc"), 49.45, 15.65), Region("RPJM", "Jihomoravský kraj", listOf("jihomor", "south mor"), 49.1, 16.65),
        Region("RPOL", "Olomoucký kraj", listOf("olomou"), 49.75, 17.1), Region("RPZL", "Zlínský kraj", listOf("zlin"), 49.25, 17.75), Region("RPMS", "Moravskoslezský kraj", listOf("moravskosl", "moravian-sil"), 49.85, 18.1))
    private val ORP = mapOf("11" to "RPPH", "21" to "RPSC", "31" to "RPCB", "32" to "RPPL", "41" to "RPKV", "42" to "RPUL", "51" to "RPLB", "52" to "RPHK", "53" to "RPPU", "61" to "RPVY", "62" to "RPJM",
        "71" to "RPOL", "72" to "RPZL", "81" to "RPMS")

    fun region(admin: String, lat: Double, lon: Double): String {
        val a = Core.fold(admin)
        return (REGIONS.firstOrNull { r -> a.isNotEmpty() && r.keys.any { it in a } } ?: REGIONS.minBy { (it.lat - lat) * (it.lat - lat) + ((it.lon - lon) * .65).let { x -> x * x } }).code
    }

    // ------------------------------------------------------------ výstrahy
    private val CODE = Regex("\\d{4}")

    private fun inside(area: Core.Node, kraj: String, key: String): Boolean {
        val codes = area.all("geocode").map { it.get("value") }.filter { CODE.matches(it) }
        return if (codes.isNotEmpty()) codes.any { ORP[it.take(2)] == kraj } else key in Core.fold(area.get("areadesc"))
    }

    /** Platné výstrahy ČHMÚ pro kraj. */
    fun cap(text: String, kraj: String, now: Long): List<Alert> {
        val key = REGIONS.firstOrNull { it.code == kraj }?.let { Core.fold(it.name).replace("kraj", "").replace("hlavni mesto", "").trim() }.orEmpty()
        val out = LinkedHashSet<Alert>()
        for (e in Core.scan(text, "info")) {
            if (e.get("language").lowercase() != "cs") continue
            var level = 0
            for (p in e.all("parameter")) if (p.get("valuename") == "awareness_level") level = p.get("value").trim().firstOrNull()?.digitToIntOrNull() ?: 0
            if (level == 0 && e.get("responsetype").lowercase() != "none") level = when (e.get("severity").lowercase()) { "moderate" -> 2; "severe" -> 3; "extreme" -> 4; else -> 0 }
            val ev = e.get("event")
            if (level < 2 || Core.fold(ev).let { f -> listOf("zadna", "zadny", "vyhled").any { f.startsWith(it) } }) continue
            val end = Core.date(e.get("expires"))
            if (end in 1 until now) continue
            val mine = e.all("area").filter { key.isNotEmpty() && inside(it, kraj, key) }
            if (key.isNotEmpty() && mine.isEmpty()) continue
            out += Alert(ev, level, Core.date(e.get("onset", "effective")), end, Core.clean(e.get("description"), 700), Core.clean(e.get("instruction"), 700),
                Core.clean(mine.ifEmpty { e.all("area") }.joinToString("; ") { it.get("areadesc") }, 300))
        }
        return out.sortedWith(compareBy({ -it.level }, { it.from }, { it.event }))
    }

    /** Nejnovější soubor z výpisu složky; jména se po měsíci opakují, rozhoduje datum. */
    fun newest(index: String, pattern: String): String {
        var best = ""
        var at = 0L
        for (m in Regex("href=\"($pattern)\"[^<]*</a>\\s+(\\d{2}-[A-Z][a-z]{2}-\\d{4} \\d{2}:\\d{2})").findAll(index)) {
            val t = Core.date(m.groupValues[2].replace("-", " ") + " GMT")
            if (t >= at) { best = m.groupValues[1]; at = t }
        }
        return best
    }

    fun words(d: Any?): Words {
        val p = (d.obj("data").obj("features") as List<*>).first().obj("properties")
        val h = p.obj("headline-main")
        fun s(o: Any?, k: String) = o.obj(k) as? String ?: ""
        val parts = (p.obj("data") as? List<*>).orEmpty().sortedBy { num(it.obj("displayOrder")) ?: 0.0 }.filter { s(it, "displayText").isNotEmpty() }
            .map { listOf(Core.clean(s(it, "headline")).trimEnd(':'), Core.clean(s(it, "displayText"), 900)) }
        return Words(Core.clean(s(h, "headline")), Core.date(s(h, "startTime")), Core.date(s(h, "endTime")), Core.date(s(p, "sent")), Core.clean(s(p, "senderName")), parts)
    }

    // ------------------------------------------------------------ radar
    const val WEST = 11.267; const val SOUTH = 48.047; const val EAST = 19.624; const val NORTH = 51.458        // výřez s daty, Mercator
    const val RW = 598; const val RH = 378; const val TOP = 82
    fun merc(lat: Double) = ln(tan(PI / 4 + Math.toRadians(lat) / 2))

    /** Poloha ve výřezu radaru v bodech. */
    fun pixel(lat: Double, lon: Double): Pair<Double, Double> = (lon - WEST) / (EAST - WEST) * RW to (merc(NORTH) - merc(lat)) / (merc(NORTH) - merc(SOUTH)) * RH

    private val SLOT = DateTimeFormatter.ofPattern("yyyyMMdd.HHmm").withZone(ZoneOffset.UTC)

    /** Označení snímku v UTC po pěti minutách. */
    fun slot(now: Long, back: Int = 0): String = SLOT.format(Instant.ofEpochMilli(slotTime(now, back)))
    fun slotTime(now: Long, back: Int = 0) = now / 300_000 * 300_000 - back * 60_000L
    fun frameUrl(s: String) = "${OPEN}radar/composite/maxz/png_masked/pacz2gmaps3.z_max3d.$s.0.png"
    fun futureUrl(s: String) = "${OPEN}radar/composite/fct_maxz/png/pacz2gmaps3.fct_z_max.$s.ft60s10.tar"

    /** Snímky PNG z archivu tar, seřazené podle jména. */
    fun untar(b: ByteArray): List<ByteArray> {
        val out = ArrayList<Pair<String, ByteArray>>()
        var i = 0
        while (i + 512 <= b.size && b[i] != 0.toByte()) {
            val name = String(b, i, 100, Charsets.ISO_8859_1).substringBefore('\u0000')
            val size = String(b, i + 124, 12, Charsets.ISO_8859_1).trim('\u0000', ' ').toIntOrNull(8) ?: break
            if (size < 0 || i + 512 + size > b.size) break
            if (name.endsWith(".png") && size < 500_000) out += name to b.copyOfRange(i + 512, i + 512 + size)
            i += 512 + (size + 511) / 512 * 512
        }
        return out.sortedBy { it.first }.map { it.second }
    }
}

/** Hvězdičky zdrojů z veřejných hodnocení, dvojče reputation.py. */
class Ratings(val rating: Map<String, String> = emptyMap(), val bad: Set<String> = emptySet(), val kon: Map<String, Double> = emptyMap(), val at: Long = 0) {
    /** Hvězdičky (null = bez hodnocení) a vysvětlení. */
    fun rate(h: String): Pair<Double?, String> {
        val chain = h.split('.').let { p -> (0 until p.size - 1).map { p.drop(it).joinToString(".") } }
        chain.firstNotNullOfOrNull { rating[it] }?.let { return GRADE[it] to "Známka $it v MediaRatingu Nadačního fondu nezávislé žurnalistiky" }
        kon[h]?.let { return 1.0 to "Na seznamu webů se sporným obsahem konspiratori.sk (skóre ${text(it)} z 10)" }
        if (chain.any { it in bad }) return 1.0 to "Na seznamu dezinformačních a konspiračních webů Nadačního fondu nezávislé žurnalistiky"
        return null to "Bez veřejného hodnocení"
    }

    fun map(): Map<String, Any?> = mapOf("at" to at, "rating" to rating, "bad" to bad.toList(), "kon" to kon)

    companion object {
        val GRADE = mapOf("A" to 5.0, "A-" to 4.5, "B+" to 4.0, "B" to 3.0, "B-" to 2.0, "C" to 1.0)
        const val RAW = "https://raw.githubusercontent.com/nfnz/mapamedii/HEAD/"
        const val KON = "https://konspiratori.sk/static/lists/mixed_zoznam.csv"
        private val START = Regex("^https?://(www\\.)?", RegexOption.IGNORE_CASE)
        fun host(u: String) = START.replace(u, "").substringBefore('/').substringBefore(':').lowercase()
        fun text(n: Double) = (if (n % 1.0 == 0.0) "${n.toInt()}" else "$n").replace('.', ',')

        fun of(x: Any?): Ratings {
            val m = x as? Map<*, *> ?: return Ratings()
            return Ratings((m["rating"] as? Map<*, *>).orEmpty().entries.associate { "${it.key}" to "${it.value}" }, (m["bad"] as? List<*>).orEmpty().map { "$it" }.toSet(),
                (m["kon"] as? Map<*, *>).orEmpty().entries.mapNotNull { e -> (e.value as? Number)?.let { "${e.key}" to it.toDouble() } }.toMap(), (m["at"] as? Number)?.toLong() ?: 0)
        }

        fun parseRating(d: Any?): Map<String, String> = ((d as Map<*, *>)["sites"] as List<*>).map { (it as Map<*, *>)["site"] as Map<*, *> }.filter { it["overall_rate"] in GRADE }
            .associate { host(it["url"] as String) to it["overall_rate"] as String }
        fun parseBad(d: Any?): Set<String> = ((d as Map<*, *>)["sites"] as List<*>).map { it as Map<*, *> }.flatMap { listOf(it["domain"]) + (it["alternatedomains"] as? List<*>).orEmpty() }
            .mapNotNull { it as? String }.filter { it.isNotEmpty() }.map { host(it) }.toSet()
        fun parseKon(t: String): Map<String, Double> = t.lines().map { it.split(',') }.filter { it.size >= 2 && '.' in it[0] }
            .mapNotNull { p -> p[1].trim().toDoubleOrNull()?.takeIf { it in 6.0..10.0 }?.let { p[0].trim().lowercase().removePrefix("www.") to it } }.toMap()
    }
}
