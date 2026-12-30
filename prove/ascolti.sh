#!/bin/bash
# Segue per N secondi titolo e artista esposti dalla sessione multimediale. Uso: prove/ascolti.sh 180
A="$HOME/Android/Sdk/platform-tools/adb -s ${ORTIX_SERIALE:-emulator-5576}"; fine=$((SECONDS+$1)); prima=
while [ $SECONDS -lt $fine ]; do
  ora=$($A shell dumpsys media_session 2>/dev/null | grep -A20 'package=it.ortix.musica' | grep -oE 'state=[A-Z]+\(|description=.*' | tr '\n' ' ')
  [ "$ora" != "$prima" ] && [ -n "$ora" ] && echo "$(date +%T) $ora"; prima=$ora; sleep 1
done
