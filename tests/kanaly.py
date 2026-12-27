"""Vymyšlené kanály ve tvarech, které skutečné weby používají, a výroba souboru priklady.json společného s verzí pro Android.

    python tests/kanaly.py      přepíše tests/priklady.json podle současného jádra (i ten pro Android)
"""
import json
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from newsforge_app import core, market, reputation, state, weather  # noqa: E402

NOW = 1798372800000          # 27. 12. 2026 12:00 UTC
CS, SK = {"id": "a", "lang": "cs"}, {"id": "b", "lang": "sk"}
FEEDS = [
    ("rss s enclosure a CDATA", CS, {}, """<?xml version="1.0" encoding="utf-8"?><rss version="2.0"><channel><title>Web</title><image><url>https://x.cz/logo.png</url></image>
<item><title><![CDATA[Řeka opadla, most je <b>otevřený</b>]]></title><description><![CDATA[<p>Most u&nbsp;mlýna je znovu otevřený.</p><img src="https://x.cz/1.gif" width="1">]]></description>
<link>https://www.X.cz/clanek/domaci/most-1?utm_source=rss&amp;id=5#top</link><pubDate>Sun, 27 Dec 2026 07:00:00 GMT</pubDate><category domain="https://x.cz/5">Domácí</category>
<enclosure url="http://img.x.cz/a.jpg?w=360" type="image/webp"></enclosure></item></channel></rss>"""),
    ("szn rozšíření, sekce", CS, {}, """<rss xmlns:szn="https://www.seznam.cz"><channel><item><title>Závody lodí vyhrál domácí tým</title><link>https://s.cz/clanek/sport-zavody-lodi-22</link>
<description>Popis &amp;amp; víc.</description><pubDate>Sat, 26 Dec 2026 16:25:05 +0100</pubDate><szn:image><szn:url>https://d.cz/i.jpeg?fl=res,1200,,3|jpg</szn:url><szn:title>t</szn:title></szn:image>
<szn:sections><value>Právě se děje</value><value>Hokej</value></szn:sections></item></channel></rss>"""),
    ("atom", CS, {}, """<feed xmlns="http://www.w3.org/2005/Atom"><title>T</title><entry><title type="html">V Alpách sněží</title><link rel="alternate" href="https://t.cz/zahranici/a-1"/>
<link rel="enclosure" type="image/jpeg" href="https://t.cz/i.jpg"/><updated>2026-12-27T14:05:00+01:00</updated><published>2026-12-27T10:05:00+01:00</published><summary>Hodně.</summary>
<category term="Zpravodajství"/></entry></feed>"""),
    ("obrázek v popisu, bez pásma", SK, {}, """<rss><channel><item><title>Nový most v Žiline</title><link>https://n.sk/clanok/9</link><pubDate>Sun, 27 Dec 2026 11:54:00</pubDate>
<description>&lt;img src=&quot;//n.sk/o.jpg&quot; width=&quot;300&quot;&gt; Most stojí.</description></item></channel></rss>"""),
    ("image:image a dvouciferný rok", SK, {}, """<rss><channel><item><title>Veda v škole</title><link>https://d.sk/1/veda/</link><category><![CDATA[Zo Slovenska]]></category><pubDate>Fri, 25 Dec 26 23:00:00 +0000</pubDate>
<image:image><image:url><![CDATA[ https://d.sk/f.jpg?w=450&h=300 ]]></image:url><image:title></image:title><image:link>https://d.sk/1/</image:link></image:image></item></channel></rss>"""),
    ("chatr:image, dlouhý obsah", SK, {}, """<rss><channel><item><title>Výstava hračiek</title><link>https://s.sk/v</link><category>Titulka</category><category>Kultúra</category>
<content:encoded><![CDATA[<p>Prvý odsek.</p><title>nie</title><link>nie</link>]]></content:encoded><chatr:image src='https://s.sk/i-538x303.png' original='https://s.sk/i.png'></chatr:image></item></channel></rss>"""),
    ("media:content, víc velikostí", CS, {"cat": "ekonomika"}, """<rss><channel><item><title>Mouka zlevnila</title><link>https://h.cz/c1-1</link><dc:date>2026-12-26T20:12:00+01:00</dc:date>
<media:content url="https://h.cz/m.jpg" medium="image" width="200"/><media:content url="https://h.cz/v.jpg" medium="image" width="900"/><media:content url="https://h.cz/v.mp4" type="video/mp4" width="1900"/></item></channel></rss>"""),
    ("rozbité XML: holé &, neuzavřená značka", CS, {}, """<rss><channel><item><title>Kafe & čaj</title><link>https://r.cz/a?x=1&y=2</link><description>a<br>b</description><pubDate>nesmysl</pubDate></item>
<item><title></title><link>https://r.cz/b</link></item><item><title>Bez odkazu</title></item><item><title>Cizí odkaz</title><link>javascript:alert(1)</link></item></channel></rss>"""),
    ("rdf a kategorie jedním písmenem", {**CS, "map": {"e": "ekonomika"}}, {}, """<rdf:RDF><channel rdf:about="x"><items/></channel><item rdf:about="z"><title>Trhy rostou</title><link>https://c.cz/zpravy/1</link>
<category>e</category><dc:date>2026-12-27T02:36:48Z</dc:date></item></rdf:RDF>"""),
    ("entita se nenačítá", CS, {}, """<!DOCTYPE rss [<!ENTITY x SYSTEM "file:///etc/passwd">]><rss><channel><item><title>A &x; B</title><link>https://e.cz/magazin/1</link></item></channel></rss>"""),
]
DATES = ["Sun, 27 Dec 2026 07:00:00 GMT", "Sat, 26 Dec 2026 16:25:05 +0100", "27 Dec 26 1:02 +0000", "2026-12-27T14:05:00+01:00", "2026-12-27T02:36:48Z", "2026-12-27T02:36:48.123-0530",
         "Mon, 15 Jun 2026 10:00:00", "2026-03-29T01:59:00", "2026-03-29T03:00:00", "2026-10-25T03:00:00", "2026-12-27", "Tue, 15 Jun 2026 10:00:00 CEST", "Mon, 32 Dec 2026 10:00:00 GMT", "now", ""]
