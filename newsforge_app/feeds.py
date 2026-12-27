"""Zprávy: seznam zdrojů, stahování kanálů a uložené články. Bez Qt."""
import json
import os
import re
import threading
import time
from concurrent.futures import ThreadPoolExecutor

from . import config, core, net, reputation

FEED_TYPES = {"Accept": "application/rss+xml, application/atom+xml, application/xml;q=0.9, text/xml;q=0.9, */*;q=0.5"}


def now_ms():
    return int(time.time() * 1000)


class Feeds:
    def __init__(self, state):
        self.state = state
        self.rep = reputation.Reputation(state)
        self.builtin = core.load_sources()
        self.path = os.path.join(config.data_dir(), "clanky.json")
        d = config.read_json(self.path, {}) or {}
        self.arts, self.tags, self.errors, self.last = [], {}, {}, 0
        try:
            self.arts = [core.Article.of(o) for o in d.get("arts", [])]
            self.tags = dict(d.get("tags", {}))
            self.last = int(d.get("last", 0))
        except (KeyError, TypeError, ValueError, AttributeError):
            self.arts, self.tags, self.last = [], {}, 0
        self.lock = threading.Lock()
        self.cancel = threading.Event()

    # --- zdroje
    def sources(self):
        """Všechny zdroje včetně vlastních."""
        own = []
        for u, v in sorted(self.state.keys("own")):
            own.append({"id": "own-" + core.article_id(u), "name": str(v.get("name") or u)[:80], "lang": "sk" if v.get("lang") == "sk" else "cs", "site": u, "group": "vlastni",
                        "on": True, "url": u, "feeds": [{"url": u, **({"cat": v["cat"]} if v.get("cat") in core.CAT_NAME else {})}]})
        return self.builtin + own

    def is_on(self, s):
        """Zapnutý zdroj; krajské zdroje podle zvoleného města jsou zapnuté samy, dokud je uživatel nevypne."""
        c = self.state.get("opt:city") if s.get("kraj") else None
        return self.state.get("src:" + s["id"], s["on"] or bool(c) and c.get("kraj") == s["kraj"])

    def poor(self, s):
        """Zdroj má méně hvězdiček, než je v nastavení nejnižší hodnota. Nehodnocené zdroje se neskrývají."""
        low = self.state.get("opt:stars", 0)
        n = self.rep.of(s)[0] if low else None
        return n is not None and n < low

    def active(self):
        return [s for s in self.sources() if self.is_on(s) and not self.poor(s)]

    def by_id(self):
        return {s["id"]: s for s in self.sources()}

    # --- stahování
    def refresh(self, tick=None, force=False):
        """Stáhne zapnuté kanály. Vrací počet nových zpráv. Volat z pracovního vlákna."""
        if not self.lock.acquire(blocking=False):
            return 0
        try:
            self.cancel.clear()
            jobs = [(s, f) for s in self.active() for f in s["feeds"]]
            now, got, done = now_ms(), [], [0]
            have = {a.src for a in self.arts}

            def one(job):
                s, f = job
                if self.cancel.is_set():
                    return []
                try:
                    r = self._one(s, f, now, force or s["id"] not in have)
                    self.errors.pop(f["url"], None)
                    return r
                except net.NotModified:
                    self.errors.pop(f["url"], None)
                    return []
                except Exception as e:  # noqa: BLE001 – jeden rozbitý web nesmí zdržet ostatní
                    self.errors[f["url"]] = net.reason(e)
                    return []
                finally:
                    done[0] += 1
                    if tick:
                        tick(done[0], len(jobs))
            with ThreadPoolExecutor(10) as ex:
                for l in ex.map(one, jobs):
                    got += l
            if self.cancel.is_set():
                return 0
            old = {a.id for a in self.arts}
            self.arts = core.merge(self.arts, got, now)
            if len(self.errors) < len(jobs):
                self.last = now
            self.save()
            return sum(a.id not in old for a in self.arts)
        finally:
            self.lock.release()

    def _one(self, s, f, now, fresh):
        h = dict(FEED_TYPES)
        t = {} if fresh else self.tags.get(f["url"]) or {}
        if t.get("e"):
            h["If-None-Match"] = t["e"]
        if t.get("m"):
            h["If-Modified-Since"] = t["m"]
        b, r = net.fetch(f["url"], headers=h)
        l = core.parse(core.decode(b, r.get("Content-Type", "")), s, f, now)
        if not l:
            raise ValueError("na adrese není RSS kanál se zprávami")
        self.tags[f["url"]] = {k: v for k, v in (("e", r.get("ETag")), ("m", r.get("Last-Modified"))) if v}
        return l

    def save(self):
        config.write_json(self.path, {"last": self.last, "tags": self.tags, "arts": [a.json() for a in self.arts]})

    def error(self, s):
        """Důvod, proč zdroj nejde načíst; prázdné, když funguje aspoň jeden jeho kanál."""
        e = [self.errors.get(f["url"]) for f in s["feeds"]]
        return e[0] if e and all(e) else ""

    # --- okolí
    def near(self, sts):
        """Události z okolí zvoleného města: [(událost, obec)]."""
        c = self.state.get("opt:city")
        if not c:
            return []
        k = (c["lat"], c["lon"], self.state.get("opt:near", 25))
        if getattr(self, "_near", (None,))[0] != k:
            self._near = (k, core.Places(config.read_json(os.path.join(core.DATA, "obce.json"), []), c, k[2]))
        return core.near(sts, self._near[1], c.get("kraj", ""), {s["id"]: s.get("kraj") for s in self.builtin})

    # --- co ukázat
    def visible(self):
        """Zprávy ze zapnutých zdrojů bez skrytých slov a ve zvolených jazycích."""
        on = {s["id"] for s in self.active()}
        lang = self.state.get("opt:lang", "all")
        mute = [m for m, _v in self.state.keys("mute")]
        l = [a for a in self.arts if a.src in on and (lang == "all" or a.lang == lang)]
        return [a for a in l if not any(core.matches(m, a) for m in mute)] if mute else l

    def order(self):
        return {s["id"]: i for i, s in enumerate(self.sources())}


