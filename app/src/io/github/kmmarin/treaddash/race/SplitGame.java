package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 0.18 Split Hunter: hit split variants. A session is a list of blocks, each with its own target, and every block is
 * scored on how close you hit it:
 *  - distance blocks (Fast/Float 200 / 400 / 1 km, Even, Negative, Progressive, Pyramid, Roulette): target split
 *    time; Perfect within +-1 s per 400 m (scaled with the split length), Great +-3, Good +-6, else Miss.
 *  - time blocks (Fartlek): target speed; scored on the share of seconds within +-0.3 km/h of it, plus a bonus for
 *    getting into the band quickly after the change (allowing for the + key ramp).
 * Streak multiplier for consecutive Great-or-better blocks. Targets come from the runner's PRs x the difficulty.
 * Same rolling start and Race.COUNTDOWN_S countdown as races; display only (never controls the belt). No Android.
 */
public final class SplitGame {
    public enum Pattern {
        FAST_FLOAT("Fast/Float"), EVEN("Even"), NEGATIVE("Negative"), PROGRESSIVE("Progressive"),
        PYRAMID("Pyramid"), ROULETTE("Roulette"), FARTLEK("Fartlek");
        public final String label;
        Pattern(String l) { label = l; }
        public static Pattern parse(String s) {
            for (Pattern p : values()) if (p.name().equalsIgnoreCase(s) || p.label.equalsIgnoreCase(s)) return p;
            return FAST_FLOAT;
        }
    }

    /** how slow the float is, as a share of the fast speed */
    public enum FloatLevel {
        JOG("Easy jog", 0.75), STEADY("Steady", 0.80), HARD("Hard float", 0.86);
        public final String label; public final double ratio;
        FloatLevel(String l, double r) { label = l; ratio = r; }
        public static FloatLevel parse(String s) {
            for (FloatLevel f : values()) if (f.name().equalsIgnoreCase(s) || f.label.equalsIgnoreCase(s)) return f;
            return STEADY;
        }
    }

    public enum State { ARMED, COUNTDOWN, RUNNING, FINISHED, ABORTED }
    public enum Grade { PERFECT, GREAT, GOOD, MISS }

    public static final double BAND_KPH = 0.3;
    public static final int[] GRADE_POINTS = {100, 60, 30, 0};

    public static final class Config {
        public Pattern pattern = Pattern.FAST_FLOAT;
        public double unit = 400;               // split length (m); fartlek: ignored
        public int count = 6;                   // pairs (fast/float), splits, or fartlek minutes
        public Field.Difficulty diff = Field.Difficulty.RACE;
        public FloatLevel flt = FloatLevel.STEADY;
        public boolean surprise;                // fartlek: next block shown only ~10 s ahead
        public long seed = 1;

        /** "Fast/Float 6 × 400 m · Race" / "Fartlek 20 min · Race" */
        public String title() {
            if (pattern == Pattern.FARTLEK) return "Fartlek " + count + " min" + (surprise ? " · surprise" : "") + " · " + diff.label;
            String n = pattern == Pattern.FAST_FLOAT ? count + " × " + Fmt.length(true, unit) + " + float" : count + " × " + Fmt.length(true, unit);
            return pattern.label + " " + n + " · " + diff.label;
        }

        /** key for the best score per pattern: "fast_float_400_6" */
        public String key() {
            if (pattern == Pattern.FARTLEK) return "fartlek_" + count;
            return pattern.name().toLowerCase(Locale.US) + "_" + (int) unit + "_" + count;
        }
    }

    /** one block to hit */
    public static final class Block {
        public final boolean dist;     // true = split of len metres, target time; false = len seconds at target speed
        public final double len, kph;  // target speed (km/h)
        public final String phase;     // FAST, FLOAT, EVEN, STEADY, TEMPO, SPRINT, EASY ...
        public Block(boolean dist, double len, double kph, String phase) {
            this.dist = dist; this.len = len; this.kph = Math.min(kph, Keys.MAX_KPH); this.phase = phase;
        }
        /** target time of a distance block (s) */
        public double targetSec() { return dist ? len / (kph / 3.6) : len; }
        public boolean hard() { return !phase.equals("FLOAT") && !phase.equals("EASY") && !phase.equals("STEADY"); }
    }

