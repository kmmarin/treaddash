package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;

/**
 * Live workout state + statistics built from the iFit log (state machine of wolf2tcx.py).
 * States: Idle -> WarmUp -> Workout <-> Paused -> WorkoutResults -> Idle.
 * One "point" per new running second ("Set current time (r) to N" while WarmUp/Workout), like the TCX export;
 * climb, calories (ACSM), HR average and km splits are integrated over those points.
 * Plain Java, no Android imports.
 */
public final class Session {
    // ---- raw values from the log
    public String state = "Unknown";
    public double kph, grade, watts;
    public int hr;
    public double weightKg;        // 0 = unknown (iFit's "User Weight")
    /** 0.18: the runner profile's weight (kg, 0 = unset): used first for calories (not reset with the workout) */
    public double profileKg;
    public double meters;          // cumulative metres of this workout
    public int runSec;             // running time, pauses excluded
    public int timeOfDayMs = -1;   // time of the last parsed line

    // ---- workout lifecycle
    public boolean active;         // a workout is in progress (WarmUp/Workout/Paused)
    public boolean finished;       // the last workout reached WorkoutResults/Idle (stats kept for display)
    public boolean recovered;      // workout start was not in the log (picked up mid-workout)
    public int workoutId;          // increments at each new workout
    public int pauses;
    public boolean seenState;

    // ---- integrated stats
    public double climbM, kcal, maxKph;
    public long hrSum; public int hrN, hrMax;
    public int points;
    private int lastR = -1; private double lastM, lastG;
    public final ArrayList<Double> splits = new ArrayList<Double>();  // seconds per completed km
    private double lastSplitAt;   // running seconds at the last km mark
    /** average watts / heart rate of each completed km (0 = none seen); same indexes as splits */
    public final ArrayList<Double> splitWatts = new ArrayList<Double>(), splitHr = new ArrayList<Double>();
    private double kmW, kmH; private int kmWn, kmHn;
    public static final double LAP_M = 400.0;
    /** finish-time distances (lap tile column): 1k, 5k, 10k, 15k, 21.1k, 42.2k */
    public static final double[] PRED_M = {1000, 5000, 10000, 15000, 21100, 42200};
    public static final String[] PRED_NAMES = {"1k", "5k", "10k", "15k", "21.1k", "42.2k"};
    /** running seconds when each PRED_M distance was reached (interpolated), -1 = not yet / unknown */
    public final double[] predAt = new double[PRED_M.length];
    /** this run's best efforts on the 0.1 km grid (PB distances) */
    public final BestEfforts best = new BestEfforts();
    /** 400 m lap times (s, -1 = unknown: picked up mid-workout), laps measured from distance 0 */
    public final ArrayList<Double> laps = new ArrayList<Double>();
    private double lastLapAt;      // running seconds at the last 400 m mark
    public int startTodMs = -1;    // time of day the workout started (approx. when picked up mid-workout)
    /** running seconds spent at each heart rate (index = bpm, capped at 255): zone times for any max HR */
    public final int[] hrSecAt = new int[256];
    public int hrSec;              // running seconds with a heart rate
    // rolling window of (running second, metres) points covering at least the last 1000 m
    private double[] winT = new double[64], winM = new double[64];
    private int winHead, winN;

    /**
     * iFit sometimes stops writing SetMeters for a whole workout ("Not recording CurrentDistance ...
     * because the console info is not trustworthy"). When no SetMeters came for METERS_GAP running seconds, distance
     * is integrated from the belt speed instead (distEstimated = true). If SetMeters comes back, the larger wins.
     */
    public boolean distEstimated;
    /** 0.18: per-distance cycles for the PB tile's live readout */
    public final PbCycle cycle = new PbCycle(BestEfforts.DISTS);
    /** 0.18: steady HR windows (trends: HR at 10 km/h) */
    public final Vo2.HrWindows hrWin = new Vo2.HrWindows();
    /** 0.18: Banister TRIMP of this workout so far (Fitness.trimp), with the runner's HRmax / rest / sex set by the UI */
    public double trimp;
    public volatile int trimpMax = 185, trimpRest = 60;
    public volatile boolean trimpFemale;
    private int metersAtSec;       // running second of the last SetMeters (this workout)
    static final int METERS_GAP = 3;
    /** seconds left in iFit's warm-up countdown ("Changed CurrentTime to: N" while WarmUp), -1 = unknown */
    public int warmLeft = -1;

