package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.List;

/** One computer runner: who it is, and its whole race as a time table (deterministic, no rubber-banding). */
public final class Bot {
    public enum Kind { STEADY, FADER, NEGATIVE, SURGER, KICKER, GHOST, PACER }

    /** a moment in the bot's race the commentator calls out (a surge, the kick, the fade, the wind-up) */
    public static final class Mark {
        public final String type;          // "surge", "kick", "fade", "windup"
        public final double startD, endD, kph;
        public Mark(String type, double startD, double endD, double kph) {
            this.type = type; this.startD = startD; this.endD = endD; this.kph = kph;
        }
    }

    public final String name, nick, style;
    public final int color;
    public final Kind kind;
    public final TimeTable table;
    public final List<Mark> marks = new ArrayList<Mark>();

    public Bot(String name, String nick, String style, int color, Kind kind, TimeTable table) {
        this.name = name; this.nick = nick; this.style = style; this.color = color; this.kind = kind; this.table = table;
    }

    /** finish time for its table's length */
    public double finish() { return table.total(); }

    /** average speed over its race, km/h */
    public double avgKph() { return table.length() / table.total() * 3.6; }
}
