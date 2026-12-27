package io.github.kmmarin.treaddash.raceui;

import android.app.Activity;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.github.kmmarin.treaddash.race.Challenges;
import io.github.kmmarin.treaddash.race.Engine;
import io.github.kmmarin.treaddash.race.Field;
import io.github.kmmarin.treaddash.race.HrCourse;
import io.github.kmmarin.treaddash.race.HrFlow;
import io.github.kmmarin.treaddash.race.Race;
import io.github.kmmarin.treaddash.race.RaceEvent;
import io.github.kmmarin.treaddash.race.Result;
import io.github.kmmarin.treaddash.race.Spec;
import io.github.kmmarin.treaddash.race.SplitGame;
import io.github.kmmarin.treaddash.core.Profiles;
import io.github.kmmarin.treaddash.core.RunLog;

/**
 * The TreadRace game inside TreadDash: owns the race engine (fed with TreadDash's log lines), the race/challenge
 * picker (MenuScreen), the full-screen race view and the HR Flow view. It is a Context (the activity) so the ported
 * TreadRace views work unchanged. Results/bests stay in /sdcard/TreadRace (shared with the TreadRace app).
 */
public final class RaceHost extends ContextWrapper {
    /** what TreadDash's activity does when the game opens/closes screens */
    public interface Shell {
        void showGame(View v);      // full screen (picker / race results)
        void backToDash();          // race armed, picked or closed: back to the dashboard (track panel)
        boolean sound();
        /** the runner profile changed in the picker (old = the previous id): reload PBs, zones, ... */
        void profileChanged(String old);
    }

    public final Engine eng = new Engine();
    volatile Store store;
    /** runner profiles (0.16): owned by TreadDash's activity, null = single runner */
    Profiles profiles;
    RunLog runs;
    private final java.io.File filesDir;
    final SharedPreferences prefs;
    final Shell shell;
    MenuScreen menu;
    RaceView raceView;
    HrFlowView flowView;
    SplitView splitView;
    /** 0.18 Split Hunter settings (saved in prefs) */
    final SplitGame.Config splitCfg = new SplitGame.Config();
    private boolean savedSplit, shownSplit;
    // settings (same meaning as in TreadRace)
    String raceId = "5k";
    Field.Difficulty diff = Field.Difficulty.RACE;
    boolean ghost = true, sound = true, follow = false;
    String flowId = "gentle";
    HrCourse.Level flowLevel = HrCourse.Level.NORMAL;
    String lastSaved = "";
    boolean savedResult;
    public boolean replaying;
    public long fixedSeed;
    private boolean scanning, shownResult, finishedSplit;
    private android.widget.LinearLayout menuFrame;

    public RaceHost(Activity a, SharedPreferences prefs, Shell shell) {
        super(a);
        this.prefs = prefs;
        this.shell = shell;
        raceId = prefs.getString("race_race", "5k");
        diff = Field.Difficulty.parse(prefs.getString("race_diff", "race"));
        ghost = prefs.getBoolean("race_ghost", true);
        follow = prefs.getBoolean("race_follow", false);
        flowId = prefs.getString("race_flow", "gentle");
        flowLevel = HrCourse.Level.parse(prefs.getString("race_flowLevel", "normal"));
        filesDir = a.getFilesDir();
        store = new Store(filesDir);
        raceView = new RaceView(this);
        flowView = new HrFlowView(this);
        splitView = new SplitView(this);
        splitCfg.pattern = SplitGame.Pattern.parse(prefs.getString("split_pattern", "FAST_FLOAT"));
        splitCfg.unit = prefs.getFloat("split_unit", 400);
        splitCfg.count = prefs.getInt("split_count", 6);
        splitCfg.flt = SplitGame.FloatLevel.parse(prefs.getString("split_float", "STEADY"));
        splitCfg.surprise = prefs.getBoolean("split_surprise", false);
    }