    /** the outcome of one block */
    public static final class Score {
        public Block block;
        public double actual;          // distance block: split time (s); time block: share in band (0..1)
        public double error;           // distance block: actual - target (s); time block: reaction time (s)
        public Grade grade;
        public int points, mult;
    }

    // ------------------------------------------------------------------ generation

    /** the blocks for a config from the runner's bests */
    public static List<Block> build(Config c, Bests b) {
        List<Block> l = new ArrayList<Block>();
        double f = c.diff.factor;
        if (c.pattern == Pattern.FARTLEK) return fartlek(c, b);
        // fast reps: 1 km PR pace for 200 / 400 reps, 3 km PR pace for 1 km reps; sustained patterns: 5 km PR pace
        double fast = (c.unit <= 400 ? b.prKph(1000) : b.prKph(3000)) * f;
        double sustained = b.prKph(5000) * f;
        int n = Math.max(1, c.count);
        Rng r = new Rng(c.seed * 131 + n);
        switch (c.pattern) {
            case FAST_FLOAT:
                for (int i = 0; i < n; i++) {
                    l.add(new Block(true, c.unit, fast, "FAST"));
                    l.add(new Block(true, c.unit, fast * c.flt.ratio, "FLOAT"));
                }
                break;
            case EVEN:
                for (int i = 0; i < n; i++) l.add(new Block(true, c.unit, sustained, "EVEN"));
                break;
            case NEGATIVE:      // each split ~1 % faster (2-3 s a lap), finishing a little over 5 km pace
                for (int i = 0; i < n; i++) l.add(new Block(true, c.unit, sustained * (0.97 + 0.01 * i * Math.min(1, 5.0 / n)), "SPLIT"));
                break;
            case PROGRESSIVE:   // easy to fast
                for (int i = 0; i < n; i++) l.add(new Block(true, c.unit, sustained * (0.88 + 0.16 * (n == 1 ? 1 : i / (double) (n - 1))), "SPLIT"));
                break;
            case PYRAMID:       // faster to the middle, then back
                for (int i = 0; i < n; i++) {
                    double x = n == 1 ? 1 : 1 - Math.abs(i - (n - 1) / 2.0) / ((n - 1) / 2.0);
                    l.add(new Block(true, c.unit, sustained * (0.92 + 0.12 * x), "SPLIT"));
                }
                break;
            case ROULETTE:
                for (int i = 0; i < n; i++) l.add(new Block(true, c.unit, sustained * r.range(0.88, 1.05), "SPLIT"));
                break;
            default:
        }
        return l;
    }

    /** seeded fartlek: recoveries and surges of 30 s - 3 min at Steady / Tempo / Fast / Sprint, count minutes long */
    static List<Block> fartlek(Config c, Bests b) {
        List<Block> l = new ArrayList<Block>();
        double base = b.prKph(5000) * c.diff.factor;
        String[] lv = {"STEADY", "TEMPO", "FAST", "SPRINT"};
        double[] fac = {0.86, 0.94, 1.02, 1.10};
        Rng r = new Rng(c.seed * 977 + c.count * 31L + 7);
        double total = c.count * 60, t = 0;
        l.add(new Block(false, 60, base * 0.72, "EASY"));      // settle in
        t += 60;
        while (t < total - 30) {
            int k = r.below(4);
            double len = k == 3 ? Math.round(r.range(30, 60) / 5) * 5 : Math.round(r.range(30, 180) / 15) * 15;
            len = Math.min(len, total - t);
            l.add(new Block(false, len, base * fac[k], lv[k]));
            t += len;
            if (t >= total - 20) break;
            double rec = Math.min(total - t, Math.round(r.range(45, 120) / 15) * 15);
            l.add(new Block(false, rec, base * 0.72, "EASY"));
            t += rec;
        }
        return l;
    }

    /** grade thresholds (s) for a split of len metres: +-1 / 3 / 6 s per 400 m, at least half that for 200 m */
    public static double[] thresholds(double len) {
        double k = Math.max(0.5, len / 400);
        return new double[]{1 * k, 3 * k, 6 * k};
    }

