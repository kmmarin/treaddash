#!/bin/bash
# Install (or update) TreadDash on the treadmill console over adb.
#   scripts/install-apk.sh [--dry-run] [--no-launch] [--package ID] DEVICE[:PORT] [APK]
# APK defaults to app/build/treaddash.apk. Idempotent: "adb install -r" keeps settings and workouts.
# Read docs/adb.md first: adb over TCP is unauthenticated on your LAN until you turn it off again.
set -euo pipefail
DRY=0; LAUNCH=1; PKG=io.github.kmmarin.treaddash; ADB=${ADB:-adb}
HERE=$(cd "$(dirname "$0")" && pwd)
while [ $# -gt 0 ]; do
  case "$1" in
    -n|--dry-run) DRY=1; shift ;;
    --no-launch) LAUNCH=0; shift ;;
    --package) PKG=${2:?}; shift 2 ;;
    -h|--help) sed -n '2,5p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "unknown option $1" >&2; exit 2 ;;
    *) break ;;
  esac
done
DEV=${1:-${TREADDASH_DEVICE:-}}; APK=${2:-$HERE/../app/build/treaddash.apk}
[[ "$DEV" =~ ^[A-Za-z0-9][A-Za-z0-9.-]*(:[0-9]{1,5})?$ ]] || { echo "usage: $0 DEVICE[:PORT] [APK]  (see --help)" >&2; exit 2; }
[[ "$PKG" =~ ^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$ ]] || { echo "bad --package" >&2; exit 2; }
[[ "$DEV" == *:* ]] || DEV="$DEV:5555"
[ "$DRY" = 1 ] || [ -f "$APK" ] || { echo "APK not found: $APK (build it with app/build.sh)" >&2; exit 1; }
run() { if [ "$DRY" = 1 ]; then printf '+'; printf ' %q' "$ADB" "$@"; printf '\n'; else "$ADB" "$@"; fi; }

run connect "$DEV"
run -s "$DEV" install -r "$APK"
for p in READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE; do
  run -s "$DEV" shell pm grant "$PKG" "android.permission.$p"
done
run -s "$DEV" shell mkdir -p /sdcard/TreadDash/workouts
[ "$LAUNCH" = 0 ] || run -s "$DEV" shell am start -n "$PKG/io.github.kmmarin.treaddash.Main"
echo
echo "Installed. To pin the icon: on the console open the app drawer, long-press TreadDash and drag it to the"
echo "home screen (stock Launcher3 has no adb command for this)."
