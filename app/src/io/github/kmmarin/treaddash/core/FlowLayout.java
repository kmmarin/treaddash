package io.github.kmmarin.treaddash.core;

/**
 * Layout of HR Flow inside the track panel (made for small panels, not a scaled-down full screen): the scrolling
 * channel on the left, a slim overlay column on the right (HR big, target +-, combo, % inside, stars) and the
 * coaching line along the bottom. Shared by the renderer and the tests. No Android imports.
 */
public final class FlowLayout {
    private FlowLayout() {}

    public int[] channel, overlay, coach;      // {x, y, w, h}
    public float hrSize, lineSize, coachSize;  // text sizes (px)
    public int rows = 4;                       // overlay rows under the HR: target, combo, % inside, stars

    public static FlowLayout of(int w, int h) {
        FlowLayout f = new FlowLayout();
        int g = 8;
        int ch = Math.round(Math.max(24, Math.min(h * 0.14f, 42)));
        int ow = Math.round(Math.max(150, Math.min(w * 0.27f, 280)));
        if (ow > w * 0.45f) ow = Math.round(w * 0.45f);
        int top = h - ch;
        f.coach = new int[]{0, top, w, ch};
        f.overlay = new int[]{w - ow, 0, ow, top - g};
        f.channel = new int[]{0, 0, w - ow - g, top - g};
        int oh = top - g;
        f.hrSize = Math.min(oh * 0.36f, ow * 0.42f);
        f.lineSize = Math.min((oh - f.hrSize * 1.1f) / f.rows * 0.78f, 30);
        f.coachSize = ch * 0.68f;
        return f;
    }
}
