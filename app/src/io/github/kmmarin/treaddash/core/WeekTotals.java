package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Weekly km for the header ("This week 20.0 km" + the 5 weeks before), the same totals rule as the phone
 * dash (treaddash_web.py mark_counted):
 *  - weeks run Monday 00:00 to Sunday 24:00 in the console's local time;
 *  - a workout counts once, if it is at least MIN_M (shorter = an aborted start);
 *  - sources: the runner's own trends.jsonl lines (date + "HH:MM" start, dist_m) and, when the bridge has written it,
 *    profiles/<id>/dash-runs.json ({"runs":[[start epoch s, metres, running s],...],"hidden":[start epoch s,...]}):
 *    the dash's counted workouts incl. the imported iFit history. A trends line within MATCH_MS of a dash run is the
 *    same workout (TreadDash notes the minute it saw the start, a few minutes before the dash's first tick) and is
 *    not counted again; within MATCH_MS of a "hidden" start (deleted / someone else's / duplicate on the dash) it is
 *    dropped. Without the file the app's own lines are summed (works offline).
 *  - the bridge also stores a workout while it is still running, so dash-runs.json can hold a partial copy
 *    of the workout in progress. That copy is left out while the live metres are added (it was counted twice), and
 *    after the finish the app's own line wins until the bridge has the full distance.
 * No Android imports.
 */
public final class WeekTotals {
    private WeekTotals() {}

    public static final double MIN_M = 500;
    public static final long MATCH_MS = 15 * 60000L;

    public static final class Run {
        public final long t;          // start, epoch ms
        public final double m;        // metres
        public final double sec;      // running seconds (0 = unknown)
        public Run(long t, double m) { this(t, m, 0); }
        public Run(long t, double m, double sec) { this.t = t; this.m = m; this.sec = sec; }
        public String toString() { return t + ":" + Math.round(m); }
    }

    public static final class Dash {
        public final List<Run> runs = new ArrayList<Run>();
        public final List<Long> hidden = new ArrayList<Long>();
    }

    /** trends.jsonl lines -> runs (start = date + HH:MM in tz); lines without a start time use noon */
    @SuppressWarnings("unchecked")
    public static List<Run> fromTrends(List<String> lines, TimeZone tz) {
        List<Run> out = new ArrayList<Run>();
        for (String x : lines) try {
            Object o = Json.parse(x);
            if (!(o instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) o;
            String d = String.valueOf(m.get("date")), st = String.valueOf(m.get("start"));
            if (!d.matches("\\d{4}-\\d\\d-\\d\\d") || !(m.get("dist_m") instanceof Double)) continue;
            int hh = 12, mm = 0;
            if (st.matches("\\d\\d?:\\d\\d")) { String[] p = st.split(":"); hh = Integer.parseInt(p[0]); mm = Integer.parseInt(p[1]); }
            Object sec = m.get("time_s");
            out.add(new Run(at(d, hh, mm, tz), (Double) m.get("dist_m"), sec instanceof Double ? (Double) sec : 0));
        } catch (RuntimeException ignored) { }
        return out;
    }

    /** epoch ms of a local date + time of day */
    public static long at(String day, int hh, int mm, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.clear();
        c.set(Integer.parseInt(day.substring(0, 4)), Integer.parseInt(day.substring(5, 7)) - 1, Integer.parseInt(day.substring(8, 10)), hh, mm, 0);
        return c.getTimeInMillis();
    }

    /** dash-runs.json -> Dash; null when missing / not that format */
    @SuppressWarnings("unchecked")
    public static Dash parseDash(String text) {
        if (text == null) return null;
        try {
            Object o = Json.parse(text);
            if (!(o instanceof Map) || !(((Map<String, Object>) o).get("runs") instanceof List)) return null;
            Map<String, Object> m = (Map<String, Object>) o;
            Dash d = new Dash();
            for (Object r : (List<Object>) m.get("runs")) {
                if (!(r instanceof List) || ((List<Object>) r).size() < 2) continue;
                List<Object> l = (List<Object>) r;
                if (l.get(0) instanceof Double && l.get(1) instanceof Double)
                    d.runs.add(new Run(Math.round((Double) l.get(0) * 1000), (Double) l.get(1),
                            l.size() > 2 && l.get(2) instanceof Double ? (Double) l.get(2) : 0));
            }
            if (m.get("hidden") instanceof List)
                for (Object h : (List<Object>) m.get("hidden")) if (h instanceof Double) d.hidden.add(Math.round((Double) h * 1000));
            return d;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static boolean near(long t, long u) { return Math.abs(t - u) <= MATCH_MS; }

    /** the dash has clearly less than the app's finished line: a copy made while the workout was running */
    static boolean partial(Run dash, Run app) { return dash.m < app.m * 0.99 && dash.sec > 0 && dash.sec < app.sec * 0.99; }

    /** the counted workouts: dash runs + the app's lines that are not on the dash (nor hidden there), >= MIN_M, sorted */
    public static List<Run> merge(List<Run> app, Dash dash) {
        List<Run> out = new ArrayList<Run>();
        if (dash != null) for (Run r : dash.runs) {
            Run use = r;
            for (Run a : app) if (nearest(a, dash.runs) == r && partial(r, a)) use = new Run(r.t, a.m, a.sec);
            if (use.m >= MIN_M) out.add(use);
        }
        for (Run a : app) {
            if (a.m < MIN_M) continue;
            boolean known = false;
            if (dash != null) {
                for (Run r : dash.runs) if (near(a.t, r.t)) { known = true; break; }
                if (!known) for (long h : dash.hidden) if (near(a.t, h)) { known = true; break; }
            }
            if (!known) for (Run r : out) if (near(a.t, r.t)) { known = true; break; }     // same line twice
            if (!known) out.add(a);
        }
        Collections.sort(out, new Comparator<Run>() { public int compare(Run x, Run y) { return x.t < y.t ? -1 : x.t > y.t ? 1 : 0; } });
        return out;
    }

    /** the run that starts closest to a (within MATCH_MS), null = none */
    static Run nearest(Run a, List<Run> runs) {
        Run best = null;
        for (Run r : runs) if (near(a.t, r.t) && (best == null || Math.abs(a.t - r.t) < Math.abs(a.t - best.t))) best = r;
        return best;
    }

    /** epoch ms of the last time the local clock showed todMs (Session.startTodMs), -1 when unknown */
    public static long lastAt(long now, int todMs, TimeZone tz) {
        if (todMs < 0) return -1;
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, todMs / 3600000); c.set(Calendar.MINUTE, todMs / 60000 % 60);
        c.set(Calendar.SECOND, todMs / 1000 % 60); c.set(Calendar.MILLISECOND, todMs % 1000);
        if (c.getTimeInMillis() > now + 60000) c.add(Calendar.DAY_OF_MONTH, -1);       // started before midnight
        return c.getTimeInMillis();
    }

    /**
     * r is a stored copy of the workout in progress that started at liveStart. An earlier workout has ended by then, so
     * anything still running at (or started after) liveStart is the live one. startApprox: the app joined mid-workout
     * and its start is late by the pauses, so runs within MATCH_MS count as the live one too.
     */
    static boolean isLive(Run r, long liveStart, boolean startApprox) {
        if (liveStart < 0) return false;
        return r.t >= liveStart - 60000 || r.t + r.sec * 1000 > liveStart || startApprox && near(r.t, liveStart);
    }

    /** Monday 00:00 (local) of the week containing t */
    public static long monday(long t, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(t);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        int back = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7;          // Mon 0, Tue 1, ... Sun 6
        c.add(Calendar.DAY_OF_MONTH, -back);
        return c.getTimeInMillis();
    }

    /** km per week without a workout in progress */
    public static double[] weeks(List<Run> runs, long now, TimeZone tz, int n) { return weeks(runs, now, tz, n, 0, -1, false); }

    /** km per week: [0] = this week (Monday..now), [1] = last week, ... n weeks; live = metres of a workout in progress
     *  (counted in this week once it is MIN_M), liveStart = its start (epoch ms, -1 = no workout in progress): stored
     *  copies of it are left out, see isLive */
    public static double[] weeks(List<Run> runs, long now, TimeZone tz, int n, double live, long liveStart, boolean startApprox) {
        long[] start = new long[n + 1];
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(monday(now, tz));
        c.add(Calendar.DAY_OF_MONTH, 7);
        start[0] = c.getTimeInMillis();                             // next Monday = end of this week
        for (int i = 1; i <= n; i++) { c.add(Calendar.DAY_OF_MONTH, -7); start[i] = c.getTimeInMillis(); }   // DST-safe
        double[] km = new double[n];
        for (Run r : runs) {
            if (isLive(r, liveStart, startApprox)) continue;
            for (int i = 0; i < n; i++) if (r.t >= start[i + 1] && r.t < start[i]) { km[i] += r.m / 1000.0; break; }
        }
        if (live >= MIN_M) km[0] += live / 1000.0;
        return km;
    }

    /** "20.0" (one decimal under 1000 km) */
    public static String km1(double km) { return String.format(Locale.US, "%.1f", Math.max(0, km)); }

    /** the past weeks as text, newest first: "20 · 25 · 30 · 15 · 20" (whole km) */
    public static String pastText(double[] km, int from, int count) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < Math.min(km.length, from + count); i++) { if (b.length() > 0) b.append(" · "); b.append(Math.round(km[i])); }
        return b.toString();
    }
}