    public boolean paused() { return active && "Paused".equals(state); }
    public boolean moving() { return active && ("WarmUp".equals(state) || "Workout".equals(state)); }

    void onState(String from, String to) {
        seenState = true;
        state = to;
        if (!"WarmUp".equals(to)) warmLeft = -1;
        if (!active && ("Idle".equals(from) || "Unknown".equals(from)) && ("WarmUp".equals(to) || "Workout".equals(to))) {
            startWorkout(false);
        } else if (active && "Paused".equals(to)) {
            pauses++;
        } else if (active && ("WorkoutResults".equals(to) || "Idle".equals(to))) {
            active = false;
            finished = points > 0;
        }
    }

    private void startWorkout(boolean recov) {
        active = true; finished = false; recovered = recov;
        workoutId++;
        meters = 0; hr = 0; runSec = 0; pauses = 0;
        climbM = 0; kcal = 0; maxKph = 0; hrSum = 0; hrN = 0; hrMax = 0; points = 0;
        lastR = -1; lastM = 0; lastG = 0;
        splits.clear(); lastSplitAt = 0;
        splitWatts.clear(); splitHr.clear(); kmW = 0; kmH = 0; kmWn = 0; kmHn = 0;
        laps.clear(); lastLapAt = 0;
        java.util.Arrays.fill(predAt, -1);
        best.reset();
        startTodMs = timeOfDayMs;
        java.util.Arrays.fill(hrSecAt, 0); hrSec = 0;
        winHead = 0; winN = 0;
        distEstimated = false; metersAtSec = 0;
        cycle.reset();
        hrWin.reset();
        trimp = 0;
    }

    /** forget everything (e.g. before a replay); workoutId keeps counting */
    public void reset() {
        startWorkout(false);
        active = false; finished = false; seenState = false; state = "Unknown";
        kph = 0; grade = 0; watts = 0; weightKg = 0; timeOfDayMs = -1; hrTodMs = -1; fan = "";
    }

    void onKph(double v) { kph = v; if (active && v > maxKph) maxKph = v; }
    void onGrade(double v) { grade = v; }
    void onWatts(double v) { watts = v; }
    void onHr(int v) { hr = v; hrTodMs = timeOfDayMs; }
    /** console fan state from iFit's "Changed FanState ... to: X" (Off/Low/Medium/High/Auto), "" = not seen yet.
     *  Logged on change only, so the last value is kept (not reset with the workout). */
    public String fan = "";
    void onFan(String to) { fan = "Unknown".equals(to) ? "" : to; }

    /** time of day of the last heart-rate line (-1 = never) */
    public int hrTodMs = -1;
    public static final int HR_STALE_MS = 90000;

    /** a heart rate is coming in: > 0 and seen within the last 90 s of log time (iFit logs HR on change) */
    public boolean hrFresh() {
        if (hr <= 0) return false;
        if (hrTodMs < 0 || timeOfDayMs < 0) return true;
        int age = timeOfDayMs - hrTodMs;
        if (age < 0) age += 86400000;
        return age <= HR_STALE_MS;
    }
    void onWeight(double v) { weightKg = v; }

    void onCurrentTime(int v) { if ("WarmUp".equals(state)) warmLeft = v; }

    void onMeters(double m) {
        if (active) { meters = Math.max(meters, m); metersAtSec = runSec; }
        else if (!finished) meters = m;     // after a workout iFit resets to 0: keep the final distance on screen
    }

