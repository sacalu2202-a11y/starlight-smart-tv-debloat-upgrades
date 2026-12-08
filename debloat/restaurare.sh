#!/bin/bash
# Reactiveaza TOT ce a fost dezactivat de dezactiveaza.sh (toate etapele).
# Cu parametrul "launcher" pune inapoi si launcher-ul original Zeasn ca implicit.
cd "$(dirname "$0")"; TV=${TV:-192.168.0.213:5555}  # alt TV: TV=IP:5555 ./script.sh
adb connect $TV >/dev/null
cat etapa1.txt etapa2.txt etapa3.txt etapa4.txt | while read -r p; do [ -n "$p" ] && echo "$p: $(adb -s $TV shell -n pm enable --user 0 "$p" 2>&1 | tr -d '\r')"; done
if [ "$1" = "launcher" ]; then
  adb -s $TV shell cmd package set-home-activity --user 0 cn.zeasn.launcher.vstoresubclient.cvte/com.zeasn.smart.tv.ui.WelcomeActivity
  echo "Launcher-ul original Zeasn e din nou implicit."
fi
# EShare a fost dezinstalat doar pentru utilizator (pm uninstall -k --user 0) pe 2026-12-08: il readuce exact cum era (Android 7 n-are "pm install-existing", folosim readucere/readu.jar)
adb -s $TV push readucere/readu.jar /data/local/tmp/readu.jar >/dev/null && adb -s $TV shell -n CLASSPATH=/data/local/tmp/readu.jar app_process / Readu com.ecloud.eshare.server
