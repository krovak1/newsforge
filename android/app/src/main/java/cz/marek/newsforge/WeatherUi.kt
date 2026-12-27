package cz.marek.newsforge

import androidx.activity.compose.*
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.focus.*
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun levelColor(l: Int) = Color(Draw.LEVEL[l] ?: Draw.LEVEL.getValue(2))

/** Plocha pro společné kreslení Draw.kt uvnitř obrazovky. */
@Composable
fun Painted(modifier: Modifier, f: (Pen) -> Unit) = Canvas(modifier) {
    drawIntoCanvas { c -> c.save(); c.scale(density, density); f(BitmapPen(size.width / density, size.height / density, density, canvas = c.nativeCanvas)); c.restore() }
}

@Composable
fun WeatherIcon(name: String, size: Dp) = Painted(Modifier.size(size)) { Draw.icon(it, name, 0f, 0f, it.w) }

@Composable
private fun CardBox(title: String, sub: String = "", content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, Border, RoundedCornerShape(16.dp)).padding(14.dp)) {
    Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.semantics { heading() })
    if (sub.isNotEmpty()) Text(sub, color = Dim, fontSize = 12.sp)
    Spacer(Modifier.height(8.dp))
    content()
}

private val STAMP = DateTimeFormatter.ofPattern("d. M. H:mm")
private fun stamp(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(STAMP)

@Composable
fun WeatherTab() {
    var pick by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val city = Sky.city
    val lay = Core.layout(Store.raw("opt:sky"), Core.SKY)
    val v = view("weather")
    LaunchedEffect(city?.lat, city?.lon, Sky.source) { if (city != null) { launch { Sky.more() }; while (true) { Sky.radar(); delay(300_000) } } }
    if (city == null) { Center(if (Where.follow && Where.error.isEmpty()) "Zjišťuji polohu…" else Where.error.ifEmpty { "Vyberte místo, nebo povolte polohu telefonu, a uvidíte předpověď, výstrahy i radar. Platí i pro widgety." }, "Vybrat místo") { pick = true }; if (pick) CityDialog { pick = false }; return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp, 10.dp, 14.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(if (v == "line") 7.dp else 11.dp)) {
        item(key = "hlava") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { pick = true }, contentPadding = PaddingValues(horizontal = 4.dp)) { Icon(if (Where.follow) Icons.Default.MyLocation else Icons.Default.Place, "Změnit místo", Modifier.size(20.dp)); Text(city.name, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(start = 5.dp)) }
                Spacer(Modifier.weight(1f))
                Box {
                    OutlinedButton(onClick = { menu = true }) { Text(Weather.NAME.getValue(Sky.source)); Icon(Icons.Default.ArrowDropDown, "Zdroj předpovědi") }
                    DropdownMenu(menu, { menu = false }) {
                        Weather.SOURCES.forEach { (k, n, d) -> DropdownMenuItem({ Column { Text(n, fontWeight = if (k == Sky.source) FontWeight.Bold else FontWeight.Normal); Text(d, fontSize = 12.sp, color = Dim) } }, { Store.put("opt:wsrc", k); menu = false }) }
                    }
                }
            }
        }
        if (Where.follow && Where.error.isNotEmpty()) item(key = "poloha") { Text(Where.error + " Ukazuji poslední známé místo.", color = Dim, fontSize = 12.sp) }
        val f = Sky.now
        if (f == null) item(key = "nic") { Center(if (Sky.error.isEmpty()) "Načítám předpověď…" else "Předpověď se nepodařilo načíst: ${Sky.error}.", if (Sky.error.isEmpty()) "" else "Zkusit znovu") { scope.launch { Sky.update(true) } } }
        val l = f?.days.orEmpty().take(10)
        val more = Sky.all["om"]?.days.orEmpty().filter { d -> l.isNotEmpty() && d.d > l.last().d }
        val lo = (l + more).minOfOrNull { it.lo } ?: 0
        val hi = (l + more).maxOfOrNull { it.hi } ?: 0
        for ((k, on) in lay) if (on) when (k) {
            "alerts" -> { items(Sky.alerts.size) { AlertCard(Sky.alerts.getOrNull(it) ?: return@items, v == "line") }; if (Sky.risks.isNotEmpty()) item(key = "rizika") { RiskCard() } }
            "wind" -> if ((Sky.more?.get("days") as? List<*>).orEmpty().isNotEmpty()) item(key = k) { WindCard(v) }
            "sun" -> item(key = k) { SunCard(city, v) }
            "bio" -> if (Sky.more?.get("air") != null || Sky.more?.get("bio") != null) item(key = k) { BioCard(v) }
            "now" -> if (f != null) item(key = k) { NowCard(f, v) }
            "radar" -> item(key = k) { RadarCard(city, v) }
            "days" -> if (f != null) item(key = k) { CardBox("Další dny", Weather.NAME[f.src].orEmpty()) { DaysBox(l, lo, hi, v) } }
            "long" -> if (more.isNotEmpty()) item(key = k) { CardBox("Dlouhodobý výhled", "Open-Meteo, jen orientačně: takhle daleko se předpovědi často mění") { DaysBox(more, lo, hi, v) } }
            "words" -> if (Sky.words.isNotEmpty()) item(key = k) {
                CardBox("Slovy meteorologa", "ČHMÚ, " + (Weather.REGIONS.firstOrNull { it.code == city.kraj }?.name ?: "")) {
                    Sky.words.forEach { w -> Text(w.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp)); w.parts.forEach { (a, t) -> Text(if (a.isEmpty()) t else "$a: $t", fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp)) } }
                    Sky.words[0].who.takeIf { it.isNotEmpty() }?.let { Text("Předpověď napsal(a) $it", fontSize = 12.sp, color = Dim, modifier = Modifier.padding(top = 6.dp)) }
                }
            }
            "compare" -> if (Sky.all.size > 1) item(key = k) { Compare() }
        }
        item(key = "upravit") { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { OutlinedButton(onClick = { edit = true }) { Text("Upravit Počasí") } } }
        item(key = "zdroje") {
            Text("Předpověď: MET Norway (Yr), licence CC BY 4.0, a Open-Meteo.com s modely ČHMÚ ALADIN, DWD ICON a ECMWF, licence CC BY 4.0. Vítr, pravděpodobnost srážek a ovzduší: Open-Meteo.com, ovzduší a pyl z evropské služby Copernicus CAMS. Výstrahy, radar a slovní předpověď: otevřená data ČHMÚ. " +
                "Mapy: © OpenStreetMap contributors (openstreetmap.org/copyright), Sentinel-2 cloudless 2017 od EOX IT Services (obsahuje upravená data Copernicus Sentinel 2017, CC BY 4.0), Natural Earth. Při nebezpečném počasí se řiďte stránkami ČHMÚ a pokyny záchranářů.", fontSize = 11.sp, lineHeight = 15.sp, color = Dim)
        }
    }
    if (pick) CityDialog { pick = false }
    if (edit) LayoutEdit("Upravit Počasí", "opt:sky", Core.SKY) { edit = false }
}

