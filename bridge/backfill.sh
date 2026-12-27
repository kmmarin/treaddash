#!/bin/bash
# Build TCX + summary/detail JSON for every daily log still on the treadmill console (run once after install,
# or after the bridge was offline). Runs as the service user:
#   sudo -u treaddash /opt/treaddash/backfill.sh [--dry-run]
# Read-only on the console: it only lists and pulls /sdcard/.wolflogs/*.txt.
set -euo pipefail
APP=${TREADDASH_APP:-$(cd "$(dirname "$0")" && pwd)}
DRY=0
case "${1:-}" in
  -h|--help) sed -n '2,6p' "$0"; exit 0 ;;
  -n|--dry-run) DRY=1 ;;
  "") ;;
  *) echo "unknown option: $1" >&2; exit 2 ;;
esac
cfg() { python3 "$APP/treaddash_config.py" get "$1"; }
DEV=$(cfg adb_serial)
DATA=$(cfg data_dir)
[ -n "$DEV" ] || { echo "no treadmill set in the config" >&2; exit 1; }
mapfile -t EXTRA < <(python3 "$APP/treaddash_config.py" wolf2tcx-args)
L="$DATA/logs"; O="$DATA/tcx"
mkdir -p "$L" "$O"
adb connect "$DEV" >/dev/null
adb -s "$DEV" shell ls /sdcard/.wolflogs/ | tr -d '\r' \
  | grep -E '^[0-9]{4}-[0-9]{2}-[0-9]{2}_logs(\.[0-9]+)?\.txt$' | while read -r f; do
  if [ "$DRY" = 1 ]; then echo "would pull /sdcard/.wolflogs/$f"; continue; fi
  adb -s "$DEV" pull "/sdcard/.wolflogs/$f" "$L/$f" >/dev/null && python3 "$APP/wolf2tcx.py" "$L/$f" -o "$O" "${EXTRA[@]}" || true
done
ls "$O"
