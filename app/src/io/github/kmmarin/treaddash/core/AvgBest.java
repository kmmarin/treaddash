package io.github.kmmarin.treaddash.core;

import java.util.List;

/**
 * 0.18: the runner's best whole-workout average pace, for the Avg pace tile. Compared only with past workouts at
 * least as long as the current distance so far (a 2 km sprint run doesn't set the bar for a 15 km run); before any
 * comparable run exists, the best of runs >= 3 km ("≥3 km"). No Android imports.
 */
public final class AvgBest {
    private AvgBest() {}

    public static final double MIN_M = 3000;

    /** one past workout: day yyyy-MM-dd, start time of day (ms), metres, running seconds */
    public static final class Run {
        public final String day; public final int tod; public final double m, s;
        public Run(String day, int tod, double m, double s) { this.day = day; this.tod = tod; this.m = m; this.s = s; }
        public double pace() { return m > 0 ? s / (m / 1000) : 0; }
    }

    /** the result: best run and whether it is the >= 3 km fallback */
    public static final class Best {
        public final Run run; public final boolean fallback;
        Best(Run r, boolean f) { run = r; fallback = f; }
    }

    /**
     * best (lowest) average pace among runs with m >= curM, skipping the live workout (day + start within 60 s);
     * none comparable: best of runs >= MIN_M as a fallback; null when there is no such run
     */
    public static Best best(List<Run> runs, double curM, String today, int liveTod) {
        if (runs == null) return null;
        Run best = null, fb = null;
        for (Run r : runs) {
            if (r.m < 500 || r.s <= 0) continue;
            if (r.day.equals(today) && liveTod >= 0 && Math.abs(r.tod - liveTod) < 60000) continue;
            if (r.m >= curM && r.m >= 1000 && (best == null || r.pace() < best.pace())) best = r;
            if (r.m >= MIN_M && (fb == null || r.pace() < fb.pace())) fb = r;
        }
        if (best != null) return new Best(best, false);
        return fb == null ? null : new Best(fb, true);
    }
}
