#!/usr/bin/env python3
"""TreadDash on your phone: serves what TreadDash shows on the treadmill as a live web page.

TreadDash writes /sdcard/TreadDash/state.json every second; one long-running `adb shell` loop streams it here
(one JSON line per second). GET / is the page (dark, redraws every second), GET /state.json the latest state.
Nothing from a request reaches adb or a command. For the home LAN only: never forward its ports to the internet.
"""
import json, os, re, subprocess, threading, time
import os as _os, sys as _sys  # treaddash: shared config (treaddash_config.py next to this file)
_sys.path.insert(0, _os.path.dirname(_os.path.abspath(__file__)))
from treaddash_config import CFG, APP_DIR, wolf2tcx_args  # noqa: E402,F401
import webguard  # noqa: E402  treaddash: access control, CSP, demo mode
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs
from pathlib import Path
from socket import AF_INET6

DEV = CFG["adb_serial"]
PORT = CFG["http_port"]
latest = {"line": None, "at": 0.0}
lock = threading.Lock()
TCX_DIR = _os.path.join(CFG["data_dir"], "tcx")  # written by workout_upload.py (wolf2tcx)
WORKOUT_RE = re.compile(r"^\d{4}-\d\d-\d\d_\d{4}_treadmill\.tcx$")
# Who did each workout and which are deleted. Kept apart from the TCX files (those get rebuilt from the log).
# Delete = hidden + restorable; nothing is erased.
META = _os.path.join(CFG["data_dir"], "meta.json")
USER_RE = re.compile(r"^[a-z][a-z0-9-]{0,19}$")
DEFAULT_USERS = list(CFG["users"])
DEFAULT_USER = CFG["default_user"]
ORIGIN = CFG["origin"]
meta_lock = threading.Lock()
MAX_CONNECTIONS = 64  # open connections over both listeners; more are closed at once
STREAM_STALL_S = 30   # the console loop prints a line every second; silent this long = dead connection


def load_meta():
    try:
        m = json.load(open(META, encoding="utf-8"))
    except (OSError, ValueError):
        m = {}
    m.setdefault("users", list(DEFAULT_USERS))
    m.setdefault("workouts", {})
    return m


def save_meta(m):
    with open(META + ".tmp", "w", encoding="utf-8") as f:
        json.dump(m, f, indent=1)
    os.replace(META + ".tmp", META)


EFFORT_KEYS = ["1k", "3k", "5k", "10k", "15k", "16.1k", "21.1k"]
EFFORT_M = {"1k": 1000, "3k": 3000, "5k": 5000, "10k": 10000, "15k": 15000, "16.1k": 16093.4, "21.1k": 21097.5}


def summaries(m):
    """Every workout summary (newest first) with its person and deleted flag from meta."""
    items = []
    for f in sorted(os.listdir(TCX_DIR) if os.path.isdir(TCX_DIR) else [], reverse=True):
        if f.endswith(".json") and not f.endswith(".detail.json") and WORKOUT_RE.fullmatch(f[:-5] + ".tcx"):
            try:
                d = json.load(open(os.path.join(TCX_DIR, f), encoding="utf-8"))
            except (OSError, ValueError):
                continue
            if not isinstance(d, dict) or d.get("file") != f[:-5] + ".tcx":
                continue
            if os.path.isfile(os.path.join(TCX_DIR, d["file"])) and d.get("secs", 0) >= 120:
                w = m["workouts"].get(d["file"], {})
                d["user"] = w.get("user", DEFAULT_USER)
                d["deleted"] = bool(w.get("deleted"))
                items.append(d)
    return items


