package io.github.kmmarin.treaddash.core;

/**
 * Fastest efforts of one run over the PB distances, from ANY start point on a 0.1 km grid: the time each 100 m mark
 * is passed is interpolated from the (running second, metres) samples; the best effort over D metres is the smallest
 * mark[k] - mark[k - D/100]. Incremental: each new mark costs one subtraction per distance. No Android imports.
 */
public final class BestEfforts {
    public static final double[] DISTS = {1000, 3000, 5000, 10000, 15000, 16100, 21100, 42200};
    public static final String[] NAMES = {"1k", "3k", "5k", "10k", "15k", "16.1k", "21.1k", "42.2k"};
    public static final double GRID = 100;

    public final double[] best = new double[DISTS.length];     // seconds, -1 = not run yet
    public final double[] bestEndM = new double[DISTS.length]; // where the best effort ended (m)
    private double[] marks = new double[256];
    private int n;                  // marks recorded
    private int k0 = -1;            // grid index of marks[0]
    private double lastT = -1, lastM;

    public BestEfforts() { reset(); }

    public void reset() {
        java.util.Arrays.fill(best, -1);
        java.util.Arrays.fill(bestEndM, -1);
        n = 0; k0 = -1; lastT = -1; lastM = 0;
    }

    /** one sample: running seconds t, distance m (metres from the workout start) */
    public void add(double t, double m) {
        if (lastT < 0) {
            lastT = t; lastM = m;
            k0 = (int) Math.ceil(m / GRID - 1e-9);
            if (Math.abs(m - k0 * GRID) < 1e-9) push(t);
            return;
        }
        if (m > lastM && t >= lastT) {
            while ((k0 + n) * GRID <= m + 1e-9) {
                double mark = (k0 + n) * GRID;
                if (mark < lastM) { push(lastT); continue; }
                push(lastT + (mark - lastM) / (m - lastM) * (t - lastT));
            }
        }
        lastT = t; lastM = Math.max(lastM, m);
    }

    private void push(double tm) {
        if (n == marks.length) marks = java.util.Arrays.copyOf(marks, n * 2);
        marks[n++] = tm;
        int i = n - 1;
        for (int d = 0; d < DISTS.length; d++) {
            int steps = (int) Math.round(DISTS[d] / GRID);
            if (i - steps < 0) continue;
            double e = tm - marks[i - steps];
            if (best[d] < 0 || e < best[d]) { best[d] = e; bestEndM[d] = (k0 + i) * GRID; }
        }
    }

    /** index of a distance in DISTS, -1 if none */
    public static int indexOf(double d) {
        for (int i = 0; i < DISTS.length; i++) if (Math.abs(DISTS[i] - d) < 1) return i;
        return -1;
    }
}
