package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.kmmarin.treaddash.race.Spec.Check;
import io.github.kmmarin.treaddash.race.Spec.Metric;
import io.github.kmmarin.treaddash.race.Spec.Rule;
import io.github.kmmarin.treaddash.race.Spec.Seg;
import io.github.kmmarin.treaddash.race.Spec.Tier;
import io.github.kmmarin.treaddash.race.Spec.Unit;

/**
 * The challenge catalogue: single-event targets against a pacer bot, sorted into tiers (Bronze .. Platinum), and
 * the maths behind them (Cooper VO2max, Achievable / Stretch / Legendary against the runner's PRs). No Android imports.
 */
public final class Challenges {
    private Challenges() {}

    public static final double MILE = 1609.344, HALF = 21097.5;

    /** Cooper test VO2max estimate (ml/kg/min) from the metres run in 12 minutes */
    public static double cooperVo2(double meters) { return (meters - 504.9) / 44.73; }

    /** "Achievable" / "Stretch" / "Legendary" for this runner */
    public static String rating(Spec c, Bests b) {
        if (c.fixedRating.length() > 0) return c.fixedRating;
        if (Keys.needKey(c.needKph) > 12 + 1e-6) return "Legendary";
        double ratio = c.needKph / b.prKph(c.refDist);
        if (ratio <= 1.0) return "Achievable";
        if (ratio <= 1.05) return "Stretch";
        return "Legendary";
    }

    public static List<Spec> all(long seed) {
        List<Spec> l = new ArrayList<Spec>();
        // ---- Bronze: first goals
        l.add(target("sub1_30_400", "Sub-1:30 400 m", 400, 90, Tier.BRONZE));
        l.add(target("sub25_5k", "Sub-25:00 5 km", 5000, 1500, Tier.BRONZE));
        l.add(target("sub55_10k", "Sub-55:00 10 km", 10000, 3300, Tier.BRONZE));
        l.add(target("sub4_30_1k", "Sub-4:30 1 km", 1000, 270, Tier.BRONZE));
        l.add(cooper("cooper24", 2400, Tier.BRONZE));
        l.add(even("even3k", 3000, 3, Tier.BRONZE));
        l.add(fartlek("fartlek15", 15, seed, Tier.BRONZE));
        l.add(hill("hill50", 50, 600, Tier.BRONZE));
        // ---- Silver: club runner
        l.add(target("sub6mile", "Sub-6:00 mile", MILE, 360, Tier.SILVER));
        l.add(target("sub22_5k", "Sub-22:00 5 km", 5000, 1320, Tier.SILVER));
        l.add(target("sub45_10k", "Sub-45:00 10 km", 10000, 2700, Tier.SILVER));
        l.add(target("sub1_45_half", "Sub-1:45 half", HALF, 6300, Tier.SILVER));
        l.add(cooper("cooper28", 2800, Tier.SILVER));
        l.add(negSplit("neg5k", Tier.SILVER));
        l.add(even("even5k", 5000, 3, Tier.SILVER));
        l.add(ladder("ladder8", 6, 8, Tier.SILVER));
        l.add(repeats("mile3x630", 3, 390, Tier.SILVER));
        l.add(yasso("yasso345", 225, Tier.SILVER));
        l.add(hour("hour12", 12000, Tier.SILVER));
        l.add(hill("hill100", 100, 900, Tier.SILVER));
        // ---- Gold: hard targets
        l.add(target("sub3_30_1k", "Sub-3:30 1 km", 1000, 210, Tier.GOLD));
        l.add(target("sub20_5k", "Sub-20:00 5 km", 5000, 1200, Tier.GOLD));
        l.add(target("sub40_10k", "Sub-40:00 10 km", 10000, 2400, Tier.GOLD));
        l.add(target("sub1_40_half", "Sub-1:40 half", HALF, 6000, Tier.GOLD));
        l.add(cooper("cooper32", 3200, Tier.GOLD));
        l.add(ladder("ladder11", 6, 11, Tier.GOLD));
        l.add(repeats("mile3x545", 3, 345, Tier.GOLD));
        l.add(yasso("yasso315", 195, Tier.GOLD));
        l.add(hour("hour14", 14000, Tier.GOLD));
        l.add(fartlek("fartlek30", 30, seed + 1, Tier.GOLD));
        l.add(hill("hill250", 250, 1800, Tier.GOLD));
        // ---- Platinum: the belt's limits
        Spec five = target("mile5", "5:00 mile: key 12 all the way", MILE, 300, Tier.PLATINUM);
        five.blurb = "Key 12 is the belt's top speed and it runs exactly a 5:00 mile. No room for a single slow step.";
        l.add(five);
        l.add(target("sub1_15_400", "Sub-1:15 400 m", 400, 75, Tier.PLATINUM));
        l.add(hour("hour16", 16000, Tier.PLATINUM));
        l.add(ladder("ladder12", 7, 12, Tier.PLATINUM));
        return l;
    }

