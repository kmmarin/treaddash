package io.github.kmmarin.treaddash.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A programmed workout: a name and a flat list of steps. Each step has a kind, a length (metres OR seconds)
 * and a target (pace s/km OR speed km/h). JSON format: see README.md. No Android imports.
 */
public final class Program {
    public static final int WARMUP = 0, RUN = 1, RECOVER = 2, COOLDOWN = 3;
    public static final String[] KIND_NAMES = {"Warm-up", "Run", "Recover", "Cool-down"};
    static final String[] KIND_KEYS = {"warmup", "run", "recover", "cooldown"};

    public static final class Step {
        public int kind;
        public boolean byMeters;   // length in metres, else seconds
        public double length;
        public boolean byPace;     // target as pace s/km, else speed km/h
        public double target;

        public Step(int kind, boolean byMeters, double length, boolean byPace, double target) {
            this.kind = kind; this.byMeters = byMeters; this.length = length; this.byPace = byPace; this.target = target;
        }

        /** console speed key 1..12 (the mph quick keys, labelled with km/h and pace), 0 = none */
        public int key;
        /** heart-rate target: zone 1..5 (Program.zones), or a custom band hrLo..hrHi bpm; 0 = not an HR step */
        public int hrZone, hrLo, hrHi;
        /** starts right away when the previous step ends (fixed timeline, the target is a suggestion) */
        public boolean free;
        /** all-out effort (max HR test): no speed target */
        public boolean allOut;

        public Step copy() {
            Step s = new Step(kind, byMeters, length, byPace, target);
            s.key = key; s.hrZone = hrZone; s.hrLo = hrLo; s.hrHi = hrHi; s.free = free; s.allOut = allOut;
            return s;
        }

        public static Step ofHrZone(int kind, boolean byMeters, double length, int zone) {
            Step s = new Step(kind, byMeters, length, false, 0);
            s.hrZone = zone;
            return s;
        }

        public static Step ofHrBand(int kind, boolean byMeters, double length, int lo, int hi) {
            Step s = new Step(kind, byMeters, length, false, 0);
            s.hrLo = lo; s.hrHi = hi;
            return s;
        }

        public boolean isHr() { return hrZone > 0 || hrHi > 0; }

        /** {lo, hi} bpm of an HR step (zone 1 has lo 0, zone 5 hi 250) */
        public int[] band() {
            if (hrZone <= 0) return new int[]{hrLo, hrHi};
            int[] c = zones.cut;
            int lo = hrZone == 1 ? 0 : c[hrZone - 2] + 1, hi = hrZone == 5 ? 250 : c[hrZone - 1];
            return new int[]{lo, hi};
        }

        /** "Z2 135–145 bpm" / "HR 140–150 bpm" */
        public String hrText() {
            if (hrZone > 0) return "Z" + hrZone + " " + zones.range(hrZone) + " bpm";
            return "HR " + hrLo + "–" + hrHi + " bpm";
        }

        /** speed used for time/distance estimates: the target, or ~9.7 km/h (key 6) for HR steps */
        public double estKph() { return isHr() ? keyKph(6) : targetKph(); }

        public static Step ofKey(int kind, boolean byMeters, double length, int key) {
            Step s = new Step(kind, byMeters, length, false, keyKph(key));
            s.key = key;
            return s;
        }

        public double targetKph() {
            if (key > 0) return keyKph(key);
            return byPace ? (target > 0 ? 3600.0 / target : 0) : target;
        }

        public double targetPace() { double k = targetKph(); return k > 0 ? 3600.0 / k : 0; }

        /** the speed key this step's target sits on (also for kph/pace targets that match a key), else 0 */
        public int keyOf() { return isHr() ? 0 : key > 0 ? key : nearestKey(targetKph()); }

        /** "10 / 3:44" for a key target, else "16.0 km/h · 3:45/km" */
        public String setText() {
            if (isHr()) return hrText();
            if (allOut) return "all-out";
            int k = keyOf();
            return k > 0 ? k + " / " + Fmt.pace(targetPace()) : Fmt.kph(targetKph()) + " km/h · " + Fmt.pace(targetPace()) + "/km";
        }

