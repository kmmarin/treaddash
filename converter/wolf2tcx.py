#!/usr/bin/env python3
"""NordicTrack/iFit console log (/sdcard/.wolflogs/YYYY-MM-DD_logs[.0].txt) -> TCX treadmill run(s).

usage: wolf2tcx.py LOG [-o OUTDIR] [--last] [--tz Area/City]

Finds each workout in the day's log (FitPro state leaves Idle ... reaches WorkoutResults/Idle) and writes one
TCX per workout: <OUTDIR>/<date>_<HHMM>_treadmill.tcx. One trackpoint per second of running time, from the
app's own "Set current time (r) to N" ticks, with the latest SetMeters distance, heart rate (strap), watts and
incline. Pauses get no trackpoints, so moving time = the console's running time. Calories are estimated with
the ACSM running/walking equations from speed, grade and the logged body weight (the log has no calorie value).
Standard library only (runs on the Alexa bridge too). Prints one line per file written.
"""
import argparse, datetime, json, os, re, sys
from zoneinfo import ZoneInfo
from xml.sax.saxutils import escape

LINE = re.compile(r"^\[\d+\] \d+ (\d\d):(\d\d):(\d\d)\.(\d+) \[(\w+):([\w.]+)\] (.*)")
DEFAULT_WEIGHT_KG = 75.0  # used when the log has no "User Weight Kgs" line; --weight-kg overrides


def parse(path, tz):
    m = re.search(r"(\d{4})-(\d\d)-(\d\d)_logs", os.path.basename(path))
    if not m:
        sys.exit("log name must contain YYYY-MM-DD_logs")
    day = datetime.date(int(m.group(1)), int(m.group(2)), int(m.group(3)))
    try:
        zone = ZoneInfo(tz)
    except Exception:            # Windows Python without tzdata: use this machine's local zone
        zone = datetime.datetime.now().astimezone().tzinfo
    workouts, cur = [], None
    st = dict(meters=0.0, hr=0, watts=0, kph=0.0, grade=0.0, weight=None, state="Idle")
    last_t = None
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            m = LINE.match(line)
            if not m:
                continue
            hh, mm, ss, frac, lvl, cat, msg = m.groups()
            t = datetime.datetime.combine(day, datetime.time(int(hh), int(mm), int(ss),
                                                             int((frac + "000000")[:6])), zone)
            if last_t and t < last_t - datetime.timedelta(hours=12):
                t += datetime.timedelta(days=1)          # ran past midnight
            last_t = t
            if cat == "FitPro" and msg.startswith("Changed "):
                s = re.match(r"Changed state from: (\w+) to: (\w+)", msg)
                if s:
                    old, new = s.groups()
                    st["state"] = new
                    if old in ("Idle", "Unknown") and new in ("WarmUp", "Workout") and cur is None:
                        cur = dict(points=[], weight=st["weight"], pauses=0)
                        st.update(meters=0.0, hr=0)
                    elif cur is not None and new == "Paused":
                        cur["pauses"] += 1
                    elif cur is not None and new in ("WorkoutResults", "Idle"):
                        if cur["points"]:
                            workouts.append(cur)
                        cur = None
                    continue
                v = re.match(r"Changed (KPH|Grade|Watts) to: ([\d.]+)", msg)
                if v:
                    st[{"KPH": "kph", "Grade": "grade", "Watts": "watts"}[v.group(1)]] = float(v.group(2))
                continue
            if cat == "Workout":
                if msg.startswith("SetMeters "):
                    try:
                        st["meters"] = max(st["meters"], float(msg.split()[1])) if cur else float(msg.split()[1])
                    except (ValueError, IndexError):
                        pass
                    continue
                w = re.match(r"User Weight Kgs: ([\d.]+)", msg)
                if w:
                    st["weight"] = float(w.group(1))
                    if cur is not None and not cur["weight"]:
                        cur["weight"] = st["weight"]
                    continue
                r = re.match(r"Set current time \(r\) to (\d+)", msg)
                if r and cur is not None and st["state"] in ("WarmUp", "Workout"):
                    sec = int(r.group(1))
                    if cur["points"] and sec <= cur["points"][-1]["r"]:
                        continue
                    cur["points"].append(dict(r=sec, t=t, m=st["meters"], hr=int(st["hr"]), w=int(st["watts"]),
                                              kph=st["kph"], g=st["grade"]))
                    continue
            if cat == "HeartRateConnection":
                h = re.search(r"Value: (\d+)", msg)
                if h:
                    st["hr"] = int(h.group(1))
    if cur is not None and cur["points"]:
        cur["unfinished"] = True
        workouts.append(cur)
    return workouts


