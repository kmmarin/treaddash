#!/bin/bash
# Builds TreadDash without Gradle (aapt2 + javac + d8 + zipalign + apksigner) and runs the core tests first.
#   app/build.sh [--no-test] [--package com.example.dash] [--sdk DIR] [--keystore my.jks --alias me]
# Keystore password from $TREADDASH_KS_PASS. Needs JDK 17 and an Android SDK (build-tools + one platform, API 28+)
# in $ANDROID_HOME / $ANDROID_SDK_ROOT. Output: app/build/treaddash.apk, signed with ~/.android/debug.keystore
# (created with keytool if missing) unless --keystore is given.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
TEST=1; PKG=io.github.kmmarin.treaddash; SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}; KS=""; ALIAS=androiddebugkey
while [ $# -gt 0 ]; do
  case "$1" in
    --no-test) TEST=0; shift ;;
    --package) PKG=${2:?}; shift 2 ;;
    --sdk) SDK=${2:?}; shift 2 ;;
    --keystore) KS=${2:?}; shift 2 ;;
    --alias) ALIAS=${2:?}; shift 2 ;;
    -h|--help) sed -n '2,6p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "unknown option $1" >&2; exit 2 ;;
  esac
done
[[ "$PKG" =~ ^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$ ]] || { echo "bad --package" >&2; exit 2; }
[ -n "${JAVA_HOME:-}" ] && export PATH="$JAVA_HOME/bin:$PATH"
command -v javac >/dev/null || { echo "javac not found: install JDK 17" >&2; exit 1; }
VC=1; VN=0.0-dev
if [ -f "$HERE/version.properties" ]; then
  VC=$(sed -n 's/^versionCode=//p' "$HERE/version.properties"); VN=$(sed -n 's/^versionName=//p' "$HERE/version.properties")
fi
B="$HERE/build"; rm -rf "$B"; mkdir -p "$B/classes" "$B/dex" "$B/test"

if [ "$TEST" = 1 ]; then
  javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$B/test" "$HERE"/src/io/github/kmmarin/treaddash/core/*.java "$HERE/test/SampleTest.java"
  LOG=$(ls "$HERE"/../samples/*_logs.txt | head -1)
  java -cp "$B/test" SampleTest "$LOG" "$HERE/examples"
fi

[ -n "$SDK" ] && [ -d "$SDK" ] || { echo "Android SDK not found: --sdk or ANDROID_HOME" >&2; exit 1; }
BT=$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1); BT=${BT%/}
PLAT=$(ls -d "$SDK"/platforms/android-*/ | sort -V | tail -1); JAR="${PLAT%/}/android.jar"
[ -f "$JAR" ] || { echo "no android.jar under $SDK/platforms" >&2; exit 1; }
echo "build-tools: $BT"; echo "platform:    ${PLAT%/}"

"$BT/aapt2" compile --dir "$HERE/res" -o "$B/res.zip"
LINK=(link -I "$JAR" --manifest "$HERE/AndroidManifest.xml" -o "$B/base.apk" "$B/res.zip"
      --min-sdk-version 24 --target-sdk-version 28 --version-code "$VC" --version-name "$VN")
[ "$PKG" = io.github.kmmarin.treaddash ] || LINK+=(--rename-manifest-package "$PKG")
"$BT/aapt2" "${LINK[@]}"
find "$HERE/src" -name '*.java' > "$B/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$JAR" -d "$B/classes" @"$B/sources.txt"
find "$B/classes" -name '*.class' > "$B/classes.txt"
"$BT/d8" --min-api 24 --lib "$JAR" --output "$B/dex" @"$B/classes.txt"
(cd "$B/dex" && jar uf "$B/base.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$B/base.apk" "$B/aligned.apk"

if [ -z "$KS" ]; then
  KS="$HOME/.android/debug.keystore"; ALIAS=androiddebugkey; export TREADDASH_KS_PASS=android   # public debug password
  if [ ! -f "$KS" ]; then
    mkdir -p "$(dirname "$KS")"
    keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias androiddebugkey \
      -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Android Debug,O=Android,C=US'
  fi
fi
[ -n "${TREADDASH_KS_PASS:-}" ] || { echo "set TREADDASH_KS_PASS for your keystore" >&2; exit 1; }
"$BT/apksigner" sign --ks "$KS" --ks-key-alias "$ALIAS" --ks-pass env:TREADDASH_KS_PASS --key-pass env:TREADDASH_KS_PASS \
  --out "$B/treaddash.apk" "$B/aligned.apk"
echo "built $B/treaddash.apk ($PKG $VN)"
