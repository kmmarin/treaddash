package io.github.kmmarin.treaddash.raceui;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.kmmarin.treaddash.race.Bests;
import io.github.kmmarin.treaddash.race.ChallengeBook;
import io.github.kmmarin.treaddash.race.Engine;
import io.github.kmmarin.treaddash.race.GhostScan;
import io.github.kmmarin.treaddash.race.HrZones;
import io.github.kmmarin.treaddash.race.Json;
import io.github.kmmarin.treaddash.race.Result;
import io.github.kmmarin.treaddash.race.RunCredit;
import io.github.kmmarin.treaddash.core.Profiles;
import io.github.kmmarin.treaddash.core.RunLog;

/**
 * Files of one runner profile ("me": the shared /sdcard/TreadRace; others: /sdcard/TreadDash/profiles/<id>/race). Shared storage (/sdcard/TreadRace): bests.json (pushed by tools/sync_bests.py from the dash history),
 * bests.local.json (TreadRace's own PRs), challenges.json (attempts + badges), cache/ghosts.json (ghost scan per
 * log file) and results/*.json (export for a dash integration). Results are also kept in the app's private files.
 */
final class Store {
    static final String LOG_DIR = "/sdcard/.wolflogs";
    /** the shared TreadRace folder: race data of the "me" profile */
    static final String TREADRACE = "/sdcard/TreadRace";
    /** ghost cache per workout (shared by all runner profiles; each takes only the workouts it owns) */
    static final String GHOST_CACHE = "/sdcard/TreadDash/cache/ghosts-workouts.json";
    /** 0.18: per-workout run evidence for challenge credits (RunCredit), same keys as the ghost cache */
    static final String EVIDENCE_CACHE = "/sdcard/TreadDash/cache/evidence-workouts-2.json";   // -2: + whole-workout metres/seconds
    /** challenges credited from runs by the last scan that were new (for the "Challenge earned" banner) */
    final List<RunCredit.Credit> newCredits = new ArrayList<RunCredit.Credit>();
    /** 0.18: this runner's past workouts (day, start, metres, seconds) for the Avg pace tile's best */
    volatile List<io.github.kmmarin.treaddash.core.AvgBest.Run> avgRuns = new ArrayList<io.github.kmmarin.treaddash.core.AvgBest.Run>();
    private static final Object SCAN_LOCK = new Object();

    /** this runner's race folder (TreadRace's for "me", profiles/<id>/race otherwise) */
    final String DIR;
    final File privateDir;
    final String profileId, profileName;
    final File pbsFile, zonesFile;
    final RunLog runs;
    final Bests bests = new Bests();
    ChallengeBook book = new ChallengeBook();
    /** the runner's heart-rate zones (TreadDash's zones.json, else Apple defaults) */
    volatile HrZones zones = HrZones.APPLE;
    /** a new runner's entered recent time (0 = none) */
    double seedD, seedS;
    String seedDate = "";

    /** re-reads the runner's zones file (at launch and whenever the menu opens) */
    void loadZones() { zones = HrZones.fromFile(read(zonesFile)); }
    volatile String scanStatus = "";

    /** "me" / no profiles: everything where it always was */
    Store(File privateDir) {
        this(privateDir, Profiles.ME, "Me", new File(TREADRACE), new File("/sdcard/TreadDash/pbs.json"),
                new File("/sdcard/TreadDash/zones.json"), new RunLog());
    }

    Store(File privateDir, String profileId, String profileName, File raceDir, File pbsFile, File zonesFile, RunLog runs) {
        boolean me = Profiles.ME.equals(profileId);
        this.privateDir = me ? privateDir : new File(privateDir, "profiles/" + profileId);
        this.profileId = profileId; this.profileName = profileName;
        this.DIR = raceDir.getPath();
        this.pbsFile = pbsFile; this.zonesFile = zonesFile;
        this.runs = runs;
        // a new runner without any time races at a gentle 7:00/km until their first run ("me" keeps 5:30/km)
        if (!me) bests.fallback5k = Profiles.GENTLE_PACE * 5;
    }

