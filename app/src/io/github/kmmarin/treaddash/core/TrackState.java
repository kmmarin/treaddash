package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the track panel shows: the mode, your position on the 400 m oval (metres from the finish line, anticlockwise,
 * as in race.Track), lap data, an optional last-lap ghost and step-end mark, other runners (race) and the infield
 * text. Built once per UI tick; also exported to state.json. No Android imports.
 */
public final class TrackState {
    public static final String RUN = "run", WORKOUT = "workout", RACE = "race", FLOW = "flow", SPLITS = "splits";
    public static final double LAP = 400;

    /** saved mode -> one of run/workout/race (anything else = run, the default) */
    public static String parseMode(String s) {
        return WORKOUT.equals(s) || RACE.equals(s) || FLOW.equals(s) || SPLITS.equals(s) ? s : RUN;
    }

    // HR Flow (mode "flow"): filled by the UI from the race engine; hasFlow = a course is armed/running/done
    public boolean hasFlow;
    public String flowState = "", flowCourse = "";
    public double flowTarget, flowPct;
    public int flowLo, flowHi, flowHr, flowCombo, flowStars;

    public static final class Dot {
        public String name = "";
        public int color;
        public double pos, kph;
        public boolean ghost;
    }

    public String mode = RUN;
    public double pos = -1;            // your track position (0..400), -1 = none yet
    public double kph;                 // your belt speed (for drawing between ticks)
    public boolean moving;
    public int lap;                    // completed 400 m laps
    public double lapFrac, lapProj = -1, lapLast = -1, lapBest = -1, lapDelta;
    public int projColor = Display.WHITE;
    public double ghostPos = -1;       // where you were this far into your last lap
    public double markPos = -1;        // end of the current workout step (distance steps)
    public final List<Dot> others = new ArrayList<Dot>();
    // infield
    public String title = "";
    public final List<String> lines = new ArrayList<String>();
    public final List<Integer> colors = new ArrayList<Integer>();
    public double progress = -1;       // 0..1 bar, -1 = none

    public void line(String s, int color) { if (s != null && s.length() > 0) { lines.add(s); colors.add(color); } }

    /** "Just run": position = distance mod 400, lap data from the 400 m lap logic */
    public static TrackState run(Session s, Display.Opt o) {
        TrackState t = new TrackState();
        t.mode = RUN;
        boolean have = s.active || s.finished;
        t.kph = s.moving() ? s.kph : 0;
        t.moving = s.moving();
        if (have) t.pos = ((s.meters % LAP) + LAP) % LAP;
        Display.Tile lt = Display.tile(Display.LAP_RING, s, o);
        t.lap = lt.lap; t.lapFrac = lt.lapFrac; t.lapProj = lt.lapProj; t.lapLast = lt.lapLast; t.lapBest = lt.lapBest;
        t.lapDelta = lt.lapDelta; t.projColor = lt.lapProjColor;
        if (have && t.lapLast > 0 && !s.finished) t.ghostPos = Math.min(LAP, s.curLapSec() / t.lapLast * LAP) % LAP;
        t.title = "Lap " + t.lap + (lt.lapOf > 0 ? " / " + lt.lapOf : "");
        if (t.lapProj > 0) {
            t.line(Fmt.dur(t.lapProj), t.projColor);
            if (t.lapLast > 0) t.line(Display.delta(t.lapDelta) + " vs last lap", t.projColor);
        } else t.line(have ? (s.paused() ? "Paused" : "--") : "Press START on the console", Display.GREY);
        if (s.moving()) t.line(Fmt.pace(s.pace()) + " /km · " + Fmt.kph(s.kph) + " km/h", Display.WHITE);
        String lb = (t.lapLast > 0 ? "last " + Fmt.dur(t.lapLast) : "") + (t.lapBest > 0 ? (t.lapLast > 0 ? " · " : "") + "best " + Fmt.dur(t.lapBest) : "");
        t.line(lb, Display.GREY);
        return t;
    }

    /** "Workout": your position plus the current step in the infield (from the program card) */
    public static TrackState workout(Session s, Display.Opt o, ProgramRunner r, Display.Card c) {
        TrackState t = run(s, o);
        t.mode = WORKOUT;
        t.lines.clear(); t.colors.clear();
        t.ghostPos = -1;
        if (r == null || c == null) {
            t.title = "No workout";
            t.line("Tap Pick to choose one", Display.GREY);
            return t;
        }
        if (c.done) {
            t.title = "Workout complete";
            for (int i = 0; i < c.summary.size(); i++) t.line(c.summary.get(i), c.summaryColors.get(i));
            return t;
        }
        t.title = c.stepNo + (c.title.length() > 0 ? " · " + c.title : "");
        t.line(c.main, Display.WHITE);
        if (c.isWaiting) t.line(c.waiting, Display.ORANGE);
        else { t.line(c.left, Display.WHITE); t.progress = c.progress; }
        t.line(c.delta, c.deltaColor);
        t.line(c.next, Display.GREY);
        Program.Step st = r.step();
        if (st != null && r.started && st.byMeters && t.pos >= 0) {
            double endM = r.startM + st.length;
            t.markPos = ((endM % LAP) + LAP) % LAP;
        }
        return t;
    }

    /** state.json fragment: "mode":...,"track":{...} */
    public String json() {
        StringBuilder b = new StringBuilder();
        b.append("\"mode\":").append(Json.quote(mode)).append(",\"track\":{");
        b.append("\"pos\":").append(n(pos)).append(",\"kph\":").append(n(kph)).append(",\"lap\":").append(lap)
         .append(",\"lapFrac\":").append(n(lapFrac)).append(",\"lapProj\":").append(n(lapProj))
         .append(",\"ghost\":").append(n(ghostPos)).append(",\"mark\":").append(n(markPos))
         .append(",\"title\":").append(Json.quote(title)).append(",\"others\":[");
        for (int i = 0; i < others.size(); i++) {
            Dot d = others.get(i);
            if (i > 0) b.append(',');
            b.append("{\"name\":").append(Json.quote(d.name)).append(",\"color\":").append(Json.quote(StateJson.hex(d.color)))
             .append(",\"pos\":").append(n(d.pos)).append('}');
        }
        b.append("]");
        if (hasFlow)
            b.append(",\"flow\":{\"state\":").append(Json.quote(flowState)).append(",\"course\":").append(Json.quote(flowCourse))
             .append(",\"target\":").append(n(flowTarget)).append(",\"lo\":").append(flowLo).append(",\"hi\":").append(flowHi)
             .append(",\"hr\":").append(flowHr).append(",\"pct\":").append(n(flowPct)).append(",\"combo\":").append(flowCombo)
             .append(",\"stars\":").append(flowStars).append("}");
        return b.append("}").toString();
    }

    static String n(double d) { return String.format(Locale.US, "%.1f", d); }
}
