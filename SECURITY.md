# Security

## Reporting a vulnerability

Please use GitHub's **private vulnerability reporting**:
<https://github.com/kmmarin/treaddash/security/advisories/new>
("Security" tab -> "Report a vulnerability"). Do not open a public issue for security problems. Include the affected component (app, converter,
bridge), version or commit, and steps to reproduce. You should get an answer within 14 days; fixes are released as
soon as they are verified, with credit if you want it.

Out of scope: weaknesses of the treadmill console or the iFit app themselves, and anything that requires adb access
you already have (adb is a full shell by design - see below).

## Threat model

| Asset | Where | Worth protecting because |
|---|---|---|
| Console control via adb | console port 5555, bridge adb key | a shell on a device attached to a motorised belt |
| Workout history, heart rate, people names | bridge `/var/lib/treaddash` | personal health data |
| Dropbox refresh token | bridge `/etc/treaddash/dropbox.json` | write access to a Dropbox app folder |
| TLS private key | bridge `/etc/treaddash/certs` | impersonating the dashboard |

**Trusted:** the owner, the bridge host and its root user, the console. **Semi-trusted:** devices on the home LAN
(phones, but also smart TVs, guests, possibly compromised IoT devices). **Untrusted:** the internet, other web sites
open in the same phone browser (CSRF/XSS), anything arriving over the network at the bridge.

Design rules:
- **Display only.** The Android app has no network permission and sends nothing to the treadmill; it only reads the
  iFit log and writes its own files. No component sends speed/incline commands.
- **No request data reaches a command.** The bridge's adb commands are fixed strings; the only variable parts are
  config values validated at load time (`^[A-Za-z0-9.-]+(:port)?$`, Java package-name pattern) and numbers captured
  by `\d+` from adb's own output. Workout files are addressed only by a fixed name pattern.
- **Least privilege.** Services run as the `treaddash` system user with systemd sandboxing; the code is root-owned
  and read-only for the service; only port binding below 1024 is granted (`CAP_NET_BIND_SERVICE`).
- **Home network only.** Nothing opens or forwards a port, uses UPnP port mapping or a cloud relay. Exposing the bridge
  to the internet is not supported.
- **Secure defaults.** Listens on `127.0.0.1` until you configure the LAN address, private networks only, HTTPS only.

## Security review (done before the first public release)

Reviewed: `bridge/treaddash_web.py`, `webguard.py`, `treaddash_config.py`, `treadmill.py`, `workout_upload.py`,
`workout_plugin.py`, the installer, the systemd units, `converter/wolf2tcx.py`, `windows/treadmill.ps1`, the
install scripts. Regression tests: `tests/test_web_security.py`, `tests/test_config.py`.

### Fixed

| # | Finding | Fix |
|---|---|---|
| 1 | Services ran as root | dedicated `treaddash` user, `NoNewPrivileges`, `ProtectSystem=strict`, `ProtectHome`, `PrivateTmp`, `PrivateDevices`, kernel/cgroup protections, `MemoryDenyWriteExecute`, `RestrictAddressFamilies`, `UMask=0027`; only `CAP_NET_BIND_SERVICE` |
| 2 | Dashboard bound to `0.0.0.0` (all interfaces) | `bind` from config, default `127.0.0.1`; the installer proposes the LAN address |
| 3 | No access control: anyone who could reach the port could read health data and tag/delete workouts | client allow-list (`allowed_networks`, default private + loopback addresses) and optional HTTP Basic login (PBKDF2-SHA256, 310k iterations, constant-time compare, 0.5 s delay on failure) |
| 4 | CSP allowed `'unsafe-inline'` scripts; no clickjacking protection | external same-origin script and stylesheet, enforced by `script-src 'self'` and `style-src 'self'` (no inline code or styles); `default-src 'none'`, `connect-src 'self'`, `base-uri 'none'`, `form-action 'none'`, `frame-ancestors 'none'` |
| 5 | No socket timeout (slow clients could pile up threads) | 30 s timeout per connection, TLS handshake in the connection's own thread, at most 64 open connections over both listeners |
| 6 | `Server` header disclosed the Python version | generic `TreadDash` |
| 7 | Without a certificate the full dashboard was served over plain HTTP | plain HTTP requires explicit opt-in and login disabled. When TLS is available, the HTTP listener only redirects and never challenges for credentials. |
| 8 | adb server was started ad hoc by root services | separate `treaddash-adb` unit as the service user, `localhost:5037` only (`-a` is never used), adb key in the service user's 0750 home |
| 9 | Site values hard-coded (address, domain, paths, people) | one validated config file; every value that can reach a shell command or header is pattern-checked; unknown keys rejected |
| 10 | Dropbox credentials in the code directory | `/etc/treaddash/dropbox.json`, root:treaddash 0640, written atomically with restrictive mode |