@Composable
private fun AlertCard(a: Alert, low: Boolean) {
    val c = levelColor(a.level)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.copy(.12f)).border(2.dp, c, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Icon(Icons.Default.Warning, null, tint = c, modifier = Modifier.size(28.dp))
        Column(Modifier.padding(start = 12.dp)) {
            Text(a.event, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(listOf("", "", "Nízký", "Vysoký", "Extrémní")[a.level.coerceIn(2, 4)] + " stupeň nebezpečí · od ${stamp(a.from)} " + if (a.to > 0) "do ${stamp(a.to)}" else "do odvolání", fontSize = 13.sp, color = Dim)
            (if (low) emptyList() else listOf(a.text, a.what)).filter { it.isNotEmpty() }.forEach { Text(it, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp)) }
        }
    }
}

/** Mlha, ledovka a sníh, které hrozí podle předpovědi. */
@Composable
private fun RiskCard() = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, levelColor(2), RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val now = System.currentTimeMillis()
    Sky.risks.forEach { r ->
        val k = r["kind"] as String
        Row(verticalAlignment = Alignment.CenterVertically) {
            WeatherIcon(when (k) { "ice" -> "sleet"; else -> k }, 34.dp)
            Column(Modifier.padding(start = 10.dp)) { Text(Weather.RISK.getValue(k), fontWeight = FontWeight.Bold); Text(Weather.riskText(r, now), fontSize = 13.sp, lineHeight = 17.sp, color = Dim) }
        }
    }
    Text("Odvozeno z předpovědi, není to výstraha ČHMÚ. Co hlídat, vyberete v Nastavení.", fontSize = 11.sp, color = Dim)
}

