package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Who ran each workout. iFit's log does not say, so TreadDash records the active runner when a workout starts live
 * (log day + the workout's start time of day, as Session.startTodMs gives it). Ghosts, best efforts and PRs of a
 * workout go to its owner only. A workout without a record (everything before 0.16, or one TreadDash did not see
 * start) belongs to "me". Stored as profiles/runs.json:
 *   {"v":1,"runs":[{"day":"2000-01-02","tod":43200000,"id":"runner1"}]}
 * Thread-safe (the ghost scan reads it on a background thread). No Android imports.
 */
public final class RunLog {
    /** a log scan and the live session can disagree a little on the start time (picked up mid-workout) */
    public static final int TOL_MS = 180000;
    public static final int MAX_RUNS = 5000;

    public static final class Run {
        public final String day;
        public final int tod;
        public String id;
        public Run(String day, int tod, String id) { this.day = day; this.tod = tod; this.id = id; }
    }

    private final List<Run> runs = new ArrayList<Run>();

    public synchronized int size() { return runs.size(); }

    /** the record for the workout that started at day/tod (nearest within TOL_MS), or null */
    public synchronized Run find(String day, int tod) {
        if (day == null || tod < 0) return null;
        Run best = null;
        int bestD = Integer.MAX_VALUE;
        for (Run r : runs) {
            if (!r.day.equals(day)) continue;
            int d = Math.abs(r.tod - tod);
            if (d <= TOL_MS && d < bestD) { best = r; bestD = d; }
        }
        return best;
    }

    /** who ran the workout that started at day/tod ("me" when nobody was recorded) */
    public synchronized String owner(String day, int tod) {
        Run r = find(day, tod);
        return r == null ? Profiles.ME : r.id;
    }

    public boolean belongs(String id, String day, int tod) { return id.equals(owner(day, tod)); }

    /** records (or re-assigns) the workout at day/tod to runner id; false when there was nothing to change */
    public synchronized boolean claim(String day, int tod, String id) {
        if (day == null || tod < 0 || id == null) return false;
        Run r = find(day, tod);
        if (r != null) {
            if (r.id.equals(id)) return false;
            r.id = id;
            return true;
        }
        runs.add(new Run(day, tod, id));
        while (runs.size() > MAX_RUNS) runs.remove(0);
        return true;
    }

    /** workouts recorded for a runner */
    public synchronized int count(String id) {
        int n = 0;
        for (Run r : runs) if (r.id.equals(id)) n++;
        return n;
    }

    public synchronized String toJson() {
        StringBuilder b = new StringBuilder("{\"v\":1,\"runs\":[");
        for (int i = 0; i < runs.size(); i++) {
            Run r = runs.get(i);
            if (i > 0) b.append(',');
            b.append("\n  {\"day\":").append(Json.quote(r.day)).append(",\"tod\":").append(r.tod).append(",\"id\":").append(Json.quote(r.id)).append('}');
        }
        return b.append("\n]}\n").toString();
    }

    @SuppressWarnings("unchecked")
    public static RunLog parse(String text) {
        RunLog l = new RunLog();
        if (text == null) return l;
        Object o;
        try { o = Json.parse(text); } catch (RuntimeException e) { return l; }
        if (!(o instanceof Map)) return l;
        Object rs = ((Map<String, Object>) o).get("runs");
        if (rs instanceof List) for (Object e : (List<Object>) rs) {
            if (!(e instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) e;
            String day = PbStore.str(m.get("day")), id = PbStore.str(m.get("id"));
            if (day.length() == 0 || id.length() == 0 || !(m.get("tod") instanceof Double)) continue;
            l.runs.add(new Run(day, (int) Math.round((Double) m.get("tod")), id));
        }
        return l;
    }
}
