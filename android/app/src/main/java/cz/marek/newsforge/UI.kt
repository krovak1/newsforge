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
import coil.compose.AsyncImage
import coil.request.ImageRequest

val VIEWS = listOf("big" to "Velké karty", "card" to "Karty", "row" to "Řádky", "line" to "Kompaktní")
fun viewIcon(k: String) = when (k) { "big" -> Icons.Default.CropLandscape; "row" -> Icons.AutoMirrored.Filled.ViewList; "line" -> Icons.Default.ViewHeadline; else -> Icons.Default.GridView }
fun catIcon(c: String): ImageVector = when (c) {
    "cesko", "slovensko" -> Icons.Default.Flag; "svet" -> Icons.Default.Public; "ekonomika" -> Icons.AutoMirrored.Filled.TrendingUp; "sport" -> Icons.Default.SportsSoccer; "tech" -> Icons.Default.Memory
    "veda" -> Icons.Default.Science; "kultura" -> Icons.Default.TheaterComedy; "zdravi" -> Icons.Default.FavoriteBorder; "auto" -> Icons.Default.DirectionsCar; "magazin" -> Icons.Default.Star
    "nazory" -> Icons.Default.Forum; "region" -> Icons.Default.Place; else -> Icons.Default.Newspaper
}
fun catBrush(c: String): Brush = Draw.tile(c).let { Brush.linearGradient(listOf(Color(it.first), Color(it.second))) }
@Composable fun wide() = LocalConfiguration.current.screenWidthDp >= 600
val PAGES = listOf("home", "news", "sport", "weather", "finance", "topics", "saved", "src", "search", "story")
/** Vzhled karty, která je právě vidět. */
fun view(page: String = Nav.page) = Core.viewOf(page) { Store.raw(it) as? String }

// ============================================================ okno
@Composable
fun Root() {
    val focus = LocalFocusManager.current
    LaunchedEffect(Nav.settings, Nav.stories.size, Nav.tab) { focus.clearFocus(true) }
    BackHandler(enabled = !Nav.atHome()) { Nav.back() }
    Surface(Modifier.fillMaxSize().background(bgBrush()), color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) {
        val crash = Nav.crash
        if (crash != null) { CrashScreen(crash); return@Surface }
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                MainPane()
            }
            Nav.stories.lastOrNull()?.let { s -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Box(Modifier.safeDrawingPadding()) { WhoWrites(s) } } }
            AnimatedVisibility(Nav.settings, enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) { SettingsScreen() }
            Msg.text?.let { m ->
                LaunchedEffect(m) { delay(2500L + 40 * m.length); if (Msg.text == m) Msg.text = null }
                Snackbar(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(14.dp)) { Text(m) }
            }
        }
    }
    Menu.story?.let { StoryMenu(it) }
}

@Composable
private fun MainPane() {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (Nav.search || Nav.query.isNotEmpty()) {
            val fr = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
            SearchField(Nav.query, "Hledat ve zprávách…", { Nav.query = it }, Modifier.weight(1f).focusRequester(fr))
            IconButton(onClick = { Nav.search = false; Nav.query = "" }) { Icon(Icons.Default.Close, "Zavřít hledání", tint = Dim) }
        } else {
            val w = LocalConfiguration.current.screenWidthDp
            val small = Modifier.size(if (w < 400) 42.dp else 46.dp)
            Image(painterResource(R.drawable.ic_fg), null, Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(accentBrush()).scale(1.35f))
            Text(if (w < 340) "" else "NewsForge", fontWeight = FontWeight.Bold, fontSize = if (w < 400) 16.sp else 19.sp, softWrap = false, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 10.dp))
            IconButton(onClick = { Nav.search = true }, small) { Icon(Icons.Default.Search, "Hledat", tint = Dim) }
            ViewButton(small)
            IconButton(onClick = { scope.launch { reload() } }, small, enabled = !News.busy) { Icon(Icons.Default.Refresh, "Načíst nové zprávy", tint = Dim) }
            IconButton(onClick = { Nav.settings = true }, small) { Icon(Icons.Default.Settings, "Nastavení", tint = Dim) }
        }
    }
    val at = Nav.TABS.indexOfFirst { it.first == Nav.tab }.coerceAtLeast(0)
    ScrollableTabRow(at, containerColor = Color.Transparent, edgePadding = 6.dp) {
        Nav.TABS.forEachIndexed { i, (k, n) ->
            Tab(at == i, { if (Nav.tab == k && k == "news") Nav.news() else if (Nav.tab == k && k == "sport") Nav.news("sport") else Nav.go(k) }, unselectedContentColor = Dim) {
                Text(n, maxLines = 1, softWrap = false, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp))
            }
        }
    }
    if (News.busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp)) else Spacer(Modifier.height(2.dp))
    Box(Modifier.fillMaxSize()) {
        if (Nav.query.isNotBlank()) SearchResults() else when (Nav.tab) {
            "news" -> Pull { NewsTab(false) }
            "sport" -> Pull { NewsTab(true) }
            "weather" -> WeatherTab()
            "finance" -> FinanceTab()
            "topics" -> Pull { TopicsTab() }
            "saved" -> SavedTab()
            "src" -> SourcesTab()
            else -> Pull { HomeTab() }
        }
    }
}

