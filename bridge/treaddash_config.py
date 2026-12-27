#!/usr/bin/env python3
"""Site configuration for the TreadDash bridge (all site-specific values live here, nothing is hard-coded).

Reads JSON from $TREADDASH_CONFIG or /etc/treaddash/config.json (see config.example.json). Every value that can
reach an adb shell command or an HTTP header is validated against a strict pattern when the file is loaded, so
the rest of the code can use CFG[...] as trusted constants.

CLI (used by install-bridge.sh and backfill.sh):
  treaddash_config.py check                    validate and print the effective config (no secrets)
  treaddash_config.py get KEY                  print one value
  treaddash_config.py wolf2tcx-args            print the extra wolf2tcx.py arguments, one per line
  treaddash_config.py hash-password            read a password (twice, hidden) and print a pbkdf2 hash
  treaddash_config.py write OUT [--key value]  write a new config file (values validated), mode 0640
"""
import hashlib, ipaddress, json, os, re, secrets, sys

APP_DIR = os.path.dirname(os.path.abspath(__file__))
CONFIG_PATH = os.environ.get("TREADDASH_CONFIG", "/etc/treaddash/config.json")

USER_RE = re.compile(r"^[a-z][a-z0-9-]{0,19}$")              # same rule as the web page's people tags
SERIAL_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9.-]{0,252}(:\d{1,5})?$")   # host or IP, optional :port
PKG_RE = re.compile(r"^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$")
COMPONENT_RE = re.compile(r"^[A-Za-z][A-Za-z0-9_.]*/[A-Za-z0-9_.$]+$")
DOMAIN_RE = re.compile(r"^(?=.{1,253}$)([A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?\.)*[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?$")
TZ_RE = re.compile(r"^([A-Za-z_]+(/[A-Za-z0-9_+-]+){0,2}|UTC)?$")
PBKDF2_RE = re.compile(r"^pbkdf2_sha256\$(\d{5,7})\$([0-9a-f]{32})\$([0-9a-f]{64})$")

DEFAULTS = {
    "treadmill": "",                       # console address for adb, e.g. "192.0.2.50:5555" (required for live data)
    "domain": "localhost",                 # name the phones use; must match the certificate
    "tls_cert": "/etc/treaddash/certs/fullchain.pem",
    "tls_key": "/etc/treaddash/certs/privkey.pem",
    "bind": "127.0.0.1",                   # secure default: local only. Set the bridge's LAN address to serve phones.
    "https_port": 443,
    "http_port": 8080,                     # plain-HTTP redirect to https (or the page itself if allow_plain_http)
    "allow_plain_http": False,             # serve the page without TLS when no certificate exists (not recommended)
    "allowed_networks": ["private"],       # "private", "loopback", "any" or CIDRs; everyone else gets 403
    "auth_user": "",                       # optional HTTP Basic login for the dashboard
    "auth_password_hash": "",              # from: treaddash_config.py hash-password
    "users": ["runner1"],                  # people workouts can be tagged with
    "default_user": "",                    # defaults to the first of users
    "data_dir": "/var/lib/treaddash",      # tcx/, logs/, meta.json, uploaded.txt
    "log_dir": "/var/log/treaddash",
    "tz": "",                              # console time zone (IANA), "" = this machine's zone
    "weight_kg": None,                     # calorie fallback when the console log has no weight line
    "dropbox_config": "/etc/treaddash/dropbox.json",
    "dash_package": "io.github.kmmarin.treaddash", # Android application id of the installed TreadDash APK
    "ifit_activity": "com.ifit.standalone/crc648e51133e922cfbf3.PermissionsActivity",
    "demo_state_file": "",                 # serve this JSON file as the live state instead of adb (demo/screenshots)
}


class ConfigError(ValueError):
    pass


def _need(ok, msg):
    if not ok:
        raise ConfigError(msg)


