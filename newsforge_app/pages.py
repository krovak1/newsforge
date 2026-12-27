"""Stránky: Domů, Zprávy, Sledované, Uložené, Zdroje, Cloud a přehled jedné události."""
import datetime
import threading
import webbrowser

from PyQt6.QtCore import Qt, QTimer
from PyQt6.QtGui import QColor, QPainter
from PyQt6.QtWidgets import (QCheckBox, QComboBox, QDialog, QFormLayout, QGridLayout, QHBoxLayout, QLineEdit, QListWidget, QListWidgetItem, QMessageBox,
                             QPushButton, QScrollArea, QSizePolicy, QVBoxLayout, QWidget)

from . import config, core, feeds, reputation, sync, theme, today, workers
from .widgets import Flow, Grid, QRectF, StoryCard, Wrap, badge, button, card, font, label, styled_menu, tool, wipe

VIEWS = [("big", "Velké karty", "image"), ("card", "Karty", "view-grid"), ("row", "Řádky", "view-list"), ("line", "Kompaktní", "view-compact")]
LOW = {"big": 290, "card": 226, "row": 340, "line": 5000}


class Page(QWidget):
    """Nadpis a posuvný obsah."""
    def __init__(self, app, title, sub=""):
        super().__init__()
        self.app = app
        self.v = QVBoxLayout(self)
        self.v.setContentsMargins(24, 8, 10, 0)
        self.v.setSpacing(11)
        self.head = QHBoxLayout()
        self.head.setSpacing(12)
        self.head.setContentsMargins(0, 0, 14, 0)
        self.h1 = label(title, "H1")
        self.sub = label(sub, "Muted")
        self.head.addWidget(self.h1)
        self.head.addWidget(self.sub, 0, Qt.AlignmentFlag.AlignBottom)
        self.head.addStretch()
        self.v.addLayout(self.head)
        self.sc = QScrollArea()
        self.sc.setWidgetResizable(True)
        self.sc.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.body = QWidget()
        self.sc.setWidget(self.body)
        self.b = QVBoxLayout(self.body)
        self.b.setContentsMargins(0, 0, 14, 20)
        self.b.setSpacing(12)
        self.v.addWidget(self.sc, 1)
        self.stale = True

    def shown(self):
        """Stránka se ukázala; překreslí se, jen když se od minula něco změnilo."""
        if self.stale:
            self.stale = False
            self.fill()

    def dirty(self):
        self.stale = True
        if self.isVisible():
            y = self.sc.verticalScrollBar().value()
            self.shown()
            QTimer.singleShot(0, lambda: self.sc.verticalScrollBar().setValue(y))

    def fill(self):
        pass

    def cards(self, sts, mode):
        out = []
        for s in sts:
            c = StoryCard(self.app, s, mode)
            c.opened.connect(self.app.open_article)
            c.more.connect(self.app.show_story)
            c.menu.connect(self.app.article_menu)
            c.saved.connect(self.app.toggle_save)
            out.append(c)
        return out

    def empty(self, text, *buttons):
        v = QVBoxLayout()
        v.setContentsMargins(30, 34, 30, 34)
        v.setSpacing(14)
        lb = label(text, "Muted", True)
        lb.setAlignment(Qt.AlignmentFlag.AlignCenter)
        v.addWidget(lb)
        if buttons:
            v.addLayout(Flow(None, *buttons))
        self.b.addWidget(card(v))


class Click(QWidget):
    """Oblast, na kterou se dá kliknout."""
    def __init__(self, lay, fn, name):
        super().__init__()
        self.fn = fn
        self.setLayout(lay)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setToolTip(name)
        self.setAccessibleName(name)
        self.setFocusPolicy(Qt.FocusPolicy.TabFocus)

    def mouseReleaseEvent(self, e):
        if e.button() == Qt.MouseButton.LeftButton and self.rect().contains(e.position().toPoint()):
            QTimer.singleShot(0, self.fn)

    def keyPressEvent(self, e):
        if e.key() in (Qt.Key.Key_Return, Qt.Key.Key_Enter, Qt.Key.Key_Space):
            QTimer.singleShot(0, self.fn)
        else:
            super().keyPressEvent(e)


