package io.github.kmmarin.treaddash.core;

/**
 * Geometry shared by the tile renderer (TileView) and the layout tests: ring tiles put the ring on the left
 * (diameter ~85 % of the tile height) and their list/text beside it over the full remaining width.
 * No Android imports.
 */
public final class TileGeom {
    private TileGeom() {}

    /** padding of a tile of w x h */
    public static float pad(float w, float h) { return Math.max(8, Math.min(w, h) * 0.05f); }

    /**
     * {cx, cy, d, listX, listY, listW, listH, vertical}: ring + list in a w x h tile. Landscape: ring on the left
     * (~85 % of the height, at most maxW of the width), list beside it. Portrait / square (h > 0.95 w): ring on top, list below.
     */
    public static float[] ringSplit(float w, float h, float maxW) {
        float p = pad(w, h);
        if (h > w * 0.95f) {
            float d = Math.min(w - 2 * p, h * 0.55f);
            float ly = p + d + p * 0.6f;
            return new float[]{w / 2f, p + d / 2f, d, p, ly, w - 2 * p, Math.max(0, h - p - ly), 1};
        }
        float d = Math.min(h * 0.85f, Math.min(w * maxW, h - p));
        float cx = p + d / 2f, cy = h / 2f;
        float lx = p + d + p, ly = p;
        return new float[]{cx, cy, d, lx, ly, Math.max(0, w - p - lx), h - 2 * p, 0};
    }

    /** share of the tile covered by the ring's box + the list box (the content bounds) */
    public static float ringFill(float w, float h, float maxW) {
        float[] g = ringSplit(w, h, maxW);
        return (g[2] * g[2] + g[5] * g[6]) / (w * h);
    }
    /** ring tiles: max share of the width for the ring */
    public static final float HRZ_RING = 0.55f, PACE_RING = 0.55f, LAP_RING = 0.55f;

    /**
     * Content bounds of a value tile (label, big value, sub line) as TileView draws them: from the label's top to the
     * sub line's bottom, as wide as the widest of them (the value is sized to the band and to "8:88" + unit, i.e.
     * ~2.6 x its size; label/sub assumed ~60 % of the width). Returns that box's share of the tile.
     */
    public static float valueFill(float w, float h) {
        float p = pad(w, h);
        float ls = Math.min(h * 0.13f, 30), ss = Math.min(h * 0.12f, 28);
        float band = h - 2 * p - ls * 1.15f - ss * 1.15f;
        float aw = w - 2 * p;
        if (w > 2.2f * h) return aw * (h - 2 * p - ls * 1.15f) / (w * h) + aw * ls / (w * h);   // wide: value left, sub right
        float vs = Math.min(band * 1.1f, 240);
        float vw = Math.min(aw, vs * 2.6f);
        return Math.max(vw, 0.6f * aw) * (h - 2 * p) / (w * h);
    }}
