"""Počasí: předpovědi z několika zdrojů, výstrahy, slovní předpověď a radar ČHMÚ. Bez Qt.

Čtení odpovědí má dvojče ve Weather.kt; obě hlídá tests/priklady.json.
"""
import calendar
import datetime
import io
import math
import os
import re
import tarfile
import time
import urllib.parse

from . import config, core, net

SOURCES = [("yr", "Yr", "Norský meteorologický ústav"), ("chmi", "ČHMÚ", "model ALADIN, přes Open-Meteo"), ("om", "Open-Meteo", "nejlepší model pro dané místo"),
           ("dwd", "DWD", "německý model ICON, přes Open-Meteo"), ("ecmwf", "ECMWF", "evropský model, přes Open-Meteo")]
SRC_NAME = {k: n for k, n, _d in SOURCES}
MODEL = {"om": "", "chmi": "chmi_aladin_seamless", "dwd": "icon_seamless", "ecmwf": "ecmwf_ifs025"}
WMO = {0: ("jasno", "sun"), 1: ("skoro jasno", "sun"), 2: ("polojasno", "partly"), 3: ("zataženo", "cloud"), 45: ("mlha", "fog"), 48: ("mrznoucí mlha", "fog")}
for _r, _v in ((range(51, 56), ("mrholení", "rain")), (range(56, 58), ("mrznoucí mrholení", "sleet")), (range(61, 66), ("déšť", "rain")), (range(66, 68), ("mrznoucí déšť", "sleet")),
               (range(71, 78), ("sněžení", "snow")), (range(80, 83), ("přeháňky", "rain")), (range(85, 87), ("sněhové přeháňky", "snow")), (range(95, 100), ("bouřky", "storm"))):
    for _i in _r:
        WMO[_i] = _v
OPEN = "https://opendata.chmi.cz/meteorology/weather/"
# kraj: kód slovní předpovědi, podle čeho se pozná název, střed (když název chybí)
REGIONS = [("RPPH", "Hlavní město Praha", "praha", 50.08, 14.43), ("RPSC", "Středočeský kraj", "stredoc central boh", 49.88, 14.9), ("RPCB", "Jihočeský kraj", "jihoc south boh", 49.05, 14.45),
           ("RPPL", "Plzeňský kraj", "plzen", 49.6, 13.25), ("RPKV", "Karlovarský kraj", "karlov", 50.2, 12.75), ("RPUL", "Ústecký kraj", "ustec usti", 50.55, 13.85),
           ("RPLB", "Liberecký kraj", "liber", 50.7, 14.95), ("RPHK", "Královéhradecký kraj", "hrade", 50.35, 15.9), ("RPPU", "Pardubický kraj", "pardub", 49.9, 16.2),
           ("RPVY", "Kraj Vysočina", "vysoc", 49.45, 15.65), ("RPJM", "Jihomoravský kraj", "jihomor south mor", 49.1, 16.65), ("RPOL", "Olomoucký kraj", "olomou", 49.75, 17.1),
           ("RPZL", "Zlínský kraj", "zlin", 49.25, 17.75), ("RPMS", "Moravskoslezský kraj", "moravskosl moravian-sil", 49.85, 18.1)]


