#!/usr/bin/env python3
"""Prova i podcast e le impostazioni della 0.6.0 nell'emulatore, con feed inventati e due Syncthing veri ma temporanei.
Serve l'app già installata e avviata una volta (prova_101.py) e adb root. Uso: prova_podcast.py VECCHIO.apk NUOVO.apk [fase...]
Fasi: pulita impostazioni iscrizione rete pausa notifica timer salti fondo syncthing storico"""
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import time

import emulatore as e
import prova_101 as m
import syncthing_vero as st
from prova_101 import check, D

FEED = os.path.expanduser("~/.cache/ortix-musica-101/feed")
URL = "http://10.0.2.2:8737"
PREFS = f"{D}/shared_prefs/it.ortix.musica_preferences.xml"


def db(q):
    return e.sh(f"sqlite3 -cmd '.timeout 3000' {D}/databases/Antennapod.db \"{q}\"").strip()


def until(ok, seconds=20):
    end = time.time() + seconds
    while time.time() < end:
        v = ok()
        if v:
            return v
        time.sleep(0.5)
    return ok()


def server():
    if not os.path.isdir(FEED):
        p = subprocess.Popen([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "feed_finto.py"), FEED], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
        until(lambda: subprocess.run(["curl", "-sfo", "/dev/null", "http://127.0.0.1:8737/uno.xml"]).returncode == 0, 60)
        return p


def flag(name, on):
    p = f"{FEED}/{name}"
    open(p, "w").close() if on else os.path.exists(p) and os.remove(p)


def podcast(tab=None):
    """La scheda Podcast. Si parte dalla pagina iniziale: le altre schermate si chiudono."""
    e.home(); e.tap("Podcast"); time.sleep(1)
    for _ in range(3):  # la scheda ricorda le impostazioni o la pagina di un podcast rimaste aperte
        t = e.texts()
        if {"Coda", "Iscrizioni", "Preferiti"} & set(t) and "Preferenze del podcast" not in t:
            break
        e.back(); time.sleep(0.8)
    if tab:
        right = tab in ("Iscrizioni", "Scaricati", "Preferiti")
        for _ in range(4):
            if tab in e.texts():
                break
            e.sh(f"input swipe {900 if right else 200} 440 {200 if right else 900} 440 200"); time.sleep(0.6)
        e.tap(tab); time.sleep(0.8)


def row(title):
    """I dettagli scritti sotto un episodio."""
    t = e.texts(); i = t.index(title)
    return " ".join(x for x in t[i:i + 3] if x)


def episode(title, action, tab="Episodi"):
    podcast(tab); e.tap(title); time.sleep(1); e.tap(action); time.sleep(1)


def opened():
    """Apre il foglio del lettore dalla barra: si tocca il titolo più in basso."""
    if "Timer di spegnimento" in "".join(x or "" for x in e.texts()):
        return
    n = [x for x in e.nodes() if re.fullmatch(r"\d+:\d\d(:\d\d)? / \d+:\d\d(:\d\d)?", x[0] or "")][-1][2]
    e.sh(f"input tap {(n[0] + n[2]) // 2} {n[1] - 15}"); time.sleep(1.2)


def scroll(what):
    return m.scroll_to(what)


def toggle(label):
    scroll(label); b = e.find(label)[2]
    e.sh(f"input tap 960 {(b[1] + b[3]) // 2}"); time.sleep(1)


def sessions(raw=False):
    """Stato (e posizione in secondi) delle due sessioni: musica e podcast."""
    out, name = {}, None
    for line in e.sh("dumpsys media_session").splitlines():
        # Solo le righe di intestazione dicono di chi è la sessione: le altre nominano il pacchetto ovunque.
        if re.match(r"\s+\S+ \S+ \(userId=\d+\)\s*$", line):
            name = None
            if "it.ortix.musica/" in line:
                name = "podcast" if "ortix-podcast" in line else "musica"
        s = re.search(r"state=PlaybackState \{state=(\w+)\(?\d*\)?, position=(-?\d+)", line)
        if s and name and name not in out:
            out[name] = (s[1], int(s[2]) / 1000)
    return out if raw else {k: v[0] for k, v in out.items()}


def is_playing(who):
    return "PLAYING" in sessions().get(who, "")


def pos():
    return sessions(True).get("podcast", ("", -1))[1]


def center(what, index=0):
    b = e.find(what, index)[2]
    return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2


