package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Turns Session/ProgramRunner state into display strings + colours (ARGB ints) so the Android UI only draws.
 * No Android imports.
 */
public final class Display {
    private Display() {}

    // colours
    public static final int WHITE = 0xFFF2F2F2, GREY = 0xFF9AA0A6, DIM = 0xFF5F6368;
    public static final int BLUE = 0xFF4FC3F7, GREEN = 0xFF4CD964, YELLOW = 0xFFFFD54F, ORANGE = 0xFFFF9F43,
            RED = 0xFFFF5252, PURPLE = 0xFFB388FF;
    /** Apple Fitness zone colours: Z1 blue, Z2 green, Z3 yellow, Z4 orange, Z5 red ([0] = no HR) */
    public static final int[] ZONE_COLORS = {GREY, 0xFF3D8BF7, 0xFF5FCB63, 0xFFF4E04D, 0xFFF2994A, 0xFFEB5757};
    public static final int MAGENTA = 0xFFFF4FD8;
    /** pace vs median: within +-2 % = on pace */
    public static final double ON_PACE = 0.02;
    public static final int[] KIND_COLORS = {BLUE, ORANGE, GREEN, PURPLE};

    // stat ids (order = default order)
    public static final int TIME = 0, DISTANCE = 1, PACE = 2, SPEED = 3, AVG_PACE = 4, HR = 5, HR_ZONE = 6,
            INCLINE = 7, CLIMB = 8, SPLIT = 9, LAPS = 10, CALORIES = 11, GOAL = 12, WATTS = 13, CLOCK = 14,
            LAST_KM = 15, ZONES = 16, SPLIT_VAR = 17, HR_ZONES = 18, PACE_RING = 19, LAP_RING = 20,
            DIST_PACE = 21, PB = 22, FITNESS = 23;
    public static final int COUNT = 24;
    public static final String[] NAMES = {"Running time", "Distance", "Current pace", "Speed", "Average pace",
            "Heart rate", "HR zone", "Incline", "Climb", "Current km split", "Last km splits", "Calories (est.)",
            "Goal projection", "Watts", "Clock", "Last 1 km pace", "Time in HR zones", "Split variation", "Heart Rate Zones", "Km pace ring", "400 m lap ring", "Distance · Pace", "Personal best", "Fitness · Fatigue · Form"};
    public static final boolean[] DEFAULT_SHOWN = {true, true, true, true, true, true, true, true, true, true, true,
            true, true, false, true, true, true, true, true, true, true, true, true, false};

    public static final class Tile {
        public String label = "", value = "--", unit = "", sub = "";
        public int color = WHITE;
        public List<String> lines;      // for the laps tile
        public List<Integer> lineColors; // per-line colours (PB tile), null = default
        public String extra;            // HR zones tile: "VO2max est. 38.3 Good · 5k 25:00" (0.18)
        public int extraColor = WHITE;
        public double[] sparkA, sparkB;  // fitness tile: CTL and ATL of the last 42 days
        public int bestLine = -1;
        public int[] zoneSec;           // for the zones tiles: seconds in Z1..Z5 at [1..5], null without HR
        public int id;
        public String region;           // state.json: main / insights / behind / grid (set by the UI)
        public String value2 = "", unit2 = "", label2 = "";   // Distance · Pace: the second value
        public int liveColor = WHITE;   // PB tile: colour of the live line (sub)
        public String flash;            // PB tile: "NEW PR! ..." while flashing (null = not)
        public int span = 1;            // grid columns this tile wants
        // heart rate zones tile
        public int zone;                // current zone 0..5
        public String[] zoneRange;      // [1..5] "≤134", "135–145", ...
        // split variation / km pace ring: completed km splits (s, -1 = unknown), their median + best
        public double[] splits, splitWatts, splitHr;
        public double median, best = -1;
        public int bestIdx = -1;
        public double partial = -1;     // current km: projected seconds (-1 = none)
        public double partialFrac;      // current km: fraction of 1000 m done
        public boolean overlayHr;       // split variation overlay: heart rate instead of watts
        public int slots;               // km pace ring: goal km slots (0 = no goal)
        // 400 m lap ring
        public boolean hasLap;          // lap ring data present
        public int lap, lapOf;          // COMPLETED 400 m laps (floor(distance / 400)) / goal laps (0 = no goal)
        public double lapFrac, lapProj = -1, lapLast = -1, lapBest = -1, lapMedian, lapDelta;
        public int lapColor = GREY, lapProjColor = WHITE;
        public String pace = "";        // current pace text
        public double[] predSec;        // lap tile: finish time per Session.PRED_M at the average pace (or actual)
        public boolean[] predDone;      // ... the distance is already run: predSec = the actual (interpolated) time
    }

