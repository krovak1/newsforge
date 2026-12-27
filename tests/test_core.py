"""Jádro proti společným příkladům; stejný soubor kontroluje i verze pro Android (CoreTest.kt)."""
import json
import os

import common
import kanaly
from newsforge_app import core, today

HERE = os.path.dirname(os.path.abspath(__file__))


def test_priklady():
    with open(os.path.join(HERE, "priklady.json"), encoding="utf-8") as f:
        want = json.load(f)
    got = json.loads(json.dumps(kanaly.build(), ensure_ascii=False))
    for k in want:
        assert got[k] == want[k], (k, got[k], want[k])


def test_zdroje():
    l = core.load_sources()
    assert len(l) >= 60 and len({s["id"] for s in l}) == len(l)
    urls = [f["url"] for s in l for f in s["feeds"]]
    assert len(set(urls)) == len(urls) and all(u.startswith("https://") for u in urls)
    for s in l:
        assert s["lang"] in ("cs", "sk") and s["group"] in dict(core.GROUPS)
        assert all(f.get("cat", "cesko") in core.CAT_NAME for f in s["feeds"])
    assert sum(s["lang"] == "sk" for s in l) >= 15


def test_slovnik_kategorii():
    assert set(core._BY.values()) - {"home"} <= set(core.CAT_NAME)
    s = {"id": "a", "lang": "cs"}
    for u, c in (("https://zpravy.aktualne.cz/ekonomika/x/r~1/", "ekonomika"), ("https://sport.aktualne.cz/hokej/x/r~1/", "sport"), ("https://magazin.aktualne.cz/x/r~1/", "magazin"),
                 ("https://www.novinky.cz/clanek/krimi-neco-1", "cesko"), ("https://www.seznamzpravy.cz/clanek/zahranicni-x-1", "svet"), ("https://ct24.ceskatelevize.cz/clanek/svet/x-1", "svet"),
                 ("https://www.irozhlas.cz/zpravy-domov/x_1", "cesko")):
        assert core.classify([], u, s, {}) == c, u


def test_velke_mnozstvi():
    import random
    import time
    r = random.Random(1)
    w = ["slovo%d" % i for i in range(4000)]
    a = [core.Article(str(i), " ".join(r.choices(w, k=9)), "", " ".join(r.choices(w, k=20)), "", kanaly.NOW - r.randrange(3 * 86_400_000), "s%d" % r.randrange(60), "cesko") for i in range(core.MAX)]
    t = time.time()
    core.stories(a, {}, kanaly.NOW)
    assert time.time() - t < 12, time.time() - t


def test_slouceni_clanku():
    a = core.Article("1", "Starý titulek", "l", "", "", 1000, "s", "sport")
    b = core.Article("1", "Nový titulek", "l", "", "", 5000, "s", "cesko")
    m = core.merge([a], [b], 6000)
    assert len(m) == 1 and m[0].title == "Nový titulek" and m[0].ts == 1000 and m[0].cat == "sport"
    assert core.merge([a], [], 1000 + core.KEEP + 1) == []


def test_dnes():
    import datetime
    d = datetime.date(2026, 12, 27)
    assert today.nameday(d) == "Žaneta" and today.nameday(d, "sk") == "Filoména" and today.date_text(d) == "neděle 27. prosince"
    assert all(today.nameday(datetime.date(2024, 1, 1) + datetime.timedelta(i)) for i in range(366))
    day, r = today.rates_parse("23.12.2026 #246\nzemě|měna|množství|kód|kurz\nEMU|euro|1|EUR|24,470\nMaďarsko|forint|100|HUF|6,2\n")
    assert day == "23.12.2026" and r["EUR"] == 24.47 and abs(r["HUF"] - .062) < 1e-9


def test_pocasi_a_hvezdicky():
    from newsforge_app import reputation, weather
    w = weather.parse_yr(kanaly.yr(), kanaly.NOW)
    assert w["hours"][0]["h"] == kanaly.NOW and w["days"][0]["d"] == "2026-12-27" and len(w["days"]) >= 5
    assert w["hum"] == 82 and all(d["lo"] <= d["hi"] for d in w["days"])
    o = weather.parse_om("om", kanaly.om(), kanaly.NOW)
    assert o["t"] == 0 and o["icon"] == "moon" and [d["d"][-2:] for d in o["days"]] == ["27", "28", "29", "30"] and o["wind"] == 3
    c = weather.parse_cap(kanaly.CAP, "RPJM", kanaly.NOW)
    assert [(x["event"], x["level"]) for x in c] == [("Silná ledovka", 3), ("Silný vítr", 2)]
    assert [x["event"] for x in weather.parse_cap(kanaly.CAP, "RPKV", kanaly.NOW)] == ["Extrémní mráz"]
    assert weather.newest(kanaly.INDEX, r"web_pCK0tx_RPJM_\d+\.json") == "web_pCK0tx_RPJM_271000.json"
    assert reputation.rate("brnensky.denik.cz", kanaly.REP)[0] == 5 and reputation.rate("xdenik.cz", kanaly.REP)[0] is None
    k = reputation.parse_kon("a.sk,9.8,x,,\nwww.b.sk,6,x,,\nc.sk,2,x\nnesmysl\n")
    assert k == {"a.sk": 9.8, "b.sk": 6.0}
    for x, _y in (("RPPH", 1), ("RPMS", 1)):
        assert x in {r[0] for r in weather.REGIONS}


def test_nahradni_zdroj_pocasi():
    from newsforge_app import weather
    real, seen = weather.forecast, []

    def fake(k, _c):
        seen.append(k)
        if k in ("ecmwf", "yr"):
            raise OSError("nejde")
        return {"src": k}
    weather.forecast = fake
    try:
        assert weather.best("ecmwf", {})["src"] == "chmi" and seen == ["ecmwf", "yr", "chmi"]
    finally:
        weather.forecast = real


def test_podklad_radaru():
    """Dlaždice a letecký snímek musejí přesně sedět na výřez radaru."""
    from newsforge_app import weather
    (w, h), l = weather.tiles()
    assert abs(w / h - weather.RW / weather.RH) < .01 and 1400 < w < 2048 and len(l) <= 42
    assert min(x for _u, x, _y in l) <= 0 and max(x for _u, x, _y in l) + 256 >= w and min(y for _u, _x, y in l) <= 0 and max(y for _u, _x, y in l) + 256 >= h
    x0, y0 = weather.world(weather.NORTH, weather.WEST)
    for la, lo in ((50.088, 14.42), (48.149, 17.107)):
        (a, b), (c, d) = weather.world(la, lo), weather.pixel(la, lo)
        assert abs((a - x0) / w - c / weather.RW) < .002 and abs((b - y0) / h - d / weather.RH) < .002
    box = [float(x) for x in weather.photo_url().split("bbox=")[1].split("&")[0].split(",")]
    assert abs((box[2] - box[0]) / (box[3] - box[1]) - w / h) < .01


if __name__ == "__main__":
    common.run(globals())
