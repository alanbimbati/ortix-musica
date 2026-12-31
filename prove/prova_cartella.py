#!/usr/bin/env python3
"""La cartella predefinita in Ortix (0.7.0), con Ortix vero e solo dati inventati, nell'emulatore che traduce arm64.
Uso: ORTIX_AVD=ortix_musica_ga ORTIX_SERIALE=emulator-5590 prova_cartella.py 0.6.0-arm64.apk 0.7.0-arm64.apk ORTIX.apk [fasi]"""
import hashlib
import json
import sys
import time

import emulatore as e
import prova_101 as m
import prova_podcast as p
from prova_101 import check, D

ORTIX = sys.argv[3]
CARD, FOUND = "Tieni i dati di Musica in Ortix", "Ci sono i dati di un altro dispositivo"
SHARED, OTHER = "/sdcard/Ortix/Musica", "/sdcard/Ortix/Musica di Telefono finto"
shown = lambda: [x for x in e.texts() if x]
ids = lambda where=None: sorted(x["id"] for x in (m.events(where) if where else m.events()))
front = lambda: e.sh("dumpsys activity activities | grep -m1 topResumedActivity")


def fresh(apk, ortix=True, files=True):
    e.mine()
    for x in ("it.ortix.musica", "it.ortix.file"):
        e.adb("uninstall", x)
    if files:
        e.sh("rm -rf /sdcard/Ortix")
    print("    ", m.install(apk), m.version())
    for x in ("READ_MEDIA_AUDIO", "POST_NOTIFICATIONS"):
        e.sh(f"pm grant it.ortix.musica android.permission.{x}")
    if ortix:
        get_ortix()
    e.start(); time.sleep(10); m.welcome(); time.sleep(1)


def get_ortix():
    print("    ", m.install(ORTIX), e.sh("dumpsys package it.ortix.file | grep versionName").strip())
    e.sh("appops set it.ortix.file MANAGE_EXTERNAL_STORAGE allow")


def plant(count):
    """Ascolti inventati nella memoria privata, come li avrebbe scritti l'app."""
    e.stop()
    dev = e.sh(f"cat {D}/no_backup/ascolti/dispositivo").strip()
    lines = []
    for i in range(count):
        ts = 1790000000000 + i * 600000
        artist, track = f"Artista piantato {i % 7}", f"Brano piantato {i}"
        lines.append(json.dumps({"v": 1, "id": hashlib.sha256(f"scrobble|{dev}|{ts}|{artist}|{track}".encode()).hexdigest()[:24], "op": "scrobble", "dev": dev,
                                 "hlc": ts, "ts": ts, "artist": artist, "track": track, "album": "Disco piantato", "durationMs": 200000}))
    name = f"ortix-{dev}-2026-09.jsonl"
    m.push(name, "\n".join(lines) + "\n")
    owner = e.sh(f"stat -c %u:%g {D}/no_backup/ascolti/dispositivo").strip()
    e.sh(f"cp /sdcard/Download/{name} {D}/no_backup/ascolti/miei/ && chown {owner} {D}/no_backup/ascolti/miei/{name} && restorecon -R {D}/no_backup; rm /sdcard/Download/{name}")


def accept(button="Usa questa cartella"):
    e.tap(button); time.sleep(1); e.shot("d02-che-cosa"); t = shown()
    check("prima di aprire Ortix si dice che cosa ci va", any("indirizzi dei feed" in x for x in t), str(t)[-300:])
    e.tap("Continua in Ortix"); time.sleep(5)


def done():
    return p.until(lambda: any(x.startswith("I dati di Musica sono in") for x in shown()), 40)