/** Vzhled karty: velké karty, karty, řádky, kompaktní. Každá karta má svůj, dá se použít i všude. */
@Composable
fun ViewButton(modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val page = Nav.page
    val cur = view(page)
    Box {
        IconButton(onClick = { open = true }, modifier) { Icon(viewIcon(cur), "Vzhled karty", tint = Dim) }
        DropdownMenu(open, { open = false }) {
            VIEWS.forEach { (k, n) ->
                DropdownMenuItem({ Text(n, fontWeight = if (cur == k) FontWeight.Bold else FontWeight.Normal) }, { Store.put("opt:view.$page", k); open = false },
                    leadingIcon = { Icon(viewIcon(k), null, tint = if (cur == k) Accent else Dim) }, trailingIcon = { if (cur == k) Icon(Icons.Default.Check, "vybráno", tint = Accent) })
            }
            HorizontalDivider()
            DropdownMenuItem({ Text("Použít na všech kartách") }, { PAGES.forEach { Store.put("opt:view.$it", cur) }; Store.put("opt:view", cur); open = false; Msg.show("Všechny karty mají stejný vzhled.") })
        }
    }
}

suspend fun reload() {
    App.scope.launch { Sky.locate(true); Sky.update(true) }
    App.scope.launch { Market.update(force = true) }
    val n = News.refresh()
    Msg.show(if (n < 0) "Zprávy se nepodařilo načíst, zkontrolujte připojení." else if (n == 0) "Nic nového." else Core.plural(n, "nová zpráva", "nové zprávy", "nových zpráv"))
}

@Composable
private fun Pull(content: @Composable () -> Unit) {
    var on by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    PullToRefreshBox(on, { on = true; scope.launch { reload(); on = false } }, Modifier.fillMaxSize()) { content() }
}

@Composable
fun SearchField(value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier, go: (() -> Unit)? = null) {
    BasicTextField(value, onChange, modifier.height(42.dp), singleLine = true, cursorBrush = SolidColor(Accent), textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
        keyboardOptions = KeyboardOptions(imeAction = if (go != null) ImeAction.Done else ImeAction.Search), keyboardActions = KeyboardActions(onDone = { go?.invoke() })) { inner ->
        Row(Modifier.fillMaxSize().clip(RoundedCornerShape(21.dp)).background(Surface2).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, null, tint = Dim, modifier = Modifier.size(18.dp))
            Box(Modifier.padding(start = 8.dp)) { if (value.isEmpty()) Text(hint, color = Dim, fontSize = 15.sp, maxLines = 1); inner() }
        }
    }
}

@Composable
fun Center(text: String, action: String = "", onClick: () -> Unit = {}) = Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(text, color = Dim, textAlign = TextAlign.Center)
    if (action.isNotEmpty()) Button(onClick = onClick, Modifier.padding(top = 14.dp)) { Text(action) }
}

// ============================================================ karty zpráv
object Menu { var story by mutableStateOf<Story?>(null) }

@Composable
fun Photo(a: Article, modifier: Modifier, corner: Dp) {
    val on = Store.get("mob:images", true) && a.image.isNotEmpty()
    Box(modifier.clip(RoundedCornerShape(corner)).background(catBrush(a.cat)), contentAlignment = Alignment.Center) {
        Icon(catIcon(a.cat), null, Modifier.fillMaxSize(.36f), tint = Color.White.copy(.5f))
        if (on) AsyncImage(ImageRequest.Builder(LocalContext.current).data(a.image).crossfade(150).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -.4f))
    }
}

