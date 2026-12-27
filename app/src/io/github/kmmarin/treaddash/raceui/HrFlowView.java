package io.github.kmmarin.treaddash.raceui;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import io.github.kmmarin.treaddash.race.Fmt;
import io.github.kmmarin.treaddash.race.HrCourse;
import io.github.kmmarin.treaddash.race.HrFlow;
import io.github.kmmarin.treaddash.race.Keys;
import io.github.kmmarin.treaddash.race.Race;
import io.github.kmmarin.treaddash.race.RaceEvent;
import io.github.kmmarin.treaddash.race.Result;
import io.github.kmmarin.treaddash.race.Session;
import io.github.kmmarin.treaddash.race.Zones;

/**
 * HR Flow screen, all Canvas: the channel (planned heart-rate curve +- tolerance) scrolls right to left, 25 s of
 * past and 90 s of look-ahead; the glowing dot is your live heart rate. Interpolated to 60 fps between log ticks.
 */
final class HrFlowView extends View {
    static final double PAST = 25, AHEAD = 90;
    static final int[] ZONE_COL = {0, 0xFF3D7BFF, 0xFF2FD47A, 0xFFF5D547, 0xFFFF9A3D, 0xFFFF4D5E};

    final RaceHost m;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path path = new Path();
    final RectF rf = new RectF();
    final Random rnd = new Random(1);
    final RectF bMenu = new RectF(), bAgain = new RectF();
    double dispT, dispHr, prevT;
    long lastNs;
    // particles
    static final int NP = 160;
    final float[] px = new float[NP], py = new float[NP], pvx = new float[NP], pvy = new float[NP], life = new float[NP];
    final int[] pcol = new int[NP];
    int pNext;
    // banners
    final ArrayList<RaceEvent> banners = new ArrayList<RaceEvent>();
    final ArrayList<Long> bannerAt = new ArrayList<Long>();
    long quitArmed;

    static final class Snap {
        HrFlow f; HrFlow.State state; String prompt, hint; boolean noHr, paused;
        double courseT, kph, response; boolean learned; int hr, combo, streak, longest, points, tol; double pct; boolean inside;
        List<int[]> trace; Result result; String status;
    }

    HrFlowView(RaceHost m) {
        super(m);
        this.m = m;
        setBackgroundColor(Ui.BG);
    }

    void reset() {
        dispT = 0; dispHr = 0; lastNs = 0; prevT = 0; banners.clear(); bannerAt.clear(); quitArmed = 0;
        for (int i = 0; i < NP; i++) life[i] = 0;
    }

    void event(RaceEvent e) {
        if (e.kind == RaceEvent.TICKER) return;
        banners.add(e); bannerAt.add(System.currentTimeMillis());
        while (banners.size() > 2) { banners.remove(0); bannerAt.remove(0); }
    }