def aggiorna():
    fresh(m.OLD, ortix=False)
    check("si parte dalla 0.6.0", "0.6.0" in m.version())
    p.song("Album finto 01-1", "Alba 1-1*"); time.sleep(32); m.key("pause"); time.sleep(1)
    plant(400); p.iscrizione(); e.stop()
    before, feeds = ids(), p.db("select count(*) from Feeds")
    check("ci sono dati in memoria privata", len(m.plays()) >= 401 and feeds == "1", f"{len(m.plays())} ascolti, {feeds} podcast")
    print("    ", m.install(m.NEW), m.version()); check("aggiornata", "0.7.0" in m.version()); e.home()
    check("senza Ortix niente proposta della cartella", CARD not in shown() and "Installa Ortix, l’app di base" in shown())
    get_ortix(); e.stop(); e.home(); time.sleep(2); e.shot("d01-proposta")
    check("con Ortix si propone Ortix/Musica", CARD in shown() and any("Ortix/Musica" in x for x in shown()), str(shown())[:300])
    check("prima della conferma non cambia niente", ids() == before and "Musica" not in e.sh("ls /sdcard/Ortix 2>/dev/null"))
    accept(); e.shot("d03-ortix"); t = shown()
    check("Ortix mostra la cartella giusta", any(x.startswith("Una cartella per") for x in t) and any("Ortix/Musica" in x for x in t), str(t)[:300])
    e.back(); time.sleep(3)
    check("tornare senza confermare non cambia niente", CARD in shown() and ids() == before and not m.events(SHARED + "/Ascolti"), str(shown())[:200])
    accept(); e.sh("kill -9 $(pidof it.ortix.musica)"); time.sleep(1); print("     Musica chiusa mentre si è in Ortix:", repr(e.sh("pidof it.ortix.musica").strip()))
    e.tap("Conferma"); time.sleep(3)
    if e.PKG not in front(): e.start()
    e.home(); ok = done(); e.shot("d04-fatto"); t = shown()
    check("dopo la conferma si usa senza altri tocchi", ok, str(t)[:300])
    check("copiati e riletti", any("copiati e riletti" in x for x in t), str([x for x in t if "ascolt" in x]))
    check("nella cartella c'è tutto lo storico, una volta", ids(SHARED + "/Ascolti") == before, f"{len(ids(SHARED + '/Ascolti'))} di {len(before)}")
    check("la memoria privata è intatta", ids() == before and p.db("select count(*) from Feeds") == "1")
    f = e.sh(f"find {SHARED}/Podcast -type f"); check("stato e backup dei podcast", "stato-" in f and "backup/" in f, f)
    check("nello stato ci sono podcast ed episodi", "uno.xml" in e.sh(f"cat {SHARED}/Podcast/stato-*.json"))
    e.tap("Condividi con Ortix"); time.sleep(4); e.shot("d05-condividi"); t = shown()
    check("«Condividi» apre la scelta dei dispositivi in Ortix", any("chiede di condividere la sua cartella" in x for x in t), str(t)[:300])
    e.back(); time.sleep(1); e.stop()
    p.song("Album finto 02-1", "Alba 2-1*"); time.sleep(32); m.key("pause"); time.sleep(2)
    check("un ascolto nuovo arriva anche lì, senza doppioni", len(ids()) == len(before) + 1 and ids(SHARED + "/Ascolti") == ids(), f"{len(ids())}")
    m.history("Cartella"); time.sleep(3); e.shot("d06-storico"); check("lo storico dice la cartella", any("Ortix/Musica/Ascolti" in x for x in shown()), str(shown())[:400])
    e.home(); check("la proposta non torna", CARD not in shown())


def secondo():
    """Un altro telefono, che ha accettato la cartella del primo: Ortix la mette in «Ortix/Musica di …» e non la assegna."""
    e.sh(f"mv {SHARED} '{OTHER}'"); far = ids(OTHER.replace(" ", "\\ ") + "/Ascolti")
    check("la cartella arrivata ha gli ascolti dell'altro", len(far) > 400, str(len(far)))
    fresh(m.NEW, files=False); e.home(); time.sleep(3); e.shot("d10-trovata"); t = shown()
    check("Musica trova la cartella da sola", FOUND in t and any("Musica di Telefono finto" in x for x in t), str(t)[:300])
    accept(); check("Ortix propone quella", any("Musica di Telefono finto" in x for x in shown()), str(shown())[:300])
    e.tap("Conferma"); time.sleep(3); e.home(); done(); e.shot("d11-unita"); t = shown()
    check("copiati e riletti anche lì", any("copiati e riletti" in x for x in t), str(t)[:300])
    got = {x["id"] for x in m.events(D + "/no_backup/ascolti/miei")} | {json.loads(x)["id"] for x in e.sh(f"cat {D}/no_backup/ascolti/altri.jsonl").splitlines() if x.startswith("{")}
    check("ci sono gli ascolti dell'altro telefono", set(far) <= got, f"{len(set(far) & got)} di {len(far)}")
    check("e i suoi podcast", p.until(lambda: p.db("select count(*) from Feeds") == "1", 20), p.db("select count(*) from Feeds"))
    check("i file dell'altro telefono non cambiano", set(far) <= set(ids(OTHER.replace(" ", "\\ ") + "/Ascolti")))
    m.history("Recenti"); time.sleep(2); e.shot("d12-ascolti"); check("lo storico li mostra", any("piantato" in x or "Alba" in x for x in shown()), str(shown())[:300])


