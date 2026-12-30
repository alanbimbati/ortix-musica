#!/usr/bin/env python3
"""Prova gli ascolti delle altre app, il passaggio da Ortix Scrobbler e l'avviso (0.6.0), con due lettori finti (prove/lettore_finto).
Serve l'app installata e già aperta una volta, e adb root. Uso: prova_altre.py LETTORE.apk ALTRO.apk SCROBBLER.apk|- [fase...]"""
import hashlib
import json
import sys
import time

import emulatore as e
import prova_101 as m
from prova_101 import check, D

F1, F2, SCR = (sys.argv[1:4] + ["", "", "-"])[:3]
L, A = "it.finta.lettore", "it.finta.altro"
S = "it.ortix.musica/it.ortix.musica.ascolti.OtherApps"
ID = f"{int(time.time()) % 100000}"  # titoli nuovi a ogni giro


def until(ok, seconds=15):
    end = time.time() + seconds
    while not (v := ok()) and time.time() < end:
        time.sleep(0.5)
    return v


def says(app, title=None, state=None, artist="Artista_finto", ms=60000, at=None):
    c = f"am start -W -n {app}/.Lettore"  # -W: un'attività coperta subito da un'altra non viene nemmeno creata
    if title: c += f" --es titolo {title}_{ID} --ei durata {ms}" + (f" --es artista {artist}" if artist else "")
    if state: c += f" --es stato {state}"
    if at is not None: c += f" --ei posizione {at}"
    e.sh(c); time.sleep(0.5)


def of(title): return [x for x in m.plays() if x["track"] == f"{title}_{ID}".replace("_", " ")]
def bound(): return "app=ProcessRecord" in e.sh("dumpsys activity services it.ortix.musica | grep -A12 'ServiceRecord.*ascolti.OtherApps'")
def enabled(): return "it.ortix.musica.ascolti.OtherApps" in e.sh("dumpsys package it.ortix.musica | sed -n '/enabledComponents/,/^$/p'")
def others(): m.history("Altre app"); time.sleep(1)


def diag(why):
    """Quando qualcosa non torna: che cosa vede Android e che cosa ha annotato l'app."""
    print("     DIAG", why)
    print("     sessioni:", e.sh("dumpsys media_session | grep -E '^ +[a-zA-Z.]+ [a-z.]+/[0-9]+|package=|active=|state=PlaybackState' | head -24").strip()[:1500])
    print("     viste:", e.sh("grep -A6 -E 'altre_(viste|scelte|escluse)' /data/data/it.ortix.musica/shared_prefs/ortix_ascolti.xml").strip()[:600])
    print("     servizio:", e.sh("dumpsys activity services it.ortix.musica | grep -E 'ServiceRecord|app=|createTime|restart' | head -12").strip()[:900])
    print("     ascoltatori:", e.sh("dumpsys notification | grep -iE 'OtherApps' | head -6").strip()[:700])
    print("     registro:", e.sh("logcat -d | grep -iE 'AltreApp|NotificationListeners.*ortix|ManagedServices.*ortix|ActivityManager.*(ortix.musica.*(died|restart|Scheduling)|Scheduling restart.*ortix.musica)' | tail -14").strip()[:2500])
def seen(text): return any((x or "").startswith(text) for x in e.texts())


def choose(name):
    m.scroll_to(name); e.tap(name); time.sleep(0.5)


