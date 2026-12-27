package io.github.kmmarin.treaddash.raceui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.kmmarin.treaddash.race.Fmt;
import io.github.kmmarin.treaddash.race.PaceHint;
import io.github.kmmarin.treaddash.race.Race;
import io.github.kmmarin.treaddash.race.RaceEvent;
import io.github.kmmarin.treaddash.race.Session;
import io.github.kmmarin.treaddash.race.SplitGame;

/**
 * 0.18 Split Hunter / Fartlek full screen: the phase (FAST / FLOAT ...) big, the target and the speed to set, the gap
 * in the current split, a block strip (pace channel: one bar per block, height = target speed, coloured by grade
 * once scored; hidden ahead in Surprise mode), score + streak and the scored splits on the right, results at the end.
 */
final class SplitView extends View {
    final RaceHost m;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF rf = new RectF(), bMenu = new RectF(), bDash = new RectF(), bAgain = new RectF();
    long quitArmed;
    static final class Banner { RaceEvent e; long at; Banner(RaceEvent e, long at) { this.e = e; this.at = at; } }
    final ArrayList<Banner> banners = new ArrayList<Banner>();
    static final int FAST = 0xFFFF9F0A, EASY = 0xFF29E6FF;

    SplitView(RaceHost m) { super(m); this.m = m; setBackgroundColor(Ui.BG); }

    void reset() { banners.clear(); quitArmed = 0; }

    void event(RaceEvent e) {
        if (e.kind == RaceEvent.COUNT) return;
        banners.add(new Banner(e, System.currentTimeMillis()));
        while (banners.size() > 2) banners.remove(0);
    }

