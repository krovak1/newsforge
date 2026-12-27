"""Stránka Počasí: výstrahy, teď a po hodinách, dny, radar ČHMÚ, slovní předpověď a srovnání zdrojů."""
import datetime
import json
import math
import os
import time
from concurrent.futures import ThreadPoolExecutor

from PyQt6.QtCore import QPointF, QRectF, Qt, QTimer
from PyQt6.QtGui import QColor, QImage, QLinearGradient, QPainter, QPainterPath, QPen, QPixmap, QPolygonF
from PyQt6.QtWidgets import QComboBox, QGridLayout, QHBoxLayout, QPushButton, QSizePolicy, QSlider, QVBoxLayout, QWidget

from . import config, core, net, theme, today, weather, workers
from .pages import LayoutDialog, Page
from .theme import T, qc
from .widgets import Flow, Grid, button, card, draw_text, font, label, tool, wipe

LEVEL = {2: ("#eab308", "Nízký stupeň nebezpečí"), 3: ("#f97316", "Vysoký stupeň nebezpečí"), 4: ("#dc2626", "Extrémní stupeň nebezpečí")}
SCALE = [("#8b6ea8", 4), ("#380070", 8), ("#3000a8", 12), ("#0000fc", 16), ("#006cc0", 20), ("#00a000", 24), ("#00bc00", 28), ("#34d800", 32), ("#9cdc00", 36), ("#e0dc00", 40), ("#fcb000", 44),
         ("#fc8400", 48), ("#fc5800", 52), ("#fc0000", 56), ("#a00000", 60)]


def num(x):
    return f"{x:g}".replace(".", ",")


def wicon(name, size, stroke=1.6):
    c = theme.TINT.get(name, T["muted"])
    if theme.contrast(c, T["surface"]) < 2:
        c = theme.mix(c, "#000000", .25)
    return theme.pixmap(name, c, size, stroke)


def when(a, b):
    """Doba platnosti výstrahy."""
    f = "%d.%m. %H:%M"
    s = datetime.datetime.fromtimestamp(a / 1000).strftime(f) if a else ""
    return f"od {s} do {datetime.datetime.fromtimestamp(b / 1000).strftime(f)}" if b else f"od {s} do odvolání"