    /** what a tile needs besides the session */
    public static final class Opt {
        public int maxHr = 185;
        public double goalM;
        public int nowTodMs = -1;       // clock: ms since midnight, -1 = the time of the last log line (replay)
        public Zones zones;             // null = % of maxHr
        public boolean splitHr;         // split variation: show HR instead of power
        public PbStore pbs;             // personal bests (PB tile)
        public java.util.List<AvgBest.Run> avgRuns;   // 0.18: past workouts for the Avg pace tile's best
        public String today = "";      // yyyy-MM-dd (to skip the live workout in avgRuns)
        /** 0.18 VO2max est. (VDOT): the runner's age (-1 = unknown) and sex for the category */
        public int age = -1;
        public java.util.List<Vo2.Run> vdotRuns;   // the runner's workouts' vdot_run (trends file)
        public double nonEx = Double.NaN;          // Jackson non-exercise VO2max (Fitness), NaN = no age / BMI
        public java.util.Map<String, Double> loads;  // date -> TRIMP (trends file) for fitness / fatigue / form
        public String sex = "";
        public String pbFlash;          // NEW PR text while the tile flashes
        public String runner;           // the active runner profile's name (PB tile header), null = do not show
    }

    public static Tile tile(int id, Session s, int maxHr, double goalM) { return tile(id, s, maxHr, goalM, -1); }

    public static Tile tile(int id, Session s, int maxHr, double goalM, int nowTodMs) {
        Opt o = new Opt();
        o.maxHr = maxHr; o.goalM = goalM; o.nowTodMs = nowTodMs;
        return tile(id, s, o);
    }

