package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * HR Flow: keep your heart rate inside a channel that follows the course's planned curve. Display only: the
 * coaching line suggests speed keys, the runner sets them. The course clock runs on the console's running seconds
 * while the belt moves AND a fresh heart rate arrives; without a strap signal it pauses ("No HR: wear strap").
 * Scored once per running second, so a replayed log always scores the same. No Android imports.
 */
public final class HrFlow {
    public enum State { ARMED, RUNNING, FINISHED, ABORTED }

    /** a strap value older than this (log time) counts as no signal */
    public static final int HR_STALE_MS = 8000;
    /** combo: x1, +1 every COMBO_STEP s inside, up to x5 */
    public static final int COMBO_STEP = 20, COMBO_MAX = 5;
    public static final int POINTS_PER_SEC = 10;
    /** heart-rate response used by the coaching line until this session teaches a better one: bpm per km/h */
    public static final double BPM_PER_KPH = 7.0;
    /** learning: heart rate vs the belt speed LAG s earlier, over the last WINDOW s; needs MIN_PTS points and a
     *  speed range of at least MIN_RANGE km/h, and a plausible slope */
    public static final int LAG = 30, WINDOW = 300, MIN_PTS = 120;
    public static final double MIN_RANGE = 0.8, SLOPE_MIN = 2, SLOPE_MAX = 20;
    public static final int LOOKAHEAD = 40;

    public final HrCourse course;
    public final HrCourse.Level level;
    public final int tol;
    public State state = State.ARMED;
    public String prompt = "Start the belt and put on your heart-rate strap";
    public boolean noHr;

    public double courseT;                 // seconds of course run
    private int lastRun = -1;
    public int insideSec, outsideSec, streak, longest, points;
    public int lastHr;
    public double lastTarget;
    public boolean inside;
    /** per course second: {t, hr, target} for the trail / results */
    public final ArrayList<int[]> trace = new ArrayList<int[]>();
    public final List<RaceEvent> events = new ArrayList<RaceEvent>();
    /** belt speed per course second (same index as trace) */
    public final ArrayList<Double> kphs = new ArrayList<Double>();
    /** bpm per km/h in use, and whether it was learned from this session */
    public double response = BPM_PER_KPH;
    public boolean learned;
    public String hint = "";
    private int lastHintT = -999, comboShown = 1;
    public Result result;

    public HrFlow(HrCourse course, HrCourse.Level level) {
        this.course = course; this.level = level;
        this.tol = Math.max(2, level.tol + (int) course.tolDelta);
    }

    public int combo() { return Math.min(COMBO_MAX, 1 + streak / COMBO_STEP); }

    /** inside the band: |hr - target| <= tol (edges count as inside) */
    public static boolean inBand(double hr, double target, int tol) { return Math.abs(hr - target) <= tol + 1e-9; }

    public double pctInside() {
        int n = insideSec + outsideSec;
        return n == 0 ? 0 : 100.0 * insideSec / n;
    }

    /** 3 stars >= 80 % inside, 2 >= 60 %, 1 for finishing */
    public static int stars(double pct) { return pct >= 80 ? 3 : pct >= 60 ? 2 : 1; }

    public void update(Session s) {
        if (state == State.FINISHED || state == State.ABORTED) return;
        if (state == State.RUNNING && !s.active && s.seenState) { abort("Workout ended on the console"); return; }
        boolean fresh = s.hrFresh(HR_STALE_MS);
        if (state == State.ARMED) {
            if (!s.moving()) prompt = s.paused() ? "Paused: resume on the console" : "Start the belt on the console";
            else if (!fresh) prompt = "No HR: wear strap";
            else { state = State.RUNNING; prompt = ""; lastRun = s.runSec; emit(RaceEvent.GO, "Flow! Follow the river", Race.GOOD); }
            noHr = s.moving() && !fresh;
            return;
        }
        noHr = !fresh;
        if (s.runSec == lastRun || !s.moving()) return;
        int dt = Math.max(1, Math.min(5, s.runSec - lastRun));
        lastRun = s.runSec;
        if (!fresh) { prompt = "No HR: wear strap"; return; }
        prompt = "";
        tick(dt, s.hr, s.kph);
    }

    /** one scoring step: dt course seconds at heart rate hr (public for tests) */
    public void tick(int dt, int hr, double kph) {
        if (state == State.ARMED) state = State.RUNNING;
        for (int k = 0; k < dt && state == State.RUNNING; k++) {
            courseT += 1;
            double target = course.target(courseT);
            boolean in = inBand(hr, target, tol);
            if (in) {
                insideSec++; streak++;
                longest = Math.max(longest, streak);
                points += POINTS_PER_SEC * combo();
                int c = combo();
                if (c > comboShown) { comboShown = c; emit(RaceEvent.UP, "Combo x" + c + "!", Race.GOOD); }
                if (streak > 0 && streak % 120 == 0) emit(RaceEvent.INFO, "Streak " + Fmt.dur(streak) + " in the flow", Race.GOOD);
            } else {
                if (inside && streak >= COMBO_STEP) emit(RaceEvent.DOWN, (hr > target ? "Over the bank" : "Under the bank") + ": combo lost", Race.BAD);
                outsideSec++; streak = 0; comboShown = 1;
            }
            inside = in; lastHr = hr; lastTarget = target;
            trace.add(new int[]{(int) courseT, hr, (int) Math.round(target)});
            kphs.add(kph);
            if (courseT >= course.duration()) finish();
        }
        learn();
        coach(hr, kph);
    }