def touch(xy):
    """Tocco senza leggere lo schermo: mentre qualcosa suona l'interfaccia non si lascia leggere."""
    e.sh(f"input tap {xy[0]} {xy[1]}"); time.sleep(0.5)


def quiet():
    m.key("pause"); time.sleep(1.5)


def song(album, title):
    e.home(); e.tap("Album"); m.scroll_to(album); e.tap(album); time.sleep(1); e.tap(title); time.sleep(3)


def position(title):
    return int(db(f"select m.position from FeedMedia m join FeedItems i on i.id=m.feeditem where i.title='{title}'") or 0) / 1000


# --- fasi


def pulita():
    """Installazione da zero: gli stessi valori di partenza della 0.3.1, anche per le voci spostate."""
    seen = []
    for apk in (m.OLD, m.NEW):
        e.adb("uninstall", "it.ortix.musica"); print(m.install(apk), m.version())
        for p in ("READ_MEDIA_AUDIO", "POST_NOTIFICATIONS"):
            e.sh(f"pm grant it.ortix.musica android.permission.{p}")
        e.start(); time.sleep(6); m.welcome(); time.sleep(1); e.stop()
        seen.append(dict((k, v or t) for k, v, t in re.findall(r'name="([^"]+)"(?: value="([^"]*)"|>([^<]*)<)?', e.sh(f"cat {PREFS}"))))
    changed = {k: (v, seen[1].get(k)) for k, v in seen[0].items() if v != seen[1].get(k)}
    print("     diverse:", changed); print("     nuove:", {k: v for k, v in seen[1].items() if k not in seen[0]})
    ignore = {"last_changelog_version", "last_page", "last_update_search"}
    check("installazione pulita: stessi valori di partenza della 0.3.1", not set(changed) - ignore, str(changed)[:400])
    e.home(); check("installazione pulita: si apre", "Tracce Principali" in e.texts()); e.shot("b00-pulita")


def settings():
    e.home()
    if "Impostazioni" not in e.texts():
        for b in ("Altre opzioni", "Altro"):
            if b in e.texts():
                e.tap(b); break
    e.tap("Impostazioni"); time.sleep(1.2)


def impostazioni():
    settings(); e.shot("b10-principale"); top = e.texts()
    for v in ("Whitelist", "Blacklist", "Cartelle di musica"):
        check(f"principale: {v}", v in top)
    seen = set(top)
    for _ in range(6):
        e.sh("input swipe 500 1700 500 800 250"); time.sleep(0.6); seen |= set(e.texts())
    e.shot("b11-principale-fondo")
    want = ("Syncthing", "Cuffie", "Bluetooth", "Podcast", "Storico degli ascolti", "Avanzate")
    up = {(x or "").upper() for x in seen}
    check("principale: le voci frequenti", all(w.upper() in up for w in want), str([w for w in want if w.upper() not in up]))
    check("principale: le voci rare non ci sono", "Rete" not in seen and "Libreria" not in seen)
    e.tap("Avanzate"); time.sleep(1); e.shot("b12-avanzate")
    pages = ("In riproduzione", "Riproduzione", "Libreria", "Altro aspetto", "Rete")
    for p in pages:
        scroll(p); e.tap(p); time.sleep(1); t = e.texts(); e.shot("b13-" + p.lower().replace(" ", "-"))
        check(f"avanzate: «{p}» si apre", len(t) > 4 and "Altro aspetto" not in t, str(t[:6]))
        e.back(); time.sleep(0.6)
        check(f"e da «{p}» si torna ad Avanzate", "Altro aspetto" in e.texts())
    e.back(); time.sleep(0.8); scroll("Podcast"); e.tap("Podcast"); time.sleep(1.2); e.shot("b14-podcast")
    check("impostazioni dei podcast dalle Impostazioni", "Usa la rete per i podcast" in e.texts(), str(e.texts()[:6]))
    e.back(); time.sleep(0.8); check("e si torna alle Impostazioni", "Avanzate" in e.texts() or "Storico degli ascolti" in e.texts())


def iscrizione():
    podcast(); e.tap("Aggiungi podcast"); time.sleep(1)
    box = [x for x in e.nodes() if x[0] in ("Indirizzo del feed",)][0][2]
    e.sh(f"input tap {(box[0] + box[2]) // 2} {(box[1] + box[3]) // 2}"); time.sleep(0.8)
    e.write(URL + "/uno.xml"); e.tap("Iscriviti"); time.sleep(1.5)
    check("prima di usare la rete si chiede", "Usare la rete per i podcast?" in e.texts()); e.shot("b20-consenso")
    e.tap("Consenti")
    check("tre episodi", until(lambda: db("select count(*) from FeedItems") == "3", 25), db("select count(*) from FeedItems"))
    podcast("Episodi"); e.shot("b21-episodi")


