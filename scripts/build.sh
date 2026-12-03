#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?Ustaw JAVA_HOME na JDK 17}"
: "${ANDROID_HOME:?Ustaw ANDROID_HOME na Android SDK}"
tools="${BUILD_TOOLS_VERSION:-35.0.0}"
platform="${ANDROID_PLATFORM:-36}"
work=$(mktemp -d /tmp/vwha-build.XXXXXX)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/classes" dist
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 \
  -cp "$ANDROID_HOME/platforms/android-$platform/android.jar" \
  -d "$work/classes" bridge/*.java
"$JAVA_HOME/bin/jar" cf "$work/classes.jar" -C "$work/classes" .
"$JAVA_HOME/bin/java" -cp "$ANDROID_HOME/build-tools/$tools/lib/d8.jar" \
  com.android.tools.r8.D8 --min-api 26 \
  --lib "$ANDROID_HOME/platforms/android-$platform/android.jar" \
  --output "$work/bridge.jar" "$work/classes.jar"
cp "$work/bridge.jar" dist/vwha-phone-bridge.jar
echo 'Zbudowano dist/vwha-phone-bridge.jar'
