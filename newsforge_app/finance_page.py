"""Karta Finance: sledované kurzy, burzy, měny, komodity, kryptoměny, kurzovní lístek ČNB a zprávy z ekonomiky."""
import datetime
import time
import webbrowser

from PyQt6.QtCore import QPointF, QRectF, Qt, QTimer, pyqtSignal
from PyQt6.QtGui import QDoubleValidator, QLinearGradient, QPainter, QPainterPath, QPen
from PyQt6.QtWidgets import QCheckBox, QComboBox, QDialog, QGridLayout, QHBoxLayout, QLineEdit, QListWidget, QListWidgetItem, QScrollArea, QVBoxLayout, QWidget

from . import core, market, net, theme, workers
from .pages import LayoutDialog, Page
from .theme import qc
from .widgets import Flow, Grid, Wrap, button, card, font, label, tool, wipe

MONEY = [("CZK", "česká koruna"), ("EUR", "euro"), ("USD", "americký dolar"), ("GBP", "libra"), ("PLN", "zlotý"), ("CHF", "švýcarský frank"), ("HUF", "forint"), ("SEK", "švédská koruna"), ("NOK", "norská koruna"),
         ("DKK", "dánská koruna"), ("JPY", "jen"), ("CAD", "kanadský dolar"), ("AUD", "australský dolar"), ("TRY", "turecká lira"), ("CNY", "jüan"), ("RON", "rumunský lei"), ("THB", "baht")]
SPAN = {"5d": "týden", "1mo": "měsíc", "6mo": "půl roku", "1y": "rok", "5y": "5 let", "max": "celou dobu"}


def tone(c):
    """Barva růstu a poklesu."""
    return qc("muted") if c is None or abs(c) < .005 else qc("ok" if c > 0 else "danger")


def draw_line(p, r, s, prev, col, width=1.8, fill=True):
    """Průběh kurzu do obdélníku; čárkovaně závěr předchozího dne."""
    if r.width() < 12 or r.height() < 6:
        return
    hair = qc("muted", 110)
    if len(s) < 2:
        p.setPen(QPen(hair, 1.2))
        p.drawLine(QPointF(r.left(), r.center().y()), QPointF(r.right(), r.center().y()))
        return
    lo, hi = min(s), max(s)
    if prev is not None:
        lo, hi = min(lo, prev), max(hi, prev)
    k = (hi - lo) or 1

    def y(v):
        return r.bottom() - (v - lo) / k * r.height()
    if prev is not None:
        p.setPen(QPen(hair, 1, Qt.PenStyle.DashLine))
        p.drawLine(QPointF(r.left(), y(prev)), QPointF(r.right(), y(prev)))
    path = QPainterPath(QPointF(r.left(), y(s[0])))
    for i, v in enumerate(s[1:], 1):
        path.lineTo(r.left() + r.width() * i / (len(s) - 1), y(v))
    if fill:
        a = QPainterPath(path)
        a.lineTo(r.right(), r.bottom())
        a.lineTo(r.left(), r.bottom())
        g = QLinearGradient(0, r.top(), 0, r.bottom())
        for at, al in ((0, 70), (1, 0)):
            c = theme.QColor(col)
            c.setAlpha(al)
            g.setColorAt(at, c)
        p.fillPath(a, g)
    p.setBrush(Qt.BrushStyle.NoBrush)
    p.setPen(QPen(col, width, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin))
    p.drawPath(path)


