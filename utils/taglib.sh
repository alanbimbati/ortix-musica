#!/bin/bash
# Ricompila libtaglib.so da sorgenti noti e la rimette nell'AAR di io.github.kyant0:taglib.
# Perché: il commit di TagLib indicato da Kyant0/taglib 1.0.6 (1cbd910c…) non è scaricabile, quindi
# il binario di Maven non ha un sorgente verificabile. Qui: stesso wrapper 1.0.6 (classi Kotlin e JNI),
# TagLib ufficiale v2.2.1, stessi flag di compilazione; NDK 30 invece di 29.
# Uso: utils/taglib.sh CARTELLA_DI_LAVORO
# Serve: NDK 30.0.16248370 e CMake 4.1.2 (sdkmanager "cmake;4.1.2").
set -euo pipefail
WRAPPER=957fd7c2794457a14c1484fa3e3b58382aca4202   # Kyant0/taglib 1.0.6
TAGLIB=78298769de7485850613b0589d70503b8a8fc81c    # taglib/taglib v2.2.1
UTFCPP=df857efc5bbc2aa84012d865f7d7e9cccdc08562    # nemtrif/utfcpp, submodule di TagLib v2.2.1
AAR_SHA=fe29a3ced5cab0ba21659d9ca88a2079ceaaa01487166f3286baa8bd45c1f157

qui=$(cd "$(dirname "$0")/.." && pwd); lavoro=$(realpath -m "$1")
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}; ndk=$sdk/ndk/30.0.16248370; cmake=$sdk/cmake/4.1.2/bin
rm -rf "$lavoro"; mkdir -p "$lavoro"/{src,aar}

prendi() { # indirizzo commit cartella
  git init -q "$3"; git -C "$3" fetch -q --depth 1 "$1" "$2"; git -C "$3" checkout -q FETCH_HEAD
}
prendi https://github.com/Kyant0/taglib.git $WRAPPER "$lavoro/src/wrapper"
prendi https://github.com/taglib/taglib.git $TAGLIB "$lavoro/src/wrapper/src/main/cpp/taglib"
prendi https://github.com/nemtrif/utfcpp.git $UTFCPP "$lavoro/src/wrapper/src/main/cpp/taglib/3rdparty/utfcpp"

curl -sSfL https://repo1.maven.org/maven2/io/github/kyant0/taglib/1.0.6/taglib-1.0.6.aar -o "$lavoro/originale.aar"
echo "$AAR_SHA  $lavoro/originale.aar" | sha256sum -c -
unzip -q "$lavoro/originale.aar" -d "$lavoro/aar"
rm -rf "$lavoro/aar/jni"

for a in arm64-v8a armeabi-v7a x86_64 x86; do
  "$cmake/cmake" -S "$lavoro/src/wrapper/src/main/cpp" -B "$lavoro/build/$a" -G Ninja \
    -DCMAKE_MAKE_PROGRAM="$cmake/ninja" -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=$a -DANDROID_PLATFORM=android-23 -DCMAKE_BUILD_TYPE=RelWithDebInfo \
    -DCMAKE_C_FLAGS="-ffile-prefix-map=$lavoro=." -DCMAKE_CXX_FLAGS="-ffile-prefix-map=$lavoro=." >/dev/null
  "$cmake/cmake" --build "$lavoro/build/$a" --target taglib -j "${THREAD:-4}" >/dev/null
  mkdir -p "$lavoro/aar/jni/$a"; cp "$lavoro/build/$a/libtaglib.so" "$lavoro/aar/jni/$a/"
done

find "$lavoro/aar" -exec touch -d '1980-02-01 00:00:00' {} +
fuori=$qui/app/libs/taglib-1.0.6-ortix1.aar; rm -f "$fuori"; mkdir -p "$qui/app/libs"
(cd "$lavoro/aar" && find . -type f | LC_ALL=C sort | TZ=UTC zip -qX "$fuori" -@)
sha256sum "$fuori" "$lavoro"/aar/jni/*/libtaglib.so
