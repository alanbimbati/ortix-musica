#!/usr/bin/env python3
"""Dà a ogni brano dell'album «Stati di prova» uno stato vero, con i Syncthing temporanei di prove/syncthing_vero.py già avviati.
Uso: stati.py prepara | cambia (il brano 6 cambia sul tablet, che però lo manda lentissimo) | arriva"""
import os, shutil, sys, time

import emulatore as e
import syncthing_vero as st
from musica_finta import STATI

DIR = st.FOLDER + "/Stati"


def ignore(node, *names):
    st.rest(node, "POST", "db/ignores?folder=musica", {"ignore": list(names)})


def escape(name):
    return "/Stati/" + name.replace("[", "\\[").replace("]", "\\]")


def prepare():
    # Tolti dove non devono essere: prima l'esclusione, poi il file.
    ignore("Tablet", escape(STATI[2][0]))
    ignore("Computer", escape(STATI[1][0]), escape(STATI[2][0]))
    ignore("Telefono", escape(STATI[3][0]))
    for node, i in (("Tablet", 2), ("Computer", 1), ("Computer", 2)):
        os.remove(f"{st.folder(node)}/Stati/{STATI[i][0]}")
    base = STATI[4][0][:-4]
    e.sh(f"cp '{DIR}/{base}.mp3' '{DIR}/{base}.sync-conflict-20261226-101010-ABCDEFG.mp3'")
    for n in st.GUI:
        st.scan(n)
    e.sh(f"content call --method scan_file --uri content://media --arg '{DIR}/{base}.sync-conflict-20261226-101010-ABCDEFG.mp3'")
    time.sleep(3)


def change():
    o = st.rest("Tablet", "GET", "config/options")
    o.update(maxSendKbps=1, limitBandwidthInLan=True)
    st.rest("Tablet", "PUT", "config/options", o)
    home = f"{st.folder('Tablet')}/Stati"
    shutil.copy(f"{home}/{STATI[0][0]}", f"{home}/08 In arrivo.mp3")
    for name in (STATI[5][0], "08 In arrivo.mp3"):
        # Rumore: compresso o riusato a pezzi arriverebbe subito.
        with open(f"{home}/{name}", "ab") as f:
            f.write(os.urandom(3_000_000))
    st.scan("Tablet")


def arrive():
    """Toglie il limite: il brano arriva e deve comparire da solo nella libreria."""
    o = st.rest("Tablet", "GET", "config/options")
    o["maxSendKbps"] = 0
    st.rest("Tablet", "PUT", "config/options", o)
    st.wait("arrivo", st.synced, 90)


if __name__ == "__main__":
    {"prepara": prepare, "cambia": change, "arriva": arrive}[sys.argv[1]]()
