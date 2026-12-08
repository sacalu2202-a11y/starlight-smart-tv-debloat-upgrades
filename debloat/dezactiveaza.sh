#!/bin/bash
# Folosire: ./dezactiveaza.sh 1   (sau 2, 3, 4)
cd "$(dirname "$0")"; TV=${TV:-192.168.0.213:5555}  # alt TV: TV=IP:5555 ./script.sh
[ -f "etapa$1.txt" ] || { echo "Folosire: $0 1|2|3|4"; exit 1; }
adb connect $TV >/dev/null
while read -r p; do [ -n "$p" ] && echo "$p: $(adb -s $TV shell -n pm disable-user --user 0 "$p" 2>&1 | tr -d '\r')"; done < "etapa$1.txt"
adb -s $TV shell -n cmd package set-home-activity --user 0 ro.tvlite2/.Main >/dev/null && echo "TV Lite 2 re-setat ca launcher implicit."
