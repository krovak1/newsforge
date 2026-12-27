#!/bin/bash
# Nainstaluje soubory NewsForge do DESTDIR (používají ho DEB, RPM, Arch i install.sh)
set -e
SRC="$(cd "$(dirname "$0")/.." && pwd)"
D="${1:-}"
install -d "$D/usr/share/newsforge" "$D/usr/bin"
cp -r "$SRC/newsforge_app" "$D/usr/share/newsforge/"
find "$D/usr/share/newsforge" -name "__pycache__" -type d -prune -exec rm -rf {} +
install -m 0755 "$SRC/newsforge.py" "$D/usr/share/newsforge/newsforge.py"
install -m 0755 "$SRC/data/newsforge.sh" "$D/usr/bin/newsforge"
install -Dm 0644 "$SRC/data/newsforge.desktop" "$D/usr/share/applications/newsforge.desktop"
install -Dm 0644 "$SRC/data/newsforge.svg" "$D/usr/share/icons/hicolor/scalable/apps/newsforge.svg"
install -Dm 0644 "$SRC/data/newsforge.svg" "$D/usr/share/pixmaps/newsforge.svg"