/** Tři sloupce jen tam, kde se do nich vejdou celá slova i v širším písmu. */
@Composable
private fun factCols(v: String) = LocalConfiguration.current.let { if (wide()) 6 else if (v == "big" || it.screenWidthDp / it.fontScale < 400) 2 else 3 }

/** Údaje ve sloupcích: nadpis, hodnota, poznámka. */
@Composable
private fun Facts(l: List<Triple<String, String, String>>, v: String) = FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = factCols(v), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val n = factCols(v)
    l.forEach { (a, b, c) -> Column(Modifier.weight(1f)) { Text(a, fontSize = 12.sp, color = Dim); Text(b, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 18.sp); if (c.isNotEmpty() && v != "line") Text(c, fontSize = 11.sp, lineHeight = 14.sp, color = Dim) } }
    repeat((n - l.size % n) % n) { Spacer(Modifier.weight(1f)) }
}

private fun up(s: String) = s.replaceFirstChar { it.uppercase() }

@Composable
private fun WindCard(v: String) {
    val now = System.currentTimeMillis()
    val hs = (Sky.more?.get("hours") as? List<*>).orEmpty().map { it as Map<*, *> }.filter { (it["h"] as Long) + Core.HOUR > now }.take(24)
    val ds = (Sky.more?.get("days") as? List<*>).orEmpty().map { it as Map<*, *> }.filter { (it["d"] as String) >= Weather.local(now).first }
    val d = ds.firstOrNull() ?: return
    val look = Look(if (Pal0.dark) "tmavy" else "svetly")
    CardBox("Vítr a srážky", "Pravděpodobnost srážek a nárazy větru, Open-Meteo") {
        Facts(listOfNotNull(hs.firstOrNull()?.get("w")?.let { w -> Triple("Vítr teď", "$w m/s", listOfNotNull((hs[0]["dir"] as? Long)?.let { Weather.windName(it.toInt()) }, "${Math.round((w as Long) * 3.6)} km/h").joinToString(", ")) },
            d["g"]?.let { Triple("Nárazy dnes", "$it m/s", "${Math.round((it as Long) * 3.6)} km/h") }, d["p"]?.let { Triple("Srážky dnes", "$it %", "pravděpodobnost") }), v)
        if (v != "line" && hs.size > 3) LazyRow(Modifier.padding(top = 10.dp)) { item { Painted(Modifier.width((hs.size * 40).dp).height(114.dp)) { Draw.windChart(it, look, hs, 0f, 0f, it.w) } } }
        Spacer(Modifier.height(8.dp))
        ds.take(7).forEachIndexed { i, x ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(if (i == 0) "Dnes" else dayName(LocalDate.parse(x["d"] as String)), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(74.dp))
                Text(x["p"]?.let { "$it %" } ?: "–", fontSize = 13.sp, color = Accent2, modifier = Modifier.width(48.dp))
                Text(listOfNotNull(x["w"]?.let { "$it m/s" }, x["g"]?.let { "nárazy $it" }, (x["dir"] as? Long)?.let { Weather.windName(it.toInt()) }, (x["snow"] as? Double)?.takeIf { it > 0 }?.let { "sníh ${num(it)} cm" }).joinToString(", "), fontSize = 13.sp, color = Dim, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SunCard(c: City, v: String) {
    val now = System.currentTimeMillis()
    val (a, b) = Weather.sun(Weather.local(now).first, c.lat, c.lon)
    val (a2, b2) = Weather.sun(Weather.local(now + 24 * Core.HOUR).first, c.lat, c.lon)
    val m = remember(now / Core.HOUR) { Weather.moon(now) }
    val look = Look(if (Pal0.dark) "tmavy" else "svetly")
    fun hm(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("H:mm"))
    fun dm(s: String) = if (s.isEmpty()) "–" else LocalDate.parse(s).let { "${it.dayOfMonth}. ${it.monthValue}." }
    val diff = Math.round((b2 - a2 - b + a) / 60_000.0)
    CardBox("Slunce a měsíc") {
        if (v != "line") Painted(Modifier.fillMaxWidth().height(96.dp).padding(bottom = 8.dp)) { p -> Draw.sunPath(p, look, a, b, now, 0f, 0f, p.w - 92, p.h); Draw.moon(p, p.w - 40, p.h / 2, 32f, m.a) }
        Facts(listOf(Triple("Východ", hm(a), ""), Triple("Západ", hm(b), ""), Triple("Délka dne", "${(b - a) / Core.HOUR} h ${(b - a) / 60_000 % 60} min", if (diff == 0L) "" else "zítra o ${kotlin.math.abs(diff)} min " + if (diff > 0) "delší" else "kratší"),
            Triple("Měsíc", up(m.name), "osvětleno ${m.lit} %"), Triple("Úplněk", dm(m.full), ""), Triple("Nov", dm(m.new), "")), v)
    }
}

@Composable
private fun BioCard(v: String) {
    val air = Sky.more?.get("air") as? Map<*, *>
    val bio = Sky.more?.get("bio") as? Map<*, *>
    CardBox("Biozátěž, ovzduší a pyl") {
        val pol = (air?.get("pollen") as? List<*>).orEmpty().map { it as List<*> }.map { (k, n) -> Weather.POLLEN.first { it.first == k }.second to n as Long }
        Facts(listOfNotNull(bio?.let { Triple("Biozátěž", up(Weather.BIO[(it["level"] as Long).toInt()]), (it["why"] as List<*>).joinToString(", ").ifEmpty { "počasí se výrazně nemění" }) },
            (air?.get("aqi") as? Long)?.let { Triple("Ovzduší", up(Weather.aqiName(it.toInt())), "evropský index $it, čím méně, tím lépe") }, air?.let { Triple("UV index", "${it["uv"]}", "nejvíc za 24 hodin") },
            air?.let { Triple("Pyl", pol.maxByOrNull { it.second }?.let { up(it.first) } ?: "Žádný", pol.joinToString(", ") { "${it.first} ${it.second} zrn/m³" }) }), if (v == "line") v else "big")
        if (air != null && v != "line") Text("Teď v µg/m³: " + listOf("pm25" to "PM2,5", "pm10" to "PM10", "no2" to "NO₂", "o3" to "ozon").mapNotNull { (k, n) -> air[k]?.let { "$n $it" } }.joinToString(", "), fontSize = 12.sp, color = Dim, modifier = Modifier.padding(top = 8.dp))
        Text("Biozátěž je vlastní odhad NewsForge z předpovědi, ne biopředpověď ČHMÚ ani zdravotní rada.", fontSize = 11.sp, lineHeight = 14.sp, color = Dim, modifier = Modifier.padding(top = 6.dp))
    }
}

private fun num(x: Double) = (if (x % 1.0 == 0.0) "${x.toInt()}" else "$x").replace('.', ',')

@Composable
private fun NowCard(f: Forecast, v: String) {
    val now = System.currentTimeMillis()
    val look = Look("obloha")
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))) {
        Painted(Modifier.matchParentSize()) { Draw.back(it, look, f, now) }
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WeatherIcon(f.icon, if (v == "big") 104.dp else if (v == "line") 56.dp else 84.dp)
                    Text(Draw.deg(f.t), fontSize = if (v == "big") 64.sp else if (v == "line") 36.sp else 52.sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(start = 10.dp))
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(f.text.ifEmpty { "teď" }.replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("dnes ${Draw.deg(f.days[0].lo)} až ${Draw.deg(f.days[0].hi)}", fontSize = 13.sp)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf("Pocitově" to f.feels?.let { Draw.deg(it) }, "Vítr" to f.wind?.let { "$it m/s" }, "Vlhkost" to f.hum?.let { "$it %" }, "Srážky" to num(f.days[0].mm) + " mm").forEach { (n, x) ->
                        if (x != null) Column { Text(n, fontSize = 12.sp, color = Color.White.copy(.85f)); Text(x, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                    }
                }
                if (f.hours.size > 2 && v != "line") LazyRow { item { Painted(Modifier.width((f.hours.size * 46).dp).height(if (v == "big") 160.dp else 120.dp)) { Draw.chart(it, look, f.hours, 0f, 0f, it.w, it.h) } } }
                val src = Weather.NAME[f.src].orEmpty()
                Text("$src, načteno ${Widgets.time(Sky.at)}" + (if (f.src != Sky.source) ". ${Weather.NAME[Sky.source]} teď neodpovídá, proto je tu náhradní zdroj." else if (Sky.error.isNotEmpty()) ". Novější předpověď se nepodařilo načíst." else ""),
                    fontSize = 11.sp, color = Color.White.copy(.85f), modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun RadarCard(city: City, v: String) {
    val fr = Sky.frames
    var play by remember { mutableStateOf(true) }
    var zoom by remember { mutableIntStateOf(1) }
    var at by remember(fr) { mutableIntStateOf(fr.indexOfLast { !it.future }.coerceAtLeast(0)) }
    LaunchedEffect(play, fr) { while (play && fr.size > 1) { delay(if (at == fr.size - 1) 1500 else 430); at = (at + 1) % fr.size } }
    val look = Look(if (!Pal0.dark && Maps.kind() == "tmava") "svetly" else "puvodni")
    val kind = Maps.kind()
    val base by produceState<Base?>(null, kind, zoom, city.lat, city.lon) { value = Maps.get(kind, city.lat to city.lon, zoom) }
    val data = remember(city.lat, city.lon, base, kind) { WData(map = Widgets.radarMap(), base = base, home = city.lat to city.lon, style = Maps.style(kind)) }
    CardBox("Radar", "ČHMÚ, kde prší a kam to jde") {
        if (v != "line") Box(Modifier.padding(bottom = 8.dp)) { Chips(Maps.KINDS, kind) { Store.put("opt:map", it) } }
        Box(Modifier.fillMaxWidth().aspectRatio(if (v == "big") 1.05f else if (v == "line") 2.1f else 1.5f)) {
            Painted(Modifier.fillMaxSize()) { p ->
                Draw.mapBase(p, look, data, zoom)
                fr.getOrNull(at)?.let { Draw.mapFrame(p, it.img, data, zoom) }
                Draw.mapTop(p, look, data, zoom)
                Draw.drawCredit(p, base?.kind, p.w)
                fr.getOrNull(at)?.let { Draw.chip(p, Instant.ofEpochMilli(it.ts).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("H:mm")) + if (it.future) " výhled" else "", p.w - 10, p.h - 36, it.future, 0) }
            }
            if (fr.isEmpty()) Text(Sky.radarError.ifEmpty { "Načítám radar…" }, color = Dim, modifier = Modifier.align(Alignment.Center))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { play = !play }) { Icon(if (play) Icons.Default.Pause else Icons.Default.PlayArrow, if (play) "Pozastavit radar" else "Přehrát radar", tint = Accent) }
            Slider(at.toFloat(), { play = false; at = it.toInt().coerceIn(0, maxOf(0, fr.size - 1)) }, Modifier.weight(1f), valueRange = 0f..maxOf(1, fr.size - 1).toFloat())
        }
        Text("Výška pohledu", fontSize = 12.sp, color = Dim)
        Chips(Draw.ZOOMS.mapIndexed { i, n -> "$i" to n }, "$zoom") { zoom = it.toInt() }
        if (base == null && Maps.problem.isNotEmpty() && (kind == "mapa" || kind == "letecka")) Text(Maps.problem, fontSize = 12.sp, color = Bad)
        if (v != "line") Text("Poslední dvě hodiny po deseti minutách, oranžový čas je výpočet na příští hodinu.", fontSize = 11.sp, color = Dim)
    }
}

private fun dayName(q: LocalDate): String = when (java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(Weather.PRAGUE), q)) { 0L -> "Dnes"; 1L -> "Zítra"; else -> DAYS[q.dayOfWeek.value - 1] }

/** Dny podle vzhledu karty: velké a malé dlaždice, řádky, nebo nízké řádky. */
@Composable
private fun DaysBox(l: List<Day>, lo: Int, hi: Int, v: String) {
    if (v == "row" || v == "line") return l.forEach { DayRow(it, lo, hi, v == "line") }
    val big = v == "big"
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = if (wide()) (if (big) 5 else 7) else if (big) 2 else 4) {
        l.forEach { d ->
            val q = LocalDate.parse(d.d)
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Surface2).padding(vertical = 9.dp, horizontal = 3.dp).semantics(true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (big) dayName(q) else dayName(q).let { if (it.length > 6) Draw.dayShort(d.d) else it }, fontWeight = FontWeight.SemiBold, fontSize = if (big) 15.sp else 13.sp, maxLines = 1)
                Text("${q.dayOfMonth}. ${q.monthValue}.", fontSize = 11.sp, color = Dim)
                WeatherIcon(d.icon, if (big) 66.dp else 38.dp)
                if (big) Text(d.text, fontSize = 12.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${Draw.deg(d.hi)} / ${Draw.deg(d.lo)}", fontWeight = FontWeight.Bold, fontSize = if (big) 17.sp else 13.sp, maxLines = 1)
                Text(if (d.mm > 0) num(d.mm) + " mm" else "", fontSize = 11.sp, color = Accent2)
            }
        }
        // doplnit poslední řadu, ať mají dlaždice stejnou šířku
        val n = if (wide()) (if (big) 5 else 7) else if (big) 2 else 4
        repeat((n - l.size % n) % n) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun DayRow(d: Day, lo: Int, hi: Int, low: Boolean) {
    val q = LocalDate.parse(d.d)
    Row(Modifier.fillMaxWidth().height(if (low) 24.dp else 38.dp).semantics(true) {}, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(74.dp)) {
            Text(dayName(q), fontSize = if (low) 12.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, lineHeight = 16.sp)
            if (!low) Text("${q.dayOfMonth}. ${q.monthValue}.", fontSize = 11.sp, color = Dim, lineHeight = 13.sp)
        }
        WeatherIcon(d.icon, if (low) 22.dp else 30.dp)
        Text(if (d.mm > 0) num(d.mm) + " mm" else "", fontSize = 12.sp, color = Accent2, textAlign = TextAlign.End, modifier = Modifier.width(58.dp))
        Text(Draw.deg(d.lo), fontSize = 14.sp, color = Dim, textAlign = TextAlign.End, modifier = Modifier.width(38.dp).padding(end = 7.dp))
        val back = Surface2
        Canvas(Modifier.weight(1f).height(6.dp)) {
            val r = maxOf(1, hi - lo).toFloat(); val c = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
            drawRoundRect(back, cornerRadius = c)
            val a = (d.lo - lo) / r * size.width; val b = maxOf(a + size.height, (d.hi - lo) / r * size.width)
            drawRoundRect(Brush.horizontalGradient(listOf(Color(Draw.tone(d.lo)), Color(Draw.tone(d.hi))), a, b), androidx.compose.ui.geometry.Offset(a, 0f), androidx.compose.ui.geometry.Size(b - a, size.height), c)
        }
        Text(Draw.deg(d.hi), fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.width(38.dp))
    }
}

@Composable
private fun Compare() = CardBox("Srovnání předpovědí", "Když se shodnou, dá se na ně víc spolehnout") {
    val ks = Weather.SOURCES.filter { it.first in Sky.all }
    val ds = Sky.all.values.flatMap { f -> f.days.map { it.d } }.distinct().sorted().take(7)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        Column(Modifier.width(88.dp)) { Text("", fontSize = 12.sp, modifier = Modifier.height(22.dp)); ks.forEach { Box(Modifier.height(40.dp), contentAlignment = Alignment.CenterStart) { Text(it.second, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) } } }
        ds.forEach { d ->
            val q = LocalDate.parse(d)
            Column(Modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${Draw.dayShort(d).lowercase()} ${q.dayOfMonth}. ${q.monthValue}.", fontSize = 12.sp, color = Dim, modifier = Modifier.height(22.dp))
                ks.forEach { (k, _, _) ->
                    val x = Sky.all[k]?.days?.firstOrNull { it.d == d }
                    Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) { if (x == null) Text("–", color = Dim) else { WeatherIcon(x.icon, 24.dp); Text(" ${x.hi}° / ${x.lo}°", fontSize = 13.sp) } }
                }
            }
        }
    }
}