class QuoteCard(QWidget):
    """Kurz jako karta nebo řádek podle vzhledu stránky."""
    opened = pyqtSignal(str, str)
    HEIGHT = {"big": 172, "card": 128, "row": 58, "line": 32}

    def __init__(self, sym, name, q, mode):
        super().__init__()
        self.sym, self.name, self.q, self.mode, self.over = sym, name, q, mode, False
        self.setFixedHeight(self.HEIGHT[mode])
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setFocusPolicy(Qt.FocusPolicy.TabFocus)
        self.setAccessibleName(f"{name} {market.money(q['p'], sym, q.get('u'))}, {market.percent(q['c'])}" if q else name)
        self.setToolTip(f"{name} ({sym})")

    def enterEvent(self, _e):
        self.over = True
        self.update()

    def leaveEvent(self, _e):
        self.over = False
        self.update()

    def mouseReleaseEvent(self, e):
        if e.button() == Qt.MouseButton.LeftButton and self.rect().contains(e.position().toPoint()):
            QTimer.singleShot(0, lambda: self.opened.emit(self.sym, self.name))

    def keyPressEvent(self, e):
        if e.key() in (Qt.Key.Key_Return, Qt.Key.Key_Enter, Qt.Key.Key_Space):
            QTimer.singleShot(0, lambda: self.opened.emit(self.sym, self.name))
        else:
            super().keyPressEvent(e)

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, h, q, m = self.width(), self.height(), self.q, self.mode
        if m != "line" or self.over or self.hasFocus():
            p.setPen(QPen(qc("accent" if self.over or self.hasFocus() else "border"), 1))
            p.setBrush(qc("surface"))
            p.drawRoundedRect(QRectF(.5, .5, w - 1, h - 1), 12 if m != "line" else 7, 12 if m != "line" else 7)

        def text(r, s, size, col, bold=False, right=False):
            p.setFont(font(self.font(), size, bold))
            p.setPen(col)
            p.drawText(r, Qt.AlignmentFlag.AlignVCenter | (Qt.AlignmentFlag.AlignRight if right else Qt.AlignmentFlag.AlignLeft), p.fontMetrics().elidedText(s, Qt.TextElideMode.ElideRight, int(r.width()) + 1))
        price, pc = (market.money(q["p"], self.sym, q.get("u")), market.percent(q["c"])) if q else ("–", "")
        col = tone(q["c"] if q else None)
        prev = q["p"] - q["d"] if q and len(q["s"]) > 1 and not market.is_fund(self.sym) else None
        if m in ("big", "card"):
            text(QRectF(14, 9, w - 28, 18), self.name, 13, qc("muted"))
            text(QRectF(14, 27, w - 28, 26), price, 20 if m == "big" else 18, qc("text"), True)
            text(QRectF(14, 52, w - 28, 18), pc, 13, col, True)
            if q:
                draw_line(p, QRectF(14, 75, w - 28, h - 87), q["s"], prev, col)
        elif m == "row":
            g = w > 300
            text(QRectF(14, 9, w - (270 if g else 150), 21), self.name, 14, qc("text"), True)
            text(QRectF(14, 30, w - (270 if g else 150), 18), code(self.sym), 11, qc("muted"))
            if g and q:
                draw_line(p, QRectF(w - 240, 13, 92, h - 26), q["s"], prev, col, 1.5)
            text(QRectF(w - 140, 9, 126, 21), price, 14, qc("text"), True, True)
            text(QRectF(w - 140, 30, 126, 18), pc, 12, col, True, True)
        else:
            text(QRectF(8, 0, w - 226, h), self.name, 13, qc("text"), True)
            text(QRectF(w - 214, 0, 124, h), price, 13, qc("text"), True, True)
            text(QRectF(w - 88, 0, 80, h), pc, 12, col, True, True)
        p.end()


def code(sym):
    return "podílový fond" if market.is_fund(sym) else sym.removeprefix("^").split("=")[0]


def stamp(ms, f="%d.%m. %H:%M"):
    return datetime.datetime.fromtimestamp(ms / 1000).strftime(f)


class Chart(QWidget):
    """Velký graf; pod myší ukáže cenu a čas."""
    hover = pyqtSignal(object)

    def __init__(self):
        super().__init__()
        self.s, self.prev, self.col, self.msg, self.at = [], None, qc("accent"), "Načítám graf…", None
        self.setMinimumHeight(250)
        self.setMouseTracking(True)

    def put(self, s, prev, col, msg=""):
        self.s, self.prev, self.col, self.msg, self.at = s, prev, col, msg, None
        self.update()

    def mouseMoveEvent(self, e):
        if len(self.s) > 1:
            self.at = max(0, min(len(self.s) - 1, round(e.position().x() / max(1, self.width()) * (len(self.s) - 1))))
            self.hover.emit(self.s[self.at])
            self.update()

    def leaveEvent(self, _e):
        self.at = None
        self.hover.emit(None)
        self.update()

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        r = QRectF(self.rect()).adjusted(0, 6, 0, -6)
        if len(self.s) < 2:
            p.setPen(qc("muted"))
            p.drawText(r, Qt.AlignmentFlag.AlignCenter | Qt.TextFlag.TextWordWrap, self.msg)
        else:
            draw_line(p, r, [v for _t, v in self.s], self.prev, self.col, 2.2)
            if self.at is not None:
                x = r.width() * self.at / (len(self.s) - 1)
                p.setPen(QPen(qc("text", 150), 1))
                p.drawLine(QPointF(x, 0), QPointF(x, self.height()))
        p.end()


