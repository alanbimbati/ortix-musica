#!/bin/bash
# Spegne il nostro emulatore, e solo il nostro.
A="$HOME/Android/Sdk/platform-tools/adb -s emulator-${ORTIX_PORTA:-5576}"
[ "$($A shell getprop ro.boot.qemu.avd_name | tr -d '\r')" = "${ORTIX_AVD:-ortix_musica_aosp}" ] && $A emu kill && sleep 5
