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
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Barva růstu a poklesu podle motivu. */
@Composable fun trend(c: Double?): Color = if (c == null || kotlin.math.abs(c) < .005) Dim else if (c > 0) Ok else Bad

@Composable
private fun Spark(q: Quote?, fund: Boolean, modifier: Modifier, width: Float = 1.7f) {
    val col = trend(q?.c).toArgb(); val hair = Dim.copy(.4f).toArgb()
    Painted(modifier) { p -> if (q != null) Draw.spark(p, q.s, if (q.s.size > 1 && !fund) q.p - q.d else null, 0f, 2f, p.w, p.h - 4, col, hair, width) }
}

private fun priceOf(t: Tick) = t.q?.let { Burza.money(it.p, t.sym, it.u) } ?: "–"
private fun codeOf(sym: String) = if (Burza.isFund(sym)) "podílový fond, cena jednou denně" else sym.removePrefix("^").substringBefore("=")

/** Kurz jako karta nebo řádek podle vzhledu karty. */
@Composable
fun TickCard(t: Tick, v: String, modifier: Modifier, open: (Tick) -> Unit) {
    val box = modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, Border, RoundedCornerShape(14.dp)).clickable(onClickLabel = "Podrobnosti") { open(t) }
    if (v == "big" || v == "card") Column(box.padding(12.dp)) {
        Text(t.name, fontSize = 13.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(priceOf(t), fontSize = if (v == "big") 22.sp else 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Text(t.q?.let { Burza.percent(it.c) } ?: "", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = trend(t.q?.c), maxLines = 1)
        Spark(t.q, Burza.isFund(t.sym), Modifier.fillMaxWidth().padding(top = 6.dp).height(if (v == "big") 84.dp else 44.dp))
    } else Row((if (v == "line") modifier.clickable(onClickLabel = "Podrobnosti") { open(t) }.padding(horizontal = 4.dp, vertical = 6.dp) else box.padding(horizontal = 12.dp, vertical = 10.dp)), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(t.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (v != "line") Text(codeOf(t.sym), fontSize = 12.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (v != "line") Spark(t.q, Burza.isFund(t.sym), Modifier.padding(horizontal = 10.dp).width(78.dp).height(34.dp), 1.5f)
        Column(horizontalAlignment = Alignment.End) {
            Text(priceOf(t), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            Text(t.q?.let { Burza.percent(it.c) } ?: "", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = trend(t.q?.c), maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun Title(t: String, sub: String = "", end: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(t, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() }); if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = Dim) }
    end()
}

@Composable
fun FinanceTab() = Column(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, Border, RoundedCornerShape(12.dp))) {
        for ((k, n) in listOf("kurzy" to "Kurzy", "zpravy" to "Zprávy", "firmy" to "Firmy", "vysledky" to "Výsledky")) {
            val on = Nav.fin == k
            Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).then(if (on) Modifier.background(accentBrush()) else Modifier).selectable(on, role = androidx.compose.ui.semantics.Role.Tab) { Nav.fin = k }.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                Text(n, fontSize = 13.sp, maxLines = 1, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) Color.White else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
    when (Nav.fin) { "zpravy" -> FinanceNews(); "firmy" -> FirmNews(); "vysledky" -> FirmResults(); else -> Quotes() }
}

/** Finanční zpravodajství ze všech zapnutých zdrojů. */
@Composable
private fun FinanceNews() {
    var kind by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var pulled by remember { mutableStateOf(false) }
    val fin = remember(Store.rev) { News.sources().filter { it.group == "finance" }.map { it.id }.toSet() }
    val l = remember(News.stories, kind, fin) { News.stories.filter { s -> if (kind == "burza") s.items.any { it.src in fin } else s.lead.cat == "ekonomika" || s.items.any { it.src in fin } }.sortedByDescending { it.lead.ts } }
    PullToRefreshBox(pulled, { pulled = true; scope.launch { News.refresh(); pulled = false } }, Modifier.fillMaxSize()) {
        StoryList(l, if (News.busy) "Načítám zprávy…" else "Zatím tu nic není. Finanční zdroje zapnete na kartě Zdroje.", "finance", { Chips(listOf("" to "Ekonomika a firmy", "burza" to "Burza a investice"), kind) { kind = it } })
    }
}

/** Zprávy o tom, co uživatel sleduje. */
@Composable
private fun FirmNews() {
    var one by rememberSaveable { mutableStateOf("") }
    val watch = Market.watch
    LaunchedEffect(watch.map { it.sym }) { Firms.load(watch, onlyNews = true) }
    val l = remember(Firms.all, News.arts, watch.map { it.sym }, one) { watch.filter { one.isEmpty() || it.sym == one }.flatMap { Firms.news(it) }.distinctBy { it.id }.sortedByDescending { it.ts }.take(150).map { Story(listOf(it)) } }
    StoryList(l, if (Firms.busy) "Hledám zprávy o tom, co sledujete…" else Firms.error.ifEmpty { "O tom, co sledujete, teď nikdo nepíše." }, "finance", { Chips(listOf("" to "Všechno sledované") + watch.map { it.sym to it.name }, one.takeIf { o -> watch.any { it.sym == o } }.orEmpty()) { one = it } })
}

/** Hospodaření, dividendy a výroční zprávy sledovaných firem. */
@Composable
private fun FirmResults() {
    var show by remember { mutableStateOf<Tick?>(null) }
    val firms = Market.watch.filter { Burza.isCompany(it.sym) }
    LaunchedEffect(firms.map { it.sym }) { Market.load(); Firms.load(firms, onlyResults = true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp, 6.dp, 14.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (firms.isEmpty()) item { Center("Mezi sledovanými zatím není žádná firma. Přidejte si akcie na kartě Kurzy.") }
        items(firms, key = { it.sym }) { s ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, Border, RoundedCornerShape(16.dp)).clickable(onClickLabel = "Podrobnosti") { show = Tick(s.sym, s.name, Market.quotes[s.sym]) }.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Text(s.name, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f).semantics { heading() }); Market.quotes[s.sym]?.let { q -> Text(Burza.percent(q.c), color = trend(q.c), fontWeight = FontWeight.SemiBold, fontSize = 13.sp) } }
                val f = Firms[s.sym]; val r = f.res; val y = r?.years?.lastOrNull()
                if (y == null) Text(if (Firms.busy) "Načítám výsledky…" else "Hospodářské výsledky nejsou k dispozici.", color = Dim, fontSize = 13.sp) else {
                    val o = r.years.getOrNull(r.years.size - 2)
                    Text("Rok končící ${day(y.d)}, změna proti předchozímu roku", color = Dim, fontSize = 12.sp)
                    Fact("Tržby", y.r, Burza.growth(y.r, o?.r), r.cur); Fact("Čistý zisk", y.n, Burza.growth(y.n, o?.n), r.cur)
                }
                f.div.firstOrNull()?.let { (t, a) -> Row(Modifier.padding(top = 5.dp)) { Text("Poslední dividenda", color = Dim, modifier = Modifier.weight(1f), fontSize = 14.sp); Text("${Burza.money(a, s.sym)}, ${at(t, DAY)}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) } }
                Reports(s)
            }
        }
        item { Text("Hospodářské výsledky a dividendy: Yahoo Finance. Zprávy o firmách: vlastní zdroje a Bing Zprávy.", fontSize = 11.sp, color = Dim) }
    }
    show?.let { t -> StockSheet(t) { show = null } }
}

private fun day(d: String) = d.split('-').let { "${it[2].toInt()}. ${it[1].toInt()}. ${it[0]}" }

@Composable
private fun Fact(n: String, v: Double?, g: Double?, cur: String) {
    if (v == null) return
    Row(Modifier.padding(top = 5.dp)) { Text(n, color = Dim, modifier = Modifier.weight(1f), fontSize = 14.sp); if (g != null) Text(Burza.percent(g), color = trend(g), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(end = 10.dp)); Text(Burza.big(v, cur), fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
}

@Composable
private fun Reports(s: Stock) {
    val c = LocalContext.current
    OutlinedButton(onClick = { runCatching { c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(Burza.reportsUrl(s.sym, s.name)))) } }, Modifier.padding(top = 8.dp)) { Icon(Icons.Default.Description, null, Modifier.size(18.dp)); Text(if (Burza.isFund(s.sym)) "Dokumenty fondu" else "Výroční zprávy", Modifier.padding(start = 7.dp)) }
}

/** Sloupce tržeb nebo zisku po letech. */
@Composable
private fun Years(title: String, l: List<Pair<String, Double>>, cur: String) {
    if (l.size < 2) return
    val top = l.maxOf { kotlin.math.abs(it.second) }.takeIf { it > 0 } ?: return
    Text(title, fontSize = 13.sp, color = Dim, modifier = Modifier.padding(top = 12.dp))
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        l.forEach { (n, v) -> Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(Burza.big(v).replace("\u00a0", "\n"), fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Box(Modifier.padding(top = 3.dp).fillMaxWidth().height((8 + 62 * kotlin.math.abs(v) / top).dp).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(if (v < 0) SolidColor(Bad) else accentBrush()))
            Text(n, fontSize = 11.sp, color = Dim)
        } }
    }
}

@Composable
private fun Quotes() {
    val scope = rememberCoroutineScope()
    var edit by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    var order by remember { mutableStateOf(false) }
    var show by remember { mutableStateOf<Tick?>(null) }
    var pulled by remember { mutableStateOf(false) }
    val lay = Core.layout(Store.raw("opt:fin"), Core.FIN)
    val v = view("finance")
    LaunchedEffect(Unit) { Market.load() }
    val watch = Market.watch
    val on = lay.filter { it.second }.map { it.first }
    val more = remember(on) { Burza.groups.filter { it.id in on }.flatMap { g -> g.items.map { it.sym } } }
    LaunchedEffect(more, watch.size) { while (true) { Market.update(more); delay(30_000) } }
    val low = v == "line"
    PullToRefreshBox(pulled, { pulled = true; scope.launch { Market.update(more, true); pulled = false } }, Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Adaptive(when (v) { "big" -> 280.dp; "card" -> 150.dp; else -> 330.dp }), Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp, 6.dp, 14.dp, 24.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(if (low) 0.dp else 9.dp)) {
            fun wide(key: String, f: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { f() }
            wide("hlava") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (Market.error.isNotEmpty()) "Kurzy se nepodařilo načíst: ${Market.error}." else if (Market.at > 0) "Načteno ${Widgets.time(Market.at).replaceFirstChar { it.lowercase() }}" else "Načítám kurzy…", fontSize = 12.sp, color = if (Market.error.isEmpty()) Dim else Bad, modifier = Modifier.weight(1f))
                    Button(onClick = { pick = true }) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Text("Přidat", Modifier.padding(start = 5.dp)) }
                }
            }
            for (k in on) when (k) {
                "watch" -> {
                    wide("n:watch") { Title("Sledované") { TextButton(onClick = { order = true }) { Text("Upravit") } } }
                    if (watch.isEmpty()) wide("nic") { Center("Zatím nic nesledujete. Přidejte si akcie, měny, komodity nebo fondy.", "Přidat") { pick = true } }
                    gridItems(Market.ticks(watch), key = { "w:" + it.sym }) { TickCard(it, v, Modifier.fillMaxWidth()) { x -> show = x } }
                }
                "cnb" -> if (News.rates.isNotEmpty()) wide(k) { Cnb() }
                "news" -> {
                    val l = News.stories.filter { it.lead.cat == "ekonomika" }.take(8)
                    if (l.isNotEmpty()) { wide("n:news") { Title("Zprávy z ekonomiky") { TextButton(onClick = { Nav.news("ekonomika") }) { Text("Všechny") } } }; gridItems(l, key = { "z:" + it.lead.id }, span = { GridItemSpan(maxLineSpan) }) { StoryCard(it, if (low) "line" else "row", Modifier.fillMaxWidth()) } }
                }
                else -> Burza.groups.firstOrNull { it.id == k }?.let { g ->
                    wide("n:$k") { Title(g.name) }
                    gridItems(Market.ticks(g.items), key = { "$k:" + it.sym }) { TickCard(it, v, Modifier.fillMaxWidth()) { x -> show = x } }
                }
            }
            wide("upravit") { Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { OutlinedButton(onClick = { edit = true }) { Text("Upravit Finance") } } }
            wide("zdroje") { Text("Kurzy: Yahoo Finance, podílové fondy Vídeňská burza (data OeKB), kurzovní lístek ČNB. Ceny mohou být o 15 i víc minut zpožděné a jsou jen pro přehled, nejde o investiční doporučení.", fontSize = 11.sp, lineHeight = 15.sp, color = Dim) }
        }
    }
    if (edit) LayoutEdit("Upravit Finance", "opt:fin", Core.FIN) { edit = false }
    if (pick) StockPicker(watch, { Market.toggle(it.sym, it.name) }) { pick = false }
    if (order) StockOrder("Sledované", watch, { Market.save(it) }, { order = false; pick = true }) { order = false }
    show?.let { t -> StockSheet(t) { show = null } }
}