LINKS = ["https://www.A.cz/Clanek/1?utm_source=rss&id=7&utm_medium=x#komentare", "HTTP://b.cz/x", "https://c.cz/?rss=1", " https://d.cz/a?b=c&d "]
TITLES = [("a", 10, "Sníh zasypal Vysočinu, silničáři vyjeli se všemi sypači", "V noci napadlo dvacet centimetrů."), ("b", 14, "Vysočinu zasypal sníh, sypače vyjely v noci", ""), ("c", 20, "Divadlo otevřelo po opravě", ""),
          ("b", 30, "Hokejisté otočili zápas z 0:3 a mají postup", ""), ("c", 41, "Hokejisté otočili zápas ze stavu 0:3 a slaví", "Branka padla v závěru."), ("a", 55, "Pekaři zdražovat nechtějí", ""),
          ("a", 61, "Vlaky přepravily rekordní počet lidí", ""), ("c", 70, "Muzeum hledá pamětníky tramvaje", ""), ("b", 90, "Robot prozkoumal zatopenou jeskyni", ""), ("a", 95, "Lisabon omezí auta v centru", "")]


H = core.HOUR


def iso(ts):
    import time
    return time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(ts / 1000))


def yr():
    """Odpověď ve tvaru Locationforecast: 30 h po hodině, pak po šesti."""
    codes, l = ["clearsky_day", "fair_night", "partlycloudy_day", "cloudy", "lightsnowshowers_day", "heavyrain", "sleet", "rainshowersandthunder_day", "fog", "clearsky_night"], []
    for i in [*range(-2, 30), *range(30, 120, 6)]:
        n = {"summary": {"symbol_code": codes[i % 10]}, "details": {"precipitation_amount": i % 4 * .35}}
        d = {"instant": {"details": {"air_temperature": round(-3.5 + (i * 7 % 23) * .45, 1), "relative_humidity": 81.5, "wind_speed": 3.5, "apparent_air_temperature": -7.2}}}
        if i < 30:
            d["next_1_hours"] = n
        if i < 114:
            d["next_6_hours"] = {**n, "details": {"precipitation_amount": i % 4 * .8, "air_temperature_max": 4.5 + i % 3, "air_temperature_min": -6.5 - i % 5}}
        l.append({"time": iso(NOW + i * H), "data": d})
    return {"type": "Feature", "properties": {"timeseries": l}}


