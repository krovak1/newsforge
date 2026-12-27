"""Nastavení a informace o aplikaci."""
import webbrowser

from PyQt6.QtCore import QTimer
from PyQt6.QtWidgets import QCheckBox, QComboBox, QDialog, QFormLayout, QLineEdit, QListWidget, QListWidgetItem, QVBoxLayout, QWidget

from . import config, theme, weather, workers
from .pages import Page
from .widgets import Flow, Wrap, button, card, label


class CityDialog(QDialog):
    def __init__(self, parent):
        super().__init__(parent)
        self.setWindowTitle("Obec pro počasí a místní zprávy")
        self.resize(400, 380)
        self.city = None
        v = QVBoxLayout(self)
        v.setContentsMargins(20, 18, 20, 18)
        v.setSpacing(12)
        self.e = QLineEdit()
        self.e.setPlaceholderText("Město nebo obec")
        self.e.returnPressed.connect(self.find)
        v.addLayout(Flow(self.e, button("Hledat", "search", self.find), stretch=False))
        self.l = QListWidget()
        self.l.itemDoubleClicked.connect(lambda _i: self.ok())
        v.addWidget(self.l, 1)
        self.msg = label("", "Muted", True)
        v.addWidget(self.msg)
        v.addLayout(Flow(None, button("Zrušit", None, self.reject), button("Vybrat", "check", self.ok, "Primary"), stretch=False))

    def find(self):
        q = self.e.text().strip()
        if len(q) < 2:
            return
        self.msg.setText("Hledám…")

        def done(l):
            try:
                self.l.clear()
                for c in l:
                    i = QListWidgetItem(f"{c['name']}, {c['area']}")
                    i.setData(256, c)
                    self.l.addItem(i)
                self.l.setCurrentRow(0)
                self.msg.setText("" if l else "Nic takového jsem nenašel.")
            except RuntimeError:
                pass

        def fail(_e):
            try:
                self.msg.setText("Hledání se nepovedlo, zkontrolujte připojení.")
            except RuntimeError:
                pass
        workers.run(lambda: weather.cities(q), done, fail)

    def ok(self):
        i = self.l.currentItem()
        if i:
            c = i.data(256)
            self.city = {"name": c["name"], "lat": c["lat"], "lon": c["lon"], "kraj": c["kraj"]}
            self.accept()