        /** "Run 400 m · 10 / 3:44 (16.1 km/h)" / "Run 400 m at 4:30/km — 13.3 km/h" */
        public String describe() {
            String len = KIND_NAMES[kind] + " " + Fmt.length(byMeters, length);
            if (isHr()) return len + " · " + hrText();
            if (allOut) return "ALL-OUT " + Fmt.length(byMeters, length) + " · fastest you can hold, finish strong";
            int k = keyOf();
            if (k > 0) return len + " · " + k + " / " + Fmt.pace(targetPace()) + "  (" + Fmt.kph(targetKph()) + " km/h)";
            String t = byPace ? Fmt.pace(target) + "/km — " + Fmt.kph(targetKph()) + " km/h"
                              : Fmt.kph(target) + " km/h — " + Fmt.pace(targetPace()) + "/km";
            return len + " at " + t;
        }

        /** shorter: "Run 400 m @ 10 / 3:44" */
        public String brief() {
            if (isHr()) return KIND_NAMES[kind] + " " + Fmt.length(byMeters, length) + " @ " + hrText();
            if (allOut) return "ALL-OUT " + Fmt.length(byMeters, length);
            int k = keyOf();
            String t = k > 0 ? k + " / " + Fmt.pace(targetPace()) : byPace ? Fmt.pace(target) + "/km" : Fmt.kph(target) + " km/h";
            return KIND_NAMES[kind] + " " + Fmt.length(byMeters, length) + " @ " + t;
        }
    }

    public static final double MPH = 1.609344;

    /** the HR zones HR steps resolve "zone" with (the runner's setting; Apple bpm zones by default) */
    public static Zones zones = Zones.apple();

    /** km/h of console speed key n (n mph): 1 -> 1.6 ... 10 -> 16.1 ... 12 -> 19.3 */
    public static double keyKph(int n) { return n * MPH; }

    public static int nearestKey(double kph) {
        int n = (int) Math.round(kph / MPH);
        return n >= 1 && n <= 12 && Math.abs(kph - n * MPH) < 0.06 ? n : 0;
    }

    public String name;
    public final List<Step> steps = new ArrayList<Step>();
    public String file;      // source file path, null for built-ins
    public boolean maxTest;  // the guided max HR test (MaxHrTest runs next to it)
    public String error;     // parse error (program not usable)

    public Program(String name) { this.name = name; }

    public Program copy() {
        Program p = new Program(name);
        for (Step s : steps) p.steps.add(s.copy());
        p.file = file;
        p.maxTest = maxTest;
        return p;
    }

    public Program add(int kind, boolean byMeters, double length, boolean byPace, double target) {
        steps.add(new Step(kind, byMeters, length, byPace, target));
        return this;
    }

    /** approximate total distance in metres (time steps at their target speed) */
    public double totalMeters() {
        double m = 0;
        for (Step s : steps) m += s.byMeters ? s.length : s.length * s.estKph() / 3.6;
        return m;
    }

    /** approximate total time in seconds */
    public double totalSeconds() {
        double t = 0;
        for (Step s : steps) {
            double k = s.estKph();
            t += s.byMeters ? (k > 0 ? s.length / (k / 3.6) : 0) : s.length;
        }
        return t;
    }

    public String summary() {
        return steps.size() + " steps · ~" + Fmt.km(totalMeters()) + " km · ~" + Fmt.dur(totalSeconds());
    }

    // ---------------------------------------------------------------- JSON

    @SuppressWarnings("unchecked")
    public static Program fromJson(String text) {
        Object o = Json.parse(text);
        if (!(o instanceof Map)) throw new IllegalArgumentException("top level must be an object");
        Map<String, Object> m = (Map<String, Object>) o;
        Object n = m.get("name");
        Program p = new Program(n instanceof String ? (String) n : "Workout");
        p.maxTest = Boolean.TRUE.equals(m.get("maxTest"));
        Object st = m.get("steps");
        if (!(st instanceof List)) throw new IllegalArgumentException("\"steps\" must be a list");
        addSteps(p, (List<Object>) st, 0);
        if (p.steps.isEmpty()) throw new IllegalArgumentException("no steps");
        return p;
    }

