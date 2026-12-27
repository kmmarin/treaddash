package io.github.kmmarin.treaddash.race;

import java.util.Locale;

/** Metric formatting helpers (km, min/km, km/h). No Android imports. */
public final class Fmt {
    private Fmt() {}

    /** pace s/km -> "5:09", "--:--" when unknown */
    public static String pace(double secPerKm) {
        if (!(secPerKm > 0) || secPerKm > 3600 || Double.isInfinite(secPerKm)) return "--:--";
        int s = (int) Math.round(secPerKm);
        return s / 60 + ":" + two(s % 60);
    }

    /** duration -> "1:05:00" or "7:05" (whole seconds, truncated like a race clock: 1500.5 s = 25:00) */
    public static String dur(double sec) {
        if (sec < 0 || Double.isNaN(sec)) return "--:--";
        int s = (int) Math.floor(sec + 1e-6);
        if (s >= 3600) return s / 3600 + ":" + two(s % 3600 / 60) + ":" + two(s % 60);
        return s / 60 + ":" + two(s % 60);
    }

    public static String km(double m) { return String.format(Locale.US, "%.2f", m / 1000.0); }

    public static String kph(double v) { return String.format(Locale.US, "%.1f", v); }

    public static String one(double v) { return String.format(Locale.US, "%.1f", v); }

    /** a step length: "400 m", "2 km", "1.5 km", "5 min", "1:30" */
    public static String length(boolean meters, double v) {
        if (meters) {
            if (v >= 1000) {
                if (Math.abs(v % 1000) < 0.5) return (int) Math.round(v / 1000) + " km";
                return String.format(Locale.US, "%.1f km", v / 1000.0).replace(".0 km", " km");
            }
            return (int) Math.round(v) + " m";
        }
        int s = (int) Math.round(v);
        if (s % 60 == 0) return s / 60 + " min";
        if (s < 60) return s + " s";
        return s / 60 + ":" + two(s % 60) + " min";
    }

    /** remaining amount: "250 m" / "1:20" */
    public static String left(boolean meters, double v) {
        if (v < 0) v = 0;
        if (meters) return v >= 1000 ? String.format(Locale.US, "%.2f km", v / 1000.0) : (int) Math.ceil(v) + " m";
        return dur(Math.ceil(v));
    }

    /** "4:30" or "270" -> seconds; -1 if invalid */
    public static double parsePace(String p) {
        p = p.trim();
        try {
            int c = p.indexOf(':');
            if (c < 0) return Double.parseDouble(p);
            return Integer.parseInt(p.substring(0, c).trim()) * 60 + Double.parseDouble(p.substring(c + 1).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String two(int v) { return v < 10 ? "0" + v : String.valueOf(v); }
}