class SettingsPage(Page):
    def __init__(self, app):
        super().__init__(app, "Nastavení")

    def fill(self):
        from .widgets import wipe
        wipe(self.b)
        app, st = self.app, self.app.state

        def box(title):
            b = QVBoxLayout()
            b.setContentsMargins(20, 15, 20, 15)
            b.setSpacing(10)
            b.addWidget(label(title, "H2"))
            self.b.addWidget(card(b))
            return b

        def check(b, text, on, fn):
            c = QCheckBox(text)
            c.setChecked(on)
            c.toggled.connect(fn)
            b.addWidget(c)

        def combo(items, cur, fn):
            c = QComboBox()
            c.setMinimumWidth(220)
            for k, n in items:
                c.addItem(n, k)
            c.setCurrentIndex(max(0, c.findData(cur)))
            c.activated.connect(lambda _i: fn(c.currentData()))
            return c

        def put(k):
            return lambda x: (st.put(k, x), app.changed_state({k}))

        b = box("Vzhled")
        f = QFormLayout()
        f.setVerticalSpacing(8)
        f.addRow("Motiv", combo(theme.THEME_NAMES.items(), st.get("pc:theme", "dark"), lambda x: (st.put("pc:theme", x), app.set_theme(x), QTimer.singleShot(0, self.dirty))))
        b.addLayout(f)
        check(b, "Stahovat obrázky", st.get("pc:images", True), put("pc:images"))
        b = box("Aktualizace")
        f = QFormLayout()
        f.setVerticalSpacing(8)
        f.addRow("Zprávy ze zdrojů", combo(((5, "každých 5 minut"), (10, "každých 10 minut"), (20, "každých 20 minut"), (30, "každých 30 minut"), (60, "každou hodinu"), (180, "každé 3 hodiny"), (0, "jen ručně")),
                                           st.get("opt:minutes", 20), put("opt:minutes")))
        f.addRow("Předpověď počasí", combo(((30, "každých 30 minut"), (60, "každou hodinu"), (180, "každé 3 hodiny")), st.get("opt:wmin", 60), put("opt:wmin")))
        f.addRow("Kurzy na kartě Finance", combo(((1, "každou minutu"), (5, "každých 5 minut"), (15, "každých 15 minut"), (60, "každou hodinu")), st.get("opt:fmin", 5), put("opt:fmin")))
        b.addLayout(f)
        b.addWidget(label("Radar se na kartě Počasí obnovuje sám po deseti minutách. Nastavení je společné s mobilem. Hned teď všechno načtete tlačítkem nahoře nebo klávesou F5.", "Muted", True))
        b = box("Zprávy")
        f = QFormLayout()
        f.setVerticalSpacing(8)
        f.addRow("Jazyk zpráv", combo((("all", "Česky i slovensky"), ("cs", "Jen česky"), ("sk", "Jen slovensky")), st.get("opt:lang", "all"), put("opt:lang")))
        b.addLayout(f)
        check(b, "Spojovat stejné zprávy z různých zdrojů do jedné karty", st.get("opt:group", True), put("opt:group"))
        check(b, "Upozornit na zprávu, o které píše hodně zdrojů najednou", st.get("pc:notify", True), put("pc:notify"))
        b = box("Zprávy z okolí")
        c = st.get("opt:city")
        b.addLayout(Flow(label(f"Vaše obec: {c['name']}" if c else "Obec ještě není vybraná.", "Muted"), button("Vybrat obec", "pin", app.pick_city)))
        f = QFormLayout()
        f.addRow("Okruh", combo([(k, f"{k} km") for k in (10, 15, 25, 40, 60)], st.get("opt:near", 25), put("opt:near")))
        b.addLayout(f)
        b.addWidget(label("Ukazují se zprávy, které píší o obcích v okruhu, a zprávy krajských redakcí. Zdroje vašeho kraje se zapnou samy, vypnout je jde na kartě Zdroje. "
                          "Obec je společná s počasím a s mobilem.", "Muted", True))
        b = box("Skrytá slova")
        b.addWidget(label("Zprávy, které mají tato slova v titulku nebo úvodu, se neukážou, většinou ani v jiném pádu.", "Muted", True))
        e = QLineEdit()
        e.setPlaceholderText("Přidat slovo, třeba horoskop")

        def add():
            t = " ".join(e.text().split())
            if t:
                st.put("mute:" + t, True)
                app.changed_state({"mute:"})
                QTimer.singleShot(0, self.dirty)

        def drop(t):
            st.put("mute:" + t, None)
            app.changed_state({"mute:"})
            QTimer.singleShot(0, self.dirty)
        e.returnPressed.connect(add)
        b.addLayout(Flow(e, button("Skrýt", "mute", add)))
        mute = st.keys("mute")
        if mute:
            w = QWidget()
            wr = Wrap()
            w.setLayout(wr)
            for t, _v in mute:
                wr.addWidget(button(t.replace("&", "&&"), "x", lambda t=t: drop(t), tip=f"Zrušit skrývání: {t}"))
            b.addWidget(w)
        b = box("Počasí")
        check(b, "Ukazovat počasí na Domů", st.get("opt:weather", True), put("opt:weather"))
        c = st.get("opt:city")
        b.addLayout(Flow(label(f"Město: {c['name']}" if c else "Město ještě není vybrané.", "Muted"), button("Vybrat město", "pin", app.pick_city)))
        f = QFormLayout()
        f.addRow("Zdroj předpovědi", combo([(k, f"{n} ({d})") for k, n, d in weather.SOURCES], app.weather.source, put("opt:wsrc")))
        b.addLayout(f)
        check(b, "Upozornit na výstrahu ČHMÚ vysokého a extrémního stupně", st.get("pc:warn", True), put("pc:warn"))
        for k, n in (("fog", "mlhu"), ("ice", "ledovku a náledí"), ("snow", "sněžení")):
            check(b, f"Upozornit na {n} v příštích 24 hodinách", st.get("opt:" + k, True), put("opt:" + k))
        b.addWidget(label("Když vybraný zdroj neodpovídá, použije se další. Kurzy na Domů jsou od České národní banky.", "Version", True))
        b = box("Okno")
        check(b, "Zavřením okna jen schovat do oznamovací oblasti a dál hlídat zprávy", config.get("tray"), app.set_tray)
        check(b, "Okénko se zprávami na ploše", config.get("mini"), app.set_mini)
        b = box("O aplikaci")
        b.addWidget(label(f"NewsForge {config.VERSION} {config.CHANNEL}".rstrip(), "H3"))
        b.addWidget(label("Zprávy čte přímo z veřejných RSS kanálů jednotlivých webů, bez prostředníka, bez reklam a bez sledování. Ukazuje titulek, úvod a obrázek z kanálu, celý článek se otevře na webu vydavatele. "
                          "Autorská práva ke zprávám patří vydavatelům. Program je pod licencí GPL-3.0.", "Muted", True))
        b.addLayout(Flow(button("Web projektu", "external", lambda: webbrowser.open(config.URL)), button("Seznam změn", "list", lambda: webbrowser.open(config.URL + "/blob/main/CHANGELOG.md"))))
        self.b.addStretch()