    public static Tile tile(int id, Session s, Opt o) {
        int maxHr = o.maxHr, nowTodMs = o.nowTodMs;
        double goalM = o.goalM;
        Zones zs = o.zones != null ? o.zones : Zones.pct(maxHr);
        Tile t = new Tile();
        t.id = id;
        t.span = span(id);
        boolean have = s.active || s.finished;
        t.label = NAMES[id];
        switch (id) {
            case TIME:
                t.label = "Time";
                if (have) t.value = Fmt.dur(s.runSec);
                if (s.pauses > 0) t.sub = s.pauses + (s.pauses == 1 ? " pause" : " pauses");
                break;
            case DISTANCE:
                t.unit = "km";
                if (have) t.value = Fmt.km(s.meters);
                break;
            case PACE:
                t.label = "Pace"; t.unit = "/km";
                if (s.moving()) t.value = Fmt.pace(s.pace());
                break;
            case SPEED:
                t.unit = "km/h";
                if (s.active) t.value = Fmt.kph(s.moving() ? s.kph : 0);
                if (have && s.maxKph > 0) t.sub = "max " + Fmt.kph(s.maxKph);
                break;
            case AVG_PACE:
                t.label = "Avg pace"; t.unit = "/km";
                if (have) {
                    t.value = Fmt.pace(s.avgPace());
                    if (s.avgPace() > 0) t.sub = "avg " + Fmt.kph(3600.0 / s.avgPace()) + " km/h";
                    AvgBest.Best ab = AvgBest.best(o.avgRuns, s.meters, o.today, s.active ? s.startTodMs : -1);
                    if (ab != null) {
                        t.sub += (t.sub.length() > 0 ? " · " : "") + "best " + Fmt.pace(ab.run.pace()) + " " + PbStore.shortDate(ab.run.day) + (ab.fallback ? " (≥3 km)" : "");
                        if (s.avgPace() > 0 && s.meters >= 200 && s.avgPace() < ab.run.pace()) t.color = GREEN;
                    }
                }
                break;
            case HR:
                t.unit = "bpm";
                if (s.finished && s.hrN > 0) { t.label = "Heart rate (avg)"; t.value = String.valueOf(s.hrAvg()); }
                else if (s.hr > 0) t.value = String.valueOf(s.hr);
                if (s.hrN > 0) t.sub = "avg " + s.hrAvg() + " · max " + s.hrMax;
                t.color = zs.zone(s.hr) == 0 ? WHITE : ZONE_COLORS[zs.zone(s.hr)];
                break;
            case HR_ZONE: {
                int z = zs.zone(s.hr);
                if (z > 0) {
                    t.value = "Z" + z;
                    t.color = ZONE_COLORS[z];
                    t.sub = zs.pctMode ? Math.round(s.hr * 100.0 / maxHr) + "% of max " + maxHr
                            : Zones.NAMES[z] + " · " + zs.range(z) + " bpm";
                } else t.sub = zs.pctMode ? "max HR " + maxHr : "bpm zones";
                break;
            }
            case INCLINE:
                t.unit = "%";
                t.value = s.active || s.finished ? Fmt.one(s.grade) : "--";
                break;
            case CLIMB:
                t.unit = "m";
                if (have) t.value = String.valueOf(Math.round(s.climbM));
                break;
            case SPLIT: {
                int k = s.splits.size() + 1;
                t.label = "Km " + k;
                if (have && !s.finished) {
                    t.value = Fmt.dur(s.curSplitSec());
                    double pr = s.curSplitProjected();
                    t.sub = Math.round(s.curSplitM()) + " m" + (pr > 0 && s.moving() ? " · proj " + Fmt.dur(pr) : "");
                } else if (s.finished && !s.splits.isEmpty()) {
                    t.label = "Last km";
                    double last = s.splits.get(s.splits.size() - 1);
                    t.value = last >= 0 ? Fmt.dur(last) : "--";
                }
                break;
            }
            case LAPS: {
                t.label = "Km splits";
                t.lines = new ArrayList<String>();
                double best = 1e9;
                for (int i = 0; i < s.splits.size(); i++) {
                    double d = s.splits.get(i);
                    t.lines.add(String.format(Locale.US, "%2d  %s", i + 1, d >= 0 ? Fmt.dur(d) : "--:--"));
                    if (d > 0 && d < best) { best = d; t.bestLine = i; }
                }
                if (t.lines.isEmpty()) t.value = "--";
                break;
            }
            case CALORIES:
                t.label = "Calories"; t.unit = "kcal";
                if (have) t.value = String.valueOf(Math.round(s.kcal));
                t.sub = s.profileKg > 0 ? "est. · " + String.format(java.util.Locale.US, "%.1f", s.profileKg) + " kg (runner)" : s.weightKg > 0 ? "est. · " + Math.round(s.weightKg) + " kg" : "est. · 75 kg default";
                break;
            case GOAL: {
                if (goalM <= 0) { t.label = "Goal"; t.sub = "set a goal in Tiles"; break; }
                t.label = "Goal " + Fmt.length(true, goalM);
                if (!have) break;
                if (s.meters >= goalM) {
                    t.value = "Done"; t.color = GREEN; t.sub = "reached";
                    break;
                }
                double fin = s.projectFinish(goalM);
                if (fin > 0) {
                    t.value = Fmt.dur(fin);
                    t.sub = "at " + Fmt.pace(fin / (goalM / 1000.0)) + "/km · " + Fmt.dur(fin - s.runSec) + " to go";
                }
                break;
            }
            case WATTS:
                t.unit = "W";
                if (s.active && s.watts > 0) t.value = String.valueOf(Math.round(s.watts));
                break;
            case CLOCK: {
                int now = nowTodMs >= 0 ? nowTodMs : s.timeOfDayMs;
                if (now >= 0) t.value = hhmm(now);
                if ((s.active || s.finished) && s.startTodMs >= 0) t.sub = "started " + hhmm(s.startTodMs);
                break;
            }
            case LAST_KM: {
                t.label = "Last 1 km"; t.unit = "/km";
                double lp = have ? s.lastKmPace() : 0;
                if (lp > 0) {
                    t.value = Fmt.pace(lp);
                    double cov = s.lastKmM();
                    t.sub = Fmt.kph(3600.0 / lp) + " km/h" + (cov < 999.5 ? " · over " + Math.round(cov) + " m" : "");
                }
                break;
            }
            case ZONES: {
                t.label = "Time in zones";
                if (!have || s.hrSec <= 0) { t.sub = "no heart rate"; break; }
                int[] z = s.zoneSec(zs);
                t.zoneSec = z;
                int top = 1;
                for (int k = 2; k <= 5; k++) if (z[k] > z[top]) top = k;
                t.value = "Z" + top;            // text fallback (phone page): the zone with the most time
                t.color = ZONE_COLORS[top];
                StringBuilder b = new StringBuilder();
                for (int k = 1; k <= 5; k++) { if (k > 1) b.append(" · "); b.append(zoneMin(z[k])); }
                t.sub = b.append(" min").toString();
                break;
            }
            case SPLIT_VAR: {
                t.span = 2;
                fillSplits(t, s);
                if (t.best <= 0) { t.sub = "after 1 km"; break; }
                t.value = Fmt.pace(t.median); t.unit = "/km";
                t.sub = "median · best " + Fmt.pace(t.best) + "/km";
                boolean anyW = false;
                for (double w : t.splitWatts) if (w > 0) anyW = true;
                t.overlayHr = o.splitHr || !anyW;
                break;
            }
            case HR_ZONES: {
                t.span = 2;
                t.zoneSec = s.zoneSec(zs);
                t.zone = zs.zone(s.hr);
                t.zoneRange = new String[6];
                for (int k = 1; k <= 5; k++) t.zoneRange[k] = zs.range(k);
                t.unit = "bpm";
                if (s.hr > 0) { t.value = String.valueOf(s.hr); t.color = ZONE_COLORS[t.zone]; }
                t.sub = t.zone > 0 ? "Zone " + t.zone + " · " + Zones.NAMES[t.zone] : (zs.pctMode ? "% of max " + maxHr : "bpm zones");
                { t.extra = vo2Text(s, o); t.extraColor = vo2NewHigh(s, o) ? GREEN : WHITE; if (s.active || s.finished) t.sub += " · " + t.extra; }
                break;
            }
            case PACE_RING: {
                t.span = 2;
                t.label = "Km pace";
                fillSplits(t, s);
                t.slots = goalM > 0 ? (int) Math.ceil(goalM / 1000.0 - 1e-9) : 0;
                if (t.partial > 0) t.value = Fmt.pace(t.partial);
                t.unit = "/km";
                if (have) t.sub = s.finished ? "finished" : "km " + (s.splits.size() + 1);
                break;
            }
            case LAP_RING: {
                t.label = "400 m lap";
                if (!have) break;
                int n = s.laps.size();
                double[] lv = new double[n];
                for (int i = 0; i < n; i++) lv[i] = s.laps.get(i);
                t.lapMedian = median(lv);
                for (double d : lv) if (d > 0 && (t.lapBest < 0 || d < t.lapBest)) t.lapBest = d;
                if (n > 0) t.lapLast = lv[n - 1];
                t.hasLap = true;
                t.lap = n;
                t.lapOf = goalM > 0 ? (int) Math.ceil(goalM / Session.LAP_M - 1e-9) : 0;
                t.lapFrac = s.finished ? 0 : Math.min(1, s.curLapM() / Session.LAP_M);
                double pr = s.curLapProjected();
                if (pr > 0) {
                    t.lapProj = pr;
                    t.value = Fmt.dur(pr);
                    if (t.lapLast > 0) {
                        t.lapDelta = pr - t.lapLast;
                        t.lapProjColor = t.lapDelta < 0 ? GREEN : t.lapDelta > 0 ? ORANGE : WHITE;
                    }
                    t.lapColor = t.lapMedian > 0 ? paceColor(Session.LAP_M / (s.kph / 3.6), t.lapMedian) : BLUE;
                }
                t.pace = s.moving() ? Fmt.pace(s.pace()) + " /km" : "";
                double ap = s.avgPace();
                t.predSec = new double[Session.PRED_M.length];
                t.predDone = new boolean[Session.PRED_M.length];
                for (int k = 0; k < t.predSec.length; k++) {
                    t.predDone[k] = s.predAt[k] >= 0 || s.meters >= Session.PRED_M[k];   // passed (time unknown if picked up mid-run)
                    t.predSec[k] = s.predAt[k] >= 0 ? s.predAt[k] : t.predDone[k] ? -1 : ap > 0 ? ap * Session.PRED_M[k] / 1000.0 : -1;
                }
                t.sub = "Lap " + t.lap + (t.lapOf > 0 ? " / " + t.lapOf : "")
                        + (t.lapLast > 0 ? " · last " + Fmt.dur(t.lapLast) : "") + (t.lapBest > 0 ? " · best " + Fmt.dur(t.lapBest) : "");
                break;
            }
            case DIST_PACE: {
                t.label = "Distance"; t.label2 = "Pace";
                t.unit = "km"; t.unit2 = "/km";
                if (have) t.value = Fmt.km(s.meters);
                t.value2 = s.moving() ? Fmt.pace(s.pace()) : "--";
                break;
            }
            case FITNESS: {
                t.label = "Fitness · Fatigue · Form";
                java.util.Map<String, Double> lm = loadsNow(s, o);
                java.util.List<Fitness.Day> ds = Fitness.series(lm, o.today);
                if (ds.isEmpty()) { t.sub = "no workouts with heart rate yet"; break; }
                Fitness.Day d = ds.get(ds.size() - 1);
                t.value = String.format(java.util.Locale.US, "%.0f · %.0f", d.ctl, d.atl);
                t.unit = "CTL · ATL";
                t.sub = String.format(java.util.Locale.US, "Form %+.0f %s", d.tsb, Fitness.formWord(d.tsb))
                        + (s.active ? String.format(java.util.Locale.US, " · today TRIMP %.0f", lm.containsKey(o.today) ? lm.get(o.today) : 0) : "");
                t.color = d.tsb > 5 ? GREEN : d.tsb >= -10 ? WHITE : d.tsb >= -30 ? YELLOW : ORANGE;
                int n = Math.min(42, ds.size());
                t.sparkA = new double[n]; t.sparkB = new double[n];
                for (int i = 0; i < n; i++) { Fitness.Day x = ds.get(ds.size() - n + i); t.sparkA[i] = x.ctl; t.sparkB[i] = x.atl; }
                break;
            }
            case PB:
                pbTile(t, s, o.pbs, o.pbFlash);
                if (o.runner != null && o.runner.length() > 0) t.label = "Personal best · " + o.runner;
                break;
            default:
                break;
        }
        return t;
    }

