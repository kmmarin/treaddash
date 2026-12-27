"""Test package setup: a throw-away data dir with synthetic workouts and a config pointing at it.

Runs before any bridge module is imported (they read the config at import time).
  python -m unittest discover -s tests -t .
"""
import atexit, json, os, shutil, subprocess, sys, tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BRIDGE = os.path.join(ROOT, "bridge")
CONVERTER = os.path.join(ROOT, "converter", "wolf2tcx.py")
SAMPLES = os.path.join(ROOT, "samples")
TMP = tempfile.mkdtemp(prefix="treaddash-test-")
atexit.register(shutil.rmtree, TMP, True)

DATA = os.path.join(TMP, "data")
os.makedirs(os.path.join(DATA, "tcx"))
os.makedirs(os.path.join(TMP, "logs"))
CONFIG = {
    "treadmill": "",
    "domain": "localhost",
    "bind": "127.0.0.1",
    "allowed_networks": ["loopback"],
    "users": ["runner1", "runner2"],
    "data_dir": DATA,
    "log_dir": os.path.join(TMP, "logs"),
    "tls_cert": os.path.join(TMP, "none.pem"),
    "tls_key": os.path.join(TMP, "none.key"),
    "dropbox_config": os.path.join(TMP, "dropbox.json"),
    "demo_state_file": os.path.join(TMP, "state.json"),
}
with open(os.path.join(TMP, "config.json"), "w", encoding="utf-8") as f:
    json.dump(CONFIG, f)
os.environ["TREADDASH_CONFIG"] = os.path.join(TMP, "config.json")

SAMPLE_LOG = sorted(x for x in os.listdir(SAMPLES) if x.endswith("_logs.txt"))[0]
subprocess.run([sys.executable, "-I", CONVERTER, os.path.join(SAMPLES, SAMPLE_LOG), "-o", os.path.join(DATA, "tcx")],
               check=True, capture_output=True)
if BRIDGE not in sys.path:
    sys.path.insert(0, BRIDGE)


def expect():
    out = {}
    with open(os.path.join(SAMPLES, SAMPLE_LOG.replace("_logs.txt", "_expect.properties")), encoding="utf-8") as f:
        for line in f:
            if "=" in line and not line.startswith("#"):
                k, v = line.strip().split("=", 1)
                out[k] = v
    return out
