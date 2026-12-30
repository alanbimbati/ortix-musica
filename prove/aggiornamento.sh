#!/bin/bash
# Prova l'aggiornamento: installa VECCHIO tenendo i dati, aggiunge finti dati di ListenBrainz, installa NUOVO e mostra che cosa cambia.
# Serve adb root e l'app già configurata. Uso: prove/aggiornamento.sh VECCHIO.apk NUOVO.apk
A="$HOME/Android/Sdk/platform-tools/adb -s ${ORTIX_SERIALE:-emulator-5576}"; D=/data/data/it.ortix.musica; P=$D/shared_prefs/it.ortix.musica_preferences.xml
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
avvia() { $A shell am start -W -n it.ortix.musica/com.mardous.booming.MainActivity | grep Status; sleep 3; $A shell am force-stop it.ortix.musica; }
stato() {
  $A shell cat $P | sort > "$t/$1.pref"; mkdir "$t/$1"
  for f in music_database.db music_database.db-wal music_database.db-shm; do $A pull $D/databases/$f "$t/$1/" >/dev/null 2>&1; done
  python3 - "$t/$1/music_database.db" > "$t/$1.db" <<'P'
import sqlite3, sys
c = sqlite3.connect(sys.argv[1])
for (n,) in c.execute("select name from sqlite_master where type='table' order by 1").fetchall():
    q = c.execute(f'select * from "{n}"'); tieni = [i for i, x in enumerate(q.description) if x[0] != "time_played"]
    for r in q: print(n, [r[i] for i in tieni])
P
}
$A install -r -d "$1" | tail -1; $A shell am force-stop it.ortix.musica; sleep 1
$A shell "sed -i '/listenbrainz_/d; s#^</map>#<string name=\"listenbrainz_session\">ZmludG8=</string>\n<boolean name=\"listenbrainz_scrobbling_enabled\" value=\"true\" />\n<boolean name=\"listenbrainz_now_playing_enabled\" value=\"true\" />\n</map>#' $P"
avvia; stato prima; echo "Prima: $(grep -c listenbrainz_ "$t/prima.pref") voci, $(wc -l < "$t/prima.db") righe nel database"
$A install -r "$2" | tail -1; avvia; stato dopo
echo "== preferenze cambiate"; diff "$t/prima.pref" "$t/dopo.pref"
echo "== database"; diff "$t/prima.db" "$t/dopo.db" && echo "uguale, orari di ascolto esclusi"
echo "== file che nominano ListenBrainz"; $A shell "grep -rli listenbrainz $D" || echo nessuno