    /** distance "in play": the smallest PB distance not yet reached in this run (5k before a run, -1 = none) */
    public static int inPlay(Session s) {
        if (!(s.active || s.finished)) return BestEfforts.indexOf(5000);
        for (int i = 0; i < BestEfforts.DISTS.length; i++) if (BestEfforts.DISTS[i] > s.meters) return i;
        return -1;
    }

    /**
     * Personal best tile (0.18): one line per PB distance, each with its own live readout for the current cycle of
     * that distance (PbCycle: 1k restarts every km, 5k at 5, 10 km, ...): "5k 25:00 Jan 15 · 26:00 +1:00", green
     * when on pace to beat the PB, orange otherwise; yellow for a fresh cycle (too early to judge) and for 12 s after a
     * cycle completes ("5k 25:00 Jan 15 · ✓ 26:00"). The longest-run line shows the current distance. The NEW PR flash takes the top line.
     */
    static void pbTile(Tile t, Session s, PbStore st, String flash) {
        t.label = "Personal best";
        t.lines = new ArrayList<String>();
        t.lineColors = new ArrayList<Integer>();
        if (st == null) { t.sub = "reading your logs…"; t.value = "--"; return; }
        boolean live = s.active && s.runSec > 0;
        for (int i = 0; i < BestEfforts.DISTS.length; i++) {
            PbStore.Pb p = st.get(i);
            if (p == null) continue;
            String base = pbLine(i, p);
            int col = 0xFFC8CCD0;
            if (live) {
                double done = s.cycle.justDone(i, s.runSec);
                if (done > 0) {
                    base += " · ✓ " + Fmt.dur(done);
                    col = YELLOW;                       // just finished: yellow, then a new cycle
                } else {
                    double proj = s.moving() || s.paused() ? s.cycle.projection(i, s.runSec, s.meters, s.moving() ? s.kph : 0) : -1;
                    if (proj > 0) {
                        base += " · " + Fmt.dur(proj) + " " + gapText(proj - p.s);
                        col = s.cycle.fresh(i, s.runSec, s.meters) ? YELLOW : proj < p.s ? GREEN : ORANGE;
                    }
                }
            }
            t.lines.add(base);
            t.lineColors.add(col);
        }
        if (st.longestM > 0) {
            String d = PbStore.shortDate(st.longestDate);
            String l = "Longest " + Fmt.km(st.longestM) + " km" + (d.length() > 0 ? " " + d : "");
            int col = 0xFFC8CCD0;
            if (live) { l += " · now " + Fmt.km(s.meters); col = s.meters > st.longestM ? GREEN : WHITE; }
            t.lines.add(l);
            t.lineColors.add(col);
        }
        if (flash != null) { t.flash = flash; t.sub = flash; t.liveColor = YELLOW; }
        t.value = t.lines.isEmpty() ? "--" : "";
        if (t.lines.isEmpty() && (t.sub == null || t.sub.length() == 0)) t.sub = "No runs yet: PBs start with the first run";
    }

