#!/usr/bin/env python3
"""Due podcast inventati, serviti in locale (dall'emulatore: http://10.0.2.2:PORTA/). Uso: feed_finto.py CARTELLA_NUOVA [PORTA]

Serve anche le richieste parziali, per provare la ripresa. Se nella cartella c'è un file «lento», l'audio va a 60 kB al secondo.
Con un file «quarto» il feed uno.xml ha anche l'episodio 4: serve a vedere se l'aggiornamento automatico è passato. «privato.xml» chiede nome «prova» e password «segreta-di-prova».
"""
import base64, http.server, os, re, subprocess, sys, time

HOST = os.environ.get("ORTIX_HOST", "10.0.2.2")


def build(out, port):
    os.makedirs(out)
    base = f"http://{HOST}:{port}"
    for i in range(1, 5):
        subprocess.run(["ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i", f"sine=frequency={200 + i * 60}:duration=180",
                        "-af", "volume=0.2", "-ac", "1", "-ar", "22050", "-b:a", "32k", f"{out}/ep{i}.mp3"], check=True)
    for name, title, episodes in (("uno.xml", "Podcast finto uno", (1, 2, 3)), ("uno4.xml", "Podcast finto uno", (1, 2, 3, 4)), ("privato.xml", "Podcast finto privato", (4,))):
        items = "".join(
            f"<item><title>Episodio {i} di prova</title><guid>finto-{i}</guid><pubDate>0{i} Dec 2026 10:00:00 GMT</pubDate>"
            f"<description>Descrizione inventata {i}</description><itunes:duration>180</itunes:duration>"
            f"<enclosure url=\"{base}/ep{i}.mp3\" length=\"{os.path.getsize(f'{out}/ep{i}.mp3')}\" type=\"audio/mpeg\"/></item>"
            for i in reversed(episodes))
        with open(f"{out}/{name}", "w") as f:
            f.write('<?xml version="1.0" encoding="UTF-8"?><rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">'
                    f"<channel><title>{title}</title><link>{base}</link><description>Solo per le prove</description>{items}</channel></rss>")
    with open(f"{out}/iscrizioni.opml", "w") as f:
        f.write(f'<?xml version="1.0"?><opml version="2.0"><body><outline text="Podcast finto uno" xmlUrl="{base}/uno.xml"/></body></opml>')


class Handler(http.server.SimpleHTTPRequestHandler):
    def send(self, data):
        if not os.path.exists("lento"):
            return self.wfile.write(data)
        for i in range(0, len(data), 6000):
            self.wfile.write(data[i:i + 6000])
            time.sleep(0.1)

    def do_GET(self):
        if self.path == "/uno.xml" and os.path.exists("quarto"):
            self.path = "/uno4.xml"
        if self.path.endswith(".mp3") and not self.headers.get("Range"):
            self.headers["Range"] = "bytes=0-"  # una strada sola, anche per il file intero
        path = self.translate_path(self.path)
        if self.path.startswith("/privato"):
            want = "Basic " + base64.b64encode(b"prova:segreta-di-prova").decode()
            if self.headers.get("Authorization") != want:
                self.send_response(401)
                self.send_header("WWW-Authenticate", 'Basic realm="prova"')
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
        match = re.fullmatch(r"bytes=(\d+)-(\d*)", self.headers.get("Range") or "")
        if not match or not os.path.isfile(path):
            return super().do_GET()
        size = os.path.getsize(path)
        start, end = int(match[1]), min(int(match[2] or size - 1), size - 1)
        if start >= size:
            self.send_error(416)
            return
        self.send_response(206)
        self.send_header("Content-Type", self.guess_type(path))
        self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.send_header("Content-Length", str(end - start + 1))
        self.end_headers()
        with open(path, "rb") as f:
            f.seek(start)
            self.send(f.read(end - start + 1))


if __name__ == "__main__":
    out, port = sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 8737
    build(out, port)
    os.chdir(out)
    http.server.ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
