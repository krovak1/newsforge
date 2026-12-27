"""Finance: kurzy akcií, indexů, měn, kryptoměn a komodit z Yahoo Finance, podílové fondy podle ISIN z Vídeňské burzy. Bez Qt.

Stejná pravidla má NewsForge pro Android (Market.kt), obě verze hlídají společné příklady tests/priklady.json.
Kurz: {"p": cena, "d": změna, "c": změna v %, "s": [průběh dne], "t": čas v ms}, u fondů i "u": měna
"""
import datetime
import html
import math
import os
import re
import threading
import time
import urllib.parse

from . import config, core, net

FUND = "https://www.wienerborse.at/en/market-data/funds-data-provided-by-oekb/quote/?ISIN="
ISIN = re.compile(r"[A-Z]{2}[A-Z0-9]{9}[0-9]")
BASE = "https://query1.finance.yahoo.com/"
UA = f"Mozilla/5.0 (compatible; NewsForge/{config.VERSION}; +{config.URL})"
_file = config.read_json(os.path.join(core.DATA, "burza.json"), {"groups": [], "start": []})
GROUPS = [(g["id"], g["name"], [tuple(x) for x in g["items"]]) for g in _file["groups"]]
NAMES = {s: n for _g, _n, l in GROUPS for s, n in l}
START = [[s, NAMES[s]] for s in _file["start"]]
# klíč, popisek, období a krok pro Yahoo
RANGES = [("1d", "Den", "5m"), ("5d", "Týden", "30m"), ("1mo", "Měsíc", "1d"), ("6mo", "Půl roku", "1d"), ("1y", "Rok", "1d"), ("5y", "5 let", "1wk"), ("max", "Vše", "1mo")]
SUFFIX = {"PR": "CZK", "DE": "EUR", "F": "EUR", "VI": "EUR", "PA": "EUR", "AS": "EUR", "MI": "EUR", "MC": "EUR", "BR": "EUR", "HE": "EUR", "LS": "EUR", "IR": "EUR", "SW": "CHF", "WA": "PLN", "BD": "HUF",
          "ST": "SEK", "CO": "DKK", "OL": "NOK", "TO": "CAD", "HK": "HKD", "T": "JPY", "AX": "AUD"}
KINDS = {"EQUITY": "Akcie", "ETF": "Fond ETF", "INDEX": "Index", "CURRENCY": "Měna", "CRYPTOCURRENCY": "Kryptoměna", "FUTURE": "Komodita", "MUTUALFUND": "Fond"}
SIGN = {"CZK": "Kč", "EUR": "€", "USD": "$", "GBP": "£", "GBp": "p", "JPY": "¥", "PLN": "zł"}


def is_fund(sym):
    return bool(ISIN.fullmatch(sym))


def currency(sym):
    """Měna podle značky; prázdné = body indexu, nebo se to ze značky nepozná."""
    if sym.startswith("^") or sym == "WIG20.WA":
        return ""
    if is_fund(sym):
        return "CZK" if "CZK" in NAMES.get(sym, "") else ""
    if sym == "TTF=F":
        return "EUR"
    if sym.endswith("=X"):
        return sym[3:6] if len(sym) == 8 else ""
    if sym.endswith("=F"):
        return "USD"
    if "." in sym:
        return SUFFIX.get(sym.rsplit(".", 1)[1], "")
    if "-" in sym and sym.rsplit("-", 1)[1] in ("USD", "EUR", "GBP", "CZK"):
        return sym.rsplit("-", 1)[1]
    return "USD"


def number(x, places):
    """12 345,6 s pevnými mezerami."""
    q = math.floor(abs(x) * 10 ** places + .5 + 1e-9)
    a, b = divmod(q, 10 ** places)
    return ("−" if x < 0 and q else "") + f"{a:,}".replace(",", "\u00a0") + ("," + str(b).zfill(places) if places else "")


def places(x):
    a = abs(x)
    return 0 if a >= 10_000 else 1 if a >= 1000 else 2 if a >= 1 else 4


