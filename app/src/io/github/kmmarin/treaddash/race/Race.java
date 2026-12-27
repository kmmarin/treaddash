package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import io.github.kmmarin.treaddash.race.Spec.Check;
import io.github.kmmarin.treaddash.race.Spec.Seg;
import io.github.kmmarin.treaddash.race.Spec.Unit;

/**
 * A race (or interval gauntlet, or challenge) driven by the iFit log. Display only: it reads the Session and never
 * controls the treadmill. Rolling start: once the belt is at the start speed a COUNTDOWN_S (6 s) countdown runs and the race
 * starts from the current distance (also mid-workout). The race clock is the console's running time, so pauses
 * freeze everything. Bots are deterministic time tables; all events are produced here at log ticks (1 Hz), so a
 * replayed log always gives the same race. No Android imports.
 */
public final class Race {
    public enum State { ARMED, COUNTDOWN, RUNNING, FINISHED, ABORTED }

    public static final int YOU = 0xFF29E6FF, PACER = 0xFFE0F7FA;
    public static final int GOOD = 0xFF4CD964, BAD = 0xFFFF5252, WARN = 0xFFFFC107, INFO_C = 0xFFB0BEC5;
    public static final int[] POINTS = {10, 8, 6, 5, 4, 3, 2, 1};
    /** rolling-start countdown, s. 0.18: was 3; the belt is slow to ramp up, so 6 s to get to race pace before GO */
    public static final int COUNTDOWN_S = 6;

    /**
     * Speed you can be at by GO: the start speed plus what the + key adds during the countdown (0.34 km/h/s x 6 s =
     * 2.1 km/h; quick keys jump further). The pre-race allowance only covers the speed-up beyond this.
     */
    public double goKph() { return Math.min(Keys.MAX_KPH, startKph + COUNTDOWN_S * PaceHint.BUTTON_KPH_PER_S); }

    public final Spec spec;
    public final Field.Difficulty diff;
    public final long seed;
    public final Bests bests;
    public final boolean ghost;
    public State state = State.ARMED;
    public String prompt = "";
    public double startKph;

    // clock / runner
    private int lastRun = -1, cdStart, cdShown;
    public double startRun, startM, startClimb;
    /** runner samples since GO: {t, d, kph, climb} per running second */
    public final ArrayList<double[]> samples = new ArrayList<double[]>();

    // segments
    public int seg;
    public double segT0, segD0, segC0;
    public List<Bot> bots = new ArrayList<Bot>();
    public final List<SegResult> segResults = new ArrayList<SegResult>();
    private int repIndex = -1;

    // live tracking (per segment)
    private int lastRank;
    private double[] lastBotD = new double[0];
    private double[] surgeGap = new double[0];
    private boolean bell, kick200, half, jogCall;
    private int lastLap, lastKm;
    private double draftRun, lastDraftMsg = -999, lastTicker;
    private final ArrayList<Double> evenSplits = new ArrayList<Double>();

    // race totals
    public int surgesCovered, surgesCalled;
    public double draftSec;
    public final List<RaceEvent> events = new ArrayList<RaceEvent>();
    public final List<RaceEvent> log = new ArrayList<RaceEvent>();
    public String ticker = "";
    public Result result;

    // pace hints (0.18): what speed to set to have a chance
    /** before the start (and during a jog: for the next rep): "To win: hold 16.4 km/h (3:40/km) · ..." */
    public String preLine = "";
    /** the speed that line asks for (km/h, rounded up to 0.1; 0 = none): shown big during the countdown */
    public double preKph;
    /** live, updated every log second while running a work segment (null = none) */
    public PaceHint.Hint hint;
    private double[] segFinishes = new double[0];

    public static final class SegResult {
        public String label;
        public boolean work;
        public double t0, time, dist, avgKph, climb;
        public Boolean pass;          // null = no check
        public double margin;         // + = better than the target (s, m, ...)
        public String detail = "";
        /** races / intervals: finish order of this segment (you included) */
        public final List<Finisher> order = new ArrayList<Finisher>();
    }

    public static final class Finisher {
        public final String name, nick;
        public final int color;
        public final double time;
        public final boolean you;
        public Finisher(String name, String nick, int color, double time, boolean you) {
            this.name = name; this.nick = nick; this.color = color; this.time = time; this.you = you;
        }
    }

    /** one row of the live standings */
    public static final class Entry {
        public Bot bot;               // null = you
        public String name;
        public int color;
        public double d, gapM, gapS, kph;
        public boolean finished;
        public double finishT;
        public int pos;
    }

