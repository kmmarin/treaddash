# Phone dashboard

Open `https://<your domain>/` on a phone on your LAN. Add it to the home screen for a full-screen, app-like view.
Dark theme only, metric units only.

## Live

Mirrors what TreadDash shows on the console, refreshed every second: the programmed workout card (step, target,
progress, on-target hint, next step) and the same tiles in the same order. A red line under the tiles says when the
console stopped updating (TreadDash closed, console asleep) - the last values stay visible.

## History

- **People chips** at the top: pick whose workouts to show, or **Everyone**. `+` adds a person (lowercase letters,
  digits and `-`). The choice is remembered on that phone.
- **This week**: distance, time, number of workouts, average pace, climb, calories.
- **Last 8 weeks**: weekly distance bars.
- **Records**: longest run and best efforts (1, 3, 5, 10, 15, 16.1 and 21.1 km) - tap one to open that workout.
- **Workouts**: each with distance, time, pace, HR, climb, calories, and
  - **View** - charts (pace, heart rate, incline), km splits with the fastest km in green, best efforts;
  - the **person** selector - tags the workout (the treadmill does not know who ran);
  - **Download TCX** - for manual upload (Strava: strava.com/upload -> choose file);
  - **Delete** - hides it (soft delete). **Recently deleted** at the bottom has **Restore**. Nothing is erased;
    the TCX stays in `/var/lib/treaddash/tcx/`.

Workouts shorter than 2 minutes are not listed. New workouts appear after the bridge pulled and converted the log
(after "Alexa, turn off Workout", `treadmill.py end`, the nightly timer, or `systemctl start treaddash-upload`).

## Who can see it

Only clients in `allowed_networks` (default: private LAN addresses). Add `auth_user` + `auth_password_hash` for a
login prompt if other people share your network. Changes (tags, deletes, people) are accepted only from the page
itself (same `Origin`, JSON body). See [SECURITY.md](../SECURITY.md).