@Composable
fun Badge(name: String, size: Dp) {
    val h = ((name.hashCode() % 360) + 360) % 360f
    val ini = name.removeSuffix(".cz").removeSuffix(".sk").split(' ', '.', '-').filter { it.firstOrNull()?.isLetterOrDigit() == true }.let { w -> if (w.size == 1) w[0].take(if (w[0].take(2).all { it.isUpperCase() || it.isDigit() }) 2 else 1) else w.take(2).joinToString("") { it.take(1) } }.uppercase()
    Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(Color.hsv(h, .6f, .74f), Color.hsv((h + 30) % 360, .75f, .47f)))), contentAlignment = Alignment.Center) {
        Text(ini, color = Color.White, fontSize = (size.value * .42f).sp, fontWeight = FontWeight.Bold, lineHeight = (size.value * .5f).sp)
    }
}

/** Zdroj, hvězdičky a čas. */
@Composable
fun SourceLine(s: Story, color: Color, badge: Boolean = true, time: Boolean = false) {
    val a = s.lead
    val name = News.name(a.src)
    val st = News.starText(a.src)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (badge) { Badge(name, 18.dp); Spacer(Modifier.width(6.dp)) }
        Text(name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
        if (st.isNotEmpty()) { Icon(Icons.Default.Star, "hvězdičky", Modifier.padding(start = 5.dp).size(12.dp), tint = if (st == "1") Bad else Color(0xFFF5B301)); Text(st, fontSize = 11.sp, color = color) }
        if (time) Text("  ·  " + Core.ago(a.ts, System.currentTimeMillis()), fontSize = 12.sp, color = color, maxLines = 1)
    }
}

@Composable
private fun Foot(s: Story, color: Color, light: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(Core.ago(s.lead.ts, System.currentTimeMillis()), fontSize = 12.sp, color = color, maxLines = 1)
        val n = s.sources.size - 1
        if (n > 0) Text("+ " + Core.plural(n, "zdroj", "zdroje", "zdrojů"), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (light) Color.White else Accent, maxLines = 1,
            modifier = Modifier.padding(start = 9.dp).clip(RoundedCornerShape(10.dp)).background(if (light) Color.White.copy(.24f) else Accent.copy(.16f)).clickable { Nav.stories.add(s) }.padding(horizontal = 9.dp, vertical = 3.dp))
        Spacer(Modifier.weight(1f))
        if (News.isSaved(s.lead)) Icon(Icons.Default.Bookmark, "Uložené", Modifier.size(16.dp), tint = Color(0xFF38BDF8))
    }
}

@Composable
private fun Modifier.story(s: Story): Modifier {
    val c = LocalContext.current
    return combinedClickable(onLongClickLabel = "Nabídka", onLongClick = { Menu.story = s }, onClickLabel = "Otevřít článek") { OpenActivity.article(c, s.lead) }
}

@Composable private fun titleColor(a: Article) = if (News.isRead(a)) Dim else MaterialTheme.colorScheme.onSurface