def price(x, sym=""):
    """Cena bez měny; u měnových párů na tři místa."""
    return number(x, 3 if sym.endswith("=X") and 1 <= abs(x) < 1000 else places(x))


def money(x, sym, cur=None):
    s = SIGN.get(c := currency(sym) if cur is None else cur, c)
    return price(x, sym) + ("\u00a0" + s if s else "")


def percent(c):
    return ("+" if c >= .005 else "") + number(c, 2) + "\u00a0%"


def change(q, sym):
    return ("+" if q["d"] > 0 else "") + number(q["d"], places(q["p"]) if abs(q["d"]) >= .01 or q["p"] < 1 else 3)


def _num(x):
    return float(x) if isinstance(x, (int, float)) and not isinstance(x, bool) and math.isfinite(x) else None


def parse_spark(d):
    """Hromadný dotaz → {značka: kurz}. Co nemá cenu, se vynechá."""
    out = {}
    for sym, x in (d.items() if isinstance(d, dict) else ()):
        if not isinstance(x, dict):
            continue
        ts, close = x.get("timestamp") or [], x.get("close") or []
        s = [(t, v) for t, v in zip(ts, map(_num, close), strict=False) if v is not None]
        prev = _num(x.get("previousClose")) or _num(x.get("chartPreviousClose"))
        p = _num(x.get("fulldayPrice")) or (s[-1][1] if s else None)
        if not p:
            continue
        diff = _num(x.get("fulldayChange"))
        if diff is None:
            diff = p - prev if prev else 0.0
        c = _num(x.get("fulldayChangePercent"))
        if c is None:
            c = diff / prev * 100 if prev else 0.0
        out[sym] = {"p": p, "d": diff, "c": c, "s": [v for _t, v in thin(s, 60)], "t": int(s[-1][0]) * 1000 if s else 0}
    return out


def parse_fund(page, old=None):
    """Stránka fondu na Vídeňské burze → (název, kurz). Fond má jednu cenu denně, průběh se proto skládá z dřívějších cen."""
    t = " ".join(html.unescape(re.sub(r"<(script|style)\b.*?</\1\s*>|<!--.*?-->|<[^<>]*>", " ", page, flags=re.S | re.I)).split())
    m = re.search(r"Net Asset Value .{0,60}?Date, Time \D{0,12}?([\d,]+\.\d+|\d+) ([+-]?[\d,.]+) ?% ([+-]?[\d,.]+) (\d\d)/(\d\d)/(\d{4})", t)
    if not m:
        raise ValueError("Fond se na Vídeňské burze nenašel")
    n = re.search(r"([^•|]{3,80}?) Price data", t[:m.start()] if " Price data" in t[:m.start()] else t)
    name = re.findall(r"<h1[^>]*>(.*?)</h1>", page, re.S | re.I)
    name = " ".join(html.unescape(re.sub(r"<[^<>]*>", " ", name[0])).replace("Price data", "").split()) if name else n.group(1).strip() if n else ""
    p, c, d = (float(x.replace(",", "")) for x in m.group(1, 2, 3))
    day = int(datetime.datetime(int(m[6]), int(m[4]), int(m[5]), 12, tzinfo=datetime.timezone.utc).timestamp()) * 1000
    s = list((old or {}).get("s") or [])
    if not old or old.get("t") != day:
        s = (s or [round(p - d, 6)]) + [p]
    u = re.findall(r"\b(CZK|EUR|USD|HUF|PLN|RON|CHF|GBP)\b", name)
    return name, {"p": p, "d": d, "c": c, "s": s[-60:], "t": day, "u": u[-1] if u else "EUR"}


