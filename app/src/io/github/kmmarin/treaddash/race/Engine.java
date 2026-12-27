package io.github.kmmarin.treaddash.race;

import java.util.List;

/**
 * Owns the Session and the current Race; fed by a LogTailer (live) or LogReplayer (test) thread.
 * The UI reads it while holding its monitor (synchronized (engine) { ... }). No Android imports.
 */
public final class Engine {
    public final Session s = new Session();
    /** the race being run (null = none armed); updated after every log line that changed the session */
    public Race race;
    /** the HR Flow course being run (null = none) */
    public HrFlow flow;
    /** 0.18: the Split Hunter / Fartlek session (null = none) */
    public SplitGame split;
    public String status = "Starting…";
    public String source = "";
    public boolean catchingUp;
    public long linesFed;
    /** log seconds per wall second (1 live, N for a replay): lets the UI interpolate between log ticks */
    public double rate = 1;
    /** wall clock (ms) when runSec last changed, for 60 fps interpolation */
    public long tickWallMs;
    private int lastRunSec = -1;
    private Thread thread;
    private Stoppable worker;

    public interface Stoppable extends Runnable { void stop(); }

    /** Feeds lines in order; quiet = initial catch-up. */
    public synchronized void feed(List<String> lines, boolean quiet) {
        for (int i = 0; i < lines.size(); i++) feedOne(lines.get(i), quiet);
    }

    public synchronized void feedOne(String line, boolean quiet) {
        linesFed++;
        if (WolfParser.feed(line, s)) {
            if (s.runSec != lastRunSec) { lastRunSec = s.runSec; tickWallMs = System.currentTimeMillis(); }
            if (quiet) return;                 // catch-up / skipped replay: the game joins at the live edge
            if (race != null) race.update(s);
            if (flow != null) flow.update(s);
            if (split != null) split.update(s);
        }
    }

    public synchronized void setStatus(String st) { status = st; }

    public synchronized void setRace(Race r) {
        race = r;
        if (r != null) r.update(s);
    }

    public synchronized void setFlow(HrFlow f) {
        flow = f;
        if (f != null) f.update(s);
    }

    public void start(Stoppable w, double rate) {
        stop();
        this.rate = rate > 0 ? rate : 1;
        worker = w;
        thread = new Thread(w, "treadrace-log");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        if (worker != null) worker.stop();
        if (thread != null) {
            thread.interrupt();
            try { thread.join(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        worker = null; thread = null;
    }
}
