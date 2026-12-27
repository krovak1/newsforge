"""Hlavní okno NewsForge."""
import os
import sys
import time
import webbrowser

from PyQt6.QtCore import QEvent, QLibraryInfo, QPoint, QSize, Qt, QTimer, QTranslator, pyqtSignal
from PyQt6.QtGui import QGuiApplication, QKeySequence, QShortcut
from PyQt6.QtNetwork import QLocalServer, QLocalSocket
from PyQt6.QtWidgets import (QAbstractButton, QApplication, QHBoxLayout, QLineEdit, QMainWindow, QProgressBar, QPushButton, QStackedWidget, QStyleFactory, QSystemTrayIcon,
                             QVBoxLayout, QWidget)

from . import config, core, demo, feeds, market, net, reputation, state, sync, theme, today, weather, workers
from .finance_page import FinancePage
from .mini import Mini
from .pages import VIEWS, CloudPage, HomePage, NewsPage, SavedPage, SearchPage, SourcesPage, SportPage, StoryPage, TopicsPage
from .settings_page import CityDialog, SettingsPage
from .weather_page import WeatherPage
from .widgets import IMAGES, Toast, button, label, styled_menu, tool

NAV = (("home", "Domů", "home", HomePage), ("news", "Zprávy", "news", NewsPage), ("sport", "Sport", "sport", SportPage), ("weather", "Počasí", "partly", WeatherPage), ("finance", "Finance", "ekonomika", FinancePage), ("topics", "Sledované", "star", TopicsPage), ("saved", "Uložené", "bookmark", SavedPage),
       ("src", "Zdroje", "list", SourcesPage), ("cloud", "Cloud", "cloud", CloudPage), ("set", "Nastavení", "settings", SettingsPage))


VIEWED = ("home", "news", "sport", "weather", "finance", "topics", "saved", "src", "search", "story")        # karty, kterým jde měnit vzhled


