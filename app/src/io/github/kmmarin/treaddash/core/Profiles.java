package io.github.kmmarin.treaddash.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Runner profiles (0.16): who is on the belt, so each runner has their own PBs, zones, race results, challenges and
 * ghosts. Everything stays on the device, nothing personal is asked (a name and, optionally, one recent time).
 *
 * Layout under the TreadDash folder (/sdcard/TreadDash):
 *   profiles/profiles.json        {"v":1,"active":"me","migrated":"2026-01-15","profiles":[{"id","name","created","seedD","seedS"}]}
 *   profiles/runs.json            which runner each workout belongs to (RunLog)
 *   profiles/<id>/pbs.json        PbStore
 *   profiles/<id>/zones.json      MaxHrTest.zonesJson
 *   profiles/<id>/race/           race bests, challenges, results (not for "me": its race data stays in /sdcard/TreadRace,
 *                                 shared with the standalone TreadRace app)
 *   profiles/_deleted/<id>-<stamp>/  a deleted runner's folder (soft delete, never removed)
 *   backup/pre-profiles/          copies of pbs.json / zones.json as they were before the migration
 * "me" also keeps the old /sdcard/TreadDash/pbs.json and zones.json up to date (TreadRace reads them).
 * No Android imports.
 */
public final class Profiles {
    public static final String ME = "me";
    public static final int MAX_NAME = 16;
    /** a new runner without history races at this pace until their first run (7:00/km) */
    public static final double GENTLE_PACE = 420;
    /** distances a recent time can be entered for */
    public static final double[] SEED_DISTS = {1000, 1609.344, 3000, 5000, 10000, 21097.5};
    public static final String[] SEED_NAMES = {"1 km", "Mile", "3 km", "5 km", "10 km", "Half"};

    public static final class Profile {
        public final String id;
        public String name;
        public String created = "";
        /** optional recent time the runner entered when the profile was made (0 = none) */
        public double seedD, seedS;
        public String seedDate = "";
        /** 0.18 (VO2max est.): birth date yyyy-mm-dd ("" = unset), sex male/female/"" (unspecified), resting HR (0 = unset) */
        public String birth = "", sex = "";
        public int restHr;
        /** 0.18: weight (kg, 0.1; 0 = unset) and height (cm; 0 = unset) */
        public double weightKg;
        public int heightCm;
        public Profile(String id, String name) { this.id = id; this.name = name; }
        /** age in whole years on day today (yyyy-mm-dd), -1 when the birth date is unset */
        public int age(String today) { return Vo2.age(birth, today); }
        public boolean hasSeed() { return seedD > 0 && seedS > 0; }
    }

    /** what the first-run migration did */
    public static final class Migration {
        public final List<String> copied = new ArrayList<String>();     // into profiles/me/
        public final List<String> backedUp = new ArrayList<String>();   // into backup/pre-profiles/
        public File backupDir;
        public String summary() {
            return "profiles: migrated to \"Me\": copied " + copied.size() + " file(s) " + copied + ", backed up "
                    + backedUp.size() + " to " + (backupDir == null ? "-" : backupDir.getPath());
        }
    }

    public final File root;
    public final List<Profile> list = new ArrayList<Profile>();
    public String active = ME;
    public String migrated = "";

    public Profiles(File root) { this.root = root; }

    public File dir() { return new File(root, "profiles"); }
    public File dir(String id) { return new File(dir(), id); }
    public File listFile() { return new File(dir(), "profiles.json"); }
    public File runsFile() { return new File(dir(), "runs.json"); }
    public File pbs(String id) { return new File(dir(id), "pbs.json"); }
    public File zones(String id) { return new File(dir(id), "zones.json"); }
    /** race results / bests / challenges: "me" keeps the shared TreadRace folder */
    public File raceDir(String id, File treadRace) { return ME.equals(id) ? treadRace : new File(dir(id), "race"); }
    public File legacyPbs() { return new File(root, "pbs.json"); }
    public File legacyZones() { return new File(root, "zones.json"); }

    public Profile get(String id) {
        for (Profile p : list) if (p.id.equals(id)) return p;
        return null;
    }

    public Profile active() {
        Profile p = get(active);
        return p != null ? p : list.isEmpty() ? new Profile(ME, "Me") : list.get(0);
    }

    public boolean isMe() { return ME.equals(active().id); }

