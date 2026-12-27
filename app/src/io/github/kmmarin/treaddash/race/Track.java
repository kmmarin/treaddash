package io.github.kmmarin.treaddash.race;

/**
 * A standard 400 m athletics oval: two 84.39 m straights and two bends of radius 36.80 m (lane 1 measured 0.30 m
 * from the kerb), lanes 1.22 m wide. Track position s (m along lane 1) starts at the finish line, at the end of the
 * home straight, and runs anticlockwise. A race of D metres starts (400 - D mod 400) m into the lap, so every race
 * ends on the finish line. Coordinates: metres, origin at the infield centre, x right, y down (screen),
 * home straight at the bottom. No Android imports.
 */
public final class Track {
    private Track() {}

    public static final double LAP = 400, STRAIGHT = 84.39, R = 36.80, LANE_W = 1.22, LANES = 8;

    /** lane-1 perimeter (should be 400.0) */
    public static double perimeter() { return 2 * STRAIGHT + 2 * Math.PI * R; }

    /** track position (0..400) where a race of distM starts */
    public static double startOffset(double distM) {
        double r = distM % LAP;
        return r < 1e-9 ? 0 : LAP - r;
    }

    /** track position of a runner distM into a race of raceM */
    public static double pos(double distM, double raceM) {
        double s = (startOffset(raceM) + distM) % LAP;
        return s < 0 ? s + LAP : s;
    }

    /** laps still to start, counting the current one (bell lap = 1) */
    public static int lapsToGo(double distM, double raceM) {
        double left = raceM - distM;
        return left <= 0 ? 0 : (int) Math.ceil(left / LAP - 1e-9);
    }

    /**
     * x, y (m) of track position s in lane (1..8, fractional allowed: lane centre = lane - 0.5 widths out).
     * Distances are along lane 1; outer lanes are drawn at the same angle (a game, not a stagger chart).
     */
    public static void xy(double s, double lane, double[] out) {
        double per = perimeter();
        s = ((s % LAP) + LAP) % LAP * (per / LAP);      // 400 m maps onto the drawn lane-1 line (399.999 m)
        double r = R - 0.30 + (lane - 0.5) * LANE_W;      // radius of this lane's centre line
        double half = STRAIGHT / 2, bend = Math.PI * R;
        // s = 0: finish line at the right end of the home (bottom) straight; anticlockwise on screen = right, up
        if (s < bend) {                                     // right bend, bottom -> top
            double a = s / R;                               // 0..pi
            out[0] = half + r * Math.sin(a);
            out[1] = r * Math.cos(a);
        } else if (s < bend + STRAIGHT) {                   // back straight, right -> left (top)
            out[0] = half - (s - bend);
            out[1] = -r;
        } else if (s < 2 * bend + STRAIGHT) {               // left bend, top -> bottom
            double a = (s - bend - STRAIGHT) / R;
            out[0] = -half - r * Math.sin(a);
            out[1] = -r * Math.cos(a);
        } else {                                            // home straight, left -> right (bottom)
            out[0] = -half + (s - 2 * bend - STRAIGHT);
            out[1] = r;
        }
    }
}
