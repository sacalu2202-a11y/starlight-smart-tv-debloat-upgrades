#!/bin/bash
# Folosire: TV=IP:5555 ./reactiveaza.sh 1   sau   TV=IP:5555 ./reactiveaza.sh nume.pachet
cd "$(dirname "$0")"; : "${TV:?Pune IP-ul boxului: TV=192.168.1.60:5555 $0 1}"
[ -n "$1" ] || { echo "Folosire: TV=IP:5555 $0 1|2|3|4|nume.pachet"; exit 1; }
adb connect "$TV" >/dev/null
if [ -f "etapa$1.txt" ]; then L=$(cat "etapa$1.txt"); else L=$1; fi
for p in $L; do echo "$p: $(adb -s "$TV" shell -n "pm enable $p" 2>&1 | tr -d '\r')"; done
echo "Astept 15 secunde ca Android sa salveze. Nu reporni boxul pana atunci."; sleep 15; adb -s "$TV" shell -n sync; echo "Gata, poti reporni."
