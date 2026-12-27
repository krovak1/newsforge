package cz.marek.newsforge

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Zpráva z kanálu. ts = čas vydání v ms. */
data class Article(val id: String, val title: String, val link: String, val desc: String, val image: String, val ts: Long, val src: String, val cat: String, val lang: String = "cs") {
    fun map(): Map<String, Any?> = linkedMapOf("i" to id, "t" to title, "l" to link, "d" to desc, "m" to image, "c" to ts, "s" to src, "k" to cat, "g" to lang)

    companion object {
        fun of(o: Any?): Article? {
            val m = o as? Map<*, *> ?: return null
            fun s(k: String) = m[k] as? String
            return Article(s("i") ?: return null, s("t") ?: return null, s("l") ?: return null, s("d").orEmpty(), s("m").orEmpty(), (m["c"] as? Number)?.toLong() ?: return null,
                s("s") ?: return null, s("k") ?: return null, s("g") ?: "cs")
        }
    }
}

/** Jedna událost a všechny zprávy o ní; první je ta, která se ukazuje. */
class Story(val items: List<Article>, val score: Double = 0.0) {
    val lead get() = items[0]
    val sources by lazy { items.map { it.src }.distinct() }
}

class Feed(val url: String, val cat: String = "")

class Source(val id: String, val name: String, val lang: String, val site: String = "", val group: String = "zpravy", val on: Boolean = true, val feeds: List<Feed> = emptyList(),
             val map: Map<String, String> = emptyMap(), val url: String = "", val rated: Boolean = true, val kraj: String = "") {
    companion object {
        fun of(m: Map<*, *>) = Source(m["id"] as String, m["name"] as? String ?: "", m["lang"] as? String ?: "cs", m["site"] as? String ?: "", m["group"] as? String ?: "zpravy", m["on"] as? Boolean ?: true,
            (m["feeds"] as? List<*>).orEmpty().map { it as Map<*, *> }.map { Feed(it["url"] as String, it["cat"] as? String ?: "") },
            (m["map"] as? Map<*, *>).orEmpty().entries.associate { "${it.key}" to "${it.value}" }, rated = m["rated"] as? Boolean ?: true, kraj = m["kraj"] as? String ?: "")
    }
}

/**
 * Jádro bez Androidu a bez sítě: čtení RSS/Atom, třídění do kategorií, spojování stejných zpráv a výběr pro kartu Domů.
 * Dvojče core.py z NewsForge pro počítač; obě verze hlídá stejný soubor priklady.json (CoreTest). Změna tady patří i tam.
 */
object Core {
    const val HOUR = 3_600_000L
    const val KEEP = 3 * 24 * HOUR
    const val MAX = 3000

    val CATS = listOf("cesko" to "Česko", "slovensko" to "Slovensko", "svet" to "Svět", "ekonomika" to "Ekonomika", "sport" to "Sport", "tech" to "Technika", "veda" to "Věda",
        "kultura" to "Kultura", "zdravi" to "Zdraví", "auto" to "Auto", "magazin" to "Magazín", "nazory" to "Názory", "region" to "Regiony")
    val CAT_NAME = CATS.toMap()
    val GROUPS = listOf("zpravy" to "Zpravodajství", "magaziny" to "Magazíny a reportáže", "ekonomika" to "Ekonomika", "finance" to "Finance a burza", "sport" to "Sport", "technika" to "Technika a věda",
        "auto" to "Auto", "regiony" to "Regiony", "vlastni" to "Vlastní zdroje")

    // ------------------------------------------------------------ text
    private val MARKS = Regex("\\p{M}+")
    private val WORD = Regex("[a-z0-9]+")

    fun fold(s: String): String = MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

    private val TAGS = Regex("<(script|style)\\b.*?</\\1\\s*>|<!--.*?-->|<[^<>]*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val SPACE = Regex("[\\s\\u00a0\\u0085\\u001c-\\u001f\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000]+")
    private val BEFORE = Regex("\\s+([,.;:!?])")
    private val ENT = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[A-Za-z][A-Za-z0-9]{1,30});?")
    private val NAMED: Map<String, String> = HashMap<String, String>().apply {
        ("amp & lt < gt > quot \" apos ' ndash – mdash — hellip … bdquo „ ldquo “ rdquo ” lsquo ‘ rsquo ’ sbquo ‚ laquo « raquo » lsaquo ‹ rsaquo › euro € pound £ deg ° copy © reg ® trade ™ times × " +
            "middot · bull • sect § para ¶ plusmn ± frac12 ½ frac14 ¼ frac34 ¾ sup2 ² sup3 ³ micro µ permil ‰ prime ′ minus − rarr → larr ← dagger † szlig ß oelig œ aelig æ oslash ø eth ð thorn þ " +
            "aacute á eacute é iacute í oacute ó uacute ú yacute ý agrave à egrave è igrave ì ograve ò ugrave ù acirc â ecirc ê icirc î ocirc ô ucirc û auml ä euml ë iuml ï ouml ö uuml ü " +
            "atilde ã ntilde ñ otilde õ aring å ccedil ç scaron š zcaron ž ccaron č rcaron ř ecaron ě dcaron ď tcaron ť ncaron ň uring ů lcaron ľ lacute ĺ racute ŕ cacute ć nacute ń sacute ś zacute ź")
            .split(' ').chunked(2).forEach { (k, v) ->
                put(k, v)
                if (v.length == 1 && v[0].isLetter() && k !in setOf("micro", "szlig")) put(k.replaceFirstChar { it.uppercase() }, v.uppercase())
            }
        put("nbsp", "\u00a0"); put("shy", "\u00ad"); put("ensp", "\u2002"); put("emsp", "\u2003"); put("thinsp", "\u2009"); put("zwnj", "\u200c"); put("zwj", "\u200d")
    }

