"""Společné prvky okna: popisky, tlačítka, obrázky, zalamovaný řádek a karty zpráv."""
import hashlib
import os
import time
import unicodedata
from collections import OrderedDict

from PyQt6.QtCore import QBuffer, QByteArray, QEvent, QPoint, QPointF, QRect, QRectF, QSize, Qt, QTimer, pyqtSignal
from PyQt6.QtGui import QColor, QFont, QFontMetrics, QImageReader, QLinearGradient, QPainter, QPainterPath, QPen, QPixmap, QTextLayout, QTextOption
from PyQt6.QtWidgets import QFrame, QGraphicsOpacityEffect, QHBoxLayout, QLabel, QLayout, QMenu, QPushButton, QSizePolicy, QStyleFactory, QToolButton, QWidget

from . import config, core, net, theme, workers
from .theme import T, icon, qc, tinted


def label(text, obj=None, wrap=False):
    lb = QLabel(text)
    lb.setTextFormat(Qt.TextFormat.PlainText)       # texty z webu se nikdy nevykládají jako HTML
    if obj:
        lb.setObjectName(obj)
    lb.setWordWrap(wrap)
    return lb


def card(layout=None, name="Card"):
    f = QFrame()
    f.setObjectName(name)
    if layout is not None:
        f.setLayout(layout)
    return f


def button(text, ic=None, fn=None, obj=None, tip=None):
    b = QPushButton((" " if ic and text else "") + text)
    if obj:
        b.setObjectName(obj)
    b.ic = ic
    if ic:
        b.setIcon(icon(ic, theme.on_accent()) if obj == "Primary" else icon(ic, "#ffffff") if obj == "Danger" else tinted(ic))
    if fn:
        b.clicked.connect(lambda _c=False: fn())
    if tip:
        b.setToolTip(tip)
        b.setAccessibleName(tip)
    b.setCursor(Qt.CursorShape.PointingHandCursor)
    return b


def tool(ic, tip, fn=None, size=20):
    b = QToolButton()
    b.ic, b.sz = ic, size
    b.setIconSize(QSize(size, size))
    b.setIcon(tinted(ic, size))
    b.setToolTip(tip)
    b.setAccessibleName(tip)
    b.setCursor(Qt.CursorShape.PointingHandCursor)
    if fn:
        b.clicked.connect(lambda _c=False: fn())
    return b


def styled_menu(parent, items):
    """items: (ikona, text, funkce | seznam), None = oddělovač."""
    m = QMenu(parent)
    m.setStyle(QStyleFactory.create("Fusion"))
    m.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose)
    for x in items:
        if x is None:
            m.addSeparator()
            continue
        ic, text, fn = x
        text = text.replace("&", "&&")
        if isinstance(fn, list):
            s = styled_menu(m, fn)
            s.setTitle(text)
            if ic:
                s.setIcon(tinted(ic))
            m.addMenu(s)
        else:
            a = m.addAction(tinted(ic), text) if ic else m.addAction(text)
            a.triggered.connect(lambda _c=False, f=fn: f())
    return m


