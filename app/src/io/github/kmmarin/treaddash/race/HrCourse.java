package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.List;

/**
 * An HR Flow course: a planned heart-rate curve over time (knots joined by smooth cosine turns). Knots are zone
 * positions (HrZones: 1.40 = "Z2 at 40 %"), so every course lands in the runner's own zones; bpm[] is that curve in
 * the zones it was built for. The designs below are drawn on the Apple reference zones (Z1 <=134, Z2 135-145,
 * Z3 146-155, Z4 156-166) and converted to positions once. No Android imports.
 */
public final class HrCourse {
    public final String id, name, blurb;
    public final double[] t, pos, bpm;     // knots: seconds from the start, zone position, target bpm
    public final HrZones zones;
    /** tolerance change for this course (Canyon Run is tighter): added to the difficulty's +- bpm */
    public double tolDelta;

    private HrCourse(String id, String name, String blurb, double[] t, double[] pos, HrZones zones) {
        this.id = id; this.name = name; this.blurb = blurb; this.t = t; this.pos = pos; this.zones = zones;
        bpm = new double[pos.length];
        for (int i = 0; i < pos.length; i++) bpm[i] = zones.bpm(pos[i]);
    }

    /** a design drawn in bpm on the Apple reference zones, stored as zone positions */
    static HrCourse design(String id, String name, String blurb, double[] t, double[] appleBpm) {
        double[] p = new double[appleBpm.length];
        for (int i = 0; i < p.length; i++) p[i] = HrZones.APPLE.pos(appleBpm[i]);
        return new HrCourse(id, name, blurb, t, p, HrZones.APPLE);
    }

    /** the same course in other zones */
    public HrCourse forZones(HrZones z) {
        HrCourse c = new HrCourse(id, name, blurb, t, pos, z);
        c.tolDelta = tolDelta;
        return c;
    }

    public double duration() { return t[t.length - 1]; }

    /** target bpm at second s (clamped to the course) */
    public double target(double s) {
        if (s <= t[0]) return bpm[0];
        int n = t.length;
        if (s >= t[n - 1]) return bpm[n - 1];
        int i = 1;
        while (t[i] < s) i++;
        double u = (s - t[i - 1]) / (t[i] - t[i - 1]);
        double f = (1 - Math.cos(Math.PI * u)) / 2;
        return bpm[i - 1] + (bpm[i] - bpm[i - 1]) * f;
    }

    public double min() { double m = 999; for (double b : bpm) m = Math.min(m, b); return m; }
    public double max() { double m = 0; for (double b : bpm) m = Math.max(m, b); return m; }

    // ------------------------------------------------------------------ the courses

    public enum Level {
        EASY("Easy", 8), NORMAL("Normal", 5), HARD("Hard", 3);
        public final String label; public final int tol;
        Level(String l, int tol) { label = l; this.tol = tol; }
        public static Level parse(String s) {
            for (Level v : values()) if (v.name().equalsIgnoreCase(s) || v.label.equalsIgnoreCase(s)) return v;
            return NORMAL;
        }
    }

    public static final String[] IDS = {"gentle", "hills", "stairs", "canyon", "storm", "daily"};

    /** all courses; the daily one is seeded by the date (yyyymmdd) */
    public static List<HrCourse> all(int yyyymmdd) { return all(yyyymmdd, HrZones.APPLE); }

    public static List<HrCourse> all(int yyyymmdd, HrZones z) {
        List<HrCourse> l = new ArrayList<HrCourse>();
        for (String id : IDS) l.add(byId(id, yyyymmdd, z));
        return l;
    }

    public static HrCourse byId(String id, int yyyymmdd, HrZones z) { return byId(id, yyyymmdd).forZones(z); }

    /** a course in the Apple reference zones */
    public static HrCourse byId(String id, int yyyymmdd) {
        if (id.equals("gentle")) return design(id, "Gentle River", "20 min of easy water: Z1 drifting into low Z2.",
                new double[]{0, 180, 420, 660, 900, 1080, 1200}, new double[]{118, 128, 136, 131, 139, 133, 126});
        if (id.equals("hills")) return design(id, "Rolling Hills", "30 min of Z2-Z3 waves: up the hill, ease over the top.",
                new double[]{0, 240, 480, 690, 900, 1110, 1320, 1530, 1680, 1800},
                new double[]{122, 138, 150, 140, 152, 141, 153, 142, 136, 128});
        if (id.equals("stairs")) {
            double[] lv = {126, 133, 140, 147, 154, 161};
            List<double[]> k = new ArrayList<double[]>();
            k.add(new double[]{0, 120});
            for (int i = 0; i < lv.length; i++) {          // 40 s climb, then hold the step to the 4-minute mark
                k.add(new double[]{i * 240 + 40, lv[i]});
                k.add(new double[]{(i + 1) * 240, lv[i]});
            }
            k.add(new double[]{lv.length * 240 + 180, 132});
            return fromKnots(id, "The Staircase", "One step up every 4 minutes, Z1 to Z4, then the long way down.", k);
        }
        if (id.equals("canyon")) {
            HrCourse c = design(id, "Canyon Run", "25 min in the middle of Z2 between narrow walls (2 bpm tighter).",
                    new double[]{0, 240, 480, 720, 960, 1200, 1380, 1500},
                    new double[]{124, 140, 142, 139, 141, 140, 138, 130});
            c.tolDelta = -2;
            return c;
        }
        if (id.equals("storm")) {
            List<double[]> k = new ArrayList<double[]>();
            k.add(new double[]{0, 124});
            k.add(new double[]{360, 146});
            double t0 = 360;
            for (int i = 0; i < 5; i++) {                 // 3 min at Z4, 2 min back in Z3
                k.add(new double[]{t0 + 50, 160}); k.add(new double[]{t0 + 180, 161});
                k.add(new double[]{t0 + 230, 147}); k.add(new double[]{t0 + 300, 146});
                t0 += 300;
            }
            k.add(new double[]{t0 + 240, 132});
            return fromKnots(id, "Storm Front", "Six-minute build, then 5 squalls: 3 min in Z4, 2 min back in Z3.", k);
        }
        // random daily course: seeded by the date, 25 minutes, turns every 2-4 minutes inside Z1-Z3
        Rng r = new Rng(yyyymmdd * 2654435761L + 17);
        List<double[]> k = new ArrayList<double[]>();
        k.add(new double[]{0, 120});
        double s = 0, last = 120;
        while (s < 1320) {
            s += Math.round(r.range(120, 240) / 10) * 10;
            double b = Math.round(r.range(128, 158));
            if (Math.abs(b - last) > 18) b = last + Math.signum(b - last) * 18;
            k.add(new double[]{Math.min(s, 1380), b});
            last = b;
        }
        k.add(new double[]{1500, 128});
        String date = String.valueOf(yyyymmdd);
        String nice = date.length() == 8 ? date.substring(0, 4) + "-" + date.substring(4, 6) + "-" + date.substring(6) : date;
        return fromKnots("daily", "Daily course " + nice, "A new 25-minute course every day (seeded by the date).", k);
    }

    static HrCourse fromKnots(String id, String name, String blurb, List<double[]> k) {
        double[] t = new double[k.size()], b = new double[k.size()];
        for (int i = 0; i < t.length; i++) { t[i] = k.get(i)[0]; b[i] = k.get(i)[1]; }
        return design(id, name, blurb, t, b);
    }

    /** "Z1-Z2" for the course's range */
    public String zoneRange() {
        int a = zones.zone(min()), b = zones.zone(max());
        return a == b ? "Z" + a : "Z" + a + "-Z" + b;
    }
}