    /** least squares of heart rate on the belt speed LAG s before, over the last WINDOW s of this session */
    void learn() {
        int n = trace.size();
        if (n < LAG + MIN_PTS) return;
        int from = Math.max(LAG, n - WINDOW);
        double sx = 0, sy = 0, sxx = 0, sxy = 0, lo = 99, hi = 0;
        int k = 0;
        for (int i = from; i < n; i++) {
            double x = kphs.get(i - LAG), y = trace.get(i)[1];
            sx += x; sy += y; sxx += x * x; sxy += x * y; k++;
            lo = Math.min(lo, x); hi = Math.max(hi, x);
        }
        if (k < MIN_PTS || hi - lo < MIN_RANGE) return;
        double var = sxx - sx * sx / k;
        if (var <= 1e-9) return;
        double slope = (sxy - sx * sy / k) / var;
        if (slope < SLOPE_MIN || slope > SLOPE_MAX) return;
        response = Math.max(3, Math.min(15, slope));
        learned = true;
    }

    /** least-squares slope (bpm per km/h) of y on x; public for tests */
    public static double slope(double[] x, double[] y) {
        int k = x.length;
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (int i = 0; i < k; i++) { sx += x[i]; sy += y[i]; sxx += x[i] * x[i]; sxy += x[i] * y[i]; }
        double var = sxx - sx * sx / k;
        return var <= 1e-12 ? Double.NaN : (sxy - sx * sy / k) / var;
    }

    /** the display-only coaching line, using speed keys */
    void coach(int hr, double kph) {
        double now = course.target(courseT), ahead = course.target(courseT + LOOKAHEAD);
        double d = ahead - now;
        String h;
        if (Math.abs(d) >= 6 && courseT - lastHintT > 25) {
            // the heart lags the belt by ~20-40 s: change speed now for the turn ahead
            double want = Math.max(4, kph + (ahead - hr) / response);
            h = "Turn ahead: " + (d > 0 ? "+" : "-") + Math.round(Math.abs(d)) + " bpm in " + LOOKAHEAD + " s, go "
                    + (d > 0 ? "up" : "down") + " to " + Keys.keyPace(halfKey(want)) + " now";
            if (!h.equals(hint)) emit(RaceEvent.TICKER, h, Race.WARN);
            lastHintT = (int) courseT;
        } else if (courseT - lastHintT > 25) {
            double off = hr - now;
            if (off > tol) h = "Too high by " + Math.round(off - tol) + ": ease to " + Keys.keyPace(halfKey(Math.max(4, kph - off / response)));
            else if (off < -tol) h = "Too low by " + Math.round(-off - tol) + ": push to " + Keys.keyPace(halfKey(kph - off / response));
            else h = "In the flow: hold " + Keys.keyPace(kph) + (d > 2 ? ", rising soon" : d < -2 ? ", easing soon" : "");
        } else h = hint;
        hint = h;
    }

    static double halfKey(double kph) { return Keys.kph(Math.max(1, Math.min(12, Math.round(Keys.key(kph) * 2) / 2.0))); }

    private void finish() {
        state = State.FINISHED;
        result = buildResult(false);
        int st = stars(pctInside());
        emit(RaceEvent.FINISH, String.format(Locale.US, "Course done: %.0f %% inside, %d star%s", pctInside(), st, st == 1 ? "" : "s"), Race.GOOD);
    }

    public void abort(String why) {
        if (state == State.FINISHED || state == State.ABORTED) return;
        boolean ran = state == State.RUNNING && courseT > 0;
        state = State.ABORTED;
        prompt = why;
        if (ran) result = buildResult(true);
        emit(RaceEvent.INFO, why, Race.BAD);
    }

    Result buildResult(boolean dnf) {
        Result r = new Result();
        r.type = "hrflow"; r.id = "hrflow_" + course.id; r.title = "HR Flow · " + course.name;
        r.difficulty = level.label; r.dnf = dnf; r.time = courseT;
        r.segs = new ArrayList<Race.SegResult>();
        int st = stars(pctInside());
        r.pass = !dnf;
        r.margin = dnf ? -1 : points;                   // best attempt = most points
        r.tier = st == 3 ? "GOLD" : st == 2 ? "SILVER" : "BRONZE";
        r.metricText = String.format(Locale.US, "%.0f %% inside · %d pts · %d star%s", pctInside(), points, st, st == 1 ? "" : "s");
        r.marginText = "longest streak " + Fmt.dur(longest) + " · band ±" + tol + " bpm (" + level.label + ")";
        r.badge = dnf ? "" : r.tier + " · " + r.title;
        r.flowPct = pctInside(); r.flowStars = dnf ? 0 : st; r.flowPoints = points; r.flowLongest = longest;
        r.flowTol = tol;
        return r;
    }

    private void emit(int kind, String text, int color) {
        events.add(new RaceEvent(kind, text, color, courseT));
    }

    public List<RaceEvent> takeEvents() {
        List<RaceEvent> l = new ArrayList<RaceEvent>(events);
        events.clear();
        return l;
    }
}
