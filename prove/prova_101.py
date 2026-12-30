#!/usr/bin/env python3
"""Prova la musica della 0.6.0 nell'emulatore: aggiornamento sopra la 0.5.0, storico, importazione, cartelle, suggerimento di Ortix.
Serve l'emulatore acceso da zero (PULITO=-wipe-data prove/accendi.sh MUSICA) e adb root. Uso: prova_101.py VECCHIO.apk NUOVO.apk [fase...]"""
import json
import os
import subprocess
import sys
import time
import traceback

import emulatore as e

OLD, NEW = (sys.argv[1:3] + ["", ""])[:2]
D = "/data/data/it.ortix.musica"
CSV = "timeHuman,timeMs,artist,track,album,albumArtist,durationMs,mediaPlayerPackage,mediaPlayerName,mediaPlayerVersion,event\n" + "".join(
    f"x,{1700000000000 + i * 600000},Artista importato,Brano importato {i % 3},Disco importato,,200000,it.finta,Finta,1,scrobble\n" for i in range(5))
done = []


def check(name, ok, detail=""):
    done.append(bool(ok))
    print("OK  " if ok else "NO  ", name, detail, flush=True)


def events(where=D + "/no_backup/ascolti/miei"):
    out = e.sh(f"cat {where}/ortix-*.jsonl 2>/dev/null")
    return [json.loads(x) for x in out.splitlines() if x.startswith("{")]


def plays():
    return [x for x in events() if x["op"] == "scrobble"]


def key(name):
    e.sh("cmd media_session dispatch " + name)


def install(apk):
    e.mine()
    return subprocess.run([e.ADB, "-s", e.SERIAL, "install", "-r", apk], capture_output=True, text=True, timeout=180).stdout.strip().splitlines()[-1:]


def version():
    return e.sh("dumpsys package it.ortix.musica | grep versionName").strip()


def push(name, text, folder="/sdcard/Download"):
    p = os.path.expanduser("~") + "/.cache/ortix-musica-101/" + name
    open(p, "w").write(text)
    e.sh(f"mkdir -p '{folder}'")
    e.adb("push", p, f"{folder}/{name}")
    e.sh(f"content call --method scan_file --uri content://media --arg '{folder}/{name}'")


def scroll_to(what):
    for _ in range(8):
        try:
            return e.find(what)
        except LookupError:
            e.sh("input swipe 500 1700 500 900 250"); time.sleep(0.6)
    raise LookupError(f"{what}: {e.texts()}")


def history(tab):
    e.home(); e.tap("Storico degli ascolti"); e.tap(tab); time.sleep(1)


def tree(folder):
    """La scelta di sistema: si va alla radice della memoria e si apre la cartella."""
    time.sleep(2)
    t = e.texts()
    root = [x for x in t if x and "SDK" in x]
    folder, *inside = folder.split("/")
    if folder not in t and root:
        e.tap(root[0]); time.sleep(1.5)
    elif folder not in t:
        e.tap("Mostra cartelle principali"); time.sleep(1)
        root = [x for x in e.texts() if x and ("Android SDK" in x or "sdk" in x.lower() or "AOSP" in x)]
        print("     radici:", e.texts()[-6:])
        e.tap(root[-1]); time.sleep(1.5)
    for name in (folder, *inside):
        scroll_to(name); e.tap(name); time.sleep(1.5)
    e.tap("Usa questa cartella"); time.sleep(1); e.tap("Consenti"); time.sleep(2)


def welcome():
    """I passi della prima apertura, con i permessi già dati."""
    for _ in range(8):
        t = e.texts()
        if "Tracce Principali" in t or "Album" in t:
            return
        b = [x for x in t if x in ("Per Iniziare", "Continua", "Avanti", "Fine", "Salta", "Inizia")]
        print("     benvenuto:", t[:3], b)
        if not b:
            return
        e.tap(b[-1]); time.sleep(2)


