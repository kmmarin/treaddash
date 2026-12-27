package io.github.kmmarin.treaddash.core;

import java.util.Locale;

/**
 * Guided max HR test (runs next to the ProgramRunner of Program.maxHrTest; display only).
 * Optional 2-minute resting phase before the warm-up (standing still): resting HR = lowest 60 s average.
 * During the test: one HR sample per second of log time (the last fresh value); a sample is rejected as a strap
 * artefact when it is above 220 / below 30 bpm or jumps more than 15 bpm per second from the last accepted sample.
 * Peak = the highest 5-second average of accepted samples; the time to peak is counted from the start of the test.
 * No Android imports.
 */
public final class MaxHrTest {
    public static final int REST_SEC = 120, REST_WINDOW = 60, SMOOTH = 5, MAX_JUMP = 15, MAX_BPM = 220, MIN_BPM = 30;
    public static final int IDLE = 0, RESTING = 1, RUNNING = 2, DONE = 3;

    public int phase = IDLE;
    public int peak;                 // highest 5 s average (bpm), 0 = none yet
    public int peakAtSec = -1;       // seconds from the test start to the peak
    public int rest;                 // measured resting HR (0 = not measured)
    public int rejected;             // artefact samples thrown away
    public boolean stopped;          // ended with STOP
    public int lastHr;               // last accepted sample

    // accepted samples of the last 5 s / resting samples (one per second)
    private final int[] winT = new int[SMOOTH], winH = new int[SMOOTH];
    private int winN;
    private int lastT = Integer.MIN_VALUE, accT = Integer.MIN_VALUE, accHr;
    private int startT = Integer.MIN_VALUE;   // log second when the test (first step) started
    private int restStartT = Integer.MIN_VALUE;
    private final int[] restHr = new int[REST_SEC + 5];
    private int restN;

    /** begin with the optional resting measurement */
    public void startRest() { phase = RESTING; restN = 0; restStartT = Integer.MIN_VALUE; }

    /** skip / end the resting part: the test waits for the first step */
    public void skipRest() {
        if (phase == RESTING) rest = restLowest();
        phase = RUNNING;
    }

    public void stop() { if (phase != DONE) { stopped = phase == RUNNING || phase == RESTING; phase = DONE; } }

    public boolean started() { return startT != Integer.MIN_VALUE; }

    /** seconds left of the resting part */
    public int restLeft(Session s) {
        if (restStartT == Integer.MIN_VALUE) return REST_SEC;
        return Math.max(0, REST_SEC - (sec(s) - restStartT));
    }

    private static int sec(Session s) { return s.timeOfDayMs < 0 ? 0 : s.timeOfDayMs / 1000; }

    /** called after every parsed log line */
    public void update(Session s, ProgramRunner r) {
        if (phase == IDLE || phase == DONE) return;
        int t = sec(s);
        if (lastT != Integer.MIN_VALUE && t < lastT - 43200) t += 86400;   // past midnight
        if (phase == RUNNING && r != null && r.done && started()) { phase = DONE; return; }
        if (t == lastT) return;
        lastT = t;
        if (phase == RESTING) {
            if (restStartT == Integer.MIN_VALUE) restStartT = t;
            if (s.hrFresh() && restN < restHr.length) restHr[restN++] = s.hr;
            if (t - restStartT >= REST_SEC) skipRest();
            return;
        }
        // RUNNING: the test clock starts with the first program step
        if (!started()) {
            if (r == null || !r.started) return;
            startT = t;
        }
        if (s.hrFresh()) sample(t, s.hr);
        if (r != null && r.done) phase = DONE;
    }

