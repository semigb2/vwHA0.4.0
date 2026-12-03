#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?Ustaw JAVA_HOME na JDK 17}"
: "${ANDROID_HOME:?Ustaw ANDROID_HOME na SDK}"
tools="$ANDROID_HOME/build-tools/${BUILD_TOOLS_VERSION:-35.0.0}"
platform="$ANDROID_HOME/platforms/android-${ANDROID_PLATFORM:-36}/android.jar"
app_version=$(python3 -c 'import xml.etree.ElementTree as E; print(E.parse("android/AndroidManifest.xml").getroot().get("{http://schemas.android.com/apk/res/android}versionName"))')
work=$(mktemp -d /tmp/vwha-apk.XXXXXX)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/classes" "$work/dex" "$work/assets" dist secrets
cp bridge/dashboard.html "$work/assets/"
"$tools/aapt2" compile --dir android/res -o "$work/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest android/AndroidManifest.xml -A "$work/assets" -o "$work/base.apk" "$work/resources.zip"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 -cp "$platform" -d "$work/classes" bridge/*.java android/src/pl/vwha/app/*.java
"$JAVA_HOME/bin/jar" cf "$work/classes.jar" -C "$work/classes" .
"$JAVA_HOME/bin/java" -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 26 --lib "$platform" --output "$work/dex" "$work/classes.jar"
python3 - "$work" <<'PY'
from pathlib import Path
from zipfile import ZipFile
import sys
work=Path(sys.argv[1])
with ZipFile(work/'base.apk','a') as archive:
    for dex in (work/'dex').glob('*.dex'):archive.write(dex,dex.name)
PY
"$tools/zipalign" -f 4 "$work/base.apk" "$work/aligned.apk"
key="${VWHA_KEYSTORE:-secrets/android-debug.keystore}"
export VWHA_STORE_PASSWORD="${VWHA_STORE_PASSWORD:-android}"
if [ ! -f "$key" ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$key" -storepass:env VWHA_STORE_PASSWORD -keypass:env VWHA_STORE_PASSWORD -alias androiddebugkey -dname 'CN=vwHA development' -keyalg RSA -keysize 2048 -validity 10000 >/dev/null 2>&1
fi
PATH="$JAVA_HOME/bin:$PATH" "$tools/apksigner" sign --ks "$key" --ks-key-alias androiddebugkey --ks-pass env:VWHA_STORE_PASSWORD --key-pass env:VWHA_STORE_PASSWORD --out "dist/vwHA-bridge-$app_version.apk" "$work/aligned.apk"
PATH="$JAVA_HOME/bin:$PATH" "$tools/apksigner" verify "dist/vwHA-bridge-$app_version.apk"
echo "Zbudowano dist/vwHA-bridge-$app_version.apk; klucz podpisu zachowaj prywatnie."