/** Řada sledovaných kurzů na Domů. */
@Composable
fun MarketStrip() {
    var show by remember { mutableStateOf<Tick?>(null) }
    LaunchedEffect(Unit) { Market.load() }
    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) { items(Market.ticks(Market.watch), key = { it.sym }) { TickCard(it, "card", Modifier.width(150.dp)) { x -> show = x } } }
    show?.let { t -> StockSheet(t) { show = null } }
}

private val HM = DateTimeFormatter.ofPattern("H:mm")
private val DM = DateTimeFormatter.ofPattern("d. M. H:mm")
private val DAY = DateTimeFormatter.ofPattern("d. M. yyyy")
private fun at(t: Long, f: DateTimeFormatter) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(f)

/** Podrobnosti jednoho kurzu s grafem za zvolené období. */
@Composable
fun StockSheet(t0: Tick, close: () -> Unit) {
    val t = Tick(t0.sym, t0.name, Market.quotes[t0.sym] ?: t0.q)
    val fund = Burza.isFund(t.sym)
    var range by remember { mutableStateOf("1d") }
    var err by remember { mutableStateOf("") }
    val d by produceState<Detail?>(null, t.sym, range) { value = null; err = ""; if (!fund) try { value = Market.detail(t.sym, range); if (value == null) err = "Pro tohle období nejsou data." } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = "Graf se nepodařilo načíst: ${Net.reason(e)}." } }
    var touch by remember(range) { mutableStateOf<Float?>(null) }
    val on = Market.watched(t.sym)
    val ctx = LocalContext.current
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(t.name, fontWeight = FontWeight.Bold, fontSize = 20.sp); Text(listOf(codeOf(t.sym), d?.place.orEmpty(), d?.kind.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 12.sp, color = Dim) }
                IconButton(onClick = { Market.toggle(t.sym, t.name); Msg.show(if (on) "${t.name}: už nesledujete." else "${t.name}: sledujete.") }) { Icon(if (on) Icons.Default.Star else Icons.Default.StarBorder, if (on) "Přestat sledovat" else "Sledovat", tint = if (on) Color(0xFFF5B301) else Dim) }
            }
            val cur = d?.cur?.takeIf { d?.kind != "Index" } ?: t.q?.u
            fun money(x: Double) = Burza.money(x, t.sym, if (d?.kind == "Index") "" else cur)
            val s = if (fund) emptyList() else d?.s.orEmpty()
            val i = touch?.takeIf { s.size > 1 }?.let { (it * (s.size - 1)).toInt().coerceIn(0, s.size - 1) }
            Text(if (i != null) money(s[i].second) else t.q?.let { money(it.p) } ?: "–", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            // u delších období změna za celé období
            val from = if (range == "1d") null else s.firstOrNull()?.second
            val last = s.lastOrNull()?.second
            val pc = if (from != null && last != null && from != 0.0) (last - from) / from * 100 else t.q?.c
            Text(if (i != null) at(s[i].first, if (range == "1d") HM else if (range == "5d") DM else DAY) else if (from != null && last != null) "${Burza.percent(pc!!)} za ${mapOf("5d" to "týden", "1mo" to "měsíc", "6mo" to "půl roku", "1y" to "rok", "5y" to "5 let", "max" to "celou dobu")[range]}" else t.q?.let { Burza.change(it) + "   " + Burza.percent(it.c) } ?: "", color = if (i != null) Dim else trend(pc), fontWeight = FontWeight.SemiBold)
            val col = trend(pc).toArgb(); val hair = Dim.copy(.5f).toArgb(); val mark = MaterialTheme.colorScheme.onSurface.toArgb()
            Box(Modifier.fillMaxWidth().padding(top = 12.dp).height(190.dp), contentAlignment = Alignment.Center) {
                val line = if (fund) t.q?.s.orEmpty() else s.map { it.second }
                if (line.size > 1) Painted(Modifier.fillMaxSize().pointerInput(range, line.size) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); val c = e.changes.firstOrNull(); touch = if (c != null && c.pressed) (c.position.x / size.width).coerceIn(0f, 1f) else null } } }) { p ->
                    val prev = if (range == "1d" && !fund) d?.prev else null
                    Draw.spark(p, line, prev, 0f, 4f, p.w, p.h - 8, col, hair, 2.2f)
                    if (i != null) p.line(p.w * i / (s.size - 1), 0f, p.w * i / (s.size - 1), p.h, 1f, mark)
                } else Text(if (fund) "Průběh se skládá z denních cen, které NewsForge postupně posbírá." else err.ifEmpty { "Načítám graf…" }, color = Dim, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            if (!fund) { if (s.size > 1) Row { Text(at(s.first().first, if (range == "1d") HM else DAY), fontSize = 11.sp, color = Dim, modifier = Modifier.weight(1f)); Text(at(s.last().first, if (range == "1d") HM else DAY), fontSize = 11.sp, color = Dim) }; Chips(Burza.RANGES.map { it.first to it.second }, range) { range = it } }
            d?.let { x ->
                val l = listOfNotNull(x.hi?.let { "Dnes nejvíc" to money(it) }, x.lo?.let { "Dnes nejmíň" to money(it) }, x.hi52?.let { "Nejvíc za rok" to money(it) }, x.lo52?.let { "Nejmíň za rok" to money(it) }, x.vol?.takeIf { it > 0 }?.let { "Objem" to Burza.number(it, 0) }, x.t.takeIf { it > 0 }?.let { "Poslední obchod" to at(it, DM) })
                l.chunked(2).forEach { r -> Row(Modifier.fillMaxWidth().padding(top = 10.dp)) { r.forEach { (n, y) -> Column(Modifier.weight(1f)) { Text(n, fontSize = 12.sp, color = Dim); Text(y, fontWeight = FontWeight.SemiBold) } }; if (r.size == 1) Spacer(Modifier.weight(1f)) } }
            }
            val s0 = Stock(t.sym, t.name); val firm = Firms[t.sym]
            LaunchedEffect(t.sym) { Firms.load(listOf(s0)) }
            firm.res?.takeIf { it.years.isNotEmpty() }?.let { r ->
                Title("Hospodaření", if (r.cur.isEmpty()) "" else "roční výsledky v ${r.cur}")
                Years("Tržby", r.years.takeLast(5).mapNotNull { y -> y.r?.let { y.d.take(4) to it } }, r.cur)
                Years("Čistý zisk", r.years.takeLast(5).mapNotNull { y -> y.n?.let { y.d.take(4) to it } }, r.cur)
                val y = r.years.last()
                Spacer(Modifier.height(6.dp)); Fact("Provozní zisk", y.o, null, r.cur); Fact("Vlastní kapitál", y.e, null, r.cur); Fact("Dluh", y.b, null, r.cur)
                r.quarters.lastOrNull()?.let { q -> Fact("Čistý zisk za čtvrtletí do ${day(q.d)}", q.n, null, r.cur) }
            }
            if (firm.div.isNotEmpty()) { Title("Dividendy na akcii"); firm.div.take(6).forEach { (d0, a) -> Row(Modifier.padding(top = 4.dp)) { Text(at(d0, DAY), color = Dim, modifier = Modifier.weight(1f)); Text(money(a), fontWeight = FontWeight.SemiBold) } } }
            if (fund || Burza.isCompany(t.sym)) Reports(s0)
            val nl = remember(firm, News.arts) { Firms.news(s0).take(6) }
            if (nl.isNotEmpty()) { Title("Zprávy"); Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) { nl.forEach { StoryCard(Story(listOf(it)), "row", Modifier.fillMaxWidth()) } } }
            if (fund) OutlinedButton(onClick = { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(Burza.FUND + t.sym))) } }, Modifier.padding(top = 12.dp)) { Text("Graf na webu Vídeňské burzy") }
        }
    }
}