class TodayStrip(QWidget):
    """Horní deska na Domů: datum a svátek, počasí, kurzy."""
    def __init__(self, app):
        super().__init__()
        self.app = app
        o = QVBoxLayout(self)
        o.setContentsMargins(0, 0, 0, 0)
        self.h = QHBoxLayout()
        self.h.setContentsMargins(20, 14, 20, 14)
        self.h.setSpacing(26)
        o.addWidget(card(self.h, "Deck"))
        self.fill()

    def fill(self):
        wipe(self.h)
        t = self.app.today
        day, cs, sk, tomorrow = t.lines()
        v = QVBoxLayout()
        v.setSpacing(3)
        v.addWidget(label(day[0].upper() + day[1:], "H2"))
        v.addWidget(label(f"Svátek má {cs}" + (f", na Slovensku {sk}" if sk and sk != cs else ""), "Muted"))
        v.addWidget(label(f"Zítra {tomorrow}", "Version"))
        self.h.addLayout(v)
        self.h.addStretch()
        if self.app.state.get("opt:weather", True):
            w = self.weather(self.app.weather.now(), self.app.weather.city)
            w.setContentsMargins(0, 0, 0, 0)
            self.h.addWidget(Click(w, lambda: self.app.go("weather"), "Otevřít počasí"))
            self.h.addStretch()
        r = t.d.get("r") or {}
        if r:
            v = QVBoxLayout()
            v.setSpacing(3)
            v.addWidget(label("KURZY ČNB", "Caption"))
            for k in ("EUR", "USD"):
                if k in r:
                    h = Flow(label(k, "Muted"), label(f"{r[k]:.2f} Kč".replace(".", ","), "H3"), stretch=False)
                    v.addLayout(h)
            self.h.addLayout(v)

    def weather(self, w, city):
        h = QHBoxLayout()
        h.setSpacing(16)
        if not self.app.state.get("opt:city"):
            h.addWidget(button("Vybrat město pro počasí", "pin", self.app.pick_city))
            return h
        if not w:
            h.addWidget(label("Počasí se teď nepodařilo načíst." if self.app.weather.d.get("err") else "Načítám počasí…", "Muted"))
            return h
        ic = label("")
        ic.setPixmap(theme.pixmap(w["icon"], theme.TINT.get(w["icon"], theme.T["muted"]), 44, 1.5))
        h.addWidget(ic)
        v = QVBoxLayout()
        v.setSpacing(1)
        v.addWidget(label(f"{w['t']} °C", "H2"))
        v.addWidget(label(f"{w['text']} · {city['name']}" if w["text"] else city["name"], "Muted"))
        al = self.app.weather.alerts()
        if al:
            from .weather_page import LEVEL
            a = label("⚠ " + (al[0]["event"] if len(al) == 1 else core.plural(len(al), "výstraha", "výstrahy", "výstrah")), "H3")
            a.setStyleSheet(f"color: {LEVEL.get(al[0]['level'], LEVEL[2])[0]}")
            v.addWidget(a)
        h.addLayout(v)
        for d in w.get("days", [])[1:4]:
            q = datetime.date.fromisoformat(d["d"])
            if q <= datetime.date.today():
                continue
            v = QVBoxLayout()
            v.setSpacing(2)
            a = label(today.DAYS[q.weekday()][:2], "Version")
            i = label("")
            i.setPixmap(theme.pixmap(d["icon"], theme.TINT.get(d["icon"], theme.T["muted"]), 22, 1.7))
            c = label(f"{d['hi']}° / {d['lo']}°", "Version")
            for x in (a, i, c):
                x.setAlignment(Qt.AlignmentFlag.AlignCenter)
                v.addWidget(x)
            h.addLayout(v)
        return h


class HomePage(Page):
    def __init__(self, app):
        super().__init__(app, "Domů")
        self.head.addWidget(button("Upravit Domů", "edit", self.edit))
        self.strip = self.market = None

    def fill_market(self):
        """Řada sledovaných kurzů; překreslí se sama, bez zbytku stránky."""
        if self.market is None:
            return
        from .finance_page import LOW as WIDTH
        from .finance_page import quotes
        try:
            wipe(self.market.layout())
            g = quotes(self, self.app.market.watch, "card")
            g.low, g.rows = WIDTH["card"], 1
            g.place()
            self.market.layout().addWidget(g)
        except RuntimeError:
            self.market = None

    def edit(self):
        d = LayoutDialog(self, "Upravit Domů", "opt:home", core.SECTIONS)
        if d.exec():
            self.app.state.put("opt:home", d.value())
            self.dirty()

    def section(self, title, ic, more=None):
        h = QHBoxLayout()
        h.setContentsMargins(0, 8, 0, 0)
        h.setSpacing(10)
        i = label("")
        i.setPixmap(theme.tile(ic, 24))
        h.addWidget(i)
        if more:
            b = QPushButton(title.replace("&", "&&") + "  ›")
            b.setObjectName("Link")
            b.setCursor(Qt.CursorShape.PointingHandCursor)
            b.clicked.connect(lambda _c=False: more())
            h.addWidget(b)
        else:
            h.addWidget(label(title, "H2"))
        h.addStretch()
        self.b.addLayout(h)

    def fill(self):
        wipe(self.b)
        app, st = self.app, self.app.state
        view = app.view("home")
        sts = app.stories
        self.strip = self.market = None
        lay = core.layout(st.get("opt:home"))
        if not sts:
            if app.busy:
                self.empty("Načítám zprávy ze všech zdrojů…")
            elif app.feeds.errors and not app.feeds.arts:
                self.empty("Zprávy se nepodařilo načíst. Zkontrolujte připojení k internetu.", button("Zkusit znovu", "update", lambda: app.refresh(True), "Primary"))
            else:
                self.empty("Tady se objeví přehled zpráv.", button("Načíst zprávy", "update", lambda: app.refresh(True), "Primary"), button("Vybrat zdroje", "list", lambda: app.go("src")))
        used = set()
        rows = {"big": 1, "card": 1, "row": 2, "line": 6}[view]
        n = {"big": 6, "card": 8, "row": 8, "line": 6}[view]

        def shelf(l, hero=False):
            if hero and view in ("row", "line"):        # ve výpisech je i hlavní zpráva řádek
                self.b.addWidget(Grid(self.cards(l, view), LOW[view]))
                used.update(s.lead.id for s in l)
                return
            c = self.cards(l[:1], "hero") + self.cards(l[1:], "row") if hero else self.cards(l[:n], view)
            self.b.addWidget(Grid(c, LOW[view], 0 if hero else rows, hero))
            used.update(s.lead.id for s in l[:n])

        for k, on in lay:
            if not on:
                continue
            if k == "today":
                self.strip = TodayStrip(app)
                self.b.addWidget(self.strip)
            elif k == "market":
                self.section("Burza", "ekonomika", lambda: app.go("finance"))
                self.market = QWidget()
                self.market.setLayout(QVBoxLayout())
                self.market.layout().setContentsMargins(0, 0, 0, 0)
                self.b.addWidget(self.market)
                self.fill_market()
            elif not sts:
                continue
            elif k == "top":
                l = core.top(sts, 7)
                shelf(l, True)
            elif k == "near":
                l = [s for s, _p in app.near if s.lead.id not in used][:n]
                if l:
                    self.section("Z okolí", "region", lambda: app.show_news("near"))
                    shelf(l)
                elif not st.get("opt:city"):
                    self.section("Z okolí", "region")
                    self.empty("Vyberte svou obec a uvidíte tu zprávy z okolí.", button("Vybrat obec", "pin", app.pick_city, "Primary"))
            elif k == "foryou":
                l = core.for_you([s for s in sts if s.lead.id not in used and not app.is_read(s.lead)], app.history(), app.now(), n)
                if l:
                    self.section("Pro vás", "home")
                    shelf(l)
            elif k == "latest":
                l = [s for s in sorted(sts, key=lambda s: -s.lead.ts) if s.lead.id not in used]
                self.section("Nejnovější", "news", lambda: app.show_news("", "new"))
                shelf(l)
            elif k == "topics":
                for t, _v in st.keys("topic"):
                    l = [s for s in sorted(sts, key=lambda s: -s.lead.ts) if any(core.matches(t, a) for a in s.items)]
                    if l:
                        self.section(t[0].upper() + t[1:], "star", lambda t=t: app.show_topic(t))
                        shelf(l)
            elif k.startswith("cat:"):
                c = k[4:]
                l = [s for s in sts if s.lead.cat == c]
                l = [s for s in l if s.lead.id not in used] or l
                if l:
                    self.section(core.CAT_NAME[c], c, lambda c=c: app.show_news(c))
                    shelf(l)
                elif c == "region" and app.feeds.arts:
                    self.section("Regiony", "region")
                    self.empty("Zprávy z vašeho kraje: zapněte si některý z místních zdrojů.", button("Vybrat region", "pin", lambda: app.show_sources("regiony")))
        self.b.addStretch()


