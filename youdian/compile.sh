#!/bin/bash
# Compiles the runtime's Java into $1 (class files). JDK 17, against android-35.
set -e
cd "$(dirname "$0")/.."
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}
SDK=${ANDROID_SDK:-/opt/homebrew/share/android-commandlinetools}
OUT=$1
rm -rf "$OUT"; mkdir -p "$OUT"
CP="$SDK/platforms/android-35/android.jar:$(ls youdian/deps/*.jar | tr '\n' ':')"
youdian/sources.sh > "$OUT.sources"
"$JAVA_HOME/bin/javac" -nowarn -encoding UTF-8 --release 17 -d "$OUT" -cp "$CP" -Xmaxerrs 5000 @"$OUT.sources"