class StockDialog(QDialog):
    """Podrobnosti jednoho kurzu."""
    def __init__(self, page, sym, name):
        super().__init__(page.window())
        self.app, self.page, self.sym, self.name, self.d, self.rng, self.cache = page.app, page, sym, name, None, "1d", {}
        self.setWindowTitle(name)
        self.resize(660, 590)
        v = QVBoxLayout(self)
        v.setContentsMargins(22, 18, 22, 18)
        v.setSpacing(8)
        self.star = button("", "star", self.toggle)
        v.addLayout(Flow(label(name, "H1"), None, self.star, stretch=False))
        self.sub = label(code(sym), "Muted")
        v.addWidget(self.sub)
        self.price = label("", "H1")
        self.price.setStyleSheet("font-size: 32px; font-weight: 700;")
        self.diff = label("", "H3")
        v.addLayout(Flow(self.price, 6, self.diff))
        self.g = Chart()
        self.g.hover.connect(self.hover)
        v.addWidget(self.g, 1)
        self.fund = market.is_fund(sym)
        self.bs = {}
        if self.fund:
            v.addLayout(Flow(button("Graf na webu Vídeňské burzy", "external", lambda: webbrowser.open(market.FUND + sym))))
        else:
            for k, n, _i in market.RANGES:
                b = button(n, None, lambda k=k: self.load(k), "Chip")
                b.setCheckable(True)
                self.bs[k] = b
            v.addLayout(Flow(*self.bs.values()))
        self.facts = QGridLayout()
        self.facts.setVerticalSpacing(6)
        v.addLayout(self.facts)
        v.addWidget(label("Ceny mohou být zpožděné a jsou jen pro přehled, nejde o investiční doporučení.", "Version", True))
        self.head()
        self.load("1d")

    def money(self, x):
        d = self.d
        return market.money(x, self.sym, "" if d and d["kind"] == "Index" else d["cur"] if d and d["cur"] else (self.quote() or {}).get("u"))

    def quote(self):
        return self.app.market.q.get(self.sym)

    def toggle(self):
        self.app.watch_stock(self.sym, self.name)
        self.head()

    def head(self, at=None):
        on = self.app.market.is_watched(self.sym)
        self.star.setText(" Přestat sledovat" if on else " Sledovat")
        q, s = self.quote(), self.g.s
        long = self.rng != "1d" and len(s) > 1 and s[0][1]
        c = (s[-1][1] - s[0][1]) / s[0][1] * 100 if long else q["c"] if q else None
        self.price.setText(self.money(at[1]) if at else self.money(q["p"]) if q else self.money(self.d["p"]) if self.d and self.d["p"] else "–")
        self.diff.setText(stamp(at[0], "%d.%m.%Y" if self.rng not in ("1d", "5d") else "%d.%m. %H:%M") if at else f"{market.percent(c)} za {SPAN[self.rng]}" if long else f"{market.change(q, self.sym)}   {market.percent(q['c'])}" if q else "")
        self.diff.setStyleSheet(f"color: {(qc('muted') if at else tone(c)).name()}")
        return c

    def hover(self, x):
        self.head(x)

    def load(self, rng):
        self.rng = rng
        for k, b in self.bs.items():
            b.setChecked(k == rng)
        if self.fund:
            q = self.quote()
            s = q["s"] if q else []
            self.g.put([[0, v] for v in s] if len(s) > 1 else [], None, tone(self.head()), "Průběh se skládá z denních cen, které NewsForge postupně posbírá.")
            self.g.setMouseTracking(False)
            return
        if rng in self.cache:
            return self.show_data(self.cache[rng])
        self.g.put([], None, qc("accent"), "Načítám graf…")
        self.head()
        if self.app.demo:
            q = self.quote()
            n = len(q["s"]) if q else 0
            return self.show_data({"p": q["p"], "prev": q["p"] - q["d"], "hi": max(q["s"]), "lo": min(q["s"]), "hi52": q["p"] * 1.2, "lo52": q["p"] * .8, "vol": 17116, "t": q["t"], "cur": market.currency(self.sym), "place": "Ukázka", "kind": "",
                                   "s": [[q["t"] - (n - i) * 900_000, x] for i, x in enumerate(q["s"])]}) if q else None

        def done(d):
            self.cache[rng] = d
            if self.rng == rng:
                self.show_data(d)

        def fail(e):
            if self.rng == rng:
                self.g.put([], None, qc("accent"), f"Graf se nepodařilo načíst: {net.reason(e)}.")
        workers.run(lambda: market.chart(self.sym, rng), done, fail, pool="market")

    def show_data(self, d):
        try:
            self.d = d
            self.g.s = d["s"]
            c = self.head()
            self.g.put(d["s"], d["prev"] if self.rng == "1d" else None, tone(c), "Pro tohle období nejsou data.")
            self.sub.setText(" · ".join(x for x in (code(self.sym), d["place"], d["kind"]) if x))
            wipe(self.facts)
            l = [("Dnes nejvíc", d["hi"]), ("Dnes nejmíň", d["lo"]), ("Nejvíc za rok", d["hi52"]), ("Nejmíň za rok", d["lo52"])]
            l = [(n, self.money(x)) for n, x in l if x] + ([("Objem", market.number(d["vol"], 0))] if d["vol"] else []) + ([("Poslední obchod", stamp(d["t"]))] if d["t"] else [])
            for i, (n, x) in enumerate(l):
                self.facts.addWidget(label(n, "Muted"), i // 3 * 2, i % 3)
                self.facts.addWidget(label(x, "H3"), i // 3 * 2 + 1, i % 3)
        except RuntimeError:        # okno se mezitím zavřelo
            pass


class PickDialog(QDialog):
    """Co sledovat: hledání podle názvu, značky i ISIN a přibalený seznam po skupinách. Zaškrtnutí platí hned."""
    def __init__(self, page):
        super().__init__(page.window())
        self.app = page.app
        self.setWindowTitle("Co sledovat")
        self.resize(520, 640)
        v = QVBoxLayout(self)
        v.setContentsMargins(20, 18, 20, 18)
        v.setSpacing(12)
        self.e = QLineEdit()
        self.e.setPlaceholderText("Název, značka nebo ISIN, třeba HBH.DE")
        self.e.setClearButtonEnabled(True)
        v.addWidget(self.e)
        self.sc = QScrollArea()
        self.sc.setWidgetResizable(True)
        v.addWidget(self.sc, 1)
        v.addLayout(Flow(None, button("Hotovo", "check", self.accept, "Primary"), stretch=False))
        self.t = QTimer(self)
        self.t.setSingleShot(True)
        self.t.timeout.connect(self.find)
        self.e.textChanged.connect(lambda _t: self.t.start(350))
        self.base()

    def fill(self, groups, msg=""):
        w = QWidget()
        b = QVBoxLayout(w)
        b.setContentsMargins(4, 0, 10, 10)
        b.setSpacing(4)
        if msg:
            b.addWidget(label(msg, "Muted", True))
        for title, l in groups:
            if title:
                b.addSpacing(8)
                b.addWidget(label(title, "H3"))
            for sym, name, sub in l:
                c = QCheckBox(f"{name}   ({sub})".replace("&", "&&"))
                c.setChecked(self.app.market.is_watched(sym))
                c.clicked.connect(lambda _on, s=sym, n=name: self.app.watch_stock(s, n))
                b.addWidget(c)
        b.addStretch()
        self.sc.setWidget(w)

    def base(self):
        self.fill([(n, [(s, x, s) for s, x in l]) for _g, n, l in market.GROUPS])

    def find(self):
        q = self.e.text().strip()
        if len(q) < 2:
            return self.base()
        self.fill([], "Hledám…")

        def done(l):
            try:
                if self.e.text().strip() == q:
                    self.fill([("", [(s, n, ", ".join(x for x in (s, g, k) if x)) for s, n, g, k in l])], "" if l else "Nic takového jsem nenašel. Zkuste značku z burzy, třeba HBH.DE, nebo ISIN.")
            except RuntimeError:
                pass

        def fail(e):
            try:
                self.fill([], f"Hledání se nepovedlo: {net.reason(e)}.")
            except RuntimeError:
                pass
        workers.run((lambda: market.find(q)) if self.app.demo else (lambda: market.search(q)), done, fail, pool="market")


class OrderDialog(QDialog):
    """Pořadí a odebrání sledovaných."""
    def __init__(self, page):
        super().__init__(page.window())
        self.setWindowTitle("Sledované")
        self.resize(420, 520)
        v = QVBoxLayout(self)
        v.setContentsMargins(20, 18, 20, 18)
        v.setSpacing(12)
        v.addWidget(label("Pořadí změníte tažením nebo šipkami. Platí i pro mobil a widgety.", "Muted", True))
        self.l = QListWidget()
        self.l.setDragDropMode(QListWidget.DragDropMode.InternalMove)
        for s, n in page.app.market.watch:
            i = QListWidgetItem(n)
            i.setData(256, s)
            self.l.addItem(i)
        v.addWidget(self.l, 1)
        v.addLayout(Flow(tool("up", "Posunout nahoru", lambda: self.move_row(-1)), button("Dolů", None, lambda: self.move_row(1)), button("Odebrat", "x", lambda: self.l.takeItem(self.l.currentRow())), None,
                         button("Zrušit", None, self.reject), button("Uložit", "check", self.accept, "Primary"), stretch=False))

    def move_row(self, d):
        r = self.l.currentRow()
        if 0 <= r and 0 <= r + d < self.l.count():
            i = self.l.takeItem(r)
            self.l.insertItem(r + d, i)
            self.l.setCurrentRow(r + d)

    def value(self):
        return [[self.l.item(i).data(256), self.l.item(i).text()] for i in range(self.l.count())]


LOW = {"big": 250, "card": 178, "row": 340, "line": 420}


def quotes(page, l, view):
    """Mřížka kurzů [(značka, název)] v daném vzhledu."""
    out = []
    for s, n in l:
        c = QuoteCard(s, n, page.app.market.q.get(s), view)
        c.opened.connect(lambda s, n: StockDialog(page, s, n).exec())
        out.append(c)
    return Grid(out, LOW[view])


class FinancePage(Page):
    def __init__(self, app):
        super().__init__(app, "Finance")
        self.head.addWidget(button("Přidat", "plus", self.pick, "Primary", "Přidat akcii, měnu, komoditu nebo fond"))
        self.head.addWidget(button("Upravit", "edit", self.edit, tip="Upravit kartu Finance"))
        self.busy, self.conv = False, ["100", "EUR", "CZK"]

    def pick(self):
        PickDialog(self).exec()
        self.dirty()
        self.load()

    def order(self):
        d = OrderDialog(self)
        if d.exec():
            self.app.state.put("opt:stocks", d.value())
            self.app.changed_state({"opt:stocks"})

    def edit(self):
        d = LayoutDialog(self, "Upravit Finance", "opt:fin", core.FIN)
        if d.exec():
            self.app.state.put("opt:fin", d.value())
            self.dirty()

    def shown(self):
        super().shown()
        self.load()

    def load(self, force=False):
        if self.busy or self.app.demo:
            return
        self.busy = True

        def done(ch):
            self.busy = False
            if ch is True:
                self.app.market_changed()
        workers.run(lambda: self.app.market.update(True, force), done, done, pool="market")

    def title(self, text, *right):
        self.b.addLayout(Flow(label(text, "H2"), None, *right, stretch=False))

    def fill(self):
        wipe(self.b)
        app, m = self.app, self.app.market
        view = app.view("finance")
        self.sub.setText(f"Kurzy se nepodařilo načíst: {m.err}." if m.err else f"načteno {stamp(m.at * 1000, '%H:%M').lstrip('0')}" if m.at and time.time() - m.at < 86400 else f"načteno {stamp(m.at * 1000)}" if m.at else "načítám kurzy…")
        for k, on in core.layout(app.state.get("opt:fin"), core.FIN):
            if not on:
                continue
            if k == "watch":
                self.title("Sledované", button("Pořadí a odebrání", "list", self.order))
                if m.watch:
                    self.b.addWidget(quotes(self, m.watch, view))
                else:
                    self.empty("Zatím nic nesledujete.", button("Přidat", "plus", self.pick, "Primary"))
            elif k == "cnb":
                self.cnb()
            elif k == "news":
                l = [s for s in app.stories if s.lead.cat == "ekonomika"][:8]
                if l:
                    self.title("Zprávy z ekonomiky", button("Všechny", None, lambda: app.show_news("ekonomika")))
                    self.b.addWidget(Grid(self.cards(l, "line" if view == "line" else "row"), 5000 if view == "line" else 340))
            else:
                g = next((g for g in market.GROUPS if g[0] == k), None)
                if g:
                    self.title(g[1])
                    self.b.addWidget(quotes(self, g[2], view))
        self.b.addWidget(label("Kurzy: Yahoo Finance, podílové fondy Vídeňská burza (data OeKB), kurzovní lístek ČNB. Ceny mohou být o 15 i víc minut zpožděné a jsou jen pro přehled, nejde o investiční doporučení.", "Version", True))
        self.b.addStretch()

    def cnb(self):
        """Kurzovní lístek a převod mezi měnami."""
        r = {**(self.app.today.d.get("r") or {}), "CZK": 1.0}
        have = [(k, n) for k, n in MONEY if k in r]
        if len(have) < 3:
            return
        v = QVBoxLayout()
        v.setContentsMargins(20, 15, 20, 15)
        v.setSpacing(10)
        v.addLayout(Flow(label("Kurzovní lístek ČNB", "H2"), label(self.app.today.d.get("r_day") or "", "Muted")))
        w = QWidget()
        wr = Wrap(16)
        w.setLayout(wr)
        for k, n in have[1:]:
            c = label(f"{k}  {market.number(r[k], 3)}\u00a0Kč", "H3")
            c.setToolTip(n)
            c.setMinimumWidth(130)
            wr.addWidget(c)
        v.addWidget(w)
        e = QLineEdit(self.conv[0])
        e.setMaximumWidth(140)
        e.setValidator(QDoubleValidator(0, 1e12, 4))
        e.setAccessibleName("Částka")
        boxes = [QComboBox(), QComboBox()]
        for b, cur in zip(boxes, self.conv[1:], strict=True):
            for k, n in have:
                b.addItem(f"{k}, {n}", k)
            b.setCurrentIndex(max(0, b.findData(cur)))
        out = label("", "H2")

        def count():
            self.conv = [e.text(), boxes[0].currentData(), boxes[1].currentData()]
            try:
                x = float(e.text().replace("\u00a0", "").replace(" ", "").replace(",", "."))
                out.setText(f"= {market.number(x * r[self.conv[1]] / r[self.conv[2]], 2)} {self.conv[2]}")
            except (ValueError, KeyError):
                out.setText("")

        def swap():
            a, b = (x.currentIndex() for x in boxes)
            boxes[0].setCurrentIndex(b)
            boxes[1].setCurrentIndex(a)
        e.textChanged.connect(lambda _t: count())
        for b in boxes:
            b.currentIndexChanged.connect(lambda _i: count())
        h = QHBoxLayout()
        h.setSpacing(8)
        for x in (e, boxes[0], tool("update", "Prohodit měny", swap), boxes[1], out):
            h.addWidget(x)
        h.addStretch()
        v.addLayout(h)
        count()
        self.b.addWidget(card(v))


__all__ = ["FinancePage", "OrderDialog", "PickDialog", "QuoteCard", "StockDialog", "quotes"]