class Toast(QLabel):
    def __init__(self, parent):
        super().__init__(parent)
        self.setTextFormat(Qt.TextFormat.PlainText)
        self.setObjectName("Toast")
        self.setWordWrap(True)
        self.fx = QGraphicsOpacityEffect(self)
        self.fx.setOpacity(.97)
        self.setGraphicsEffect(self.fx)
        self.t = QTimer(self)
        self.t.setSingleShot(True)
        self.t.timeout.connect(self.hide)
        parent.installEventFilter(self)
        self.hide()

    def show_text(self, s):
        self.setText(s)
        self.setMaximumWidth(min(560, self.parent().width() - 60))
        self.adjustSize()
        self.place()
        self.show()
        self.raise_()
        self.t.start(2200 + 45 * len(s))

    def place(self):
        w = self.parent()
        self.move((w.width() - self.width()) // 2, w.height() - self.height() - 26)

    def eventFilter(self, _o, e):
        if e.type() == QEvent.Type.Resize and self.isVisible():
            self.place()
        return False


class Flow(QHBoxLayout):
    """Řádek ovladačů s jednotnými mezerami."""
    def __init__(self, *w, stretch=True):
        super().__init__()
        self.setSpacing(8)
        for x in w:
            if x is None:
                self.addStretch()
            elif isinstance(x, int):
                self.addSpacing(x)
            else:
                self.addWidget(x)
        if stretch:
            self.addStretch()


class Wrap(QLayout):
    """Prvky vedle sebe, co se nevejde, jde na další řádek."""
    def __init__(self, gap=7):
        super().__init__()
        self.l, self.gap = [], gap
        self.setContentsMargins(0, 0, 0, 0)

    def addItem(self, i):
        self.l.append(i)

    def count(self):
        return len(self.l)

    def itemAt(self, i):
        return self.l[i] if 0 <= i < len(self.l) else None

    def takeAt(self, i):
        return self.l.pop(i) if 0 <= i < len(self.l) else None

    def hasHeightForWidth(self):
        return True

    def heightForWidth(self, w):
        return self._go(QRect(0, 0, w, 0), False)

    def setGeometry(self, r):
        super().setGeometry(r)
        self._go(r, True)

    def sizeHint(self):
        return self.minimumSize()

    def minimumSize(self):
        s = QSize()
        for i in self.l:
            s = s.expandedTo(i.minimumSize())
        return s

    def _go(self, r, put):
        x, y, h = r.x(), r.y(), 0
        for i in self.l:
            if i.isEmpty():
                continue
            s = i.sizeHint()
            if x > r.x() and x + s.width() > r.right() + 1:
                x, y, h = r.x(), y + h + self.gap, 0
            if put:
                i.setGeometry(QRect(QPoint(x, y), s))
            x += s.width() + self.gap
            h = max(h, s.height())
        return y + h - r.y()


def wipe(lay):
    """Vyprázdní rozvržení i s prvky. Bez setParent(None): to by prvek zrušilo hned, třeba uprostřed obsluhy jeho vlastního kliknutí."""
    while lay.count():
        i = lay.takeAt(0)
        w, sub = i.widget(), i.layout()
        if w is not None:
            w.hide()
            w.deleteLater()
        elif sub is not None:
            wipe(sub)


# ------------------------------------------------------------------ obrázky
def safe_image(data, limit):
    """Dekóduje cizí obrázek s omezením rozměrů."""
    if data.lstrip()[:5].lower() in (b"<svg ", b"<?xml", b"<html", b"<!doc"):
        return None
    b = QBuffer()
    b.setData(QByteArray(data))
    b.open(QBuffer.OpenModeFlag.ReadOnly)
    r = QImageReader(b)
    r.setAutoTransform(True)
    s = r.size()
    if s.isValid():
        if s.width() * s.height() > 60_000_000 or s.width() < 8:
            return None
        if s.width() > limit:
            r.setScaledSize(s.scaled(limit, limit * 2, Qt.AspectRatioMode.KeepAspectRatio))
    im = r.read()
    return None if im.isNull() else im


class Images:
    """Obrázky ke zprávám: paměť, disk, síť. Na disku se drží týden."""
    WIDTH = 900

    def __init__(self):
        self.mem, self.wait, self.on = OrderedDict(), {}, True

    def peek(self, url):
        if url in self.mem:
            self.mem.move_to_end(url)
            return self.mem[url]
        return None

    def ask(self, url, ready):
        if not url or not self.on or url in self.mem:
            return
        if url in self.wait:
            self.wait[url].append(ready)
            return
        self.wait[url] = [ready]
        f = os.path.join(config.cache_dir(), hashlib.sha1(url.encode()).hexdigest())

        def job():
            if os.path.exists(f):
                with open(f, "rb") as h:
                    b = h.read()
            else:
                b, _h = net.fetch(url, timeout=12, limit=8_000_000, headers={"Accept": "image/webp,image/jpeg,image/png,image/*;q=0.8"})
                im = safe_image(b, self.WIDTH)
                if im is None:
                    return None
                if len(b) > 300_000:            # velké fotky se ukládají zmenšené
                    q = QBuffer()
                    q.open(QBuffer.OpenModeFlag.WriteOnly)
                    im.convertToFormat(im.Format.Format_RGB32).save(q, "JPG", 86)
                    b = bytes(q.data())
                tmp = f + ".tmp"
                with open(tmp, "wb") as h:
                    h.write(b)
                os.replace(tmp, f)
                return im
            return safe_image(b, self.WIDTH)

        def done(im):
            self.mem[url] = QPixmap.fromImage(im) if im is not None else QPixmap()
            while len(self.mem) > 220:
                self.mem.popitem(last=False)
            for cb in self.wait.pop(url, []):
                try:
                    cb()
                except RuntimeError:            # karta už mezitím zmizela
                    pass
        workers.run(job, done, lambda _e: done(None), pool="images")

    @staticmethod
    def clean():
        old = time.time() - 7 * 86400
        for f in os.scandir(config.cache_dir()):
            try:
                if f.stat().st_mtime < old:
                    os.remove(f.path)
            except OSError:
                pass


IMAGES = Images()


# ------------------------------------------------------------------ kreslení
def hue(s):
    return int(hashlib.md5(unicodedata.normalize("NFC", s).encode()).hexdigest()[:4], 16) % 360


def initials(s):
    s = s.lower().endswith((".cz", ".sk")) and s[:-3] or s
    w = [x for x in s.replace(".", " ").replace("-", " ").split() if x[:1].isalnum()]
    if not w:
        return "?"
    if len(w) == 1 or w[0].isupper() and len(w[0]) > 1:
        return w[0][:2].upper() if w[0].isupper() or w[0][:1].isdigit() else w[0][0].upper()
    return (w[0][0] + w[1][0]).upper()


def font(base, px, bold=False):
    f = QFont(base)
    f.setPixelSize(px)
    f.setWeight(QFont.Weight.Bold if bold else QFont.Weight.Normal)
    return f


def draw_text(p, x, y, w, text, f, color, lines=1, measure=False):
    """Text na nejvýš daný počet řádků, konec se zkrátí třemi tečkami. Vrací výšku."""
    fm = QFontMetrics(f)
    lh = fm.height() + (1 if f.pixelSize() < 14 else 2)
    o = QTextOption()
    o.setWrapMode(QTextOption.WrapMode.WrapAtWordBoundaryOrAnywhere)
    t = QTextLayout(text, f)
    t.setTextOption(o)
    t.beginLayout()
    n = 0
    if not measure:
        p.setFont(f)
        p.setPen(QColor(color))
    while n < lines:
        ln = t.createLine()
        if not ln.isValid():
            break
        ln.setLineWidth(w)
        a, k = ln.textStart(), ln.textLength()
        if not measure:
            s = text[a:] if n == lines - 1 else text[a:a + k].rstrip()
            p.drawText(QPointF(x, y + n * lh + fm.ascent()), fm.elidedText(s, Qt.TextElideMode.ElideRight, int(w) + 1) if n == lines - 1 else s)
        n += 1
    t.endLayout()
    return n * lh


def badge(p, r, name):
    """Kulatá značka zdroje s iniciálami."""
    h = hue(name)
    g = QLinearGradient(r.topLeft(), r.bottomRight())
    g.setColorAt(0, QColor.fromHsv(h, 150, 190))
    g.setColorAt(1, QColor.fromHsv((h + 30) % 360, 190, 120))
    p.setPen(Qt.PenStyle.NoPen)
    p.setBrush(g)
    p.drawEllipse(r)
    p.setFont(font(p.font(), max(7, int(r.height() * .42)), True))
    p.setPen(QColor("#ffffff"))
    p.drawText(r, Qt.AlignmentFlag.AlignCenter, initials(name))


def picture(p, r, a, radius, ready, mid=.5):
    """Fotka oříznutá do obdélníku; bez ní barva a znak kategorie."""
    path = QPainterPath()
    path.addRoundedRect(r, radius, radius)
    p.save()
    p.setClipPath(path, Qt.ClipOperation.IntersectClip)
    pm = IMAGES.peek(a.image) if a.image else None
    if pm is not None and not pm.isNull():
        s = pm.size().scaled(r.size().toSize() + QSize(1, 1), Qt.AspectRatioMode.KeepAspectRatioByExpanding)
        k = pm.width() / s.width()
        w, h = r.width() * k, r.height() * k
        # u fotek na výšku je to podstatné nahoře
        src = QRectF((pm.width() - w) / 2, (pm.height() - h) * (.5 if pm.width() >= pm.height() else .2), w, h)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform)
        p.drawPixmap(r, pm, src)
    else:
        c1, c2 = theme.TILES.get(a.cat, theme.TILES["news"])
        g = QLinearGradient(r.topLeft(), r.bottomRight())
        g.setColorAt(0, QColor(theme.mix(c1, T["surface"], .30)))
        g.setColorAt(1, QColor(theme.mix(c2, T["surface"], .30)))
        p.fillRect(r, g)
        s = int(min(r.width(), r.height()) * (.42 if mid == .5 else .3))
        ic = theme.pixmap(theme.CAT_ICON.get(a.cat, "news"), "#ffffff", s, 1.5)
        p.setOpacity(.55)
        p.drawPixmap(QPointF(r.center().x() - s / 2, r.y() + r.height() * mid - s / 2), ic)
        if a.image and pm is None:
            IMAGES.ask(a.image, ready)
    p.restore()


