"""Pruh Dnes: datum, svátek a kurzy ČNB. Bez Qt."""
import datetime
import os
import time

from . import config, core, net

DAYS = ["pondělí", "úterý", "středa", "čtvrtek", "pátek", "sobota", "neděle"]
MONTHS = ["ledna", "února", "března", "dubna", "května", "června", "července", "srpna", "září", "října", "listopadu", "prosince"]
_names = config.read_json(os.path.join(core.DATA, "svatky.json"), {"cs": {}, "sk": {}})


def date_text(d):
    return f"{DAYS[d.weekday()]} {d.day}. {MONTHS[d.month - 1]}"


def nameday(d, lang="cs"):
    return _names.get(lang, {}).get(f"{d:%m-%d}", "")


def rates_parse(text):
    """Denní kurz ČNB → (datum, {kód: Kč za jednotku})."""
    lines = text.splitlines()
    out = {}
    for l in lines[2:]:
        p = l.split("|")
        if len(p) == 5:
            try:
                out[p[3]] = float(p[4].replace(",", ".")) / int(p[2])
            except ValueError:
                continue
    return lines[0].split("#")[0].strip() if lines else "", out


class Today:
    """Údaje se drží na disku, takže jsou vidět hned po spuštění i bez sítě."""
    def __init__(self):
        self.path = os.path.join(config.data_dir(), "dnes.json")
        self.d = config.read_json(self.path, {}) or {}

    def update(self):
        """Kurzy po třech hodinách. Volat z pracovního vlákna."""
        now, ch = time.time(), False
        if now - self.d.get("r_at", 0) > 3 * 3600 or len(self.d.get("r") or {}) < 8 and now - self.d.get("r_at", 0) > 600:
            try:
                b, _h = net.fetch("https://www.cnb.cz/cs/financni-trhy/devizovy-trh/kurzy-devizoveho-trhu/kurzy-devizoveho-trhu/denni_kurz.txt")
                day, r = rates_parse(b.decode("utf-8", "replace"))
                if "EUR" in r:
                    self.d.update(r=r, r_day=day, r_at=now)
                    ch = True
            except Exception:  # noqa: BLE001
                pass
        if ch:
            config.write_json(self.path, self.d)
        return ch

    def lines(self, today=None):
        d = today or datetime.date.today()
        return date_text(d), nameday(d), nameday(d, "sk"), nameday(d + datetime.timedelta(days=1))
