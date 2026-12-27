package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Runs a Program against the live Session (display only: it never controls the treadmill).
 * A step STARTS when the belt speed reaches the step's target: within +-0.2 km/h (or when the speed crosses the
 * target); a recover step starts when the speed drops to/below target + 0.2. Until then the step waits
 * ("Set speed to X km/h to start"). The step's length is counted from that moment using the log's metres or
 * running seconds. Emits beep events (start, end, 3-2-1 countdown, done). No Android imports.
 */
public final class ProgramRunner {
    public static final int EV_START = 1, EV_END = 2, EV_COUNT = 3, EV_DONE = 4;
    public static final double TOL = 0.2;

    public final Program program;
    public int idx;              // current step
    public boolean started;      // current step is running
    public boolean done;
    public double startM; public int startSec;
    public double doneAmt;       // metres or seconds done in the current step
    private int lastSign;        // sign of (speed - target) while waiting
    private int nextCount = 4;
    private int workoutId = -1;
    public final double[] actM, actSec;   // per-step results
    public final boolean[] completed;
    public final List<Integer> events = new ArrayList<Integer>();

    // ---- heart-rate steps
    public static final int IN = 0, HIGH = 1, LOW = -1;
    public static final int TREND_SEC = 15, DWELL_SEC = 15, FAR_BPM = 6;
    public final int[] hrSec, inBandSec;   // per step: running seconds with HR / with HR inside the band
    public final long[] hrSumStep;         // per step: sum of HR over hrSec (for the average)
    public int hrState = IN, stateSince;   // coaching state (hysteresis) and since when (running s)
    public boolean noHr;                   // HR step without a heart-rate signal (timing paused)
    public double slope;                   // HR trend, bpm per second over the last 15 s
    private int lastUpSec; private double lastUpM;
    private final int[] trT = new int[TREND_SEC + 1], trH = new int[TREND_SEC + 1];
    private int trN;

    public ProgramRunner(Program p) {
        program = p;
        int n = p.steps.size();
        actM = new double[n];
        actSec = new double[n];
        completed = new boolean[n];
        hrSec = new int[n]; inBandSec = new int[n]; hrSumStep = new long[n];
    }

    /** % of the HR-covered step time inside the band, -1 when no HR yet */
    public int inBandPct(int i) { return hrSec[i] > 0 ? (int) Math.round(inBandSec[i] * 100.0 / hrSec[i]) : -1; }

    public int avgHr(int i) { return hrSec[i] > 0 ? (int) Math.round((double) hrSumStep[i] / hrSec[i]) : 0; }

    /** least-squares slope (bpm/s) of n samples */
    public static double slopeOf(int[] t, int[] h, int n) {
        if (n < 3) return 0;
        double mt = 0, mh = 0;
        for (int i = 0; i < n; i++) { mt += t[i]; mh += h[i]; }
        mt /= n; mh /= n;
        double num = 0, den = 0;
        for (int i = 0; i < n; i++) { num += (t[i] - mt) * (h[i] - mh); den += (t[i] - mt) * (t[i] - mt); }
        return den > 0 ? num / den : 0;
    }

    /**
     * Coaching state with hysteresis. Leaves IN when HR is 3+ bpm outside the band, or outside and still
     * moving away (15 s trend); comes back IN when 2+ bpm inside, or inside and the trend points back in.
     * A change needs DWELL_SEC in the current state, unless HR is FAR_BPM+ outside the band.
     */
    public static int nextState(int state, int hr, double slope, int lo, int hi, int sinceSec) {
        boolean far = hr > hi + FAR_BPM || hr < lo - FAR_BPM;
        int want;
        if (state == IN) {
            if (hr > hi + 2 || (hr > hi && slope > 0.05)) want = HIGH;
            else if (hr < lo - 2 || (hr < lo && slope < -0.05)) want = LOW;
            else want = IN;
        } else if (state == HIGH) {
            if (hr < lo - 2) want = LOW;
            else if (hr <= hi - 2 || (hr <= hi && slope < 0)) want = IN;
            else want = HIGH;
        } else {
            if (hr > hi + 2) want = HIGH;
            else if (hr >= lo + 2 || (hr >= lo && slope > 0)) want = IN;
            else want = LOW;
        }
        if (want == state) return state;
        if (sinceSec < DWELL_SEC && !(far && want != IN)) return state;
        return want;
    }

    /** the console key below / above the current speed (0 = none) */
    public static int keyDown(double kph) {
        for (int n = 12; n >= 1; n--) if (Program.keyKph(n) < kph - 0.3) return n;
        return 0;
    }

    public static int keyUp(double kph) {
        for (int n = 1; n <= 12; n++) if (Program.keyKph(n) > kph + 0.3) return n;
        return 0;
    }

    /** coaching line for the current HR step */
    public String hrPrompt(Session s) {
        Program.Step st = step();
        if (st == null || !st.isHr()) return "";
        if (noHr) return "No HR: wear strap";
        int[] b = st.band();
        if (hrState == HIGH) {
            int k = keyDown(s.kph);
            return "HR " + s.hr + " > " + b[1] + ": " + (k > 0 ? "drop to " + k + " / " + Fmt.pace(3600.0 / Program.keyKph(k)) : "slow down")
                    + (slope < -0.1 ? " (falling)" : "");
        }
        if (hrState == LOW) {
            int k = keyUp(s.kph);
            return "Below " + b[0] + ": " + (k > 0 ? "up to " + k + " / " + Fmt.pace(3600.0 / Program.keyKph(k)) : "speed up")
                    + (slope > 0.1 ? " (rising)" : "");
        }
        return "In zone ✓";
    }