def wifi():
    """Dopo un avvio da zero l'emulatore può restare sulla sola rete mobile, che è sempre a consumo."""
    if "AndroidWifi" in e.sh("cmd netpolicy list wifi-networks"): return
    e.sh("svc wifi enable; cmd wifi connect-network AndroidWifi open")
    ok = until(lambda: "AndroidWifi" in e.sh("cmd netpolicy list wifi-networks") and "WIFI" in e.sh("dumpsys connectivity | grep -E 'NetworkAgentInfo.*WIFI.*CONNECTED'"), 40)
    print("     Wi-Fi dell'emulatore:", "collegato" if ok else "NON collegato")


def metered(on):
    wifi()
    ssid = re.search(r"^(\S+);", e.sh("cmd netpolicy list wifi-networks") + "\nAndroidWifi;", re.M)[1]
    e.sh(f"cmd netpolicy set metered-network {ssid} {'true' if on else 'false'}"); time.sleep(3)


def parts():
    return e.sh("ls -l /sdcard/Android/data/it.ortix.musica/files/podcast/*/ 2>/dev/null")


def downloaded(i):
    return db(f"select m.downloaded from FeedMedia m join FeedItems i on i.id=m.feeditem where i.title='Episodio {i} di prova'") not in ("0", "")


def same(i):
    """Il file scaricato è identico a quello del server."""
    p = db(f"select m.file_url from FeedMedia m join FeedItems i on i.id=m.feeditem where i.title='Episodio {i} di prova'")
    return e.sh(f"sha256sum '{p}'")[:64] == hashlib.sha256(open(f"{FEED}/ep{i}.mp3", "rb").read()).hexdigest()


def rete():
    metered(True)
    episode("Episodio 1 di prova", "Scarica"); time.sleep(3)
    podcast("Episodi"); r = row("Episodio 1 di prova"); e.shot("b30-attesa")
    check("rete a consumo: l'episodio aspetta il Wi-Fi", "in attesa del Wi-Fi" in r and not downloaded(1), r)
    e.stop(); podcast("Episodi"); time.sleep(1)
    check("e lo dice anche dopo aver riaperto l'app", "in attesa del Wi-Fi" in row("Episodio 1 di prova"), row("Episodio 1 di prova"))
    e.tap("Impostazioni dei podcast"); time.sleep(1); e.shot("b31-rete"); toggle("Scarica gli episodi anche con i dati mobili")
    check("scelti i dati mobili, parte da solo", until(lambda: downloaded(1), 25) and same(1)); e.shot("b32-scelta")
    toggle("Scarica gli episodi anche con i dati mobili")
    flag("lento", True); metered(False)
    episode("Episodio 2 di prova", "Scarica"); time.sleep(4); metered(True); time.sleep(3)
    a = parts(); time.sleep(4); b = parts()
    check("tolto il Wi-Fi a metà, si ferma e tiene il pezzo", ".part" in a and a == b and not downloaded(2), b[-200:])
    if ".part" not in a:
        print("     DIAG reti:", e.sh("cmd netpolicy list wifi-networks; dumpsys connectivity | grep -E 'NetworkAgentInfo.*(WIFI|CELLULAR)' | cut -c1-400 | head -4").strip()[:1500])
        print("     DIAG lavori:", e.sh("dumpsys jobscheduler | grep -E 'JOB #.*it.ortix.musica' -A12 | grep -iE 'JOB #|Required constraints|Satisfied constraints|Unsatisfied|Network type|ready=' | head -24").strip()[:2000])
    podcast("Episodi"); check("e torna in attesa", "in attesa del Wi-Fi" in row("Episodio 2 di prova"), row("Episodio 2 di prova"))
    metered(False); flag("lento", False)
    check("tornato il Wi-Fi, riprende e il file è identico", until(lambda: downloaded(2), 60) and same(2), parts()[-200:])


