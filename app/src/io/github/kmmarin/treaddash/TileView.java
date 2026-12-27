package io.github.kmmarin.treaddash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Outline;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewOutlineProvider;

import io.github.kmmarin.treaddash.core.Display;

/** One stat tile: label on top, a big auto-fitted value (+ unit), a small line at the bottom. */
final class TileView extends View {
    private Display.Tile t = new Display.Tile();
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean lifted;
    int span = 1;                       // grid columns (Main: user spans, default Display.span)
    int id = -1;                        // Display tile id
    boolean editing;                    // layout editor: hide / resize badges
    static final int BADGE = 64;        // badge hit size (px)
    private final Donut donut = new Donut();
    private final Paint hatch = new Paint(Paint.ANTI_ALIAS_FLAG);

    TileView(Context c) {
        super(c);
        bg.setColor(Ui.PANEL);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(5);
        ring.setColor(Ui.ACCENT);
        // rounded outline so the lifted tile casts a shadow while dragged
        setOutlineProvider(new ViewOutlineProvider() {
            public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 16); }
        });
    }

    /** picked up by a long-press: lighter panel + accent ring */
    void setLifted(boolean on) {
        if (lifted == on) return;
        lifted = on;
        bg.setColor(on ? Ui.PANEL2 : Ui.PANEL);
        invalidate();
    }

    void set(Display.Tile nt) {
        Display.Tile o = t;
        t = nt;
        if (o == null || !same(o, nt)) invalidate();
    }

    private static boolean same(Display.Tile a, Display.Tile b) {
        if (b.id >= Display.SPLIT_VAR) return false;      // charts: redraw every tick (cheap)
        return a.value.equals(b.value) && a.label.equals(b.label) && a.sub.equals(b.sub) && a.unit.equals(b.unit)
                && a.color == b.color && (a.lines == null ? b.lines == null : b.lines != null && a.lines.equals(b.lines))
                && (a.lineColors == null ? b.lineColors == null : a.lineColors.equals(b.lineColors))
                && (a.extra == null ? b.extra == null : a.extra.equals(b.extra))
                && java.util.Arrays.equals(a.zoneSec, b.zoneSec);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        r.set(0, 0, w, h);
        c.drawRoundRect(r, 16, 16, bg);
        if (lifted) { r.set(2.5f, 2.5f, w - 2.5f, h - 2.5f); c.drawRoundRect(r, 15, 15, ring); }
        if (editing) {
            drawContent(c, w, h);
            badge(c, w - BADGE + 6, 6, "✕", 0xFF5A1E1E);
            badge(c, w - BADGE + 6, h - BADGE + 6, span == 2 ? "⇤" : "⇥", 0xFF0D3B52);
            return;
        }
        drawContent(c, w, h);
    }

    private void badge(Canvas c, float x, float y, String s, int color) {
        p.setColor(color);
        r.set(x, y, x + BADGE - 12, y + BADGE - 12);
        c.drawRoundRect(r, 12, 12, p);
        p.setColor(Display.WHITE);
        p.setTypeface(Ui.BOLD);
        p.setTextSize((BADGE - 12) * 0.62f);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(s, x + (BADGE - 12) / 2f, y + (BADGE - 12) * 0.72f, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    /** 0.18 fitness tile: label, "CTL · ATL" big, form line, and a 6-week sparkline (CTL cyan, ATL orange) */
    private void fitnessTile(Canvas c, float w, float h) {
        float pad = io.github.kmmarin.treaddash.core.TileGeom.pad(w, h);
        float ls = Math.min(h * 0.13f, 28);
        text(c, t.label, pad, pad + ls * 0.85f, ls, Display.GREY, Ui.MEDIUM, Paint.Align.LEFT);
        float vs = fitW(t.value + "  " + t.unit, Math.min(h * 0.3f, 72), w - 2 * pad, Ui.BOLD);
        float y = pad + ls * 1.2f + vs * 0.95f;
        text(c, t.value, pad, y, vs, Display.WHITE, Ui.BOLD, Paint.Align.LEFT);
        p.setTypeface(Ui.BOLD); p.setTextSize(vs);
        float vw = p.measureText(t.value);
        text(c, t.unit, pad + vw + 12, y, vs * 0.35f, Display.GREY, Ui.MEDIUM, Paint.Align.LEFT);
        float ss = fitW(t.sub, Math.min(h * 0.14f, 28), w - 2 * pad, Ui.BOLD);
        y += ss * 1.3f;
        text(c, t.sub, pad, y, ss, t.color, Ui.BOLD, Paint.Align.LEFT);
        // sparkline
        float sy0 = y + ss * 0.5f, sy1 = h - pad, sx0 = pad, sx1 = w - pad;
        if (sy1 - sy0 < 12 || t.sparkA.length < 2) return;
        double hi = 1;
        for (int i = 0; i < t.sparkA.length; i++) hi = Math.max(hi, Math.max(t.sparkA[i], t.sparkB[i]));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3);
        for (int k = 0; k < 2; k++) {
            double[] a = k == 0 ? t.sparkB : t.sparkA;
            android.graphics.Path path = new android.graphics.Path();
            for (int i = 0; i < a.length; i++) {
                float x = sx0 + (sx1 - sx0) * i / (a.length - 1), yy = (float) (sy1 - (sy1 - sy0) * a[i] / hi);
                if (i == 0) path.moveTo(x, yy); else path.lineTo(x, yy);
            }
            p.setColor(k == 0 ? Display.ORANGE : Display.BLUE);
            c.drawPath(path, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private void drawContent(Canvas c, float w, float h) {
        // ring charts: ring on the left (~85 % of the height), title + list beside it (0.8 dense layout)
        if (t.id == Display.HR_ZONES && t.zoneSec != null) { ringHrZones(c, w, h); return; }
        if (t.id == Display.PACE_RING && t.splits != null && (t.splits.length > 0 || t.partialFrac > 0)) { ringPace(c, w, h); return; }
        if (t.id == Display.LAP_RING && t.hasLap) { ringLap(c, w, h); return; }
        if (t.id == Display.DIST_PACE) { distPace(c, w, h); return; }
        if (t.id == Display.PB) { pbTile(c, w, h); return; }
        if (t.id == Display.FITNESS && t.sparkA != null) { fitnessTile(c, w, h); return; }
        float pad = io.github.kmmarin.treaddash.core.TileGeom.pad(w, h);
        float aw = w - 2 * pad;

        // label
        p.setTypeface(Ui.MEDIUM);
        p.setColor(Display.GREY);
        float ls = Ui.fit(p, t.label, aw, Math.min(h * 0.13f, 30), 30);
        p.setTextSize(ls);
        float labelBase = pad + ls * 0.85f;
        c.drawText(t.label, pad, labelBase, p);
        float top = labelBase + ls * 0.3f;

        if (t.lines != null && !t.lines.isEmpty()) { drawLines(c, pad, top, w, h); return; }
        if (t.id == Display.HR_ZONES && t.zoneSec != null) { drawHrZones(c, pad, top, w, h); return; }
        if (t.id == Display.SPLIT_VAR && t.best > 0) { drawSplitVar(c, pad, labelBase, ls, top, w, h); return; }
        if (t.id == Display.PACE_RING && t.splits != null && (t.splits.length > 0 || t.partialFrac > 0)) { drawPaceRing(c, pad, top, w, h); return; }
        if (t.id == Display.LAP_RING && t.hasLap) { drawLapRing(c, pad, labelBase, ls, top, w, h); return; }
        if (t.zoneSec != null) { drawZones(c, pad, top, w, h); return; }

        // wide tile (> 2.2:1): the value takes the full height on the left, the sub line sits right-aligned beside it
        boolean wide = w > 2.2f * h && t.lines == null;
        float bottom = h - pad;
        if (wide) {
            float ah = bottom - top;
            boolean none = t.value.startsWith("--");
            boolean unit = t.unit.length() > 0 && !none;
            float vs = Math.min(ah * 1.1f, 240);
            vs = Math.min(vs, widthFit("8:88", unit ? t.unit : "", vs, aw * 0.62f));
            vs = Math.min(vs, widthFit(t.value, unit ? t.unit : "", vs, aw * 0.62f));
            if (none) vs *= 0.6f;
            p.setTypeface(Ui.BOLD);
            p.setTextSize(vs);
            p.setColor(none ? Display.DIM : t.color);
            float base = top + (ah + vs * 0.72f) / 2f;
            c.drawText(t.value, pad, base, p);
            float vx = pad + p.measureText(t.value);
            if (unit) {
                p.setTypeface(Ui.MEDIUM);
                p.setTextSize(vs * 0.34f);
                p.setColor(Display.GREY);
                c.drawText(t.unit, vx + vs * 0.1f, base, p);
                vx += vs * 0.1f + p.measureText(t.unit);
            }
            if (t.sub.length() > 0) {
                float sw = w - pad - vx - pad;
                float ss = fitW(t.sub, Math.min(ah * 0.3f, 34), sw, Ui.REGULAR);
                if (ss >= 11) text(c, t.sub, w - pad, base, ss, Display.GREY, Ui.REGULAR, Paint.Align.RIGHT);
            }
            return;
        }
        // sub line
        if (t.sub.length() > 0) {
            p.setTypeface(Ui.REGULAR);
            p.setColor(Display.GREY);
            float ss = Ui.fit(p, t.sub, aw, Math.min(h * 0.12f, 28), 28);
            p.setTextSize(ss);
            c.drawText(t.sub, pad, h - pad, p);
            bottom = h - pad - ss * 1.15f;
        }

        // value + unit
        float ah = bottom - top;
        boolean none = t.value.startsWith("--");
        boolean unit = t.unit.length() > 0 && !none;
        // same size for every tile of this shape: fit a reference "8:88" + unit, then shrink longer values
        float vs = Math.min(ah * 1.1f, 240);       // cap height ~0.72 of size
        vs = Math.min(vs, widthFit("8:88", unit ? t.unit : "", vs, aw));   // 0.8: reference "8:88" (bigger digits; longer values shrink)
        vs = Math.min(vs, widthFit(t.value, unit ? t.unit : "", vs, aw));
        if (none) vs *= 0.6f;
        p.setTypeface(Ui.BOLD);
        p.setTextSize(vs);
        p.setColor(none ? Display.DIM : t.color);
        float base = top + (ah + vs * 0.72f) / 2f;
        c.drawText(t.value, pad, base, p);
        if (unit) {
            float x = pad + p.measureText(t.value) + vs * 0.10f;
            p.setTypeface(Ui.MEDIUM);
            p.setTextSize(vs * 0.34f);
            p.setColor(Display.GREY);
            c.drawText(t.unit, x, base, p);
        }
    }

    /** size at which value + unit fit in width aw (starting from size vs) */
    private float widthFit(String value, String u, float vs, float aw) {
        p.setTypeface(Ui.BOLD);
        p.setTextSize(vs);
        float total = p.measureText(value);
        if (u.length() > 0) {
            p.setTypeface(Ui.MEDIUM);
            p.setTextSize(vs * 0.34f);
            total += p.measureText(u) + vs * 0.10f;
        }
        return total > aw ? vs * aw / total : vs;
    }

    /** time in zones: 5 mini bars (Z1..Z5) in the zone colours, minutes on top, zone name below */
    private void drawZones(Canvas c, float pad, float top, float w, float h) {
        int[] z = t.zoneSec;
        int max = 1;
        for (int k = 1; k <= 5; k++) max = Math.max(max, z[k]);
        float aw = w - 2 * pad, bottom = h - pad;
        float colW = aw / 5f, barW = Math.min(colW * 0.62f, 120);
        float txt = Math.max(15, Math.min(Math.min(colW * 0.42f, (bottom - top) * 0.18f), 34));
        p.setTextAlign(Paint.Align.CENTER);
        float nameBase = bottom;
        float barBottom = nameBase - txt * 1.15f;
        float barTopMax = top + txt * 1.3f;               // room for the minutes above the tallest bar
        float maxH = Math.max(4, barBottom - barTopMax);
        for (int k = 1; k <= 5; k++) {
            float cx = pad + colW * (k - 0.5f);
            float bh = z[k] > 0 ? Math.max(4, maxH * z[k] / max) : 2;
            p.setColor(Display.ZONE_COLORS[k]);
            r.set(cx - barW / 2, barBottom - bh, cx + barW / 2, barBottom);
            c.drawRoundRect(r, 6, 6, p);
            p.setTypeface(Ui.BOLD);
            p.setTextSize(txt);
            p.setColor(z[k] > 0 ? Display.WHITE : Display.DIM);
            c.drawText(Display.zoneMin(z[k]) + "m", cx, barBottom - bh - txt * 0.3f, p);
            p.setTypeface(Ui.MEDIUM);
            p.setTextSize(txt * 0.85f);
            p.setColor(Display.GREY);
            c.drawText("Z" + k, cx, nameBase, p);
        }
        p.setTextAlign(Paint.Align.LEFT);
    }

    // ------------------------------------------------------------------ chart tiles

    private void text(Canvas c, String s, float x, float y, float size, int color, android.graphics.Typeface tf, Paint.Align al) {
        p.setTypeface(tf);
        p.setTextSize(size);
        p.setColor(color);
        p.setTextAlign(al);
        c.drawText(s, x, y, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    private float width(String s, float size, android.graphics.Typeface tf) {
        p.setTypeface(tf);
        p.setTextSize(size);
        return p.measureText(s);
    }

    /** split variation: bars up (faster) / down (slower) from the median, hatched ±2 % band, power/HR line */
    private void drawSplitVar(Canvas c, float pad, float labelBase, float ls, float top, float w, float h) {
        float aw = w - 2 * pad;
        // header: "4:47 /km Median   3:44 /km Best" right of the label, or on its own line
        String m1 = Fmt(t.median), b1 = Fmt(t.best);
        float hs = ls * 1.05f;
        float hw = width(m1 + " /km Median   " + b1 + " /km Best", hs, Ui.BOLD);
        float lw = width(t.label, ls, Ui.MEDIUM);
        float hy;
        if (lw + 24 + hw <= aw) hy = labelBase;
        else {
            hs = Math.min(hs, hs * aw / Math.max(1, hw));
            hy = top + hs * 0.9f;
            top = hy + hs * 0.3f;
            hw = width(m1 + " /km Median   " + b1 + " /km Best", hs, Ui.BOLD);
        }
        float x = w - pad - hw;
        x = header(c, x, hy, hs, m1, " /km Median   ");
        header(c, x, hy, hs, b1, " /km Best");

        float legendS = Math.max(13, Math.min(h * 0.075f, 22));
        float bottom = h - pad - legendS * 1.3f;
        float ch = bottom - top - 6, y0 = top + 3 + ch / 2f, half = ch / 2f - 2;
        int n = t.splits.length;
        boolean part = t.partial > 0;
        int count = n + (part ? 1 : 0);
        double maxD = t.median * 0.04;
        for (double s : t.splits) if (s > 0) maxD = Math.max(maxD, Math.abs(s - t.median));
        if (part) maxD = Math.max(maxD, Math.abs(t.partial - t.median));
        float slotW = aw / Math.max(count, 1), barW = Math.max(2, slotW * 0.66f);
        // on-pace band (hatched)
        float bandH = (float) (Display.ON_PACE * t.median / maxD * half);
        r.set(pad, y0 - bandH, w - pad, y0 + bandH);
        hatch.setStyle(Paint.Style.FILL);
        hatch.setColor(0x18FFFFFF);
        c.drawRect(r, hatch);
        c.save();
        c.clipRect(r);
        hatch.setColor(0x30FFFFFF);
        hatch.setStrokeWidth(2);
        for (float hx = pad - 2 * bandH; hx < w - pad; hx += 12) c.drawLine(hx, y0 + bandH, hx + 2 * bandH, y0 - bandH, hatch);
        c.restore();
        hatch.setColor(0x66FFFFFF);
        hatch.setStrokeWidth(2);
        c.drawLine(pad, y0, w - pad, y0, hatch);
        // bars
        for (int i = 0; i < count; i++) {
            boolean isPart = i == n;
            double s = isPart ? t.partial : t.splits[i];
            float cx = pad + slotW * (i + 0.5f);
            if (!(s > 0)) { p.setColor(Display.DIM); r.set(cx - barW / 2, y0 - 1, cx + barW / 2, y0 + 1); c.drawRect(r, p); continue; }
            double d = s - t.median;
            float bh = (float) Math.max(2, Math.abs(d) / maxD * half);
            int vs = Display.vsMedian(s, t.median);
            int col = vs == 0 ? 0xFF9AA0A6 : vs < 0 ? 0xFF8FD3FF : Display.ORANGE;
            if (d < 0) r.set(cx - barW / 2, y0 - bh, cx + barW / 2, y0);
            else r.set(cx - barW / 2, y0, cx + barW / 2, y0 + bh);
            if (isPart) {
                p.setStyle(Paint.Style.FILL);
                p.setColor((col & 0x00FFFFFF) | 0x44000000);
                c.drawRect(r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2);
                p.setColor(col);
                c.drawRect(r, p);
                p.setStyle(Paint.Style.FILL);
            } else {
                p.setColor(col);
                c.drawRect(r, p);
            }
        }
        // power / HR line (completed kms)
        double[] ov = t.overlayHr ? t.splitHr : t.splitWatts;
        double lo = 1e9, hi = -1;
        for (double v : ov) if (v > 0) { lo = Math.min(lo, v); hi = Math.max(hi, v); }
        if (hi > 0) {
            double span = Math.max(hi - lo, hi * 0.05);
            float oy0 = top + ch * 0.1f, oy1 = bottom - ch * 0.1f;
            p.setColor(Display.MAGENTA);
            p.setStrokeWidth(Math.max(2, slotW * 0.06f));
            float px = -1, py = 0;
            float dot = Math.max(3, Math.min(slotW * 0.14f, 7));
            for (int i = 0; i < ov.length; i++) {
                if (!(ov[i] > 0)) { px = -1; continue; }
                float cx = pad + slotW * (i + 0.5f);
                float cy = (float) (oy1 - (ov[i] - lo + (hi - lo == 0 ? span / 2 : 0)) / span * (oy1 - oy0));
                if (px >= 0) c.drawLine(px, py, cx, cy, p);
                c.drawCircle(cx, cy, dot, p);
                px = cx; py = cy;
            }
            String lg = t.overlayHr ? "avg HR " + Math.round(lo) + "–" + Math.round(hi) + " bpm" : "avg power " + Math.round(lo) + "–" + Math.round(hi) + " W";
            text(c, lg, w - pad, h - pad, legendS, Display.MAGENTA, Ui.MEDIUM, Paint.Align.RIGHT);
        }
        text(c, "km 1–" + n + (part ? " + now" : "") + "  ·  tap: " + (t.overlayHr ? "power" : "HR"), pad, h - pad, legendS, Display.GREY, Ui.REGULAR, Paint.Align.LEFT);
    }

    private static String Fmt(double s) { return io.github.kmmarin.treaddash.core.Fmt.pace(s); }

    private float header(Canvas c, float x, float y, float size, String val, String word) {
        text(c, val, x, y, size, Display.WHITE, Ui.BOLD, Paint.Align.LEFT);
        x += width(val, size, Ui.BOLD);
        text(c, word, x, y, size * 0.8f, Display.GREY, Ui.MEDIUM, Paint.Align.LEFT);
        return x + width(word, size * 0.8f, Ui.MEDIUM);
    }

    /** ring on the left of a wide tile: {cx, cy, radius, stroke, right edge} */
    private float[] ringBox(float pad, float top, float w, float h, float maxFrac) {
        float avail = h - pad - top;
        float d = Math.min(avail, w * maxFrac);
        float stroke = Math.max(6, d * 0.13f);
        float rad = d / 2f - stroke / 2f - Math.max(4, stroke * 0.3f);
        return new float[]{pad + d / 2f, top + avail / 2f, rad, stroke, pad + d};
    }

    /** heart rate zones: donut by time in zone + Z5..Z1 list with %, time and a thin bar */
    private void drawHrZones(Canvas c, float pad, float top, float w, float h) {
        int[] z = t.zoneSec;
        int tot = 0;
        for (int k = 1; k <= 5; k++) tot += z[k];
        float[] b = ringBox(pad, top, w, h, 0.36f);
        donut.segs.clear();
        donut.gapDeg = 4;
        donut.round = true;
        float f = 0;
        int nz = 0;
        for (int k = 1; k <= 5; k++) if (z[k] > 0) nz++;
        for (int k = 1; k <= 5 && tot > 0; k++) {
            if (z[k] <= 0) continue;
            float sw = z[k] / (float) tot;
            Donut.Seg s = donut.add(f, nz == 1 ? 1f : sw, Display.ZONE_COLORS[k]);
            f += sw;
        }
        donut.draw(c, b[0], b[1], b[2], b[3]);
        float inner = (b[2] - b[3] / 2f) * 2f * 0.8f;
        String zv = t.zone > 0 ? "Z" + t.zone : "--";
        float zs = Math.min(inner * 0.42f, inner * 0.42f * inner / Math.max(1, width(zv, inner * 0.42f, Ui.BOLD)));
        text(c, zv, b[0], b[1] + zs * 0.25f, zs, t.zone > 0 ? Display.ZONE_COLORS[t.zone] : Display.DIM, Ui.BOLD, Paint.Align.CENTER);
        String bpm = t.value.startsWith("--") ? "no HR" : t.value + " bpm";
        float bs = Math.min(inner * 0.2f, inner * 0.2f * inner / Math.max(1, width(bpm, inner * 0.2f, Ui.MEDIUM)));
        text(c, bpm, b[0], b[1] + zs * 0.25f + bs * 1.3f, bs, Display.WHITE, Ui.MEDIUM, Paint.Align.CENTER);

        // list
        float lx = b[4] + pad, rx = w - pad, lw = rx - lx;
        if (lw < 60) return;
        float rowH = (h - pad - top) / 5f;
        boolean bars = rowH >= 16;
        float ts = Math.max(11, Math.min(rowH * 0.56f, 30));
        for (int row = 0; row < 5; row++) {
            int k = 5 - row;
            float yb = top + rowH * row + rowH * 0.62f;
            int pct = tot > 0 ? Math.round(z[k] * 100f / tot) : 0;
            String right = pct + " %  " + io.github.kmmarin.treaddash.core.Fmt.dur(z[k]);
            float rw = width(right, ts, Ui.MEDIUM);
            String name = "Zone " + k + " · " + io.github.kmmarin.treaddash.core.Zones.NAMES[k];
            float nameS = ts;
            float nw = width(name, nameS, Ui.BOLD);
            if (nw > lw - rw - 10) { name = "Z" + k + " " + io.github.kmmarin.treaddash.core.Zones.NAMES[k]; nw = width(name, nameS, Ui.BOLD); }
            if (nw > lw - rw - 10) { nameS = nameS * (lw - rw - 10) / nw; nw = width(name, nameS, Ui.BOLD); }
            text(c, name, lx, yb, nameS, Display.ZONE_COLORS[k], Ui.BOLD, Paint.Align.LEFT);
            String rg = t.zoneRange[k];
            float rs = ts * 0.8f;
            if (lx + nw + 12 + width(rg, rs, Ui.REGULAR) < rx - rw - 10)
                text(c, rg, lx + nw + 12, yb, rs, Display.GREY, Ui.REGULAR, Paint.Align.LEFT);
            text(c, right, rx, yb, ts, Display.WHITE, Ui.MEDIUM, Paint.Align.RIGHT);
            if (bars) {
                float by = top + rowH * row + rowH * 0.78f, bh = Math.max(2, Math.min(5, rowH * 0.09f));
                p.setColor(0xFF2A2E33);
                r.set(lx, by, rx, by + bh);
                c.drawRoundRect(r, 2, 2, p);
                p.setColor(Display.ZONE_COLORS[k]);
                r.set(lx, by, lx + lw * pct / 100f, by + bh);
                c.drawRoundRect(r, 2, 2, p);
            }
        }
    }

    /** km pace ring: one segment per km (goal slots if set), coloured vs the median, best km ringed green */
    private void drawPaceRing(Canvas c, float pad, float top, float w, float h) {
        int n = t.splits.length;
        boolean part = t.partialFrac > 0 && t.partialFrac < 1;
        int total = Math.max(Math.max(t.slots, n + (part ? 1 : 0)), 1);
        float[] b = ringBox(pad, top, w, h, 0.4f);
        donut.segs.clear();
        donut.gapDeg = total <= 30 ? 3 : 1;
        donut.round = total <= 24;
        for (int i = 0; i < n; i++) {
            double s = t.splits[i];
            Donut.Seg sg = donut.add(i / (float) total, 1f / total, s > 0 ? Display.paceColor(s, t.median) : Display.DIM);
            sg.highlight = i == t.bestIdx;
        }
        if (part) {
            double ps = t.partial > 0 ? t.partial : 0;
            Donut.Seg sg = donut.add(n / (float) total, (float) t.partialFrac / total,
                    ps > 0 && t.median > 0 ? Display.paceColor(ps, t.median) : Display.BLUE);
            sg.dim = true;
        }
        donut.draw(c, b[0], b[1], b[2], b[3]);
        float inner = (b[2] - b[3] / 2f) * 2f * 0.8f;
        String v = t.value;
        float vs = Math.min(inner * 0.36f, inner * 0.36f * inner / Math.max(1, width(v, inner * 0.36f, Ui.BOLD)));
        text(c, v, b[0], b[1] + vs * 0.3f, vs, v.startsWith("--") ? Display.DIM : Display.WHITE, Ui.BOLD, Paint.Align.CENTER);
        float ss = Math.min(inner * 0.17f, 26);
        text(c, t.sub, b[0], b[1] + vs * 0.3f + ss * 1.35f, ss, Display.GREY, Ui.MEDIUM, Paint.Align.CENTER);

        // list (newest at the bottom; condensed to what fits) + median/best footer
        float lx = b[4] + pad, rx = w - pad;
        if (rx - lx < 70) return;
        float fs = Math.max(12, Math.min((h - pad - top) * 0.11f, 24));
        String foot = "Median " + Fmt(t.median) + " · Best " + Fmt(t.best);
        float fsz = Math.min(fs, fs * (rx - lx) / Math.max(1, width(foot, fs, Ui.MEDIUM)));
        text(c, foot, lx, h - pad, fsz, Display.GREY, Ui.MEDIUM, Paint.Align.LEFT);
        float lt = top, lb = h - pad - fsz * 1.4f;
        float size = Math.max(12, Math.min((lb - lt) / 5.2f, 30));
        p.setTypeface(Ui.BOLD);
        p.setTextSize(size);
        float lineH = size * 1.22f;
        int rows = Math.max(1, (int) ((lb - lt) / lineH));
        float colW = p.measureText("88  8:88") + size;
        int cols = Math.max(1, (int) ((rx - lx + size) / colW));
        int show = Math.min(n, rows * cols), first = n - show;
        for (int k = 0; k < show; k++) {
            int i = first + k;
            int col = k / rows, row = k % rows;
            String s = String.format(java.util.Locale.US, "%2d  %s", i + 1, t.splits[i] > 0 ? Fmt(t.splits[i]) : "--:--");
            p.setColor(i == t.bestIdx ? Display.GREEN : (i == n - 1 ? Display.WHITE : 0xFFC8CCD0));
            c.drawText(s, lx + col * colW, lt + lineH * (row + 1) - size * 0.2f, p);
        }
    }

    /** 400 m lap ring: fills over the current lap; lap count, projected lap time (+/- last lap), pace */
    private void drawLapRing(Canvas c, float pad, float labelBase, float ls, float top, float w, float h) {
        String foot = (t.lapLast > 0 ? "last " + io.github.kmmarin.treaddash.core.Fmt.dur(t.lapLast) : "")
                + (t.lapBest > 0 ? (t.lapLast > 0 ? " · " : "") + "best " + io.github.kmmarin.treaddash.core.Fmt.dur(t.lapBest) : "");
        float fsz = Math.max(11, Math.min(h * 0.075f, 22));
        boolean footBelow = foot.length() > 0 && h - top - pad > w * 0.75f;
        if (foot.length() > 0) {
            if (footBelow) text(c, foot, w / 2f, h - pad, fsz, Display.GREY, Ui.REGULAR, Paint.Align.CENTER);
            else {
                float avail = w - 2 * pad - width(t.label, ls, Ui.MEDIUM) - 16;
                float fz = Math.min(ls * 0.8f, ls * 0.8f * avail / Math.max(1, width(foot, ls * 0.8f, Ui.REGULAR)));
                if (fz >= 10) text(c, foot, w - pad, labelBase, fz, Display.GREY, Ui.REGULAR, Paint.Align.RIGHT);
            }
        }
        float bottom = h - pad - (footBelow ? fsz * 1.4f : 0);
        float d = Math.min(bottom - top, w - 2 * pad);
        float stroke = Math.max(6, d * 0.08f);
        float rad = d / 2f - stroke / 2f - 2;
        float cx = w / 2f, cy = top + (bottom - top) / 2f;
        donut.segs.clear();
        donut.gapDeg = 0;
        donut.round = true;
        if (t.lapFrac > 0) donut.add(0, (float) t.lapFrac, t.lapColor);
        donut.draw(c, cx, cy, rad, stroke);
        // inside, top to bottom: Lap N[/M], projected lap time, delta, pace
        float inner = (rad - stroke / 2f) * 2f;
        float iw = inner * 0.78f;
        String l1 = "Lap " + t.lap + (t.lapOf > 0 ? " / " + t.lapOf : "");
        String l2 = t.lapProj > 0 ? io.github.kmmarin.treaddash.core.Fmt.dur(t.lapProj) : "--";
        String l3 = t.lapProj > 0 && t.lapLast > 0 ? Display.delta(t.lapDelta) : "";
        String l4 = t.pace;
        float s1 = fitW(l1, inner * 0.17f, iw * 0.95f, Ui.BOLD);
        float s2 = fitW(l2, inner * 0.27f, iw, Ui.BOLD);
        float s3 = Math.min(inner * 0.14f, 30), s4 = fitW(l4.length() > 0 ? l4 : "8", inner * 0.12f, iw * 0.9f, Ui.MEDIUM);
        float total = s1 * 1.1f + s2 * 1.05f + (l3.length() > 0 ? s3 * 1.2f : 0) + (l4.length() > 0 ? s4 * 1.2f : 0);
        float y = cy - total / 2f;
        y += s1 * 0.95f;
        text(c, l1, cx, y, s1, Display.WHITE, Ui.BOLD, Paint.Align.CENTER);
        y += s2 * 1.05f;
        text(c, l2, cx, y, s2, t.lapProj > 0 ? t.lapProjColor : Display.DIM, Ui.BOLD, Paint.Align.CENTER);
        if (l3.length() > 0) { y += s3 * 1.2f; text(c, l3, cx, y, s3, t.lapProjColor, Ui.MEDIUM, Paint.Align.CENTER); }
        if (l4.length() > 0) { y += s4 * 1.25f; text(c, l4, cx, y, s4, Display.GREY, Ui.MEDIUM, Paint.Align.CENTER); }
    }

    private float fitW(String s, float size, float maxW, android.graphics.Typeface tf) {
        float wd = width(s, size, tf);
        return wd > maxW ? size * maxW / wd : size;
    }

    // ------------------------------------------------------------------ Distance · Pace, Personal best (0.10)

    /** two values side by side, same size, each with its label and unit */
    private void distPace(Canvas c, float w, float h) {
        float pad = io.github.kmmarin.treaddash.core.TileGeom.pad(w, h);
        float half = (w - 3 * pad) / 2f;
        String[] lab = {t.label, t.label2}, val = {t.value, t.value2}, un = {t.unit, t.unit2};
        float ls = Math.min(h * 0.14f, 30);
        float vs = Math.min((h - 2 * pad - ls * 1.3f) * 1.05f, 240);
        for (int i = 0; i < 2; i++) {
            boolean none = val[i].startsWith("--");
            vs = Math.min(vs, widthFit(none ? "8:88" : val[i], un[i], vs, half));
            vs = Math.min(vs, widthFit("8:88", un[i], vs, half));
        }
        for (int i = 0; i < 2; i++) {
            float x = pad + i * (half + pad);
            text(c, lab[i], x, pad + ls * 0.85f, ls, Display.GREY, Ui.MEDIUM, Paint.Align.LEFT);
            boolean none = val[i].startsWith("--");
            float size = none ? vs * 0.6f : vs;
            float base = pad + ls * 1.3f + (h - 2 * pad - ls * 1.3f + size * 0.72f) / 2f;
            text(c, val[i], x, base, size, none ? Display.DIM : Display.WHITE, Ui.BOLD, Paint.Align.LEFT);
            if (!none) text(c, un[i], x + width(val[i], size, Ui.BOLD) + size * 0.08f, base, size * 0.32f, Display.GREY, Ui.MEDIUM, Paint.Align.LEFT);
        }
        if (w > 3 * pad) {
            p.setColor(0xFF2A2E33);
            c.drawRect(w / 2f - 1, pad * 1.5f, w / 2f + 1, h - pad * 1.5f, p);
        }
    }

    /** PB list (in-play distance first) + the live gap line; gold pulse while a NEW PR flashes */
    private void pbTile(Canvas c, float w, float h) {
        float pad = io.github.kmmarin.treaddash.core.TileGeom.pad(w, h);
        if (t.flash != null) {
            double ph = (System.currentTimeMillis() % 1000) / 1000.0;
            int a = (int) (90 + 90 * Math.sin(ph * 2 * Math.PI));
            p.setColor((a << 24) | 0x00FFC107);
            r.set(0, 0, w, h);
            c.drawRoundRect(r, 16, 16, p);
            postInvalidateDelayed(50);
        }
        float ls = Math.min(h * 0.13f, 28);
        text(c, t.label, pad, pad + ls * 0.85f, ls, Display.GREY, Ui.MEDIUM, Paint.Align.LEFT);
        float y = pad + ls * 1.25f;
        if (t.sub.length() > 0) {
            boolean fl = t.flash != null;
            float ss = fitW(t.sub, fl ? Math.min(h * 0.2f, 40) : Math.min(h * 0.14f, 28), w - 2 * pad, Ui.BOLD);
            y += ss * 1.05f;
            text(c, t.sub, pad, y, ss, t.liveColor, Ui.BOLD, Paint.Align.LEFT);
            y += ss * 0.3f;
        }
        int n = t.lines == null ? 0 : t.lines.size();
        if (n == 0) return;
        float avail = h - pad - y;
        // biggest size where the PB lines fit in 1-2 columns (in-play distance first; the rest dropped from the end)
        float best = 0; int cols = 1;
        for (int nc = 1; nc <= 2; nc++) {
            float cw = (w - 2 * pad - (nc - 1) * 14) / nc;
            int per = (int) Math.ceil(n / (double) nc);
            float sz = Math.min(avail / per / 1.22f, 30);
            for (String l : t.lines) sz = Math.min(sz, fitW(l, sz, cw, Ui.BOLD));
            if (sz > best + 0.5f) { best = sz; cols = nc; }
        }
        float size = Math.max(12, best);
        int per = Math.max(1, (int) (avail / (size * 1.22f)));
        float cw = (w - 2 * pad - (cols - 1) * 14) / cols;
        for (int i = 0; i < n && i < per * cols; i++) {
            int col = i / per, row = i % per;
            text(c, t.lines.get(i), pad + col * (cw + 14), y + size * 1.22f * (row + 1) - size * 0.2f, size,
                    t.lineColors != null && i < t.lineColors.size() ? t.lineColors.get(i) : i == 0 ? Display.WHITE : 0xFFC8CCD0, Ui.BOLD, Paint.Align.LEFT);
        }
    }

    // ------------------------------------------------------------------ compact ring tiles (0.8)

    /** side list: title on top, then rows (text, colour) filling the list box; returns nothing */
    private void sideList(Canvas c, float x, float y, float lw, float lh, String title, String[] rows, int[] colors) {
        float th = Math.min(lh * 0.2f, 30);
        float ts = fitW(title, th, lw, Ui.MEDIUM);
        text(c, title, x, y + ts * 0.85f, ts, Display.GREY, Ui.MEDIUM, Paint.Align.LEFT);
        float top = y + ts * 1.25f;
        // short tile: two columns when that gives bigger text
        int ncol = 1;
        float best = 0;
        for (int nc = 1; nc <= 2; nc++) {
            int per = (int) Math.ceil(rows.length / (double) nc);
            float rh = (y + lh - top) / Math.max(1, per), cw = (lw - (nc - 1) * 12) / nc, sz = rh * 0.78f;
            for (String r0 : rows) sz = Math.min(sz, fitW(r0, rh * 0.78f, cw, Ui.BOLD));
            if (sz > best + 1) { best = sz; ncol = nc; }
        }
        int per = (int) Math.ceil(rows.length / (double) ncol);
        float rh = (y + lh - top) / Math.max(1, per), cw = (lw - (ncol - 1) * 12) / ncol;
        float size = Math.max(11, best);
        for (int i = 0; i < rows.length; i++)
            text(c, rows[i], x + (i / per) * (cw + 12), top + rh * (i % per + 1) - rh * 0.22f, size, colors[i], Ui.BOLD, Paint.Align.LEFT);
    }

    private void ringCentre(Canvas c, float cx, float cy, float inner, String big, int bigColor, String small) {
        float bs = fitW(big, inner * 0.36f, inner * 0.86f, Ui.BOLD);
        float ss = fitW(small, inner * 0.17f, inner * 0.8f, Ui.MEDIUM);
        text(c, big, cx, cy + bs * 0.3f, bs, bigColor, Ui.BOLD, Paint.Align.CENTER);
        if (small.length() > 0) text(c, small, cx, cy + bs * 0.3f + ss * 1.3f, ss, Display.GREY, Ui.MEDIUM, Paint.Align.CENTER);
    }

    private void ringHrZones(Canvas c, float w, float h) {
        float[] g = io.github.kmmarin.treaddash.core.TileGeom.ringSplit(w, h, io.github.kmmarin.treaddash.core.TileGeom.HRZ_RING);
        int[] z = t.zoneSec;
        int tot = 0, nz = 0;
        for (int k = 1; k <= 5; k++) { tot += z[k]; if (z[k] > 0) nz++; }
        float stroke = Math.max(6, g[2] * 0.12f), rad = g[2] / 2f - stroke / 2f;
        donut.segs.clear(); donut.gapDeg = 4; donut.round = true;
        float f = 0;
        for (int k = 1; k <= 5 && tot > 0; k++) {
            if (z[k] <= 0) continue;
            float sw = z[k] / (float) tot;
            donut.add(f, nz == 1 ? 1f : sw, Display.ZONE_COLORS[k]);
            f += sw;
        }
        donut.draw(c, g[0], g[1], rad, stroke);
        float inner = (rad - stroke / 2f) * 2f;
        ringCentre(c, g[0], g[1], inner, t.zone > 0 ? "Z" + t.zone : "--", t.zone > 0 ? Display.ZONE_COLORS[t.zone] : Display.DIM,
                t.value.startsWith("--") ? "no HR" : t.value + " bpm");
        boolean vo = t.extra != null;
        String[] rows = new String[vo ? 6 : 5];
        int[] cols = new int[rows.length];
        for (int i = 0; i < 5; i++) {
            int k = 5 - i;
            int pct = tot > 0 ? Math.round(z[k] * 100f / tot) : 0;
            rows[i] = "Z" + k + " · " + io.github.kmmarin.treaddash.core.Fmt.dur(z[k]) + " · " + pct + "%";
            cols[i] = Display.ZONE_COLORS[k];
        }
        if (vo) { rows[5] = t.extra; cols[5] = t.extraColor; }     // 0.18: VO2max est.
        sideList(c, g[3], g[4], g[5], g[6], "HR zones", rows, cols);
    }

    private void ringPace(Canvas c, float w, float h) {
        float[] g = io.github.kmmarin.treaddash.core.TileGeom.ringSplit(w, h, io.github.kmmarin.treaddash.core.TileGeom.PACE_RING);
        int n = t.splits.length;
        boolean part = t.partialFrac > 0 && t.partialFrac < 1;
        int total = Math.max(Math.max(t.slots, n + (part ? 1 : 0)), 1);
        float stroke = Math.max(6, g[2] * 0.12f), rad = g[2] / 2f - stroke / 2f - Math.max(3, stroke * 0.25f);
        donut.segs.clear(); donut.gapDeg = total <= 30 ? 3 : 1; donut.round = total <= 24;
        for (int i = 0; i < n; i++) {
            double s = t.splits[i];
            Donut.Seg sg = donut.add(i / (float) total, 1f / total, s > 0 ? Display.paceColor(s, t.median) : Display.DIM);
            sg.highlight = i == t.bestIdx;
        }
        if (part) {
            double ps = t.partial > 0 ? t.partial : 0;
            donut.add(n / (float) total, (float) t.partialFrac / total, ps > 0 && t.median > 0 ? Display.paceColor(ps, t.median) : Display.BLUE).dim = true;
        }
        donut.draw(c, g[0], g[1], rad, stroke);
        ringCentre(c, g[0], g[1], (rad - stroke / 2f) * 2f, t.value, t.value.startsWith("--") ? Display.DIM : Display.WHITE, t.sub);
        // list: title, km lines in columns, footer
        float x = g[3], y = g[4], lw = g[5], lh = g[6];
        float ts = fitW("Km pace", Math.min(lh * 0.18f, 30), lw, Ui.MEDIUM);
        text(c, "Km pace", x, y + ts * 0.85f, ts, Display.GREY, Ui.MEDIUM, Paint.Align.LEFT);
        String foot = t.best > 0 ? "Med " + Fmt(t.median) + " · Best " + Fmt(t.best) : "";
        float fs = foot.length() > 0 ? fitW(foot, Math.min(lh * 0.14f, 24), lw, Ui.MEDIUM) : 0;
        if (fs > 0) text(c, foot, x, y + lh, fs, Display.GREY, Ui.MEDIUM, Paint.Align.LEFT);
        float lt = y + ts * 1.3f, lb = y + lh - fs * 1.3f;
        // biggest size where the lines fit in columns (newest kept when they cannot all fit)
        float size = Math.min((lb - lt) / 3.2f, 34);
        int rows = 1, colsN = 1;
        float colW = 0;
        for (; size >= 12; size -= 1) {
            p.setTypeface(Ui.BOLD); p.setTextSize(size);
            colW = p.measureText("88 8:88") + size * 0.6f;
            rows = Math.max(1, (int) ((lb - lt) / (size * 1.2f)));
            colsN = Math.max(1, (int) ((lw + size * 0.6f) / colW));
            if (rows * colsN >= n) break;
        }
        size = Math.max(12, size);
        p.setTypeface(Ui.BOLD); p.setTextSize(size);
        int show = Math.min(n, rows * colsN), first = n - show;
        int perCol = Math.max(1, (int) Math.ceil(show / (double) colsN));
        perCol = Math.min(perCol, rows);
        for (int k = 0; k < show; k++) {
            int i = first + k, col = k / perCol, row = k % perCol;
            String s = String.format(java.util.Locale.US, "%d %s", i + 1, t.splits[i] > 0 ? Fmt(t.splits[i]) : "--:--");
            p.setColor(i == t.bestIdx ? Display.GREEN : (i == n - 1 ? Display.WHITE : 0xFFC8CCD0));
            c.drawText(s, x + col * colW, lt + size * 1.2f * (row + 1) - size * 0.2f, p);
        }
    }

    private void ringLap(Canvas c, float w, float h) {
        float[] g = io.github.kmmarin.treaddash.core.TileGeom.ringSplit(w, h, io.github.kmmarin.treaddash.core.TileGeom.LAP_RING);
        float stroke = Math.max(6, g[2] * 0.1f), rad = g[2] / 2f - stroke / 2f;
        donut.segs.clear(); donut.gapDeg = 0; donut.round = true;
        if (t.lapFrac > 0) donut.add(0, (float) t.lapFrac, t.lapColor);
        donut.draw(c, g[0], g[1], rad, stroke);
        float inner = (rad - stroke / 2f) * 2f;
        ringCentre(c, g[0], g[1], inner, t.lapProj > 0 ? io.github.kmmarin.treaddash.core.Fmt.dur(t.lapProj) : "--",
                t.lapProj > 0 ? t.lapProjColor : Display.DIM, t.lapProj > 0 && t.lapLast > 0 ? Display.delta(t.lapDelta) : "");
        String[] rows = {"Lap " + t.lap + (t.lapOf > 0 ? " / " + t.lapOf : ""), t.pace.length() > 0 ? t.pace : "--",
                "last " + (t.lapLast > 0 ? io.github.kmmarin.treaddash.core.Fmt.dur(t.lapLast) : "--"),
                "best " + (t.lapBest > 0 ? io.github.kmmarin.treaddash.core.Fmt.dur(t.lapBest) : "--")};
        int[] cols = {Display.WHITE, Display.WHITE, Display.GREY, Display.GREY};
        float lx = g[3], ly = g[4], lw = g[5], lh = g[6];
        if (t.predSec == null) { sideList(c, lx, ly, lw, lh, "400 m lap", rows, cols); return; }
        // finish times at the average pace (actual time once run), a compact right-aligned column
        float size = Math.min(lh / 5f * 0.78f, 30);
        String widest = "21.1k ✓1:28:28";
        float pw;
        for (;;) {
            pw = width(widest, size, Ui.BOLD);
            if (pw <= lw * 0.55f || size <= 11) break;
            size -= 1;
        }
        float titleH = size * 1.25f;
        int fit = Math.max(0, (int) ((lh - titleH) / (size * 1.18f)));
        int[] prio = {1, 2, 4, 0, 3, 5};                // 5k, 10k, 21.1k first; then 1k, 15k, 42.2k
        boolean[] on = new boolean[prio.length];
        for (int i = 0; i < Math.min(fit, prio.length); i++) on[prio[i]] = true;
        float rx = lx + lw;
        text(c, "pred @ avg", rx, ly + size * 0.85f, size * 0.8f, Display.GREY, Ui.MEDIUM, Paint.Align.RIGHT);
        float y = ly + titleH;
        for (int k = 0; k < on.length; k++) {
            if (!on[k]) continue;
            y += size * 1.18f;
            String tm = t.predSec[k] > 0 ? io.github.kmmarin.treaddash.core.Fmt.dur(t.predSec[k]) : "--";
            String s = io.github.kmmarin.treaddash.core.Session.PRED_NAMES[k] + " " + (t.predDone[k] ? "✓" : "") + tm;
            text(c, s, rx, y - size * 0.18f, size, t.predDone[k] ? Display.GREEN : Display.WHITE, Ui.BOLD, Paint.Align.RIGHT);
        }
        sideList(c, lx, ly, lw - pw - size, lh, "400 m lap", rows, cols);
    }
    private void drawLines(Canvas c, float pad, float top, float w, float h) {
        p.setTypeface(Ui.BOLD);
        float size = Math.max(16, Math.min(h * 0.14f, 38));
        p.setTextSize(size);
        float lineH = size * 1.25f;
        int rows = Math.max(1, (int) ((h - pad - top) / lineH));
        float colW = p.measureText("88  8:88") + size * 1.0f;
        int cols = Math.max(1, (int) ((w - 2 * pad + size) / colW));
        int n = t.lines.size();
        int show = Math.min(n, rows * cols);
        int first = n - show;
        // newest at the bottom of the last column: fill column-major
        for (int k = 0; k < show; k++) {
            int i = first + k;
            int col = k / rows, row = k % rows;
            p.setColor(i == t.bestLine ? Display.GREEN : (i == n - 1 ? Display.WHITE : 0xFFC8CCD0));
            c.drawText(t.lines.get(i), pad + col * colW, top + lineH * (row + 1) - size * 0.2f, p);
        }
    }
}