    fun unescape(s: String): String {
        if ('&' !in s) return s
        return ENT.replace(s) { m ->
            val k = m.groupValues[1]
            val semi = m.value.endsWith(";")
            when {
                k[0] == '#' -> {
                    val n = if (k[1] == 'x' || k[1] == 'X') k.drop(2).toIntOrNull(16) else k.drop(1).toIntOrNull()
                    if (n == null || n == 0 || n > 0x10FFFF || n in 0xD800..0xDFFF) "\uFFFD" else String(Character.toChars(n))
                }
                semi && k in NAMED -> NAMED.getValue(k)
                else -> m.value
            }
        }
    }

    /** HTML → prostý text na jeden řádek. Některé weby mají značky zakódované dvakrát. */
    fun clean(text: String, limit: Int = 0): String {
        var s = text
        repeat(2) { s = unescape(TAGS.replace(s, " ")) }
        s = SPACE.replace(TAGS.replace(s, " ").replace("\u00ad", "").replace("\u200b", ""), " ").trim()
        s = BEFORE.replace(s) { it.groupValues[1] }
        if (limit > 0 && s.length > limit) {
            val cut = s.substring(0, limit)
            s = (if (' ' in cut.substring(limit / 2)) cut.substring(0, cut.lastIndexOf(' ')) else cut).trimEnd(' ', ',', '.', ';', ':', '–', '-') + "…"
        }
        return s
    }

    private val ADDRESS = Regex("^(https?)://([^/]+)(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val JUNK = Regex("^(utm_|fbclid|gclid|seq_no|source=|rss=)", RegexOption.IGNORE_CASE)

    /** Adresa bez měřicích parametrů a kotvy: stejný článek má stejnou adresu ze všech kanálů i zařízení. */
    fun canonical(link: String): String {
        val base = link.trim().substringBefore('#')
        var path = base.substringBefore('?')
        ADDRESS.find(path)?.let { path = it.groupValues[1].lowercase(Locale.ROOT) + "://" + it.groupValues[2].lowercase(Locale.ROOT) + it.groupValues[3] }
        val keep = base.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !JUNK.containsMatchIn(it) }
        return path + if (keep.isEmpty()) "" else "?" + keep.joinToString("&")
    }

    fun sha1(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }
    fun articleId(link: String) = sha1(canonical(link).toByteArray()).take(16)

    // ------------------------------------------------------------ RSS a Atom
    class Node(val name: String, val attrs: Map<String, String>) {
        val text = StringBuilder()
        val kids = ArrayList<Node>()
        val value get() = text.toString().trim()
        fun all(vararg n: String) = kids.filter { it.name in n }
        fun get(vararg n: String): String { for (x in n) for (k in kids) if (k.name == x && k.value.isNotEmpty()) return k.value; return "" }
        fun walk(): List<Node> = listOf(this) + kids.flatMap { it.walk() }
    }