def aggiornamento():
    e.adb("uninstall", "it.ortix.musica")
    print(install(OLD), version())
    for p in ("READ_MEDIA_AUDIO", "POST_NOTIFICATIONS"):
        e.sh(f"pm grant it.ortix.musica android.permission.{p}")
    e.start(); time.sleep(6)
    print("     prima apertura:", e.texts()[:12]); e.shot("a00-031")
    welcome()
    e.home()
    e.tap("Album"); e.tap("Album finto 01-1"); time.sleep(1); e.tap("Alba 1-1*"); time.sleep(34); key("pause")
    e.stop(); time.sleep(1)
    before = e.sh(f"cat {D}/shared_prefs/it.ortix.musica_preferences.xml | sort")
    dbs = e.sh(f"ls {D}/databases"); heard = plays()
    print(install(NEW), version())
    check("aggiornata", "0.6.0" in version())
    e.start(); time.sleep(4); e.stop()
    after = e.sh(f"cat {D}/shared_prefs/it.ortix.musica_preferences.xml | sort")
    lost = set(before.splitlines()) - set(after.splitlines())
    check("preferenze conservate", not lost, str(lost)[:300])
    check("database conservati", set(dbs.split()) <= set(e.sh(f"ls {D}/databases").split()))
    check("storico conservato", heard == plays()[:len(heard)], str(len(heard)))
    check("ascolti delle altre app spenti dopo l'aggiornamento", "ascolti.OtherApps" not in e.sh("dumpsys package it.ortix.musica | sed -n '/enabledComponents/,/^$/p'"))
    check("nessuno Scrobbler installato", "scrobbler" not in e.sh("pm list packages"))


def ascolto():
    e.home(); e.tap("Album"); e.tap("Album finto 02-1"); time.sleep(1)
    n = len(plays())
    e.tap("Alba 2-1*"); time.sleep(20)
    check("prima della soglia non conta", len(plays()) == n)
    time.sleep(13)
    p = plays()[n:]
    check("ascolto valido una volta", len(p) == 1 and p[0]["track"].startswith("Alba 2-1"), str(p)[:300])
    key("pause"); time.sleep(3); key("play"); time.sleep(2); key("pause"); time.sleep(1)
    check("pausa e ripresa non lo raddoppiano", len(plays()) == n + 1)


def ripresa():
    e.home(); e.tap("Album"); scroll_to("Album finto 03-1"); e.tap("Album finto 03-1"); time.sleep(1)
    n = len(plays())
    e.tap("Alba 3-1*"); time.sleep(17); key("pause"); time.sleep(2)
    saved = e.sh(f"cat {D}/shared_prefs/ortix_ascolti.xml")
    check("a metà è salvato", "in_corso" in saved)
    e.sh("kill -9 $(pidof it.ortix.musica)"); time.sleep(2)
    check("dopo la chiusura forzata non conta ancora", len(plays()) == n)
    e.start(); time.sleep(4); key("play"); time.sleep(8)
    print("     ora:", e.playing())
    check("ripresa, sotto la soglia", len(plays()) == n, str(len(plays()) - n))
    time.sleep(10); key("pause"); time.sleep(1)
    p = plays()[n:]
    check("ripresa dopo riavvio: un ascolto", len(p) == 1 and p[0]["track"].startswith("Alba 3-1"), str(p)[:300])


def importa():
    push("storico-finto.csv", CSV)
    sha = e.sh("sha256sum /sdcard/Download/storico-finto.csv")
    n = len(plays())
    for giro in (1, 2):
        history("Importa"); e.tap("Scegli i file"); time.sleep(2.5)
        try:
            e.wait("storico-finto.csv", 4)
        except LookupError:
            root = [x for x in e.texts() if x and "SDK" in x]
            e.tap(root[0] if root else "Mostra cartelle principali"); time.sleep(1.5); scroll_to("Download"); e.tap("Download"); time.sleep(1.5)
        e.tap("storico-finto.csv"); time.sleep(1.5)
        if "Anteprima dell’importazione" not in e.texts():
            for b in ("Seleziona", "Apri"):
                if b in e.texts():
                    e.tap(b); break
        e.wait("Anteprima dell’importazione", 8); print("     anteprima:", [x for x in e.texts() if x and "\n" in x]); e.shot(f"a1{giro}-anteprima")
        if giro == 1:
            check("l'anteprima non scrive", len(plays()) == n)
            e.tap("Importa", len([x for x in e.texts() if x == "Importa"]) - 1); time.sleep(2)
        else:
            check("ripetuta: niente da importare", "Importa" not in e.texts()[-3:]); e.tap("Annulla")
        check(f"importazione {giro}: cinque ascolti distinti, nessun doppione", len(plays()) == n + 5, str(len(plays()) - n))
    check("originale intatto", sha == e.sh("sha256sum /sdcard/Download/storico-finto.csv"))
    history("Recenti"); e.shot("a13-recenti"); e.tap("Classifiche"); e.tap("Sempre"); time.sleep(1); e.shot("a14-classifiche")


