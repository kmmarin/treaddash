#!/usr/bin/env python3
"""Treadmill workout -> TCX -> Dropbox Apps/HealthFitExporter (HealthFit imports it and uploads to Strava).

1. adb pull today's iFit console log /sdcard/.wolflogs/<date>_logs.txt from the treadmill.
2. wolf2tcx.py turns every workout in it into /var/lib/treaddash/tcx/<date>_<HHMM>_treadmill.tcx.
3. Each TCX not yet in /var/lib/treaddash/uploaded.txt is uploaded to Dropbox, if /etc/treaddash/dropbox.json exists:
     {"app_key": "...", "app_secret": "...", "refresh_token": "..."}   (chmod 600; created by the user)
   Without that file the TCX files just stay in /var/lib/treaddash/tcx.
Only fixed paths and the Dropbox API; nothing from Alexa goes into any command.
"""
import datetime, json, os, subprocess, sys, urllib.parse, urllib.request
import os as _os, sys as _sys  # treaddash: shared config (treaddash_config.py next to this file)
_sys.path.insert(0, _os.path.dirname(_os.path.abspath(__file__)))
from treaddash_config import CFG, APP_DIR, wolf2tcx_args  # noqa: E402,F401

DEV = CFG["adb_serial"]
BASE = CFG["data_dir"]
CONF = CFG["dropbox_config"]
DEST = "/Apps/HealthFitExporter"
DONE = os.path.join(BASE, "uploaded.txt")


def token(c):
    data = urllib.parse.urlencode({"grant_type": "refresh_token", "refresh_token": c["refresh_token"],
                                   "client_id": c["app_key"], "client_secret": c["app_secret"]}).encode()
    with urllib.request.urlopen("https://api.dropboxapi.com/oauth2/token", data, timeout=30) as r:
        return json.load(r)["access_token"]


def upload(tok, path):
    arg = json.dumps({"path": "%s/%s" % (DEST, os.path.basename(path)), "mode": "add", "autorename": False,
                      "mute": False})
    req = urllib.request.Request("https://content.dropboxapi.com/2/files/upload", open(path, "rb").read(),
                                 {"Authorization": "Bearer " + tok, "Dropbox-API-Arg": arg,
                                  "Content-Type": "application/octet-stream"})
    with urllib.request.urlopen(req, timeout=120) as r:
        return json.load(r).get("path_display")


def main():
    from zoneinfo import ZoneInfo                        # the bridge may run on UTC; the console log uses local days
    day = sys.argv[1] if len(sys.argv) > 1 else datetime.datetime.now(ZoneInfo(CFG["tz"]) if CFG["tz"] else None).date().isoformat()
    datetime.date.fromisoformat(day)                     # only a real date goes into the path
    os.makedirs(os.path.join(BASE, "logs"), exist_ok=True)
    log = os.path.join(BASE, "logs", "%s_logs.txt" % day)
    subprocess.run(["adb", "connect", DEV], capture_output=True, timeout=30)
    r = subprocess.run(["adb", "-s", DEV, "pull", "/sdcard/.wolflogs/%s_logs.txt" % day, log],
                       capture_output=True, text=True, timeout=300)
    if r.returncode != 0:
        print("upload: could not pull the %s log: %s" % (day, (r.stderr or r.stdout).strip()[:200]))
        return 1
    r = subprocess.run([_sys.executable, _os.path.join(APP_DIR, "wolf2tcx.py"), log, "-o", os.path.join(BASE, "tcx")] + wolf2tcx_args(),
                       capture_output=True, text=True, timeout=300)
    print(r.stdout.strip() or r.stderr.strip()[:300])
    done = set(open(DONE).read().split()) if os.path.exists(DONE) else set()
    new = [os.path.join(BASE, "tcx", f) for f in sorted(os.listdir(os.path.join(BASE, "tcx")))
           if f.startswith(day) and f.endswith(".tcx") and f not in done]
    if not new:
        print("upload: nothing new for %s" % day)
        return 0
    if not os.path.exists(CONF):
        print("upload: %d TCX ready in %s/tcx; no %s yet, so not uploaded" % (len(new), BASE, CONF))
        return 0
    tok = token(json.load(open(CONF)))
    for p in new:
        print("upload: %s -> %s" % (os.path.basename(p), upload(tok, p)))
        with open(DONE, "a") as f:
            f.write(os.path.basename(p) + "\n")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as e:
        print("upload error: %r" % (e,))
        sys.exit(1)