def accendi():
    for a in (F1, F2): m.install(a)
    check("spento: il servizio per Android non esiste", not enabled() and not bound() and "OtherApps" not in e.sh("settings get secure enabled_notification_listeners"))
    says(L, "Prima_di_accendere", "suona"); t = time.time()
    others(); e.shot("d01-spento")
    e.tap("Registra anche*"); e.shot("d02-domanda"); e.tap("Continua"); time.sleep(2.5)
    e.shot("d03-accesso"); print("     ", [x for x in e.texts() if x][:8])
    check("acceso ma senza accesso: non ascolta", enabled() and not bound())
    e.sh(f"cmd notification allow_listener {S}"); others()
    check("dato l'accesso, ascolta", until(lambda: seen("In ascolto"), 20)); e.shot("d04-ascolta")
    m.scroll_to("Lettore finto"); check("il lettore è in elenco, l'altra app non ancora", not seen("Altro finto"))
    time.sleep(max(0, 33 - (time.time() - t)))
    check("nessuna app scelta: nessun ascolto", not of("Prima_di_accendere"))
    says(L, state="pausa"); print("     filtri:", e.sh("dumpsys notification | grep -iA3 'OtherApps' | grep -i types").strip()[:300])


def ascolti():
    others(); choose("Lettore finto")
    says(A, "Non_scelta", "suona"); others()
    v = until(lambda: seen("Altro finto"), 25); check("l'altra app compare quando suona", v); e.shot("d05-elenco")
    if not v: diag("l'altra app non compare")
    says(L, "Uno", "suona", ms=0); says(L, "Uno"); t = time.time()
    time.sleep(25 - (time.time() - t)); check("prima della soglia non conta", not of("Uno"))
    p = until(lambda: of("Uno"), 12); check("contato, con la sua app", len(p) == 1 and p[0].get("app") == L, str(p)[:300])
    says(L, "Uno", "pausa", at=36000); says(L, "Uno", "suona", at=36000); time.sleep(3)
    check("pausa e dati ripetuti non raddoppiano", len(of("Uno")) == 1)
    check("l'app non scelta non lascia niente", not of("Non_scelta"))
    m.history("Recenti"); check("lo storico dice da quale app", any("Lettore finto" in (x or "") for x in e.texts())); e.shot("d06-recenti")


def chiusura():
    says(L, "Due", "suona"); time.sleep(12)
    e.sh("kill -9 $(pidof it.ortix.musica)"); t = time.time(); v = until(bound, 90); check("il servizio riparte da solo", v, f"{time.time() - t:.0f} s")
    if not v: diag("il servizio non riparte"); print("     processo:", e.sh("pidof it.ortix.musica; dumpsys activity services it.ortix.musica | head -30")[:1500])
    says(L, "Due", "suona", at=20000)
    p = until(lambda: of("Due"), 30); time.sleep(8); p = of("Due"); check("chiusi a metà brano: un ascolto", len(p) == 1, str(p)[:300])


def doppioni():
    """Musica suona, e un'altra app ripete il suo brano come fa un ponte Bluetooth; intanto un annuncio senza artista."""
    others(); e.tap("Tutte tranne*"); time.sleep(0.5); e.shot("d07-tutte")
    e.home(); e.tap("Album"); e.tap("Album finto 02-1"); time.sleep(1); n = len(m.plays()); e.tap("Alba 2-1*"); time.sleep(1)
    now = [x.strip() for x in (e.playing() or "").split(",")]; print("     suona:", now)
    e.sh(f"am start -n {L}/.Lettore --es titolo '{now[0].replace(' ', '_')}' --es artista '{now[1].replace(' ', '_')}' --ei durata 62000 --es stato suona")
    says(A, "Annuncio", "suona", artist=None)
    until(lambda: len(m.plays()) > n, 45); time.sleep(5); m.key("pause")
    p = m.plays()[n:]; check("lo stesso brano da due sessioni: un ascolto", len(p) == 1, str([(x["track"], x["app"]) for x in p]))
    check("senza artista non conta", not of("Annuncio"))
    t = time.time(); says(A, "Esclusa", "suona", ms=180000); others(); choose("Altro finto"); print(f"     esclusa dopo {time.time() - t:.0f} s (soglia 90)"); says(L, state="pausa"); time.sleep(max(0, 100 - (time.time() - t)))
    v = not of("Esclusa"); check("esclusa a metà: niente", v, str(of("Esclusa"))[:300])
    if not v: diag("l'app esclusa ha contato")


