package io.github.kmmarin.treaddash.raceui;

import android.content.Context;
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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import io.github.kmmarin.treaddash.race.Bests;
import io.github.kmmarin.treaddash.race.Bot;
import io.github.kmmarin.treaddash.race.Fmt;
import io.github.kmmarin.treaddash.race.Keys;
import io.github.kmmarin.treaddash.race.PaceHint;
import io.github.kmmarin.treaddash.race.Race;
import io.github.kmmarin.treaddash.race.RaceEvent;
import io.github.kmmarin.treaddash.race.Result;
import io.github.kmmarin.treaddash.race.Session;
import io.github.kmmarin.treaddash.race.Spec;
import io.github.kmmarin.treaddash.race.Track;

/**
 * The race screen, all Canvas: top-down 400 m oval (whole track or a follow camera), mini-map and race strip,
 * banners, countdown, ticker, standings panel, results. Interpolates between the 1 Hz log ticks for 60 fps.
 */
final class RaceView extends View {
    final RaceHost m;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF rf = new RectF();
    final Path path = new Path();
    final double[] xy = new double[2];

    // smoothing
    double dispT, dispD;
    long lastNs;
    float camX, camY;
    boolean camInit;
    final HashMap<String, Float> lanes = new HashMap<String, Float>();
    final HashMap<String, float[]> trails = new HashMap<String, float[]>();
    final HashMap<String, Integer> trailN = new HashMap<String, Integer>();
    static final int TRAIL = 40;

    // banners
    static final class Banner { RaceEvent e; long at; Banner(RaceEvent e, long at) { this.e = e; this.at = at; } }
    final ArrayList<Banner> banners = new ArrayList<Banner>();
    long quitArmed;

    // hit boxes
    final RectF bCam = new RectF(), bMenu = new RectF(), bAgain = new RectF(), bTrack = new RectF(), bDash = new RectF();

    // snapshot taken under the engine lock
    static final class Snap {
        Race race; Spec spec; Race.State state; String prompt = "", ticker = "";
        List<Race.Entry> st = new ArrayList<Race.Entry>();
        double kph, segLen, segD0, segT0, T, D, startKph, climb, segC0, avgKph;
        boolean paused, active, segWork; Spec.Unit unit; Spec.Seg seg; int segIdx, segCount;
        Result result; List<Race.SegResult> segRes = new ArrayList<Race.SegResult>();
        double pr; String status;
        String hint = ""; boolean hintOn; int hintPlace; double preKph;
    }

    RaceView(RaceHost m) {
        super(m);
        this.m = m;
        setBackgroundColor(Ui.BG);
    }

    void reset() {
        dispT = 0; dispD = 0; lastNs = 0; camInit = false;
        lanes.clear(); trails.clear(); trailN.clear(); banners.clear(); quitArmed = 0;
    }

    void event(RaceEvent e) {
        if (e.kind == RaceEvent.TICKER || e.kind == RaceEvent.COUNT) return;
        banners.add(new Banner(e, System.currentTimeMillis()));
        while (banners.size() > 3) banners.remove(0);
    }

    // ------------------------------------------------------------------ frame

