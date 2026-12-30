#!/bin/bash
# Prove automatiche e poi APK firmati. Con argomenti: solo quei compiti Gradle. Da usare dentro prove/pesante.sh.
cd "$(dirname "$0")/.." || exit
G="bash ./gradlew -Dorg.gradle.daemon.registry.base=${ORTIX_GRADLE:-/tmp/ortix-musica-gradle} -Dorg.gradle.jvmargs=-Xmx3g -Pkotlin.compiler.execution.strategy=in-process --max-workers=4 --console=plain -q"
if [ $# -gt 0 ]; then exec $G "$@"; fi
$G testDebugUnitTest && $G assembleRelease