class MainWindow(QMainWindow):
    call = pyqtSignal(object)           # spustí funkci v hlavním vlákně
    progress = pyqtSignal(int, int)

    def __init__(self, demo_mode=False):
        super().__init__()
        self.call.connect(lambda f: f())
        self.demo = demo_mode
        self.state = state.State()
        self.feeds = feeds.Feeds(self.state)
        if demo_mode:
            demo.load(self.feeds, self.state)
        self.sync = sync.Sync(self.state)
        self.today = today.Today()
        self.weather = weather.Weather(self.state)
        self.market = market.Market(self.state)
        self.firms = market.Company()
        if demo_mode:
            demo.sky(self.weather)
            demo.stocks(self.market, self.today, self.firms)
        self.stories, self.busy, self.gen, self.really, self.back = [], False, 0, False, "home"
        self.names, self.rates, self.near = {}, {}, []
        self.setWindowTitle(config.APP)
        self.setWindowIcon(theme.app_icon())
        self.setStyle(QStyleFactory.create("Fusion"))       # jen vlastní okno, systémové dialogy KDE zůstanou, jak jsou
        root = QWidget()
        root.setObjectName("Root")
        self.setCentralWidget(root)
        h = QHBoxLayout(root)
        h.setContentsMargins(0, 0, 0, 0)
        h.setSpacing(0)
        h.addWidget(self._sidebar())
        r = QVBoxLayout()
        r.setSpacing(0)
        r.addWidget(self._topbar())
        self.stack = QStackedWidget()
        r.addWidget(self.stack, 1)
        h.addLayout(r, 1)
        self.pages = {k: cls(self) for k, _n, _i, cls in NAV}
        self.pages["search"], self.pages["story"] = SearchPage(self), StoryPage(self)
        for p in self.pages.values():
            self.stack.addWidget(p)
        self._toast = Toast(root)
        self.mini = None
        self.tray = None
        self.set_theme(self.state.get("pc:theme", "dark"))
        IMAGES.on = self.state.get("pc:images", True)
        self.state.changed = self._state_changed
        for i, (k, *_x) in enumerate(NAV, 1):
            QShortcut(QKeySequence(f"Ctrl+{i % 10}"), self).activated.connect(lambda k=k: self.go(k))
        for keys, fn in (("F5", lambda: self.refresh(True)), ("Ctrl+R", lambda: self.refresh(True)), ("Ctrl+F", self.search.setFocus), ("Ctrl+Q", self.quit), ("Escape", self.escape)):
            QShortcut(QKeySequence(keys), self).activated.connect(fn)
        g = config.get("geometry")
        self.resize(*(max(a, b) for a, b in zip((880, 600), g)) if len(g) == 2 and all(isinstance(x, int) for x in g) else (1240, 860))
        self.setMinimumSize(760, 520)
        self.set_tray(config.get("tray"))
        self.go("home")
        self.regroup()
        self.progress.connect(self._progress)
        self.sync_t = QTimer(self)              # po změně chvíli počkat, ať se neposílá každé kliknutí zvlášť
        self.sync_t.setSingleShot(True)
        self.sync_t.timeout.connect(self.sync_now)
        self.tick = QTimer(self)
        self.tick.timeout.connect(self.minute)
        self.tick.start(60_000)
        if not demo_mode:
            QTimer.singleShot(300, self.minute)
            QTimer.singleShot(2500, self.sync_now)
            QTimer.singleShot(8000, self.check_version)
        workers.run(IMAGES.clean, pool="images")
        if config.get("mini"):
            self.set_mini(True)

    # --- stavba okna
    def _sidebar(self):
        side = QWidget()
        side.setObjectName("Sidebar")
        side.setAttribute(Qt.WidgetAttribute.WA_StyledBackground)
        side.setFixedWidth(212)
        sv = QVBoxLayout(side)
        sv.setContentsMargins(13, 18, 13, 12)
        sv.setSpacing(2)
        b = QHBoxLayout()
        lg = label("")
        lg.setPixmap(theme.app_pixmap(38))
        b.addWidget(lg)
        b.addSpacing(6)
        c = QVBoxLayout()
        c.setSpacing(0)
        c.addWidget(label(config.APP, "Brand"))
        c.addWidget(label("Česko a Slovensko", "BrandSub"))
        b.addLayout(c)
        b.addStretch()
        sv.addLayout(b)
        sv.addSpacing(14)
        self.nav = {}
        for i, (k, n, ic, _c) in enumerate(NAV, 1):
            if k == "set":
                sv.addStretch()
            w = QPushButton("  " + n)
            w.setObjectName("Nav")
            w.setCheckable(True)
            w.setIconSize(QSize(25, 25))
            w.setCursor(Qt.CursorShape.PointingHandCursor)
            w.setToolTip(f"{n}  (Ctrl+{i % 10})")
            w.clicked.connect(lambda _c=False, k=k: self.go(k))
            w.ic = ic
            sv.addWidget(w)
            self.nav[k] = w
        self.ver = label(f"v{config.VERSION} {config.CHANNEL}".strip(), "Version")
        sv.addWidget(self.ver)
        self.newer = button("Nová verze", "update", lambda: webbrowser.open(config.URL + "/releases/latest"), "Ghost")
        self.newer.hide()
        sv.addWidget(self.newer)
        return side

    def _topbar(self):
        w = QWidget()
        v = QVBoxLayout(w)
        v.setContentsMargins(24, 14, 24, 4)
        v.setSpacing(6)
        h = QHBoxLayout()
        h.setSpacing(8)
        self.search = QLineEdit()
        self.search.setPlaceholderText("Hledat ve zprávách")
        self.search.setClearButtonEnabled(True)
        self.search.setMaximumWidth(460)
        self.search.setMinimumHeight(36)
        self.search.addAction(theme.tinted("search"), QLineEdit.ActionPosition.LeadingPosition)
        self.find_t = QTimer(self)
        self.find_t.setSingleShot(True)
        self.find_t.timeout.connect(self.do_search)
        self.search.textChanged.connect(lambda _t: self.find_t.start(280))
        self.search.returnPressed.connect(self.do_search)
        h.addWidget(self.search, 1)
        h.addStretch()
        self.when = label("", "Muted")
        h.addWidget(self.when)
        self.view_b = tool("view-grid", "Vzhled zpráv", self.view_menu, 21)
        h.addWidget(self.view_b)
        self.ref_b = tool("update", "Načíst nové zprávy (F5)", lambda: self.refresh(True), 21)
        h.addWidget(self.ref_b)
        v.addLayout(h)
        self.bar = QProgressBar()
        self.bar.setFixedHeight(3)
        self.bar.setTextVisible(False)
        p = self.bar.sizePolicy()
        p.setRetainSizeWhenHidden(True)
        self.bar.setSizePolicy(p)
        self.bar.hide()
        v.addWidget(self.bar)
        return w

    # --- vzhled
    def set_theme(self, k):
        k = k if k in theme.THEMES else "dark"
        theme.set_colors(theme.THEMES[k])
        self.setStyleSheet(theme.stylesheet())
        for w in self.nav.values():
            w.setIcon(theme.QIcon(theme.tile(w.ic, 25)))
        for b in self.findChildren(QAbstractButton):
            ic = getattr(b, "ic", None)
            if ic and b.objectName() != "Nav":
                b.setIcon(theme.icon(ic, theme.on_accent()) if b.objectName() == "Primary" else theme.icon(ic, "#ffffff") if b.objectName() == "Danger" else theme.tinted(ic, getattr(b, "sz", 20)))
        for p in self.pages.values():
            p.stale = True
        cur = self.stack.currentWidget()
        if cur and cur is not self.pages["set"] and cur.isVisible():
            cur.dirty()
        if self.mini:
            self.mini.fill()

    def view_menu(self):
        page = self.current()
        cur = self.view(page)

        def pick(k):
            self.state.put("opt:view." + page, k)
            self.changed_state({"opt:view." + page})

        def everywhere():
            for p in VIEWED:
                self.state.put("opt:view." + p, cur)
            self.state.put("opt:view", cur)
            self.changed_state({"opt:view"})
            self.toast("Všechny karty mají stejný vzhled.")
        m = styled_menu(self, [(ic if k != cur else "check", n, lambda k=k: pick(k)) for k, n, ic in VIEWS] + [None, ("view-grid", "Použít na všech kartách", everywhere)])
        # zarovnat k pravému okraji tlačítka, ať nabídka nevyčnívá z okna
        m.exec(self.view_b.mapToGlobal(QPoint(self.view_b.width() - m.sizeHint().width(), self.view_b.height() + 2)))

    def view(self, page):
        return core.view_of(self.state.get, page)

    def go(self, k):
        self.view_b.setVisible(k in VIEWED)
        for q, b in self.nav.items():
            b.setChecked(q == k)
        self.stack.setCurrentWidget(self.pages[k])
        self.pages[k].shown()

    def current(self):
        return next(k for k, p in self.pages.items() if p is self.stack.currentWidget())

    def escape(self):
        if self.current() == "story":
            self.back_from_story()
        elif self.search.text():
            self.search.clear()

    def toast(self, s):
        self._toast.show_text(s)

    # --- co ukázat
    def show_news(self, cat="", sort=None, src=""):
        k = "sport" if cat.startswith("sport") else "news"
        self.pages[k].open(cat, sort, src)
        self.go(k)

    def show_sources(self, group):
        self.pages["src"].jump = group
        self.pages["src"].stale = True
        self.go("src")

    def show_topic(self, t):
        self.pages["topics"].cur = t
        self.pages["topics"].reset()
        self.go("topics")

    def show_story(self, s):
        c = self.current()
        self.back = c if c != "story" else self.back
        self.pages["story"].show_story(s)
        self.view_b.setVisible(True)
        self.stack.setCurrentWidget(self.pages["story"])
        self.pages["story"].shown()

    def back_from_story(self):
        self.go(self.back)

    def do_search(self):
        self.find_t.stop()
        q = self.search.text().strip()
        p = self.pages["search"]
        if len(q) < 2:
            if self.current() == "search":
                self.go(self.back if self.back != "search" else "home")
            return
        if self.current() not in ("search", "story"):
            self.back = self.current()
        if q != p.q or self.current() != "search":
            p.q = q
            p.reset()
            self.view_b.setVisible(True)
            self.stack.setCurrentWidget(p)
            p.shown()

    def follow(self, t):
        t = " ".join(t.split())
        if t:
            self.state.put("topic:" + t, True)
            self.toast(f"Sledujete téma {t}.")
            self.changed_state({"topic:" + t})

    # --- zprávy
    @staticmethod
    def now():
        return int(time.time() * 1000)

    def source_name(self, sid):
        if sid not in self.names:
            self.names = {k: s["name"] for k, s in self.feeds.by_id().items()}
        return self.names.get(sid, sid.removeprefix("own-"))

    def stars(self, sid):
        """Hvězdičky zdroje jako text, prázdné bez hodnocení."""
        if sid not in self.rates:
            self.rates = {k: reputation.text(self.feeds.rep.of(s)[0]) for k, s in self.feeds.by_id().items()}
        return self.rates.get(sid, "")

    def rate(self, s, n):
        self.state.put("star:" + s["id"], n)
        self.toast(f"{s['name']} má od vás {core.plural(n, 'hvězdičku', 'hvězdičky', 'hvězdiček')}." if n else f"{s['name']} má zase veřejné hodnocení.")
        self.changed_state({"star:" + s["id"]})
        QTimer.singleShot(0, self.pages["src"].dirty)

    def rate_menu(self, s):
        own = self.state.get("star:" + s["id"])
        return [("check" if own == n else "star", core.plural(n, "hvězdička", "hvězdičky", "hvězdiček"), lambda n=n: self.rate(s, n)) for n in (5, 4, 3, 2, 1)] \
            + ([None, ("restore", "Zpět na veřejné hodnocení", lambda: self.rate(s, None))] if own else [])

    def is_read(self, a):
        return self.state.get("read:" + a.id) is not None

    def is_saved(self, a):
        return self.state.get("save:" + a.id) is not None

    def history(self):
        return [v for _i, v in self.state.keys("read")[:300] if len(v) == 3 and all(isinstance(x, str) for x in v)]

    def mark_read(self, a):
        self.state.put("read:" + a.id, [a.title, a.cat, a.src])

    def open_article(self, a):
        self.mark_read(a)
        if not a.link.lower().startswith(("http://", "https://")):
            return
        if not self.demo:
            webbrowser.open(a.link)

    def toggle_save(self, a):
        on = not self.is_saved(a)
        self.state.put("save:" + a.id, a.json() if on else None)
        self.toast("Uloženo na později." if on else "Odebráno z uložených.")
        self.pages["saved"].stale = True
        if self.current() == "saved":
            QTimer.singleShot(0, self.pages["saved"].dirty)

    def article_menu(self, s, pos):
        a = s.lead
        n = self.source_name(a.src)
        src = self.feeds.by_id().get(a.src)
        m = [("external", "Otevřít článek", lambda: self.open_article(a))]
        if len(s.items) > 1:
            m.append(("list", "Kdo o tom píše (" + core.plural(len(s.sources), "zdroj", "zdroje", "zdrojů") + ")", lambda: self.show_story(s)))
        m += [("bookmark", "Odebrat z uložených" if self.is_saved(a) else "Uložit na později", lambda: self.toggle_save(a)),
              ("link", "Zkopírovat odkaz", lambda: (QGuiApplication.clipboard().setText(a.link), self.toast("Odkaz je ve schránce."))),
              ("check", "Označit jako přečtené", lambda: self.mark_read(a)), None]
        if src:
            m += [("news", f"Jen zprávy z {n}", lambda: self.show_news("", "new", a.src)), ("star", "Ohodnotit zdroj", self.rate_menu(src)), ("mute", f"Vypnout zdroj {n}", lambda: self.source_off(src))]
        styled_menu(self, m).exec(pos)

    def source_off(self, s):
        self.state.put("src:" + s["id"], False)
        self.toast(f"{s['name']} se už nebude ukazovat. Zapnete ho zpátky ve Zdrojích.")
        self.changed_state({"src:" + s["id"]})

    def regroup(self):
        """Spojí stejné zprávy mimo hlavní vlákno a překreslí stránky."""
        self.gen += 1
        gen, arts, order, now = self.gen, self.feeds.visible(), self.feeds.order(), self.now()
        one = not self.state.get("opt:group", True)

        def job():
            l = sorted((core._rank(core.Story([a]), order, now) for a in arts), key=lambda s: (-s.score, -s.lead.ts)) if one else core.stories(arts, order, now)
            return l, self.feeds.near(l)

        def done(l):
            if gen != self.gen:         # mezitím se něco změnilo
                return
            self.stories, self.near = l
            for k, p in self.pages.items():
                if k in ("home", "news", "sport", "topics", "search", "src"):
                    p.dirty() if k != "src" else setattr(p, "stale", True)
            if self.mini:
                self.mini.fill()
            self.minute_label()
            self.notify()
        workers.run(job, done, lambda e: self.toast(f"Zprávy se nepodařilo připravit: {e}"), pool="group")

    def refresh(self, force=False):
        if self.busy or self.demo:
            return
        self.busy = True
        if force:
            self.stocks(True)
        self.bar.setRange(0, 0)
        self.bar.show()
        self.ref_b.setEnabled(False)
        if not self.stories:
            self.pages["home"].dirty()

        def job():
            t = self.today.update()
            self.weather.update()
            if self.feeds.rep.due():
                self.feeds.rep.update()
            n = self.feeds.refresh(lambda a, b: self.progress.emit(a, b), force and not self.feeds.arts)
            return n, t

        def done(r):
            self.end_refresh()
            if force:
                n = r[0]
                self.toast(core.plural(n, "nová zpráva", "nové zprávy", "nových zpráv") if n else "Zprávy se nepodařilo načíst, zkontrolujte připojení." if self.feeds.errors and not self.feeds.arts
                           else "Nic nového.")
            self.rates = {}
            self.regroup()
            self.warn()

        def fail(e):
            self.end_refresh()
            self.toast(f"Zprávy se nepodařilo načíst: {net.reason(e)}")
        workers.run(job, done, fail, pool="feeds")

    def end_refresh(self):
        self.busy = False
        self.bar.hide()
        self.ref_b.setEnabled(True)

    def _progress(self, a, b):
        self.bar.setRange(0, b)
        self.bar.setValue(a)

    def minute(self):
        """Každou minutu: je čas načíst nové zprávy nebo sladit cloud?"""
        m = self.state.get("opt:minutes", 20)
        if not self.feeds.arts or m and self.now() - self.feeds.last > m * 60_000:
            self.refresh()
        elif not self.demo:
            self.sky()
        if self.pages["weather"].isVisible():
            self.pages["weather"].load()
        self.stocks()
        if self.sync.due(300):
            self.sync_now()
        self.minute_label()

    def stocks(self, force=False):
        """Nové kurzy: na kartě Finance všechny, jinak jen sledované."""
        if self.demo:
            return
        if self.pages["finance"].isVisible():
            return self.pages["finance"].load(force)
        workers.run(lambda: self.market.update(False, force), lambda ch: self.market_changed() if ch else None, pool="market")

    def market_changed(self):
        self.pages["finance"].dirty()
        self.pages["home"].fill_market()

    def watch_stock(self, sym, name):
        on = self.market.toggle(sym, name)
        self.toast(f"{name}: sledujete." if on else f"{name}: už nesledujete.")
        self.changed_state({"opt:stocks"})
        if on:
            self.stocks()

    def sky(self):
        """Nové počasí a výstrahy, když je na ně čas."""
        def done(ch):
            if ch:
                self.pages["home"].dirty()
                self.pages["weather"].dirty_page()
                self.warn()
        workers.run(self.weather.update, done, pool="weather")

    def warn(self):
        """Oznámí novou výstrahu ČHMÚ a mlhu, ledovku nebo sníh z předpovědi. Každou jednou."""
        if self.demo or not (self.tray and self.tray.isVisible()):
            return
        done = config.get("notified")
        for r in self.weather.risks():
            k = f"risk {r['kind']} {weather.local(r['from'])[0]}"
            if k not in done:
                done = (done + [k])[-400:]
                config.put("notified", done)
                self.note = None
                self.tray.showMessage(weather.RISK[r["kind"]], weather.risk_text(r, self.now()), theme.app_icon(), 12_000)
        for a in self.weather.alerts() if self.state.get("pc:warn", True) else ():
            k = f"cap {a['event']} {a['to']}"
            if a["level"] >= 3 and k not in done:
                config.put("notified", (done + [k])[-400:])
                self.note = None
                self.tray.showMessage(a["event"], a["text"], theme.app_icon(), 15_000)
                return

    def minute_label(self):
        self.when.setText("Načteno " + core.ago(self.feeds.last, self.now()) if self.feeds.last else "")

    def notify(self):
        """Oznámí událost, o které během krátké doby začalo psát hodně zdrojů. Každou jednou."""
        if not self.state.get("pc:notify", True) or self.demo:
            return
        done = config.get("notified")
        now = self.now()
        for s in self.stories[:6]:
            ids = [a.id for a in s.items]
            if len(s.sources) >= 5 and now - min(a.ts for a in s.items) < 3 * core.HOUR and not set(ids) & set(done):
                config.put("notified", (done + ids)[-400:])
                if self.tray and self.tray.isVisible() and not self.isActiveWindow() and self.feeds.last and not self.is_read(s.lead):
                    self.note = s
                    self.tray.showMessage(s.lead.title, "Píše o tom " + core.plural(len(s.sources), "zdroj", "zdroje", "zdrojů"), theme.app_icon(), 10_000)
                return

    # --- společný stav
    def _state_changed(self):
        if hasattr(self, "sync_t"):
            self.sync_t.start(15_000)

    def changed_state(self, ks):
        """Něco se změnilo tady nebo na jiném zařízení: překreslit, co se toho týká."""
        kinds = {k.split(":")[0] for k in ks}
        if kinds & {"own", "star"}:
            self.names, self.rates = {}, {}
        if "pc:images" in ks:
            IMAGES.on = self.state.get("pc:images", True)
            IMAGES.mem.clear()
        if "opt:map" in ks:
            self.pages["weather"].set_map()
        if ks & {"opt:stocks", "opt:fin"}:
            self.market_changed()
        if "opt:sky" in ks:
            self.pages["weather"].dirty_page()
        for k in ks:
            if k.startswith("opt:view"):
                for p in VIEWED if k == "opt:view" else (k[9:],):
                    if p in self.pages:
                        self.pages[p].dirty()
        if "opt:city" in ks:                # krajské zdroje podle nového města
            self.new_src = True
            QTimer.singleShot(1500, self._load_new)
        if ks & {"opt:city", "opt:near"}:
            self.pages["src"].dirty()
            self.regroup()
        if ks & {"opt:city", "opt:wsrc"}:
            self.pages["weather"].dirty()
            if not self.demo:
                self.sky()
        if kinds & {"src", "own", "mute", "star"} or ks & {"opt:lang", "opt:group", "opt:stars"}:
            have = {a.src for a in self.feeds.arts}
            if kinds & {"src", "own"} and any(s["id"] not in have for s in self.feeds.active()):
                self.new_src = True
                QTimer.singleShot(1500, self._load_new)
            self.regroup()
        if kinds & {"topic"} or ks & {"opt:home", "opt:weather", "opt:city", "opt:wsrc", "pc:images"}:
            for k in ("home", "news", "sport", "topics", "saved", "search"):
                self.pages[k].dirty()

    def _load_new(self):
        if getattr(self, "new_src", False) and not self.busy:
            self.new_src = False
            self.refresh()

    def sync_now(self, loud=False):
        if self.sync.target() is None:
            self.pages["cloud"].dirty()
            return

        def done(diff):
            if diff:
                if "pc:theme" in diff:
                    self.set_theme(self.state.get("pc:theme", "dark"))
                self.changed_state(diff)
                if any(k.startswith("save:") for k in diff):
                    self.pages["saved"].dirty()
                if not self.pages["set"].isVisible():
                    self.pages["set"].stale = True
                self.stack.currentWidget().update()
            if loud:
                self.toast("Sladěno s cloudem.")
            self.pages["cloud"].dirty()

        def fail(e):
            if loud:
                self.toast(str(e))
            self.pages["cloud"].dirty()
        workers.run(self.sync.run, done, fail, pool="sync")

    def changeEvent(self, e):
        super().changeEvent(e)
        if e.type() == QEvent.Type.ActivationChange and self.isActiveWindow() and hasattr(self, "sync_t") and self.sync.due(60):
            self.sync_now()             # třeba se mezitím něco změnilo v mobilu

    def check_version(self):
        def job():
            return str(net.fetch_json(f"https://api.github.com/repos/{config.REPO}/releases/latest", limit=500_000).get("tag_name", "")).lstrip("v")

        def done(v):
            try:
                if tuple(map(int, v.split("."))) > tuple(map(int, config.VERSION.split("."))):
                    self.newer.setText(f" Nová verze {v}")
                    self.newer.show()
            except ValueError:
                pass
        workers.run(job, done)

    def pick_city(self):
        d = CityDialog(self)
        if d.exec() and d.city:
            self.state.put("opt:city", d.city)
            self.changed_state({"opt:city"})
            self.pages["set"].dirty()

    # --- oznamovací oblast a okénko
    def set_tray(self, on):
        config.put("tray", bool(on))
        if not QSystemTrayIcon.isSystemTrayAvailable():
            return
        if self.tray is None:
            self.tray = QSystemTrayIcon(theme.app_icon(), self)
            self.tray.setToolTip(config.APP)
            self.tray.activated.connect(lambda r: self.toggle() if r == QSystemTrayIcon.ActivationReason.Trigger else None)
            self.tray.messageClicked.connect(lambda: self.open_article(self.note.lead) if getattr(self, "note", None) else self.bring())
            self.tray_menu = styled_menu(self, [("window" if "window" in theme.ICONS else "home", "Otevřít NewsForge", self.bring), ("update", "Načíst nové zprávy", self.refresh),
                                                ("view-list", "Okénko se zprávami", lambda: self.set_mini(not config.get("mini"))), None, ("power", "Ukončit", self.quit)])
            self.tray_menu.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose, False)
            self.tray.setContextMenu(self.tray_menu)
            self.tray.show()

    def set_mini(self, on):
        config.put("mini", bool(on))
        if on and self.mini is None:
            self.mini = Mini(self)
            self.mini.fill()
            self.mini.show()
        elif not on and self.mini:
            self.mini.close()
            self.mini.deleteLater()
            self.mini = None
        if not self.pages["set"].isVisible():
            self.pages["set"].stale = True

    def toggle(self):
        self.hide() if self.isActiveWindow() else self.bring()

    def bring(self):
        self.show()
        if self.isMinimized():
            self.showNormal()
        self.raise_()
        self.activateWindow()

    def quit(self):
        self.really = True
        self.close()

    def closeEvent(self, e):
        if not self.isMaximized():
            config.put("geometry", [self.width(), self.height()])
        if config.get("tray") and self.tray and not self.really:
            e.ignore()
            self.hide()
            return
        self.feeds.cancel.set()
        if self.mini:
            self.mini.close()
        if self.tray:
            self.tray.hide()
        if self.state.dirty and self.sync.target() is not None:
            workers.run(self.sync.run, pool="sync")         # poslední změny ještě poslat
        e.accept()
        QApplication.instance().quit()