    /** most steps a workout may have once its repeats are written out */
    public static final int MAX_STEPS = 1000;

    @SuppressWarnings("unchecked")
    private static void addSteps(Program p, List<Object> list, int depth) {
        if (depth > 4) throw new IllegalArgumentException("repeat nested too deep");
        if (list.isEmpty()) throw new IllegalArgumentException(depth == 0 ? "no steps" : "repeat needs at least one step");
        for (Object o : list) {
            if (p.steps.size() >= MAX_STEPS)
                throw new IllegalArgumentException("more than " + MAX_STEPS + " steps (repeats written out)");
            if (!(o instanceof Map)) throw new IllegalArgumentException("each step must be an object");
            Map<String, Object> m = (Map<String, Object>) o;
            if (m.containsKey("repeat")) {
                int times = (int) num(m, "repeat");
                Object sub = m.get("steps");
                if (!(sub instanceof List) || times < 1 || times > 100)
                    throw new IllegalArgumentException("repeat needs 1..100 and a \"steps\" list");
                for (int k = 0; k < times; k++) addSteps(p, (List<Object>) sub, depth + 1);
                continue;
            }
            Object k = m.get("kind");
            Object ty = m.get("type");
            boolean hr = "hr".equals(ty) || "hr".equals(k);
            if (hr && "hr".equals(k)) k = null;
            int kind = hr && !(k instanceof String) ? RUN : -1;
            if (k instanceof String) {
                String ks = ((String) k).toLowerCase(Locale.US).replace("-", "").replace("_", "").replace(" ", "");
                if (ks.equals("work") || ks.equals("interval")) ks = "run";
                if (ks.equals("recovery") || ks.equals("rest")) ks = "recover";
                for (int i = 0; i < KIND_KEYS.length; i++) if (KIND_KEYS[i].equals(ks)) kind = i;
            }
            if (kind < 0) throw new IllegalArgumentException("step kind must be warmup/run/recover/cooldown (or \"type\": \"hr\")");
            boolean byM; double len;
            if (m.containsKey("meters")) { byM = true; len = num(m, "meters"); }
            else if (m.containsKey("km")) { byM = true; len = num(m, "km") * 1000; }
            else if (m.containsKey("seconds")) { byM = false; len = num(m, "seconds"); }
            else if (m.containsKey("time")) { byM = false; len = num(m, "time"); }
            else if (m.containsKey("minutes")) { byM = false; len = num(m, "minutes") * 60; }
            else throw new IllegalArgumentException("step needs meters, km, seconds/time or minutes");
            boolean free = Boolean.TRUE.equals(m.get("free"));
            if (Boolean.TRUE.equals(m.get("allout"))) {
                if (!(len > 0) || len > 100000) throw new IllegalArgumentException("bad step length");
                Step s = new Step(kind < 0 ? RUN : kind, byM, len, false, 0);
                s.allOut = true; s.free = true;
                p.steps.add(s);
                continue;
            }
            if (hr) {
                if (!(len > 0) || len > 100000) throw new IllegalArgumentException("bad step length");
                if (m.containsKey("zone")) {
                    int z = (int) num(m, "zone");
                    if (z < 1 || z > 5) throw new IllegalArgumentException("zone must be 1..5");
                    p.steps.add(Step.ofHrZone(kind, byM, len, z));
                } else if (m.containsKey("lo") && m.containsKey("hi")) {
                    int lo = (int) num(m, "lo"), hi = (int) num(m, "hi");
                    if (lo < 40 || hi > 230 || hi <= lo) throw new IllegalArgumentException("hr step needs 40 <= lo < hi <= 230");
                    p.steps.add(Step.ofHrBand(kind, byM, len, lo, hi));
                } else throw new IllegalArgumentException("hr step needs \"zone\" (1..5) or \"lo\" and \"hi\" bpm");
                continue;
            }
            boolean byP; double tgt;
            if (m.containsKey("key")) {
                int key = (int) num(m, "key");
                if (key < 1 || key > 12) throw new IllegalArgumentException("key must be 1..12");
                if (!(len > 0) || len > 100000) throw new IllegalArgumentException("bad step length");
                Step ks = Step.ofKey(kind, byM, len, key);
                ks.free = free;
                p.steps.add(ks);
                continue;
            } else if (m.containsKey("pace")) {
                byP = true;
                Object pv = m.get("pace");
                tgt = pv instanceof String ? Fmt.parsePace((String) pv) : num(m, "pace");
                if (tgt < 120 || tgt > 1800) throw new IllegalArgumentException("pace must be 2:00..30:00 per km");
            } else if (m.containsKey("kph")) {
                byP = false; tgt = num(m, "kph");
                if (tgt < 0.5 || tgt > 25) throw new IllegalArgumentException("kph must be 0.5..25");
            } else throw new IllegalArgumentException("step needs key, pace or kph");
            if (!(len > 0) || len > 100000) throw new IllegalArgumentException("bad step length");
            Step ns = new Step(kind, byM, len, byP, tgt);
            ns.free = free;
            p.steps.add(ns);
        }
    }

