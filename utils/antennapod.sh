#!/bin/sh
# Ricopia in antennapod/ i moduli di AntennaPod usati da Ortix Musica, senza modificarli.
# Uso: utils/antennapod.sh 3.13.0            (scarica solo quella versione, senza cronologia)
#      utils/antennapod.sh 3.13.0 CARTELLA   (usa un clone già presente)
set -eu
tag=$1
root=$(cd "$(dirname "$0")/.." && pwd)
src=${2:-}
if [ -z "$src" ]; then
    src=$(mktemp -d)/AntennaPod
    git clone -q --depth 1 --branch "$tag" https://github.com/AntennaPod/AntennaPod.git "$src"
fi
for m in model event system parser/feed parser/media storage/database storage/preferences net/common net/ssl \
         net/sync/service-interface net/download/service-interface ui/app-start-intent; do
    rm -rf "${root:?}/antennapod/$m/src"
    mkdir -p "$root/antennapod/$m/src"
    cp -r "$src/$m/src/main" "$root/antennapod/$m/src/main"
done
# Di importexport servono solo le classi OPML.
p=storage/importexport/src/main/java/de/danoeh/antennapod/storage/importexport
rm -rf "${root:?}/antennapod/storage/importexport/src"
mkdir -p "$root/antennapod/$p"
for f in OpmlElement OpmlReader OpmlSymbols OpmlWriter; do cp "$src/$p/$f.java" "$root/antennapod/$p/"; done
cp "$src/LICENSE" "$src/CONTRIBUTORS.md" "$root/antennapod/"
echo "AntennaPod $tag $(git -C "$src" rev-parse HEAD)" > "$root/antennapod/VERSIONE"