    /** loads bests/challenges and scans the logs for ghosts once (background) */
    public void boot() {
        store.load();
        store.loadZones();
        if (scanning) return;
        scanning = true;
        scan(store);
    }

    private void scan(final Store st) { scan(st, false); }

    /** announce = credits found by this scan get the "Challenge earned" banner (a run just ended), else silent */
    private void scan(final Store st, final boolean announce) {
        new Thread(new Runnable() {
            public void run() {
                st.scanGhosts(eng);
                if (!announce) synchronized (eng) { st.newCredits.clear(); }
            }
        }, "treaddash-ghosts").start();
    }

    private boolean wasActive;
    private long creditShownAt;

    /**
     * Polled by the dashboard (~5 Hz): when a live workout ends, rescans the logs (today's file changed) so the run
     * credits challenges; returns one "Challenge earned: ..." text at a time (every 10 s), else null.
     */
    public String takeCredit() {
        boolean active;
        synchronized (eng) { active = eng.s.active; }
        if (wasActive && !active && !replaying) scan(store, true);
        wasActive = active;
        if (System.currentTimeMillis() - creditShownAt < 10000) return null;
        synchronized (eng) {
            if (store.newCredits.isEmpty()) return null;
            io.github.kmmarin.treaddash.race.RunCredit.Credit c = store.newCredits.remove(0);
            creditShownAt = System.currentTimeMillis();
            return "Challenge earned: " + c.title + " (" + c.metric + ")";
        }
    }

    // ------------------------------------------------------------------ runner profiles

    /** call before boot(): race data, bests and ghosts follow the active profile */
    public void attachProfiles(Profiles p, RunLog r) {
        profiles = p; runs = r;
        store = makeStore();
    }

    Store makeStore() {
        if (profiles == null) return new Store(filesDir);
        Profiles.Profile p = profiles.active();
        Store s = new Store(filesDir, p.id, p.name, profiles.raceDir(p.id, new java.io.File(Store.TREADRACE)),
                profiles.pbs(p.id), profiles.zones(p.id), runs);
        if (p.hasSeed()) { s.seedD = p.seedD; s.seedS = p.seedS; s.seedDate = p.seedDate; }
        return s;
    }

    /** the active runner's name ("" without profiles) */
    public String runnerName() { return profiles == null ? "" : profiles.active().name; }

    /** makes `id` the active runner; returns an error to show, or null */
    String switchProfile(String id) {
        if (profiles == null) return "No profiles";
        if (racing() || flowing()) return "Stop the race / course first: it belongs to " + runnerName();
        String old = profiles.active;
        if (id.equals(old)) return null;
        if (!profiles.setActive(id)) return "No such runner";
        profiles.save();
        reloadStore();
        shell.profileChanged(old);
        return null;
    }