class Hours(QWidget):
    """Teplota a srážky po hodinách."""
    def __init__(self, hours):
        super().__init__()
        self.h = hours
        self.setFixedHeight(168)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.setAccessibleName("Teplota po hodinách: " + ", ".join(f"{weather.local(x['h'])[1]} h {x['t']} stupňů" for x in hours[:24:3]))

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        n = max(2, min(len(self.h), self.width() // 46))
        l = self.h[:n]
        if len(l) < 2:
            p.end()
            return
        cw = self.width() / len(l)
        lo, hi = min(x["t"] for x in l), max(x["t"] for x in l)
        top, bot = 62, 112
        pts = [QPointF((i + .5) * cw, bot - (x["t"] - lo) / max(1, hi - lo) * (bot - top)) for i, x in enumerate(l)]
        path = QPainterPath(pts[0])
        for a, b in zip(pts, pts[1:], strict=False):
            m = (a.x() + b.x()) / 2
            path.cubicTo(QPointF(m, a.y()), QPointF(m, b.y()), b)
        area = QPainterPath(path)
        area.lineTo(pts[-1].x(), 146)
        area.lineTo(pts[0].x(), 146)
        g = QLinearGradient(0, top, 0, 146)
        g.setColorAt(0, qc("accent", 70))
        g.setColorAt(1, qc("accent", 0))
        p.fillPath(area, g)
        mm = max(2., max(x["mm"] for x in l))
        for i, x in enumerate(l):
            if x["mm"] > 0:
                k = max(3, x["mm"] / mm * 34)
                p.setPen(Qt.PenStyle.NoPen)
                p.setBrush(QColor(56, 189, 248, 150))
                p.drawRoundedRect(QRectF(i * cw + cw * .24, 146 - k, cw * .52, k), 3, 3)
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.setPen(QPen(qc("accent"), 2.4, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap))
        p.drawPath(path)
        for i, (x, q) in enumerate(zip(l, pts, strict=True)):
            day, h = weather.local(x["h"])
            p.drawPixmap(QPointF(q.x() - 11, 2), wicon(x["icon"], 22))
            p.setFont(font(self.font(), 13, True))
            p.setPen(qc("text"))
            p.drawText(QRectF(q.x() - 24, q.y() - 24, 48, 18), Qt.AlignmentFlag.AlignCenter, f"{x['t']}°")
            p.setFont(font(self.font(), 11, h == 0))
            p.setPen(qc("text" if h == 0 else "muted"))
            p.drawText(QRectF(q.x() - 24, 150, 48, 16), Qt.AlignmentFlag.AlignCenter, today.DAYS[datetime.date.fromisoformat(day).weekday()][:2] if h == 0 else "teď" if i == 0 else f"{h}:00")
        p.end()


class Wind(QWidget):
    """Pravděpodobnost srážek jako sloupce a pod nimi šipky a rychlost větru."""
    def __init__(self, hours):
        super().__init__()
        self.h = hours
        self.setFixedHeight(128)
        self.setAccessibleName("Pravděpodobnost srážek a vítr po hodinách")

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        n = min(len(self.h), max(6, self.width() // 40))
        w = self.width() / n
        f = self.font()
        f.setPixelSize(11)
        p.setFont(f)
        for i, x in enumerate(self.h[:n]):
            a, c = i * w, i * w + w / 2
            k = (x["p"] or 0) / 100
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(QColor(theme.mix(T["surface"], "#38bdf8", .18)))
            p.drawRoundedRect(QRectF(a + w * .22, 16, w * .56, 46), 4, 4)
            p.setBrush(QColor("#38bdf8"))
            if k > .02:
                p.drawRoundedRect(QRectF(a + w * .22, 62 - 46 * k, w * .56, 46 * k), 4, 4)
            p.setPen(QColor(T["muted"]))
            if x["p"] is not None:
                p.drawText(QRectF(a - 6, 0, w + 12, 14), Qt.AlignmentFlag.AlignCenter, f"{x['p']}%" if w > 30 else str(x["p"]))
            p.drawText(QRectF(a - 6, 112, w + 12, 14), Qt.AlignmentFlag.AlignCenter, str(weather.local(x["h"])[1]))
            if x["w"] is None:
                continue
            p.setPen(QColor(T["text"]))
            p.drawText(QRectF(a, 92, w, 14), Qt.AlignmentFlag.AlignCenter, str(x["w"]))
            if x["dir"] is not None:            # šipka ukazuje, kam vítr fouká
                p.save()
                p.translate(c, 78)
                p.rotate(x["dir"] + 180)
                p.setPen(QPen(QColor(theme.mix("#2dd4bf", "#f87171", min(1, max(0, ((x["g"] or x["w"]) - 6) / 14)))), 2, cap=Qt.PenCapStyle.RoundCap))
                for l in ((0, 7, 0, -7), (0, -7, -4, -2), (0, -7, 4, -2)):
                    p.drawLine(QPointF(l[0], l[1]), QPointF(l[2], l[3]))
                p.restore()
        p.end()


class SunMoon(QWidget):
    """Dráha slunce nad obzorem s dnešní polohou a vedle ní měsíc, jak dnes vypadá."""
    def __init__(self, up, down, now, moon):
        super().__init__()
        self.up, self.down, self.now, self.moon = up, down, now, moon
        self.setFixedHeight(104)
        self.setAccessibleName("Poloha slunce a fáze měsíce")

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, y = self.width() - 118, 88
        k = (self.now - self.up) / (self.down - self.up)
        path = QPainterPath()
        for i in range(41):
            q = QPointF(16 + i / 40 * (w - 32), y - math.sin(math.pi * i / 40) * 70)
            path.lineTo(q) if i else path.moveTo(q)
        p.setPen(QPen(QColor(theme.mix(T["surface"], "#fbbf24", .55)), 2, Qt.PenStyle.DashLine))
        p.drawPath(path)
        p.setPen(QPen(QColor(T["border"]), 1.4))
        p.drawLine(QPointF(0, y), QPointF(w, y))
        if 0 <= k <= 1:
            p.setPen(Qt.PenStyle.NoPen)
            c = QPointF(16 + k * (w - 32), y - math.sin(math.pi * k) * 70)
            for r, a in ((17, 60), (11, 255)):
                q = QColor("#fbbf24")
                q.setAlpha(a)
                p.setBrush(q)
                p.drawEllipse(c, r, r)
        draw_moon(p, self.width() - 54, 50, 36, self.moon)
        p.end()


def draw_moon(p, x, y, r, a):
    """Měsíc při úhlu fáze a (0 nov, 90 první čtvrť, 180 úplněk), jak ho vidíme od nás."""
    p.setPen(Qt.PenStyle.NoPen)
    p.setBrush(QColor("#3b4252"))
    p.drawEllipse(QPointF(x, y), r, r)
    path, right = QPainterPath(), a < 180
    c = math.cos(math.radians(a))
    for i in range(41):                 # osvětlený okraj
        t = -math.pi / 2 + math.pi * i / 40
        q = QPointF(x + (r if right else -r) * math.cos(t), y + r * math.sin(t))
        path.lineTo(q) if i else path.moveTo(q)
    for i in range(41):                 # rozhraní světla a stínu
        t = math.pi / 2 - math.pi * i / 40
        path.lineTo(QPointF(x + (r if right else -r) * c * math.cos(t), y + r * math.sin(t)))
    p.setBrush(QColor("#f1f0e4"))
    p.drawPath(path)
    p.setBrush(QColor(120, 116, 100, 46))
    p.setClipPath(path)
    for dx, dy, q in ((-.3, -.3, .24), (.25, -.1, .18), (-.05, .35, .2), (.4, .4, .1)):
        p.drawEllipse(QPointF(x + dx * r, y + dy * r), q * r, q * r)
    p.setClipping(False)


class DayTile(QWidget):
    """Den jako dlaždice; velká má i slovní popis."""
    def __init__(self, d, name, big):
        super().__init__()
        self.d, self.name, self.big = d, name, big
        self.setFixedHeight(176 if big else 128)
        self.setAccessibleName(f"{name}: {d['text']}, {d['lo']} až {d['hi']} stupňů, srážky {num(d['mm'])} mm")

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, d, big = self.width(), self.d, self.big
        q = datetime.date.fromisoformat(d["d"])
        p.setPen(QPen(qc("border"), 1))
        p.setBrush(qc("surface2"))
        p.drawRoundedRect(QRectF(.5, .5, w - 1, self.height() - 1), 12, 12)

        def t(y, h, s, size, color, bold=False):
            p.setFont(font(self.font(), size, bold))
            p.setPen(QColor(color))
            p.drawText(QRectF(4, y, w - 8, h), Qt.AlignmentFlag.AlignCenter, p.fontMetrics().elidedText(s, Qt.TextElideMode.ElideRight, w - 8))
        t(8, 18, self.name, 13, T["text"], True)
        t(25, 15, f"{q.day}. {q.month}.", 11, T["muted"])
        s = 54 if big else 36
        p.drawPixmap(QPointF((w - s) / 2, 42), wicon(d["icon"], s, 1.5))
        y = 42 + s
        if big:
            t(y, 18, d["text"], 12, T["muted"])
            y += 20
        t(y, 22, f"{d['hi']}° / {d['lo']}°", 16 if big else 14, T["text"], True)
        if d["mm"] > 0:
            t(y + 21, 16, f"{num(d['mm'])} mm", 11, theme.mix(theme.TINT["rain"], T["text"], .15))
        p.end()


class Day(QWidget):
    """Jeden den: ikona, srážky a rozsah teplot na společné stupnici."""
    def __init__(self, d, lo, hi, name, low=False):
        super().__init__()
        self.d, self.lo, self.hi, self.name = d, lo, hi, name
        self.setFixedHeight(25 if low else 38)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.setAccessibleName(f"{name}: {d['text']}, {d['lo']} až {d['hi']} stupňů, srážky {num(d['mm'])} mm")

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, h, d = self.width(), self.height(), self.d
        q = datetime.date.fromisoformat(d["d"])
        p.setFont(font(self.font(), 13, True))
        p.setPen(qc("text"))
        p.drawText(QRectF(0, 0, 92, h), Qt.AlignmentFlag.AlignVCenter, self.name)
        p.setFont(font(self.font(), 12))
        p.setPen(qc("muted"))
        p.drawText(QRectF(92, 0, 48, h), Qt.AlignmentFlag.AlignVCenter, f"{q.day}. {q.month}.")
        p.drawPixmap(QPointF(144, (h - 24) / 2), wicon(d["icon"], 24))
        tw = max(0, w - 180 - 76 - 260)
        if tw > 40:
            draw_text(p, 180, (h - 18) / 2, tw, d["text"], font(self.font(), 13), T["muted"])
        x = w - 330
        if d["mm"] > 0:
            p.setFont(font(self.font(), 12))
            p.setPen(QColor(theme.mix(theme.TINT["rain"], T["text"], .15)))
            p.drawText(QRectF(x, 0, 68, h), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignRight, f"{num(d['mm'])} mm")
        p.setFont(font(self.font(), 13))
        p.setPen(qc("muted"))
        p.drawText(QRectF(x + 76, 0, 44, h), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignRight, f"{d['lo']}°")
        bx, bw, r = x + 130, 144, max(1, self.hi - self.lo)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(qc("hover"))
        p.drawRoundedRect(QRectF(bx, h / 2 - 3, bw, 6), 3, 3)
        a, b = bx + (d["lo"] - self.lo) / r * bw, bx + (d["hi"] - self.lo) / r * bw
        g = QLinearGradient(bx, 0, bx + bw, 0)
        for t, c in ((-15, "#818cf8"), (0, "#38bdf8"), (10, "#34d399"), (20, "#fbbf24"), (32, "#f97316")):
            s = (t - self.lo) / r
            if 0 <= s <= 1:
                g.setColorAt(s, QColor(c))
        g.setColorAt(0, QColor(self.tone(self.lo)))
        g.setColorAt(1, QColor(self.tone(self.hi)))
        p.setBrush(g)
        p.drawRoundedRect(QRectF(a, h / 2 - 3, max(6, b - a), 6), 3, 3)
        p.setFont(font(self.font(), 13, True))
        p.setPen(qc("text"))
        p.drawText(QRectF(bx + bw + 10, 0, 44, h), Qt.AlignmentFlag.AlignVCenter, f"{d['hi']}°")
        p.end()

    @staticmethod
    def tone(t):
        s = ((-15, "#818cf8"), (0, "#38bdf8"), (10, "#34d399"), (20, "#fbbf24"), (32, "#f97316"))
        if t <= s[0][0]:
            return s[0][1]
        for (a, c), (b, d) in zip(s, s[1:], strict=False):
            if t <= b:
                return theme.mix(c, d, (t - a) / (b - a))
        return s[-1][1]


def radar_image(b):
    """Snímek ČHMÚ → jen srážky na průhledném podkladu."""
    im = QImage.fromData(b)
    if im.isNull() or im.width() < 598 or im.height() < 460:
        return None
    if im.format() == QImage.Format.Format_Indexed8:
        # černé popisky a šedý okraj mimo dosah radarů pryč
        im.setColorTable([0 if (c & 0xffffff) in (0, 0xc4c4c4, 0xffffff) else c for c in im.colorTable()])
    return im.copy(0, 82, weather.RW, weather.RH).convertToFormat(QImage.Format.Format_ARGB32_Premultiplied)


_map = {}


def base_map():
    if not _map:
        with open(os.path.join(core.DATA, "mapa.json"), encoding="utf-8") as f:
            d = json.load(f)
        for k in ("staty", "kraje"):
            _map[k] = [QPolygonF([QPointF(*weather.pixel(l[i + 1], l[i])) for i in range(0, len(l), 2)]) for l in d[k]]
        _map["mesta"] = [(n, *weather.pixel(a, o)) for n, a, o in d["mesta"]]
    return _map


LANDS = (("ČESKO", 49.62, 15.2), ("SLOVENSKO", 48.68, 18.75), ("RAKOUSKO", 48.28, 14.9), ("NĚMECKO", 50.95, 12.1), ("POLSKO", 51.15, 17.3))
CREDIT = {"mapa": "© OpenStreetMap contributors", "letecka": "Sentinel-2 cloudless 2017, EOX"}


def load_base(kind):
    """Obrázek podkladu pro celý radar; na disku se drží 30 dní. Volat z pracovního vlákna."""
    f = os.path.join(config.data_dir(), f"podklad-{kind}.jpg")
    if os.path.exists(f) and time.time() - os.path.getmtime(f) < 30 * 86400:
        im = QImage(f)
        if not im.isNull():
            return im
    try:
        if kind == "mapa":
            size, l = weather.tiles()
            with ThreadPoolExecutor(4) as ex:
                got = list(ex.map(lambda t: (net.fetch(t[0])[0], t[1], t[2]), l))
            im = QImage(*size, QImage.Format.Format_RGB32)
            im.fill(QColor("#d4dadc"))
            p = QPainter(im)
            for b, x, y in got:
                p.drawImage(QPointF(x, y), QImage.fromData(b))
            p.end()
        else:
            im = QImage.fromData(net.fetch(weather.photo_url(), timeout=60)[0])
        if im.isNull():
            raise ValueError("podklad nejde přečíst")
        im.save(f + ".tmp", "JPG", 90)
        os.replace(f + ".tmp", f)
        return im
    except Exception:
        if os.path.exists(f):           # starší je lepší než žádný
            return QImage(f)
        raise


class RadarMap(QWidget):
    def __init__(self, page):
        super().__init__()
        self.page, self.most = page, {"big": 860, "line": 300}.get(page.view, 620)
        p = QSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.setSizePolicy(p)
        self.setFixedHeight(420)
        self.setAccessibleName("Radarový snímek srážek nad Českem")

    def resizeEvent(self, _e):
        self.setFixedHeight(max(180, min(self.most, int(self.width() * weather.RH / weather.RW))))

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform)
        k = min(self.width() / weather.RW, self.height() / weather.RH)
        w, h = weather.RW * k, weather.RH * k
        ox, oy = (self.width() - w) / 2, (self.height() - h) / 2
        r = QRectF(ox, oy, w, h)                # jen mapa, bez prázdných okrajů
        path = QPainterPath()
        path.addRoundedRect(r, 12, 12)
        p.setClipPath(path)
        pg = self.page
        kind, base = pg.kind(), pg.base
        grey = base is None and kind != "tmava"
        plain = base is not None and kind == "mapa"             # mapa má hranice i popisky vlastní
        p.fillRect(r, QColor("#73777c") if grey else QColor(theme.mix(T["surface2"], T["bg"], .5)))
        if base is not None:
            p.drawPixmap(r, base, QRectF(base.rect()))
            p.fillRect(r, QColor(255, 255, 255, 60) if plain else QColor(0, 0, 0, 40))
        ink = QColor("#ffffff") if grey or base is not None else qc("text")
        dark = grey or base is not None or QColor(T["bg"]).lightnessF() < .5
        p.save()
        p.translate(ox, oy)
        p.scale(k, k)
        m = base_map()
        fr = pg.frame()
        if fr:
            p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, False)
            p.setOpacity(.78 if base is not None else .85)
            p.drawPixmap(0, 0, fr[1])
            p.setOpacity(1)
        for key, c, lw in () if plain else (("kraje", QColor(0, 0, 0, 55) if grey else QColor(255, 255, 255, 70) if dark else QColor(0, 0, 0, 60), .8),
                                            ("staty", QColor(45, 48, 52, 215) if grey else QColor(255, 255, 255, 215) if dark else ink, 1.4)):
            pen = QPen(c, lw)
            pen.setCosmetic(True)
            p.setPen(pen)
            for l in m[key]:
                p.drawPolyline(l)
        p.restore()
        c = pg.app.weather.city
        home = tuple(a * k + o for a, o in zip(weather.pixel(c["lat"], c["lon"]), (ox, oy), strict=True)) if c else None
        used = [QRectF(ox, oy, 150, 50), *([QRectF(home[0] - 9, home[1] - 9, 18, 18)] if home else [])]

        def write(s, x, y, size, bold=False, dot=False):
            p.setFont(font(self.font(), size, bold))
            q = QRectF(x - 3, y - size, p.fontMetrics().horizontalAdvance(s) + 12, size + 5)
            if not r.contains(q) or any(q.intersects(u) for u in used):
                return
            used.append(q)
            if dot:
                p.setPen(Qt.PenStyle.NoPen)
                p.setBrush(ink)
                p.drawEllipse(QPointF(x, y - 4), 1.9, 1.9)
                x += 5
            t = QPainterPath()
            t.addText(x, y, p.font(), s)
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.setPen(QPen(QColor(0, 0, 0, 110) if dark else QColor(255, 255, 255, 200), 2.6))
            p.drawPath(t)
            p.fillPath(t, ink)
        if grey:
            for n, la, lo in LANDS:
                x, y = weather.pixel(la, lo)
                write(n, ox + x * k - 34, oy + y * k, 14)
        for n, x, y in () if plain else m["mesta"]:
            write(n, ox + x * k, oy + y * k + 4, 12, base is not None, True)
        if home:
            p.setPen(QPen(QColor("#ffffff"), 2))
            p.setBrush(QColor("#ef4444"))
            p.drawEllipse(QPointF(*home), 5.5, 5.5)
        if fr:
            t = datetime.datetime.fromtimestamp(fr[0] / 1000).strftime("%H:%M") + (" výhled" if fr[2] else "")
            p.setFont(font(self.font(), 15, True))
            tw = p.fontMetrics().horizontalAdvance(t) + 24
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(QColor(234, 88, 12, 235) if fr[2] else QColor(0, 0, 0, 175))
            p.drawRoundedRect(QRectF(ox + 12, oy + 12, tw, 30), 15, 15)
            p.setPen(QColor("#ffffff"))
            p.drawText(QRectF(ox + 12, oy + 12, tw, 30), Qt.AlignmentFlag.AlignCenter, t)
        else:
            p.setPen(ink)
            p.setFont(font(self.font(), 14))
            p.drawText(r, Qt.AlignmentFlag.AlignCenter, pg.radar_msg)
        if base is not None:
            s = CREDIT[kind]
            p.setFont(font(self.font(), 11))
            tw = p.fontMetrics().horizontalAdvance(s) + 14
            q = QRectF(r.right() - tw, r.bottom() - 18, tw, 18)
            p.fillRect(q, QColor(255, 255, 255, 190) if plain else QColor(0, 0, 0, 120))
            p.setPen(QColor("#333333" if plain else "#ffffff"))
            p.drawText(q.adjusted(0, 0, -6, 0), Qt.AlignmentFlag.AlignCenter, s)
        p.end()


class Legend(QWidget):
    def __init__(self):
        super().__init__()
        self.setFixedSize(300, 26)

    def paintEvent(self, _e):
        p = QPainter(self)
        w = 200 / len(SCALE)
        for i, (c, _v) in enumerate(SCALE):
            p.fillRect(QRectF(40 + i * w, 8, w + .5, 9), QColor(c))
        p.setFont(font(self.font(), 11))
        p.setPen(qc("muted"))
        p.drawText(QRectF(0, 0, 36, 25), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignRight, "slabé")
        p.drawText(QRectF(245, 0, 55, 25), Qt.AlignmentFlag.AlignVCenter, "krupobití")
        p.end()


class WeatherPage(Page):
    def __init__(self, app):
        super().__init__(app, "Počasí")
        self.src = QComboBox()
        for k, n, d in weather.SOURCES:
            self.src.addItem(n, k)
            self.src.setItemData(self.src.count() - 1, d, Qt.ItemDataRole.ToolTipRole)
        self.src.setToolTip("Odkud brát předpověď")
        self.src.activated.connect(lambda _i: self.pick(self.src.currentData()))
        self.head.addWidget(self.src)
        self.head.addWidget(button("Změnit město", "pin", app.pick_city))
        self.head.addWidget(button("Upravit", "edit", self.edit, tip="Upravit kartu Počasí"))
        self.pix, self.at, self.busy, self.rbusy, self.radar_msg, self.map, self.slide, self.play = [], 0, False, False, "Načítám radar…", None, None, True
        self.radar_at = 0
        self.base, self.bases = None, {}
        self.view, self.cols, self.full = "row", None, [0, 0]
        self.anim = QTimer(self)
        self.anim.timeout.connect(self.step)

    def edit(self):
        d = LayoutDialog(self, "Upravit Počasí", "opt:sky", core.SKY)
        if d.exec():
            self.app.state.put("opt:sky", d.value())
            self.dirty_page()

    def pick(self, k):
        self.app.state.put("opt:wsrc", k)
        self.app.changed_state({"opt:wsrc"})

    # --- načítání
    def shown(self):
        super().shown()
        self.load()

    def kind(self):
        k = self.app.state.get("opt:map", "mapa")
        return k if k in dict(weather.MAPS) else "mapa"

    def pick_map(self, k):
        self.app.state.put("opt:map", k)
        self.set_map()

    def set_map(self):
        """Načte podklad radaru; než dorazí nebo když to nejde, je vidět šedý."""
        k = self.kind()
        self.base = self.bases.get(k)
        for q, b in getattr(self, "map_b", {}).items():
            try:
                b.setChecked(q == k)
            except RuntimeError:
                pass
        if self.map:
            self.map.update()
        if k in CREDIT and not self.base and not self.app.demo and k not in self.asking:
            self.asking.add(k)

            def done(im):
                self.asking.discard(k)
                self.bases[k] = QPixmap.fromImage(im)
                self.set_map()
            workers.run(lambda: load_base(k), done, lambda _e: self.asking.discard(k), pool="radar")

    asking = set()

    def hideEvent(self, e):
        self.anim.stop()
        super().hideEvent(e)

    def load(self):
        w = self.app.weather
        if self.pix and self.play:
            self.anim.start(450)
        if self.app.demo:
            if not self.pix:
                self.radar_ready(w.frames)
            return
        if not w.city:
            return
        if not self.busy:
            self.busy = True

            def done(_x):
                self.busy = False
                self.dirty_page()
            workers.run(w.more, done, done, pool="weather")
        if not self.rbusy and time.time() - self.radar_at > 280:
            self.rbusy = True

            def fail(e):
                self.rbusy = False
                self.radar_msg = str(e) if isinstance(e, ValueError) else "Radar se nepodařilo načíst."
                if self.map:
                    self.map.update()
            workers.run(w.load_radar, self.radar_ready, fail, pool="radar")

    def dirty_page(self):
        """Překreslit bez dalšího načítání."""
        self.stale = True
        if self.isVisible():
            y = self.sc.verticalScrollBar().value()
            super().shown()
            QTimer.singleShot(0, lambda: self.sc.verticalScrollBar().setValue(y))
        self.app.pages["home"].dirty()

    def dirty(self):
        self.stale = True
        if self.isVisible():
            y = self.sc.verticalScrollBar().value()
            self.shown()
            QTimer.singleShot(0, lambda: self.sc.verticalScrollBar().setValue(y))

    def radar_ready(self, l):
        self.rbusy, self.radar_at = False, time.time()
        self.pix = [(t, QPixmap.fromImage(im), f) for t, b, f in l if (im := radar_image(b))]
        self.at = max([i for i, x in enumerate(self.pix) if not x[2]], default=0)
        self.radar_msg = "" if self.pix else "Radar se nepodařilo načíst."
        try:
            if self.slide:
                self.slide.setRange(0, max(0, len(self.pix) - 1))
                self.slide.setValue(self.at)
            if self.map:
                self.map.update()
        except RuntimeError:
            pass
        if self.play and self.isVisible() and self.pix:
            self.anim.start(450)

    def frame(self):
        return self.pix[self.at] if self.at < len(self.pix) else None

    def step(self):
        n = len(self.pix)
        if n < 2 or self.slide is None:
            return
        if self.at == n - 1 and getattr(self, "hold", 0) < 3:       # na konci chvíli počkat
            self.hold = getattr(self, "hold", 0) + 1
            return
        self.hold = 0
        self.slide.setValue((self.at + 1) % n)

    def seek(self, i):
        self.at = i
        if self.map:
            self.map.update()

    def toggle(self):
        self.play = not self.play
        self.play_b.ic = "pause" if self.play else "play"
        self.play_b.setIcon(theme.tinted(self.play_b.ic))
        self.play_b.setToolTip("Pozastavit" if self.play else "Přehrát")
        self.anim.start(450) if self.play else self.anim.stop()

    # --- obsah
    def put(self, w, size=0):
        """Přidá kartu; při vzhledu Karty do kratšího ze dvou sloupců, size je odhad výšky (0 = přes celou šířku)."""
        if self.view != "card" or self.width() < 900 or not size:
            self.cols = None
            self.b.addWidget(w)
            return
        if self.cols is None:
            h = QHBoxLayout()
            h.setSpacing(12)
            self.cols, self.full = [QVBoxLayout(), QVBoxLayout()], [0, 0]
            for c in self.cols:
                c.setSpacing(12)
                c.addStretch()
                h.addLayout(c, 1)
            self.b.addLayout(h)
        i = self.full[1] < self.full[0]
        self.cols[i].insertWidget(self.cols[i].count() - 1, w)
        self.full[i] += size

    @property
    def half(self):
        """Šířka jedné karty."""
        return (self.width() - 12) // 2 if self.view == "card" and self.width() >= 900 else self.width()

    def box(self, title, sub="", size=300):
        v = QVBoxLayout()
        low = self.view == "line"
        v.setContentsMargins(20, 9 if low else 15, 20, 9 if low else 15)
        v.setSpacing(5 if low else 9)
        v.addLayout(Flow(label(title, "H2"), label(sub if len(sub) < 40 else "", "Muted"), None, stretch=False))
        if len(sub) >= 40:
            v.addWidget(label(sub, "Muted", True))
        self.put(card(v), size)
        return v

    def fill(self):
        wipe(self.b)
        self.map = self.slide = self.cols = None
        self.view = self.app.view("weather")
        w = self.app.weather
        self.src.setCurrentIndex(max(0, self.src.findData(w.source)))
        c = w.city
        self.sub.setText(c["name"] if c else "")
        if not c:
            self.empty("Vyberte si město a uvidíte předpověď, výstrahy i radar. Platí i pro mobil.", button("Vybrat město", "pin", self.app.pick_city, "Primary"))
            return self.b.addStretch()
        f = w.now()
        if not f:
            self.empty("Předpověď se nepodařilo načíst. Zkontrolujte připojení k internetu." if w.d.get("err") else "Načítám předpověď…")
        lay = core.layout(self.app.state.get("opt:sky"), core.SKY)
        if not any(on for _k, on in lay):
            self.empty("Všechny části karty jsou vypnuté.", button("Upravit Počasí", "edit", self.edit))
        for k, on in lay:
            if not on:
                continue
            if k == "alerts":
                for a in w.alerts():
                    self.alert(a)
                self.risks(w.risks())
            elif k == "sun":
                self.sun(c)
            elif k == "wind" and f and w.more_now().get("days"):
                self.wind(w.more_now())
            elif k == "bio" and f and (w.more_now().get("air") or w.more_now().get("bio")):
                self.bio(w.more_now())
            elif k == "radar":
                self.radar()
            elif k == "words" and w.d.get("words"):
                self.words(w.d["words"])
            elif k == "compare" and len(w.d.get("all") or {}) > 1:
                self.compare(w.d["all"])
            elif k == "now" and f:
                self.now(f, w.d.get("at", 0), w.d.get("err", ""))
            elif k in ("days", "long") and f:
                self.days(f, k == "long")
        self.put(label("Předpověď: MET Norway (Yr), licence CC BY 4.0, a Open-Meteo.com s modely ČHMÚ ALADIN, DWD ICON a ECMWF, licence CC BY 4.0. Vítr, pravděpodobnost srážek a ovzduší: Open-Meteo.com, ovzduší a pyl z evropské služby Copernicus CAMS. Výstrahy, radar a slovní předpověď: otevřená data ČHMÚ. "
                               "Mapy: © OpenStreetMap contributors (openstreetmap.org/copyright), Sentinel-2 cloudless 2017 od EOX IT Services (upravená data Copernicus Sentinel 2017, CC BY 4.0) a Natural Earth. Při nebezpečném počasí se řiďte stránkami ČHMÚ a pokyny záchranářů.", "Version", True))
        return self.b.addStretch()

    def alert(self, a):
        col, name = LEVEL.get(a["level"], LEVEL[2])
        h = QHBoxLayout()
        h.setContentsMargins(18, 14, 18, 14)
        h.setSpacing(14)
        i = label("")
        i.setPixmap(theme.pixmap("alert", col, 34, 1.8))
        h.addWidget(i, 0, Qt.AlignmentFlag.AlignTop)
        v = QVBoxLayout()
        v.setSpacing(3)
        v.addWidget(label(a["event"], "H2", True))
        v.addWidget(label(f"{name} · {when(a['from'], a['to'])}", "Muted", True))
        for t in (a["text"], a["what"]):
            if t:
                v.addWidget(label(t, "", True))
        h.addLayout(v, 1)
        f = card(h)
        for t in f.findChildren(type(i)) if self.view == "line" else ():
            t.setVisible(t.text() not in (a["text"], a["what"]) or not t.text())
        f.setStyleSheet(f"QFrame#Card {{ border: 2px solid {col}; background: {theme.mix(T['surface'], col, .10)}; }}")
        self.put(f)

    def risks(self, l):
        """Mlha, ledovka a sníh, které hrozí podle předpovědi."""
        if not l:
            return
        v = QVBoxLayout()
        v.setContentsMargins(18, 12, 18, 12)
        v.setSpacing(8)
        for r in l:
            h = QHBoxLayout()
            h.setSpacing(12)
            i = label("")
            i.setPixmap(wicon({"fog": "fog", "ice": "sleet", "snow": "snow"}[r["kind"]], 26))
            h.addWidget(i, 0, Qt.AlignmentFlag.AlignTop)
            q = QVBoxLayout()
            q.setSpacing(1)
            q.addWidget(label(weather.RISK[r["kind"]], "H3"))
            q.addWidget(label(weather.risk_text(r, int(time.time() * 1000)), "Muted", True))
            h.addLayout(q, 1)
            v.addLayout(h)
        v.addWidget(label("Odvozeno z předpovědi, není to výstraha ČHMÚ. Co hlídat, vyberete v Nastavení.", "Version", True))
        f = card(v)
        f.setStyleSheet(f"QFrame#Card {{ border: 1px solid {LEVEL[2][0]}; }}")
        self.put(f)

    def facts(self, v, items):
        """Řada údajů: nadpis, hodnota, poznámka."""
        grid = QGridLayout()
        grid.setHorizontalSpacing(18)
        grid.setVerticalSpacing(10)
        n_cols = max(2, min(len(items), self.half // 165))
        for i, (n, x, note) in enumerate(items):
            g = QVBoxLayout()
            g.setContentsMargins(0, 0, 0, 0)
            g.setSpacing(1)
            g.addWidget(label(n, "Caption"))
            g.addWidget(label(x, "H2"))
            if note and self.view != "line":
                g.addWidget(label(note, "Muted", True))
            g.addStretch()
            grid.addLayout(g, i // n_cols, i % n_cols)
            grid.setColumnStretch(i % n_cols, 1)
        v.addLayout(grid)

    def wind(self, m):
        v = self.box("Vítr a srážky", "pravděpodobnost srážek a nárazy větru, Open-Meteo", size=300)
        hs, d = m.get("hours") or [], m["days"][0]
        n = hs[0] if hs else {}
        self.facts(v, [x for x in (
            ("VÍTR TEĎ", f"{n.get('w')} m/s", f"{weather.wind_name(n['dir'])}, {round(n['w'] * 3.6)} km/h" if n.get("dir") is not None else "") if n.get("w") is not None else None,
            ("NÁRAZY DNES", f"{d['g']} m/s", f"{round(d['g'] * 3.6)} km/h") if d["g"] is not None else None,
            ("SRÁŽKY DNES", f"{d['p']} %", "pravděpodobnost") if d["p"] is not None else None) if x])
        if self.view != "line" and len(hs) > 3:
            v.addWidget(Wind(hs[:24]))
        g = QGridLayout()
        g.setHorizontalSpacing(14)
        g.setVerticalSpacing(5)
        for i, x in enumerate(m["days"][:7]):
            t = datetime.date.fromisoformat(x["d"])
            g.addWidget(label("Dnes" if i == 0 else f"{today.DAYS[t.weekday()].capitalize()} {t.day}. {t.month}."), i, 0)
            g.addWidget(label("" if x["p"] is None else f"{x['p']} %", "H3"), i, 1)
            g.addWidget(label("" if x["w"] is None else f"{x['w']} m/s" + (f", nárazy {x['g']}" if x["g"] is not None else ""), "Muted"), i, 2)
            g.addWidget(label(weather.wind_name(x["dir"]) if x["dir"] is not None else "", "Muted"), i, 3)
            g.addWidget(label(f"sníh {num(x['snow'])} cm" if x["snow"] else "", "Muted"), i, 4)
        g.setColumnStretch(4, 1)
        v.addLayout(g)

    def sun(self, c):
        now = int(time.time() * 1000)
        up, down = weather.sun(weather.local(now)[0], c["lat"], c["lon"])
        up2, down2 = weather.sun(weather.local(now + 86_400_000)[0], c["lat"], c["lon"])
        m = weather.moon(now)
        v = self.box("Slunce a měsíc", size=230)
        if self.view != "line":
            v.addWidget(SunMoon(up, down, now, m["a"]))

        def hm(t):
            return f"{datetime.datetime.fromtimestamp(t / 1000):%H:%M}".lstrip("0")

        def dm(s):
            return f"{int(s[8:])}. {int(s[5:7])}."
        long, diff = down - up, round((down2 - up2 - down + up) / 60_000)
        self.facts(v, [("VÝCHOD", hm(up), ""), ("ZÁPAD", hm(down), ""), ("DÉLKA DNE", f"{long // 3_600_000} h {long // 60_000 % 60} min", f"zítra o {abs(diff)} min {'delší' if diff > 0 else 'kratší'}" if diff else ""),
                       ("MĚSÍC", m["name"][0].upper() + m["name"][1:], f"osvětleno {m['lit']} %"), ("ÚPLNĚK", dm(m["full"]), ""), ("NOV", dm(m["new"]), "")])

    def bio(self, m):
        a, b = m.get("air"), m.get("bio")
        v = self.box("Biozátěž, ovzduší a pyl", size=250)
        l = []
        if b:
            l.append(("BIOZÁTĚŽ", weather.BIO[b["level"]].capitalize(), ", ".join(b["why"]) or "počasí se výrazně nemění"))
        if a and a["aqi"] is not None:
            l.append(("OVZDUŠÍ", weather.aqi_name(a["aqi"]).capitalize(), f"evropský index {a['aqi']}, čím méně, tím lépe"))
        if a:
            l.append(("UV INDEX", str(a["uv"]), "nejvíc za 24 hodin"))
            p = {k: n for k, n in weather.POLLEN}
            l.append(("PYL", p[max(a["pollen"], key=lambda x: x[1])[0]].capitalize() if a["pollen"] else "Žádný", ", ".join(f"{p[k]} {x} zrn/m³" for k, x in a["pollen"])))
        self.facts(v, l)
        if a and self.view != "line":
            v.addWidget(label("Teď v µg/m³: " + ", ".join(f"{n} {a[k]}" for k, n in (("pm25", "PM2,5"), ("pm10", "PM10"), ("no2", "NO₂"), ("o3", "ozon")) if a[k] is not None), "Muted", True))
        v.addWidget(label("Biozátěž je vlastní odhad NewsForge z předpovědi, ne biopředpověď ČHMÚ ani zdravotní rada.", "Version", True))

    def now(self, f, at, err):
        v = QVBoxLayout()
        v.setContentsMargins(22, 16, 22, 14)
        v.setSpacing(12)
        h = QHBoxLayout()
        h.setSpacing(18)
        i = label("")
        i.setPixmap(wicon(f["icon"], 74, 1.4))
        h.addWidget(i)
        t = label(f"{f['t']}°", "H1")
        t.setStyleSheet("font-size: 46px; font-weight: 700;")
        h.addWidget(t)
        q = QVBoxLayout()
        q.setSpacing(2)
        q.addStretch()
        q.addWidget(label((f["text"] or "teď").capitalize(), "H2"))
        d = f["days"][0]
        q.addWidget(label(f"dnes {d['lo']}° až {d['hi']}°", "Muted"))
        q.addStretch()
        h.addLayout(q)
        h.addStretch()
        v.addLayout(h)
        if self.width() < 760:          # v úzkém okně jsou údaje pod teplotou
            h = QHBoxLayout()
            h.setSpacing(24)
            v.addLayout(h)
        for n, x, u in (("POCITOVĚ", f["feels"], "°"), ("VÍTR", f["wind"], " m/s"), ("VLHKOST", f["hum"], " %"), ("SRÁŽKY DNES", d["mm"], " mm")):
            if x is not None:
                q = QVBoxLayout()
                q.setSpacing(2)
                q.addStretch()
                q.addWidget(label(n, "Caption"))
                q.addWidget(label(num(x) + u, "H2"))
                q.addStretch()
                h.addLayout(q)
        if self.width() < 760:
            h.addStretch()
        if len(f["hours"]) > 1 and self.view != "line":
            v.addWidget(Hours(f["hours"]))
        src = weather.SRC_NAME[f["src"]]
        s = f"{src}, načteno {datetime.datetime.fromtimestamp(at):%H:%M}" if at else src
        if f["src"] != self.app.weather.source:
            s += f". {weather.SRC_NAME[self.app.weather.source]} teď neodpovídá, proto je tu náhradní zdroj."
        elif err:
            s += ". Novější předpověď se nepodařilo načíst."
        v.addWidget(label(s, "Version", True))
        self.put(card(v, "Deck"))

    def radar(self):
        v = self.box("Radar", "kde prší a kam to jde", size=int(self.half * .63) + 150)
        self.map_b = {}
        row = []
        for k, n in weather.MAPS:
            b = QPushButton(n)
            b.setObjectName("Chip")
            b.setCheckable(True)
            b.setCursor(Qt.CursorShape.PointingHandCursor)
            b.setChecked(k == self.kind())
            b.clicked.connect(lambda _c=False, k=k: self.pick_map(k))
            self.map_b[k] = b
            row.append(b)
        if self.view != "line":
            v.addLayout(Flow(*row))
        self.map = RadarMap(self)
        v.addWidget(self.map)
        QTimer.singleShot(0, self.set_map)
        self.play_b = tool("pause" if self.play else "play", "Pozastavit" if self.play else "Přehrát", self.toggle)
        self.slide = QSlider(Qt.Orientation.Horizontal)
        self.slide.setRange(0, max(0, len(self.pix) - 1))
        self.slide.setValue(self.at)
        self.slide.valueChanged.connect(self.seek)
        h = QHBoxLayout()
        h.setSpacing(12)
        h.addWidget(self.play_b)
        h.addWidget(self.slide, 1)
        h.addWidget(Legend())
        v.addLayout(h)
        if self.view != "line":
            v.addWidget(label("Poslední dvě hodiny po deseti minutách, oranžový čas je výpočet ČHMÚ na příští hodinu.", "Version", True))

    def days(self, f, far):
        l = f["days"][:10]
        om = (self.app.weather.d.get("all") or {}).get("om")
        more = [d for d in (om or {}).get("days", []) if d["d"] > l[-1]["d"]]
        lo, hi = min(d["lo"] for d in l + more), max(d["hi"] for d in l + more)
        t0 = weather.local(int(time.time() * 1000))[0]

        def name(d):
            n = (datetime.date.fromisoformat(d["d"]) - datetime.date.fromisoformat(t0)).days
            return "Dnes" if n == 0 else "Zítra" if n == 1 else today.DAYS[datetime.date.fromisoformat(d["d"]).weekday()].capitalize()
        def rows(v, ds):
            if self.view in ("big", "card"):
                v.addWidget(Grid([DayTile(d, name(d), self.view == "big") for d in ds], 138 if self.view == "big" else 92))
                return
            v.setSpacing(0)
            for d in ds:
                v.addWidget(Day(d, lo, hi, name(d), self.view == "line"))
        if not far:
            rows(self.box("Další dny", weather.SRC_NAME[f["src"]], size=340), l)
        elif more:
            v = self.box("Dlouhodobý výhled", "Open-Meteo, jen orientačně: takhle daleko se předpovědi často mění")
            rows(v, more)

    def words(self, l):
        v = self.box("Slovy meteorologa", "ČHMÚ, " + next((n for c, n, *_x in weather.REGIONS if c == self.app.weather.city.get("kraj")), ""))
        for x in l:
            v.addWidget(label(x["title"], "H3"))
            for a, t in x["parts"]:
                v.addWidget(label(f"{a}: {t}" if a else t, "", True))
        if l[0]["who"]:
            v.addWidget(label("Předpověď napsal(a) " + l[0]["who"], "Version"))

    def columns(self):
        return max(3, min(7, (self.half - 190) // 112))

    def resizeEvent(self, e):
        super().resizeEvent(e)
        k = self.columns(), self.width() < 760, self.width() < 900
        if k != getattr(self, "fit", k) and self.isVisible():
            QTimer.singleShot(0, self.dirty_page)
        self.fit = k

    def compare(self, all_):
        v = self.box("Srovnání předpovědí", "když se shodnou, dá se na ně víc spolehnout")
        g = QGridLayout()
        g.setHorizontalSpacing(18)
        g.setVerticalSpacing(9)
        ks = [k for k, _n, _d in weather.SOURCES if k in all_]
        ds = sorted({d["d"] for k in ks for d in all_[k]["days"]})[:self.columns()]
        for j, d in enumerate(ds):
            q = datetime.date.fromisoformat(d)
            lb = label(f"{today.DAYS[q.weekday()][:2]} {q.day}. {q.month}.", "Muted")
            lb.setAlignment(Qt.AlignmentFlag.AlignCenter)
            g.addWidget(lb, 0, j + 1)
            g.setColumnStretch(j + 1, 1)
        for i, k in enumerate(ks, 1):
            n = label(weather.SRC_NAME[k], "H3")
            n.setToolTip(next(d for q, _n, d in weather.SOURCES if q == k))
            g.addWidget(n, i, 0)
            m = {d["d"]: d for d in all_[k]["days"]}
            for j, d in enumerate(ds):
                x = m.get(d)
                h = QHBoxLayout()
                h.setSpacing(5)
                h.addStretch()
                if x:
                    ic = label("")
                    ic.setPixmap(wicon(x["icon"], 20))
                    ic.setToolTip(x["text"] + (f", {num(x['mm'])} mm" if x["mm"] else ""))
                    h.addWidget(ic)
                    h.addWidget(label(f"{x['hi']}° / {x['lo']}°"))
                else:
                    h.addWidget(label("–", "Muted"))
                h.addStretch()
                g.addLayout(h, i, j + 1)
        v.addLayout(g)