/** Karta zprávy: hero (titulek přes fotku), big, card, row, line. */
@Composable
fun StoryCard(s: Story, mode: String, modifier: Modifier) {
    val a = s.lead
    when (mode) {
        "hero" -> Box(modifier.height(if (wide()) 340.dp else 270.dp).clip(RoundedCornerShape(18.dp)).story(s)) {
            Photo(a, Modifier.fillMaxSize(), 0.dp)
            Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(.08f), .35f to Color.Black.copy(.25f), 1f to Color.Black.copy(.92f))).padding(16.dp), verticalArrangement = Arrangement.Bottom) {
                SourceLine(s, Color.White.copy(.92f))
                Text(a.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 25.sp, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
                Foot(s, Color.White.copy(.82f), true)
            }
        }
        "row" -> Row(modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, Border, RoundedCornerShape(14.dp)).story(s).height(108.dp).padding(9.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 4.dp, end = 10.dp)) {
                SourceLine(s, Dim)
                Text(a.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = titleColor(a), modifier = Modifier.padding(top = 4.dp).weight(1f))
                Foot(s, Dim)
            }
            Photo(a, Modifier.width(104.dp).fillMaxHeight(), 9.dp)
        }
        "line" -> Column(modifier.story(s).padding(horizontal = 4.dp, vertical = 7.dp)) {
            Text(a.title, fontWeight = if (News.isRead(a)) FontWeight.Normal else FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = titleColor(a))
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                SourceLine(s, Dim, false, true)
                if (s.sources.size > 1) Text("  +${s.sources.size - 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent, modifier = Modifier.clickable { Nav.stories.add(s) })
            }
        }
        else -> Column(modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, Border, RoundedCornerShape(14.dp)).story(s).height(if (mode == "big") 330.dp else 262.dp).padding(7.dp)) {
            Photo(a, Modifier.fillMaxWidth().height(if (mode == "big") 172.dp else 124.dp), 9.dp)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp).padding(top = 9.dp, bottom = 3.dp)) {
                SourceLine(s, Dim)
                Text(a.title, fontWeight = FontWeight.Bold, fontSize = if (mode == "big") 16.sp else 14.sp, lineHeight = if (mode == "big") 21.sp else 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = titleColor(a), modifier = Modifier.padding(top = 5.dp))
                if (mode == "big" && a.desc.isNotEmpty()) Text(a.desc, fontSize = 12.sp, lineHeight = 16.sp, color = Dim, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                Spacer(Modifier.weight(1f))
                Foot(s, Dim)
            }
        }
    }
}

@Composable
private fun StoryMenu(s: Story) {
    val a = s.lead
    val c = LocalContext.current
    val src = News.sources().firstOrNull { it.id == a.src }
    var rate by remember { mutableStateOf(false) }
    val close = { Menu.story = null }
    ModalBottomSheet(onDismissRequest = close, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 18.dp)) {
            Text(a.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 20.dp))
            if (a.desc.isNotEmpty()) Text(a.desc, fontSize = 13.sp, color = Dim, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            @Composable fun Item(ic: ImageVector, t: String, fn: () -> Unit) = Row(Modifier.fillMaxWidth().clickable { fn() }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(ic, null, tint = Accent); Text(t, Modifier.padding(start = 16.dp), fontSize = 15.sp)
            }
            if (s.sources.size > 1) Item(Icons.AutoMirrored.Filled.List, "Kdo o tom píše (" + Core.plural(s.sources.size, "zdroj", "zdroje", "zdrojů") + ")") { close(); Nav.stories.add(s) }
            Item(if (News.isSaved(a)) Icons.Default.BookmarkRemove else Icons.Default.BookmarkAdd, if (News.isSaved(a)) "Odebrat z uložených" else "Uložit na později") { News.toggleSave(a); close() }
            Item(Icons.Default.Share, "Sdílet") {
                close()
                runCatching { c.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, a.title + "\n" + a.link), "Sdílet zprávu")) }
            }
            if (!News.isRead(a)) Item(Icons.Default.Done, "Označit jako přečtené") { News.markRead(a); close() }
            if (src != null) {
                Item(Icons.Default.Newspaper, "Jen zprávy z ${src.name}") { close(); Nav.news("", true, src.id) }
                Item(Icons.Default.Star, "Ohodnotit zdroj") { rate = true }
                Item(Icons.Default.VisibilityOff, "Vypnout zdroj ${src.name}") { Store.put("src:" + src.id, false); Msg.show("${src.name} se už nebude ukazovat. Zapnete ho zpátky ve Zdrojích."); close() }
            }
        }
    }
    if (rate && src != null) RateDialog(src) { rate = false; close() }
}

// ============================================================ Domů
@Composable
private fun Head(title: String, ic: ImageVector, cat: String, more: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().then(if (more != null) Modifier.clickable { more() } else Modifier).padding(horizontal = 14.dp).padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(catBrush(cat)), contentAlignment = Alignment.Center) { Icon(ic, null, Modifier.size(15.dp), tint = Color.White) }
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp).weight(1f).semantics { heading() })
        if (more != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Zobrazit víc", tint = Dim)
    }
}

@Composable
private fun Shelf(l: List<Story>) {
    val v = view("home")
    if (v == "row" || v == "line") Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(if (v == "row") 9.dp else 0.dp)) { l.take(if (v == "row") 4 else 6).forEach { StoryCard(it, v, Modifier.fillMaxWidth()) } }
    else LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) { items(l.take(12), key = { it.lead.id }) { StoryCard(it, v, Modifier.width(if (v == "big") 296.dp else 222.dp)) } }
}

