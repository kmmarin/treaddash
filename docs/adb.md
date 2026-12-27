# Enabling adb on the console

TreadDash is installed and (optionally) mirrored over **adb**, Android's standard debugging bridge. This page only
covers the standard Android steps. It contains no exploit or bypass, and none will be accepted into this project:
if your console's firmware does not let you turn on developer options, TreadDash is not for that console.

## What you need

- Physical access to the console and the right to modify it (it is your device).
- A computer on the same network with `adb` (Android SDK platform-tools, or `apt install adb`).

## Steps (generic Android 9)

1. On many iFit consoles the stock Android settings are only reachable from the console's maintenance mode
   (often called "privileged mode" in owner communities). How to open it differs per model and firmware; follow
   your console's documentation or an owner guide for **your** model. If your firmware does not offer it, stop here.
2. Open **Settings -> About tablet** and tap **Build number** seven times until "You are now a developer" appears.
3. Open **Settings -> System -> Developer options** and turn on **USB debugging**.
4. Enable adb over the network. Depending on the firmware this is a "Network/wireless adb" switch in developer
   options, or you connect once over USB and run `adb tcpip 5555`.
5. From your computer: `adb connect <console-ip>:5555`. The console shows **"Allow USB debugging?"** with the
   computer's key fingerprint - check it and tap **Allow** (tick "Always allow" only for your own computer or bridge).
6. Give the console a fixed address in your router (DHCP reservation) so the bridge config keeps working.

## Security: adb over TCP is a wide-open door on your LAN

- adb gives a **shell on the console** to anyone who is authorised. Authorisation is the RSA key prompt in step 5,
  but older firmware and some consoles accept connections without asking, and anyone who can tap "Allow" on the
  console screen can authorise any computer.
- Port 5555 has **no encryption**. Treat it like an unauthenticated service: keep the console on a trusted LAN or
  a separate IoT VLAN, never forward port 5555 on your router, and block it from guest Wi-Fi.
- Revoke old keys with **Developer options -> Revoke USB debugging authorizations**, and turn USB debugging off when
  you do not need it (the phone dashboard and automatic TCX export need it on).
- The bridge keeps its adb key in `/var/lib/treaddash/.android/adbkey` (readable only by the `treaddash` user) and
  runs its adb server on `localhost:5037` only. Never start adb with `-a` (listen on all interfaces).
- iFit updates can reset these settings; check after an update.

See [SECURITY.md](../SECURITY.md) for the full threat model.
