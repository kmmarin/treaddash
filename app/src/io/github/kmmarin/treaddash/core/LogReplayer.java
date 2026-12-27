package io.github.kmmarin.treaddash.core;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Test source: feeds a saved log file at N x real time (by the lines' own timestamps) instead of tailing.
 * skipSec: the first skipSec seconds of the log (from its first line) are fed instantly. No Android imports.
 */
public final class LogReplayer implements Engine.Stoppable {
    private final String path;
    private final Engine eng;
    private final double speed, skipSec;
    private volatile boolean stop;

    public LogReplayer(String path, double speed, double skipSec, Engine eng) {
        this.path = path; this.eng = eng; this.speed = speed > 0 ? speed : 1; this.skipSec = Math.max(0, skipSec);
    }

    public void stop() { stop = true; }

    public void run() {
        String name = path.substring(path.lastIndexOf('/') + 1);
        eng.source = name;
        String tag = "Replay " + String.format(Locale.US, "%.0f", speed) + "× · " + name;
        eng.setStatus(tag);
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"), 1 << 16);
            long t0 = -1, lastT = -1, dayOff = 0;
            long wall0 = 0;
            double logStart = 0;
            List<String> batch = new ArrayList<String>();
            String line;
            while (!stop && (line = r.readLine()) != null) {
                int tod = WolfParser.timeOfDayMs(line);
                if (tod < 0) { batch.add(line); continue; }
                long t = tod + dayOff;
                if (lastT >= 0 && t < lastT - 12L * 3600 * 1000) { dayOff += 24L * 3600 * 1000; t += 24L * 3600 * 1000; }
                lastT = t;
                if (t0 < 0) t0 = t;
                if (t - t0 < skipSec * 1000) { batch.add(line); if (batch.size() > 5000) flush(batch, true); continue; }
                if (wall0 == 0) { flush(batch, true); wall0 = System.currentTimeMillis(); logStart = t; }
                double due = wall0 + (t - logStart) / speed;
                long now = System.currentTimeMillis();
                if (due > now) {
                    flush(batch, false);
                    long sl = (long) (due - now);
                    if (sl > 0) Thread.sleep(Math.min(sl, 2000));
                    while (!stop && System.currentTimeMillis() < due) Thread.sleep(Math.max(1, Math.min(50, (long) (due - System.currentTimeMillis()))));
                }
                // feed line by line so the program runner sees every step
                eng.feedOne(line, false);
            }
            flush(batch, false);
            if (!stop) eng.setStatus(tag + " · finished");
        } catch (IOException e) {
            eng.setStatus("Replay: cannot read " + path + " (" + e.getMessage() + ")");
        } catch (InterruptedException e) {
            // stopped
        } finally {
            if (r != null) { try { r.close(); } catch (IOException e) { /* ignore */ } }
        }
    }

    private void flush(List<String> batch, boolean quiet) {
        if (batch.isEmpty()) return;
        eng.feed(batch, quiet);
        batch.clear();
    }
}