def records(items, user):
    best, longest = {}, None
    for d in items:
        if d["deleted"] or (user != "all" and d["user"] != user):
            continue
        for k, t in (d.get("best") or {}).items():
            if k in EFFORT_M and isinstance(t, (int, float)) and t > 0 and (k not in best or t < best[k]["secs"]):
                best[k] = {"secs": t, "pace": round(t / (EFFORT_M[k] / 1000), 1), "date": d["start"][:10],
                           "file": d["file"], "user": d["user"]}
        if longest is None or d.get("meters", 0) > longest["meters"]:
            longest = {"meters": d.get("meters", 0), "secs": d.get("secs", 0), "date": d["start"][:10],
                       "file": d["file"], "user": d["user"]}
    return {"user": user, "best": [dict(key=k, **best[k]) for k in EFFORT_KEYS if k in best], "longest": longest}


def stall_guard(stream, beat, done):
    """Kills an adb stream that went silent (console off, Wi-Fi gone), so the blocked read in reader() ends."""
    while not done.wait(1):
        if time.monotonic() - beat[0] > STREAM_STALL_S:
            stream.kill()
            return


def reader():
    if CFG.get("demo_state_file"):  # treaddash: demo/screenshot mode, no treadmill
        return webguard.demo_reader(CFG["demo_state_file"], latest, lock)
    if not DEV:
        return
    loop = "while true; do cat /sdcard/TreadDash/state.json 2>/dev/null; echo; sleep 1; done"
    while True:
        try:
            subprocess.run(["adb", "connect", DEV], capture_output=True, timeout=30, check=True)
            with subprocess.Popen(["adb", "-s", DEV, "shell", loop], stdout=subprocess.PIPE,
                                  stderr=subprocess.DEVNULL, stdin=subprocess.DEVNULL, text=True,
                                  encoding="utf-8", errors="replace") as stream:
                beat, done = [time.monotonic()], threading.Event()
                threading.Thread(target=stall_guard, args=(stream, beat, done), daemon=True).start()
                try:
                    for line in stream.stdout:
                        beat[0] = time.monotonic()
                        line = line.strip()
                        if line.startswith("{") and line.endswith("}"):
                            try:
                                json.loads(line)
                            except ValueError:
                                continue
                            with lock:
                                if line != latest["line"]:
                                    latest["line"], latest["at"] = line, time.time()
                    stream.wait(timeout=5)
                finally:
                    done.set()
                    if stream.poll() is None:
                        stream.kill()
        except (OSError, subprocess.SubprocessError):
            pass
        time.sleep(5)


PAGE = r"""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="color-scheme" content="dark"><meta name="theme-color" content="#000000">
<meta name="apple-mobile-web-app-capable" content="yes">
<title>TreadDash</title>
<link rel="stylesheet" href="/dashboard.css">
</head><body data-default-user="__DEFAULT_USER__">
<header><b>TreadDash</b><span id="status">connecting…</span></header>
<nav id="tabs"><button data-v="live" class="on">Live</button><button data-v="hist">History</button></nav>
<div id="live">
<div id="banner"></div>
<div id="card"><div class="no"></div><div class="main"></div><div class="wait"></div>
  <div class="row"><div class="bar"><i></i></div><div class="left"></div></div>
  <div class="delta"></div><div class="next"></div><div class="sum"></div></div>
<div id="tiles"></div>
<div id="stale"></div>
</div>
<div id="hist">
  <div id="people" class="chips"></div>
  <div class="sec">This week</div>
  <div id="week" class="tot"></div>
  <div class="sec">Last 8 weeks</div>
  <div id="weeks"></div>
  <div class="sec">Records</div>
  <div id="recs"></div>
  <div class="sec">Workouts</div>
  <div id="list"></div>
  <div id="delsec"><div class="sec">Recently deleted</div><div id="dellist"></div></div>
  <div class="s note">Files are TCX. To upload: download, then strava.com/upload → choose the file.</div>
</div>
<div id="detail"></div>
<script src="/dashboard.js"></script></body></html>
"""