@Composable
fun CityDialog(close: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var l by remember { mutableStateOf<List<City>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    LaunchedEffect(q) {
        if (q.trim().length < 2) return@LaunchedEffect
        delay(450)
        msg = "Hledám…"
        try { l = withContext(Dispatchers.IO) { Sky.cities(q.trim()) }; msg = if (l.isEmpty()) "Nic takového jsem nenašel." else "" }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { msg = "Hledání se nepovedlo, zkontrolujte připojení." }
    }
    val scope = rememberCoroutineScope()
    val ask = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) {
        if (Where.allowed) { Store.put("mob:gps", true); App.scope.launch { Sky.locate(true) } } else Msg.show("Bez povolení polohy vyberte místo ručně.")
    }
    val back = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (!ok) Msg.show("Na pozadí zůstane ve widgetech poslední známé místo.") }
    AlertDialog(onDismissRequest = close, title = { Text("Místo pro počasí a okolí") }, text = {
        Column {
            Row(Modifier.fillMaxWidth().clickable { if (Where.follow) Store.put("mob:gps", false) else if (Where.allowed) Store.put("mob:gps", true) else ask.launch(Where.PERMS) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.MyLocation, null, tint = Accent)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text("Podle polohy telefonu", fontWeight = FontWeight.SemiBold)
                    Text(if (!Where.follow) "Místo se bude měnit samo, kde zrovna jste" else if (Where.busy) "Zjišťuji polohu…" else Where.error.ifEmpty { "Teď: " + (Where.here?.name ?: "neznámé místo") }, fontSize = 12.sp, color = Dim)
                }
                Switch(Where.follow, null)
            }
            if (Where.follow) {
                if (android.os.Build.VERSION.SDK_INT >= 29 && !Where.background) TextButton(onClick = { back.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) { Text("Povolit i pro widgety na pozadí (Vždy povolit)") }
                TextButton(onClick = { scope.launch { Sky.locate(true) } }) { Text("Zjistit polohu znovu") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Border)
            Text("Nebo vyberte místo" + (Sky.chosen?.let { ", teď ${it.name}" } ?: ""), fontSize = 13.sp, color = Dim, modifier = Modifier.padding(bottom = 6.dp))
            SearchField(q, "Město nebo obec", { q = it }, Modifier.fillMaxWidth())
            Text(msg, color = Dim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            LazyColumn(Modifier.heightIn(max = 260.dp)) {
                items(l) { c -> Column(Modifier.fillMaxWidth().clickable { Store.put("mob:gps", false); Store.put("opt:city", c.map()); close() }.padding(vertical = 9.dp)) { Text(c.name, fontWeight = FontWeight.SemiBold); Text(c.area, fontSize = 12.sp, color = Dim) } }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Zavřít") } })
}
