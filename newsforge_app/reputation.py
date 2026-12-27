"""Hvězdičky zdrojů. NewsForge média sám nehodnotí, přebírá veřejná hodnocení a říká, odkud jsou. Bez Qt.

- MediaRating Nadačního fondu nezávislé žurnalistiky (nfnz.cz, data pod licencí ODC-BY): známka A až C za dodržování novinářských standardů
- seznamy dezinformačních webů NFNZ a konspiratori.sk: jedna hvězdička
- vlastní hvězdičky uživatele mají přednost; kdo hodnocený není, je bez hvězdiček
"""
import os
import re
import time

from . import config, core, net

GRADE = {"A": 5.0, "A-": 4.5, "B+": 4.0, "B": 3.0, "B-": 2.0, "C": 1.0}
RAW = "https://raw.githubusercontent.com/nfnz/mapamedii/HEAD/"
KON = "https://konspiratori.sk/static/lists/mixed_zoznam.csv"
MONTH = 30 * 86400


def host(url):
    return re.sub(r"(?i)^https?://(www\.)?", "", url).split("/")[0].split(":")[0].lower()


def lookup(table, h):
    """Záznam pro web nebo jeho nadřazenou doménu (brnensky.denik.cz → denik.cz)."""
    p = h.split(".")
    for i in range(len(p) - 1):
        d = ".".join(p[i:])
        if d in table:
            return table[d]
    return None


def parse_rating(d):
    out = {}
    for x in d["sites"]:
        s = x["site"]
        if s.get("overall_rate") in GRADE:
            out[host(s["url"])] = s["overall_rate"]
    return out


def parse_bad(d):
    return sorted({host(u) for s in d["sites"] for u in [s.get("domain"), *(s.get("alternatedomains") or [])] if u})


def parse_kon(text):
    """domena,skóre,… Skóre od 6 do 10 znamená sporný obsah."""
    out = {}
    for l in text.splitlines():
        p = l.split(",")
        if len(p) >= 2 and re.fullmatch(r"\d+(\.\d+)?", p[1].strip()) and float(p[1]) >= 6 and "." in p[0]:
            out[p[0].strip().lower().removeprefix("www.")] = float(p[1])
    return out


def rate(h, d):
    """(hvězdičky nebo None, vysvětlení)"""
    g = lookup(d.get("rating") or {}, h)
    if g:
        return GRADE[g], f"Známka {g} v MediaRatingu Nadačního fondu nezávislé žurnalistiky"
    k = (d.get("kon") or {}).get(h)
    if k:
        return 1.0, f"Na seznamu webů se sporným obsahem konspiratori.sk (skóre {text(k)} z 10)"
    if lookup({b: b for b in d.get("bad") or []}, h):
        return 1.0, "Na seznamu dezinformačních a konspiračních webů Nadačního fondu nezávislé žurnalistiky"
    return None, "Bez veřejného hodnocení"


def text(n):
    return "" if n is None else f"{n:g}".replace(".", ",")


class Reputation:
    def __init__(self, state):
        self.state = state
        self.path = os.path.join(config.data_dir(), "reputace.json")
        self.d = config.read_json(os.path.join(core.DATA, "reputace.json"), {})
        new = config.read_json(self.path)
        if isinstance(new, dict) and new.get("rating"):
            self.d = {**self.d, **new}

    def of(self, s):
        """(hvězdičky, vysvětlení) zdroje; vlastní hodnocení má přednost."""
        own = self.state.get("star:" + s["id"])
        if own:
            return float(own), "Vaše hodnocení"
        if s.get("rated") is False:         # sesterský web hodnoceného média, sám hodnocený není
            return None, "Bez veřejného hodnocení"
        return rate(host(s["site"]), self.d)

    def due(self):
        return time.time() - self.d.get("at", 0) > MONTH

    def update(self):
        """Jednou za měsíc nová veřejná hodnocení. Volat z pracovního vlákna."""
        new = {"at": time.time()}
        for k, u, fn in (("rating", RAW + "media_rating.json", lambda b: parse_rating(config.json.loads(b))),
                         ("bad", RAW + "konspiracni-a-dezinformacni-weby.json", lambda b: parse_bad(config.json.loads(b))), ("kon", KON, parse_kon)):
            try:
                v = fn(net.fetch(u)[0].decode("utf-8"))
                if v:
                    new[k] = v
            except Exception:  # noqa: BLE001 – zůstane dosavadní seznam
                pass
        if len(new) == 1:
            return False
        self.d = {**self.d, **new}
        config.write_json(self.path, self.d)
        return True
