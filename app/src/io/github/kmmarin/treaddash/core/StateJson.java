package io.github.kmmarin.treaddash.core;

import java.util.List;

/**
 * What TreadDash is showing, as JSON, for the phone web page (written to /sdcard/TreadDash/state.json every
 * second; the bridge serves it). Tiles in the chosen order, the banner and the program card. No Android imports.
 */
public final class StateJson {
    private StateJson() {}

    public static String build(long nowMs, String status, String banner, int bannerColor, List<Display.Tile> tiles,
                               Display.Card card) { return build(nowMs, status, banner, bannerColor, tiles, card, null); }

    public static String build(long nowMs, String status, String banner, int bannerColor, List<Display.Tile> tiles,
                               Display.Card card, TrackState track) { return build(nowMs, status, banner, bannerColor, tiles, card, track, null); }

    /** The active runner profile name, omitted when null. */
    public static String build(long nowMs, String status, String banner, int bannerColor, List<Display.Tile> tiles,
                               Display.Card card, TrackState track, String profile) {
        StringBuilder b = new StringBuilder(2048);
        b.append("{\"t\":").append(nowMs);
        if (profile != null) b.append(",\"profile\":").append(Json.quote(profile));
        if (track != null) b.append(',').append(track.json());
        b.append(",\"status\":").append(Json.quote(status == null ? "" : status));
        b.append(",\"banner\":").append(banner == null ? "null" : Json.quote(banner));
        b.append(",\"bannerColor\":").append(Json.quote(hex(bannerColor)));
        b.append(",\"tiles\":[");
        for (int i = 0; i < tiles.size(); i++) {
            Display.Tile t = tiles.get(i);
            if (i > 0) b.append(',');
            b.append("{\"label\":").append(Json.quote(t.label)).append(",\"value\":").append(Json.quote(t.value))
             .append(",\"unit\":").append(Json.quote(t.unit)).append(",\"sub\":").append(Json.quote(t.sub))
             .append(",\"color\":").append(Json.quote(hex(t.color)));
            if (t.lines != null) {
                b.append(",\"lines\":[");
                for (int k = 0; k < t.lines.size(); k++) { if (k > 0) b.append(','); b.append(Json.quote(t.lines.get(k))); }
                b.append("],\"best\":").append(t.bestLine);
                if (t.lineColors != null) {          // 0.18: per-line colours (PB tile: green on pace, orange behind)
                    b.append(",\"lineColors\":[");
                    for (int k = 0; k < t.lineColors.size(); k++) { if (k > 0) b.append(','); b.append(Json.quote(hex(t.lineColors.get(k)))); }
                    b.append(']');
                }
            }
            if (t.zoneSec != null) {            // seconds in Z1..Z5 + their colours
                b.append(",\"zones\":[");
                for (int k = 1; k <= 5; k++) { if (k > 1) b.append(','); b.append(t.zoneSec[k]); }
                b.append("],\"zoneColors\":[");
                for (int k = 1; k <= 5; k++) { if (k > 1) b.append(','); b.append(Json.quote(hex(Display.ZONE_COLORS[k]))); }
                b.append(']');
            }
            if (t.zoneRange != null) {          // heart rate zones tile
                b.append(",\"zone\":").append(t.zone).append(",\"zoneRanges\":[");
                for (int k = 1; k <= 5; k++) { if (k > 1) b.append(','); b.append(Json.quote(t.zoneRange[k])); }
                b.append("],\"zoneNames\":[");
                for (int k = 1; k <= 5; k++) { if (k > 1) b.append(','); b.append(Json.quote(Zones.NAMES[k])); }
                b.append(']');
            }
            if (t.splits != null) {             // split variation / km pace ring
                b.append(",\"splits\":").append(nums(t.splits)).append(",\"watts\":").append(nums(t.splitWatts))
                 .append(",\"hr\":").append(nums(t.splitHr))
                 .append(",\"median\":").append(num(t.median)).append(",\"best\":").append(num(t.best))
                 .append(",\"bestIdx\":").append(t.bestIdx).append(",\"partial\":").append(num(t.partial))
                 .append(",\"partialFrac\":").append(String.format(java.util.Locale.US, "%.3f", t.partialFrac))
                 .append(",\"slots\":").append(t.slots)
                 .append(",\"overlay\":").append(Json.quote(t.overlayHr ? "hr" : "watts"));
                b.append(",\"splitColors\":[");
                for (int k = 0; k < t.splits.length; k++) {
                    if (k > 0) b.append(',');
                    b.append(Json.quote(hex(Display.paceColor(t.splits[k], t.median))));
                }
                b.append(']');
            }
            if (t.hasLap) {                     // 400 m lap ring (lap = completed laps)
                b.append(",\"lap\":").append(t.lap).append(",\"lapOf\":").append(t.lapOf)
                 .append(",\"lapFrac\":").append(String.format(java.util.Locale.US, "%.3f", t.lapFrac))
                 .append(",\"lapProj\":").append(num(t.lapProj)).append(",\"lapLast\":").append(num(t.lapLast))
                 .append(",\"lapBest\":").append(num(t.lapBest)).append(",\"lapMedian\":").append(num(t.lapMedian))
                 .append(",\"lapColor\":").append(Json.quote(hex(t.lapColor)));
                if (t.predSec != null) {
                    b.append(",\"preds\":[");
                    for (int k = 0; k < t.predSec.length; k++) {
                        if (k > 0) b.append(",");
                        b.append("{\"d\":").append(num(Session.PRED_M[k])).append(",\"name\":").append(Json.quote(Session.PRED_NAMES[k]))
                         .append(",\"s\":").append(num(t.predSec[k])).append(",\"done\":").append(t.predDone[k]).append("}");
                    }
                    b.append("]");
                }
            }
            if (t.span > 1) b.append(",\"span\":").append(t.span);
            if (t.region != null) b.append(",\"region\":").append(Json.quote(t.region));
            if (t.value2.length() > 0) b.append(",\"label2\":").append(Json.quote(t.label2)).append(",\"value2\":").append(Json.quote(t.value2))
                    .append(",\"unit2\":").append(Json.quote(t.unit2));
            if (t.flash != null) b.append(",\"flash\":").append(Json.quote(t.flash));
            b.append('}');
        }
        b.append(']');
        if (card != null) {
            b.append(",\"card\":{\"title\":").append(Json.quote(card.title))
             .append(",\"stepNo\":").append(Json.quote(card.stepNo)).append(",\"main\":").append(Json.quote(card.main))
             .append(",\"waiting\":").append(card.isWaiting ? Json.quote(card.waiting) : "null")
             .append(",\"left\":").append(Json.quote(card.left)).append(",\"delta\":").append(Json.quote(card.delta))
             .append(",\"deltaColor\":").append(Json.quote(hex(card.deltaColor)))
             .append(",\"kindColor\":").append(Json.quote(hex(card.kindColor)))
             .append(",\"next\":").append(Json.quote(card.next))
             .append(",\"progress\":").append(String.format(java.util.Locale.US, "%.4f", card.progress))
             .append(",\"done\":").append(card.done)
             .append(",\"isHr\":").append(card.isHr).append(",\"hrLine\":").append(Json.quote(card.hrLine))
             .append(",\"isTest\":").append(card.isTest).append(",\"peak\":").append(card.peak);
            if (card.summary != null) {
                b.append(",\"summary\":[");
                for (int k = 0; k < card.summary.size(); k++) {
                    if (k > 0) b.append(',');
                    b.append("{\"text\":").append(Json.quote(card.summary.get(k))).append(",\"color\":")
                     .append(Json.quote(hex(card.summaryColors.get(k)))).append('}');
                }
                b.append(']');
            }
            b.append('}');
        }
        return b.append("}\n").toString();
    }

    static String num(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) return "null";
        String s = String.format(java.util.Locale.US, "%.1f", d);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }

    static String nums(double[] a) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < a.length; i++) { if (i > 0) b.append(','); b.append(num(a[i])); }
        return b.append(']').toString();
    }

    static String hex(int argb) { return String.format("#%06X", argb & 0xFFFFFF); }
}