    void load() {
        loadZones();
        String t = read(new File(DIR, "bests.json"));
        if (t != null) try { bests.loadJson(t, "dash history"); } catch (RuntimeException ignored) { }
        if (seedD > 0 && seedS > 0) bests.offer(seedD, seedS, "entered " + seedDate);
        // TreadDash's personal bests (0.1 km best efforts from the logs + live PRs): the same numbers everywhere
        t = read(pbsFile);
        if (t != null) try {
            io.github.kmmarin.treaddash.core.PbStore pb = io.github.kmmarin.treaddash.core.PbStore.parse(t);
            for (int i = 0; i < io.github.kmmarin.treaddash.core.BestEfforts.DISTS.length; i++) {
                io.github.kmmarin.treaddash.core.PbStore.Pb p = pb.get(i);
                if (p != null) bests.offer(p.d, p.s, "PB " + p.date);
            }
        } catch (RuntimeException ignored) { }
        t = read(new File(DIR, "bests.local.json"));
        if (t != null) try { bests.loadJson(t, "TreadRace"); } catch (RuntimeException ignored) { }
        t = read(new File(DIR, "challenges.json"));
        if (t != null) try { book = ChallengeBook.parse(t); } catch (RuntimeException ignored) { }
    }

    /**
     * scans the console's logs for ghosts (cached per file name + size, per workout) and offers this runner the
     * workouts they own (RunLog: recorded while their profile was active; older ones belong to "me");
     * call on a background thread
     */
    void scanGhosts(Engine lock) {
        synchronized (SCAN_LOCK) { scanGhostsLocked(lock); }
    }

