package io.github.kmmarin.treaddash.core;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 0.18: one JSON line per finished workout of a runner in /sdcard/TreadDash/profiles/<id>/trends.jsonl (stable field
 * names, documented in README):
 *   date "yyyy-mm-dd", start "HH:MM", dist_m, time_s (running), avg_pace_s_km, avg_hr, max_hr (0 = no HR),
 *   zone_s [Z1..Z5 seconds], vdot_run (best VDOT of the run's 3k..half efforts, null = under 3 km), vdot_from
 *   ("5k 25:00"), vo2_est (90-day rolling max of vdot_run up to that date, null = none), climb_m, kcal,
 *   best_1k_s, best_5k_s (null = not run), trimp (Banister), weight_kg, height_cm (the runner's, null = unset),
 *   hr_at_10kph (null = no steady windows at 10 km/h).
 * No Android imports.
 */
public final class Trends {
    private Trends() {}

    static final String EST_SLOT = "\"vo2_est\":null";

    /** the line for a finished workout (date = its day); vo2_est is filled in by rolling() */
    public static String line(Session s, Zones zs, String date) { return line(s, zs, date, 0, 0); }

    /** with the runner's weight (kg) and height (cm) at the time (0 = unset -> null) */
    public static String line(Session s, Zones zs, String date, double kg, int cm) {
        StringBuilder b = new StringBuilder("{\"date\":").append(Json.quote(date));
        int st = s.startTodMs;
        b.append(",\"start\":").append(Json.quote(st < 0 ? "" : String.format(Locale.US, "%02d:%02d", st / 3600000, st / 60000 % 60)));
        b.append(",\"dist_m\":").append(Math.round(s.meters)).append(",\"time_s\":").append(s.runSec);
        b.append(",\"avg_pace_s_km\":").append(s.meters >= 50 ? String.format(Locale.US, "%.1f", s.avgPace()) : "null");
        b.append(",\"avg_hr\":").append(s.hrAvg()).append(",\"max_hr\":").append(s.hrMax);
        int[] z = s.zoneSec(zs);
        b.append(",\"zone_s\":[");
        for (int k = 1; k <= 5; k++) { if (k > 1) b.append(','); b.append(z[k]); }
        b.append(']');
        Vo2.Run v = Vo2.best(s.best, date, st);
        b.append(",\"vdot_run\":").append(v == null ? "null" : String.format(Locale.US, "%.1f", v.vdot));
        b.append(",\"vdot_from\":").append(v == null ? "null" : Json.quote(v.effort));
        b.append(',').append(EST_SLOT);
        b.append(",\"climb_m\":").append(String.format(Locale.US, "%.1f", s.climbM)).append(",\"kcal\":").append(Math.round(s.kcal));
        double b1 = s.best.best[BestEfforts.indexOf(1000)], b5 = s.best.best[BestEfforts.indexOf(5000)];
        b.append(",\"best_1k_s\":").append(b1 > 0 ? String.format(Locale.US, "%.1f", b1) : "null");
        b.append(",\"best_5k_s\":").append(b5 > 0 ? String.format(Locale.US, "%.1f", b5) : "null");
        b.append(",\"trimp\":").append(String.format(Locale.US, "%.1f", s.trimp));
        b.append(",\"weight_kg\":").append(kg > 0 ? String.format(Locale.US, "%.1f", kg) : "null").append(",\"height_cm\":").append(cm > 0 ? String.valueOf(cm) : "null");
        double h10 = s.hrWin.hrAt(10);
        b.append(",\"hr_at_10kph\":").append(Double.isNaN(h10) ? "null" : String.format(Locale.US, "%.1f", h10));
        return b.append('}').toString();
    }

    /** a line's run for the rolling estimate (null when it has no vdot_run) */
    @SuppressWarnings("unchecked")
    static Vo2.Run runOf(String line) {
        try {
            Object o = Json.parse(line);
            if (!(o instanceof Map)) return null;
            Map<String, Object> m = (Map<String, Object>) o;
            if (!(m.get("vdot_run") instanceof Double)) return null;
            String st = String.valueOf(m.get("start"));
            int tod = st.matches("\\d\\d:\\d\\d") ? (Integer.parseInt(st.substring(0, 2)) * 60 + Integer.parseInt(st.substring(3))) * 60000 : -1;
            Object f = m.get("vdot_from");
            return new Vo2.Run(String.valueOf(m.get("date")), tod, (Double) m.get("vdot_run"), f == null ? "" : String.valueOf(f) + " " + shortDay(String.valueOf(m.get("date"))));
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String shortDay(String day) { return PbStore.shortDate(day); }

    /** "date":"...","start":"HH:MM" of a line: identifies a workout */
    public static String key(String line) {
        int a = line.indexOf("\"start\":\"");
        return a < 0 ? line : line.substring(0, Math.min(line.length(), a + 14));
    }

    /**
     * sorts lines by date + start and sets each line's vo2_est to the 90-day rolling max of vdot_run up to its date
     * (old lines without the slot get it); returns the new list
     */
    public static List<String> rolling(List<String> lines) {
        List<String> l = new ArrayList<String>(lines);
        Collections.sort(l, new Comparator<String>() { public int compare(String a, String b) { return key(a).compareTo(key(b)); } });
        List<Vo2.Run> runs = new ArrayList<Vo2.Run>();
        for (String x : l) { Vo2.Run r = runOf(x); if (r != null) runs.add(r); }
        List<String> out = new ArrayList<String>();
        for (String x : l) {
            String day = x.length() > 19 ? x.substring(9, 19) : "";
            Vo2.Run best = Vo2.rolling(runs, day, -1);
            String est = "\"vo2_est\":" + (best == null ? "null" : String.format(Locale.US, "%.1f", best.vdot));
            String y = x.replaceAll("\"vo2_est\":(null|[0-9.]+)", est);
            out.add(y);
        }
        return out;
    }

    /** (date, running seconds) of every line: for the PA rating */
    @SuppressWarnings("unchecked")
    public static List<String[]> times(List<String> lines) {
        List<String[]> r = new ArrayList<String[]>();
        for (String x : lines) try {
            Object o = Json.parse(x);
            if (o instanceof Map && ((Map<String, Object>) o).get("time_s") instanceof Double)
                r.add(new String[]{String.valueOf(((Map<String, Object>) o).get("date")), String.valueOf(((Map<String, Object>) o).get("time_s"))});
        } catch (RuntimeException ignored) { }
        return r;
    }

    /** date -> sum of trimp: the daily loads for Fitness.series */
    @SuppressWarnings("unchecked")
    public static Map<String, Double> loads(List<String> lines) {
        Map<String, Double> m = new java.util.TreeMap<String, Double>();
        for (String x : lines) try {
            Object o = Json.parse(x);
            if (!(o instanceof Map)) continue;
            Map<String, Object> mm = (Map<String, Object>) o;
            String d = String.valueOf(mm.get("date"));
            double v = mm.get("trimp") instanceof Double ? (Double) mm.get("trimp") : 0;
            m.put(d, (m.containsKey(d) ? m.get(d) : 0) + v);
        } catch (RuntimeException ignored) { }
        return m;
    }

    public static List<Vo2.Run> runs(List<String> lines) {
        List<Vo2.Run> r = new ArrayList<Vo2.Run>();
        for (String x : lines) { Vo2.Run v = runOf(x); if (v != null) r.add(v); }
        return r;
    }

    /** appends a line (creates the file); false on an I/O error */
    public static boolean append(File f, String line) {
        try {
            File d = f.getParentFile();
            if (d != null && !d.isDirectory() && !d.mkdirs()) return false;
            FileOutputStream o = new FileOutputStream(f, true);
            try { o.write((line + "\n").getBytes("UTF-8")); } finally { o.close(); }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** replaces the file with these lines (via a temp file) */
    public static boolean writeAll(File f, List<String> lines) {
        try {
            File d = f.getParentFile();
            if (d != null && !d.isDirectory() && !d.mkdirs()) return false;
            File tmp = new File(f.getPath() + ".tmp");
            FileOutputStream o = new FileOutputStream(tmp);
            try { for (String l : lines) o.write((l + "\n").getBytes("UTF-8")); } finally { o.close(); }
            return tmp.renameTo(f) || (f.delete() && tmp.renameTo(f));
        } catch (IOException e) {
            return false;
        }
    }

    /** who ran a workout: day + start time of day -> true when it is this runner's */
    public interface Owner { boolean mine(String day, int startTod); }

    /**
     * backfill: replays a day's log and returns a line for each finished workout the owner claims (at least 200 m),
     * in order; includeOpen = also the workout the log ends in
     */
    public static List<String> fromLog(String path, String day, Owner owner, Zones zs, boolean includeOpen) throws IOException {
        return fromLog(path, day, owner, zs, includeOpen, 185, 60, false, 0, 0);
    }

    /** with the runner's TRIMP inputs (HRmax, rest, female) and weight / height */
    public static List<String> fromLog(String path, String day, Owner owner, Zones zs, boolean includeOpen, int max, int rest, boolean female, double kg, int cm) throws IOException {
        List<String> out = new ArrayList<String>();
        Session s = new Session();
        s.trimpMax = max; s.trimpRest = rest; s.trimpFemale = female;
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"), 1 << 16);
        try {
            boolean was = false;
            for (String l; (l = r.readLine()) != null; ) {
                WolfParser.feed(l, s);
                if (was && !s.active && s.meters >= 200 && owner.mine(day, s.startTodMs)) out.add(line(s, zs, day, kg, cm));
                was = s.active;
            }
            if (includeOpen && s.active && s.meters >= 200 && owner.mine(day, s.startTodMs)) out.add(line(s, zs, day, kg, cm));
        } finally {
            r.close();
        }
        return out;
    }
}