class StoryCard(QWidget):
    """Karta zprávy. mode: hero (velká s titulkem přes fotku), card, row, line."""
    HEIGHTS = {"hero": 344, "card": 272, "big": 336, "row": 96, "line": 34}
    opened = pyqtSignal(object)
    more = pyqtSignal(object)
    menu = pyqtSignal(object, QPoint)
    saved = pyqtSignal(object)

    def __init__(self, app, story, mode="card"):
        super().__init__()
        self.app, self.s, self.mode = app, story, mode
        self.a = story.lead
        self.hot, self.r_more, self.r_save, self.over = False, QRectF(), QRectF(), None
        self.setFixedHeight(self.HEIGHTS[mode])
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.setMinimumWidth(160)
        self.setMouseTracking(True)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setFocusPolicy(Qt.FocusPolicy.TabFocus)
        self.name = app.source_name(self.a.src)
        self.setAccessibleName(f"{self.a.title}, {self.name}")
        self.setToolTip("" if mode in ("hero", "big") or not self.a.desc else core.clean(self.a.desc, 240).replace("<", "‹"))

    # --- ovládání
    def enterEvent(self, _e):
        self.hot = True
        self.update()

    def leaveEvent(self, _e):
        self.hot, self.over = False, None
        self.update()

    def mouseMoveEvent(self, e):
        q = e.position()
        o = "more" if self.r_more.contains(q) else "save" if self.r_save.contains(q) else None
        if o != self.over:
            self.over = o
            self.update()

    def mouseReleaseEvent(self, e):
        q = e.position()
        if not self.rect().contains(q.toPoint()):
            return
        if e.button() == Qt.MouseButton.LeftButton:
            if self.r_save.contains(q):
                self.saved.emit(self.a)
                self.update()
            elif self.r_more.contains(q):
                self.more.emit(self.s)
            else:
                self.opened.emit(self.a)
                self.update()
        elif e.button() == Qt.MouseButton.MiddleButton:
            self.opened.emit(self.a)
            self.update()

    def contextMenuEvent(self, e):
        self.menu.emit(self.s, e.globalPos())
        self.update()

    def keyPressEvent(self, e):
        if e.key() in (Qt.Key.Key_Return, Qt.Key.Key_Enter, Qt.Key.Key_Space):
            self.opened.emit(self.a)
            self.update()
        else:
            super().keyPressEvent(e)

    # --- vzhled
    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        self.r_more = QRectF()
        self.r_save = QRectF()
        r = QRectF(self.rect()).adjusted(.5, .5, -.5, -.5)
        rad = 9 if self.mode == "line" else 14 if self.mode != "hero" else 18
        if self.mode == "line":
            if self.hot:
                p.setPen(Qt.PenStyle.NoPen)
                p.setBrush(qc("hover"))
                p.drawRoundedRect(r, rad, rad)
        else:
            p.setPen(QPen(QColor(theme.mix(T["border"], T["accent"], .55) if self.hot else T["border"]), 1))
            p.setBrush(QColor(theme.mix(T["surface"], T["hover"], .5) if self.hot else T["surface"]))
            p.drawRoundedRect(r, rad, rad)
        getattr(self, "_" + ("card" if self.mode == "big" else self.mode))(p, r)
        if self.hasFocus():
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.setPen(QPen(qc("accent"), 2))
            p.drawRoundedRect(r.adjusted(1, 1, -1, -1), rad, rad)
        p.end()

    def _title_color(self):
        return theme.mix(T["text"], T["muted"], .75) if self.app.is_read(self.a) else T["text"]

    def _save(self, p, x, y, light=False):
        """Záložka: vidět je u uložené zprávy, jinak až pod myší."""
        on = self.app.is_saved(self.a)
        self.r_save = QRectF(x, y, 30, 30)
        if not on and not self.hot:
            return
        if light:
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(QColor(0, 0, 0, 170 if self.over == "save" else 120))
            p.drawEllipse(self.r_save)
        col = "#ffffff" if light and not on else theme.TINT["bookmark"] if on or self.over == "save" else T["muted"]
        p.drawPixmap(QPointF(x + 6, y + 6), theme.pixmap("bookmark", col, 18, 1.9, on))

    def _meta(self, p, x, y, w, light=False, short=False):
        """Čas a kolik dalších médií o tom píše."""
        n = len(self.s.sources) - 1
        t = core.ago(self.a.ts, self.app.now())
        f = font(self.font(), 12)
        fm = QFontMetrics(f)
        p.setFont(f)
        p.setPen(QColor(255, 255, 255, 205) if light else QColor(T["muted"]))
        if short:
            t = core.CAT_NAME.get(self.a.cat, "") + " · " + t
        p.drawText(QPointF(x, y + fm.ascent()), fm.elidedText(t, Qt.TextElideMode.ElideRight, int(w)))
        if n < 1:
            return
        f = font(self.font(), 11, True)
        s = "+ " + core.plural(n, "zdroj", "zdroje", "zdrojů")
        k = QFontMetrics(f).horizontalAdvance(s) + 18
        x += fm.horizontalAdvance(t) + 10
        q = QRectF(x, y - 3, k, 21)
        self.r_more = q
        hot = self.over == "more"
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(255, 255, 255, 90 if hot else 55) if light else qc("accent", 80 if hot else 38))
        p.drawRoundedRect(q, 10.5, 10.5)
        p.setFont(f)
        p.setPen(QColor("#ffffff") if light else QColor(theme.mix(T["accent"], T["text"], .15)))
        p.drawText(q, Qt.AlignmentFlag.AlignCenter, s)

    def _source(self, p, x, y, w, light=False):
        badge(p, QRectF(x, y, 20, 20), self.name)
        f = font(self.font(), 12, True)
        p.setFont(f)
        p.setPen(QColor(255, 255, 255, 235) if light else QColor(T["muted"]))
        fm, st = QFontMetrics(f), self.app.stars(self.a.src)
        s = fm.elidedText(self.name, Qt.TextElideMode.ElideRight, int(w - 30 - (42 if st else 0)))
        p.drawText(QRectF(x + 27, y, w - 27, 20), Qt.AlignmentFlag.AlignVCenter, s)
        if st:
            k = x + 27 + fm.horizontalAdvance(s) + 7
            low = float(st.replace(",", ".")) < 2
            p.drawPixmap(QPointF(k, y + 4), theme.pixmap("star", "#ef4444" if low else "#f5b301", 12, 1.6, True))
            p.setFont(font(self.font(), 11))
            p.drawText(QRectF(k + 15, y, 30, 20), Qt.AlignmentFlag.AlignVCenter, st)

    def _hero(self, p, r):
        picture(p, r.adjusted(1, 1, -1, -1), self.a, 17, self.update, .3)
        path = QPainterPath()
        path.addRoundedRect(r.adjusted(1, 1, -1, -1), 17, 17)
        g = QLinearGradient(r.topLeft(), r.bottomLeft())
        g.setColorAt(0, QColor(0, 0, 0, 25))
        g.setColorAt(.35, QColor(0, 0, 0, 75))
        g.setColorAt(1, QColor(0, 0, 0, 232))
        p.fillPath(path, g)
        w = r.width() - 40
        big = font(self.font(), 27 if r.width() > 620 else 21, True)
        h = draw_text(p, 0, 0, w, self.a.title, big, "", 3, True)
        d = draw_text(p, 0, 0, w, self.a.desc, font(self.font(), 14), "", 2, True) if self.a.desc and r.width() > 480 else 0
        y = r.bottom() - 18 - 18
        self._meta(p, 20, y, w, True)
        y -= d + (10 if d else 6)
        if d:
            draw_text(p, 20, y, w, self.a.desc, font(self.font(), 14), "#d5dae1", 2)
        y -= h + 5
        draw_text(p, 20, y, w, self.a.title, big, "#ffffff", 3)
        self._source(p, 20, y - 29, w, True)
        self._save(p, r.right() - 44, 14, True)

    def _card(self, p, r):
        big = self.mode == "big"
        ih = 172 if big else 130
        picture(p, QRectF(r.x() + 7, r.y() + 7, r.width() - 14, ih), self.a, 9, self.update)
        x, w, y = 15, r.width() - 30, ih + 17
        self._source(p, x, y, w - 30)
        y += 28
        f = font(self.font(), 16 if big else 14, True)
        h = draw_text(p, x, y, w, self.a.title, f, self._title_color(), 3)
        if big and self.a.desc:
            draw_text(p, x, y + h + 3, w, self.a.desc, font(self.font(), 12), T["muted"], 2 if h > 45 else 3)
        self._meta(p, x, r.bottom() - 27, w)
        self._save(p, r.right() - 42, 13, True)

    def _row(self, p, r):
        iw = 112 if r.width() > 330 else 0
        x, w = 14, r.width() - 28 - iw - (8 if iw else 0)
        if iw:
            picture(p, QRectF(r.right() - iw - 8, r.y() + 9, iw, r.height() - 18), self.a, 8, self.update)
        self._source(p, x, 9, w - 34)
        draw_text(p, x, 33, w, self.a.title, font(self.font(), 13, True), self._title_color(), 2)
        self._meta(p, x, r.bottom() - 22, w)
        self._save(p, x + w - 28, 4)

    def _line(self, p, r):
        f = font(self.font(), 12)
        p.setFont(f)
        p.setPen(QColor(T["muted"]))
        t = core.ago(self.a.ts, self.app.now()).replace("před ", "")
        p.drawText(QRectF(r.right() - 84, 0, 74, r.height()), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignRight, t)
        badge(p, QRectF(8, 7, 20, 20), self.name)
        p.setFont(f)
        p.setPen(QColor(T["muted"]))
        p.drawText(QRectF(36, 0, 118, r.height()), Qt.AlignmentFlag.AlignVCenter, QFontMetrics(f).elidedText(self.name, Qt.TextElideMode.ElideRight, 116))
        f = font(self.font(), 13, not self.app.is_read(self.a))
        p.setFont(f)
        p.setPen(QColor(self._title_color()))
        n = len(self.s.sources) - 1
        w = r.width() - 164 - 124 - (48 if n else 0)
        p.drawText(QRectF(164, 0, w, r.height()), Qt.AlignmentFlag.AlignVCenter, QFontMetrics(f).elidedText(self.a.title, Qt.TextElideMode.ElideRight, int(w)))
        if n:
            q = QRectF(r.right() - 168, 7, 40, 20)
            self.r_more = q
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(qc("accent", 80 if self.over == "more" else 38))
            p.drawRoundedRect(q, 10, 10)
            p.setFont(font(self.font(), 11, True))
            p.setPen(QColor(T["accent"]))
            p.drawText(q, Qt.AlignmentFlag.AlignCenter, f"+{n}")
        self._save(p, r.right() - 122, 2)