    /** one HR sample at log second t (public for tests) */
    public void sample(int t, int hr) {
        if (startT == Integer.MIN_VALUE) startT = t;
        if (hr > MAX_BPM || hr < MIN_BPM) { rejected++; return; }
        if (accT != Integer.MIN_VALUE) {
            int dt = Math.max(1, t - accT);
            if (Math.abs(hr - accHr) > MAX_JUMP * dt) { rejected++; return; }
        }
        accT = t; accHr = hr; lastHr = hr;
        // 5 s window
        while (winN > 0 && winT[0] <= t - SMOOTH) { System.arraycopy(winT, 1, winT, 0, winN - 1); System.arraycopy(winH, 1, winH, 0, winN - 1); winN--; }
        if (winN == SMOOTH) { System.arraycopy(winT, 1, winT, 0, winN - 1); System.arraycopy(winH, 1, winH, 0, winN - 1); winN--; }
        winT[winN] = t; winH[winN] = hr; winN++;
        if (winN < 3) return;                     // need a few seconds before a 5 s average means anything
        double sum = 0;
        for (int i = 0; i < winN; i++) sum += winH[i];
        int avg = (int) Math.round(sum / winN);
        if (avg > peak) { peak = avg; peakAtSec = t - startT; }
    }

    /** lowest 60 s average of the resting samples (fewer samples: their average), 0 when none */
    public int restLowest() {
        if (restN == 0) return 0;
        int w = Math.min(REST_WINDOW, restN);
        double best = 1e9, sum = 0;
        for (int i = 0; i < restN; i++) {
            sum += restHr[i];
            if (i >= w) sum -= restHr[i - w];
            if (i >= w - 1) best = Math.min(best, sum / w);
        }
        return (int) Math.round(best);
    }

    /** add a resting sample directly (tests) */
    public void restSample(int hr) { if (restN < restHr.length) restHr[restN++] = hr; }

    // ------------------------------------------------------------------ zones from a test

    /**
     * Proposed cut-offs (upper bpm of Z1..Z4). With a resting HR: heart-rate reserve (Karvonen), zones start at
     * 60/70/80/90 % of (max - rest) + rest (the method Apple uses when it knows resting HR). Without: % of max,
     * zones start at 70/78/85/92 %.
     */
    public static int[] cuts(int max, int rest) {
        int[] c = new int[4];
        double[] p = rest > 0 ? new double[]{0.60, 0.70, 0.80, 0.90} : new double[]{0.70, 0.78, 0.85, 0.92};
        for (int i = 0; i < 4; i++) {
            double start = rest > 0 ? rest + p[i] * (max - rest) : p[i] * max;   // first bpm of zone i+2
            c[i] = (int) Math.ceil(start - 1e-9) - 1;
        }
        return c;
    }

    public static String method(int rest) { return rest > 0 ? "heart-rate reserve (Karvonen)" : "% of max HR"; }

    // ------------------------------------------------------------------ /sdcard/TreadDash/zones.json

    /** {"v":1,"source":"test|manual|apple-default","date":"YYYY-MM-DD","max":N,"rest":N|null,"cuts":[a,b,c,d]} */
    public static String zonesJson(String source, String date, int max, int rest, int[] cuts) {
        return String.format(Locale.US, "{\"v\":1,\"source\":%s,\"date\":%s,\"max\":%d,\"rest\":%s,\"cuts\":[%d,%d,%d,%d]}\n",
                Json.quote(source), Json.quote(date), max, rest > 0 ? String.valueOf(rest) : "null", cuts[0], cuts[1], cuts[2], cuts[3]);
    }

    /** parsed zones.json */
    public static final class ZonesFile {
        public String source = "", date = "";
        public int max, rest;
        public int[] cuts;
    }

    @SuppressWarnings("unchecked")
    public static ZonesFile parseZones(String text) {
        Object o = Json.parse(text);
        if (!(o instanceof java.util.Map)) throw new IllegalArgumentException("zones.json: not an object");
        java.util.Map<String, Object> m = (java.util.Map<String, Object>) o;
        ZonesFile z = new ZonesFile();
        z.source = String.valueOf(m.get("source"));
        z.date = String.valueOf(m.get("date"));
        z.max = m.get("max") instanceof Double ? (int) Math.round((Double) m.get("max")) : 0;
        z.rest = m.get("rest") instanceof Double ? (int) Math.round((Double) m.get("rest")) : 0;
        Object c = m.get("cuts");
        if (!(c instanceof java.util.List) || ((java.util.List<Object>) c).size() != 4) throw new IllegalArgumentException("zones.json: cuts must have 4 numbers");
        z.cuts = new int[4];
        for (int i = 0; i < 4; i++) z.cuts[i] = (int) Math.round((Double) ((java.util.List<Object>) c).get(i));
        return z;
    }
}
