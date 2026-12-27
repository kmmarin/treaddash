package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The runner's best times per distance (seconds) and the ghost stretches behind them. Sources, best wins:
 * ghosts scanned from the console's logs, bests.json (pushed from the dash history by tools/sync_bests.py) and
 * TreadRace's own race results. Missing distances are predicted with Riegel's formula T2 = T1 (D2/D1)^1.06.
 * No Android imports.
 */
public final class Bests {
    /** distances that get a ghost / PR: 400 m, 800 m, 1 km, mile, 3 km, 5 km, 10 km, half */
    public static final double[] DISTS = {400, 800, 1000, 1609.344, 3000, 5000, 10000, 15000, 21097.5};
    public static final double RIEGEL = 1.06;
    /** without any history: a 5:30/km 5 km */
    public static final double DEFAULT_5K = 1650;

    public final TreeMap<Double, Double> secs = new TreeMap<Double, Double>();
    public final TreeMap<Double, String> where = new TreeMap<Double, String>();
    public final TreeMap<Double, GhostScan.Effort> ghosts = new TreeMap<Double, GhostScan.Effort>();
    /** 5 km time used while nothing is known (a new runner profile: 7:00/km until their first run) */
    public double fallback5k = DEFAULT_5K;

    /** records a time when it beats the known one; returns true when it did */
    public boolean offer(double distM, double sec, String source) {
        if (!(sec > 0) || distM <= 0) return false;
        Double cur = secs.get(distM);
        if (cur != null && cur <= sec + 1e-9) return false;
        secs.put(distM, sec);
        where.put(distM, source);
        return true;
    }

    public void offerGhost(GhostScan.Effort e) {
        if (e == null) return;
        GhostScan.Effort g = ghosts.get(e.distM);
        if (g == null || e.secs < g.secs) ghosts.put(e.distM, e);
        offer(e.distM, e.secs, "log " + e.source);
    }

    /** known best for exactly this distance, or -1 */
    public double known(double distM) {
        Double v = secs.get(distM);
        return v == null ? -1 : v;
    }

    /** best time for distM: the known one, else Riegel from the nearest known distance (log scale) */
    public double prFor(double distM) {
        double k = known(distM);
        if (k > 0) return k;
        double bestD = -1, bestT = 0, bestScore = Double.MAX_VALUE;
        for (Map.Entry<Double, Double> e : secs.entrySet()) {
            double score = Math.abs(Math.log(e.getKey() / distM));
            if (score < bestScore) { bestScore = score; bestD = e.getKey(); bestT = e.getValue(); }
        }
        if (bestD < 0) { bestD = 5000; bestT = fallback5k; }
        return riegel(bestT, bestD, distM);
    }

    public static double riegel(double t1, double d1, double d2) { return t1 * Math.pow(d2 / d1, RIEGEL); }

    /** PR speed (km/h) at a distance */
    public double prKph(double distM) { return distM / prFor(distM) * 3.6; }

