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


# ------------------------------------------------------------------ vítr, srážky, ovzduší, biozátěž a rizika
AQI = [(20, "dobré"), (40, "přijatelné"), (60, "zhoršené"), (80, "špatné"), (100, "velmi špatné"), (9999, "extrémně špatné")]
POLLEN = [("alder", "olše"), ("birch", "bříza"), ("grass", "trávy"), ("mugwort", "pelyněk"), ("ragweed", "ambrozie")]
BIO = ["mírná", "střední", "vysoká"]
WINDS = ["severní", "severovýchodní", "východní", "jihovýchodní", "jižní", "jihozápadní", "západní", "severozápadní"]
RISK = {"fog": "Mlha", "ice": "Ledovka a náledí", "snow": "Sněžení"}


def more_urls(city):
    q = f"latitude={city['lat']:.3f}&longitude={city['lon']:.3f}&timezone=Europe%2FPrague"
    return ("https://api.open-meteo.com/v1/forecast?" + q + "&hourly=temperature_2m,precipitation,precipitation_probability,snowfall,weather_code,wind_speed_10m,wind_gusts_10m,wind_direction_10m,visibility,pressure_msl"
            "&daily=precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant,snowfall_sum&wind_speed_unit=ms&past_days=1&forecast_days=7",
            "https://air-quality-api.open-meteo.com/v1/air-quality?" + q + "&current=european_aqi,pm10,pm2_5,nitrogen_dioxide,ozone&hourly=uv_index," + ",".join(k + "_pollen" for k, _n in POLLEN) + "&forecast_days=2")


def aqi_name(x):
    return next(n for m, n in AQI if x <= m)


