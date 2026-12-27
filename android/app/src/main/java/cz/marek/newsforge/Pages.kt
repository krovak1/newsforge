package cz.marek.newsforge

import androidx.activity.result.contract.ActivityResultContracts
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
import kotlinx.coroutines.withTimeoutOrNull
import androidx.lifecycle.lifecycleScope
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
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

// ============================================================ Zdroje
@Composable
fun Stars(n: Double?, own: Boolean, onClick: () -> Unit) {
    if (n == null) return Text("bez hodnocení", fontSize = 11.sp, color = Dim, modifier = Modifier.clickable(onClickLabel = "Ohodnotit") { onClick() }.padding(vertical = 4.dp))
    val on = if (n < 2) Bad else if (own) Accent else Color(0xFFF5B301)
    Row(Modifier.clickable(onClickLabel = "Ohodnotit") { onClick() }.padding(vertical = 3.dp).clearAndSetSemantics { contentDescription = "${Ratings.text(n)} z 5 hvězdiček" }) {
        for (i in 1..5) Icon(if (n >= i) Icons.Default.Star else if (n >= i - .5) Icons.AutoMirrored.Filled.StarHalf else Icons.Default.StarBorder, null, Modifier.size(15.dp), tint = if (n >= i - .5) on else Dim.copy(.5f))
    }
}

@Composable
fun RateDialog(s: Source, close: () -> Unit) {
    val (n, why) = News.rating(s)
    val own = Store.has("star:" + s.id)
    AlertDialog(onDismissRequest = close, title = { Text(s.name) }, text = {
        Column {
            Text((if (n != null) "${Ratings.text(n)} z 5. " else "") + "$why.", fontSize = 14.sp)
            Text("Vaše hodnocení platí i v počítači a má přednost před veřejným.", fontSize = 13.sp, color = Dim, modifier = Modifier.padding(vertical = 8.dp))
            Row { for (i in 1..5) IconButton(onClick = { Store.put("star:" + s.id, i); close() }) { Icon(if (own && (n ?: 0.0) >= i) Icons.Default.Star else Icons.Default.StarBorder, Core.plural(i, "hvězdička", "hvězdičky", "hvězdiček"), tint = Accent, modifier = Modifier.size(30.dp)) } }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Zavřít") } }, dismissButton = { if (own) TextButton(onClick = { Store.put("star:" + s.id, null); close() }) { Text("Zpět na veřejné") } })
}

@Composable
fun SourcesTab() {
    var q by remember { mutableStateOf("") }
    var lang by remember { mutableStateOf("") }
    var add by remember { mutableStateOf(false) }
    var rate by remember { mutableStateOf<Source?>(null) }
    val all = News.sources()
    val n = remember(News.arts) { News.arts.groupingBy { it.src }.eachCount() }
    val list = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val v = view("src")
    val groups = Core.GROUPS.map { (g, t) -> Triple(g, t, all.filter { it.group == g && (lang.isEmpty() || it.lang == lang) && Core.fold(q) in Core.fold(it.name) }) }.filter { it.third.isNotEmpty() }
    LaunchedEffect(Nav.group) { if (Nav.group.isNotEmpty()) { var i = 1; for ((g, _, l) in groups) { if (g == Nav.group) { list.scrollToItem(i); break }; i += l.size + 1 }; Nav.group = "" } }
    val whole: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(GridCells.Adaptive(when (v) { "big" -> 300.dp; "card" -> 164.dp; else -> 330.dp }), Modifier.fillMaxSize(), list, PaddingValues(14.dp, 10.dp, 14.dp, 24.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(if (v == "card" || v == "big") 9.dp else 0.dp)) {
        item(key = "hlava", span = whole) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { SearchField(q, "Najít zdroj", { q = it }, Modifier.weight(1f)); Button(onClick = { add = true }, Modifier.padding(start = 8.dp)) { Text("Přidat") } }
                Text("Zapnuto ${News.active().size} z ${all.size}", color = Dim, fontSize = 13.sp)
                Chips(listOf("" to "Česko i Slovensko", "cs" to "České", "sk" to "Slovenské"), lang) { lang = it }
                Text("Skrýt zdroje s nízkým hodnocením", fontSize = 13.sp, color = Dim)
                Chips(listOf("0" to "Neskrývat", "2" to "Aspoň 2 ★", "3" to "Aspoň 3 ★", "4" to "Aspoň 4 ★"), "${Store.int("opt:stars", 0)}") { Store.put("opt:stars", it.toInt()) }
                Text("Hvězdičky říkají, jak médium dodržuje novinářské standardy. Nedává je NewsForge: vycházejí z MediaRatingu Nadačního fondu nezávislé žurnalistiky (nfnz.cz, licence ODC-BY), jedna hvězdička patří webům ze seznamů " +
                    "dezinformačních webů NFNZ a konspiratori.sk. Slovenská média a odborné weby v MediaRatingu nejsou, proto jsou bez hodnocení. Některá vydavatelství s metodikou nesouhlasí, takže klepnutím na hvězdičky můžete zdroj ohodnotit sami.",
                    fontSize = 11.sp, lineHeight = 15.sp, color = Dim)
            }
        }
        groups.forEach { (g, title, l) ->
            item(key = "g$g", span = whole) {
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f).semantics { heading() })
                    val on = l.any { News.isOn(it) }
                    TextButton(onClick = { l.forEach { Store.put("src:" + it.id, !on) } }) { Text(if (on) "Vypnout vše" else "Zapnout vše") }
                }
            }
            gridItems(l, key = { it.id }) { s -> SourceItem(s, n[s.id] ?: 0, v) { rate = s } }
        }
    }
    if (add) AddSource { add = false }
    rate?.let { RateDialog(it) { rate = null } }
}