class LayoutDialog(QDialog):
    """Pořadí a výběr částí karty Domů nebo Počasí, stejně jako v AudioForge."""
    def __init__(self, page, title, key, sections):
        super().__init__(page.window())
        self.sections, self.names = sections, {k: n for k, n, _on in sections}
        self.setWindowTitle(title)
        self.resize(420, min(560, 250 + 34 * len(sections)))
        v = QVBoxLayout(self)
        v.setContentsMargins(20, 18, 20, 18)
        v.setSpacing(12)
        v.addWidget(label("Zaškrtněte, co chcete na kartě vidět. Pořadí změníte tažením nebo šipkami. Platí i pro mobil.", "Muted", True))
        self.l = QListWidget()
        self.l.setDragDropMode(QListWidget.DragDropMode.InternalMove)
        v.addWidget(self.l, 1)
        self.put(core.layout(page.app.state.get(key), sections))
        v.addLayout(Flow(tool("up", "Posunout nahoru", lambda: self.move_row(-1)), button("Dolů", None, lambda: self.move_row(1)), button("Výchozí", "restore", lambda: self.put(core.layout(None, sections))),
                         None, button("Zrušit", None, self.reject), button("Uložit", "check", self.accept, "Primary"), stretch=False))

    def put(self, lay):
        self.l.clear()
        for k, on in lay:
            i = QListWidgetItem(self.names[k])
            i.setData(Qt.ItemDataRole.UserRole, k)
            i.setFlags(Qt.ItemFlag.ItemIsEnabled | Qt.ItemFlag.ItemIsSelectable | Qt.ItemFlag.ItemIsDragEnabled | Qt.ItemFlag.ItemIsUserCheckable)
            i.setCheckState(Qt.CheckState.Checked if on else Qt.CheckState.Unchecked)
            self.l.addItem(i)

    def move_row(self, d):
        r = self.l.currentRow()
        if 0 <= r and 0 <= r + d < self.l.count():
            i = self.l.takeItem(r)
            self.l.insertItem(r + d, i)
            self.l.setCurrentRow(r + d)

    def value(self):
        return [[self.l.item(i).data(Qt.ItemDataRole.UserRole), self.l.item(i).checkState() == Qt.CheckState.Checked] for i in range(self.l.count())]


class ListPage(Page):
    """Stránka se seznamem zpráv po částech."""
    STEP = 48
    key = "news"

    def __init__(self, *a):
        super().__init__(*a)
        self.limit = self.STEP

    def listing(self, sts):
        view = self.app.view(self.key)
        self.b.addWidget(Grid(self.cards(sts[:self.limit], view), LOW[view]))
        if len(sts) > self.limit:
            self.b.addLayout(Flow(None, button(f"Další zprávy ({len(sts) - self.limit})", None, self.next_part)))

    def next_part(self):
        self.limit += self.STEP
        self.dirty()

    def reset(self):
        self.limit = self.STEP
        self.stale = True
        self.sc.verticalScrollBar().setValue(0)


