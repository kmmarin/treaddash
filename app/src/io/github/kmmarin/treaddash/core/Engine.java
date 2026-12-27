package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Owns the Session and the optional ProgramRunner; fed by a LogTailer (live) or LogReplayer (test) thread.
 * The UI reads it while holding its monitor (synchronized (engine) { ... }). No Android imports.
 */
public final class Engine {
    public final Session s = new Session();
    public ProgramRunner runner;
    public MaxHrTest test;          // with the max HR test program
    public String status = "Starting…";
    public String source = "";
    public boolean catchingUp;
    public long linesFed;
    private final List<Integer> events = new ArrayList<Integer>();
    private Thread thread;
    private Stoppable worker;

    public interface Stoppable extends Runnable { void stop(); }

    /** gets every log line after this engine (the race engine of the track panel) */
    public interface LineSink { void line(String line, boolean quiet); }

    public volatile LineSink sink;

    /** Feeds lines in order; quiet = initial catch-up (no beeps). */
    public synchronized void feed(List<String> lines, boolean quiet) {
        for (int i = 0; i < lines.size(); i++) feedOne(lines.get(i), quiet);
    }

    public synchronized void feedOne(String line, boolean quiet) {
        linesFed++;
        LineSink k = sink;
        if (k != null) k.line(line, quiet);
        if (WolfParser.feed(line, s) && runner != null) {
            if (test != null && test.phase == MaxHrTest.RESTING) { test.update(s, runner); return; }   // standing still first
            runner.update(s);
            if (test != null) test.update(s, runner);
            if (!runner.events.isEmpty()) {
                if (!quiet) events.addAll(runner.events);
                runner.events.clear();
            }
        }
    }

    public synchronized List<Integer> takeEvents() {
        List<Integer> l = new ArrayList<Integer>(events);
        events.clear();
        return l;
    }

    public synchronized void setStatus(String st) { status = st; }

    /** max HR test: measure resting HR (2 min standing still) before the warm-up */
    public synchronized void startRest() { if (test != null && !test.started()) test.startRest(); }

    public synchronized void skipRest() { if (test != null) test.skipRest(); }

    public synchronized void setProgram(Program p) {
        runner = p == null ? null : new ProgramRunner(p);
        test = p != null && p.maxTest ? new MaxHrTest() : null;
        if (test != null) test.phase = MaxHrTest.RUNNING;
        if (runner != null) { runner.update(s); runner.events.clear(); }
    }

    public synchronized void skipStep() {
        if (runner != null) {
            runner.skip(s);
            events.addAll(runner.events);
            runner.events.clear();
        }
    }

    public void start(Stoppable w) {
        stop();
        worker = w;
        thread = new Thread(w, "treaddash-log");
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