/** Výběr kurzů: hledání podle názvu, značky i ISIN a přibalený seznam po skupinách. */
@Composable
fun StockPicker(cur: List<Stock>, toggle: (Stock) -> Unit, close: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Found>?>(null) }
    var err by remember { mutableStateOf("") }
    LaunchedEffect(q) {
        found = null; err = ""
        if (q.trim().length < 2) return@LaunchedEffect
        delay(350)
        try { found = Market.search(q.trim()) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = "Hledání se nepovedlo: ${Net.reason(e)}." }
    }
    val on = cur.map { it.sym }.toSet()
    @Composable fun One(sym: String, name: String, sub: String) = Row(Modifier.fillMaxWidth().clickable { toggle(Stock(sym, name)) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(sym in on, null, Modifier.padding(8.dp))
        Column(Modifier.weight(1f)) { Text(name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(sub, fontSize = 12.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
    AlertDialog(onDismissRequest = close, title = { Text("Co sledovat") }, text = {
        Column {
            SearchField(q, "Název, značka nebo ISIN", { q = it }, Modifier.fillMaxWidth())
            LazyColumn(Modifier.padding(top = 8.dp).height(420.dp)) {
                if (q.trim().length >= 2) {
                    val l = found
                    if (l == null) item { Text(err.ifEmpty { "Hledám…" }, color = Dim) } else {
                        if (l.isEmpty()) item { Text("Nic takového jsem nenašel. Zkuste značku z burzy, třeba HBH.DE, nebo ISIN.", color = Dim) }
                        items(l, key = { it.sym }) { One(it.sym, it.name, listOf(it.sym, it.place, it.kind).filter { x -> x.isNotEmpty() }.joinToString(" · ")) }
                    }
                } else Burza.groups.forEach { g ->
                    item(key = g.id) { Text(g.name, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)) }
                    items(g.items, key = { it.sym }) { One(it.sym, it.name, it.sym) }
                }
            }
        }
    }, confirmButton = { Button(onClick = close) { Text("Hotovo") } })
}

/** Pořadí a odebrání vybraných kurzů. */
@Composable
fun StockOrder(title: String, l: List<Stock>, save: (List<Stock>) -> Unit, add: () -> Unit, close: () -> Unit) = AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
    LazyColumn(Modifier.heightIn(max = 440.dp)) {
        itemsIndexed(l, key = { _, s -> s.sym }) { i, s ->
            fun move(d: Int) { val j = i + d; if (j in l.indices) save(l.toMutableList().also { it[i] = l[j]; it[j] = s }) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.name, Modifier.weight(1f), fontSize = 14.sp, maxLines = 2)
                IconButton(onClick = { move(-1) }, Modifier.size(36.dp), enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, "Nahoru") }
                IconButton(onClick = { move(1) }, Modifier.size(36.dp), enabled = i < l.size - 1) { Icon(Icons.Default.KeyboardArrowDown, "Dolů") }
                IconButton(onClick = { save(l.filter { it.sym != s.sym }) }, Modifier.size(36.dp)) { Icon(Icons.Default.Close, "Odebrat", tint = Bad) }
            }
        }
        if (l.isEmpty()) item { Text("Seznam je prázdný.", color = Dim) }
    }
}, confirmButton = { Button(onClick = close) { Text("Hotovo") } }, dismissButton = { TextButton(onClick = add) { Text("Přidat") } })

