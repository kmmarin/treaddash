# Exporting to HealthFit, Strava and others

Every workout becomes a standard **TCX** file (Garmin Training Center XML): one trackpoint per second of running
time with distance, heart rate (if you wore a strap the console paired with), watts and incline (as altitude), plus
lap totals and an estimated calorie count. Pauses get no trackpoints, so moving time matches the console.

## Converter by hand

```bash
adb pull /sdcard/.wolflogs/2026-01-15_logs.txt .
python3 converter/wolf2tcx.py 2026-01-15_logs.txt -o out/ --tz Europe/Berlin
# out/2026-01-15_0601_treadmill.tcx  + .json (summary) + .detail.json (charts/splits for the dashboard)
```

Options: `--last` (only the day's last finished workout), `--min-seconds 120` (skip short ones),
`--tz` (console time zone; default: this computer's), `--weight-kg` (calorie fallback when the log has no weight).
Calories are an ACSM running/walking estimate from speed, grade and body weight - the log has no calorie value.

## Automatic: Dropbox -> HealthFit (iOS) -> Strava / Apple Health

1. Create a Dropbox app (dropbox.com/developers, scoped access, permissions `files.content.write` and
   `files.metadata.read`).
2. On the bridge: `sudo python3 /opt/treaddash/dropbox_setup.py` - enter the app key/secret and the code Dropbox
   shows. The credentials are stored in `/etc/treaddash/dropbox.json` (root:treaddash 0640), never printed.
3. After each workout the bridge uploads new TCX files to `Apps/HealthFitExporter`.
4. In HealthFit, enable the Dropbox import; HealthFit can then save to Apple Health and upload to Strava.

## Manual: phone share sheet

On the phone dashboard tap **Download TCX**, then share the file:

- **iOS tip:** in the share sheet scroll the app row to the end, tap **More -> Edit**, and add **HealthFit** to
  **Favorites** and drag it to the top. From then on HealthFit is the first icon in the share sheet - download,
  share, tap HealthFit, done.
- Strava web: strava.com/upload -> select the file. Garmin Connect, Runalyze, intervals.icu and most other
  services import TCX as well.
