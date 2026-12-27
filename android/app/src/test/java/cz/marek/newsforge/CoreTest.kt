package cz.marek.newsforge

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stejné příklady jako tests/test_core.py v NewsForge pro počítač. */
class CoreTest {
    private val d = Json.parse(javaClass.getResource("/priklady.json")!!.readText()) as Map<*, *>
    private val now = d["now"] as Long
    private fun list(k: String) = (d[k] as List<*>).map { it as List<*> }
    private val arts = (d["arts"] as List<*>).map { Article.of(it)!! }
    private val order = (d["order"] as Map<*, *>).entries.associate { it.key as String to (it.value as Long).toInt() }

    @Test fun kanaly() {
        for (f in (d["feeds"] as List<*>).map { it as Map<*, *> }) {
            val s = f["src"] as Map<*, *>
            val src = Source(s["id"] as String, "", s["lang"] as String, map = (s["map"] as? Map<*, *>).orEmpty().entries.associate { "${it.key}" to "${it.value}" })
            val got = Core.parse(f["xml"] as String, src, Feed("", (f["feed"] as Map<*, *>)["cat"] as? String ?: ""), now)
            assertEquals(f["name"] as String, (f["out"] as List<*>).map { Article.of(it) }, got)
        }
    }

    @Test fun texty() {
        for ((s, t) in list("dates")) assertEquals("$s", t, Core.date(s as String))
        for ((u, c, i) in list("links")) { assertEquals(c, Core.canonical(u as String)); assertEquals(i, Core.articleId(u)) }
        for ((t, w) in list("tokens")) assertEquals(w, Core.tokens(t as String))
        for ((m, t) in list("ago")) assertEquals(t, Core.ago(now - (m as Long) * 60_000, now))
        assertEquals("A & B – č", Core.clean("<p>A &amp; B &ndash;&nbsp;&#269;</p>"))
    }

    @Test fun udalosti() {
        val s = Core.stories(arts, order, now)
        assertEquals(list("stories").map { it[0] }, s.map { x -> x.items.map { it.id } })
        list("stories").forEachIndexed { i, x -> assertTrue(abs((x[1] as Number).toDouble() - s[i].score) < 1e-5) }
        for ((q, r) in list("match")) assertEquals("$q", r, arts.filter(Core.matcher(q as String)).map { it.id })
        for ((q, r) in list("search")) assertEquals("$q", r, Core.search(q as String, arts).map { it.id })
        val h = List(6) { Triple("Hokejisté slaví", "sport", "b") } + List(2) { Triple("Vlaky jezdí", "cesko", "a") }
        assertEquals(d["foryou"], Core.forYou(s, h, now, 5).map { it.lead.id })
    }

    @Test fun stav() {
        assertEquals(list("layout").map { it[0] to it[1] }, Core.layout(listOf(listOf("cat:sport", true), listOf("top", false), listOf("nic", true))))
        assertEquals(list("sky").map { it[0] to it[1] }, Core.layout(listOf(listOf("compare", true), listOf("cat:sport", true), listOf("radar", false)), Core.SKY))
        val m = d["merge"] as Map<*, *>
        val a = Rules.parse(mapOf("items" to m["a"]))
        val got = Rules.prune(Rules.merge(listOf(a, Rules.parse(m["b"]))), m["now"] as Long)
        assertEquals((m["out"] as Map<*, *>).mapValues { (_, x) -> (x as List<*>).let { Opt(it[0] as Long, it[1]) } }, got)
        val f = Rules.file(got, "Telefon", 5)
        assertEquals(got, Rules.parse(Json.parse(Json.wrap(f).toString())))
    }

    @Test fun pocasi() {
        val w = d["weather"] as Map<*, *>
        assertEquals(Forecast.of(w["yr_out"]), Weather.yr(w["yr"], now))
        assertEquals(Forecast.of(w["om_out"]), Weather.om("om", w["om"], now))
        assertEquals(Forecast.of(w["om_out"]), Forecast.of(Json.parse(Json.wrap(Weather.om("om", w["om"], now).map()).toString())))
        for ((k, x) in w["cap_out"] as Map<*, *>) assertEquals("$k", (x as List<*>).map { Alert.of(it)!! }, Weather.cap(w["cap"] as String, k as String, now))
        assertEquals(Words.of(w["words_out"]), Weather.words(w["words"]))
        assertEquals(w["index_out"], Weather.newest(w["index"] as String, "web_pCK0tx_RPJM_\\d+(?:_[A-Z]+)?\\.json"))
        fun l(k: String) = (w[k] as List<*>).map { it as List<*> }
        for ((t, a, h) in l("local")) assertEquals(a to (h as Long).toInt(), Weather.local(Core.date(t as String)))
        for ((a, la, lo, c) in l("regions")) assertEquals(c, Weather.region(a as String, (la as Number).toDouble(), (lo as Number).toDouble()))
        for ((la, lo, x, y) in l("pixel")) Weather.pixel(la as Double, lo as Double).let { assertEquals(x as Double, it.first, .001); assertEquals(y as Double, it.second, .001) }
        assertEquals(w["slot"], listOf(0, 5, 30).map { Weather.slot(now + 7 * 60_000, it) })
    }