    private static double num(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v instanceof Double) return (Double) v;
        if (v instanceof String) {
            try { return Double.parseDouble((String) v); } catch (NumberFormatException e) { /* fall through */ }
        }
        throw new IllegalArgumentException("\"" + k + "\" must be a number");
    }

    public String toJson() {
        StringBuilder b = new StringBuilder();
        b.append("{\n  \"name\": ").append(Json.quote(name)).append(",\n");
        if (maxTest) b.append("  \"maxTest\": true,\n");
        b.append("  \"steps\": [\n");
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            b.append("    {");
            if (s.isHr()) b.append("\"type\": \"hr\", ");
            b.append("\"kind\": \"").append(KIND_KEYS[s.kind]).append("\", ");
            b.append(s.byMeters ? "\"meters\": " : "\"seconds\": ").append(num(s.length)).append(", ");
            if (s.allOut) b.append("\"allout\": true");
            else if (s.hrZone > 0) b.append("\"zone\": ").append(s.hrZone);
            else if (s.isHr()) b.append("\"lo\": ").append(s.hrLo).append(", \"hi\": ").append(s.hrHi);
            else if (s.key > 0) b.append("\"key\": ").append(s.key);
            else if (s.byPace) b.append("\"pace\": \"").append(Fmt.pace(s.target)).append("\"");
            else b.append("\"kph\": ").append(num(s.target));
            if (s.free && !s.allOut) b.append(", \"free\": true");
            b.append('}').append(i + 1 < steps.size() ? ",\n" : "\n");
        }
        return b.append("  ]\n}\n").toString();
    }

    private static String num(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.US, "%.2f", v).replaceAll("0+$", "");
    }

    // ---------------------------------------------------------------- max HR test

    /** default 5 km pace for the max HR test's ramp: 5:00/km, as km/h */
    public static final double FIVE_K_KPH = 3600.0 / 300;
    public static final String MAX_TEST_NAME = "Max HR test (20 min)";

    /**
     * Guided ~20 min max HR test (display only, fixed timeline: every step starts when the previous ends):
     * 0-8 min warm-up 2.5/2.5/3 min at keys 5, 6, 7; 8-16 min ramp, 1 min steps +0.5 km/h from 1.5 km/h below 5 km
     * pace (keys are 1.6 km/h apart, too coarse for a ramp); 16-18 min all-out; 18-20 min cool-down at key 4.
     */
    public static Program maxHrTest(double fiveKKph) {
        Program p = new Program(MAX_TEST_NAME);
        p.maxTest = true;
        int[] wk = {5, 6, 7};
        double[] ws = {150, 150, 180};
        for (int i = 0; i < 3; i++) { Step s = Step.ofKey(WARMUP, false, ws[i], wk[i]); s.free = true; p.steps.add(s); }
        double start = Math.round((fiveKKph - 1.5) * 2) / 2.0;
        for (int i = 0; i < 8; i++) {
            Step s = new Step(RUN, false, 60, false, start + 0.5 * i);
            s.free = true;
            p.steps.add(s);
        }
        Step all = new Step(RUN, false, 120, false, 0);
        all.allOut = true; all.free = true;
        p.steps.add(all);
        Step cd = Step.ofKey(COOLDOWN, false, 120, 4);
        cd.free = true;
        p.steps.add(cd);
        return p;
    }

    // ---------------------------------------------------------------- built-ins

    public Program key(int kind, boolean byMeters, double length, int key) {
        steps.add(Step.ofKey(kind, byMeters, length, key));
        return this;
    }

    /** Built-ins use the console speed keys (key = km/h / pace: 5 = 8.0/7:28, 6 = 9.7/6:13, 7 = 11.3/5:20,
     *  8 = 12.9/4:40, 9 = 14.5/4:09, 10 = 16.1/3:44, 11 = 17.7/3:23, 12 = 19.3/3:06). */
    public static List<Program> builtins() {
        List<Program> l = new ArrayList<Program>();
        Program a = new Program("8 x 400 m @ 9 / 4:09, 200 m recover @ 5");
        a.key(WARMUP, false, 300, 6);
        for (int i = 0; i < 8; i++) {
            a.key(RUN, true, 400, 9);
            if (i < 7) a.key(RECOVER, true, 200, 5);
        }
        a.key(COOLDOWN, false, 300, 5);
        l.add(a);

        Program b = new Program("Pyramid 200-400-800-400-200 (10-9-8-9-10)");
        b.key(WARMUP, false, 300, 6);
        int[] len = {200, 400, 800, 400, 200};
        int[] key = {10, 9, 8, 9, 10};
        for (int i = 0; i < len.length; i++) {
            b.key(RUN, true, len[i], key[i]);
            if (i < len.length - 1) b.key(RECOVER, true, len[i] >= 800 ? 400 : 200, 5);
        }
        b.key(COOLDOWN, false, 300, 5);
        l.add(b);

        Program c = new Program("Tempo 3 x 2 km @ 8 / 4:40");
        c.key(WARMUP, false, 600, 6);
        for (int i = 0; i < 3; i++) {
            c.key(RUN, true, 2000, 8);
            if (i < 2) c.key(RECOVER, false, 180, 5);
        }
        c.key(COOLDOWN, false, 300, 5);
        l.add(c);

        Program d = new Program("Easy 5 km @ 7 / 5:20");
        d.key(WARMUP, false, 300, 6);
        d.key(RUN, true, 5000, 7);
        d.key(COOLDOWN, false, 300, 5);
        l.add(d);

        Program z2 = new Program("Zone 2 base: 40 min Z2");
        z2.key(WARMUP, false, 300, 6);
        z2.steps.add(Step.ofHrZone(RUN, false, 40 * 60, 2));
        z2.key(COOLDOWN, false, 300, 5);
        l.add(z2);

        Program ld = new Program("HR ladder: 5 min each Z1→Z2→Z3→Z2→Z1");
        for (int z : new int[]{1, 2, 3, 2, 1}) ld.steps.add(Step.ofHrZone(z == 1 ? WARMUP : RUN, false, 300, z));
        ld.steps.get(4).kind = COOLDOWN;
        l.add(ld);

        Program at = new Program("Aerobic threshold: 3 × 8 min Z3 / 3 min Z1");
        at.key(WARMUP, false, 600, 6);
        for (int i = 0; i < 3; i++) {
            at.steps.add(Step.ofHrZone(RUN, false, 8 * 60, 3));
            at.steps.add(Step.ofHrZone(RECOVER, false, 3 * 60, 1));
        }
        at.key(COOLDOWN, false, 300, 5);
        l.add(at);
        l.add(maxHrTest(FIVE_K_KPH));
        return l;
    }
}
