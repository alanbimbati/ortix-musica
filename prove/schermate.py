#!/usr/bin/env python3
"""Rifà le schermate in docs/schermate sull'APK installato. Serve: libreria finta, prove/server_finti.py acceso, radio e chiave già scelte.
Uso: schermate.py [gruppo...]   gruppi: base radio syncthing file scuro inglese"""
import sys
import time

import emulatore as e

ALBUM = "Album finto 01-1"


def pause():
    e.sh("cmd media_session dispatch pause")
    time.sleep(1)


def scroll():
    e.sh("input swipe 500 1700 500 400 250")
    time.sleep(0.7)


def base():
    e.home(); e.shot("02-inizio")
    e.tap("Album"); e.tap(ALBUM); time.sleep(0.8); e.shot("03-album")
    e.tap("Alba 1-1*"); time.sleep(1); pause()
    e.sh("input tap 450 2110"); time.sleep(1.2); e.shot("04-lettore")
    e.tap("Mostra testo"); time.sleep(1); e.shot("05-testo-locale"); e.back(); e.back()
    e.home(); e.tap("Impostazioni"); e.tap("Rete"); e.shot("06-rete-spenta"); e.back()
    scroll(); e.tap("Informazioni"); time.sleep(0.8); e.shot("07-informazioni")


def radio():
    e.home(); e.tap("Radio"); e.shot("08-radio")
    scroll(); e.tap("Aggiungi una radio web"); e.tap("Nome"); e.write("Radio di prova"); e.tap("Indirizzo del flusso"); e.write("http://10.0.2.2:8155/live")
    e.shot("09-radio-web"); e.sh("input keyevent 66"); time.sleep(0.8); print(e.texts()); e.shot("10-radio-web-conferma"); e.tap("Annulla")


def syncthing():
    for version, name in (("v2.2.1", "11-syncthing-2.2"), ("v2.1.7", "12-syncthing-2.1")):
        open("/tmp/ortix-musica-versione", "w").write(version)
        e.home(); e.tap("Impostazioni"); scroll(); e.tap("Syncthing"); time.sleep(4); scroll(); scroll(); print(version, e.texts()[-9:]); e.shot(name)


def file():
    e.home(); e.tap("Album"); e.tap(ALBUM); time.sleep(0.8)
    e.sh("input tap 990 1800"); time.sleep(0.8); e.tap("Elimina dal dispositivo"); e.shot("13-elimina"); e.tap("Annulla")


def scuro():
    e.sh("cmd uimode night yes"); time.sleep(1.5)
    e.home(); e.shot("14-inizio-scuro"); e.tap("Radio"); e.shot("15-radio-scuro")
    e.sh("cmd uimode night no"); time.sleep(1)


def inglese():
    e.sh("cmd locale set-app-locales " + e.PKG + " --user 0 --locales en"); time.sleep(1.5)
    e.start(); time.sleep(1); print(e.texts()[:6]); e.shot("17-inglese")
    e.sh("cmd locale set-app-locales " + e.PKG + " --user 0 --locales it"); time.sleep(1.5)


if __name__ == "__main__":
    for g in sys.argv[1:] or ["base", "radio", "syncthing", "file", "scuro"]:
        globals()[g]()
    print(e.crashes()[:500] or "nessun arresto anomalo")
