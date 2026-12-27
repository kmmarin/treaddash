"""Security helpers for treaddash_web.py: network allow-list, optional HTTP Basic login, a strict CSP, the plain-HTTP guard and the demo-state reader. Standard library only.
"""
import base64, hashlib, ipaddress, sys, threading, time

from treaddash_config import CFG, check_password

_CSP = ("default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; "
        "img-src 'self' data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
_auth_ok = {}                       # sha256(Authorization header) -> expiry; avoids a PBKDF2 run per request
_auth_lock = threading.Lock()


def csp():
    return _CSP


def _client_ip(h):
    ip = ipaddress.ip_address(h.client_address[0])
    if ip.version == 6 and ip.ipv4_mapped:
        ip = ip.ipv4_mapped
    return ip


def _net_ok(ip):
    for n in CFG["_networks"]:
        if n == "any" or (n == "private" and (ip.is_private or ip.is_loopback)) or (n == "loopback" and ip.is_loopback):
            return True
        if not isinstance(n, str) and ip.version == n.version and ip in n:
            return True
    return False


def _reject(h, code, msg, extra=()):
    body = msg.encode()
    h.close_connection = True                     # the request body (if any) was not read
    h.send_response(code)
    for k, v in extra:
        h.send_header(k, v)
    h.send_header("Content-Type", "text/plain; charset=utf-8")
    h.send_header("Content-Length", str(len(body)))
    h.send_header("Cache-Control", "no-store")
    h.send_header("X-Content-Type-Options", "nosniff")
    h.end_headers()
    if h.command != "HEAD":
        h.wfile.write(body)


def allowed(h, *, require_login=True):
    """True when the client may use the dashboard; otherwise the 403/401 response has been sent."""
    try:
        ip = _client_ip(h)
    except ValueError:
        _reject(h, 403, "forbidden")
        return False
    if not _net_ok(ip):
        _reject(h, 403, "forbidden")
        return False
    if not require_login or not CFG["auth_user"]:
        return True
    hdr = h.headers.get("Authorization") or ""
    key = hashlib.sha256(hdr.encode("utf-8", "replace")).hexdigest()
    now = time.time()
    with _auth_lock:
        if _auth_ok.get(key, 0) > now:
            return True
    ok = False
    if hdr.startswith("Basic ") and len(hdr) < 512:
        try:
            user, _, pw = base64.b64decode(hdr[6:], validate=True).decode("utf-8").partition(":")
            ok = user == CFG["auth_user"] and check_password(pw, CFG["auth_password_hash"])
        except (ValueError, UnicodeDecodeError):
            ok = False
    if ok:
        with _auth_lock:
            if len(_auth_ok) > 64:
                _auth_ok.clear()
            _auth_ok[key] = now + 600
        return True
    time.sleep(0.5)                               # slow down guessing
    _reject(h, 401, "login required", [("WWW-Authenticate", 'Basic realm="TreadDash", charset="UTF-8"')])
    return False


def plain_http_or_exit():
    if CFG["auth_user"]:
        sys.stderr.write("treaddash-web: dashboard login requires TLS. See docs/https.md.\n")
        raise SystemExit(2)
    if not CFG["allow_plain_http"]:
        sys.stderr.write("treaddash-web: no certificate at %s / %s and allow_plain_http is false - refusing to serve "
                         "the dashboard without TLS. See docs/https.md.\n" % (CFG["tls_cert"], CFG["tls_key"]))
        raise SystemExit(2)
    sys.stderr.write("treaddash-web: WARNING serving plain HTTP on port %d (allow_plain_http)\n" % CFG["http_port"])


def demo_reader(path, latest, lock):
    """Demo mode: serve a local JSON file as the live treadmill state (refreshed every second)."""
    import json
    while True:
        try:
            with open(path, encoding="utf-8") as f:
                line = json.dumps(json.load(f), separators=(",", ":"))
            with lock:
                latest["line"], latest["at"] = line, time.time()
        except (OSError, ValueError):
            pass
        time.sleep(1)