    public static Spec byId(String id, long seed) {
        if (id != null && id.startsWith("chain_")) return RunCredit.chainSpec(id);   // 0.18: next-harder steps
        for (Spec s : all(seed)) if (s.id.equals(id)) return s;
        return null;
    }

    /** classic target: run distM in under targetSec, the pacer runs exactly the target */
    public static Spec target(String id, String title, double distM, double targetSec, Tier tier) {
        Spec s = new Spec(id, title, Spec.Type.CHALLENGE);
        double kph = distM / targetSec * 3.6;
        s.seg(new Seg(true, Unit.DIST, distM, Check.TIME_UNDER, targetSec, kph, Bests.distName(distM)));
        s.tier = tier; s.needKph = kph; s.refDist = distM; s.startKph = Math.min(kph, Keys.MAX_KPH);
        s.blurb = "Beat the pacer: " + Fmt.dur(targetSec) + " for " + Bests.distName(distM) + " is "
                + Fmt.pace(targetSec / (distM / 1000)) + "/km.";
        return s;
    }

    /** max distance in a time (Cooper: 12 min) */
    public static Spec cooper(String id, double goalM, Tier tier) {
        Spec s = new Spec(id, "Cooper test ≥ " + Fmt.km(goalM) + " km", Spec.Type.CHALLENGE);
        double kph = goalM / 720 * 3.6;
        s.seg(new Seg(true, Unit.TIME, 720, Check.DIST_OVER, goalM, kph, "12 min"));
        s.tier = tier; s.metric = Metric.DISTANCE; s.needKph = kph; s.refDist = 3000; s.startKph = 8;
        s.blurb = "As far as you can in 12 minutes. VO2max estimate = (metres - 504.9) / 44.73; "
                + Fmt.km(goalM) + " km = " + String.format(Locale.US, "%.1f", cooperVo2(goalM)) + ".";
        return s;
    }

    public static Spec hour(String id, double goalM, Tier tier) {
        Spec s = new Spec(id, "The Hour ≥ " + Fmt.length(true, goalM), Spec.Type.CHALLENGE);
        double kph = goalM / 3600 * 3.6;
        s.seg(new Seg(true, Unit.TIME, 3600, Check.DIST_OVER, goalM, kph, "60 min"));
        s.tier = tier; s.metric = Metric.DISTANCE; s.needKph = kph; s.refDist = goalM; s.startKph = 8;
        s.blurb = "Maximum distance in 60 minutes. The pacer covers exactly " + Fmt.length(true, goalM) + ".";
        return s;
    }

    /** +1 key every 400 m from startKey until you cannot hold it; pass when you hold rung goalKey */
    public static Spec ladder(String id, int startKey, int goalKey, Tier tier) {
        Spec s = new Spec(id, "Ladder to key " + goalKey, Spec.Type.CHALLENGE);
        for (int k = startKey; k <= 12; k++) {
            double kph = Keys.kph(k);
            s.seg(new Seg(true, Unit.DIST, 400, Check.HOLD, kph, kph, "Rung " + (k - startKey + 1) + ": key " + k));
        }
        s.tier = tier; s.rule = Rule.LADDER; s.ruleArg = goalKey - startKey + 1; s.metric = Metric.RUNGS;
        s.needKph = Keys.kph(goalKey); s.refDist = 1000; s.startKph = Keys.kph(startKey);
        s.blurb = "Start at key " + startKey + ", +1 key every 400 m. Hold each rung (average within 2 %) or you're off. "
                + "Reach key " + goalKey + " to pass; key 12 is the top.";
        return s;
    }

    /** climb goalM vertical metres within limitSec; the incline is yours to set */
    public static Spec hill(String id, double goalM, double limitSec, Tier tier) {
        Spec s = new Spec(id, "Hill climb " + (int) goalM + " m in " + Fmt.length(false, limitSec), Spec.Type.CHALLENGE);
        s.seg(new Seg(true, Unit.CLIMB, goalM, Check.CLIMB, limitSec, 0, (int) goalM + " m up"));
        s.tier = tier; s.metric = Metric.TIME; s.startKph = 3;
        double perMin = goalM / (limitSec / 60);        // vertical m per minute
        double grade = perMin;                          // % grade needed at a 6 km/h walk (100 m/min)
        s.fixedRating = grade <= 6 ? "Achievable" : grade <= 10 ? "Stretch" : "Legendary";
        s.blurb = "Climb " + (int) goalM + " m of elevation within " + Fmt.length(false, limitSec) + ". You set the incline: "
                + "about " + String.format(Locale.US, "%.0f", Math.ceil(grade)) + " % at 6 km/h does it.";
        return s;
    }

