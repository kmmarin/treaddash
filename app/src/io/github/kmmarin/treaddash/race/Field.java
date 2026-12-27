package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the opponents for a race of distM. Each bot's finish time comes from the runner's own best at that
 * distance (Bests.prFor), the difficulty's speed factor, the bot's strength, a seeded jitter and the field's form of the day; its pacing
 * personality shapes the speed along the way. The bots never react to the runner (no rubber-banding): winning
 * means running the time. Nobody runs faster than the belt's top speed (key 12).
 */
public final class Field {
    private Field() {}

    public enum Difficulty {
        EASY("Easy", 0.92), RACE("Race", 1.00), HARD("Hard", 1.02), BEAST("Beast", 1.04);
        public final String label; public final double factor;
        Difficulty(String l, double f) { label = l; factor = f; }
        public static Difficulty parse(String s) {
            for (Difficulty d : values()) if (d.name().equalsIgnoreCase(s) || d.label.equalsIgnoreCase(s)) return d;
            return RACE;
        }
    }

    /** the cast: original characters */
    static final String[][] CAST = {
        // name, nickname, style line
        {"Ines Varga", "The Metronome", "even splits, every lap the same"},
        {"Tilly Quist", "Firecracker", "goes out hard, pays for it later"},
        {"Oskar Lind", "Slow Burn", "starts easy, finishes fastest"},
        {"Bram Holloway", "The Surge", "throws in surges you have to cover"},
        {"Juno Achebe", "Viper", "sits in and kicks the last 200 m"},
    };
    static final int[] COLORS = {0xFFFFB300, 0xFFFF4FA3, 0xFF4CD964, 0xFFFF6A3D, 0xFFB388FF};
    static final Bot.Kind[] KINDS = {Bot.Kind.STEADY, Bot.Kind.FADER, Bot.Kind.NEGATIVE, Bot.Kind.SURGER, Bot.Kind.KICKER};
    /** relative strength (speed) of each personality around the difficulty's target */
    static final double[] STRENGTH = {1.000, 0.996, 1.002, 0.998, 1.001};
    public static final int GHOST_COLOR = 0xFFCFD8DC;
    /**
     * 0.18: per-bot speed jitter (uniform +-3 %) and a whole-field "form of the day" per seed (uniform +-1.5 %).
     * Before (+-0.8 %, no form) a 400 m field finished within ~1 s; now some bots are beatable and some aren't,
     * and some days the whole field is fast or slow. Centred on the difficulty factor: Race = PR pace on average.
     */
    public static final double JITTER = 0.03;
    public static final double FORM = 0.015;
    /** each extra interval rep the bots tire by this much */
    public static final double REP_FATIGUE = 0.004;

    /** the field's form of the day for a seed: a speed multiplier offset in [-FORM, FORM) (same for every rep) */
    public static double form(long seed) {
        return new Rng(seed * 7919L + 0x5EEDL).range(-FORM, FORM);
    }

    /** the field for one race (or interval rep) of distM */
    public static List<Bot> build(double distM, Bests bests, Difficulty diff, long seed, int rep, boolean ghost) {
        Rng rng = new Rng(seed * 31 + rep * 7919L + Math.round(distM));
        double pr = bests.prFor(distM);
        double fGhost = diff.factor * (1 - REP_FATIGUE * rep);
        double f = fGhost * (1 + form(seed));
        List<Bot> out = new ArrayList<Bot>();
        for (int i = 0; i < CAST.length; i++) {
            double strength = STRENGTH[i] * (1 + rng.range(-JITTER, JITTER));
            double target = pr / (f * strength);
            List<Bot.Mark> marks = new ArrayList<Bot.Mark>();
            TimeTable tt = shaped(KINDS[i], distM, target, rng, marks);
            Bot b = new Bot(CAST[i][0], CAST[i][1], CAST[i][2], COLORS[i], KINDS[i], tt);
            b.marks.addAll(marks);
            out.add(b);
        }
        if (ghost) out.add(ghost(distM, bests, fGhost));     // the ghost is you: no form of the day
        return out;
    }

    /** your best run at this distance, replayed with its real pacing, time-scaled by the difficulty */
    static Bot ghost(double distM, Bests bests, double f) {
        GhostScan.Effort e = bests.ghosts.get(distM);
        TimeTable tt;
        String style;
        double pr = bests.prFor(distM);
        if (e != null && pr < e.secs - 0.5) {
            // the PR (e.g. from the dash history) is older than the logs on the console: its pacing shape, PR time
            tt = e.table().scaled(e.secs / pr * f);
            style = "your PR " + Fmt.dur(pr) + ", paced like " + e.source;
        } else if (e != null) {
            tt = e.table().scaled(f);
            style = "your best " + Bests.distName(distM) + ": " + Fmt.dur(e.secs) + " (" + e.source + ")";
        } else {
            tt = TimeTable.even(distM, distM / pr * 3.6).scaled(f);
            style = "your best " + Bests.distName(distM) + ": " + Fmt.dur(pr) + " (even pace, no log)";
        }
        String nick = Math.abs(f - 1) < 1e-9 ? "Your PR" : "PR x " + String.format(java.util.Locale.US, "%.2f", f);
        return new Bot("Ghost", nick, style, GHOST_COLOR, Bot.Kind.GHOST, tt);
    }