def selftest(win):
    """Projde všechny stránky, motivy a vzhledy s ukázkovými zprávami; použije se při zkoušce balíčků."""
    app = QApplication.instance()
    bad, hook = [], sys.excepthook
    sys.excepthook = lambda *a: (bad.append(a[1]), hook(*a))
    end = time.monotonic() + 20
    while not win.stories and time.monotonic() < end:
        app.processEvents()
        time.sleep(.01)
    assert win.stories, "žádné zprávy"
    for t in theme.THEMES:
        win.set_theme(t)
        for k in (k for k, *_x in NAV):
            win.go(k)
            app.processEvents()
    for k, _n, _i in VIEWS:
        for p in VIEWED[:8]:
            win.state.put("opt:view." + p, k)
            win.go(p)
            win.changed_state({"opt:view." + p})
            app.processEvents()
            assert not win.grab().isNull()
    win.show_story(win.stories[0])
    win.search.setText("sníh")
    win.do_search()
    app.processEvents()
    assert not bad, f"chyba při kreslení: {bad[0]}"
    import ssl
    ssl.create_default_context()
    log = os.environ.get("NEWSFORGE_SELFTEST_LOG")
    text = f"selftest OK: NewsForge {config.VERSION}, {len(win.stories)} událostí, {len(win.feeds.builtin)} zdrojů\n"
    if log:
        with open(log, "a", encoding="utf-8") as f:
            f.write(text)
    elif sys.stdout:
        sys.stdout.write(text)
    win.quit()
    return 0


