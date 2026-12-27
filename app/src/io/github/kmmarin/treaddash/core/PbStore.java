package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Personal bests (fastest time per BestEfforts distance, with the date and where it came from), the longest run and
 * the history of PRs. Shared as /sdcard/TreadDash/pbs.json:
 * {"v":1,"pbs":[{"d":5000,"s":1500.0,"date":"2026-01-15","file":"..."}],"longest":{"m":10000,"s":3300,"date":"..","file":".."},
 *  "history":[{"d":5000,"old":1500.0,"new":1490.0,"date":"2026-01-16"}]}.  No Android imports.
 */
public final class PbStore {
    public static final class Pb {
        public final double d;
        public double s;
        public String date = "", file = "";
        public Pb(double d, double s, String date, String file) { this.d = d; this.s = s; this.date = date == null ? "" : date; this.file = file == null ? "" : file; }
    }

    public static final class Pr { public double d, old, now; public String date = ""; }

    public final Pb[] pbs = new Pb[BestEfforts.DISTS.length];
    public double longestM, longestS;
    public String longestDate = "", longestFile = "";
    public final List<Pr> history = new ArrayList<Pr>();

    public Pb get(int i) { return pbs[i]; }

    /** keeps the faster time; true when it improved */
    public boolean offer(int i, double s, String date, String file) {
        if (!(s > 0)) return false;
        if (pbs[i] != null && pbs[i].s <= s + 1e-9) return false;
        pbs[i] = new Pb(BestEfforts.DISTS[i], s, date, file);
        return true;
    }

    public boolean offerLongest(double m, double s, String date, String file) {
        if (m <= longestM + 1e-9) return false;
        longestM = m; longestS = s; longestDate = date == null ? "" : date; longestFile = file == null ? "" : file;
        return true;
    }

    /** everything faster / longer from another store */
    public void merge(PbStore o) {
        for (int i = 0; i < pbs.length; i++) if (o.pbs[i] != null) offer(i, o.pbs[i].s, o.pbs[i].date, o.pbs[i].file);
        offerLongest(o.longestM, o.longestS, o.longestDate, o.longestFile);
    }

    /**
     * undated times (dash history bests.json): faster ones win, but when a dated PB from the logs is the same effort
     * (within 3 s / 0.3 %, e.g. a slightly different start grid) its date and file are kept
     */
    public void mergeUndated(PbStore o) {
        for (int i = 0; i < pbs.length; i++) {
            Pb u = o.pbs[i], e = pbs[i];
            if (u == null) continue;
            if (e != null && e.date.length() > 0 && Math.abs(e.s - u.s) <= Math.max(3, e.s * 0.003)) {
                if (u.s < e.s) e.s = u.s;
                continue;
            }
            offer(i, u.s, u.date, u.file);
        }
    }

    /** a finished/partial run's best efforts (e.g. from a log scan) */
    public void offerRun(BestEfforts b, double meters, double runSec, String date, String file) {
        for (int i = 0; i < pbs.length; i++) if (b.best[i] > 0) offer(i, b.best[i], date, file);
        offerLongest(meters, runSec, date, file);
    }

    public String toJson() {
        StringBuilder b = new StringBuilder("{\"v\":1,\"pbs\":[");
        boolean first = true;
        for (Pb p : pbs) {
            if (p == null) continue;
            if (!first) b.append(',');
            first = false;
            b.append("{\"d\":").append(num(p.d)).append(",\"name\":").append(Json.quote(BestEfforts.NAMES[BestEfforts.indexOf(p.d)]))
             .append(",\"s\":").append(num(p.s)).append(",\"date\":").append(Json.quote(p.date)).append(",\"file\":").append(Json.quote(p.file)).append('}');
        }
        b.append("],\"longest\":{\"m\":").append(num(longestM)).append(",\"s\":").append(num(longestS))
         .append(",\"date\":").append(Json.quote(longestDate)).append(",\"file\":").append(Json.quote(longestFile)).append("},\"history\":[");
        for (int i = 0; i < history.size(); i++) {
            Pr r = history.get(i);
            if (i > 0) b.append(',');
            b.append("{\"d\":").append(num(r.d)).append(",\"old\":").append(num(r.old)).append(",\"new\":").append(num(r.now))
             .append(",\"date\":").append(Json.quote(r.date)).append('}');
        }
        return b.append("]}\n").toString();
    }

    @SuppressWarnings("unchecked")
    public static PbStore parse(String text) {
        PbStore st = new PbStore();
        Object o = Json.parse(text);
        if (!(o instanceof Map)) throw new IllegalArgumentException("pbs.json: not an object");
        Map<String, Object> m = (Map<String, Object>) o;
        Object l = m.get("pbs");
        if (l instanceof List) for (Object e : (List<Object>) l) {
            if (!(e instanceof Map)) continue;
            Map<String, Object> pm = (Map<String, Object>) e;
            if (!(pm.get("d") instanceof Double) || !(pm.get("s") instanceof Double)) continue;
            int i = BestEfforts.indexOf((Double) pm.get("d"));
            if (i >= 0) st.offer(i, (Double) pm.get("s"), str(pm.get("date")), str(pm.get("file")));
        }
        Object lg = m.get("longest");
        if (lg instanceof Map) {
            Map<String, Object> lm = (Map<String, Object>) lg;
            if (lm.get("m") instanceof Double)
                st.offerLongest((Double) lm.get("m"), lm.get("s") instanceof Double ? (Double) lm.get("s") : 0, str(lm.get("date")), str(lm.get("file")));
        }
        Object h = m.get("history");
        if (h instanceof List) for (Object e : (List<Object>) h) {
            if (!(e instanceof Map)) continue;
            Map<String, Object> hm = (Map<String, Object>) e;
            Pr r = new Pr();
            r.d = hm.get("d") instanceof Double ? (Double) hm.get("d") : 0;
            r.old = hm.get("old") instanceof Double ? (Double) hm.get("old") : -1;
            r.now = hm.get("new") instanceof Double ? (Double) hm.get("new") : 0;
            r.date = str(hm.get("date"));
            st.history.add(r);
        }
        return st;
    }

    /** /sdcard/TreadRace/bests.json style {"1k": 280.0, "5k": 1500.0, ...} (no dates) */
    @SuppressWarnings("unchecked")
    public static PbStore fromBestsJson(String text, String source) {
        PbStore st = new PbStore();
        Object o = Json.parse(text);
        if (!(o instanceof Map)) return st;
        for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) {
            if (!(e.getValue() instanceof Double)) continue;
            String k = e.getKey().trim().toLowerCase(Locale.US);
            for (int i = 0; i < BestEfforts.NAMES.length; i++) if (BestEfforts.NAMES[i].equals(k)) st.offer(i, (Double) e.getValue(), "", source);
        }
        return st;
    }

    static String str(Object o) { return o instanceof String ? (String) o : ""; }

    static String num(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.US, "%.1f", v);
    }

    /** "Jan 15" from "2026-01-15" ("" stays "") */
    public static String shortDate(String iso) {
        if (iso == null || iso.length() < 10) return "";
        String[] mo = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
        try {
            int mm = Integer.parseInt(iso.substring(5, 7)), dd = Integer.parseInt(iso.substring(8, 10));
            return mo[mm - 1] + " " + dd;
        } catch (RuntimeException e) { return ""; }
    }
}
