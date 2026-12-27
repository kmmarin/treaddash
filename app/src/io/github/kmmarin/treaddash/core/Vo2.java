package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 0.18: VO2max est. from running performances (Daniels / Gilbert VDOT; the phone page uses the same rules):
 *  - VDOT of distance d (m) in t (min): v = d / t (m/min); VO2 = -4.60 + 0.182258 v + 0.000104 v^2;
 *    pct = 0.8 + 0.1894393 e^(-0.012778 t) + 0.2989558 e^(-0.1932605 t); VDOT = VO2 / pct. (5 km in 25:00 = 38.3)
 *  - per workout: vdot_run = the best VDOT over its best efforts for 3 km, 5 km, 10 km, 15 km and the half (any start
 *    point; shorter efforts are too anaerobic).
 *  - VO2max est. = the highest vdot_run among the runner's workouts in the 90 days up to that date; 0.1 rounding;
 *    always "est." and says which effort it came from.
 * Also: age, Tanaka HRmax (zone defaults), the Cooper Institute fitness category, and steady HR windows for the
 * trends file's "HR at 10 km/h". No Android imports.
 */
public final class Vo2 {
    private Vo2() {}

    public static final int ROLLING_DAYS = 90;
    /** effort distances that count (m) and their names */
    public static final double[] DISTS = {3000, 5000, 10000, 15000, 21097.5};
    public static final String[] NAMES = {"3k", "5k", "10k", "15k", "half"};

    /** VDOT of distM metres in secs seconds */
    public static double vdot(double distM, double secs) {
        if (distM <= 0 || secs <= 0) return Double.NaN;
        double t = secs / 60, v = distM / t;
        double vo2 = -4.60 + 0.182258 * v + 0.000104 * v * v;
        double pct = 0.8 + 0.1894393 * Math.exp(-0.012778 * t) + 0.2989558 * Math.exp(-0.1932605 * t);
        return vo2 / pct;
    }

    public static double round1(double v) { return Math.round(v * 10) / 10.0; }

    /** a workout's (or a run so far) best VDOT and the effort it came from */
    public static final class Run {
        public final String day;       // yyyy-mm-dd ("" = live)
        public final int tod;          // start time of day (ms), -1 = unknown
        public final double vdot;      // rounded to 0.1
        public final String effort;    // "5k 25:00"
        public Run(String day, int tod, double vdot, String effort) { this.day = day; this.tod = tod; this.vdot = vdot; this.effort = effort; }
    }

    /**
     * best VDOT over efforts: dist[i] metres in secs[i] seconds (secs <= 0 = not run); only DISTS count;
     * null when none
     */
    public static Run best(double[] dist, double[] secs, String day, int tod) {
        double bv = Double.NaN; String be = "";
        for (int i = 0; i < dist.length; i++) {
            if (secs[i] <= 0) continue;
            for (int k = 0; k < DISTS.length; k++) {
                if (Math.abs(dist[i] - DISTS[k]) > 3) continue;           // 21100 (BestEfforts) counts as the half
                double v = vdot(DISTS[k], secs[i]);
                if (!(v <= bv)) { bv = v; be = NAMES[k] + " " + Fmt.dur(secs[i]); }
            }
        }
        return Double.isNaN(bv) ? null : new Run(day, tod, round1(bv), be);
    }

    /** a run so far (live Session best efforts) */
    public static Run best(BestEfforts b, String day, int tod) {
        return best(BestEfforts.DISTS, b.best, day, tod);
    }

    /** days since 1970 for yyyy-mm-dd (UTC), Integer.MIN_VALUE when not a date */
    public static int dayNo(String d) {
        if (d == null || !d.matches("\\d{4}-\\d\\d-\\d\\d.*")) return Integer.MIN_VALUE;
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear();
        c.set(Integer.parseInt(d.substring(0, 4)), Integer.parseInt(d.substring(5, 7)) - 1, Integer.parseInt(d.substring(8, 10)));
        return (int) (c.getTimeInMillis() / 86400000L);
    }

    /**
     * VO2max est. on day `day`: the highest vdot_run of runs within the 90 days up to (and including) that day,
     * skipping the live workout (same day and start within 60 s of skipTod); null when none
     */
    public static Run rolling(List<Run> runs, String day, int skipTod) {
        int to = dayNo(day);
        Run best = null;
        if (runs == null || to == Integer.MIN_VALUE) return null;
        for (Run r : runs) {
            int d = dayNo(r.day);
            if (d == Integer.MIN_VALUE || d > to || d <= to - ROLLING_DAYS) continue;
            if (skipTod >= 0 && r.day.equals(day) && r.tod >= 0 && Math.abs(r.tod - skipTod) < 60000) continue;
            if (best == null || r.vdot > best.vdot) best = r;
        }
        return best;
    }