    /**
     * Reads profiles.json. The first time (no file) the existing data becomes the "Me" profile: pbs.json and
     * zones.json are copied into profiles/me/ and backed up to backup/pre-profiles/ (the originals stay where they
     * are). Never overwrites an existing copy. Returns the migration, or null when profiles.json was already there.
     */
    public Migration load(String today) {
        list.clear();
        active = ME;
        String t = read(listFile());
        if (t != null) {
            try {
                parseInto(t);
                if (get(ME) == null) list.add(0, new Profile(ME, "Me"));
                if (get(active) == null) active = ME;
                return null;
            } catch (RuntimeException e) {
                // unreadable: keep a copy and start over from the legacy files (nothing is deleted)
                copy(listFile(), new File(dir(), "profiles.json.bad-" + today));
                list.clear();
                active = ME;
            }
        }
        Migration mg = new Migration();
        Profile me = new Profile(ME, "Me");
        me.created = today;
        list.add(me);
        migrated = today;
        mg.backupDir = new File(root, "backup/pre-profiles");
        File[] legacy = {legacyPbs(), legacyZones()};
        for (File f : legacy) {
            if (!f.isFile()) continue;
            File to = new File(dir(ME), f.getName());
            if (!to.exists() && copy(f, to)) mg.copied.add(f.getName());
            File bk = new File(mg.backupDir, f.getName());
            if (!bk.exists() && copy(f, bk)) mg.backedUp.add(f.getName());
        }
        dir(ME).mkdirs();
        save();
        return mg;
    }