def om():
    import datetime
    d0 = datetime.datetime(2026, 12, 27)
    h = [(d0 + datetime.timedelta(hours=i)) for i in range(96)]
    return {"current": {"time": "2026-12-27T13:00", "temperature_2m": -.5, "apparent_temperature": -4.6, "relative_humidity_2m": 90, "weather_code": 0, "wind_speed_10m": 2.5, "is_day": 0},
            "hourly": {"time": [f"{x:%Y-%m-%dT%H:%M}" for x in h], "temperature_2m": [round(i * .31 % 9 - 4, 1) if i < 90 else None for i in range(96)], "weather_code": [(0, 3, 71, 63, 95)[i % 5] for i in range(96)],
                       "precipitation": [i % 7 * .15 for i in range(96)]},
            "daily": {"time": [f"{d0 + datetime.timedelta(i):%Y-%m-%d}" for i in range(-1, 5)], "weather_code": [0, 71, 45, 3, 80, None], "temperature_2m_max": [1, .5, 2.5, -1.5, 3.2, None],
                      "temperature_2m_min": [-3, -2.5, -.5, -9.4, 0, None], "precipitation_sum": [0, 1.25, None, .04, 7, None]}}


CAP = """<?xml version="1.0" encoding="utf-8"?><alert xmlns="urn:oasis:names:tc:emergency:cap:1.2"><identifier>x</identifier><sender>chmi@chmi.cz</sender>
<info><language>cs</language><category>Met</category><event>Silná ledovka</event><responseType>Prepare</responseType><severity>Severe</severity><onset>2026-12-27T10:00:00+01:00</onset><expires>2026-12-28T09:00:00+01:00</expires>
<description>Tvorba ledovky &amp; náledí.</description><instruction>Jezděte opatrně.</instruction><parameter><valueName>awareness_level</valueName><value>3; orange; Severe</value></parameter>
<area><areaDesc>Jihomoravský kraj</areaDesc><geocode><valueName>CISORP</valueName><value>6201</value></geocode></area><area><areaDesc>Zlínský kraj</areaDesc></area><area><areaDesc>Beroun</areaDesc><geocode><valueName>CISORP</valueName><value>2101</value></geocode></area></info>
<info><language>en</language><event>Severe ice</event><severity>Severe</severity><expires>2026-12-28T09:00:00+01:00</expires><area><areaDesc>Jihomoravský kraj</areaDesc></area></info>
<info><language>cs</language><event>Silný vítr</event><severity>Moderate</severity><onset>2026-12-27T20:00:00+01:00</onset><description>Nárazy 20 m/s.</description><area><areaDesc>Jihomoravský kraj</areaDesc></area></info>
<info><language>cs</language><event>Sněhové jazyky</event><severity>Moderate</severity><expires>2026-12-26T09:00:00+01:00</expires><area><areaDesc>Jihomoravský kraj</areaDesc></area></info>
<info><language>cs</language><event>Žádná výstraha</event><severity>Minor</severity><parameter><valueName>awareness_level</valueName><value>1; green; Minor</value></parameter><area><areaDesc>Jihomoravský kraj</areaDesc></area></info>
<info><language>cs</language><event>Extrémní mráz</event><severity>Extreme</severity><expires>2026-12-29T09:00:00+01:00</expires><area><areaDesc>Karlovarský kraj</areaDesc></area></info></alert>"""
WORDS = {"data": {"type": "FeatureCollection", "features": [{"properties": {"sent": "2026-12-27T10:00:00+01:00", "senderName": "Jan Mráz", "headline-main": {"headline": "Předpověď na neděli", "startTime":
         "2026-12-27T12:00:00+01:00", "endTime": "2026-12-27T22:00:00+01:00"}, "data": [{"displayOrder": 2, "headline": "Vítr", "displayText": "Slabý."}, {"displayOrder": 1, "headline": "Počasí (12-22):",
         "displayText": "Zataženo, <b>sněžení</b>."}, {"displayOrder": 3, "headline": "Nic"}]}}]}}
INDEX = """<a href="../">../</a>
<a href="web_pCK0tx_RPJM_301000.json">web_pCK0tx_RPJM_301000.json</a>   30-Nov-2026 10:01   2199
<a href="web_pCK0tx_RPJM_271000.json">web_pCK0tx_RPJM_271000.json</a>   27-Dec-2026 10:01   2199
<a href="web_pCK0tx_RPJM_270400.json">web_pCK0tx_RPJM_270400.json</a>   27-Dec-2026 04:01   2199"""
REP = {"rating": {"denik.cz": "A", "x.cz": "B-"}, "bad": ["spatny.cz"], "kon": {"klam.sk": 7.5}}