    /** age in whole years on today (both yyyy-mm-dd); -1 when unknown */
    public static int age(String birth, String today) {
        if (birth == null || today == null || !birth.matches("\\d{4}-\\d\\d-\\d\\d") || today.length() < 10) return -1;
        int by = Integer.parseInt(birth.substring(0, 4)), bm = Integer.parseInt(birth.substring(5, 7)), bd = Integer.parseInt(birth.substring(8, 10));
        int ty = Integer.parseInt(today.substring(0, 4)), tm = Integer.parseInt(today.substring(5, 7)), td = Integer.parseInt(today.substring(8, 10));
        int a = ty - by;
        if (tm < bm || (tm == bm && td < bd)) a--;
        return a >= 0 && a < 120 ? a : -1;
    }

    /** Tanaka: 208 - 0.7 x age */
    public static int tanaka(int age) { return (int) Math.round(208 - 0.7 * age); }

    /** Cooper Institute fitness categories (VO2max ml/kg/min; VDOT approximates it): poor / fair / good / excellent / superior cut-offs */
    static final double[][] MALE = {
        {33.0, 36.5, 42.5, 46.5, 52.5},    // 20-29
        {31.5, 35.5, 41.0, 45.0, 49.5},    // 30-39
        {30.2, 33.6, 39.0, 43.8, 48.1},    // 40-49
        {26.1, 31.0, 35.8, 41.0, 45.4},    // 50-59
        {20.5, 26.1, 32.3, 36.5, 44.3}};   // 60+
    static final double[][] FEMALE = {
        {23.6, 29.0, 33.0, 37.0, 41.0},
        {22.8, 27.0, 31.5, 35.7, 40.0},
        {21.0, 24.5, 29.0, 32.9, 37.0},
        {20.2, 22.8, 27.0, 31.5, 35.8},
        {17.5, 20.2, 24.5, 30.3, 31.4}};
    static final String[] CAT = {"Very poor", "Poor", "Fair", "Good", "Excellent", "Superior"};

    /** "Good" etc. for male / female with a known age (13+); "" otherwise */
    public static String category(double vo2, int age, String sex) {
        if (Double.isNaN(vo2) || age < 13) return "";
        double[][] t = "male".equals(sex) ? MALE : "female".equals(sex) ? FEMALE : null;
        if (t == null) return "";
        double[] row = t[age < 30 ? 0 : age < 40 ? 1 : age < 50 ? 2 : age < 60 ? 3 : 4];
        int k = 0;
        while (k < row.length && vo2 >= row[k]) k++;
        return CAT[k];
    }

    /** steady 60 s windows (speed >= 6 km/h varying < 5 %, with HR) after the first 10 min: for "HR at 10 km/h" */
    public static final class HrWindows {
        public static final int WINDOW = 60, SKIP = 600;
        /** kept windows: {avg km/h, avg grade %, avg HR} */
        public final List<double[]> wins = new ArrayList<double[]>();
        private int n, lastSec = -1;
        private double sumK, sumG, sumH, minK = 1e9, maxK;

        public void reset() { wins.clear(); clear(); lastSec = -1; }

        private void clear() { n = 0; sumK = 0; sumG = 0; sumH = 0; minK = 1e9; maxK = 0; }

        public void feed(int runSec, double kph, double grade, int hr) {
            if (runSec == lastSec) return;
            if (lastSec >= 0 && runSec != lastSec + 1) clear();
            lastSec = runSec;
            if (runSec <= SKIP) return;
            if (hr <= 0) { clear(); return; }
            n++; sumK += kph; sumG += grade; sumH += hr; minK = Math.min(minK, kph); maxK = Math.max(maxK, kph);
            if (n < WINDOW) return;
            double k = sumK / n;
            if (k >= 6 && (maxK - minK) / k < 0.05) wins.add(new double[]{k, sumG / n, sumH / n});
            clear();
        }

        /** average HR of the flat (< 1 %) windows at refKph +- 0.5; NaN when none */
        public double hrAt(double refKph) {
            double s = 0; int c = 0;
            for (double[] w : wins) if (Math.abs(w[0] - refKph) <= 0.5 && Math.abs(w[1]) < 1) { s += w[2]; c++; }
            return c == 0 ? Double.NaN : round1(s / c);
        }
    }
}