    private val ATTR = Regex("([\\w:.-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private val NAME = Regex("^[\\w:.-]+")
    fun attrs(tag: String): Map<String, String> = ATTR.findAll(tag).associate { it.groupValues[1].lowercase(Locale.ROOT) to unescape(it.groupValues[2].ifEmpty { it.groupValues[3] }) }

    /** Položky kanálu. Vlastní čtení místo XML parseru: snese i kanály s chybami a cizí entity nikdy nenačítá. */
    fun scan(t: String, vararg roots: String = arrayOf("item", "entry")): List<Node> {
        val out = ArrayList<Node>()
        val stack = ArrayList<Node>()
        val n = t.length
        var i = 0
        while (true) {
            val j = t.indexOf('<', i)
            if (j < 0) break
            if (stack.isNotEmpty() && j > i) stack.last().text.append(unescape(t.substring(i, j)))
            if (t.startsWith("<![CDATA[", j)) {
                val k = t.indexOf("]]>", j).let { if (it < 0) n else it }
                if (stack.isNotEmpty() && k >= j + 9) stack.last().text.append(t, j + 9, k)
                i = minOf(k + 3, n)
                continue
            }
            if (t.startsWith("<!--", j)) {
                val k = t.indexOf("-->", j)
                i = if (k < 0) n else k + 3
                continue
            }
            val k = t.indexOf('>', j)
            if (k < 0) break
            i = k + 1
            val tag = t.substring(j + 1, k)
            val c = tag.firstOrNull() ?: continue
            if (c == '?' || c == '!') continue
            if (c == '/') {
                val name = tag.drop(1).trim().lowercase(Locale.ROOT)
                if (stack.any { it.name == name }) {
                    var e: Node
                    do e = stack.removeAt(stack.size - 1) while (e.name != name)
                    if (stack.isEmpty() && name in roots) out += e
                }
                continue
            }
            val name = NAME.find(tag)?.value?.lowercase(Locale.ROOT) ?: continue
            if (stack.isEmpty() && name !in roots) continue
            val e = Node(name, attrs(tag.substring(name.length)))
            stack.lastOrNull()?.kids?.add(e)
            if (tag.endsWith("/")) { if (stack.isEmpty()) out += e } else stack += e
        }
        return out
    }

    private val ENC = Regex("^\\s*<\\?xml[^>]*encoding\\s*=\\s*[\"']([\\w-]+)")
    private val CHARSET = Regex("charset=([\\w-]+)")

    /** Bajty kanálu → text podle hlavičky XML, jinak podle serveru. */
    fun decode(b: ByteArray, type: String = ""): String {
        if (b.size > 2 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) return String(b, 3, b.size - 3, Charsets.UTF_8)
        val name = ENC.find(String(b, 0, minOf(200, b.size), Charsets.ISO_8859_1))?.groupValues?.get(1) ?: CHARSET.find(type)?.groupValues?.get(1)
        val cs = runCatching { charset(name ?: "utf-8") }.getOrDefault(Charsets.UTF_8)
        return String(b, cs)
    }

    private val MON = "jan feb mar apr may jun jul aug sep oct nov dec".split(' ')
    private val RFC = Regex("(\\d{1,2})[\\s-]+([A-Za-z]{3})[a-z]*[\\s-]+(\\d{4}|\\d{2})\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\s*([A-Za-z]+|[+-]\\d{2}:?\\d{2})?")
    private val ISO = Regex("(\\d{4})-(\\d{2})-(\\d{2})(?:[T ](\\d{2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?\\s*(Z|[+-]\\d{2}:?\\d{2})?)?", RegexOption.IGNORE_CASE)

    /** Počet dní od 1. 1. 1970; -1 u neplatného data. */
    fun days(y: Int, m: Int, d: Int): Long {
        val leap = y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)
        val len = intArrayOf(31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        if (m !in 1..12 || d !in 1..len[m - 1]) return -1
        val a = y - 1L
        return a * 365 + a / 4 - a / 100 + a / 400 + len.take(m - 1).sum() + d - 719_163
    }

    /** Letní čas ve střední Evropě: poslední neděle v březnu až poslední neděle v říjnu. */
    private fun summer(y: Int, mo: Int, d: Int, h: Int): Boolean {
        fun last(m: Int) = 31 - ((days(y, m, 31) + 4) % 7).toInt()          // 1. 1. 1970 byl čtvrtek
        val x = mo * 10_000 + d * 100 + h
        return x >= 30_000 + last(3) * 100 + 2 && x < 100_000 + last(10) * 100 + 3
    }

    /** Čas vydání v ms; 0, když se nedá přečíst. Bez uvedeného pásma platí český čas. */
    fun date(s: String): Long {
        val r = RFC.find(s)
        val g = (r ?: ISO.find(s) ?: return 0).groupValues
        val y: Int; val mo: Int; val d: Int
        if (r != null) { y = g[3].toInt() + if (g[3].length == 2) 2000 else 0; mo = MON.indexOf(g[2].lowercase(Locale.ROOT)) + 1; d = g[1].toInt() }
        else { y = g[1].toInt(); mo = g[2].toInt(); d = g[3].toInt() }
        val h = g[4].toIntOrNull() ?: 0
        val mi = g[5].toIntOrNull() ?: 0
        val se = minOf(g[6].toIntOrNull() ?: 0, 59)
        val day = days(y, mo, d)
        if (day < 0 || h > 23 || mi > 59) return 0
        val z = g[7].uppercase(Locale.ROOT)
        val off = when {
            z.startsWith("+") || z.startsWith("-") -> z.drop(1).replace(":", "").let { it.take(2).toInt() * 60 + it.drop(2).toInt() } * if (z[0] == '-') -1 else 1
            z in setOf("GMT", "UTC", "UT", "Z") -> 0
            z == "CEST" -> 120
            z == "CET" -> 60
            else -> if (summer(y, mo, d, h)) 120 else 60
        }
        return (day * 86_400 + h * 3600 + mi * 60 + se) * 1000 - off * 60_000L
    }

    private val PIC = Regex("\\.(jpe?g|png|webp|gif|avif)(\\?|$)", RegexOption.IGNORE_CASE)
    private val IMG = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)

    private fun web(x: String?): String {
        var u = x.orEmpty().trim()
        if (u.startsWith("//")) u = "https:$u"
        return if (u.startsWith("http://", true)) "https://" + u.substring(7) else if (u.startsWith("https://", true)) u else ""
    }

    private fun image(e: Node): String {
        for (k in e.all("enclosure", "link")) {
            if (k.name == "link" && k.attrs["rel"] != "enclosure") continue
            val u = web(k.attrs["url"].orEmpty().ifEmpty { k.attrs["href"] })
            val t = k.attrs["type"].orEmpty()
            if (u.isNotEmpty() && (t.startsWith("image") || t.isEmpty() && PIC.containsMatchIn(u))) return u
        }
        var best = ""
        var size = -1
        val all = e.walk()
        for (k in all) if (k.name == "media:content" || k.name == "media:thumbnail") {
            val u = web(k.attrs["url"])
            val t = k.attrs["type"].orEmpty()
            val w = k.attrs["width"]?.toIntOrNull() ?: 0
            if (u.isNotEmpty() && w > size && (t.startsWith("image") || k.attrs["medium"] == "image" || k.name == "media:thumbnail" || t.isEmpty() && PIC.containsMatchIn(u))) { best = u; size = w }
        }
        if (best.isNotEmpty()) return best
        for (k in e.kids) if (k.name.substringAfterLast(':') == "image") for (x in k.walk()) {
            if (x.name.substringAfterLast(':') in setOf("link", "title")) continue
            for (u in listOf(x.attrs["src"], x.attrs["url"], x.attrs["href"], x.value)) web(u).let { if (it.isNotEmpty()) return it }
        }
        for (k in e.all("description", "content:encoded", "content", "summary")) for (m in IMG.findAll(k.text)) {
            val a = attrs(m.value)
            val u = web(a["src"])
            if (u.isNotEmpty() && a["width"] != "0" && a["width"] != "1") return u
        }
        return ""
    }