class NewsPage(ListPage):
    TITLE, ALL = "Zprávy", ""
    CHIPS = [("", "Všechno"), ("near", "Okolí"), *core.CATS]

    def __init__(self, app):
        super().__init__(app, self.TITLE)
        self.cat, self.src = self.ALL, ""
        w = QWidget()
        self.chips = Wrap()
        w.setLayout(self.chips)
        p = QSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Minimum)
        p.setHeightForWidth(True)
        w.setSizePolicy(p)
        self.chip = {}
        for k, n in self.CHIPS:
            b = QPushButton(n)
            b.setObjectName("Chip")
            b.setCheckable(True)
            b.setCursor(Qt.CursorShape.PointingHandCursor)
            b.clicked.connect(lambda _c=False, k=k: self.pick(k))
            self.chips.addWidget(b)
            self.chip[k] = b
        self.v.insertWidget(1, w)
        self.sort = QComboBox()
        self.sort.addItem("Nejdůležitější", "top")
        self.sort.addItem("Nejnovější", "new")
        self.sources = QComboBox()
        self.sources.setMinimumWidth(170)
        self.unread = QCheckBox("Jen nepřečtené")
        self.head.addWidget(self.unread)
        self.head.addWidget(self.sources)
        self.head.addWidget(self.sort)
        self.sort.activated.connect(lambda _i: self.again())
        self.sources.activated.connect(lambda _i: (setattr(self, "src", self.sources.currentData()), self.again()))
        self.unread.toggled.connect(lambda _x: self.again())

    def again(self):
        self.reset()
        self.shown()

    def pick(self, k):
        self.cat = k
        self.again()

    def feeds(self):
        return self.app.feeds.active()

    def open(self, cat="", sort=None, src=""):
        self.cat, self.src = cat, src
        if sort:
            self.sort.setCurrentIndex(self.sort.findData(sort))
        self.reset()

    def fill(self):
        wipe(self.b)
        app = self.app
        for k, b in self.chip.items():
            b.setChecked(k == self.cat)
        self.sources.blockSignals(True)
        self.sources.clear()
        self.sources.addItem("Všechny zdroje", "")
        for s in self.feeds():
            self.sources.addItem(s["name"], s["id"])
        i = self.sources.findData(self.src)
        self.src = self.src if i >= 0 else ""
        self.sources.setCurrentIndex(max(0, i))
        self.sources.blockSignals(False)
        if self.src:
            l = [core.Story([a]) for a in app.feeds.visible() if a.src == self.src]
        else:
            l = app.stories
        c = app.state.get("opt:city")
        self.sub.setText(f"{c['name']} a okolí {app.state.get('opt:near', 25)} km" if self.cat == "near" and c else "")
        if self.cat == "near":
            if not self.src:
                l = [s for s, _p in app.near]
        elif self.cat:
            l = [s for s in l if core.in_cat(s.lead, self.cat)]
        if self.unread.isChecked():
            l = [s for s in l if not app.is_read(s.lead)]
        if self.sort.currentData() == "new" or self.src:
            l = sorted(l, key=lambda s: -s.lead.ts)
        if l:
            self.listing(l)
        elif self.cat == "near":
            self.empty(f"Z okolí teď nic není. Okruh {app.state.get('opt:near', 25)} km zvětšíte v Nastavení." if c else "Vyberte svou obec a uvidíte zprávy z okolí.",
                       button("Vybrat obec", "pin", app.pick_city, "Primary") if not c else button("Nastavení", "settings", lambda: app.go("set")))
        elif self.cat == "region":
            self.empty("Místní zdroje jsou zatím vypnuté.", button("Vybrat region", "pin", lambda: app.show_sources("regiony"), "Primary"))
        else:
            self.empty("Načítám zprávy…" if app.busy else "Nic tu není. Zkuste jinou kategorii nebo zapněte víc zdrojů.")
        self.b.addStretch()


class SportPage(NewsPage):
    """Sport na jednom místě, rozdělený podle odvětví."""
    key, TITLE, ALL = "sport", "Sport", "sport"
    CHIPS = [("sport", "Všechen sport"), *(("sport:" + k, n) for k, n in core.SPORTS)]

    def feeds(self):
        have = {a.src for a in self.app.feeds.visible() if a.cat == "sport"}
        return [s for s in self.app.feeds.active() if s["id"] in have]

    def fill(self):
        super().fill()
        have = {core.sport_of(s.lead) for s in self.app.stories if s.lead.cat == "sport"}
        for k, b in self.chip.items():          # odvětví, o kterém teď nikdo nepíše, jen zabírá místo
            b.setVisible(k in ("sport", self.cat) or k[6:] in have)


class SearchPage(ListPage):
    key = "search"

    def __init__(self, app):
        super().__init__(app, "Hledání")
        self.q = ""
        self.follow = button("Sledovat toto téma", "plus", lambda: app.follow(self.q))
        self.head.addWidget(self.follow)

    def fill(self):
        wipe(self.b)
        l = core.search(self.q, self.app.feeds.visible())
        self.sub.setText(f"„{self.q}“ · {core.plural(len(l), 'zpráva', 'zprávy', 'zpráv')} za poslední tři dny")
        self.follow.setVisible(self.app.state.get("topic:" + self.q.strip()) is None)
        if l:
            self.listing([core.Story([a]) for a in l])
        else:
            self.empty("Nic jsem nenašel. Hledá se v titulcích a úvodech zpráv ze zapnutých zdrojů.")
        self.b.addStretch()


