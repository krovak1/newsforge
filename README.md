# NewsForge

![NewsForge](docs/newsforge.png)

České a slovenské zprávy na jednom místě, pro Linux, Windows 10/11 a [Android](android/README.md). Vzhled vychází z [AudioForge](https://github.com/krovak1/audioforge).

- **100 zdrojů** z Česka i Slovenska (zpravodajství, ekonomika, sport, technika, věda, kultura, auto, regiony). Každý jde zapnout a vypnout, vlastní přidáte adresou webu nebo RSS.
- **Domů:** hlavní zprávy dne, výběr Pro vás podle toho, co čtete, sledovaná témata, řady podle kategorií a pruh Dnes se svátkem, krátkým počasím a kurzy ČNB. Řady si zapnete a seřadíte sami.
- **Jedna událost, jedna karta:** když o něčem píše víc médií, zprávy se spojí a uvidíte, kdo o tom píše.
- **Vítr, slunce, měsíc a vzduch:** nárazy větru, pravděpodobnost srážek, východ a západ slunce, fáze měsíce, ovzduší, pyl, odhad biozátěže a upozornění na mlhu, ledovku a sníh.
- **Finance:** akcie, indexy, měny, komodity, kryptoměny a podílové fondy podle vašeho výběru, grafy, kurzovní lístek ČNB a převodník, finanční zpravodajství, zprávy o sledovaných firmách, jejich výsledky, dividendy a výroční zprávy.
- **Sport:** vlastní karta s výběrem odvětví.
- **Z okolí:** zprávy o vaší obci a okruhu, který si zvolíte.
- **Počasí** má vlastní kartu: teď a po hodinách, dny a dlouhodobý výhled, přehrávaný radar ČHMÚ s výpočtem na hodinu dopředu, výstrahy ČHMÚ pro váš kraj, slovní předpověď meteorologa a srovnání pěti zdrojů (Yr, ČHMÚ ALADIN, Open-Meteo, DWD, ECMWF). Když vybraný zdroj neodpovídá, použije se další.
- **Hvězdičky zdrojů** 1 až 5 podle veřejných hodnocení, zdroj jde ohodnotit i po svém a ty s nízkým hodnocením skrýt.
- **Filtry** podle kategorie, zdroje, jazyka a přečtení, hledání a skrytá slova.
- **Uložené** zprávy na později.
- **Společné s mobilem:** přes OneDrive nebo pCloud jsou všude stejné uložené a přečtené zprávy, témata, zdroje i vzhled Domů. Po čisté instalaci stačí cloud znovu připojit.
- **Okénko na ploše**, oznamovací oblast, upozornění na velké události, šest motivů.

Zprávy se čtou přímo z veřejných RSS kanálů, bez prostředníka, bez reklam a bez sledování. Ukazuje se titulek, úvod a obrázek z kanálu, celý článek se otevře na webu vydavatele. Práva ke zprávám patří vydavatelům.

![Počasí](docs/pocasi.png)

## Odkud jsou hvězdičky

NewsForge média sám nehodnotí. Známky A až C přebírá z [MediaRatingu](https://www.nfnz.cz/rating-medii/) Nadačního fondu nezávislé žurnalistiky ([data](https://github.com/nfnz/mapamedii), licence ODC-BY): A je 5 hvězdiček, A- 4,5, B+ 4, B 3, B- 2, C 1. Jednu hvězdičku mají i weby ze seznamů dezinformačních webů NFNZ a [konspiratori.sk](https://konspiratori.sk). Slovenská média a odborné weby v MediaRatingu nejsou, proto jsou bez hodnocení. Některá vydavatelství s jeho metodikou nesouhlasí.

## Instalace

Balíčky pro Fedoru, Debian/Ubuntu, Arch, Windows a APK pro Android jsou v [Releases](https://github.com/krovak1/newsforge/releases).

## Cloud

Karta Cloud → Připojit. Přihlásíte se v prohlížeči, heslo aplikace nevidí. NewsForge používá jen složku `Databáze/newsforge`, každé zařízení v ní má svůj soubor `stav-….json` a u každé věci platí novější změna. Přihlášení zůstává jen v počítači, v souboru čitelném jen pro vás.

## Vývoj

```
python newsforge.py --demo      # ukázka se smyšlenými zprávami
python newsforge.py --zdroje    # vyzkouší všechny zdroje
for t in tests/test_*.py; do python $t; done
bash build.sh                   # DEB, RPM a Arch podle toho, co je v systému
```

Nové vydání pro všechny systémy udělá `vse.sh` (`vse.bat`).

Seznam zdrojů je v `newsforge_app/data/zdroje.json`. Jádro (`core.py`, `state.py`, `weather.py`, `market.py`, `reputation.py`) má dvojče ve složce [`android`](android) a obě hlídají stejné příklady `tests/priklady.json`.

Jména ve svátcích: kalendářní data, předpověď [MET Norway / Yr](https://www.yr.no) a [Open-Meteo](https://open-meteo.com) (CC BY 4.0), radar, výstrahy a slovní předpověď [ČHMÚ](https://opendata.chmi.cz), mapy © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), [Sentinel-2 cloudless 2017](https://cloudless.eox.at) od EOX (CC BY 4.0) a [Natural Earth](https://www.naturalearthdata.com), obce [GeoNames](https://www.geonames.org) (CC BY 4.0) a [souradnice-mest](https://github.com/33bcdd/souradnice-mest), kurzy [ČNB](https://www.cnb.cz), [Yahoo Finance](https://finance.yahoo.com) a fondy [Vídeňská burza](https://www.wienerborse.at), zprávy o firmách [Bing Zprávy](https://www.bing.com/news). Yahoo nemá oficiální rozhraní pro veřejnost, kdyby ho změnilo, kurzy se do opravy nenačtou. Licence GPL-3.0-or-later. Marek Chromý.