    private val HTTP = Regex("^https?://", RegexOption.IGNORE_CASE)

    /** Zprávy z jednoho kanálu; now = teď v ms. */
    fun parse(text: String, src: Source, feed: Feed, now: Long): List<Article> {
        val out = ArrayList<Article>()
        for (e in scan(text)) {
            val title = clean(e.get("title"))
            var link = e.all("link").firstNotNullOfOrNull { k -> k.value.ifEmpty { if ((k.attrs["rel"] ?: "alternate") == "alternate") k.attrs["href"].orEmpty().trim() else "" }.ifEmpty { null } }.orEmpty()
            if (link.isEmpty()) e.get("guid", "id").let { if (it.startsWith("http")) link = it }
            if (link.startsWith("//")) link = "https:$link"
            if (title.isEmpty() || !HTTP.containsMatchIn(link)) continue
            val tags = e.all("category", "section", "dc:subject").map { k -> k.value.ifEmpty { k.attrs["term"].orEmpty() } } + e.all("szn:sections").flatMap { s -> s.kids.map { it.value } }
            val ts = date(e.get("pubdate", "published", "dc:date", "updated")).let { if (it == 0L) now else it }
            var desc = clean(e.get("description", "summary").ifEmpty { e.get("content:encoded", "content") }, 280)
            if (fold(desc) == fold(title)) desc = ""
            out += Article(articleId(link), title, canonical(link), desc, image(e), minOf(ts, now), src.id, classify(tags, link, src, feed), src.lang)
        }
        return out
    }

    // ------------------------------------------------------------ kategorie
    private val WORDS = linkedMapOf(
        "sport" to "sport fotbal futbal hokej tenis nhl basketbal volejbal hazena hadzana atletika cyklistika biatlon lyzovani lyzovanie formule formula motorsport " +
            "ostatni-sporty ostatne-sporty zimni-sporty zimne-sporty mma ms-ve-fotbale liga-mistru liga-majstrov olympijske-hry sportweb",
        "ekonomika" to "ekonomika byznys biznis business finance financie firmy trhy burzy energetika reality makroekonomika penize peniaze investice investicie " +
            "podnikani podnikanie nakupovani trhy-a-finance firmy-a-trhy",
        "svet" to "svet zahranici zahranicie zahranicni zahranicne ze-sveta zo-sveta evropa europa eu amerika usa rusko ukrajina valka-na-ukrajine vojna-na-ukrajine blizky-vychod " +
            "stredni-evropa evropska-unie europska-unia",
        "tech" to "tech technika technologie technologie-a-media technologia pocitace mobily mobil internet software hardware hry gaming it umela-inteligence umela-inteligencia ai kyberbezpecnost " +
            "internet-a-pc digital",
        "veda" to "veda vesmir vat veda-a-technika veda-a-technologie veda-technologie historie historia priroda veda-skoly klima archeologie",
        "kultura" to "kultura film filmy serialy hudba divadlo knihy literatura televize televizia umeni umenie vytvarne-umeni showbyznys-a-kultura",
        "zdravi" to "zdravi zdravie zdravotnictvi zdravotnictvo medicina koronavirus nemoci",
        "auto" to "auto auto-moto automoto autoweb autosalon motorismus auta motoring",
        "magazin" to "magazin zivotni-styl zivotny-styl styl lifestyle celebrity spolecnost revue koktejl koktail zajimavosti zaujimavosti zabava prominenti show showbyznys showbiznis zena " +
            "cestovani cestovanie bydleni byvanie jidlo gastro relax pribehy kvizy recepty vztahy",
        "nazory" to "nazory komentare komentar nazory-a-analyzy analyzy glosy blogy blog nazor publicistika komentare-a-analyzy",
        "region" to "regiony regiony-cz region praha brno ostrava plzen olomouc jihomoravsky-kraj prazsky-kraj stredocesky-kraj moravskoslezsky-kraj bratislava kosice zilina nitra trnava trencin presov banska-bystrica",
        "slovensko" to "slovensko zo-slovenska na-slovensku",
        "cesko" to "cesko ceska-republika cr z-ceska v-cesku",
        "home" to "domaci domov domace z-domova zpravy-domov politika krimi kriminalita cerna-kronika kauzy vlada parlament spravy zpravy zpravodajstvi",
    )
    val BY = WORDS.flatMap { (c, l) -> l.split(' ').map { it to c } }.toMap()
    private val WEAK = setOf("zpravy", "spravy", "zpravodajstvi")
    private val NOT = Regex("[^a-z0-9]+")

    fun slug(s: String) = NOT.replace(fold(s), "-").trim('-')

