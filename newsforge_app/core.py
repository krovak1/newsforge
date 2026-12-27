"""Jádro bez Qt a bez sítě: čtení RSS/Atom, třídění do kategorií, spojování stejných zpráv a výběr pro kartu Domů.

Totéž dělá Core.kt v NewsForge pro Android a obě verze hlídá stejný soubor tests/priklady.json.
Kdo tu něco změní, musí to změnit i tam, jinak se v mobilu a v počítači rozejdou uložené a přečtené zprávy.
"""
import datetime
import hashlib
import html
import json
import math
import os
import re
import unicodedata
from dataclasses import dataclass, field, replace

DATA = os.path.join(os.path.dirname(os.path.abspath(__file__)), "data")
HOUR = 3_600_000
KEEP = 3 * 24 * HOUR            # jak staré zprávy se drží
MAX = 3000

CATS = [("cesko", "Česko"), ("slovensko", "Slovensko"), ("svet", "Svět"), ("ekonomika", "Ekonomika"), ("sport", "Sport"),
        ("tech", "Technika"), ("veda", "Věda"), ("kultura", "Kultura"), ("zdravi", "Zdraví"), ("auto", "Auto"),
        ("magazin", "Magazín"), ("nazory", "Názory"), ("region", "Regiony")]
CAT_NAME = dict(CATS)
GROUPS = [("zpravy", "Zpravodajství"), ("magaziny", "Magazíny a reportáže"), ("ekonomika", "Ekonomika"), ("finance", "Finance a burza"), ("sport", "Sport"),
          ("technika", "Technika a věda"), ("auto", "Auto"), ("regiony", "Regiony"), ("vlastni", "Vlastní zdroje")]


@dataclass(frozen=True)
class Article:
    id: str
    title: str
    link: str
    desc: str
    image: str
    ts: int                     # čas vydání v milisekundách
    src: str
    cat: str
    lang: str = "cs"

    def json(self):
        return {"i": self.id, "t": self.title, "l": self.link, "d": self.desc, "m": self.image, "c": self.ts, "s": self.src, "k": self.cat, "g": self.lang}

    @staticmethod
    def of(o):
        return Article(str(o["i"]), str(o["t"]), str(o["l"]), str(o.get("d", "")), str(o.get("m", "")), int(o["c"]), str(o["s"]), str(o["k"]), str(o.get("g", "cs")))


@dataclass
class Story:
    """Jedna událost a všechny zprávy o ní; první je ta, která se ukazuje."""
    items: list
    score: float = 0.0
    tokens: dict = field(default_factory=dict)

    @property
    def lead(self):
        return self.items[0]

    @property
    def sources(self):
        return list(dict.fromkeys(a.src for a in self.items))


def load_sources():
    with open(os.path.join(DATA, "zdroje.json"), encoding="utf-8") as f:
        return json.load(f)


# ------------------------------------------------------------------ text
def fold(s):
    return "".join(c for c in unicodedata.normalize("NFD", s) if not unicodedata.combining(c)).lower()


_TAGS = re.compile(r"<(script|style)\b.*?</\1\s*>|<!--.*?-->|<[^<>]*>", re.S | re.I)


