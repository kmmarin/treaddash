package io.github.kmmarin.treaddash.race;

import java.util.LinkedHashMap;
import java.util.Map;

/** Attempts, personal bests and badges per challenge (challenges.json). No Android imports. */
public final class ChallengeBook {
    public static final class Rec {
        public int attempts, passes;
        public double bestMargin = Double.NEGATIVE_INFINITY;
        public String bestMetric = "", bestMargText = "", badge = "", badgeDate = "", lastDate = "";
        /** 0.18: earned in an ordinary run (RunCredit): the run's day and result; fromRun = the badge came from that run */
        public String runDate = "", runMetric = "";
        public boolean fromRun;
        public boolean hasBest() { return bestMargin != Double.NEGATIVE_INFINITY; }
    }

    public final LinkedHashMap<String, Rec> recs = new LinkedHashMap<String, Rec>();

    public Rec get(String id) { return recs.get(id); }

    /** records a finished attempt; returns true when it is a new best for that challenge */
    public boolean record(Result r) {
        Rec c = recs.get(r.id);
        if (c == null) { c = new Rec(); recs.put(r.id, c); }
        c.attempts++;
        c.lastDate = r.date;
        boolean best = !r.dnf && (!c.hasBest() || r.margin > c.bestMargin);
        if (best) { c.bestMargin = r.margin; c.bestMetric = r.metricText; c.bestMargText = r.marginText; }
        if (r.pass) {
            c.passes++;
            if (rank(r.badge) > rank(c.badge) || (c.fromRun && rank(r.badge) >= rank(c.badge))) { c.badge = r.badge; c.badgeDate = r.date; c.fromRun = false; }   // keep the best medal; a real pass beats a run credit
        }
        return best;
    }

    /** medal rank from the badge text: none 0, bronze 1 .. platinum 4 */
    static int rank(String badge) {
        if (badge == null || badge.length() == 0) return 0;
        if (badge.startsWith("PLATINUM")) return 4;
        if (badge.startsWith("GOLD")) return 3;
        if (badge.startsWith("SILVER")) return 2;
        return 1;
    }

    public int badges() {
        int n = 0;
        for (Rec r : recs.values()) if (r.badge.length() > 0) n++;
        return n;
    }

    @SuppressWarnings("unchecked")
    public static ChallengeBook parse(String text) {
        ChallengeBook b = new ChallengeBook();
        Object o = Json.parse(text);
        if (!(o instanceof Map)) return b;
        for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) {
            if (!(e.getValue() instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) e.getValue();
            Rec r = new Rec();
            r.attempts = num(m.get("attempts")).intValue();
            r.passes = num(m.get("passes")).intValue();
            if (m.get("bestMargin") instanceof Double) r.bestMargin = (Double) m.get("bestMargin");
            r.bestMetric = str(m.get("bestMetric")); r.bestMargText = str(m.get("bestMarginText"));
            r.badge = str(m.get("badge")); r.badgeDate = str(m.get("badgeDate")); r.lastDate = str(m.get("lastDate"));
            r.runDate = str(m.get("runDate")); r.runMetric = str(m.get("runMetric")); r.fromRun = Boolean.TRUE.equals(m.get("fromRun"));
            b.recs.put(e.getKey(), r);
        }
        return b;
    }

    public String toJson() {
        StringBuilder b = new StringBuilder("{\n");
        int i = 0;
        for (Map.Entry<String, Rec> e : recs.entrySet()) {
            Rec r = e.getValue();
            if (i++ > 0) b.append(",\n");
            b.append("  ").append(Json.quote(e.getKey())).append(": {\"attempts\": ").append(r.attempts)
             .append(", \"passes\": ").append(r.passes);
            if (r.hasBest()) b.append(", \"bestMargin\": ").append(Result.f2(r.bestMargin));
            b.append(", \"bestMetric\": ").append(Json.quote(r.bestMetric))
             .append(", \"bestMarginText\": ").append(Json.quote(r.bestMargText))
             .append(", \"badge\": ").append(Json.quote(r.badge)).append(", \"badgeDate\": ").append(Json.quote(r.badgeDate))
             .append(", \"lastDate\": ").append(Json.quote(r.lastDate));
            if (r.runDate.length() > 0) b.append(", \"runDate\": ").append(Json.quote(r.runDate)).append(", \"runMetric\": ").append(Json.quote(r.runMetric))
                    .append(", \"fromRun\": ").append(r.fromRun);
            b.append('}');
        }
        return b.append("\n}\n").toString();
    }

    private static Double num(Object o) { return o instanceof Double ? (Double) o : 0.0; }
    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
}