@Composable
private fun SourceItem(s: Source, n: Int, v: String, rate: () -> Unit) {
    val on = News.isOn(s)
    val err = if (on) News.error(s) else ""
    val (st, why) = News.rating(s)
    val info = err.ifEmpty { if (News.poor(s)) "skryto, má málo hvězdiček" else (if (s.lang == "cs") "česky" else "slovensky") + if (n > 0) " · " + Core.plural(n, "zpráva", "zprávy", "zpráv") else "" }
    val color = if (err.isEmpty()) Dim else Bad
    val own = why == "Vaše hodnocení"
    @Composable fun Turn() = Switch(on, { Store.put("src:" + s.id, it) }, Modifier.scale(if (v == "line") .7f else .85f).semantics { contentDescription = s.name })
    @Composable fun Drop() { if (s.group == "vlastni") IconButton(onClick = { Store.put("own:" + s.url, null) }) { Icon(Icons.Default.DeleteOutline, "Odebrat vlastní zdroj", tint = Dim) } }
    val show = Modifier.clickable(onClickLabel = "Ukázat zprávy") { Nav.news("", true, s.id) }
    if (v == "row" || v == "line") Row(Modifier.fillMaxWidth().padding(vertical = if (v == "row") 4.dp else 0.dp).then(if (v == "line") Modifier.height(38.dp) else Modifier), verticalAlignment = Alignment.CenterVertically) {
        Badge(s.name, if (v == "row") 32.dp else 22.dp)
        Column(Modifier.weight(1f).padding(horizontal = if (v == "row") 12.dp else 8.dp).then(show)) {
            Text(s.name, fontWeight = FontWeight.SemiBold, fontSize = if (v == "row") 15.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (v == "row" || err.isNotEmpty()) Text(info, fontSize = if (v == "row") 12.sp else 10.sp, lineHeight = if (v == "row") 16.sp else 11.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Drop()
        Stars(st, own, rate)
        Spacer(Modifier.width(6.dp))
        Turn()
    } else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, Border, RoundedCornerShape(14.dp)).then(show).padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Badge(s.name, if (v == "big") 40.dp else 32.dp); Spacer(Modifier.weight(1f)); Drop(); Turn() }
        Text(s.name, fontWeight = FontWeight.SemiBold, fontSize = if (v == "big") 17.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        if (v == "big") Text(Ratings.host(s.site), fontSize = 12.sp, color = Dim)
        Text(info, fontSize = 12.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (v == "big") Text(why, fontSize = 11.sp, lineHeight = 14.sp, color = Dim, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
        Stars(st, own, rate)
    }
}

@Composable
private fun AddSource(close: () -> Unit) {
    var u by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var cat by remember { mutableStateOf("") }
    var sk by remember { mutableStateOf(false) }
    var warn by remember { mutableStateOf<Pair<String, String>?>(null) }
    val scope = rememberCoroutineScope()
    fun save(f: Pair<String, String>) { Store.put("own:" + f.first, mapOf("name" to f.second, "cat" to cat, "lang" to if (sk) "sk" else "cs")); Msg.show("Zdroj ${f.second} je přidaný."); close() }
    AlertDialog(onDismissRequest = close, title = { Text("Přidat vlastní zdroj") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Vložte adresu webu nebo jeho RSS kanálu. Kanál na webu si NewsForge najde sám.", fontSize = 13.sp, color = Dim)
            OutlinedTextField(u, { u = it; warn = null }, singleLine = true, placeholder = { Text("https://") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            Chips(listOf("" to "Kategorii poznat") + Core.CATS, cat) { cat = it }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(sk, { sk = it }); Text("Slovenský zdroj") }
            if (msg.isNotEmpty()) Text(msg, fontSize = 13.sp, color = if (warn != null) Bad else Dim)
        }
    }, confirmButton = {
        Button(enabled = !busy && u.isNotBlank(), onClick = {
            warn?.let { return@Button save(it) }
            busy = true; msg = "Hledám RSS kanál…"
            scope.launch {
                try {
                    val f = withContext(Dispatchers.IO) { News.discover(u) }
                    val (r, why) = News.ratings.rate(Ratings.host(f.first))
                    if (r != null && r < 2) { warn = f; msg = "$why. Opravdu ho chcete přidat?" } else save(f)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { msg = Net.reason(e).replaceFirstChar { it.uppercase() } }
                busy = false
            }
        }) { Text(if (warn != null) "Přesto přidat" else "Najít a přidat") }
    }, dismissButton = { TextButton(onClick = close) { Text("Zrušit") } })
}

// ============================================================ Nastavení
@Composable
private fun Sect(t: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, Border, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
    Text(t, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.semantics { heading() }); content()
}

@Composable
private fun Toggle(t: String, k: String, d: Boolean) = Row(Modifier.fillMaxWidth().clickable { Store.put(k, !Store.get(k, d)) }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(t, Modifier.weight(1f).padding(end = 10.dp), fontSize = 14.sp); Switch(Store.get(k, d), null)
}

@Composable private fun Note(t: String) = Text(t, fontSize = 12.sp, lineHeight = 16.sp, color = Dim)

/** Povolení běhu na pozadí. Bez něj Android při šetření baterie widgety neobnovuje. */
@Composable
private fun Background(always: Boolean) {
    val c = LocalContext.current
    var free by remember { mutableStateOf(Work.free()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { free = Work.free(); Work.plan() }
    // povolení mohlo přijít i z okénka při startu nebo ze systémového nastavení
    LaunchedEffect(Unit) { while (!free) { kotlinx.coroutines.delay(1500); free = Work.free() } }
    if (Store.int("mob:bg", 0) < 0) return Text("Obnova na pozadí je v Nastavení vypnutá, widgety se samy neobnoví.", fontSize = 13.sp, color = Bad)
    if (free) { if (always) Text("Běh na pozadí není omezený.", fontSize = 13.sp, color = Ok); return }
    Text("Android může NewsForge při šetření baterie uspat a widgety pak zůstanou staré.", fontSize = 13.sp, color = Bad)
    OutlinedButton(onClick = {
        // některé telefony přímý dotaz nemají, pak otevřít seznam aplikací
        runCatching { ask.launch(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + c.packageName))) }.onFailure { runCatching { ask.launch(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }
    }) { Text("Povolit běh na pozadí") }
}

@Composable
fun SettingsScreen() = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    val c = LocalContext.current
    var city by remember { mutableStateOf(false) }
    var mute by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) { IconButton(onClick = { Nav.settings = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zpět") }; Text("Nastavení", fontWeight = FontWeight.Bold, fontSize = 20.sp) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CloudSection()
            Sect("Aktualizace") {
                Text("Zprávy ze zdrojů", fontSize = 13.sp, color = Dim)
                Chips(listOf("5" to "5 min", "10" to "10 min", "20" to "20 min", "30" to "30 min", "60" to "Hodina", "180" to "3 hodiny", "0" to "Jen ručně"), "${Store.int("opt:minutes", 20)}") { Store.put("opt:minutes", it.toInt()) }
                Text("Předpověď počasí", fontSize = 13.sp, color = Dim)
                Chips(listOf("30" to "30 min", "60" to "Hodina", "180" to "3 hodiny"), "${Store.int("opt:wmin", 60)}") { Store.put("opt:wmin", it.toInt()) }
                Text("Kurzy na kartě Finance", fontSize = 13.sp, color = Dim)
                Chips(listOf("1" to "Minuta", "5" to "5 min", "15" to "15 min", "60" to "Hodina"), "${Store.int("opt:fmin", 5)}") { Store.put("opt:fmin", it.toInt()) }
                Text("Na pozadí: widgety a oznámení", fontSize = 13.sp, color = Dim)
                Chips(listOf("0" to "Samo", "15" to "15 min", "30" to "30 min", "60" to "Hodina", "180" to "3 hodiny", "-1" to "Vypnuto"), "${Store.int("mob:bg", 0)}") { Store.put("mob:bg", it.toInt()) }
                Note("Na pozadí se obnovují zprávy, počasí, radar, kurzy i cloud, a s nimi widgety. Častěji než po 15 minutách to Android nepustí." + if (Work.last > 0) " Naposledy: ${Widgets.time(Work.last).replaceFirstChar { it.lowercase() }}." else "")
                Background(true)
                Toggle("Na pozadí jen přes Wi-Fi", "mob:wifi", false)
            }
            Sect("Vzhled") {
                Chips(listOf("system" to "Podle telefonu") + PALETTES.map { it.key to it.label }, Store.get("mob:theme", "dark")) { Store.put("mob:theme", it) }
                Toggle("Stahovat obrázky", "mob:images", true)
                Toggle("Články otevírat v rychlém okně prohlížeče", "mob:tabs", true)
            }
            Sect("Widgety") {
                Note("Klepnutím widget přidáte na plochu. Podklad, krytí a kategorii zpráv si vyberete hned po přidání, později dlouhým podržením widgetu. Všechny jde roztáhnout.")
                Draw.KINDS.groupBy { it.group }.forEach { (g, l) ->
                    Text(when (g) { "pocasi" -> "Počasí"; "radar" -> "Radar"; "sport" -> "Sport"; "finance" -> "Finance"; else -> "Zprávy" }, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(l, key = { it.id }) { k ->
                            Column(Modifier.width(if (k.w == 4) 214.dp else 110.dp).clickable(onClickLabel = "Přidat na plochu") {
                                val m = AppWidgetManager.getInstance(c)
                                if (!m.isRequestPinAppWidgetSupported || !m.requestPinAppWidget(ComponentName(c, CLASSES.getValue(k.id)), null, null)) Msg.show("Tahle plocha to neumí. Podržte prst na ploše a vyberte Widgety.")
                            }) {
                                Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) { Image(painterResource(NAHLED.getValue(k.id)), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                                Text(k.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp); Text(k.desc, fontSize = 11.sp, lineHeight = 14.sp, color = Dim)
                            }
                        }
                    }
                }
            }
            Sect("Zprávy") {
                Text("Jazyk zpráv", fontSize = 13.sp, color = Dim)
                Chips(listOf("all" to "Česky i slovensky", "cs" to "Jen česky", "sk" to "Jen slovensky"), Store.get("opt:lang", "all")) { Store.put("opt:lang", it) }
                Toggle("Spojovat stejné zprávy z různých zdrojů", "opt:group", true)
                Toggle("Upozornit na zprávu, o které píše hodně zdrojů najednou", "mob:notify", true)
            }
            Sect("Počasí") {
                Toggle("Ukazovat počasí na Domů", "opt:weather", true)
                Row(verticalAlignment = Alignment.CenterVertically) { Text((if (Where.follow) "Podle polohy: " else "") + (Sky.city?.name ?: "Místo není vybrané"), Modifier.weight(1f), fontSize = 14.sp); OutlinedButton(onClick = { city = true }) { Text("Změnit místo") } }
                Chips(Weather.SOURCES.map { it.first to it.second }, Sky.source) { Store.put("opt:wsrc", it) }
                Note("Když vybraný zdroj neodpovídá, použije se další.")
                Toggle("Upozornit na výstrahu ČHMÚ vysokého a extrémního stupně", "mob:warn", true)
                Toggle("Upozornit na mlhu v příštích 24 hodinách", "opt:fog", true)
                Toggle("Upozornit na ledovku a náledí", "opt:ice", true)
                Toggle("Upozornit na sněžení", "opt:snow", true)
            }
            Sect("Zprávy z okolí") {
                Row(verticalAlignment = Alignment.CenterVertically) { Text((if (Where.follow) "Podle polohy: " else "") + (Sky.city?.name ?: "Místo není vybrané"), Modifier.weight(1f), fontSize = 14.sp); OutlinedButton(onClick = { city = true }) { Text("Změnit místo") } }
                Text("Okruh", fontSize = 13.sp, color = Dim)
                Chips(listOf(10, 15, 25, 40, 60).map { "$it" to "$it km" }, "${Store.int("opt:near", 25)}") { Store.put("opt:near", it.toInt()) }
                Note("Ukazují se zprávy, které píší o obcích v okruhu, a zprávy krajských redakcí. Zdroje vašeho kraje se zapnou samy, vypnout je jde na kartě Zdroje. Poloha telefonu zůstává v telefonu, do cloudu se neposílá.")
            }
            Sect("Skrytá slova") {
                Note("Zprávy, které mají tato slova v titulku nebo úvodu, se neukážou, většinou ani v jiném pádu.")
                val go = { val t = mute.trim().replace(Regex("\\s+"), " "); if (t.isNotEmpty()) Store.put("mute:$t", true); mute = "" }
                Row(verticalAlignment = Alignment.CenterVertically) { SearchField(mute, "Třeba horoskop", { mute = it }, Modifier.weight(1f), go); IconButton(onClick = go) { Icon(Icons.Default.Add, "Skrýt slovo", tint = Accent) } }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) { Store.keys("mute").forEach { (t, _) -> InputChip(false, { Store.put("mute:$t", null) }, { Text(t) }, trailingIcon = { Icon(Icons.Default.Close, "Zrušit skrývání", Modifier.size(16.dp)) }) } }
            }
            Sect("O aplikaci") {
                Text("NewsForge ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.SemiBold)
                Note("Zprávy čte přímo z veřejných RSS kanálů jednotlivých webů, bez prostředníka, bez reklam a bez sledování. Celý článek se otevře na webu vydavatele, autorská práva patří vydavatelům. Program je pod licencí GPL-3.0.")
                OutlinedButton(onClick = { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/krovak1/newsforge"))) } }) { Text("Web projektu") }
            }
        }
    }
    if (city) CityDialog { city = false }
}

@Composable
private fun CloudSection() = Sect("Cloud") {
    Sync.rev
    val scope = rememberCoroutineScope()
    val now = Sync.target()
    Note("Připojte v telefonu i v počítači stejný cloud. Společné pak budou uložené a přečtené zprávy, sledovaná témata, výběr a hodnocení zdrojů, vzhled Domů i město pro počasí. Všechno je ve složce ${Clouds.DIR}.")
    Clouds.ALL.forEach { s ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.title, fontWeight = FontWeight.SemiBold)
                Text(if (Sync.login == s.id) "Dokončete přihlášení v prohlížeči…" else if (s.logged()) "Připojeno: " + s.user.ifEmpty { "účet" } else "Heslo NewsForge neuvidí.", fontSize = 12.sp, color = Dim)
            }
            if (Sync.login == s.id) OutlinedButton(onClick = { Sync.stopLogin() }) { Text("Zrušit") }
            else if (s.logged()) OutlinedButton(onClick = { Sync.signOut(s) }) { Text("Odpojit") }
            else Button(enabled = Sync.login == null, onClick = { Sync.signIn(s) { Msg.show(it) } }) { Text("Připojit") }
        }
    }
    val on = Clouds.ALL.filter { it.logged() }
    if (on.isNotEmpty()) {
        Text("Výchozí cloud", fontSize = 13.sp, color = Dim)
        Chips(on.map { it.id to it.title } + (Sync.OFF to "Nesynchronizovat"), now?.id ?: Sync.OFF) { Sync.choose(it) }
        val t = App.prefs.str("synced", "0").toLong()
        Text(if (Sync.error.isNotEmpty()) "Poslední problém: ${Sync.error}" else if (t > 0) "Naposledy sladěno: ${Widgets.time(t)}" else "Ještě nesladěno.", fontSize = 13.sp, color = if (Sync.error.isEmpty()) Dim else Bad)
        val dev = remember(Sync.rev) { Sync.devices() }
        dev.take(6).forEach { (n, mob, at) -> Text("$n · ${if (mob) "mobil" else "počítač"}" + if (at > 0) " · změna ${Widgets.time(at)}" else "", fontSize = 12.sp, color = Dim) }
        OutlinedButton(enabled = !Sync.running, onClick = { scope.launch { Msg.show(Sync.run().ifEmpty { "Sladěno s cloudem." }) } }) { Text(if (Sync.running) "Slaďuji…" else "Sladit teď") }
    }
}

// ============================================================ nastavení widgetu
class WidgetConfig : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val w = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, w))
        val cls = AppWidgetManager.getInstance(this).getAppWidgetInfo(w)?.provider?.className
        val kind = Draw.KINDS.firstOrNull { CLASSES.getValue(it.id).name == cls } ?: return finish()
        enableEdgeToEdge()
        setContent {
            ForgeTheme(Store.get("mob:theme", "dark")) {
                var bg by remember { mutableStateOf(WidgetPrefs.bg(w, kind)) }
                var op by remember { mutableFloatStateOf(WidgetPrefs.opacity(w).toFloat()) }
                var cat by remember { mutableStateOf(WidgetPrefs.cat(w, kind)) }
                var zoom by remember { mutableIntStateOf(WidgetPrefs.zoom(w, kind)) }
                var stop by remember { mutableStateOf(WidgetPrefs.paused(w)) }
                var busy by remember { mutableStateOf(false) }
                val dark = isDark(Store.get("mob:theme", "dark"))
                DisposableEffect(dark) { bars(dark); onDispose {} }
                var map by remember { mutableStateOf(WidgetPrefs.map(w)) }
                var city by remember { mutableStateOf(false) }
                var own by remember { mutableStateOf(WidgetPrefs.stocks(w)) }
                var pick by remember { mutableStateOf(false) }
                var order by remember { mutableStateOf(false) }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(kind.name, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        Preview(kind, bg, op.toInt(), cat, zoom, map, own ?: Market.watch)
                        val photo = kind.draw == "n_velka" || kind.draw == "n_mala"
                        if (!photo) {
                            Text("Podklad", fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) { (if (kind.id[0] == 'r') Draw.TONES else Draw.BGS.filter { kind.id[0] in "wm" || it.first != "obloha" }).forEach { (k, n) -> FilterChip(bg == k, { bg = k }, { Text(n) }) } }
                            Text("Krytí ${op.toInt()} %", fontWeight = FontWeight.SemiBold)
                            Slider(op, { op = it }, valueRange = 10f..100f)
                        }
                        if (kind.draw[0] in "nm") {
                            Text(if (kind.id[0] == 's') "Který sport" else "Které zprávy", fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) { (if (kind.id[0] == 's') listOf("sport" to "Všechen sport") + Core.SPORTS.map { "sport:" + it.first to it.second } else listOf("" to "Hlavní zprávy", "nove" to "Nejnovější", "near" to "Z okolí", "sledovane" to "Sledované") + Core.CATS + Core.SPORTS.filter { cat.startsWith("sport") }.map { "sport:" + it.first to it.second }).forEach { (k, n) -> FilterChip(cat == k, { cat = k }, { Text(n) }) } }
                        }
                        if (kind.id[0] == 'r') {
                            Text("Mapa", fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) { (listOf("" to "Jako v aplikaci") + Maps.KINDS).forEach { (k, n) -> FilterChip(map == k, { map = k }, { Text(n) }) } }
                            if (Maps.problem.isNotEmpty() && Maps.kind(map).let { it == "mapa" || it == "letecka" }) Text(Maps.problem, fontSize = 12.sp, color = Bad)
                            Text("Výška pohledu", fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) { Draw.ZOOMS.forEachIndexed { i, n -> FilterChip(zoom == i, { zoom = i }, { Text(n) }) } }
                            if (zoom == 0) Note("Celá střední Evropa. České radary vidí jen kousek za hranice, dál je mapa ztmavená a srážky tam nejsou vidět.")
                            Text("Srážky", fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) { FilterChip(!stop, { stop = false }, { Text("V pohybu") }); FilterChip(stop, { stop = true }, { Text("Jen aktuální snímek") }) }
                        }
                        if (kind.id[0] == 'f') {
                            Text("Co ukazovat", fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) { FilterChip(own == null, { own = null }, { Text("Sledované jako v aplikaci") }); FilterChip(own != null, { if (own == null) { own = Market.watch.take(6); order = true } }, { Text("Vlastní výběr") }) }
                            val l = own ?: Market.watch
                            Note(if (l.isEmpty()) "Zatím nic, přidejte si první kurz." else l.joinToString(", ") { it.name })
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton(onClick = { pick = true }) { Text("Přidat kurz") }; OutlinedButton(onClick = { order = true }) { Text("Pořadí a odebrání") } }
                            Note(if (kind.id == "f_mala") "Ukazuje se první kurz ze seznamu." else if (kind.id == "f_graf") "Mezi kurzy přepínají šipky přímo na widgetu." else "Kolik kurzů se ukáže, záleží na velikosti widgetu.")
                        }
                        if (kind.id[0] !in "nsf") Row(verticalAlignment = Alignment.CenterVertically) { Text((if (Where.follow) "Podle polohy: " else "") + (Sky.city?.name ?: "Místo není vybrané"), Modifier.weight(1f)); OutlinedButton(onClick = { city = true }) { Text("Změnit místo") } }
                        Background(false)
                        Button(enabled = !busy, onClick = {
                            busy = true
                            WidgetPrefs.set(w, bg, op.toInt(), cat, zoom, stop, map)
                            if (kind.id[0] == 'f') WidgetPrefs.setStocks(w, own)
                            // nejdřív překreslit a teprve pak zavřít: zavřenou aplikaci by systém mohl uspat dřív, než se nová mapa dostane na plochu
                            val job = App.scope.launch { Widgets.draw(listOf(w)); Widgets.first(kind.id); Widgets.draw(listOf(w)) }
                            lifecycleScope.launch {
                                withTimeoutOrNull(12_000) { job.join() }
                                setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, w))
                                finish()
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Ukládám…" else "Uložit") }
                        val o = remember { AppWidgetManager.getInstance(this@WidgetConfig).getAppWidgetOptions(w) }
                        Note("Plocha hlásí velikost " + Widgets.size(o, kind).let { "${it.first.toInt()} × ${it.second.toInt()}" } + " (${o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)} až ${o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)})")
                    }
                }
                if (city) CityDialog { city = false }
                val save = { l: List<Stock> -> if (own == null) Market.save(l) else own = l }
                if (pick) StockPicker(own ?: Market.watch, { x -> val l = own ?: Market.watch; save(if (l.any { it.sym == x.sym }) l.filter { it.sym != x.sym } else l + x); App.scope.launch { Market.update(listOf(x.sym)) } }) { pick = false }
                if (order) StockOrder(if (own == null) "Sledované" else "Kurzy ve widgetu", own ?: Market.watch, save, { order = false; pick = true }) { order = false }
            }
        }
        App.scope.launch { if (kind.id[0] == 'f') { Market.load(); Market.update(); return@launch }; News.load(); Sky.load(); if (kind.id[0] == 'r') Sky.radar(); if (Sky.now == null) Sky.update() }
    }
}