    public Race(Spec spec, Field.Difficulty diff, long seed, Bests bests, boolean ghost) {
        this.spec = spec; this.diff = diff; this.seed = seed; this.bests = bests; this.ghost = ghost;
        bots = buildBots(0);
        if (spec.type == Spec.Type.CHALLENGE) {
            startKph = spec.startKph > 7 ? Keys.kph(Math.floor(Keys.key(spec.startKph * 0.9) * 2) / 2) : spec.startKph;
        } else {
            double[] v = new double[bots.size()];
            for (int i = 0; i < v.length; i++) v[i] = bots.get(i).avgKph();
            java.util.Arrays.sort(v);
            double med = v.length == 0 ? 10 : v[v.length / 2];
            startKph = Keys.kph(Math.floor(Keys.key(med * 0.88) * 2) / 2);   // rolling start: a half key ~12 % under the field's pace
        }
        startKph = Math.min(startKph, Keys.MAX_KPH);
        prompt = "Start the belt on the console";
        segFinishes = PaceHint.finishes(bots);
        preLine = preFor(0, bots, goKph());
    }

    /** the "To win" / "To pass" line for segment i with its bots, from a rolling speed fromKph */
    String preFor(int i, List<Bot> b, double fromKph) {
        Seg g = spec.segs.get(i);
        if (!g.work) return "";
        if (spec.type == Spec.Type.CHALLENGE) {
            double[] lt = challengeNeed(g, 0, 0);
            preKph = lt == null ? 0 : PaceHint.roundUp(PaceHint.rawNeed(lt[0], lt[1], fromKph));
            return lt == null ? "" : PaceHint.preTarget(lt[0], lt[1], fromKph);
        }
        if (g.unit != Unit.DIST || b.isEmpty()) { preKph = 0; return ""; }
        preKph = PaceHint.toBeat(g.len, PaceHint.finishes(b)[0], fromKph);
        return PaceHint.preRace(b, g.len, fromKph);
    }

    /** challenge segment: {metres still to cover, seconds left to cover them} at segment time tr / metres rel; null = no speed target */
    static double[] challengeNeed(Seg g, double tr, double rel) {
        switch (g.check) {
            case TIME_UNDER:
                if (g.unit == Unit.DIST) return new double[]{g.len - rel, g.target - tr};
                break;
            case DIST_OVER:
                if (g.unit == Unit.TIME) return new double[]{g.target - rel, g.len - tr};
                break;
            case HOLD: {
                double v = g.target * 0.98 / 3.6;          // the pass mark: average >= 98 % of the target
                if (g.unit == Unit.DIST) return new double[]{g.len - rel, g.len / v - tr};
                if (g.unit == Unit.TIME) return new double[]{v * g.len - rel, g.len - tr};
                break;
            }
            default:
        }
        return null;
    }

    static String challengeGoal(Seg g) {
        switch (g.check) {
            case TIME_UNDER: return "Target " + Fmt.dur(g.target);
            case DIST_OVER: return "Goal " + Fmt.length(true, g.target);
            default: return "Hold avg " + PaceHint.k(g.target * 0.98);
        }
    }

    /** the live hint for segment time tr, segment metres rel, speed set now kph */
    PaceHint.Hint computeHint(Seg g, double tr, double rel, double kph) {
        if (!g.work) {
            if (preLine.length() == 0) return null;
            PaceHint.Hint h = new PaceHint.Hint();
            h.text = "Next: " + preLine;
            return h;
        }
        if (spec.type == Spec.Type.CHALLENGE) {
            double[] lt = challengeNeed(g, tr, rel);
            return lt == null ? null : PaceHint.target(lt[0], lt[1], kph, challengeGoal(g));
        }
        if (g.unit != Unit.DIST || segFinishes.length == 0) return null;
        return PaceHint.live(segFinishes, tr, g.len - rel, kph);
    }

    /** one line for the screens: the pre-start line before GO, the live hint while running */
    public String hintLine() {
        if (state == State.ARMED || state == State.COUNTDOWN) return preLine;
        if (state == State.RUNNING && hint != null) return hint.text;
        return "";
    }

    // ------------------------------------------------------------------ feeding

