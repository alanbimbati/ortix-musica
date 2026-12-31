#!/usr/bin/env python3
"""Prova l'APK arm64 da consegnare insieme a Ortix vero, in un emulatore che traduce arm64 (immagine google_apis; l'app non usa niente di Google).
Uso: ORTIX_AVD=ortix_musica_ga ORTIX_SERIALE=emulator-5590 prova_ortix.py VECCHIO-arm64.apk NUOVO-arm64.apk ORTIX.apk"""
import re
import sys
import time

import emulatore as e
import prova_101 as m
import prova_podcast as p
from prova_101 import check


def senza():
    # Da zero: un giro precedente lascia Ortix, la cartella già concessa e i suoi file.
    e.mine()
    for x in ("it.ortix.musica", "it.ortix.file"):
        e.adb("uninstall", x)
    e.sh("rm -rf /sdcard/Ortix; logcat -c")
    print(m.install(m.OLD), m.version()); check("arm64: si parte dalla 0.6.0", "0.6.0" in m.version(), m.version())
    for x in ("READ_MEDIA_AUDIO", "POST_NOTIFICATIONS"):
        e.sh(f"pm grant it.ortix.musica android.permission.{x}")
    e.start(); time.sleep(10); m.welcome(); time.sleep(1); e.stop()
    print(m.install(m.NEW), m.version()); e.home()
    check("arm64: aggiornata dalla 0.6.0", "0.7.0" in m.version() and "arm64" in e.sh("dumpsys package it.ortix.musica | grep primaryCpuAbi"), m.version())
    check("senza Ortix, l'app lo suggerisce", "Installa Ortix, l’app di base" in e.texts())
    p.song("Album finto 01-1", "Alba 1-1*"); check("arm64: suona", p.is_playing("musica"), str(p.sessions())); m.key("pause")


def con():
    print(m.install(sys.argv[3]), e.sh("dumpsys package it.ortix.file | grep versionName").strip())
    e.sh("appops set it.ortix.file MANAGE_EXTERNAL_STORAGE allow")
    e.stop(); e.home(); check("con Ortix, il suggerimento sparisce", "Installa Ortix, l’app di base" not in e.texts())
    p.podcast(); e.tap("Impostazioni dei podcast"); time.sleep(1); p.scroll("Usa la cartella Ortix"); e.tap("Usa la cartella Ortix"); time.sleep(2); e.tap("Continua in Ortix"); time.sleep(6)
    e.shot("c10-richiesta"); print("     ", [x for x in e.texts() if x][:12])
    check("si apre la conferma di Ortix", any((x or "").startswith("Una cartella per") for x in e.texts()))
    e.tap("Conferma"); time.sleep(5); e.shot("c11-ritorno"); t = [x for x in e.texts() if x]; print("     ", t[-14:])
    check("al ritorno la cartella è già in uso", {"Ortix/Musica/Podcast", "Music/Podcast", "I dati di Musica sono in Ortix/Musica"} & set(t), str(t)[-300:])
    p.scroll("Non è una copia di sicurezza*"); time.sleep(1); t = [x for x in e.texts() if x]; e.shot("c11a-stato"); i = t.index("Sincronizzazione") if "Sincronizzazione" in t else 0; print("     ", t[i:i + 6])
    check("le impostazioni dei podcast dicono com'è messa la cartella", {"Non collegata", "Condivisa · in attesa", "✓ Sincronizzata", "Sincronizzazione spenta", "Sincronizzazione in attesa"} & set(t), str(t[i:i + 6]))
    p.scroll("Avanzate"); e.tap("Avanzate"); time.sleep(1); p.scroll("Fai il backup ora"); e.tap("Fai il backup ora"); time.sleep(2)
    e.shot("c11b-backup"); print("     ", [x for x in e.texts() if x and ("alvat" in x or "backup" in x.lower())])
    find = lambda: e.sh("find /sdcard/ /data/media/0/ /data/data/it.ortix.file/ -path '*Podcast/backup/*.json' 2>/dev/null").strip()
    p.until(find, 40); f = find(); check("il backup è nella cartella di Ortix", f.endswith(".json"), f or e.sh("ls -R /sdcard/Ortix 2>&1 | head -20; logcat -d | grep -iE 'ortix|DocumentsProvider|SecurityException' | tail -40"))
    m.history("Cartella"); time.sleep(1); e.shot("c12-storico"); print("     ", [x for x in e.texts() if x][-10:])
    b = [x for x in e.texts() if x and "Ortix" in x and "artella" in x]
    print("     pulsanti:", b)


if __name__ == "__main__":
    m.run([senza, con])