class TopicsPage(ListPage):
    key = "topics"

    def __init__(self, app):
        super().__init__(app, "Sledované", "témata, která vás zajímají")
        self.cur = ""
        self.edit = QLineEdit()
        self.edit.setPlaceholderText("Přidat téma, třeba Kometa Brno")
        self.edit.setMinimumWidth(240)
        self.edit.returnPressed.connect(self.add)
        self.head.addWidget(self.edit)
        self.head.addWidget(button("Sledovat", "plus", self.add))

    def add(self):
        t = " ".join(self.edit.text().split())
        if t:
            self.edit.clear()
            self.cur = t
            self.app.follow(t)
            self.again()

    def again(self):
        self.reset()
        self.shown()

    def fill(self):
        wipe(self.b)
        app = self.app
        ts = [t for t, _v in app.state.keys("topic")]
        if not ts:
            self.empty("Napište nahoře téma a uvidíte všechno, co o něm kdo napsal. Různé pády téhož slova pozná. Témata jsou společná s mobilem a mají i svou řadu na Domů.")
            return self.b.addStretch()
        if self.cur not in ts:
            self.cur = ts[0]
        w = QWidget()
        f = Wrap()
        w.setLayout(f)
        for t in ts:
            b = QPushButton(t.replace("&", "&&"))
            b.setObjectName("Chip")
            b.setCheckable(True)
            b.setChecked(t == self.cur)
            b.clicked.connect(lambda _c=False, t=t: (setattr(self, "cur", t), QTimer.singleShot(0, self.again)))
            f.addWidget(b)
        f.addWidget(button("Přestat sledovat", "x", self.drop, "Ghost"))
        self.b.addWidget(w)
        l = [core.Story([a]) for a in app.feeds.visible() if core.matches(self.cur, a)]
        if l:
            self.listing(l)
        else:
            self.empty(f"O tématu {self.cur} zatím nikdo nepsal. Jakmile se něco objeví, bude to tady.")
        return self.b.addStretch()

    def drop(self):
        t = self.cur
        self.app.state.put("topic:" + t, None)
        QTimer.singleShot(0, self.dirty)
        self.app.changed_state({"topic:" + t})


class SavedPage(ListPage):
    key = "saved"

    def __init__(self, app):
        super().__init__(app, "Uložené", "na později, společné s mobilem")

    def fill(self):
        wipe(self.b)
        l = []
        for _id, o in self.app.state.keys("save"):
            try:
                l.append(core.Story([core.Article.of(o)]))
            except (KeyError, TypeError, ValueError):
                continue
        if l:
            self.listing(l)
        else:
            self.empty("Zprávu si na později uložíte záložkou v rohu karty nebo pravým tlačítkem. Nezmizí, ani když ji web vyřadí z přehledu.")
        self.b.addStretch()


class StoryPage(ListPage):
    """Všichni, kdo píší o jedné události."""
    key = "story"

    def __init__(self, app):
        super().__init__(app, "Kdo o tom píše")
        self.s = None
        self.head.insertWidget(0, tool("left", "Zpět", app.back_from_story, 24))

    def show_story(self, s):
        self.s = s
        self.reset()

    def fill(self):
        wipe(self.b)
        if not self.s:
            return
        self.sub.setText(core.plural(len(self.s.sources), "zdroj", "zdroje", "zdrojů") + ", " + core.plural(len(self.s.items), "článek", "články", "článků"))
        view = self.app.view("story")
        l = sorted(self.s.items[1:], key=lambda a: -a.ts)
        if view == "line":
            l = [self.s.lead, *l]
        else:
            self.b.addWidget(Grid(self.cards([core.Story([self.s.lead])], "hero"), LOW["row"], hero=True))
        self.b.addWidget(Grid(self.cards([core.Story([a]) for a in l], view), LOW[view]))
        self.b.addStretch()


class Stars(QWidget):
    """Pět hvězdiček; kliknutím se zdroj ohodnotí po svém."""
    def __init__(self, n, why, fn):
        super().__init__()
        self.n, self.fn, self.own = n, fn, why == "Vaše hodnocení"
        self.setFixedSize(88, 26)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setToolTip(why + ". Kliknutím ohodnotíte po svém.")
        self.setAccessibleName((f"{reputation.text(n)} z 5 hvězdiček. " if n else "") + why)

    def mouseReleaseEvent(self, e):
        if e.button() == Qt.MouseButton.LeftButton:
            QTimer.singleShot(0, self.fn)

    def paintEvent(self, _e):
        p = QPainter(self)
        if self.n is None:
            p.setPen(QColor(theme.T["muted"]))
            p.setFont(font(self.font(), 11))
            p.drawText(self.rect(), Qt.AlignmentFlag.AlignCenter, "bez hodnocení")
            p.end()
            return
        col = "#ef4444" if self.n < 2 else theme.T["accent"] if self.own else "#f5b301"
        off, on = theme.pixmap("star", theme.mix(theme.T["muted"], theme.T["surface"], .5), 15, 1.6), theme.pixmap("star", col, 15, 1.6, True)
        for i in range(5):
            x = 2 + i * 17
            p.drawPixmap(x, 5, off)
            k = max(0., min(1., self.n - i))
            if k:
                p.save()
                p.setClipRect(QRectF(x, 0, 15 * k, 26))
                p.drawPixmap(x, 5, on)
                p.restore()
        p.end()