    private void startHrStep(Session s) {
        started = true;
        startM = s.meters; startSec = s.runSec; doneAmt = 0;
        lastUpSec = s.runSec; lastUpM = s.meters;
        hrState = IN; stateSince = s.runSec; trN = 0; slope = 0;
        nextCount = 4;
        events.add(EV_START);
    }

    private void updateHr(Session s, Program.Step st) {
        if (!started) startHrStep(s);      // HR steps start right away (no "set speed")
        int dt = s.runSec - lastUpSec;
        double dm = Math.max(0, s.meters - lastUpM);
        if (dt <= 0) return;
        lastUpSec = s.runSec; lastUpM = s.meters;
        noHr = !s.hrFresh();
        if (noHr) return;                  // no heart rate: step timing pauses
        doneAmt += st.byMeters ? dm : dt;
        int[] b = st.band();
        hrSec[idx] += dt;
        hrSumStep[idx] += (long) s.hr * dt;
        if (s.hr >= b[0] && s.hr <= b[1]) inBandSec[idx] += dt;
        // trend over the last 15 s
        if (trN == trT.length) { System.arraycopy(trT, 1, trT, 0, trN - 1); System.arraycopy(trH, 1, trH, 0, trN - 1); trN--; }
        trT[trN] = s.runSec; trH[trN] = s.hr; trN++;
        while (trN > 1 && trT[0] < s.runSec - TREND_SEC) { System.arraycopy(trT, 1, trT, 0, trN - 1); System.arraycopy(trH, 1, trH, 0, trN - 1); trN--; }
        slope = slopeOf(trT, trH, trN);
        int ns = nextState(hrState, s.hr, slope, b[0], b[1], s.runSec - stateSince);
        if (ns != hrState) { hrState = ns; stateSince = s.runSec; }
        double left = st.length - doneAmt;
        double secsLeft = st.byMeters ? (s.kph >= 1 ? left / (s.kph / 3.6) : 1e9) : left;
        int c = (int) Math.ceil(secsLeft - 1e-6);
        if (left > 0 && c >= 1 && c <= 3 && c < nextCount) { events.add(EV_COUNT); nextCount = c; }
        if (left <= 0) finishStep(s);
    }

    public Program.Step step() { return done ? null : program.steps.get(idx); }

    public Program.Step next() { return idx + 1 < program.steps.size() ? program.steps.get(idx + 1) : null; }

    /** length left in the current step (metres or seconds) */
    public double left() { Program.Step s = step(); return s == null ? 0 : Math.max(0, s.length - doneAmt); }

    public double progress() { Program.Step s = step(); return s == null ? 1 : Math.min(1, Math.max(0, doneAmt / s.length)); }

    public void update(Session s) {
        if (done) return;
        if (s.workoutId != workoutId) {
            // a new treadmill workout started (metres/time restart from 0): the current step waits again
            if (workoutId != -1 && started) { started = false; doneAmt = 0; noHr = false; }
            workoutId = s.workoutId;
        }
        if (!s.moving()) return;
        Program.Step st = program.steps.get(idx);
        if (st.isHr()) { updateHr(s, st); return; }
        double target = st.targetKph();
        if (!started && st.free) {          // fixed timeline: starts as soon as the previous step ends
            started = true;
            startM = s.meters; startSec = s.runSec; doneAmt = 0;
            nextCount = 4;
            events.add(EV_START);
        }
        if (!started) {
            double d = s.kph - target;
            int sign = d > 0 ? 1 : (d < 0 ? -1 : 0);
            boolean ok;
            if (st.kind == Program.RECOVER) ok = s.kph >= 0.5 && s.kph <= target + TOL;
            else ok = Math.abs(d) <= TOL + 1e-9 || (lastSign != 0 && sign != 0 && sign != lastSign && s.kph >= 0.5);
            if (s.kph >= 0.5) lastSign = sign;
            if (ok) {
                started = true;
                startM = s.meters; startSec = s.runSec; doneAmt = 0;
                nextCount = 4;
                events.add(EV_START);
            }
            return;
        }
        doneAmt = st.byMeters ? s.meters - startM : s.runSec - startSec;
        double left = st.length - doneAmt;
        double secsLeft = st.byMeters ? (s.kph >= 1 ? left / (s.kph / 3.6) : 1e9) : left;
        int c = (int) Math.ceil(secsLeft - 1e-6);
        if (left > 0 && c >= 1 && c <= 3 && c < nextCount) { events.add(EV_COUNT); nextCount = c; }
        if (left <= 0) finishStep(s);
    }

    private void finishStep(Session s) {
        actM[idx] = s.meters - startM;
        actSec[idx] = s.runSec - startSec;
        completed[idx] = true;
        advance(s);
    }

    private void advance(Session s) {
        started = false; doneAmt = 0; lastSign = 0; nextCount = 4; noHr = false;
        idx++;
        if (idx >= program.steps.size()) {
            done = true; idx = program.steps.size() - 1;
            events.add(EV_DONE);
        } else {
            events.add(EV_END);
            update(s);         // the next step may already be at its target speed
        }
    }

    /** skip the current step (from the UI) */
    public void skip(Session s) {
        if (done) return;
        if (started) { actM[idx] = s.meters - startM; actSec[idx] = s.runSec - startSec; }
        advance(s);
    }

    /** actual pace of a finished step in s/km, 0 if unknown */
    public double actualPace(int i) { return actM[i] >= 10 ? actSec[i] / (actM[i] / 1000.0) : 0; }
}
