#!/usr/bin/env bash
# Nakreslí náhledy widgetů do docs/ a do nabídky widgetů. Potřebuje kotlinc a písmo; org.json: json-20240303.jar
#   KOTLINC=/cesta/kotlinc/bin/kotlinc JSON=json.jar FONT=Roboto-Regular.ttf BOLD=Roboto-Medium.ttf scripts/nahledy/nahledy.sh
set -e
cd "$(dirname "$0")/../.."
O=$(mktemp -d); trap 'rm -rf "$O"' EXIT
S=app/src/main/java/cz/marek/newsforge
"${KOTLINC:-kotlinc}" -nowarn -jvm-target 17 -cp "$JSON" -d "$O" $S/{Core,State,Weather,Burza,Draw,Scene}.kt scripts/nahledy/Nahledy.kt
mkdir -p docs
java -Djava.awt.headless=true -cp "$O:$JSON:$(dirname "$(dirname "$(readlink -f "$(command -v "${KOTLINC:-kotlinc}")")")")/lib/kotlin-stdlib.jar" cz.marek.newsforge.NahledyKt docs app/src/main/res/drawable-nodpi "$FONT" "$BOLD" app/src/main/assets/mapa.json "$@"