SPORT = [("Zápas skončil", "https://sport.x.cz/clanek/fotbal/zapas-skoncil-1"), ("Hvězda slaví", "https://www.x.cz/clanek/hokej-u20-ms-hvezda-slavi-5"), ("O slzách a hokeji", "https://i.x.cz/clanek/tenis/483/o-slzach-a-hokeji.html"),
         ("Noc v zámoří", "https://i.x.cz/clanek/ostatni-basketbal-nba/1/noc.html"), ("Turnaj", "https://i.x.cz/clanek/ostatni-mma-oktagon/2/turnaj.html"), ("Nový jezdec", "https://x.sk/sportweb/formula-1/clanok/1-novy"),
         ("Pád v cíli", "https://x.sk/sportweb/zimne-sporty/clanok/2-pad"), ("Rozhovor", "https://www.hokej.cz/rozhovor/51"), ("Finále", "https://x.cz/clanek/stolni-tenis/finale-3"), ("Titul", "https://x.cz/clanek/florbal/titul-4"),
         ("Výhra", "https://x.cz/clanek/vodni-slalom/vyhra-4"), ("Fotbalisté slaví postup", "https://x.cz/sport/1"), ("Biatlonistky dojely druhé", "https://x.cz/sport/2"), ("Rekord v maratonu", "https://x.cz/sport/3"),
         ("Etapa", "https://x.cz/clanek/cyklistika/etapa-9?hokej=1"), ("Sportovec roku", "https://x.cz/sport/4"), ("NHL se vrací", "https://x.cz/a")]


def arts():
    return [core.Article(f"{i:02}", t, f"https://x.cz/{i}", d, "i" if i % 2 else "", NOW - m * 60_000, s, "sport" if "Hokej" in t else "cesko") for i, (s, m, t, d) in enumerate(TITLES)]


PLACES = [["Lomnice", 49.405, 16.414, "RPJM", 1300], ["Tišnov", 49.349, 16.424, "RPJM", 9200], ["Veverská Bítýška", 49.276, 16.437, "RPJM", 3300], ["Hradec", 49.36, 16.35, "RPJM", 0], ["Lomnice nad Popelkou", 50.53, 15.37, "RPLB", 5600],
          ["Lomnice", 50.212, 12.633, "RPKV", 1200], ["Brno", 49.195, 16.607, "RPJM", 380000], ["Praha", 50.088, 14.42, "RPPH", 1300000], ["Most", 49.41, 16.5, "RPJM", 100], ["Hradec", 49.871, 17.88, "RPMS", 900]]
NEAR = [("a", "Z Tišnova pojede nová cyklostezka", ""), ("a", "Turisté míří do Lomnice", ""), ("r", "Turisté míří do Lomnice", ""), ("a", "V Lomnici u Tišnova hořelo", ""), ("r", "Lomnice nad Popelkou slaví", ""),
        ("a", "Veverské Bítýšce chybí lékař", ""), ("a", "Hasiči vyjeli v noci", "Požár v Brně zaměstnal tři jednotky."), ("a", "Praha rozšíří metro", ""), ("r", "Nový most je otevřený", ""), ("r", "V Hradci sněží", ""), ("a", "Nic se neděje", "")]


def near():
    c = {"lat": 49.405, "lon": 16.414}
    p = core.Places(PLACES, c, 30)
    l = [core.Article(f"n{i:02}", t, f"https://{'www.denik' if i == 8 else 'brnensky.denik'}.cz/{i}", d, "", NOW - i * core.HOUR, s, "region") for i, (s, t, d) in enumerate(NEAR)]
    sts = [core.Story([a]) for a in l[:-1]] + [core.Story([l[-1], l[0]])]
    return {"places": PLACES, "radius": 30, "city": c, "names": [[n, round(d, 3), s] for n, d, _w, s in p.near], "stems": [[w, core.stems(w)] for w in ("lomnice", "hradec", "praha", "pisek", "brno", "most", "as")],
            "find": [[t, loc, (lambda r: r and [r[0], round(r[1], 3)])(p.find(t + ". " + d, loc))] for s, t, d in NEAR for loc in (False, True)],
            "arts": [a.json() for a in l], "out": [[s.lead.id, n] for s, n in core.near(sts, p, "RPJM", {"r": "RPJM"})]}