    public void update(Session s) {
        if (state == State.FINISHED || state == State.ABORTED) return;
        if ((state == State.RUNNING) && !s.active && s.seenState) {
            abort("Workout ended on the console");
            return;
        }
        switch (state) {
            case ARMED: {
                if (!s.active) prompt = "Start the belt on the console";
                else if (s.paused()) prompt = "Paused: resume on the console";
                else if (s.moving() && s.kph >= Math.max(0.5, startKph - 0.3)) {
                    state = State.COUNTDOWN; cdStart = s.runSec; cdShown = COUNTDOWN_S;
                    prompt = String.valueOf(COUNTDOWN_S);
                    emit(RaceEvent.COUNT, prompt, WARN);
                } else prompt = "Set " + PaceHint.kphPace(startKph) + " to start";
                break;
            }
            case COUNTDOWN: {
                if (!s.moving() || s.kph < startKph - 1.0) { state = State.ARMED; prompt = "Set " + PaceHint.kphPace(startKph) + " to start"; break; }
                int left = COUNTDOWN_S - (s.runSec - cdStart);
                if (left <= 0) { go(s); break; }
                if (left != cdShown) { cdShown = left; prompt = String.valueOf(left); emit(RaceEvent.COUNT, prompt, WARN); }
                break;
            }
            case RUNNING: {
                if (s.runSec != lastRun && s.moving()) { lastRun = s.runSec; tick(s); }
                break;
            }
            default:
        }
    }

    private void go(Session s) {
        state = State.RUNNING;
        startRun = s.runSec; startM = s.meters; startClimb = s.climbM; lastRun = s.runSec;
        samples.add(new double[]{0, 0, s.kph, 0});
        prompt = "";
        emit(RaceEvent.GO, "GO!", GOOD);
        startSeg(0, 0, 0, 0);
    }

    private void tick(Session s) {
        double t = s.runSec - startRun, d = Math.max(0, s.meters - startM), c = Math.max(0, s.climbM - startClimb);
        double[] prev = samples.get(samples.size() - 1);
        if (d < prev[1]) d = prev[1];
        double[] cur = {t, d, s.kph, c};
        samples.add(cur);
        while (state == State.RUNNING) {
            Seg g = spec.segs.get(seg);
            double endT = -1, endD = 0, endC = 0;
            if (g.unit == Unit.DIST) {
                double L = segD0 + g.len;
                if (d >= L - 1e-9) { endD = L; endT = lerp(prev[1], prev[0], cur[1], cur[0], L); endC = lerp(prev[1], prev[3], cur[1], cur[3], L); }
            } else if (g.unit == Unit.TIME) {
                double T = segT0 + g.len;
                if (t >= T - 1e-9) { endT = T; endD = lerp(prev[0], prev[1], cur[0], cur[1], T); endC = lerp(prev[0], prev[3], cur[0], cur[3], T); }
            } else {
                double C = segC0 + g.len;
                if (c >= C) { endC = C; endT = lerp(prev[3], prev[0], cur[3], cur[0], C); endD = lerp(prev[3], prev[1], cur[3], cur[1], C); }
                else if (t - segT0 >= g.target) { endT = segT0 + g.target; endD = lerp(prev[0], prev[1], cur[0], cur[1], endT); endC = lerp(prev[0], prev[3], cur[0], cur[3], endT); }
            }
            if (endT < 0) break;
            endT = Math.max(segT0, Math.min(t, endT));
            finishSeg(endT, endD, endC);
        }
        if (state == State.RUNNING) { live(t, d, c, s.kph); hint = computeHint(spec.segs.get(seg), t - segT0, d - segD0, s.kph); }
    }

    private static double lerp(double x0, double y0, double x1, double y1, double x) {
        return x1 == x0 ? y1 : y0 + (y1 - y0) * (x - x0) / (x1 - x0);
    }

    // ------------------------------------------------------------------ segments

    private void startSeg(int i, double t0, double d0, double c0) {
        seg = i; segT0 = t0; segD0 = d0; segC0 = c0;
        Seg g = spec.segs.get(i);
        if (i > 0) bots = buildBots(i);
        segFinishes = PaceHint.finishes(bots);
        // during a jog: the next rep's line; on a work segment: this one's
        if (!g.work && i + 1 < spec.segs.size()) preLine = preFor(i + 1, buildBots(i + 1), Math.max(startKph, spec.segs.get(i + 1).pacerKph));
        else if (g.work) preLine = preFor(i, bots, goKph());
        hint = null;
        lastBotD = new double[bots.size()];
        surgeGap = new double[bots.size()];
        java.util.Arrays.fill(surgeGap, Double.NaN);
        lastRank = 0; bell = false; kick200 = false; half = false; jogCall = false;
        lastLap = 0; lastKm = 0; draftRun = 0; evenSplits.clear();
        lastTicker = t0;
        if (spec.type == Spec.Type.RACE) return;
        if (!g.work) {
            emit(RaceEvent.SEG, g.label + ": recover", INFO_C);
        } else if (spec.type == Spec.Type.INTERVALS) {
            if (i > 0) emit(RaceEvent.SEG, g.label + ": GO!", GOOD);
        } else if (g.check == Check.HOLD) {
            String verb = g.unit == Unit.TIME ? "SURGE! " : "";
            emit(RaceEvent.SEG, verb + g.label + ": hold " + Keys.keyPace(g.target) + " for " + g.lenText(), WARN);
        } else if (g.check == Check.TIME_UNDER && spec.workCount() > 1) {
            emit(RaceEvent.SEG, g.label + ": under " + Fmt.dur(g.target) + " (" + Keys.needText(g.pacerKph) + ")", WARN);
        }
    }