| 11 | A dead adb connection could block the live view for good | connect timeouts are retried; a stream that is silent for 30 s is closed and reopened |
| 12 | A small workout file could expand to billions of steps | at most 1000 steps after repeats are written out; empty repeats are rejected |

### Verified unchanged (already correct)

- **Path traversal:** `/w/<name>`, `detail.json?file=` and POST `file` accept only
  `^\d{4}-\d\d-\d\d_\d{4}_treadmill\.tcx$`; the path is not URL-decoded, so `%2e%2e` and `..` never match.
- **CSRF:** POST requires the exact configured `Origin` and `Content-Type: application/json` (not sendable by a
  cross-site form; cross-site `fetch` with JSON needs a CORS preflight the server never grants).
- **Request size:** POST bodies over 1 KB are rejected; the HTTP request line/headers are bounded by `http.server`.
- **XSS:** the page builds its DOM with `textContent` / `createElement` only (no `innerHTML`); people names are
  limited to `^[a-z][a-z0-9-]{0,19}$`; the console's `state.json` is JSON-validated and only rendered as text.
- **HSTS** (`max-age=31536000`), `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`,
  `Cache-Control: no-store` on every page/API response; TLS 1.2 minimum.
- Soft delete only; `meta.json` writes are locked and atomic (temp file + rename).
- Alexa plugin accepts only the fixed actions `start|end|split|upload`.

### Residual risks

- **adb over TCP on the console is unauthenticated network access to a shell** once a key is authorised, and some
  firmware does not prompt at all. Keep the console on a trusted LAN/VLAN, never forward port 5555, revoke old
  authorisations, turn it off when not needed ([docs/adb.md](docs/adb.md)).
- **Local users on the bridge** can use the adb server on `localhost:5037` (adb has no local authentication). Use a
  dedicated host or container for the bridge.
- **fauxmo (Alexa) speaks unauthenticated UPnP/WeMo** on the LAN: any LAN device can trigger the four fixed
  actions (open/close apps on the console). Leave `--with-alexa` off if that matters to you.
- Behind a reverse proxy the allow-list sees the proxy's address; restrict access in the proxy.
- The connection cap protects the bridge, not the service: one LAN host can hold all 64 connections and keep others out
  until its connections time out. Put a proxy in front if your LAN is hostile.
- The calorie figure is an estimate; heart rate comes from whatever strap the console paired with.
- The debug-signed APK from `build.sh` without `--keystore` is not suitable for distribution.

## Hardening checklist for operators

- [ ] Console on a trusted network segment, port 5555 not reachable from guest/IoT networks, not forwarded.
- [ ] `bind` set to the bridge's LAN address (not `0.0.0.0` unless you need several interfaces).
- [ ] `allowed_networks` narrowed to your LAN CIDR; `auth_user` set if others share the network.
- [ ] Real certificate in `/etc/treaddash/certs` (key 0640 root:treaddash), `allow_plain_http` false.
- [ ] DNS API token for certbot limited to one zone; stored 0600.
- [ ] `sudo -u treaddash python3 /opt/treaddash/treaddash_config.py check` is clean.
- [ ] No router port forwarding to the bridge or the console.
- [ ] Unattended upgrades enabled on the bridge.