    @Override
    protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        double dt = lastNs == 0 ? 0 : Math.min(0.1, (now - lastNs) / 1e9);
        lastNs = now;
        Snap s = snapshot(dt);
        int W = getWidth(), H = getHeight();
        float u = Math.min(H / 1080f, W / 1100f);
        float panelW = W >= 1500 ? 600 * u : Math.max(420 * u, W * 0.36f);
        if (W < 900) panelW = W * 0.42f;
        float tickerH = 64 * u;
        float tw = W - panelW, th = H - tickerH;
        bTrack.set(0, 0, tw, th);
        if (s == null) {
            text(c, "No race. Tap to go back to the dashboard.", tw / 2, th / 2, 40 * u, Ui.MUTED, Paint.Align.CENTER, false);
            postInvalidateOnAnimation();
            return;
        }
        drawTrack(c, s, 0, 0, tw, th, u);
        drawStrip(c, s, 16 * u, th - 70 * u, tw - 32 * u, 54 * u, u);
        drawBanners(c, s, tw, th, u);
        drawTicker(c, s, 0, th, tw, tickerH, u);
        drawPanel(c, s, tw, 0, panelW, H, u);
        if (s.state == Race.State.FINISHED || (s.state == Race.State.ABORTED && s.result != null)) drawResults(c, s, 0, 0, tw, H, u);
        else if (s.state == Race.State.ABORTED) {
            overlayCard(c, tw / 2, th / 2, u, "Race stopped", s.prompt, "", Race.BAD);
            button(c, bAgain, tw / 2 - 160 * u, th / 2 + 120 * u, 320 * u, 90 * u, "Race again", 0xFF0B7A55, u);
        }
        postInvalidateOnAnimation();
    }

    Snap snapshot(double dt) {
        Snap s = new Snap();
        synchronized (m.eng) {
            Race r = m.eng.race;
            if (r == null) return null;
            Session ss = m.eng.s;
            s.race = r; s.spec = r.spec; s.state = r.state; s.prompt = r.prompt; s.ticker = r.ticker;
            s.kph = ss.kph; s.paused = ss.paused(); s.active = ss.active; s.startKph = r.startKph;
            s.status = m.eng.status;
            s.hint = r.hintLine(); s.preKph = r.preKph;
            s.hintOn = r.hint != null && r.hint.onPace; s.hintPlace = r.hint == null ? 0 : r.hint.place;
            Spec.Seg g = r.curSeg();
            s.seg = g; s.segIdx = r.seg; s.segCount = r.spec.segs.size(); s.segWork = g.work; s.unit = g.unit;
            s.segLen = g.len; s.segD0 = r.segD0; s.segT0 = r.segT0; s.segC0 = r.segC0;
            s.result = r.result; s.segRes = new ArrayList<Race.SegResult>(r.segResults);
            s.pr = r.spec.fieldDist > 0 ? r.bests.prFor(r.spec.fieldDist) : 0;
            boolean running = r.state == Race.State.RUNNING;
            double baseT = r.t(), baseD = r.d();
            double extra = 0;
            if (running && ss.moving()) extra = Math.min(1.5, (System.currentTimeMillis() - m.eng.tickWallMs) / 1000.0 * m.eng.rate);
            double tgtT = baseT + extra, tgtD = baseD + ss.kph / 3.6 * extra;
            if (r.state == Race.State.FINISHED && r.result != null) { tgtT = r.t(); tgtD = r.d(); }
            if (!running && r.state != Race.State.FINISHED && r.state != Race.State.ABORTED) { tgtT = 0; tgtD = 0; }
            double rate = m.eng.rate;
            if (Math.abs(tgtT - dispT) > 4 * Math.max(1, rate * 0.1) || tgtT < dispT - 2) { dispT = tgtT; dispD = tgtD; }
            else {
                if (running && ss.moving()) { dispT += dt * rate; dispD += ss.kph / 3.6 * dt * rate; }
                dispT += (tgtT - dispT) * Math.min(1, dt * 6);
                dispD += (tgtD - dispD) * Math.min(1, dt * 6);
            }
            if (!running) { dispT = tgtT; dispD = tgtD; }
            s.T = dispT; s.D = Math.max(0, dispD);
            s.climb = r.samples.isEmpty() ? 0 : r.samples.get(r.samples.size() - 1)[3];
            s.avgKph = s.T > 0 ? s.D / s.T * 3.6 : 0;
            if (running || r.state == Race.State.ARMED || r.state == Race.State.COUNTDOWN) s.st = r.standings(s.T, s.D);
            else s.st = r.standings(r.t(), r.d());
        }
        return s;
    }

    // ------------------------------------------------------------------ track

    /** track position of race distance d: continuous, the first segment ends on the finish line when it's a race */
    double trackPos(Snap s, double d) {
        Spec.Seg first = s.spec.segs.get(0);
        double off = first.unit == Spec.Unit.DIST ? Track.startOffset(first.len) : 0;
        double v = (off + d) % 400;
        return v < 0 ? v + 400 : v;
    }

    void drawTrack(Canvas c, Snap s, float x0, float y0, float w, float h, float u) {
        c.save();
        c.clipRect(x0, y0, x0 + w, y0 + h);
        // stadium surroundings
        p.setShader(new LinearGradient(0, y0, 0, y0 + h, 0xFF0A1016, 0xFF05080B, Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.FILL);
        c.drawRect(x0, y0, x0 + w, y0 + h, p);
        p.setShader(null);
        boolean follow = m.follow;
        float half = (float) (Track.STRAIGHT / 2);
        float rOut = (float) (Track.R - 0.3 + Track.LANES * Track.LANE_W) + 2.5f;
        float scale;
        // runner world position
        Race.Entry you = null;
        for (Race.Entry e : s.st) if (e.bot == null) you = e;
        Track.xy(trackPos(s, s.D), lane("You", 1), xy);
        float yx = (float) xy[0], yy = (float) xy[1];
        float cx, cy;
        if (follow) {
            scale = w / 62f;
            if (!camInit) { camX = yx; camY = yy; camInit = true; }
            camX += (yx - camX) * 0.18f; camY += (yy - camY) * 0.18f;
            cx = x0 + w / 2 - camX * scale; cy = y0 + h * 0.48f - camY * scale;
        } else {
            scale = Math.min((w - 40 * u) / (2 * half + 2 * rOut), (h - 150 * u) / (2 * rOut));
            cx = x0 + w / 2; cy = y0 + (h - 80 * u) / 2;
        }
        c.save();
        c.translate(cx, cy);
        c.scale(scale, scale);
        float kerb = (float) (Track.R - 0.3);
        float outer = (float) (kerb + Track.LANES * Track.LANE_W);
        // apron, track, infield
        p.setColor(0xFF1B2128); stadium(c, half, outer + 2.2f);
        p.setColor(0xFF6A2B22); stadium(c, half, outer);
        p.setColor(0xFF0E2A1D); stadium(c, half, kerb);
        // infield stripes
        c.save();
        path.reset();
        rf.set(-half - kerb, -kerb, half + kerb, kerb);
        path.addRoundRect(rf, kerb, kerb, Path.Direction.CW);
        c.clipPath(path);
        p.setColor(0xFF113321);
        for (float x = -half - kerb; x < half + kerb; x += 12) c.drawRect(x, -kerb, x + 6, kerb, p);
        // infield logo text
        worldText(c, "TREADRACE", 0, 4.5f, 13 * scale, 0x2229E6FF, scale);
        c.restore();
        // lane lines
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(0.08f, 1.4f / scale));
        p.setColor(0x88E8E0D8);
        for (int i = 0; i <= Track.LANES; i++) {
            float r = (float) (kerb + i * Track.LANE_W);
            rf.set(-half - r, -r, half + r, r);
            c.drawRoundRect(rf, r, r, p);
        }
        // kerb
        p.setStrokeWidth(Math.max(0.25f, 3f / scale));
        p.setColor(0xFFDADFE6);
        rf.set(-half - kerb, -kerb, half + kerb, kerb);
        c.drawRoundRect(rf, kerb, kerb, p);
        p.setStyle(Paint.Style.FILL);
        // 100 m markers
        for (int k = 1; k < 4; k++) {
            Track.xy(k * 100, Track.LANES + 1.3, xy);
            worldText(c, String.valueOf(k * 100), (float) xy[0], (float) xy[1] + 0.9f, follow ? 26 * u : 20 * u, 0xAAFFFFFF, scale);
            tick(c, k * 100, kerb, outer, 0x99FFFFFF, Math.max(0.15f, 2f / scale));
        }
        // finish line: checkered
        checker(c, half, kerb, outer);
        // start line of this race (if not on the finish line) and the end of the current segment
        double so = trackPos(s, 0);
        if (so > 0.5 && so < 399.5) tick(c, so, kerb, outer, 0xFF29E6FF, Math.max(0.25f, 3f / scale));
        if (s.unit == Spec.Unit.DIST && s.segWork && s.spec.segs.size() > 1) {
            double se = trackPos(s, s.segD0 + s.segLen);
            if (se > 0.5 && se < 399.5) tick(c, se, kerb, outer, 0xFFFFC107, Math.max(0.3f, 4f / scale));
        }
        // lap board in the infield
        if (s.unit == Spec.Unit.DIST && s.segWork) {
            int togo = Track.lapsToGo(Math.max(0, s.D - s.segD0), s.segLen);
            String board = togo == 0 ? "FINISH" : togo <= 1 && s.state == Race.State.RUNNING ? "BELL" : togo + (togo == 1 ? " LAP" : " LAPS");
            worldText(c, board, 0, -kerb * 0.35f, Math.min(60 * u, 7 * scale), togo <= 1 ? 0xCCFFC107 : 0x88FFFFFF, scale);
        }
        // runners: lanes, trails, dots
        layoutLanes(s);
        float dot = follow ? 0.6f : Math.max(0.9f, 7.5f * u / scale);
        for (int pass = 0; pass < 2; pass++) {
            for (int i = s.st.size() - 1; i >= 0; i--) {
                Race.Entry e = s.st.get(i);
                boolean isYou = e.bot == null;
                if ((pass == 1) != isYou) continue;
                if (!isYou && !s.segWork) continue;
                Track.xy(trackPos(s, e.d), lane(e.name, 1), xy);
                float x = (float) xy[0], y = (float) xy[1];
                trail(c, e.name, x, y, e.color, dot, s.state == Race.State.RUNNING);
                runner(c, e, x, y, dot, scale, follow, u);
            }
        }
        // labels: you first, then by position; skip any that would overlap one already drawn
        labelRects.clear();
        boolean pre = s.state == Race.State.ARMED || s.state == Race.State.COUNTDOWN;
        for (int pass = 0; pass < 2; pass++) {
            for (Race.Entry e : s.st) {
                boolean isYou = e.bot == null;
                if ((pass == 0) != isYou || (!isYou && (!s.segWork || pre))) continue;
                Track.xy(trackPos(s, e.d), lane(e.name, 1), xy);
                label(c, e, (float) xy[0], (float) xy[1], dot, scale, follow, u);
            }
        }
        c.restore();
        // mini-map in follow mode
        if (follow) miniMap(c, s, x0 + 16 * u, y0 + 16 * u, 330 * u, 170 * u);
        c.restore();
        // camera button
        button(c, bCam, x0 + w - 230 * u, y0 + 16 * u, 214 * u, 70 * u, follow ? "Whole track" : "Follow cam", 0xCC222C38, u);
        // centre card before the start
        if (s.state == Race.State.ARMED || s.state == Race.State.COUNTDOWN) startCard(c, s, w / 2, h * 0.42f, u);
        if (s.paused && s.state == Race.State.RUNNING) overlayCard(c, w / 2, h * 0.42f, u, "PAUSED", "Resume on the console: the race clock is frozen", "", Race.WARN);
        else if (s.state == Race.State.RUNNING && s.hint.length() > 0) hintPill(c, s, x0 + w / 2, y0 + h - 168 * u, w - 60 * u, u);
    }

    void stadium(Canvas c, float half, float r) {
        rf.set(-half - r, -r, half + r, r);
        c.drawRoundRect(rf, r, r, p);
    }

    void tick(Canvas c, double s, float kerb, float outer, int color, float sw) {
        double[] a = new double[2], b = new double[2];
        Track.xy(s, 0.25, a);
        Track.xy(s, Track.LANES + 0.25, b);
        p.setColor(color);
        p.setStrokeWidth(sw);
        p.setStyle(Paint.Style.STROKE);
        c.drawLine((float) a[0], (float) a[1], (float) b[0], (float) b[1], p);
        p.setStyle(Paint.Style.FILL);
    }

    void checker(Canvas c, float half, float kerb, float outer) {
        float sq = 0.61f;
        for (int row = 0; row < 2; row++) {
            for (float y = kerb; y < outer - 0.01f; y += sq) {
                int k = (int) Math.round((y - kerb) / sq) + row;
                p.setColor(k % 2 == 0 ? 0xFFFFFFFF : 0xFF111111);
                c.drawRect(half - sq + row * sq, y, half + row * sq, Math.min(outer, y + sq), p);
            }
        }
    }

    float lane(String name, float def) {
        Float f = lanes.get(name);
        return f == null ? def : f;
    }

    /** lane 1 by default; step out one lane when someone is just ahead in yours (passing), eased per frame */
    void layoutLanes(Snap s) {
        List<Race.Entry> st = s.st;
        int n = st.size();
        int[] target = new int[n];
        boolean start = s.state == Race.State.ARMED || s.state == Race.State.COUNTDOWN;
        for (int i = 0; i < n; i++) {
            if (start) { target[i] = st.get(i).bot == null ? 1 : 2 + i % 7; continue; }
            int l = 1;
            boolean moved = true;
            while (moved && l < 8) {
                moved = false;
                for (int j = 0; j < i; j++) {
                    if (target[j] == l && Math.abs(st.get(j).d - st.get(i).d) < 2.2) { l++; moved = true; break; }
                }
            }
            target[i] = l;
        }
        for (int i = 0; i < n; i++) {
            String k = st.get(i).name;
            Float cur = lanes.get(k);
            float v = cur == null ? target[i] : cur + (target[i] - cur) * 0.06f;
            lanes.put(k, v);
        }
    }

    void trail(Canvas c, String name, float x, float y, int color, float dot, boolean add) {
        float[] t = trails.get(name);
        if (t == null) { t = new float[TRAIL * 2]; trails.put(name, t); trailN.put(name, 0); }
        int n = trailN.get(name);
        if (add) {
            if (n > 0 && Math.hypot(t[(n - 1) % TRAIL * 2] - x, t[(n - 1) % TRAIL * 2 + 1] - y) > 30) n = 0;   // jumped
            if (n == 0 || Math.hypot(t[(n - 1) % TRAIL * 2] - x, t[(n - 1) % TRAIL * 2 + 1] - y) > 0.4) {
                t[n % TRAIL * 2] = x; t[n % TRAIL * 2 + 1] = y; n++;
                trailN.put(name, n);
            }
        }
        int cnt = Math.min(n, TRAIL);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 1; i < cnt; i++) {
            int a = (n - cnt + i - 1) % TRAIL, b = (n - cnt + i) % TRAIL;
            int alpha = (int) (120.0 * i / cnt);
            p.setColor((color & 0x00FFFFFF) | (alpha << 24));
            p.setStrokeWidth(dot * 0.9f * i / cnt);
            c.drawLine(t[a * 2], t[a * 2 + 1], t[b * 2], t[b * 2 + 1], p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    void runner(Canvas c, Race.Entry e, float x, float y, float dot, float scale, boolean follow, float u) {
        boolean isYou = e.bot == null;
        boolean ghost = e.bot != null && e.bot.kind == Bot.Kind.GHOST;
        boolean pacer = e.bot != null && e.bot.kind == Bot.Kind.PACER;
        if (isYou) {
            float pulse = (float) (0.5 + 0.5 * Math.sin(System.nanoTime() / 2.2e8));
            p.setColor(0x4029E6FF);
            c.drawCircle(x, y, dot * (1.8f + 0.6f * pulse), p);
        }
        if (ghost) {
            p.setColor(0x66CFD8DC);
            c.drawCircle(x, y, dot, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dot * 0.25f);
            p.setPathEffect(new DashPathEffect(new float[]{dot * 0.5f, dot * 0.4f}, 0));
            p.setColor(0xDDFFFFFF);
            c.drawCircle(x, y, dot, p);
            p.setPathEffect(null);
            p.setStyle(Paint.Style.FILL);
        } else if (pacer) {
            path.reset();
            path.moveTo(x, y - dot * 1.3f); path.lineTo(x + dot * 1.1f, y); path.lineTo(x, y + dot * 1.3f); path.lineTo(x - dot * 1.1f, y); path.close();
            p.setColor(e.color);
            c.drawPath(path, p);
        } else {
            p.setColor(0xFF000000);
            c.drawCircle(x, y, dot * 1.18f, p);
            p.setColor(e.color);
            c.drawCircle(x, y, dot, p);
        }
    }

    final ArrayList<RectF> labelRects = new ArrayList<RectF>();

    void label(Canvas c, Race.Entry e, float x, float y, float dot, float scale, boolean follow, float u) {
        boolean isYou = e.bot == null;
        float ox = x, oy = y;
        // work in screen pixels around the runner: tiny world-unit text sizes render badly
        c.save();
        c.translate(x, y);
        c.scale(1 / scale, 1 / scale);
        float sd = dot * scale;
        x = 0; y = 0;
        float ts = (follow ? 26 : 19) * u;
        tp.setTypeface(Ui.BOLD);
        tp.setTextSize(ts);
        tp.setTextAlign(Paint.Align.CENTER);
        String lab = follow ? (isYou ? "YOU" : Race.first(e.name)) : (isYou ? "YOU" : initials(e.name));
        float ly = y - sd * 1.6f - ts * 0.15f;
        tp.setColor(0xCC000000);
        float lw = tp.measureText(lab);
        rf.set(x - lw / 2 - ts * 0.25f, ly - ts * 0.95f, x + lw / 2 + ts * 0.25f, ly + ts * 0.22f);
        RectF world = new RectF(rf.left / scale + ox, rf.top / scale + oy, rf.right / scale + ox, rf.bottom / scale + oy);
        for (RectF o : labelRects) if (!isYou && RectF.intersects(o, world)) { c.restore(); return; }
        labelRects.add(world);
        p.setColor(0xB0070A0E);
        c.drawRoundRect(rf, ts * 0.3f, ts * 0.3f, p);
        tp.setColor(isYou ? Race.YOU : e.color);
        c.drawText(lab, x, ly, tp);
        c.restore();
    }

    /** text at world point (x, y) with a size in screen pixels */
    void worldText(Canvas c, String s, float x, float y, float px, int color, float scale) {
        c.save();
        c.translate(x, y);
        c.scale(1 / scale, 1 / scale);
        tp.setTypeface(Ui.BOLD);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(px);
        tp.setColor(color);
        c.drawText(s, 0, px * 0.35f, tp);
        c.restore();
    }

    static String initials(String n) {
        if (n.equals("Ghost")) return "GH";
        if (n.equals("Pacer")) return "PACE";
        int i = n.indexOf(' ');
        return i > 0 ? ("" + n.charAt(0) + n.charAt(i + 1)).toUpperCase(Locale.US) : n.substring(0, Math.min(2, n.length())).toUpperCase(Locale.US);
    }

    void miniMap(Canvas c, Snap s, float x, float y, float w, float h) {
        p.setColor(0xCC0A0F14);
        rf.set(x, y, x + w, y + h);
        c.drawRoundRect(rf, 16, 16, p);
        float half = (float) (Track.STRAIGHT / 2), r = (float) (Track.R + 6);
        float sc = Math.min((w - 20) / (2 * half + 2 * r), (h - 20) / (2 * r));
        c.save();
        c.translate(x + w / 2, y + h / 2);
        c.scale(sc, sc);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(8);
        p.setColor(0xFF6A2B22);
        rf.set(-half - (float) Track.R - 4, (float) -(Track.R + 4), half + (float) Track.R + 4, (float) (Track.R + 4));
        c.drawRoundRect(rf, (float) Track.R + 4, (float) Track.R + 4, p);
        p.setStyle(Paint.Style.FILL);
        for (int i = s.st.size() - 1; i >= 0; i--) {
            Race.Entry e = s.st.get(i);
            if (e.bot != null && !s.segWork) continue;
            Track.xy(trackPos(s, e.d), 4, xy);
            p.setColor(e.bot == null ? Race.YOU : e.color);
            c.drawCircle((float) xy[0], (float) xy[1], e.bot == null ? 5.5f : 4f, p);
        }
        c.restore();
    }

    /** the race strip: everyone's progress along the current segment */
    void drawStrip(Canvas c, Snap s, float x, float y, float w, float h, float u) {
        if (!s.segWork || s.unit != Spec.Unit.DIST) return;
        p.setColor(0xB00A0F14);
        rf.set(x, y, x + w, y + h);
        c.drawRoundRect(rf, 14 * u, 14 * u, p);
        float lx = x + 70 * u, rx = x + w - 30 * u, my = y + h / 2;
        p.setColor(0xFF2A3440);
        c.drawRect(lx, my - 3 * u, rx, my + 3 * u, p);
        text(c, "0", x + 14 * u, my + 8 * u, 20 * u, Ui.MUTED, Paint.Align.LEFT, false);
        // km ticks
        double L = s.segLen;
        double step = L > 6000 ? 1000 : L > 2000 ? 500 : L > 800 ? 200 : 100;
        p.setColor(0xFF3E4A57);
        for (double k = step; k < L; k += step) {
            float tx = (float) (lx + (rx - lx) * k / L);
            c.drawRect(tx - 1, my - 10 * u, tx + 1, my + 10 * u, p);
        }
        // finish flag
        p.setColor(0xFFFFFFFF);
        c.drawRect(rx - 2 * u, my - 18 * u, rx + 2 * u, my + 18 * u, p);
        for (int i = s.st.size() - 1; i >= 0; i--) {
            Race.Entry e = s.st.get(i);
            float px = (float) (lx + (rx - lx) * Math.max(0, Math.min(1, (e.d - s.segD0) / L)));
            boolean you = e.bot == null;
            p.setColor(you ? Race.YOU : e.color);
            c.drawCircle(px, my, (you ? 11 : 8) * u, p);
        }
    }

    // ------------------------------------------------------------------ overlays

    void startCard(Canvas c, Snap s, float cx, float cy, float u) {
        if (s.state == Race.State.COUNTDOWN) {
            float pulse = (System.currentTimeMillis() % 1000) / 1000f;
            text(c, s.prompt, cx, cy + 40 * u, (240 - 60 * pulse) * u, Race.WARN, Paint.Align.CENTER, true);
            if (s.preKph > 0) {
                String set = "set " + PaceHint.k(s.preKph) + " km/h";
                fitText(c, set, cx, cy + 190 * u, cx * 2 - 80 * u, 110 * u, s.kph >= s.preKph - 0.05 ? Race.GOOD : Race.YOU, true);
                fitText(c, s.kph >= s.preKph - 0.05 ? "at race pace: hold it at GO" : "belt now " + PaceHint.k(s.kph) + " km/h: speed up before GO",cx, cy + 250 * u, cx * 2 - 80 * u, 34 * u, Ui.MUTED, false);
            }
            return;
        }
        String head = s.spec.title + (s.spec.type == Spec.Type.CHALLENGE ? "" : " · " + s.race.diff.label);
        String sub = s.active ? "Belt now " + Keys.keyPace(s.kph) + ". Starts from your current distance." : "Then speed up: the race starts after a " + Race.COUNTDOWN_S + " s countdown.";
        overlayCard(c, cx, cy, u, head, s.prompt, sub, Race.YOU);
        if (s.hint.length() > 0) hintPill(c, s, cx, cy + 190 * u, cx * 2 - 60 * u, u);
    }

    /** the pace hint: one line, big, readable from a running treadmill (green = on pace, cyan = speed up, amber = a lower place) */
    void hintPill(Canvas c, Snap s, float cx, float cy, float maxW, float u) {
        boolean pre = s.state != Race.State.RUNNING;
        int col = pre || s.hintOn ? Race.GOOD : s.hintPlace == 1 || s.hintPlace == -1 ? Race.YOU : Race.WARN;
        float size = (pre ? 40 : 52) * u;
        tp.setTypeface(Ui.BOLD);
        tp.setTextSize(size);
        float tw = tp.measureText(s.hint) + 60 * u;
        if (tw > maxW) { size *= (maxW - 60 * u) / (tw - 60 * u); tp.setTextSize(size); tw = maxW; }
        float bh = size * 1.6f;
        rf.set(cx - tw / 2, cy - bh / 2, cx + tw / 2, cy + bh / 2);
        p.setColor(0xE60A0F14);
        c.drawRoundRect(rf, bh / 2, bh / 2, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3 * u);
        p.setColor(col);
        c.drawRoundRect(rf, bh / 2, bh / 2, p);
        p.setStyle(Paint.Style.FILL);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setColor(col);
        c.drawText(s.hint, cx, cy + size * 0.35f, tp);
    }

    void overlayCard(Canvas c, float cx, float cy, float u, String a, String b, String sub, int color) {
        tp.setTypeface(Ui.BOLD);
        float w = 980 * u, h = (sub.length() > 0 ? 300 : 240) * u;
        w = Math.min(w, cx * 2 - 40 * u);
        rf.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        p.setColor(0xE0101820);
        c.drawRoundRect(rf, 28 * u, 28 * u, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3 * u);
        p.setColor(color);
        c.drawRoundRect(rf, 28 * u, 28 * u, p);
        p.setStyle(Paint.Style.FILL);
        fitText(c, a, cx, cy - h / 2 + 76 * u, w - 60 * u, 54 * u, Ui.TEXT, true);
        fitText(c, b, cx, cy + 30 * u, w - 60 * u, 66 * u, color, true);
        if (sub.length() > 0) fitText(c, sub, cx, cy + h / 2 - 40 * u, w - 60 * u, 30 * u, Ui.MUTED, false);
    }

    void drawBanners(Canvas c, Snap s, float w, float h, float u) {
        long now = System.currentTimeMillis();
        for (int i = banners.size() - 1; i >= 0; i--) if (now - banners.get(i).at > 3200) banners.remove(i);
        float y = 120 * u;
        for (int i = banners.size() - 1; i >= 0; i--) {
            Banner b = banners.get(i);
            float age = (now - b.at) / 1000f;
            float a = age < 0.15f ? age / 0.15f : age > 2.7f ? Math.max(0, (3.2f - age) / 0.5f) : 1f;
            boolean big = b.e.big();
            float size = (big ? 46 : 32) * u * (age < 0.15f ? 1.25f - age : 1f);
            tp.setTypeface(Ui.BOLD);
            tp.setTextSize(size);
            float tw = Math.min(w - 60 * u, tp.measureText(b.e.text) + 60 * u);
            if (tp.measureText(b.e.text) + 60 * u > w - 60 * u) { size *= (w - 120 * u) / tp.measureText(b.e.text); tp.setTextSize(size); }
            float bh = size * 1.7f;
            rf.set(w / 2 - tw / 2, y, w / 2 + tw / 2, y + bh);
            p.setColor(((int) (a * 0xE0) << 24) | 0x0C1218);
            c.drawRoundRect(rf, bh / 2, bh / 2, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3 * u);
            p.setColor(((int) (a * 255) << 24) | (b.e.color & 0xFFFFFF));
            c.drawRoundRect(rf, bh / 2, bh / 2, p);
            p.setStyle(Paint.Style.FILL);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setColor(((int) (a * 255) << 24) | (b.e.color & 0xFFFFFF));
            c.drawText(b.e.text, w / 2, y + bh * 0.66f, tp);
            y += bh + 14 * u;
        }
    }

    void drawTicker(Canvas c, Snap s, float x, float y, float w, float h, float u) {
        p.setColor(0xFF0C1117);
        c.drawRect(x, y, x + w, y + h, p);
        p.setColor(Race.YOU);
        c.drawRect(x, y, x + 8 * u, y + h, p);
        String t = s.ticker.length() > 0 ? s.ticker : s.status;
        fitTextLeft(c, t, x + 26 * u, y + h * 0.66f, w - 50 * u, 30 * u, 0xFFD5DEE7);
    }

    // ------------------------------------------------------------------ panel

    void drawPanel(Canvas c, Snap s, float x, float y, float w, float h, float u) {
        p.setColor(Ui.PANEL);
        c.drawRect(x, y, x + w, y + h, p);
        float pad = 22 * u, cx = x + pad, cw = w - 2 * pad;
        float yy = y + 54 * u;
        String title = s.spec.title + (s.spec.type == Spec.Type.CHALLENGE ? "" : " · " + s.race.diff.label);
        fitTextLeft(c, title, cx, yy, cw, 36 * u, Ui.TEXT);
        yy += 40 * u;
        String sub;
        if (s.spec.type == Spec.Type.CHALLENGE) sub = MenuScreen.cap(s.spec.tier.name()) + " challenge" + (s.segCount > 1 ? " · " + s.seg.label : "");
        else if (s.spec.type == Spec.Type.INTERVALS) sub = s.seg.label + " · Gauntlet";
        else sub = "PR " + Fmt.dur(s.pr) + " · seed " + s.race.seed;
        fitTextLeft(c, sub, cx, yy, cw, 24 * u, Ui.MUTED);
        yy += 20 * u;
        // clock
        double segT = Math.max(0, s.T - s.segT0);
        String clock = clock(s.spec.segs.size() > 1 ? segT : s.T);
        if (s.unit == Spec.Unit.TIME && s.segWork) clock = clock(Math.max(0, s.segLen - segT));
        if (s.state == Race.State.FINISHED && s.result != null) clock = clock(s.result.time);
        fitTextLeft(c, clock, cx, yy + 96 * u, cw, 104 * u, s.paused ? Race.WARN : Ui.TEXT);
        yy += 120 * u;
        if (s.spec.type == Spec.Type.CHALLENGE) yy = challengePanel(c, s, cx, yy, cw, u);
        else yy = standingsPanel(c, s, cx, yy, cw, u);
        // you
        float by = h - 330 * u;
        if (yy < by) {
            p.setColor(Ui.PANEL2);
            rf.set(cx - 8 * u, by, cx + cw + 8 * u, by + 210 * u);
            c.drawRoundRect(rf, 18 * u, 18 * u, p);
            text(c, "YOU NOW", cx + 10 * u, by + 34 * u, 20 * u, Ui.MUTED, Paint.Align.LEFT, false);
            fitTextLeft(c, Keys.keyPace(s.kph), cx + 10 * u, by + 108 * u, cw * 0.56f, 76 * u, Race.YOU);
            String r1, r2;
            if (s.unit == Spec.Unit.DIST) {
                double left = Math.max(0, s.segLen - (s.D - s.segD0));
                r1 = Fmt.left(true, left) + " to go";
                int lt = Track.lapsToGo(s.D - s.segD0, s.segLen), lapsAll = (int) Math.ceil(s.segLen / 400 - 1e-9);
                r2 = "Lap " + Math.max(1, Math.min(lapsAll, lapsAll - lt + 1)) + "/" + lapsAll;
                if (s.kph > 1 && s.state == Race.State.RUNNING) r2 += " · proj " + Fmt.dur(Math.max(0, s.T - s.segT0) + left / (s.kph / 3.6));
            } else if (s.unit == Spec.Unit.TIME) {
                r1 = Fmt.km(Math.max(0, s.D - s.segD0)) + " km";
                r2 = s.kph > 1 ? "proj " + Fmt.km(s.D - s.segD0 + s.kph / 3.6 * Math.max(0, s.segLen - segT)) + " km" : "";
            } else {
                r1 = String.format(Locale.US, "%.1f of %.0f m up", Math.max(0, s.climb - s.segC0), s.segLen);
                r2 = s.seg.check == Spec.Check.CLIMB ? Fmt.dur(Math.max(0, s.seg.target - segT)) + " left" : "";
            }
            fitTextRight(c, r1, cx + cw, by + 62 * u, cw * 0.4f, 30 * u, Ui.TEXT);
            fitTextRight(c, r2, cx + cw, by + 102 * u, cw * 0.4f, 22 * u, Ui.MUTED);
            String avg = s.avgKph > 1 ? "avg " + Keys.keyPace(s.avgKph) : "";
            if (s.spec.type != Spec.Type.CHALLENGE && s.race.surgesCalled > 0) avg += "   surges covered " + s.race.surgesCovered + "/" + s.race.surgesCalled;
            fitTextLeft(c, avg, cx + 10 * u, by + 170 * u, cw - 20 * u, 24 * u, Ui.MUTED);
        }
        // buttons
        float bw = (cw - 16 * u) / 2;
        // 0.18: one camera button (top right of the track); Menu asks for a second tap while a race is on (shown in red)
        boolean confirm = quitArmed > 0 && System.currentTimeMillis() - quitArmed < 3000;
        button(c, bMenu, cx, h - 104 * u, bw, 84 * u, confirm ? "Tap again to quit" : "Menu", confirm ? 0xFF8A1F1F : Ui.BTN, u);
        button(c, bDash, cx + bw + 16 * u, h - 104 * u, bw, 84 * u, "Dashboard", Ui.BTN, u);
    }

    float standingsPanel(Canvas c, Snap s, float cx, float yy, float cw, float u) {
        if (!s.segWork) {
            text(c, "Recover: " + s.seg.label, cx, yy + 40 * u, 30 * u, Race.WARN, Paint.Align.LEFT, true);
            yy += 70 * u;
            for (Race.SegResult r : s.segRes) {
                if (!r.work) continue;
                int place = 0;
                for (int k = 0; k < r.order.size(); k++) if (r.order.get(k).you) place = k + 1;
                text(c, r.label + ": " + Race.ordinal(place) + "  " + Fmt.dur(r.time), cx, yy + 30 * u, 26 * u, place == 1 ? Race.GOOD : Ui.TEXT, Paint.Align.LEFT, false);
                yy += 38 * u;
            }
            return yy;
        }
        float rh = Math.min(66 * u, (getHeight() - 360 * u - yy) / Math.max(1, s.st.size()));
        for (Race.Entry e : s.st) {
            boolean you = e.bot == null;
            if (you) {
                p.setColor(0x3329E6FF);
                rf.set(cx - 8 * u, yy, cx + cw + 8 * u, yy + rh - 4 * u);
                c.drawRoundRect(rf, 12 * u, 12 * u, p);
            }
            float mid = yy + rh * 0.62f;
            text(c, String.valueOf(e.pos), cx + 18 * u, mid, rh * 0.5f, Ui.MUTED, Paint.Align.CENTER, true);
            p.setColor(you ? Race.YOU : e.color);
            rf.set(cx + 40 * u, yy + rh * 0.18f, cx + 50 * u, yy + rh * 0.78f);
            c.drawRoundRect(rf, 4 * u, 4 * u, p);
            String nm = you ? "You" : e.name;
            fitTextLeft(c, nm, cx + 62 * u, mid - (you ? 0 : rh * 0.08f), cw * 0.42f, rh * 0.42f, you ? Race.YOU : Ui.TEXT);
            if (!you && e.bot != null) fitTextLeft(c, e.bot.nick, cx + 62 * u, yy + rh * 0.9f, cw * 0.42f, rh * 0.24f, Ui.MUTED);
            String gap, pace;
            int gc;
            if (you) { gap = "-"; gc = Ui.MUTED; pace = Keys.keyPace(s.kph); }
            else {
                if (e.finished && s.state != Race.State.FINISHED) gap = "done " + Fmt.dur(e.finishT);
                else if (s.state == Race.State.FINISHED) gap = gapText(e.gapS);
                else gap = gapText(e.gapS) + String.format(Locale.US, " · %.0f m", Math.abs(e.gapM));
                gc = e.gapS > 0 ? 0xFFFF8A80 : 0xFF9CE29C;
                pace = e.finished ? "" : Keys.keyPace(e.kph);
            }
            text(c, gap, cx + cw, mid - rh * 0.1f, rh * 0.36f, gc, Paint.Align.RIGHT, true);
            text(c, pace, cx + cw, yy + rh * 0.9f, rh * 0.26f, Ui.MUTED, Paint.Align.RIGHT, false);
            yy += rh;
        }
        return yy;
    }

    float challengePanel(Canvas c, Snap s, float cx, float yy, float cw, float u) {
        Spec.Seg g = s.seg;
        Race.Entry pacer = null;
        for (Race.Entry e : s.st) if (e.bot != null) pacer = e;
        if (!g.work) {
            text(c, g.label + ": easy", cx, yy + 44 * u, 34 * u, Race.WARN, Paint.Align.LEFT, true);
            yy += 70 * u;
        } else {
            String target;
            switch (g.check) {
                case TIME_UNDER: target = "Target " + Fmt.dur(g.target) + " for " + g.lenText(); break;
                case HOLD: target = "Hold " + Keys.keyPace(g.target) + " for " + g.lenText(); break;
                case DIST_OVER: target = "Goal " + Fmt.length(true, g.target) + " in " + g.lenText(); break;
                case CLIMB: target = "Climb " + (int) g.len + " m in " + Fmt.length(false, g.target); break;
                case NEG_SPLIT: target = "Second half faster than the first"; break;
                case EVEN: target = "Every km within ±" + (int) g.target + " s"; break;
                default: target = g.label;
            }
            fitTextLeft(c, target, cx, yy + 34 * u, cw, 30 * u, Ui.TEXT);
            yy += 52 * u;
            if (g.pacerKph > 0) fitTextLeft(c, Keys.needText(g.pacerKph), cx, yy + 22 * u, cw, 22 * u, Ui.ACCENT);
            yy += 40 * u;
            if (pacer != null && s.state == Race.State.RUNNING) {
                boolean ahead = pacer.gapM <= 0;
                String big = (ahead ? "+" : "-") + String.format(Locale.US, "%.0f m  %.1f s", Math.abs(pacer.gapM), Math.abs(pacer.gapS));
                fitTextLeft(c, big, cx, yy + 70 * u, cw, 70 * u, ahead ? Race.GOOD : Race.BAD);
                yy += 84 * u;
                text(c, ahead ? "ahead of the pacer" : "behind the pacer", cx, yy + 24 * u, 24 * u, Ui.MUTED, Paint.Align.LEFT, false);
                yy += 44 * u;
            }
        }
        // results so far: one chip per work segment
        int works = s.spec.workCount();
        if (works > 1) {
            float chip = Math.min(48 * u, (cw - 4 * u) / Math.min(works, 12) - 6 * u);
            float x = cx;
            int k = 0, done = 0;
            for (Race.SegResult r : s.segRes) {
                if (!r.work) continue;
                p.setColor(r.pass == null ? Ui.MUTED : r.pass ? Race.GOOD : Race.BAD);
                c.drawCircle(x + chip / 2, yy + chip / 2, chip / 2.2f, p);
                x += chip + 6 * u; k++; done++;
                if (k % 12 == 0) { x = cx; yy += chip + 6 * u; }
            }
            for (int i = done; i < works && i < 24; i++) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2 * u);
                p.setColor(0xFF4A5663);
                c.drawCircle(x + chip / 2, yy + chip / 2, chip / 2.2f, p);
                p.setStyle(Paint.Style.FILL);
                x += chip + 6 * u; k++;
                if (k % 12 == 0) { x = cx; yy += chip + 6 * u; }
            }
            yy += chip + 14 * u;
            Race.SegResult last = null;
            for (Race.SegResult r : s.segRes) if (r.work) last = r;
            if (last != null) { fitTextLeft(c, "Last: " + last.label + " " + last.detail, cx, yy + 24 * u, cw, 24 * u, Ui.MUTED); yy += 40 * u; }
        }
        return yy;
    }

    // ------------------------------------------------------------------ results

    void drawResults(Canvas c, Snap s, float x, float y, float w, float h, float u) {
        Result r = s.result;
        p.setColor(0xF2070A0E);
        c.drawRect(x, y, x + w, y + h, p);
        float cx = x + w / 2, pad = 60 * u, left = x + pad, cw = w - 2 * pad;
        float yy = y + 110 * u;
        String head;
        int hc;
        if (r.dnf) { head = "DNF"; hc = Race.BAD; }
        else if ("challenge".equals(r.type)) { head = r.pass ? "PASS" : "FAIL"; hc = r.pass ? Race.GOOD : Race.BAD; }
        else { head = Race.ordinal(r.place) + (r.place == 1 ? "  WINNER" : ""); hc = r.place == 1 ? Race.GOOD : Ui.TEXT; }
        text(c, head, left, yy, 110 * u, hc, Paint.Align.LEFT, true);
        String sub = s.spec.title + (r.difficulty.length() > 0 ? " · " + r.difficulty : "");
        text(c, sub, x + w - pad, yy - 50 * u, 36 * u, Ui.TEXT, Paint.Align.RIGHT, true);
        String timeLine = "challenge".equals(r.type) ? r.metricText : Fmt.dur(r.time);
        text(c, timeLine, x + w - pad, yy + 4 * u, 44 * u, Race.YOU, Paint.Align.RIGHT, true);
        yy += 60 * u;
        if (r.pr) {
            float bw = 300 * u;
            rf.set(left, yy, left + bw, yy + 64 * u);
            p.setColor(0xFFFFC83D);
            c.drawRoundRect(rf, 32 * u, 32 * u, p);
            text(c, "NEW PR", left + bw / 2, yy + 46 * u, 40 * u, 0xFF1A1300, Paint.Align.CENTER, true);
            if (r.prevBest > 0) text(c, "was " + Fmt.dur(r.prevBest) + "  (" + String.format(Locale.US, "-%.1f s", r.prevBest - r.time) + ")", left + bw + 24 * u, yy + 44 * u, 30 * u, Ui.TEXT, Paint.Align.LEFT, false);
            yy += 84 * u;
        }
        if ("challenge".equals(r.type)) {
            fitTextLeft(c, r.marginText, left, yy + 40 * u, cw, 40 * u, hc);
            yy += 64 * u;
            if (r.badge.length() > 0) {
                medal(c, left + 50 * u, yy + 125 * u, 48 * u, Ui.tierColor(r.tier));
                fitTextLeft(c, "Badge: " + r.badge, left + 120 * u, yy + 138 * u, cw - 120 * u, 36 * u, Ui.tierColor(r.tier));
                yy += 196 * u;
            }
            for (Race.SegResult sr : r.segs) {
                if (!sr.work || sr.pass == null) continue;
                if (yy > h - 220 * u) break;
                fitTextLeft(c, (sr.pass ? "OK    " : "MISS  ") + sr.label + "   " + sr.detail, left, yy + 30 * u, cw, 28 * u, sr.pass ? Race.GOOD : Race.BAD);
                yy += 38 * u;
            }
        } else if ("intervals".equals(r.type)) {
            text(c, "Points", left, yy + 30 * u, 28 * u, Ui.MUTED, Paint.Align.LEFT, false);
            text(c, "Reps", left + cw * 0.58f, yy + 30 * u, 28 * u, Ui.MUTED, Paint.Align.LEFT, false);
            yy += 44 * u;
            float ry = yy + 32 * u;
            for (Race.SegResult sr : r.segs) {
                if (!sr.work) continue;
                int place = 0;
                for (int i = 0; i < sr.order.size(); i++) if (sr.order.get(i).you) place = i + 1;
                text(c, sr.label + "   " + Race.ordinal(place) + "   " + Fmt.dur(sr.time), left + cw * 0.58f, ry, 28 * u, place == 1 ? Race.GOOD : Ui.TEXT, Paint.Align.LEFT, false);
                ry += 40 * u;
            }
            int k = 1;
            for (java.util.Map.Entry<String, Integer> e : r.points.entrySet()) {
                text(c, k + ".  " + e.getKey(), left, yy + 32 * u, 32 * u, e.getKey().equals("You") ? Race.YOU : Ui.TEXT, Paint.Align.LEFT, e.getKey().equals("You"));
                text(c, e.getValue() + " pts", left + cw * 0.5f, yy + 32 * u, 32 * u, Ui.TEXT, Paint.Align.RIGHT, false);
                yy += 44 * u; k++;
            }
        } else {
            text(c, "Finish order", left, yy + 30 * u, 28 * u, Ui.MUTED, Paint.Align.LEFT, false);
            yy += 46 * u;
            for (int i = 0; i < r.order.size(); i++) {
                Race.Finisher f = r.order.get(i);
                float ry = yy + 34 * u;
                p.setColor(f.color);
                c.drawCircle(left + 14 * u, ry - 11 * u, 10 * u, p);
                text(c, (i + 1) + ".  " + f.name + (f.nick.length() > 0 ? "  · " + f.nick : ""), left + 36 * u, ry, 32 * u, f.you ? Race.YOU : Ui.TEXT, Paint.Align.LEFT, f.you);
                text(c, Fmt.dur(f.time), left + cw * 0.72f, ry, 32 * u, Ui.TEXT, Paint.Align.RIGHT, false);
                double gap = r.time - f.time;      // + = finished ahead of you
                if (!f.you) text(c, gapText(gap), left + cw, ry, 30 * u, gap > 0 ? 0xFFFF8A80 : 0xFF9CE29C, Paint.Align.RIGHT, false);
                yy += 46 * u;
            }
        }
        // splits
        yy = Math.max(yy + 20 * u, h - 250 * u);
        List<Double> sp = r.kmSplits.size() >= 2 ? r.kmSplits : r.lapSplits;
        String lab = r.kmSplits.size() >= 2 ? "km" : "400 m";
        if (!sp.isEmpty()) {
            StringBuilder b = new StringBuilder("Splits (" + lab + "): ");
            for (int i = 0; i < sp.size() && i < 25; i++) { if (i > 0) b.append("  "); b.append(Fmt.dur(sp.get(i))); }
            fitTextLeft(c, b.toString(), left, yy, cw, 28 * u, Ui.TEXT);
        }
        String extra = "";
        if (r.surgesCalled > 0) extra += "Surges covered " + r.surgesCovered + "/" + r.surgesCalled + "   ";
        if (r.draftSec > 0) extra += "Drafted " + Fmt.dur(r.draftSec) + "   ";
        if (m.lastSaved.length() > 0) extra += "Saved " + m.lastSaved;
        fitTextLeft(c, extra, left, yy + 44 * u, cw, 24 * u, Ui.MUTED);
        float bw = 340 * u;
        button(c, bAgain, cx - bw - 12 * u, h - 140 * u, bw, 96 * u, "Race again", 0xFF0B7A55, u);
        button(c, bMenu, cx + 12 * u, h - 140 * u, bw, 96 * u, "Menu", Ui.BTN, u);
    }

    void medal(Canvas c, float x, float y, float r, int color) {
        p.setColor(0xFF1F6FEB);
        c.drawRect(x - r * 0.75f, y - r * 2.1f, x - r * 0.15f, y - r * 0.6f, p);
        p.setColor(0xFFE5484D);
        c.drawRect(x + r * 0.15f, y - r * 2.1f, x + r * 0.75f, y - r * 0.6f, p);
        p.setColor(color);
        c.drawCircle(x, y, r, p);
        p.setColor(0x55000000);
        c.drawCircle(x, y, r * 0.68f, p);
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_UP) return true;
        float x = e.getX(), y = e.getY();
        Race.State st;
        synchronized (m.eng) { st = m.eng.race == null ? null : m.eng.race.state; }
        if (st == null) { m.shell.backToDash(); return true; }     // no race (e.g. the log source changed): any tap goes back
        boolean done = st == Race.State.FINISHED || st == Race.State.ABORTED;
        if (done && bAgain.contains(x, y)) { m.raceAgain(); return true; }
        if (bMenu.contains(x, y)) {
            // the race is over (or none): straight to the race menu; a race armed or on: first tap arms, second quits
            if (done || st == null || System.currentTimeMillis() - quitArmed < 3000) { quitArmed = 0; m.quitToPicker(); }
            else { quitArmed = System.currentTimeMillis(); invalidate(); }
            return true;
        }
        if (bDash.contains(x, y)) { m.shell.backToDash(); return true; }   // the race keeps running on the track panel
        if (bCam.contains(x, y) || (!done && bTrack.contains(x, y))) {
            m.follow = !m.follow; camInit = false; m.savePrefs();
            return true;
        }
        return true;
    }

    // ------------------------------------------------------------------ text helpers

    void button(Canvas c, RectF r, float x, float y, float w, float h, String label, int color, float u) {
        r.set(x, y, x + w, y + h);
        p.setColor(color);
        c.drawRoundRect(r, 16 * u, 16 * u, p);
        fitText(c, label, x + w / 2, y + h * 0.64f, w - 20 * u, h * 0.4f, Ui.TEXT, true);
    }

    void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align al, boolean bold) {
        tp.setTypeface(bold ? Ui.BOLD : Ui.REGULAR);
        tp.setTextSize(size);
        tp.setColor(color);
        tp.setTextAlign(al);
        c.drawText(s, x, y, tp);
    }

    void fitText(Canvas c, String s, float x, float y, float maxW, float size, int color, boolean bold) {
        tp.setTypeface(bold ? Ui.BOLD : Ui.REGULAR);
        float sz = Ui.fit(tp, s, maxW, size, size);
        text(c, s, x, y, sz, color, Paint.Align.CENTER, bold);
    }

    void fitTextLeft(Canvas c, String s, float x, float y, float maxW, float size, int color) {
        tp.setTypeface(Ui.BOLD);
        float sz = Ui.fit(tp, s, maxW, size, size);
        text(c, s, x, y, sz, color, Paint.Align.LEFT, true);
    }

    void fitTextRight(Canvas c, String s, float x, float y, float maxW, float size, int color) {
        tp.setTypeface(Ui.BOLD);
        float sz = Ui.fit(tp, s, maxW, size, size);
        text(c, s, x, y, sz, color, Paint.Align.RIGHT, true);
    }

    static String clock(double t) {
        int tenths = (int) Math.floor(t * 10 + 1e-6);
        int sec = tenths / 10;
        String base = sec >= 3600 ? sec / 3600 + ":" + two(sec % 3600 / 60) + ":" + two(sec % 60) : sec / 60 + ":" + two(sec % 60);
        return base + "." + tenths % 10;
    }

    /** "+3.2 s", "-1:05.3" (+ = ahead of you) */
    static String gapText(double g) {
        double a = Math.abs(g);
        String v = a >= 60 ? (int) (a / 60) + ":" + String.format(Locale.US, "%04.1f", a % 60) : String.format(Locale.US, "%.1f s", a);
        return (g >= 0 ? "+" : "-") + v;
    }

    static String two(int v) { return v < 10 ? "0" + v : String.valueOf(v); }
}
