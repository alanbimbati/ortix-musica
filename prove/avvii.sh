#!/bin/bash
# Avvii a freddo alternati fra due app, nello stesso stato di compilazione. Uso: prove/avvii.sh PACCHETTO1 PACCHETTO2
A="$HOME/Android/Sdk/platform-tools/adb -s emulator-5576"
for r in 1 2; do for p in "$@"; do t=(); for i in 1 2 3 4 5 6; do t+=("$($A shell "am force-stop $p; sleep 1; echo 3 > /proc/sys/vm/drop_caches; sleep 1; am start -W -n $p/com.mardous.booming.MainActivity" | awk '/TotalTime/{print $2+0}')"); done; echo "$p $(printf '%s\n' "${t[@]}" | sort -n | tr '\n' ' ')"; done; done