def more_data():
    """Odpověď Open-Meteo: včera teplo a déšť, dnes večer mráz, mlha, pak sníh a prudký pokles tlaku."""
    import datetime
    d0 = datetime.datetime(2026, 12, 26)
    h = [f"{d0 + datetime.timedelta(hours=i):%Y-%m-%dT%H:%M}" for i in range(96)]
    t = [round(6 - max(0, i - 30) * .55, 1) if i < 55 else -7.5 for i in range(96)]
    fc = {"hourly": {"time": h, "temperature_2m": t, "precipitation": [.6 if 34 <= i < 40 or 50 <= i < 56 else 0 for i in range(96)], "precipitation_probability": [i * 7 % 101 if i % 9 else None for i in range(96)],
                     "snowfall": [.42 if 50 <= i < 56 else 0 for i in range(96)], "weather_code": [61 if 34 <= i < 40 else 45 if 44 <= i < 48 else 73 if 50 <= i < 56 else 3 for i in range(96)],
                     "wind_speed_10m": [round(2 + i % 5 * .7, 1) for i in range(96)], "wind_gusts_10m": [round(6 + i % 11 * .9, 1) for i in range(96)], "wind_direction_10m": [i * 17 % 360 for i in range(96)],
                     "visibility": [800 if i == 60 else 20000 for i in range(96)], "pressure_msl": [1022 - max(0, i - 36) * .75 for i in range(96)]},
          "daily": {"time": ["2026-12-26", "2026-12-27", "2026-12-28", "2026-12-29"], "precipitation_probability_max": [80, 95, None, 10], "wind_speed_10m_max": [5.5, 7.4, 3, 2], "wind_gusts_10m_max": [9, 15.5, 8, 6],
                    "wind_direction_10m_dominant": [200, 338, 10, 90], "snowfall_sum": [0, 0, 2.52, None]}}
    air = {"current": {"european_aqi": 47, "pm10": 31.5, "pm2_5": 22.4, "nitrogen_dioxide": 12.5, "ozone": None},
           "hourly": {"time": h[24:72], "uv_index": [.45 if i % 24 == 12 else 0 for i in range(48)], "birch_pollen": [i * 1.5 for i in range(48)], "grass_pollen": [0.0] * 48, "alder_pollen": [None] * 48}}
    return fc, air


SPARK = {"CEZ.PR": {"timestamp": [1798012800, 1798016400, 1798020000], "symbol": "CEZ.PR", "previousClose": 1276.0, "chartPreviousClose": 1276.0, "fulldayChange": -2.0, "fulldayChangePercent": -0.157, "fulldayPrice": 1274.0, "close": [1288.0, None, 1274.0]},
         "GC=F": {"timestamp": [], "previousClose": 3646.7, "chartPreviousClose": 3646.7, "fulldayChange": 4.8, "fulldayChangePercent": 0.132, "fulldayPrice": 3651.5, "close": None},
         "STARY": {"timestamp": [1798012800, 1798016400], "previousClose": None, "chartPreviousClose": 50, "close": [51, 52.5]}, "^PX": {"timestamp": [], "close": None, "fulldayPrice": 0.0, "chartPreviousClose": 0.0}, "NIC": None,
         "DLOUHY": {"timestamp": list(range(1798012800, 1798012800 + 200)), "chartPreviousClose": 10, "close": [10 + i / 100 for i in range(200)]}}
CHART = {"chart": {"result": [{"meta": {"currency": "CZK", "symbol": "CEZ.PR", "fullExchangeName": "Prague", "instrumentType": "EQUITY", "regularMarketTime": 1798039373, "regularMarketPrice": 1274.0, "fulldayChange": -2.0, "fulldayChangePercent": -0.157,
         "fiftyTwoWeekHigh": 1398.0, "fiftyTwoWeekLow": 1086.0, "regularMarketDayHigh": 1289.0, "regularMarketDayLow": 1268.0, "regularMarketVolume": 17116, "longName": "CEZ, a. s.", "shortName": "CEZ", "chartPreviousClose": 1276.0},
         "timestamp": [1798012800, 1798013700, 1798014600], "indicators": {"quote": [{"close": [1276.0, None, 1280.5]}]}}], "error": None}}
FIND = {"quotes": [{"symbol": "HUSQ-B.ST", "longname": "Husqvarna AB (publ)", "shortname": "Husqvarna AB ser. B", "exchDisp": "Stockholm", "quoteType": "EQUITY", "isYahooFinance": True}, {"symbol": "XYZ", "shortname": "Xyz", "typeDisp": "Něco"}, {"name": "bez značky"},
                   {"symbol": "PRIV", "isYahooFinance": False}]}
