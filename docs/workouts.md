# Programmed workouts

TreadDash shows a step card (target, progress, "on target" / "speed up", what's next) and beeps at step changes.
It does **not** change the belt speed: you set the speed with the console buttons, TreadDash tells you what to set.

Put JSON files in `/sdcard/TreadDash/workouts/` (the on-console editor saves there too):

```json
{
  "name": "6 x 800 m",
  "steps": [
    {"kind": "warmup",   "minutes": 10, "kph": 9.5},
    {"repeat": 6, "steps": [
      {"kind": "run",     "meters": 800, "pace": "4:20"},
      {"kind": "recover", "seconds": 90, "kph": 8}
    ]},
    {"kind": "cooldown", "km": 1, "kph": 8}
  ]
}
```

- `kind`: `warmup`, `run`, `recover`, `cooldown`
- length, one of: `meters`, `km`, `seconds`, `minutes`
- target, one of: `pace` (min/km, `"4:30"` or seconds per km as a number) or `kph` (km/h)
- `{"repeat": N, "steps": [...]}` repeats a block (1..100 times, up to 5 levels deep)
- a workout may have at most 1000 steps after its repeats are written out; a larger file shows an error instead of loading

A step starts when the belt speed reaches the target (within 0.2 km/h, or when the speed crosses it); a `recover`
step starts when the speed drops to or below target + 0.2 km/h. Until then the card says "Set speed to X km/h to
start". The step length counts from that moment using the log's metres and running seconds, so pauses do not count.
Beeps: step start, step end, 3-2-1 before the end, and at the finish; a summary of each step's actual pace versus
target is shown at the end.

`app/examples/sample-intervals.json` fits the synthetic `samples/2026-01-15_logs.txt` replay.
