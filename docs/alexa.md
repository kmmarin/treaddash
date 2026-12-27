# Optional: Alexa voice actions

The bridge can pretend to be three Belkin WeMo smart plugs using [fauxmo](https://github.com/n8henrie/fauxmo).
Echo devices find them on the LAN; no Alexa skill, cloud account linking or port forwarding is involved.

| Say | Runs |
|---|---|
| "Alexa, turn on Workout" | `treadmill.py start`: wake the console, open iFit full screen, wait up to 20 min for you to start a workout, then put TreadDash left / iFit right |
| "Alexa, turn off Workout" | `treadmill.py end`: close iFit and TreadDash (screen stays on), pull + convert (+ upload) today's log |
| "Alexa, turn on Treadmill layout" | `treadmill.py split`: redo the layout only |
| "Alexa, turn on Workout upload" | pull + convert (+ upload) today's log |

None of these start the belt or change speed/incline. The plugin only accepts the fixed action names from its
config; nothing Alexa sends is passed to a command.

> **Warning: the emulated plugs have no authentication.** This is how WeMo plugs work, and fauxmo copies it. Anyone
> on the same home network (guests, a compromised smart device) can trigger **start**, **end**, **layout** and
> **upload** without a password. These actions open and close apps on the console and export the day's workout. They
> never start the belt and never change speed or incline. Keep the bridge on a trusted LAN, never forward its ports to
> the internet, and leave Alexa support off if you do not need it.

## Setup

```bash
sudo bridge/install-bridge.sh --with-alexa          # creates /opt/treaddash/venv with fauxmo, /etc/treaddash/fauxmo.json
```

Then in the Alexa app: **Devices -> + -> Add Device -> Other** (or say "Alexa, discover devices"). The devices
appear as plugs named Workout, Treadmill layout and Workout upload.

Notes:
- Newer Echo models only discover devices on **port 80**, so the first device uses port 80 (the service gets
  `CAP_NET_BIND_SERVICE`, it does not run as root). Discovery uses SSDP (UDP multicast 239.255.255.250:1900): the
  bridge and the Echo must be in the same network segment / VLAN or you need an mDNS/SSDP relay.
- `fauxmo.json` holds the bridge's LAN address (`ip_address`). Edit it and `systemctl restart treaddash-alexa` if
  the address changes. Pin a version with `FAUXMO_VERSION=x.y.z bridge/install-bridge.sh --with-alexa`.
- Threat model and other residual risks: [SECURITY.md](../SECURITY.md).
- Log: `/var/log/treaddash/treadmill.log`.
