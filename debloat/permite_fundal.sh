#!/bin/bash
# Anuleaza limitarea: aplicatiile din fundal.txt au din nou voie sa ruleze in fundal.
cd "$(dirname "$0")"; TV=${TV:-192.168.0.213:5555}; adb connect $TV >/dev/null  # alt TV: TV=IP:5555 ./script.sh
while read -r p; do [ -n "$p" ] && adb -s $TV shell -n appops set "$p" RUN_IN_BACKGROUND allow && echo "$p: permis"; done < fundal.txt