    public static Grade gradeSplit(double len, double err) {
        double[] th = thresholds(len);
        double e = Math.abs(err);
        return e <= th[0] + 1e-9 ? Grade.PERFECT : e <= th[1] + 1e-9 ? Grade.GREAT : e <= th[2] + 1e-9 ? Grade.GOOD : Grade.MISS;
    }

    /** time block: share of seconds in band -> grade */
    public static Grade gradeBand(double share) {
        return share >= 0.85 ? Grade.PERFECT : share >= 0.70 ? Grade.GREAT : share >= 0.50 ? Grade.GOOD : Grade.MISS;
    }

    /** seconds allowed to reach a new target speed from fromKph: the + key ramp plus 3 s to react */
    public static double reactAllowance(double fromKph, double toKph) {
        return Math.abs(toKph - fromKph) / PaceHint.BUTTON_KPH_PER_S * 0.5 + 3;   // quick keys cover about half
    }

    /** reaction bonus: 40 within the allowance, falling to 0 at allowance + 15 s; never reached: 0 */
    public static int reactBonus(double reactSec, double allowance) {
        if (reactSec < 0) return 0;
        if (reactSec <= allowance) return 40;
        return (int) Math.max(0, Math.round(40 * (1 - (reactSec - allowance) / 15)));
    }

    // ------------------------------------------------------------------ the game

    public final Config cfg;
    public final List<Block> blocks;
    public State state = State.ARMED;
    public String prompt = "";
    public double startKph;
    public int block;
    public final List<Score> scores = new ArrayList<Score>();
    public int total, streak, bestStreak;
    public final List<RaceEvent> events = new ArrayList<RaceEvent>();
    public final ArrayList<double[]> samples = new ArrayList<double[]>();   // {t, d, kph}
    private int lastRun = -1, cdStart, cdShown;
    private double startRun, startM;
    public double blockT0, blockD0;
    // time-block tracking
    private int inBand, secs;
    private double reactAt = -1, blockFromKph;
    private boolean warned;

    public SplitGame(Config cfg, Bests b) {
        this.cfg = cfg;
        this.blocks = build(cfg, b);
        Block first = blocks.get(0);
        startKph = cfg.pattern == Pattern.FARTLEK ? 0 : Keys.kph(Math.floor(Keys.key(first.kph * 0.88) * 2) / 2);
        prompt = "Start the belt on the console";
    }

    public void update(Session s) {
        if (state == State.FINISHED || state == State.ABORTED) return;
        if (state == State.RUNNING && !s.active && s.seenState) { abort("Workout ended on the console"); return; }
        switch (state) {
            case ARMED:
                if (!s.active) prompt = "Start the belt on the console";
                else if (s.paused()) prompt = "Paused: resume on the console";
                else if (s.moving() && s.kph >= Math.max(0.5, startKph - 0.3)) {
                    state = State.COUNTDOWN; cdStart = s.runSec; cdShown = Race.COUNTDOWN_S;
                    prompt = String.valueOf(Race.COUNTDOWN_S);
                    emit(RaceEvent.COUNT, prompt, Race.WARN);
                } else prompt = "Set " + PaceHint.kphPace(startKph) + " to start";
                break;
            case COUNTDOWN: {
                if (!s.moving()) { state = State.ARMED; break; }
                int left = Race.COUNTDOWN_S - (s.runSec - cdStart);
                if (left <= 0) {
                    state = State.RUNNING; startRun = s.runSec; startM = s.meters; lastRun = s.runSec;
                    samples.add(new double[]{0, 0, s.kph});
                    prompt = "";
                    startBlock(0, 0, 0, s.kph);
                    emit(RaceEvent.GO, "GO! " + phaseText(blocks.get(0)), Race.GOOD);
                    break;
                }
                if (left != cdShown) { cdShown = left; prompt = String.valueOf(left); emit(RaceEvent.COUNT, prompt, Race.WARN); }
                break;
            }
            case RUNNING:
                if (s.runSec != lastRun && s.moving()) { lastRun = s.runSec; tick(s.runSec - startRun, Math.max(0, s.meters - startM), s.kph); }
                break;
            default:
        }
    }

