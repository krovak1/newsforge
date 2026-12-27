#!/usr/bin/env bash
# Zkouška v emulátoru. Snímky jdou zmenšené do výpisu (SNIMEK …), chyby do poznámek běhu.
API=$1; PKG=cz.marek.newsforge; FAILED=0; mkdir -p shots
ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "shots/$1.xml" >/dev/null 2>&1; }
text() { python3 scripts/ci_ui.py texts "shots/$1.xml"; }
shot() {
  ui "$1"; adb exec-out screencap -p > "shots/$1.png" 2>/dev/null
  echo "OBRAZOVKA $1: $(text "$1")"
  python3 - "$1" "$API" <<'P'
import base64, io, sys
from PIL import Image
im = Image.open(f"shots/{sys.argv[1]}.png").convert("RGB"); im = im.resize((420, im.height * 420 // im.width)); b = io.BytesIO(); im.save(b, "WEBP", quality=60)
s = base64.b64encode(b.getvalue()).decode()
for i in range(0, len(s), 8000): print("SNIMEK", f"{sys.argv[2]}-{sys.argv[1]}", i // 8000, s[i:i + 8000])
P
}
fail() { echo "::error title=API $API: $1::$(echo "$2" | tr '\n' ' ' | cut -c1-900)"; FAILED=1; }
# pomalý emulátor kreslí se zpožděním: než se to ohlásí jako chyba, obrazovka se načte znovu
has() { local n; for n in 1 2 3; do text "$1" | grep -qF "$2" && return 0; sleep 3; ui "$1"; done; fail "Na obrazovce $1 chybí: $2" "$(text "$1")"; }
tap() { local xy n; for n in 1 2 3 4; do xy=$(python3 scripts/ci_ui.py find "shots/$2.xml" "$1" "$3"); [ -n "$xy" ] && { adb shell input tap $xy; return 0; }; sleep 3; ui "$2"; done; fail "Nenalezeno: $1" "$2: $(text "$2")"; return 1; }
crash() {
  local f; f=$(adb logcat -d | grep -A 40 "FATAL EXCEPTION" | head -80)
  if echo "$f" | grep -q "$PKG"; then fail "PÁD: $1" "$(echo "$f" | grep -E 'Caused by|Exception|Error|at cz\.marek' | awk '!s[$0]++' | head -14)"; echo "$f"; fi
  adb shell pidof $PKG >/dev/null || fail "Aplikace neběží: $1" ""
  adb logcat -c
}
go() { adb shell "am start -n $PKG/.MainActivity $1" >/dev/null; sleep "${2:-4}"; }

adb logcat -G 8M; adb logcat > shots/zaznam.txt 2>/dev/null &
adb install -r debug.apk || { fail "Instalace" ""; exit 1; }
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0
[ "$API" -ge 33 ] && adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity; sleep 8; crash "první spuštění"
# okénka po prvním spuštění: poloha, vždy povolit, běh na pozadí
for n in 1 2 3 4 5 6 7 8; do
  ui 00; echo "OKÉNKO $n: $(text 00)"
  for t in id:permission_allow_foreground_only_button id:allow_always_radio_button find:Pokračovat id:permission_allow_button id:button1; do
    xy=$(python3 scripts/ci_ui.py "${t%%:*}" shots/00.xml "${t#*:}"); [ -n "$xy" ] || continue
    shot "00-okenko$n"; adb shell input tap $xy; sleep 3; [ "$t" = id:allow_always_radio_button ] && { adb shell input keyevent 4; sleep 3; }; break
  done
  adb shell dumpsys deviceidle whitelist | grep -q "$PKG" && break
done
crash "okénka"
adb shell dumpsys deviceidle whitelist | grep -q "$PKG" || fail "Běh na pozadí se nepovolil" "$(text 00)"
[ "$API" -lt 29 ] || adb shell dumpsys package $PKG | grep -q "ACCESS_BACKGROUND_LOCATION: granted=true" || fail "Poloha není povolená vždy" "$(text 00)"
adb shell am force-stop $PKG; go "--ez gps false" 6; [ "$(adb shell dumpsys window | grep -c "permissioncontroller.*mCurrentFocus\|mCurrentFocus.*permission")" = 0 ] || fail "Okénka se ptají znovu" ""
shot 01-start; has 01-start "Domů"; has 01-start "Svátek má"
# zprávy ze skutečných kanálů
for _ in $(seq 14); do ui 02; text 02 | grep -q "hvězdičky" && break; sleep 5; done
shot 02-domu; crash "zprávy"; text 02-domu | grep -q "hvězdičky" || fail "Domů nemá zprávy" "$(text 02-domu)"
adb shell input swipe 160 500 160 150 300; sleep 3; shot 02-domu-dole; crash "posun Domů"
for v in Řádky Kompaktní "Velké karty" Karty; do ui 03; tap "Vzhled karty" 03; sleep 2; ui 03; tap "$v" 03; sleep 3; shot "03-$v"; crash "vzhled $v"; done
go "--es karta news"; shot 04-zpravy; has 04-zpravy "Všechno"; crash "Zprávy"
go "--es karta sport"; shot 04-sport; has 04-sport "Všechen sport"; crash "Sport"
go "--es karta src"; shot 05-zdroje; has 05-zdroje "MediaRating"; has 05-zdroje "Zpravodajství"; crash "Zdroje"
for v in "Velké karty" Karty Řádky Kompaktní; do ui 05v; tap "Vzhled karty" 05v; sleep 2; ui 05v; tap "$v" 05v; sleep 3; shot "05-$v"; crash "Zdroje: $v"; done
# finance se skutečnými kurzy
for v in "Firmy" "Výsledky"; do go "--es karta finance" 6; ui 05e; tap "$v" 05e; sleep 25; n="05e-$(echo "$v" | tr -d ' ' | iconv -t ascii//TRANSLIT)"; shot "$n"; has "$n" "Hornbach"; crash "Finance: $v"; done
adb shell am force-stop $PKG; go "--es karta finance" 14; shot 05f-finance; has 05f-finance "Hornbach Holding"; has 05f-finance "€"; crash "Finance"
for n in 1 2 3 4; do adb shell input swipe 160 520 160 180 400; sleep 2; shot "05f-finance$n"; done; crash "Finance dole"
adb shell am force-stop $PKG; go "--es karta finance" 9; ui 05g; tap "Volkswagen" 05g; sleep 6; shot 05g-detail; has 05g-detail "Půl roku"; has 05g-detail "Nejvíc za rok"; crash "podrobnosti kurzu"; adb shell input keyevent 4; sleep 2
ui 05h; tap "Přidat" 05h; sleep 2; shot 05h-vyber; has 05h-vyber "Pražská burza"; crash "výběr kurzů"; adb shell input keyevent 4; sleep 1
for v in "Velké karty" Karty Kompaktní Řádky; do ui 05i; tap "Vzhled karty" 05i; sleep 2; ui 05i; tap "$v" 05i; sleep 3; shot "05i-$v"; crash "Finance: $v"; done
# počasí a radar
go "--es mesto 'Lomnice|49.405|16.414|RPJM' --es karta weather" 25; shot 06-pocasi; has 06-pocasi "Lomnice"; crash "Počasí"
text 06-pocasi | grep -q "Pocitově" || fail "Předpověď se nenačetla" "$(text 06-pocasi)"
# kratší posuny, aby se žádná karta nepřeskočila
for n in 1 2 3 4 5 6 7 8 9; do adb shell input swipe 160 520 160 300 500; sleep 2; shot "06-pocasi$n"; done; crash "Počasí dole"
for t in "Zítra" "Východ" "Biozátěž"; do cat shots/06-pocasi?.xml | grep -q "$t" || fail "Na kartě Počasí chybí $t" "$(text 06-pocasi9)"; done
for v in "Velké karty" Karty Kompaktní Řádky; do go "--es karta weather" 2; ui 06v; tap "Vzhled karty" 06v; sleep 2; ui 06v; tap "$v" 06v; sleep 3; shot "06-$v"; crash "Počasí: $v"; done
for m in Letecká Šedá Tmavá Mapa; do ui 06m; text 06m | grep -q "$m" && { tap "$m" 06m; sleep 7; shot "06-mapa-$m"; crash "mapa $m"; }; done
adb shell am force-stop $PKG; go "--es karta weather" 8          # znovu od začátku stránky
# místo podle GPS: povolit, podstrčit polohu v Brně a zkontrolovat název
adb shell pm grant $PKG android.permission.ACCESS_FINE_LOCATION; adb shell pm grant $PKG android.permission.ACCESS_COARSE_LOCATION
adb emu geo fix 16.607 49.195 >/dev/null; go "--ez gps true --es karta weather" 6; for _ in 1 2 3 4; do adb emu geo fix 16.607 49.195 >/dev/null; sleep 4; done
shot 06-gps; has 06-gps "Brno"; crash "poloha"; go "--ez gps false --es karta weather" 5; shot 06-misto; has 06-misto "Lomnice"
go "--es karta news:near" 5; shot 06-okoli; has 06-okoli "a okolí"; crash "zprávy z okolí"
# widgety nakreslené stejně jako na ploše
adb shell appwidget grantbind --package $PKG --user 0
for g in pocasi radar zpravy sport finance; do
  go "--es widgety $g" 14; shot "07-widgety-$g"; [ $g = pocasi ] && has 07-widgety-pocasi "Předpověď na týden"; crash "widgety $g"
  for n in 1 2 3 4; do adb shell input swipe 160 520 160 140 400; sleep 2; shot "07-widgety-$g$n"; done; crash "widgety $g dole"; adb shell input keyevent 4; sleep 1
done
adb shell dumpsys appwidget | grep -c "$PKG" | tee /tmp/w; [ "$(cat /tmp/w)" -ge 28 ] || fail "Nabídka widgetů je neúplná" "$(cat /tmp/w)"
# společný stav přes oba cloudy
for c in "pc|T" "od|R1"; do
  go "--es test http://10.0.2.2:8099 --es ucet '$c' --es karta topics" 12; shot "08-sync-${c%|*}"; has "08-sync-${c%|*}" "zkušební téma"; crash "synchronizace $c"
  curl -s http://127.0.0.1:8099/soubory | python3 -c "
import json, sys
f = json.load(sys.stdin)['${c%|*}']; m = [v for k, v in f.items() if 'pocitac1' not in k]
assert len(m) == 1 and m[0]['type'] == 'android' and m[0]['items']['opt:city'][1]['name'] == 'Lomnice' and 'topic:zkušební téma' in m[0]['items'], list(f)" || fail "Stav telefonu se nenahrál (${c%|*})" "$(tail -3 server.log)"
done
# obnova na pozadí: naplánovaná a při otevřené domovské ploše opravdu proběhne
adb shell dumpsys jobscheduler | grep -q "$PKG/androidx.work.impl.background.systemjob.SystemJobService" || fail "Obnova na pozadí není naplánovaná" ""
go "--ez pozadi true" 1; adb shell input keyevent 3; sleep 25; crash "na pozadí"
go "--es karta set" 3; shot 09-nastaveni; has 09-nastaveni "OneDrive"; V=""
# nastavení je delší než obrazovka: posbírat texty během posouvání
for n in 1 2 3 4 5 6 7 8 9; do ui 09s; V="$V $(text 09s)"; echo "$V" | grep -q "Počasí s hodinami" && break; adb shell input swipe 160 520 160 280 500; sleep 1; done
for t in "Aktualizace" "Naposledy" "Běh na pozadí není omezený" "Počasí s hodinami"; do echo "$V" | grep -q "$t" || fail "V nastavení chybí: $t" "$V"; done
shot 09-nastaveni2; crash "Nastavení"
adb shell input keyevent 4; sleep 1
# otočení a návrat
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; go "--es karta home" 3; shot 10-nalezato; crash "naležato"; adb shell settings put system user_rotation 0; sleep 3
adb shell input keyevent 3; sleep 2; go "" 3; shot 11-navrat; crash "návrat"
kill %1 2>/dev/null
exit $FAILED
