#!/bin/bash
# TreadDash bridge installer for Debian/Ubuntu (bare metal, VM or LXC container). Idempotent: re-run to upgrade.
#
#   sudo ./bridge/install-bridge.sh [options]
#
# Options (anything not given is asked for interactively, unless --yes):
#   --treadmill HOST[:PORT]   console address for adb (port defaults to 5555)
#   --domain NAME             name phones use for the dashboard (must match the certificate)
#   --bind IP                 address the dashboard listens on (default: this host's LAN address)
#   --instance NAME          use separate account, directories and systemd units (default: treaddash)
#   --users a,b               people workouts can be tagged with (default: runner1)
#   --tz ZONE                 console time zone, e.g. Europe/Berlin (default: this host's)
#   --weight KG               calorie fallback when the console log has no weight
#   --with-alexa              also install fauxmo (emulated smart plugs: "Alexa, turn on Workout")
#   --no-timer                do not enable the nightly log pull/convert timer
#   --force-config            overwrite an existing /etc/treaddash/config.json
#   --yes                     non-interactive: use defaults for anything not given
#   --dry-run                 print what would be done, change nothing
#   -h, --help                this help
#
# What it does: installs python3 + adb, creates the system user "treaddash" (no login shell), copies the code to
# /opt/treaddash (root-owned, read-only for the service), writes /etc/treaddash/config.json (root:treaddash 0640),
# creates /var/lib/treaddash and /var/log/treaddash, installs hardened systemd units and starts them.
# It never touches the treadmill except "adb connect" (you then accept the bridge's key on the console once).
set -euo pipefail

SVC=treaddash
HERE=$(cd "$(dirname "$0")" && pwd); ROOT=$(cd "$HERE/.." && pwd)
TREADMILL=""; DOMAIN=""; BIND=""; USERS=""; TZ_=""; WEIGHT=""; ALEXA=0; TIMER=1; FORCE=0; YES=0; DRY=0

usage() { sed -n '2,24p' "$0" | sed 's/^# \{0,1\}//'; }
die() { echo "error: $*" >&2; exit 1; }
run() { if [ "$DRY" = 1 ]; then printf '+'; printf ' %q' "$@"; printf '\n'; else "$@"; fi; }

while [ $# -gt 0 ]; do
  case "$1" in
    --treadmill) TREADMILL=${2:?}; shift 2 ;;
    --domain) DOMAIN=${2:?}; shift 2 ;;
    --bind) BIND=${2:?}; shift 2 ;;
    --instance) SVC=${2:?}; shift 2 ;;
    --users) USERS=${2:?}; shift 2 ;;
    --tz) TZ_=${2:?}; shift 2 ;;
    --weight) WEIGHT=${2:?}; shift 2 ;;
    --with-alexa) ALEXA=1; shift ;;
    --no-timer) TIMER=0; shift ;;
    --force-config) FORCE=1; shift ;;
    --yes|-y) YES=1; shift ;;
    --dry-run|-n) DRY=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) die "unknown option $1 (see --help)" ;;
  esac
done

[[ "$SVC" =~ ^treaddash(-[a-z0-9]{1,12})?$ ]] || die "--instance must be treaddash or treaddash- followed by up to 12 lowercase letters or digits"
PREFIX=/opt/$SVC; ETC=/etc/$SVC; DATA=/var/lib/$SVC; LOGS=/var/log/$SVC

[ "$DRY" = 1 ] || [ "$(id -u)" = 0 ] || die "run as root (sudo), or use --dry-run"
[ -f "$HERE/treaddash_web.py" ] && [ -f "$ROOT/converter/wolf2tcx.py" ] || die "run from a checkout of the repository"

ask() {  # ask VAR "question" default
  local __v=$1 __q=$2 __d=$3 __a
  if [ -n "${!__v}" ]; then return; fi
  if [ "$YES" = 1 ] || [ ! -t 0 ]; then printf -v "$__v" '%s' "$__d"; return; fi
  read -r -p "$__q [$__d]: " __a
  printf -v "$__v" '%s' "${__a:-$__d}"
}