    Snap snapshot(double dt) {
        Snap s = new Snap();
        synchronized (m.eng) {
            HrFlow f = m.eng.flow;
            if (f == null) return null;
            Session ss = m.eng.s;
            s.f = f; s.state = f.state; s.prompt = f.prompt; s.hint = f.hint; s.noHr = f.noHr; s.paused = ss.paused();
            s.courseT = f.courseT; s.kph = ss.kph; s.hr = ss.hr > 0 ? ss.hr : f.lastHr; s.combo = f.combo(); s.streak = f.streak;
            s.longest = f.longest; s.points = f.points; s.tol = f.tol; s.pct = f.pctInside(); s.inside = f.inside;
            int n = f.trace.size();
            s.trace = new ArrayList<int[]>(f.trace.subList(Math.max(0, n - (int) PAST - 2), n));
            s.result = f.result; s.status = m.eng.status; s.response = f.response; s.learned = f.learned;
            boolean running = f.state == HrFlow.State.RUNNING && ss.moving() && !f.noHr;
            double extra = running ? Math.min(1.2, (System.currentTimeMillis() - m.eng.tickWallMs) / 1000.0 * m.eng.rate) : 0;
            double tgt = f.courseT + extra;
            if (Math.abs(tgt - dispT) > 5 || tgt < dispT - 2 || !running) dispT = tgt;
            else { dispT += dt * (running ? m.eng.rate : 0); dispT += (tgt - dispT) * Math.min(1, dt * 5); }
            if (f.state == HrFlow.State.FINISHED) dispT = f.courseT;
        }
        if (dispHr <= 0) dispHr = s.hr;
        dispHr += (s.hr - dispHr) * Math.min(1, dt * 3);
        return s;
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        double dt = lastNs == 0 ? 0 : Math.min(0.1, (now - lastNs) / 1e9);
        lastNs = now;
        Snap s = snapshot(dt);
        int W = getWidth(), H = getHeight();
        float u = Math.min(H / 1080f, W / 1100f);
        float panelW = W >= 1500 ? 560 * u : Math.max(400 * u, W * 0.34f);
        float hintH = 70 * u, tw = W - panelW, th = H - hintH;
        if (s == null) { postInvalidateOnAnimation(); return; }
        HrCourse course = s.f.course;
        drawChannel(c, s, course, 0, 0, tw, th, u, (float) dt);
        drawBanners(c, tw, u);
        // hint line
        p.setColor(0xFF0C1117);
        c.drawRect(0, th, tw, H, p);
        p.setColor(0xFFFF5A8A);
        c.drawRect(0, th, 8 * u, H, p);
        fitLeft(c, s.hint.length() > 0 ? s.hint : s.status, 26 * u, th + hintH * 0.64f, tw - 50 * u, 30 * u, 0xFFD5DEE7);
        drawPanel(c, s, course, tw, 0, panelW, H, u);
        if (s.state == HrFlow.State.ARMED) card(c, tw / 2, th * 0.45f, u, course.name, s.prompt, "Starts when the belt moves and your strap sends a heart rate.", s.noHr ? Race.BAD : 0xFFFF5A8A);
        else if (s.state == HrFlow.State.RUNNING && s.noHr) card(c, tw / 2, th * 0.45f, u, "Course paused", "No HR: wear strap", "The river waits until your heart rate comes back.", Race.BAD);
        else if (s.state == HrFlow.State.RUNNING && s.paused) card(c, tw / 2, th * 0.45f, u, "PAUSED", "Resume on the console", "", Race.WARN);
        if (s.result != null) drawResults(c, s, course, 0, 0, tw, H, u);
        else if (s.state == HrFlow.State.ABORTED) card(c, tw / 2, th * 0.45f, u, "Course stopped", s.prompt, "", Race.BAD);
        postInvalidateOnAnimation();
    }

    // ------------------------------------------------------------------ channel

