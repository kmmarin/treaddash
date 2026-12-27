package io.github.kmmarin.treaddash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import io.github.kmmarin.treaddash.core.Display;
import io.github.kmmarin.treaddash.core.FlowLayout;
import io.github.kmmarin.treaddash.race.HrCourse;
import io.github.kmmarin.treaddash.race.HrFlow;
import io.github.kmmarin.treaddash.raceui.RaceHost;

/**
 * HR Flow inside the track panel, laid out for small panels (FlowLayout): the scrolling channel (60 s back, 90 s
 * ahead: target band, your heart-rate trace), a slim overlay (HR big, target +-, combo, % inside, stars) and the
 * coaching line; the results card (stars, % inside, best streak, medal) when the course is over.
 */
final class CompactFlowView extends View {
    private final RaceHost race;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    static final float BACK = 60, AHEAD = 90;

    CompactFlowView(Context c, RaceHost race) { super(c); this.race = race; }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0A0F14);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, 16, 16, p);
        HrFlow f;
        HrCourse course;
        double t, target, pct;
        int hr, tol, combo, longest, stars;
        boolean inside, noHr, done;
        String coach, title;
        List<int[]> tr = new ArrayList<int[]>();
        HrFlow.State st;
        synchronized (race.eng) {
            f = race.eng.flow;
            if (f == null) { postInvalidateDelayed(500); return; }
            course = f.course; t = f.courseT; target = f.lastTarget > 0 ? f.lastTarget : course.target(t);
            hr = f.lastHr; tol = f.tol; combo = f.combo(); pct = f.pctInside(); longest = f.longest;
            inside = f.inside; noHr = f.noHr; st = f.state;
            stars = HrFlow.stars(pct);
            done = st == HrFlow.State.FINISHED || (st == HrFlow.State.ABORTED && f.result != null);
            coach = f.hint != null && f.hint.length() > 0 && st == HrFlow.State.RUNNING ? f.hint : f.prompt;
            title = course.name + " · " + f.level.label;
            int from = Math.max(0, f.trace.size() - 200);
            for (int i = from; i < f.trace.size(); i++) tr.add(f.trace.get(i));
        }
        if (done) { results(c, w, h, title, pct, longest, stars); return; }
        FlowLayout L = FlowLayout.of(w, h);
        // channel
        int[] ch = L.channel;
        double lo = course.min() - tol - 8, hi = course.max() + tol + 8;
        if (hr > 0) { lo = Math.min(lo, hr - 6); hi = Math.max(hi, hr + 6); }
        double t0 = t - BACK, span = BACK + AHEAD;
        p.setColor(0xFF111A22);
        r.set(ch[0], ch[1], ch[0] + ch[2], ch[1] + ch[3]);
        c.drawRoundRect(r, 12, 12, p);
        c.save();
        c.clipRect(r);
        path.reset();
        int steps = 75;
        for (int i = 0; i <= steps; i++) {
            double tt = t0 + span * i / steps;
            float x = (float) (ch[0] + (tt - t0) / span * ch[2]);
            float y = y(course.target(Math.max(0, Math.min(course.duration(), tt))) + tol, lo, hi, ch);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        for (int i = steps; i >= 0; i--) {
            double tt = t0 + span * i / steps;
            float x = (float) (ch[0] + (tt - t0) / span * ch[2]);
            path.lineTo(x, y(course.target(Math.max(0, Math.min(course.duration(), tt))) - tol, lo, hi, ch));
        }
        path.close();
        p.setColor(0x5533C27A);
        c.drawPath(path, p);
        // now line
        float nx = (float) (ch[0] + BACK / span * ch[2]);
        p.setColor(0x66FFFFFF);
        p.setStrokeWidth(2);
        c.drawLine(nx, ch[1], nx, ch[1] + ch[3], p);
        // HR trace
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(3, ch[3] * 0.015f));
        p.setColor(0xFF29E6FF);
        path.reset();
        boolean first = true;
        for (int[] e : tr) {
            if (e[0] < t0 || e[1] <= 0) { first = true; continue; }
            float x = (float) (ch[0] + (e[0] - t0) / span * ch[2]), y = y(e[1], lo, hi, ch);
            if (first) { path.moveTo(x, y); first = false; } else path.lineTo(x, y);
        }
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        if (hr > 0) {
            p.setColor(inside ? Display.GREEN : Display.RED);
            c.drawCircle(nx, y(hr, lo, hi, ch), Math.max(6, ch[3] * 0.035f), p);
        }
        c.restore();
        // overlay
        int[] ov = L.overlay;
        float x = ov[0] + 8, y = ov[1];
        int hc = noHr || hr <= 0 ? Display.DIM : inside ? Display.GREEN : Display.RED;
        y += L.hrSize * 0.95f;
        text(c, hr > 0 ? String.valueOf(hr) : "--", x, y, fit(hr > 0 ? hr + "" : "--", L.hrSize, ov[2] * 0.62f, Ui.BOLD), hc, Ui.BOLD);
        text(c, "bpm", x + width(hr > 0 ? hr + "" : "--", fit(hr > 0 ? hr + "" : "--", L.hrSize, ov[2] * 0.62f, Ui.BOLD), Ui.BOLD) + 6, y, L.hrSize * 0.3f, Display.GREY, Ui.MEDIUM);
        float ls = L.lineSize, step = (ov[1] + ov[3] - y) / L.rows;
        String[] lines = {"target " + Math.round(target) + " ±" + tol, "combo x" + combo, Math.round(pct) + " % inside",
                stars == 3 ? "★★★" : stars == 2 ? "★★☆" : "★☆☆"};
        int[] cols = {Display.WHITE, combo > 1 ? Display.YELLOW : Display.GREY, Display.WHITE, Display.YELLOW};
        for (int i = 0; i < lines.length; i++) {
            float sz = fit(lines[i], Math.min(ls, step * 0.8f), ov[2] - 12, Ui.BOLD);
            text(c, lines[i], x, y + step * (i + 1) - step * 0.2f, sz, cols[i], Ui.BOLD);
        }
        // coaching line
        int[] co = L.coach;
        String cl = title + " · " + (coach == null ? "" : coach);
        text(c, cl, co[0] + 8, co[1] + co[3] * 0.75f, fit(cl, L.coachSize, co[2] - 16, Ui.MEDIUM), inside ? Display.GREEN : Display.ORANGE, Ui.MEDIUM);
        postInvalidateDelayed(250);
    }

    private void results(Canvas c, int w, int h, String title, double pct, int longest, int stars) {
        String medal = stars == 3 ? "GOLD" : stars == 2 ? "SILVER" : "BRONZE";
        int mc = stars == 3 ? 0xFFFFD54F : stars == 2 ? 0xFFCFD8DC : 0xFFE09B5A;
        float cx = w / 2f;
        String st = stars == 3 ? "★★★" : stars == 2 ? "★★☆" : "★☆☆";
        float s1 = fit(st, h * 0.28f, w * 0.5f, Ui.BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        text(c, "Course done · " + title, cx, h * 0.15f, fit("Course done · " + title, h * 0.11f, w - 24, Ui.MEDIUM), Display.GREY, Ui.MEDIUM);
        text(c, st, cx, h * 0.44f, s1, 0xFFFFD54F, Ui.BOLD);
        String l2 = Math.round(pct) + " % inside · best streak " + io.github.kmmarin.treaddash.core.Fmt.dur(longest);
        text(c, l2, cx, h * 0.66f, fit(l2, h * 0.13f, w - 24, Ui.BOLD), Display.WHITE, Ui.BOLD);
        text(c, "Medal: " + medal, cx, h * 0.86f, fit("Medal: " + medal, h * 0.13f, w - 24, Ui.BOLD), mc, Ui.BOLD);
        p.setTextAlign(Paint.Align.LEFT);
    }

    private static float y(double bpm, double lo, double hi, int[] ch) {
        return (float) (ch[1] + ch[3] - (bpm - lo) / (hi - lo) * ch[3]);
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