# only asks the routing table for this host's LAN address (192.0.2.1 is a documentation address, nothing is sent)
LANIP=$(ip -4 route get 192.0.2.1 2>/dev/null | sed -n 's/.* src \([0-9.]*\).*/\1/p' | head -1 || true)
CONFIG_EXISTS=0; [ -f "$ETC/config.json" ] && CONFIG_EXISTS=1
if [ "$CONFIG_EXISTS" = 0 ] || [ "$FORCE" = 1 ]; then
  ask TREADMILL "Treadmill console address (host or IP, adb port 5555)" ""
  ask DOMAIN "Dashboard host name (must match your certificate)" "$(hostname -f 2>/dev/null || hostname)"
  ask BIND "Listen address" "${LANIP:-127.0.0.1}"
  ask USERS "People (comma separated, lowercase)" "runner1"
  ask TZ_ "Console time zone (IANA, empty = this host's)" "$(cat /etc/timezone 2>/dev/null || true)"
  ask WEIGHT "Body weight in kg for calorie estimates (empty = from the console log / 75)" ""
fi

echo "== packages"
PKGS="python3 adb ca-certificates"
[ "$ALEXA" = 1 ] && PKGS="$PKGS python3-venv"
if ! dpkg -s $PKGS >/dev/null 2>&1; then
  run apt-get update
  # shellcheck disable=SC2086
  run apt-get install -y --no-install-recommends $PKGS || run apt-get install -y --no-install-recommends python3 android-tools-adb ca-certificates
fi

echo "== service user and directories"
if ! id -u "$SVC" >/dev/null 2>&1; then
  run useradd --system --user-group --home-dir "$DATA" --no-create-home --shell /usr/sbin/nologin "$SVC"
fi
run install -d -m 0755 -o root -g root "$PREFIX"
run install -d -m 0750 -o root -g "$SVC" "$ETC" "$ETC/certs"
run install -d -m 0750 -o "$SVC" -g "$SVC" "$DATA" "$DATA/tcx" "$DATA/logs" "$LOGS"

echo "== code -> $PREFIX"
for f in dashboard.js dashboard.css treaddash_web.py webguard.py treaddash_config.py treadmill.py workout_upload.py workout_plugin.py \
         dropbox_setup.py backfill.sh certbot-deploy-hook.sh; do
  run install -m 0644 -o root -g root "$HERE/$f" "$PREFIX/$f"
done
run install -m 0644 -o root -g root "$ROOT/converter/wolf2tcx.py" "$PREFIX/wolf2tcx.py"
run chmod 0755 "$PREFIX/backfill.sh" "$PREFIX/certbot-deploy-hook.sh" "$PREFIX/treadmill.py" "$PREFIX/workout_upload.py" "$PREFIX/wolf2tcx.py"

echo "== config"
if [ "$CONFIG_EXISTS" = 0 ] || [ "$FORCE" = 1 ]; then
  ARGS=(--treadmill "$TREADMILL" --domain "$DOMAIN" --bind "$BIND" --users "$USERS"
        --data-dir "$DATA" --log-dir "$LOGS" --dropbox-config "$ETC/dropbox.json"
        --tls-cert "$ETC/certs/fullchain.pem" --tls-key "$ETC/certs/privkey.pem")
  [ -n "$TZ_" ] && ARGS+=(--tz "$TZ_")
  [ -n "$WEIGHT" ] && ARGS+=(--weight-kg "$WEIGHT")
  run python3 "$HERE/treaddash_config.py" write "$ETC/config.json" "${ARGS[@]}"
  run chown root:"$SVC" "$ETC/config.json"
  run chmod 0640 "$ETC/config.json"
else
  echo "keeping existing $ETC/config.json (use --force-config to rewrite)"
fi
if [ "$DRY" = 0 ]; then TREADDASH_CONFIG="$ETC/config.json" python3 "$PREFIX/treaddash_config.py" check >/dev/null; fi

echo "== systemd units"
UNITS="treaddash-adb.service treaddash-web.service treaddash-watch.service treaddash-upload.service treaddash-upload.timer"
[ "$ALEXA" = 1 ] && UNITS="$UNITS treaddash-alexa.service"
for u in $UNITS; do
  dest="/etc/systemd/system/$SVC-${u#treaddash-}"
  if [ "$SVC" = treaddash ] || [ "$DRY" = 1 ]; then
    run install -m 0644 -o root -g root "$HERE/systemd/$u" "$dest"
  else
    tmp=$(mktemp)
    trap 'rm -f -- "$tmp"' EXIT
    sed -E -e "s/treaddash-/$SVC-/g" -e "s@/treaddash(/|[[:space:]]|$)@/$SVC\1@g" \
        -e "s/=treaddash$/=$SVC/" "$HERE/systemd/$u" > "$tmp"
    install -m 0644 -o root -g root "$tmp" "$dest"
    rm -f -- "$tmp"
    trap - EXIT
  fi