class SourceRow(QWidget):
    """Zdroj. mode: row, line (bez podrobností), card a big (dlaždice)."""
    def __init__(self, page, s, n, mode="row"):
        super().__init__()
        self.name, self.mode = s["name"], mode
        app = page.app
        tile = mode in ("card", "big")
        if tile:
            o = QVBoxLayout(self)
            o.setContentsMargins(14, 12, 12, 10)
            o.setSpacing(6)
            h, foot = QHBoxLayout(), QHBoxLayout()
            h.setContentsMargins(40, 0, 0, 0)
            foot.setSpacing(6)
            o.addLayout(h)
            self.setFixedHeight(94 if mode == "card" else 152)
        else:
            h = foot = QHBoxLayout(self)
            h.setContentsMargins(42 if mode == "row" else 32, 7 if mode == "row" else 1, 6, 7 if mode == "row" else 1)
        h.setSpacing(8)
        v = QVBoxLayout()
        v.setSpacing(1)
        a = label(s["name"], "H3")
        v.addWidget(a)
        err = app.feeds.error(s) if app.feeds.is_on(s) else ""
        self.info = label(err or ("česky" if s["lang"] == "cs" else "slovensky") + (f" · {core.plural(n, 'zpráva', 'zprávy', 'zpráv')}" if n else ""), "Muted")
        if app.feeds.poor(s):
            self.info.setText("skryto, má málo hvězdiček")
        if err:
            self.info.setStyleSheet(f"color: {theme.T['danger']}")
        v.addWidget(self.info)
        self.info.setVisible(mode != "line" or bool(err))
        if tile or mode == "line":              # dlouhé názvy se nesmí roztahovat
            for x in (a, self.info):
                x.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Preferred)
            a.setToolTip(s["name"])
        h.addLayout(v, 1)
        n5, why = app.feeds.rep.of(s)
        self.st = Stars(n5, why, lambda: styled_menu(app, app.rate_menu(s)).exec(self.st.mapToGlobal(self.st.rect().bottomLeft())))
        if mode == "big":
            o.addWidget(label(reputation.host(s["site"]) if s["site"] else "", "Muted"))
            w = label(why, "Version", True)
            w.setAlignment(Qt.AlignmentFlag.AlignTop)
            w.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Ignored)
            o.addWidget(w, 1)
        if tile:
            foot.addWidget(self.st)
            foot.addStretch()
            o.addLayout(foot)
        else:
            h.addWidget(self.st)
        if s["group"] == "vlastni":
            foot.addWidget(tool("trash", "Odebrat vlastní zdroj", lambda: page.remove(s), 18))
        if n:
            foot.addWidget(tool("news", "Ukázat zprávy z tohoto zdroje", lambda: app.show_news("", "new", s["id"]), 18))
        self.c = QCheckBox()
        self.c.setAccessibleName(s["name"])
        self.c.setToolTip("Brát zprávy z tohoto zdroje")
        self.c.setChecked(app.feeds.is_on(s))
        self.c.toggled.connect(lambda x: page.switch([s], x))
        h.addWidget(self.c, 0, Qt.AlignmentFlag.AlignTop if tile else Qt.AlignmentFlag.AlignVCenter)
        if not tile:
            self.setMinimumHeight(52 if mode == "row" else 32)

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        if self.mode in ("card", "big"):
            p.setPen(QColor(theme.T["border"]))
            p.setBrush(QColor(theme.T["surface2"]))
            p.drawRoundedRect(QRectF(self.rect()).adjusted(.5, .5, -.5, -.5), 12, 12)
            badge(p, QRectF(13, 13, 30, 30), self.name)
        else:
            d = 28 if self.mode == "row" else 20
            badge(p, QRectF(4, (self.height() - d) / 2, d, d), self.name)
        p.end()