FUND = """<html><head><title>AT0000A2STH3 • ERSTE STOCK VALUE (CZK) CZK R01 • Price Data</title><script>var x = "Net Asset Value";</script></head><body><h1 class="a">ERSTE STOCK VALUE (CZK) CZK R01 <small>Price data</small></h1><span>&middot; ISIN: AT0000A2STH3</span>
<table><thead><tr><th>Net Asset Value</th><th>Chg. % 1D</th><th>Chg. Abs.</th><th>Date, Time</th></tr></thead><tbody><tr><td><i class="down">&#xe900;</i> 1,139.27</td><td>-0.01%</td><td>-0.01</td><td>12/23/2026, 16:00:08</td></tr></tbody></table></body></html>"""

FUNDA = {"timeseries": {"result": [{"meta": {"type": ["annualNetIncome"]}, "annualNetIncome": [{"asOfDate": "2025-02-28", "currencyCode": "EUR", "reportedValue": {"raw": 1.40679E8}}, None, {"asOfDate": "2026-02-28", "currencyCode": "EUR", "reportedValue": {"raw": -1.38401E8}}]},
         {"annualOperatingRevenue": [{"asOfDate": "2026-02-28", "currencyCode": "EUR", "reportedValue": {"raw": 6.433889E9}}, {"asOfDate": "2025-02-28", "currencyCode": "EUR", "reportedValue": {"raw": 6.199989E9}}]}, {"meta": {"type": ["annualTotalRevenue"]}},
         {"annualTotalDebt": [{"asOfDate": "2026-02-28", "currencyCode": "EUR", "reportedValue": {"raw": 1.652876E9}}]}, {"quarterlyNetIncome": [{"asOfDate": "2026-08-31", "currencyCode": "EUR", "reportedValue": {"raw": 7.49E7}}]}], "error": None}}
DIVI = {"chart": {"result": [{"events": {"dividends": {"1": {"amount": 2.4, "date": 1657522800}, "2": {"amount": 2.4, "date": 1783926000}, "3": {"amount": 0, "date": 5}}}}]}}
BING = """<?xml version="1.0" encoding="utf-8" ?><rss version="2.0" xmlns:News="https://www.bing.com/news/search"><channel><title>Hornbach - Zprávy Bing</title><link>https://www.bing.com/news/</link>
<item><title>Nový obchod u&#160;Brna &amp; okolí</title><link>http://www.bing.com/news/apiclick.aspx?ref=FexRss&amp;aid=&amp;tid=6b3&amp;url=https%3a%2f%2fwww.x.cz%2fclanek%2f1%3futm_source%3dbing%26id%3d5&amp;c=1&amp;mkt=cs</link><description>Stavba roste.</description>
<pubDate>Thu, 03 Dec 2026 02:58:00 GMT</pubDate><News:Source>Deník</News:Source><News:Image>http://www.bing.com/th?id=OVFT.a&amp;pid=News</News:Image></item>
<item><title>Znovu</title><link>https://www.x.cz/clanek/1?id=5</link><pubDate>Thu, 03 Dec 2026 02:58:00 GMT</pubDate></item><item><title>Stará</title><link>https://y.cz/2</link><pubDate>Thu, 03 Dec 2020 02:58:00 GMT</pubDate></item>
<item><title>Bez zdroje</title><link>https://y.cz/3</link><pubDate>Fri, 04 Dec 2026 02:58:00 GMT</pubDate></item><item><title>Skript</title><link>javascript:x</link><pubDate>Fri, 04 Dec 2026 02:58:00 GMT</pubDate></item></channel></rss>"""