    void onRunTime(int sec) {
        if (!active && !seenState && sec > 0) {
            // log tail started mid-workout: no state line seen yet, but the clock is running
            double m0 = meters;
            startWorkout(true);
            state = "Workout";
            meters = m0;          // SetMeters is cumulative for the workout
            lastSplitAt = 0;
            if (timeOfDayMs >= 0) startTodMs = ((timeOfDayMs - sec * 1000) % 86400000 + 86400000) % 86400000;
        }
        if (!active || !moving()) return;
        if (lastR >= 0 && sec <= lastR) return;
        if (lastR >= 0 && sec - metersAtSec > METERS_GAP && kph > 0) {   // iFit isn't logging distance: use speed
            meters += kph / 3.6 * Math.min(10, sec - lastR);
            distEstimated = true;
        }
        runSec = sec;
        cycle.feed(sec, meters);
        hrWin.feed(sec, kph, grade, hrFresh() ? hr : 0);
        if (lastR >= 0 && sec > lastR) trimp += Fitness.trimp(Math.min(10, sec - lastR), hrFresh() ? hr : 0, trimpMax, trimpRest, trimpFemale);
        double m = meters;
        if (lastR < 0 && m >= 1000) {         // picked up mid-workout: earlier km splits are unknown (-1)
            while (m >= (splits.size() + 1) * 1000.0) { splits.add(-1.0); splitWatts.add(0.0); splitHr.add(0.0); }
            lastSplitAt = sec;
        }
        if (lastR < 0 && m >= LAP_M) {
            while (m >= (laps.size() + 1) * LAP_M) laps.add(-1.0);
            lastLapAt = sec;
        }
        if (lastR >= 0) {
            int dt = Math.max(1, sec - lastR);
            double dm = Math.max(0.0, m - lastM);
            double v = dm / dt * 60.0;            // m/min
            double g = lastG / 100.0;
            climbM += dm * g;
            double vo2 = v > 134 ? (0.2 * v + 0.9 * v * g + 3.5) : (0.1 * v + 1.8 * v * g + 3.5);  // ACSM ml/kg/min
            kcal += vo2 * weight() / 1000.0 * 5.0 * dt / 60.0;
            // km splits: interpolate the crossing time
            while (m >= (splits.size() + 1) * 1000.0 && dm > 0) {
                double mark = (splits.size() + 1) * 1000.0;
                double t = lastR + (mark - lastM) / dm * dt;
                if (t < lastR) t = lastR;
                splits.add(t - lastSplitAt);
                lastSplitAt = t;
                splitWatts.add(kmWn > 0 ? kmW / kmWn : 0.0);
                splitHr.add(kmHn > 0 ? kmH / kmHn : 0.0);
                kmW = 0; kmH = 0; kmWn = 0; kmHn = 0;
            }
            for (int k = 0; k < PRED_M.length; k++)       // finish-time marks: interpolate the crossing
                if (predAt[k] < 0 && lastM < PRED_M[k] && m >= PRED_M[k] && dm > 0) predAt[k] = lastR + (PRED_M[k] - lastM) / dm * dt;
            while (m >= (laps.size() + 1) * LAP_M && dm > 0) {
                double mark = (laps.size() + 1) * LAP_M;
                double t = lastR + (mark - lastM) / dm * dt;
                if (t < lastR) t = lastR;
                laps.add(t - lastLapAt);
                lastLapAt = t;
            }
        }
        if (hr > 0) { hrSum += hr; hrN++; if (hr > hrMax) hrMax = hr; kmH += hr; kmHn++; }
        if (watts > 0) { kmW += watts; kmWn++; }
        if (lastR >= 0 && hr > 0) {
            int dt = Math.max(1, sec - lastR);
            hrSecAt[Math.min(255, hr)] += dt;
            hrSec += dt;
        }
        addWin(sec, m);
        best.add(sec, m);
        points++;
        lastR = sec; lastM = m; lastG = grade;
    }

    private void addWin(double t, double m) {
        int cap = winT.length;
        if (winN == cap) {                 // grow (keeps order)
            double[] nt = new double[cap * 2], nm = new double[cap * 2];
            for (int i = 0; i < winN; i++) { nt[i] = winT[(winHead + i) % cap]; nm[i] = winM[(winHead + i) % cap]; }
            winT = nt; winM = nm; winHead = 0; cap *= 2;
        }
        int at = (winHead + winN) % cap;
        winT[at] = t; winM[at] = m; winN++;
        // drop old points while the second-oldest is still >= 1000 m behind (keep one point at/before the mark)
        while (winN >= 2 && winM[(winHead + 1) % cap] <= m - 1000.0) { winHead = (winHead + 1) % cap; winN--; }
    }