    void drawChannel(Canvas c, Snap s, HrCourse course, float x0, float y0, float w, float h, float u, float dt) {
        p.setShader(new LinearGradient(0, y0, 0, y0 + h, 0xFF0B1220, 0xFF04070C, Shader.TileMode.CLAMP));
        c.drawRect(x0, y0, x0 + w, y0 + h, p);
        p.setShader(null);
        final double lo = Math.min(course.min() - 22, s.hr > 0 ? s.hr - 8 : 999), hi = Math.max(course.max() + 16, s.hr + 8);
        float top = y0 + 30 * u, bot = y0 + h - 50 * u;
        float nowX = x0 + w * 0.24f;
        float pps = (float) ((x0 + w - nowX) / AHEAD);
        // zones (Apple bpm cut-offs)
        int[] cut = course.zones.cuts;
        double[] edges = {0, cut[0] + 0.5, cut[1] + 0.5, cut[2] + 0.5, cut[3] + 0.5, 300};
        for (int z = 1; z <= 5; z++) {
            float ya = y(edges[z], lo, hi, top, bot), yb = y(edges[z - 1], lo, hi, top, bot);
            ya = Math.max(top, ya); yb = Math.min(bot, yb);
            if (yb <= ya) continue;
            p.setColor((ZONE_COL[z] & 0xFFFFFF) | 0x14000000);
            c.drawRect(x0, ya, x0 + w, yb, p);
            text(c, "Z" + z, x0 + w - 14 * u, (ya + yb) / 2 + 9 * u, 24 * u, (ZONE_COL[z] & 0xFFFFFF) | 0x99000000, Paint.Align.RIGHT, true);
        }
        // bpm grid
        for (int b = (int) Math.ceil(lo / 10) * 10; b < hi; b += 10) {
            float yy = y(b, lo, hi, top, bot);
            p.setColor(0x14FFFFFF);
            c.drawRect(x0 + 60 * u, yy, x0 + w, yy + 1, p);
            text(c, String.valueOf(b), x0 + 56 * u, yy + 8 * u, 20 * u, 0x66FFFFFF, Paint.Align.RIGHT, false);
        }
        // the channel
        double t0 = dispT - PAST, t1 = dispT + AHEAD;
        int tol = s.tol;
        path.reset();
        for (double t = t0; t <= t1 + 0.01; t += 1) {
            float xx = (float) (nowX + (t - dispT) * pps), yy = y(course.target(Math.max(0, t)) + tol, lo, hi, top, bot);
            if (t == t0) path.moveTo(xx, yy); else path.lineTo(xx, yy);
        }
        for (double t = t1; t >= t0 - 0.01; t -= 1) {
            float xx = (float) (nowX + (t - dispT) * pps), yy = y(course.target(Math.max(0, t)) - tol, lo, hi, top, bot);
            path.lineTo(xx, yy);
        }
        path.close();
        p.setShader(new LinearGradient(x0, 0, x0 + w, 0, new int[]{0x2229E6FF, 0x5529E6FF, 0x3329E6FF}, new float[]{0, 0.24f, 1}, Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        p.setShader(null);
        // banks: glow, red on the side you touch
        double tgtNow = course.target(dispT);
        boolean touchHi = s.hr > 0 && s.hr >= tgtNow + tol - 1, touchLo = s.hr > 0 && s.hr <= tgtNow - tol + 1;
        boolean live = s.state == HrFlow.State.RUNNING && !s.noHr;
        bank(c, course, +tol, t0, t1, nowX, pps, lo, hi, top, bot, u, live && touchHi);
        bank(c, course, -tol, t0, t1, nowX, pps, lo, hi, top, bot, u, live && touchLo);
        // centre line
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * u);
        p.setPathEffect(new DashPathEffect(new float[]{12 * u, 10 * u}, 0));
        p.setColor(0x55FFFFFF);
        path.reset();
        for (double t = t0; t <= t1 + 0.01; t += 1) {
            float xx = (float) (nowX + (t - dispT) * pps), yy = y(course.target(Math.max(0, t)), lo, hi, top, bot);
            if (t == t0) path.moveTo(xx, yy); else path.lineTo(xx, yy);
        }
        c.drawPath(path, p);
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
        // now line + time ticks ahead
        p.setColor(0x33FFFFFF);
        c.drawRect(nowX - 1, top, nowX + 1, bot, p);
        for (int k = 15; k <= AHEAD; k += 15) {
            float xx = nowX + k * pps;
            text(c, "+" + k + " s", xx, bot + 34 * u, 20 * u, 0x77FFFFFF, Paint.Align.CENTER, false);
            p.setColor(0x22FFFFFF);
            c.drawRect(xx - 1, bot - 8 * u, xx + 1, bot, p);
        }
        // course end flag ahead
        double endIn = course.duration() - dispT;
        if (endIn < AHEAD) {
            float xx = (float) (nowX + endIn * pps);
            for (int i = 0; i < 12; i++) {
                p.setColor(i % 2 == 0 ? 0xCCFFFFFF : 0xCC111111);
                c.drawRect(xx, top + i * (bot - top) / 12, xx + 10 * u, top + (i + 1) * (bot - top) / 12, p);
            }
        }
        // your trail (last 25 s of real heart rate)
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        int n = s.trace.size();
        for (int i = 1; i < n; i++) {
            int[] a = s.trace.get(i - 1), b = s.trace.get(i);
            float xa = (float) (nowX + (a[0] - dispT) * pps), xb = (float) (nowX + (b[0] - dispT) * pps);
            boolean in = Math.abs(b[1] - b[2]) <= tol;
            int alpha = (int) (60 + 160.0 * i / n);
            p.setColor((in ? 0x4CD964 : 0xFF5252) | (alpha << 24));
            p.setStrokeWidth(6 * u);
            c.drawLine(xa, y(a[1], lo, hi, top, bot), xb, y(b[1], lo, hi, top, bot), p);
        }
        if (n > 0) {
            int[] a = s.trace.get(n - 1);
            p.setColor(0xCC29E6FF);
            c.drawLine((float) (nowX + (a[0] - dispT) * pps), y(a[1], lo, hi, top, bot), nowX, y(dispHr, lo, hi, top, bot), p);
        }
        p.setStyle(Paint.Style.FILL);
        // particles
        float py0 = y(dispHr, lo, hi, top, bot);
        boolean in = s.hr > 0 && Math.abs(s.hr - tgtNow) <= tol;
        float shift = (float) ((dispT - prevT) * pps);
        prevT = dispT;
        if (live && dispHr > 0) for (int k = 0; k < 3; k++) {
            int i = pNext; pNext = (pNext + 1) % NP;
            px[i] = nowX; py[i] = py0 + (rnd.nextFloat() - 0.5f) * 10 * u;
            pvx[i] = -(40 + rnd.nextFloat() * 90) * u; pvy[i] = (rnd.nextFloat() - 0.5f) * 70 * u;
            life[i] = 1; pcol[i] = in ? (s.combo >= 3 ? 0xFFFFD54F : 0xFF6CFFB0) : 0xFFFF6B6B;
        }
        for (int i = 0; i < NP; i++) {
            if (life[i] <= 0) continue;
            px[i] += pvx[i] * dt - shift; py[i] += pvy[i] * dt; life[i] -= dt * 0.9f;
            if (life[i] <= 0) continue;
            p.setColor((pcol[i] & 0xFFFFFF) | ((int) (life[i] * 200) << 24));
            c.drawCircle(px[i], py[i], (2 + 5 * life[i]) * u, p);
        }
        // the player
        if (dispHr > 0) {
            float pulse = (float) (0.5 + 0.5 * Math.sin(System.nanoTime() / 1.6e8));
            int col = !live ? 0xFF8C99A6 : in ? 0xFF29E6FF : 0xFFFF5252;
            p.setColor((col & 0xFFFFFF) | 0x33000000);
            c.drawCircle(nowX, py0, (34 + 10 * pulse) * u, p);
            p.setColor((col & 0xFFFFFF) | 0x66000000);
            c.drawCircle(nowX, py0, 20 * u, p);
            p.setColor(col);
            c.drawCircle(nowX, py0, 12 * u, p);
            p.setColor(0xFFFFFFFF);
            c.drawCircle(nowX, py0, 5 * u, p);
            text(c, s.hr + " bpm", nowX + 30 * u, py0 - 26 * u, 26 * u, col, Paint.Align.LEFT, true);
        }
    }

    void bank(Canvas c, HrCourse course, int off, double t0, double t1, float nowX, float pps, double lo, double hi,
              float top, float bot, float u, boolean hot) {
        path.reset();
        for (double t = t0; t <= t1 + 0.01; t += 1) {
            float xx = (float) (nowX + (t - dispT) * pps), yy = y(course.target(Math.max(0, t)) + off, lo, hi, top, bot);
            if (t == t0) path.moveTo(xx, yy); else path.lineTo(xx, yy);
        }
        int col = hot ? 0xFF5252 : 0x29E6FF;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth((hot ? 18 : 12) * u);
        p.setColor(col | (hot ? 0x66000000 : 0x26000000));
        c.drawPath(path, p);
        p.setStrokeWidth(3.5f * u);
        p.setColor(col | 0xEE000000);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    static float y(double bpm, double lo, double hi, float top, float bot) {
        return (float) (top + (hi - bpm) / (hi - lo) * (bot - top));
    }

    // ------------------------------------------------------------------ panel / overlays

    void drawPanel(Canvas c, Snap s, HrCourse course, float x, float y, float w, float h, float u) {
        p.setColor(Ui.PANEL);
        c.drawRect(x, y, x + w, y + h, p);
        float pad = 22 * u, cx = x + pad, cw = w - 2 * pad, yy = y + 54 * u;
        fitLeft(c, "HR Flow · " + course.name, cx, yy, cw, 34 * u, Ui.TEXT);
        yy += 38 * u;
        fitLeft(c, s.f.level.label + " · band ±" + s.tol + " bpm · " + course.zoneRange() + " · " + course.zones.label().replace("zones: ", ""), cx, yy, cw, 24 * u, Ui.MUTED);
        yy += 112 * u;
        fitLeft(c, RaceView.clock(Math.max(0, course.duration() - dispT)), cx, yy, cw * 0.7f, 96 * u, Ui.TEXT);
        text(c, "left", cx + cw, yy, 24 * u, Ui.MUTED, Paint.Align.RIGHT, false);
        yy += 30 * u;
        // heart rate
        double tgt = course.target(dispT);
        boolean in = s.hr > 0 && Math.abs(s.hr - tgt) <= s.tol;
        p.setColor(Ui.PANEL2);
        rf.set(cx - 8 * u, yy, cx + cw + 8 * u, yy + 180 * u);
        c.drawRoundRect(rf, 18 * u, 18 * u, p);
        text(c, "HEART RATE", cx + 10 * u, yy + 34 * u, 20 * u, Ui.MUTED, Paint.Align.LEFT, false);
        fitLeft(c, s.hr > 0 ? String.valueOf(s.hr) : "--", cx + 10 * u, yy + 140 * u, cw * 0.45f, 110 * u, in ? 0xFF4CD964 : 0xFFFF5252);
        text(c, "target " + Math.round(tgt), cx + cw, yy + 70 * u, 30 * u, Ui.TEXT, Paint.Align.RIGHT, true);
        double d = s.hr - tgt;
        text(c, s.hr > 0 ? (d >= 0 ? "+" : "-") + Math.round(Math.abs(d)) + " bpm" : "", cx + cw, yy + 112 * u, 28 * u, in ? 0xFF9CE29C : 0xFFFF8A80, Paint.Align.RIGHT, true);
        text(c, Keys.keyPace(s.kph), cx + cw, yy + 156 * u, 24 * u, Race.YOU, Paint.Align.RIGHT, true);
        yy += 210 * u;
        // combo ring
        float r = 62 * u, rcx = cx + r + 6 * u, rcy = yy + r + 6 * u;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(12 * u);
        p.setColor(0xFF243040);
        c.drawCircle(rcx, rcy, r, p);
        float prog = s.combo >= HrFlow.COMBO_MAX ? 1 : (s.streak % HrFlow.COMBO_STEP) / (float) HrFlow.COMBO_STEP;
        p.setColor(s.combo >= 3 ? 0xFFFFD54F : 0xFF29E6FF);
        rf.set(rcx - r, rcy - r, rcx + r, rcy + r);
        c.drawArc(rf, -90, 360 * prog, false, p);
        p.setStyle(Paint.Style.FILL);
        text(c, "x" + s.combo, rcx, rcy + 18 * u, 52 * u, s.combo >= 3 ? 0xFFFFD54F : Ui.TEXT, Paint.Align.CENTER, true);
        float lx = rcx + r + 30 * u;
        fitLeft(c, String.format(Locale.US, "%,d pts", s.points), lx, yy + 50 * u, cx + cw - lx, 42 * u, Ui.TEXT);
        fitLeft(c, String.format(Locale.US, "%.0f %% inside", s.pct), lx, yy + 92 * u, cx + cw - lx, 30 * u, Ui.TEXT);
        fitLeft(c, "streak " + Fmt.dur(s.streak) + " · best " + Fmt.dur(s.longest), lx, yy + 128 * u, cx + cw - lx, 24 * u, Ui.MUTED);
        yy += 2 * r + 40 * u;
        stars(c, cx + 10 * u, yy, 34 * u, s.pct >= 80 ? 3 : s.pct >= 60 ? 2 : s.courseT > 0 ? 1 : 0, u);
        text(c, "3 stars at 80 %, 2 at 60 %", cx + 10 * u, yy + 92 * u, 20 * u, Ui.MUTED, Paint.Align.LEFT, false);
        fitLeft(c, String.format(Locale.US, "HR response %.1f bpm per km/h%s", s.response, s.learned ? " (learned this run)" : " (default)"),
                cx + 10 * u, yy + 130 * u, cw - 20 * u, 22 * u, s.learned ? Race.YOU : Ui.MUTED);
        float bw = (cw - 16 * u) / 2;
        button(c, bMenu, cx, h - 104 * u, bw, 84 * u, quitArmed > 0 && System.currentTimeMillis() - quitArmed < 3000 ? "Tap again" : "Menu", Ui.BTN, u);
        if (s.result != null || s.state == HrFlow.State.ABORTED) button(c, bAgain, cx + bw + 16 * u, h - 104 * u, bw, 84 * u, "Again", 0xFF0B7A55, u);
        else bAgain.setEmpty();
    }

    void stars(Canvas c, float x, float y, float r, int n, float u) {
        for (int i = 0; i < 3; i++) {
            float cx = x + r + i * (2.4f * r);
            path.reset();
            for (int k = 0; k < 10; k++) {
                double a = -Math.PI / 2 + k * Math.PI / 5;
                float rr = k % 2 == 0 ? r : r * 0.45f;
                float px = (float) (cx + rr * Math.cos(a)), py = (float) (y + r + rr * Math.sin(a));
                if (k == 0) path.moveTo(px, py); else path.lineTo(px, py);
            }
            path.close();
            p.setColor(i < n ? 0xFFFFD54F : 0xFF2A3440);
            c.drawPath(path, p);
        }
    }

    void drawResults(Canvas c, Snap s, HrCourse course, float x, float y, float w, float h, float u) {
        Result r = s.result;
        p.setColor(0xF2070A0E);
        c.drawRect(x, y, x + w, y + h, p);
        float left = x + 60 * u, cw = w - 120 * u, yy = y + 110 * u;
        text(c, r.dnf ? "DNF" : "COURSE DONE", left, yy, 80 * u, r.dnf ? Race.BAD : 0xFF4CD964, Paint.Align.LEFT, true);
        text(c, course.name + " · " + r.difficulty, x + w - 60 * u, yy - 40 * u, 34 * u, Ui.TEXT, Paint.Align.RIGHT, true);
        yy += 40 * u;
        stars(c, left, yy, 46 * u, r.flowStars, u);
        if (r.badge.length() > 0) fitLeft(c, "Medal: " + r.badge, left + 360 * u, yy + 62 * u, cw - 360 * u, 34 * u, Ui.tierColor(r.tier));
        yy += 150 * u;
        text(c, String.format(Locale.US, "%.1f %% inside", r.flowPct), left, yy, 56 * u, Ui.TEXT, Paint.Align.LEFT, true);
        text(c, String.format(Locale.US, "%,d pts", r.flowPoints), left + cw, yy, 56 * u, 0xFFFFD54F, Paint.Align.RIGHT, true);
        yy += 50 * u;
        text(c, "longest streak " + Fmt.dur(r.flowLongest) + " · band ±" + r.flowTol + " bpm · " + Fmt.dur(r.time), left, yy, 28 * u, Ui.MUTED, Paint.Align.LEFT, false);
        yy += 40 * u;
        // the whole course: band and your heart rate
        List<int[]> tr;
        synchronized (m.eng) { tr = new ArrayList<int[]>(s.f.trace); }
        float gx = left, gy = yy, gw = cw, gh = h - 220 * u - yy;
        if (gh > 120 * u && tr.size() > 2) {
            double lo = course.min() - 20, hi = course.max() + 15, D = course.duration();
            for (int[] a : tr) { lo = Math.min(lo, a[1] - 3); hi = Math.max(hi, a[1] + 3); }
            p.setColor(0xFF0E1621);
            rf.set(gx, gy, gx + gw, gy + gh);
            c.drawRoundRect(rf, 14 * u, 14 * u, p);
            path.reset();
            for (int t = 0; t <= D; t += 5) {
                float px = gx + (float) (t / D * gw), py = y(course.target(t) + r.flowTol, lo, hi, gy, gy + gh);
                if (t == 0) path.moveTo(px, py); else path.lineTo(px, py);
            }
            for (int t = (int) D; t >= 0; t -= 5) path.lineTo(gx + (float) (t / D * gw), y(course.target(t) - r.flowTol, lo, hi, gy, gy + gh));
            path.close();
            p.setColor(0x5529E6FF);
            c.drawPath(path, p);
            p.setStrokeWidth(3 * u);
            for (int i = 1; i < tr.size(); i++) {
                int[] a = tr.get(i - 1), b = tr.get(i);
                p.setColor(Math.abs(b[1] - b[2]) <= r.flowTol ? 0xFF4CD964 : 0xFFFF5252);
                c.drawLine(gx + (float) (a[0] / D * gw), y(a[1], lo, hi, gy, gy + gh), gx + (float) (b[0] / D * gw), y(b[1], lo, hi, gy, gy + gh), p);
            }
        }
        if (m.lastSaved.length() > 0) fitLeft(c, "Saved " + m.lastSaved, left, h - 180 * u, cw, 24 * u, Ui.MUTED);
        float bw = 340 * u, cx = x + w / 2;
        button(c, bAgain, cx - bw - 12 * u, h - 140 * u, bw, 96 * u, "Again", 0xFF0B7A55, u);
        button(c, bMenu, cx + 12 * u, h - 140 * u, bw, 96 * u, "Menu", Ui.BTN, u);
    }

    void drawBanners(Canvas c, float w, float u) {
        long now = System.currentTimeMillis();
        for (int i = banners.size() - 1; i >= 0; i--) if (now - bannerAt.get(i) > 2600) { banners.remove(i); bannerAt.remove(i); }
        float y = 60 * u;
        for (int i = banners.size() - 1; i >= 0; i--) {
            RaceEvent e = banners.get(i);
            float age = (now - bannerAt.get(i)) / 1000f;
            float a = age < 0.15f ? age / 0.15f : age > 2.1f ? Math.max(0, (2.6f - age) / 0.5f) : 1;
            tp.setTypeface(Ui.BOLD);
            float size = 46 * u * (age < 0.15f ? 1.3f - age * 2 : 1);
            tp.setTextSize(size);
            float tw = tp.measureText(e.text) + 60 * u, bh = size * 1.7f;
            rf.set(w / 2 - tw / 2, y, w / 2 + tw / 2, y + bh);
            p.setColor(((int) (a * 0xE0) << 24) | 0x0C1218);
            c.drawRoundRect(rf, bh / 2, bh / 2, p);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setColor(((int) (a * 255) << 24) | (e.color & 0xFFFFFF));
            c.drawText(e.text, w / 2, y + bh * 0.66f, tp);
            y += bh + 12 * u;
        }
    }

    void card(Canvas c, float cx, float cy, float u, String a, String b, String sub, int color) {
        float w = Math.min(980 * u, cx * 2 - 40 * u), h = 290 * u;
        rf.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        p.setColor(0xE0101820);
        c.drawRoundRect(rf, 28 * u, 28 * u, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3 * u);
        p.setColor(color);
        c.drawRoundRect(rf, 28 * u, 28 * u, p);
        p.setStyle(Paint.Style.FILL);
        fitCenter(c, a, cx, cy - h / 2 + 76 * u, w - 60 * u, 52 * u, Ui.TEXT);
        fitCenter(c, b, cx, cy + 30 * u, w - 60 * u, 64 * u, color);
        if (sub.length() > 0) fitCenter(c, sub, cx, cy + h / 2 - 36 * u, w - 60 * u, 28 * u, Ui.MUTED);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_UP) return true;
        float x = e.getX(), y = e.getY();
        HrFlow.State st;
        synchronized (m.eng) { st = m.eng.flow == null ? null : m.eng.flow.state; }
        boolean done = st == HrFlow.State.FINISHED || st == HrFlow.State.ABORTED;
        if (done && bAgain.contains(x, y)) { m.flowAgain(); return true; }
        if (bMenu.contains(x, y)) {
            if (done || st == HrFlow.State.ARMED || System.currentTimeMillis() - quitArmed < 3000) m.quitFlow();
            else quitArmed = System.currentTimeMillis();
        }
        return true;
    }

    // ------------------------------------------------------------------ text

    void button(Canvas c, RectF r, float x, float y, float w, float h, String label, int color, float u) {
        r.set(x, y, x + w, y + h);
        p.setColor(color);
        c.drawRoundRect(r, 16 * u, 16 * u, p);
        fitCenter(c, label, x + w / 2, y + h * 0.64f, w - 20 * u, h * 0.4f, Ui.TEXT);
    }

    void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align al, boolean bold) {
        tp.setTypeface(bold ? Ui.BOLD : Ui.REGULAR);
        tp.setTextSize(size);
        tp.setColor(color);
        tp.setTextAlign(al);
        c.drawText(s, x, y, tp);
    }

    void fitLeft(Canvas c, String s, float x, float y, float maxW, float size, int color) {
        tp.setTypeface(Ui.BOLD);
        text(c, s, x, y, Ui.fit(tp, s, maxW, size, size), color, Paint.Align.LEFT, true);
    }

    void fitCenter(Canvas c, String s, float x, float y, float maxW, float size, int color) {
        tp.setTypeface(Ui.BOLD);
        text(c, s, x, y, Ui.fit(tp, s, maxW, size, size), color, Paint.Align.CENTER, true);
    }
}