def cartella():
    e.sh("rm -rf /sdcard/StoricoFinto; mkdir -p /sdcard/StoricoFinto")
    other = {"v": 1, "id": "", "op": "scrobble"}
    history("Cartella"); e.shot("a20-cartella"); e.tap("Scegli una cartella"); tree("StoricoFinto")
    time.sleep(2)
    shared = events("/sdcard/StoricoFinto")
    check("tutto lo storico è nella cartella", {x["id"] for x in shared} == {x["id"] for x in events()}, str(len(shared)))
    # un secondo dispositivo: gli stessi eventi di un ascolto, con un'altra identità, un'ora prima
    p = plays()[0]
    import hashlib
    ts = p["ts"] - 3600_000
    q = dict(p, dev="aaaaaaaaaa", ts=ts, track="Dal tablet finto", hlc=p["hlc"] + 1)
    q["id"] = hashlib.sha256(f"scrobble|aaaaaaaaaa|{ts}|{q['artist']}|{q['track']}".encode()).hexdigest()[:len(p["id"])]
    push("ortix-aaaaaaaaaa-2026-12.jsonl", json.dumps(q, ensure_ascii=False) + "\n", "/sdcard/StoricoFinto")
    e.tap("Rileggi adesso"); time.sleep(2); e.shot("a21-cartella-letta")
    history("Recenti"); e.sh("input swipe 500 1700 500 900 250"); time.sleep(1)
    check("arriva l'ascolto dell'altro dispositivo", "Dal tablet finto" in e.sh(f"cat {D}/no_backup/ascolti/altri.jsonl"))
    again = events("/sdcard/StoricoFinto")
    check("rileggere non riscrive", len(again) == len(shared) + 1, str(len(again)))


def cartelle():
    # .nomedia non serve: Android non ha ancora letto la cartella nuova
    e.sh("mkdir -p '/sdcard/Altra musica' && cp '/sdcard/Music/Radio/Brano radio 01.mp3' '/sdcard/Altra musica/'")
    e.home(); check("Ortix suggerito nella pagina iniziale", "Installa Ortix, l’app di base" in e.texts()); e.shot("a30-suggerimento")
    e.tap("Scarica Ortix"); e.shot("a31-scarica"); e.tap("OK")
    e.sh("input tap 540 0")
    e.tap("Sincronizzazione*" if any((x or "").startswith("Sincronizzazione") for x in e.texts()) else "Syncthing*"); time.sleep(2); e.shot("a32-syncthing")
    scroll_to("Aggiungi una cartella"); time.sleep(1); e.shot("a33-cartelle")
    check("cartella predefinita in elenco", any((x or "").endswith("predefinita") for x in e.texts()), str([x for x in e.texts() if x and "predefinita" in x]))
    e.tap("Aggiungi una cartella"); tree("Altra musica"); time.sleep(4)
    e.shot("a34-aggiunta"); print("     ", [x for x in e.texts() if x][:30])
    check("cartella aggiunta in elenco", any("Altra musica" in (x or "") for x in e.texts()))
    e.home(); e.tap("Non ora"); check("«Non ora» la toglie", "Installa Ortix, l’app di base" not in e.texts())
    e.stop(); e.home(); check("e resta tolta", "Installa Ortix, l’app di base" not in e.texts())
    e.sh("cmd uimode night yes"); time.sleep(1.5); history("Cartella"); e.shot("a40-scuro"); e.sh("cmd uimode night no")


e.DOCS = os.path.expanduser("~") + "/.cache/ortix-musica-101/schermate"


def run(phases):
    for f in phases:
        print("==", getattr(f, "__name__", f), flush=True)
        try:
            (f if callable(f) else globals()[f])()
        except Exception as x:
            done.append(False); print("NO  ", f, "interrotta:", x); traceback.print_exc(limit=3, file=sys.stdout)
            print("     a video:", e.texts()[:25])
            try: e.shot("errore-" + getattr(f, "__name__", str(f)))
            except Exception: pass
    c = e.crashes()
    check("nessun arresto", "it.ortix.musica" not in c, c[-1500:])
    print(f"{sum(done)} su {len(done)}")


if __name__ == "__main__":
    run(sys.argv[3:] or ["aggiornamento", "ascolto", "ripresa", "importa", "cartella", "cartelle"])
