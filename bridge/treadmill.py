#!/usr/bin/env python3
"""NordicTrack console workout helper - Linux port of treadmill.ps1.
  start : wake screen, restart iFit full screen, wait for its dashboard, wait (up to 20 min) for the user to start a
          workout (iFit closes itself if a workout is STARTED while split), then clock left + iFit right third.
  end   : close iFit and clock, go home (the screen stays on: Android sleep cannot be woken on this console).
  split : redo the clock-left / iFit-right-third layout without restarting anything.
Never touches belt speed or incline. Only fixed commands; nothing from outside goes into them.
"""
import fcntl, re, subprocess, sys, time
import os as _os, sys as _sys  # treaddash: shared config (treaddash_config.py next to this file)
_sys.path.insert(0, _os.path.dirname(_os.path.abspath(__file__)))
from treaddash_config import CFG, APP_DIR, wolf2tcx_args  # noqa: E402,F401

DEV = CFG["adb_serial"]
IFIT = CFG["ifit_activity"]
CLOCK = CFG["dash_activity"]  # left pane: TreadDash
LOCK = _os.path.join(CFG["data_dir"], "treadmill.lock")
WAIT_MIN = 20


def sh(cmd):
    r = subprocess.run(["adb", "-s", DEV, "shell", cmd], capture_output=True, text=True, timeout=60)
    return r.stdout


def resumed():
    return sh("dumpsys activity activities | grep mResumedActivity")


def split():
    sh(f"am start -S --windowingMode 3 -n {CLOCK}"); time.sleep(3)   # -S: a running TreadDash ignores the split otherwise
    sh(f"am start --windowingMode 4 -n {IFIT}"); time.sleep(3)
    prim = sh("dumpsys activity activities | grep mSplitScreenPrimaryStack")
    lst = sh("am stack list")
    m = re.search(r"stackId=(\d+)", prim)
    t = re.search(r"taskId=(\d+): " + re.escape(CFG["dash_package"]) + r"", lst)
    if "0 tasks" in prim and m and t:          # Android often leaves the left pane empty
        sh(f"am stack move-task {t.group(1)} {m.group(1)} true"); time.sleep(2)
    sh("am stack resize-docked-stack 0 0 1280 1080 0 0 1280 1080"); time.sleep(2)
    ok = re.search(r"com\.ifit\.standalone/\S+ bounds=\[1290,0\]\[1920,1080\]", sh("am stack list"))
    return "OK: clock left, iFit right third" if ok else "WARN: layout not as expected"


def end():
    sh("am force-stop com.ifit.standalone; am force-stop com.android.deskclock; am force-stop " + CFG["dash_package"] + "; input keyevent 3"); time.sleep(2)
    # never send keyevent 223/26: on this console Android sleep cannot be woken by touch or the console buttons
    res = "OK: closed, home screen"
    print(res, flush=True)
    return upload()


def upload():
    r = subprocess.run([_sys.executable, _os.path.join(APP_DIR, "workout_upload.py")], capture_output=True, text=True,
                       timeout=900)
    return (r.stdout + r.stderr).strip()


def start():
    sh("input keyevent 224"); time.sleep(1)          # wake
    sh("am force-stop com.ifit.standalone")
    sh(f"am start -n {IFIT}")
    for _ in range(40):
        time.sleep(1.5)
        if re.search(r"DashboardView|InWorkoutView", resumed()):
            break
    else:
        return "FAIL: iFit did not reach its dashboard in 60 s"
    print("iFit ready, waiting for a workout", flush=True)
    deadline = time.time() + WAIT_MIN * 60
    while time.time() < deadline:
        r = resumed()
        if "InWorkoutView" in r:
            time.sleep(5)
            return split()
        if "com.ifit.standalone" not in r and "DashboardView" not in r and "launcher" in r:
            pass                                       # user went home; keep waiting until deadline
        time.sleep(5)
    return f"no workout within {WAIT_MIN} min; iFit left full screen"


def watch():
    """Runs forever (treaddash-watch.service). If iFit is in a workout but the home screen is showing - iFit
    collapses the split when its workout screen enters its own full-screen mode, e.g. START pressed while split -
    put TreadDash left / iFit right back. Acts only on the home screen, so iFit full screen by choice is left alone."""
    last = 0.0
    while True:
        time.sleep(3)
        try:
            if "com.android.launcher3" not in resumed():
                continue
            if not re.search(r"topActivity=ComponentInfo\{com\.ifit\.standalone/\S*InWorkoutView\}", sh("am stack list")):
                continue
            if time.time() - last < 20:
                continue
            last = time.time()
            print(time.strftime("%F %T"), "watch: workout running behind the home screen -> split:", split(), flush=True)
        except Exception as e:                     # adb hiccup / treadmill off: keep watching
            print(time.strftime("%F %T"), "watch error:", e, flush=True)
            subprocess.run(["adb", "connect", DEV], capture_output=True, timeout=30)
            time.sleep(30)


def main():
    action = sys.argv[1] if len(sys.argv) > 1 else ""
    if action == "watch":
        subprocess.run(["adb", "connect", DEV], capture_output=True, timeout=30)
        watch()
    if action not in ("start", "end", "split", "upload"):
        print("usage: treadmill.py start|end|split|upload|watch"); return 2
    lockf = open(LOCK, "w")
    if action == "start":
        try:
            fcntl.flock(lockf, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            print("start already running"); return 0
    subprocess.run(["adb", "connect", DEV], capture_output=True, timeout=30)
    print({"start": start, "end": end, "split": split, "upload": upload}[action](), flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
