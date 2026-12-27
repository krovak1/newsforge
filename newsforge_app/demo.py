"""Smyšlené zprávy ze smyšlených zdrojů pro zkoušky a obrázky do návodu (newsforge --demo)."""
import datetime
import math
import time

from . import core

SRC = [("d1", "Denní listy", "cs"), ("d2", "Ranní kurýr", "cs"), ("d3", "Zprávy 7", "cs"), ("d4", "Moravský den", "cs"), ("d5", "Slovenský posol", "sk"), ("d6", "Technika dnes", "cs"),
       ("d7", "Sportovní archa", "cs")]
NEWS = [
    ("cesko", 14, ["d1|Sníh zasypal Vysočinu, silničáři vyjeli se všemi sypači|V noci napadlo až dvacet centimetrů. Meteorologové čekají další sněžení i ve středu.", "d2|Vysočinu zasypal sníh, sypače vyjely v noci|",
                    "d3|Sypače na Vysočině vyjely, sníh zasypal hlavní tahy|", "d4|Na Vysočině napadlo dvacet centimetrů sněhu|Sníh zasypal silnice, sypače jezdí bez přestávky.", "d5|Vysočinu zasypal sneh, vyšli všetky sypače|"]),
    ("svet", 35, ["d2|Severské země otevřely nejdelší podmořský tunel pro vlaky|Cesta mezi oběma městy se zkrátí na dvanáct minut.", "d1|Nejdelší podmořský tunel pro vlaky je otevřený, vede na severu|",
                  "d5|Severské krajiny otvorili najdlhší podmorský tunel|"]),
    ("sport", 50, ["d7|Hokejisté otočili zápas ze stavu 0:3 a slaví postup|Rozhodující branka padla dvě minuty před koncem.", "d3|Hokejisté otočili zápas z 0:3 a mají postup|"]),
    ("ekonomika", 70, ["d1|Domácnosti loni ušetřily víc než kdykoli za deset let|Podle statistiků za tím stojí hlavně levnější energie.", "d2|Domácnosti loni ušetřily nejvíc za deset let|"]),
    ("slovensko", 95, ["d5|V Tatrách otvorili novú chatu, stojí na mieste starej|Prví turisti tam prespali už cez víkend.", "d4|V Tatrách otevřeli novou chatu na místě staré|"]),
    ("tech", 110, ["d6|Nový čip zvládne překlad řeči i bez internetu|Výrobce slibuje poloviční spotřebu proti dnešním telefonům."]),
    ("veda", 130, ["d6|Astronomové našli planetu, kde den trvá tři hodiny|Obíhá hvězdu vzdálenou čtyřicet světelných let.", "d1|Den na nově objevené planetě trvá tři hodiny, našli ji astronomové|"]),
    ("kultura", 150, ["d2|Divadlo po opravě otevřelo hrou, kterou před sto lety začínalo|Vyprodáno je až do března."]),
    ("region", 160, ["d4|Z Tišnova pojede od jara nová cyklostezka podél Svratky|Hotová má být do velikonoc."]),
    ("cesko", 175, ["d3|Muzeum hledá pamětníky první elektrické tramvaje|"]), ("cesko", 190, ["d2|Vánoční stromy letos skončí jako palivo v teplárně|Města je budou svážet do poloviny ledna."]),
    ("cesko", 205, ["d1|Na úřadech půjde vyřídit většina věcí bez papírů|"]), ("svet", 215, ["d3|V Alpách platí po bouři vysoký stupeň lavinového nebezpečí|"]),
    ("svet", 230, ["d1|Japonsko vyzkoušelo vlak bez řidiče v běžném provozu|"]), ("svet", 260, ["d2|Lisabon omezí auta v historickém centru|"]),
    ("sport", 270, ["d7|Biatlonistka ujela soupeřkám v posledním kole|"]), ("sport", 280, ["d7|Fotbalový klub otevřel nový stadion dětem|"]), ("sport", 300, ["d7|Na běžky je nejlepší podmínky za pět let|"]),
    ("ekonomika", 310, ["d1|Pekaři zdražovat nechtějí, mouka zlevnila|"]), ("ekonomika", 330, ["d2|Vlaky přepravily rekordní počet lidí|"]), ("ekonomika", 345, ["d4|Strojírna přijme dvě stě lidí|"]),
    ("tech", 350, ["d6|Desktop na Linuxu má nový správce oken|"]), ("tech", 360, ["d6|Starší telefony dostanou aktualizaci navíc|"]), ("tech", 380, ["d6|Mapy bez internetu ukážou i turistické trasy|"]),
    ("slovensko", 390, ["d5|Košice opravia historické električky|"]), ("slovensko", 400, ["d5|Na Orave otvorili zimný skanzen|"]), ("slovensko", 420, ["d5|Dunaj po rokoch zamrzol pri brehu|"]),
    ("kultura", 430, ["d2|Filmový festival promítne němé grotesky s živou hudbou|"]), ("kultura", 440, ["d1|Knihovna půjčuje i hudební nástroje|"]), ("veda", 450, ["d6|Včely poznají počasí dřív než radar, zjistili vědci|"]),
    ("veda", 470, ["d6|Robot prozkoumal zatopenou jeskyni|"]), ("magazin", 480, ["d2|Babiččino cukroví vydrží déle, když se nespěchá|"]),
]


