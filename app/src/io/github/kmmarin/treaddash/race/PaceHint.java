package io.github.kmmarin.treaddash.race;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * "What speed do I set to have a chance?" The bots are deterministic time tables, so each bot's finish time is known
 * before the race. The speed you need is the distance left over the time left to the finish you want to beat, plus
 * a small allowance for getting up to that speed. The result is rounded UP to the console's 0.1 km/h step.
 * No Android imports.
 *
 * The speed-up allowance comes from the belt's behaviour in console logs:
 *  - The belt follows a quick-key jump almost at once. After 11.3 -> 16.1 km/h jumps, SetMeters lost only 0.5 m
 *    against an instant change (SetMeters has 1 m resolution). That is >= ~1.5 m/s^2, so BELT_ACCEL = 1.5.
 *  - Holding the + key is the slow part: "Changed KPH to" moves 0.1 km/h every 0.29 s (median of 27 steps).
 *    That is BUTTON_KPH_PER_S = 0.34 km/h per second.
 * Model: quick keys get you to within one key (1.61 km/h) of the target at once, and the rest comes from the
 * + key. The metres lost while ramping up by dv at acceleration a are dv^2 / (2a).
 */
public final class PaceHint {
    private PaceHint() {}

    public static final double BELT_ACCEL = 1.5;              // m/s^2, belt following a quick key
    public static final double BUTTON_KPH_PER_S = 0.1 / 0.29;   // + key held: 0.1 km/h every 0.29 s
    /** finish this much ahead of the time you are beating (log ticks are 1 s, finishes are interpolated) */
    public static final double MARGIN_S = 0.3;

    /** what the hint is about */
    public static final class Hint {
        public int place;            // the place it targets (1 = win); 0 = nothing reachable; -1 = challenge target
        public double needKph;       // what to set, rounded up to 0.1 km/h (0 = none)
        public double beatT;         // the finish time (segment s) it beats
        public boolean onPace;       // the current speed already does it
        public boolean done;         // past the finish / no hint
        public String text = "";     // one short line
    }

    /** metres lost speeding up from fromKph to toKph (slowing down loses nothing) */
    public static double rampLossM(double fromKph, double toKph) {
        double dv = toKph - fromKph;
        if (!(dv > 0)) return 0;
        double btn = Math.min(dv, Keys.KPH_PER_KEY) / 3.6, belt = (dv - Math.min(dv, Keys.KPH_PER_KEY)) / 3.6;
        double aBtn = BUTTON_KPH_PER_S / 3.6;
        return btn * btn / (2 * aBtn) + belt * belt / (2 * BELT_ACCEL);
    }

    /** raw speed (km/h) to cover leftM metres in secs seconds starting at nowKph; +inf when secs <= 0 */
    public static double rawNeed(double leftM, double secs, double nowKph) {
        if (leftM <= 0) return 0;
        if (!(secs > 0)) return Double.POSITIVE_INFINITY;
        double v = leftM / secs * 3.6;
        for (int i = 0; i < 20; i++) {
            double nv = (leftM + rampLossM(nowKph, v)) / secs * 3.6;
            if (Math.abs(nv - v) < 1e-6) { v = nv; break; }
            v = nv;
            if (v > 100) return Double.POSITIVE_INFINITY;
        }
        return v;
    }

    /** rounded up to the console's 0.1 km/h step */
    public static double roundUp(double kph) {
        if (Double.isInfinite(kph)) return kph;
        return Math.ceil(kph * 10 - 1e-6) / 10.0;
    }

    /** "16.4" */
    public static String k(double kph) { return String.format(Locale.US, "%.1f", kph); }

    /** "16.4 km/h (3:40/km)" */
    public static String kphPace(double kph) { return k(kph) + " km/h (" + Fmt.pace(3600.0 / kph) + "/km)"; }

    /** "1:28.5" / "28.5" */
    public static String tenths(double s) {
        if (s < 0 || Double.isNaN(s)) return "--";
        int d = (int) Math.round(s * 10);
        int m = d / 600, r = d % 600;
        String sec = String.format(Locale.US, "%d.%d", r / 10, r % 10);
        if (m == 0) return sec;
        return m + ":" + (r < 100 ? "0" : "") + sec;
    }

    /** the bots' finish times, fastest first */
    public static double[] finishes(List<Bot> bots) {
        double[] f = new double[bots.size()];
        for (int i = 0; i < f.length; i++) f[i] = bots.get(i).finish();
        Arrays.sort(f);
        return f;
    }