    /** metres covered by the rolling window (up to 1000) */
    public double lastKmM() {
        if (winN < 2) return 0;
        int cap = winT.length;
        double m = winM[(winHead + winN - 1) % cap], m0 = winM[winHead];
        return Math.min(1000.0, m - m0);
    }

    /** pace (s/km) over the most recent 1000 m (or what there is, from 50 m); 0 when unknown */
    public double lastKmPace() {
        if (winN < 2) return 0;
        int cap = winT.length;
        int li = (winHead + winN - 1) % cap;
        double t = winT[li], m = winM[li];
        double t0 = winT[winHead], m0 = winM[winHead];
        if (m - m0 > 1000.0) {             // interpolate the time at the 1000 m mark between the two oldest points
            int i1 = (winHead + 1) % cap;
            double t1 = winT[i1], m1 = winM[i1], mark = m - 1000.0;
            t0 = m1 > m0 ? t0 + (mark - m0) / (m1 - m0) * (t1 - t0) : t1;
            m0 = mark;
        }
        double dm = m - m0, dt = t - t0;
        if (dm < 50 || dt <= 0) return 0;
        return dt / (dm / 1000.0);
    }

    /** running seconds in HR zones: result[1..5] (index 0 unused) for the given max HR */
    public int[] zoneSec(int maxHr) { return zoneSec(Zones.pct(maxHr)); }

    /** running seconds in each zone of zs: result[1..5] */
    public int[] zoneSec(Zones zs) {
        int[] z = new int[6];
        for (int b = 1; b < 256; b++) if (hrSecAt[b] > 0) z[zs.zone(b)] += hrSecAt[b];
        return z;
    }

    /** calories weight: the runner profile's, then iFit's "User Weight", then 75 kg */
    public double weight() { return profileKg > 0 ? profileKg : weightKg > 0 ? weightKg : 75.0; }

    // ---- derived values for display
    public int hrAvg() { return hrN > 0 ? (int) Math.round((double) hrSum / hrN) : 0; }

    /** current pace in s/km from the belt speed, 0 when (nearly) stopped */
    public double pace() { return kph >= 1.0 ? 3600.0 / kph : 0; }

    /** average pace over the workout in s/km, 0 when unknown */
    public double avgPace() { return meters >= 50 && runSec > 0 ? runSec / (meters / 1000.0) : 0; }

    /** seconds into the current km */
    public double curSplitSec() { return Math.max(0, runSec - lastSplitAt); }

    /** metres into the current km */
    public double curSplitM() { return Math.max(0, meters - splits.size() * 1000.0); }

    /** seconds / metres into the current 400 m lap */
    public double curLapSec() { return Math.max(0, runSec - lastLapAt); }
    public double curLapM() { return Math.max(0, meters - laps.size() * LAP_M); }

    /** projected time of the current lap: elapsed + metres left at the current speed; 0 if unknown */
    public double curLapProjected() {
        if (kph < 1.0 || !moving()) return 0;
        return curLapSec() + (LAP_M - curLapM()) / (kph / 3.6);
    }

    /** projected seconds for the current km at the current speed, 0 if unknown */
    public double curSplitProjected() {
        double left = 1000.0 - curSplitM();
        if (kph < 1.0) return 0;
        return curSplitSec() + left / (kph / 3.6);
    }

    /** HR zone 1..5 from % of max HR (Z1 <60, Z2 60-70, Z3 70-80, Z4 80-90, Z5 90+), 0 when no HR */
    public static int hrZone(int hr, int maxHr) {
        if (hr <= 0 || maxHr <= 0) return 0;
        double p = hr * 100.0 / maxHr;
        if (p < 60) return 1;
        if (p < 70) return 2;
        if (p < 80) return 3;
        if (p < 90) return 4;
        return 5;
    }

    /**
     * Projected finish time (running seconds) for a goal distance: the metres left at the current speed
     * (average pace when stopped). Returns -1 when unknown.
     */
    public double projectFinish(double goalM) {
        if (goalM <= 0) return -1;
        if (meters >= goalM) return runSec;
        double left = goalM - meters;
        if (kph >= 1.0 && moving()) return runSec + left / (kph / 3.6);
        double ap = avgPace();
        if (ap > 0) return runSec + left / 1000.0 * ap;
        return -1;
    }
}
