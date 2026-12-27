# Building from source

TreadDash builds with the Android SDK command-line tools directly - no Gradle, no dependencies.

## Requirements

- JDK 17 (`java`, `javac`, `jar`, `keytool` on PATH, or `JAVA_HOME` set)
- Android SDK with one `build-tools/<version>` and one `platforms/android-<API>` (28 or newer); set
  `ANDROID_HOME` (or pass `--sdk` / `-Sdk`)

## Build

```bash
app/build.sh                         # core tests, then app/build/treaddash.apk
app/build.sh --no-test
app/build.sh --package com.example.treaddash      # different application id (see below)
```
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File app\build.ps1 [-NoTest] [-Package com.example.treaddash] [-Sdk C:\android-sdk]
```

Steps: `aapt2 compile/link` -> `javac` (Java 8 bytecode) -> `d8` -> `jar` (adds classes.dex) -> `zipalign` ->
`apksigner`. Version code/name come from `app/version.properties`.

## Signing

The project does not publish signed APKs: you build the app yourself, and the default build is a **debug build** for your
own console. Do not redistribute it.

Without options the APK is signed with the standard Android **debug** keystore (`~/.android/debug.keystore`,
created with `keytool` if missing). That is fine for your own console. The
debug key's password is public, so for an APK you give to others use your own key:

```bash
TREADDASH_KS_PASS='...' app/build.sh --keystore release.jks --alias treaddash
```

Never commit keystores (`*.jks`, `*.keystore` are in `.gitignore`). Android refuses to update an app signed with a
different key: uninstall first when you switch keys.

## Package name

The Java package and default application id is `io.github.kmmarin.treaddash`. `--package` / `-Package` changes only the
application id (via `aapt2 --rename-manifest-package`); the activity stays `io.github.kmmarin.treaddash.Main`, so the
component is `<your.id>/io.github.kmmarin.treaddash.Main`. Set the same id as `dash_package` in the bridge config and
pass it to the install scripts.

## Tests

`app/test/SampleTest.java` runs on a plain JDK against the core classes (`app/src/io/github/kmmarin/treaddash/core/`, no
Android imports) using `samples/2026-01-15_logs.txt` and its `_expect.properties`: parsing, pauses, splits, HR,
programmed workout steps, live tailing with partial writes, mid-workout pickup and the replayer.

```bash
python3 -m unittest discover -s tests -t .      # converter, config validation, web security (stdlib only)
python3 tools/gen_sample_log.py -o samples --expect      # regenerate the sample (deterministic)
```

## Code layout

- `app/src/io/github/kmmarin/treaddash/core/` - plain Java: `WolfParser` (log lines), `Session` (state machine and stats),
  `Program` / `ProgramRunner` (workouts), `Display` (tile strings/colours), `LogTailer`, `LogReplayer`, `Engine`,
  `StateJson`, `Json`, `Fmt`, `Zones`.
- `app/src/io/github/kmmarin/treaddash/` - thin Android UI built in code: `Main`, `TileGrid`, `TileView`, `ProgramCard`,
  `SettingsScreen`, `WorkoutsScreen`, `EditorScreen`, `Ui`.
