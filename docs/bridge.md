# Setting up the bridge

The bridge is optional. It is a small always-on Linux machine on your LAN that talks to the console over adb and
serves the phone dashboard. Anything that runs Debian 12 or Ubuntu 22.04+ works: a Raspberry Pi, a VM, or an
unprivileged **LXC container** on a home server (512 MB RAM and 2 GB disk are plenty).

The bridge is for your **home network only**. It binds to `127.0.0.1` unless you configure a LAN address, answers only
private addresses by default, and never asks your router to open a port. Do not forward its ports or give it a public
address.

## LXC container notes

- An unprivileged container is fine; no device passthrough is needed (adb talks to the console over TCP).
- Give it a fixed LAN address (static, or a DHCP reservation) - phones and Alexa connect to it.
- Set the container's time zone or put `tz` in the config; the console log uses local time.

## Install

```bash
git clone https://github.com/kmmarin/treaddash.git && cd treaddash
sudo bridge/install-bridge.sh --dry-run            # see what it would do
sudo bridge/install-bridge.sh                      # asks for the console address, host name, people, ...
sudo bridge/install-bridge.sh --treadmill 192.0.2.50 --domain treaddash.example.com \
     --bind 192.0.2.10 --users runner1,runner2 --tz Europe/Berlin --yes      # non-interactive
```

The installer enables the web service and starts it when TLS is configured. Use `--instance treaddash-NAME` (lowercase letters or digits for NAME) to give a test install its own account, directories, and unit names. The adb port and dashboard listener ports still need to be free.

Re-run it any time to upgrade; it keeps `/etc/treaddash/config.json` unless you pass `--force-config`.
`--with-alexa` also installs fauxmo ([alexa.md](alexa.md)). `--no-timer` skips the nightly log pull.

What gets installed:

| Path | Owner / mode | What |
|---|---|---|
| `/opt/treaddash/` | root, 0644/0755 | code (the service cannot modify it) |
| `/etc/treaddash/config.json` | root:treaddash 0640 | site config ([example](../bridge/config.example.json)) |
| `/etc/treaddash/certs/` | root:treaddash 0750 | TLS certificate + key ([https.md](https.md)) |
| `/var/lib/treaddash/` | treaddash 0750 | `tcx/` workouts, `logs/` pulled console logs, `meta.json` people/deletes, adb key |
| `/var/log/treaddash/` | treaddash 0750 | Alexa action log |

Services (all run as the unprivileged `treaddash` user with systemd sandboxing):

| Unit | Does |
|---|---|
| `treaddash-adb` | adb server on localhost:5037 only |
| `treaddash-web` | phone dashboard (HTTPS on `https_port`, HTTP redirect on `http_port`) |
| `treaddash-watch` | puts TreadDash left / iFit right back when iFit collapses the split |
| `treaddash-upload.timer` | 23:55 daily: pull today's log, convert to TCX, optional Dropbox upload |
| `treaddash-alexa` | optional fauxmo |

## First connection

```bash
sudo -u treaddash HOME=/var/lib/treaddash adb connect 192.0.2.50:5555
```
Tap **Allow** on the console. Then import the logs that are still on the console:
```bash
sudo -u treaddash HOME=/var/lib/treaddash /opt/treaddash/backfill.sh
```

## Configuration

`/etc/treaddash/config.json` (validated at start; a bad value stops the service with a clear message):

| Key | Default | Meaning |
|---|---|---|
| `treadmill` | `""` | console `host[:port]` for adb (port 5555 if omitted) |
| `domain` | `localhost` | host name phones use; must match the certificate; also the allowed `Origin` |
| `bind` | `127.0.0.1` | listen address - set the bridge's LAN IP to serve phones |
| `https_port` / `http_port` | 443 / 8080 | dashboard / redirect to HTTPS |
| `allowed_networks` | `["private"]` | client allow-list: `private`, `loopback`, CIDRs, or `any` (turns the check off; not recommended) |
| `auth_user` / `auth_password_hash` | empty | optional login; hash from `python3 /opt/treaddash/treaddash_config.py hash-password` |
| `users`, `default_user` | `["runner1"]` | people workouts can be tagged with |
| `tz` | `""` | console time zone (IANA), empty = the bridge's zone |
| `weight_kg` | `null` | calorie fallback when the console log has no weight |
| `dash_package` | `io.github.kmmarin.treaddash` | application id of the installed APK |
| `allow_plain_http` | `false` | serve without TLS for local demos with login disabled |
| `dropbox_config` | `/etc/treaddash/dropbox.json` | optional Dropbox credentials ([export.md](export.md)) |
| `demo_state_file` | `""` | demo mode: serve this JSON as the live state instead of adb; with `allow_plain_http` and a loopback `bind`, the page's own HTTP address is the allowed `Origin` |

Check it: `sudo -u treaddash python3 /opt/treaddash/treaddash_config.py check`.
After editing: `sudo systemctl restart treaddash-web treaddash-watch`.

## Actions by hand

```bash
sudo -u treaddash /opt/treaddash/treadmill.py start    # wake, open iFit, wait for a workout, then split
sudo -u treaddash /opt/treaddash/treadmill.py split    # redo the layout only
sudo -u treaddash /opt/treaddash/treadmill.py end      # close apps (screen stays on), pull + convert today's log
sudo systemctl start treaddash-upload                  # pull + convert today's log now
```

None of these touch belt speed or incline; they only start/stop apps, arrange windows and read files.

## Uninstall

```bash
sudo systemctl disable --now treaddash-web treaddash-watch treaddash-adb treaddash-upload.timer treaddash-alexa
sudo rm /etc/systemd/system/treaddash-*; sudo systemctl daemon-reload
sudo rm -r /opt/treaddash            # keep /var/lib/treaddash if you want your workouts
sudo userdel treaddash
```