def validate(raw):
    c = dict(DEFAULTS)
    unknown = [k for k in raw if k not in DEFAULTS and not k.startswith("_")]
    _need(not unknown, "unknown config key(s): %s" % ", ".join(unknown))
    c.update({k: v for k, v in raw.items() if not k.startswith("_")})
    _need(isinstance(c["treadmill"], str) and (c["treadmill"] == "" or SERIAL_RE.match(c["treadmill"])),
          "treadmill must be host or host:port")
    c["adb_serial"] = c["treadmill"] if ":" in c["treadmill"] or not c["treadmill"] else c["treadmill"] + ":5555"
    _need(isinstance(c["domain"], str) and DOMAIN_RE.match(c["domain"]), "domain is not a valid host name")
    for k in ("https_port", "http_port"):
        _need(isinstance(c[k], int) and 1 <= c[k] <= 65535, k + " must be 1..65535")
    try:
        ipaddress.ip_address(c["bind"])
    except ValueError:
        raise ConfigError("bind must be an IP address (e.g. the bridge's LAN address, 127.0.0.1 or 0.0.0.0)")
    for k in ("tls_cert", "tls_key", "data_dir", "log_dir", "dropbox_config"):
        _need(isinstance(c[k], str) and (c[k].startswith("/") or os.path.isabs(c[k])) and "\n" not in c[k], k + " must be an absolute path")
    _need(isinstance(c["demo_state_file"], str), "demo_state_file must be a path or empty")
    nets = c["allowed_networks"]
    _need(isinstance(nets, list) and nets, "allowed_networks must be a non-empty list")
    parsed = []
    for n in nets:
        if n in ("private", "loopback", "any"):
            parsed.append(n)
        else:
            try:
                parsed.append(ipaddress.ip_network(n, strict=False))
            except (ValueError, TypeError):
                raise ConfigError("allowed_networks: bad entry %r" % (n,))
    c["_networks"] = parsed
    _need(isinstance(c["users"], list) and 1 <= len(c["users"]) <= 20 and all(isinstance(u, str) and USER_RE.match(u)
          for u in c["users"]), "users: 1-20 names of lowercase letters, digits and '-' (start with a letter)")
    c["default_user"] = c["default_user"] or c["users"][0]
    _need(c["default_user"] in c["users"], "default_user must be one of users")
    _need(isinstance(c["tz"], str) and TZ_RE.match(c["tz"]), "tz must be an IANA zone like Europe/Berlin, or empty")
    w = c["weight_kg"]
    _need(w is None or (isinstance(w, (int, float)) and 25 <= w <= 300), "weight_kg must be 25..300 or null")
    _need(isinstance(c["dash_package"], str) and PKG_RE.match(c["dash_package"]), "dash_package is not a package name")
    c["dash_activity"] = c["dash_package"] + "/io.github.kmmarin.treaddash.Main"
    _need(isinstance(c["ifit_activity"], str) and COMPONENT_RE.match(c["ifit_activity"]), "ifit_activity is not pkg/Class")
    _need(isinstance(c["auth_user"], str) and (c["auth_user"] == "" or re.match(r"^[A-Za-z0-9._-]{1,32}$", c["auth_user"])),
          "auth_user: 1-32 letters, digits, . _ -")
    _need(c["auth_user"] == "" or PBKDF2_RE.match(c["auth_password_hash"] or ""),
          "auth_user is set but auth_password_hash is missing or not a pbkdf2_sha256 hash")
    c["origin"] = "https://" + c["domain"] + ("" if c["https_port"] == 443 else ":%d" % c["https_port"])
    _need(isinstance(c["allow_plain_http"], bool), "allow_plain_http must be true/false")
    ip = ipaddress.ip_address(c["bind"])
    if (c["demo_state_file"] and c["allow_plain_http"] and ip.is_loopback
            and not (os.path.exists(c["tls_cert"]) and os.path.exists(c["tls_key"]))):
        # local demo over plain HTTP: the page's Origin is the loopback address itself
        c["origin"] = "http://%s:%d" % ("[%s]" % ip if ip.version == 6 else ip, c["http_port"])
    return c


