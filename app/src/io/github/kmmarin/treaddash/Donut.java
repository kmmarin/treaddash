package io.github.kmmarin.treaddash;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/** Shared ring renderer (HR zones, km pace ring, 400 m lap ring): segments with gaps + rounded ends on a faint track. */
final class Donut {
    static final int TRACK = 0xFF262A2F;

    static final class Seg {
        final float from, sweep;   // fractions of the circle, clockwise from the top
        final int color;
        boolean dim;               // partial / in progress: drawn faded with an outline
        boolean highlight;         // green accent ring outside (best km)
        Seg(float from, float sweep, int color) { this.from = from; this.sweep = sweep; this.color = color; }
    }

    final List<Seg> segs = new ArrayList<Seg>();
    float gapDeg = 3;
    boolean round = true;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    Seg add(float from, float sweep, int color) { Seg s = new Seg(from, sweep, color); segs.add(s); return s; }

    void draw(Canvas c, float cx, float cy, float radius, float stroke) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(stroke);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setColor(TRACK);
        r.set(cx - radius, cy - radius, cx + radius, cy + radius);
        c.drawCircle(cx, cy, radius, p);
        float capDeg = round ? (float) Math.toDegrees(stroke / 2f / radius) : 0;
        for (Seg s : segs) {
            float span = s.sweep * 360f;
            if (span <= 0) continue;
            float gap = s.sweep >= 0.999f ? 0 : Math.min(gapDeg, span * 0.3f);
            float cap = Math.min(capDeg, Math.max(0, (span - gap) * 0.25f));
            float start = -90f + s.from * 360f + gap / 2f + cap;
            float sw = Math.max(0.5f, span - gap - 2 * cap);
            p.setStrokeCap(cap > 0.2f ? Paint.Cap.ROUND : Paint.Cap.BUTT);
            if (s.highlight) {
                p.setStrokeWidth(Math.max(3, stroke * 0.18f));
                p.setColor(0xFF4CD964);
                float rr = radius + stroke / 2f + Math.max(4, stroke * 0.22f);
                c.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr), start, sw, false, p);
                p.setStrokeWidth(stroke);
            }
            if (s.dim) {
                p.setColor((s.color & 0x00FFFFFF) | 0x66000000);
                c.drawArc(r, start, sw, false, p);
            } else {
                p.setColor(s.color);
                c.drawArc(r, start, sw, false, p);
            }
        }
        p.setStrokeCap(Paint.Cap.BUTT);
    }
}
