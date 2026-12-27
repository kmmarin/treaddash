package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 0.18: challenges earned in ordinary runs, and the "next harder step" chains.
 *
 * Evidence: one summary per run (workout) of a runner: fastest time over each race distance (the ghost scan's best
 * efforts), the most metres in any 12 / 60 minute window, and the most metres climbed in any 10 / 15 / 30 minute
 * window. A challenge is credited from a run only when its goal can be judged honestly from that: time for a
 * distance (Sub-X), distance in a time (Cooper, The Hour) and climb in a time (Hill climb). Pacing-shape challenges
 * (Even Steven, negative split, fartlek, ladder, repeats) need a real attempt.
 *
 * Chains: per family (400 m, 1 km, mile, 5 km, 10 km, half, Cooper, hill) an endless list of targets, each ~4 %
 * harder than the last and rounded to a nice number. Every step a run (or a challenge-mode pass) beats is earned;
 * the first one not beaten is the family's next open challenge. Pure functions of the evidence: recomputing from
 * the logs gives the same chain. No Android imports.
 */
public final class RunCredit {
    private RunCredit() {}

    public static final double[] WINDOWS = {720, 3600};          // distance-in-time windows (s)
    public static final double[] CLIMB_WINDOWS = {600, 900, 1800};

    /** what one run shows */
    public static final class Evidence {
        public String day = "";             // yyyy-MM-dd
        public int tod;                     // start time of day (ms), for ordering
        public double totalM, totalS;       // the whole workout: metres, running seconds (Avg pace tile's best)
        public final double[] distSecs = new double[Bests.DISTS.length];   // -1 = not that far
        public final double[] windowM = new double[WINDOWS.length];
        public final double[] climbM = new double[CLIMB_WINDOWS.length];
        public Evidence() { java.util.Arrays.fill(distSecs, -1); }

        public double secsFor(double distM) {
            for (int i = 0; i < Bests.DISTS.length; i++) if (Math.abs(Bests.DISTS[i] - distM) < 0.5) return distSecs[i];
            return -1;
        }
        public double metersIn(double secs) {
            for (int i = 0; i < WINDOWS.length; i++) if (Math.abs(WINDOWS[i] - secs) < 0.5) return windowM[i];
            return -1;
        }
        public double climbIn(double secs) {
            for (int i = 0; i < CLIMB_WINDOWS.length; i++) if (Math.abs(CLIMB_WINDOWS[i] - secs) < 0.5) return climbM[i];
            return -1;
        }

        public String toJson() {
            StringBuilder b = new StringBuilder("{\"day\":").append(Json.quote(day)).append(",\"tod\":").append(tod)
                    .append(",\"m\":").append(Result.f2(totalM)).append(",\"s\":").append(Result.f2(totalS)).append(",\"d\":[");
            for (int i = 0; i < distSecs.length; i++) { if (i > 0) b.append(','); b.append(Result.f2(distSecs[i])); }
            b.append("],\"w\":[");
            for (int i = 0; i < windowM.length; i++) { if (i > 0) b.append(','); b.append(Result.f2(windowM[i])); }
            b.append("],\"c\":[");
            for (int i = 0; i < climbM.length; i++) { if (i > 0) b.append(','); b.append(Result.f2(climbM[i])); }
            return b.append("]}").toString();
        }

        public static Evidence parse(Object o) {
            if (!(o instanceof Map<?, ?>)) return null;
            Map<?, ?> m = (Map<?, ?>) o;
            Evidence e = new Evidence();
            e.day = String.valueOf(m.get("day"));
            if (m.get("tod") instanceof Double) e.tod = ((Double) m.get("tod")).intValue();
            if (m.get("m") instanceof Double) e.totalM = (Double) m.get("m");
            if (m.get("s") instanceof Double) e.totalS = (Double) m.get("s");
            fill(m.get("d"), e.distSecs); fill(m.get("w"), e.windowM); fill(m.get("c"), e.climbM);
            return e;
        }

        private static void fill(Object o, double[] out) {
            if (!(o instanceof List<?>)) return;
            List<?> l = (List<?>) o;
            for (int i = 0; i < out.length && i < l.size(); i++) if (l.get(i) instanceof Double) out[i] = (Double) l.get(i);
        }
    }

    /** summary of one workout: pts {runSec, metres[, climb m]} per running second; efforts from the ghost scan */
    public static Evidence of(GhostScan.Workout w, List<GhostScan.Effort> efforts, String day) {
        Evidence e = new Evidence();
        e.day = day; e.tod = w.startTodMs;
        for (GhostScan.Effort f : efforts)
            for (int i = 0; i < Bests.DISTS.length; i++)
                if (Math.abs(Bests.DISTS[i] - f.distM) < 0.5 && (e.distSecs[i] < 0 || f.secs < e.distSecs[i])) e.distSecs[i] = f.secs;
        int n = w.pts.size();
        double[] r = new double[n], m = new double[n], c = new double[n];
        for (int i = 0; i < n; i++) {
            double[] p = w.pts.get(i);
            r[i] = p[0]; m[i] = p[1]; c[i] = p.length > 2 ? p[2] : 0;
        }
        if (n > 0) { e.totalM = m[n - 1]; e.totalS = r[n - 1]; }
        for (int k = 0; k < WINDOWS.length; k++) e.windowM[k] = bestWindow(r, m, WINDOWS[k]);
        for (int k = 0; k < CLIMB_WINDOWS.length; k++) e.climbM[k] = bestWindow(r, c, CLIMB_WINDOWS[k]);
        return e;
    }

