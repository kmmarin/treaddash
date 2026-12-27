package io.github.kmmarin.treaddash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

import io.github.kmmarin.treaddash.core.Display;
import io.github.kmmarin.treaddash.race.HrCourse;
import io.github.kmmarin.treaddash.raceui.RaceHost;

/**
 * Compact HR Flow course picker for the track panel: Easy / Normal / Hard band chips + the zones source line on
 * top, the 6 courses as cards (name, length, zone range, curve preview) below; tap a card to start it.
 */
final class FlowPickerView extends View {
    private final RaceHost race;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private List<HrCourse> courses;
    private final RectF[] cards = new RectF[6], chips = new RectF[3];
    private String zones = "";

    FlowPickerView(Context c, RaceHost race) {
        super(c);
        this.race = race;
        for (int i = 0; i < 6; i++) cards[i] = new RectF();
        for (int i = 0; i < 3; i++) chips[i] = new RectF();
    }

    void refresh() { courses = race.courses(); zones = race.zonesLine(); invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        if (courses == null) refresh();
        int w = getWidth(), h = getHeight();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0A0F14);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, 16, 16, p);
        float g = 8, topH = Math.max(34, Math.min(h * 0.18f, 54));
        // level chips
        HrCourse.Level cur = race.flowLevel();
        HrCourse.Level[] lv = HrCourse.Level.values();
        float cx = g;
        float cs = topH * 0.45f;
        for (int i = 0; i < 3; i++) {
            String s = lv[i].label + " ±" + lv[i].tol;
            float cw = width(s, cs, Ui.MEDIUM) + 28;
            chips[i].set(cx, g, cx + cw, g + topH - 6);
            p.setColor(lv[i] == cur ? 0xFF0D5A7A : Ui.BTN);
            c.drawRoundRect(chips[i], 12, 12, p);
            text(c, s, cx + 14, g + (topH - 6) * 0.68f, cs, Display.WHITE, Ui.MEDIUM);
            cx += cw + 8;
        }
        String zl = zones;
        text(c, zl, cx + 8, g + (topH - 6) * 0.68f, fit(zl, cs * 0.85f, w - cx - 16, Ui.REGULAR), Display.GREY, Ui.REGULAR);
        // cards: 3 x 2
        float top = g + topH + 2, cwid = (w - 4 * g) / 3f, chgt = (h - top - 2 * g) / 2f;
        for (int i = 0; i < 6 && i < courses.size(); i++) {
            HrCourse k = courses.get(i);
            float x0 = g + (i % 3) * (cwid + g), y0 = top + (i / 3) * (chgt + g);
            cards[i].set(x0, y0, x0 + cwid, y0 + chgt);
            p.setColor(Ui.PANEL2);
            c.drawRoundRect(cards[i], 12, 12, p);
            float ts = Math.min(chgt * 0.24f, 28);
            String name = k.name, sub = Math.round(k.duration() / 60) + " min · " + k.zoneRange();
            text(c, name, x0 + 10, y0 + ts * 1.1f, fit(name, ts, cwid * 0.6f, Ui.BOLD), Display.WHITE, Ui.BOLD);
            text(c, sub, x0 + 10, y0 + chgt - 8, fit(sub, ts * 0.72f, cwid - 20, Ui.REGULAR), Display.GREY, Ui.REGULAR);
            // curve preview
            float px0 = x0 + cwid * 0.6f, px1 = x0 + cwid - 10, py0 = y0 + 8, py1 = y0 + chgt - ts * 0.72f - 16;
            if (py1 - py0 < 12) { px0 = x0 + 10; py0 = y0 + ts * 1.4f; }
            double lo = k.min() - 3, hi = k.max() + 3, d = k.duration();
            path.reset();
            for (int s = 0; s <= 40; s++) {
                double tt = d * s / 40;
                float x = (float) (px0 + (px1 - px0) * s / 40.0), y = (float) (py1 - (k.target(tt) - lo) / (hi - lo) * (py1 - py0));
                if (s == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3);
            p.setColor(k.id.equals(race.flowId()) ? Display.GREEN : 0xFF33C27A);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (e.getActionMasked() != MotionEvent.ACTION_UP || courses == null) return true;
        float x = e.getX(), y = e.getY();
        HrCourse.Level[] lv = HrCourse.Level.values();
        for (int i = 0; i < 3; i++) if (chips[i].contains(x, y)) { race.setFlowLevel(lv[i]); invalidate(); return true; }
        for (int i = 0; i < 6 && i < courses.size(); i++) if (cards[i].contains(x, y)) { race.startFlowById(courses.get(i).id); return true; }
        return true;
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, android.graphics.Typeface tf) {
        p.setTypeface(tf); p.setTextSize(size); p.setColor(color); p.setStyle(Paint.Style.FILL);
        c.drawText(s, x, y, p);
    }

    private float width(String s, float size, android.graphics.Typeface tf) { p.setTypeface(tf); p.setTextSize(size); return p.measureText(s); }

    private float fit(String s, float size, float maxW, android.graphics.Typeface tf) {
        float wd = width(s, size, tf);
        return Math.max(10, wd > maxW ? size * maxW / wd : size);
    }
}