    /** "1k" "5k" "21.1k" "400m" "mile" "1000" -> metres, -1 when unknown */
    public static double parseKey(String k) {
        String s = k.trim().toLowerCase(Locale.US);
        try {
            if (s.equals("mile")) return 1609.344;
            if (s.equals("21.1k") || s.equals("half")) return 21097.5;
            if (s.equals("16.1k")) return 16093.4;
            if (s.endsWith("km")) return Double.parseDouble(s.substring(0, s.length() - 2)) * 1000;
            if (s.endsWith("k")) return Double.parseDouble(s.substring(0, s.length() - 1)) * 1000;
            if (s.endsWith("m")) return Double.parseDouble(s.substring(0, s.length() - 1));
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static String distName(double m) {
        if (Math.abs(m - 1609.344) < 1) return "Mile";
        if (Math.abs(m - 21097.5) < 1) return "Half";
        if (m < 1000) return (int) Math.round(m) + " m";
        if (Math.abs(m % 1000) < 0.5) return (int) Math.round(m / 1000) + " km";
        return String.format(Locale.US, "%.1f km", m / 1000);
    }

    /** reads {"1k": 280.0, "5k": 1500.0, ...} (also accepts {"best": {...}}) */
    @SuppressWarnings("unchecked")
    public void loadJson(String text, String source) {
        Object o = Json.parse(text);
        if (!(o instanceof Map)) return;
        Map<String, Object> m = (Map<String, Object>) o;
        if (m.get("best") instanceof Map) m = (Map<String, Object>) m.get("best");
        for (Map.Entry<String, Object> e : m.entrySet()) {
            double d = parseKey(e.getKey());
            if (d > 0 && e.getValue() instanceof Double) offer(d, (Double) e.getValue(), source);
        }
    }

    /** {"400": 105.0, "1000": 280.0, ...} of the known times */
    public String toJson() {
        StringBuilder b = new StringBuilder("{");
        for (Map.Entry<Double, Double> e : secs.entrySet()) {
            if (b.length() > 1) b.append(',');
            b.append('"').append(String.format(Locale.US, "%.1f", e.getKey()).replace(".0", "")).append("\":")
             .append(String.format(Locale.US, "%.1f", e.getValue()));
        }
        return b.append('}').toString();
    }

    /** ghosts of one log file as JSON (cache), {"5000": {"src": "...", "t": [...], "m": [...]}, ...} */
    public static String effortsJson(List<GhostScan.Effort> list) {
        StringBuilder b = new StringBuilder("{");
        for (GhostScan.Effort e : list) {
            if (b.length() > 1) b.append(',');
            b.append('"').append(String.format(Locale.US, "%.3f", e.distM)).append("\":{\"src\":")
             .append(Json.quote(e.source)).append(",\"t\":[");
            for (int i = 0; i < e.t.length; i++) { if (i > 0) b.append(','); b.append(String.format(Locale.US, "%.2f", e.t[i])); }
            b.append("],\"m\":[");
            for (int i = 0; i < e.m.length; i++) { if (i > 0) b.append(','); b.append(String.format(Locale.US, "%.2f", e.m[i])); }
            b.append("]}");
        }
        return b.append('}').toString();
    }

    @SuppressWarnings("unchecked")
    public static List<GhostScan.Effort> parseEfforts(Object o) {
        List<GhostScan.Effort> out = new ArrayList<GhostScan.Effort>();
        if (!(o instanceof Map)) return out;
        for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) {
            try {
                Map<String, Object> v = (Map<String, Object>) e.getValue();
                List<Object> t = (List<Object>) v.get("t"), m = (List<Object>) v.get("m");
                double[] ta = new double[t.size()], ma = new double[m.size()];
                for (int i = 0; i < ta.length; i++) { ta[i] = (Double) t.get(i); ma[i] = (Double) m.get(i); }
                GhostScan.Effort ef = new GhostScan.Effort(Double.parseDouble(e.getKey()), ta, ma);
                ef.source = String.valueOf(v.get("src"));
                out.add(ef);
            } catch (RuntimeException ex) { /* skip a bad entry */ }
        }
        return out;
    }

    /** one workout's best efforts (ghost cache per workout, so each runner profile gets only their own workouts) */
    public static final class WorkoutEfforts {
        public final int tod;
        public final List<GhostScan.Effort> efforts;
        public WorkoutEfforts(int tod, List<GhostScan.Effort> efforts) { this.tod = tod; this.efforts = efforts; }
    }

    /** the efforts of each workout in one log (labelled like effortsOf) */
    public static List<WorkoutEfforts> effortsPerWorkout(List<GhostScan.Workout> ws, String logName) {
        List<WorkoutEfforts> out = new ArrayList<WorkoutEfforts>();
        for (GhostScan.Workout w : ws) {
            List<GhostScan.Workout> one = new ArrayList<GhostScan.Workout>();
            one.add(w);
            out.add(new WorkoutEfforts(w.startTodMs, effortsOf(one, logName)));
        }
        return out;
    }

    /** [{"tod":N,"e":{effortsJson}}, ...] */
    public static String perWorkoutJson(List<WorkoutEfforts> l) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < l.size(); i++) {
            if (i > 0) b.append(',');
            b.append("{\"tod\":").append(l.get(i).tod).append(",\"e\":").append(effortsJson(l.get(i).efforts)).append('}');
        }
        return b.append(']').toString();
    }

    @SuppressWarnings("unchecked")
    public static List<WorkoutEfforts> parsePerWorkout(Object o) {
        List<WorkoutEfforts> out = new ArrayList<WorkoutEfforts>();
        if (!(o instanceof List)) return out;
        for (Object e : (List<Object>) o) {
            if (!(e instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) e;
            if (!(m.get("tod") instanceof Double)) continue;
            out.add(new WorkoutEfforts((int) Math.round((Double) m.get("tod")), parseEfforts(m.get("e"))));
        }
        return out;
    }

    /** all efforts of the workouts in one log, labelled with the log name + workout start time */
    public static List<GhostScan.Effort> effortsOf(List<GhostScan.Workout> ws, String logName) {
        List<GhostScan.Effort> out = new ArrayList<GhostScan.Effort>();
        for (double d : DISTS) {
            GhostScan.Effort best = null;
            for (GhostScan.Workout w : ws) {
                GhostScan.Effort e = GhostScan.best(w, d);
                if (e != null && (best == null || e.secs < best.secs)) {
                    best = e;
                    int tod = Math.max(0, w.startTodMs) / 60000;
                    String day = logName.length() >= 10 ? logName.substring(0, 10) : logName;
                    e.source = day + String.format(Locale.US, " %02d:%02d", tod / 60 % 24, tod % 60);
                }
            }
            if (best != null) out.add(best);
        }
        return out;
    }
}
