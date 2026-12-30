#!/usr/bin/env python3
"""Radio web e Syncthing finti per l'emulatore. Uso: server_finti.py STREAM.mp3 [elenco.tsv]
Radio: http://10.0.2.2:8155/live   Syncthing: porta 8156 (adb reverse tcp:8384 tcp:8156), chiave «chiave-finta-di-prova».
elenco.tsv: percorso relativo, byte, secondi. La versione si cambia scrivendola in /tmp/ortix-musica-versione."""
import json, sys, threading, time, urllib.parse
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

audio = open(sys.argv[1], "rb").read()
files = {}
if len(sys.argv) > 2:
    for l in open(sys.argv[2], encoding="utf-8"):
        n, b, s = l.rstrip("\n").split("\t"); files[n] = (int(b), int(float(s)))


class Radio(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200); self.send_header("Content-Type", "audio/mpeg"); self.send_header("icy-name", "Radio finta"); self.end_headers()
        try:
            while True:
                for i in range(0, len(audio), 3000):
                    self.wfile.write(audio[i:i + 3000]); time.sleep(0.4)
        except OSError: pass
    def log_message(self, f, *a): print("RADIO", self.headers.get("User-Agent"), f % a, flush=True)


class Syncthing(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"; wbufsize = -1  # intestazioni e corpo in un solo invio
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = dict(urllib.parse.parse_qsl(u.query)); p = u.path.removeprefix("/rest/"); code = 200
        if p == "noauth/health": r = {"status": "OK"}
        elif self.headers.get("X-API-Key") != "chiave-finta-di-prova": code, r = 403, "no"
        elif p == "system/version": r = {"version": open("/tmp/ortix-musica-versione").read().strip()}
        elif p == "system/status": r = {"myID": "IO"}
        elif p == "config/folders": r = [{"id": "musica", "path": "/storage/emulated/0/Music/Sincronizzata", "type": "sendreceive", "paused": False, "devices": [{"deviceID": "IO"}, {"deviceID": "PC"}]}]
        elif p == "config/devices": r = [{"deviceID": "IO", "name": "Telefono"}, {"deviceID": "PC", "name": "Computer di prova"}]
        elif p == "system/connections": r = {"connections": {"PC": {"connected": True}}}
        elif p == "db/status": r = {"state": "idle", "error": "", "needTotalItems": 0}
        elif p == "db/completion": r = {"completion": 100, "needItems": 0, "needDeletes": 0, "needBytes": 0, "globalItems": len(files), "remoteState": "valid"}
        elif p == "db/file" and q.get("file") in files:
            b, s = files[q["file"]]
            r = {"local": {"size": b, "deleted": False, "modified": datetime.fromtimestamp(s, timezone.utc).isoformat()}, "availability": [{"id": "PC", "fromTemporary": False}]}
        else: code, r = 404, "no"
        d = json.dumps(r).encode(); self.send_response(code); self.send_header("Content-Length", str(len(d))); self.end_headers(); self.wfile.write(d)
    def log_message(self, *a): pass


threading.Thread(target=ThreadingHTTPServer(("127.0.0.1", 8155), Radio).serve_forever, daemon=True).start()
ThreadingHTTPServer(("127.0.0.1", 8156), Syncthing).serve_forever()
