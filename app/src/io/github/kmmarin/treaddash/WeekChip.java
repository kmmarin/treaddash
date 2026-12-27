package io.github.kmmarin.treaddash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Header chip right of the Fan chip: "This week" / "20.0 km" and 5 small bars for the 5 weeks before it
 * (oldest left, last week right) with their whole km under them. Monday-Sunday local weeks, totals from
 * core/WeekTotals (same rule as the phone dash).
 */
final class WeekChip extends View {
    static final int BAR = 0xFFFC5200, BAR_DIM = 0xFF6B3A22;      // the dash's weekly-distance orange

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private double[] km = new double[6];                           // [0] this week, [1..5] the weeks before
    private String key = "";

    WeekChip(Context c) {
        super(c);
        bg.setColor(Ui.PANEL2);
        p.setTypeface(Ui.MEDIUM);
    }

    /** km[0] = this week, km[1..5] = the 5 weeks before; redraws only when a shown number changes */
    void set(double[] w) {
        if (w == null || w.length < 6) return;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++) b.append(i == 0 ? io.github.kmmarin.treaddash.core.WeekTotals.km1(w[0]) : String.valueOf(Math.round(w[i]))).append('|');
        if (b.toString().equals(key)) return;
        key = b.toString();
        km = w.clone();
        setContentDescription("This week " + io.github.kmmarin.treaddash.core.WeekTotals.km1(w[0]) + " km; weeks before: "
                + io.github.kmmarin.treaddash.core.WeekTotals.pastText(w, 1, 5));
        invalidate();
    }

    float textW(String s, float size, android.graphics.Typeface tf) { p.setTextSize(size); p.setTypeface(tf); return p.measureText(s); }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int h = MeasureSpec.getSize(hSpec);
        if (h <= 0) h = 72;
        float left = Math.max(textW("This week", h * 0.27f, Ui.REGULAR), textW("188.8 km", h * 0.42f, Ui.BOLD));
        float bars = 5 * barW(h) + 4 * gap(h);
        setMeasuredDimension(resolveSize((int) (pad(h) * 2 + left + h * 0.30f + bars), wSpec), h);
    }

    static float pad(int h) { return h * 0.22f; }
    static float barW(int h) { return h * 0.50f; }
    static float gap(int h) { return h * 0.12f; }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        r.set(0, 0, w, h);
        c.drawRoundRect(r, 14, 14, bg);
        float x = pad(h);
        // "This week" over "20.0 km"
        p.setTypeface(Ui.REGULAR); p.setTextSize(h * 0.27f); p.setColor(Ui.MUTED); p.setTextAlign(Paint.Align.LEFT);
        c.drawText("This week", x, h * 0.38f, p);
        p.setTypeface(Ui.BOLD); p.setTextSize(h * 0.42f); p.setColor(Ui.TEXT);
        String v = io.github.kmmarin.treaddash.core.WeekTotals.km1(km[0]);
        c.drawText(v, x, h * 0.84f, p);
        float vw = p.measureText(v);
        p.setTypeface(Ui.REGULAR); p.setTextSize(h * 0.27f); p.setColor(Ui.MUTED);
        c.drawText(" km", x + vw, h * 0.84f, p);
        // 5 bars, oldest left; numbers under them
        float bw = barW(h), g = gap(h), bx = w - pad(h) - 5 * bw - 4 * g;
        float top = h * 0.12f, base = h * 0.60f;
        double mx = 1;
        for (int i = 0; i <= 5; i++) mx = Math.max(mx, km[i]);
        p.setTypeface(Ui.MEDIUM); p.setTextSize(h * 0.25f); p.setTextAlign(Paint.Align.CENTER);
        for (int k = 0; k < 5; k++) {
            int i = 5 - k;                                          // k = 0 is 5 weeks ago
            float x0 = bx + k * (bw + g);
            float bh = (float) (km[i] / mx) * (base - top);
            p.setColor(km[i] > 0 ? BAR : BAR_DIM);
            r.set(x0, base - Math.max(2, bh), x0 + bw, base);
            c.drawRoundRect(r, 3, 3, p);
            p.setColor(Ui.MUTED);
            c.drawText(String.valueOf(Math.round(km[i])), x0 + bw / 2, h * 0.90f, p);
        }
        p.setTextAlign(Paint.Align.LEFT);
    }
}
