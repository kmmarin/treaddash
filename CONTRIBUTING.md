# Contributing

Thanks for helping! Bug reports, console compatibility notes, tiles, docs and fixes are all welcome.
Issues: <https://github.com/kmmarin/treaddash/issues> - pull requests: <https://github.com/kmmarin/treaddash/pulls>.

## Ground rules

- **Display only.** Pull requests that send commands to the treadmill motor (speed, incline, start/stop of the
  belt), inject keys into iFit, or talk to the console's motor controller will not be merged.
- **No exploits or bypasses.** Do not submit content that circumvents the console maker's protections. Enabling adb
  is documented only through standard Android settings ([docs/adb.md](docs/adb.md)).
- **No personal data.** Never commit real console logs, TCX/JSON workouts, heart-rate data, names, IP addresses,
  host names, certificates, keys, tokens or `dropbox.json`. Use `tools/gen_sample_log.py` for test data. If a bug
  only shows up with a real log, describe it or share a minimal, anonymised excerpt privately.
- Metric units and the dark theme are project conventions.
- Security issues: see [SECURITY.md](SECURITY.md), not public issues.

## Development

```bash
python3 -m unittest discover -s tests -t .        # converter, config, web security (stdlib only)
app/build.sh                                      # Java core tests on the sample log + APK
python3 tools/make_demo_data.py /tmp/demo         # local phone dashboard with synthetic data
```

- Java: Java 8 language level, no external libraries. Keep `app/src/io/github/kmmarin/treaddash/core/` free of Android
  imports (it is unit-tested on a plain JDK and is the planned port target for a Rust core).
- Python: standard library only (the bridge runs on a minimal Debian), Python 3.9+.
- Shell scripts: `bash -n` clean, idempotent, with `--help` and `--dry-run` where they change the system.
- Files: UTF-8 without BOM, LF line endings for `.sh`/`.py`; PowerShell scripts ASCII-only.
- New bridge endpoints must keep the rules in SECURITY.md: fixed name patterns, Origin + JSON checks for changes,
  nothing from a request in a command line, and a test in `tests/test_web_security.py`.

## Pull requests

1. One topic per PR, with a short description of what and why.
2. Tests pass; new behaviour has a test where practical.
3. Screenshots for UI changes (from replay/demo data, not your real workouts).

By contributing you agree that your contribution is licensed under the MIT license of this project.
