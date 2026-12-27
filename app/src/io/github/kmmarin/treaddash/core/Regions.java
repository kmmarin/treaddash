package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Full-screen layout driven by where an iPad sits over the screen (a calibratable rectangle; the app stores
 * it in SCREEN fractions, default x 0-0.58, y 0-0.69, and passes it here converted to fractions of the dashboard area):
 *   BEHIND    the iPad rectangle itself: low-priority tiles
 *   MAIN      the visible strip beside the iPad (full height): big stats on top, the track at the bottom
 *   INSIGHTS  every other visible band: under the iPad (short and wide: one dense row), the middle of the Main strip
 *             between stats and track, above the iPad and on its other side when there is room
 * Tiles go to regions by priority (Main: distance/time/pace/avg pace; Insights: HR, HR zone, last 1 km, split
 * variation, the three rings, speed; the rest behind), the user can move them. Each band lays its tiles out with
 * GridLayout (fill, no holes). Narrow windows (iFit split) use the flat grid instead. Also the prefs encodings.
 * No Android imports.
 */
public final class Regions {
    private Regions() {}

    public static final int MAIN = 0, INSIGHTS = 1, BEHIND = 2;
    public static final String[] NAMES = {"main", "insights", "behind"};
    public static final String[] LABELS = {"Main", "Insights", "Behind iPad"};
    /** Main strip: stats share of its height (top), track share (bottom); Insights take what is between */
    public static final float DEF_MAIN = 0.45f, DEF_TRACK = 0.54f, MIN_SPLIT = 0.15f, MAX_SPLIT = 0.85f;
    /** default iPad rectangle {x0, x1, y0, y1} */
    public static final float[] DEF_IPAD = {0f, 0.58f, 0f, 0.69f};
    /** narrower windows use the flat grid ("Grid (split-screen)") */
    public static final int MIN_REGION_WIDTH = 1500;
    /** layout defaults version: older saved layouts get the current defaults re-applied once */
    public static final int VERSION = 7;
    /** smallest band worth filling (px) */
    static final int MIN_BAND_H = 110, MIN_BAND_W = 260;

    /** priority order: Main first, then Insights, then the rest (behind) */
    public static final int[] PRIORITY = {Display.DIST_PACE, Display.TIME, Display.AVG_PACE, Display.SPEED,
            Display.HR, Display.HR_ZONE, Display.PB,
            Display.LAST_KM, Display.SPLIT_VAR, Display.HR_ZONES, Display.PACE_RING, Display.LAP_RING};
    /** the first MAIN_N priority tiles go to Main (the compact right column), the rest of the list to Insights */
    public static final int MAIN_N = 7;

    /** default region of each tile (by priority) */
    public static int defaultRegion(int id) {
        for (int i = 0; i < PRIORITY.length; i++) if (PRIORITY[i] == id) return i < MAIN_N ? MAIN : INSIGHTS;
        return BEHIND;
    }

    public static int[] defaults() {
        int[] r = new int[Display.COUNT];
        for (int i = 0; i < r.length; i++) r[i] = defaultRegion(i);
        return r;
    }

    /** default region-mode tile order: the priority list, then everyone else in the given (grid) order */
    public static int[] defaultOrder(int[] gridOrder) {
        int[] o = new int[Display.COUNT];
        boolean[] used = new boolean[Display.COUNT];
        int k = 0;
        for (int id : PRIORITY) { o[k++] = id; used[id] = true; }
        for (int id : gridOrder) if (id >= 0 && id < used.length && !used[id]) { o[k++] = id; used[id] = true; }
        for (int id = 0; id < used.length; id++) if (!used[id]) o[k++] = id;
        return o;
    }

    /** "0,0,1,2,..." from prefs; missing / bad / older (shorter) values get the default region */
    public static int[] parse(String s) {
        int[] r = defaults();
        if (s == null || s.length() == 0) return r;
        String[] p = s.split(",");
        for (int i = 0; i < p.length && i < r.length; i++) {
            try {
                int v = Integer.parseInt(p[i].trim());
                if (v >= MAIN && v <= BEHIND) r[i] = v;
            } catch (NumberFormatException ignored) { }
        }
        return r;
    }