    /**
     * adds a runner (p == null; they become the active runner unless a race runs) or renames / re-seeds one.
     * Returns an error to show, or null.
     */
    String saveProfile(Profiles.Profile p, String name, double seedD, double seedS, String today) {
        if (profiles == null) return "No profiles";
        try {
            if (p == null) {
                Profiles.Profile n = profiles.add(name, seedD, seedS, today);
                if (!profiles.save()) { profiles.list.remove(n); return "Could not save (storage permission?)"; }
                switchProfile(n.id);
                return null;
            }
            String bad = profiles.checkName(name, p.id);
            if (bad != null) return bad;
            Profiles.setSeed(p, seedD, seedS, p.hasSeed() && p.seedD == seedD && p.seedS == seedS ? p.seedDate : today);
            profiles.rename(p.id, name);
            profiles.save();
            if (p.id.equals(profiles.active().id)) reloadStore();
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    /** soft delete (folder to profiles/_deleted); deleting the active runner switches to "me" */
    String deleteProfile(String id) {
        if (profiles == null) return "No profiles";
        boolean active = id.equals(profiles.active().id);
        if (active && (racing() || flowing())) return "Stop the race / course first";
        try {
            String old = profiles.active;
            profiles.delete(id, new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()));
            profiles.save();
            if (active) { reloadStore(); shell.profileChanged(old); }
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    /** the active runner's data changed (switch, rename, new seed): fresh bests, challenges, zones and ghosts */
    void reloadStore() {
        Store s = makeStore();
        s.load();
        store = s;
        scan(s);
    }

    /** new log source (live / replay): forget the session and any race */
    public void resetSource(boolean replay, double rate) {
        synchronized (eng) {
            eng.s.reset();
            eng.race = null; eng.flow = null; eng.split = null;
            eng.rate = rate > 0 ? rate : 1;
        }
        replaying = replay;
    }

    void savePrefs() {
        prefs.edit().putString("race_race", raceId).putString("race_diff", diff.name()).putBoolean("race_ghost", ghost)
             .putBoolean("race_follow", follow).putString("race_flow", flowId).putString("race_flowLevel", flowLevel.name())
             .putString("split_pattern", splitCfg.pattern.name()).putFloat("split_unit", (float) splitCfg.unit).putInt("split_count", splitCfg.count)
             .putString("split_float", splitCfg.flt.name()).putBoolean("split_surprise", splitCfg.surprise).apply();
    }

    /** the seed the picker previewed: the next race uses it, so the field list and its pace hint are the real race */
    long nextSeed;

    long seed() {
        if (fixedSeed != 0) return fixedSeed;
        if (nextSeed != 0) { long s = nextSeed; nextSeed = 0; return s; }
        return newSeed();
    }

    static long newSeed() { return Math.max(1, (System.currentTimeMillis() / 1000) % 100000); }

    /** the seed the next race will use (picked now, kept until a race starts) */
    long peekSeed() {
        if (fixedSeed != 0) return fixedSeed;
        if (nextSeed == 0) nextSeed = newSeed();
        return nextSeed;
    }

    static int today() { return Integer.parseInt(new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date())); }

    // ------------------------------------------------------------------ screens

    /** the race / challenge / HR Flow picker, full screen with a Back button */
    public void openPicker() {
        store.loadZones();
        if (menu == null) {
            menu = new MenuScreen(this);
            menuFrame = Ui.col(this);
            menuFrame.setBackgroundColor(Ui.BG);
            menuFrame.addView(menu.root, Ui.lp(android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, 1, 0));
        }
        menu.refresh();
        if (menuFrame.getParent() != null) ((android.view.ViewGroup) menuFrame.getParent()).removeView(menuFrame);
        shell.showGame(menuFrame);
    }

    /** the picker on its Splits tab */
    public void openSplitPicker() { openPicker(); menu.tab = 1; menu.refresh(); }

    void closePicker() { shell.backToDash(); }

    /** the full TreadRace race screen (standings, results) */
    public void openRaceView() {
        if (raceView.getParent() != null) ((android.view.ViewGroup) raceView.getParent()).removeView(raceView);
        shell.showGame(raceView);
    }

    public View flowView() {
        return flowView;
    }

    /** full-screen HR Flow (the TreadRace view) */
    public void openFlowView() {
        if (flowView.getParent() != null) ((android.view.ViewGroup) flowView.getParent()).removeView(flowView);
        shell.showGame(flowView);
    }

    // ---- HR Flow from the track panel's own picker
    public String flowId() { return flowId; }
    public HrCourse.Level flowLevel() { return flowLevel; }
    public void setFlowLevel(HrCourse.Level l) { flowLevel = l; savePrefs(); }
    public List<HrCourse> courses() { store.loadZones(); return HrCourse.all(today(), store.zones); }
    public String zonesLine() { store.loadZones(); return store.zones.label(); }

    public void startFlowById(String id) {
        store.loadZones();
        flowId = id;
        savePrefs();
        startFlow(HrCourse.byId(id, today(), store.zones));
    }

    /** results "Again" */
    public void flowAgainPublic() { flowAgain(); }

    /** results "Menu" / Stop: end the course (saved if it ran), back to the course picker */
    public void closeFlow() {
        synchronized (eng) {
            if (eng.flow != null && eng.flow.state != HrFlow.State.FINISHED) eng.flow.abort("Course abandoned");
            saveIfDone();
            eng.flow = null;
        }
    }

    void startRace(Spec s) {
        if (s == null) return;
        synchronized (eng) {
            eng.flow = null; eng.split = null;
            eng.setRace(new Race(s, diff, seed(), store.bests, ghost && s.type != Spec.Type.CHALLENGE));
        }
        savedResult = false; shownResult = false;
        lastSaved = "";
        raceView.reset();
        shell.backToDash();
    }

    /** start a race from an intent (tests): race id or challenge id */
    public void startById(String race, String challenge) {
        Spec s = challenge != null ? Challenges.byId(challenge, seed()) : Spec.race(race);
        if (race != null) raceId = race;
        startRace(s);
    }

    void startFlow(HrCourse c) {
        synchronized (eng) {
            eng.race = null; eng.split = null;
            eng.setFlow(new HrFlow(c, flowLevel));
        }
        savedResult = false; shownResult = false;
        lastSaved = "";
        flowView.reset();
        shell.backToDash();
    }

    void flowAgain() {
        HrFlow old;
        synchronized (eng) { old = eng.flow; }
        if (old == null) { shell.backToDash(); return; }
        store.loadZones();
        startFlow(HrCourse.byId(old.course.id, today(), store.zones));
    }

    public void quitFlow() {
        synchronized (eng) {
            if (eng.flow != null && eng.flow.state != HrFlow.State.FINISHED) eng.flow.abort("Course abandoned");
            saveIfDone();
            eng.flow = null;
        }
        shell.backToDash();
    }

    void raceAgain() {
        Race old;
        synchronized (eng) { old = eng.race; }
        if (old == null) { shell.backToDash(); return; }
        Spec s = old.spec.type == Spec.Type.CHALLENGE ? Challenges.byId(old.spec.id, seed()) : Spec.race(old.spec.id);
        startRace(s == null ? old.spec : s);
    }

    public void quitRace() {
        synchronized (eng) {
            if (eng.race != null && eng.race.state != Race.State.FINISHED) eng.race.abort("Race abandoned");
            saveIfDone();
            eng.race = null;
        }
        shell.backToDash();
    }

    /** full-screen "Menu": quit the race (saved if it ran) and open the race picker */
    void quitToPicker() {
        synchronized (eng) {
            if (eng.race != null && eng.race.state != Race.State.FINISHED) eng.race.abort("Race abandoned");
            saveIfDone();
            eng.race = null;
        }
        openPicker();
    }

    /** track panel "Race again": same race id + difficulty, new seed (as the results button) */
    public void raceAgainPublic() { raceAgain(); }

    /** the race is over (finished, or stopped after it ran): the track panel offers Race again */
    public boolean raceDone() {
        synchronized (eng) {
            return eng.race != null && (eng.race.state == Race.State.FINISHED || eng.race.state == Race.State.ABORTED);
        }
    }

    // ------------------------------------------------------------------ Split Hunter (0.18)

    /** start the configured Split Hunter / fartlek session (new seed) */
    void startSplit() {
        splitCfg.diff = diff;
        splitCfg.seed = seed();
        SplitGame.Config c = copy(splitCfg);
        synchronized (eng) {
            eng.race = null; eng.flow = null;
            eng.split = new SplitGame(c, store.bests);
            eng.split.update(eng.s);
        }
        savedSplit = false; shownSplit = false;
        splitView.reset();
        shell.backToDash();
    }

    static SplitGame.Config copy(SplitGame.Config a) {
        SplitGame.Config c = new SplitGame.Config();
        c.pattern = a.pattern; c.unit = a.unit; c.count = a.count; c.diff = a.diff; c.flt = a.flt; c.surprise = a.surprise; c.seed = a.seed;
        return c;
    }

    public void splitAgain() {
        SplitGame old;
        synchronized (eng) { old = eng.split; }
        if (old != null) { splitCfg.pattern = old.cfg.pattern; splitCfg.unit = old.cfg.unit; splitCfg.count = old.cfg.count; splitCfg.flt = old.cfg.flt; splitCfg.surprise = old.cfg.surprise; }
        startSplit();
    }

    public void quitSplit() {
        synchronized (eng) {
            if (eng.split != null) { eng.split.abort("Stopped"); saveSplitIfDone(); }
            eng.split = null;
        }
        shell.backToDash();
    }

    void quitSplitToPicker() {
        synchronized (eng) {
            if (eng.split != null) { eng.split.abort("Stopped"); saveSplitIfDone(); }
            eng.split = null;
        }
        openPicker();
    }

    public boolean splitting() { synchronized (eng) { return eng.split != null; } }

    public boolean splitDone() {
        synchronized (eng) { return eng.split != null && (eng.split.state == SplitGame.State.FINISHED || eng.split.state == SplitGame.State.ABORTED); }
    }

    public void openSplitView() {
        if (splitView.getParent() != null) ((android.view.ViewGroup) splitView.getParent()).removeView(splitView);
        shell.showGame(splitView);
    }

    /** call holding eng: a finished session (or one stopped after it scored) is saved once */
    void saveSplitIfDone() {
        SplitGame g = eng.split;
        if (g == null || savedSplit || g.scores.isEmpty()) return;
        if (g.state != SplitGame.State.FINISHED && g.state != SplitGame.State.ABORTED) return;
        savedSplit = true;
        String stamp = new SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(new Date());
        String date = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(new Date());
        store.saveSplit(g, stamp, date, replaying);
    }

    /** the active runner's past workouts for the Avg pace tile's best (filled by the log scan) */
    public java.util.List<io.github.kmmarin.treaddash.core.AvgBest.Run> avgRuns() { return store.avgRuns; }

    public boolean racing() { synchronized (eng) { return eng.race != null; } }

    public boolean flowing() { synchronized (eng) { return eng.flow != null; } }

    /** the HR Flow course is over (results to show) */
    public boolean flowDone() {
        synchronized (eng) {
            return eng.flow != null && (eng.flow.state == HrFlow.State.FINISHED || (eng.flow.state == HrFlow.State.ABORTED && eng.flow.result != null));
        }
    }

    // ------------------------------------------------------------------ loop (UI thread, ~5 Hz)

    /** events since the last call (beeps + banners); opens the results when a race finishes */
    public List<RaceEvent> tick(String status) {
        List<RaceEvent> evs = null;
        boolean finished = false;
        synchronized (eng) {
            eng.status = status;
            if (eng.race != null) {
                evs = eng.race.takeEvents();
                saveIfDone();
                finished = eng.race.state == Race.State.FINISHED || (eng.race.state == Race.State.ABORTED && eng.race.result != null);
            }
            if (eng.flow != null) {
                evs = eng.flow.takeEvents();
                saveIfDone();
            }
            if (eng.split != null) {
                evs = eng.split.takeEvents();
                saveSplitIfDone();
                if (eng.split.state == SplitGame.State.FINISHED && !shownSplit) { shownSplit = true; finishedSplit = true; }
            }
        }
        if (evs != null) for (RaceEvent e : evs) { raceView.event(e); flowView.event(e); splitView.event(e); }
        if (finishedSplit) { finishedSplit = false; openSplitView(); }
        if (finished && !shownResult) { shownResult = true; openRaceView(); }
        return evs;
    }

    /** call holding eng: writes the result once */
    void saveIfDone() {
        Result res = eng.race != null ? eng.race.result : eng.flow != null ? eng.flow.result : null;
        if (res == null || savedResult) return;
        savedResult = true;
        String stamp = new SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(new Date());
        res.date = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(new Date());
        lastSaved = store.saveResult(res, stamp, replaying);
    }
}
