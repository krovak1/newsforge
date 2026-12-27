"""Okno se smyšlenými zprávami."""
import os
import time

import common
from PyQt6.QtCore import QPoint, QPointF, Qt
from PyQt6.QtTest import QTest
from PyQt6.QtWidgets import QApplication, QCheckBox

from newsforge_app import config, core, theme, ui, widgets

app = QApplication([])
w = ui.MainWindow(True)
w.resize(1240, 860)
w.show()


def spin(fn, t=8):
    end = time.monotonic() + t
    while not fn() and time.monotonic() < end:
        app.processEvents()
        time.sleep(.005)
    assert fn()


def cards(p):
    app.processEvents()
    return [c for c in w.pages[p].findChildren(widgets.StoryCard) if c.isVisible()]


def test_domu():
    spin(lambda: w.stories and cards("home"))
    c = cards("home")
    assert c[0].mode == "hero" and len(c[0].s.sources) >= 4, [a.title for a in c[0].s.items]
    assert len({x.s.lead.id for x in c[:7]}) == 7


def test_otevreni_a_ulozeni():
    c = cards("home")[1]
    c.grab()
    QTest.mouseClick(c, Qt.MouseButton.LeftButton, pos=QPoint(60, 40))
    assert w.is_read(c.a)
    QTest.mouseClick(c, Qt.MouseButton.LeftButton, pos=c.r_save.center().toPoint())
    assert w.is_saved(c.a)
    w.go("saved")
    s = cards("saved")
    assert len(s) == 1 and s[0].a == c.a
    s[0].grab()
    QTest.mouseClick(s[0], Qt.MouseButton.LeftButton, pos=s[0].r_save.center().toPoint())
    spin(lambda: not cards("saved"))


def test_vic_zdroju():
    w.go("home")
    c = cards("home")[0]
    c.grab()
    assert c.r_more.contains(QPointF(c.r_more.center()))
    QTest.mouseClick(c, Qt.MouseButton.LeftButton, pos=c.r_more.center().toPoint())
    assert w.current() == "story" and len(cards("story")) == len(c.s.items)
    w.escape()
    assert w.current() == "home"


def test_kategorie_a_filtry():
    w.go("news")
    p = w.pages["news"]
    for k in p.chip:
        p.chip[k].click()
        assert all(c.a.cat == k for c in cards("news")) or k in ("", "near")
    p.chip[""].click()
    n = len(cards("news"))
    p.unread.setChecked(True)
    assert 0 < len(cards("news")) < n
    p.unread.setChecked(False)
    w.show_news("", "new", "d5")
    assert cards("news") and {c.a.src for c in cards("news")} == {"d5"}


def test_sport():
    w.go("sport")
    p = w.pages["sport"]
    n = len(cards("sport"))
    assert n and all(c.a.cat == "sport" for c in cards("sport"))
    k = next(k for k, b in p.chip.items() if ":" in k and not b.isHidden())
    p.chip[k].click()
    assert 0 < len(cards("sport")) < n and all(core.in_cat(c.a, k) for c in cards("sport"))
    w.show_news("sport")
    assert w.current() == "sport" and p.cat == "sport"
    w.go("news")


def test_hledani_a_temata():
    w.search.setText("tramvaj")
    w.do_search()
    assert w.current() == "search" and len(cards("search")) >= 1
    w.search.clear()
    w.do_search()
    assert w.current() == "news"
    w.go("topics")
    p = w.pages["topics"]
    p.edit.setText("hokejisté")
    p.add()
    assert p.cur == "hokejisté" and len(cards("topics")) == 2
    p.drop()
    spin(lambda: w.state.get("topic:hokejisté") is None)


def test_zdroje():
    w.go("src")
    c = next(c for c in w.pages["src"].findChildren(QCheckBox) if c.accessibleName() == "Slovenský posol")
    c.click()
    assert w.state.get("src:d5") is False
    spin(lambda: all(a.src != "d5" for s in w.stories for a in s.items))
    c.click()
    spin(lambda: any(a.src == "d5" for s in w.stories for a in s.items))


def test_vzhledy_a_motivy():
    for v, _n, _i in ui.VIEWS:
        w.state.put("opt:view", v)
        w.changed_state({"opt:view"})
        for width in (780, 1000, 1600):
            w.resize(width, 700)
            w.go("home")
            app.processEvents()
            for c in cards("home"):
                assert c.x() >= 0 and c.x() + c.width() <= c.parent().width() + 1, (v, width, c.geometry(), c.parent().width())
            assert not w.grab().isNull()
    for t in theme.THEMES:
        w.set_theme(t)
        w.go("set")
        assert not w.grab().isNull()
    w.set_theme("dark")
    w.state.put("opt:view", "card")
    w.changed_state({"opt:view"})


