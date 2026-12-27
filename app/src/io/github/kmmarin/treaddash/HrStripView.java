package io.github.kmmarin.treaddash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import io.github.kmmarin.treaddash.core.Display;
import io.github.kmmarin.treaddash.core.Zones;

/**
 * 0.18: the strip on top of the track panel: the last few minutes of heart rate as a line scrolling left over the
 * runner's five zone bands (Apple colours), current bpm + zone at the right end. Dim "no heart rate" when none comes.
 */
final class HrStripView extends View {
    static final int SECS = 300;                        // 5 minutes of history
    /** zone colours Z1..Z5: the same palette as the HR zones donut and the Time in zones bars (Display.ZONE_COLORS) */
    static final int[] ZC = {Display.ZONE_COLORS[1], Display.ZONE_COLORS[2], Display.ZONE_COLORS[3], Display.ZONE_COLORS[4], Display.ZONE_COLORS[5]};
    private final int[] hist = new int[SECS];
    private int head, n;
    private long lastSec = -1;
    private int hr, wMax, allMax;
    private boolean fresh;
    private Zones zones = Zones.apple();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    HrStripView(Context c) { super(c); }

    /** called from the dashboard tick (~5 Hz): one sample per wall-clock second */
    /** wMax = this workout's max HR so far, allMax = the runner's recorded max (test / % of max mode; 0 = unknown) */
    void feed(int bpm, boolean hrFresh, Zones z, int wMax, int allMax) {
        this.wMax = wMax; this.allMax = allMax;
        if (z != null) zones = z;
        hr = hrFresh ? bpm : 0;
        fresh = hrFresh && bpm > 0;
        long sec = System.currentTimeMillis() / 1000;
        if (sec != lastSec) {
            lastSec = sec;
            hist[head] = hr;
            head = (head + 1) % SECS;
            if (n < SECS) n++;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0A0F14);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, 14, 14, p);
        float pad = 6, labelW = Math.min(w * 0.3f, h * 1.9f);
        float gx = pad, gy = pad, gw = w - labelW - 2 * pad, gh = h - 2 * pad;
        // bpm range: a little around zones 1..5 and the data
        int lo = zones.cut[0] - 25, hi = Math.max(zones.cut[3] + 15, Math.max(wMax, allMax) + 5);
        for (int i = 0; i < n; i++) {
            int v = hist[(head - 1 - i + SECS * 2) % SECS];
            if (v > 0) { lo = Math.min(lo, v - 5); hi = Math.max(hi, v + 5); }
        }
        // zone bands: bright (50 % over the panel), the current zone's band near full colour
        int curZone = fresh ? zones.zone(hr) : 0;
        int[] edges = {lo, zones.cut[0], zones.cut[1], zones.cut[2], zones.cut[3], hi};
        for (int z = 0; z < 5; z++) {
            float y0 = y(Math.min(hi, edges[z + 1]), lo, hi, gy, gh), y1 = y(Math.max(lo, edges[z]), lo, hi, gy, gh);
            if (y1 <= y0) continue;
            p.setColor((ZC[z] & 0x00FFFFFF) | (z + 1 == curZone ? 0xE0000000 : 0x80000000));
            c.drawRect(gx, y0, gx + gw, y1, p);
        }
        // LT1 = top of Z2 (aerobic threshold), LT2 = top of Z4 (lactate threshold). The zones carry no separate
        // threshold HR, so LT2 is labelled "LT2 · threshold" instead of inventing a third number.
        int[] lt = {zones.cut[1], zones.cut[3]};
        String[] ln = {"LT1 " + zones.cut[1], "LT2 · threshold " + zones.cut[3]};
        p.setPathEffect(new android.graphics.DashPathEffect(new float[]{10, 7}, 0));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        float ts = Math.max(12, Math.min(h * 0.13f, 18));
        for (int i = 0; i < 2; i++) {
            float ly = y(lt[i] + 0.5, lo, hi, gy, gh);
            p.setColor(0xDDFFFFFF);
            c.drawLine(gx, ly, gx + gw, ly, p);
        }
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Ui.BOLD);
        p.setTextSize(ts);
        for (int i = 0; i < 2; i++) {
            float ly = y(lt[i] + 0.5, lo, hi, gy, gh);
            float tw = p.measureText(ln[i]);
            r.set(gx + 2, ly - ts - 3, gx + tw + 12, ly - 2);
            p.setColor(0xCC05080B);
            c.drawRoundRect(r, 4, 4, p);
            p.setColor(0xFFFFFFFF);
            c.drawText(ln[i], gx + 7, ly - 6, p);
        }
        // max HR: this workout's (bright) and the runner's recorded max (subtle) when it differs
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        if (allMax > 0 && allMax != wMax) {
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{4, 6}, 0));
            p.setColor(0x99FFFFFF);
            float ay = y(allMax + 0.5, lo, hi, gy, gh);
            c.drawLine(gx, ay, gx + gw, ay, p);
            p.setPathEffect(null);
            label(c, "All-time max " + allMax, gx + gw * 0.42f, ay, ts, 0xFFCFD8DC);
        }
        if (wMax > 0) {
            p.setColor(0xFFFF6B6B);
            p.setStyle(Paint.Style.STROKE);
            float my = y(wMax + 0.5, lo, hi, gy, gh);
            c.drawLine(gx, my, gx + gw, my, p);
            label(c, "Max " + wMax, gx + gw * 0.42f, my, ts, 0xFFFF8A80);
        }
        p.setStyle(Paint.Style.FILL);
        // trace (oldest left, newest at the right edge)
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(3, h * 0.03f));
        p.setStrokeJoin(Paint.Join.ROUND);
        path.reset();
        boolean pen = false;
        for (int i = n - 1; i >= 0; i--) {
            int v = hist[(head - 1 - i + SECS * 2) % SECS];
            float x = gx + gw - (float) i / (SECS - 1) * gw;
            if (v <= 0) { pen = false; continue; }
            float yy = y(v, lo, hi, gy, gh);
            if (!pen) { path.moveTo(x, yy); pen = true; } else path.lineTo(x, yy);
        }
        float lw0 = p.getStrokeWidth();
        p.setStrokeWidth(lw0 + 4);
        p.setColor(0xFF05080B);                  // dark outline: the white line reads on any band
        c.drawPath(path, p);
        p.setStrokeWidth(lw0);
        p.setColor(0xFFFFFFFF);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        // where this workout's max happened, if it is in the window
        if (wMax > 0) {
            for (int i = 0; i < n; i++) {
                int v = hist[(head - 1 - i + SECS * 2) % SECS];
                if (v != wMax) continue;
                float x = gx + gw - (float) i / (SECS - 1) * gw, yy = y(v, lo, hi, gy, gh);
                p.setColor(0xFF05080B);
                c.drawCircle(x, yy, 7, p);
                p.setColor(0xFFFF6B6B);
                c.drawCircle(x, yy, 5, p);
                p.setTypeface(Ui.BOLD);
                p.setTextSize(ts);
                p.setTextAlign(Paint.Align.CENTER);
                c.drawText(String.valueOf(v), x, yy - 9, p);
                p.setTextAlign(Paint.Align.LEFT);
                break;
            }
        }
        int zone = zones.zone(hr);
        if (fresh) {
            float rr = Math.max(6, h * 0.055f), cy0 = y(hr, lo, hi, gy, gh);
            p.setColor(0xFF05080B);
            c.drawCircle(gx + gw, cy0, rr + 3, p);
            p.setColor(0xFFFFFFFF);
            c.drawCircle(gx + gw, cy0, rr, p);
        }
        // label: bpm big + zone
        float lx = gx + gw + pad * 2, lw = labelW - pad;
        p.setTypeface(Ui.BOLD);
        String big = fresh ? String.valueOf(hr) : "--";
        float size = Math.min(h * 0.55f, lw * 0.5f);
        p.setTextSize(size);
        p.setColor(fresh ? ZC[zone - 1] : Display.DIM);
        c.drawText(big, lx, pad + size * 0.92f, p);
        float bw = p.measureText(big);
        p.setTypeface(Ui.MEDIUM);
        p.setTextSize(size * 0.32f);
        p.setColor(Display.GREY);
        c.drawText("bpm", lx + bw + 6, pad + size * 0.92f, p);
        String sub = fresh ? "Z" + zone + " · " + Zones.NAMES[zone] : "no heart rate";
        float ss = Math.min(h * 0.22f, size * 0.42f);
        p.setTextSize(ss);
        while (p.measureText(sub) > lw && ss > 10) { ss -= 1; p.setTextSize(ss); }
        p.setColor(fresh ? Display.WHITE : Display.DIM);
        c.drawText(sub, lx, h - pad - ss * 0.35f, p);
        if (n == 0 || !fresh && allZero()) {
            p.setTextSize(Math.min(h * 0.2f, 26));
            p.setColor(Display.DIM);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText("no heart rate: wear the strap to see your flow", gx + gw / 2, gy + gh / 2 + 8, p);
            p.setTextAlign(Paint.Align.LEFT);
        }
    }

    /** a small label with a dark pill behind it, bottom-left at (x, lineY) */
    private void label(Canvas c, String s, float x, float lineY, float ts, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Ui.BOLD);
        p.setTextSize(ts);
        float tw = p.measureText(s);
        r.set(x, lineY - ts - 3, x + tw + 10, lineY - 2);
        p.setColor(0xCC05080B);
        c.drawRoundRect(r, 4, 4, p);
        p.setColor(color);
        c.drawText(s, x + 5, lineY - 6, p);
    }

    private boolean allZero() {
        for (int i = 0; i < n; i++) if (hist[i] > 0) return false;
        return true;
    }

    private static float y(double bpm, int lo, int hi, float gy, float gh) {
        return (float) (gy + gh - (bpm - lo) / (double) (hi - lo) * gh);
    }
}
