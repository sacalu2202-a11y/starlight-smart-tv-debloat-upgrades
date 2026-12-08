#!/bin/bash
# Interzice rularea in fundal pentru aplicatiile din fundal.txt (se deschid normal cand le pornesti).
cd "$(dirname "$0")"; TV=${TV:-192.168.0.213:5555}; adb connect $TV >/dev/null  # alt TV: TV=IP:5555 ./script.sh
while read -r p; do [ -n "$p" ] || continue
  adb -s $TV shell -n appops set "$p" RUN_IN_BACKGROUND ignore
  adb -s $TV shell -n am force-stop "$p"
  echo "$p: $(adb -s $TV shell -n appops get "$p" RUN_IN_BACKGROUND | tr -d '\r')"
done < fundal.txt