def iso(t):
    return t.astimezone(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.") + "%03dZ" % (t.microsecond // 1000)


def build(w):
    pts = w["points"]
    kg = w["weight"] or DEFAULT_WEIGHT_KG
    alt = kcal = 0.0
    prev = None
    rows = []
    for p in pts:
        if prev:
            dt = max(1, p["r"] - prev["r"])
            dm = max(0.0, p["m"] - prev["m"])
            v = dm / dt * 60.0                         # m/min
            g = prev["g"] / 100.0
            alt += dm * g
            vo2 = (0.2 * v + 0.9 * v * g + 3.5) if v > 134 else (0.1 * v + 1.8 * v * g + 3.5)   # ACSM, ml/kg/min
            kcal += vo2 * kg / 1000.0 * 5.0 * dt / 60.0
            spd = dm / dt
        else:
            spd = p["kph"] / 3.6
        rows.append((p, alt, spd))
        prev = p
    dist = pts[-1]["m"] - pts[0]["m"] if pts[0]["m"] < pts[-1]["m"] else pts[-1]["m"]
    dist = pts[-1]["m"]
    secs = pts[-1]["r"] - pts[0]["r"]
    hrs = [p["hr"] for p in pts if p["hr"] > 0]
    watts = [p["w"] for p in pts if p["w"] > 0]
    maxspd = max([s for _, _, s in rows] + [0.0])
    start = pts[0]["t"]
    o = ['<?xml version="1.0" encoding="UTF-8"?>',
         '<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2" '
         'xmlns:ns3="http://www.garmin.com/xmlschemas/ActivityExtension/v2" '
         'xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" '
         'xsi:schemaLocation="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2 '
         'http://www.garmin.com/xmlschemas/TrainingCenterDatabasev2.xsd">',
         '<Activities><Activity Sport="Running">', '<Id>%s</Id>' % iso(start),
         '<Lap StartTime="%s">' % iso(start),
         '<TotalTimeSeconds>%d</TotalTimeSeconds>' % secs,
         '<DistanceMeters>%.1f</DistanceMeters>' % dist,
         '<MaximumSpeed>%.3f</MaximumSpeed>' % maxspd,
         '<Calories>%d</Calories>' % round(kcal)]
    if hrs:
        o += ['<AverageHeartRateBpm><Value>%d</Value></AverageHeartRateBpm>' % round(sum(hrs) / len(hrs)),
              '<MaximumHeartRateBpm><Value>%d</Value></MaximumHeartRateBpm>' % max(hrs)]
    o += ['<Intensity>Active</Intensity>', '<TriggerMethod>Manual</TriggerMethod>', '<Track>']
    for p, a, s in rows:
        o.append('<Trackpoint><Time>%s</Time><AltitudeMeters>%.2f</AltitudeMeters><DistanceMeters>%.1f</DistanceMeters>'
                 % (iso(p["t"]), a, p["m"]))
        if p["hr"] > 0:
            o.append('<HeartRateBpm><Value>%d</Value></HeartRateBpm>' % p["hr"])
        o.append('<Extensions><ns3:TPX><ns3:Speed>%.3f</ns3:Speed>%s</ns3:TPX></Extensions></Trackpoint>'
                 % (s, ('<ns3:Watts>%d</ns3:Watts>' % p["w"]) if p["w"] else ''))
    o += ['</Track>',
          '<Extensions><ns3:LX><ns3:AvgSpeed>%.3f</ns3:AvgSpeed>%s</ns3:LX></Extensions>'
          % (dist / secs if secs else 0, ('<ns3:AvgWatts>%d</ns3:AvgWatts><ns3:MaxWatts>%d</ns3:MaxWatts>'
                                          % (round(sum(watts) / len(watts)), max(watts))) if watts else ''),
          '</Lap>', '<Notes>%s</Notes>' % escape("NordicTrack treadmill run (from console log)"),
          '<Creator xsi:type="Device_t"><Name>NordicTrack treadmill</Name><UnitId>0</UnitId><ProductID>0</ProductID>'
          '<Version><VersionMajor>1</VersionMajor><VersionMinor>0</VersionMinor></Version></Creator>',
          '</Activity></Activities></TrainingCenterDatabase>']
    summary = dict(start=start, secs=secs, dist=dist, kcal=kcal, hr_avg=(sum(hrs) / len(hrs)) if hrs else 0,
                   hr_max=max(hrs) if hrs else 0, climb=alt, pauses=w["pauses"], points=len(rows),
                   unfinished=w.get("unfinished", False))
    return "\n".join(o) + "\n", summary


EFFORTS = [("1k", 1000), ("3k", 3000), ("5k", 5000), ("10k", 10000), ("15k", 15000), ("16.1k", 16093.4),
           ("21.1k", 21097.5)]


def _interp(x0, y0, x1, y1, x):
    return y0 if x1 == x0 else y0 + (y1 - y0) * (x - x0) / (x1 - x0)


def best_efforts(pts):
    """Fastest continuous segment of each distance in running time (pauses have no points, so they don't count).
    Piecewise-linear distance(r): the optimum has one end on a sample, so try every sample as the end (start
    interpolated) and every sample as the start (end interpolated)."""
    r = [p["r"] for p in pts]
    m = [p["m"] for p in pts]
    n = len(pts)
    out = {}
    for key, d in EFFORTS:
        if m[-1] - m[0] < d:
            continue
        best = None
        i = 0                                       # end on sample j: start where m = m[j]-d
        for j in range(n):
            target = m[j] - d
            if target < m[0]:
                continue
            while i + 1 < j and m[i + 1] <= target:
                i += 1
            if m[i] > target:
                continue
            k = i                                   # last sample with m <= target; start between k and k+1
            rs = r[k] if m[k] == target or k + 1 >= n else _interp(m[k], r[k], m[k + 1], r[k + 1], target)
            t = r[j] - rs                           # k is the LAST sample <= target, so flat stretches start late
            if best is None or t < best:
                best = t
        j = 0                                       # start on sample i: end where m = m[i]+d
        for i in range(n):
            target = m[i] + d
            if target > m[-1]:
                break
            if j < i:
                j = i
            while m[j] < target:
                j += 1
            re_ = r[j] if m[j] == target else _interp(m[j - 1], r[j - 1], m[j], r[j], target)
            # earliest end: m[j-1] < target <= m[j]
            t = re_ - r[i]
            if best is None or t < best:
                best = t
        out[key] = round(best, 1)
    return out


def detail(pts):
    """Downsampled series (~every 5 s of running), per-km splits and best efforts for the dash detail page."""
    r0, m0 = pts[0]["r"], pts[0]["m"]
    series, alt, prev, nxt = [], 0.0, None, None
    for p in pts:
        if prev:
            alt += max(0.0, p["m"] - prev["m"]) * prev["g"] / 100.0
        if nxt is None or p["r"] >= nxt or p is pts[-1]:
            kph = p["kph"]
            if not kph and prev and p["r"] > prev["r"]:
                kph = (p["m"] - prev["m"]) / (p["r"] - prev["r"]) * 3.6
            series.append([p["r"] - r0, round(p["m"] / 1000, 4), round(kph, 1), p["hr"], round(p["g"], 1), round(alt, 1)])
            nxt = p["r"] + 5
        prev = p
    # splits: running time at each whole km, interpolated
    splits, last_r, k, hrs, i = [], r0, 1, [], 0
    total = pts[-1]["m"]
    for idx, p in enumerate(pts):
        while p["m"] >= k * 1000 and idx > 0:
            q = pts[idx - 1]
            rk = _interp(q["m"], q["r"], p["m"], p["r"], k * 1000) if p["m"] > q["m"] else p["r"]
            splits.append({"km": k, "secs": round(rk - last_r, 1),
                           "hr": round(sum(hrs) / len(hrs)) if hrs else 0})
            last_r, k, hrs = rk, k + 1, []
        if p["hr"] > 0:
            hrs.append(p["hr"])
    rest = total - (k - 1) * 1000
    if rest >= 10 and pts[-1]["r"] > last_r:
        splits.append({"km": k, "secs": round(pts[-1]["r"] - last_r, 1), "hr": round(sum(hrs) / len(hrs)) if hrs else 0,
                       "partial": round(rest / 1000, 3)})
    return {"cols": ["s", "km", "kph", "hr", "grade", "climb"], "series": series, "splits": splits,
            "best": best_efforts(pts)}


def write_json(path, obj):
    with open(path + ".tmp", "w", encoding="utf-8") as f:
        json.dump(obj, f, separators=(",", ":"))
    os.replace(path + ".tmp", path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("log")
    ap.add_argument("-o", "--outdir", default=".")
    ap.add_argument("--last", action="store_true", help="only the day's last finished workout")
    ap.add_argument("--min-seconds", type=int, default=120, help="skip shorter workouts")
    ap.add_argument("--tz", default=None, help="console time zone, e.g. Europe/Berlin (default: this computer's)")
    ap.add_argument("--weight-kg", type=float, default=None, help="body weight for the calorie estimate when the log has none")
    a = ap.parse_args()
    if a.weight_kg:
        globals()["DEFAULT_WEIGHT_KG"] = a.weight_kg
    ws = [w for w in parse(a.log, a.tz) if w["points"][-1]["r"] - w["points"][0]["r"] >= a.min_seconds]
    if a.last:
        ws = [w for w in ws if not w.get("unfinished")][-1:]
    if not ws:
        print("no workout found")
        return 1
    os.makedirs(a.outdir, exist_ok=True)
    for w in ws:
        xml, s = build(w)
        name = os.path.join(a.outdir, s["start"].strftime("%Y-%m-%d_%H%M") + "_treadmill.tcx")
        with open(name + ".tmp", "w", encoding="utf-8") as f:
            f.write(xml)
        os.replace(name + ".tmp", name)
        det = detail(w["points"])
        write_json(name[:-4] + ".detail.json", det)       # series/splits/efforts for the dash detail page
        side = name[:-4] + ".json"                       # summary for the dash history page (kept small)
        write_json(side, {"file": os.path.basename(name), "start": s["start"].isoformat(timespec="seconds"),
                          "secs": s["secs"], "meters": round(s["dist"], 1), "kcal": round(s["kcal"]),
                          "hr_avg": round(s["hr_avg"]), "hr_max": s["hr_max"], "climb": round(s["climb"]),
                          "pauses": s["pauses"], "unfinished": s["unfinished"], "best": det["best"]})
        pace = s["secs"] / (s["dist"] / 1000) if s["dist"] else 0
        print("%s  %s  %.2f km  %d:%02d:%02d  %d:%02d/km  HR avg %d max %d  %d kcal  climb %d m  pauses %d%s" % (
            name, s["start"].strftime("%H:%M"), s["dist"] / 1000, s["secs"] // 3600, s["secs"] % 3600 // 60,
            s["secs"] % 60, pace // 60, pace % 60, round(s["hr_avg"]), s["hr_max"], round(s["kcal"]), s["climb"],
            s["pauses"], "  (UNFINISHED)" if s["unfinished"] else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