    fun classify(tags: List<String>, link: String, src: Source, feed: Feed): String {
        val home = if (src.lang == "sk") "slovensko" else "cesko"
        // krajské kanály Deníku přidávají i celostátní články, ty se třídí podle adresy
        if (feed.cat.isNotEmpty() && !(feed.cat == "region" && "://www.denik.cz/" in link)) return feed.cat
        tags.firstNotNullOfOrNull { src.map[it.trim()] }?.let { return it }
        val path = HTTP.replace(link.substringBefore('?'), "").split('/')
        val host = path[0].lowercase(Locale.ROOT).split('.')
        val parts = ArrayList<String>()
        if (host.size > 2 && host[0] != "www") parts += slug(host[0])
        for (seg in path.drop(1).take(3).map { slug(it) }) { parts += seg; parts += seg.substringBefore('-') }       // seznamzpravy.cz/clanek/zahranicni-…
        for (w in tags.map { slug(it) } + parts) if (w !in WEAK) BY[w]?.let { return if (it == "home") home else it }
        return home
    }

    // ------------------------------------------------------------ stejné zprávy
    private val STOP = ("aby aj ako ako ale ani asi az bez bol bola boli bude budou budu byl byla byli bylo byt cez co dalsi dnes dva jak jako jeho jej jeji jejich jen jeste jich jim jsem jsou kde kdy " +
        "kdo kto ktera ktere ktery kterou ktora ktore ktory kvuli kvoli ma maji mal mala maju mezi medzi mu musi na nad ne nebo nech nejsou neni nie nove novy ich od okolo po pod podle podla pokud pre " +
        "pred pres pri pro proc proti preco roce roku rok sa se si som su sve svoj svoje svou ta tak take taky tam te ten tento teraz ti tim to toho tomu tri tu tvrdi uvedl uviedol uz va vam ve viac vice " +
        "vsak vsech za ze zo zpravy spravy video foto online live zive vlna lidi lidem lide ludi ludia rekl povedal the and for with").split(' ').toSet()

    /** Hrubý kmen: čeština a slovenština mění hlavně konce slov. */
    fun stem(w: String) = if (w[0].isDigit()) w else if (w.length > 6) w.take(5) else w.take(4)

    fun tokens(s: String): List<String> = WORD.findAll(fold(s)).map { it.value }.filter { it.length > 2 && it !in STOP }.map { stem(it) }.distinct().toList()

    private const val SAME = .24
    private const val SPAN = 36 * HOUR

    /** Spojí zprávy různých médií o téže události. */
    fun group(list: List<Article>): List<List<Article>> {
        val arts = list.sortedWith(compareBy({ it.ts }, { it.id }))
        val tt = arts.map { tokens(it.title) }
        val dd = arts.mapIndexed { i, a -> tokens(a.desc.take(160)).filter { it !in tt[i] } }
        val df = HashMap<String, Int>()
        for (i in arts.indices) { for (t in tt[i]) df.merge(t, 1, Int::plus); for (t in dd[i]) df.merge(t, 1, Int::plus) }
        val n = max(arts.size, 1)
        val vec = arts.indices.map { i ->
            val v = LinkedHashMap<String, Double>()
            for (t in tt[i]) v[t] = ln(1 + n.toDouble() / df.getValue(t))
            for (t in dd[i]) v[t] = .45 * ln(1 + n.toDouble() / df.getValue(t))
            val s = sqrt(v.values.sumOf { it * it }).let { if (it == 0.0) 1.0 else it }
            v.entries.forEach { it.setValue(it.value / s) }
            v
        }
        val index = HashMap<String, ArrayList<Int>>()
        val cl = ArrayList<ArrayList<Int>>()
        val who = ArrayList<HashSet<String>>()
        val where = IntArray(arts.size)
        val common = max(12, n / 25)
        for (i in arts.indices) {
            val a = arts[i]
            val cand = HashMap<Int, Int>()
            for (t in vec[i].keys) if (df.getValue(t) <= common) index[t]?.forEach { cand.merge(it, 1, Int::plus) }
            var best = -1
            var top = 0.0
            for (j in cand.keys.sorted()) {
                if (cand.getValue(j) < 2 || a.ts - arts[j].ts > SPAN) continue
                val o = vec[j]
                var sim = 0.0
                for ((t, x) in vec[i]) sim += x * (o[t] ?: 0.0)
                val c = where[j]
                if (sim >= (if (a.src in who[c]) .62 else SAME) && sim > top) { best = c; top = sim }
            }
            if (best < 0) { best = cl.size; cl += ArrayList<Int>(); who += HashSet<String>() }
            cl[best] += i
            who[best] += a.src
            where[i] = best
            for (t in vec[i].keys) index.getOrPut(t) { ArrayList() } += i
        }
        return cl.map { c -> c.map { arts[it] } }
    }

    private val WEIGHT = mapOf("cesko" to 1.0, "slovensko" to .95, "svet" to 1.0, "ekonomika" to .9, "sport" to .62, "region" to .5, "magazin" to .45, "nazory" to .5, "auto" to .45)