    public static Spec negSplit(String id, Tier tier) {
        Spec s = new Spec(id, "Negative split 5 km", Spec.Type.CHALLENGE);
        s.seg(new Seg(true, Unit.DIST, 5000, Check.NEG_SPLIT, 0, 0, "5 km"));
        s.tier = tier; s.fixedRating = "Achievable"; s.startKph = 6;
        s.blurb = "Any time you like, but the second 2.5 km must be faster than the first.";
        return s;
    }

    public static Spec even(String id, double distM, double tolSec, Tier tier) {
        Spec s = new Spec(id, "Even Steven " + Bests.distName(distM), Spec.Type.CHALLENGE);
        s.seg(new Seg(true, Unit.DIST, distM, Check.EVEN, tolSec, 0, Bests.distName(distM)));
        s.tier = tier; s.fixedRating = distM > 4000 ? "Stretch" : "Achievable"; s.startKph = 6;
        s.blurb = "Every km within ±" + (int) tolSec + " s of your first km. Pick a key and own it.";
        return s;
    }

    /** Yasso 800s: 10 x 800 m each under repSec, 400 m jog between */
    public static Spec yasso(String id, double repSec, Tier tier) {
        Spec s = new Spec(id, "Yasso 800s in " + Fmt.dur(repSec), Spec.Type.CHALLENGE);
        double kph = 800 / repSec * 3.6;
        for (int i = 1; i <= 10; i++) {
            s.seg(new Seg(true, Unit.DIST, 800, Check.TIME_UNDER, repSec, kph, "800 " + i + "/10"));
            if (i < 10) s.seg(new Seg(false, Unit.DIST, 400, Check.NONE, 0, 9, "Jog 400 m"));
        }
        s.tier = tier; s.needKph = kph; s.refDist = 3000; s.startKph = Math.min(kph, Keys.MAX_KPH);
        s.blurb = "10 × 800 m, each under " + Fmt.dur(repSec) + ", 400 m jog between. Legend says it predicts a "
                + (int) (repSec / 60) + ":" + Fmt.two((int) repSec % 60) + " marathon.";
        return s;
    }

    public static Spec repeats(String id, int reps, double repSec, Tier tier) {
        Spec s = new Spec(id, "Mile repeats " + reps + " × " + Fmt.dur(repSec), Spec.Type.CHALLENGE);
        double kph = MILE / repSec * 3.6;
        for (int i = 1; i <= reps; i++) {
            s.seg(new Seg(true, Unit.DIST, MILE, Check.TIME_UNDER, repSec, kph, "Mile " + i + "/" + reps));
            if (i < reps) s.seg(new Seg(false, Unit.DIST, 400, Check.NONE, 0, 9, "Jog 400 m"));
        }
        s.tier = tier; s.needKph = kph; s.refDist = 5000; s.startKph = Math.min(kph, Keys.MAX_KPH);
        s.blurb = reps + " × 1 mile, each under " + Fmt.dur(repSec) + ", 400 m jog between.";
        return s;
    }

    /** random surge calls (seeded): jog 60-120 s, then a surge of 30-60 s at a called key; cover 80 % */
    public static Spec fartlek(String id, int minutes, long seed, Tier tier) {
        Spec s = new Spec(id, "Fartlek roulette " + minutes + " min", Spec.Type.CHALLENGE);
        Rng r = new Rng(seed * 977 + minutes);
        double t = 0, total = minutes * 60;
        int n = 0;
        double base = minutes >= 30 ? 9 : 8;
        double hardest = 0;
        while (t < total - 60) {
            double jog = Math.min(total - t, Math.round(r.range(60, 120)));
            s.seg(new Seg(false, Unit.TIME, jog, Check.NONE, 0, 0, "Float"));
            t += jog;
            if (t >= total - 25) break;
            double len = Math.min(total - t, Math.round(r.range(30, 60) / 5) * 5);
            double key = base + r.below(4) * 0.5 + (r.unit() < 0.25 ? 1 : 0);
            key = Math.min(12, key);
            hardest = Math.max(hardest, key);
            n++;
            s.seg(new Seg(true, Unit.TIME, len, Check.HOLD, Keys.kph(key), Keys.kph(key), "Surge " + n));
            t += len;
        }
        s.tier = tier; s.rule = Rule.FRACTION; s.ruleArg = 0.8; s.metric = Metric.COUNT;
        s.needKph = Keys.kph(hardest); s.refDist = 1000; s.startKph = 6;
        s.blurb = "The wheel calls surges at random: hit the called key for 30-60 s (average within 2 %). Cover 80 % to pass.";
        return s;
    }
}