    @Test fun okoli() {
        val n = d["near"] as Map<*, *>
        fun num(x: Any?) = (x as Number).toDouble()
        val towns = (n["places"] as List<*>).map { it as List<*> }.map { Core.Town(it[0] as String, num(it[1]), num(it[2]), it[3] as String, (it[4] as Number).toInt()) }
        val c = n["city"] as Map<*, *>
        val p = Core.Places(towns, num(c["lat"]), num(c["lon"]), (n["radius"] as Number).toInt())
        fun l(k: String) = (n[k] as List<*>).map { it as List<*> }
        assertEquals(l("names").map { it[0] to it[2] }, p.near.map { it.name to it.sure })
        l("names").forEachIndexed { i, x -> assertEquals(num(x[1]), p.near[i].d, .001) }
        for ((w, s) in l("stems")) assertEquals(s, Core.stems(w as String))
        val a = (n["arts"] as List<*>).map { Article.of(it)!! }
        for ((t, loc, r) in l("find")) { val x = a.first { it.title == t }; assertEquals("$t $loc", (r as List<*>?)?.get(0), p.find(x.title + ". " + x.desc, loc as Boolean)?.first) }
        val sts = a.dropLast(1).map { Story(listOf(it)) } + Story(listOf(a.last(), a[0]))
        assertEquals(l("out").map { it[0] to it[1] }, Core.near(sts, p, "RPJM", mapOf("r" to "RPJM")).map { it.first.lead.id to it.second })
        for ((page, own, out) in (d["views"] as List<*>).map { it as List<*> }) assertEquals("$page", out, Core.viewOf(page as String) { k -> mapOf("opt:view" to "line", "opt:view.src" to "card", "opt:view.news" to own as String)[k] })
    }

    @Test fun sport() {
        for ((t, u, s) in (d["sport"] as List<*>).map { it as List<*> }) assertEquals("$u", s, Core.sportOf(Article("", t as String, u as String, "", "", 0, "", "sport")))
    }

    @Test fun vitrOvzdusiSlunceMesic() {
        val m = d["more"] as Map<*, *>
        assertEquals(m["out"], Weather.more(m["fc"], m["air"], now))
        assertEquals(m["only_air"], Weather.more(null, m["air"], now))
        assertEquals(m["only_fc"], Weather.more(m["fc"], null, now))
        assertEquals(m["texts"], ((m["out"] as Map<*, *>)["risk"] as List<*>).map { Weather.riskText(it as Map<*, *>, now) })
        for ((x, n) in (m["winds"] as List<*>).map { it as List<*> }) assertEquals(n, Weather.windName((x as Long).toInt()))
        for ((q, la, lo, a, b) in (m["sun"] as List<*>).map { it as List<*> }) Weather.sun(q as String, la as Double, lo as Double).let { assertEquals((a as Long).toDouble(), it.first.toDouble(), 5.0); assertEquals((b as Long).toDouble(), it.second.toDouble(), 5.0) }
        for ((t, x) in (m["moon"] as List<*>).map { it as List<*> }) Weather.moon(t as Long).let { assertEquals(x, mapOf("a" to it.a.toLong(), "lit" to it.lit.toLong(), "name" to it.name, "full" to it.full, "new" to it.new)) }
    }

