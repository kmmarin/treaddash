package io.github.kmmarin.treaddash.race;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds the workouts in a day's iFit log and, for each race distance, the fastest continuous segment (running
 * time, pauses excluded) as a ghost: the samples (s, m) of that stretch, relative to its start. Same state machine
 * as the Session (and wolf2tcx.py); one sample per running second. No Android imports.
 */
public final class GhostScan {
    /** one finished (or unfinished) workout: running seconds r[] and metres m[] per point */
    public static final class Workout {
        public final ArrayList<double[]> pts = new ArrayList<double[]>();   // {r, m[, climb m]}
        public int startTodMs;
        public double meters() { return pts.isEmpty() ? 0 : pts.get(pts.size() - 1)[1]; }
    }

    /** a best-effort stretch: samples relative to its start, and where it came from */
    public static final class Effort {
        public final double distM, secs;
        public final double[] t, m;
        public String source = "";
        public Effort(double distM, double[] t, double[] m) {
            this.distM = distM; this.t = t; this.m = m; this.secs = t[t.length - 1];
        }
        public TimeTable table() { return new TimeTable(m, t, m.length); }
    }

    /** collects workouts from log lines */
    public static final class Collector {
        final Session s = new Session();
        public final List<Workout> workouts = new ArrayList<Workout>();
        Workout cur; int wid = -1, lastPts = 0;

        public void line(String line) {
            if (!WolfParser.feed(line, s)) return;
            if (s.active && s.workoutId != wid) {
                close();
                wid = s.workoutId; cur = new Workout(); cur.startTodMs = s.startTodMs; lastPts = 0;
            }
            if (cur != null && s.points != lastPts) {
                lastPts = s.points;
                cur.pts.add(new double[]{s.runSec, s.meters, s.climbM});   // climb: for hill challenges (RunCredit)
            }
            if (!s.active && cur != null) close();
        }

        public void close() {
            if (cur != null && cur.pts.size() > 1) workouts.add(cur);
            cur = null;
        }
    }

    public static List<Workout> scan(String path) throws IOException {
        Collector c = new Collector();
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"), 1 << 16);
        try {
            String line;
            while ((line = r.readLine()) != null) c.line(line);
        } finally {
            r.close();
        }
        c.close();
        return c.workouts;
    }

    /**
     * Fastest stretch of exactly distM in the workout, or null when it is shorter. Piecewise-linear m(r):
     * the optimum has one end on a sample, so every sample is tried as the end (start interpolated) and as the
     * start (end interpolated), like wolf2tcx.best_efforts.
     */
    public static Effort best(Workout w, double distM) {
        int n = w.pts.size();
        if (n < 2) return null;
        double[] r = new double[n], m = new double[n];
        for (int i = 0; i < n; i++) { r[i] = w.pts.get(i)[0]; m[i] = w.pts.get(i)[1]; }
        if (m[n - 1] - m[0] < distM) return null;
        double best = Double.MAX_VALUE, bestStart = 0;
        int k = 0;
        for (int j = 0; j < n; j++) {                       // end on sample j
            double target = m[j] - distM;
            if (target < m[0]) continue;
            while (k + 1 < j && m[k + 1] <= target) k++;
            if (m[k] > target) continue;
            double rs = (m[k] == target || k + 1 >= n) ? r[k] : lerp(m[k], r[k], m[k + 1], r[k + 1], target);
            if (r[j] - rs < best) { best = r[j] - rs; bestStart = rs; }
        }
        int j = 0;
        for (int i = 0; i < n; i++) {                       // start on sample i
            double target = m[i] + distM;
            if (target > m[n - 1]) break;
            if (j < i) j = i;
            while (m[j] < target) j++;
            double re = m[j] == target ? r[j] : lerp(m[j - 1], r[j - 1], m[j], r[j], target);
            if (re - r[i] < best) { best = re - r[i]; bestStart = r[i]; }
        }
        return segment(r, m, bestStart, bestStart + best, distM);
    }

    /** the samples between running seconds r0..r1 (both ends interpolated), relative to the start */
    static Effort segment(double[] r, double[] m, double r0, double r1, double distM) {
        int n = r.length;
        double m0 = at(r, m, r0);
        ArrayList<double[]> out = new ArrayList<double[]>();
        out.add(new double[]{0, 0});
        for (int i = 0; i < n; i++) {
            if (r[i] > r0 + 1e-9 && r[i] < r1 - 1e-9) {
                double dm = Math.min(distM, Math.max(out.get(out.size() - 1)[1], m[i] - m0));
                out.add(new double[]{r[i] - r0, dm});
            }
        }
        out.add(new double[]{r1 - r0, distM});
        double[] t = new double[out.size()], d = new double[out.size()];
        for (int i = 0; i < out.size(); i++) { t[i] = out.get(i)[0]; d[i] = out.get(i)[1]; }
        return new Effort(distM, t, d);
    }

    /** metres at running second x (linear between samples) */
    static double at(double[] r, double[] m, double x) {
        int n = r.length;
        if (x <= r[0]) return m[0];
        for (int i = 1; i < n; i++) if (r[i] >= x) return lerp(r[i - 1], m[i - 1], r[i], m[i], x);
        return m[n - 1];
    }

    static double lerp(double x0, double y0, double x1, double y1, double x) {
        return x1 == x0 ? y0 : y0 + (y1 - y0) * (x - x0) / (x1 - x0);
    }
}
