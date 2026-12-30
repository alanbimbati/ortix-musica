#!/usr/bin/env python3
"""Genera musica finta per le prove: toni con etichette inventate. Uso: musica_finta.py CARTELLA_NUOVA"""
import os, struct, subprocess, sys

def tone(freq, seconds):
    return subprocess.run(["ffmpeg", "-loglevel", "error", "-threads", "1", "-f", "lavfi", "-i", f"sine=frequency={freq}:duration={seconds}",
                           "-af", "volume=0.2", "-ac", "1", "-ar", "22050", "-b:a", "24k", "-map_metadata", "-1", "-f", "mp3", "-"], capture_output=True, check=True).stdout


def cover(n):
    c = "0x%02x%02x%02x" % ((n * 67) % 200 + 30, (n * 131) % 200 + 30, (n * 29) % 200 + 30)
    r = 40 + n % 90
    return subprocess.run(["ffmpeg", "-loglevel", "error", "-threads", "1", "-f", "lavfi", "-i", f"color={c}:size=300x300", "-vf",
                           f"drawbox=x={150-r}:y={150-r}:w={2*r}:h={2*r}:color=white:t=fill", "-frames:v", "1", "-f", "mjpeg", "-"], capture_output=True, check=True).stdout


def text(s):
    return s.encode("utf-16")  # con BOM, come vuole ID3v2.3


def frame(name, body):
    return name.encode() + struct.pack(">IH", len(body), 0) + body


def save(path, audio, title, artist, album, track=1, genre="Prova", art=None, lyrics=None, year=2026):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    fields = {"TIT2": title, "TPE1": artist, "TALB": album, "TRCK": str(track), "TCON": genre, "TYER": str(year)}
    b = b"".join(frame(k, b"\1" + text(v)) for k, v in fields.items())
    if art:
        b += frame("APIC", b"\0image/jpeg\0\3\0" + art)
    if lyrics:
        b += frame("USLT", b"\1ita" + text("") + b"\0\0" + text(lyrics))
    n = len(b)
    size = bytes((n >> k) & 127 for k in (21, 14, 7, 0))
    with open(path, "wb") as f:
        f.write(b"ID3\3\0\0" + size + b + audio)


STATI = [("01 Però & così.mp3", "Però & così (ovunque)"), ("02 Solo sul tablet #1.mp3", "Solo sul tablet #1"), ("03 Solo qui 100%.mp3", "Solo qui 100%"),
         ("04 Esclusa 🎵.mp3", "Esclusa 🎵"), ("05 In conflitto [live].mp3", "In conflitto [live]"), ("06 «Cambiata» altrove.mp3", "Cambiata altrove"), ("07 Fuori; da tutto.mp3", "Fuori; da tutto")]

if __name__ == "__main__":
    out = sys.argv[1]
    os.makedirs(out)  # deve essere nuova
    tones = [tone(220 * 2 ** (i / 12), 35 + i) for i in range(12)]
    names = ["Alba", "Bosco", "Corrente", "Duna", "Eco", "Faro", "Grano", "Isola", "Luce", "Marea"]
    n = 0
    for a in range(60):
        for b in range(2):
            art = cover(a * 2 + b)
            for t in range(10):
                n += 1
                save(f"{out}/Sincronizzata/Artista finto {a+1:02}/Album {b+1}/{t+1:02} {names[t]}.mp3", tones[(a + t) % 12], f"{names[t]} {a+1}-{b+1}",
                     f"Artista finto {a+1:02}", f"Album finto {a+1:02}-{b+1}", t + 1, ["Toni", "Ambiente", "Prova"][a % 3], art, year=2000 + a % 25,
                     lyrics="[00:01.00]Prima riga di prova\n[00:10.00]Seconda riga di prova\n[00:20.00]Terza riga" if n == 1 else None)
    for i in range(24):
        save(f"{out}/Radio/Brano radio {i+1:02}.mp3", tones[i % 12], f"Brano radio {i+1:02}", f"Gruppo inventato {i%5+1}", "Radio di prova", i + 1, art=cover(200 + i % 5))
    for i in range(6):  # il primo dura più di 30 secondi: per durata sembrerebbe un brano
        save(f"{out}/Radio/Parlati/dj-{i+1:02}.mp3", tone(110, 40 if i == 0 else 6), f"Parlato {i+1}", "Voce finta", "Parlati di prova", i + 1)
    # Un album con uno stato di Syncthing diverso per brano: gli stati li crea prove/stati.py.
    art = cover(150)
    for i, (file, title) in enumerate(STATI):
        save(f"{out}/{'Sincronizzata' if i < 6 else 'Fuori'}/Stati/{file}", tones[i], title, "Prova stati", "Stati di prova", i + 1, art=art)
    print(n + 30 + len(STATI), "file")