    /** one running second at race time t, metres d, speed kph (public for tests) */
    public void tick(double t, double d, double kph) {
        double[] prev = samples.get(samples.size() - 1);
        if (d < prev[1]) d = prev[1];
        samples.add(new double[]{t, d, kph});
        while (state == State.RUNNING) {
            Block g = blocks.get(block);
            if (g.dist) {
                double end = blockD0 + g.len;
                if (d < end - 1e-9) break;
                double te = prev[1] == d ? t : prev[0] + (end - prev[1]) / (d - prev[1]) * (t - prev[0]);
                finishBlock(te, end, kph);
            } else {
                double end = blockT0 + g.len;
                if (t < end - 1e-9) {
                    secs++;
                    if (Math.abs(kph - g.kph) <= BAND_KPH) { inBand++; if (reactAt < 0) reactAt = t - blockT0; }
                    break;
                }
                double de = prev[0] == t ? d : prev[1] + (end - prev[0]) / (t - prev[0]) * (d - prev[1]);
                finishBlock(end, de, kph);
            }
        }
        if (state == State.RUNNING) warnNext(t, d, kph);
    }

    private void startBlock(int i, double t0, double d0, double kph) {
        block = i; blockT0 = t0; blockD0 = d0;
        inBand = 0; secs = 0; reactAt = -1; blockFromKph = kph; warned = false;
    }

    private void finishBlock(double te, double de, double kph) {
        Block g = blocks.get(block);
        Score sc = new Score();
        sc.block = g;
        if (g.dist) {
            sc.actual = te - blockT0;
            sc.error = sc.actual - g.targetSec();
            sc.grade = gradeSplit(g.len, sc.error);
        } else {
            sc.actual = secs > 0 ? inBand / (double) secs : 0;
            sc.error = reactAt;
            sc.grade = gradeBand(sc.actual);
        }
        int base = g.dist ? GRADE_POINTS[sc.grade.ordinal()]
                : (int) Math.round(100 * sc.actual) + reactBonus(reactAt, reactAllowance(blockFromKph, g.kph));
        if (sc.grade == Grade.PERFECT || sc.grade == Grade.GREAT) streak++; else streak = 0;
        bestStreak = Math.max(bestStreak, streak);
        sc.mult = Math.min(4, 1 + streak / 2);
        sc.points = base * sc.mult;
        total += sc.points;
        scores.add(sc);
        String what = g.dist ? (cfg.unit >= 1000 ? "Km " : cfg.unit <= 200 ? "200 " : "Lap ") + scores.size() + ": " + PaceHint.tenths(sc.actual)
                + " (" + (sc.error >= 0 ? "+" : "−") + String.format(Locale.US, "%.1f", Math.abs(sc.error)) + ")"
                : g.phase + " " + Math.round(sc.actual * 100) + " % on target";
        int col = sc.grade == Grade.MISS ? Race.BAD : sc.grade == Grade.GOOD ? Race.WARN : Race.GOOD;
        emit(sc.grade == Grade.MISS ? RaceEvent.FAIL : RaceEvent.PASS, what + " · " + sc.grade.name() + (sc.mult > 1 ? " x" + sc.mult : ""), col);
        if (block + 1 >= blocks.size()) {
            state = State.FINISHED;
            emit(RaceEvent.FINISH, "Done! " + total + " points", Race.GOOD);
            return;
        }
        startBlock(block + 1, te, de, kph);
        Block n = blocks.get(block);
        emit(RaceEvent.SEG, phaseText(n), n.hard() ? Race.WARN : Race.INFO_C);
    }

    /** "FLOAT in 10 s · set 10.4 km/h" once, ~10 s before the next block */
    private void warnNext(double t, double d, double kph) {
        if (warned || block + 1 >= blocks.size()) return;
        Block g = blocks.get(block);
        double left = g.dist ? (kph > 1 ? (blockD0 + g.len - d) / (kph / 3.6) : 99) : blockT0 + g.len - t;
        if (left > 10) return;
        warned = true;
        Block n = blocks.get(block + 1);
        emit(RaceEvent.INFO, n.phase + " in " + (int) Math.ceil(left) + " s · set " + PaceHint.k(setKph(n)) + " km/h", n.hard() ? Race.WARN : Race.INFO_C);
    }

    /** what to set for a block: its target rounded up to 0.1 km/h */
    public static double setKph(Block b) { return Math.min(Keys.MAX_KPH, PaceHint.roundUp(b.kph)); }