    /** "5k 25:00 Jan 15" */
    static String pbLine(int i, PbStore.Pb p) {
        String d = PbStore.shortDate(p.date);
        return BestEfforts.NAMES[i] + " " + Fmt.dur(p.s) + (d.length() > 0 ? " " + d : "");
    }

    /** "+1:00" / "−12 s" */
    static String gapText(double dd) {
        return Math.abs(dd) >= 60 ? (dd < 0 ? "−" : "+") + Fmt.dur(Math.abs(dd)) : (dd < 0 ? "−" : "+") + Math.round(Math.abs(dd)) + " s";
    }
    /** VO2max est. now: the 90-day rolling best vdot_run (skipping the live workout) */
    public static Vo2.Run vo2Est(Session s, Opt o) {
        return Vo2.rolling(o.vdotRuns, o.today, s.active || s.finished ? s.startTodMs : -1);
    }

    /** this run's best VDOT so far (null under 3 km) */
    public static Vo2.Run vo2Live(Session s, Opt o) {
        return s.active || s.finished ? Vo2.best(s.best, o.today, s.startTodMs) : null;
    }

    /** daily loads with the live workout's TRIMP so far added to today */
    public static java.util.Map<String, Double> loadsNow(Session s, Opt o) {
        java.util.Map<String, Double> lm = new java.util.TreeMap<String, Double>();
        if (o.loads != null) lm.putAll(o.loads);
        if (s.active && s.trimp > 0) lm.put(o.today, (lm.containsKey(o.today) ? lm.get(o.today) : 0) + s.trimp);
        return lm;
    }