@Composable
private fun HomeTab() {
    var place by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    val sts = News.stories
    val lay = Core.layout(Store.raw("opt:home"))
    val scope = rememberCoroutineScope()
    val now = System.currentTimeMillis()
    val topics = Store.keys("topic").map { it.first }
    // co se už ukázalo nahoře, se v řadách pod tím neopakuje
    val around = News.near
    val shelves = remember(sts, around, lay, topics) {
        val used = HashSet<String>()
        fun take(l: List<Story>) = l.filter { it.lead.id !in used }.take(12).also { x -> used += x.take(6).map { it.lead.id } }
        lay.filter { it.second && it.first != "today" }.flatMap { (k, _) ->
            when {
                k == "top" -> listOf(Triple(k, "", Core.top(sts, 7).also { x -> used += x.map { it.lead.id } }))
                k == "market" -> listOf(Triple(k, "Burza", emptyList<Story>()))
                k == "near" -> listOf(Triple(k, "Z okolí", take(around.map { it.first })))
                k == "foryou" -> listOf(Triple(k, "Pro vás", take(Core.forYou(sts.filter { !News.isRead(it.lead) && it.lead.id !in used }, News.history(), now, 12))))
                k == "latest" -> listOf(Triple(k, "Nejnovější", take(sts.sortedByDescending { it.lead.ts })))
                k == "topics" -> topics.map { t -> val m = Core.matcher(t); Triple("topic:$t", t.replaceFirstChar { it.uppercase() }, sts.filter { s -> s.items.any(m) }.sortedByDescending { it.lead.ts }.take(12)) }
                k.startsWith("cat:") -> k.drop(4).let { c -> val l = sts.filter { it.lead.cat == c }; listOf(Triple(k, Core.CAT_NAME.getValue(c), take(l).ifEmpty { l.take(12) })) }
                else -> emptyList()
            }
        }.filter { it.third.isNotEmpty() || it.first == "market" || (it.first == "cat:region" || it.first == "near" && Sky.city == null) && sts.isNotEmpty() }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp)) {
        if (lay.any { it.first == "today" && it.second }) item(key = "today") { TodayStrip() }
        if (sts.isEmpty()) item(key = "prazdno") {
            if (News.busy || !News.ready) Center("Načítám zprávy ze všech zdrojů…") else Center("Tady se objeví přehled zpráv. Když nic nepřijde, zkontrolujte připojení k internetu.", "Načíst zprávy") { scope.launch { reload() } }
        }
        shelves.forEach { (k, title, l) ->
            item(key = k) {
                Column {
                    when {
                        k == "top" -> TopNews(l)
                        k == "market" -> { Head(title, Icons.AutoMirrored.Filled.TrendingUp, "ekonomika") { Nav.go("finance") }; MarketStrip() }
                        k.startsWith("cat:") -> { val c = k.drop(4); Head(title, catIcon(c), c) { Nav.news(c) }; if (l.isEmpty()) Center("Zprávy z vašeho kraje: zapněte si některý z místních zdrojů.", "Vybrat region") { Nav.go("src"); Nav.group = "regiony" } }
                        k.startsWith("topic:") -> Head(title, Icons.Default.Star, "magazin") { Nav.go("topics"); Nav.topic = k.drop(6) }
                        k == "near" -> { Head(title, Icons.Default.Place, "region") { Nav.news("near") }; if (l.isEmpty()) Center("Vyberte své místo nebo povolte polohu a uvidíte tu zprávy z okolí.", "Vybrat místo") { place = true } }
                        k == "latest" -> Head(title, Icons.Default.Bolt, "nazory") { Nav.news("", true) }
                        else -> Head(title, Icons.Default.Person, "kultura", null)
                    }
                    if (k != "top" && l.isNotEmpty()) Shelf(l)
                }
            }
        }
        item(key = "upravit") { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { OutlinedButton(onClick = { edit = true }) { Text("Upravit Domů") } } }
    }
    if (place) CityDialog { place = false }
    if (edit) LayoutEdit("Upravit Domů", "opt:home", Core.SECTIONS) { edit = false }
}