    static String phaseText(Block b) {
        return b.phase + ": " + (b.dist ? Fmt.length(true, b.len) + " in " + PaceHint.tenths(b.targetSec()) : Fmt.length(false, b.len))
                + " · set " + PaceHint.k(setKph(b)) + " km/h";
    }

    // ------------------------------------------------------------------ live readouts

    public double t() { return samples.isEmpty() ? 0 : samples.get(samples.size() - 1)[0]; }
    public double d() { return samples.isEmpty() ? 0 : samples.get(samples.size() - 1)[1]; }
    public Block cur() { return blocks.get(Math.min(block, blocks.size() - 1)); }

    /**
     * the speed to set now for the current block: distance block = what still hits the split time from here (pace
     * hint maths, belt allowance, 0.1 km/h up); time block = its target
     */
    public double needKph(double kph) {
        Block g = cur();
        if (!g.dist) return setKph(g);
        double left = blockD0 + g.len - d(), secs = g.targetSec() - (t() - blockT0);
        double v = PaceHint.roundUp(PaceHint.rawNeed(left, secs, kph));
        return Double.isInfinite(v) || v > Keys.MAX_KPH ? Keys.MAX_KPH : Math.max(v, 0.1);
    }

    /** projected split time - target (s, + = slow) for a distance block at the current speed */
    public double gap(double kph) {
        Block g = cur();
        if (!g.dist || kph < 1) return 0;
        double left = blockD0 + g.len - d();
        return (t() - blockT0) + left / (kph / 3.6) - g.targetSec();
    }

    /** where the target marker is: metres from the block start it would have covered by now */
    public double targetD() {
        Block g = cur();
        return blockD0 + Math.min(g.dist ? g.len : 1e9, (t() - blockT0) * g.kph / 3.6);
    }

    /** one line for the small panel */
    public String line(double kph) {
        if (state == State.ARMED || state == State.COUNTDOWN) return phaseText(blocks.get(0));
        if (state != State.RUNNING) return "";
        Block g = cur();
        if (g.dist) {
            double gp = gap(kph);
            return g.phase + " · " + PaceHint.tenths(g.targetSec()) + " · set " + PaceHint.k(needKph(kph)) + " km/h"
                    + (kph > 1 ? " · " + (gp >= 0 ? "+" : "−") + String.format(Locale.US, "%.1f", Math.abs(gp)) + " s" : "");
        }
        return g.phase + " · " + PaceHint.k(setKph(g)) + " km/h · " + Fmt.dur(Math.max(0, blockT0 + g.len - t())) + " left";
    }

    public void abort(String why) {
        if (state == State.FINISHED || state == State.ABORTED) return;
        state = State.ABORTED;
        prompt = why;
        emit(RaceEvent.INFO, why, Race.BAD);
    }

    private void emit(int kind, String text, int color) {
        events.add(new RaceEvent(kind, text, color, t()));
    }

    public List<RaceEvent> takeEvents() {
        List<RaceEvent> l = new ArrayList<RaceEvent>(events);
        events.clear();
        return l;
    }

    /** results JSON (saved per runner) */
    public String toJson(String date) {
        StringBuilder b = new StringBuilder("{\"type\": \"splits\", \"key\": ").append(Json.quote(cfg.key()))
                .append(", \"title\": ").append(Json.quote(cfg.title())).append(", \"date\": ").append(Json.quote(date))
                .append(", \"seed\": ").append(cfg.seed).append(", \"score\": ").append(total).append(", \"bestStreak\": ").append(bestStreak)
                .append(", \"finished\": ").append(state == State.FINISHED).append(", \"blocks\": [");
        for (int i = 0; i < scores.size(); i++) {
            Score s = scores.get(i);
            if (i > 0) b.append(", ");
            b.append("{\"phase\": ").append(Json.quote(s.block.phase)).append(", \"target\": ").append(Result.f2(s.block.dist ? s.block.targetSec() : s.block.kph))
             .append(", \"actual\": ").append(Result.f2(s.actual)).append(", \"grade\": ").append(Json.quote(s.grade.name()))
             .append(", \"points\": ").append(s.points).append('}');
        }
        return b.append("]}\n").toString();
    }
}
