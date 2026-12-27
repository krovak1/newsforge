"""Okénko se zprávami na ploše: obdoba widgetu z mobilu."""
from PyQt6.QtCore import QPoint, Qt
from PyQt6.QtWidgets import QHBoxLayout, QStyleFactory, QVBoxLayout, QWidget

from . import config, core, theme
from .widgets import StoryCard, card, label, styled_menu, tool, wipe


class Mini(QWidget):
    COUNT = 5

    def __init__(self, app):
        super().__init__(None, Qt.WindowType.Tool | Qt.WindowType.FramelessWindowHint)
        self.app, self.cat, self.at = app, "", 0
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground)
        self.setAttribute(Qt.WidgetAttribute.WA_QuitOnClose, False)
        self.setWindowTitle("NewsForge – zprávy")
        self.setStyle(QStyleFactory.create("Fusion"))
        self.setFixedWidth(380)
        o = QVBoxLayout(self)
        o.setContentsMargins(0, 0, 0, 0)
        v = QVBoxLayout()
        v.setContentsMargins(12, 10, 12, 12)
        v.setSpacing(7)
        h = QHBoxLayout()
        h.setSpacing(6)
        i = label("")
        i.setPixmap(theme.app_pixmap(24))
        h.addWidget(i)
        self.title = label("", "H3")
        h.addWidget(self.title)
        h.addStretch()
        self.menu_b = tool("menu", "Kategorie", self.menu, 17)
        for b in (tool("left", "Předchozí", lambda: self.turn(-1), 17), tool("right", "Další", lambda: self.turn(1), 17), self.menu_b, tool("update", "Načíst nové", lambda: app.refresh(), 17),
                  tool("x", "Zavřít okénko", lambda: app.set_mini(False), 17)):
            h.addWidget(b)
        v.addLayout(h)
        self.l = QVBoxLayout()
        self.l.setSpacing(7)
        v.addLayout(self.l)
        o.addWidget(card(v, "Deck"))
        p = config.get("mini_pos")
        if len(p) == 2:
            self.move(*p)

    def items(self):
        return [s for s in self.app.stories if core.in_cat(s.lead, self.cat)] if self.cat else core.top(self.app.stories, 25)

    def fill(self):
        self.setStyleSheet(theme.stylesheet())
        wipe(self.l)
        l = self.items()
        self.at = self.at if self.at < len(l) else 0
        self.title.setText(core.CAT_NAME.get(self.cat) or core.SPORT_NAME.get(self.cat[6:], "Hlavní zprávy"))
        for s in l[self.at:self.at + self.COUNT]:
            c = StoryCard(self.app, s, "row")
            c.opened.connect(self.app.open_article)
            c.more.connect(lambda s: (self.app.bring(), self.app.show_story(s)))
            c.menu.connect(self.app.article_menu)
            c.saved.connect(self.app.toggle_save)
            self.l.addWidget(c)
        if not l:
            self.l.addWidget(label("Zatím tu nic není.", "Muted"))
        self.adjustSize()

    def turn(self, d):
        n = len(self.items())
        self.at = max(0, min(self.at + d * self.COUNT, max(0, n - 1) // self.COUNT * self.COUNT))
        self.fill()

    def menu(self):
        def pick(k):
            self.cat, self.at = k, 0
            self.fill()
        sports = [(None, n, lambda k=k: pick("sport:" + k)) for k, n in core.SPORTS]
        styled_menu(self, [(None, n, lambda k=k: pick(k)) for k, n in [("", "Hlavní zprávy"), *core.CATS]] + [None] + sports).exec(self.menu_b.mapToGlobal(QPoint(0, self.menu_b.height())))

    def mousePressEvent(self, e):
        if e.button() == Qt.MouseButton.LeftButton and self.windowHandle():
            self.windowHandle().startSystemMove()

    def moveEvent(self, e):
        super().moveEvent(e)
        if self.isVisible():
            config._cfg and config._cfg.__setitem__("mini_pos", [self.x(), self.y()])     # uloží se se vším ostatním při zavření

    def closeEvent(self, e):
        config.put("mini_pos", [self.x(), self.y()])
        super().closeEvent(e)
