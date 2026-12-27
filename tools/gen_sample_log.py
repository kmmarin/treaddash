#!/usr/bin/env python3
"""Generate a SYNTHETIC iFit console trace log for tests and demos.

Same line format as the console's /sdcard/.wolflogs/YYYY-MM-DD_logs.txt ("[thread] ticks HH:MM:SS.ffff
[Level:Category] message"), with only the messages TreadDash and wolf2tcx read plus some noise. No real data:
speeds, heart rate and timing come from a fixed plan and a seeded random generator.

usage: gen_sample_log.py [-o DIR] [--date YYYY-MM-DD] [--start HH:MM] [--plan NAME] [--seed N] [--weight KG]
                         [--expect]          also write <date>_expect.properties (values the tests check)
plans: intervals (default, 2 pauses), easy, tempo, long, walk
"""
import argparse, datetime, os, random

PLANS = {
    # (seconds, km/h, grade %) segments; pauses = [(running second, pause length in s)]
    "intervals": dict(segs=[(300, 9.0, 1.0), (600, 12.0, 1.0)] + [(90, 15.0, 1.0), (90, 10.0, 1.0)] * 4
                      + [(600, 12.5, 2.0), (480, 9.0, 0.0)], pauses=[(700, 40), (1500, 25)]),
    "easy": dict(segs=[(300, 8.5, 1.0), (1500, 10.5, 1.0), (300, 8.5, 0.0)], pauses=[]),
    "tempo": dict(segs=[(420, 9.5, 1.0), (1200, 13.2, 1.0), (360, 9.0, 0.0)], pauses=[(900, 20)]),
    "long": dict(segs=[(300, 9.0, 1.0), (3000, 11.2, 1.5), (600, 11.8, 3.0), (300, 9.0, 0.0)], pauses=[(2000, 60)]),
    "walk": dict(segs=[(1500, 5.5, 6.0), (300, 5.0, 0.0)], pauses=[]),
}


