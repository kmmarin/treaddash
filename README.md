# TreadDash

[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE) [![Issues](https://img.shields.io/github/issues/kmmarin/treaddash)](https://github.com/kmmarin/treaddash/issues)

A **display-only** workout dashboard for NordicTrack / iFit treadmill consoles (Android 9, 1920x1080), plus a
log-to-TCX converter and an optional home-server bridge with a phone dashboard.

TreadDash reads the trace log that the iFit app already writes on the console
(`/sdcard/.wolflogs/YYYY-MM-DD_logs.txt`) and shows big, readable tiles and programmed interval workouts next to
iFit in split screen. **It never controls the treadmill**: no speed or incline commands, no USB/HID, no key
injection, and the Android app has no network permission at all. You run the belt with the console's own buttons.

> **Disclaimer.** This is an independent hobby project. It is not affiliated with, endorsed by or supported by
> iFit, NordicTrack or any of their brands; those names are used only to say what hardware it runs on. Use at your
> own risk: the software is provided "as is" (see [LICENSE](LICENSE)), and you are responsible for how you set up
> your console. Treadmills are dangerous machines - always use the safety key. TreadDash is display only.

## Features

**Console app (`app/`)**
- 20+ tiles: distance, pace, time, speed, heart rate and HR zone, incline, climb, km splits, split variation,
  calories (ACSM estimate), goal projection, current km, last 1 km, 400 m lap ring, time in zones, clock.
- Drag-and-drop tile layout, choose which tiles show; works full screen and in the split-screen pane.
- Programmed workouts (warm-up / run / recover / cool-down by distance or time, target pace or km/h, repeats),
  with an on-console editor, beeps, and an actual-vs-target summary. JSON files in `/sdcard/TreadDash/workouts/`.
- Replay mode for testing with a saved log, metric units, dark theme only.
- Writes `/sdcard/TreadDash/state.json` once a second so the bridge can mirror the screen on your phone.

**Converter (`converter/wolf2tcx.py`)** - one log file in, one TCX per workout out (1 point per second of running,
distance, heart rate, watts, incline as altitude), plus summary/detail JSON. Standard-library Python. Import the
TCX into HealthFit, Strava, Garmin Connect, Runalyze, ...

**Bridge (`bridge/`, optional, any small Debian/Ubuntu box or container)**
- HTTPS phone dashboard: live mirror of the console, weekly totals, last 8 weeks, records (1 km ... half marathon,
  longest run), per-workout charts (pace, HR, incline), splits and best efforts, TCX download.
- People tags (who ran which workout), soft delete with restore.
- Pulls the console log after each workout, converts it and can upload the TCX to Dropbox for HealthFit.
- Keeps the split-screen layout (TreadDash left, iFit right) when iFit collapses it.
- Optional Alexa voice actions via fauxmo: "Alexa, turn on Workout" / "turn off Workout".

## Architecture

```mermaid
%%{init: {'theme': 'dark'}}%%
flowchart LR
  subgraph Console["Treadmill console (Android 9)"]
    iFit["iFit app"] -- "writes trace log" --> Log[("/sdcard/.wolflogs/<br/>YYYY-MM-DD_logs.txt")]
    Log -- "tail (read only)" --> TD["TreadDash app<br/>(display only)"]
    TD -- "every second" --> State[("/sdcard/TreadDash/<br/>state.json")]
  end
  subgraph Bridge["Bridge (Debian/Ubuntu, optional)"]
    ADB["adb server<br/>(localhost only)"]
    Web["treaddash_web.py<br/>HTTPS dashboard"]
    Up["workout_upload.py<br/>+ wolf2tcx.py"]
    Watch["treadmill.py watch<br/>(split keeper)"]
    Alexa["fauxmo<br/>(optional)"]
  end
  State -. "adb shell cat" .-> ADB
  Log -. "adb pull" .-> ADB
  ADB --> Web
  ADB --> Up
  Watch --> ADB
  Alexa -- "start / end / split" --> Watch
  Up -- "TCX" --> DB[("Dropbox<br/>Apps/HealthFitExporter")]
  Phone["Phone browser"] -- "HTTPS (LAN)" --> Web
  DB --> HF["HealthFit -> Strava"]
```

## Requirements

- A NordicTrack/iFit console running Android 9 where **you** can enable adb (see [docs/adb.md](docs/adb.md)).
  Tested on a 1920x1080 console; other sizes may need layout tweaks.
- To build: JDK 17 and the Android SDK (build-tools + one platform). No Gradle.
- Bridge (optional): Debian 12 / Ubuntu 22.04+ (VM, bare metal or LXC container) with Python 3.9+ and `adb`.
- Converter: Python 3.9+ on any OS.

## Quick start

```bash
git clone https://github.com/kmmarin/treaddash.git && cd treaddash
# 1. build a debug APK for your own console - runs the core tests on the synthetic sample log first
app/build.sh                                  # Windows: powershell -NoProfile -ExecutionPolicy Bypass -File app\build.ps1
# 2. install on the console (adb must be enabled, see docs/adb.md)
scripts/install-apk.sh 192.0.2.50             # Windows: powershell -File scripts\install-apk.ps1 -Device 192.0.2.50
# 3. convert a log you copied from the console
python3 converter/wolf2tcx.py 2026-01-15_logs.txt -o out/ --tz Europe/Berlin
# 4. optional bridge + phone dashboard (Debian/Ubuntu)
sudo bridge/install-bridge.sh --treadmill 192.0.2.50 --domain treaddash.example.com
```

Try it without a treadmill: `python3 tools/make_demo_data.py /tmp/demo` and follow the printed line to open a demo
dashboard with synthetic workouts at `http://127.0.0.1:18765/`.

## Security

- **Home network only.** The bridge listens on `127.0.0.1` until you give it a LAN address, and answers only private
  addresses by default. It never opens or forwards a port. Do not put it on the internet; use a VPN to reach it from
  outside.
- **Alexa support has no authentication.** The optional emulated WeMo plugs (fauxmo) accept requests from anyone on the
  same home network, who can then trigger start, end, layout and upload. These actions never start the belt and never
  change speed or incline. Keep the bridge on a trusted LAN, never forward its ports, and leave `--with-alexa` off if you
  do not need it.
- **adb is a full shell on the console.** Keep the console on a trusted network and never forward port 5555
  ([docs/adb.md](docs/adb.md)).
- **Your workouts are health data.** They stay on the console and the bridge unless you set up the Dropbox upload. Set a
  dashboard login if other people share your network.

The threat model, fixed findings and remaining risks are in [SECURITY.md](SECURITY.md).

## Documentation

| | |
|---|---|
| [docs/adb.md](docs/adb.md) | Enabling adb on the console, and the security trade-off |
| [docs/install-apk.md](docs/install-apk.md) | Installing and updating the APK, first start, split screen |
| [docs/workouts.md](docs/workouts.md) | Programmed workout JSON format |
| [docs/building.md](docs/building.md) | Building from source, tests, package name |
| [docs/bridge.md](docs/bridge.md) | Setting up the bridge (Debian/Ubuntu or an LXC container) |
| [docs/https.md](docs/https.md) | HTTPS with Let's Encrypt (DNS challenge) |
| [docs/phone-dashboard.md](docs/phone-dashboard.md) | Using the phone dashboard |
| [docs/export.md](docs/export.md) | Exporting to HealthFit / Strava, using the converter |
| [docs/alexa.md](docs/alexa.md) | Optional Alexa voice actions |
| [docs/troubleshooting.md](docs/troubleshooting.md) | Common problems |
| [SECURITY.md](SECURITY.md) | Threat model, hardening, reporting vulnerabilities |
| [CONTRIBUTING.md](CONTRIBUTING.md) | How to contribute |

## Repository layout

```
app/          Android app (Java, no Gradle): src/, res/, test/SampleTest.java, build.ps1, build.sh
converter/    wolf2tcx.py - console log -> TCX + JSON
bridge/       phone dashboard, adb helpers, installer, systemd units, config.example.json
windows/      treadmill.ps1 - optional Windows helper (start / end / split over adb)
scripts/      install-apk.ps1 / install-apk.sh
samples/      synthetic console log + expected values (generated by tools/gen_sample_log.py)
tools/        sample log generator, demo data builder
tests/        Python tests (converter, config validation, web security)
docs/         documentation
```

## Credits

Written with [Claude](https://claude.com/claude-code) (Anthropic).

## License

MIT - see [LICENSE](LICENSE).