    /** Vybere hlavní zprávu události a spočítá její důležitost. */
    fun rank(items: List<Article>, order: Map<String, Int>, now: Long): Story {
        val it = items.sortedWith(compareBy({ a -> a.image.isEmpty() }, { a -> order[a.src] ?: 999 }, { a -> -a.ts }, { a -> a.id }))
        val age = max(0.0, (now - it.maxOf { a -> a.ts }) / HOUR.toDouble())
        val n = it.distinctBy { a -> a.src }.size
        return Story(it, n.toDouble().pow(1.4) * (WEIGHT[it[0].cat] ?: .7) * (if (it[0].image.isNotEmpty()) 1.15 else 1.0) * exp(-age / 11))
    }

    /** Události od nejdůležitější. order: pořadí zdrojů. */
    fun stories(arts: List<Article>, order: Map<String, Int>, now: Long, join: Boolean = true): List<Story> =
        (if (join) group(arts) else arts.map { listOf(it) }).map { rank(it, order, now) }.sortedWith(compareBy({ -it.score }, { -it.lead.ts }, { it.lead.id }))

    // ------------------------------------------------------------ filtry a výběry
    /** Sledované téma: všechna slova musí být v titulku nebo úvodu, většinou i v jiném pádu. */
    fun matcher(text: String): (Article) -> Boolean {
        val want = tokens(text).ifEmpty { WORD.findAll(fold(text)).map { it.value }.toList() }
        if (want.isEmpty()) return { false }
        return { a -> val have = tokens(a.title + " " + a.desc).toHashSet().apply { addAll(WORD.findAll(fold(a.title)).map { it.value }) }; have.containsAll(want) }
    }

    /** Hledání: každé slovo dotazu stačí jako začátek slova v titulku, úvodu nebo názvu zdroje. */
    fun search(q: String, arts: List<Article>): List<Article> {
        val ws = fold(q).split(SPACE).filter { it.isNotEmpty() }
        if (ws.isEmpty()) return emptyList()
        return arts.filter { a -> val t = " " + NOT.replace(fold(a.title + " " + a.desc + " " + a.src), " "); ws.all { " $it" in t } }.sortedByDescending { it.ts }
    }

    /** Podle toho, co čtenář otevírá: history = (titulek, kategorie, zdroj). Přečtené sem volající nedává. */
    fun forYou(sts: List<Story>, history: List<Triple<String, String, String>>, now: Long, n: Int = 12): List<Story> {
        if (history.size < 5) return emptyList()
        val tok = HashMap<String, Int>(); val cat = HashMap<String, Int>(); val src = HashMap<String, Int>()
        for ((t, c, s) in history) { for (x in tokens(t)) tok.merge(x, 1, Int::plus); cat.merge(c, 1, Int::plus); src.merge(s, 1, Int::plus) }
        val h = history.size.toDouble()
        val per = HashMap<String, Int>()
        return sts.mapNotNull { s ->
            val a = s.lead
            val ts = tokens(a.title)
            val like = ts.sumOf { minOf(tok[it] ?: 0, 4) } / sqrt(max(ts.size, 1).toDouble())
            val v = (like + 3.0 * (cat[a.cat] ?: 0) / h + 2.0 * s.sources.maxOf { src[it] ?: 0 } / h) * exp(-max(0L, now - a.ts) / HOUR.toDouble() / 20)
            if (v > .25) v to s else null
        }.sortedWith(compareBy({ -it.first }, { it.second.lead.id })).map { it.second }
            .filter { per.merge(it.lead.src, 1, Int::plus)!! <= 3 }.take(n)            // od jednoho zdroje nejvýš tři
    }

    /** Hlavní zprávy: nejvýš dvě ze stejné kategorie mimo domácí a svět. */
    fun top(sts: List<Story>, n: Int = 7): List<Story> {
        val per = HashMap<String, Int>()
        return sts.asSequence().filter { s -> val c = s.lead.cat; c == "cesko" || c == "slovensko" || c == "svet" || per.merge(c, 1, Int::plus)!! <= 2 }.take(n).toList()
    }

    /** Přidá nové zprávy ke starým; opravený titulek se převezme, čas zůstane původní. */
    fun merge(old: List<Article>, new: List<Article>, now: Long): List<Article> {
        val d = LinkedHashMap<String, Article>()
        old.forEach { d[it.id] = it }
        for (a in new) {
            val o = d[a.id]
            d[a.id] = if (o == null) a else a.copy(ts = minOf(o.ts, a.ts), image = a.image.ifEmpty { o.image }, cat = if (a.cat == "cesko" || a.cat == "slovensko") o.cat else a.cat)
        }
        return d.values.filter { now - it.ts < KEEP }.sortedWith(compareBy({ -it.ts }, { it.id })).take(MAX)
    }

    // ------------------------------------------------------------ sport
    val SPORTS = listOf("fotbal" to "Fotbal", "hokej" to "Hokej", "tenis" to "Tenis", "basketbal" to "Basketbal", "motorsport" to "Motorsport", "cyklistika" to "Cyklistika", "zimni" to "Zimní sporty", "atletika" to "Atletika", "bojove" to "Bojové sporty", "dalsi" to "Další sporty")
    val SPORT_NAME = SPORTS.toMap()
    /** Začátky slov; rozhoduje první slovo adresy, u adres bez sportu první slovo titulku. */
    private val SPORT = listOf("dalsi" to "hokejbal florbal volejbal hazen hadzan golf veslov kanoist plavan sachy sipky ragby baseball softbal gymnast krasojazd stolni stolny", "fotbal" to "fotbal futbal futsal", "hokej" to "hokej", "tenis" to "tenis wimbledon", "basketbal" to "basket", "motorsport" to "motorsport motogp formul dakar rally", "cyklistika" to "cyklist cyklokros", "zimni" to "biatlon lyzov lyzia lyziar snowboard skokani skokan bezky slalom zimni zimne krasobrus krasokorc rychlobrus", "atletika" to "atlet maraton", "bojove" to "judo judist oktagon boxer boxersk zapasnic")
        .map { it.first to it.second.split(' ') }
    private val SPORT_IS = mapOf("f1" to "motorsport", "wrc" to "motorsport", "nhl" to "hokej", "khl" to "hokej", "nba" to "basketbal", "nbl" to "basketbal", "atp" to "tenis", "wta" to "tenis", "mma" to "bojove", "ufc" to "bojove", "box" to "bojove", "uefa" to "fotbal", "fifa" to "fotbal", "vodni" to "dalsi", "vodny" to "dalsi")