    /** the bots of segment i: the field for race / interval reps, the pacer for a challenge */
    List<Bot> buildBots(int i) {
        Seg g = spec.segs.get(i);
        List<Bot> l = new ArrayList<Bot>();
        if (!g.work) return l;
        if (spec.type == Spec.Type.CHALLENGE) {
            if (g.pacerKph <= 0) return l;
            double len = g.unit == Unit.DIST ? g.len : g.pacerKph / 3.6 * g.len * 1.6 + 50;
            double kph = Math.min(g.pacerKph, Keys.MAX_KPH);
            l.add(new Bot("Pacer", Keys.keyPace(kph), "runs the target exactly", PACER, Bot.Kind.PACER, TimeTable.even(len, kph)));
            return l;
        }
        int rep = 0;
        for (int k = 0; k < i; k++) if (spec.segs.get(k).work) rep++;
        repIndex = rep;
        return Field.build(spec.fieldDist, bests, diff, seed, rep, ghost);
    }

    private void finishSeg(double endT, double endD, double endC) {
        Seg g = spec.segs.get(seg);
        SegResult r = new SegResult();
        r.label = g.label; r.work = g.work; r.t0 = segT0;
        r.time = endT - segT0; r.dist = endD - segD0; r.climb = endC - segC0;
        r.avgKph = r.time > 0 ? r.dist / r.time * 3.6 : 0;
        switch (g.check) {
            case TIME_UNDER:
                r.margin = g.target - r.time; r.pass = r.time <= g.target + 0.049;
                r.detail = Fmt.dur(r.time) + " (" + signed(-r.margin, "s") + ")";
                break;
            case HOLD:
                r.pass = r.avgKph >= g.target * 0.98; r.margin = r.avgKph - g.target;
                r.detail = "avg " + Keys.keyPace(r.avgKph) + " vs " + Keys.keyPace(g.target);
                break;
            case DIST_OVER:
                r.pass = r.dist >= g.target; r.margin = r.dist - g.target;
                r.detail = Fmt.km(r.dist) + " km (" + signed(r.margin, "m") + ")";
                break;
            case CLIMB:
                r.pass = r.climb >= g.len - 1e-6; r.margin = r.pass ? g.target - r.time : r.climb - g.len;
                r.detail = r.pass ? (int) g.len + " m up in " + Fmt.dur(r.time) : String.format(Locale.US, "%.0f of %.0f m", r.climb, g.len);
                break;
            case NEG_SPLIT: {
                double th = timeAtDist(segD0 + g.len / 2);
                double a = th - segT0, b = endT - th;
                r.pass = b < a; r.margin = a - b;
                r.detail = Fmt.dur(a) + " + " + Fmt.dur(b) + " (" + signed(b - a, "s") + ")";
                break;
            }
            case EVEN: {
                evenTick(endD);
                double worst = 0;
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < evenSplits.size(); k++) {
                    double dv = evenSplits.get(k) - evenSplits.get(0);
                    worst = Math.max(worst, Math.abs(dv));
                    if (k > 0) sb.append(' ');
                    sb.append(Fmt.dur(evenSplits.get(k)));
                }
                r.pass = evenSplits.size() > 0 && worst <= g.target + 0.049; r.margin = g.target - worst;
                r.detail = sb + " (worst ±" + String.format(Locale.US, "%.1f", worst) + " s)";
                break;
            }
            default:
        }
        if (g.work && spec.type != Spec.Type.CHALLENGE) {
            r.order.add(new Finisher("You", "", YOU, r.time, true));
            for (Bot b : bots) r.order.add(new Finisher(b.name, b.nick, b.color, b.finish(), false));
            Collections.sort(r.order, new Comparator<Finisher>() {
                public int compare(Finisher a, Finisher b) { return Double.compare(a.time, b.time); }
            });
        }
        segResults.add(r);
        // announce
        if (spec.type == Spec.Type.INTERVALS && g.work) {
            int place = placeOf(r);
            emit(place == 1 ? RaceEvent.PASS : RaceEvent.SEG, g.label + ": " + ordinal(place) + " in " + Fmt.dur(r.time), place == 1 ? GOOD : INFO_C);
        } else if (spec.type == Spec.Type.CHALLENGE && r.pass != null && spec.workCount() > 1) {
            emit(r.pass ? RaceEvent.PASS : RaceEvent.FAIL, g.label + (r.pass ? ": made it, " : ": missed, ") + r.detail, r.pass ? GOOD : BAD);
        }
        int next = seg + 1;
        boolean ladderOut = spec.rule == Spec.Rule.LADDER && g.work && r.pass != null && !r.pass;
        if (next >= spec.segs.size() || ladderOut) finish(endT, endD);
        else startSeg(next, endT, endD, endC);
    }

    static int placeOf(SegResult r) {
        for (int k = 0; k < r.order.size(); k++) if (r.order.get(k).you) return k + 1;
        return 0;
    }

    private double timeAtDist(double x) {
        for (int i = 1; i < samples.size(); i++) {
            double[] a = samples.get(i - 1), b = samples.get(i);
            if (b[1] >= x) return lerp(a[1], a[0], b[1], b[0], x);
        }
        return samples.get(samples.size() - 1)[0];
    }

    /** EVEN: collect km splits inside the segment up to distance d */
    private void evenTick(double d) {
        double rel = d - segD0;
        while ((evenSplits.size() + 1) * 1000.0 <= rel + 1e-6) {
            int k = evenSplits.size();
            double tEnd = timeAtDist(segD0 + (k + 1) * 1000.0);
            double tStart = k == 0 ? segT0 : timeAtDist(segD0 + k * 1000.0);
            evenSplits.add(tEnd - tStart);
        }
    }

    // ------------------------------------------------------------------ live

    /** distance of a bot at race time T (absolute race metres), capped at its finish line */
    public double botD(Bot b, double T) { return segD0 + b.table.distAt(T - segT0); }

    /** live standings at race time T with the runner at distance rd */
    public List<Entry> standings(double T, double rd) {
        List<Entry> l = new ArrayList<Entry>();
        Seg g = spec.segs.get(Math.min(seg, spec.segs.size() - 1));
        double rel = rd - segD0, tr = T - segT0;
        boolean distSeg = g.unit == Unit.DIST;
        Entry you = new Entry();
        you.name = "You"; you.color = YOU; you.d = rd;
        you.finished = distSeg && rel >= g.len - 1e-6;
        you.finishT = you.finished ? (segResults.isEmpty() ? tr : segResults.get(segResults.size() - 1).time) : 0;
        l.add(you);
        for (Bot b : bots) {
            Entry e = new Entry();
            e.bot = b; e.name = b.name; e.color = b.color;
            e.d = botD(b, T);
            e.finished = distSeg && tr >= b.finish();
            e.finishT = e.finished ? b.finish() : 0;
            e.gapM = e.d - rd;
            double tb = b.table.timeAt(Math.max(0, rel));
            e.gapS = tr - tb;
            if (you.finished && e.finished) e.gapS = you.finishT - b.finish();
            e.kph = e.finished ? 0 : b.table.speedAt(tr) * 3.6;
            l.add(e);
        }
        Collections.sort(l, new Comparator<Entry>() {
            public int compare(Entry a, Entry b) {
                if (a.finished && b.finished) return Double.compare(a.finishT, b.finishT);
                if (a.finished != b.finished) return a.finished ? -1 : 1;
                return Double.compare(b.d, a.d);
            }
        });
        for (int i = 0; i < l.size(); i++) l.get(i).pos = i + 1;
        return l;
    }

    private void live(double t, double d, double c, double kph) {
        Seg g = spec.segs.get(seg);
        double rel = d - segD0, tr = t - segT0;
        if (!g.work) {
            if (g.unit == Unit.DIST && !jogCall && g.len - rel <= 60 && seg + 1 < spec.segs.size()) {
                jogCall = true;
                Seg n = spec.segs.get(seg + 1);
                double k = n.pacerKph > 0 ? n.pacerKph : startKph;
                emit(RaceEvent.INFO, n.label + " in " + (int) Math.ceil(g.len - rel) + " m: get up to " + Keys.keyPace(k), WARN);
            }
            return;
        }
        if (g.check == Check.EVEN) {
            int before = evenSplits.size();
            evenTick(d);
            if (evenSplits.size() > before) {
                double sp = evenSplits.get(evenSplits.size() - 1), dv = sp - evenSplits.get(0);
                boolean ok = Math.abs(dv) <= g.target + 0.049;
                emit(ok ? RaceEvent.PASS : RaceEvent.FAIL, "km " + evenSplits.size() + ": " + Fmt.dur(sp)
                        + (evenSplits.size() == 1 ? ": now hold it" : " (" + signed(dv, "s") + (ok ? ") steady" : ") off target")), ok ? GOOD : BAD);
            }
        }
        if (g.check == Check.NEG_SPLIT && !half && rel >= g.len / 2) {
            half = true;
            double th = timeAtDist(segD0 + g.len / 2) - segT0;
            emit(RaceEvent.INFO, "Halfway in " + Fmt.dur(th) + ": run the second half under " + Fmt.dur(th), WARN);
        }
        if (g.check == Check.CLIMB) {
            double up = c - segC0;
            int step = (int) Math.floor(up / Math.max(10, g.len / 5));
            if (step > lastKm) { lastKm = step; emit(RaceEvent.TICKER, String.format(Locale.US, "Climbed %.0f of %.0f m in %s", up, g.len, Fmt.dur(tr)), INFO_C); }
        }
        boolean distSeg = g.unit == Unit.DIST;
        // ---- bots: rank, overtakes, marks, draft
        if (!bots.isEmpty()) {
            int ahead = 0;
            for (int i = 0; i < bots.size(); i++) if (botD(bots.get(i), t) > d) ahead++;
            int rank = ahead + 1;
            for (int i = 0; i < bots.size(); i++) {
                Bot b = bots.get(i);
                double bd = botD(b, t), prevBd = lastBotD[i];
                double prevGap = prevBd - (samples.size() > 1 ? samples.get(samples.size() - 2)[1] : 0), gap = bd - d;
                if (lastRank > 0 && spec.type != Spec.Type.CHALLENGE) {
                    if (prevGap > 0 && gap <= 0) emit(RaceEvent.UP, "You pass " + first(b.name) + ": up to " + ordinal(rank), GOOD);
                    else if (prevGap <= 0 && gap > 0) emit(RaceEvent.DOWN, first(b.name) + " passes you: " + ordinal(rank), BAD);
                } else if (lastRank > 0 && b.kind == Bot.Kind.PACER) {
                    if (prevGap > 0 && gap <= 0) emit(RaceEvent.UP, "You're ahead of the pacer", GOOD);
                    else if (prevGap <= 0 && gap > 0) emit(RaceEvent.DOWN, "The pacer goes by: pick it up to " + Keys.keyPace(Keys.kph(Keys.needKey(g.pacerKph))), BAD);
                }
                for (Bot.Mark mk : b.marks) {
                    double a = segD0 + mk.startD, z = segD0 + mk.endD;
                    if (prevBd < a && bd >= a && lastRank > 0) markStart(i, b, mk, gap);
                    if (prevBd < z && bd >= z && lastRank > 0 && mk.type.equals("surge") && !Double.isNaN(surgeGap[i])) {
                        double lost = gap - surgeGap[i];
                        surgeGap[i] = Double.NaN;
                        if (lost <= 5) { surgesCovered++; emit(RaceEvent.PASS, "Surge covered! " + first(b.name) + "'s move is neutralised", GOOD); }
                        else emit(RaceEvent.FAIL, first(b.name) + " got away: +" + Math.round(lost) + " m on that surge", BAD);
                    }
                }
                lastBotD[i] = bd;
            }
            // drafting: right behind someone running your speed
            Bot drafted = null;
            for (Bot b : bots) {
                double gap = botD(b, t) - d;
                if (b.kind != Bot.Kind.PACER && gap > 0.5 && gap < 4 && Math.abs(b.table.speedAt(tr) * 3.6 - kph) < 1.0) drafted = b;
            }
            if (drafted != null) {
                draftRun += 1; draftSec += 1;
                if (draftRun >= 5 && t - lastDraftMsg > 60) {
                    lastDraftMsg = t;
                    emit(RaceEvent.DRAFT, "Drafting behind " + first(drafted.name) + ": sit tight, save it for the kick", 0xFF80DEEA);
                }
            } else draftRun = 0;
            lastRank = rank;
        }
        // ---- laps, bell, kick (distance races)
        if (distSeg && spec.type != Spec.Type.CHALLENGE || distSeg && g.len >= 800) {
            int lap = (int) Math.floor(rel / 400);
            int laps = (int) Math.ceil(g.len / 400 - 1e-9);
            if (lap > lastLap && lap < laps) {
                lastLap = lap;
                double lapT = timeAtDist(segD0 + lap * 400.0) - (lap == 1 ? segT0 : timeAtDist(segD0 + (lap - 1) * 400.0));
                double proj = kph > 1 ? tr + (g.len - rel) / (kph / 3.6) : -1;
                emit(RaceEvent.LAP, "Lap " + lap + "/" + laps + " in " + Fmt.dur(lapT) + (proj > 0 ? " · on pace for " + Fmt.dur(proj) : ""), INFO_C);
            }
            double toGo = g.len - rel;
            if (!bell && g.len >= 800 && toGo <= 400 && toGo > 0) {
                bell = true;
                emit(RaceEvent.BELL, "BELL! Final lap" + standingText(t, d), WARN);
            }
            if (!kick200 && g.len >= 400 && toGo <= 200 && toGo > 0) {
                kick200 = true;
                double k = Math.min(12, Math.floor(Keys.key(Math.max(kph, 1))) + 1);
                emit(RaceEvent.KICK, "200 m to go: KICK! Try " + Keys.keyPace(Keys.kph(k)), WARN);
            }
        }
        // ---- commentator
        if (t - lastTicker >= 30) {
            lastTicker = t;
            emit(RaceEvent.TICKER, commentary(t, d, kph), INFO_C);
        }
    }

    private void markStart(int i, Bot b, Bot.Mark mk, double gap) {
        String n = first(b.name);
        if (mk.type.equals("surge")) {
            boolean close = Math.abs(gap) <= 30;          // only a surge you're in contact with has to be covered
            if (close) { surgesCalled++; surgeGap[i] = gap; }
            String where = gap > 30 ? " up ahead" : gap < -30 ? " behind you" : "";
            emit(RaceEvent.SURGE, n + " surges" + where + "! Cover it: go " + Keys.keyPace(Keys.kph(Math.ceil(Keys.key(mk.kph) * 2) / 2))
                    + " for " + Math.round(mk.endD - mk.startD) + " m", b.color);
        } else if (mk.type.equals("kick")) {
            emit(RaceEvent.KICK, n + " kicks! " + Math.round(mk.endD - mk.startD) + " m to go, all in: " + Keys.keyPace(Keys.kph(Math.min(12, Math.ceil(Keys.key(mk.kph))))), b.color);
        } else if (mk.type.equals("fade")) {
            emit(RaceEvent.INFO, n + " is fading: reel her in", b.color);
        } else if (mk.type.equals("windup")) {
            emit(RaceEvent.INFO, n + " winds it up: he finishes fast", b.color);
        }
    }

    private String standingText(double t, double d) {
        if (bots.isEmpty()) return "";
        List<Entry> st = standings(t, d);
        for (Entry e : st) if (e.bot == null) {
            if (e.pos == 1) {
                Entry second = st.size() > 1 ? st.get(1) : null;
                return ": you lead" + (second != null ? " by " + String.format(Locale.US, "%.1f", -second.gapS) + " s" : "");
            }
            Entry lead = st.get(0);
            return ": you're " + ordinal(e.pos) + ", " + String.format(Locale.US, "%.1f", lead.gapS) + " s down";
        }
        return "";
    }

    String commentary(double t, double d, double kph) {
        Seg g = spec.segs.get(seg);
        double tr = t - segT0, rel = d - segD0;
        int k = (int) (t / 30) % 5;
        String proj = g.unit == Unit.DIST && kph > 1 ? Fmt.dur(tr + (g.len - rel) / (kph / 3.6)) : "";
        if (spec.type == Spec.Type.CHALLENGE) {
            if (!bots.isEmpty()) {
                double gap = botD(bots.get(0), t) - d;
                return (gap <= 0 ? Math.round(-gap) + " m ahead of the pacer" : Math.round(gap) + " m behind the pacer")
                        + (proj.length() > 0 ? " · projected " + proj : "") + " · you're on " + Keys.keyPace(kph);
            }
            if (g.unit == Unit.TIME) return "Covered " + Fmt.km(rel) + " km · " + Fmt.dur(g.len - tr) + " left";
            return "Running " + Keys.keyPace(kph) + (proj.length() > 0 ? " · projected " + proj : "");
        }
        if (bots.isEmpty()) return "";
        List<Entry> st = standings(t, d);
        Entry you = null;
        for (Entry e : st) if (e.bot == null) you = e;
        Entry lead = st.get(0);
        switch (k) {
            case 0:
                if (lead.bot == null) return "You lead with " + Fmt.length(true, Math.max(0, g.len - rel)) + " to go. Hold your nerve.";
                return first(lead.name) + " leads at " + Fmt.km(rel) + " km; you're " + ordinal(you.pos) + ", "
                        + String.format(Locale.US, "%.1f s / %.0f m", lead.gapS, lead.gapM) + " down";
            case 1:
                return "You're on " + Keys.keyPace(kph) + (proj.length() > 0 ? ", heading for " + proj : "")
                        + "; the leader is on " + Keys.keyPace(lead.bot == null ? kph : lead.kph);
            case 2:
                for (Entry e : st) if (e.bot != null && e.bot.kind == Bot.Kind.GHOST) {
                    return "Your ghost is " + String.format(Locale.US, "%.1f s", Math.abs(e.gapS)) + (e.gapS > 0 ? " ahead. Chase yourself down." : " behind. You're beating your PR shape.");
                }
                return Fmt.length(true, Math.max(0, g.len - rel)) + " to go.";
            case 3: {
                Bot b = bots.get((int) (t / 150) % Math.min(5, bots.size()));
                switch (b.kind) {
                    case STEADY: return first(b.name) + " clicks off another even lap. Tick, tock.";
                    case FADER: return rel / g.len < 0.5 ? first(b.name) + " is flying. Too fast? We'll see." : first(b.name) + "'s early pace is starting to bite.";
                    case NEGATIVE: return first(b.name) + " is creeping through the field.";
                    case SURGER: return first(b.name) + " is looking around. Expect a move.";
                    case KICKER: return first(b.name) + " is hiding in the pack, waiting for the last 200.";
                    default: return "";
                }
            }
            default:
                return "Surges covered " + surgesCovered + "/" + surgesCalled + (draftSec > 0 ? " · drafted " + Fmt.dur(draftSec) : "");
        }
    }

    // ------------------------------------------------------------------ end

    private void finish(double endT, double endD) {
        state = State.FINISHED;
        prompt = "";
        result = Result.build(this, false, endT, endD);
        if (result.pr) emit(RaceEvent.PR, "NEW PR! " + Fmt.dur(result.time) + " for " + Bests.distName(spec.fieldDist), GOOD);
        if (spec.type == Spec.Type.CHALLENGE) emit(result.pass ? RaceEvent.PASS : RaceEvent.FAIL, (result.pass ? "PASS: " : "FAIL: ") + result.marginText, result.pass ? GOOD : BAD);
        else emit(RaceEvent.FINISH, "Finished " + ordinal(result.place) + " in " + Fmt.dur(result.time), result.place == 1 ? GOOD : INFO_C);
    }

    public void abort(String why) {
        if (state == State.FINISHED || state == State.ABORTED) return;
        boolean ran = state == State.RUNNING;
        state = State.ABORTED;
        prompt = why;
        if (ran) {
            double[] last = samples.get(samples.size() - 1);
            result = Result.build(this, true, last[0], last[1]);
        }
        emit(RaceEvent.INFO, why, BAD);
    }

    // ------------------------------------------------------------------ helpers

    private void emit(int kind, String text, int color) {
        double t = samples.isEmpty() ? 0 : samples.get(samples.size() - 1)[0];
        RaceEvent e = new RaceEvent(kind, text, color, t);
        events.add(e);
        log.add(e);
        if (kind == RaceEvent.TICKER || kind == RaceEvent.LAP) ticker = text;
    }

    public List<RaceEvent> takeEvents() {
        List<RaceEvent> l = new ArrayList<RaceEvent>(events);
        events.clear();
        return l;
    }

    /** race time (s) and runner distance (m) at the last log tick */
    public double t() { return samples.isEmpty() ? 0 : samples.get(samples.size() - 1)[0]; }
    public double d() { return samples.isEmpty() ? 0 : samples.get(samples.size() - 1)[1]; }

    public Seg curSeg() { return spec.segs.get(Math.min(seg, spec.segs.size() - 1)); }

    static String signed(double v, String unit) {
        return (v >= 0 ? "+" : "-") + String.format(Locale.US, "%.1f", Math.abs(v)) + " " + unit;
    }

    public static String ordinal(int n) {
        int m = n % 100;
        String suf = (m >= 11 && m <= 13) ? "th" : n % 10 == 1 ? "st" : n % 10 == 2 ? "nd" : n % 10 == 3 ? "rd" : "th";
        return n + suf;
    }

    public static String first(String name) {
        int i = name.indexOf(' ');
        return i > 0 ? name.substring(0, i) : name;
    }
}