def pausa():
    song("Album finto 04-1", "Alba 4-1*"); check("musica in riproduzione", is_playing("musica"), str(sessions())); quiet()
    podcast("Episodi"); play = center("Riproduci", 0)
    m.key("play"); time.sleep(2); check("la musica riprende", is_playing("musica"), str(sessions()))
    touch(play); time.sleep(4); s = sessions()
    check("parte il podcast, la musica si ferma", "PLAYING" in s.get("podcast", "") and "PLAYING" not in s.get("musica", ""), str(s))
    quiet(); print("     dopo pausa:", sessions())
    e.home(); e.tap("Album"); m.scroll_to("Album finto 05-1"); e.tap("Album finto 05-1"); time.sleep(1); track = center("Alba 5-1*")
    m.key("play"); time.sleep(2); print("     dopo play:", sessions())
    if not is_playing("podcast"):  # il tasto è andato alla musica: si ferma e si riparte dal podcast
        quiet(); podcast("Episodi"); play = center("Riproduci", 0); e.home(); e.tap("Album"); m.scroll_to("Album finto 05-1"); e.tap("Album finto 05-1"); time.sleep(1)
        track = center("Alba 5-1*"); e.sh("am start -n it.ortix.musica/com.mardous.booming.MainActivity >/dev/null")
    check("podcast di nuovo in riproduzione", is_playing("podcast"), str(sessions()))
    touch(track); time.sleep(4); s = sessions()
    check("parte la musica, il podcast si ferma", "PLAYING" in s.get("musica", "") and "PLAYING" not in s.get("podcast", ""), str(s))
    quiet()


def shade():
    e.sh("cmd statusbar expand-notifications"); time.sleep(1.5)


def started(index=1):
    """Un episodio avviato e messo in pausa: la barra del lettore c'è e lo schermo si legge."""
    podcast("Episodi"); touch(center("Riproduci", index)); time.sleep(6); quiet()


def notifica():
    started(); check("in pausa con il tasto delle cuffie", not is_playing("podcast"), str(sessions()))
    shade(); e.shot("b50-notifica"); t = e.texts(); print("     ", [x for x in t if x][:30])
    check("la notifica mostra l'episodio", any((x or "").startswith("Episodio") for x in t))
    play, forward, rewind = center("Riproduci"), center("Avanti"), center("Indietro")
    a = pos(); touch(forward); time.sleep(1.5); b = pos(); check("avanti dalla notifica", 25 <= b - a <= 35, f"{a} → {b}")
    touch(rewind); time.sleep(1.5); c = pos(); check("indietro dalla notifica", 5 <= b - c <= 30, f"{b} → {c}")
    touch(play); time.sleep(2.5); check("riproduci dalla notifica", is_playing("podcast"), str(sessions()))
    touch(play); time.sleep(2); check("pausa dalla notifica", not is_playing("podcast"), str(sessions()))
    e.sh("cmd statusbar collapse")


def clock(seconds):
    e.sh(f"date @$(( $(date +%s) + {seconds} )) >/dev/null; am broadcast -a android.intent.action.TIME_SET >/dev/null"); time.sleep(1)


def reset_clock():
    e.sh(f"date @{int(time.time())} >/dev/null; am broadcast -a android.intent.action.TIME_SET >/dev/null")


def timer():
    e.sh("settings put global auto_time 0")
    started(); podcast("Episodi"); opened(); e.shot("b60-lettore")
    scroll("5 min"); e.tap("5 min"); time.sleep(1.5); t = " ".join(x or "" for x in e.texts()); e.shot("b61-timer")
    check("il timer si vede", re.search(r"Timer di spegnimento: 0?4:\d\d", t), str(re.findall(r"Timer[^A-Z]*", t)[:1]))
    m.key("play"); time.sleep(3); check("prima dell'ora continua", is_playing("podcast"), str(sessions())); clock(300); time.sleep(4)
    check("allo scadere si ferma", not is_playing("podcast"), str(sessions())); reset_clock()


def feed_settings(intro, ending):
    podcast("Iscrizioni"); e.tap("Podcast finto uno"); time.sleep(1); e.tap("Preferenze del podcast"); time.sleep(1)
    for label, value in (("Salta l'inizio (secondi)", intro), ("Salta la fine (secondi)", ending)):
        for _ in range(4):
            if label in e.texts():
                break
            e.sh("input swipe 540 1400 540 1000 250"); time.sleep(0.6)
        b = e.find(label)[2]; e.sh(f"input tap {b[2] - 20} {(b[1] + b[3]) // 2 + 20}"); time.sleep(0.6)
        e.sh("input keyevent 123 67 67 67 67"); e.write(str(value))
    e.shot(f"b70-salti-{intro}")
    check("«Ok» raggiungibile con la tastiera aperta", "Ok" in e.texts(), "")
    if "Ok" not in e.texts():
        e.back()
    e.tap("OK"); time.sleep(1.5)


