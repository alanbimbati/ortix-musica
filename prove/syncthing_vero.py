#!/usr/bin/env python3
"""Tre Syncthing veri ma temporanei: uno dentro l'emulatore («Telefono») e due qui («Tablet», «Computer»), collegati solo fra loro.
Nessun annuncio, nessun relay, configurazioni nuove in una cartella temporanea: il Syncthing di chi prova non viene toccato.
Serve adb root e musica finta già in /sdcard/Music. Uso: syncthing_vero.py avvia|ferma|rest NODO METODO PERCORSO [CORPO]
ORTIX_ST_TELEFONO: eseguibile per il telefono. ORTIX_ST: eseguibile per gli altri due."""
import json, os, re, shutil, signal, subprocess, sys, tempfile, time, urllib.request

import emulatore as e

KEY = "chiave-finta-per-le-prove"
STATE = "/tmp/ortix-musica-syncthing.json"
HOST_BIN = os.environ.get("ORTIX_ST", "/usr/bin/syncthing")
PHONE_BIN = os.environ.get("ORTIX_ST_TELEFONO", HOST_BIN)
REMOTE = "/data/local/tmp/ortix-st"
GUI = {"Telefono": 28486, "Tablet": 28484, "Computer": 28485}
PORT = {"Tablet": 28300, "Computer": 28301}
FOLDER = "/storage/emulated/0/Music/Sincronizzata"
OFF = {"globalAnnounceEnabled": "false", "localAnnounceEnabled": "false", "relaysEnabled": "false", "natEnabled": "false", "crashReportingEnabled": "false",
       "startBrowser": "false", "urAccepted": "-1", "autoUpgradeIntervalH": "0"}


def rest(node, method, path, body=None):
    r = urllib.request.Request(f"http://127.0.0.1:{GUI[node]}/rest/{path}", method=method, headers={"X-API-Key": KEY}, data=None if body is None else json.dumps(body).encode())
    with urllib.request.urlopen(r, timeout=10) as x:
        t = x.read()
    return json.loads(t) if t.strip() else None


def wait(what, ok, seconds=60):
    end = time.time() + seconds
    while True:
        try:
            v = ok()
            if v:
                return v
        except (OSError, ValueError):  # appena acceso può rispondere a vuoto
            pass
        if time.time() > end:
            sys.exit("Tempo scaduto: " + what)
        time.sleep(0.4)


def isolate(xml, listen):
    xml = re.sub(r"<folder .*?</folder>", "", xml, flags=re.S)
    xml = re.sub(r"<listenAddress>.*?</listenAddress>", f"<listenAddress>{listen}</listenAddress>", xml)
    for k, v in OFF.items():
        xml = re.sub(f"<{k}>.*?</{k}>", f"<{k}>{v}</{k}>", xml)
    return xml


def start():
    home = tempfile.mkdtemp(prefix="ortix-musica-syncthing-")
    pids = []
    for n in PORT:
        conf = f"{home}/{n}/conf"
        os.makedirs(f"{home}/{n}/Musica")
        subprocess.run([HOST_BIN, "generate", f"--home={conf}", "--no-port-probing"], check=True, capture_output=True)
        with open(conf + "/config.xml") as f:
            x = isolate(f.read(), f"tcp://127.0.0.1:{PORT[n]}")
        with open(conf + "/config.xml", "w") as f:
            f.write(x)
        pids.append(subprocess.Popen([HOST_BIN, "serve", f"--home={conf}", "--no-browser", "--no-restart", "--no-upgrade", f"--gui-address=127.0.0.1:{GUI[n]}", f"--gui-apikey={KEY}"],
                                     stdout=open(f"{home}/{n}/log", "w"), stderr=subprocess.STDOUT, start_new_session=True).pid)
    with open(STATE, "w") as f:
        json.dump({"home": home, "pids": pids}, f)
    e.sh(f"rm -rf {REMOTE}; mkdir -p {REMOTE}")
    subprocess.run([e.ADB, "-s", e.SERIAL, "push", PHONE_BIN, REMOTE + "/syncthing"], check=True, capture_output=True)
    e.sh(f"chmod 755 {REMOTE}/syncthing; HOME={REMOTE} {REMOTE}/syncthing generate --home={REMOTE}/conf --no-port-probing")
    local = home + "/telefono.xml"
    e.adb("pull", REMOTE + "/conf/config.xml", local)
    with open(local) as f:
        x = isolate(f.read(), "tcp://127.0.0.1:22000")
    with open(local, "w") as f:
        f.write(x)
    e.adb("push", local, REMOTE + "/conf/config.xml")
    e.adb("forward", f"tcp:{GUI['Telefono']}", "tcp:8384")
    phone()
    ids = {n: wait("avvio " + n, lambda: rest(n, "GET", "system/status")["myID"]) for n in GUI}
    for n in GUI:
        for o in GUI:
            if n != o and (n == "Telefono" or o == "Telefono"):
                rest(n, "PUT", "config/devices/" + ids[o], {"deviceID": ids[o], "name": o, "addresses": [f"tcp://10.0.2.2:{PORT[o]}"] if n == "Telefono" else ["tcp://127.0.0.1:1"]})
        path = FOLDER if n == "Telefono" else f"{home}/{n}/Musica"
        others = [i for o, i in ids.items() if n == "Telefono" or o in (n, "Telefono")]
        rest(n, "PUT", "config/folders/musica", {"id": "musica", "label": "Musica", "path": path, "type": "sendreceive", "devices": [{"deviceID": i} for i in others],
                                                  "fsWatcherEnabled": n != "Telefono", "fsWatcherDelayS": 1, "rescanIntervalS": 3600 if n == "Telefono" else 5, "ignorePerms": True})
    wait("copia iniziale", synced, 180)
    print("pronto", rest("Telefono", "GET", "system/version")["version"], home)


def phone():
    subprocess.run([e.ADB, "-s", e.SERIAL, "shell", f"HOME={REMOTE} nohup {REMOTE}/syncthing serve --home={REMOTE}/conf --no-browser --no-restart --no-upgrade "
                    f"--gui-address=127.0.0.1:8384 --gui-apikey={KEY} >{REMOTE}/log 2>&1 &"], check=True, timeout=30)


def synced():
    return all(rest(n, "GET", "db/status?folder=musica")["needTotalItems"] == 0 and rest(n, "GET", "db/status?folder=musica")["globalFiles"] > 0 for n in GUI)


def scan(node="Telefono"):
    rest(node, "POST", "db/scan?folder=musica")


def folder(node):
    with open(STATE) as f:
        return json.load(f)["home"] + f"/{node}/Musica"


def stop():
    e.sh("pkill -f ortix-st/syncthing")
    e.sh(f"rm -rf {REMOTE}")
    e.adb("forward", "--remove", f"tcp:{GUI['Telefono']}")
    with open(STATE) as f:
        s = json.load(f)
    for p in s["pids"]:
        try:
            os.killpg(p, signal.SIGTERM)
        except ProcessLookupError:
            pass
    time.sleep(1)
    if os.path.basename(s["home"]).startswith("ortix-musica-syncthing-"):
        shutil.rmtree(s["home"])
    os.remove(STATE)


if __name__ == "__main__":
    a = sys.argv[1:]
    if a[:1] == ["avvia"]:
        start()
    elif a[:1] == ["ferma"]:
        stop()
    elif a[:1] == ["rest"]:
        print(json.dumps(rest(a[1], a[2], a[3], json.loads(a[4]) if len(a) > 4 else None), ensure_ascii=False, indent=1))
    else:
        sys.exit(__doc__)
