#!/bin/bash
# Accende l'emulatore senza finestra (AVD ortix_musica_aosp, Android 15 senza Google) e ci mette la musica finta. Uso: accendi.sh CARTELLA_MUSICA
# PULITO=-wipe-data riparte da zero. Da usare con il blocco di pesante.sh già preso. Per spegnere: prove/spegni.sh
# Un'altra copia di lavoro usa un AVD e una porta suoi: ORTIX_AVD e ORTIX_PORTA.
AVD=${ORTIX_AVD:-ortix_musica_aosp}; PORTA=${ORTIX_PORTA:-5576}
S=~/Android/Sdk; A="$S/platform-tools/adb -s emulator-$PORTA"
if ss -ltnH "sport = :$PORTA" | grep -q .; then echo "La porta $PORTA è occupata: non accendo"; exit 1; fi
nohup taskset -c 0-3 $S/emulator/emulator -avd $AVD -port $PORTA -no-window -no-audio -no-boot-anim -no-snapshot $PULITO -gpu swiftshader_indirect >/tmp/$AVD-emulatore.log 2>&1 &
$A wait-for-device
until [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done
$A root >/dev/null; sleep 2; $A wait-for-device
if [ "$($A shell getprop persist.sys.locale | tr -d '\r')" != it-IT ]; then
  $A shell "setprop persist.sys.locale it-IT; setprop persist.sys.timezone Europe/Rome; stop; sleep 1; setprop sys.boot_completed 0; start"
  until [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done
fi
$A shell "settings put global hide_error_dialogs 1; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; settings put system screen_off_timeout 1800000; svc power stayon true; wm dismiss-keyguard"
if [ -n "$1" ] && ! $A shell ls /sdcard/Music/Sincronizzata >/dev/null 2>&1; then
  $A push "$1/." /sdcard/Music/ | tail -1
  $A shell "content call --method scan_volume --uri content://media --arg external_primary" >/dev/null
fi
# Appena acceso, con la grafica software, il sistema è lento a rispondere: si aspetta che si calmi.
for _ in $(seq 1 30); do [ "$($A shell cat /proc/loadavg | awk '{print int($1)}')" -lt 4 ] && break; sleep 3; done
$A shell "am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null; settings put system font_scale 1.0; cmd uimode night no" >/dev/null
$A shell "content query --uri content://media/external/audio/media --projection _id" | grep -c Row
