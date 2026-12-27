package io.github.kmmarin.treaddash.race;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The runner's heart-rate zones: four bpm upper bounds of Z1..Z4 (Z5 above). Read from TreadDash's
 * /sdcard/TreadDash/zones.json:
 *   {"v":1,"source":"test|manual|apple-default","date":"YYYY-MM-DD","max":N,"rest":N|null,"cuts":[z1hi,z2hi,z3hi,z4hi]}
 * and validated strictly; anything missing or odd falls back to the Apple defaults (134/145/155/166).
 *
 * Zone positions: a course is written as positions inside zones ("Z2 at 40 %" = 1.40), so it lands in each runner's
 * own zones. Position p maps to bpm through the zone boundaries b0..b5: b1..b4 sit halfway between a zone's top bpm
 * and the next zone's first bpm; Z1 is drawn two Z2-widths deep (b0) and Z5 one Z4-width high (b5).
 * No Android imports.
 */
public final class HrZones {
    public static final int[] APPLE_CUTS = {134, 145, 155, 166};
    public static final HrZones APPLE = new HrZones(APPLE_CUTS, "apple-default", "", 0, 0);

    public final int[] cuts;
    public final String source, date;
    public final int max, rest;          // 0 = unknown

    private HrZones(int[] cuts, String source, String date, int max, int rest) {
        this.cuts = cuts.clone(); this.source = source; this.date = date; this.max = max; this.rest = rest;
    }

    public boolean isDefault() { return this == APPLE || "apple-default".equals(source); }

    /** "zones: from max HR test 2026-01-15 (max 190)", "zones: manual (2026-01-15)", "zones: Apple defaults" */
    public String label() {
        if (this == APPLE) return "zones: Apple defaults";
        String d = date.length() > 0 ? " " + date : "";
        String mx = max > 0 ? " (max " + max + ")" : "";
        if ("test".equals(source)) return "zones: from max HR test" + d + mx;
        if ("manual".equals(source)) return "zones: set by hand" + d + mx;
        return "zones: Apple defaults";
    }

    /** Z1 <=134 · Z2 135-145 · ... */
    public String ranges() {
        return String.format(Locale.US, "Z1 ≤%d · Z2 %d-%d · Z3 %d-%d · Z4 %d-%d · Z5 ≥%d",
                cuts[0], cuts[0] + 1, cuts[1], cuts[1] + 1, cuts[2], cuts[2] + 1, cuts[3], cuts[3] + 1);
    }

    /** zone 1..5 of a bpm */
    public int zone(double bpm) {
        for (int i = 0; i < 4; i++) if (bpm <= cuts[i] + 0.5) return i + 1;
        return 5;
    }

    /** the six zone boundaries b0..b5 (see class comment) */
    public double[] bounds() {
        double b1 = cuts[0] + 0.5, b2 = cuts[1] + 0.5, b3 = cuts[2] + 0.5, b4 = cuts[3] + 0.5;
        return new double[]{b1 - 2 * (b2 - b1), b1, b2, b3, b4, b4 + (b4 - b3)};
    }

    /** bpm of a zone position (0..5; 1.4 = Z2 at 40 %); linear beyond the ends */
    public double bpm(double pos) {
        double[] b = bounds();
        int i = (int) Math.floor(pos);
        if (i < 0) i = 0;
        if (i > 4) i = 4;
        return b[i] + (pos - i) * (b[i + 1] - b[i]);
    }

    /** zone position of a bpm (inverse of bpm()) */
    public double pos(double bpm) {
        double[] b = bounds();
        int i = 0;
        while (i < 4 && bpm > b[i + 1]) i++;
        return i + (bpm - b[i]) / (b[i + 1] - b[i]);
    }

    /** "Z2 at 40 %" */
    public static String posText(double pos) {
        int z = Math.max(0, Math.min(4, (int) Math.floor(pos)));
        return "Z" + (z + 1) + " at " + Math.round((pos - z) * 100) + " %";
    }

    /** strict parse of TreadDash's zones.json; returns null when anything is off */
    @SuppressWarnings("unchecked")
    public static HrZones parse(String text) {
        Object o;
        try { o = Json.parse(text); } catch (RuntimeException e) { return null; }
        if (!(o instanceof Map)) return null;
        Map<String, Object> m = (Map<String, Object>) o;
        if (!(m.get("v") instanceof Double) || (Double) m.get("v") != 1.0) return null;
        Object src = m.get("source");
        if (!(src instanceof String) || !(src.equals("test") || src.equals("manual") || src.equals("apple-default"))) return null;
        String date = "";
        if (m.get("date") != null) {
            if (!(m.get("date") instanceof String) || !((String) m.get("date")).matches("\\d{4}-\\d\\d-\\d\\d")) return null;
            date = (String) m.get("date");
        }
        if (!(m.get("cuts") instanceof List)) return null;
        List<Object> cl = (List<Object>) m.get("cuts");
        if (cl.size() != 4) return null;
        int[] c = new int[4];
        for (int i = 0; i < 4; i++) {
            Object v = cl.get(i);
            if (!(v instanceof Double)) return null;
            double d = (Double) v;
            if (d != Math.rint(d)) return null;
            c[i] = (int) d;
        }
        if (c[0] < 80 || c[3] > 220) return null;
        for (int i = 1; i < 4; i++) if (c[i] - c[i - 1] < 3) return null;   // increasing, each zone >= 3 bpm
        int max = intOr(m.get("max"), -1), rest = intOr(m.get("rest"), 0);
        if (max == -1 || max == -2) return null;
        if (max > 0 && (max <= c[3] || max > 230)) return null;
        if (rest < 0 || rest > 0 && (rest < 25 || rest >= c[0])) return null;
        return new HrZones(c, (String) src, date, max, rest);
    }

    /** null/absent -> def, an integer -> it, anything else -> -2 (invalid) */
    private static int intOr(Object v, int def) {
        if (v == null) return def;
        if (!(v instanceof Double)) return -2;
        double d = (Double) v;
        return d == Math.rint(d) && d > 0 ? (int) d : -2;
    }

    /** the zones from the file text, or the Apple defaults when it is missing / invalid */
    public static HrZones fromFile(String textOrNull) {
        if (textOrNull == null) return APPLE;
        HrZones z = parse(textOrNull);
        return z == null ? APPLE : z;
    }
}
