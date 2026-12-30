#!/bin/bash
# Avvio a freddo, memoria e scorrimento di un'app già configurata. Uso: prove/misure.sh PACCHETTO [avvii]
# Stesso emulatore, stessa libreria; fermare la musica prima. Attività: com.mardous.booming.MainActivity
P=$1; N=${2:-10}; A="$HOME/Android/Sdk/platform-tools/adb -s ${ORTIX_SERIALE:-emulator-5576}"
libera() { awk '/MemAvailable/{print int($2/1048576)}' /proc/meminfo; }
[ "$(libera)" -ge 8 ] || { echo "Meno di 8 GB liberi"; exit 1; }
attivita=$P/com.mardous.booming.MainActivity; t=()
$A shell "cmd package compile -m speed-profile -f $P >/dev/null; am start -W -n $attivita >/dev/null; sleep 3"
for i in $(seq "$N"); do
  t+=("$($A shell "am force-stop $P; sleep 1; echo 3 > /proc/sys/vm/drop_caches; sleep 1; am start -W -n $attivita" | awk '/TotalTime/{print $2+0}')"); sleep 1
done
echo "$P avvio ms: ${t[*]}  mediana $(printf '%s\n' "${t[@]}" | sort -n | awk '{a[NR]=$1} END{print (a[int((NR+1)/2)]+a[int(NR/2)+1])/2}')"
sleep 6
for i in 1 2 3; do $A shell dumpsys meminfo $P | awk '/TOTAL PSS/{printf "PSS %d kB  RSS %d kB\n",$3,$6}'; sleep 1; done
$A shell "input tap 324 2098; sleep 2; dumpsys gfxinfo $P reset >/dev/null; for i in 1 2 3 4 5 6 7 8 9 10; do input swipe 500 1500 500 500 120; sleep 0.5; done; dumpsys gfxinfo $P" |
  grep -E 'Total frames|Janky frames:|50th percentile|90th percentile|99th percentile' | head -5 | sed 's/^ */scorrimento /'
$A shell dumpsys meminfo $P | awk '/TOTAL PSS/{printf "dopo lo scorrimento PSS %d kB\n",$3}'
echo "RAM libera sul computer: $(libera) GB"
