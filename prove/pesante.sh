#!/bin/bash
# Prende il blocco condiviso per lavori pesanti, aspetta 10 GiB liberi, esegue il comando, ferma il nostro demone Gradle e rilascia.
# Regola comune: al massimo 40 minuti per turno, poi almeno 10 di pausa; mai tenuto mentre si scrive o si legge.
# Uso: prove/pesante.sh comando...     oppure: prove/pesante.sh --prendi | --rilascia
# I blocchi sono due: si prende il primo libero. Nome e registro si cambiano con ORTIX_CHI e ORTIX_GRADLE se due copie di lavoro girano insieme.
io=${ORTIX_CHI:-OrtixMusica}; R=${ORTIX_GRADLE:-/tmp/ortix-musica-gradle}; ULTIMO=$R-ultimo-turno
L=/tmp/ortix-lavoro-pesante.lock
for c in /tmp/ortix-lavoro-pesante.lock /tmp/ortix-lavoro-pesante-2.lock; do [ "$(cat $c/chi 2>/dev/null)" = "$io" ] && L=$c; done
rilascia() {
  if [ "$(cat $L/chi 2>/dev/null)" = "$io" ]; then
    # Registro nostro: i demoni delle altre app non si toccano.
    [ -d $R ] && (cd "$(dirname "$0")/.." && bash ./gradlew -Dorg.gradle.daemon.registry.base=$R --stop >/dev/null 2>&1)
    date +%s > $ULTIMO; rm -f "$L/chi"; rmdir "$L"
  fi
}
if [ "$1" = --rilascia ]; then rilascia; exit; fi
# Sotto carico il portatile si scarica anche attaccato: sotto il 40% non si affianca un altro lavoro, sotto il 25% non si parte.
batteria() { cat /sys/class/power_supply/BAT1/capacity 2>/dev/null || echo 100; }
regge() {
  local soglia=25
  for c in /tmp/ortix-lavoro-pesante.lock /tmp/ortix-lavoro-pesante-2.lock; do [ -d $c ] && soglia=40; done
  [ "$(batteria)" -ge $soglia ] && [ "$(df -BG --output=avail "$HOME" | tail -1 | tr -dc 0-9)" -ge 40 ]
}
fine=$(( $(date +%s) + ${ATTESA:-110} ))
while [ "$(date +%s)" -lt $fine ]; do
  if [ $(( $(date +%s) - $(cat $ULTIMO 2>/dev/null || echo 0) )) -ge 600 ] && regge; then for c in /tmp/ortix-lavoro-pesante.lock /tmp/ortix-lavoro-pesante-2.lock; do
      mkdir "$c" 2>/dev/null && { L=$c; echo "$io" > "$L/chi"; preso=1; break 2; }; done; fi
  sleep 1
done
[ -n "$preso" ] || { echo "Occupati: $(cat /tmp/ortix-lavoro-pesante*.lock/chi 2>/dev/null | tr '\n' ' '), batteria $(batteria)%"; exit 75; }
for _ in $(seq 1 36); do
  [ "$(awk '/MemAvailable/{print int($2/1048576)}' /proc/meminfo)" -ge 10 ] && ok=1 && break; sleep 5
done
[ -n "$ok" ] || { echo "Meno di 10 GiB disponibili"; rilascia; exit 75; }
[ "$1" = --prendi ] && exit 0
trap rilascia EXIT
# Sotto il 15% il lavoro si ferma in modo pulito (tutto il suo gruppo di processi) e libera il posto.
setsid "$@" & lavoro=$!
( while sleep 120; do [ "$(batteria)" -lt 15 ] && { echo "Batteria sotto il 15%: fermo il lavoro"; kill -TERM -- -$lavoro; break; }; done ) & guardia=$!
wait $lavoro; r=$?; kill $guardia 2>/dev/null; exit $r