@Composable
private fun TopNews(l: List<Story>) {
    if (l.isEmpty()) return
    val v = view("home")
    if (v == "row" || v == "line") Column(Modifier.padding(horizontal = 14.dp).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(if (v == "row") 9.dp else 0.dp)) { l.forEach { StoryCard(it, v, Modifier.fillMaxWidth()) } }
    else if (wide()) Row(Modifier.padding(horizontal = 14.dp).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        StoryCard(l[0], "hero", Modifier.weight(1.2f))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) { l.drop(1).take(3).forEach { StoryCard(it, "row", Modifier.fillMaxWidth()) } }
    } else Column(Modifier.padding(horizontal = 14.dp).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        StoryCard(l[0], "hero", Modifier.fillMaxWidth())
        l.drop(1).take(if (v == "big") 3 else 4).forEach { StoryCard(it, if (v == "big") "big" else "row", Modifier.fillMaxWidth()) }
    }
}

/** Horní deska na Domů: datum a svátek, krátce počasí a kurzy. Klepnutí na počasí otevře kartu Počasí. */
@Composable
private fun TodayStrip() {
    val d = LocalDate.now()
    val cs = News.nameday(d); val sk = News.nameday(d, "sk")
    var city by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.surface, Surface2))).border(1.dp, Border, RoundedCornerShape(18.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(DAYS[d.dayOfWeek.value - 1] + " ${d.dayOfMonth}. ${MONTHS[d.monthValue - 1]}", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("Svátek má $cs" + if (sk.isNotEmpty() && sk != cs) ", na Slovensku $sk" else "", fontSize = 13.sp, color = Dim)
            }
            if (News.rates.isNotEmpty()) Column(horizontalAlignment = Alignment.End) {
                listOf("EUR", "USD").forEach { k -> News.rates[k]?.let { Text("$k  " + "%.2f Kč".format(java.util.Locale("cs"), it), fontSize = 12.sp, color = Dim) } }
            }
        }
        if (Store.get("opt:weather", true)) {
            val w = Sky.now
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = Border)
            if (Sky.city == null) OutlinedButton(onClick = { city = true }) { Icon(Icons.Default.Place, null, Modifier.size(18.dp)); Text("Vybrat město pro počasí", Modifier.padding(start = 6.dp)) }
            else if (w == null) Text(Sky.error.ifEmpty { "Načítám počasí…" }.let { if (Sky.error.isEmpty()) it else "Počasí: $it" }, color = Dim, fontSize = 13.sp)
            else Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Otevřít počasí") { Nav.go("weather") }, verticalAlignment = Alignment.CenterVertically) {
                WeatherIcon(w.icon, 46.dp)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text("${w.t} °C", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    val al = Sky.alerts
                    if (al.isNotEmpty()) Text("⚠ " + if (al.size == 1) al[0].event else Core.plural(al.size, "výstraha", "výstrahy", "výstrah"), color = levelColor(al[0].level), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else Text(listOf(w.text, Sky.city?.name.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 13.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                w.days.drop(1).take(3).forEach { q ->
                    Column(Modifier.padding(start = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(Draw.dayShort(q.d), fontSize = 11.sp, color = Dim); WeatherIcon(q.icon, 26.dp); Text("${q.hi}° ${q.lo}°", fontSize = 11.sp, color = Dim)
                    }
                }
            }
        }
    }
    if (city) CityDialog { city = false }
}

val DAYS = listOf("Pondělí", "Úterý", "Středa", "Čtvrtek", "Pátek", "Sobota", "Neděle")
val MONTHS = listOf("ledna", "února", "března", "dubna", "května", "června", "července", "srpna", "září", "října", "listopadu", "prosince")

@Composable
fun LayoutEdit(title: String, key: String, sections: List<Triple<String, String, Boolean>>, close: () -> Unit) {
    val names = sections.associate { it.first to it.second }
    var lay by remember { mutableStateOf(Core.layout(Store.raw(key), sections)) }
    fun move(i: Int, d: Int) { val j = i + d; if (j in lay.indices) lay = lay.toMutableList().also { val x = it[i]; it[i] = it[j]; it[j] = x } }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        LazyColumn(Modifier.heightIn(max = 460.dp)) {
            itemsIndexed(lay, key = { _, s -> s.first }) { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(s.second, { c -> lay = lay.map { if (it.first == s.first) it.first to c else it } })
                    Text(names.getValue(s.first), Modifier.weight(1f), fontSize = 14.sp, maxLines = 2)
                    IconButton(onClick = { move(i, -1) }, Modifier.size(36.dp), enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, "Nahoru") }
                    IconButton(onClick = { move(i, 1) }, Modifier.size(36.dp), enabled = i < lay.size - 1) { Icon(Icons.Default.KeyboardArrowDown, "Dolů") }
                }
            }
            item { TextButton(onClick = { lay = Core.layout(null, sections) }) { Text("Výchozí") } }
        }
    }, confirmButton = { Button(onClick = { Store.put(key, lay.map { listOf(it.first, it.second) }); close() }) { Text("Uložit") } }, dismissButton = { TextButton(onClick = close) { Text("Zrušit") } })
}