def test_uprava_domu():
    from newsforge_app.pages import LayoutDialog
    d = LayoutDialog(w.pages["home"], "Upravit Domů", "opt:home", core.SECTIONS)
    d.l.setCurrentRow(1)
    d.move_row(1)
    v = d.value()
    assert v[2][0] == "market" and len(v) == len(core.SECTIONS)
    w.state.put("opt:home", [["cat:sport", True], ["today", False], ["top", False]])
    w.go("home")
    w.changed_state({"opt:home"})
    assert cards("home")[0].a.cat == "sport"
    w.state.put("opt:home", None)
    w.changed_state({"opt:home"})


def test_okenko():
    w.set_mini(True)
    assert len([c for c in w.mini.findChildren(widgets.StoryCard) if c.isVisible()]) == 5
    w.mini.turn(1)
    w.mini.cat = "sport"
    w.mini.fill()
    assert all(c.a.cat == "sport" for c in w.mini.findChildren(widgets.StoryCard) if c.isVisible())
    w.set_mini(False)
    assert not config.get("mini")


def test_text_z_webu_neni_html():
    c = widgets.StoryCard(w, core.Story([core.Article("z", "<b>x</b> & y", "https://x.cz", "<img src=x>", "", w.now(), "d1", "cesko")]), "card")
    assert "<" not in c.toolTip()
    assert widgets.label("<b>x</b>").textFormat() == Qt.TextFormat.PlainText


def test_pocasi_a_hvezdicky():
    from newsforge_app import weather_page
    w.go("weather")
    app.processEvents()
    p = w.pages["weather"]
    assert p.pix and p.map and w.weather.alerts()
    p.seek(3)
    assert p.frame()[0] == p.pix[3][0]
    p.pick("ecmwf")
    assert w.weather.source == "ecmwf" and p.src.currentData() == "ecmwf"
    assert not weather_page.radar_image(b"nesmysl")
    s = next(x for x in w.feeds.sources() if x["id"] == "d4")
    assert w.stars("d4") == "3"
    n = len(w.feeds.active())
    w.state.put("opt:stars", 4)
    assert len(w.feeds.active()) == n - 1 and w.feeds.poor(s)
    w.rate(s, 5)
    assert w.stars("d4") == "5" and len(w.feeds.active()) == n
    w.rate(s, None)
    w.state.put("opt:stars", 0)
    assert w.stars("d4") == "3"


def test_uprava_pocasi():
    from newsforge_app.pages import LayoutDialog
    from newsforge_app.weather_page import Hours, RadarMap
    p = w.pages["weather"]
    w.go("weather")
    d = LayoutDialog(p, "Upravit Počasí", "opt:sky", core.SKY)
    assert [k for k, _on in d.value()][:3] == ["alerts", "now", "radar"]
    d.l.setCurrentRow(1)
    d.move_row(-1)
    assert d.value()[0] == ["now", True]

    def seen(cls):
        app.processEvents()
        return [x for x in p.body.findChildren(cls) if x.isVisibleTo(p.body)]
    w.state.put("opt:sky", [["compare", True], ["radar", False], ["now", False]])
    w.changed_state({"opt:sky"})
    assert not seen(RadarMap) and not seen(Hours)
    p.step()
    w.state.put("opt:sky", None)
    w.changed_state({"opt:sky"})
    assert seen(RadarMap) and seen(Hours)