/** Živý náhled widgetu se skutečnými zprávami a počasím. */
@Composable
private fun Preview(kind: Kind, bg: String, op: Int, cat: String, zoom: Int, map: String, stocks: List<Stock>) {
    val h = when (kind.h) { 1 -> 70; 2 -> 180; 3 -> 210; else -> 290 }
    val sts = remember(News.stories, cat) { if (kind.draw[0] in "nm") News.pick(cat, 6) else emptyList() }
    val mk = Maps.kind(map)
    val at = Sky.city?.let { it.lat to it.lon }
    val base by produceState<Base?>(null, mk, at, zoom) { value = if (kind.id[0] == 'r') Maps.get(mk, at, zoom) else null }
    val pal = resolvePal(Store.get("mob:theme", "dark"))
    val l = Look(bg, op, pal.accent.toArgb(), pal.accent2.toArgb())
    val img by produceState<android.graphics.Bitmap?>(null, sts.firstOrNull()?.lead?.image) { value = sts.firstOrNull()?.let { Widgets.picture(it.lead.image, 700) } }
    val d = if (kind.id[0] == 'f') Widgets.market(stocks, 0, false) else Widgets.data(sts.mapIndexed { i, s -> Widgets.item(s, if (i == 0) img else null) }, cat, 0, false, base, Maps.style(mk))
    val fr = Sky.frames.lastOrNull { !it.future }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color(0xFF1B2A6B), Color(0xFF1E7F8C)))).padding(16.dp), contentAlignment = Alignment.Center) {
        Painted((if (kind.w == 2) Modifier.width(170.dp) else Modifier.fillMaxWidth()).height(h.dp)) { p ->
            if (kind.id[0] == 'r') { Draw.mapBase(p, l, d, zoom); fr?.let { Draw.mapFrame(p, it.img, d, zoom) }; Draw.mapTop(p, l, d, zoom); Draw.drawCredit(p, d.base?.kind, p.w) } else {
                Draw.paint(kind.draw, p, l, d)
            }
        }
    }
}