def clean(s, limit=0):
    """HTML → prostý text na jeden řádek. Některé weby mají značky zakódované dvakrát."""
    for _ in range(2):
        s = html.unescape(_TAGS.sub(" ", s))
    s = " ".join(_TAGS.sub(" ", s).replace("\u00ad", "").replace("\u200b", "").split())
    s = re.sub(r"\s+([,.;:!?])", r"\1", s)
    if limit and len(s) > limit:
        cut = s[:limit]
        s = (cut[:cut.rfind(" ")] if " " in cut[limit // 2:] else cut).rstrip(" ,.;:–-") + "…"
    return s


def canonical(link):
    """Adresa bez měřicích parametrů a kotvy: stejný článek má stejnou adresu ze všech kanálů i zařízení."""
    link = link.strip()
    base = link.split("#", 1)[0]
    path, q, query = base.partition("?")
    m = re.match(r"(?i)(https?)://([^/]+)(.*)$", path, re.S)
    if m:
        path = m[1].lower() + "://" + m[2].lower() + m[3]
    keep = [p for p in query.split("&") if p and not re.match(r"(?i)(utm_|fbclid|gclid|seq_no|source=|rss=)", p)]
    return path + ("?" + "&".join(keep) if keep else "")


def article_id(link):
    return hashlib.sha1(canonical(link).encode()).hexdigest()[:16]


# ------------------------------------------------------------------ RSS a Atom
class Node:
    __slots__ = ("name", "attrs", "text", "kids")

    def __init__(self, name, attrs=None):
        self.name, self.attrs, self.text, self.kids = name, attrs or {}, "", []

    def all(self, *names):
        return [k for k in self.kids if k.name in names]

    def get(self, *names):
        for n in names:
            for k in self.kids:
                if k.name == n and k.text.strip():
                    return k.text.strip()
        return ""

    def walk(self):
        yield self
        for k in self.kids:
            yield from k.walk()


_ATTR = re.compile(r"""([\w:.-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")


def scan(text, roots=("item", "entry")):
    """Položky kanálu. Vlastní čtení místo XML parseru: snese i kanály s chybami a cizí entity nikdy nenačítá."""
    out, stack, i, n = [], [], 0, len(text)
    while True:
        j = text.find("<", i)
        if j < 0:
            break
        if stack and j > i:
            stack[-1].text += html.unescape(text[i:j])
        if text.startswith("<![CDATA[", j):
            k = text.find("]]>", j)
            k = n if k < 0 else k
            if stack:
                stack[-1].text += text[j + 9:k]
            i = k + 3
            continue
        if text.startswith("<!--", j):
            k = text.find("-->", j)
            i = n if k < 0 else k + 3
            continue
        k = text.find(">", j)
        if k < 0:
            break
        i, tag = k + 1, text[j + 1:k]
        if tag[:1] in "?!":
            continue
        if tag[:1] == "/":
            name = tag[1:].strip().lower()
            if any(s.name == name for s in stack):
                while stack:
                    e = stack.pop()
                    if e.name == name:
                        break
                if name in roots and not stack:
                    out.append(e)
            continue
        m = re.match(r"[\w:.-]+", tag)
        if not m:
            continue
        name = m[0].lower()
        if not stack and name not in roots:
            continue
        e = Node(name, {a[1].lower(): html.unescape(a[2] if a[2] is not None else a[3]) for a in _ATTR.finditer(tag, m.end())})
        if stack:
            stack[-1].kids.append(e)
        if tag.endswith("/"):
            if not stack:
                out.append(e)
        else:
            stack.append(e)
    return out


def decode(b, ctype=""):
    """Bajty kanálu → text podle hlavičky XML, jinak podle serveru."""
    if b[:3] == b"\xef\xbb\xbf":
        return b[3:].decode("utf-8", "replace")
    m = re.search(rb"""^\s*<\?xml[^>]*encoding\s*=\s*["']([\w-]+)""", b[:200]) or re.search(rb"charset=([\w-]+)", ctype.encode())
    try:
        return b.decode(m[1].decode() if m else "utf-8", "replace")
    except LookupError:
        return b.decode("utf-8", "replace")


_MON = {m: i for i, m in enumerate("jan feb mar apr may jun jul aug sep oct nov dec".split(), 1)}
_RFC = re.compile(r"(\d{1,2})[\s-]+([A-Za-z]{3})[a-z]*[\s-]+(\d{4}|\d{2})\s+(\d{1,2}):(\d{2})(?::(\d{2}))?\s*([A-Za-z]+|[+-]\d{2}:?\d{2})?")
_ISO = re.compile(r"(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?\s*(Z|[+-]\d{2}:?\d{2})?)?", re.I)


def _summer(y, mo, d, h):
    """Letní čas ve střední Evropě: poslední neděle v březnu až poslední neděle v říjnu."""
    def last(m):
        x = datetime.date(y, m, 31)
        return 31 - (x.weekday() + 1) % 7
    return (3, last(3), 2) <= (mo, d, h) < (10, last(10), 3)


def when(s):
    """Čas vydání v ms; 0, když se nedá přečíst. Bez uvedeného pásma platí český čas."""
    m = _RFC.search(s)
    if m:
        mo = _MON.get(m[2].lower(), 0)
        y = int(m[3]) + (2000 if len(m[3]) == 2 else 0)
        d, h, mi, se, z = int(m[1]), int(m[4]), int(m[5]), int(m[6] or 0), m[7] or ""
    else:
        m = _ISO.search(s)
        if not m:
            return 0
        y, mo, d, h, mi, se, z = int(m[1]), int(m[2]), int(m[3]), int(m[4] or 0), int(m[5] or 0), int(m[6] or 0), m[7] or ""
    try:
        t = datetime.datetime(y, mo, d, h, mi, min(se, 59), tzinfo=datetime.timezone.utc)
    except ValueError:
        return 0
    z = z.upper()
    if z[:1] in "+-" and z:
        x = z[1:].replace(":", "")
        off = (int(x[:2]) * 60 + int(x[2:])) * (-1 if z[0] == "-" else 1)
    elif z in ("GMT", "UTC", "UT", "Z"):
        off = 0
    elif z == "CEST":
        off = 120
    elif z == "CET":
        off = 60
    else:
        off = 120 if _summer(y, mo, d, h) else 60
    return int(t.timestamp()) * 1000 - off * 60_000


_IMG = re.compile(r"\.(jpe?g|png|webp|gif|avif)(\?|$)", re.I)


def _http(u):
    u = u.strip()
    if u.startswith("//"):
        u = "https:" + u
    return "https://" + u[7:] if u.lower().startswith("http://") else u if u.lower().startswith("https://") else ""


def _image(e):
    for k in e.all("enclosure", "link"):
        if k.name == "link" and k.attrs.get("rel") != "enclosure":
            continue
        u, t = _http(k.attrs.get("url") or k.attrs.get("href") or ""), k.attrs.get("type", "")
        if u and (t.startswith("image") or not t and _IMG.search(u)):
            return u
    best, size = "", -1
    for k in e.walk():
        if k.name in ("media:content", "media:thumbnail"):
            u, t = _http(k.attrs.get("url", "")), k.attrs.get("type", "")
            w = k.attrs.get("width", "")
            w = int(w) if w.isdigit() else 0
            if u and (t.startswith("image") or k.attrs.get("medium") == "image" or k.name == "media:thumbnail" or not t and _IMG.search(u)) and w > size:
                best, size = u, w
    if best:
        return best
    for k in e.kids:
        if k.name.split(":")[-1] == "image":
            for x in k.walk():
                if x.name.split(":")[-1] in ("link", "title"):
                    continue
                for u in (x.attrs.get("src", ""), x.attrs.get("url", ""), x.attrs.get("href", ""), x.text):
                    if _http(u):
                        return _http(u)
    for k in e.all("description", "content:encoded", "content", "summary"):
        for m in re.finditer(r"<img\b[^>]*>", k.text, re.I):
            a = {x[1].lower(): html.unescape(x[2] if x[2] is not None else x[3]) for x in _ATTR.finditer(m[0])}
            if _http(a.get("src", "")) and a.get("width") not in ("0", "1"):
                return _http(a["src"])
    return ""


def parse(text, src, feed, now):
    """Zprávy z jednoho kanálu. src: zdroj ze zdroje.json, feed: jeho kanál, now: teď v ms."""
    out = []
    for e in scan(text):
        title = clean(e.get("title"))
        link = ""
        for k in e.all("link"):
            u = k.text.strip() or (k.attrs.get("href", "").strip() if k.attrs.get("rel", "alternate") == "alternate" else "")
            if u and not link:
                link = u
        if not link and e.get("guid", "id").startswith("http"):
            link = e.get("guid", "id")
        if link.startswith("//"):
            link = "https:" + link
        if not title or not re.match(r"(?i)https?://", link):
            continue
        tags = [k.text.strip() or k.attrs.get("term", "") for k in e.all("category", "section", "dc:subject")]
        for k in e.all("szn:sections"):
            tags += [v.text.strip() for v in k.kids]
        ts = when(e.get("pubdate", "published", "dc:date", "updated")) or now
        desc = clean(e.get("description", "summary") or e.get("content:encoded", "content"), 280)
        if fold(desc) == fold(title):
            desc = ""
        out.append(Article(article_id(link), title, canonical(link), desc, _image(e), min(ts, now), src["id"],
                           classify(tags, link, src, feed), src.get("lang", "cs")))
    return out


# ------------------------------------------------------------------ kategorie
_WORDS = {
    "sport": "sport fotbal futbal hokej tenis nhl basketbal volejbal hazena hadzana atletika cyklistika biatlon lyzovani lyzovanie formule formula motorsport "
             "ostatni-sporty ostatne-sporty zimni-sporty zimne-sporty mma ms-ve-fotbale liga-mistru liga-majstrov olympijske-hry sportweb",
    "ekonomika": "ekonomika byznys biznis business finance financie firmy trhy burzy energetika reality makroekonomika penize peniaze investice investicie "
                 "podnikani podnikanie nakupovani trhy-a-finance firmy-a-trhy",
    "svet": "svet zahranici zahranicie zahranicni zahranicne ze-sveta zo-sveta evropa europa eu amerika usa rusko ukrajina valka-na-ukrajine vojna-na-ukrajine blizky-vychod "
            "stredni-evropa evropska-unie europska-unia",
    "tech": "tech technika technologie technologie-a-media technologia pocitace mobily mobil internet software hardware hry gaming it umela-inteligence umela-inteligencia ai kyberbezpecnost "
            "internet-a-pc digital",
    "veda": "veda vesmir vat veda-a-technika veda-a-technologie veda-technologie historie historia priroda veda-skoly klima archeologie",
    "kultura": "kultura film filmy serialy hudba divadlo knihy literatura televize televizia umeni umenie vytvarne-umeni showbyznys-a-kultura",
    "zdravi": "zdravi zdravie zdravotnictvi zdravotnictvo medicina koronavirus nemoci",
    "auto": "auto auto-moto automoto autoweb autosalon motorismus auta motoring",
    "magazin": "magazin zivotni-styl zivotny-styl styl lifestyle celebrity spolecnost revue koktejl koktail zajimavosti zaujimavosti zabava prominenti show showbyznys showbiznis zena "
               "cestovani cestovanie bydleni byvanie jidlo gastro relax pribehy kvizy recepty vztahy",
    "nazory": "nazory komentare komentar nazory-a-analyzy analyzy glosy blogy blog nazor publicistika komentare-a-analyzy",
    "region": "regiony regiony-cz region praha brno ostrava plzen olomouc jihomoravsky-kraj prazsky-kraj stredocesky-kraj moravskoslezsky-kraj bratislava kosice zilina nitra trnava trencin presov banska-bystrica",
    "slovensko": "slovensko zo-slovenska na-slovensku",
    "cesko": "cesko ceska-republika cr z-ceska v-cesku",
    "home": "domaci domov domace z-domova zpravy-domov politika krimi kriminalita cerna-kronika kauzy vlada parlament spravy zpravy zpravodajstvi",
}
_BY = {w: c for c, l in _WORDS.items() for w in l.split()}
_WEAK = {"zpravy", "spravy", "zpravodajstvi"}


def slug(s):
    return re.sub(r"[^a-z0-9]+", "-", fold(s)).strip("-")


def classify(tags, link, src, feed):
    home = "slovensko" if src.get("lang") == "sk" else "cesko"
    # krajské kanály Deníku přidávají i celostátní články, ty se třídí podle adresy
    if feed.get("cat") and not (feed["cat"] == "region" and "://www.denik.cz/" in link):
        return feed["cat"]
    for t in tags:
        c = src.get("map", {}).get(t.strip())
        if c:
            return c
    path = re.sub(r"(?i)^https?://", "", link.split("?")[0]).split("/")
    host = path[0].lower().split(".")
    parts = [slug(host[0])] if len(host) > 2 and host[0] != "www" else []
    for seg in [slug(p) for p in path[1:4]]:
        parts.append(seg)
        parts.append(seg.split("-")[0])         # seznamzpravy.cz/clanek/zahranicni-…
    weak = False
    for w in [slug(t) for t in tags] + parts:
        if w in _WEAK:
            weak = True
        elif w in _BY:
            return home if _BY[w] == "home" else _BY[w]
    return home if weak or not src.get("cat") else src["cat"]


# ------------------------------------------------------------------ stejné zprávy
_STOP = set("""aby aj ako ako ale ani asi az bez bol bola boli bude budou budu byl byla byli bylo byt cez co dalsi dnes dva jak jako jeho jej jeji jejich jen jeste jich jim jsem jsou kde kdy
kdo kto ktera ktere ktery kterou ktora ktore ktory kvuli kvoli ma maji mal mala maju mezi medzi mu musi na nad ne nebo nech nejsou neni nie nove novy ich od okolo po pod podle podla pokud pre
pred pres pri pro proc proti preco roce roku rok sa se si som su sve svoj svoje svou ta tak take taky tam te ten tento teraz ti tim to toho tomu tri tu tvrdi uvedl uviedol uz va vam ve viac vice
vsak vsech za ze zo zpravy spravy video foto online live zive vlna lidi lidem lide ludi ludia rekl povedal the and for with""".split())


def stem(w):
    """Hrubý kmen: čeština a slovenština mění hlavně konce slov."""
    return w if w[0].isdigit() else w[:5] if len(w) > 6 else w[:4]


def tokens(s):
    return list(dict.fromkeys(stem(w) for w in re.findall(r"[a-z0-9]+", fold(s)) if len(w) > 2 and w not in _STOP))


SAME = .24              # od jaké podobnosti jde o stejnou událost
SPAN = 36 * HOUR


def group(arts):
    """Spojí zprávy různých médií o téže události. Pořadí zdrojů v seznamu rozhoduje, která se ukáže."""
    arts = sorted(arts, key=lambda a: (a.ts, a.id))
    tt = [tokens(a.title) for a in arts]
    dd = [[t for t in tokens(a.desc[:160]) if t not in set(tt[i])] for i, a in enumerate(arts)]
    df = {}
    for i in range(len(arts)):
        for t in tt[i] + dd[i]:
            df[t] = df.get(t, 0) + 1
    n = max(len(arts), 1)
    idf = {t: math.log(1 + n / c) for t, c in df.items()}
    vec = []
    for i in range(len(arts)):
        v = {t: idf[t] for t in tt[i]}
        v.update({t: .45 * idf[t] for t in dd[i]})
        s = math.sqrt(sum(x * x for x in v.values())) or 1.0
        vec.append({t: x / s for t, x in v.items()})
    index, cl, where = {}, [], []
    common = max(12, n // 25)
    for i, a in enumerate(arts):
        cand = {}
        for t in vec[i]:
            if df[t] <= common:
                for j in index.get(t, ()):
                    cand[j] = cand.get(j, 0) + 1
        best, top = -1, 0.0
        for j in sorted(cand):
            if cand[j] < 2 or a.ts - arts[j].ts > SPAN:
                continue
            sim = sum(x * vec[j].get(t, 0.0) for t, x in vec[i].items())
            c = where[j]
            need = SAME if a.src not in {arts[k].src for k in cl[c]} else .62
            if sim >= need and sim > top:
                best, top = c, sim
        if best < 0:
            best = len(cl)
            cl.append([])
        cl[best].append(i)
        where.append(best)
        for t in vec[i]:
            index.setdefault(t, []).append(i)
    return [Story([arts[i] for i in c]) for c in cl]


def _rank(story, order, now):
    """Vybere hlavní zprávu události a spočítá její důležitost."""
    it = sorted(story.items, key=lambda a: (not a.image, order.get(a.src, 999), -a.ts, a.id))
    n = len({a.src for a in it})
    last = max(a.ts for a in it)
    age = max(0.0, (now - last) / HOUR)
    w = {"cesko": 1.0, "slovensko": .95, "svet": 1.0, "ekonomika": .9, "sport": .62, "region": .5, "magazin": .45, "nazory": .5, "auto": .45}.get(it[0].cat, .7)
    return Story(it, n ** 1.4 * w * (1.15 if it[0].image else 1.0) * math.exp(-age / 11))


def stories(arts, order, now):
    """Události od nejdůležitější. order: {zdroj: pořadí}."""
    return sorted((_rank(s, order, now) for s in group(arts)), key=lambda s: (-s.score, -s.lead.ts, s.lead.id))


# ------------------------------------------------------------------ filtry a výběry
def matches(text, a):
    """Sledované téma: všechna slova musí být v titulku nebo úvodu, bez ohledu na pád."""
    want = tokens(text)
    if not want:
        want = [w for w in re.findall(r"[a-z0-9]+", fold(text))]
    have = set(tokens(a.title + " " + a.desc)) | set(re.findall(r"[a-z0-9]+", fold(a.title)))
    return bool(want) and all(w in have for w in want)


def search(q, arts):
    """Hledání: každé slovo dotazu stačí jako začátek slova v titulku, úvodu nebo názvu zdroje."""
    ws = fold(q).split()
    out = []
    for a in arts:
        t = " " + re.sub(r"[^a-z0-9]+", " ", fold(a.title + " " + a.desc + " " + a.src))
        if ws and all(" " + w in t for w in ws):
            out.append(a)
    return sorted(out, key=lambda a: -a.ts)


def for_you(sts, history, now, n=12):
    """Podle toho, co čtenář otevírá: history = [(titulek, kategorie, zdroj)]. Přečtené sem volající nedává."""
    if len(history) < 5:
        return []
    tok, cat, src = {}, {}, {}
    for t, c, s in history:
        for x in tokens(t):
            tok[x] = tok.get(x, 0) + 1
        cat[c] = cat.get(c, 0) + 1
        src[s] = src.get(s, 0) + 1
    h = len(history)
    out = []
    for s in sts:
        a = s.lead
        ts = tokens(a.title)
        like = sum(min(tok.get(x, 0), 4) for x in ts) / math.sqrt(len(ts) or 1)
        v = (like + 3.0 * cat.get(a.cat, 0) / h + 2.0 * max(src.get(x, 0) for x in s.sources) / h) * math.exp(-max(0, now - a.ts) / HOUR / 20)
        if v > .25:
            out.append((v, s))
    out.sort(key=lambda x: (-x[0], x[1].lead.id))
    per, res = {}, []
    for _v, s in out:                       # od jednoho zdroje nejvýš tři, ať to není výpis jednoho webu
        k = s.lead.src
        if per.get(k, 0) < 3:
            per[k] = per.get(k, 0) + 1
            res.append(s)
    return res[:n]


def top(sts, n=7):
    """Hlavní zprávy: nejvýš dvě ze stejné kategorie mimo domácí a svět."""
    per, out = {}, []
    for s in sts:
        c = s.lead.cat
        if c not in ("cesko", "slovensko", "svet") and per.get(c, 0) >= 2:
            continue
        per[c] = per.get(c, 0) + 1
        out.append(s)
        if len(out) == n:
            break
    return out


def merge(old, new, now, keep=()):
    """Přidá nové zprávy ke starým; opravený titulek se převezme, čas zůstane původní."""
    d = {a.id: a for a in old}
    for a in new:
        o = d.get(a.id)
        if o is None:
            d[a.id] = a
        else:
            # stejný článek může být ve víc kanálech jednoho média: přednost má určitější kategorie
            d[a.id] = replace(a, ts=min(o.ts, a.ts), image=a.image or o.image, cat=o.cat if a.cat in ("cesko", "slovensko") else a.cat)
    keep = set(keep)
    l = [a for a in d.values() if now - a.ts < KEEP or a.id in keep]
    return sorted(l, key=lambda a: (-a.ts, a.id))[:MAX]


# ------------------------------------------------------------------ sport
SPORTS = [("fotbal", "Fotbal"), ("hokej", "Hokej"), ("tenis", "Tenis"), ("basketbal", "Basketbal"), ("motorsport", "Motorsport"), ("cyklistika", "Cyklistika"),
          ("zimni", "Zimní sporty"), ("atletika", "Atletika"), ("bojove", "Bojové sporty"), ("dalsi", "Další sporty")]
SPORT_NAME = dict(SPORTS)
# začátky slov; rozhoduje první slovo adresy, u adres bez sportu první slovo titulku
_SPORT = [("dalsi", "hokejbal florbal volejbal hazen hadzan golf veslov kanoist plavan sachy sipky ragby baseball softbal gymnast krasojazd stolni stolny".split()),
          ("fotbal", "fotbal futbal futsal".split()), ("hokej", "hokej".split()), ("tenis", "tenis wimbledon".split()), ("basketbal", "basket".split()),
          ("motorsport", "motorsport motogp formul dakar rally".split()), ("cyklistika", "cyklist cyklokros".split()),
          ("zimni", "biatlon lyzov lyzia lyziar snowboard skokani skokan bezky slalom zimni zimne krasobrus krasokorc rychlobrus".split()),
          ("atletika", "atlet maraton".split()), ("bojove", "judo judist oktagon boxer boxersk zapasnic".split())]
_SPORT_IS = {"f1": "motorsport", "wrc": "motorsport", "nhl": "hokej", "khl": "hokej", "nba": "basketbal", "nbl": "basketbal", "atp": "tenis", "wta": "tenis", "mma": "bojove", "ufc": "bojove", "box": "bojove",
             "uefa": "fotbal", "fifa": "fotbal", "vodni": "dalsi", "vodny": "dalsi"}


def _sport(words):
    for w in words:
        if w in _SPORT_IS:
            return _SPORT_IS[w]
        for k, l in _SPORT:
            if any(w.startswith(x) for x in l):
                return k
    return ""


def sport_of(a):
    """O jakém sportu zpráva je. Weby mají sport na začátku adresy: /fotbal/…, /clanek/hokej-nhl/…, hokej.cz."""
    return _sport(slug(re.sub(r"(?i)^https?://", "", a.link.split("?")[0])).split("-")) or _sport(slug(a.title).split("-")) or "dalsi"


def in_cat(a, cat):
    """Patří článek do kategorie? sport:hokej je jeden sport."""
    c, _, s = cat.partition(":")
    return a.cat == c and (not s or sport_of(a) == s)


# ------------------------------------------------------------------ vzhled karet
PLAIN = ("home", "news", "sport", "topics", "saved", "search")          # karty se samými zprávami


def view_of(get, page):
    """Vzhled karty: vlastní nastavení karty, u zpráv jinak společné. get: funkce, která vrátí hodnotu ze stavu."""
    v = get("opt:view." + page) or page in PLAIN and get("opt:view")
    return v if v in ("big", "card", "row", "line") else "card" if page in PLAIN else "row"


# ------------------------------------------------------------------ zprávy z okolí
_CAP = re.compile(r"\w+")
_SMALL = {"nad", "pod", "u", "v", "ve", "na", "pri", "za"}


def km(a, b, c, d):
    """Vzdálenost dvou míst v km."""
    x = math.radians(d - b) * math.cos(math.radians((a + c) / 2))
    return 6371 * math.hypot(x, math.radians(c - a))


def stems(w):
    """Začátky, kterými může slovo ze jména obce začínat v různých pádech: Lomnice → lomnic, Hradec → hradec i hradc."""
    if len(w) < 4:
        return [w]
    if w[-1] in "aeiouy":
        s = w[:-1]
        o = {"k": "c", "h": "z", "g": "z"}.get(s[-1])
        return [s, s[:-1] + o] if o else [s]
    if w[-2] == "e" and len(w) > 4:
        return [w, w[:-2] + w[-1]]
    return [w]


class Places:
    """Obce v okolí. list: [jméno, šířka, délka, kraj, obyvatel]"""
    def __init__(self, all_, city, radius):
        n = {}
        for x in all_:
            n[fold(x[0])] = n.get(fold(x[0]), 0) + 1
        self.near = []
        for x in all_:
            d = km(city["lat"], city["lon"], x[1], x[2])
            if d <= radius:
                f = fold(x[0])
                w = _CAP.findall(f)
                self.near.append((x[0], d, [(p, stems(p)) for p in w], n[f] == 1 and len(f) > 4 or x[4] >= 20000))
        self.near.sort(key=lambda p: (p[1], p[0]))

    @staticmethod
    def _at(ws, i, name):
        """Je jméno obce od slova i? Slova jména jdou za sebou a začínají velkým písmenem."""
        if i + len(name) > len(ws):
            return False
        for (p, st), (w, f) in zip(name, ws[i:i + len(name)], strict=False):
            if p in _SMALL:
                if f != p:
                    return False
            elif not w[0].isupper() or len(f) > len(p) + 3 or not any(f.startswith(s) for s in st):
                return False
        return True

    def find(self, text, local):
        """(jméno, vzdálenost) nejbližší obce, o které se v textu píše, jinak None. local: článek je z krajského zdroje."""
        ws = [(m, fold(m)) for m in _CAP.findall(text)]
        hit = []
        for name, d, parts, sure in self.near:
            for i, (w, f) in enumerate(ws):
                if f[:2] == parts[0][0][:2] and w[0].isupper() and self._at(ws, i, parts):
                    j = i + len(parts)
                    # „Lomnice nad Popelkou“ není Lomnice; „Lomnice u Tišnova“ ano, Tišnov je také v okolí
                    if j + 1 < len(ws) and ws[j][1] in _SMALL and ws[j][1] not in ("v", "ve", "na", "za") and ws[j + 1][0][0].isupper():
                        if any(self._at(ws, j + 1, o[2]) for o in self.near):
                            sure = True
                        elif len(parts) == 1:
                            continue
                    hit.append((name, d, sure))
                    break
        if not hit or not (local or any(s for _n, _d, s in hit)):
            return None
        return min(((n, d) for n, d, _s in hit), key=lambda x: (x[1], x[0]))


def near(sts, places, kraj, src_kraj):
    """Události z okolí: píše se v nich o blízké obci, nebo jsou z krajského zdroje. src_kraj: {zdroj: kraj}. Vrací [(událost, obec)]."""
    out = []
    for s in sts:
        best, reg = None, False
        for a in s.items:
            loc = bool(kraj) and src_kraj.get(a.src) == kraj and "://www.denik.cz/" not in a.link
            reg = reg or loc
            f = places.find(a.title + ". " + a.desc, loc)
            if f and (best is None or f[1] < best[1]):
                best = f
        if best or reg:
            # čím blíž, tím déle zpráva zůstane nahoře
            out.append((s.lead.ts + (0 if best is None else 18 if best[1] <= 8 else 10) * HOUR, s, best[0] if best else ""))
    out.sort(key=lambda x: (-x[0], x[1].lead.id))
    return [(s, n) for _t, s, n in out]


# ------------------------------------------------------------------ karta Domů
SECTIONS = [("today", "Dnes: svátek, počasí, kurzy", True), ("market", "Burza: sledované kurzy", True), ("top", "Hlavní zprávy", True), ("near", "Z okolí", True), ("foryou", "Pro vás", True), ("topics", "Sledovaná témata", True),
            ("latest", "Nejnovější", True), ("cat:region", "Regiony", False), ("cat:cesko", "Česko", True), ("cat:svet", "Svět", True), ("cat:slovensko", "Slovensko", True),
            ("cat:ekonomika", "Ekonomika", True), ("cat:sport", "Sport", True), ("cat:tech", "Technika", True), ("cat:veda", "Věda", True), ("cat:kultura", "Kultura", True),
            ("cat:zdravi", "Zdraví", False), ("cat:auto", "Auto", False), ("cat:magazin", "Magazín", False), ("cat:nazory", "Názory", False)]
SEC_NAME = {k: n for k, n, _on in SECTIONS}


# karta Počasí
SKY = [("alerts", "Výstrahy a upozornění", True), ("now", "Teď a po hodinách", True), ("radar", "Radar", True), ("days", "Další dny", True), ("wind", "Vítr a srážky", True), ("sun", "Slunce a měsíc", True), ("bio", "Biozátěž, ovzduší a pyl", True), ("long", "Dlouhodobý výhled", True),
       ("words", "Slovy meteorologa", True), ("compare", "Srovnání předpovědí", True)]

# karta Finance
FIN = [("watch", "Sledované", True), ("praha", "Pražská burza", True), ("indexy", "Světové burzy", True), ("meny", "Měny", True), ("komodity", "Komodity", True), ("krypto", "Kryptoměny", True), ("usa", "Americké akcie", True),
       ("evropa", "Evropské akcie", False), ("fondy", "Fondy", False), ("cnb", "Kurzovní lístek ČNB a převodník", True), ("news", "Zprávy z ekonomiky", True)]


def layout(saved, sections=SECTIONS):
    """Uložené pořadí karty doplněné o řady z novějších verzí."""
    names = {k for k, _n, _on in sections}
    ok = {}
    for x in saved if isinstance(saved, list) else ():
        if isinstance(x, list) and len(x) == 2 and x[0] in names and isinstance(x[1], bool):
            ok[x[0]] = x[1]
    return list(ok.items()) + [(k, on) for k, _n, on in sections if k not in ok]


def ago(ts, now):
    m = (now - ts) // 60_000
    if m < 1:
        return "právě teď"
    if m < 60:
        return f"před {m} min"
    if m < 24 * 60:
        return f"před {m // 60} h"
    d = m // 1440
    return "včera" if d == 1 else f"před {d} dny"


def plural(n, one, few, many):
    return f"{n} {one if n == 1 else few if 2 <= n <= 4 else many}"
