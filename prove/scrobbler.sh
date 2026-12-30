#!/bin/bash
# Mostra gli ascolti registrati da Ortix Scrobbler nell'emulatore di prova (serve adb root).
A="$HOME/Android/Sdk/platform-tools/adb -s ${ORTIX_SERIALE:-emulator-5576}"; d=$(mktemp -d); trap 'rm -rf "$d"' EXIT
for f in ortix.db ortix.db-wal ortix.db-shm; do $A pull /data/data/dev.ortix.scrobbler/no_backup/$f $d/ >/dev/null 2>&1; done
python3 - "$d/ortix.db" <<'P'
import sqlite3, sys
c = sqlite3.connect(sys.argv[1])
for (t,) in c.execute("select name from sqlite_master where type='table'").fetchall():
    if t.startswith(("android_", "room_", "sqlite_")): continue
    q = c.execute(f'select * from "{t}"'); cols = [x[0] for x in q.description]
    for r in q.fetchall()[-40:]: print(t, {k: v for k, v in zip(cols, r) if v not in (None, "")})
P
