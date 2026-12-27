package io.github.kmmarin.treaddash.race;

import java.util.Locale;

/**
 * The console's speed keys 1..12 are mph keys: key N = N x 1.609344 km/h (10 = 16.1 km/h = 3:44/km).
 * Speeds are shown as "key / pace", e.g. "10 / 3:44". The console's +/- buttons step 0.1 key (0.1 mph).
 */
public final class Keys {
    private Keys() {}

    public static final double KPH_PER_KEY = 1.609344;
    /** the belt's top speed: key 12 = 19.31 km/h */
    public static final double MAX_KPH = 12 * KPH_PER_KEY;

    public static double key(double kph) { return kph / KPH_PER_KEY; }
    public static double kph(double key) { return key * KPH_PER_KEY; }

    /** key with one decimal, no trailing ".0": 10, 9.4 */
    public static String keyStr(double key) {
        double r = Math.round(key * 10) / 10.0;
        if (Math.abs(r - Math.rint(r)) < 1e-6) return String.valueOf((int) Math.rint(r));
        return String.format(Locale.US, "%.1f", r);
    }

    /**
     * "16.1 km/h · 3:44" for a speed in km/h. 0.18: was "10 / 3:44" (mph key numbers), which read as km/h on a
     * console that shows km/h (a "Set to 8.5 / 4:23" start prompt meant 13.7 km/h and looked like 8.5 km/h).
     */
    public static String keyPace(double kph) {
        if (kph < 0.5) return "-- km/h";
        return String.format(Locale.US, "%.1f km/h · %s", kph, Fmt.pace(3600.0 / kph));
    }

    /** the lowest console setting (0.1 key steps) that is at least kph: what to set to hold a target */
    public static double needKey(double kph) {
        return Math.ceil(key(kph) * 10 - 1e-6) / 10.0;
    }

    /**
     * What to set to hold a target speed, e.g. "set 9.4 / 3:59 (key 9 + 0.4: 9 / 4:09 is too slow)"
     * or "key 10 / 3:44". Says when the belt's top speed cannot reach it.
     */
    public static String needText(double kph) {
        // the console's +/- buttons step 0.1 km/h (log: "Changed KPH to" 8.04 -> 8.14 -> 8.24)
        double v = Math.ceil(kph * 10 - 1e-6) / 10.0;
        if (v > MAX_KPH + 1e-6) return "over " + String.format(Locale.US, "%.1f", MAX_KPH) + " km/h: faster than the belt goes";
        return "set " + String.format(Locale.US, "%.1f km/h (%s/km)", v, Fmt.pace(3600.0 / v));
    }
}
