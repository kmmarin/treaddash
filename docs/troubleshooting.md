# Troubleshooting

## "No data" / TreadDash shows nothing

- **The log folder is hidden.** iFit writes to `/sdcard/.wolflogs/` - a dot-folder. `ls /sdcard` does not show
  it; use `ls -la`:
  ```bash
  adb shell ls -la /sdcard/              # .wolflogs is listed only with -a
  adb shell ls -la /sdcard/.wolflogs/    # one YYYY-MM-DD_logs.txt per day (rotated files get .0, .1 ...)
  ```
- Storage permission missing: re-run the install script, or `adb shell pm grant io.github.kmmarin.treaddash
  android.permission.READ_EXTERNAL_STORAGE`.
- The day's file appears only after iFit has run that day. TreadDash switches to the new file at midnight.

## iFit collapses the split screen / iFit closes when I press START

iFit switches its workout screen to its own full-screen mode when a workout starts, which drops the split, and it
closes itself if a workout is started while it is in split screen. So: start the workout with iFit **full screen**,
then split (`treadmill.py split`, "Alexa, turn on Treadmill layout", or `windows\treadmill.ps1 -Action split`).
The bridge's `treaddash-watch` service does this for you: when a workout is running behind the home screen, it puts
TreadDash left / iFit right back within a few seconds. It leaves iFit alone when you chose full screen yourself.

## Spinner after wake / iFit stuck loading

After the console wakes from standby, iFit sometimes shows an endless spinner or an empty dashboard. Force-stopping
and reopening iFit fixes it - `treadmill.py start` does exactly that (wake, force-stop, open, wait for the
dashboard). By hand: `adb shell am force-stop com.ifit.standalone`, then open iFit again.

## Phone dashboard

- **"bridge not reachable"**: `systemctl status treaddash-web`, `journalctl -u treaddash-web -e`. With no
  certificate the service exits on purpose ([https.md](https.md)).
- **403 forbidden**: your phone's address is not in `allowed_networks` (e.g. phone on a guest VLAN or IPv6
  global address). Add its network as a CIDR.
- **"Could not save (403)"** when tagging/deleting: the page was opened under a different name than `domain`
  (the Origin check). Open it as `https://<domain>/`.
- **"not updating (last update N s ago)"**: TreadDash is closed or the console is asleep; or adb lost the
  connection - `sudo -u treaddash HOME=/var/lib/treaddash adb devices`.
- **adb "unauthorized"**: tap Allow on the console (the bridge has its own key, separate from your PC's).

## Workouts missing in History

The bridge converts after "turn off Workout", `treadmill.py end`, at 23:55, or with `systemctl start
treaddash-upload`. Older days: run `backfill.sh`. Workouts under 2 minutes are skipped. Check
`journalctl -u treaddash-upload`.

## Times are off by some hours

The console log has local times without a zone. Set `tz` in the bridge config (or `--tz` for the converter) to
the console's zone.