def load(path=CONFIG_PATH):
    try:
        with open(path, encoding="utf-8") as f:
            raw = json.load(f)
    except FileNotFoundError:
        sys.stderr.write("treaddash: %s not found, using defaults (local only, no treadmill)\n" % path)
        raw = {}
    _need(isinstance(raw, dict), "config must be a JSON object")
    return validate(raw)


def wolf2tcx_args(c=None):
    c = c or CFG
    a = []
    if c["tz"]:
        a += ["--tz", c["tz"]]
    if c["weight_kg"]:
        a += ["--weight-kg", "%g" % c["weight_kg"]]
    return a


def hash_password(pw, iterations=310000):
    salt = secrets.token_hex(16)
    dk = hashlib.pbkdf2_hmac("sha256", pw.encode("utf-8"), bytes.fromhex(salt), iterations).hex()
    return "pbkdf2_sha256$%d$%s$%s" % (iterations, salt, dk)


def check_password(pw, stored):
    m = PBKDF2_RE.match(stored or "")
    if not m:
        return False
    dk = hashlib.pbkdf2_hmac("sha256", pw.encode("utf-8"), bytes.fromhex(m.group(2)), int(m.group(1))).hex()
    return secrets.compare_digest(dk, m.group(3))


def public_view(c):
    return {k: v for k, v in c.items() if not k.startswith("_") and k != "auth_password_hash"}


def _cli(argv):
    if not argv or argv[0] in ("-h", "--help"):
        print(__doc__)
        return 0
    cmd = argv[0]
    if cmd == "hash-password":
        import getpass
        a, b = getpass.getpass("Password: "), getpass.getpass("Again: ")
        if a != b or len(a) < 10:
            sys.stderr.write("passwords differ or shorter than 10 characters\n")
            return 1
        print(hash_password(a))
        return 0
    if cmd == "write":
        if len(argv) < 2:
            sys.stderr.write("usage: write OUT [--key value]...\n")
            return 2
        out, raw, rest = argv[1], {}, argv[2:]
        while rest:
            k = rest.pop(0)
            if not k.startswith("--") or not rest:
                sys.stderr.write("bad argument %r\n" % k)
                return 2
            key, val = k[2:].replace("-", "_"), rest.pop(0)
            if key not in DEFAULTS:
                sys.stderr.write("unknown key %s\n" % key)
                return 2
            d = DEFAULTS[key]
            if isinstance(d, bool):
                val = val.lower() in ("1", "true", "yes", "on")
            elif isinstance(d, int):
                val = int(val)
            elif isinstance(d, list):
                val = [x.strip() for x in val.split(",") if x.strip()]
            elif key == "weight_kg":
                val = float(val) if val else None
            raw[key] = val
        validate(raw)                                   # refuse to write a bad file
        fd = os.open(out + ".tmp", os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o640)
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(raw, f, indent=2)
            f.write("\n")
        os.replace(out + ".tmp", out)
        print("wrote " + out)
        return 0
    c = load()
    if cmd == "check":
        print(json.dumps(public_view(c), indent=2, default=str))
        return 0
    if cmd == "get" and len(argv) == 2:
        v = c.get(argv[1])
        print("" if v is None else (",".join(v) if isinstance(v, list) else v))
        return 0
    if cmd == "wolf2tcx-args":
        print("\n".join(wolf2tcx_args(c)))
        return 0
    sys.stderr.write("unknown command\n")
    return 2


if __name__ == "__main__":
    try:
        sys.exit(_cli(sys.argv[1:]))
    except ConfigError as e:
        sys.stderr.write("config error: %s\n" % e)
        sys.exit(1)
else:
    try:
        CFG = load()
    except ConfigError as e:
        sys.stderr.write("treaddash config error: %s\n" % e)
        raise SystemExit(1)