    @Test fun finance() {
        Burza.init(Json.parse(generateSequence(java.io.File(".").absoluteFile) { it.parentFile }.flatMap { f -> sequenceOf(f.resolve("src/main/assets/burza.json"), f.resolve("newsforge_app/data/burza.json")) }.first { it.exists() }.readText()))
        val m = d["market"] as Map<*, *>
        fun near(a: Any?, b: Any?): Boolean = when {
            a is Number && b is Number -> kotlin.math.abs(a.toDouble() - b.toDouble()) < 1e-6
            a is List<*> && b is List<*> -> a.size == b.size && a.zip(b).all { near(it.first, it.second) }
            a is Map<*, *> && b is Map<*, *> -> a.keys == b.keys && a.keys.all { near(a[it], b[it]) }
            else -> a == b
        }
        fun same(a: Any?, b: Any?) = assertTrue("čekám $a\nmám $b", near(a, b))
        same(m["spark_out"], Burza.spark(m["spark"]).mapValues { it.value.map() })
        val c = m["chart_out"] as Map<*, *>; val x = Burza.chart(m["chart"])!!
        same(listOf("p", "d", "c", "prev", "hi", "lo", "hi52", "lo52", "vol", "t", "cur", "place", "name", "kind", "s").map { c[it] }, listOf(x.p, x.d, x.c, x.prev, x.hi, x.lo, x.hi52, x.lo52, x.vol, x.t, x.cur, x.place, x.name, x.kind, x.s.map { listOf(it.first, it.second) }))
        same(m["search_out"], Burza.found(m["search"]).map { listOf(it.sym, it.name, it.place, it.kind) })
        val f = m["fund"] as String; val a = Burza.fund(f)!!; val b = Burza.fund(f, Quote.of(m["old"]))!!.second
        same(m["fund_out"], listOf(a.second.map(), b.map(), Burza.fund(f, b)!!.second.map())); same(m["fund_name"], a.first)
        for (q in m["price"] as List<*>) { val (n, p, r, e) = q as List<*>; val v = (n as Number).toDouble(); same(listOf(p, r, e), listOf(Burza.price(v), Burza.price(v, "EURCZK=X"), Burza.percent(v))) }
        for (q in m["money"] as List<*>) { val (s, u, t) = q as List<*>; same(listOf(s, u, t), listOf(s, Burza.currency(s as String), Burza.money(1234.5, s))) }
        for (q in m["change"] as List<*>) { val (s, t) = q as List<*>; same(t, Burza.change(Burza.spark(m["spark"]).getValue(s as String))) }
        for (q in m["find"] as List<*>) { val (s, l) = q as List<*>; same(l, Burza.find(s as String).map { it.sym }) }
        same(m["watched_out"], Burza.watched(m["watched"]).map { listOf(it.sym, it.name) }); same(m["start"], Burza.watched(null).map { listOf(it.sym, it.name) })
        same(m["urls"], listOf(Burza.sparkUrl(listOf("^GSPC", "EURCZK=X", "CEZ.PR")), Burza.chartUrl("^GSPC", "1y"), Burza.searchUrl("coca cola & č")))
        val f2 = d["company"] as Map<*, *>
        same(f2["funda_out"], Burza.results(f2["funda"]).map()); same(f2["funda_out"], Results.of(f2["funda_out"])!!.map())
        same(f2["divi_out"], Burza.dividends(f2["divi"]).map { listOf(it.first, it.second) })
        same(f2["bing_out"], Burza.news(f2["bing"] as String, d["now"] as Long).map { it.map() })
        for (q in f2["syms"] as List<*>) { val l = q as List<*>; val s = l[0] as String; same(l.drop(1), listOf(Burza.isCompany(s), Burza.reportsUrl(s, "Jméno & s."), Burza.newsUrl(s, "Jméno & s."), Burza.resultsUrl(s, d["now"] as Long), Burza.dividendsUrl(s))) }
        for (q in f2["big"] as List<*>) { val (x, a, b) = q as List<*>; val v = (x as Number).toDouble(); same(listOf(a, b), listOf(Burza.big(v, "EUR"), Burza.big(v))) }
        for (q in f2["growth"] as List<*>) { val (a, b, g) = q as List<*>; same(g, Burza.growth((a as? Number)?.toDouble(), (b as? Number)?.toDouble())) }
        val own = (f2["arts"] as List<*>).map { Article.of(it)!! }
        for (q in f2["about"] as List<*>) { val (s, n, l) = q as List<*>; same(l, Burza.about(s as String, n as String, own).map { it.id }) }
        same(d["fin"], Core.layout(listOf(listOf("krypto", true), listOf("watch", false)), Core.FIN).map { listOf(it.first, it.second) })
    }

    @Test fun hvezdicky() {
        val r = d["rep"] as Map<*, *>
        val x = Ratings.of(r["d"])
        for ((h, n, why) in (r["out"] as List<*>).map { it as List<*> }) assertEquals("$h", n to why, x.rate(h as String))
        assertEquals(mapOf("a.sk" to 9.8, "b.sk" to 6.0), Ratings.parseKon("a.sk,9.8,x,,\nwww.b.sk,6,x,,\nc.sk,2,x\nnesmysl\n"))
    }

    @Test fun mnozstvi() {
        val r = kotlin.random.Random(1)
        fun w(n: Int) = (1..n).joinToString(" ") { "slovo${r.nextInt(4000)}" }
        val l = List(Core.MAX) { Article("$it", w(9), "", w(20), "", now - r.nextLong(3 * 86_400_000L), "s${r.nextInt(60)}", "cesko") }
        val t = System.nanoTime()
        assertEquals(Core.MAX, Core.stories(l, emptyMap(), now).sumOf { it.items.size })
        assertTrue((System.nanoTime() - t) / 1e9 < 15)
    }
}