class Grid(QWidget):
    """Karty ve sloupcích podle šířky okna. rows: kolik řádků ukázat (0 = všechny); hero: první karta přes dva sloupce a dva řádky."""
    GAP = 12

    def __init__(self, cards, low=236, rows=0, hero=False):
        super().__init__()
        self.cards, self.low, self.rows, self.hero = cards, low, rows, hero and bool(cards)
        for c in cards:
            c.setParent(self)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.place()

    def resizeEvent(self, _e):
        self.place()

    def place(self):
        w, g, cs = max(self.width(), 200), self.GAP, self.cards
        if not cs:
            return self.setFixedHeight(0)
        cols = max(1, (w + g) // (self.low + g))
        if self.hero:
            return self._hero(w, g, cs)
        cw = (w - g * (cols - 1)) / cols
        h = cs[0].height()
        n = min(len(cs), self.rows * cols) if self.rows else len(cs)
        for i, c in enumerate(cs):
            c.setVisible(i < n)
            if i < n:
                c.setGeometry(int((i % cols) * (cw + g)), (i // cols) * (h + g), int(cw), h)
        return self.setFixedHeight(((n - 1) // cols + 1) * (h + g) - g)

    def _hero(self, w, g, cs):
        """Velká zpráva vlevo, řádkové vpravo; v úzkém okně pod sebou."""
        big, rest = cs[0], cs[1:]
        big.setVisible(True)
        rh = StoryCard.HEIGHTS["row"]
        if w > 760 and rest:
            lw = int(w * .56)
            n = min(3, len(rest))
            hh = max(big.HEIGHTS["hero"], n * (rh + g) - g)
            big.setFixedHeight(hh)
            big.setGeometry(0, 0, lw, hh)
            one = (hh - (n - 1) * g) // n if n == 3 else rh
            for i, c in enumerate(rest[:n]):
                c.setVisible(True)
                c.setFixedHeight(one)
                c.setGeometry(lw + g, i * (one + g), w - lw - g, one)
            y, left = hh + g, rest[n:]
            cols = max(1, (w + g) // (330 + g))
        else:
            big.setGeometry(0, 0, w, big.HEIGHTS["hero"])
            y, left, cols = big.HEIGHTS["hero"] + g, rest, 2 if w > 660 else 1
        cw = (w - g * (cols - 1)) / cols
        left_n = len(left) // cols * cols or len(left)
        for i, c in enumerate(left):
            c.setFixedHeight(rh)
            c.setVisible(i < left_n)
            c.setGeometry(int((i % cols) * (cw + g)), y + (i // cols) * (rh + g), int(cw), rh)
        self.setFixedHeight(y + ((left_n - 1) // cols + 1) * (rh + g) - g if left_n else y - g)
