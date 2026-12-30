#!/bin/bash
# Cerca servizi e librerie proprietarie Google nelle dipendenze release e nell'APK.
# Uso: prove/senza_google.sh percorso.apk     (serve JAVA_HOME con un JDK 25)
set -euo pipefail
cd "$(dirname "$0")/.."
apk=$(realpath "$1"); sdk=${ANDROID_HOME:-$HOME/Android/Sdk}; esito=0
vietati='com[./]google[./](android[./](gms|play|datatransport|vending)|firebase|mlkit)|com[./]android[./](vending|billingclient)|crashlytics'
alberi=$(mktemp); dex=$(mktemp); trap 'rm -f "$alberi" "$dex"' EXIT
bash ./gradlew --max-workers=4 --console=plain -q :app:dependencies --configuration releaseRuntimeClasspath > "$alberi"
echo "Dipendenze con gruppo com.google.*:"; grep -oE 'com\.google[^ ]*' "$alberi" | sort -u | sed 's/^/  /'
if grep -E "$vietati" "$alberi"; then echo "TROVATE nelle dipendenze"; esito=1; else echo "Dipendenze: nessuna vietata"; fi
"$sdk/cmdline-tools/latest/bin/apkanalyzer" manifest print "$apk" > "$dex"
# I nomi gms.car sono i metadati richiesti da Android Auto: solo testo, nessuna libreria.
if grep -E "$vietati" "$dex" | grep -v 'com\.google\.android\.gms\.car\.'; then echo "TROVATE nel manifest"; esito=1; else echo "Manifest: pulito"; fi
"$sdk/cmdline-tools/latest/bin/apkanalyzer" dex packages --defined-only "$apk" 2>/dev/null | awk '{print $NF}' > "$dex"
echo "Classi e metodi definiti nell'APK: $(wc -l < "$dex")"
if grep -E "$vietati" "$dex"; then echo "TROVATE nelle classi"; esito=1; else echo "Classi: pulite"; fi
# Solo informativo: nomi citati come testo, per esempio OkHttp che riconosce le classi di altri.
for f in $(unzip -Z1 "$apk" 'classes*.dex'); do unzip -p "$apk" "$f" | strings -n 6; done > "$dex"
echo "Citazioni nel testo:"; grep -E "$vietati" "$dex" | sed 's/^/  /' || echo "  nessuna"
exit $esito