def company():
    syms = ["HBH.DE", "AAPL", "^GSPC", "EURCZK=X", "BTC-USD", "BRK-B", "AT0000A2STH3", "VWCE.DE", "NESN.SW", "WIG20.WA"]
    l = [core.Article(str(i), t, f"https://a.cz/{i}", d, "", NOW, "a", c[0] if c else "ekonomika") for i, (t, d, *c) in enumerate((("Hornbach otevřel obchod", ""), ("Akcie rostou", "Volkswagenu se daří"), ("Dukovany dostaví ČEZ", ""), ("Nic", ""), ("Prešiel cez most", ""), ("Nabíječka do auta", "Hodí se i pro Volkswagen", "technika"), ("Nový Volkswagen", "", "auto")))]
    return {"funda": FUNDA, "funda_out": market.parse_results(FUNDA), "divi": DIVI, "divi_out": market.parse_dividends(DIVI), "bing": BING, "bing_out": [a.json() for a in market.parse_news(BING, NOW)],
            "syms": [[s, market.is_company(s), market.reports_url(s, "Jméno & s."), market.news_url(s, "Jméno & s."), market.results_url(s, NOW), market.dividends_url(s)] for s in syms],
            "big": [[x, market.big(x, "EUR"), market.big(x)] for x in (6.433889e9, -1.38401e8, 3.219e11, 1.2e12, 74.9e6, 9.996e6, 1500, 0)], "growth": [[a, b, market.growth(a, b)] for a, b in ((6.4, 6.2), (-1, 2), (1, -2), (1, 0), (None, 1))],
            "arts": [a.json() for a in l], "about": [[s, n, [a.id for a in market.about(s, n, l)]] for s, n in (("HBH.DE", "Hornbach Holding"), ("VOW3.DE", "Volkswagen"), ("CEZ.PR", "ČEZ"), ("KO", "Coca-Cola"))]}


def finance():
    old = {"p": 1139.28, "d": 1.0, "c": .1, "s": [1138.28, 1139.28], "t": NOW - 5 * 24 * H, "u": "CZK"}
    nums = [0, .0484, .80041, 1.0704, 5.5339, 24.416, 96.4, 999.996, 1274, 1274.05, 9999.96, 25187.15, 1140471, -2, -.004, -1234.5]
    syms = ["CEZ.PR", "^GSPC", "EURCZK=X", "BTC-USD", "GC=F", "BRK-B", "AAPL", "HBH.DE", "CSPX.L", "HUSQ-B.ST", "AT0000A2STH3", "AT0000652011", "TTF=F", "WIG20.WA"]
    w = [["CEZ.PR", "ČEZ"], ["CEZ.PR", "znovu"], ["X", ""], "Y", ["AAPL", "Apple"]]
    return {"spark": SPARK, "spark_out": market.parse_spark(SPARK), "chart": CHART, "chart_out": market.parse_chart(CHART), "search": FIND, "search_out": market.parse_search(FIND),
            "fund": FUND, "old": old, "fund_out": [market.parse_fund(FUND)[1], market.parse_fund(FUND, old)[1], market.parse_fund(FUND, market.parse_fund(FUND, old)[1])[1]], "fund_name": market.parse_fund(FUND)[0],
            "price": [[x, market.price(x), market.price(x, "EURCZK=X"), market.percent(x)] for x in nums], "money": [[s, market.currency(s), market.money(1234.5, s)] for s in syms],
            "change": [[s, market.change(q, s)] for s, q in market.parse_spark(SPARK).items()], "find": [[q, [x[0] for x in market.find(q)]] for q in ("cez", "ropa", "komercni", "volks", "praha", "", "zzz")],
            "watched": w, "watched_out": market.watched(w), "start": market.watched(None), "urls": [market.spark_url(["^GSPC", "EURCZK=X", "CEZ.PR"]), market.chart_url("^GSPC", "1y"), market.search_url("coca cola & č")]}


