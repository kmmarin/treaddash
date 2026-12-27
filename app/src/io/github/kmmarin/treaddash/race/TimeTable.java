package io.github.kmmarin.treaddash.race;

import java.util.Arrays;

/**
 * A bot's race as a monotone table of (distance m, time s), both starting at 0. Position at a time and time at a
 * distance are linear interpolations, so gaps in metres and seconds always agree with each other.
 */
public final class TimeTable {
    public final double[] d, t;
    public final int n;

    public TimeTable(double[] d, double[] t, int n) {
        if (n < 2) throw new IllegalArgumentException("table needs 2 points");
        this.d = d; this.t = t; this.n = n;
    }

    /** total length (m) and the time to run it (s) */
    public double length() { return d[n - 1]; }
    public double total() { return t[n - 1]; }

    /** time (s) when the bot reaches distance x; beyond the end: extrapolated at the last speed */
    public double timeAt(double x) {
        if (x <= 0) return 0;
        if (x >= d[n - 1]) {
            double v = lastSpeed();
            return t[n - 1] + (x - d[n - 1]) / v;
        }
        int i = Arrays.binarySearch(d, 0, n, x);
        if (i >= 0) return t[i];
        i = -i - 1;              // d[i-1] < x < d[i]
        double dd = d[i] - d[i - 1];
        return dd <= 0 ? t[i] : t[i - 1] + (x - d[i - 1]) / dd * (t[i] - t[i - 1]);
    }

    /** distance (m) at time s, capped at the table's end */
    public double distAt(double s) {
        if (s <= 0) return 0;
        if (s >= t[n - 1]) return d[n - 1];
        int i = Arrays.binarySearch(t, 0, n, s);
        if (i >= 0) { while (i + 1 < n && t[i + 1] == s) i++; return d[i]; }
        i = -i - 1;
        double dt = t[i] - t[i - 1];
        return dt <= 0 ? d[i] : d[i - 1] + (s - t[i - 1]) / dt * (d[i] - d[i - 1]);
    }

    /** speed (m/s) at time s, from the surrounding table step */
    public double speedAt(double s) {
        if (s >= t[n - 1]) return lastSpeed();
        int i = Arrays.binarySearch(t, 0, n, Math.max(0, s));
        if (i < 0) i = -i - 1;
        i = Math.max(1, Math.min(n - 1, i));
        double dt = t[i] - t[i - 1];
        return dt > 0 ? (d[i] - d[i - 1]) / dt : lastSpeed();
    }

    private double lastSpeed() {
        for (int i = n - 1; i > 0; i--) {
            double dt = t[i] - t[i - 1];
            if (dt > 0 && d[i] > d[i - 1]) return (d[i] - d[i - 1]) / dt;
        }
        return 1;
    }

    /** the same race at speed x factor (time / factor) */
    public TimeTable scaled(double factor) {
        double[] nt = new double[n];
        for (int i = 0; i < n; i++) nt[i] = t[i] / factor;
        return new TimeTable(d, nt, n);
    }

    /** even pace: length m at kph */
    public static TimeTable even(double lengthM, double kph) {
        double v = kph / 3.6;
        return new TimeTable(new double[]{0, lengthM}, new double[]{0, lengthM / v}, 2);
    }
}