class H(BaseHTTPRequestHandler):
    timeout = 30  # treaddash: drop idle/slow clients
    server_version = "TreadDash"
    sys_version = ""
    def _send(self, code, body, ctype):
        data = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Strict-Transport-Security", "max-age=31536000")
        self.send_header("Content-Security-Policy", webguard.csp())
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(data)

    def do_GET(self):
        if not webguard.allowed(self):  # treaddash: network allow-list + optional login
            return
        path, _, query = self.path.partition("?")
        if path in ("/", "/index.html"):
            self._send(200, PAGE, "text/html; charset=utf-8")
        elif path == "/dashboard.js":
            self._send(200, DASHBOARD_JS, "text/javascript; charset=utf-8")
        elif path == "/dashboard.css":
            self._send(200, DASHBOARD_CSS, "text/css; charset=utf-8")
        elif path == "/history.json":
            with meta_lock:
                m = load_meta()
            items = summaries(m)
            self._send(200, json.dumps({"users": m["users"], "items": items[:400]}), "application/json; charset=utf-8")
        elif path == "/detail.json":
            name = (parse_qs(query).get("file") or [""])[0]
            base = os.path.join(TCX_DIR, name[:-4]) if WORKOUT_RE.fullmatch(name) else None
            if not base or not os.path.isfile(base + ".tcx"):            # fixed pattern: no paths, no ..
                return self._send(404, '{"error":"not found"}', "application/json")
            try:
                det = json.load(open(base + ".detail.json", encoding="utf-8"))
                summ = json.load(open(base + ".json", encoding="utf-8"))
            except (OSError, ValueError):
                return self._send(404, '{"error":"no detail"}', "application/json")
            with meta_lock:
                w = load_meta()["workouts"].get(name, {})
            summ["user"], summ["deleted"] = w.get("user", DEFAULT_USER), bool(w.get("deleted"))
            det["summary"] = summ
            self._send(200, json.dumps(det), "application/json; charset=utf-8")
        elif path == "/records.json":
            user = (parse_qs(query).get("user") or ["all"])[0]
            if user != "all" and not USER_RE.fullmatch(user):
                return self._send(404, '{"error":"not found"}', "application/json")
            with meta_lock:
                m = load_meta()
            self._send(200, json.dumps(records(summaries(m), user)), "application/json; charset=utf-8")
        elif path == "/workouts.json":
            items = []
            for f in sorted(os.listdir(TCX_DIR) if os.path.isdir(TCX_DIR) else [], reverse=True):
                if WORKOUT_RE.fullmatch(f):
                    st = os.stat(os.path.join(TCX_DIR, f))
                    items.append({"name": f, "kb": round(st.st_size / 1024)})
            self._send(200, json.dumps(items[:30]), "application/json; charset=utf-8")
        elif path.startswith("/w/"):
            name = path[3:]
            full = os.path.join(TCX_DIR, name)
            if not WORKOUT_RE.fullmatch(name) or not os.path.isfile(full):   # fixed pattern: no paths, no ..
                self._send(404, "not found", "text/plain")
                return
            data = open(full, "rb").read()
            self.send_response(200)
            self.send_header("Content-Type", "application/vnd.garmin.tcx+xml")
            self.send_header("Content-Disposition", 'attachment; filename="%s"' % name)
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(data)
        elif path == "/state.json":
            with lock:
                line, at = latest["line"], latest["at"]
            body = '{"age":%s,"state":%s}' % ("null" if not at else "%.1f" % (time.time() - at), line or "null")
            self._send(200, body, "application/json; charset=utf-8")
        else:
            self._send(404, "not found", "text/plain")

    do_HEAD = do_GET

    def do_POST(self):
        """POST /api/tag {file,user} | /api/delete {file} | /api/restore {file} | /api/user {user} (add a person).
        Only from the page itself: Origin must be the configured one and the body JSON (blocks other sites'
        forms); names and files must match fixed patterns."""
        if not webguard.allowed(self):  # treaddash: network allow-list + optional login
            return
        path = self.path.split("?", 1)[0]
        if self.headers.get("Origin") != ORIGIN or self.headers.get_content_type() != "application/json":
            self._send(403, '{"error":"forbidden"}', "application/json")
            return
        try:
            n = int(self.headers.get("Content-Length") or 0)
            body = json.loads(self.rfile.read(n).decode("utf-8")) if 0 < n <= 1024 else None
        except (ValueError, UnicodeDecodeError):
            body = None
        if not isinstance(body, dict):
            self._send(400, '{"error":"bad request"}', "application/json")
            return
        f, u = body.get("file"), body.get("user")
        with meta_lock:
            m = load_meta()
            if path == "/api/user":
                if not isinstance(u, str) or not USER_RE.fullmatch(u) or len(m["users"]) >= 20:
                    return self._send(400, '{"error":"bad name"}', "application/json")
                if u not in m["users"]:
                    m["users"].append(u)
            else:
                if not isinstance(f, str) or not WORKOUT_RE.fullmatch(f) or not os.path.isfile(os.path.join(TCX_DIR, f)):
                    return self._send(404, '{"error":"no such workout"}', "application/json")
                w = m["workouts"].setdefault(f, {})
                if path == "/api/tag":
                    if u not in m["users"]:
                        return self._send(400, '{"error":"unknown person"}', "application/json")
                    w["user"] = u
                elif path == "/api/delete":
                    w["deleted"] = True
                elif path == "/api/restore":
                    w.pop("deleted", None)
                else:
                    return self._send(404, '{"error":"not found"}', "application/json")
            save_meta(m)
        self._send(200, '{"ok":true}', "application/json")

    def log_message(self, *a):
        pass