def salti():
    quiet(); feed_settings(20, 145)
    print("     salti:", db("select feed_skip_intro,feed_skip_ending from Feeds"))
    e.stop(); db("update FeedMedia set position=0"); db("update FeedItems set read=0"); db("delete from Queue")
    episode("Episodio 3 di prova", "Aggiungi alla coda"); episode("Episodio 2 di prova", "Aggiungi alla coda")
    e.stop(); podcast("Episodi"); e.tap("Episodio 3 di prova"); time.sleep(1); touch(center("Riproduci", 0)); time.sleep(4); p = pos()
    check("salta l'inizio", 20 <= p < 34, str(sessions(True)))
    ok = until(lambda: db("select i.title from Queue q join FeedItems i on i.id=q.feeditem") == "Episodio 2 di prova", 25)
    check("salta la fine: episodio ascoltato e tolto dalla coda", ok and db("select read from FeedItems where title='Episodio 3 di prova'") == "1", db("select title,read from FeedItems"))
    time.sleep(4); check("e parte il successivo", is_playing("podcast"), str(sessions())); quiet()
    podcast("Coda"); e.shot("b71-successivo"); opened(); scroll("Fine episodio"); e.tap("Fine episodio"); time.sleep(1); e.back()
    m.key("play"); time.sleep(2); check("riparte", is_playing("podcast"), str(sessions()))
    check("con «Fine episodio» si ferma lì", until(lambda: db("select count(*) from Queue") == "0", 40) and not until(lambda: is_playing("podcast"), 4), str(sessions()))
    feed_settings(0, 0)


def jobs():
    """I lavori di WorkManager: (spazio dei nomi, numero)."""
    return re.findall(r"JOB (?:(\S+):|#)u0a\d+/(\d+):.*it\.ortix\.musica", e.sh("dumpsys jobscheduler it.ortix.musica"))


def fondo():
    e.sh("settings put global auto_time 0; mkdir -p /sdcard/PodcastFinto")
    podcast(); e.tap("Impostazioni dei podcast"); time.sleep(1); toggle("Aggiorna da solo due volte al giorno")
    scroll("Scegli una cartella"); e.tap("Scegli una cartella"); m.tree("PodcastFinto"); time.sleep(1); e.shot("b80-cartella")
    time.sleep(8)  # il primo giro parte subito
    flag("quarto", True); e.sh("input keyevent 3"); time.sleep(1); e.sh("am kill it.ortix.musica; rm -rf /sdcard/PodcastFinto/Podcast"); time.sleep(1)
    print("     processo:", e.sh("pidof it.ortix.musica").strip() or "chiuso", "lavori:", jobs())
    if not jobs():
        print(e.sh("dumpsys jobscheduler it.ortix.musica | grep -m8 -i 'JOB \\|ortix'"))
    clock(26 * 3600)
    def forced():
        for ns, j in jobs():
            e.sh(f"cmd jobscheduler run -f {'-n ' + ns if ns else ''} it.ortix.musica {j}")
        time.sleep(3)
        return db("select count(*) from FeedItems") == "4" and ".json" in e.sh("ls /sdcard/PodcastFinto/Podcast/backup 2>/dev/null")
    until(forced, 60)
    check("ad app chiusa arriva l'episodio nuovo", db("select count(*) from FeedItems") == "4", db("select count(*) from FeedItems"))
    b = e.sh("ls /sdcard/PodcastFinto/Podcast/backup 2>/dev/null").split()
    check("e il backup del giorno si fa da solo", len(b) == 1 and b[0].endswith(".json"), str(b))
    check("l'app non si è aperta", "it.ortix.musica" not in e.sh("dumpsys activity activities | grep -m1 topResumedActivity"))
    reset_clock(); flag("quarto", False)