# ------------------------------------------------------------------ čas
def local(ts):
    """Místní datum a hodina ve střední Evropě: ('2026-12-27', 14). Vlastní výpočet, Windows databázi pásem nemají."""
    u = datetime.datetime.fromtimestamp(ts // 1000, datetime.timezone.utc).replace(tzinfo=None)

    def sunday(m):
        d = datetime.date(u.year, m, 31)
        return datetime.datetime(u.year, m, 31 - (d.weekday() + 1) % 7, 1)
    x = u + datetime.timedelta(hours=2 if sunday(3) <= u < sunday(10) else 1)
    return x.strftime("%Y-%m-%d"), x.hour


# ------------------------------------------------------------------ předpovědi
def symbol(code):
    """Značka počasí Yr → (česky, ikona)."""
    b = code.split("_")[0]
    simple = {"clearsky": ("jasno", "sun"), "fair": ("skoro jasno", "sun"), "partlycloudy": ("polojasno", "partly"), "cloudy": ("zataženo", "cloud"), "fog": ("mlha", "fog")}
    if b in simple:
        return simple[b]
    if "thunder" in b:
        return "bouřky", "storm"
    sh = "showers" in b
    if "sleet" in b:
        return ("smíšené přeháňky" if sh else "déšť se sněhem"), "sleet"
    if "snow" in b:
        return ("sněhové přeháňky" if sh else "slabé sněžení" if b.startswith("light") else "husté sněžení" if b.startswith("heavy") else "sněžení"), "snow"
    if "rain" in b:
        return ("přeháňky" if sh else "slabý déšť" if b.startswith("light") else "silný déšť" if b.startswith("heavy") else "déšť"), "rain"
    return "", "cloud"


def _night(ic, h):
    return "moon" if ic == "sun" and (h < 6 or h >= 20) else ic


def parse_yr(d, now):
    """Odpověď Locationforecast 2.0 → společný tvar."""
    days, hours, cur = {}, [], None
    for x in d["properties"]["timeseries"]:
        ts = core.when(x["time"])
        i = x["data"]["instant"]["details"]
        n1, n6 = x["data"].get("next_1_hours"), x["data"].get("next_6_hours")
        t = i.get("air_temperature")
        if t is None:
            continue
        day, h = local(ts)
        n = n1 or n6 or {}
        code = (n.get("summary") or {}).get("symbol_code", "")
        text, ic = symbol(code) if code else ("", "cloud")
        mm = float((n.get("details") or {}).get("precipitation_amount") or 0)
        q = days.setdefault(day, {"d": day, "hi": t, "lo": t, "mm": 0.0, "icon": "", "at": 99, "text": ""})
        q["hi"], q["lo"] = max(q["hi"], t), min(q["lo"], t)
        if not n1 and n6 and h <= 18:           # delší krok: krajní teploty za šest hodin
            e = n6.get("details") or {}
            q["hi"], q["lo"] = max(q["hi"], e.get("air_temperature_max", t)), min(q["lo"], e.get("air_temperature_min", t))
        q["mm"] += mm
        c6 = ((n6 or n).get("summary") or {}).get("symbol_code", "")
        if c6 and abs(h - 11) < q["at"]:        # den vystihuje předpověď od dopoledne do odpoledne
            q["at"] = abs(h - 11)
            q["text"], q["icon"] = symbol(c6)
        if ts + core.HOUR <= now:
            continue
        ic = "moon" if ic == "sun" and code.endswith("_night") else ic
        if cur is None:
            cur = {"t": t, "text": text, "icon": ic, "wind": i.get("wind_speed"), "hum": i.get("relative_humidity"), "feels": i.get("apparent_air_temperature")}
        if len(hours) < 48 and n1:
            hours.append({"h": ts, "t": t, "icon": ic, "mm": mm})
    return _pack("yr", cur, hours, days.values(), now)


def parse_om(key, d, now):
    """Odpověď Open-Meteo → společný tvar."""
    c, hh, dd = d.get("current") or {}, d["hourly"], d["daily"]
    hours, days = [], []
    for s, t, w, mm in zip(hh["time"], hh["temperature_2m"], hh["weather_code"], hh["precipitation"], strict=False):
        ts = core.when(s)
        if t is None or w is None or ts + core.HOUR <= now or len(hours) >= 48:
            continue
        hours.append({"h": ts, "t": t, "icon": _night(WMO.get(int(w), ("", "cloud"))[1], local(ts)[1]), "mm": float(mm or 0)})
    for s, w, hi, lo, mm in zip(dd["time"], dd["weather_code"], dd["temperature_2m_max"], dd["temperature_2m_min"], dd["precipitation_sum"], strict=False):
        if None in (w, hi, lo):
            continue
        text, ic = WMO.get(int(w), ("", "cloud"))
        days.append({"d": s, "hi": hi, "lo": lo, "mm": float(mm or 0), "icon": ic, "text": text})
    cur = None
    if c.get("temperature_2m") is not None and c.get("weather_code") is not None:
        text, ic = WMO.get(int(c["weather_code"]), ("", "cloud"))
        cur = {"t": c["temperature_2m"], "text": text, "icon": "moon" if ic == "sun" and c.get("is_day") == 0 else ic, "wind": c.get("wind_speed_10m"), "hum": c.get("relative_humidity_2m"),
               "feels": c.get("apparent_temperature")}
    return _pack(key, cur, hours, days, now)


def _r(x):
    """Zaokrouhlení půlek nahoru, stejné v Pythonu i Kotlinu."""
    return None if x is None else math.floor(x + .5)


def _pack(key, cur, hours, days, now):
    today = local(now)[0]
    days = [{"d": q["d"], "hi": _r(q["hi"]), "lo": _r(q["lo"]), "mm": _r(q["mm"] * 10) / 10, "icon": q["icon"] or "cloud", "text": q["text"]} for q in days if q["d"] >= today][:16]
    if cur is None and hours:
        cur = {"t": hours[0]["t"], "text": "", "icon": hours[0]["icon"], "wind": None, "hum": None, "feels": None}
    if cur is None or not days:
        raise ValueError("předpověď je prázdná")
    return {"src": key, "t": _r(cur["t"]), "text": cur["text"], "icon": cur["icon"], "wind": _r(cur["wind"]), "hum": _r(cur["hum"]), "feels": _r(cur["feels"]),
            "hours": [{"h": q["h"], "t": _r(q["t"]), "icon": q["icon"], "mm": _r(q["mm"] * 10) / 10} for q in hours], "days": days}


def url(key, city):
    la, lo = f"{city['lat']:.3f}", f"{city['lon']:.3f}"
    if key == "yr":
        return f"https://api.met.no/weatherapi/locationforecast/2.0/complete?lat={la}&lon={lo}"
    q = (f"latitude={la}&longitude={lo}&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day"
         "&hourly=temperature_2m,weather_code,precipitation&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum"
         f"&wind_speed_unit=ms&timezone=Europe%2FPrague&forecast_days={4 if key == 'chmi' else 7 if key == 'dwd' else 10 if key == 'ecmwf' else 16}")
    return "https://api.open-meteo.com/v1/forecast?" + q + (f"&models={MODEL[key]}" if MODEL[key] else "")


def forecast(key, city):
    d, now = net.fetch_json(url(key, city)), int(time.time() * 1000)
    return parse_yr(d, now) if key == "yr" else parse_om(key, d, now)


def best(first, city):
    """Vybraný zdroj, a když nejde, další v pořadí."""
    err = None
    for k in [first] + [k for k, _n, _d in SOURCES if k != first]:
        try:
            return forecast(k, city)
        except Exception as e:  # noqa: BLE001
            err = err or e
    raise err


def cities(q):
    d = net.fetch_json("https://geocoding-api.open-meteo.com/v1/search?" + urllib.parse.urlencode({"name": q, "count": 8, "language": "cs", "format": "json"}))
    return [{"name": r["name"], "area": ", ".join(x for x in (r.get("admin2") or r.get("admin1"), r.get("country")) if x), "lat": round(r["latitude"], 3), "lon": round(r["longitude"], 3),
             "kraj": region(r.get("admin1") or "", r["latitude"], r["longitude"]) if r.get("country_code") == "CZ" else ""} for r in d.get("results", [])]


def region(admin, lat, lon):
    """Kód kraje podle názvu, jinak nejbližší střed."""
    a = core.fold(admin)
    for c, _n, keys, _la, _lo in REGIONS:
        if a and any(k in a for k in _keys(keys)):
            return c
    return min(REGIONS, key=lambda r: (r[3] - lat) ** 2 + ((r[4] - lon) * .65) ** 2)[0]


def _keys(s):
    """'jihoc south boh' → ['jihoc', 'south boh']"""
    p = s.split(" ")
    return [p[0], " ".join(p[1:])] if len(p) == 3 else p


# ------------------------------------------------------------------ výstrahy
# začátek kódu obce s rozšířenou působností → kraj; výstrahy bývají i jen pro okresy
ORP = {"11": "RPPH", "21": "RPSC", "31": "RPCB", "32": "RPPL", "41": "RPKV", "42": "RPUL", "51": "RPLB", "52": "RPHK", "53": "RPPU", "61": "RPVY", "62": "RPJM", "71": "RPOL", "72": "RPZL", "81": "RPMS"}


def _in(area, kraj, key):
    """Patří oblast do kraje? Podle kódů obcí, bez nich podle názvu."""
    codes = [g.get("value") for g in area.all("geocode")]
    codes = [c for c in codes if re.fullmatch(r"\d{4}", c)]
    return any(ORP.get(c[:2]) == kraj for c in codes) if codes else key in core.fold(area.get("areadesc"))


def parse_cap(text, kraj, now):
    """Platné výstrahy ČHMÚ pro kraj: [{event, level 2–4, from, to, text, what, area}]. Kraj se pozná podle názvu oblasti."""
    name = next((core.fold(n) for c, n, *_x in REGIONS if c == kraj), "")
    key = name.replace("kraj", "").replace("hlavni mesto", "").strip()
    out = []
    for e in core.scan(text, ("info",)):
        if e.get("language").lower() != "cs":
            continue
        level = 0
        for p in e.all("parameter"):
            if p.get("valuename") == "awareness_level":
                m = re.match(r"\s*(\d)", p.get("value"))
                level = int(m[1]) if m else 0
        if not level and e.get("responsetype").lower() != "none":
            level = {"moderate": 2, "severe": 3, "extreme": 4}.get(e.get("severity").lower(), 0)
        ev = e.get("event")
        if level < 2 or core.fold(ev).startswith(("zadna", "zadny", "vyhled")):
            continue
        start, end = core.when(e.get("onset", "effective")), core.when(e.get("expires"))
        if end and end < now:
            continue
        areas = [a.get("areadesc") for a in e.all("area")]
        mine = [a.get("areadesc") for a in e.all("area") if key and _in(a, kraj, key)]
        if key and not mine:
            continue
        x = {"event": ev, "level": level, "from": start, "to": end, "text": core.clean(e.get("description"), 700), "what": core.clean(e.get("instruction"), 700), "area": core.clean("; ".join(mine or areas), 300)}
        if x not in out:
            out.append(x)
    return sorted(out, key=lambda x: (-x["level"], x["from"], x["event"]))


_ROW = r'href="(%s)"[^<]*</a>\s+(\d{2}-[A-Z][a-z]{2}-\d{4} \d{2}:\d{2})'


def newest(index, pattern):
    """Nejnovější soubor z výpisu složky; jména se po měsíci opakují, rozhoduje datum."""
    best_, at = "", 0
    for m in re.finditer(_ROW % pattern, index):
        t = core.when(m[2].replace("-", " ") + " GMT")
        if t >= at:
            best_, at = m[1], t
    return best_


# ------------------------------------------------------------------ slovní předpověď
def parse_words(d):
    """Text meteorologa pro kraj: {title, from, to, who, parts: [(nadpis, text)]}"""
    p = d["data"]["features"][0]["properties"]
    h = p.get("headline-main") or {}
    parts = [[core.clean(x.get("headline") or "").rstrip(":"), core.clean(x["displayText"], 900)] for x in sorted(p.get("data") or [], key=lambda x: x.get("displayOrder") or 0) if x.get("displayText")]
    return {"title": core.clean(h.get("headline") or ""), "from": core.when(h.get("startTime") or ""), "to": core.when(h.get("endTime") or ""), "sent": core.when(p.get("sent") or ""),
            "who": core.clean(p.get("senderName") or ""), "parts": parts}


# ------------------------------------------------------------------ radar
WEST, SOUTH, EAST, NORTH = 11.267, 48.047, 19.624, 51.458        # výřez s daty, Mercator
RW, RH = 598, 378


def _merc(lat):
    return math.log(math.tan(math.pi / 4 + math.radians(lat) / 2))


def pixel(lat, lon):
    """Poloha ve výřezu radaru v bodech."""
    return (lon - WEST) / (EAST - WEST) * RW, (_merc(NORTH) - _merc(lat)) / (_merc(NORTH) - _merc(SOUTH)) * RH


def slot(now, back=0):
    """Označení snímku v UTC po pěti minutách."""
    t = time.gmtime(now // 1000 // 300 * 300 - back * 60)
    return time.strftime("%Y%m%d.%H%M", t)


def frame_url(s):
    return f"{OPEN}radar/composite/maxz/png_masked/pacz2gmaps3.z_max3d.{s}.0.png"


def future_url(s):
    return f"{OPEN}radar/composite/fct_maxz/png/pacz2gmaps3.fct_z_max.{s}.ft60s10.tar"


def radar(cache, now=None, step=10, count=13):
    """Snímky radaru za poslední dvě hodiny a výhled na hodinu: [(čas ms, bajty PNG, výhled?)]. cache: slovník mezi voláními."""
    now = now or int(time.time() * 1000)
    last = None
    for back in (0, 5, 10, 15, 20, 30):
        s = slot(now, back)
        if s in cache or _png(cache, s):
            last = back
            break
    if last is None:
        raise ValueError("radar ČHMÚ teď není dostupný")
    from concurrent.futures import ThreadPoolExecutor
    want = [slot(now, last + i * step) for i in range(count)]
    with ThreadPoolExecutor(5) as ex:
        list(ex.map(lambda s: s in cache or _png(cache, s), want))
    out = [(_ms(s), cache[s], False) for s in reversed(want) if cache.get(s)]
    f = "f" + want[0]
    if f not in cache:
        try:
            b = net.fetch(future_url(want[0]))[0]
            with tarfile.open(fileobj=io.BytesIO(b)) as t:
                cache[f] = [t.extractfile(m).read() for m in sorted(t.getmembers(), key=lambda m: m.name) if m.isfile() and m.name.endswith(".png") and m.size < 500_000]
        except Exception:  # noqa: BLE001 – výhled je navíc
            cache[f] = []
    out += [(_ms(want[0]) + (i + 1) * 600_000, b, True) for i, b in enumerate(cache[f][:6])]
    for k in [k for k in cache if k not in want and k != f]:
        cache.pop(k)
    return out


def _ms(s):
    return calendar.timegm(time.strptime(s, "%Y%m%d.%H%M")) * 1000


def _png(cache, s):
    try:
        b = net.fetch(frame_url(s), timeout=12)[0]
    except Exception:  # noqa: BLE001 – snímek ještě není nebo chybí
        return False
    if b[:4] == b"\x89PNG":
        cache[s] = b
    return s in cache


# ------------------------------------------------------------------ podklady radaru
MAPS = [("mapa", "Mapa"), ("letecka", "Letecká"), ("seda", "Šedá"), ("tmava", "Tmavá")]
ZOOM = 8


def world(lat, lon, z=ZOOM):
    """Poloha na světové mapě z dlaždic 256 × 256."""
    n = 256 * 2 ** z
    return (lon + 180) / 360 * n, (1 - _merc(lat) / math.pi) / 2 * n


def tiles():
    """Dlaždice OpenStreetMap pro výřez radaru: ((šířka, výška), [(adresa, x, y)])."""
    (x0, y0), (x1, y1) = world(NORTH, WEST), world(SOUTH, EAST)
    return (int(x1 - x0), int(y1 - y0)), [(f"https://tile.openstreetmap.org/{ZOOM}/{x}/{y}.png", x * 256 - x0, y * 256 - y0)
                                         for x in range(int(x0 // 256), int(x1 // 256) + 1) for y in range(int(y0 // 256), int(y1 // 256) + 1)]


def photo_url():
    """Letecký podklad: Sentinel-2 cloudless 2017 od EOX (CC BY 4.0)."""
    e = 20037508.342789244
    x0, x1, y0, y1 = WEST / 180 * e, EAST / 180 * e, _merc(SOUTH) / math.pi * e, _merc(NORTH) / math.pi * e
    (w, h), _l = tiles()
    return (f"https://tiles.maps.eox.at/wms?service=WMS&version=1.1.1&request=GetMap&layers=s2cloudless-2017_3857&styles=&srs=EPSG:3857&bbox={x0:.1f},{y0:.1f},{x1:.1f},{y1:.1f}"
            f"&width={w}&height={h}&format=image/jpeg")


# ------------------------------------------------------------------ uložené údaje
class Weather:
    """Drží poslední údaje na disku, takže jsou vidět hned po spuštění i bez sítě."""
    def __init__(self, state):
        self.state = state
        self.path = os.path.join(config.data_dir(), "pocasi.json")
        self.d = config.read_json(self.path, {}) or {}
        self.frames, self.cache = [], {}

    @property
    def city(self):
        return self.state.get("opt:city")

    @property
    def source(self):
        k = self.state.get("opt:wsrc", "yr")
        return k if k in SRC_NAME else "yr"

    def now(self):
        """Předpověď pro zvolené město, nebo None."""
        return self.d.get("w") if self.city and self.d.get("city") == self.city else None

    def alerts(self):
        n = time.time() * 1000
        return [a for a in self.d.get("alerts") or [] if not a["to"] or a["to"] > n] if self.now() else []

    def save(self):
        config.write_json(self.path, self.d)

    def update(self, force=False):
        """Předpověď jednou za hodinu, výstrahy po půl hodině. Volat z pracovního vlákna."""
        c, now = self.city, time.time()
        if not c:
            return False
        ch = False
        if self.d.get("city") != c:
            self.d = {"city": c}
        if force or self.d.get("want") != self.source or now - self.d.get("at", 0) > 3500:
            try:
                self.d.update(w=best(self.source, c), at=now, want=self.source, err="")
            except Exception as e:  # noqa: BLE001
                self.d["err"] = net.reason(e)
            ch = True
        if c.get("kraj") and now - self.d.get("a_at", 0) > 1700:
            ch = self._alerts(c, now) or ch
        if ch:
            self.save()
        return ch

    def _alerts(self, c, now):
        try:
            try:
                h = {"If-None-Match": self.d["a_tag"]} if self.d.get("a_tag") else {}
                b, r = net.fetch("https://vystrahy-cr.chmi.cz/data2/XOCZ50_OKPR.xml", headers=h, timeout=40)
                self.d["a_tag"] = r.get("ETag") or ""
            except net.NotModified:
                self.d["a_at"] = now
                return False
            except Exception:  # noqa: BLE001 – jinak oficiální archiv otevřených dat
                base = OPEN + "alerts/cap/"
                n = newest(net.fetch(base)[0].decode(), r"alert_cap_50_\d+\.xml")
                b = net.fetch(base + n, timeout=40)[0]
            self.d["alerts"] = parse_cap(b.decode("utf-8", "replace"), c["kraj"], int(now * 1000))
            self.d["a_at"] = now
            return True
        except Exception:  # noqa: BLE001
            self.d["a_at"] = now - 1500        # zkusit znovu za chvíli
            return False

    def more(self):
        """Údaje jen pro kartu Počasí: ostatní předpovědi, slovní předpověď a radar."""
        c, now = self.city, time.time()
        if not c:
            return
        self.update()
        from concurrent.futures import ThreadPoolExecutor

        def one(k):
            try:
                return k, forecast(k, c)
            except Exception:  # noqa: BLE001
                return k, None
        with ThreadPoolExecutor(5) as ex:
            if now - self.d.get("all_at", 0) > 3500:
                self.d["all"] = {k: v for k, v in ex.map(one, SRC_NAME) if v}
                self.d["all_at"] = now
            if c.get("kraj") and now - self.d.get("t_at", 0) > 3 * 3600:
                try:
                    idx = net.fetch(OPEN + "forecast/now/")[0].decode()
                    names = [newest(idx, rf"web_pCK{i}tx_{c['kraj']}_\d+(?:_[A-Z]+)?\.json") for i in range(5)]
                    l = [parse_words(net.fetch_json(OPEN + "forecast/now/" + n)) for n in names if n]
                    self.d["words"] = [x for x in l if x["parts"] and (not x["to"] or x["to"] > now * 1000)]
                    self.d["t_at"] = now
                except Exception:  # noqa: BLE001
                    pass
        self.save()

    def load_radar(self):
        self.frames = radar(self.cache)
        return self.frames