def main(args):
    net.setup_tls()
    if config.WIN:
        import ctypes
        ctypes.windll.shell32.SetCurrentProcessExplicitAppUserModelID("krovak1.NewsForge")
    app = QApplication(sys.argv[:1])
    app.setApplicationName(config.APP)
    app.setDesktopFileName("newsforge")
    app.setQuitOnLastWindowClosed(False)
    tr = QTranslator(app)
    if tr.load("qtbase_cs", QLibraryInfo.path(QLibraryInfo.LibraryPath.TranslationsPath)):
        app.installTranslator(tr)
    if args.selftest:
        import tempfile
        os.environ["NEWSFORGE_HOME"] = tempfile.mkdtemp(prefix="newsforge-")
        config._cfg = None
        win = MainWindow(True)
        win.show()
        return selftest(win)
    # druhé spuštění jen ukáže už otevřené okno
    name = "newsforge-" + (os.environ.get("USERNAME") or str(os.getuid() if hasattr(os, "getuid") else ""))
    s = QLocalSocket()
    s.connectToServer(name)
    if s.waitForConnected(400):
        s.write(b"show")
        s.waitForBytesWritten(500)
        return 0
    QLocalServer.removeServer(name)
    srv = QLocalServer()
    srv.setSocketOptions(QLocalServer.SocketOption.UserAccessOption)
    srv.listen(name)
    win = MainWindow(args.demo)
    srv.newConnection.connect(lambda: (srv.nextPendingConnection(), win.bring()))
    if not (args.hidden and win.tray):
        win.show()
    r = app.exec()
    workers.shutdown()
    return r
