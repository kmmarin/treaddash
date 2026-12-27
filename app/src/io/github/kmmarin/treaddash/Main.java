package io.github.kmmarin.treaddash;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import io.github.kmmarin.treaddash.core.Display;
import io.github.kmmarin.treaddash.core.Engine;
import io.github.kmmarin.treaddash.core.LogReplayer;
import io.github.kmmarin.treaddash.core.LogTailer;
import io.github.kmmarin.treaddash.core.Program;
import io.github.kmmarin.treaddash.core.ProgramRunner;
import io.github.kmmarin.treaddash.core.Session;

/**
 * TreadDash: display-only workout dashboard for the NordicTrack console. Reads iFit's trace log; never talks to
 * the motor, USB or iFit. Live:  am start -n io.github.kmmarin.treaddash/.Main
 * Replay: am start -S -n io.github.kmmarin.treaddash/.Main --es replay /sdcard/TreadDash/test.log --ef speed 30
 *         [--ef skip SECONDS] [--es program "name part"]
 */
public class Main extends Activity {
    static final String LOG_DIR = "/sdcard/.wolflogs";
    static final String WORKOUT_DIR = "/sdcard/TreadDash/workouts";

    final Engine eng = new Engine();
    final Handler h = new Handler();
    SharedPreferences prefs;
    ToneGenerator tone;
    int maxHr;
    boolean zonePct;                // HR zones: false = bpm cut-offs (Apple), true = % of max HR
    int[] zoneCut = io.github.kmmarin.treaddash.core.Zones.APPLE.clone();
    boolean splitHr;                // split variation overlay: HR instead of power
    int restHr;                     // resting HR (0 = unknown)
    String zonesSource, zonesDate;  // for /sdcard/TreadDash/zones.json
    io.github.kmmarin.treaddash.core.MaxHrTest shownTest;   // max HR test whose result screen was shown
    io.github.kmmarin.treaddash.core.MaxHrTest shownTestLogged;   // ... and whose result went into the history
    double goalM;
    int[] order;
    boolean[] shown;
    List<Program> programs = new ArrayList<Program>();

    // dashboard
    View dashRoot;
    TextView statusTv, banner, runnerTv, fanTv;
    String lastFan;
    WeekChip weekChip;
    LinearLayout progBox;
    ProgramCard card;
    TileGrid grid;
    final TileView[] tiles = new TileView[Display.COUNT];
    boolean onDash;
    boolean keepOn;
    boolean replaying;
    String lastBanner = "";
    Button skipBtn, stopBtn;
    // track panel (bottom-right) + the TreadRace game
    io.github.kmmarin.treaddash.raceui.RaceHost race;
    TrackPanel trackPanel;
    CompactFlowView compactFlow;
    FlowPickerView flowPicker;
    String trackMode = io.github.kmmarin.treaddash.core.TrackState.RUN;
    boolean showTrack = true;
    io.github.kmmarin.treaddash.core.TrackState lastTrack;
    // full-screen region layout (Main / Insights / Behind iPad) + editor
    int[] region, spans;
    float splitMain = io.github.kmmarin.treaddash.core.Regions.DEF_MAIN, splitTrack = io.github.kmmarin.treaddash.core.Regions.DEF_TRACK;
    float[] ipad = io.github.kmmarin.treaddash.core.Regions.DEF_IPAD.clone();
    int[] rorder;                   // tile order in the region layout (the flat grid keeps `order`)
    boolean[] rshown;               // show/hide in the region layout (the flat grid keeps `shown`)

