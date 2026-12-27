#!/bin/bash
[ "$(id -u)" -eq 0 ] || { echo "Spusťte jako root"; exit 1; }
rm -rf /usr/share/newsforge /usr/bin/newsforge /usr/share/applications/newsforge.desktop \
       /usr/share/icons/hicolor/scalable/apps/newsforge.svg \
       /usr/share/pixmaps/newsforge.svg
echo "Odinstalováno."
