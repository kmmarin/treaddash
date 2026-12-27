package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.List;

/**
 * What to run: a race against the field, an interval gauntlet, or a challenge against a pacer. Every kind is a list
 * of segments (work or jog, measured in metres, seconds or metres climbed), each with an optional check.
 * No Android imports.
 */
public final class Spec {
    public enum Type { RACE, INTERVALS, CHALLENGE }
    public enum Unit { DIST, TIME, CLIMB }
    public enum Check { NONE, TIME_UNDER, HOLD, DIST_OVER, CLIMB, NEG_SPLIT, EVEN }
    public enum Rule { ALL, FRACTION, LADDER }
    /** how a challenge's headline number reads, and which way is better */
    public enum Metric { TIME, DISTANCE, RUNGS, COUNT }
    public enum Tier { BRONZE, SILVER, GOLD, PLATINUM }

    public static final class Seg {
        public final boolean work;
        public final Unit unit;
        public final double len;          // m, s or m climbed
        public final Check check;
        public final double target;       // TIME_UNDER: s; HOLD: km/h; DIST_OVER: m; CLIMB: time limit s; EVEN: +- s
        public final double pacerKph;     // pacer bot speed, 0 = none
        public final String label;
        public Seg(boolean work, Unit unit, double len, Check check, double target, double pacerKph, String label) {
            this.work = work; this.unit = unit; this.len = len; this.check = check; this.target = target;
            this.pacerKph = pacerKph; this.label = label;
        }
        /** "800 m", "45 s", "100 m up" */
        public String lenText() {
            if (unit == Unit.DIST) return Fmt.length(true, len);
            if (unit == Unit.TIME) return Fmt.length(false, len);
            return (int) Math.round(len) + " m up";
        }
    }

    public final String id, title;
    public final Type type;
    public final List<Seg> segs = new ArrayList<Seg>();
    public String blurb = "";
    /** races / intervals: length of the race or of one rep (the field's distance) */
    public double fieldDist;
    /** challenges */
    public Tier tier = Tier.BRONZE;
    public Rule rule = Rule.ALL;
    public double ruleArg;            // FRACTION: share of work segments; LADDER: rungs needed
    public Metric metric = Metric.TIME;
    /** for the Achievable / Stretch / Legendary rating: the speed you must hold and the distance it compares to */
    public double needKph, refDist;
    /** fixed rating instead of the speed comparison ("" = compute) */
    public String fixedRating = "";
    /** rolling start: the race goes after a Race.COUNTDOWN_S countdown once the belt is at this speed (0 = any movement) */
    public double startKph;

    public Spec(String id, String title, Type type) { this.id = id; this.title = title; this.type = type; }

    public Spec seg(Seg s) { segs.add(s); return this; }

    public double totalDist() {
        double d = 0;
        for (Seg s : segs) if (s.unit == Unit.DIST) d += s.len;
        return d;
    }

    public int workCount() {
        int n = 0;
        for (Seg s : segs) if (s.work) n++;
        return n;
    }

    // ------------------------------------------------------------------ the races

    public static final String[] RACE_IDS = {"400m", "1k", "mile", "3k", "5k", "10k", "iv400", "iv800", "iv1k"};

    public static Spec race(String id) {
        double d;
        String title;
        if (id.equals("400m")) { d = 400; title = "400 m"; }
        else if (id.equals("1k")) { d = 1000; title = "1 km"; }
        else if (id.equals("mile")) { d = 1609.344; title = "Mile"; }
        else if (id.equals("3k")) { d = 3000; title = "3 km"; }
        else if (id.equals("10k")) { d = 10000; title = "10 km"; }
        else if (id.equals("iv400")) return intervals(id, 6, 400, 200);
        else if (id.equals("iv800")) return intervals(id, 4, 800, 400);
        else if (id.equals("iv1k")) return intervals(id, 5, 1000, 400);
        else { d = 5000; title = "5 km"; id = "5k"; }
        Spec s = new Spec(id, title, Type.RACE);
        s.fieldDist = d;
        s.seg(new Seg(true, Unit.DIST, d, Check.NONE, 0, 0, title));
        s.blurb = "Six rivals, one finish line.";
        return s;
    }

    /** interval gauntlet: every rep is a fresh race against the (slowly tiring) field, jog between */
    public static Spec intervals(String id, int reps, double rep, double jog) {
        Spec s = new Spec(id, "Gauntlet " + reps + " × " + Fmt.length(true, rep), Type.INTERVALS);
        s.fieldDist = rep;
        for (int i = 0; i < reps; i++) {
            s.seg(new Seg(true, Unit.DIST, rep, Check.NONE, 0, 0, "Rep " + (i + 1) + "/" + reps));
            if (i < reps - 1) s.seg(new Seg(false, Unit.DIST, jog, Check.NONE, 0, 0, "Jog " + Fmt.length(true, jog)));
        }
        s.blurb = reps + " races back to back, " + Fmt.length(true, jog) + " jog between. Points for every rep.";
        return s;
    }
}