    @SuppressWarnings("unchecked")
    private void scanGhostsLocked(Engine lock) {
        File[] fs = new File(LOG_DIR).listFiles();
        if (fs == null) { scanStatus = "Cannot read " + LOG_DIR; return; }
        Arrays.sort(fs);
        File cacheF = new File(GHOST_CACHE);
        Map<String, Object> cache = new LinkedHashMap<String, Object>();
        String ct = read(cacheF);
        if (ct != null) try { cache = (Map<String, Object>) Json.parse(ct); } catch (RuntimeException ignored) { }
        Map<String, Object> evCache = new LinkedHashMap<String, Object>();
        String et = read(new File(EVIDENCE_CACHE));
        if (et != null) try { evCache = (Map<String, Object>) Json.parse(et); } catch (RuntimeException ignored) { }
        Map<String, String> evOut = new LinkedHashMap<String, String>();
        List<RunCredit.Evidence> evidence = new ArrayList<RunCredit.Evidence>();
        Map<String, String> out = new LinkedHashMap<String, String>();
        int i = 0, logs = 0, mine = 0;
        boolean changed = false;
        for (File f : fs) if (f.getName().matches("\\d{4}-\\d\\d-\\d\\d_logs.*\\.txt")) logs++;
        for (File f : fs) {
            if (!f.getName().matches("\\d{4}-\\d\\d-\\d\\d_logs.*\\.txt")) continue;
            i++;
            String key = f.getName() + ":" + f.length();
            List<Bests.WorkoutEfforts> ws;
            List<RunCredit.Evidence> evs = new ArrayList<RunCredit.Evidence>();
            String day = f.getName().substring(0, 10);
            if (cache.containsKey(key) && evCache.get(key) instanceof List) {
                ws = Bests.parsePerWorkout(cache.get(key));
                for (Object o : (List<Object>) evCache.get(key)) { RunCredit.Evidence e = RunCredit.Evidence.parse(o); if (e != null) evs.add(e); }
            } else {
                scanStatus = "Looking for your ghosts: log " + i + " of " + logs + "…";
                try {
                    List<GhostScan.Workout> wk = GhostScan.scan(f.getPath());
                    ws = Bests.effortsPerWorkout(wk, f.getName());
                    for (int k = 0; k < wk.size(); k++) evs.add(RunCredit.of(wk.get(k), ws.get(k).efforts, day));
                } catch (IOException e) {
                    continue;
                }
                changed = true;
            }
            out.put(key, Bests.perWorkoutJson(ws));
            StringBuilder eb = new StringBuilder("[");
            for (RunCredit.Evidence e : evs) { if (eb.length() > 1) eb.append(','); eb.append(e.toJson()); }
            evOut.put(key, eb.append(']').toString());
            for (RunCredit.Evidence e : evs) if (runs.belongs(profileId, day, e.tod)) evidence.add(e);
            for (Bests.WorkoutEfforts w : ws) {
                if (!runs.belongs(profileId, day, w.tod)) continue;
                mine++;
                synchronized (lock) { for (GhostScan.Effort e : w.efforts) bests.offerGhost(e); }
            }
        }
        if (changed || out.size() != cache.size()) {
            StringBuilder b = new StringBuilder("{");
            for (Map.Entry<String, String> e : out.entrySet()) {
                if (b.length() > 1) b.append(',');
                b.append(Json.quote(e.getKey())).append(':').append(e.getValue());
            }
            write(cacheF, b.append('}').toString());
        }
        if (changed || evOut.size() != evCache.size()) {
            StringBuilder b = new StringBuilder("{");
            for (Map.Entry<String, String> e : evOut.entrySet()) {
                if (b.length() > 1) b.append(',');
                b.append(Json.quote(e.getKey())).append(':').append(e.getValue());
            }
            write(new File(EVIDENCE_CACHE), b.append('}').toString());
        }
        // TreadDash's dated PBs (pbs.json) count as runs too
        String pt = read(pbsFile);
        if (pt != null) try {
            io.github.kmmarin.treaddash.core.PbStore pb = io.github.kmmarin.treaddash.core.PbStore.parse(pt);
            for (int k = 0; k < io.github.kmmarin.treaddash.core.BestEfforts.DISTS.length; k++) {
                io.github.kmmarin.treaddash.core.PbStore.Pb p = pb.get(k);
                if (p == null || p.date.length() < 10) continue;
                RunCredit.Evidence e = new RunCredit.Evidence();
                e.day = p.date.substring(0, 10);
                for (int j = 0; j < Bests.DISTS.length; j++) if (Math.abs(Bests.DISTS[j] - p.d) < 0.5) e.distSecs[j] = p.s;
                evidence.add(e);
            }
        } catch (RuntimeException ignored) { }
        List<io.github.kmmarin.treaddash.core.AvgBest.Run> ar = new ArrayList<io.github.kmmarin.treaddash.core.AvgBest.Run>();
        for (RunCredit.Evidence e : evidence) if (e.totalM > 0) ar.add(new io.github.kmmarin.treaddash.core.AvgBest.Run(e.day, e.tod, e.totalM, e.totalS));
        avgRuns = ar;
        synchronized (lock) {
            List<RunCredit.Credit> cr = RunCredit.apply(book, evidence);
            if (!cr.isEmpty()) { write(new File(DIR, "challenges.json"), book.toJson()); newCredits.addAll(cr); }
        }
        synchronized (lock) {
            scanStatus = mine == 0 ? profileName + ": no runs yet, so no ghosts"
                    : profileName + ": ghosts from " + mine + " run" + (mine == 1 ? "" : "s") + ", " + bests.ghosts.size() + " distances";
        }
    }

