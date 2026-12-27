package io.github.kmmarin.treaddash.race;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.kmmarin.treaddash.race.Spec.Check;

/** The outcome of a race / gauntlet / challenge, and its JSON for results files. No Android imports. */
public final class Result {
    public String type, id, title, difficulty = "", date = "";
    public long seed;
    public boolean dnf, pr, ghost;
    public double time, dist, prevBest = -1;
    public int place;
    public final List<Race.Finisher> order = new ArrayList<Race.Finisher>();
    public final List<Double> kmSplits = new ArrayList<Double>(), lapSplits = new ArrayList<Double>();
    public List<Race.SegResult> segs;
    public int surgesCovered, surgesCalled;
    public double draftSec;
    /** intervals: points per runner, best first */
    public final LinkedHashMap<String, Integer> points = new LinkedHashMap<String, Integer>();
    // challenge
    public boolean pass;
    public double margin;
    public String marginText = "", metricText = "", badge = "", tier = "";
    public double vo2;
    // HR Flow
    public double flowPct;
    public int flowStars, flowPoints, flowLongest, flowTol;

    static Result build(Race r, boolean dnf, double endT, double endD) {
        Result o = new Result();
        Spec sp = r.spec;
        o.type = sp.type.name().toLowerCase(Locale.US); o.id = sp.id; o.title = sp.title;
        o.difficulty = sp.type == Spec.Type.CHALLENGE ? "" : r.diff.label;
        o.seed = r.seed; o.dnf = dnf; o.ghost = r.ghost;
        o.time = endT; o.dist = endD;
        o.segs = r.segResults;
        o.surgesCovered = r.surgesCovered; o.surgesCalled = r.surgesCalled; o.draftSec = r.draftSec;
        splits(r, o);
        if (sp.type == Spec.Type.RACE && !r.segResults.isEmpty() && !dnf) {
            Race.SegResult s = r.segResults.get(0);
            o.order.addAll(s.order);
            o.place = Race.placeOf(s);
            o.time = s.time;
            o.prevBest = r.bests.known(sp.fieldDist);
            o.pr = o.prevBest > 0 && o.time < o.prevBest - 0.05;
            r.bests.offer(sp.fieldDist, o.time, "TreadRace");
        } else if (sp.type == Spec.Type.INTERVALS) {
            LinkedHashMap<String, Integer> pts = new LinkedHashMap<String, Integer>();
            for (Race.SegResult s : r.segResults) {
                if (!s.work || s.order.isEmpty()) continue;
                for (int k = 0; k < s.order.size(); k++) {
                    Race.Finisher f = s.order.get(k);
                    Integer cur = pts.get(f.name);
                    pts.put(f.name, (cur == null ? 0 : cur) + Race.POINTS[Math.min(k, Race.POINTS.length - 1)]);
                }
            }
            List<Map.Entry<String, Integer>> l = new ArrayList<Map.Entry<String, Integer>>(pts.entrySet());
            Collections.sort(l, new Comparator<Map.Entry<String, Integer>>() {
                public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) { return b.getValue() - a.getValue(); }
            });
            for (Map.Entry<String, Integer> e : l) o.points.put(e.getKey(), e.getValue());
            int k = 1;
            for (String n : o.points.keySet()) { if (n.equals("You")) o.place = k; k++; }
        } else if (sp.type == Spec.Type.CHALLENGE) {
            challenge(r, o);
        }
        return o;
    }

    static void splits(Race r, Result o) {
        double lastK = 0, lastL = 0;
        int k = 1, l = 1;
        List<double[]> s = r.samples;
        for (int i = 1; i < s.size(); i++) {
            double[] a = s.get(i - 1), b = s.get(i);
            while (b[1] >= k * 1000.0 && b[1] > a[1]) {
                double t = a[0] + (k * 1000.0 - a[1]) / (b[1] - a[1]) * (b[0] - a[0]);
                o.kmSplits.add(t - lastK); lastK = t; k++;
            }
            while (b[1] >= l * 400.0 && b[1] > a[1]) {
                double t = a[0] + (l * 400.0 - a[1]) / (b[1] - a[1]) * (b[0] - a[0]);
                o.lapSplits.add(t - lastL); lastL = t; l++;
            }
        }
    }

    static void challenge(Race r, Result o) {
        Spec sp = r.spec;
        o.tier = sp.tier.name();
        List<Race.SegResult> work = new ArrayList<Race.SegResult>();
        for (Race.SegResult s : r.segResults) if (s.work && s.pass != null) work.add(s);
        int total = sp.workCount(), passed = 0;
        for (Race.SegResult s : work) if (s.pass) passed++;
        Spec.Seg first = null;
        for (Spec.Seg g : sp.segs) if (g.work) { first = g; break; }
        Check ck = first == null ? Check.NONE : first.check;
        if (sp.rule == Spec.Rule.LADDER) {
            int rungs = 0;
            for (Race.SegResult s : work) { if (s.pass) rungs++; else break; }
            o.pass = rungs >= sp.ruleArg; o.margin = rungs - sp.ruleArg;
            int topKey = (int) Math.round(Keys.key(first.target)) + rungs - 1;
            o.metricText = rungs + " rung" + (rungs == 1 ? "" : "s") + (rungs > 0 ? " (top key " + topKey + ")" : "");
            o.marginText = o.pass ? "held key " + topKey + (o.margin > 0 ? ", " + (int) o.margin + " past the goal" : "")
                                  : "off at rung " + (rungs + 1) + ", needed " + (int) sp.ruleArg;
        } else if (sp.rule == Spec.Rule.FRACTION) {
            int need = (int) Math.ceil(sp.ruleArg * total - 1e-9);
            o.pass = !o.dnf && passed >= need; o.margin = passed - need;
            o.metricText = passed + "/" + total + " surges";
            o.marginText = passed + " of " + total + " covered (needed " + need + ")";
        } else if (work.size() == 1 && total == 1) {
            Race.SegResult s = work.get(0);
            o.pass = s.pass; o.margin = s.margin;
            switch (ck) {
                case TIME_UNDER:
                    o.metricText = Fmt.dur(s.time);
                    o.marginText = String.format(Locale.US, "%.1f s %s %s", Math.abs(s.margin), s.margin >= 0 ? "under" : "over", Fmt.dur(first.target));
                    if (first.unit == Spec.Unit.DIST) {
                        double prev = r.bests.known(first.len);
                        if (prev > 0 && s.time < prev - 0.05) { o.pr = true; o.prevBest = prev; }
                        r.bests.offer(first.len, s.time, "TreadRace");
                    }
                    break;
                case DIST_OVER:
                    o.metricText = Fmt.km(s.dist) + " km";
                    o.marginText = Math.round(Math.abs(s.margin)) + " m " + (s.margin >= 0 ? "past" : "short of") + " " + Fmt.length(true, first.target);
                    if (Math.abs(first.len - 720) < 1) {
                        o.vo2 = Challenges.cooperVo2(s.dist);
                        o.metricText += String.format(Locale.US, " · VO2max %.1f", o.vo2);
                    }
                    break;
                case CLIMB:
                    o.metricText = s.pass ? Fmt.dur(s.time) : String.format(Locale.US, "%.0f m up", s.climb);
                    o.marginText = s.pass ? Fmt.dur(s.margin) + " to spare" : String.format(Locale.US, "%.0f m short", -s.margin);
                    break;
                case NEG_SPLIT:
                    o.metricText = Fmt.dur(s.time);
                    o.marginText = String.format(Locale.US, "second half %.1f s %s", Math.abs(s.margin), s.margin > 0 ? "faster" : "slower");
                    break;
                case EVEN:
                    o.metricText = Fmt.dur(s.time);
                    o.marginText = s.detail;
                    break;
                default:
                    o.metricText = Fmt.dur(s.time);
            }
        } else {
            // repeats (Yasso, mile repeats): every rep under the target
            double worst = Double.MAX_VALUE, slowest = 0;
            for (Race.SegResult s : work) { worst = Math.min(worst, s.margin); slowest = Math.max(slowest, s.time); }
            o.pass = !o.dnf && passed == total;
            o.margin = work.size() < total ? -999 : worst;
            o.metricText = work.isEmpty() ? "-" : "slowest " + Fmt.dur(slowest);
            o.marginText = passed + "/" + total + " reps under " + (first == null ? "" : Fmt.dur(first.target));
        }
        if (o.dnf) o.pass = false;
        o.badge = o.pass ? sp.tier.name() + " · " + sp.title : "";
    }

    public String toJson() {
        StringBuilder b = new StringBuilder("{\n");
        kv(b, "app", "TreadRace"); kv(b, "type", type); kv(b, "id", id); kv(b, "title", title);
        kv(b, "date", date); kv(b, "difficulty", difficulty);
        b.append("  \"seed\": ").append(seed).append(",\n");
        b.append("  \"dnf\": ").append(dnf).append(",\n");
        num(b, "time", time); num(b, "meters", dist);
        b.append("  \"place\": ").append(place).append(",\n");
        b.append("  \"pr\": ").append(pr).append(",\n");
        num(b, "prevBest", prevBest);
        b.append("  \"ghost\": ").append(ghost).append(",\n");
        b.append("  \"surgesCovered\": ").append(surgesCovered).append(", \"surgesCalled\": ").append(surgesCalled).append(",\n");
        num(b, "draftSec", draftSec);
        b.append("  \"order\": [");
        for (int i = 0; i < order.size(); i++) {
            Race.Finisher f = order.get(i);
            if (i > 0) b.append(", ");
            b.append("{\"name\": ").append(Json.quote(f.name)).append(", \"time\": ").append(f2(f.time))
             .append(", \"gap\": ").append(f2(f.time - time)).append(f.you ? ", \"you\": true" : "").append('}');
        }
        b.append("],\n  \"points\": {");
        int i = 0;
        for (Map.Entry<String, Integer> e : points.entrySet()) {
            if (i++ > 0) b.append(", ");
            b.append(Json.quote(e.getKey())).append(": ").append(e.getValue());
        }
        b.append("},\n  \"kmSplits\": ").append(arr(kmSplits)).append(",\n  \"lapSplits\": ").append(arr(lapSplits)).append(",\n");
        b.append("  \"segments\": [");
        for (int k = 0; k < segs.size(); k++) {
            Race.SegResult s = segs.get(k);
            if (k > 0) b.append(", ");
            b.append("{\"label\": ").append(Json.quote(s.label)).append(", \"work\": ").append(s.work)
             .append(", \"time\": ").append(f2(s.time)).append(", \"meters\": ").append(f2(s.dist))
             .append(", \"climb\": ").append(f2(s.climb))
             .append(", \"pass\": ").append(s.pass == null ? "null" : s.pass.toString())
             .append(", \"detail\": ").append(Json.quote(s.detail)).append('}');
        }
        b.append("]");
        if ("hrflow".equals(type)) {
            b.append(",\n  \"hrflow\": {\"pctInside\": ").append(f2(flowPct)).append(", \"stars\": ").append(flowStars)
             .append(", \"points\": ").append(flowPoints).append(", \"longestStreak\": ").append(flowLongest)
             .append(", \"tolerance\": ").append(flowTol).append(", \"badge\": ").append(Json.quote(badge)).append('}');
        }
        if ("challenge".equals(type)) {
            b.append(",\n  \"challenge\": {\"pass\": ").append(pass).append(", \"margin\": ").append(f2(margin))
             .append(", \"marginText\": ").append(Json.quote(marginText)).append(", \"metric\": ").append(Json.quote(metricText))
             .append(", \"tier\": ").append(Json.quote(tier)).append(", \"badge\": ").append(Json.quote(badge));
            if (vo2 != 0) b.append(", \"vo2max\": ").append(f2(vo2));
            b.append('}');
        }
        return b.append("\n}\n").toString();
    }

    private static void kv(StringBuilder b, String k, String v) { b.append("  \"").append(k).append("\": ").append(Json.quote(v == null ? "" : v)).append(",\n"); }
    private static void num(StringBuilder b, String k, double v) { b.append("  \"").append(k).append("\": ").append(f2(v)).append(",\n"); }
    static String f2(double v) { return String.format(Locale.US, "%.2f", v); }
    private static String arr(List<Double> l) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < l.size(); i++) { if (i > 0) b.append(", "); b.append(f2(l.get(i))); }
        return b.append(']').toString();
    }
}