    private fun sport(words: List<String>): String {
        for (w in words) {
            SPORT_IS[w]?.let { return it }
            SPORT.firstOrNull { (_, l) -> l.any { w.startsWith(it) } }?.let { return it.first }
        }
        return ""
    }

    /** O jakém sportu zpráva je. Weby mají sport na začátku adresy: /fotbal/…, /clanek/hokej-nhl/…, hokej.cz. */
    fun sportOf(a: Article): String = sport(slug(a.link.substringBefore('?').replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")).split('-'))
        .ifEmpty { sport(slug(a.title).split('-')) }.ifEmpty { "dalsi" }

    /** Patří článek do kategorie? sport:hokej je jeden sport. */
    fun inCat(a: Article, cat: String) = a.cat == cat.substringBefore(':') && (':' !in cat || sportOf(a) == cat.substringAfter(':'))
    fun catName(cat: String) = CAT_NAME[cat] ?: SPORT_NAME[cat.removePrefix("sport:")]

    // ------------------------------------------------------------ vzhled karet
    private val PLAIN = setOf("home", "news", "sport", "topics", "saved", "search")          // karty se samými zprávami

    /** Vzhled karty: vlastní nastavení karty, u zpráv jinak společné. */
    fun viewOf(page: String, get: (String) -> String?): String {
        val v = get("opt:view.$page")?.ifEmpty { null } ?: if (page in PLAIN) get("opt:view") else null
        return if (v == "big" || v == "card" || v == "row" || v == "line") v else if (page in PLAIN) "card" else "row"
    }

    // ------------------------------------------------------------ zprávy z okolí
    class Town(val name: String, val lat: Double, val lon: Double, val kraj: String, val people: Int)
    private val WORDS2 = Regex("[\\p{L}\\p{N}_]+")
    private val SMALL = setOf("nad", "pod", "u", "v", "ve", "na", "pri", "za")

    /** Vzdálenost dvou míst v km. */
    fun km(a: Double, b: Double, c: Double, d: Double): Double = 6371 * kotlin.math.hypot(Math.toRadians(d - b) * kotlin.math.cos(Math.toRadians((a + c) / 2)), Math.toRadians(c - a))

    /** Začátky, kterými může slovo ze jména obce začínat v různých pádech: Lomnice → lomnic, Hradec → hradec i hradc. */
    fun stems(w: String): List<String> {
        if (w.length < 4) return listOf(w)
        if (w.last() in "aeiouy") {
            val s = w.dropLast(1)
            val o = when (s.last()) { 'k' -> "c"; 'h', 'g' -> "z"; else -> null }
            return if (o != null) listOf(s, s.dropLast(1) + o) else listOf(s)
        }
        return if (w[w.length - 2] == 'e' && w.length > 4) listOf(w, w.dropLast(2) + w.last()) else listOf(w)
    }

    /** Obce v okolí. */
    class Places(all: List<Town>, lat: Double, lon: Double, radius: Int) {
        class Near(val name: String, val d: Double, val parts: List<Pair<String, List<String>>>, val sure: Boolean)
        val near: List<Near>
        init {
            val n = all.groupingBy { fold(it.name) }.eachCount()
            near = all.map { it to km(lat, lon, it.lat, it.lon) }.filter { it.second <= radius }.map { (x, d) ->
                val f = fold(x.name)
                Near(x.name, d, WORDS2.findAll(f).map { it.value to stems(it.value) }.toList(), n[f] == 1 && f.length > 4 || x.people >= 20_000)
            }.sortedWith(compareBy({ it.d }, { it.name }))
        }

        /** Je jméno obce od slova i? Slova jména jdou za sebou a začínají velkým písmenem. */
        private fun at(ws: List<Pair<String, String>>, i: Int, name: List<Pair<String, List<String>>>): Boolean {
            if (i + name.size > ws.size) return false
            for ((k, p) in name.withIndex()) {
                val (w, f) = ws[i + k]
                if (p.first in SMALL) { if (f != p.first) return false }
                else if (!w[0].isUpperCase() || f.length > p.first.length + 3 || p.second.none { f.startsWith(it) }) return false
            }
            return true
        }

        /** Nejbližší obec, o které se v textu píše, a její vzdálenost. local: článek je z krajského zdroje. */
        fun find(text: String, local: Boolean): Pair<String, Double>? {
            val ws = WORDS2.findAll(text).map { it.value to fold(it.value) }.toList()
            val hit = ArrayList<Triple<String, Double, Boolean>>()
            for (o in near) {
                var sure = o.sure
                for (i in ws.indices) {
                    val (w, f) = ws[i]
                    if (f.take(2) != o.parts[0].first.take(2) || !w[0].isUpperCase() || !at(ws, i, o.parts)) continue
                    val j = i + o.parts.size
                    // „Lomnice nad Popelkou“ není Lomnice; „Lomnice u Tišnova“ ano, Tišnov je také v okolí
                    if (j + 1 < ws.size && ws[j].second in SMALL && ws[j].second !in setOf("v", "ve", "na", "za") && ws[j + 1].first[0].isUpperCase()) {
                        if (near.any { at(ws, j + 1, it.parts) }) sure = true else if (o.parts.size == 1) continue
                    }
                    hit += Triple(o.name, o.d, sure)
                    break
                }
            }
            if (hit.isEmpty() || !local && hit.none { it.third }) return null
            return hit.minWith(compareBy({ it.second }, { it.first })).let { it.first to it.second }
        }
    }

    /** Události z okolí: píše se v nich o blízké obci, nebo jsou z krajského zdroje. srcKraj: zdroj → kraj. */
    fun near(sts: List<Story>, places: Places, kraj: String, srcKraj: Map<String, String>): List<Pair<Story, String>> = sts.mapNotNull { s ->
        var best: Pair<String, Double>? = null
        var reg = false
        for (a in s.items) {
            val loc = kraj.isNotEmpty() && srcKraj[a.src] == kraj && "://www.denik.cz/" !in a.link
            reg = reg || loc
            val f = places.find(a.title + ". " + a.desc, loc)
            if (f != null && (best == null || f.second < best.second)) best = f
        }
        // čím blíž, tím déle zpráva zůstane nahoře
        if (best == null && !reg) null else Triple(s.lead.ts + (if (best == null) 0 else if (best.second <= 8) 18 else 10) * HOUR, s, best?.first.orEmpty())
    }.sortedWith(compareBy({ -it.first }, { it.second.lead.id })).map { it.second to it.third }

    // ------------------------------------------------------------ karta Domů
    val SECTIONS = listOf(Triple("today", "Dnes: svátek, počasí, kurzy", true), Triple("market", "Burza: sledované kurzy", true), Triple("top", "Hlavní zprávy", true), Triple("near", "Z okolí", true), Triple("foryou", "Pro vás", true), Triple("topics", "Sledovaná témata", true),
        Triple("latest", "Nejnovější", true), Triple("cat:region", "Regiony", false), Triple("cat:cesko", "Česko", true), Triple("cat:svet", "Svět", true), Triple("cat:slovensko", "Slovensko", true),
        Triple("cat:ekonomika", "Ekonomika", true), Triple("cat:sport", "Sport", true), Triple("cat:tech", "Technika", true), Triple("cat:veda", "Věda", true), Triple("cat:kultura", "Kultura", true),
        Triple("cat:zdravi", "Zdraví", false), Triple("cat:auto", "Auto", false), Triple("cat:magazin", "Magazín", false), Triple("cat:nazory", "Názory", false))
    val SEC_NAME = SECTIONS.associate { it.first to it.second }

    /** Karta Počasí. */
    val SKY = listOf(Triple("alerts", "Výstrahy a upozornění", true), Triple("now", "Teď a po hodinách", true), Triple("radar", "Radar", true), Triple("days", "Další dny", true), Triple("wind", "Vítr a srážky", true), Triple("sun", "Slunce a měsíc", true), Triple("bio", "Biozátěž, ovzduší a pyl", true), Triple("long", "Dlouhodobý výhled", true),
        Triple("words", "Slovy meteorologa", true), Triple("compare", "Srovnání předpovědí", true))

    /** Karta Finance. */
    val FIN = listOf(Triple("watch", "Sledované", true), Triple("praha", "Pražská burza", true), Triple("indexy", "Světové burzy", true), Triple("meny", "Měny", true), Triple("komodity", "Komodity", true), Triple("krypto", "Kryptoměny", true), Triple("usa", "Americké akcie", true),
        Triple("evropa", "Evropské akcie", false), Triple("fondy", "Fondy", false), Triple("cnb", "Kurzovní lístek ČNB a převodník", true), Triple("news", "Zprávy z ekonomiky", true))

    /** Uložené pořadí karty doplněné o řady z novějších verzí. */
    fun layout(saved: Any?, sections: List<Triple<String, String, Boolean>> = SECTIONS): List<Pair<String, Boolean>> {
        val names = sections.map { it.first }.toSet()
        val ok = LinkedHashMap<String, Boolean>()
        (saved as? List<*>)?.forEach { x -> val l = x as? List<*>; val k = l?.getOrNull(0) as? String; val on = l?.getOrNull(1) as? Boolean; if (k != null && on != null && k in names) ok[k] = on }
        return ok.toList() + sections.filter { it.first !in ok }.map { it.first to it.third }
    }

    fun ago(ts: Long, now: Long): String {
        val m = Math.floorDiv(now - ts, 60_000L)
        return when { m < 1 -> "právě teď"; m < 60 -> "před $m min"; m < 1440 -> "před ${m / 60} h"; m / 1440 == 1L -> "včera"; else -> "před ${m / 1440} dny" }
    }

    fun plural(n: Int, one: String, few: String, many: String) = "$n " + if (n == 1) one else if (n in 2..4) few else many
}