def wind_name(d):
    return WINDS[int((d + 22.5) // 45) % 8]


def parse_more(fc, air, now):
    """Vítr, pravděpodobnost srážek, rizika na 24 hodin, ovzduší a vlastní odhad biozátěže. fc nebo air může chybět."""
    out = {"hours": [], "days": [], "risk": [], "air": None, "bio": None}
    if air:
        c, hh = air.get("current") or {}, air.get("hourly") or {}
        nxt = [i for i, s in enumerate(hh.get("time") or []) if now < core.when(s) + core.HOUR <= now + 25 * core.HOUR]

        def top(k):
            l = hh.get(k) or []
            return max([l[i] for i in nxt if i < len(l) and l[i] is not None], default=0)
        out["air"] = {"aqi": _r(c.get("european_aqi")), "pm10": _r(c.get("pm10")), "pm25": _r(c.get("pm2_5")), "no2": _r(c.get("nitrogen_dioxide")), "o3": _r(c.get("ozone")), "uv": _r(top("uv_index")),
                      "pollen": [[k, _r(top(k + "_pollen"))] for k, _n in POLLEN if _r(top(k + "_pollen"))]}
    if not fc:
        return out
    hh, dd = fc["hourly"], fc["daily"]
    ts = [core.when(s) for s in hh["time"]]

    def at(k, i, d=None):
        l = hh.get(k) or []
        return l[i] if 0 <= i < len(l) and l[i] is not None else d
    i0 = next((i for i, t in enumerate(ts) if t + core.HOUR > now), len(ts))
    for i in range(i0, min(len(ts), i0 + 48)):
        out["hours"].append({"h": ts[i], "p": _r(at("precipitation_probability", i)), "w": _r(at("wind_speed_10m", i)), "g": _r(at("wind_gusts_10m", i)), "dir": _r(at("wind_direction_10m", i))})
    today = local(now)[0]
    for i, d in enumerate(dd["time"]):
        if d >= today:
            v = [_r((dd.get(k) or [None] * 9)[i]) for k in ("precipitation_probability_max", "wind_speed_10m_max", "wind_gusts_10m_max", "wind_direction_10m_dominant")]
            out["days"].append({"d": d, "p": v[0], "w": v[1], "g": v[2], "dir": v[3], "snow": _r(((dd.get("snowfall_sum") or [None] * 9)[i] or 0) * 10) / 10})
    # rizika na příštích 24 hodin
    span = range(i0, min(len(ts), i0 + 24))
    hit = {"fog": [], "ice": [], "snow": []}
    for i in span:
        c, t = int(at("weather_code", i, 0)), at("temperature_2m", i, 9.0)
        if c in (45, 48) or at("visibility", i, 99999) < 1000:
            hit["fog"].append(i)
        wet = any(at("precipitation", j, 0) - at("snowfall", j, 0) / .7 > .15 and at("temperature_2m", j, 9.0) > 0 for j in range(max(0, i - 6), i))
        if c in (56, 57, 66, 67) or t <= 0 and (51 <= c <= 65 or 80 <= c <= 82 or wet):
            hit["ice"].append(i)
        if at("snowfall", i, 0) > 0:
            hit["snow"].append(i)
    cm = _r(sum(at("snowfall", i, 0) for i in span) * 10) / 10
    for k in ("ice", "snow", "fog"):
        l = hit[k][:1]
        for i in hit[k][1:]:            # první souvislý úsek, mezera do tří hodin se nepočítá
            if i - l[-1] <= 3 or k == "snow":
                l.append(i)
        if l and (k != "snow" or cm >= .5):
            out["risk"].append({"kind": k, "from": ts[l[0]], "to": ts[l[-1]] + core.HOUR, "cm": cm if k == "snow" else 0.0})
    # odhad biozátěže: body za rychlou změnu tlaku a teploty, extrémy, vítr, bouřky a špatné ovzduší
    pts, why = 0, []

    def add(n, s):
        nonlocal pts
        if n:
            pts += n
            why.append(s)
    pr = [at("pressure_msl", i) for i in range(max(0, i0 - 12), min(len(ts), i0 + 24))]
    jump = max([abs(pr[i + 12] - pr[i]) for i in range(len(pr) - 12) if pr[i] is not None and pr[i + 12] is not None], default=0)
    add(3 if jump >= 12 else 2 if jump >= 8 else 1 if jump >= 5 else 0, "rychle se mění tlak vzduchu")
    tt = [at("temperature_2m", i) for i in range(i0, min(len(ts), i0 + 24))]
    dt = max([abs(at("temperature_2m", i) - at("temperature_2m", i - 24)) for i in range(max(24, i0), min(len(ts), i0 + 24)) if at("temperature_2m", i) is not None and at("temperature_2m", i - 24) is not None], default=0)
    add(2 if dt >= 9 else 1 if dt >= 6 else 0, "výrazně se mění teplota")
    tt = [t for t in tt if t is not None]
    if tt:
        add(3 if max(tt) >= 34 else 2 if max(tt) >= 30 else 1 if max(tt) >= 27 else 0, "je horko")
        add(2 if min(tt) <= -15 else 1 if min(tt) <= -8 else 0, "mrzne")
    add(1 if max([at("wind_gusts_10m", i, 0) for i in span], default=0) >= 14 else 0, "silně fouká")
    add(1 if any(at("weather_code", i, 0) >= 95 for i in span) else 0, "hrozí bouřky")
    q = (out["air"] or {}).get("aqi") or 0
    add(2 if q > 60 else 1 if q > 40 else 0, "je horší vzduch")
    out["bio"] = {"level": 2 if pts >= 6 else 1 if pts >= 3 else 0, "why": why}
    return out


def risk_text(r, now):
    s = when_text(r["from"], r["to"], now)
    if r["kind"] == "snow":
        return f"Má napadnout asi {str(r['cm']).replace('.', ',').removesuffix(',0')} cm sněhu, {s}."
    return ("Dohlednost může klesnout pod kilometr" if r["kind"] == "fog" else "Silnice a chodníky mohou klouzat") + f", {s}."


def when_text(a, b, now):
    (d0, _h), (d1, h1), (d2, h2) = local(now), local(max(a, now)), local(b - 1)
    h2 += 1
    return f"{'dnes' if d1 == d0 else 'zítra'} od {h1} do {h2} h" if d1 == d2 else f"od dneška {h1} h do zítřka {h2} h"


def sun(day, lat, lon):
    """Východ a západ slunce (ms) pro datum RRRR-MM-DD, s přesností na minutu až dvě."""
    r = math.radians
    n = (calendar.timegm(time.strptime(day, "%Y-%m-%d")) - 946684800) // 86400 - lon / 360
    m = (357.5291 + .98560028 * n) % 360
    la = (m + 1.9148 * math.sin(r(m)) + .02 * math.sin(r(2 * m)) + .0003 * math.sin(r(3 * m)) + 282.9372) % 360
    noon = n + .0053 * math.sin(r(m)) - .0069 * math.sin(r(2 * la))
    sd = math.sin(r(la)) * math.sin(r(23.4397))
    w = (math.sin(r(-.833)) - math.sin(r(lat)) * sd) / (math.cos(r(lat)) * math.cos(math.asin(sd)))
    w = math.degrees(math.acos(max(-1, min(1, w)))) / 360
    return [int((946728000 + (noon + x) * 86400) * 1000) for x in (-w, w)]


def _moon(ts):
    r, t = math.radians, (ts / 1000 - 946728000) / 86400 / 36525
    d, m, q = 297.8501921 + 445267.1114034 * t, 357.5291092 + 35999.0502909 * t, 134.9633964 + 477198.8675055 * t
    return (d + 6.289 * math.sin(r(q)) - 2.1 * math.sin(r(m)) + 1.274 * math.sin(r(2 * d - q)) + .658 * math.sin(r(2 * d)) + .214 * math.sin(r(2 * q)) + .11 * math.sin(r(d))) % 360


def moon(ts):
    """Měsíc: úhel fáze (0 nov, 180 úplněk), osvětlená část v procentech, název, datum příštího úplňku a novu."""
    a = _moon(ts)
    lit = _r((1 - math.cos(math.radians(a))) * 50)
    name = ("nov" if lit <= 1 else "úplněk" if lit >= 99 else "první čtvrť" if abs(a - 90) < 6 else "poslední čtvrť" if abs(a - 270) < 6 else
            "dorůstající srpek" if a < 90 else "dorůstající měsíc" if a < 180 else "couvající měsíc" if a < 270 else "ubývající srpek")
    nxt = {}
    p = a
    for i in range(1, 31 * 24 + 1):
        q = _moon(ts + i * core.HOUR)
        if p < 180 <= q:
            nxt.setdefault("full", local(ts + i * core.HOUR)[0])
        if q < p:
            nxt.setdefault("new", local(ts + i * core.HOUR)[0])
        p = q
    return {"a": _r(a), "lit": lit, "name": name, "full": nxt.get("full", ""), "new": nxt.get("new", "")}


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

    def more_now(self):
        return (self.d.get("more") or {}) if self.now() else {}

    def risks(self):
        """Mlha, ledovka a sníh z předpovědi, které si uživatel nevypnul."""
        n = time.time() * 1000
        return [r for r in self.more_now().get("risk") or [] if r["to"] > n and self.state.get("opt:" + r["kind"], True)]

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
        every = max(30, self.state.get("opt:wmin", 60)) * 60 - 100
        if force or self.d.get("want") != self.source or now - self.d.get("at", 0) > every:
            try:
                self.d.update(w=best(self.source, c), at=now, want=self.source, err="")
            except Exception as e:  # noqa: BLE001
                self.d["err"] = net.reason(e)
            ch = True
        if force or now - self.d.get("m_at", 0) > every:
            got = []
            for u in more_urls(c):
                try:
                    got.append(net.fetch_json(u))
                except Exception:  # noqa: BLE001 – jedna z částí může chybět
                    got.append(None)
            if any(got):
                self.d["more"] = parse_more(*got, int(now * 1000))
            self.d["m_at"] = now if all(got) else now - every + 600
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
