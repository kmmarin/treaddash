# Installing the APK

Prerequisite: adb is enabled on the console and your computer is authorised ([adb.md](adb.md)).

## With the install script

```bash
scripts/install-apk.sh 192.0.2.50                          # Linux/macOS, uses app/build/treaddash.apk
scripts/install-apk.sh --dry-run 192.0.2.50 treaddash.apk  # show the adb commands only
```
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\install-apk.ps1 -Device 192.0.2.50 [-Apk path\to\treaddash.apk] [-DryRun]
```

The script connects, runs `adb install -r` (updates keep your settings and workouts), grants the storage
permissions TreadDash needs to read the iFit log, creates `/sdcard/TreadDash/workouts/` and starts the app.
If you built with a different package name, pass `--package` / `-Package`.

## By hand

```bash
adb connect 192.0.2.50:5555
adb -s 192.0.2.50:5555 install -r treaddash.apk
adb -s 192.0.2.50:5555 shell pm grant io.github.kmmarin.treaddash android.permission.READ_EXTERNAL_STORAGE
adb -s 192.0.2.50:5555 shell pm grant io.github.kmmarin.treaddash android.permission.WRITE_EXTERNAL_STORAGE
adb -s 192.0.2.50:5555 shell am start -n io.github.kmmarin.treaddash/.Main
```

## Pinning the icon

Stock Launcher3 has no adb command for home-screen shortcuts. On the console open the app drawer, long-press
**TreadDash** and drag it to the home screen.

## Split screen next to iFit

TreadDash is resizable. The intended layout is TreadDash on the left two thirds and iFit on the
right third. Start your iFit workout **full screen first** (iFit closes itself if a workout is started while it is
in split screen), then:

- bridge: `sudo -u treaddash /opt/treaddash/treadmill.py split` (or "Alexa, turn on Treadmill layout"), or
- Windows: `powershell -File windows\treadmill.ps1 -Device 192.0.2.50 -Action split`.

The bridge's `treaddash-watch` service puts the layout back automatically when iFit collapses it.

## Replay mode (testing without running)

```bash
adb push samples/2026-01-15_logs.txt /sdcard/TreadDash/test.log
adb shell am start -S -n io.github.kmmarin.treaddash/.Main --es replay /sdcard/TreadDash/test.log --ef speed 30
```

Extras: `--ef skip 900` feeds the first 900 s instantly, `--es program "Sample"` arms the first workout whose name
contains that text (copy `app/examples/sample-intervals.json` to `/sdcard/TreadDash/workouts/` first).

## Settings on the console

Tap **Tiles** to choose and order tiles (or long-press a tile and drag it). Max heart rate, HR zone mode, distance
goal and similar personal values are set in the app's settings screen and stay on the console.

## Uninstall

`adb uninstall io.github.kmmarin.treaddash` (your workout files in `/sdcard/TreadDash/` stay until you delete them).