def build():
    order = {"a": 0, "b": 1, "c": 2}
    sts = core.stories(arts(), order, NOW)
    s1 = {"src:x": [5, True], "save:1": [9, None], "opt:lang": [3, "cs"], "read:r": [NOW - 15 * state.DAY, ["t", "cesko", "a"]], "mute:q": [NOW - 200 * state.DAY, None]}
    s2 = {"src:x": [6, False], "save:1": [9, {"i": "1", "t": "t", "l": "l", "c": 1, "s": "s", "k": "k"}], "opt:lang": [2, "sk"], "topic:sníh": [1, True], "opt:view": [4, 7], "zmetek": 3}
    return {
        "now": NOW,
        "feeds": [{"name": n, "src": s, "feed": f, "xml": x, "out": [a.json() for a in core.parse(x, s, f, NOW)]} for n, s, f, x in FEEDS],
        "dates": [[d, core.when(d)] for d in DATES],
        "links": [[u, core.canonical(u), core.article_id(u)] for u in LINKS],
        "tokens": [[t, core.tokens(t)] for _s, _m, t, _d in TITLES],
        "arts": [a.json() for a in arts()], "order": order,
        "stories": [[[a.id for a in s.items], round(s.score, 6)] for s in sts],
        "match": [[q, [a.id for a in arts() if core.matches(q, a)]] for q in ("sněhu", "sníh", "hokejista", "Vysočina", "0:3", "pekař")],
        "search": [[q, [a.id for a in core.search(q, arts())]] for q in ("vyso", "ote div", "zzz")],
        "foryou": [s.lead.id for s in core.for_you(sts, [["Hokejisté slaví", "sport", "b"]] * 6 + [["Vlaky jezdí", "cesko", "a"]] * 2, NOW, 5)],
        "layout": [[k, on] for k, on in core.layout([["cat:sport", True], ["top", False], ["nic", True]])],
        "sky": [[k, on] for k, on in core.layout([["compare", True], ["cat:sport", True], ["radar", False]], core.SKY)],
        "views": [[p, v, core.view_of({"opt:view": "line", "opt:view.src": "card", "opt:view.news": v}.get, p)] for p, v in (("news", "big"), ("news", "nic"), ("home", ""), ("sport", ""), ("weather", ""), ("src", ""), ("story", ""))],
        "sport": [[t, u, core.sport_of(core.Article("", t, u, "", "", 0, "", "sport"))] for t, u in SPORT],
        "near": near(),
        "market": finance(), "company": company(), "fin": [[k, on] for k, on in core.layout([["krypto", True], ["watch", False]], core.FIN)],
        "merge": {"a": s1, "b": {"items": s2}, "now": NOW, "out": state.prune(state.merge([s1, state.parse({"items": s2})]), NOW)},
        "weather": {"yr": yr(), "yr_out": weather.parse_yr(yr(), NOW), "om": om(), "om_out": weather.parse_om("om", om(), NOW),
                    "cap": CAP, "cap_out": {k: weather.parse_cap(CAP, k, NOW) for k in ("RPJM", "RPKV", "RPSC", "RPPH", "")}, "words": WORDS, "words_out": weather.parse_words(WORDS),
                    "index": INDEX, "index_out": weather.newest(INDEX, r"web_pCK0tx_RPJM_\d+(?:_[A-Z]+)?\.json"),
                    "local": [[iso(t), *weather.local(t)] for t in (NOW, core.when("2026-03-29T00:59:00Z"), core.when("2026-03-29T01:00:00Z"), core.when("2026-10-25T00:59:00Z"), core.when("2026-10-25T01:00:00Z"))],
                    "regions": [[a, la, lo, weather.region(a, la, lo)] for a, la, lo in (("Jihomoravský kraj", 0, 0), ("South Moravian", 0, 0), ("Středočeský kraj", 0, 0), ("Praha", 0, 0), ("", 49.4, 16.4),
                                ("Kraj Vysočina", 0, 0), ("Moravskoslezský kraj", 0, 0), ("Ústecký kraj", 0, 0))],
                    "pixel": [[la, lo, *(round(v, 3) for v in weather.pixel(la, lo))] for la, lo in ((50.088, 14.42), (49.405, 16.414))], "slot": [weather.slot(NOW + 7 * 60_000, b) for b in (0, 5, 30)]},
        "more": (lambda f, a: {"fc": f, "air": a, "out": weather.parse_more(f, a, NOW), "only_air": weather.parse_more(None, a, NOW), "only_fc": weather.parse_more(f, None, NOW),
                               "texts": [weather.risk_text(r, NOW) for r in weather.parse_more(f, a, NOW)["risk"]], "winds": [[d, weather.wind_name(d)] for d in (0, 22, 23, 180, 337, 338, 359)],
                               "sun": [[d, la, lo, *weather.sun(d, la, lo)] for d, la, lo in (("2026-12-27", 49.405, 16.414), ("2026-06-21", 50.088, 14.42), ("2026-03-20", 48.15, 17.11))],
                               "moon": [[t, weather.moon(t)] for t in (NOW, NOW + 8 * 24 * H, NOW + 17 * 24 * H, NOW - 200 * 24 * H)]})(*more_data()),
        "rep": {"d": REP, "out": [[h, *reputation.rate(h, REP)] for h in ("denik.cz", "brnensky.denik.cz", "x.cz", "spatny.cz", "www2.spatny.cz", "klam.sk", "nic.cz", "xdenik.cz")]},
        "ago": [[m, core.ago(NOW - m * 60_000, NOW)] for m in (0, 5, 60, 1439, 1440, 4000)],
    }


if __name__ == "__main__":
    here = os.path.dirname(os.path.abspath(__file__))
    for name in ("priklady.json", "../android/app/src/test/resources/priklady.json"):
        with open(os.path.join(here, name), "w", encoding="utf-8") as f:
            json.dump(build(), f, ensure_ascii=False, indent=1)
