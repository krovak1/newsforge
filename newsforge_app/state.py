"""Společný stav všech zařízení: nastavení, zapnuté zdroje, uložené a přečtené zprávy, sledovaná témata. Bez Qt.

Stav je slovník {klíč: [čas změny v ms, hodnota]}, null znamená odebráno. Každé zařízení zapisuje do cloudu jen svůj soubor
stav-<zařízení>.json a čte všechny, takže se při současném zápisu nic nepřepíše. U každého klíče vyhrává novější změna.
Stejný formát má NewsForge pro Android (State.kt).

Klíče:  opt:<jméno>      společné nastavení (home, view, city, lang, group, minutes, wmin, fmin, stocks = sledované kurzy [[značka, název]])
        pc:<jméno>       nastavení jen pro počítače (theme, …), v mobilu mob:<jméno>
        src:<id>         zdroj zapnutý/vypnutý          own:<adresa>  vlastní zdroj {name, cat, lang}
        save:<id>        uložená zpráva                 read:<id>     přečtená zpráva [titulek, kategorie, zdroj]
        star:<id>        vlastní hodnocení zdroje 1–5
        topic:<text>     sledované téma                 mute:<text>   skryté slovo
"""
import hashlib
import os
import re
import threading
import time

from . import config

DAY = 86_400_000
READ_DAYS, GONE_DAYS = 14, 120
NAME = re.compile(r"stav-([A-Za-z0-9]{4,16})\.json")
TYPES = {"opt:home": list, "opt:sky": list, "opt:fin": list, "opt:stocks": list, "opt:fmin": int, "opt:view": str, "opt:city": dict, "opt:lang": str, "opt:group": bool, "opt:minutes": int, "opt:wmin": int, "opt:fog": bool, "opt:ice": bool, "opt:snow": bool, "mob:bg": int, "opt:weather": bool, "opt:wsrc": str, "opt:map": str, "opt:near": int, "opt:stars": int,
         "pc:theme": str, "pc:notify": bool, "pc:warn": bool, "pc:images": bool, "pc:scale": int}


def hash_of(b):
    return hashlib.sha1(b).hexdigest()


def merge(maps):
    """Sloučí stavy: vyhrává novější změna; při shodě času ta, která není odebráním."""
    out = {}
    for m in maps:
        for k, x in m.items():
            o = out.get(k)
            if o is None or x[0] > o[0] or x[0] == o[0] and o[1] is None and x[1] is not None:
                out[k] = x
    return out


def prune(m, now):
    """Zapomene staré přečtené zprávy a dávno odebrané věci, ať soubor neroste."""
    return {k: x for k, x in m.items() if not (k.startswith("read:") and now - x[0] > READ_DAYS * DAY or x[1] is None and now - x[0] > GONE_DAYS * DAY)}


def parse(d):
    """Stav z cizího souboru; co nedává smysl, se vynechá."""
    out = {}
    items = d.get("items") if isinstance(d, dict) else None
    for k, x in (items.items() if isinstance(items, dict) else ()):
        if not (isinstance(k, str) and ":" in k and len(k) < 600 and isinstance(x, list) and len(x) == 2 and isinstance(x[0], int) and not isinstance(x[0], bool)):
            continue
        v, kind = x[1], k.split(":", 1)[0]
        if v is not None:
            t = str if k.startswith("opt:view.") else TYPES.get(k)
            if t and type(v) is not t or kind == "save" and not (isinstance(v, dict) and all(q in v for q in "itlcsk")) \
                    or kind == "own" and not isinstance(v, dict) or kind == "src" and not isinstance(v, bool) or kind == "read" and not isinstance(v, list) \
                    or kind == "star" and not (type(v) is int and 1 <= v <= 5):
                continue
        out[k] = [x[0], v]
    return out


class State:
    def __init__(self, path=None, dev=None):
        self.dev = dev or config.get("device")
        self.path = path or os.path.join(config.data_dir(), "stav.json")
        self.lock = threading.RLock()
        d = config.read_json(self.path, {}) or {}
        self.items = parse(d)
        self.mine = int(d.get("ts") or 0) if isinstance(d, dict) else 0        # kdy se naposledy něco změnilo tady
        self.dirty = False
        self.changed = None             # zavolá se po změně na tomhle zařízení

    def get(self, k, default=None):
        x = self.items.get(k)
        return default if x is None or x[1] is None else x[1]

    def keys(self, kind):
        """[(jméno, hodnota)] jednoho druhu od nejnovější změny."""
        with self.lock:
            l = [(x[0], k[len(kind) + 1:], x[1]) for k, x in self.items.items() if k.startswith(kind + ":") and x[1] is not None]
        return [(n, v) for _t, n, v in sorted(l, key=lambda q: (-q[0], q[1]))]

    def put(self, k, v):
        with self.lock:
            o = self.items.get(k)
            if o is not None and o[1] == v or o is None and v is None:
                return False
            self.mine = int(time.time() * 1000)
            self.items[k] = [max(self.mine, o[0] + 1 if o else 0), v]
            self.dirty = True
            self.save()
        if self.changed:
            self.changed()
        return True

    def save(self):
        with self.lock:
            config.write_json(self.path, self.file())

    def file(self):
        return {"v": 1, "device": config.device_name(), "type": "pc", "ts": self.mine, "items": self.items}

    def take(self, remotes):
        """Převezme novější změny ostatních zařízení. Vrací klíče, které se tady změnily."""
        with self.lock:
            new = prune(merge([self.items, *remotes]), int(time.time() * 1000))
            diff = {k for k in new.keys() | self.items.keys() if (new.get(k) or [0, None])[1] != (self.items.get(k) or [0, None])[1]}
            if new != self.items:
                self.items = new
                self.save()
            return diff
