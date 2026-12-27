package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * 0.18: the non-exercise VO2max model, the blended VO2max est., Banister TRIMP and fitness / fatigue / form.
 * Same rules as the phone page. No Android imports.
 *  - Jackson et al. 1990: VO2max = 56.363 + 1.921 PA - 0.381 age - 0.754 BMI + 10.987 (male). PA 0..7 from the last
 *    28 days of runs: weekly running minutes m < 30 -> 2, < 60 -> 3, < 90 -> 4, < 180 -> 5, < 300 -> 6, else 7.
 *    Our adjustment: with a resting HR set, -0.2 x (rest - 60).
 *  - VO2max est. = 0.8 VDOT + 0.2 non-exercise when a VDOT exists (90 days), else the non-exercise value alone.
 *  - TRIMP (Banister) per second: dt_min x x x k e^(b x), x = %HRR clamped 0..1; male k 0.64 b 1.92, female k 0.86
 *    b 1.67, unset sex uses the male values.
 *  - Fitness (CTL) = EWMA of daily load, 42-day time constant; fatigue (ATL) 7-day; form (TSB) = yesterday's CTL - ATL.
 *    The series starts at the first logged day at 0 (so it ramps up over the first weeks).
 */
public final class Fitness {
    private Fitness() {}

    /** PA rating 0..7 from weekly running minutes */
    public static int pa(double weeklyMin) {
        return weeklyMin < 30 ? 2 : weeklyMin < 60 ? 3 : weeklyMin < 90 ? 4 : weeklyMin < 180 ? 5 : weeklyMin < 300 ? 6 : 7;
    }

    public static double bmi(double kg, int cm) { return kg > 0 && cm > 0 ? kg / Math.pow(cm / 100.0, 2) : Double.NaN; }

    /** Jackson non-exercise VO2max (+ our resting-HR adjustment when rest > 0); NaN without age / BMI */
    public static double nonExercise(int age, boolean male, double bmi, int pa, int restHr) {
        if (age < 0 || Double.isNaN(bmi)) return Double.NaN;
        double v = 56.363 + 1.921 * pa - 0.381 * age - 0.754 * bmi + (male ? 10.987 : 0);
        if (restHr > 0) v -= 0.2 * (restHr - 60);
        return v;
    }

    /** the blend: 0.8 VDOT + 0.2 non-exercise; either alone when the other is missing; NaN when both are */
    public static double blend(double vdot, double nonEx) {
        if (!Double.isNaN(vdot) && !Double.isNaN(nonEx)) return Vo2.round1(0.8 * vdot + 0.2 * nonEx);
        if (!Double.isNaN(vdot)) return Vo2.round1(vdot);
        return Double.isNaN(nonEx) ? Double.NaN : Vo2.round1(nonEx);
    }

    /** TRIMP of dtSec seconds at hr (0 when no HR) */
    public static double trimp(double dtSec, int hr, int max, int rest, boolean female) {
        if (hr <= 0 || max <= rest) return 0;
        double x = Math.max(0, Math.min(1, (hr - rest) / (double) (max - rest)));
        double k = female ? 0.86 : 0.64, b = female ? 1.67 : 1.92;
        return dtSec / 60.0 * x * k * Math.exp(b * x);
    }

    /** one day of the series */
    public static final class Day {
        public final String date;
        public final double load, ctl, atl, tsb;
        Day(String date, double load, double ctl, double atl, double tsb) { this.date = date; this.load = load; this.ctl = ctl; this.atl = atl; this.tsb = tsb; }
    }

    /** daily loads (date -> sum of TRIMP) to the CTL / ATL / TSB series from the first day to `to` (inclusive) */
    public static List<Day> series(Map<String, Double> loads, String to) {
        List<Day> out = new ArrayList<Day>();
        if (loads.isEmpty()) return out;
        TreeMap<String, Double> m = new TreeMap<String, Double>(loads);
        int d0 = Vo2.dayNo(m.firstKey()), d1 = Math.max(Vo2.dayNo(to), Vo2.dayNo(m.lastKey()));
        double kc = 1 - Math.exp(-1 / 42.0), ka = 1 - Math.exp(-1 / 7.0), ctl = 0, atl = 0;
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"), Locale.US);
        for (int d = d0; d <= d1; d++) {
            c.setTimeInMillis(d * 86400000L);
            String ds = String.format(Locale.US, "%04d-%02d-%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH));
            double load = m.containsKey(ds) ? m.get(ds) : 0;
            double tsb = ctl - atl;                    // yesterday's
            ctl += (load - ctl) * kc;
            atl += (load - atl) * ka;
            out.add(new Day(ds, load, ctl, atl, tsb));
        }
        return out;
    }

    /** "fresh" / "neutral" / "training" / "overreaching" */
    public static String formWord(double tsb) {
        return tsb > 5 ? "fresh" : tsb >= -10 ? "neutral" : tsb >= -30 ? "training" : "overreaching";
    }

    /** load.json: [{"date","load","ctl","atl","tsb"}, ...] */
    public static String json(List<Day> days) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < days.size(); i++) {
            Day d = days.get(i);
            if (i > 0) b.append(",\n ");
            b.append(String.format(Locale.US, "{\"date\":\"%s\",\"load\":%.1f,\"ctl\":%.1f,\"atl\":%.1f,\"tsb\":%.1f}", d.date, d.load, d.ctl, d.atl, d.tsb));
        }
        return b.append("]\n").toString();
    }

    /** weekly running minutes over the 28 days up to `day` from (date, running seconds) pairs */
    public static double weeklyMinutes(List<String[]> runs, String day) {
        int to = Vo2.dayNo(day);
        double s = 0;
        for (String[] r : runs) {
            int d = Vo2.dayNo(r[0]);
            if (d != Integer.MIN_VALUE && d <= to && d > to - 28) s += Double.parseDouble(r[1]);
        }
        return s / 60 / 4;
    }
}