    /** the largest rise of y over any window of `secs` running seconds; -1 when the run is shorter */
    static double bestWindow(double[] r, double[] y, double secs) {
        int n = r.length;
        if (n < 2 || r[n - 1] - r[0] < secs - 1e-9) return -1;
        double best = 0;
        int k = 0;
        for (int j = 0; j < n; j++) {                 // window ending on sample j, start interpolated
            double t0 = r[j] - secs;
            if (t0 < r[0] - 1e-9) continue;
            while (k + 1 < n && r[k + 1] <= t0) k++;
            double y0 = k + 1 < n && r[k + 1] > r[k] ? y[k] + (y[k + 1] - y[k]) * (t0 - r[k]) / (r[k + 1] - r[k]) : y[k];
            best = Math.max(best, y[j] - y0);
        }
        return best;
    }

    /** "25:00" when the run passes challenge s, else null (s can't be judged from a run: null too) */
    public static String judge(Spec s, Evidence e) {
        if (s.type != Spec.Type.CHALLENGE || s.segs.size() != 1) return null;
        Spec.Seg g = s.segs.get(0);
        if (g.check == Spec.Check.TIME_UNDER && g.unit == Spec.Unit.DIST) {
            double t = e.secsFor(g.len);
            return t > 0 && t <= g.target + 0.049 ? Fmt.dur(t) : null;
        }
        if (g.check == Spec.Check.DIST_OVER && g.unit == Spec.Unit.TIME) {
            double m = e.metersIn(g.len);
            return m >= g.target ? Fmt.km(m) + " km" : null;
        }
        if (g.check == Spec.Check.CLIMB) {
            double c = e.climbIn(g.target);
            return c >= g.len ? String.format(Locale.US, "%.0f m up", c) : null;
        }
        return null;
    }

