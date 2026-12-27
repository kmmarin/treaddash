package io.github.kmmarin.treaddash.core;

/**
 * 0.18: the PB tile's live readout per distance, in cycles: the 1k projection is for the current kilometre (0-1,
 * 1-2, ...), 3k for 0-3, 3-6 km, 5k for 0-5, 5-10 km, and so on. Each cycle restarts the moment that distance is
 * completed in this run; the finished cycle's time stays readable for DONE_SHOW seconds. Projection = time in the
 * current cycle + metres left in it at the current speed (or at the cycle's average pace when stopped).
 * The PRs themselves still come from best efforts from any start point (BestEfforts / PbTracker). No Android imports.
 */
public final class PbCycle {
    /** seconds a finished cycle stays on the line (yellow) before the new one shows */
    public static final int DONE_SHOW = 12;

    public final double[] dists;
    private final int[] seg;              // completed cycles per distance
    private final double[] startT;        // running second the current cycle started
    private final double[] doneT;         // last completed cycle's time (s), -1 = none yet
    private final int[] doneAt;           // running second it completed
    private double lastR = -1, lastM;

    public PbCycle(double[] dists) {
        this.dists = dists.clone();
        int n = dists.length;
        seg = new int[n]; startT = new double[n]; doneT = new double[n]; doneAt = new int[n];
        reset();
    }

    public void reset() {
        java.util.Arrays.fill(seg, 0); java.util.Arrays.fill(startT, 0);
        java.util.Arrays.fill(doneT, -1); java.util.Arrays.fill(doneAt, -1);
        lastR = -1; lastM = 0;
    }

    /** one running second: metres are cumulative for the workout */
    public void feed(int runSec, double meters) {
        if (lastR < 0) {
            // first sample (also when picked up mid-workout): start of the current cycle estimated at the average pace
            for (int i = 0; i < dists.length; i++) {
                seg[i] = (int) Math.floor(meters / dists[i] + 1e-9);
                double m0 = seg[i] * dists[i];
                startT[i] = meters > 0 ? runSec * m0 / meters : runSec;
            }
        } else if (runSec > lastR && meters > lastM) {
            for (int i = 0; i < dists.length; i++) {
                while (meters >= (seg[i] + 1) * dists[i] - 1e-9) {
                    double mark = (seg[i] + 1) * dists[i];
                    double t = lastR + (mark - lastM) / (meters - lastM) * (runSec - lastR);
                    doneT[i] = t - startT[i];
                    doneAt[i] = runSec;
                    startT[i] = t;
                    seg[i]++;
                }
            }
        }
        if (runSec >= lastR) { lastR = runSec; lastM = Math.max(lastM, meters); }
    }

    /** projected time of distance i's current cycle; -1 when it can't be told (stopped right at its start) */
    public double projection(int i, int runSec, double meters, double kph) {
        double el = Math.max(0, runSec - startT[i]);
        double done = Math.max(0, meters - seg[i] * dists[i]), left = dists[i] - done;
        if (kph >= 1.0) return el + left / (kph / 3.6);
        if (done >= 50 && el > 0) return el * dists[i] / done;
        return -1;
    }

    /** the cycle that just finished: its time while still within DONE_SHOW s of completing, else -1 */
    public double justDone(int i, int runSec) {
        return doneAt[i] >= 0 && runSec - doneAt[i] < DONE_SHOW ? doneT[i] : -1;
    }

    /**
     * a fresh cycle: too little of it to judge yet (the first 10 % of the distance or 30 s, whichever is longer):
     * the PB tile shows it yellow, then green / orange
     */
    public boolean fresh(int i, int runSec, double meters) {
        double el = runSec - startT[i], done = meters - seg[i] * dists[i];
        return el < 30 || done < dists[i] * 0.1;
    }

    /** cycles of distance i completed in this run */
    public int cycles(int i) { return seg[i]; }
}