def load(feeds, state):
    feeds.builtin = [{"id": i, "name": n, "lang": l, "site": f"https://{i}.example", "group": "zpravy", "on": True, "feeds": [{"url": f"https://example.org/{i}"}]} for i, n, l in SRC]
    now, out = int(time.time() * 1000), []
    lang = {i: l for i, _n, l in SRC}
    feeds.rep.d = {"rating": {f"{i}.example": g for i, g in (("d1", "A"), ("d2", "A-"), ("d3", "B+"), ("d4", "B"), ("d7", "A"))}}
    for cat, m, items in NEWS:
        for k, x in enumerate(items):
            s, t, d = x.split("|")
            u = f"https://example.org/{s}/{core.slug(t)}"
            out.append(core.Article(core.article_id(u), t, u, d, "", now - (m + k * 7) * 60_000, s, cat, lang[s]))
    feeds.arts, feeds.last = sorted(out, key=lambda a: -a.ts), now - 120_000
    feeds.save = lambda: None
    state.items.setdefault("topic:sníh", [now, True])
    for a in feeds.arts[20:27]:
        state.items.setdefault("read:" + a.id, [now, [a.title, a.cat, a.src]])


def sky(w):
    """Vymyšlené počasí s výstrahou a radarem."""
    now = int(time.time() * 1000)
    d0 = datetime.date.today()
    w.state.items.setdefault("opt:city", [now, {"name": "Lomnice", "lat": 49.405, "lon": 16.414, "kraj": "RPJM"}])
    h0 = now // core.HOUR * core.HOUR

    def f(src, k, n):
        hours = [{"h": h0 + i * core.HOUR, "t": round(-2 + k + 3 * math.sin((i - 3) / 3.8)), "icon": ("snow", "cloud", "partly", "moon", "cloud", "snow")[i // 5 % 6], "mm": round(max(0, math.sin(i / 3)) * 1.4, 1)
                  if i // 5 % 6 in (0, 5) else 0.0} for i in range(48)]
        p = [("sněžení", "snow", 5.2), ("polojasno", "partly", 0), ("skoro jasno", "sun", 0), ("zataženo", "cloud", .3), ("déšť se sněhem", "sleet", 3.1), ("přeháňky", "rain", 2.4), ("mlha", "fog", 0)]
        days = [{"d": str(d0 + datetime.timedelta(i)), "hi": round(1 + k + 4 * math.sin(i / 2.2)), "lo": round(-6 + k + 3 * math.sin(i / 2.5)), "mm": p[i % 7][2] * 1.0, "icon": p[i % 7][1], "text": p[i % 7][0]} for i in range(n)]
        return {"src": src, "t": hours[0]["t"], "text": "sněžení", "icon": "snow", "wind": 4, "hum": 88, "feels": hours[0]["t"] - 4, "hours": hours, "days": days}
    a = {k: f(k, x, n) for k, x, n in (("yr", 0, 10), ("chmi", 1, 3), ("om", 0, 16), ("dwd", -1, 7), ("ecmwf", 1, 10))}
    more = {"hours": [{"h": h0 + i * core.HOUR, "p": max(0, min(100, round(55 + 50 * math.sin(i / 4)))), "w": round(4 + 2.5 * math.sin(i / 5)), "g": round(9 + 5 * math.sin(i / 5)), "dir": (290 + i * 6) % 360} for i in range(48)],
            "days": [{"d": str(d0 + datetime.timedelta(i)), "p": (95, 20, 5, 35, 80, 70, 10)[i], "w": (7, 4, 3, 5, 6, 5, 2)[i], "g": (14, 8, 6, 9, 13, 10, 5)[i], "dir": (300, 320, 10, 200, 250, 270, 90)[i], "snow": (6.4, 0.0, 0.0, 0.0, 1.5, 0.0, 0.0)[i]} for i in range(7)],
            "risk": [{"kind": "ice", "from": h0 + 3 * core.HOUR, "to": h0 + 9 * core.HOUR, "cm": 0.0}, {"kind": "snow", "from": h0, "to": h0 + 14 * core.HOUR, "cm": 6.4}, {"kind": "fog", "from": h0 + 16 * core.HOUR, "to": h0 + 20 * core.HOUR, "cm": 0.0}],
            "air": {"aqi": 34, "pm10": 21, "pm25": 14, "no2": 11, "o3": 48, "uv": 1, "pollen": []}, "bio": {"level": 1, "why": ["rychle se mění tlak vzduchu", "silně fouká"]}}
    w.d = {"city": w.city, "w": a["yr"], "at": time.time(), "want": "yr", "err": "", "all": a, "more": more,
           "alerts": [{"event": "Silné sněžení", "level": 3, "from": now, "to": now + 14 * core.HOUR, "text": "Ukázková výstraha: v polohách nad 400 metrů napadne 15 až 25 cm nového sněhu.",
                       "what": "Počítejte se zdržením na silnicích.", "area": "Jihomoravský kraj"}],
           "words": [{"title": "Předpověď na dnešek (ukázka)", "from": 0, "to": 0, "sent": 0, "who": "", "parts": [["Počasí", "Zataženo, na většině území sněžení, odpoledne od západu ustávání srážek."],
                      ["", "Nejvyšší teploty -2 až 2 °C."]]}]}
    w.frames = [(now - (12 - i) * 600_000, _blob(i), i > 12) for i in range(19)]


def stocks(m, today, firms):
    """Smyšlené kurzy: pro každou značku stejná řada při každém spuštění."""
    import random

    from . import market
    p = {"HBH.DE": 96.4, "VOW3.DE": 69.44, "HUSQ-B.ST": 32.31, "AT0000A2STH3": 139.27, "CEZ.PR": 1274, "KOMB.PR": 997.5, "^GSPC": 7430.93, "BZ=F": 87.94, "CL=F": 80.63, "RB=F": 2.4259, "TTF=F": 63.82, "GC=F": 3651.5, "EURCZK=X": 24.416,
         "USDCZK=X": 22.821, "BTC-USD": 49947.3}
    now = int(time.time() * 1000)
    for _g, _n, l in market.GROUPS:
        for s, _x in l:
            r = random.Random(s)
            a = p.get(s) or r.uniform(20, 400)
            b = a * (1 + r.uniform(-.03, .03))
            v = [b]
            for i in range(33):
                v.append(v[-1] + (a - v[-1]) / (34 - i) + r.uniform(-1, 1) * a * .002)
            m.q[s] = {"p": a, "d": a - b, "c": (a - b) / b * 100, "s": [*v, a], "t": now, **({"u": "CZK"} if market.is_fund(s) else {})}
    for s, _n in m.watch:
        if market.is_company(s):
            r = random.Random(s)
            a, cur = r.uniform(3, 60) * 1e9, market.currency(s)
            y = [{"d": f"{2021 + i}-12-31", "r": a * (1 + .05 * i), "n": a * r.uniform(.02, .07), "o": a * .08, "e": a * .4, "b": a * .3} for i in range(5)]
            firms.d[s] = {"res": {"cur": cur, "y": y, "q": [{"d": "2026-09-30", "r": a / 4, "n": a * .01}]}, "div": [[now - i * 365 * 86_400_000, 2.4 - i * .1] for i in range(4)],
                          "news": [core.Article(core.article_id(f"https://example.org/{s}/{i}"), f"{market.NAMES[s]}: ukázková zpráva číslo {i + 1}", f"https://example.org/{s}/{i}", "Smyšlená zpráva do ukázky.", "", now - (i + 1) * 9 * core.HOUR, "Ukázkový web", "ekonomika").json() for i in range(3)]}
    m.at = time.time()
    today.d = {"r": {"EUR": 24.47, "USD": 22.915, "GBP": 29.238, "PLN": 5.522, "CHF": 26.459, "HUF": .06675, "SEK": 2.18, "NOK": 2.302, "DKK": 3.273, "JPY": .14164, "CAD": 15.936}, "r_day": "23.12.2026"}


def _blob(i):
    from PyQt6.QtCore import QBuffer, QPointF, Qt
    from PyQt6.QtGui import QColor, QImage, QPainter
    im = QImage(680, 460, QImage.Format.Format_ARGB32)
    im.fill(0)
    p = QPainter(im)
    p.setPen(Qt.PenStyle.NoPen)
    for r, c in ((1.0, "#3000a8"), (.78, "#006cc0"), (.55, "#00a000"), (.33, "#34d800"), (.14, "#e0dc00")):
        p.setBrush(QColor(c))
        for k in range(26):
            y = 90 + k * 14
            p.drawEllipse(QPointF(60 + i * 17 + 46 * math.sin(k * .55) + 18 * math.sin(k * 2.1), y), 46 * r * (1 + .4 * math.sin(k * 1.7)), 20 * r)
    p.end()
    b = QBuffer()
    b.open(QBuffer.OpenModeFlag.WriteOnly)
    im.save(b, "PNG")
    return bytes(b.data())