class SourcesPage(Page):
    def __init__(self, app):
        super().__init__(app, "Zdroje")
        self.cols = 0
        self.lang = QComboBox()
        for k, n in (("", "Česko i Slovensko"), ("cs", "Jen české"), ("sk", "Jen slovenské")):
            self.lang.addItem(n, k)
        self.lang.activated.connect(lambda _i: self.dirty())
        self.find = QLineEdit()
        self.find.setPlaceholderText("Najít zdroj")
        self.find.setClearButtonEnabled(True)
        self.find.textChanged.connect(lambda _t: self.dirty())
        self.head.addWidget(self.find)
        self.head.addWidget(self.lang)
        self.head.addWidget(button("Přidat vlastní", "plus", self.add, "Primary"))
        self.jump = ""
        self.low = QComboBox()
        for k, n in ((0, "Všechny hvězdičky"), (2, "Aspoň 2 hvězdičky"), (3, "Aspoň 3 hvězdičky"), (4, "Aspoň 4 hvězdičky")):
            self.low.addItem(n, k)
        self.low.setToolTip("Zprávy ze zdrojů s menším počtem hvězdiček se nikde neukážou. Nehodnocené zdroje zůstanou.")
        self.low.activated.connect(lambda _i: (app.state.put("opt:stars", self.low.currentData()), app.changed_state({"opt:stars"}), QTimer.singleShot(0, self.dirty)))
        self.head.insertWidget(self.head.count() - 1, self.low)

    def fill(self):
        wipe(self.b)
        app = self.app
        self.low.setCurrentIndex(max(0, self.low.findData(app.state.get("opt:stars", 0))))
        self.b.addWidget(label("Hvězdičky říkají, jak médium dodržuje novinářské standardy. Nedává je NewsForge: vycházejí z MediaRatingu Nadačního fondu nezávislé žurnalistiky (nfnz.cz, licence ODC-BY), "
                               "jedna hvězdička patří webům ze seznamů dezinformačních webů NFNZ a konspiratori.sk. Slovenská média a odborné weby v MediaRatingu nejsou, proto jsou bez hodnocení. "
                               "Některá vydavatelství s metodikou nesouhlasí, takže kliknutím na hvězdičky můžete každý zdroj ohodnotit sami.", "Muted", True))
        n = {}
        for a in app.feeds.arts:
            n[a.src] = n.get(a.src, 0) + 1
        q, lang = core.fold(self.find.text()), self.lang.currentData()
        all_ = app.feeds.sources()
        self.sub.setText(f"zapnuto {len(app.feeds.active())} z {len(all_)}")
        target = None
        for g, title in core.GROUPS:
            l = [s for s in all_ if s["group"] == g and (not lang or s["lang"] == lang) and q in core.fold(s["name"])]
            if not l:
                continue
            v = QVBoxLayout()
            v.setContentsMargins(18, 12, 18, 12)
            v.setSpacing(6)
            v.addLayout(Flow(label(title, "H2"), None, button("Zapnout vše", None, lambda l=l: self.switch(l, True, True), "Ghost"),
                             button("Vypnout vše", None, lambda l=l: self.switch(l, False, True), "Ghost"), stretch=False))
            gr = QGridLayout()
            gr.setHorizontalSpacing(22)
            gr.setVerticalSpacing(2)
            view = app.view("src")
            cols = self.cols = self.columns()
            gr.setHorizontalSpacing(22 if view in ("row", "line") else 10)
            gr.setVerticalSpacing(2 if view == "row" else 0 if view == "line" else 10)
            for i, s in enumerate(l):
                gr.addWidget(SourceRow(self, s, n.get(s["id"], 0), view), i // cols, i % cols)
            for i in range(cols):
                gr.setColumnStretch(i, 1)
            v.addLayout(gr)
            c = card(v)
            self.b.addWidget(c)
            if g == self.jump:
                target = c
        self.b.addStretch()
        if target:
            self.jump = ""
            QTimer.singleShot(60, lambda: self.sc.verticalScrollBar().setValue(target.y()))

    def columns(self):
        return max(1, min(6, (self.width() - 70) // {"big": 330, "card": 236, "row": 390, "line": 330}[self.app.view("src")]))

    def resizeEvent(self, e):
        super().resizeEvent(e)
        if self.cols and self.isVisible() and self.columns() != self.cols:
            QTimer.singleShot(0, self.dirty)

    def switch(self, l, on, redraw=False):
        ks = set()
        for s in l:
            if self.app.feeds.is_on(s) != on:
                self.app.state.put("src:" + s["id"], on)
                ks.add("src:" + s["id"])
        self.sub.setText(f"zapnuto {len(self.app.feeds.active())} z {len(self.app.feeds.sources())}")
        if ks:
            self.app.changed_state(ks)
        if redraw:
            QTimer.singleShot(0, self.dirty)

    def remove(self, s):
        self.app.state.put("own:" + s["url"], None)
        self.app.changed_state({"own:"})
        QTimer.singleShot(0, self.dirty)

    def add(self):
        d = AddDialog(self.window())
        if d.exec() and d.found:
            u, n = d.found
            r, why = reputation.rate(reputation.host(u), self.app.feeds.rep.d)
            if r is not None and r < 2 and QMessageBox.question(self.window(), "Sporný zdroj", why + ".\n\nPřidat ho i tak?") != QMessageBox.StandardButton.Yes:
                return
            self.app.state.put("own:" + u, {"name": d.name.text().strip() or n, "cat": d.cat.currentData(), "lang": d.lang.currentData()})
            self.app.toast("Zdroj je přidaný, načítám zprávy.")
            self.app.changed_state({"own:"})
            self.dirty()


class AddDialog(QDialog):
    def __init__(self, parent):
        super().__init__(parent)
        self.setWindowTitle("Přidat vlastní zdroj")
        self.found = None
        v = QVBoxLayout(self)
        v.setContentsMargins(20, 18, 20, 18)
        v.setSpacing(12)
        v.addWidget(label("Vložte adresu webu nebo jeho RSS kanálu. Kanál na webu si NewsForge najde sám.", "Muted", True))
        self.url, self.name = QLineEdit(), QLineEdit()
        self.url.setPlaceholderText("https://")
        self.url.setMinimumWidth(380)
        self.cat, self.lang = QComboBox(), QComboBox()
        self.cat.addItem("Poznat podle článku", "")
        for k, n in core.CATS:
            self.cat.addItem(n, k)
        self.lang.addItem("čeština", "cs")
        self.lang.addItem("slovenština", "sk")
        f = QFormLayout()
        f.setVerticalSpacing(9)
        f.addRow("Adresa", self.url)
        f.addRow("Název", self.name)
        f.addRow("Kategorie", self.cat)
        f.addRow("Jazyk", self.lang)
        v.addLayout(f)
        self.msg = label("", "Muted", True)
        v.addWidget(self.msg)
        self.ok = button("Najít a přidat", "plus", self.go, "Primary")
        v.addLayout(Flow(None, button("Zrušit", None, self.reject), self.ok, stretch=False))

    def go(self):
        u = self.url.text().strip()
        if not u:
            return
        self.ok.setEnabled(False)
        self.msg.setText("Hledám RSS kanál…")

        def done(r):
            try:
                self.found = r
                self.accept()
            except RuntimeError:
                pass

        def fail(e):
            try:
                self.ok.setEnabled(True)
                self.msg.setText(feeds.net.reason(e))
            except RuntimeError:
                pass
        workers.run(lambda: feeds.discover(u), done, fail)


class CloudPage(Page):
    def __init__(self, app):
        super().__init__(app, "Cloud", "společná data počítače a mobilu")
        self.cancel = None

    def fill(self):
        wipe(self.b)
        app, sy = self.app, self.app.sync
        v = QVBoxLayout()
        v.setContentsMargins(20, 15, 20, 15)
        v.setSpacing(10)
        v.addWidget(label("Jedny zprávy na všech zařízeních", "H2"))
        v.addWidget(label("Připojte v počítači i v mobilu stejný cloud. Společné pak budou uložené a přečtené zprávy, sledovaná témata, výběr zdrojů i vlastní zdroje, skrytá slova a vzhled Domů. "
                          f"Všechno je ve složce {config.CLOUD_DIR}, na pCloudu i na OneDrivu stejné. Po čisté instalaci stačí cloud znovu připojit a všechno se samo vrátí.", "Muted", True))
        self.b.addWidget(card(v))
        tgt = sy.target()
        for s in sy.services.values():
            h = QHBoxLayout()
            h.setContentsMargins(20, 14, 20, 14)
            h.setSpacing(14)
            i = label("")
            i.setPixmap(theme.tile("cloud", 34))
            h.addWidget(i)
            t = QVBoxLayout()
            t.setSpacing(2)
            t.addWidget(label(s.title, "H3"))
            t.addWidget(label((f"Připojeno: {s.user or 'účet'}" + (", sem se synchronizuje" if s is tgt else "")) if s.logged() else "Přihlásíte se v prohlížeči, heslo NewsForge neuvidí.", "Muted"))
            h.addLayout(t, 1)
            if s.logged():
                h.addWidget(button("Odpojit", "x", lambda s=s: self.logout(s)))
            elif self.cancel:
                h.addWidget(button("Zrušit přihlašování", "x", self.cancel.set))
            else:
                h.addWidget(button("Připojit", "link", lambda s=s: self.login(s), "Primary"))
            self.b.addWidget(card(h))
        if any(s.logged() for s in sy.services.values()):
            v = QVBoxLayout()
            v.setContentsMargins(20, 15, 20, 15)
            v.setSpacing(10)
            c = QComboBox()
            c.setMinimumWidth(220)
            for k, n in [(s.id, s.title) for s in sy.services.values() if s.logged()] + [(sync.OFF, "Nesynchronizovat")]:
                c.addItem(n, k)
            c.setCurrentIndex(max(0, c.findData(tgt.id if tgt else sync.OFF)))
            c.activated.connect(lambda _i: (config.put("cloud", c.currentData()), app.sync_now(True)))
            f = QFormLayout()
            f.addRow("Výchozí cloud", c)
            v.addLayout(f)
            at = config.get("synced")
            v.addWidget(label("Poslední problém: " + sy.error if sy.error else f"Naposledy sladěno {datetime.datetime.fromtimestamp(at):%-d. %-m. %H:%M}" if at and not config.WIN
                              else f"Naposledy sladěno {datetime.datetime.fromtimestamp(at):%d.%m. %H:%M}" if at else "Ještě nesladěno.", "Muted", True))
            for n, mob, ts in sy.devices()[:8]:
                v.addWidget(label(f"{n} · {'mobil' if mob else 'počítač'}" + (f" · poslední změna {datetime.datetime.fromtimestamp(ts):%d.%m. %H:%M}" if ts else ""), "Muted"))
            v.addLayout(Flow(button("Sladit teď", "update", lambda: app.sync_now(True))))
            self.b.addWidget(card(v))
        self.b.addStretch()

    def login(self, s):
        self.cancel = threading.Event()
        ev = self.cancel
        QTimer.singleShot(0, self.dirty)

        def done(_r):
            self.cancel = None
            self.app.toast(f"{s.title} je připojený.")
            self.app.sync_now(True)
            self.dirty()

        def fail(e):
            self.cancel = None
            self.dirty()
            if str(e):
                QMessageBox.warning(self, s.title, str(e))
        workers.run(lambda: s.login(lambda u: self.app.call.emit(lambda: webbrowser.open(u)), ev), done, fail)

    def logout(self, s):
        s.logout()
        QTimer.singleShot(0, self.dirty)