done

if [ "$ALEXA" = 1 ]; then
  echo "== Alexa (fauxmo)"
  [ -x "$PREFIX/venv/bin/fauxmo" ] || { run python3 -m venv "$PREFIX/venv"; run "$PREFIX/venv/bin/pip" install --upgrade "fauxmo${FAUXMO_VERSION:+==$FAUXMO_VERSION}"; }
  if [ ! -f "$ETC/fauxmo.json" ] || [ "$FORCE" = 1 ]; then
    FIP=${BIND:-$(TREADDASH_CONFIG="$ETC/config.json" python3 "$PREFIX/treaddash_config.py" get bind 2>/dev/null || echo "$LANIP")}
    if [ "$DRY" = 1 ]; then echo "+ write $ETC/fauxmo.json (ip $FIP)"; else
      python3 - "$ETC/fauxmo.json" "$FIP" "$PREFIX/workout_plugin.py" <<'PY'
import ipaddress, json, os, sys
out, ip, plugin = sys.argv[1], sys.argv[2], sys.argv[3]
ipaddress.ip_address(ip)
cfg = {"FAUXMO": {"ip_address": ip},
       "PLUGINS": {"WorkoutPlugin": {"path": plugin, "DEVICES": [
           {"name": "Workout", "port": 80, "on_cmd": "start", "off_cmd": "end"},
           {"name": "Treadmill layout", "port": 49917, "on_cmd": "split", "off_cmd": ""},
           {"name": "Workout upload", "port": 49918, "on_cmd": "upload", "off_cmd": ""}]}}}
fd = os.open(out, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o640)
with os.fdopen(fd, "w") as f:
    json.dump(cfg, f, indent=2)
PY
      chown root:"$SVC" "$ETC/fauxmo.json"
    fi
  fi
fi

echo "== start"
run systemctl daemon-reload
run systemctl enable --now "$SVC-adb.service" "$SVC-watch.service"
run systemctl enable "$SVC-web.service"
if [ "$DRY" = 1 ]; then
  run systemctl restart "$SVC-web.service"
else
  config_get() { TREADDASH_CONFIG="$ETC/config.json" python3 "$PREFIX/treaddash_config.py" get "$1"; }
  if [ -f "$(config_get tls_cert)" ] && [ -f "$(config_get tls_key)" ]; then
    run systemctl restart "$SVC-web.service"
  elif [ "$(config_get allow_plain_http)" = True ] && [ -z "$(config_get auth_user)" ]; then
    run systemctl restart "$SVC-web.service"
  else
    echo "Dashboard enabled. Install the TLS certificate and then start $SVC-web.service."
  fi
fi
[ "$TIMER" = 1 ] && run systemctl enable --now "$SVC-upload.timer"
[ "$ALEXA" = 1 ] && run systemctl enable --now "$SVC-alexa.service"
run systemctl restart "$SVC-watch.service"

T=$(TREADDASH_CONFIG="$ETC/config.json" python3 "$PREFIX/treaddash_config.py" get adb_serial 2>/dev/null || echo "$TREADMILL")
cat <<EOF

Done. Next steps:
  1. Accept this bridge's adb key on the console once:
       sudo -u $SVC HOME=$DATA adb connect $T     (tap "Allow" on the treadmill screen)
  2. Put a certificate in $ETC/certs/ (fullchain.pem + privkey.pem, group $SVC, mode 0640) - see docs/https.md,
     then: sudo systemctl restart $SVC-web
  3. Import older workouts:  sudo -u $SVC HOME=$DATA TREADDASH_CONFIG=$ETC/config.json $PREFIX/backfill.sh
  4. Open https://<your domain>/ on your phone.
Keep the bridge on your home network: do not forward its ports to the internet.
Status: systemctl status '$SVC-*'   Logs: journalctl -u $SVC-web -e
EOF
