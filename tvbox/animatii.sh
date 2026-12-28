#!/bin/bash
# Folosire: ./animatii.sh oprit   sau   ./animatii.sh normal (ca din fabrica)
: "${TV:?Pune IP-ul boxului: TV=192.168.1.60:5555}"; adb connect "$TV" >/dev/null
case "$1" in
 oprit) adb -s "$TV" shell -n 'settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0.5';;
 normal) adb -s "$TV" shell -n 'settings put global window_animation_scale 1; settings put global transition_animation_scale 1; settings delete global animator_duration_scale';;
 *) echo "oprit sau normal"; exit 1;; esac