// ============================================================ seznamy
@Composable
fun StoryList(l: List<Story>, empty: String, page: String, header: (@Composable () -> Unit)? = null, first: Story? = null) {
    val v = view(page)
    LazyVerticalGrid(GridCells.Adaptive(when (v) { "big" -> 280.dp; "card" -> 164.dp; else -> 330.dp }), Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp, 10.dp, 14.dp, 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(if (v == "line") 2.dp else 10.dp)) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
        if (first != null) item(span = { GridItemSpan(maxLineSpan) }) { StoryCard(first, if (v == "line") "line" else "hero", Modifier.fillMaxWidth()) }
        gridItems(l, key = { it.lead.id }) { StoryCard(it, v, Modifier.fillMaxWidth()) }
        if (l.isEmpty() && first == null) item(span = { GridItemSpan(maxLineSpan) }) { Center(empty) }
    }
}

@Composable
fun Chips(l: List<Pair<String, String>>, cur: String, pick: (String) -> Unit) = LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
    items(l, key = { it.first }) { (k, n) -> FilterChip(cur == k, { pick(k) }, { Text(n, maxLines = 1) }) }
}

@Composable
private fun NewsTab(sport: Boolean) {
    val sts = News.stories
    val src = Nav.src; val cat = if (sport) Nav.sport else Nav.cat; val new = Nav.newest
    var unread by remember { mutableStateOf(false) }
    var place by remember { mutableStateOf(false) }
    val around = News.near
    val l = remember(sts, around, src, cat, new, unread, if (unread) Store.rev else 0) {
        (if (src.isEmpty() && cat == "near") around.map { it.first } else if (src.isEmpty()) sts else News.arts.filter { it.src == src }.map { Story(listOf(it)) }).filter { (cat.isEmpty() || cat == "near" || Core.inCat(it.lead, cat)) && (!unread || !News.isRead(it.lead)) }
            .let { x -> if (new || src.isNotEmpty()) x.sortedByDescending { it.lead.ts } else x }
    }
    StoryList(l, if (News.busy) "Načítám zprávy…" else if (cat == "near") (if (Sky.city == null) "Vyberte své místo nebo povolte polohu." else "Z okolí teď nic není. Okruh zvětšíte v Nastavení.") else if (cat == "region") "Místní zdroje jsou zatím vypnuté. Zapnete je na kartě Zdroje." else "Nic tu není. Zkuste jinou kategorii nebo zapněte víc zdrojů.", if (sport) "sport" else "news", {
        Column {
            if (sport) {
                // odvětví, o kterém teď nikdo nepíše, jen zabírá místo
                val have = remember(sts) { sts.filter { it.lead.cat == "sport" }.map { Core.sportOf(it.lead) }.toSet() }
                Chips(listOf("sport" to "Všechen sport") + Core.SPORTS.filter { it.first in have || "sport:" + it.first == cat }.map { "sport:" + it.first to it.second }, cat) { Nav.sport = it }
            } else Chips(listOf("" to "Všechno", "near" to "Okolí") + Core.CATS, cat) { Nav.cat = it }
            if (cat == "near") TextButton(onClick = { place = true }) { Icon(if (Where.follow) Icons.Default.MyLocation else Icons.Default.Place, null, Modifier.size(18.dp)); Text((Sky.city?.name ?: "Vybrat místo") + " a okolí ${Store.int("opt:near", 25)} km", Modifier.padding(start = 6.dp)) }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(!new, { Nav.newest = false }, { Text("Důležité") }); FilterChip(new, { Nav.newest = true }, { Text("Nejnovější") }); FilterChip(unread, { unread = !unread }, { Text("Nepřečtené", maxLines = 1, softWrap = false) })
            }
            if (src.isNotEmpty()) InputChip(true, { Nav.src = "" }, { Text("Jen " + News.name(src)) }, trailingIcon = { Icon(Icons.Default.Close, "Zrušit filtr", Modifier.size(16.dp)) })
        }
    })
    if (place) CityDialog { place = false }
}

