package io.github.kmmarin.treaddash.race;

/** Something worth a banner, a beep or a ticker line. */
public final class RaceEvent {
    public static final int COUNT = 1, GO = 2, SURGE = 3, UP = 4, DOWN = 5, BELL = 6, KICK = 7, DRAFT = 8, LAP = 9,
            SEG = 10, PASS = 11, FAIL = 12, FINISH = 13, INFO = 14, PR = 15, TICKER = 16;

    public final int kind;
    public final String text;
    public final int color;
    public final double t;

    public RaceEvent(int kind, String text, int color, double t) {
        this.kind = kind; this.text = text; this.color = color; this.t = t;
    }

    /** shown as a big banner over the track (others go to the ticker) */
    public boolean big() { return kind != TICKER && kind != LAP && kind != DRAFT; }

    public String toString() { return kind + ":" + text; }
}
