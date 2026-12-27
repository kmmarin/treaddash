package io.github.kmmarin.treaddash.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses one line of the iFit trace log (/sdcard/.wolflogs/YYYY-MM-DD_logs.txt) and feeds it to a Session.
 * Port of wolf2tcx.py. Line format: "[thread] ticks HH:MM:SS.ffff [Level:Category] message".
 * Lines that do not match (continuations of multi-line entries) are ignored.
 * The category is not trusted: the log sometimes interleaves two entries, so a message like
 * "Set current time (r) to 44" can appear under [Trace:FitnessConsole]; we match on the message text.
 * Plain Java, no Android imports (to be ported to a Rust core later).
 */
public final class WolfParser {
    private WolfParser() {}

    static final Pattern LINE = Pattern.compile("^\\[\\d+\\] \\d+ (\\d\\d):(\\d\\d):(\\d\\d)\\.(\\d+) \\[(\\w+):([\\w.]+)\\] (.*)");
    static final Pattern STATE = Pattern.compile("^Changed state from: (\\w+) to: (\\w+)");
    static final Pattern VALUE = Pattern.compile("^Changed (KPH|Grade|Watts) to: (-?[\\d.]+)");
    static final Pattern CURTIME = Pattern.compile("^Changed CurrentTime to: (\\d+)");
    /** console fan, logged on change only: "Changed FanState from: Low to: Medium" (Off/Low/Medium/High/Auto) */
    static final Pattern FAN = Pattern.compile("^Changed FanState from: (\\w+) to: (\\w+)");
    static final Pattern RUNTIME = Pattern.compile("^Set current time \\(r\\) to (\\d+)");
    static final Pattern WEIGHT = Pattern.compile("^User Weight Kgs: ([\\d.]+)");
    static final Pattern HR = Pattern.compile("heart rate value changed\\. Value: (\\d+)");
    static final Pattern HR_ANY = Pattern.compile("Value: (\\d+)");

    /** Time of day of a log line in ms since midnight, or -1 when the line has no header. */
    public static int timeOfDayMs(String line) {
        if (line.length() < 20 || line.charAt(0) != '[') return -1;
        Matcher m = LINE.matcher(line);
        if (!m.find()) return -1;
        return tod(m);
    }

    private static int tod(Matcher m) {
        String frac = (m.group(4) + "000").substring(0, 3);
        return ((Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2))) * 60
                + Integer.parseInt(m.group(3))) * 1000 + Integer.parseInt(frac);
    }

    /** Feeds one line; returns true when it changed something in the session. */
    public static boolean feed(String line, Session s) {
        if (line.length() < 20 || line.charAt(0) != '[') return false;
        // cheap filter before the regex: every interesting message contains one of these
        if (line.indexOf("Changed ") < 0 && line.indexOf("SetMeters") < 0 && line.indexOf("Set current time") < 0
                && line.indexOf("Value: ") < 0 && line.indexOf("User Weight") < 0) return false;
        Matcher m = LINE.matcher(line);
        if (!m.find()) return false;
        s.timeOfDayMs = tod(m);
        String cat = m.group(6);
        String msg = m.group(7);
        Matcher v;
        if (msg.startsWith("Changed ")) {
            if ((v = STATE.matcher(msg)).find()) { s.onState(v.group(1), v.group(2)); return true; }
            if ((v = VALUE.matcher(msg)).find()) {
                double d;
                try { d = Double.parseDouble(v.group(2)); } catch (NumberFormatException e) { return false; }
                String k = v.group(1);
                if (k.equals("KPH")) s.onKph(d); else if (k.equals("Grade")) s.onGrade(d); else s.onWatts(d);
                return true;
            }
            if ((v = CURTIME.matcher(msg)).find()) { s.onCurrentTime(Integer.parseInt(v.group(1))); return true; }
            if ((v = FAN.matcher(msg)).find()) { s.onFan(v.group(2)); return true; }
            return false;
        }
        if (msg.startsWith("SetMeters ")) {
            String[] p = msg.split(" ");
            if (p.length < 2) return false;
            try { s.onMeters(Double.parseDouble(p[1])); } catch (NumberFormatException e) { return false; }
            return true;
        }
        if ((v = RUNTIME.matcher(msg)).find()) { s.onRunTime(Integer.parseInt(v.group(1))); return true; }
        if ((v = WEIGHT.matcher(msg)).find()) { s.onWeight(Double.parseDouble(v.group(1))); return true; }
        if ((v = HR.matcher(msg)).find() || (cat.equals("HeartRateConnection") && (v = HR_ANY.matcher(msg)).find())) {
            s.onHr(Integer.parseInt(v.group(1)));
            return true;
        }
        return false;
    }
}