def scrobbler():
    dev, base = "bbbbbbbbbb", 1_790_000_000_000
    def line(i):
        ts = base + i * 600_000; t = f"Dallo Scrobbler {i} {ID}"
        return json.dumps({"v": 1, "id": hashlib.sha256(f"scrobble|{dev}|{ts}|Artista finto|{t}".encode()).hexdigest()[:24], "op": "scrobble", "dev": dev, "hlc": ts,
                           "ts": ts, "artist": "Artista finto", "track": t, "durationMs": 200000, "app": "it.finta"}, ensure_ascii=False) + "\n"
    f = "ortix-bbbbbbbbbb-2026-09.jsonl"
    e.sh("rm -rf /sdcard/Ortix/Scrobbler"); m.push(f, "".join(map(line, range(4))), "/sdcard/Ortix/Scrobbler")
    n = len(m.plays()); m.history("Importa"); e.shot("d10-passaggio"); e.tap("Scegli la cartella"); time.sleep(2.5); e.shot("d11-scelta")
    if "Usa questa cartella" in e.texts() and any("Scrobbler" in (x or "") for x in e.texts()): e.tap("Usa questa cartella"); time.sleep(1); e.tap("Consenti"); time.sleep(2)
    else: m.tree("Ortix/Scrobbler")
    e.wait("Anteprima dell’importazione", 8); e.shot("d12-anteprima"); e.tap("Importa", len([x for x in e.texts() if x == "Importa"]) - 1); time.sleep(2)
    check("importati quattro ascolti", len(m.plays()) == n + 4, str(len(m.plays()) - n))
    m.history("Importa"); e.tap("Importa di nuovo"); e.wait("Anteprima dell’importazione", 8)
    check("ripetuta: niente di nuovo", seen("Niente di nuovo")); e.tap("Annulla")
    m.push(f, "".join(map(line, range(5))), "/sdcard/Ortix/Scrobbler"); sha = e.sh(f"sha256sum /sdcard/Ortix/Scrobbler/{f}")
    e.tap("Importa di nuovo"); e.wait("Anteprima dell’importazione", 8); e.tap("Importa", len([x for x in e.texts() if x == "Importa"]) - 1); time.sleep(2)
    check("più tardi: solo quello che manca", len(m.plays()) == n + 5, str(len(m.plays()) - n))
    check("il file dello Scrobbler è intatto", sha == e.sh(f"sha256sum /sdcard/Ortix/Scrobbler/{f}"))


def avviso():
    if SCR == "-": return print("     Scrobbler non dato: avviso non provato")
    print(m.install(SCR)); n = "dev.ortix.scrobbler/com.arn.scrobble.media.NLService"
    m.history("Recenti"); check("Scrobbler installato ma spento: nessun avviso", not seen("Ortix Scrobbler è ancora acceso"))
    e.sh(f"cmd notification allow_listener {n}"); m.history("Recenti"); check("Scrobbler acceso: avviso", seen("Ortix Scrobbler è ancora acceso")); e.shot("d13-avviso")
    e.tap("Togli l’accesso*"); time.sleep(2); e.shot("d14-android"); print("     ", [x for x in e.texts() if x][:8])
    e.sh(f"cmd notification disallow_listener {n}"); m.history("Recenti"); check("tolto l'accesso: l'avviso sparisce", not seen("Ortix Scrobbler è ancora acceso"))
    e.adb("uninstall", "dev.ortix.scrobbler")


def spegni():
    others(); says(L, "Dopo_spento", "suona"); others(); e.tap("Registra anche*"); time.sleep(2)
    check("spento: il servizio sparisce", not enabled() and until(lambda: not bound(), 10)); time.sleep(31); check("e non conta più", not of("Dopo_spento"))
    says(L, state="chiudi"); says(A, state="chiudi")


if __name__ == "__main__":
    names = sys.argv[4:] or ["accendi", "ascolti", "chiusura", "doppioni", "scrobbler", "avviso", "spegni"]
    m.run([globals()[x] for x in names])