def test_vzhled_na_vsech_kartach():
    """Přepínač vzhledu musí na každé kartě něco udělat a každá si pamatuje svůj."""
    from newsforge_app import finance_page, weather_page
    from newsforge_app.pages import SourceRow

    def seen(p, cls):
        app.processEvents()
        return [x for x in w.pages[p].findChildren(cls) if x.isVisible()]
    w.state.put("topic:Vysočina", True)
    a = w.feeds.arts[0]
    w.state.put("save:" + a.id, a.json())
    w.search.setText("sn")
    w.do_search()
    for p in ui.VIEWED:
        w.show_story(next(s for s in w.stories if len(s.items) > 2)) if p == "story" else w.stack.setCurrentWidget(w.pages[p]) if p == "search" else w.go(p)
        assert w.view_b.isVisible() and w.current() == p
        look = set()
        for k in ("big", "card", "row", "line"):
            w.state.put("opt:view." + p, k)
            w.changed_state({"opt:view." + p})
            if p == "weather":
                look.add((len(seen(p, weather_page.DayTile)), sum(x.height() for x in seen(p, weather_page.Day)), sum(x.height() for x in seen(p, weather_page.DayTile))))
            elif p == "finance":
                look.add(seen(p, finance_page.QuoteCard)[0].mode)
            elif p == "src":
                look.add(tuple(x.mode for x in seen(p, SourceRow))[:2])
            else:
                c = [x for x in cards(p) if x.mode != "hero"]
                assert c and {x.mode for x in c} <= {k, "row"} and any(x.mode == k for x in c), (p, k, {x.mode for x in c})
                look.add(c[-1].mode)
        assert len(look) == 4, (p, look)
    w.state.put("opt:view.home", "line")
    assert w.view("news") == "line" and w.view("home") == "line"
    w.state.put("opt:view.home", None)
    for p in ui.VIEWED:
        w.state.put("opt:view." + p, None)
    assert w.view("home") == "card" and w.view("weather") == "row"
    w.search.clear()
    w.go("cloud")
    assert not w.view_b.isVisible()


def test_finance():
    from newsforge_app import finance_page as fp
    from newsforge_app.widgets import StoryCard

    def seen(q, cls):
        app.processEvents()
        return [x for x in q.findChildren(cls) if x.isVisible()]
    p = w.pages["finance"]
    looks = set()
    for v in ("big", "card", "row", "line"):
        w.state.put("opt:view.finance", v)
        w.go("finance")
        w.changed_state({"opt:view.finance"})
        l = seen(p, fp.QuoteCard)
        assert len(l) > 40, len(l)
        looks.add(l[0].height())
    assert len(looks) == 4
    w.state.put("opt:view.finance", None)
    n = len(w.market.watch)
    w.watch_stock("AAPL", "Apple")
    assert len(w.market.watch) == n + 1 and w.market.is_watched("AAPL")
    w.watch_stock("AAPL", "Apple")
    assert len(w.market.watch) == n and not w.market.is_watched("AAPL")
    for sym in ("HBH.DE", "AT0000A2STH3"):
        d = fp.StockDialog(p, sym, "x")
        d.load("1y") if sym == "HBH.DE" else None
        assert "€" in d.price.text() or "Kč" in d.price.text(), d.price.text()
        d.g.at = 3
        assert not d.grab().isNull()
        d.close()
    for part in ("zpravy", "firmy", "vysledky"):
        p.pick_part(part)
        assert not p.tabs["kurzy"].isChecked() and p.tabs[part].isChecked()
        if part == "vysledky":
            assert sum(b.text().strip() == "Výroční zprávy" for b in seen(p, fp.button("").__class__)) == 5
        else:
            assert len(seen(p, StoryCard)) >= 3, part
    p.pick_part("kurzy")
    k = fp.PickDialog(p)
    assert len(k.findChildren(fp.QCheckBox)) > 70
    k.e.setText("husq")
    spin(lambda: len(k.findChildren(fp.QCheckBox)) == 1)
    assert "HUSQ-B.ST" in k.findChildren(fp.QCheckBox)[0].text()
    k.close()
    o = fp.OrderDialog(p)
    o.l.setCurrentRow(1)
    o.move_row(-1)
    assert o.value()[0][0] == "VOW3.DE" and len(o.value()) == n
    w.state.put("opt:home", None)
    w.go("home")
    assert seen(w.pages["home"], fp.QuoteCard)


def test_barvy_kurzu():
    from newsforge_app import finance_page as fp
    from newsforge_app import theme
    for k in theme.THEMES:
        theme.set_colors(theme.THEMES[k])
        up, down = fp.tone(1), fp.tone(-1)
        assert up.green() > up.red() and down.red() > down.green() + 60, k
    w.set_theme("dark")


def test_okoli():
    w.go("home")
    w.regroup()
    spin(lambda: w.near)
    s, place = next((s, p) for s, p in w.near if "Tišnov" in s.lead.title)
    assert place == "Tišnov"
    w.show_news("near")
    assert any(c.a.id == s.lead.id for c in cards("news")) and "Lomnice" in w.pages["news"].sub.text()
    w.state.put("opt:near", 3)
    w.changed_state({"opt:near"})
    spin(lambda: not w.near)
    w.state.put("opt:near", None)
    w.changed_state({"opt:near"})


if __name__ == "__main__":
    common.run(globals())
    app.processEvents()
    os._exit(0)
