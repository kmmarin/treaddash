package io.github.kmmarin.treaddash.core;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;

/**
 * Seeds the PBs from the console's iFit logs: every workout in a day's log, best efforts on the 0.1 km grid
 * (BestEfforts), the longest run; dated from the file name (YYYY-MM-DD_logs*.txt). Run on a background thread.
 * No Android imports.
 */
public final class PbScan {
    private PbScan() {}

    /** collects per-workout best efforts from log lines */
    public static final class Collector {
        final Session s = new Session();
        BestEfforts cur = new BestEfforts();
        int wid = Integer.MIN_VALUE, lastPts = -1;
        double curM, curSec;
        public final PbStore out = new PbStore();
        final String date, file;
        /** profiles: only the workouts this runner owns (null = all) */
        final RunLog runs;
        final String who;
        boolean include = true;

        public Collector(String date, String file) { this(date, file, null, null); }

        public Collector(String date, String file, RunLog runs, String who) { this.date = date; this.file = file; this.runs = runs; this.who = who; }

        public void line(String line) {
            if (!WolfParser.feed(line, s)) return;
            if (s.active && s.workoutId != wid) {
                close(); wid = s.workoutId; lastPts = -1;
                include = runs == null || runs.belongs(who, date, s.startTodMs);
            }
            if (include && s.active && s.points != lastPts && s.points > 0) {
                lastPts = s.points;
                cur.add(s.runSec, s.meters);
                curM = s.meters; curSec = s.runSec;
            }
        }

        public void close() {
            if (curM > 0) out.offerRun(cur, curM, curSec, date, file);
            cur = new BestEfforts();
            curM = 0; curSec = 0;
        }
    }

    public static PbStore scanFile(String path, String fileName) throws IOException { return scanFile(path, fileName, null, null); }

    /** only the workouts that runner `who` owns according to `runs` (null runs = every workout) */
    public static PbStore scanFile(String path, String fileName, RunLog runs, String who) throws IOException {
        String date = fileName.length() >= 10 ? fileName.substring(0, 10) : "";
        Collector c = new Collector(date, fileName, runs, who);
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"), 1 << 16);
        try {
            String line;
            while ((line = r.readLine()) != null) c.line(line);
        } finally { r.close(); }
        c.close();
        return c.out;
    }
}
