#!/bin/bash
# Compila il lettore finto. Uso: costruisci.sh PACCHETTO NOME uscita.apk [senza]   («senza»: non si dichiara lettore)
set -e
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}; BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1); JAR=$(ls -d "$SDK"/platforms/android-3[5-6]*/android.jar | head -1)
J=${JAVA_HOME:+$JAVA_HOME/bin/}; Q=$(cd "$(dirname "$0")" && pwd); T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mkdir -p "$T/src" "$T/cls"; sed "s/PACCHETTO/$1/" "$Q/Lettore.java" > "$T/src/Lettore.java"
S='<service android:name=".Lettore$Servizio" android:exported="true"><intent-filter><action android:name="android.media.browse.MediaBrowserService"/></intent-filter></service>'
[ "$4" = senza ] && S=
cat > "$T/AndroidManifest.xml" <<X
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$1" android:versionCode="1" android:versionName="1">
<uses-sdk android:minSdkVersion="23" android:targetSdkVersion="34"/>
<application android:label="$2"><activity android:name=".Lettore" android:exported="true" android:launchMode="singleTop">
<intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity>$S</application></manifest>
X
"$BT/aapt2" link -o "$T/a.apk" --manifest "$T/AndroidManifest.xml" -I "$JAR"
"${J}javac" -nowarn --release 11 -cp "$JAR" -d "$T/cls" "$T/src/Lettore.java"
"$BT/d8" --min-api 23 --lib "$JAR" --output "$T" $(find "$T/cls" -name '*.class')
(cd "$T" && zip -q a.apk classes.dex); "$BT/zipalign" -f 4 "$T/a.apk" "$T/b.apk"
[ -f "$HOME/.android/debug.keystore" ] || { echo "manca la chiave di prova"; exit 1; }
"$BT/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --min-sdk-version 23 --out "$3" "$T/b.apk"; echo "$3"