def rifiuta():
    fresh(m.NEW); e.home(); time.sleep(3)
    check("prima apertura: si propone", CARD in shown(), str(shown())[:300])
    e.tap("Non ora"); time.sleep(1); check("«Non ora» la toglie", CARD not in shown())
    e.stop(); e.home(); time.sleep(3); check("e non torna", CARD not in shown())
    check("nessuna cartella creata", "Musica" not in e.sh("ls /sdcard/Ortix 2>/dev/null"))
    m.history("Cartella"); time.sleep(2); m.scroll_to("Chiedi la cartella a Ortix"); accept("Chiedi la cartella a Ortix")
    e.tap("Conferma"); time.sleep(6); check("dallo storico si può ancora", done() and len(ids(SHARED + "/Ascolti")) > 0, str(shown())[:300])


def scelta():
    """Chi con la 0.6.0 ha già Music da Ortix resta com'è."""
    fresh(m.OLD); p.podcast(); e.tap("Impostazioni dei podcast"); time.sleep(1); p.scroll("Usa la cartella Ortix"); e.tap("Usa la cartella Ortix"); time.sleep(5)
    e.tap("Conferma"); time.sleep(4); saved = lambda: e.sh(f"grep -o 'ortix_podcast_[a-z]*\"[^/]*' {p.PREFS} | sort; grep cartella {D}/shared_prefs/ortix_ascolti.xml")
    e.stop(); before = saved(); print("    ", before.split("\n"))
    print("    ", m.install(m.NEW), m.version()); e.home(); time.sleep(4); e.shot("d20-gia-scelta")
    check("nessuna proposta a chi ha già scelto", CARD not in shown() and FOUND not in shown(), str(shown())[:300])
    e.stop(); check("le sue scelte restano", saved() == before, saved()); check("niente in Ortix/Musica", "Musica" not in e.sh("ls /sdcard/Ortix 2>/dev/null"))


def condividi():
    """Una cartella di musica e un album: Ortix deve mostrare proprio quella."""
    ask = lambda name: any("chiede di condividere" in x and name in x for x in shown())
    e.home(); e.tap("Album"); e.tap("Album finto 01-1"); time.sleep(1); e.tap("Altre opzioni"); time.sleep(1); e.shot("d30-menu"); print("    ", shown()[-10:])
    e.tap("Condividi la cartella con Ortix"); time.sleep(5); e.shot("d31-album"); print("    ", shown()[:12]); check("album: si apre Ortix sulla sua cartella", "it.ortix.file" in front() and any("chiede di condividere «" in x for x in shown()), str(shown())[:300])
    e.back(); time.sleep(1); e.home()
    e.tap("Sincronizzazione*" if any(x.startswith("Sincronizzazione") for x in shown()) else "Syncthing*"); time.sleep(3)
    m.scroll_to("Copia percorso"); e.sh("input swipe 500 1500 500 1100 250"); time.sleep(1); e.shot("d32-cartelle"); print("    ", shown())
    n = [x for x in e.nodes() if x[0] == "Condividi con Ortix"][-1][2]; e.sh(f"input tap {(n[0] + n[2]) // 2} {(n[1] + n[3]) // 2}"); time.sleep(5)
    e.shot("d33-cartella"); check("cartella di musica: si apre Ortix su quella", "it.ortix.file" in front() and ask("Music"), str(shown())[:300]); e.back()


if __name__ == "__main__":
    import shutil
    shutil.rmtree(p.FEED, ignore_errors=True)
    feed = p.server()
    try:
        m.run(sys.argv[4:] and [globals()[x] for x in sys.argv[4:]] or [aggiorna, secondo, scelta, rifiuta, condividi])
    finally:
        feed and feed.terminate()
        shutil.rmtree(p.FEED, ignore_errors=True)
