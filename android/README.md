# NewsForge pro Android

České a slovenské zprávy, počasí s radarem a 28 widgetů pro Android 8 a novější. Mobilní verze [NewsForge](../README.md) pro Linux a Windows.

![Widgety se zprávami](docs/widgety-zpravy.png)

- **100 zdrojů** z Česka i Slovenska, každý jde vypnout, vlastní přidáte adresou webu nebo RSS. Hvězdičky 1 až 5 podle veřejných hodnocení médií i podle vás.
- **Domů** s hlavními zprávami, výběrem Pro vás, sledovanými tématy, kategoriemi, svátkem a krátkým počasím. Stejné zprávy z různých médií jsou v jedné kartě.
- **Vítr, slunce, měsíc a vzduch:** nárazy větru, pravděpodobnost srážek, východ a západ slunce, fáze měsíce, ovzduší, pyl, odhad biozátěže a upozornění na mlhu, ledovku a sníh.
- **Finance:** akcie, indexy, měny, komodity, kryptoměny a podílové fondy podle vašeho výběru, grafy, kurzovní lístek ČNB a převodník, finanční zpravodajství, zprávy o sledovaných firmách, jejich výsledky, dividendy a výroční zprávy.
- **Sport:** vlastní karta s výběrem odvětví.
- **Z okolí:** zprávy o vaší obci a okruhu, který si zvolíte.
- **Počasí:** po hodinách, dny a dlouhodobý výhled, přehrávaný radar, výstrahy a slovní předpověď ČHMÚ, srovnání pěti zdrojů (Yr, ČHMÚ ALADIN, Open-Meteo, DWD, ECMWF).
- **Společné s počítačem** přes OneDrive nebo pCloud: uložené a přečtené zprávy, témata, zdroje, hvězdičky, vzhled Domů i město.
- **Upozornění** na velké události a na výstrahy ČHMÚ.

## Poloha

Počasí, radar a zprávy z okolí se řídí vybraným místem, nebo polohou telefonu. Poloha se nikam neposílá: název obce se hledá v seznamu přibaleném k aplikaci a službám počasí jdou jen souřadnice obce. Aby se místo měnilo i ve widgetech, když je aplikace zavřená, je potřeba povolit polohu Vždy. Aplikace se na to zeptá po prvním spuštění, stejně jako na běh na pozadí bez omezení baterií, bez kterého Android widgety neobnovuje.

## Widgety

| Počasí | Radar | Zprávy | Sport | Finance |
|---|---|---|---|---|
| s hodinami, po hodinách, na týden, velké, řádek, malé, mini, podrobně | celé Česko, okolí města, radar s počasím | seznam s fotkami, velká zpráva, titulky, řádek, malá, přehled s počasím | seznam, velká zpráva, titulky, řádek, malý | přehled, graf, seznam, velká, řádek, malý |

Každý má pět podkladů (obloha podle počasí, tmavý, světlý, sklo, barvy motivu), nastavitelné krytí a u zpráv kategorii. Všechny jdou roztáhnout. Přidáte je z plochy nebo v aplikaci: Nastavení → Widgety.

![Widgety s počasím](docs/widgety-pocasi.png)
![Widgety s radarem](docs/widgety-radar.png)
![Pozadí podle počasí](docs/widgety-pozadi.png)

![Widgety s financemi](docs/widgety-finance.png)
![Widgety se sportem](docs/widgety-sport.png)

Zprávy i počasí na obrázcích jsou smyšlené. Android obnovuje widgety na pozadí nejdřív po 15 minutách, hned je obnoví tlačítko ve widgetu.

## Instalace

Stáhněte APK z [Releases](https://github.com/krovak1/newsforge/releases) a povolte instalaci z neznámých zdrojů.

## Sestavení

`scripts/build-apk.sh` (Linux) nebo `scripts\build-apk.bat` (Windows). Na GitHubu se APK sestaví a vyzkouší v emulátoru při každém nahrání. Widgety kreslí `Draw.kt`; stejný kód na počítači vytvoří i jejich náhledy (`scripts/nahledy/nahledy.sh`).

**Podpisový klíč:** Android dovolí aktualizaci jen se stejným podpisem. `vse.sh` (`vse.bat`) v kořeni repozitáře vezme klíč ze složky `klic` vedle projektu nebo z `~/newsforge-klic`, uloží ho do tajných proměnných repozitáře (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`), nahraje změny a vydá novou verzi pro počítač i Android. Bez klíče se APK do vydání nepřiloží. Klíč si zálohujte, do repozitáře nepatří.

## Zdroje dat

Zprávy se čtou přímo z veřejných RSS kanálů, práva patří vydavatelům. Předpověď [MET Norway / Yr](https://www.yr.no) a [Open-Meteo](https://open-meteo.com) (CC BY 4.0), radar, výstrahy a slovní předpověď [ČHMÚ](https://opendata.chmi.cz), mapy © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), [Sentinel-2 cloudless 2017](https://cloudless.eox.at) od EOX (CC BY 4.0) a [Natural Earth](https://www.naturalearthdata.com), obce [GeoNames](https://www.geonames.org) (CC BY 4.0) a [souradnice-mest](https://github.com/33bcdd/souradnice-mest), kurzy [ČNB](https://www.cnb.cz). Hodnocení médií [MediaRating NFNZ](https://github.com/nfnz/mapamedii) (ODC-BY) a [konspiratori.sk](https://konspiratori.sk).

Licence GPL-3.0. Marek Chromý.