class Log:
    def __init__(self, day, start, seed):
        self.t = datetime.datetime.combine(day, start)
        self.base = self.t
        self.rnd = random.Random(seed)
        self.lines, self.pend = [], []

    def at(self, dt, cat, msg, level="Trace"):
        """Queue a line dt seconds into the current second; lines are written in time order by wait()."""
        self.pend.append((dt, len(self.pend), cat, msg, level))

    def flush(self):
        for dt, _, cat, msg, level in sorted(self.pend):
            t = self.t + datetime.timedelta(seconds=dt)
            ticks = 40000000 + int((t - self.base).total_seconds() * 1000)
            frac = "%04d" % (t.microsecond // 100)
            self.lines.append("[%d] %d %s.%s [%s:%s] %s" % (self.rnd.choice((1, 4, 6, 9, 17, 23, 24, 25)), ticks,
                                                            t.strftime("%H:%M:%S"), frac, level, cat, msg))
        self.pend = []

    def raw(self, text):
        self.flush()
        self.lines.append(text)

    def wait(self, s):
        self.flush()
        self.t += datetime.timedelta(seconds=s)


def generate(day, start, plan, seed, weight):
    p = PLANS[plan]
    L = Log(day, start, seed)
    rnd = random.Random(seed * 7 + 1)
    L.at(0.0, "Startup", "Logger setup completed.")
    L.at(0.2, "Startup", "IoC initialization complete")
    L.at(0.3, "mvx", "  2.40 Setup: MvvmCross settings start")
    L.raw("   at a multi-line continuation without a header (ignored by parsers)")
    L.at(1.0, "FitPro", "Changed state from: Unknown to: Idle")
    L.wait(60)
    L.at(0.0, "Workout", "User Weight Kgs: %g" % weight)
    L.wait(2)
    L.at(0.0, "FitPro", "Changed state from: Idle to: WarmUp")
    state, kph, grade, watts, meters, hr, r = "WarmUp", 0.0, None, 0, 0.0, 88.0, 0
    hr_max, pauses_done = 0, 0
    pause_at = dict(p["pauses"])
    sched = []
    for secs, k, g in p["segs"]:
        sched += [(k, g)] * secs
    total = len(sched)
    while r < total:
        target, g = sched[r]
        if grade != g:
            grade = g
            L.at(0.05, "FitPro", "Changed Grade to: %.1f" % g)
        if r == 60 and state == "WarmUp":
            state = "Workout"
            L.at(0.06, "FitPro", "Changed state from: WarmUp to: Workout")
        if r in pause_at and state == "Workout":
            L.at(0.07, "FitPro", "Changed state from: Workout to: Paused")
            L.at(0.30, "FitPro", "Changed KPH to: %.2f" % (kph / 2))
            L.at(0.60, "FitPro", "Changed KPH to: 0.00")
            kph = 0.0
            for s in range(pause_at.pop(r)):
                hr += (92 - hr) * 0.05
                L.wait(1)
                L.at(0.10, "HeartRateConnection", "HeartRateConnection.HeartRateDataUpdate heart rate value "
                                                  "changed. Value: %d Device: Demo HR strap" % round(hr))
            L.wait(1)
            L.at(0.0, "FitPro", "Changed state from: Paused to: Workout")
            pauses_done += 1
        # belt: approach the target by up to 1 km/h per second, reported in 0.5 km/h steps
        prev = kph
        if abs(target - kph) > 1e-9:
            step = max(-1.0, min(1.0, target - kph))
            mid = round(kph + step / 2, 2)
            kph = round(kph + step, 2)
            L.at(0.15, "FitPro", "Changed KPH to: %.2f" % mid)
            L.at(0.45, "FitPro", "Changed KPH to: %.2f" % kph)
        w = int(round(kph * 18 + kph * grade * 6))
        if w != watts:
            watts = w
            L.at(0.50, "FitPro", "Changed Watts to: %d" % w)
        hr_t = 58 + 6.3 * kph + 3.0 * grade
        hr += (hr_t - hr) * 0.035 + rnd.uniform(-0.6, 0.6)
        hv = round(hr)
        L.at(0.10, "HeartRateConnection", "HeartRateConnection.HeartRateDataUpdate heart rate value changed. "
                                          "Value: %d Device: Demo HR strap" % hv)
        hr_max = max(hr_max, hv)
        for i, f in enumerate((0.25, 0.55, 0.85)):
            meters += (prev + (kph - prev) * (i + 1) / 3) / 3.6 / 3
            L.at(f, "Workout", "SetMeters %d" % int(meters))
        r += 1
        L.at(0.95, "Workout", "Set current time (r) to %d from RunningTime %d and PauseOverrideTime 0" % (r, r))
        if rnd.random() < 0.02:
            L.at(0.97, "FitnessConsole", "Console heartbeat ok")
        L.wait(1)
    L.at(0.1, "FitPro", "Changed state from: %s to: WorkoutResults" % state)
    L.at(0.4, "FitPro", "Changed KPH to: 0.00")
    L.wait(30)
    L.at(0.0, "FitPro", "Changed state from: WorkoutResults to: Idle")
    L.flush()
    exp = dict(date=day.isoformat(), plan=plan, distance_m=int(meters), run_sec=r, pauses=pauses_done,
               hr_max=hr_max, splits=int(meters) // 1000, weight_kg="%g" % weight,
               start=(datetime.datetime.combine(day, start) + datetime.timedelta(seconds=63)).strftime("%H:%M"))
    return "\n".join(L.lines) + "\n", exp


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-o", "--outdir", default=".")
    ap.add_argument("--date", default="2026-01-15")
    ap.add_argument("--start", default="06:00")
    ap.add_argument("--plan", default="intervals", choices=sorted(PLANS))
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--weight", type=float, default=70.0)
    ap.add_argument("--expect", action="store_true")
    a = ap.parse_args()
    day = datetime.date.fromisoformat(a.date)
    start = datetime.datetime.strptime(a.start, "%H:%M").time()
    text, exp = generate(day, start, a.plan, a.seed, a.weight)
    os.makedirs(a.outdir, exist_ok=True)
    path = os.path.join(a.outdir, "%s_logs.txt" % day.isoformat())
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print("wrote %s (%s, %.2f km, %d s running, %d pauses, HR max %d)" % (
        path, a.plan, exp["distance_m"] / 1000, exp["run_sec"], exp["pauses"], exp["hr_max"]))
    if a.expect:
        with open(os.path.join(a.outdir, "%s_expect.properties" % day.isoformat()), "w", encoding="utf-8", newline="\n") as f:
            f.write("# generated by tools/gen_sample_log.py - values the tests check\n")
            for k, v in exp.items():
                f.write("%s=%s\n" % (k, v))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
