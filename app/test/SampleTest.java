import io.github.kmmarin.treaddash.core.*;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Core tests on the synthetic sample log (samples/*_logs.txt + *_expect.properties, made by tools/gen_sample_log.py).
 *   java SampleTest <log> <examples-dir>
 */
public class SampleTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "  ok   " : "  FAIL ") + what);
        if (!ok) fails++;
    }

    static Properties expect;

    static int ex(String k) { return Integer.parseInt(expect.getProperty(k).trim()); }

    static void checkFinal(Session s, String tag) {
        System.out.printf("[%s] %s km  time %d s  avg %s/km  HR avg %d max %d  pauses %d  climb %.0f m  kcal %.0f  splits %d  finished %b%n",
                tag, Fmt.km(s.meters), s.runSec, Fmt.pace(s.avgPace()), s.hrAvg(), s.hrMax, s.pauses, s.climbM, s.kcal,
                s.splits.size(), s.finished);
        check(Math.abs(s.meters - ex("distance_m")) < 1.5, tag + ": distance " + ex("distance_m") + " m");
        check(s.runSec == ex("run_sec"), tag + ": running time " + ex("run_sec") + " s");
        check(s.hrMax == ex("hr_max"), tag + ": HR max " + ex("hr_max"));
        check(s.pauses == ex("pauses"), tag + ": " + ex("pauses") + " pauses");
        check(s.finished && !s.active, tag + ": workout finished");
        check(s.splits.size() == ex("splits"), tag + ": " + ex("splits") + " km splits");
        check(s.kcal > 0 && s.climbM > 0, tag + ": calories and climb estimated");
    }

    /** a workout of steps inside nested repeats (outermost count first) */
    static String nested(String steps, int... times) {
        for (int i = times.length - 1; i >= 0; i--) steps = "{\"repeat\":" + times[i] + ",\"steps\":[" + steps + "]}";
        return "{\"steps\":[" + steps + "]}";
    }

    static String line(int sec, String msg) {
        return String.format(Locale.US, "[1] 1 06:%02d:%02d.0000 %s", sec / 60, sec % 60, msg);
    }

    public static void main(String[] a) throws Exception {
        String log = a[0];
        expect = new Properties();
        try (Reader r = new InputStreamReader(new FileInputStream(log.replace("_logs.txt", "_expect.properties")), "UTF-8")) {
            expect.load(r);
        }
        List<String> lines = Files.readAllLines(Paths.get(log), Charset.forName("UTF-8"));

        System.out.println("== 1. parse the whole log");
        Engine e = new Engine();
        for (String l : lines) e.feedOne(l, false);
        checkFinal(e.s, "parse");
        double sum = 0;
        for (double d : e.s.splits) sum += d;
        check(sum > 0 && sum <= e.s.runSec, "splits add up to less than the running time");
        check(Math.abs(e.s.weight() - Double.parseDouble(expect.getProperty("weight_kg"))) < 1e-9, "weight from the log");
        check(Session.hrZone(150, 185) == 4 && Session.hrZone(100, 185) == 1 && Session.hrZone(170, 185) == 5, "HR zones");
        check(Display.hhmm(e.s.startTodMs).equals(expect.getProperty("start")), "workout start " + Display.hhmm(e.s.startTodMs));

        System.out.println("== 2. constant speed: lap projection");
        {
            Engine ce = new Engine();
            Session cs = ce.s;
            ce.feedOne(line(0, "[Trace:FitPro] Changed state from: Idle to: Workout"), true);
            ce.feedOne(line(0, "[Trace:FitPro] Changed KPH to: 14.4"), true);     // 4 m/s -> 100 s per 400 m
            for (int sec = 0; sec <= 250; sec++) {
                ce.feedOne(line(sec, "[Trace:Workout] SetMeters " + (sec * 4)), true);
                ce.feedOne(line(sec, "[Trace:Workout] Set current time (r) to " + sec + " from RunningTime " + sec), true);
                if (sec == 130) check(Math.abs(cs.curLapProjected() - 100) < 1e-6, "projection mid lap 2 = 100 s");
            }
            check(cs.laps.size() == 2 && Math.abs(cs.laps.get(0) - 100) < 1e-6, "constant speed: lap = 100 s");
        }

        System.out.println("== 3. programmed workout fed with the log");
        Program p = Program.fromJson(new String(Files.readAllBytes(Paths.get(a[1], "sample-intervals.json")), "UTF-8"));
        check(p.steps.size() == 12, "example JSON: 12 steps (repeat expanded)");
        Engine pe = new Engine();
        pe.setProgram(p);
        int starts = 0;
        for (String l : lines) {
            pe.feedOne(l, false);
            for (int ev : pe.takeEvents()) if (ev == 1) starts++;
        }
        check(pe.runner.done, "program completed");
        check(starts == 12, "12 step starts (" + starts + ")");
        for (int i = 0; i < p.steps.size(); i++) {
            Program.Step st = p.steps.get(i);
            if (!st.byMeters) check(Math.abs(pe.runner.actSec[i] - st.length) <= 1, "step " + (i + 1) + " length " + st.length + " s");
        }

        System.out.println("== 4. built-ins + JSON round trip");
        for (Program b : Program.builtins()) {
            Program back = Program.fromJson(b.toJson());
            boolean same = back.steps.size() == b.steps.size() && back.name.equals(b.name);
            for (int i = 0; same && i < b.steps.size(); i++)
                same = back.steps.get(i).describe().equals(b.steps.get(i).describe());
            check(same, "round trip: " + b.name);
        }
        String one = "{\"kind\":\"run\",\"meters\":100,\"kph\":10}";
        check(Program.fromJson(nested(one, 10, 100)).steps.size() == Program.MAX_STEPS, "1000 expanded steps accepted");
        String[] tooBig = {nested(one + "," + one, 10, 100), nested(one, 100, 100, 100, 100), nested("", 100, 100, 100, 100)};
        for (String j : tooBig) {
            try { Program.fromJson(j); check(false, "oversized or empty repeats rejected"); }
            catch (IllegalArgumentException x) { check(true, "rejected: " + x.getMessage()); }
        }
        try { Program.fromJson("{\"steps\":[{\"kind\":\"run\"}]}"); check(false, "bad JSON rejected"); }
        catch (IllegalArgumentException x) { check(true, "bad JSON rejected: " + x.getMessage()); }

        System.out.println("== 5. live tailer (tail recovery + appends + day file)");
        Path dir = Files.createTempDirectory("tdtail");
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        Path f = dir.resolve(today + "_logs.txt");
        byte[] all = Files.readAllBytes(Paths.get(log));
        int cut = all.length * 6 / 10;
        try (OutputStream o = Files.newOutputStream(f)) { o.write(all, 0, cut); }
        Engine te = new Engine();
        LogTailer t = new LogTailer(dir.toString().replace('\\', '/'), te);
        te.start(t);
        Thread.sleep(1500);
        synchronized (te) { check(te.s.active && te.s.meters > 3000, "workout recovered from the tail"); }
        try (OutputStream o = Files.newOutputStream(f, StandardOpenOption.APPEND)) {
            for (int i = cut; i < all.length; i += 7777) {        // odd chunk size: lines split across reads
                o.write(all, i, Math.min(7777, all.length - i));
                o.flush();
                if ((i / 7777) % 40 == 0) Thread.sleep(30);
            }
        }
        Thread.sleep(1500);
        te.stop();
        synchronized (te) { checkFinal(te.s, "tail"); }

        System.out.println("== 6. start mid-workout (no state line)");
        Engine me = new Engine();
        for (int i = lines.size() / 2; i < lines.size(); i++) me.feedOne(lines.get(i), true);
        check(me.s.recovered && me.s.runSec == ex("run_sec"), "mid-workout pickup reaches the end");

        System.out.println("== 7. replayer at 3000x");
        Engine re = new Engine();
        new LogReplayer(log.replace('\\', '/'), 3000, 0, re).run();
        checkFinal(re.s, "replay");

        System.out.println("== 8. weekly total while a partial copy of the run in progress is stored");
        {
            TimeZone tz = TimeZone.getTimeZone("UTC");
            long st = WeekTotals.at("2030-01-08", 6, 0, tz);                       // a Tuesday
            String dash = "{\"runs\":[[" + (st / 1000 - 86400) + ",5000,1800],[" + (st / 1000 + 15) + ",2000,700]]}";
            List<WeekTotals.Run> app = new ArrayList<WeekTotals.Run>();
            List<WeekTotals.Run> runs = WeekTotals.merge(app, WeekTotals.parseDash(dash));
            long now = st + 1200000;
            check(Math.abs(WeekTotals.weeks(runs, now, tz, 6, 3400, st, false)[0] - 8.4) < 1e-9, "5 km + live 3.4 km = 8.4 km (partial copy left out)");
            check(Math.abs(WeekTotals.weeks(runs, now, tz, 6, 3400, st + 240000, true)[0] - 8.4) < 1e-9, "same when the app joined mid-workout");
            app.add(new WeekTotals.Run(st, 4000, 1400));
            runs = WeekTotals.merge(app, WeekTotals.parseDash(dash));
            check(Math.abs(WeekTotals.weeks(runs, now, tz, 6)[0] - 9.0) < 1e-9, "after the finish the full 4 km count");
            check(WeekTotals.lastAt(now, 6 * 3600000, tz) == st, "start time of day -> epoch");
        }

        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