    static int gradeColor(SplitGame.Grade g) {
        switch (g) { case PERFECT: return 0xFF4CD964; case GREAT: return 0xFF9BE7FF; case GOOD: return 0xFFFFC107; default: return 0xFFFF5252; }
    }

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth(), H = getHeight();
        float u = Math.min(H / 1080f, W / 1100f);
        float panelW = W >= 1500 ? 600 * u : W * 0.38f, lw = W - panelW;
        SplitGame g;
        SplitGame.State st;
        double kph, need = 0, gap = 0, left = 0, t = 0;
        String prompt, line;
        boolean active;
        List<SplitGame.Score> sc;
        synchronized (m.eng) {
            g = m.eng.split;
            if (g == null) { text(c, "No session. Back to the menu.", lw / 2, H / 2f, 40 * u, Ui.MUTED, Paint.Align.CENTER, false); postInvalidateDelayed(500); return; }
            Session s = m.eng.s;
            kph = s.kph; active = s.active;
            st = g.state; prompt = g.prompt; line = g.line(kph);
            sc = new ArrayList<SplitGame.Score>(g.scores);
            if (st == SplitGame.State.RUNNING) {
                need = g.needKph(kph); gap = g.gap(kph); t = g.t();
                SplitGame.Block b = g.cur();
                left = b.dist ? g.blockD0 + b.len - g.d() : g.blockT0 + b.len - t;
            }
        }
        SplitGame.Block b = g.cur();
        boolean fart = g.cfg.pattern == SplitGame.Pattern.FARTLEK;
        // ---- left: phase, target, set speed, gap
        float x0 = 40 * u;
        text(c, g.cfg.title(), x0, 64 * u, 34 * u, Ui.MUTED, Paint.Align.LEFT, false);
        if (st == SplitGame.State.ARMED || st == SplitGame.State.COUNTDOWN) {
            SplitGame.Block f = g.blocks.get(0);
            if (st == SplitGame.State.COUNTDOWN) text(c, prompt, lw / 2, H * 0.42f, 240 * u, Race.WARN, Paint.Align.CENTER, true);
            else fit(c, prompt, lw / 2, H * 0.36f, lw - 80 * u, 60 * u, Race.YOU, true);
            fit(c, "First: " + f.phase + " · set " + PaceHint.k(SplitGame.setKph(f)) + " km/h", lw / 2, H * 0.56f, lw - 80 * u, 64 * u,
                    f.hard() ? FAST : EASY, true);
            fit(c, "Belt now " + PaceHint.k(kph) + " km/h · countdown " + Race.COUNTDOWN_S + " s at the start speed", lw / 2, H * 0.64f, lw - 80 * u, 30 * u, Ui.MUTED, false);
        } else if (st == SplitGame.State.RUNNING) {
            int pc = b.hard() ? FAST : EASY;
            fitL(c, b.phase, x0, 250 * u, lw * 0.6f, 190 * u, pc, true);
            String tgt = b.dist ? Fmt.length(true, b.len) + " in " + PaceHint.tenths(b.targetSec()) : PaceHint.k(SplitGame.setKph(b)) + " km/h for " + Fmt.length(false, b.len);
            fitL(c, tgt, x0, 330 * u, lw - 80 * u, 54 * u, Ui.TEXT, true);
            fitL(c, "set " + PaceHint.k(need) + " km/h", x0, 470 * u, lw * 0.62f, 120 * u, kph >= need - 0.05 && kph <= need + 0.35 ? 0xFF4CD964 : Race.YOU, true);
            String lt = b.dist ? Fmt.left(true, left) + " left" : Fmt.dur(Math.max(0, left)) + " left";
            text(c, lt, lw - 40 * u, 470 * u, 54 * u, Ui.TEXT, Paint.Align.RIGHT, true);
            if (b.dist && kph > 1) {
                String gs = (gap >= 0 ? "+" : "−") + String.format(Locale.US, "%.1f s", Math.abs(gap));
                double[] th = SplitGame.thresholds(b.len);
                int gc = Math.abs(gap) <= th[0] ? 0xFF4CD964 : Math.abs(gap) <= th[1] ? 0xFF9BE7FF : Math.abs(gap) <= th[2] ? 0xFFFFC107 : 0xFFFF5252;
                text(c, gs + (gap > 0 ? " slow" : " fast") + " on this split", x0, 560 * u, 48 * u, gc, Paint.Align.LEFT, true);
            } else if (!b.dist) {
                boolean on = Math.abs(kph - b.kph) <= SplitGame.BAND_KPH;
                text(c, on ? "ON TARGET" : kph < b.kph ? "faster: +" + PaceHint.k(b.kph - kph) + " km/h" : "easier: −" + PaceHint.k(kph - b.kph) + " km/h",
                        x0, 560 * u, 48 * u, on ? 0xFF4CD964 : 0xFFFFC107, Paint.Align.LEFT, true);
            }
            // block progress
            double frac = b.dist ? 1 - left / b.len : 1 - left / b.len;
            rf.set(x0, 600 * u, lw - 40 * u, 624 * u);
            p.setColor(0xFF1C242E); c.drawRoundRect(rf, 12 * u, 12 * u, p);
            rf.right = rf.left + (float) ((lw - 80 * u) * Math.max(0.02, Math.min(1, frac)));
            p.setColor(pc); c.drawRoundRect(rf, 12 * u, 12 * u, p);
        }
        drawStrip(c, g, sc, x0, H - 300 * u, lw - 80 * u, 200 * u, u, fart && g.cfg.surprise);
        drawBanners(c, lw, u);
        // ---- right panel
        float px = lw, pad = 24 * u, cx = px + pad, cw = panelW - 2 * pad;
        p.setColor(Ui.PANEL);
        c.drawRect(px, 0, W, H, p);
        int total; int streak, mult;
        synchronized (m.eng) { total = g.total; streak = g.streak; }
        mult = Math.min(4, 1 + streak / 2);
        text(c, "SCORE", cx, 60 * u, 24 * u, Ui.MUTED, Paint.Align.LEFT, false);
        fitL(c, String.valueOf(total), cx, 170 * u, cw * 0.6f, 110 * u, Ui.TEXT, true);
        text(c, "streak " + streak + (mult > 1 ? " · x" + mult : ""), cx + cw, 170 * u, 30 * u, mult > 1 ? 0xFF4CD964 : Ui.MUTED, Paint.Align.RIGHT, true);
        float yy = 220 * u, rh = Math.min(52 * u, (H - 360 * u) / Math.max(8, Math.min(14, sc.size())));
        int from = Math.max(0, sc.size() - 14);
        for (int i = from; i < sc.size(); i++) {
            SplitGame.Score s = sc.get(i);
            String a = (i + 1) + ". " + s.block.phase;
            String v = s.block.dist ? PaceHint.tenths(s.actual) + " / " + PaceHint.tenths(s.block.targetSec()) : Math.round(s.actual * 100) + " %";
            text(c, a, cx, yy + rh * 0.7f, rh * 0.5f, Ui.TEXT, Paint.Align.LEFT, false);
            text(c, v, cx + cw * 0.62f, yy + rh * 0.7f, rh * 0.5f, Ui.TEXT, Paint.Align.RIGHT, false);
            text(c, s.grade.name(), cx + cw, yy + rh * 0.7f, rh * 0.48f, gradeColor(s.grade), Paint.Align.RIGHT, true);
            yy += rh;
        }
        boolean done = st == SplitGame.State.FINISHED || st == SplitGame.State.ABORTED;
        float bw = (cw - 16 * u) / 2;
        boolean confirm = quitArmed > 0 && System.currentTimeMillis() - quitArmed < 3000;
        if (done) {
            button(c, bAgain, cx, H - 104 * u, bw, 84 * u, "Again", 0xFF0B7A55, u);
            bMenu.setEmpty();
            button(c, bDash, cx + bw + 16 * u, H - 104 * u, bw, 84 * u, "Menu", Ui.BTN, u);
            if (st == SplitGame.State.FINISHED) {
                int best = m.store.splitBest(g.cfg.key());
                fit(c, "Done: " + total + " points" + (best > 0 && total >= best ? " · best!" : best > 0 ? " · best " + best : ""), lw / 2, 420 * u, lw - 80 * u, 80 * u, 0xFF4CD964, true);
            } else fit(c, prompt, lw / 2, 420 * u, lw - 80 * u, 60 * u, Race.BAD, true);
        } else {
            bAgain.setEmpty();
            button(c, bMenu, cx, H - 104 * u, bw, 84 * u, confirm ? "Tap again to quit" : "Menu", confirm ? 0xFF8A1F1F : Ui.BTN, u);
            button(c, bDash, cx + bw + 16 * u, H - 104 * u, bw, 84 * u, "Dashboard", Ui.BTN, u);
        }
        postInvalidateDelayed(100);
    }

    /** one bar per block: width = duration, height = target speed; scored ones by grade, the current one outlined */
    void drawStrip(Canvas c, SplitGame g, List<SplitGame.Score> sc, float x, float y, float w, float h, float u, boolean surprise) {
        p.setColor(0xFF0C1117);
        rf.set(x, y, x + w, y + h);
        c.drawRoundRect(rf, 14 * u, 14 * u, p);
        double tot = 0, lo = 1e9, hi = 0;
        for (SplitGame.Block b : g.blocks) { tot += b.targetSec(); lo = Math.min(lo, b.kph); hi = Math.max(hi, b.kph); }
        lo = Math.max(0, lo - 2); hi += 1;
        float xx = x + 6 * u;
        int cur = g.state == SplitGame.State.RUNNING ? g.block : g.state == SplitGame.State.FINISHED ? g.blocks.size() : -1;
        for (int i = 0; i < g.blocks.size(); i++) {
            SplitGame.Block b = g.blocks.get(i);
            float bw = (float) ((w - 12 * u) * b.targetSec() / tot);
            float bh = (float) ((h - 16 * u) * (b.kph - lo) / (hi - lo));
            rf.set(xx + 1, y + h - 8 * u - bh, xx + bw - 1, y + h - 8 * u);
            boolean hidden = surprise && i > cur;
            int col = i < sc.size() ? gradeColor(sc.get(i).grade) : hidden ? 0xFF2A323C : b.hard() ? (FAST & 0x00FFFFFF) | 0x88000000 : (EASY & 0x00FFFFFF) | 0x66000000;
            if (hidden) rf.top = y + h * 0.55f;
            p.setColor(col);
            c.drawRoundRect(rf, 4 * u, 4 * u, p);
            if (i == cur) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3 * u); p.setColor(0xFFFFFFFF);
                c.drawRoundRect(rf, 4 * u, 4 * u, p);
                p.setStyle(Paint.Style.FILL);
            }
            xx += bw;
        }
        if (surprise) text(c, "Surprise: the next block is called 10 s ahead", x + w - 12 * u, y + 30 * u, 22 * u, Ui.MUTED, Paint.Align.RIGHT, false);
    }

    void drawBanners(Canvas c, float w, float u) {
        long now = System.currentTimeMillis();
        for (int i = banners.size() - 1; i >= 0; i--) if (now - banners.get(i).at > 3500) banners.remove(i);
        float y = 640 * u;
        for (int i = banners.size() - 1; i >= 0; i--) {
            Banner b = banners.get(i);
            fit(c, b.e.text, w / 2, y + 50 * u, w - 80 * u, 44 * u, b.e.color, true);
            y += 64 * u;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_UP) return true;
        float x = e.getX(), y = e.getY();
        if (!m.splitting()) { m.shell.backToDash(); return true; }   // no session: any tap goes back
        boolean done = m.splitDone();
        if (done && bAgain.contains(x, y)) { m.splitAgain(); return true; }
        if (done && bDash.contains(x, y)) { m.quitSplitToPicker(); return true; }
        if (!done && bMenu.contains(x, y)) {
            if (System.currentTimeMillis() - quitArmed < 3000) { quitArmed = 0; m.quitSplitToPicker(); }
            else { quitArmed = System.currentTimeMillis(); invalidate(); }
            return true;
        }
        if (!done && bDash.contains(x, y)) { m.shell.backToDash(); return true; }
        return true;
    }

    void button(Canvas c, RectF r, float x, float y, float w, float h, String label, int color, float u) {
        r.set(x, y, x + w, y + h);
        p.setColor(color);
        c.drawRoundRect(r, 16 * u, 16 * u, p);
        fit(c, label, x + w / 2, y + h * 0.64f, w - 20 * u, h * 0.4f, Ui.TEXT, true);
    }

    void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align al, boolean bold) {
        p.setTypeface(bold ? Ui.BOLD : Ui.REGULAR);
        p.setTextSize(size);
        p.setColor(color);
        p.setTextAlign(al);
        c.drawText(s, x, y, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    void fitL(Canvas c, String s, float x, float y, float maxW, float size, int color, boolean bold) { fit(c, s, x, y, maxW, size, color, bold, false); }

    void fit(Canvas c, String s, float x, float y, float maxW, float size, int color, boolean bold) { fit(c, s, x, y, maxW, size, color, bold, true); }

    /** text shrunk to maxW, centred on x or left-aligned at x */
    void fit(Canvas c, String s, float x, float y, float maxW, float size, int color, boolean bold, boolean centre) {
        p.setTypeface(bold ? Ui.BOLD : Ui.REGULAR);
        p.setTextSize(size);
        float w = p.measureText(s);
        if (w > maxW) p.setTextSize(size * maxW / w);
        p.setColor(color);
        p.setTextAlign(centre ? Paint.Align.CENTER : Paint.Align.LEFT);
        c.drawText(s, x, y, p);
        p.setTextAlign(Paint.Align.LEFT);
    }
}
