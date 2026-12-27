package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Live PRs: compares the run's best efforts (Session.best) with the stored PBs. A PR event fires once per distance
 * per run (the flash); the stored PB follows every further improvement silently. Replays never change the store
 * (events still fire so the screen can show them). Also keeps the longest run. No Android imports.
 */
public final class PbTracker {
    public final PbStore store;
    private int workoutId = Integer.MIN_VALUE;
    private final boolean[] fired = new boolean[BestEfforts.DISTS.length];
    private final PbStore.Pr[] runHistory = new PbStore.Pr[BestEfforts.DISTS.length];
    // the PBs as they were before this run changed them (undoRun)
    private final PbStore.Pb[] before = new PbStore.Pb[BestEfforts.DISTS.length];
    private final boolean[] touched = new boolean[BestEfforts.DISTS.length];
    private boolean longTouched;
    private double oldLongM, oldLongS;
    private String oldLongDate = "", oldLongFile = "";
    /** the store changed (write pbs.json) */
    public boolean changed;

    public static final class Event {
        public int idx;
        public double old, now;     // old = previous PB (-1 none)
        public String text() {
            String n = BestEfforts.NAMES[idx];
            return "NEW PR! " + n + " " + Fmt.dur(now) + (old > 0 ? " (was " + Fmt.dur(old) + ", " + Display.delta(now - old) + " s)" : "");
        }
    }

    public PbTracker(PbStore store) { this.store = store; }

    public List<Event> update(Session s, String date, boolean replay) {
        List<Event> out = new ArrayList<Event>();
        if (s.workoutId != workoutId) {
            workoutId = s.workoutId;
            java.util.Arrays.fill(fired, false);
            java.util.Arrays.fill(runHistory, null);
            java.util.Arrays.fill(before, null);
            java.util.Arrays.fill(touched, false);
            longTouched = false;
        }
        if (!(s.active || s.finished)) return out;
        for (int i = 0; i < BestEfforts.DISTS.length; i++) {
            double b = s.best.best[i];
            if (b <= 0) continue;
            PbStore.Pb p = store.get(i);
            if (p != null && b >= p.s - 0.05) continue;
            if (!fired[i]) {
                fired[i] = true;
                Event e = new Event();
                e.idx = i; e.old = p == null ? -1 : p.s; e.now = b;
                out.add(e);
            }
            if (replay) continue;
            double old = p == null ? -1 : p.s;
            if (!touched[i]) { touched[i] = true; before[i] = p; }
            store.offer(i, b, date, "live");
            if (runHistory[i] == null) {
                PbStore.Pr r = new PbStore.Pr();
                r.d = BestEfforts.DISTS[i]; r.old = old; r.date = date;
                runHistory[i] = r;
                store.history.add(r);
            }
            runHistory[i].now = b;
            changed = true;
        }
        if (!replay && s.meters > store.longestM + 1e-9 && !longTouched) {
            longTouched = true;
            oldLongM = store.longestM; oldLongS = store.longestS; oldLongDate = store.longestDate; oldLongFile = store.longestFile;
        }
        if (!replay && store.offerLongest(s.meters, s.runSec, date, "live")) changed = true;
        return out;
    }

    /**
     * Takes back everything the current run wrote (PBs, PR history, longest run): the workout turned out to be
     * someone else's (the runner was switched mid-run). Returns true when the store changed.
     */
    public boolean undoRun() {
        boolean any = false;
        for (int i = 0; i < touched.length; i++) {
            if (!touched[i]) continue;
            store.pbs[i] = before[i];
            if (runHistory[i] != null) store.history.remove(runHistory[i]);
            any = true;
        }
        if (longTouched) {
            store.longestM = oldLongM; store.longestS = oldLongS; store.longestDate = oldLongDate; store.longestFile = oldLongFile;
            any = true;
        }
        java.util.Arrays.fill(touched, false);
        java.util.Arrays.fill(before, null);
        java.util.Arrays.fill(runHistory, null);
        longTouched = false;
        if (any) changed = true;
        return any;
    }
}