    /** checks a name: trimmed, 1..16 characters, letters/digits/space/.-' only, unique (case-insensitive). null = ok */
    public String checkName(String name, String exceptId) {
        String n = name == null ? "" : name.trim();
        if (n.length() == 0) return "Type a name";
        if (n.length() > MAX_NAME) return "Name: at most " + MAX_NAME + " characters";
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '.' || c == '\'')) return "Name: letters, digits, spaces only";
        }
        for (Profile p : list) if (!p.id.equals(exceptId) && p.name.equalsIgnoreCase(n)) return "There is already a runner called " + p.name;
        return null;
    }

    /** A folder-safe ID from a name, with a numeric suffix for collisions. */
    public String newId(String name) {
        StringBuilder b = new StringBuilder();
        for (char c : name.trim().toLowerCase(Locale.US).toCharArray()) if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) b.append(c);
        String base = b.length() == 0 ? "runner" : b.length() > 16 ? b.substring(0, 16) : b.toString();
        if (base.equals(ME)) base = "me1";
        String id = base;
        for (int k = 2; get(id) != null || dir(id).exists() || wasDeleted(id); k++) id = base + k;
        return id;
    }

    /** a deleted runner's id is never reused (runs.json still names them) */
    boolean wasDeleted(String id) {
        String[] del = new File(dir(), "_deleted").list();
        if (del != null) for (String n : del) if (n.startsWith(id + "-")) return true;
        return false;
    }

    /** adds a runner (with an optional recent time: seedD metres in seedS seconds); returns the new profile */
    public Profile add(String name, double seedD, double seedS, String today) {
        String err = checkName(name, null);
        if (err != null) throw new IllegalArgumentException(err);
        Profile p = new Profile(newId(name), name.trim());
        p.created = today;
        setSeed(p, seedD, seedS, today);
        list.add(p);
        dir(p.id).mkdirs();
        return p;
    }

    public static void setSeed(Profile p, double seedD, double seedS, String today) {
        if (seedD > 0 && seedS > 0 && seedS / (seedD / 1000) >= 150 && seedS / (seedD / 1000) <= 1200) {
            p.seedD = seedD; p.seedS = seedS; p.seedDate = today;
        } else if (seedD == 0 && seedS == 0) {
            p.seedD = 0; p.seedS = 0; p.seedDate = "";
        } else throw new IllegalArgumentException("That time is outside 2:30-20:00 per km");
    }

    public void rename(String id, String name) {
        Profile p = get(id);
        if (p == null) throw new IllegalArgumentException("No such runner");
        String err = checkName(name, id);
        if (err != null) throw new IllegalArgumentException(err);
        p.name = name.trim();
    }

    /**
     * Soft delete: the runner leaves the list and their folder moves to profiles/_deleted/<id>-<stamp> (kept).
     * "me" cannot be deleted. Their workouts stay attributed to them in runs.json (nobody else gets them).
     * Returns where the folder went (or null when it had no folder).
     */
    public File delete(String id, String stamp) {
        if (ME.equals(id)) throw new IllegalArgumentException("\"" + get(ME).name + "\" holds the original data: rename it, it cannot be deleted");
        Profile p = get(id);
        if (p == null) throw new IllegalArgumentException("No such runner");
        File to = null;
        if (dir(id).exists()) {
            File del = new File(dir(), "_deleted");
            del.mkdirs();
            to = new File(del, id + "-" + stamp);
            if (!dir(id).renameTo(to)) throw new IllegalArgumentException("Could not move " + dir(id) + " (storage?)");
        }
        list.remove(p);
        if (active.equals(id)) active = ME;
        return to;
    }

    public boolean setActive(String id) {
        if (get(id) == null) return false;
        active = id;
        return true;
    }

    public boolean save() { return write(listFile(), toJson()); }

    public String toJson() {
        StringBuilder b = new StringBuilder("{\"v\":1,\"active\":").append(Json.quote(active)).append(",\"migrated\":")
                .append(Json.quote(migrated)).append(",\"profiles\":[");
        for (int i = 0; i < list.size(); i++) {
            Profile p = list.get(i);
            if (i > 0) b.append(',');
            b.append("\n  {\"id\":").append(Json.quote(p.id)).append(",\"name\":").append(Json.quote(p.name))
             .append(",\"created\":").append(Json.quote(p.created));
            if (p.hasSeed()) b.append(",\"seedD\":").append(PbStore.num(p.seedD)).append(",\"seedS\":").append(PbStore.num(p.seedS))
                    .append(",\"seedDate\":").append(Json.quote(p.seedDate));
            if (p.birth.length() > 0) b.append(",\"birth\":").append(Json.quote(p.birth));
            if (p.sex.length() > 0) b.append(",\"sex\":").append(Json.quote(p.sex));
            if (p.restHr > 0) b.append(",\"restHr\":").append(p.restHr);
            if (p.weightKg > 0) b.append(",\"weightKg\":").append(PbStore.num(Math.round(p.weightKg * 10) / 10.0));
            if (p.heightCm > 0) b.append(",\"heightCm\":").append(p.heightCm);
            b.append('}');
        }
        return b.append("\n]}\n").toString();
    }

    @SuppressWarnings("unchecked")
    void parseInto(String text) {
        Object o = Json.parse(text);
        if (!(o instanceof Map)) throw new IllegalArgumentException("profiles.json: not an object");
        Map<String, Object> m = (Map<String, Object>) o;
        Object l = m.get("profiles");
        if (!(l instanceof List)) throw new IllegalArgumentException("profiles.json: no profiles");
        for (Object e : (List<Object>) l) {
            if (!(e instanceof Map)) continue;
            Map<String, Object> pm = (Map<String, Object>) e;
            String id = PbStore.str(pm.get("id")), name = PbStore.str(pm.get("name"));
            if (id.length() == 0 || !id.matches("[a-z0-9]+") || get(id) != null) continue;
            Profile p = new Profile(id, name.length() == 0 ? id : name);
            p.created = PbStore.str(pm.get("created"));
            if (pm.get("seedD") instanceof Double && pm.get("seedS") instanceof Double) {
                p.seedD = (Double) pm.get("seedD"); p.seedS = (Double) pm.get("seedS"); p.seedDate = PbStore.str(pm.get("seedDate"));
            }
            String bd = PbStore.str(pm.get("birth"));
            if (bd.matches("\\d{4}-\\d\\d-\\d\\d")) p.birth = bd;
            String sx = PbStore.str(pm.get("sex"));
            if (sx.equals("male") || sx.equals("female")) p.sex = sx;
            if (pm.get("restHr") instanceof Double) p.restHr = ((Double) pm.get("restHr")).intValue();
            if (pm.get("weightKg") instanceof Double) p.weightKg = (Double) pm.get("weightKg");
            if (pm.get("heightCm") instanceof Double) p.heightCm = ((Double) pm.get("heightCm")).intValue();
            list.add(p);
        }
        active = PbStore.str(m.get("active"));
        migrated = PbStore.str(m.get("migrated"));
    }

    /** "30:00" / "1:05:30" / "95" (minutes) -> seconds, -1 when it is not a time */
    public static double parseTime(String s) {
        if (s == null) return -1;
        String t = s.trim();
        if (t.length() == 0) return -1;
        try {
            String[] p = t.split(":");
            if (p.length == 1) return Double.parseDouble(p[0]) * 60;
            double v = 0;
            for (int i = 0; i < p.length; i++) {
                double x = Double.parseDouble(p[i]);
                if (x < 0 || (i > 0 && x >= 60)) return -1;
                v = v * 60 + x;
            }
            return p.length <= 3 ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ files (plain java.io)

    public static String read(File f) {
        if (f == null || !f.isFile() || f.length() > 4 << 20) return null;
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                return new String(o.toByteArray(), "UTF-8");
            } finally { in.close(); }
        } catch (IOException e) {
            return null;
        }
    }

    /** temp file + rename */
    public static boolean write(File f, String text) {
        try {
            File dir = f.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
            File tmp = new File(f.getPath() + ".tmp");
            FileOutputStream o = new FileOutputStream(tmp);
            try { o.write(text.getBytes("UTF-8")); } finally { o.close(); }
            return tmp.renameTo(f) || (f.delete() && tmp.renameTo(f));
        } catch (IOException e) {
            return false;
        }
    }

    public static boolean copy(File from, File to) {
        String t = read(from);
        return t != null && write(to, t);
    }
}