CERT = CFG["tls_cert"]
KEY = CFG["tls_key"]


class Redirect(BaseHTTPRequestHandler):
    """port 8080: plain http -> https://<domain>/ (fixed target, nothing from the request is reflected)"""
    timeout = 30  # treaddash: drop idle/slow clients
    server_version = "TreadDash"
    sys_version = ""
    def do_GET(self):
        if not webguard.allowed(self, require_login=False):
            return
        self.send_response(301)
        self.send_header("Location", ORIGIN + "/")
        self.send_header("Content-Length", "0")
        self.end_headers()

    do_HEAD = do_GET

    def log_message(self, *a):
        pass


PAGE = PAGE.replace("__DEFAULT_USER__", DEFAULT_USER)
DASHBOARD_JS = Path(APP_DIR, "dashboard.js").read_text(encoding="utf-8")
DASHBOARD_CSS = Path(APP_DIR, "dashboard.css").read_text(encoding="utf-8")


class LimitedHTTPServer(ThreadingHTTPServer):
    """One thread per connection, but at most MAX_CONNECTIONS at a time over all listeners."""
    slots = threading.BoundedSemaphore(MAX_CONNECTIONS)

    def process_request(self, request, client_address):
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except BaseException:
            self.slots.release()
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self.slots.release()


class IPv6HTTPServer(LimitedHTTPServer):
    address_family = AF_INET6


def dashboard_server(port, handler):
    bind = CFG["bind"]
    server_class = IPv6HTTPServer if ":" in bind else LimitedHTTPServer
    return server_class((bind, port), handler)


if __name__ == "__main__":
    import os, ssl
    threading.Thread(target=reader, daemon=True).start()
    if os.path.exists(CERT) and os.path.exists(KEY):
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.minimum_version = ssl.TLSVersion.TLSv1_2
        ctx.load_cert_chain(CERT, KEY)
        httpd = dashboard_server(CFG["https_port"], H)
        # handshake in the connection's own thread (with its timeout), so a silent client cannot block accept()
        httpd.socket = ctx.wrap_socket(httpd.socket, server_side=True, do_handshake_on_connect=False)
        threading.Thread(target=dashboard_server(PORT, Redirect).serve_forever, daemon=True).start()
        httpd.serve_forever()
    else:                                    # no certificate yet: plain http on 8080
        webguard.plain_http_or_exit()
        dashboard_server(PORT, H).serve_forever()
