package io.github.kmmarin.treaddash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import io.github.kmmarin.treaddash.core.Display;
import io.github.kmmarin.treaddash.core.TrackState;
import io.github.kmmarin.treaddash.race.Track;

/**
 * Top-down 400 m oval (geometry from the TreadRace core): your dot with a trail, the last-lap ghost, other runners,
 * the workout step's end mark, and the infield text (lap / workout step / race standings). Positions are moved on
 * between the 5 Hz updates with each runner's speed so the dots glide.
 */
final class TrackView extends View {
    static final int YOU = 0xFF29E6FF;
    private TrackState ts = new TrackState();
    /** 0.18: a big button sits in the infield (Pick race / Pick workout): skip the infield text */
    boolean noInfield;
    private long setNs;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final double[] xy = new double[2];
    private float sc, sx, sy, cx, cy;     // sx/sy: the oval is stretched to fill the panel (0.13); sc = min for sizes

    TrackView(Context c) { super(c); }

    void set(TrackState t) { ts = t; setNs = System.nanoTime(); invalidate(); }

    private void pt(double s, double lane) {
        Track.xy(s, lane, xy);
        xy[0] = cx + xy[0] * sx;
        xy[1] = cy + xy[1] * sy;
    }

    private static double wrap(double s) { s %= 400; return s < 0 ? s + 400 : s; }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0A0F14);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, 16, 16, p);
        float half = (float) (Track.STRAIGHT / 2), kerb = (float) (Track.R - 0.3);
        float outer = (float) (kerb + Track.LANES * Track.LANE_W);
        float pad = Math.max(8, Math.min(w, h) * 0.03f);
        // true track geometry, UNIFORM scale (bends stay semicircles), centred with even margins
        io.github.kmmarin.treaddash.core.TrackFit fit = io.github.kmmarin.treaddash.core.TrackFit.of(w, h, 6);
        sc = sx = sy = fit.scale;
        cx = fit.cx; cy = fit.cy;
        // track: apron, lanes, infield
        stadium(c, half, outer + (float) io.github.kmmarin.treaddash.core.TrackFit.APRON, 0xFF1B2128);
        stadium(c, half, outer, 0xFF6A2B22);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(0.6f, sc * 0.04f));       // thin, subtle lane lines
        p.setColor(0x26FFFFFF);
        for (int l = 1; l < Track.LANES; l++) strokeStadium(c, half, kerb + l * (float) Track.LANE_W);
        p.setStyle(Paint.Style.FILL);
        stadium(c, half, kerb, 0xFF0E2A1D);
        // finish line
        line(c, 0, 0xFFFFFFFF, Math.max(2, sc * 0.5f));
        double dt = Math.min(0.6, (System.nanoTime() - setNs) / 1e9);
        boolean anim = false;
        // workout step end
        if (ts.markPos >= 0) line(c, ts.markPos, Display.YELLOW, Math.max(3, sc * 0.7f));
        // others (race)
        int lane = 2;
        for (TrackState.Dot d : ts.others) {
            double s = d.pos + (d.kph > 0 ? d.kph / 3.6 * dt : 0);
            if (d.kph > 0) anim = true;
            dot(c, wrap(s), d.ghost ? 1.5 : lane, d.color, d.ghost, Math.max(5, sc * 1.6f));
            lane = lane >= 8 ? 2 : lane + 1;
        }
        if (ts.ghostPos >= 0) dot(c, ts.ghostPos, 1.5, 0xFFB0BEC5, true, Math.max(5, sc * 1.5f));
        // you + trail
        if (ts.pos >= 0) {
            double s = ts.pos + (ts.moving ? ts.kph / 3.6 * dt : 0);
            if (ts.moving) anim = true;
            float dr = Math.max(6, sc * 1.9f);
            for (int k = 30; k > 0; k -= 2) {
                pt(wrap(s - k), 1.0);
                p.setColor((YOU & 0x00FFFFFF) | ((int) (150 * (1 - k / 32f)) << 24));
                c.drawCircle((float) xy[0], (float) xy[1], dr * 0.45f, p);
            }
            dot(c, wrap(s), 1.0, YOU, false, dr);
        }
        if (!noInfield) infield(c, half, kerb);
        if (anim) postInvalidateDelayed(40);
    }

    private void stadium(Canvas c, float half, float rad, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        r.set(cx + (-half - rad) * sx, cy - rad * sy, cx + (half + rad) * sx, cy + rad * sy);
        c.drawRoundRect(r, rad * sx, rad * sy, p);
    }

    private void strokeStadium(Canvas c, float half, float rad) {
        r.set(cx + (-half - rad) * sx, cy - rad * sy, cx + (half + rad) * sx, cy + rad * sy);
        c.drawRoundRect(r, rad * sx, rad * sy, p);
    }

    private void line(Canvas c, double s, int color, float width) {
        pt(s, 0.5);
        float x1 = (float) xy[0], y1 = (float) xy[1];
        pt(s, Track.LANES + 0.5);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(color);
        c.drawLine(x1, y1, (float) xy[0], (float) xy[1], p);
        p.setStyle(Paint.Style.FILL);
    }

    private void dot(Canvas c, double s, double lane, int color, boolean hollow, float rad) {
        pt(s, lane);
        if (hollow) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2, rad * 0.35f));
        } else p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawCircle((float) xy[0], (float) xy[1], rad, p);
        if (!hollow) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1.5f, rad * 0.2f));
            p.setColor(0xFF000000);
            c.drawCircle((float) xy[0], (float) xy[1], rad, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    /** title + lines (+ progress bar) centred in the infield */
    private void infield(Canvas c, float half, float kerb) {
        float iw = (2 * half + kerb * 1.2f) * sx, ih = kerb * 1.55f * sy;
        float x0 = cx - iw / 2, y0 = cy - ih / 2;
        int n = ts.lines.size();
        boolean bar = ts.progress >= 0;
        float units = 1.5f + n + (bar ? 0.6f : 0);
        float lh = Math.min(ih / units, sc * 7.5f);   // infield text in proportion to the track
        float y = y0 + (ih - lh * units) / 2f;
        p.setTextAlign(Paint.Align.CENTER);
        float ts1 = fit(ts.title, iw, lh * 1.12f, Ui.BOLD);
        p.setTypeface(Ui.BOLD);
        p.setTextSize(ts1);
        p.setColor(Display.WHITE);
        y += lh * 1.3f;
        c.drawText(ts.title, cx, y - lh * 0.15f, p);
        y += lh * 0.2f;
        for (int i = 0; i < n; i++) {
            String s = ts.lines.get(i);
            boolean big = i == 0 && TrackState.RUN.equals(ts.mode) && ts.lapProj > 0;
            android.graphics.Typeface tf = i == 0 ? Ui.BOLD : Ui.MEDIUM;
            float size = fit(s, iw, lh * (big ? 1.0f : 0.82f), tf);
            p.setTypeface(tf);
            p.setTextSize(size);
            p.setColor(ts.colors.get(i));
            y += lh;
            c.drawText(s, cx, y - lh * 0.2f, p);
            if (i == 0 && bar) {
                float bh = Math.max(4, lh * 0.22f), bw = iw * 0.8f;
                r.set(cx - bw / 2, y + lh * 0.1f, cx + bw / 2, y + lh * 0.1f + bh);
                p.setColor(0xFF2A2E33);
                c.drawRoundRect(r, bh / 2, bh / 2, p);
                r.right = r.left + (float) (bw * Math.max(0.02, Math.min(1, ts.progress)));
                p.setColor(Ui.ACCENT);
                c.drawRoundRect(r, bh / 2, bh / 2, p);
                y += lh * 0.6f;
            }
        }
        p.setTextAlign(Paint.Align.LEFT);
    }

    private float fit(String s, float maxW, float maxH, android.graphics.Typeface tf) {
        p.setTypeface(tf);
        return Ui.fit(p, s, maxW, maxH * 0.8f, 200);
    }
}