    public static String encode(int[] r) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < r.length; i++) { if (i > 0) b.append(','); b.append(r[i]); }
        return b.toString();
    }

    /** a tile order "3,1,..." (every id once; missing ids appended, junk dropped); fallback when empty */
    public static int[] parseOrder(String s, int[] fallback) {
        if (s == null || s.length() == 0) return fallback.clone();
        List<Integer> l = new ArrayList<Integer>();
        for (String p : s.split(",")) {
            try {
                int v = Integer.parseInt(p.trim());
                if (v >= 0 && v < Display.COUNT && !l.contains(v)) l.add(v);
            } catch (NumberFormatException ignored) { }
        }
        for (int id : fallback) if (!l.contains(id)) l.add(id);
        int[] o = new int[Display.COUNT];
        for (int i = 0; i < o.length; i++) o[i] = l.get(i);
        return o;
    }

    /** default show/hide of the regions layout: the grid's choices without the separate Distance and Pace tiles
     *  (the "Distance · Pace" tile shows both) */
    public static boolean[] defaultShown(boolean[] grid) {
        boolean[] r = grid.clone();
        r[Display.DISTANCE] = false;
        r[Display.PACE] = false;
        return r;
    }

    /** regions show/hide "1101..." from prefs; missing = defaultShown(grid); older (shorter) values: the rest default */
    public static boolean[] parseShown(String s, boolean[] grid) {
        boolean[] r = defaultShown(grid);
        if (s == null) return r;
        for (int i = 0; i < s.length() && i < r.length; i++) r[i] = s.charAt(i) == '1';
        return r;
    }

    /** spans "1,2,..." (1 or 2 columns); missing = Display.span */
    public static int[] parseSpans(String s) {
        int[] r = new int[Display.COUNT];
        for (int i = 0; i < r.length; i++) r[i] = Display.span(i);
        if (s == null || s.length() == 0) return r;
        String[] p = s.split(",");
        for (int i = 0; i < p.length && i < r.length; i++) if ("1".equals(p[i].trim()) || "2".equals(p[i].trim())) r[i] = Integer.parseInt(p[i].trim());
        return r;
    }

    public static float clampSplit(float f, float def) {
        if (Float.isNaN(f) || f <= 0) return def;
        return Math.max(MIN_SPLIT, Math.min(MAX_SPLIT, f));
    }

    /** "main,track" dividers of the Main strip */
    public static String encodeSplits(float main, float track) { return String.format(Locale.US, "%.3f,%.3f", main, track); }

    public static float[] parseSplits(String s) {
        float[] f = {DEF_MAIN, DEF_TRACK};
        if (s != null) {
            String[] p = s.split(",");
            try { if (p.length > 0) f[0] = clampSplit(Float.parseFloat(p[0]), DEF_MAIN); } catch (NumberFormatException ignored) { }
            try { if (p.length > 1) f[1] = clampSplit(Float.parseFloat(p[1]), DEF_TRACK); } catch (NumberFormatException ignored) { }
        }
        if (f[0] + f[1] > 1.0f) { f[0] = DEF_MAIN; f[1] = DEF_TRACK; }
        return f;
    }

    /** iPad rectangle {x0, x1, y0, y1} fractions, sane (at least 15 % wide/high, inside 0..1) */
    public static float[] clampIpad(float[] r) {
        if (r == null || r.length != 4) return DEF_IPAD.clone();
        float x0 = clamp01(r[0]), x1 = clamp01(r[1]), y0 = clamp01(r[2]), y1 = clamp01(r[3]);
        if (x1 < x0) { float t = x0; x0 = x1; x1 = t; }
        if (y1 < y0) { float t = y0; y0 = y1; y1 = t; }
        if (x1 - x0 < 0.15f) x1 = Math.min(1, x0 + 0.15f);
        if (x1 - x0 < 0.15f) x0 = x1 - 0.15f;
        if (y1 - y0 < 0.15f) y1 = Math.min(1, y0 + 0.15f);
        if (y1 - y0 < 0.15f) y0 = y1 - 0.15f;
        // leave a visible strip for Main beside it
        if (x1 - x0 > 0.8f) { if ((x0 + x1) / 2 < 0.5f) x1 = x0 + 0.8f; else x0 = x1 - 0.8f; }
        return new float[]{x0, x1, y0, y1};
    }

    static float clamp01(float v) { return Float.isNaN(v) ? 0 : Math.max(0, Math.min(1, v)); }

    public static String encodeIpad(float[] r) { return String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f", r[0], r[1], r[2], r[3]); }

    public static float[] parseIpad(String s) {
        if (s == null || s.length() == 0) return DEF_IPAD.clone();
        String[] p = s.split(",");
        if (p.length != 4) return DEF_IPAD.clone();
        float[] r = new float[4];
        try { for (int i = 0; i < 4; i++) r[i] = Float.parseFloat(p[i]); } catch (NumberFormatException e) { return DEF_IPAD.clone(); }
        return clampIpad(r);
    }

    // ------------------------------------------------------------------ layout

    public static final class Result {
        public int[][] regionRect = new int[3][];   // MAIN stats, first INSIGHTS band, BEHIND (= iPad)
        public final List<int[]> insightBands = new ArrayList<int[]>();
        public int[] ipad;                          // iPad rect (px)
        public int[] track;                         // track panel rect (null when off)
        public int[] mainStrip;                     // the visible strip beside the iPad
        public int dividerMainY = -1, dividerTrackY = -1;   // Main strip dividers (px), -1 = none
        public int[] tileIds;                       // shown tiles in layout order
        public int[] tileRegion;
        public int[][] tiles;                       // rects, same order as tileIds
    }

    /**
     * order: region-mode tile order; shown/region/spans per tile id; ipad = {x0, x1, y0, y1} fractions; main/track =
     * shares of the Main strip's height. editing: empty regions keep their space so tiles can be dropped in.
     */
    public static Result layout(int[] order, boolean[] shown, int[] region, int[] spans, boolean track,
                                float[] ipad, float main, float trackShare, int w, int h, boolean editing) {
        int g = GridLayout.GAP;
        Result res = new Result();
        float[] ip = clampIpad(ipad);
        int X0 = Math.round(ip[0] * w), X1 = Math.round(ip[1] * w), Y0 = Math.round(ip[2] * h), Y1 = Math.round(ip[3] * h);
        res.ipad = new int[]{X0, Y0, X1 - X0, Y1 - Y0};
        boolean left = X0 + X1 < w;                       // iPad on the left half: Main strip on the right
        int mx = left ? X1 + g : 0, mw = left ? w - mx : X0 - g;
        res.mainStrip = new int[]{mx, 0, mw, h};
        List<List<Integer>> per = new ArrayList<List<Integer>>();
        for (int k = 0; k < 3; k++) per.add(new ArrayList<Integer>());
        for (int id : order) if (shown[id]) per.get(region[id]).add(id);
        boolean insEmpty = per.get(INSIGHTS).isEmpty() && !editing;
        // Main strip: stats, (insights band), track
        int statsH = Math.round((h - g) * main);
        int trackY = track ? h - Math.round(h * trackShare) : h;
        if (insEmpty || trackY - statsH - 2 * g < MIN_BAND_H) statsH = (track ? trackY - g : h);
        if (per.get(MAIN).isEmpty() && !editing) statsH = 0;
        res.regionRect[MAIN] = new int[]{mx, 0, mw, statsH};
        if (track) res.track = new int[]{mx, trackY, mw, h - trackY};
        res.dividerMainY = statsH > 0 && statsH < (track ? trackY - g : h) ? statsH + g / 2 : -1;
        res.dividerTrackY = track ? trackY - g / 2 : -1;
        res.regionRect[BEHIND] = res.ipad.clone();
        // insights bands, best first
        List<int[]> bands = new ArrayList<int[]>();
        if (h - Y1 - g >= MIN_BAND_H) bands.add(new int[]{X0, Y1 + g, X1 - X0, h - Y1 - g});           // under the iPad
        int bandTop = statsH > 0 ? statsH + g : 0, bandBot = track ? trackY - g : h;
        if (bandBot - bandTop >= MIN_BAND_H && statsH > 0) bands.add(new int[]{mx, bandTop, mw, bandBot - bandTop}); // middle of Main
        if (Y0 - g >= MIN_BAND_H) bands.add(new int[]{X0, 0, X1 - X0, Y0 - g});                        // above the iPad
        if (left && X0 - g >= MIN_BAND_W) bands.add(new int[]{0, 0, X0 - g, h});                         // other side
        if (!left && w - X1 - g >= MIN_BAND_W) bands.add(new int[]{X1 + g, 0, w - X1 - g, h});
        res.insightBands.addAll(bands);
        res.regionRect[INSIGHTS] = bands.isEmpty() ? new int[]{0, 0, 0, 0} : bands.get(0);
        // tiles
        List<Integer> ids = new ArrayList<Integer>(), regs = new ArrayList<Integer>();
        List<int[]> rects = new ArrayList<int[]>();
        place(per.get(BEHIND), BEHIND, res.regionRect[BEHIND], spans, ids, regs, rects);
        List<Integer> ins = per.get(INSIGHTS);
        if (bands.isEmpty()) {
            // no visible band (huge iPad): Main and Insights tiles share the Main stats area (one grid)
            List<Integer> both = new ArrayList<Integer>(per.get(MAIN));
            both.addAll(ins);
            int before = ids.size();
            place(both, MAIN, res.regionRect[MAIN], spans, ids, regs, rects);
            for (int i = before + per.get(MAIN).size(); i < regs.size(); i++) regs.set(i, INSIGHTS);
        } else {
            place(per.get(MAIN), MAIN, res.regionRect[MAIN], spans, ids, regs, rects);
            // split the tiles over the bands in priority order, by band area (in span units)
            long totalArea = 0;
            for (int[] b : bands) totalArea += (long) b[2] * b[3];
            int units = 0;
            for (int id : ins) units += spans[id];
            int k = 0;
            for (int bi = 0; bi < bands.size(); bi++) {
                int[] b = bands.get(bi);
                List<Integer> part = new ArrayList<Integer>();
                if (bi == bands.size() - 1) { while (k < ins.size()) part.add(ins.get(k++)); }
                else {
                    int want = Math.round(units * (float) ((double) b[2] * b[3] / totalArea));
                    int got = 0;
                    while (k < ins.size() && got < want) { got += spans[ins.get(k)]; part.add(ins.get(k++)); }
                }
                place(part, INSIGHTS, b, spans, ids, regs, rects);
            }
        }
        res.tileIds = new int[ids.size()];
        res.tileRegion = new int[ids.size()];
        res.tiles = new int[ids.size()][];
        for (int i = 0; i < ids.size(); i++) { res.tileIds[i] = ids.get(i); res.tileRegion[i] = regs.get(i); res.tiles[i] = rects.get(i); }
        return res;
    }

    private static void place(List<Integer> l, int region, int[] rr, int[] spans, List<Integer> ids, List<Integer> regs, List<int[]> rects) {
        if (l.isEmpty()) return;
        if (rr == null || rr[2] <= 0 || rr[3] <= 0) rr = new int[]{0, 0, 1, 1};
        int[] sp = new int[l.size()];
        for (int i = 0; i < sp.length; i++) sp[i] = spans[l.get(i)];
        GridLayout.Result gl = GridLayout.layout(sp, false, rr[2], rr[3]);
        for (int i = 0; i < sp.length; i++) {
            int[] t = gl.tiles[i];
            ids.add(l.get(i)); regs.add(region);
            rects.add(new int[]{rr[0] + t[0], rr[1] + t[1], t[2], t[3]});
        }
    }

    /** region under a point (editor drops), -1 = none */
    public static int regionAt(Result r, float x, float y) {
        if (in(r.ipad, x, y)) return BEHIND;
        if (in(r.regionRect[MAIN], x, y)) return MAIN;
        for (int[] b : r.insightBands) if (in(b, x, y)) return INSIGHTS;
        return -1;
    }

    static boolean in(int[] a, float x, float y) {
        return a != null && a[2] > 0 && a[3] > 0 && x >= a[0] && x < a[0] + a[2] && y >= a[1] && y < a[1] + a[3];
    }
}