    /** whether a challenge can be credited from runs at all */
    public static boolean judgeable(Spec s) {
        if (s.type != Spec.Type.CHALLENGE || s.segs.size() != 1) return false;
        Spec.Seg g = s.segs.get(0);
        if (g.check == Spec.Check.TIME_UNDER && g.unit == Spec.Unit.DIST) {
            for (double d : Bests.DISTS) if (Math.abs(d - g.len) < 0.5) return true;
            return false;
        }
        if (g.check == Spec.Check.DIST_OVER && g.unit == Spec.Unit.TIME) {
            for (double w : WINDOWS) if (Math.abs(w - g.len) < 0.5) return true;
            return false;
        }
        if (g.check == Spec.Check.CLIMB) {
            for (double w : CLIMB_WINDOWS) if (Math.abs(w - g.target) < 0.5) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ chains

    public enum Kind { TIME, COOPER, HILL }

    /** one family of ever-harder targets */
    public static final class Family {
        public final String id, name;
        public final Kind kind;
        public final double dist, base;
        Family(String id, String name, Kind kind, double dist, double base) {
            this.id = id; this.name = name; this.kind = kind; this.dist = dist; this.base = base;
        }

        /** target of step k (s for TIME, metres for COOPER / HILL), or NaN past the belt's top speed */
        public double target(int k) {
            double v = base;
            for (int i = 0; i < k; i++) v = next(v);
            return feasible(v) ? v : Double.NaN;
        }

        double next(double v) {
            switch (kind) {
                case COOPER: return v + 200;           // 2.40 -> 2.60 -> 2.80 km in 12 min
                case HILL: return v + 10;              // 50 -> 60 -> 70 m in 10 min
                default: {
                    double grid = grid(v);
                    double n = Math.round(v * 0.96 / grid) * grid;
                    return Math.min(n, v - grid);
                }
            }
        }

        /** rounding: 5 s for 400 m / 1 km / mile, whole minutes for 5 km+ (30 s under 20:00 / 40:00) */
        double grid(double v) {
            if (dist <= 1700) return 5;
            if (dist <= 5000) return v > 1200 ? 60 : 30;
            if (dist <= 10000) return v > 2400 ? 60 : 30;
            return 60;
        }

        boolean feasible(double v) {
            switch (kind) {
                case COOPER: return v / 720 * 3.6 <= Keys.MAX_KPH + 1e-6;
                case HILL: return v <= 600 * 0.4;         // ~15 % at 9.6 km/h: far beyond any hill program
                default: return dist / v * 3.6 <= Keys.MAX_KPH + 1e-6;
            }
        }

        public String stepId(int k) { return "chain_" + id + "_" + k; }

        /** tier by step: 0-1 bronze, 2-3 silver, 4-5 gold, then platinum */
        public static Spec.Tier tier(int k) {
            return k < 2 ? Spec.Tier.BRONZE : k < 4 ? Spec.Tier.SILVER : k < 6 ? Spec.Tier.GOLD : Spec.Tier.PLATINUM;
        }

        /** the challenge of step k (null past the belt's top speed) */
        public Spec spec(int k) {
            double v = target(k);
            if (Double.isNaN(v)) return null;
            Spec s;
            switch (kind) {
                case COOPER: s = Challenges.cooper(stepId(k), v, tier(k)); break;
                case HILL: s = Challenges.hill(stepId(k), v, 600, tier(k)); break;
                default: s = Challenges.target(stepId(k), "Sub-" + Fmt.dur(v) + " " + Bests.distName(dist), dist, v, tier(k));
            }
            s.blurb = name + " step " + (k + 1) + ". " + s.blurb;
            return s;
        }
    }

    public static final Family[] FAMILIES = {
        new Family("t400", "400 m", Kind.TIME, 400, 90),
        new Family("t1k", "1 km", Kind.TIME, 1000, 270),
        new Family("tmile", "Mile", Kind.TIME, Challenges.MILE, 420),
        new Family("t5k", "5 km", Kind.TIME, 5000, 1500),
        new Family("t10k", "10 km", Kind.TIME, 10000, 3300),
        new Family("thalf", "Half marathon", Kind.TIME, Challenges.HALF, 7200),
        new Family("cooper", "Cooper 12 min", Kind.COOPER, 0, 2400),
        new Family("hill", "Hill climb 10 min", Kind.HILL, 0, 50),
    };

    /** a chain step's challenge by id ("chain_t5k_3"), or null */
    public static Spec chainSpec(String id) {
        if (id == null || !id.startsWith("chain_")) return null;
        int u = id.lastIndexOf('_');
        if (u <= 6) return null;
        String fam = id.substring(6, u);
        int k;
        try { k = Integer.parseInt(id.substring(u + 1)); } catch (NumberFormatException e) { return null; }
        for (Family f : FAMILIES) if (f.id.equals(fam)) return f.spec(k);
        return null;
    }

    /** the family's next open step: the first one not earned in the book (from a run or in challenge mode) */
    public static int nextStep(Family f, ChallengeBook book) {
        for (int k = 0; k < 100; k++) {
            if (Double.isNaN(f.target(k))) return -1;
            ChallengeBook.Rec r = book.get(f.stepId(k));
            if (r == null || r.badge.length() == 0) return k;
        }
        return -1;
    }

    /** one credit given */
    public static final class Credit {
        public final String id, title, date, metric;
        Credit(String id, String title, String date, String metric) { this.id = id; this.title = title; this.date = date; this.metric = metric; }
    }

    /**
     * Credits the book from the runner's runs (any order; judged oldest first, so each challenge gets the date of the
     * first run that beat it): the fixed catalogue's judgeable challenges, and every chain step a run beats. Steps
     * earned in challenge mode count as beaten. Idempotent; returns only the credits that are new to the book.
     */
    public static List<Credit> apply(ChallengeBook book, List<Evidence> evidence) {
        List<Evidence> ev = new ArrayList<Evidence>(evidence);
        Collections.sort(ev, new Comparator<Evidence>() {
            public int compare(Evidence a, Evidence b) {
                int c = a.day.compareTo(b.day);
                return c != 0 ? c : a.tod - b.tod;
            }
        });
        List<Credit> out = new ArrayList<Credit>();
        for (Spec s : Challenges.all(1)) if (judgeable(s)) credit(book, s, ev, out);
        for (Family f : FAMILIES) {
            for (int k = 0; k < 100; k++) {
                Spec s = f.spec(k);
                if (s == null) break;
                ChallengeBook.Rec r = book.get(s.id);
                boolean had = r != null && r.badge.length() > 0;
                if (!credit(book, s, ev, out) && !had) break;     // the first step nobody beat is the open one
            }
        }
        return out;
    }

    /** credits s from the first run that passes it; true when it is (now or already) earned from a run */
    static boolean credit(ChallengeBook book, Spec s, List<Evidence> ev, List<Credit> out) {
        for (Evidence e : ev) {
            String metric = judge(s, e);
            if (metric == null) continue;
            ChallengeBook.Rec r = book.get(s.id);
            if (r == null) { r = new ChallengeBook.Rec(); book.recs.put(s.id, r); }
            if (r.runDate.length() == 0) {
                r.runDate = e.day; r.runMetric = metric;
                if (r.badge.length() == 0) { r.badge = s.tier.name() + " (run)"; r.badgeDate = e.day; r.fromRun = true; }
                out.add(new Credit(s.id, s.title, e.day, metric));
            }
            return true;
        }
        return false;
    }

    /** "Jan 15" from "2026-01-15" */
    public static String shortDate(String day) {
        String[] mo = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
        try {
            int m = Integer.parseInt(day.substring(5, 7)), d = Integer.parseInt(day.substring(8, 10));
            return mo[m - 1] + " " + d;
        } catch (RuntimeException e) {
            return day;
        }
    }
}
