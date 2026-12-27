package io.github.kmmarin.treaddash.core;

/**
 * Fits the real 400 m athletics oval into a panel with UNIFORM scaling (never x and y separately): straights 84.39 m,
 * kerb radius 36.5 m, 8 lanes of 1.22 m, so infield + lanes are 176.9 x 92.5 m (~1.91:1). The bends stay true
 * semicircles; leftover space is split evenly. No Android imports.
 */
public final class TrackFit {
    public static final double STRAIGHT = 84.39, KERB = 36.5, LANE_W = 1.22, LANES = 8, APRON = 0.8;
    public static final double OUTER = KERB + LANES * LANE_W;                       // 46.26 m
    public static final double WIDTH = STRAIGHT + 2 * (OUTER + APRON), HEIGHT = 2 * (OUTER + APRON);

    public final float scale, cx, cy;      // px per metre, centre (px)

    private TrackFit(float scale, float cx, float cy) { this.scale = scale; this.cx = cx; this.cy = cy; }

    public static TrackFit of(float w, float h, float margin) {
        float s = (float) Math.min((w - 2 * margin) / WIDTH, (h - 2 * margin) / HEIGHT);
        return new TrackFit(Math.max(0.01f, s), w / 2f, h / 2f);
    }

    /** outer edge of the lanes in px: {left, top, right, bottom, cornerRadiusX, cornerRadiusY} */
    public float[] outerRect() {
        float half = (float) (STRAIGHT / 2), r = (float) OUTER;
        return new float[]{cx - (half + r) * scale, cy - r * scale, cx + (half + r) * scale, cy + r * scale, r * scale, r * scale};
    }
}
