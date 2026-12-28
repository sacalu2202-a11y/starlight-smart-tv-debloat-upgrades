#!/bin/bash
# Folosire: TV=IP:5555 ./dezactiveaza.sh 1   (1 = actualizari/telemetrie producator, 2 = aplicatii inutile,
#           3 = YouTube, dupa ce merge SmartTube, 4 = launcherul din fabrica, ultimul)
cd "$(dirname "$0")"; : "${TV:?Pune IP-ul boxului: TV=192.168.1.60:5555 $0 1}"
[ -f "etapa$1.txt" ] || { echo "Folosire: TV=IP:5555 $0 1|2|3|4"; exit 1; }
adb connect "$TV" >/dev/null
if [ "$1" = 4 ]; then
  H=$(adb -s "$TV" shell -n cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1 | tr -d '\r')
  case "$H" in ro.tvlite2/*) ;; *) echo "Opresc: launcherul implicit e $H, nu TV Lite 2. Pune-l intai pe el."; exit 1;; esac
fi
while read -r p; do [ -n "$p" ] && echo "$p: $(adb -s "$TV" shell -n "pm disable-user --user 0 $p" 2>&1 | tr -d '\r')"; done < "etapa$1.txt"
# Android scrie starea pe disc dupa ~10 s; o repornire mai devreme pierde tot
echo "Astept 15 secunde ca Android sa salveze. Nu reporni boxul pana atunci."; sleep 15; adb -s "$TV" shell -n sync; echo "Gata, poti reporni."