    /** today's fitness / fatigue / form (null = no data) */
    public static Fitness.Day fitnessToday(Session s, Opt o) {
        java.util.List<Fitness.Day> ds = Fitness.series(loadsNow(s, o), o.today);
        return ds.isEmpty() ? null : ds.get(ds.size() - 1);
    }

    /** the performance part: this run's best VDOT when it beats the 90-day best, else the 90-day best (null = none) */
    public static Vo2.Run vo2Perf(Session s, Opt o) {
        Vo2.Run e = vo2Est(s, o), l = vo2Live(s, o);
        return l != null && (e == null || l.vdot > e.vdot) ? l : e;
    }

    /** VO2max est. = 0.8 VDOT + 0.2 non-exercise (Fitness.blend); NaN when neither exists */
    public static double vo2Value(Session s, Opt o) {
        Vo2.Run p = vo2Perf(s, o);
        return Fitness.blend(p == null ? Double.NaN : p.vdot, o.nonEx);
    }

    /** "VO2max est. 38.6 Good · 38.3 from 5k 25:00 Jan 15 · 40.0 from profile" */
    public static String vo2Text(Session s, Opt o) {
        Vo2.Run p = vo2Perf(s, o);
        double v = vo2Value(s, o);
        if (Double.isNaN(v)) return "VO2max est. --";
        String c = Vo2.category(v, o.age, o.sex);
        StringBuilder b = new StringBuilder("VO2max est. ").append(String.format(java.util.Locale.US, "%.1f", v));
        if (vo2NewHigh(s, o)) b.append(" new high!"); else if (c.length() > 0) b.append(' ').append(c);
        if (p != null) b.append(" · ").append(String.format(java.util.Locale.US, "%.1f", p.vdot)).append(" from ").append(p.effort);
        if (!Double.isNaN(o.nonEx)) b.append(" · ").append(String.format(java.util.Locale.US, "%.1f", o.nonEx)).append(" from profile");
        if (p == null) b.append(" (no recent hard run)");
        return b.toString();
    }
    public static boolean vo2NewHigh(Session s, Opt o) {
        Vo2.Run e = vo2Est(s, o), l = vo2Live(s, o);
        return l != null && (e == null || l.vdot > e.vdot);
    }
    static double p0(PbStore.Pb p) { return p == null ? 0 : p.s; }

    static String dateTag(String iso) { String d = PbStore.shortDate(iso); return d.length() > 0 ? " (" + d + ")" : ""; }

    /** grid columns a tile wants: Split variation is 2 wide, the ring charts fit one cell (0.8) */
    public static int span(int id) { return id == SPLIT_VAR ? 2 : 1; }

    /** "+2.1" / "−1.4" */
    public static String delta(double d) {
        return (d < 0 ? "−" : "+") + String.format(Locale.US, "%.1f", Math.abs(d));
    }

    /** completed km splits + median/best + the current km's projection */
    static void fillSplits(Tile t, Session s) {
        int n = s.splits.size();
        t.splits = new double[n]; t.splitWatts = new double[n]; t.splitHr = new double[n];
        for (int i = 0; i < n; i++) {
            t.splits[i] = s.splits.get(i);
            t.splitWatts[i] = i < s.splitWatts.size() ? s.splitWatts.get(i) : 0;
            t.splitHr[i] = i < s.splitHr.size() ? s.splitHr.get(i) : 0;
        }
        t.median = median(t.splits);
        for (int i = 0; i < n; i++) if (t.splits[i] > 0 && (t.best < 0 || t.splits[i] < t.best)) { t.best = t.splits[i]; t.bestIdx = i; }
        if (s.active && !s.finished) {
            t.partialFrac = Math.min(1, s.curSplitM() / 1000.0);
            double pr = s.moving() ? s.curSplitProjected() : 0;
            t.partial = pr > 0 ? pr : -1;
        }
    }