    /**
     * saves a finished race: private copy + export; updates PRs and the challenge book. A replayed log is a test:
     * its results go to results-replay/ and touch neither the PRs nor the badges.
     */
    String saveResult(Result r, String stamp, boolean replay) {
        String name = stamp + "_" + r.id + (r.dnf ? "_dnf" : "") + ".json";
        String json = r.toJson();
        String sub = replay ? "results-replay" : "results";
        write(new File(new File(privateDir, sub), name), json);
        boolean ok = write(new File(DIR + "/" + sub, name), json);
        if (replay) return ok ? DIR + "/" + sub + "/" + name : new File(new File(privateDir, sub), name).getPath();
        write(new File(DIR, "bests.local.json"), bests.toJson());
        if ("challenge".equals(r.type) || "hrflow".equals(r.type)) {
            book.record(r);
            write(new File(DIR, "challenges.json"), book.toJson());
        }
        return ok ? DIR + "/results/" + name : new File(new File(privateDir, "results"), name).getPath();
    }

    /** 0.18 Split Hunter: results/splits[-replay]/<stamp>_<key>.json; best score per pattern in splits-best.json (not for replays) */
    void saveSplit(io.github.kmmarin.treaddash.race.SplitGame g, String stamp, String date, boolean replay) {
        String name = stamp + "_" + g.cfg.key() + ".json";
        String sub = replay ? "splits-replay" : "splits";
        write(new File(new File(privateDir, sub), name), g.toJson(date));
        write(new File(DIR + "/" + sub, name), g.toJson(date));
        if (replay || g.total <= splitBest(g.cfg.key())) return;
        Map<String, Object> m = splitBests();
        StringBuilder b = new StringBuilder("{\n");
        boolean first = true;
        m.remove(g.cfg.key());
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (!(e.getValue() instanceof Map)) continue;
            Map<?, ?> v = (Map<?, ?>) e.getValue();
            b.append(first ? "" : ",\n").append("  ").append(Json.quote(e.getKey())).append(": {\"score\": ")
             .append(((Double) v.get("score")).intValue()).append(", \"date\": ").append(Json.quote(String.valueOf(v.get("date"))))
             .append(", \"title\": ").append(Json.quote(String.valueOf(v.get("title")))).append('}');
            first = false;
        }
        b.append(first ? "" : ",\n").append("  ").append(Json.quote(g.cfg.key())).append(": {\"score\": ").append(g.total)
         .append(", \"date\": ").append(Json.quote(date)).append(", \"title\": ").append(Json.quote(g.cfg.title())).append('}');
        write(new File(DIR, "splits-best.json"), b.append("\n}\n").toString());
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> splitBests() {
        String t = read(new File(DIR, "splits-best.json"));
        if (t != null) try {
            Object o = Json.parse(t);
            if (o instanceof Map) return new LinkedHashMap<String, Object>((Map<String, Object>) o);
        } catch (RuntimeException ignored) { }
        return new LinkedHashMap<String, Object>();
    }

    /** best score for a Split Hunter key, 0 = none */
    int splitBest(String key) {
        Object v = splitBests().get(key);
        if (v instanceof Map && ((Map<?, ?>) v).get("score") instanceof Double) return ((Double) ((Map<?, ?>) v).get("score")).intValue();
        return 0;
    }

    List<String> resultFiles() {
        List<String> l = new ArrayList<String>();
        File[] fs = new File(DIR + "/results").listFiles();
        if (fs != null) for (File f : fs) l.add(f.getName());
        return l;
    }

    static String read(File f) {
        if (!f.isFile()) return null;
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                return new String(o.toByteArray(), "UTF-8");
            } finally { in.close(); }
        } catch (IOException e) {
            return null;
        }
    }

    static boolean write(File f, String text) {
        try {
            File dir = f.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
            File tmp = new File(f.getPath() + ".tmp");
            FileOutputStream o = new FileOutputStream(tmp);
            try { o.write(text.getBytes("UTF-8")); } finally { o.close(); }
            return tmp.renameTo(f) || (f.delete() && tmp.renameTo(f));
        } catch (IOException e) {
            return false;
        }
    }
}
