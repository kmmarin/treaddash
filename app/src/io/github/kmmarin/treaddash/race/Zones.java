package io.github.kmmarin.treaddash.race;

/**
 * Heart-rate zones Z1..Z5 as four bpm cut-offs: Z1 <= cut[0] < Z2 <= cut[1] < Z3 <= cut[2] < Z4 <= cut[3] < Z5.
 * Default = Apple Fitness / Health thresholds (Z1 <=134, Z2 135-145, Z3 146-155, Z4 156-166, Z5 >=167).
 * "% of max HR" mode derives the cut-offs from 60/70/80/90 % of max (same as Session.hrZone).
 * No Android imports.
 */
public final class Zones {
    public static final int[] APPLE = {134, 145, 155, 166};
    public static final String[] NAMES = {"", "Very easy", "Easy", "Moderate", "Hard", "Very hard"};

    public final boolean pctMode;
    public final int maxHr;
    public final int[] cut;

    private Zones(boolean pct, int maxHr, int[] cut) { this.pctMode = pct; this.maxHr = maxHr; this.cut = cut; }

    /** bpm thresholds; invalid (not increasing / out of range) input falls back to Apple's */
    public static Zones bpm(int[] c) {
        boolean ok = c != null && c.length == 4 && c[0] >= 40;
        for (int i = 1; ok && i < 4; i++) ok = c[i] > c[i - 1] && c[i] < 250;
        return new Zones(false, 0, (ok ? c : APPLE).clone());
    }

    public static Zones apple() { return bpm(APPLE); }

    /** % of max HR: Z1 <60 %, Z2 60-70, Z3 70-80, Z4 80-90, Z5 90+ */
    public static Zones pct(int maxHr) {
        int[] c = new int[4];
        for (int i = 0; i < 4; i++) c[i] = (int) Math.ceil(maxHr * (60 + 10 * i) / 100.0) - 1;
        return new Zones(true, maxHr, c);
    }

    /** zone 1..5, 0 without a heart rate */
    public int zone(int hr) {
        if (hr <= 0) return 0;
        for (int i = 0; i < 4; i++) if (hr <= cut[i]) return i + 1;
        return 5;
    }

    /** "≤134", "135–145", "≥167" */
    public String range(int z) {
        if (z <= 1) return "≤" + cut[0];
        if (z >= 5) return "≥" + (cut[3] + 1);
        return (cut[z - 2] + 1) + "–" + cut[z - 1];
    }
}