@Composable
private fun SearchResults() {
    val q = Nav.query
    var l by remember { mutableStateOf<List<Story>?>(null) }
    LaunchedEffect(q, News.arts) { delay(200); l = withContext(Dispatchers.Default) { Core.search(q, News.visible()).take(200).map { Story(listOf(it)) } } }
    StoryList(l.orEmpty(), if (l == null) "Hledám…" else "Nic jsem nenašel. Hledá se v titulcích a úvodech zpráv ze zapnutých zdrojů.", "search", {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Core.plural(l?.size ?: 0, "zpráva", "zprávy", "zpráv") + " za poslední tři dny", color = Dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (q.trim().length > 1 && !Store.has("topic:" + q.trim())) TextButton(onClick = { follow(q) }) { Text("Sledovat téma") }
        }
    })
}

fun follow(t: String) { val x = t.trim().replace(Regex("\\s+"), " "); if (x.isNotEmpty()) { Store.put("topic:$x", true); Msg.show("Sledujete téma $x."); Widgets.changed("n") } }

@Composable
private fun TopicsTab() {
    val ts = Store.keys("topic").map { it.first }
    var add by remember { mutableStateOf("") }
    val cur = Nav.topic.takeIf { it in ts } ?: ts.firstOrNull().orEmpty()
    val l = remember(News.arts, cur, Store.rev) { if (cur.isEmpty()) emptyList() else Core.matcher(cur).let { m -> News.visible().filter(m).map { Story(listOf(it)) } } }
    StoryList(l, if (ts.isEmpty()) "Napište nahoře téma a uvidíte všechno, co o něm kdo napsal. Různé pády téhož slova většinou pozná. Témata jsou společná s počítačem a mají i svou řadu na Domů."
        else "O tématu $cur zatím nikdo nepsal. Jakmile se něco objeví, bude to tady.", "topics", {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val go = { if (add.isNotBlank()) { follow(add); Nav.topic = add.trim().replace(Regex("\\s+"), " "); add = "" } }
            Row(verticalAlignment = Alignment.CenterVertically) { SearchField(add, "Přidat téma, třeba Kometa Brno", { add = it }, Modifier.weight(1f), go); IconButton(onClick = go) { Icon(Icons.Default.Add, "Sledovat", tint = Accent) } }
            if (ts.isNotEmpty()) { Chips(ts.map { it to it }, cur) { Nav.topic = it }; TextButton(onClick = { Store.put("topic:$cur", null) }) { Text("Přestat sledovat $cur") } }
        }
    })
}

@Composable
private fun SavedTab() = StoryList(Store.keys("save").mapNotNull { Article.of(it.second) }.map { Story(listOf(it)) }, "Zprávu si na později uložíte dlouhým podržením. Nezmizí, ani když ji web vyřadí z přehledu, a je společná s počítačem.", "saved")

@Composable
private fun WhoWrites(s: Story) = StoryList(s.items.drop(1).sortedByDescending { it.ts }.map { Story(listOf(it)) }, "", "story", {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zpět") }
        Column(Modifier.weight(1f)) { Text("Kdo o tom píše", fontWeight = FontWeight.Bold, fontSize = 20.sp); Text(Core.plural(s.sources.size, "zdroj", "zdroje", "zdrojů") + ", " + Core.plural(s.items.size, "článek", "články", "článků"), color = Dim, fontSize = 13.sp) }
        ViewButton()
    }
}, Story(listOf(s.lead)))

@Composable
private fun CrashScreen(text: String) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        Text("NewsForge minule spadl", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Pošlete prosím text chyby autorovi.", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Surface2).padding(10.dp).verticalScroll(rememberScrollState())) { Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { runCatching { ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), "Sdílet chybu")) } }) { Text("Sdílet") }
            Button(onClick = { App.crashFile().delete(); Nav.crash = null }) { Text("Pokračovat") }
        }
    }
}
