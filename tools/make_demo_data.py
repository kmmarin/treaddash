#!/usr/bin/env python3
"""Build a self-contained DEMO of the phone dashboard from synthetic data (no treadmill, no real data).

    python tools/make_demo_data.py DIR          # writes DIR/config.json, DIR/data/..., DIR/state.json
    TREADDASH_CONFIG=DIR/config.json python bridge/treaddash_web.py
    -> http://127.0.0.1:18765/   (plain HTTP on loopback only, demo mode)

Workouts for two people (runner1, runner2) over the last five weeks, made by tools/gen_sample_log.py and
converter/wolf2tcx.py; the live view shows a fixed sample state.json like the one the app writes.
"""
import datetime, json, os, subprocess, sys, tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "tools"))
import gen_sample_log  # noqa: E402

# (days ago, start, plan, seed, person)
SESSIONS = [(1, "06:10", "intervals", 3, "runner1"), (2, "18:30", "walk", 4, "runner2"), (3, "06:05", "easy", 5, "runner1"),
            (5, "07:00", "tempo", 6, "runner1"), (6, "19:10", "easy", 7, "runner2"), (8, "06:00", "long", 8, "runner1"),
            (10, "06:20", "intervals", 9, "runner1"), (12, "18:45", "tempo", 10, "runner2"), (15, "06:00", "easy", 11, "runner1"),
            (17, "06:15", "long", 12, "runner1"), (20, "19:00", "walk", 13, "runner2"), (22, "06:10", "tempo", 14, "runner1"),
            (26, "06:00", "intervals", 15, "runner1"), (29, "07:30", "long", 16, "runner1"), (33, "18:00", "easy", 17, "runner2")]

STATE = {
    "status": "Live · today's log", "banner": None, "bannerColor": "#000000",
    "card": {"title": "Sample intervals", "stepNo": "Step 5 of 12", "main": "Run 90 s at 15.0 km/h — 4:00/km",
             "waiting": None, "left": "0:52 left", "delta": "Now 15.0 km/h · on target", "deltaColor": "#4CD964",
             "kindColor": "#FF9F43", "next": "Next: Recover 90 s @ 10.0 km/h", "progress": 0.42, "done": False},
    "tiles": [
        {"label": "Distance", "value": "4.62", "unit": "km", "sub": "", "color": "#F2F2F2"},
        {"label": "Pace", "value": "4:00", "unit": "/km", "sub": "", "color": "#F2F2F2"},
        {"label": "Time", "value": "24:38", "unit": "", "sub": "1 pause", "color": "#F2F2F2"},
        {"label": "Speed", "value": "15.0", "unit": "km/h", "sub": "max 15.0", "color": "#F2F2F2"},
        {"label": "Heart rate", "value": "152", "unit": "bpm", "sub": "avg 131 · max 154", "color": "#4CD964"},
        {"label": "HR zone", "value": "Z3", "unit": "", "sub": "82% of max 185", "color": "#4CD964"},
        {"label": "Incline", "value": "1.0", "unit": "%", "sub": "", "color": "#F2F2F2"},
        {"label": "Climb", "value": "46", "unit": "m", "sub": "", "color": "#F2F2F2"},
        {"label": "Km splits", "value": "", "unit": "", "sub": "", "color": "#F2F2F2",
         "lines": ["1 6:12", "2 5:02", "3 5:00", "4 4:41"], "best": 3},
        {"label": "Calories", "value": "348", "unit": "kcal", "sub": "est. · 70 kg", "color": "#F2F2F2"},
        {"label": "Goal 10 km", "value": "52:40", "unit": "", "sub": "at 5:20/km · 28:02 to go", "color": "#F2F2F2"},
        {"label": "Avg pace", "value": "5:20", "unit": "/km", "sub": "avg 11.3 km/h", "color": "#F2F2F2"},
    ],
}


def main():
    if len(sys.argv) != 2:
        print(__doc__)
        return 2
    out = os.path.abspath(sys.argv[1])
    data, tcx = os.path.join(out, "data"), os.path.join(out, "data", "tcx")
    os.makedirs(tcx, exist_ok=True)
    os.makedirs(os.path.join(out, "logs"), exist_ok=True)
    today = datetime.date.today()
    meta = {"users": ["runner1", "runner2"], "workouts": {}}
    with tempfile.TemporaryDirectory() as tmp:
        for ago, start, plan, seed, who in SESSIONS:
            day = today - datetime.timedelta(days=ago)
            text, _ = gen_sample_log.generate(day, datetime.datetime.strptime(start, "%H:%M").time(), plan, seed,
                                              62.0 if who == "runner2" else 70.0)
            log = os.path.join(tmp, "%s_logs.txt" % day.isoformat())
            with open(log, "w", encoding="utf-8", newline="\n") as f:
                f.write(text)
            r = subprocess.run([sys.executable, "-I", os.path.join(ROOT, "converter", "wolf2tcx.py"), log, "-o", tcx,
                                "--tz", "UTC"], capture_output=True, text=True, check=True)
            name = os.path.basename(r.stdout.split()[0])
            meta["workouts"][name] = {"user": who}
    with open(os.path.join(data, "meta.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, indent=1)
    with open(os.path.join(out, "state.json"), "w", encoding="utf-8") as f:
        json.dump(STATE, f, ensure_ascii=False, indent=1)
    cfg = {"_comment": "demo only", "domain": "localhost", "bind": "127.0.0.1", "http_port": 18765,
           "allow_plain_http": True, "allowed_networks": ["loopback"], "users": ["runner1", "runner2"],
           "data_dir": data, "log_dir": os.path.join(out, "logs"),
           "tls_cert": os.path.join(out, "no-cert.pem"), "tls_key": os.path.join(out, "no-key.pem"),
           "dropbox_config": os.path.join(out, "no-dropbox.json"), "demo_state_file": os.path.join(out, "state.json")}
    with open(os.path.join(out, "config.json"), "w", encoding="utf-8") as f:
        json.dump(cfg, f, indent=2)
    print("demo ready: TREADDASH_CONFIG=%s python bridge/treaddash_web.py  ->  http://127.0.0.1:18765/"
          % os.path.join(out, "config.json"))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