    /** speed multiplier at fraction x (and metre d) of the race, by personality */
    static TimeTable shaped(Bot.Kind kind, double distM, double target, Rng rng, List<Bot.Mark> marks) {
        int n = (int) Math.ceil(distM) + 1;
        double[] mult = new double[n];
        double phase = rng.range(0, Math.PI * 2), waves = rng.range(1.5, 3.5);
        double[] surgeA = new double[0], surgeB = new double[0];
        double kickLen = Math.min(200, distM * 0.4), fadeAt = 0.55;
        if (kind == Bot.Kind.SURGER) {
            int count = Math.max(1, (int) Math.round(distM / 900));
            surgeA = new double[count]; surgeB = new double[count];
            double slot = (0.8 - 0.12) * distM / count;
            for (int k = 0; k < count; k++) {
                double len = Math.min(rng.range(150, 250), distM * 0.3);
                double a = 0.12 * distM + k * slot + rng.range(0, Math.max(1, slot - len - 60));
                surgeA[k] = Math.floor(a); surgeB[k] = Math.floor(a + len);
            }
        }
        for (int d = 0; d < n; d++) {
            double x = Math.min(d, distM) / distM, m;
            switch (kind) {
                case FADER: m = 1.07 - 0.13 * x; break;
                case NEGATIVE: m = 0.965 + 0.07 * x; break;
                case SURGER: {
                    m = 0.985;
                    for (int k = 0; k < surgeA.length; k++) {
                        if (d >= surgeA[k] && d < surgeB[k]) m = 1.09;
                        else if (d >= surgeB[k] && d < surgeB[k] + 120) m = 0.965;
                    }
                    break;
                }
                case KICKER: {
                    double toGo = distM - d;
                    m = toGo > kickLen + 30 ? 0.985 : toGo > kickLen ? 0.985 + (kickLen + 30 - toGo) / 30 * 0.145 : 1.13;
                    break;
                }
                default: m = 1.0;
            }
            mult[d] = m * (1 + 0.006 * Math.sin(phase + waves * 2 * Math.PI * x));
        }
        // find the base speed that gives the target time (iterate: the belt cap makes it nonlinear)
        double v0 = distM / target;
        double vmax = Keys.MAX_KPH / 3.6;
        double[] t = new double[n], d = new double[n];
        for (int it = 0; it < 40; it++) {
            double tot = integrate(mult, v0, vmax, distM, d, t);
            if (Math.abs(tot - target) < 0.005) break;
            v0 *= tot / target;
            if (v0 > vmax * 2) break;
        }
        integrate(mult, v0, vmax, distM, d, t);
        if (kind == Bot.Kind.SURGER) {
            for (int k = 0; k < surgeA.length; k++)
                marks.add(new Bot.Mark("surge", surgeA[k], surgeB[k], Math.min(vmax, v0 * 1.09) * 3.6));
        } else if (kind == Bot.Kind.KICKER) {
            marks.add(new Bot.Mark("kick", distM - kickLen, distM, Math.min(vmax, v0 * 1.13) * 3.6));
        } else if (kind == Bot.Kind.FADER && distM >= 800) {
            marks.add(new Bot.Mark("fade", Math.floor(distM * fadeAt), distM, v0 * (1.07 - 0.13 * fadeAt) * 3.6));
        } else if (kind == Bot.Kind.NEGATIVE && distM >= 1000) {
            marks.add(new Bot.Mark("windup", Math.floor(distM / 2), distM, v0 * 1.0 * 3.6));
        }
        return new TimeTable(d, t, n);
    }

    private static double integrate(double[] mult, double v0, double vmax, double distM, double[] d, double[] t) {
        int n = mult.length;
        d[0] = 0; t[0] = 0;
        for (int i = 1; i < n; i++) {
            d[i] = Math.min(i, distM);
            double step = d[i] - d[i - 1];
            double v = Math.min(vmax, v0 * 0.5 * (mult[i - 1] + mult[i]));
            t[i] = t[i - 1] + (step > 0 ? step / v : 0);
        }
        return t[n - 1];
    }
}