def discover(url):
    """Z adresy webu nebo kanálu zjistí (adresa kanálu, název)."""
    url = url.strip()
    if not re.match(r"(?i)https?://", url):
        url = "https://" + url
    b, h = net.fetch(url)
    text = core.decode(b, h.get("Content-Type", ""))
    fake = {"id": "x", "lang": "cs"}
    if core.parse(text, fake, {}, now_ms()):
        head = re.split(r"(?i)<(?:item|entry)\b", text, maxsplit=1)[0]
        m = re.search(r"(?is)<title[^>]*>(.*?)</title>", head)
        t = core.clean(re.sub(r"<!\[CDATA\[|\]\]>", "", m[1])) if m else ""
        return url, t or re.sub(r"(?i)^https?://(www\.)?", "", url).split("/")[0]
    import urllib.parse
    for m in re.finditer(r"(?i)<link\b[^>]*>", text):
        a = {x[1].lower(): x[2] if x[2] is not None else x[3] for x in core._ATTR.finditer(m[0])}
        if re.search(r"(rss|atom)\+xml", a.get("type", "")) and a.get("href"):
            u = urllib.parse.urljoin(url, core.html.unescape(a["href"]))
            if u != url:
                b, h = net.fetch(u)
                if core.parse(core.decode(b, h.get("Content-Type", "")), fake, {}, now_ms()):
                    t = re.search(r"(?is)<title[^>]*>(.*?)</title>", text)
                    return u, (core.clean(t[1], 60) if t else "") or a.get("title") or u
    raise ValueError("Na téhle adrese jsem žádný RSS kanál nenašel.")


def check():
    """Zkouška všech vestavěných kanálů: python newsforge.py --zdroje"""
    bad = 0
    for s in core.load_sources():
        for f in s["feeds"]:
            try:
                b, h = net.fetch(f["url"], headers=FEED_TYPES)
                l = core.parse(core.decode(b, h.get("Content-Type", "")), s, f, now_ms())
                newest = (now_ms() - max(a.ts for a in l)) / core.HOUR if l else 0
                ok = bool(l) and newest < 24 * 21
                print(f"{'OK   ' if ok else 'CHYBA'} {s['name']:28} {len(l):4} zpráv, nejnovější před {newest:.0f} h, s obrázkem {sum(bool(a.image) for a in l)}  {f['url']}")
            except Exception as e:  # noqa: BLE001
                ok = False
                print(f"CHYBA {s['name']:28} {net.reason(e)}  {f['url']}")
            bad += not ok
    print(json.dumps({"spatne": bad}))
    return bad