def thin(s, most):
    """Průběh nejvýš o [most] bodech; první a poslední zůstanou."""
    n = len(s)
    return s if n <= most else [s[i * (n - 1) // (most - 1)] for i in range(most)]


def parse_chart(d):
    """Podrobnosti a průběh jednoho kurzu za zvolené období."""
    r = ((d.get("chart") or {}).get("result") or [None])[0] if isinstance(d, dict) else None
    if not r:
        raise ValueError("Pro tuhle značku nejsou data")
    m = r.get("meta") or {}
    q = ((r.get("indicators") or {}).get("quote") or [{}])[0]
    pts = [[int(t) * 1000, v] for t, v in zip(r.get("timestamp") or [], map(_num, q.get("close") or []), strict=False) if v is not None]
    g = {k: _num(m.get(n)) for k, n in (("p", "regularMarketPrice"), ("d", "fulldayChange"), ("c", "fulldayChangePercent"), ("prev", "chartPreviousClose"), ("hi", "regularMarketDayHigh"), ("lo", "regularMarketDayLow"),
                                         ("hi52", "fiftyTwoWeekHigh"), ("lo52", "fiftyTwoWeekLow"), ("vol", "regularMarketVolume"))}
    return {**g, "t": int(m.get("regularMarketTime") or 0) * 1000, "cur": m.get("currency") or "", "place": m.get("fullExchangeName") or "", "name": m.get("longName") or m.get("shortName") or "",
            "kind": KINDS.get(m.get("instrumentType"), ""), "s": thin(pts, 400)}


def parse_search(d):
    """Hledání → [[značka, název, burza, druh]]."""
    out = []
    for x in (d.get("quotes") if isinstance(d, dict) else None) or []:
        s = x.get("symbol") if isinstance(x, dict) else None
        if s and x.get("isYahooFinance", True):
            out.append([s, NAMES.get(s) or x.get("longname") or x.get("shortname") or s, x.get("exchDisp") or "", KINDS.get(x.get("quoteType"), x.get("typeDisp") or "")])
    return out


def find(q):
    """Hledání v přibaleném seznamu, i bez háčků; Yahoo české názvy většinou nezná."""
    w = core.fold(q).split()
    return [[s, n, g, ""] for _k, g, l in GROUPS for s, n in l if w and all(x in core.fold(f"{n} {s} {g}") for x in w)]


def watched(saved):
    """Sledované z nastavení: [[značka, název]]; bez nastavení výchozí výběr."""
    if not isinstance(saved, list):
        return [list(x) for x in START]
    out, seen = [], set()
    for x in saved:
        if isinstance(x, list) and len(x) == 2 and all(isinstance(v, str) and v for v in x) and x[0] not in seen:
            seen.add(x[0])
            out.append([x[0], x[1]])
    return out


def spark_url(syms):
    return BASE + "v8/finance/spark?range=1d&interval=15m&symbols=" + urllib.parse.quote(",".join(syms), safe=",")


def chart_url(sym, rng):
    return BASE + f"v8/finance/chart/{urllib.parse.quote(sym, safe='')}?range={rng}&interval={dict((k, i) for k, _n, i in RANGES)[rng]}"


def search_url(q):
    return BASE + "v1/finance/search?quotesCount=12&newsCount=0&q=" + urllib.parse.quote(q, safe="")


def _json(url):
    return net.fetch_json(url, headers={"User-Agent": UA})


def search(q):
    """Volat z pracovního vlákna. Nejdřív přibalený seznam, pak Yahoo."""
    own = find(q)
    isin = q.strip().upper()
    if is_fund(isin) and not own:
        try:
            own = [[isin, fund(isin)[0], "Vídeňská burza", "Fond"]]
        except Exception:  # noqa: BLE001 – akcie s ISIN zná Yahoo
            pass
    try:
        more = parse_search(_json(search_url(q)))
    except Exception:  # noqa: BLE001 – bez sítě stačí přibalený seznam
        if not own:
            raise
        more = []
    have = {x[0] for x in own}
    return own + [x for x in more if x[0] not in have]


def fund(isin, old=None):
    b, _h = net.fetch(FUND + isin, headers={"User-Agent": UA})
    return parse_fund(b.decode("utf-8", "replace"), old)


def chart(sym, rng):
    return parse_chart(_json(chart_url(sym, rng)))


class Market:
    """Poslední kurzy drží na disku, takže jsou vidět hned a i bez sítě."""
    def __init__(self, state):
        self.state, self.path, self.lock = state, os.path.join(config.data_dir(), "burza.json"), threading.Lock()
        d = config.read_json(self.path, {}) or {}
        q = d.get("q") if isinstance(d, dict) else None
        self.q = {k: v for k, v in q.items() if isinstance(v, dict) and all(x in v for x in "pdcst")} if isinstance(q, dict) else {}
        self.stamp = {k: 0 for k in self.q}
        self.at, self.err = (d.get("at") or 0) if isinstance(d, dict) else 0, ""

    @property
    def watch(self):
        return watched(self.state.get("opt:stocks"))

    def is_watched(self, sym):
        return any(s == sym for s, _n in self.watch)

    def toggle(self, sym, name):
        l = self.watch
        on = not any(s == sym for s, _n in l)
        self.state.put("opt:stocks", l + [[sym, name]] if on else [x for x in l if x[0] != sym])
        return on

    def every(self):
        return max(1, self.state.get("opt:fmin", 5)) * 60

    def update(self, all_groups=False, force=False):
        """Načte kurzy, na které je čas. Volat z pracovního vlákna. Vrací, jestli se něco změnilo."""
        with self.lock:
            now = time.time()
            want = dict.fromkeys([s for s, _n in self.watch] + ([s for _g, _n, l in GROUPS for s, _x in l] if all_groups else []))
            syms = [s for s in want if force or now - self.stamp.get(s, 0) > self.every() - 5]
            got, err = {}, None
            for s in [s for s in syms if is_fund(s)]:       # fondy mají cenu jednou denně, stačí se ptát po třech hodinách
                syms.remove(s)
                if force or now - self.stamp.get(s, 0) > 3 * 3600:
                    try:
                        got[s] = fund(s, self.q.get(s))[1]
                        self.stamp[s] = now
                    except Exception as e:  # noqa: BLE001
                        err = e
                        self.stamp[s] = now - 2.5 * 3600
            for i in range(0, len(syms), 20):
                try:
                    got.update(parse_spark(_json(spark_url(syms[i:i + 20]))))
                    self.stamp.update(dict.fromkeys(syms[i:i + 20], now))
                except Exception as e:  # noqa: BLE001
                    err = e
                    break
            if not syms and not got:
                return False
            self.err = net.reason(err) if err else ""
            if got:
                self.q = {**self.q, **got}
                self.at = now
                config.write_json(self.path, {"at": now, "q": self.q})
            return True


def check():
    """newsforge --burza: vypíše všechny přibalené kurzy. Vrací 1, když některý chybí."""
    got, bad = {}, 0
    syms = [s for _g, _n, l in GROUPS for s, _x in l if not is_fund(s)]
    for i in range(0, len(syms), 20):
        try:
            got.update(parse_spark(_json(spark_url(syms[i:i + 20]))))
        except Exception as e:  # noqa: BLE001
            print(f"CHYBA  kurzy {i // 20 + 1}: {net.reason(e)}")
    for g, _n, l in GROUPS:
        for s, n in l:
            q = got.get(s)
            if is_fund(s):
                try:
                    q = fund(s)[1]
                except Exception as e:  # noqa: BLE001
                    print(f"CHYBA  {s} {n}: {e}")
            bad += not q
            print(f"{'ok   ' if q else 'CHYBA'}  {g:9}{s:14}{n:26}" + (f"{money(q['p'], s, q.get('u')):>16}{percent(q['c']):>10}  {len(q['s'])} bodů" if q else "bez ceny"))
    for name, f in (("graf", lambda: len(chart("CEZ.PR", "1mo")["s"])), ("hledání", lambda: len(search("husqvarna")))):
        try:
            print(f"ok     {name}: {f()}")
        except Exception as e:  # noqa: BLE001
            bad += 1
            print(f"CHYBA  {name}: {net.reason(e)}")
    return 1 if bad else 0