    /** speed (rounded up) to beat finish time beatT over distM from a rolling start at startKph */
    public static double toBeat(double distM, double beatT, double startKph) {
        return roundUp(rawNeed(distM, beatT - MARGIN_S, startKph));
    }

    /**
     * Before the race: "To win: hold 16.4 km/h (3:40/km) · Ghost: 16.2 · Podium: 16.2".
     * Empty when there is nobody to race.
     */
    public static String preRace(List<Bot> bots, double distM, double startKph) {
        if (bots == null || bots.isEmpty()) return "";
        double[] f = finishes(bots);
        double win = toBeat(distM, f[0], startKph);
        StringBuilder sb = new StringBuilder("To win: ");
        if (win > Keys.MAX_KPH + 1e-6) sb.append("over ").append(k(Keys.MAX_KPH)).append(" km/h, faster than the belt");
        else sb.append("hold ").append(kphPace(win));
        for (Bot b : bots) if (b.kind == Bot.Kind.GHOST) {
            double g = toBeat(distM, b.finish(), startKph);
            sb.append(" · Ghost: ").append(g > Keys.MAX_KPH + 1e-6 ? "too fast" : k(g));
        }
        if (f.length >= 3) {
            double p = toBeat(distM, f[2], startKph);
            sb.append(" · Podium: ").append(p > Keys.MAX_KPH + 1e-6 ? "too fast" : k(p));
        }
        return sb.toString();
    }

    /** before a challenge segment: "To pass: hold 15.1 km/h (3:59/km)" (cover leftM in secs) */
    public static String preTarget(double leftM, double secs, double startKph) {
        double v = roundUp(rawNeed(leftM, secs, startKph));
        if (v <= 0) return "";
        if (v > Keys.MAX_KPH + 1e-6) return "To pass: faster than the belt (" + k(Keys.MAX_KPH) + " km/h max)";
        return "To pass: hold " + kphPace(v);
    }

    /**
     * Live, race / interval rep: tr = seconds into the segment, leftM = metres to the line, nowKph = the speed set
     * now. Targets the best place you can still reach within the belt's top speed.
     */
    public static Hint live(double[] finishes, double tr, double leftM, double nowKph) {
        Hint h = new Hint();
        if (leftM <= 0) { h.done = true; return h; }
        int n = finishes.length;
        for (int p = 1; p <= n; p++) {
            double F = finishes[p - 1];
            if (tr >= F - MARGIN_S) continue;               // that one has finished: that place is gone
            double raw = rawNeed(leftM, F - MARGIN_S - tr, nowKph);
            double need = roundUp(raw);
            if (need > Keys.MAX_KPH + 1e-6) continue;
            h.place = p; h.needKph = need; h.beatT = F;
            h.onPace = nowKph >= raw - 1e-9 && nowKph > 0.5;
            String what = p == 1 ? "win" : Race.ordinal(p);
            if (h.onPace) h.text = "On pace to " + (p == 1 ? "win" : "be " + what) + " · hold " + k(need);
            else if (p == 1) h.text = "Leader " + tenths(F) + " · set " + k(need) + " km/h to win";
            else h.text = (p == 2 ? "Win out of reach · " : "") + what + " needs " + k(need) + " km/h";
            return h;
        }
        h.place = 0;
        h.text = n == 0 ? "" : "No place in reach (belt max " + k(Keys.MAX_KPH) + ") · finish strong";
        return h;
    }

    /**
     * Live, challenge: cover leftM metres in secs seconds (TIME_UNDER: to the line by the target time; DIST_OVER /
     * HOLD over time: the metres still missing before the time is up).
     */
    public static Hint target(double leftM, double secs, double nowKph, String goal) {
        Hint h = new Hint();
        h.place = -1;
        if (leftM <= 0) { h.done = true; h.text = "Target made · keep going"; return h; }
        double raw = rawNeed(leftM, secs, nowKph), need = roundUp(raw);
        if (need > Keys.MAX_KPH + 1e-6) { h.text = goal + " out of reach (belt max " + k(Keys.MAX_KPH) + ")"; return h; }
        h.needKph = need;
        h.onPace = nowKph >= raw - 1e-9 && nowKph > 0.5;
        h.text = h.onPace ? "On pace for " + goal + " · hold " + k(need) : goal + " · set " + k(need) + " km/h";
        return h;
    }
}