private val FLAG = listOf("EUR" to "euro", "USD" to "americký dolar", "GBP" to "libra", "PLN" to "zlotý", "CHF" to "švýcarský frank", "HUF" to "forint", "HRK" to "kuna", "SEK" to "švédská koruna", "NOK" to "norská koruna", "DKK" to "dánská koruna", "JPY" to "jen", "CAD" to "kanadský dolar", "AUD" to "australský dolar", "TRY" to "turecká lira", "CNY" to "jüan", "RON" to "rumunský lei", "THB" to "baht")

/** Kurzy ČNB a převod mezi měnami. */
@Composable
private fun Cnb() {
    val r = News.rates + ("CZK" to 1.0)
    val l = FLAG.filter { it.first in r }
    var a by remember { mutableStateOf("100") }
    var from by remember { mutableStateOf("EUR") }
    var to by remember { mutableStateOf("CZK") }
    var all by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, Border, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Text("Kurzovní lístek ČNB", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.semantics { heading() })
        (if (all) l else l.take(5)).forEach { (k, n) -> Row(Modifier.padding(top = 5.dp)) { Text(k, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(52.dp)); Text(n, color = Dim, modifier = Modifier.weight(1f)); Text(Burza.number(r.getValue(k), 3) + "\u00a0Kč", fontWeight = FontWeight.SemiBold) } }
        if (l.size > 5) TextButton(onClick = { all = !all }, contentPadding = PaddingValues(0.dp)) { Text(if (all) "Méně měn" else "Všechny měny") }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Border)
        Text("Převodník", fontWeight = FontWeight.SemiBold)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(a, { x -> a = x.filter { it.isDigit() || it == ',' || it == '.' }.take(12) }, Modifier.weight(1f).height(42.dp), singleLine = true, cursorBrush = SolidColor(Accent), textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 17.sp, fontWeight = FontWeight.SemiBold), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) { inner -> Row(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Surface2).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { inner() } }
            Cur(from, r.keys) { from = it }
            IconButton(onClick = { val x = from; from = to; to = x }) { Icon(Icons.Default.SwapHoriz, "Prohodit měny", tint = Accent) }
            Cur(to, r.keys) { to = it }
        }
        val x = a.replace(',', '.').toDoubleOrNull()
        if (x != null) Text("${Burza.number(x, if (x % 1.0 == 0.0) 0 else 2)} $from = ${Burza.number(x * r.getValue(from) / r.getValue(to), 2)} $to", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Cur(v: String, l: Set<String>, pick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box { TextButton(onClick = { open = true }) { Text(v, fontWeight = FontWeight.Bold) }; DropdownMenu(open, { open = false }) { (listOf("CZK") + FLAG.map { it.first } + l.sorted()).distinct().filter { it in l }.forEach { k -> DropdownMenuItem({ Text(k) }, { pick(k); open = false }) } } }
}
