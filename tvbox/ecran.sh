#!/bin/bash
# Folosire: ./ecran.sh 1080   sau   ./ecran.sh 720 (ca din fabrica)
: "${TV:?Pune IP-ul boxului: TV=192.168.1.60:5555}"; adb connect "$TV" >/dev/null
case "$1" in
 1080) adb -s "$TV" shell -n 'wm size 1920x1080; wm density 320';;
 720) adb -s "$TV" shell -n 'wm size reset; wm density reset';;
 *) echo "1080 sau 720"; exit 1;; esac
adb -s "$TV" shell -n 'wm size; wm density'