    /** median of the known (> 0) values, 0 when none */
    public static double median(double[] v) {
        int k = 0;
        double[] a = new double[v.length];
        for (double d : v) if (d > 0) a[k++] = d;
        if (k == 0) return 0;
        java.util.Arrays.sort(a, 0, k);
        return k % 2 == 1 ? a[k / 2] : (a[k / 2 - 1] + a[k / 2]) / 2.0;
    }

    /** -1 faster than the median by more than 2 %, 0 on pace, +1 slower */
    public static int vsMedian(double sec, double median) {
        if (!(sec > 0) || !(median > 0)) return 0;
        double d = (sec - median) / median;
        return d < -ON_PACE ? -1 : d > ON_PACE ? 1 : 0;
    }

    /** pace colour vs the median: grey within 2 %, light->deep blue when faster, light->deep orange when slower
     *  (deepest at 10 % off) */
    public static int paceColor(double sec, double median) {
        int c = vsMedian(sec, median);
        if (c == 0) return 0xFF8A9096;
        double d = Math.min(1, (Math.abs(sec - median) / median - ON_PACE) / 0.08);
        return c < 0 ? mix(0xFF9EDCFA, 0xFF1E7FE0, d) : mix(0xFFFFC890, 0xFFE8590C, d);
    }

    static int mix(int a, int b, double f) {
        int r = (int) Math.round(((a >> 16) & 255) * (1 - f) + ((b >> 16) & 255) * f);
        int g = (int) Math.round(((a >> 8) & 255) * (1 - f) + ((b >> 8) & 255) * f);
        int bl = (int) Math.round((a & 255) * (1 - f) + (b & 255) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** "HH:MM" 24 h from ms since midnight */
    public static String hhmm(int ms) {
        int m = (ms / 60000) % 1440;
        return Fmt.two(m / 60) + ":" + Fmt.two(m % 60);
    }

    /** header fan readout value, iFit's words: "--" (not seen in the log yet), "Off", "Low", "Medium", "High", "Auto" */
    public static String fanText(String fan) { return fan == null || fan.isEmpty() ? "--" : fan; }

    /** fan value colour: dim when unknown, grey when off, blue when running (any level or Auto) */
    public static int fanColor(String fan) {
        if (fan == null || fan.isEmpty()) return DIM;
        return "Off".equals(fan) ? GREY : BLUE;
    }

    /** whole minutes for a zone bar: "0", "12" */
    public static String zoneMin(int sec) { return String.valueOf((int) Math.round(sec / 60.0)); }

    /** Program card strings */
    public static final class Card {
        public String title = "", stepNo = "", main = "", waiting = "", left = "", delta = "", next = "";
        public int deltaColor = WHITE, kindColor = BLUE;
        public double progress;
        public boolean isWaiting, done;
        public boolean isHr;            // heart-rate step
        public String hrLine = "";      // "HR 141 bpm · 82 % in band"
        public boolean isTest;          // max HR test: peak box
        public int peak, curHr;
        public String peakSub = "";     // "at 17:20" / "resting HR 58"
        public List<String> summary;      // when done
        public List<Integer> summaryColors;
    }

    public static Card card(ProgramRunner r, Session s, MaxHrTest test) {
        Card c = card(r, s);
        if (test == null) return c;
        c.isTest = true;
        c.peak = test.peak;
        c.curHr = s.hrFresh() ? s.hr : 0;
        c.peakSub = test.peak > 0 ? "at " + Fmt.dur(test.peakAtSec) : "";
        if (test.rest > 0) c.peakSub += (c.peakSub.length() > 0 ? " · " : "") + "rest " + test.rest;
        if (test.phase == MaxHrTest.RESTING) {
            c.done = false; c.isWaiting = false; c.isHr = false;
            c.stepNo = "Resting HR";
            c.main = "Stand still and breathe";
            c.progress = 1 - test.restLeft(s) / (double) MaxHrTest.REST_SEC;
            c.left = Fmt.dur(test.restLeft(s)) + " left";
            c.delta = c.curHr > 0 ? "HR " + c.curHr + " bpm" : "No HR: wear strap";
            c.deltaColor = c.curHr > 0 ? WHITE : ORANGE;
            c.next = "Then: " + r.program.steps.get(0).brief();
        } else if (!c.done) {
            c.next = (c.curHr > 0 ? "HR " + c.curHr : "HR --") + "  ·  " + c.next;
        }
        return c;
    }

    public static Card card(ProgramRunner r, Session s) {
        Card c = new Card();
        Program p = r.program;
        c.title = p.name;
        if (r.done) {
            c.done = true;
            c.summary = new ArrayList<String>();
            c.summaryColors = new ArrayList<Integer>();
            for (int i = 0; i < p.steps.size(); i++) {
                Program.Step st = p.steps.get(i);
                if (st.isHr()) {
                    int pct = r.inBandPct(i);
                    String res = pct < 0 ? (r.completed[i] ? "no HR" : "skipped")
                            : pct + " % in band · avg " + r.avgHr(i) + (r.completed[i] ? "" : " (skipped)");
                    c.summary.add(String.format(Locale.US, "%d. %s → %s", i + 1, st.brief(), res));
                    c.summaryColors.add(pct < 0 ? GREY : pct >= 70 ? GREEN : pct >= 40 ? YELLOW : RED);
                    continue;
                }
                double ap = r.actualPace(i);
                String act = r.completed[i] ? Fmt.pace(ap) + "/km" : (r.actM[i] > 0 ? Fmt.pace(ap) + "/km skipped" : "skipped");
                String tgt = st.byPace || st.keyOf() > 0 ? "" : " (" + Fmt.pace(st.targetPace()) + ")";
                c.summary.add(String.format(Locale.US, "%d. %s%s → %s", i + 1, st.brief().replace(" @ ", " @ "), tgt, act));
                int col = GREY;
                if (ap > 0 && r.completed[i]) {
                    double diff = ap - st.targetPace();     // + = slower than target
                    if (st.kind == Program.RECOVER || st.kind == Program.COOLDOWN || st.kind == Program.WARMUP)
                        col = Math.abs(diff) <= 10 ? GREEN : YELLOW;
                    else col = diff <= 3 ? GREEN : diff <= 10 ? YELLOW : RED;
                }
                c.summaryColors.add(col);
            }
            c.main = "Workout complete";
            return c;
        }
        Program.Step st = r.step();
        c.stepNo = "Step " + (r.idx + 1) + " of " + p.steps.size();
        c.main = st.describe();
        c.kindColor = KIND_COLORS[st.kind];
        Program.Step n0 = r.next();
        String nextText = n0 == null ? "Next: finish" : "Next: " + n0.brief();
        if (st.isHr()) {
            c.isHr = true;
            c.progress = r.progress();
            c.left = Fmt.left(st.byMeters, r.left()) + " left";
            int pct = r.inBandPct(r.idx);
            c.hrLine = (s.hr > 0 ? "HR " + s.hr + " bpm" : "HR --") + (pct >= 0 ? " · " + pct + " % in band" : "");
            if (!s.moving()) {
                c.delta = s.paused() ? "Paused" : "Press START on the console";
                c.deltaColor = s.paused() ? ORANGE : GREY;
            } else {
                c.delta = r.hrPrompt(s);
                c.deltaColor = r.noHr ? ORANGE : r.hrState == ProgramRunner.HIGH ? RED : r.hrState == ProgramRunner.LOW ? YELLOW : GREEN;
            }
            c.next = c.hrLine + "  ·  " + nextText;
            return c;
        }
        double tk = st.targetKph();
        double cur = s.moving() ? s.kph : 0;
        double d = cur - tk;
        if (st.allOut) {
            c.progress = r.progress();
            c.left = Fmt.left(st.byMeters, r.left()) + " left";
            c.delta = s.moving() ? "ALL-OUT · now " + Fmt.kph(cur) + " km/h · " + Fmt.pace(s.pace()) + "/km" : s.paused() ? "Paused" : "Press START on the console";
            c.deltaColor = s.moving() ? RED : ORANGE;
            c.next = nextText;
            return c;
        }
        if (!r.started) {
            c.isWaiting = true;
            c.waiting = (st.kind == Program.RECOVER ? "Slow to " : "Set to ") + st.setText() + " to start";
            c.left = Fmt.length(st.byMeters, st.length);
        } else {
            c.progress = r.progress();
            c.left = Fmt.left(st.byMeters, r.left()) + " left";
        }
        if (s.moving()) {
            boolean ok = st.kind == Program.RECOVER ? d <= ProgramRunner.TOL + 1e-9 : Math.abs(d) <= ProgramRunner.TOL + 1e-9;
            if (ok) { c.delta = "Now " + Fmt.kph(cur) + " km/h · on target"; c.deltaColor = GREEN; }
            else {
                c.delta = "Now " + Fmt.kph(cur) + " km/h · " + Fmt.kph(Math.abs(d)) + (d > 0 ? " too fast" : " too slow");
                c.deltaColor = Math.abs(d) <= 0.6 ? YELLOW : RED;
            }
        } else if (s.paused()) { c.delta = "Paused"; c.deltaColor = ORANGE; }
        else { c.delta = "Press START on the console"; c.deltaColor = GREY; }
        Program.Step n = r.next();
        c.next = n == null ? "Next: finish" : "Next: " + n.brief();
        return c;
    }
}