def syncthing():
    try:
        st.start()
        e.sh("rm -rf /sdcard/Music/Sincronizzata/Podcast")  # niente stato di un giro precedente
        tracks = e.sh("content query --uri content://media/external/audio/media --projection _id | grep -c Row").strip()
        episode("Episodio 1 di prova", "Aggiungi ai preferiti")
        if not downloaded(1):
            episode("Episodio 1 di prova", "Scarica"); until(lambda: downloaded(1), 30)
        db("update FeedItems set read=0 where title='Episodio 1 di prova'")
        podcast(); e.tap("Impostazioni dei podcast"); time.sleep(1); scroll("Scegli una cartella"); e.tap("Scegli una cartella"); m.tree("Music/Sincronizzata")
        toggle("Sincronizza i podcast"); e.shot("b90-avviso"); e.tap("OK"); time.sleep(4)
        scroll("Avanzate"); e.tap("Avanzate"); time.sleep(0.8); toggle("Sincronizza anche l'audio scaricato"); e.shot("b91-avanzate")
        for _ in range(3): e.sh("input swipe 500 900 500 1700 250")
        scroll("Sincronizza ora"); e.tap("Sincronizza ora"); time.sleep(4)
        st.scan()
        here = lambda n: sorted(os.path.relpath(os.path.join(d, f), st.folder(n)) for d, _, fs in os.walk(st.folder(n) + "/Podcast") for f in fs)
        until(lambda: all(any(x.endswith(".mp3") for x in here(n)) for n in st.PORT), 90)
        for n in st.PORT:
            f = here(n); check(f"{n}: stato, audio e .nomedia arrivati", any("stato-" in x for x in f) and any(x.endswith(".mp3") for x in f) and "Podcast/audio/.nomedia" in f, str(f))
        text = "".join(open(f"{st.folder('Computer')}/{x}").read() for x in here("Computer") if x.endswith(".json"))
        check("nessuna password nei file", "segreta" not in text)
        # il computer finto toglie il preferito: un'altra identità, un'ora più recente
        name = next(x for x in here("Computer") if "stato-" in x and "conflict" not in x)
        s = json.load(open(f"{st.folder('Computer')}/{name}"))
        fav = [v for v in s["voci"] if v["k"][0] == "fav"]; print("     preferiti:", fav)
        other = dict(s, dispositivo="cccccccccc", voci=[dict(v, v=None, t=max(int(time.time() * 1000), v["t"]) + 5000, d="cccccccccc") for v in fav])
        with open(f"{st.folder('Computer')}/Podcast/stato-cccccccccc.json", "w") as f:
            json.dump(other, f)
        until(lambda: "cccccccccc" in e.sh("ls /sdcard/Music/Sincronizzata/Podcast"), 60)
        check("il file del computer arriva sul telefono", "cccccccccc" in e.sh("ls /sdcard/Music/Sincronizzata/Podcast"))
        check("e al tablet, passando dal telefono", until(lambda: any("cccccccccc" in x for x in here("Tablet")), 40), str(here("Tablet")))
        podcast(); e.tap("Impostazioni dei podcast"); time.sleep(1); scroll("Sincronizza ora"); e.tap("Sincronizza ora"); time.sleep(4)
        check("il preferito tolto dal computer sparisce dal telefono", fav and db("select count(*) from Favorites") == "0", db("select count(*) from Favorites"))
        e.sh("content call --method scan_volume --uri content://media --arg external_primary"); time.sleep(4)
        check("gli episodi non sono brani della libreria", e.sh("content query --uri content://media/external/audio/media --projection _data | grep -c Podcast/audio").strip() == "0"
              and tracks == e.sh("content query --uri content://media/external/audio/media --projection _id | grep -c Row").strip())
        toggle("Sincronizza i podcast")
    finally:
        st.stop()


def storico():
    n = len(m.events())
    podcast("Episodi"); touch(center("Riproduci", 0)); time.sleep(100)
    check("cento secondi di episodio: ancora in riproduzione", is_playing("podcast"), str(sessions())); m.key("pause"); time.sleep(2)
    check("nessun episodio nello storico", len(m.events()) == n and not [x for x in m.events() if "Episodio" in str(x.get("track")) or "Podcast finto" in str(x.get("artist"))], str(len(m.events()) - n))
    m.history("Recenti"); check("né a schermo", not [x for x in e.texts() if x and x.startswith("Episodio")]); e.shot("b99-storico")
    log = e.sh("logcat -d | grep -c '10.0.2.2:8737'").strip(); check("nessun indirizzo di feed nei registri", log == "0", log)


ALL = "pulita impostazioni iscrizione rete pausa notifica timer salti fondo syncthing storico".split()
if __name__ == "__main__":
    shutil.rmtree(FEED, ignore_errors=True)
    p = server()
    try:
        m.run([globals()[f] for f in sys.argv[3:] or ALL])
    finally:
        if p:
            p.terminate()
        shutil.rmtree(FEED, ignore_errors=True)