    /** the show/hide set of the layout in use */
    boolean[] vis() { return regionModeNow() && rshown != null ? rshown : shown; }
    boolean gridPreset;             // "Grid (split-screen)" also at full width
    boolean editMode;
    boolean layoutMigrated;
    View topBar, editBar;
    LinearLayout tray;
    Button presetBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BG));
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        prefs = getSharedPreferences("treaddash", MODE_PRIVATE);
        loadProfiles();
        loadPrefs();
        try { tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 100); } catch (RuntimeException e) { tone = null; }
        race = new io.github.kmmarin.treaddash.raceui.RaceHost(this, prefs, new io.github.kmmarin.treaddash.raceui.RaceHost.Shell() {
            public void showGame(View v) { onDash = false; setContentView(v); }
            public void backToDash() {
                if (race.splitting()) setTrackMode(io.github.kmmarin.treaddash.core.TrackState.SPLITS);
                else if (race.flowing()) setTrackMode(io.github.kmmarin.treaddash.core.TrackState.FLOW);
                else if (race.racing()) setTrackMode(io.github.kmmarin.treaddash.core.TrackState.RACE);
                showDash();
            }
            public boolean sound() { return true; }
            public void profileChanged(String old) { onProfileChanged(old); }
        });
        race.attachProfiles(profiles, runLog);
        eng.sink = new io.github.kmmarin.treaddash.core.Engine.LineSink() {
            public void line(String l, boolean quiet) { race.eng.feedOne(l, quiet); }
        };
        buildDash();
        showDash();
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
        startEngine(getIntent());
        race.boot();
        loadPbs();
        backfillTrends();
        if (layoutMigrated) savePrefs();
        writeZonesFile(false);
        h.post(tick);
        if (getIntent() != null && getIntent().getBooleanExtra("pin", false)) pinToHome();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (i.getBooleanExtra("pin", false)) { pinToHome(); return; }
        if (i.hasExtra("replay") || i.hasExtra("program") || i.hasExtra("race") || i.hasExtra("challenge") || i.hasExtra("mode")) startEngine(i);
    }

    /** Asks the launcher to put a TreadDash icon on the home screen (adb: --ez pin true). The launcher shows an
     *  "Add to home screen" card; the user taps Add (or drags the icon where they want it). */
    private void pinToHome() {
        try {
            android.content.pm.ShortcutManager sm = getSystemService(android.content.pm.ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) return;
            android.graphics.drawable.Drawable d =
                    getResources().getDrawable(getResources().getIdentifier("ic_dash", "drawable", getPackageName()), null);
            android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(bm);
            d.setBounds(0, 0, 192, 192);
            d.draw(c);
            Intent launch = new Intent(Intent.ACTION_MAIN).setClassName(this, Main.class.getName())
                    .addCategory(Intent.CATEGORY_LAUNCHER);
            sm.requestPinShortcut(new android.content.pm.ShortcutInfo.Builder(this, "treaddash")
                    .setShortLabel("TreadDash").setIcon(android.graphics.drawable.Icon.createWithBitmap(bm))
                    .setIntent(launch).build(), null);
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        startEngine(getIntent());
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(tick);
        eng.stop();
        if (tone != null) tone.release();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (onDash && editMode) { setEditMode(false); return; }
        if (!onDash) showDash(); else super.onBackPressed();
    }

    void startEngine(Intent i) {
        loadPrograms();
        String replay = i == null ? null : i.getStringExtra("replay");
        eng.stop();
        resetSession();
        replaying = replay != null;
        race.resetSource(replay != null, replay != null ? i.getFloatExtra("speed", 1f) : 1);
        if (i != null && i.hasExtra("seed")) race.fixedSeed = i.getIntExtra("seed", 0);
        if (i != null && i.hasExtra("mode")) setTrackMode(i.getStringExtra("mode"));
        if (replay != null) {
            float speed = i.getFloatExtra("speed", 1f);
            float skip = i.getFloatExtra("skip", 0f);
            eng.start(new LogReplayer(replay, speed, skip, eng));
        } else {
            eng.start(new LogTailer(LOG_DIR, eng));
        }
        String pn = i == null ? null : i.getStringExtra("program");
        if (pn != null) {
            Program p = findProgram(pn);
            eng.setProgram(p == null ? null : p.copy());
            if (p != null) setTrackMode(io.github.kmmarin.treaddash.core.TrackState.WORKOUT);
        }
        if (i != null && i.getBooleanExtra("pbflash", false)) {      // demo / screenshot: a simulated NEW PR flash (nothing saved)
            pbFlashText = "NEW PR! 5k 24:50 (was 25:00, −10 s)";
            pbFlashUntil = System.currentTimeMillis() + 10000;
        }
        String rc = i == null ? null : i.getStringExtra("race"), ch = i == null ? null : i.getStringExtra("challenge");
        if (rc != null || ch != null) race.startById(rc, ch);
    }

    private void resetSession() {
        synchronized (eng) {
            eng.s.reset();
            eng.takeEvents();
            if (eng.runner != null) eng.setProgram(eng.runner.program);
        }
    }

    Program findProgram(String part) {
        String q = part.toLowerCase(Locale.US);
        for (Program p : programs) if (p.error == null && p.name.toLowerCase(Locale.US).contains(q)) return p;
        return null;
    }

    // ------------------------------------------------------------------ prefs

    // ------------------------------------------------------------------ runner profiles (0.16)

    io.github.kmmarin.treaddash.core.Profiles profiles;
    io.github.kmmarin.treaddash.core.RunLog runLog;
    String pid = io.github.kmmarin.treaddash.core.Profiles.ME;     // the active runner (prefs, pbs, zones follow it)
    int claimedWid = Integer.MIN_VALUE;                       // the live workout recorded in runs.json

    /** profiles.json (first run: the existing data becomes "Me", see Profiles.load) + runs.json */
    void loadProfiles() {
        profiles = new io.github.kmmarin.treaddash.core.Profiles(new File("/sdcard/TreadDash"));
        io.github.kmmarin.treaddash.core.Profiles.Migration mg = profiles.load(today());
        if (mg != null) {
            String s = mg.summary();
            android.util.Log.i("TreadDash", s);
            io.github.kmmarin.treaddash.core.Profiles.write(new File(profiles.dir(), "migration.txt"), today() + " " + s + "\n");
        }
        runLog = io.github.kmmarin.treaddash.core.RunLog.parse(io.github.kmmarin.treaddash.core.Profiles.read(profiles.runsFile()));
        pid = profiles.active().id;
    }

    /** a per-runner pref key: "me" keeps the old keys, others get "p.<id>.key" */
    String pk(String key) { return io.github.kmmarin.treaddash.core.Profiles.ME.equals(pid) ? key : "p." + pid + "." + key; }

    String runnerName() { return profiles == null ? "" : profiles.active().name; }

    void saveRuns() {
        final String json = runLog.toJson();
        final File f = profiles.runsFile();
        new Thread(new Runnable() { public void run() { io.github.kmmarin.treaddash.core.Profiles.write(f, json); } }, "treaddash-runs").start();
    }

    /**
     * the picker switched runners: a workout on the belt now belongs to the new runner (whatever the old runner's
     * tracker wrote for it is taken back), then the new runner's zones and PBs are loaded
     */
    void onProfileChanged(String old) {
        String now = profiles.active().id;
        synchronized (eng) {
            Session s = eng.s;
            if (!replaying && s.active && s.startTodMs >= 0) {
                if (pbTracker != null && pbTracker.undoRun()) writePbs(pid, pbStore.toJson());
                if (runLog.claim(today(), s.startTodMs, now)) saveRuns();
                claimedWid = s.workoutId;
            }
        }
        savePrefs();                 // the old runner's zone settings
        pid = now;
        loadZonePrefs();
        writeZonesFile(false);
        pbStore = null; pbTracker = null;
        loadPbs();
        backfillTrends();
        lastBanner = "";
        if (onDash) update();
    }

    /** the active runner's HR zones and max HR test history (per-runner pref keys) */
    void loadZonePrefs() {
        maxHr = prefs.getInt(pk("maxHr"), 185);
        zonePct = "pct".equals(prefs.getString(pk("zoneMode"), "bpm"));
        for (int i = 0; i < 4; i++) zoneCut[i] = prefs.getInt(pk("zoneCut" + (i + 1)), io.github.kmmarin.treaddash.core.Zones.APPLE[i]);
        zoneCut = io.github.kmmarin.treaddash.core.Zones.bpm(zoneCut).cut;
        restHr = prefs.getInt(pk("restHr"), 0);
        zonesSource = prefs.getString(pk("zonesSource"), "apple-default");
        zonesDate = prefs.getString(pk("zonesDate"), today());
    }

    void loadPrefs() {
        loadZonePrefs();
        splitHr = prefs.getBoolean("splitHr", false);
        goalM = prefs.getFloat("goalKm", 15f) * 1000.0;
        trackMode = io.github.kmmarin.treaddash.core.TrackState.parseMode(prefs.getString("trackMode", "run"));
        showTrack = prefs.getBoolean("showTrack", true);
        // regions: missing / older prefs get the defaults (shown/hidden choices are kept as they are)
        region = io.github.kmmarin.treaddash.core.Regions.parse(prefs.getString("regions", ""));
        spans = io.github.kmmarin.treaddash.core.Regions.parseSpans(prefs.getString("spans", ""));
        float[] sp = io.github.kmmarin.treaddash.core.Regions.parseSplits(prefs.getString("splits2", ""));
        splitMain = sp[0]; splitTrack = sp[1];
        ipad = io.github.kmmarin.treaddash.core.Regions.parseIpad(prefs.getString("ipad", ""));
        gridPreset = "grid".equals(prefs.getString("layoutPreset", "auto"));
        if (prefs.getInt("layoutVer", 0) < io.github.kmmarin.treaddash.core.Regions.VERSION) {
            // new defaults (0.8 dense Insights): re-apply regions, widths and dividers once; show/hide stays
            region = io.github.kmmarin.treaddash.core.Regions.defaults();
            spans = io.github.kmmarin.treaddash.core.Regions.parseSpans("");
            splitMain = io.github.kmmarin.treaddash.core.Regions.DEF_MAIN; splitTrack = io.github.kmmarin.treaddash.core.Regions.DEF_TRACK;
            ipad = io.github.kmmarin.treaddash.core.Regions.DEF_IPAD.clone();
            prefs.edit().remove("rorder").apply();
            prefs.edit().putInt("layoutVer", io.github.kmmarin.treaddash.core.Regions.VERSION).apply();
            layoutMigrated = true;
        }
        order = new int[Display.COUNT];
        shown = new boolean[Display.COUNT];
        String o = prefs.getString("order", "");
        String hid = prefs.getString("shown", "");
        List<Integer> seen = new ArrayList<Integer>();
        for (String s : o.split(",")) {
            try {
                int v = Integer.parseInt(s.trim());
                if (v >= 0 && v < Display.COUNT && !seen.contains(v)) seen.add(v);
            } catch (NumberFormatException e) { /* skip */ }
        }
        for (int v = 0; v < Display.COUNT; v++) if (!seen.contains(v)) seen.add(v);
        for (int k = 0; k < Display.COUNT; k++) order[k] = seen.get(k);
        for (int v = 0; v < Display.COUNT; v++) shown[v] = Display.DEFAULT_SHOWN[v];
        // saved by an older version with fewer tiles: keep its choices, new tiles get their default (shown)
        if (hid.length() <= Display.COUNT) for (int v = 0; v < hid.length(); v++) shown[v] = hid.charAt(v) == '1';
        // full-screen (regions) layout has its own show/hide (default: the grid's, without the separate Distance and Pace)
        rshown = io.github.kmmarin.treaddash.core.Regions.parseShown(prefs.getString("rshown", ""), shown);
        // region-mode order (after the grid order is known): saved, else priority first then the grid order
        rorder = io.github.kmmarin.treaddash.core.Regions.parseOrder(prefs.getString("rorder", ""), io.github.kmmarin.treaddash.core.Regions.defaultOrder(order));
    }

    void savePrefs() {
        StringBuilder o = new StringBuilder(), s = new StringBuilder();
        for (int k = 0; k < Display.COUNT; k++) { if (k > 0) o.append(','); o.append(order[k]); }
        for (int v = 0; v < Display.COUNT; v++) s.append(shown[v] ? '1' : '0');
        StringBuilder rs = new StringBuilder();
        for (int v = 0; v < Display.COUNT; v++) rs.append(rshown[v] ? '1' : '0');
        prefs.edit().putString("rshown", rs.toString()).apply();
        SharedPreferences.Editor ed = prefs.edit();
        for (int i = 0; i < 4; i++) ed.putInt(pk("zoneCut" + (i + 1)), zoneCut[i]);
        ed.putString(pk("zoneMode"), zonePct ? "pct" : "bpm").putBoolean("splitHr", splitHr);
        if (!zonePct && Arrays.equals(zoneCut, io.github.kmmarin.treaddash.core.Zones.APPLE) && !"test".equals(zonesSource)) zonesSource = "apple-default";
        ed.putString("trackMode", trackMode).putBoolean("showTrack", showTrack);
        ed.putString("regions", io.github.kmmarin.treaddash.core.Regions.encode(region));
        StringBuilder spb = new StringBuilder();
        for (int i = 0; i < spans.length; i++) { if (i > 0) spb.append(','); spb.append(spans[i]); }
        ed.putString("spans", spb.toString());
        ed.putString("splits2", io.github.kmmarin.treaddash.core.Regions.encodeSplits(splitMain, splitTrack));
        ed.putString("ipad", io.github.kmmarin.treaddash.core.Regions.encodeIpad(ipad));
        StringBuilder rob = new StringBuilder();
        for (int i = 0; i < rorder.length; i++) { if (i > 0) rob.append(","); rob.append(rorder[i]); }
        ed.putString("rorder", rob.toString());
        ed.putString("layoutPreset", gridPreset ? "grid" : "auto");
        ed.putInt(pk("restHr"), restHr).putString(pk("zonesSource"), zonesSource).putString(pk("zonesDate"), zonesDate);
        ed.putInt(pk("maxHr"), maxHr).putFloat("goalKm", (float) (goalM / 1000.0))
                .putString("order", o.toString()).putString("shown", s.toString()).apply();
        writeZonesFile(false);
    }

    static String today() { return new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date()); }

    /** zones changed in settings (source manual unless they are Apple's) */
    void zonesEdited() { zonesSource = "manual"; zonesDate = today(); }

    /** the cut-offs in use (upper bpm of Z1..Z4) */
    // ---- 0.18 trends: one line per finished workout in profiles/<id>/trends.jsonl

    private boolean trendWasActive;
    private int trendWid = Integer.MIN_VALUE;

    File trendsFile(String id) { return new File(profiles.dir(id), "trends.jsonl"); }

    /** "date":"2026-01-15","start":"06:00" of a line: the key that keeps the file free of duplicates */
    static String trendKey(String line) {
        int a = line.indexOf("\"start\":\"");
        return a < 0 ? line : line.substring(0, Math.min(line.length(), a + 14));
    }

    static String readText(File f) {
        if (!f.isFile()) return null;
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            try {
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
                return new String(o.toByteArray(), "UTF-8");
            } finally { in.close(); }
        } catch (java.io.IOException e) { return null; }
    }

    static java.util.Set<String> trendKeys(File f) {
        java.util.Set<String> k = new java.util.HashSet<String>();
        String t = readText(f);
        if (t != null) for (String l : t.split("\n")) if (l.trim().length() > 0) k.add(trendKey(l.trim()));
        return k;
    }

    /** dashboard tick: when this runner's live workout ends, append its line (once) */
    void trendsTick(boolean mine) {
        if (profiles == null || replaying) return;
        String line = null;
        File f = trendsFile(pid);
        synchronized (eng) {
            Session s = eng.s;
            boolean act = s.active;
            if (trendWasActive && !act && s.finished && !eng.catchingUp && mine && s.workoutId != trendWid && s.meters >= 200) {
                trendWid = s.workoutId;
                line = io.github.kmmarin.treaddash.core.Trends.line(s, opt().zones, today(), profiles.active().weightKg, profiles.active().heightCm);
            }
            trendWasActive = act;
        }
        if (line != null) {
            final String l = line; final File ff = f;
            new Thread(new Runnable() { public void run() {
                addTrendLines(ff, java.util.Collections.singletonList(l), false);
            } }, "treaddash-trends").start();
        }
    }

    /** the active runner's workouts' vdot_run (from trends.jsonl) for the VO2max est. */
    volatile java.util.List<io.github.kmmarin.treaddash.core.Vo2.Run> vdotRuns = new java.util.ArrayList<io.github.kmmarin.treaddash.core.Vo2.Run>();

    static java.util.List<String> trendLines(File f) {
        java.util.List<String> l = new java.util.ArrayList<String>();
        String t = readText(f);
        if (t != null) for (String x : t.split("\n")) if (x.trim().startsWith("{")) l.add(x.trim());
        return l;
    }

    /**
     * merges lines into the runner's trends file (a line replaces the one with the same date + start when replace,
     * else existing ones win), recomputes the 90-day vo2_est of every line and rewrites the file; refreshes vdotRuns
     */
    synchronized void addTrendLines(File f, java.util.List<String> add, boolean replace) {
        java.util.LinkedHashMap<String, String> m = new java.util.LinkedHashMap<String, String>();
        for (String l : trendLines(f)) m.put(trendKey(l), l);
        for (String l : add) if (replace || !m.containsKey(trendKey(l))) m.put(trendKey(l), l);
        java.util.List<String> all = io.github.kmmarin.treaddash.core.Trends.rolling(new java.util.ArrayList<String>(m.values()));
        io.github.kmmarin.treaddash.core.Trends.writeAll(f, all);
        if (f.equals(trendsFile(pid))) loadTrendState(all);
        writeLoad(f, all);
        if (f.equals(trendsFile(pid))) loadWeekRuns();
    }

    // ---- header: this week's km + the 5 weeks before (core/WeekTotals: same totals rule as the phone dash)
    /** the active runner's counted workouts: own trends.jsonl + the bridge's dash-runs.json (imported iFit history) */
    volatile java.util.List<io.github.kmmarin.treaddash.core.WeekTotals.Run> weekRuns = new java.util.ArrayList<io.github.kmmarin.treaddash.core.WeekTotals.Run>();
    volatile long weekLoadAt, weekCalcAt;

    /** re-reads both files on a background thread (at start, runner switch, workout end, every 10 min) */
    void loadWeekRuns() {
        if (profiles == null) return;
        weekLoadAt = System.currentTimeMillis();
        final String id = pid;
        new Thread(new Runnable() { public void run() {
            java.util.TimeZone tz = java.util.TimeZone.getDefault();
            java.util.List<io.github.kmmarin.treaddash.core.WeekTotals.Run> app = io.github.kmmarin.treaddash.core.WeekTotals.fromTrends(trendLines(trendsFile(id)), tz);
            io.github.kmmarin.treaddash.core.WeekTotals.Dash dash = io.github.kmmarin.treaddash.core.WeekTotals.parseDash(readText(new File(profiles.dir(id), "dash-runs.json")));
            if (id.equals(pid)) { weekRuns = io.github.kmmarin.treaddash.core.WeekTotals.merge(app, dash); weekCalcAt = 0; }
        } }, "treaddash-weeks").start();
    }

    /** dashboard tick: the chip (every 2 s; a workout in progress counts in this week), hidden in split screen */
    void weekTick(Session s) {
        if (weekChip == null) return;
        long now = System.currentTimeMillis();
        int w = dashRoot == null ? 0 : dashRoot.getWidth();
        int vis = w == 0 || w >= 1400 ? View.VISIBLE : View.GONE;
        if (weekChip.getVisibility() != vis) weekChip.setVisibility(vis);
        if (now - weekLoadAt > 600000) loadWeekRuns();
        if (now - weekCalcAt < 2000) return;
        weekCalcAt = now;
        java.util.TimeZone tz = java.util.TimeZone.getDefault();
        boolean run = !replaying && s.active;
        long liveStart = run ? io.github.kmmarin.treaddash.core.WeekTotals.lastAt(now, s.startTodMs, tz) : -1;
        weekChip.set(io.github.kmmarin.treaddash.core.WeekTotals.weeks(weekRuns, now, tz, 6, run ? s.meters : 0, liveStart, s.recovered));
    }

    /**
     * once per runner (v2 = VDOT fields): lines for the runner's workouts in the console's logs (attributed ones only),
     * replacing older lines of the same workouts; then the 90-day vo2_est of every line
     */
    void backfillTrends() {
        if (profiles == null) return;
        final String id = pid;
        final File f = trendsFile(id);
        loadTrendState(trendLines(f));
        loadWeekRuns();
        if (prefs.getBoolean(pk("trendsBackfill3"), false)) return;
        final io.github.kmmarin.treaddash.core.Zones zs = opt().zones;
        final String key = pk("trendsBackfill3");          // v3: + trimp, weight, height
        final int tmx = hrMaxUsed(), trs = restUsed();
        final boolean fem = "female".equals(profiles.active().sex);
        final double kg = profiles.active().weightKg;
        final int cm = profiles.active().heightCm;
        new Thread(new Runnable() { public void run() {
            File[] fs = new File(LOG_DIR).listFiles();
            if (fs == null) return;
            java.util.Arrays.sort(fs);
            java.util.List<String> lines = new java.util.ArrayList<String>();
            for (File lf : fs) {
                if (!lf.getName().matches("\\d{4}-\\d\\d-\\d\\d_logs.*\\.txt")) continue;
                final String day = lf.getName().substring(0, 10);
                try {
                    lines.addAll(io.github.kmmarin.treaddash.core.Trends.fromLog(lf.getPath(), day, new io.github.kmmarin.treaddash.core.Trends.Owner() {
                        public boolean mine(String d, int tod) { return runLog == null || runLog.belongs(id, d, tod); }
                    }, zs, !day.equals(today()), tmx, trs, fem, kg, cm));      // today's open workout: added when it ends
                } catch (java.io.IOException ignored) { }
            }
            addTrendLines(f, lines, true);
            prefs.edit().putBoolean(key, true).apply();
        } }, "treaddash-trends-backfill").start();
    }
    // ---- 0.18 VO2max est. inputs (per runner)
    /** max HR changed in settings: it is the runner's own from now on (not the age estimate) */
    void maxHrManual() { prefs.edit().putString(pk("maxHrSrc"), "manual").apply(); }
    boolean maxHrKnown() { return prefs.getString(pk("maxHrSrc"), "").length() > 0 || "test".equals(zonesSource); }
    int runnerAge() { return profiles == null ? -1 : profiles.active().age(today()); }
    boolean maxHrIsAgeEstimate() { return !maxHrKnown() && runnerAge() >= 0; }
    /** HRmax for the % of max zones: tested / manual max, else Tanaka 208 - 0.7 x age (else the setting) */
    /** resting HR for TRIMP / non-exercise: the setting, else the profile's, else 60 */
    int restUsed() {
        if (restHr > 0) return restHr;
        int r = profiles == null ? 0 : profiles.active().restHr;
        return r > 0 ? r : 60;
    }

    /** resting HR only when the runner set one (0 = unset): the non-exercise model's adjustment */
    int restSet() { return restHr > 0 ? restHr : profiles == null ? 0 : profiles.active().restHr; }

    volatile java.util.Map<String, Double> trendLoads = new java.util.TreeMap<String, Double>();
    volatile java.util.List<String[]> trendTimes = new java.util.ArrayList<String[]>();

    void loadTrendState(java.util.List<String> lines) {
        vdotRuns = io.github.kmmarin.treaddash.core.Trends.runs(lines);
        trendLoads = io.github.kmmarin.treaddash.core.Trends.loads(lines);
        trendTimes = io.github.kmmarin.treaddash.core.Trends.times(lines);
    }

    /** profiles/<id>/load.json: the daily CTL / ATL / TSB series */
    void writeLoad(File trends, java.util.List<String> lines) {
        java.util.List<io.github.kmmarin.treaddash.core.Fitness.Day> ds = io.github.kmmarin.treaddash.core.Fitness.series(io.github.kmmarin.treaddash.core.Trends.loads(lines), today());
        io.github.kmmarin.treaddash.core.Trends.writeAll(new File(trends.getParentFile(), "load.json"), java.util.Collections.singletonList(io.github.kmmarin.treaddash.core.Fitness.json(ds).trim()));
    }

    /** Jackson non-exercise VO2max for the active runner (NaN without age / weight / height) */
    double nonExercise() {
        if (profiles == null) return Double.NaN;
        io.github.kmmarin.treaddash.core.Profiles.Profile p = profiles.active();
        int pa = io.github.kmmarin.treaddash.core.Fitness.pa(io.github.kmmarin.treaddash.core.Fitness.weeklyMinutes(trendTimes, today()));
        return io.github.kmmarin.treaddash.core.Fitness.nonExercise(p.age(today()), "male".equals(p.sex),
                io.github.kmmarin.treaddash.core.Fitness.bmi(p.weightKg, p.heightCm), pa, restSet());
    }

    int hrMaxUsed() { return maxHrIsAgeEstimate() ? io.github.kmmarin.treaddash.core.Vo2.tanaka(runnerAge()) : maxHr; }
    String todayStr() { return today(); }

    int[] zoneCuts() { return zonePct ? io.github.kmmarin.treaddash.core.Zones.pct(hrMaxUsed()).cut : zoneCut.clone(); }

    /** /sdcard/TreadDash/zones.json (read by TreadRace): written when the zones change, or when missing */
    void writeZonesFile(boolean force) {
        String json = io.github.kmmarin.treaddash.core.MaxHrTest.zonesJson(zonesSource, zonesDate, maxHr, restHr, zoneCuts());
        // the runner's own file; "me" also keeps the old /sdcard/TreadDash/zones.json (the TreadRace app reads it)
        boolean me = io.github.kmmarin.treaddash.core.Profiles.ME.equals(pid);
        File f = profiles.zones(pid), legacy = profiles.legacyZones();
        if (!force && json.equals(prefs.getString(pk("zonesJsonLast"), "")) && f.isFile() && (!me || legacy.isFile())) return;
        boolean ok = io.github.kmmarin.treaddash.core.Profiles.write(f, json);
        if (me) ok &= io.github.kmmarin.treaddash.core.Profiles.write(legacy, json);
        if (ok) prefs.edit().putString(pk("zonesJsonLast"), json).apply();
    }

    /** max HR test history: "date,peak,rest" lines, newest last */
    List<String> testHistory() {
        List<String> l = new ArrayList<String>();
        for (String s : prefs.getString(pk("maxHistory"), "").split("\n")) if (s.trim().length() > 0) l.add(s.trim());
        return l;
    }

    void addTestHistory(int peak, int rest) {
        List<String> l = testHistory();
        l.add(today() + "," + peak + "," + (rest > 0 ? rest : ""));
        while (l.size() > 30) l.remove(0);
        StringBuilder b = new StringBuilder();
        for (String s : l) b.append(s).append('\n');
        prefs.edit().putString(pk("maxHistory"), b.toString()).apply();
    }

    /** the track panel contents for the current mode (call holding eng) */
    io.github.kmmarin.treaddash.core.TrackState trackState(Session s, Display.Opt o, Display.Card cd) {
        if (trackMode.equals(io.github.kmmarin.treaddash.core.TrackState.WORKOUT))
            return io.github.kmmarin.treaddash.core.TrackState.workout(s, o, eng.runner, cd);
        if (trackMode.equals(io.github.kmmarin.treaddash.core.TrackState.RACE)) return raceTrack(s, o);
        if (trackMode.equals(io.github.kmmarin.treaddash.core.TrackState.FLOW)) return flowTrack(s, o);
        if (trackMode.equals(io.github.kmmarin.treaddash.core.TrackState.SPLITS)) return splitTrack(s, o);
        return io.github.kmmarin.treaddash.core.TrackState.run(s, o);
    }

    /** HR Flow mode: the run state + the course's live numbers (state.json "flow") */
    /** 0.18 Split Hunter on the oval: you, the target marker (orange = fast phase, cyan = easy), phase + speed to set */
    io.github.kmmarin.treaddash.core.TrackState splitTrack(Session s, Display.Opt o) {
        io.github.kmmarin.treaddash.core.TrackState t = io.github.kmmarin.treaddash.core.TrackState.run(s, o);
        t.mode = io.github.kmmarin.treaddash.core.TrackState.SPLITS;
        t.lines.clear(); t.colors.clear(); t.ghostPos = -1;
        synchronized (race.eng) {
            io.github.kmmarin.treaddash.race.SplitGame g = race.eng.split;
            if (g == null) { t.title = "Split Hunter"; t.line("Fast/float 400s, fartlek and more", Display.GREY); return t; }
            t.title = g.cfg.title();
            io.github.kmmarin.treaddash.race.SplitGame.State st = g.state;
            if (st == io.github.kmmarin.treaddash.race.SplitGame.State.ARMED || st == io.github.kmmarin.treaddash.race.SplitGame.State.COUNTDOWN) {
                t.line(g.prompt, Display.ORANGE);
                t.line(g.line(race.eng.s.kph), 0xFF4CD964);
                t.pos = 0;
                return t;
            }
            if (st == io.github.kmmarin.treaddash.race.SplitGame.State.RUNNING) {
                io.github.kmmarin.treaddash.race.SplitGame.Block b = g.cur();
                boolean fast = b.hard();
                t.line(b.phase + " · set " + io.github.kmmarin.treaddash.race.PaceHint.k(g.needKph(race.eng.s.kph)) + " km/h", fast ? 0xFFFF9F0A : 0xFF29E6FF);
                t.line(g.line(race.eng.s.kph), Display.WHITE);
                t.line(g.total + " pts · streak " + g.streak, Display.GREY);
                t.pos = g.d() % 400;
                t.kph = s.moving() ? s.kph : 0; t.moving = t.kph > 0;
                io.github.kmmarin.treaddash.core.TrackState.Dot d = new io.github.kmmarin.treaddash.core.TrackState.Dot();
                d.name = "Target"; d.color = fast ? 0xFFFF9F0A : 0xFF29E6FF; d.pos = g.targetD() % 400; d.kph = b.kph; d.ghost = true;
                t.others.add(d);
            } else {
                t.line((st == io.github.kmmarin.treaddash.race.SplitGame.State.FINISHED ? "Done: " : "Stopped: ") + g.total + " points", 0xFF4CD964);
                if (!g.scores.isEmpty()) {
                    int[] n = new int[4];
                    for (io.github.kmmarin.treaddash.race.SplitGame.Score sc : g.scores) n[sc.grade.ordinal()]++;
                    t.line(n[0] + " perfect · " + n[1] + " great · " + n[2] + " good · " + n[3] + " miss", Display.WHITE);
                }
            }
        }
        return t;
    }

    io.github.kmmarin.treaddash.core.TrackState flowTrack(Session s, Display.Opt o) {
        io.github.kmmarin.treaddash.core.TrackState t = io.github.kmmarin.treaddash.core.TrackState.run(s, o);
        t.mode = io.github.kmmarin.treaddash.core.TrackState.FLOW;
        synchronized (race.eng) {
            io.github.kmmarin.treaddash.race.HrFlow f = race.eng.flow;
            if (f == null) { t.title = "HR Flow: pick a course"; return t; }
            t.hasFlow = true;
            t.flowState = f.state.name().toLowerCase(Locale.US);
            t.flowCourse = f.course.name;
            t.flowTarget = f.lastTarget > 0 ? f.lastTarget : f.course.target(f.courseT);
            t.flowLo = (int) Math.round(t.flowTarget - f.tol); t.flowHi = (int) Math.round(t.flowTarget + f.tol);
            t.flowHr = f.lastHr; t.flowPct = f.pctInside(); t.flowCombo = f.combo();
            t.flowStars = io.github.kmmarin.treaddash.race.HrFlow.stars(t.flowPct);
            t.title = f.course.name;
        }
        return t;
    }

    /** race mode: everyone on the oval, compact standings in the infield */
    io.github.kmmarin.treaddash.core.TrackState raceTrack(Session s, Display.Opt o) {
        io.github.kmmarin.treaddash.core.TrackState t = io.github.kmmarin.treaddash.core.TrackState.run(s, o);
        t.mode = io.github.kmmarin.treaddash.core.TrackState.RACE;
        t.lines.clear(); t.colors.clear(); t.ghostPos = -1;
        synchronized (race.eng) {
            if (race.eng.flow != null) { t.mode = io.github.kmmarin.treaddash.core.TrackState.FLOW; t.title = race.eng.flow.course.name; return t; }
            io.github.kmmarin.treaddash.race.Race r = race.eng.race;
            if (r == null) {
                t.title = "Race";
                t.line("Tap Pick race: races, challenges, HR Flow", Display.GREY);
                return t;
            }
            io.github.kmmarin.treaddash.race.Spec.Seg first = r.spec.segs.get(0);
            double off = first.unit == io.github.kmmarin.treaddash.race.Spec.Unit.DIST ? io.github.kmmarin.treaddash.race.Track.startOffset(first.len) : 0;
            boolean started = r.state != io.github.kmmarin.treaddash.race.Race.State.ARMED && r.state != io.github.kmmarin.treaddash.race.Race.State.COUNTDOWN;
            java.util.List<io.github.kmmarin.treaddash.race.Race.Entry> st = r.standings(r.t(), r.d());
            t.title = r.spec.title;
            if (r.prompt != null && r.prompt.length() > 0) t.line(r.prompt, r.state == io.github.kmmarin.treaddash.race.Race.State.RUNNING ? Display.WHITE : Display.ORANGE);
            // 0.18 pace hint: "To win: hold 16.4 km/h" before the start, "Leader 1:28.5 · set 16.8 km/h to win" live
            String hl = r.hintLine();
            if (hl.length() > 0) {
                boolean on = r.state != io.github.kmmarin.treaddash.race.Race.State.RUNNING || (r.hint != null && r.hint.onPace);
                if (r.state == io.github.kmmarin.treaddash.race.Race.State.ARMED || r.state == io.github.kmmarin.treaddash.race.Race.State.COUNTDOWN) {
                    int cut = hl.indexOf(" · ");          // the small panel: just the first part ("To win: hold 16.4 km/h (3:40/km)")
                    if (cut > 0) hl = hl.substring(0, cut);
                }
                t.line(hl, on ? 0xFF4CD964 : r.hint != null && r.hint.place > 1 ? 0xFFFFC107 : 0xFF29E6FF);
            }
            int shownN = 0;
            for (io.github.kmmarin.treaddash.race.Race.Entry e : st) {
                double pos = ((off + (started ? e.d : 0)) % 400 + 400) % 400;
                if (e.bot == null) { t.pos = started ? pos : off; t.kph = r.state == io.github.kmmarin.treaddash.race.Race.State.RUNNING && s.moving() ? s.kph : 0; t.moving = t.kph > 0; }
                else {
                    io.github.kmmarin.treaddash.core.TrackState.Dot d = new io.github.kmmarin.treaddash.core.TrackState.Dot();
                    d.name = e.name; d.color = e.color; d.pos = started ? pos : off;
                    d.kph = r.state == io.github.kmmarin.treaddash.race.Race.State.RUNNING ? e.kph : 0;
                    t.others.add(d);
                }
                if (shownN < 4) {
                    String gap = e.bot == null ? "" : String.format(Locale.US, "  %+.0f m", e.gapM);
                    t.line(e.pos + ". " + (e.bot == null ? "You" : io.github.kmmarin.treaddash.race.Race.first(e.name)) + gap, e.bot == null ? 0xFF29E6FF : e.color);
                    shownN++;
                }
            }
        }
        return t;
    }

    void raceBeep(int kind) {
        try {
            switch (kind) {
                case io.github.kmmarin.treaddash.race.RaceEvent.COUNT: tone.startTone(ToneGenerator.TONE_PROP_BEEP, 150); break;
                case io.github.kmmarin.treaddash.race.RaceEvent.GO: tone.startTone(ToneGenerator.TONE_PROP_ACK, 500); break;
                case io.github.kmmarin.treaddash.race.RaceEvent.PASS: case io.github.kmmarin.treaddash.race.RaceEvent.FINISH: tone.startTone(ToneGenerator.TONE_CDMA_CONFIRM, 600); break;
                case io.github.kmmarin.treaddash.race.RaceEvent.BELL: tone.startTone(ToneGenerator.TONE_CDMA_PIP, 700); break;
                default:
            }
        } catch (RuntimeException ignored) { }
    }

    // ------------------------------------------------------------------ layout editor

    View buildEditBar() {
        LinearLayout bar = Ui.row(this);
        TextView t = Ui.text(this, "Edit layout: drag the box to cover what your iPad hides · long-press + drag tiles · ✕ hide · ⇥ width   Hidden:", 19, Display.YELLOW);
        t.setPadding(8, 0, 10, 0);
        bar.addView(t, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        tray = Ui.row(this);
        hs.addView(tray);
        bar.addView(hs, new LinearLayout.LayoutParams(0, 80, 1));
        presetBtn = Ui.button(this, "", new View.OnClickListener() {
            public void onClick(View v) {
                gridPreset = !gridPreset; grid.gridPreset = gridPreset; savePrefs(); updatePresetBtn(); arrangeTiles();
            }
        });
        bar.addView(presetBtn, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 72, 0, 4));
        bar.addView(Ui.button(this, "Reset to defaults", new View.OnClickListener() {
            public void onClick(View v) { resetLayout(); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 72, 0, 4));
        bar.addView(Ui.button(this, "Done", 0xFF1B5E20, new View.OnClickListener() {
            public void onClick(View v) { setEditMode(false); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 72, 0, 4));
        return bar;
    }

    /** the window is wide enough for the region layout (and the user did not pick the flat grid) */
    boolean regionModeNow() {
        if (gridPreset) return false;
        int w = grid != null && grid.getWidth() > 0 ? grid.getWidth()
                : Math.round(getResources().getConfiguration().screenWidthDp * getResources().getDisplayMetrics().density) - 24;
        return w >= io.github.kmmarin.treaddash.core.Regions.MIN_REGION_WIDTH;
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (grid != null) grid.post(new Runnable() { public void run() { arrangeTiles(); } });
    }

    void updatePresetBtn() { if (presetBtn != null) presetBtn.setText(gridPreset ? "Layout: Grid" : "Layout: Regions"); }

    /** hidden tiles as chips: tap to show */
    void fillTray() {
        if (tray == null) return;
        tray.removeAllViews();
        for (int k = 0; k < Display.COUNT; k++) {
            final int id = order[k];
            if (vis()[id]) continue;
            Button b = Ui.button(this, "+ " + Display.NAMES[id], new View.OnClickListener() {
                public void onClick(View v) { vis()[id] = true; savePrefs(); arrangeTiles(); fillTray(); }
            });
            b.setTextSize(18);
            tray.addView(b, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 64, 0, 3));
        }
        if (tray.getChildCount() == 0) tray.addView(Ui.text(this, "none", 19, Ui.MUTED));
    }

    void setEditMode(boolean on) {
        editMode = on;
        grid.editing = on;
        for (TileView tv : tiles) { tv.editing = on; tv.invalidate(); }
        topBar.setVisibility(on ? View.GONE : View.VISIBLE);
        editBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) { fillTray(); updatePresetBtn(); }
        else savePrefs();
        grid.requestLayout();
        grid.invalidate();
    }

    void resetLayout() {
        int[] d = io.github.kmmarin.treaddash.core.Regions.defaults();
        System.arraycopy(d, 0, region, 0, region.length);
        for (int i = 0; i < spans.length; i++) { spans[i] = Display.span(i); tiles[i].span = spans[i]; }
        splitMain = io.github.kmmarin.treaddash.core.Regions.DEF_MAIN; splitTrack = io.github.kmmarin.treaddash.core.Regions.DEF_TRACK;
        ipad = io.github.kmmarin.treaddash.core.Regions.DEF_IPAD.clone();
        rorder = io.github.kmmarin.treaddash.core.Regions.defaultOrder(order);
        grid.mainSplit = splitMain; grid.trackShare = splitTrack; grid.ipad = ipad.clone();
        gridPreset = false; grid.gridPreset = false;
        rshown[Display.DISTANCE] = false; rshown[Display.PACE] = false;     // Distance · Pace covers them
        savePrefs();
        updatePresetBtn();
        arrangeTiles();
    }

    // ------------------------------------------------------------------ personal bests

    io.github.kmmarin.treaddash.core.PbStore pbStore;           // null until loaded / scanned
    io.github.kmmarin.treaddash.core.PbTracker pbTracker;
    String pbFlashText;
    long pbFlashUntil, lastPbWrite;
    static final int PB_SCAN_VERSION = 2;

    /** the active runner's pbs.json if it exists and the logs were scanned, else scan the console's logs (only the
     *  runner's own workouts, RunLog) + for "me" TreadRace's bests.json in the background, then cache to pbs.json */
    void loadPbs() {
        final String who = pid;
        final boolean me = io.github.kmmarin.treaddash.core.Profiles.ME.equals(who);
        final File pf = profiles.pbs(who);
        final boolean scanned = me ? prefs.getInt("pbScan", 0) >= PB_SCAN_VERSION && pf.isFile() : pf.isFile();
        new Thread(new Runnable() {
            public void run() {
                io.github.kmmarin.treaddash.core.PbStore old = new io.github.kmmarin.treaddash.core.PbStore();
                try {
                    File f = pf.isFile() ? pf : me ? profiles.legacyPbs() : pf;
                    if (f.isFile()) old = io.github.kmmarin.treaddash.core.PbStore.parse(readFile(f));
                } catch (Exception ignored) { }
                io.github.kmmarin.treaddash.core.PbStore st = scanned ? old : new io.github.kmmarin.treaddash.core.PbStore();
                boolean wrote = false;
                if (!scanned) {
                    // a new runner owns no workouts yet: nothing to scan
                    File[] fs = me || runLog.count(who) > 0 ? new File(LOG_DIR).listFiles() : null;
                    if (fs != null) {
                        Arrays.sort(fs);
                        for (File f : fs) {
                            String n = f.getName();
                            if (!n.matches("\\d{4}-\\d\\d-\\d\\d_logs.*\\.txt")) continue;
                            try { st.merge(io.github.kmmarin.treaddash.core.PbScan.scanFile(f.getPath(), n, runLog, who)); } catch (Exception ignored) { }
                        }
                    }
                    if (me) try {
                        File b = new File("/sdcard/TreadRace/bests.json");
                        if (b.isFile()) st.mergeUndated(io.github.kmmarin.treaddash.core.PbStore.fromBestsJson(readFile(b), "dash history"));
                    } catch (Exception ignored) { }
                    // keep live PRs, the longest run and the PR history from the old file (not its dash-history copies)
                    for (int i = 0; i < io.github.kmmarin.treaddash.core.BestEfforts.DISTS.length; i++) {
                        io.github.kmmarin.treaddash.core.PbStore.Pb p = old.get(i);
                        if (p != null && !"dash history".equals(p.file)) st.offer(i, p.s, p.date, p.file);
                    }
                    st.offerLongest(old.longestM, old.longestS, old.longestDate, old.longestFile);
                    st.history.addAll(old.history);
                    wrote = writePbsNow(who, st.toJson());
                }
                final io.github.kmmarin.treaddash.core.PbStore fin = st;
                final boolean ok = wrote;
                h.post(new Runnable() {
                    public void run() {
                        if (!who.equals(pid)) return;          // the runner changed meanwhile
                        pbStore = fin;
                        pbTracker = new io.github.kmmarin.treaddash.core.PbTracker(fin);
                        if (ok && me) prefs.edit().putInt("pbScan", PB_SCAN_VERSION).apply();
                    }
                });
            }
        }, "treaddash-pbs").start();
    }

    void writePbs(final String who, final String json) {
        new Thread(new Runnable() { public void run() { writePbsNow(who, json); } }, "treaddash-pbs-write").start();
    }

    /** the runner's pbs.json; "me" also keeps the old /sdcard/TreadDash/pbs.json (TreadRace reads it) */
    boolean writePbsNow(String who, String json) {
        boolean ok = io.github.kmmarin.treaddash.core.Profiles.write(profiles.pbs(who), json);
        if (io.github.kmmarin.treaddash.core.Profiles.ME.equals(who)) ok &= io.github.kmmarin.treaddash.core.Profiles.write(profiles.legacyPbs(), json);
        return ok;
    }

    /** mode chips: run / workout / race (saved) */
    void setTrackMode(String md) {
        String v = io.github.kmmarin.treaddash.core.TrackState.parseMode(md);
        if (v.equals(trackMode)) return;
        trackMode = v;
        prefs.edit().putString("trackMode", trackMode).apply();
        if (onDash) update();
    }

    void doSkip() {
        synchronized (eng) {
            if (eng.test != null && eng.test.phase == io.github.kmmarin.treaddash.core.MaxHrTest.RESTING) { eng.skipRest(); return; }
        }
        eng.skipStep();
    }

    void doStop() {
        io.github.kmmarin.treaddash.core.MaxHrTest t;
        synchronized (eng) {
            t = eng.test;
            if (t != null) t.stop();          // STOP ends the test and keeps the peak
        }
        eng.setProgram(null);
        if (t != null && t != shownTest) showMaxResult(t);
    }

    void showMaxTestIntro(Program p) { onDash = false; setContentView(new MaxTestScreen(this).intro(p)); }

    void showMaxResult(io.github.kmmarin.treaddash.core.MaxHrTest t) {
        shownTest = t;
        onDash = false;
        setContentView(new MaxTestScreen(this).result(t));
    }

    // ------------------------------------------------------------------ programs

    void loadPrograms() {
        List<Program> l = new ArrayList<Program>(Program.builtins());
        File d = new File(WORKOUT_DIR);
        File[] fs = d.listFiles();
        if (fs != null) {
            Arrays.sort(fs);
            for (File f : fs) {
                if (!f.getName().toLowerCase(Locale.US).endsWith(".json")) continue;
                Program p;
                try {
                    p = Program.fromJson(readFile(f));
                } catch (Exception e) {
                    p = new Program(f.getName());
                    p.error = e.getMessage();
                }
                p.file = f.getAbsolutePath();
                l.add(p);
            }
        }
        programs = l;
    }

    static String readFile(File f) throws java.io.IOException {
        if (f.length() > 1 << 20) throw new java.io.IOException("file too big");
        byte[] b = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        try {
            int n = 0;
            while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; }
        } finally { in.close(); }
        return new String(b, "UTF-8");
    }

    /** saves into WORKOUT_DIR; returns an error message or null */
    String saveProgram(Program p, String oldFile) {
        File d = new File(WORKOUT_DIR);
        if (!d.isDirectory() && !d.mkdirs()) return "Cannot create " + WORKOUT_DIR + " (storage permission?)";
        String base = p.name.replaceAll("[^A-Za-z0-9 ._-]", "").trim().replace(' ', '_');
        if (base.length() == 0) base = "workout";
        if (base.length() > 60) base = base.substring(0, 60);
        File f = new File(d, base + ".json");
        try {
            FileOutputStream o = new FileOutputStream(f);
            try { o.write(p.toJson().getBytes("UTF-8")); } finally { o.close(); }
        } catch (java.io.IOException e) {
            return "Save failed: " + e.getMessage();
        }
        if (oldFile != null && !new File(oldFile).getAbsolutePath().equals(f.getAbsolutePath())) new File(oldFile).delete();
        loadPrograms();
        return null;
    }

    // ------------------------------------------------------------------ dashboard

    void buildDash() {
        LinearLayout root = Ui.col(this);
        root.setPadding(12, 10, 12, 12);
        root.setBackgroundColor(Ui.BG);

        LinearLayout top = Ui.row(this);
        TextView name = Ui.text(this, "TreadDash", 26, Ui.ACCENT);
        name.setTypeface(Ui.BOLD);
        top.addView(name, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // who is "logged in" (runner profile; switch in the race picker: Race → Pick race)
        runnerTv = Ui.text(this, "", 20, Ui.TEXT);
        runnerTv.setTypeface(Ui.MEDIUM);
        runnerTv.setBackground(Ui.round(Ui.PANEL2, 14));
        runnerTv.setPadding(14, 4, 14, 4);
        LinearLayout.LayoutParams rlp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = 16;
        top.addView(runnerTv, rlp);
        statusTv = Ui.text(this, "", 20, Ui.MUTED);
        statusTv.setSingleLine(true);
        statusTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        statusTv.setPadding(20, 0, 10, 0);
        top.addView(statusTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        top.addView(Ui.button(this, "Workouts", new View.OnClickListener() {
            public void onClick(View v) { showWorkouts(); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 72, 0, 4));
        top.addView(Ui.button(this, "Edit layout", new View.OnClickListener() {
            public void onClick(View v) { setEditMode(true); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 72, 0, 4));
        top.addView(Ui.button(this, "Tiles", new View.OnClickListener() {
            public void onClick(View v) { showSettings(); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 72, 0, 4));
        // console fan (iFit's FanState), top right: above the Avg pace tile in the full-screen layout
        fanTv = Ui.text(this, "", 20, Ui.MUTED);
        fanTv.setTypeface(Ui.MEDIUM);
        fanTv.setGravity(Gravity.CENTER);
        fanTv.setSingleLine(true);
        fanTv.setBackground(Ui.round(Ui.PANEL2, 14));
        fanTv.setPadding(16, 0, 16, 0);
        fanTv.setMinWidth((int) (fanTv.getPaint().measureText("Fan  Medium") * 1.25f) + 32);   // no jump between levels
        top.addView(fanTv, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 72, 0, 4));
        // this week's km + the 5 weeks before, right of the fan (full screen only)
        weekChip = new WeekChip(this);
        top.addView(weekChip, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 72, 0, 4));
        root.addView(top, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 84));
        topBar = top;
        editBar = buildEditBar();
        editBar.setVisibility(View.GONE);
        root.addView(editBar, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 84));

        banner = Ui.text(this, "", 30, Ui.TEXT);
        banner.setTypeface(Ui.BOLD);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(16, 12, 16, 12);
        banner.setVisibility(View.GONE);
        LinearLayout.LayoutParams blp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMargins(0, 4, 0, 10);
        root.addView(banner, blp);

        progBox = Ui.row(this);
        progBox.setGravity(Gravity.FILL_VERTICAL);
        card = new ProgramCard(this);
        progBox.addView(card, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        LinearLayout pb = Ui.col(this);
        skipBtn = Ui.button(this, "Skip", new View.OnClickListener() {
            public void onClick(View v) { doSkip(); }
        });
        pb.addView(skipBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        View sp = new View(this);
        pb.addView(sp, Ui.lp(1, 10));
        stopBtn = Ui.button(this, "Stop", 0xFF5A1E1E, new View.OnClickListener() {
            public void onClick(View v) { doStop(); }
        });
        pb.addView(stopBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout.LayoutParams pbl = new LinearLayout.LayoutParams(130, ViewGroup.LayoutParams.MATCH_PARENT);
        pbl.setMargins(10, 0, 0, 0);
        progBox.addView(pb, pbl);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 42);
        plp.setMargins(0, 0, 0, 10);
        progBox.setVisibility(View.GONE);
        root.addView(progBox, plp);

        grid = new TileGrid(this);
        grid.setListener(new TileGrid.Listener() {
            public void onReorder(List<View> vs) { applyDragOrder(vs); }
            public void onTap(View v, float x, float y) {
                if (editMode && v instanceof TileView) {
                    TileView tv = (TileView) v;
                    boolean right = x > v.getWidth() - TileView.BADGE;
                    if (right && y < TileView.BADGE) { vis()[tv.id] = false; savePrefs(); arrangeTiles(); fillTray(); return; }
                    if (right && y > v.getHeight() - TileView.BADGE) {
                        spans[tv.id] = spans[tv.id] == 2 ? 1 : 2; tv.span = spans[tv.id]; savePrefs(); grid.requestLayout(); tv.invalidate(); return;
                    }
                    return;
                }
                if (v == tiles[Display.SPLIT_VAR]) { splitHr = !splitHr; savePrefs(); update(); }
            }
            public void onSplits(float m, float tr, float[] ip) { splitMain = m; splitTrack = tr; ipad = ip; savePrefs(); }
        });
        grid.region = region;
        grid.mainSplit = splitMain; grid.trackShare = splitTrack; grid.ipad = ipad.clone(); grid.gridPreset = gridPreset;
        for (int i = 0; i < Display.COUNT; i++) { tiles[i] = new TileView(this); tiles[i].id = i; tiles[i].span = spans[i]; }
        trackPanel = new TrackPanel(this);
        compactFlow = new CompactFlowView(this, race);
        flowPicker = new FlowPickerView(this, race);
        grid.setAnchor(trackPanel);
        root.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 58));
        dashRoot = root;
        arrangeTiles();
    }

    void arrangeTiles() {
        if (grid.isDragging()) return;
        grid.removeAllViews();
        int[] ord = regionModeNow() ? rorder : order;      // full screen: region order, split screen: the grid order
        for (int k = 0; k < Display.COUNT; k++) {
            int id = ord[k];
            if (vis()[id]) grid.addView(tiles[id]);
        }
        if (showTrack) grid.addView(trackPanel);       // anchored bottom-right, not draggable
    }

    /** a tile was dragged to a new place: the shown tiles take the slots of `order` that shown tiles had (hidden
     *  ones keep their places), saved like the Tiles screen does */
    void applyDragOrder(List<View> vs) {
        List<Integer> ids = new ArrayList<Integer>();
        for (View v : vs)
            for (int id = 0; id < Display.COUNT; id++) if (tiles[id] == v && vis()[id] && !ids.contains(id)) ids.add(id);
        boolean reg = regionModeNow();
        int[] base = reg ? rorder : order;
        int j = 0;
        int[] no = base.clone();
        for (int k = 0; k < Display.COUNT && j < ids.size(); k++)
            if (vis()[base[k]]) no[k] = ids.get(j++);
        if (j == ids.size()) {
            if (reg) rorder = no; else order = no;
        }
        savePrefs();                      // regions may have changed too
        arrangeTiles();
        lastExport = 0;                   // phone page follows right away
    }

    /** everything a tile needs besides the session */
    Display.Opt opt() {
        Display.Opt o = new Display.Opt();
        o.maxHr = maxHr; o.goalM = goalM; o.nowTodMs = nowTod(); o.splitHr = splitHr;
        o.avgRuns = race == null ? null : race.avgRuns(); o.today = today();
        o.vdotRuns = vdotRuns; o.age = runnerAge(); o.loads = trendLoads;
        o.nonEx = nonExercise();
        eng.s.trimpMax = hrMaxUsed(); eng.s.trimpRest = restUsed();
        eng.s.trimpFemale = profiles != null && "female".equals(profiles.active().sex);
        eng.s.profileKg = profiles == null ? 0 : profiles.active().weightKg;
        o.sex = profiles == null ? "" : profiles.active().sex;
        o.zones = zonePct ? io.github.kmmarin.treaddash.core.Zones.pct(hrMaxUsed()) : io.github.kmmarin.treaddash.core.Zones.bpm(zoneCut);
        o.pbs = pbStore;
        o.runner = profiles != null && profiles.list.size() > 1 ? runnerName() : null;
        o.pbFlash = System.currentTimeMillis() < pbFlashUntil ? pbFlashText : null;
        Program.zones = o.zones;          // HR steps resolve "zone" with the runner's zones
        return o;
    }

    /** time of day for the clock tile: the device clock live, the log's time in a replay */
    int nowTod() {
        if (replaying) return -1;
        java.util.Calendar c = java.util.Calendar.getInstance();
        return ((c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)) * 60
                + c.get(java.util.Calendar.SECOND)) * 1000;
    }

    void showDash() {
        onDash = true;
        if (dashRoot.getParent() != null) ((ViewGroup) dashRoot.getParent()).removeView(dashRoot);
        arrangeTiles();
        setContentView(dashRoot);
        lastBanner = "";
        update();
    }

    final Runnable tick = new Runnable() {
        public void run() {
            update();
            h.postDelayed(this, 200);
        }
    };

    void update() {
        List<Integer> evs = eng.takeEvents();
        if (tone != null) {
            for (int ev : evs) {
                if (ev == ProgramRunner.EV_COUNT) tone.startTone(ToneGenerator.TONE_PROP_BEEP, 120);
                else if (ev == ProgramRunner.EV_START) tone.startTone(ToneGenerator.TONE_PROP_ACK, 300);
                else if (ev == ProgramRunner.EV_END) tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 300);
                else if (ev == ProgramRunner.EV_DONE) tone.startTone(ToneGenerator.TONE_CDMA_CONFIRM, 600);
            }
        }
        boolean active;
        synchronized (eng) {
            Session s = eng.s;
            active = s.active;
            if (onDash) {
                if (!eng.status.contentEquals(statusTv.getText())) statusTv.setText(eng.status);
                String rn = "Runner: " + runnerName();
                if (!rn.contentEquals(runnerTv.getText())) runnerTv.setText(rn);
                if (!s.fan.equals(lastFan)) {
                    lastFan = s.fan;
                    String fv = Display.fanText(s.fan);
                    android.text.SpannableString sp = new android.text.SpannableString("Fan  " + fv);
                    sp.setSpan(new android.text.style.RelativeSizeSpan(1.25f), 5, sp.length(), 0);
                    sp.setSpan(new android.text.style.ForegroundColorSpan(Display.fanColor(s.fan)), 5, sp.length(), 0);
                    sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 5, sp.length(), 0);
                    fanTv.setText(sp);
                }
                weekTick(s);
                String bt = null; int bbg = 0, bfg = Ui.TEXT;
                if (eng.catchingUp) { bt = "Reading the iFit log…"; bbg = Ui.PANEL2; }
                else if (eng.status.startsWith("Cannot") || eng.status.startsWith("Log read") || eng.status.startsWith("Replay: cannot")
                        || eng.status.startsWith("Error")) { bt = eng.status; bbg = 0xFF5A1E1E; }
                else if (s.paused()) { bt = "PAUSED — press START to continue"; bbg = Display.ORANGE; bfg = 0xFF000000; }
                else if (s.active && "WarmUp".equals(s.state)) {
                    bt = s.warmLeft >= 0 ? "Warm-up · " + io.github.kmmarin.treaddash.core.Fmt.dur(s.warmLeft) + " left" : "Warm-up";
                    bbg = Ui.ACCENT_DARK;
                }
                else if (!s.active && s.finished) {
                    bt = "Workout finished · " + io.github.kmmarin.treaddash.core.Fmt.km(s.meters) + " km in "
                            + io.github.kmmarin.treaddash.core.Fmt.dur(s.runSec) + " — press START for a new one";
                    bbg = 0xFF143D22;
                }
                else if (!s.active) { bt = "Waiting for a workout — press START on the console"; bbg = Ui.ACCENT_DARK; }
                String key = bt + bbg;
                if (!key.equals(lastBanner)) {
                    lastBanner = key;
                    if (bt == null) banner.setVisibility(View.GONE);
                    else {
                        banner.setText(bt);
                        banner.setTextColor(bfg);
                        banner.setBackground(Ui.round(bbg, 16));
                        banner.setVisibility(View.VISIBLE);
                    }
                }
                Display.Opt o = opt();
                boolean[] vv = vis();
                for (int id = 0; id < Display.COUNT; id++) if (vv[id]) tiles[id].set(Display.tile(id, s, o));
                Display.Card tcd = eng.runner != null ? Display.card(eng.runner, s, eng.test) : null;
                lastTrack = trackState(s, o, tcd);
                if (showTrack) {
                    String acts = "";
                    if (trackMode.equals(io.github.kmmarin.treaddash.core.TrackState.WORKOUT)) acts = eng.runner == null ? "pickWorkout" : tcd.done ? "workoutDone" : "workout";
                    else if (trackMode.equals(io.github.kmmarin.treaddash.core.TrackState.RACE)) acts = race.raceDone() ? "raceDone" : race.racing() ? "race" : "pickRace";
                    else if (trackMode.equals(io.github.kmmarin.treaddash.core.TrackState.SPLITS)) acts = race.splitDone() ? "splitDone" : race.splitting() ? "split" : "pickSplits";
                    View content = null;
                    boolean flowMode = trackMode.equals(io.github.kmmarin.treaddash.core.TrackState.FLOW);
                    if (race.flowing() && (flowMode || trackMode.equals(io.github.kmmarin.treaddash.core.TrackState.RACE))) {
                        content = compactFlow;                     // HR Flow plays in the panel
                        acts = race.flowDone() ? "flowDone" : "flow";
                    } else if (flowMode) content = flowPicker;     // pick a course
                    trackPanel.hrStrip.feed(s.hr, s.hrFresh(), o.zones, s.hrMax, zonePct || "test".equals(zonesSource) ? maxHr : 0);
                    trackPanel.set(lastTrack, trackMode, acts, content);
                }
                if (eng.test != null && eng.test.phase == io.github.kmmarin.treaddash.core.MaxHrTest.DONE && eng.test != shownTest) {
                    final io.github.kmmarin.treaddash.core.MaxHrTest t = eng.test;
                    h.post(new Runnable() { public void run() { showMaxResult(t); } });
                }
                if (eng.runner != null && !showTrack) {      // the infield shows the workout while the track is on
                    if (progBox.getVisibility() != View.VISIBLE) progBox.setVisibility(View.VISIBLE);
                    Display.Card cd = tcd;
                    card.set(cd);
                    skipBtn.setVisibility(cd.done ? View.GONE : View.VISIBLE);
                    String st = cd.done ? "Close" : "Stop";
                    if (!st.contentEquals(stopBtn.getText())) stopBtn.setText(st);
                } else if (progBox.getVisibility() != View.GONE) progBox.setVisibility(View.GONE);
            }
        }
        // the game: beeps for race events, opens the results when a race finishes
        // personal bests: a PR fires once per distance per run (flash 10 s); replays never write
        // runner profiles: a workout seen starting live belongs to the active runner (runs.json); PRs only count for
        // the workout's owner (older / unrecorded workouts belong to "me")
        boolean mine = true;
        synchronized (eng) {
            Session s = eng.s;
            if (!replaying && runLog != null && (s.active || s.finished) && s.startTodMs >= 0) {
                if (s.active && !eng.catchingUp && s.workoutId != claimedWid) {
                    claimedWid = s.workoutId;
                    if (runLog.find(today(), s.startTodMs) == null && runLog.claim(today(), s.startTodMs, pid)) saveRuns();
                }
                mine = runLog.belongs(pid, today(), s.startTodMs);
            }
        }
        trendsTick(mine);
        if (pbTracker != null && mine) {
            List<io.github.kmmarin.treaddash.core.PbTracker.Event> pe;
            synchronized (eng) { pe = pbTracker.update(eng.s, today(), replaying); }
            if (!pe.isEmpty()) {
                pbFlashText = pe.get(pe.size() - 1).text();
                pbFlashUntil = System.currentTimeMillis() + 10000;
                if (tone != null) tone.startTone(ToneGenerator.TONE_CDMA_HIGH_PBX_SLS, 900);
            }
            if (pbTracker.changed && !replaying && (!pe.isEmpty() || System.currentTimeMillis() - lastPbWrite > 30000)) {
                pbTracker.changed = false;
                lastPbWrite = System.currentTimeMillis();
                writePbs(pid, pbStore.toJson());
            }
        }
        String earned = race.takeCredit();      // 0.18: a challenge earned in the run that just ended
        if (earned != null) {
            pbFlashText = earned;
            pbFlashUntil = System.currentTimeMillis() + 10000;
            if (tone != null) tone.startTone(ToneGenerator.TONE_CDMA_HIGH_PBX_SLS, 900);
        }
        java.util.List<io.github.kmmarin.treaddash.race.RaceEvent> rev = race.tick(eng.status);
        if (rev != null && tone != null) for (io.github.kmmarin.treaddash.race.RaceEvent e : rev) raceBeep(e.kind);
        exportState();
        if (active != keepOn) {
            keepOn = active;
            if (active) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    // ------------------------------------------------------------------ phone web page export

    private long lastExport;
    private volatile boolean exporting;

    /** Once a second: what the dashboard shows -> /sdcard/TreadDash/state.json (temp file + rename), served to
     *  phones by the Alexa bridge. Written off the UI thread; skipped if the previous write is still going. */
    void exportState() {
        long now = System.currentTimeMillis();
        if (now - lastExport < 1000 || exporting) return;
        lastExport = now;
        final String json;
        synchronized (eng) {
            Session s = eng.s;
            String bt = null; int bbg = 0;
            if (s.paused()) { bt = "PAUSED — press START to continue"; bbg = Display.ORANGE; }
            else if (s.active && "WarmUp".equals(s.state)) {
                bt = s.warmLeft >= 0 ? "Warm-up · " + io.github.kmmarin.treaddash.core.Fmt.dur(s.warmLeft) + " left" : "Warm-up";
                bbg = Ui.ACCENT_DARK;
            } else if (!s.active && s.finished) {
                bt = "Workout finished · " + io.github.kmmarin.treaddash.core.Fmt.km(s.meters) + " km in "
                        + io.github.kmmarin.treaddash.core.Fmt.dur(s.runSec);
                bbg = 0xFF143D22;
            } else if (!s.active) { bt = "Waiting for a workout — press START on the console"; bbg = Ui.ACCENT_DARK; }
            List<Display.Tile> ts = new ArrayList<Display.Tile>();
            Display.Opt o = opt();
            for (int k = 0; k < Display.COUNT; k++) {
                int id = order[k];
                if (vis()[id]) {
                    Display.Tile dt = Display.tile(id, s, o);
                    dt.region = grid.regionMode() ? io.github.kmmarin.treaddash.core.Regions.NAMES[region[id]] : "grid";
                    ts.add(dt);
                }
            }
            Display.Card cd = eng.runner != null ? Display.card(eng.runner, s, eng.test) : null;
            String js = io.github.kmmarin.treaddash.core.StateJson.build(now, eng.status, bt, bbg, ts, cd, showTrack ? lastTrack : null, runnerName());
            // 0.18: "vo2": {"est":38.3,"category":"Good","from":"5k 25:00 Jan 15","live_run":35.0,"new_high":false}
            io.github.kmmarin.treaddash.core.Vo2.Run ve = Display.vo2Est(s, o), vl = Display.vo2Live(s, o);
            double vb = Display.vo2Value(s, o);
            io.github.kmmarin.treaddash.core.Vo2.Run vp = Display.vo2Perf(s, o);
            String vj = ",\"vo2\":{\"est\":" + (Double.isNaN(vb) ? "null" : String.format(Locale.US, "%.1f", vb))
                    + ",\"vdot\":" + (vp == null ? "null" : String.format(Locale.US, "%.1f", vp.vdot))
                    + ",\"non_exercise\":" + (Double.isNaN(o.nonEx) ? "null" : String.format(Locale.US, "%.1f", o.nonEx))
                    + ",\"category\":" + io.github.kmmarin.treaddash.core.Json.quote(Double.isNaN(vb) ? "" : io.github.kmmarin.treaddash.core.Vo2.category(vb, o.age, o.sex))
                    + ",\"from\":" + io.github.kmmarin.treaddash.core.Json.quote(ve == null ? "" : ve.effort)
                    + ",\"live_run\":" + (vl == null ? "null" : String.format(Locale.US, "%.1f", vl.vdot))
                    + ",\"new_high\":" + Display.vo2NewHigh(s, o) + "}";
            io.github.kmmarin.treaddash.core.Fitness.Day fd = Display.fitnessToday(s, o);
            if (fd != null)
                vj += String.format(Locale.US, ",\"fitness\":{\"ctl\":%.1f,\"atl\":%.1f,\"tsb\":%.1f,\"form\":%s,\"today_trimp\":%.1f}",
                        fd.ctl, fd.atl, fd.tsb, io.github.kmmarin.treaddash.core.Json.quote(io.github.kmmarin.treaddash.core.Fitness.formWord(fd.tsb)), s.active ? s.trimp : 0);
            int end = js.lastIndexOf('}');
            json = end > 0 ? js.substring(0, end) + vj + js.substring(end) : js;
        }
        exporting = true;
        new Thread(new Runnable() {
            public void run() {
                try {
                    File dir = new File("/sdcard/TreadDash");
                    if (dir.isDirectory() || dir.mkdirs()) {
                        File tmp = new File(dir, "state.json.tmp");
                        FileOutputStream o = new FileOutputStream(tmp);
                        try { o.write(json.getBytes("UTF-8")); } finally { o.close(); }
                        tmp.renameTo(new File(dir, "state.json"));
                    }
                } catch (Exception ignored) {
                } finally { exporting = false; }
            }
        }).start();
    }

    // ------------------------------------------------------------------ other screens

    void showSettings() { onDash = false; setContentView(new SettingsScreen(this).build()); }

    void showWorkouts() { onDash = false; loadPrograms(); setContentView(new WorkoutsScreen(this).build()); }

    void showEditor(Program p) { onDash = false; setContentView(new EditorScreen(this, p).build()); }

    Button btn(String t, View.OnClickListener l) { return Ui.button(this, t, l); }
}
