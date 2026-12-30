#!/bin/bash
# Prepara i file di consegna di una versione senza sovrascrivere nulla.
# Uso: prove/consegna.sh VERSIONE CARTELLA_DI_DESTINAZIONE COPERTINA.png DESCRIZIONE.md
# Vuole l'albero pulito: i sorgenti sono quelli del commit, non quelli sul disco.
set -euo pipefail
cd "$(dirname "$0")/.."
V=$1; DEST=$2; COPERTINA=$3; DESCRIZIONE=$4
PRECEDENTE=${PRECEDENTE:-0.5.0}
APK=app/build/outputs/apk/release/OrtixMusica-$V-release-arm64-v8a.apk
LIBRERIE=app/build/generated/aboutLibraries/release/res/raw/aboutlibraries.json
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)

[ -z "$(git status --porcelain)" ] || { echo "albero non pulito"; exit 1; }
[ "$APK" -nt app/build.gradle.kts ] || { echo "APK più vecchio della configurazione"; exit 1; }
COMMIT=$(git rev-parse --short=8 HEAD)
CODICE=$("$BT/aapt2" dump badging "$APK" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p")
NOME=$("$BT/aapt2" dump badging "$APK" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")
[ "$NOME" = "$V" ] || { echo "l'APK è la $NOME, non la $V"; exit 1; }
FIRMA=$("$BT/apksigner" verify --print-certs "$APK" | sed -n 's/.*certificate SHA-256 digest: //p' | head -1)
[ "$FIRMA" = baf3791bf532af8ff2185c0adc2954d0b5c6516b25b5fec6563bd350006d4f80 ] || { echo "firma diversa: $FIRMA"; exit 1; }

mkdir -p "$DEST"
metti() { # origine, nome di destinazione
    [ ! -e "$DEST/$2" ] || { echo "esiste già: $DEST/$2"; exit 1; }
    cp "$1" "$DEST/$2"
}
for f in "OrtixMusica-$V-arm64-v8a.apk" "OrtixMusica-$V-sorgenti.zip" "OrtixMusica-$V-sorgenti-terze-parti.zip" \
    "AVVISI-$V.txt" "DIPENDENZE-$V.tsv" "SHA256SUMS-$V.txt" "copertina-$V.png" "descrizione-$V-canale.md"; do
    [ ! -e "$DEST/$f" ] || { echo "esiste già: $DEST/$f"; exit 1; }
done

T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
git archive --format=zip --prefix="OrtixMusica-$V/" -o "$T/sorgenti.zip" HEAD
if unzip -l "$T/sorgenti.zip" | grep -iE "signing\.properties|\.jks|\.keystore|\.p12|\.pem$"; then echo "chiavi nei sorgenti"; exit 1; fi
# Il nome del ramo non deve finire nei sorgenti né nella descrizione.
CONTO=$(git rev-parse --abbrev-ref HEAD | cut -d/ -f1)
mkdir "$T/controllo"; unzip -q "$T/sorgenti.zip" -d "$T/controllo"
if [ "$CONTO" != HEAD ] && [ "$CONTO" != main ] && grep -rIl -- "$CONTO" "$T/controllo"; then echo "nome del ramo nei sorgenti"; exit 1; fi
if grep -l -- "$CONTO" "$DESCRIZIONE"; then echo "nome del ramo nella descrizione"; exit 1; fi

python3 - "$LIBRERIE" > "$T/dipendenze.tsv" <<'E'
import json, sys
j = json.load(open(sys.argv[1]))
nomi = {k: v.get("name", k) for k, v in j["licenses"].items()}
print("dipendenza\tlicenza")
for l in sorted(j["libraries"], key=lambda l: l["uniqueId"]):
    lic = ", ".join(nomi.get(x, x) for x in l.get("licenses", [])) or "non dichiarata"
    print(f'{l["uniqueId"]}:{l.get("artifactVersion", "")}\t{lic}')
E

{
cat <<E
Ortix Musica $V (it.ortix.musica, codice $CODICE), versione modificata il $(date +'%-d %B %Y').

Basata su BoomingMusic 1.4.3 di Christians Martínez Alvarado e collaboratori.
https://github.com/mardous/BoomingMusic

Distribuita sotto GNU GPL versione 3, senza alcuna garanzia. Il codice di
BoomingMusic e quello di Ortix restano «versione 3 o successiva»; i moduli di
AntennaPod sono solo versione 3, e così l'app nel suo insieme.

PODCAST: CODICE DI ANTENNAPOD
La scheda Podcast usa moduli di AntennaPod 3.13.0 (commit
01a0ae43ea8d0e472660d6525df34902820c7520), GPL versione 3:
modello dei dati, archivio, lettura dei feed, eventi e parti di rete.
https://github.com/AntennaPod/AntennaPod
Copyright degli autori di AntennaPod; l'elenco è in antennapod/CONTRIBUTORS.md
nei sorgenti, la licenza in antennapod/LICENSE. I moduli sono copiati senza
modifiche nella cartella antennapod/ dei sorgenti; schermate, lettore,
scaricamenti, sincronizzazione e backup sono codice di Ortix Musica
(app/src/main/java/it/ortix/musica/podcast). Ortix Musica non è AntennaPod,
non è approvata né sostenuta dal progetto AntennaPod, e per i suoi difetti
non va disturbato quel progetto.

STORICO DEGLI ASCOLTI E ASCOLTI DELLE ALTRE APP
Il formato degli ascolti e le regole per unirli vengono da Ortix Scrobbler
1.1.1; il codice che sente che cosa suonano le altre app (sessioni
multimediali, annunci, correzioni per singola app) da Ortix Scrobbler 1.2.1
(commit 12b95826), modificato: solo sul telefono, senza leggere le notifiche.
File: app/src/main/java/it/ortix/musica/ascolti/OtherApps.kt e
OtherAppsRules.kt. Ortix Scrobbler è un fork di Pano Scrobbler 4.48 di
kawaiiDango (commit 46aad8fa), GPL versione 3 o successiva.
https://github.com/kawaiiDango/pano-scrobbler
https://github.com/alanbimbati/ortix-scrobbler

SORGENTI FORNITI INSIEME ALL'APK
- OrtixMusica-$V-sorgenti.zip: codice dell'app (commit $COMMIT) con i moduli
  di AntennaPod, LICENSE.txt, file di compilazione. Senza chiavi di firma.
- OrtixMusica-$V-sorgenti-terze-parti.zip (impronte in SHA256SUMS, uguale a
  quello della $PRECEDENTE):
  ffmpeg/: FFmpeg 6.0.2 (commit 37c90f55), ricetta jellyfin-androidx-media
    1.9.0+1 e wrapper JNI di androidx/media (commit 7cc1056f). GPL 3.0.
  taglib/: Kyant0/taglib 1.0.6 senza i file audio di prova (Apache 2.0),
    TagLib 2.2.1 (LGPL 2.1 o MPL 1.1) e utfcpp (BSL 1.0).
  jaudiotagger 2.3.16 (LGPL), juniversalchardet 2.5.2 (MPL 1.1, GPL o LGPL).
  provenienza-frammenti/: XMusic e FlamingoSank (GPL 3.0), media-kit (LGPL 2.1
    o successiva), con licenze e file di origine.

COMPILARE
Servono JDK 25, Android SDK 37 (platform 37.2), NDK 30.0.16248370 e, solo per
TagLib, CMake 4.1.2. Nella cartella estratta da OrtixMusica-$V-sorgenti.zip:
  bash ./gradlew :app:assembleRelease
La chiave di firma è la propria, in ~/.config/ortix-musica/signing.properties
(storeFile, storePassword, keyAlias, keyPassword); senza, l'APK esce non firmato.
Un APK firmato con un'altra chiave si installa solo dopo aver disinstallato
quello ufficiale.
  utils/taglib.sh CARTELLA     ricrea app/libs/taglib-1.0.6-ortix1.aar
(lo script scarica gli stessi sorgenti allegati, per commit).
FFmpeg: ricetta in ffmpeg/jellyfin-androidx-media (build.sh, NDK 26.1).

ALTRI COMPONENTI
Elenco delle librerie con le licenze in DIPENDENZE-$V.tsv (lo stesso che
l'app mostra in Informazioni); codice copiato nel repository in
docs/componenti.json.

E
sed -n '/^CARATTERE GOOGLE SANS FLEX/,$p' "$DEST/AVVISI-$PRECEDENTE.txt"
} > "$T/avvisi.txt"
grep -q "SIL OPEN FONT LICENSE" "$T/avvisi.txt" || { echo "manca la licenza del carattere"; exit 1; }

metti "$APK" "OrtixMusica-$V-arm64-v8a.apk"
metti "$T/sorgenti.zip" "OrtixMusica-$V-sorgenti.zip"
metti "$DEST/OrtixMusica-$PRECEDENTE-sorgenti-terze-parti.zip" "OrtixMusica-$V-sorgenti-terze-parti.zip"
metti "$T/avvisi.txt" "AVVISI-$V.txt"
metti "$T/dipendenze.tsv" "DIPENDENZE-$V.tsv"
metti "$COPERTINA" "copertina-$V.png"
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
grep -q "$SHA" "$DESCRIZIONE" || { echo "la descrizione non riporta l'impronta $SHA"; exit 1; }
metti "$DESCRIZIONE" "descrizione-$V-canale.md"
(cd "$DEST" && sha256sum "OrtixMusica-$V-arm64-v8a.apk" "OrtixMusica-$V-sorgenti.zip" \
    "OrtixMusica-$V-sorgenti-terze-parti.zip" "AVVISI-$V.txt" "DIPENDENZE-$V.tsv" "copertina-$V.png" \
    "descrizione-$V-canale.md" > "$T/sha") && metti "$T/sha" "SHA256SUMS-$V.txt"
echo "consegna $V in $DEST: commit $COMMIT, codice $CODICE, APK $SHA"
ls -la "$DEST" | grep -- "$V"
