package io.github.kmmarin.treaddash.raceui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

import io.github.kmmarin.treaddash.race.Bests;
import io.github.kmmarin.treaddash.race.Bot;
import io.github.kmmarin.treaddash.race.ChallengeBook;
import io.github.kmmarin.treaddash.race.Challenges;
import io.github.kmmarin.treaddash.race.Field;
import io.github.kmmarin.treaddash.race.Fmt;
import io.github.kmmarin.treaddash.race.HrCourse;
import io.github.kmmarin.treaddash.race.HrZones;
import io.github.kmmarin.treaddash.race.Zones;
import io.github.kmmarin.treaddash.race.Keys;
import io.github.kmmarin.treaddash.race.Race;
import io.github.kmmarin.treaddash.race.SplitGame;
import io.github.kmmarin.treaddash.race.PaceHint;
import io.github.kmmarin.treaddash.race.RunCredit;
import io.github.kmmarin.treaddash.race.Session;
import io.github.kmmarin.treaddash.race.Spec;
import io.github.kmmarin.treaddash.core.Profiles;
import android.widget.EditText;
import android.text.InputType;

/** The start screen: Races (pick a race, difficulty, see the field), Challenges, Medals. Built in code. */
final class MenuScreen {
    final RaceHost m;
    final Context c;
    final LinearLayout root;
    final TextView status;
    final FrameLayout pages;
    final Button[] tabs = new Button[5];
    int tab;
    String selChallenge = "sub25_5k";
    // runner profiles
    final LinearLayout runners;
    boolean formOpen;
    Profiles.Profile editing;          // null = adding a new runner
    String formErr = "", note = "";
    int seedIdx = -1;
    boolean confirmDelete;
    EditText nameEt, timeEt;
    static final int ORANGE = 0xFFFFB020, GO = 0xFF0B7A55, DANGER = 0xFF5A1E1E;

    MenuScreen(RaceHost m) {
        this.m = m; this.c = m;
        root = Ui.col(c);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(28, 18, 28, 18);
        LinearLayout top = Ui.row(c);
        TextView title = Ui.text(c, "Race", 40, Ui.ACCENT);
        title.setTypeface(Ui.BOLD);
        top.addView(title);
        status = Ui.text(c, "", 18, Ui.MUTED);
        status.setPadding(28, 0, 12, 0);
        status.setSingleLine(false);
        top.addView(status, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 0));
        String[] names = {"Races", "Splits", "Challenges", "HR Flow", "Medals"};
        for (int i = 0; i < 5; i++) {
            final int k = i;
            tabs[i] = Ui.button(c, names[i], new View.OnClickListener() { public void onClick(View v) { tab = k; refresh(); } });
            top.addView(tabs[i], Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 6));
        }
        top.addView(Ui.button(c, "Back", 0xFF0D3B52, new View.OnClickListener() { public void onClick(View v) { m.closePicker(); } }),
                Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 6));
        root.addView(top);
        // runner profiles: who is running (PBs, zones, races, challenges and ghosts follow the choice)
        runners = Ui.row(c);
        runners.setPadding(0, 8, 0, 4);
        android.widget.HorizontalScrollView rs = new android.widget.HorizontalScrollView(c);
        rs.setHorizontalScrollBarEnabled(false);
        rs.addView(runners);
        root.addView(rs, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pages = new FrameLayout(c);
        root.addView(pages, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1, 0));
    }

    void refresh() {
        m.store.loadZones();
        for (int i = 0; i < 5; i++) tabs[i].setBackground(Ui.pressable(i == tab ? Ui.SEL : Ui.BTN, Ui.BTN_DOWN));
        fillRunners();
        pages.removeAllViews();
        View v = formOpen ? profileForm() : tab == 0 ? races() : tab == 1 ? splits() : tab == 2 ? challenges() : tab == 3 ? hrFlow() : medals();
        pages.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        live();
    }

    /** the status line: live belt state + ghost scan */
    void live() {
        String st;
        synchronized (m.eng) {
            Session s = m.eng.s;
            String state = s.active ? (s.paused() ? "Paused" : s.state) : (s.finished ? "Workout finished" : "Belt idle");
            st = m.eng.status + "\n" + state + (s.active ? " · " + Keys.keyPace(s.kph) + " · " + Fmt.km(s.meters) + " km" : "")
                    + "   " + m.store.scanStatus;
        }
        status.setText(st);
    }

    // ------------------------------------------------------------------ runner profiles

    /** Tap to switch profiles, or long-press to rename or delete a profile. */
    void fillRunners() {
        runners.removeAllViews();
        if (m.profiles == null) return;
        TextView l = Ui.text(c, "Runner", 22, Ui.MUTED);
        l.setTypeface(Ui.MEDIUM);
        l.setPadding(4, 0, 10, 0);
        runners.addView(l);
        for (final Profiles.Profile p : m.profiles.list) {
            boolean act = p.id.equals(m.profiles.active().id);
            Button b = Ui.button(c, p.name, act ? Ui.SEL : Ui.BTN, new View.OnClickListener() {
                public void onClick(View v) {
                    String e = m.switchProfile(p.id);
                    note = e != null ? e : "";
                    formOpen = false;
                    refresh();
                }
            });
            if (act) b.setTypeface(Ui.BOLD);
            b.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) { openForm(p); return true; }
            });
            runners.addView(b, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 72, 0, 6));
        }
        runners.addView(Ui.button(c, "+ Add", GO, new View.OnClickListener() {
            public void onClick(View v) { openForm(null); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 72, 0, 6));
        TextView hint = Ui.text(c, note.length() > 0 ? note : "Long-press a name to rename or delete", 16, note.length() > 0 ? ORANGE : Ui.MUTED);
        hint.setPadding(14, 0, 8, 0);
        runners.addView(hint);
    }

    void openForm(Profiles.Profile p) {
        editing = p;
        formOpen = true;
        formErr = ""; note = "";
        confirmDelete = false;
        seedIdx = -1;
        if (p != null && p.hasSeed())
            for (int i = 0; i < Profiles.SEED_DISTS.length; i++) if (Math.abs(Profiles.SEED_DISTS[i] - p.seedD) < 1) seedIdx = i;
        nameEt = null; timeEt = null;
        refresh();
    }

    private EditText field(String text, String hint, int type) {
        EditText e = new EditText(c);
        e.setText(text);
        e.setHint(hint);
        e.setTextSize(26);
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(Ui.MUTED);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setBackground(Ui.round(Ui.PANEL2, 12));
        e.setPadding(18, 10, 18, 10);
        return e;
    }

    /** add a runner (name + optional recent time) or edit one (rename, change the time, delete) */
    View profileForm() {
        final boolean adding = editing == null;
        // keep what was typed across refreshes (distance chips re-build the page)
        String nm = nameEt != null ? nameEt.getText().toString() : adding ? "" : editing.name;
        String tm = timeEt != null ? timeEt.getText().toString() : !adding && editing.hasSeed() ? Fmt.dur(editing.seedS) : "";
        LinearLayout d = Ui.col(c);
        d.setBackground(Ui.round(Ui.PANEL, 18));
        d.setPadding(26, 18, 26, 18);
        // title + buttons on one row at the top: the on-screen keyboard covers the lower half of the screen
        LinearLayout hdr = Ui.row(c);
        TextView tt = Ui.text(c, adding ? "New runner" : "Edit " + editing.name, 30, Ui.TEXT);
        tt.setTypeface(Ui.BOLD);
        hdr.addView(tt, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 0));
        if (!adding && !Profiles.ME.equals(editing.id)) {
            hdr.addView(Ui.button(c, confirmDelete ? "Tap again: delete " + editing.name : "Delete runner", DANGER, new View.OnClickListener() {
                public void onClick(View v) {
                    if (!confirmDelete) { confirmDelete = true; refresh(); return; }
                    String e = m.deleteProfile(editing.id);
                    if (e != null) { formErr = e; confirmDelete = false; refresh(); return; }
                    closeForm();
                }
            }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 84, 0, 6));
        }
        hdr.addView(Ui.button(c, "Cancel", new View.OnClickListener() {
            public void onClick(View v) { closeForm(); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 84, 0, 6));
        Button save = Ui.button(c, adding ? "Add runner" : "Save", GO, new View.OnClickListener() {
            public void onClick(View v) { saveForm(); }
        });
        save.setTypeface(Ui.BOLD);
        hdr.addView(save, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 84, 0, 6));
        d.addView(hdr);
        if (formErr.length() > 0) {
            TextView er = Ui.text(c, formErr, 19, ORANGE);
            er.setPadding(4, 6, 4, 0);
            d.addView(er);
        }
        d.addView(h("Name"));
        nameEt = field(nm, "e.g. Runner 1", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        d.addView(nameEt, Ui.lp(560, 80));
        d.addView(h("A recent time (optional)"));
        LinearLayout dr = Ui.row(c);
        for (int i = 0; i < Profiles.SEED_DISTS.length; i++) {
            final int k = i;
            dr.addView(Ui.button(c, Profiles.SEED_NAMES[i], i == seedIdx ? Ui.SEL : Ui.BTN, new View.OnClickListener() {
                public void onClick(View v) { seedIdx = seedIdx == k ? -1 : k; refresh(); }
            }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 6));
        }
        TextView in = Ui.text(c, "in", 22, Ui.MUTED);
        in.setPadding(14, 0, 10, 0);
        dr.addView(in);
        timeEt = field(tm, "30:00", InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME);
        dr.addView(timeEt, Ui.lp(220, 80));
        d.addView(dr);
        TextView ex = Ui.text(c, "The time sets up their race opponents (e.g. 5 km in 30:00). Skip it and races start at a gentle "
                + Fmt.pace(Profiles.GENTLE_PACE) + "/km until their first run. Heart-rate zones start at the defaults until they do the "
                + "max HR test or set a max HR in Tiles. Only a name is needed; everything stays on this console.", 17, Ui.MUTED);
        ex.setPadding(4, 12, 4, 6);
        d.addView(ex);
        if (!adding && Profiles.ME.equals(editing.id)) {
            TextView n = Ui.text(c, editing.name + " holds the original data (shared with the TreadRace app): it can be renamed, not deleted.", 16, Ui.MUTED);
            n.setPadding(4, 6, 4, 0);
            d.addView(n);
        } else if (!adding) {
            TextView n = Ui.text(c, "Delete keeps a copy: the folder moves to /sdcard/TreadDash/profiles/_deleted/.", 16, Ui.MUTED);
            n.setPadding(4, 6, 4, 0);
            d.addView(n);
        }
        ScrollView sv = new ScrollView(c);
        sv.addView(d);
        return sv;
    }

    void closeForm() {
        hideKeyboard();
        formOpen = false; editing = null; nameEt = null; timeEt = null; formErr = "";
        refresh();
    }

    void hideKeyboard() {
        android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    void saveForm() {
        String name = nameEt == null ? "" : nameEt.getText().toString();
        String ts = timeEt == null ? "" : timeEt.getText().toString().trim();
        double s = 0, dist = 0;
        if (ts.length() > 0 || seedIdx >= 0) {
            s = Profiles.parseTime(ts);
            if (seedIdx < 0 || !(s > 0)) { formErr = "For a recent time pick a distance and type the time, like 30:00 (or leave both empty)"; refresh(); return; }
            dist = Profiles.SEED_DISTS[seedIdx];
        }
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
        String err = m.saveProfile(editing, name, dist, s, today);
        if (err != null) { formErr = err; refresh(); return; }
        if (editing == null) note = "Added " + name.trim() + (m.profiles.active().name.equalsIgnoreCase(name.trim()) ? ": now running" : "");
        closeForm();
    }

    private TextView h(String s) {
        TextView t = Ui.text(c, s, 22, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(4, 16, 4, 8);
        return t;
    }

    // ------------------------------------------------------------------ races

    View races() {
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.TOP);
        LinearLayout left = Ui.col(c);
        left.addView(h("Race"));
        String[] labels = {"400 m", "1 km", "Mile", "3 km", "5 km", "10 km", "6 × 400 m", "4 × 800 m", "5 × 1 km"};
        LinearLayout grid = null;
        for (int i = 0; i < Spec.RACE_IDS.length; i++) {
            if (i % 3 == 0) { grid = Ui.row(c); left.addView(grid); }
            final String id = Spec.RACE_IDS[i];
            Button b = Ui.button(c, labels[i], id.equals(m.raceId) ? Ui.SEL : Ui.BTN, new View.OnClickListener() {
                public void onClick(View v) { m.raceId = id; m.savePrefs(); refresh(); }
            });
            grid.addView(b, Ui.lp(0, 88, 1, 6));
        }
        TextView gl = Ui.text(c, "Intervals: every rep is a fresh race vs the field, jog between, points per rep.", 16, Ui.MUTED);
        gl.setPadding(6, 0, 6, 0);
        left.addView(gl);
        left.addView(h("Difficulty"));
        LinearLayout dr = Ui.row(c);
        for (final Field.Difficulty d : Field.Difficulty.values()) {
            String lab = d.label + "\n" + Math.round(d.factor * 100) + " % of PR pace";
            Button b = Ui.button(c, lab, d == m.diff ? Ui.SEL : Ui.BTN, new View.OnClickListener() {
                public void onClick(View v) { m.diff = d; m.savePrefs(); refresh(); }
            });
            b.setTextSize(19);
            dr.addView(b, Ui.lp(0, 104, 1, 6));
        }
        left.addView(dr);
        left.addView(h("Options"));
        LinearLayout or = Ui.row(c);
        or.addView(Ui.button(c, "Ghost: " + (m.ghost ? "on" : "off"), m.ghost ? Ui.SEL : Ui.BTN, new View.OnClickListener() {
            public void onClick(View v) { m.ghost = !m.ghost; m.savePrefs(); refresh(); }
        }), Ui.lp(0, 80, 1, 6));
        or.addView(Ui.button(c, "Sound: " + (m.sound ? "on" : "off"), m.sound ? Ui.SEL : Ui.BTN, new View.OnClickListener() {
            public void onClick(View v) { m.sound = !m.sound; m.savePrefs(); refresh(); }
        }), Ui.lp(0, 80, 1, 6));
        or.addView(Ui.button(c, "Camera: " + (m.follow ? "follow" : "oval"), Ui.BTN, new View.OnClickListener() {
            public void onClick(View v) { m.follow = !m.follow; m.savePrefs(); refresh(); }
        }), Ui.lp(0, 80, 1, 6));
        left.addView(or);
        View sp = new View(c);
        left.addView(sp, Ui.lp(1, 0, 1, 0));
        Button go = Ui.button(c, "Start race", 0xFF0B7A55, new View.OnClickListener() {
            public void onClick(View v) { m.startRace(Spec.race(m.raceId)); }
        });
        go.setTextSize(30);
        go.setTypeface(Ui.BOLD);
        left.addView(go, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 120, 0, 6));

        // the field preview
        LinearLayout right = Ui.col(c);
        right.setBackground(Ui.round(Ui.PANEL, 18));
        right.setPadding(22, 8, 22, 16);
        Spec s = Spec.race(m.raceId);
        Race preview;
        double pr;
        String prSrc;
        synchronized (m.eng) {
            preview = new Race(s, m.diff, m.peekSeed(), m.store.bests, m.ghost);   // the very field Start will run
            pr = m.store.bests.prFor(s.fieldDist);
            prSrc = m.store.bests.known(s.fieldDist) > 0 ? m.store.bests.where.get(s.fieldDist)
                    : m.store.bests.secs.isEmpty() ? "no runs yet: a gentle " + Fmt.pace(m.store.bests.fallback5k / 5) + "/km to start"
                    : "predicted from your other bests";
        }
        right.addView(h("The field · " + s.title + " · " + m.diff.label));
        TextView prT = Ui.text(c, (m.profiles != null && !Profiles.ME.equals(m.profiles.active().id) ? m.runnerName() + "'s" : "Your") + " PR " + Bests.distName(s.fieldDist) + ": " + Fmt.dur(pr) + "  (" + prSrc + ")", 20, Ui.TEXT);
        right.addView(prT);
        // 0.18 pace hint: what to set on the console to have a chance
        if (preview.preLine.length() > 0) {
            TextView hint = Ui.text(c, preview.preLine, 24, 0xFF4CD964);
            hint.setTypeface(Ui.BOLD);
            hint.setPadding(0, 8, 0, 0);
            right.addView(hint);
        }
        TextView blurb = Ui.text(c, s.blurb + "  Rolling start: get to " + Keys.keyPace(preview.startKph) + " and the countdown runs. "
                + "Works mid-workout too: the race starts from your current distance.", 17, Ui.MUTED);
        blurb.setPadding(0, 6, 0, 10);
        right.addView(blurb);
        for (Bot b : preview.bots) {
            LinearLayout r = Ui.row(c);
            r.setPadding(0, 8, 0, 8);
            View sw = new View(c);
            sw.setBackground(Ui.round(b.color, 8));
            r.addView(sw, Ui.lp(18, 64));
            LinearLayout tx = Ui.col(c);
            tx.setPadding(16, 0, 8, 0);
            TextView n = Ui.text(c, b.name + "  · " + b.nick, 22, Ui.TEXT);
            n.setTypeface(Ui.MEDIUM);
            tx.addView(n);
            tx.addView(Ui.text(c, b.style, 16, Ui.MUTED));
            r.addView(tx, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 0));
            TextView t = Ui.text(c, "~" + Fmt.dur(b.finish()) + "\n" + Keys.keyPace(b.avgKph()), 20, Ui.TEXT);
            t.setGravity(Gravity.END);
            r.addView(t);
            right.addView(r);
        }
        TextView note = Ui.text(c, "Every race is a new field (seed " + preview.seed + "): some days they're fast, some days slow. No rubber-banding: to win, run the time.", 15, Ui.MUTED);
        note.setPadding(0, 10, 0, 0);
        right.addView(note);
        ScrollView rs = new ScrollView(c);
        rs.addView(right);
        row.addView(left, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.1f, 8));
        row.addView(rs, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1, 8));
        return row;
    }

    // ------------------------------------------------------------------ Split Hunter (0.18)

    interface IntPick { void pick(int i); }

    /** a row of choice buttons */
    private LinearLayout choices(String[] labels, int sel, final IntPick pick) {
        LinearLayout r = Ui.row(c);
        for (int i = 0; i < labels.length; i++) {
            final int k = i;
            Button b = Ui.button(c, labels[i], i == sel ? Ui.SEL : Ui.BTN, new View.OnClickListener() {
                public void onClick(View v) { pick.pick(k); m.savePrefs(); refresh(); }
            });
            b.setTextSize(labels.length >= 6 ? 15 : 18);
            b.setSingleLine(true);                 // never wrap mid-word ("Progressiv / e")
            b.setPadding(4, 0, 4, 0);
            r.addView(b, Ui.lp(0, 76, 1, 5));
        }
        return r;
    }

    View splits() {
        final SplitGame.Config cf = m.splitCfg;
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.TOP);
        LinearLayout left = Ui.col(c);
        left.addView(h("Split Hunter: hit every split"));
        final SplitGame.Pattern[] pats = SplitGame.Pattern.values();
        String[] pl = new String[pats.length];
        int ps = 0;
        for (int i = 0; i < pats.length; i++) { pl[i] = pats[i].label; if (pats[i] == cf.pattern) ps = i; }
        left.addView(choices(pl, ps, new IntPick() { public void pick(int i) {
            boolean wasF = cf.pattern == SplitGame.Pattern.FARTLEK;
            cf.pattern = pats[i];
            if (cf.pattern == SplitGame.Pattern.FARTLEK) cf.count = 20; else if (wasF) cf.count = 6;
        } }));
        boolean fart = cf.pattern == SplitGame.Pattern.FARTLEK;
        if (!fart) {
            left.addView(h("Split"));
            final double[] units = {200, 400, 1000};
            int us = cf.unit <= 200 ? 0 : cf.unit <= 400 ? 1 : 2;
            left.addView(choices(new String[]{"200 m", "400 m", "1 km"}, us, new IntPick() { public void pick(int i) { cf.unit = units[i]; } }));
        }
        left.addView(h(fart ? "Length" : cf.pattern == SplitGame.Pattern.FAST_FLOAT ? "Fast + float pairs" : "Splits"));
        final int[] counts = fart ? new int[]{15, 20, 30, 45} : cf.pattern == SplitGame.Pattern.FAST_FLOAT ? new int[]{4, 6, 8, 10}
                : cf.unit >= 1000 ? new int[]{3, 5, 8, 10} : new int[]{6, 8, 10, 12};
        String[] cl = new String[counts.length];
        int cs = 1;
        for (int i = 0; i < counts.length; i++) { cl[i] = counts[i] + (fart ? " min" : ""); if (counts[i] == cf.count) cs = i; }
        cf.count = counts[cs];
        left.addView(choices(cl, cs, new IntPick() { public void pick(int i) { cf.count = counts[i]; } }));
        if (cf.pattern == SplitGame.Pattern.FAST_FLOAT) {
            left.addView(h("Float"));
            final SplitGame.FloatLevel[] fl = SplitGame.FloatLevel.values();
            String[] fll = new String[fl.length];
            for (int i = 0; i < fl.length; i++) fll[i] = fl[i].label + " · " + Math.round(fl[i].ratio * 100) + " %";
            left.addView(choices(fll, cf.flt.ordinal(), new IntPick() { public void pick(int i) { cf.flt = fl[i]; } }));
        }
        if (fart) {
            left.addView(h("Next block"));
            left.addView(choices(new String[]{"Planned", "Surprise (10 s warning)"}, cf.surprise ? 1 : 0,
                    new IntPick() { public void pick(int i) { cf.surprise = i == 1; } }));
        }
        left.addView(h("Difficulty"));
        final Field.Difficulty[] ds = Field.Difficulty.values();
        String[] dl = new String[ds.length];
        for (int i = 0; i < ds.length; i++) dl[i] = ds[i].label;
        left.addView(choices(dl, m.diff.ordinal(), new IntPick() { public void pick(int i) { m.diff = ds[i]; } }));
        Button go = Ui.button(c, fart ? "Start fartlek" : "Start Split Hunter", 0xFF0B7A55, new View.OnClickListener() {
            public void onClick(View v) { m.startSplit(); }
        });
        go.setTextSize(30);
        go.setTypeface(Ui.BOLD);
        left.addView(go, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 112, 0, 6));
        // preview: every block with its target and the speed to set
        LinearLayout right = Ui.col(c);
        right.setBackground(Ui.round(Ui.PANEL, 18));
        right.setPadding(22, 8, 22, 16);
        cf.diff = m.diff;
        cf.seed = m.peekSeed();
        List<SplitGame.Block> bl;
        synchronized (m.eng) { bl = SplitGame.build(cf, m.store.bests); }
        right.addView(h(cf.title()));
        int best = m.store.splitBest(cf.key());
        right.addView(Ui.text(c, best > 0 ? "Your best: " + best + " points" : "No score yet for this one", 19, best > 0 ? Ui.ACCENT : Ui.MUTED));
        double[] th = SplitGame.thresholds(cf.unit);
        TextView how = Ui.text(c, fart
                ? "Hold each block's speed: within ±0.3 km/h counts. Bonus for getting there fast after each change."
                : "Every split scored: Perfect within ±" + PaceHint.k(th[0]) + " s, Great ±" + PaceHint.k(th[1]) + ", Good ±" + PaceHint.k(th[2])
                  + ". The float counts too: too fast is a miss. Streaks multiply.", 17, Ui.MUTED);
        how.setPadding(0, 6, 0, 10);
        right.addView(how);
        int shown = 0;
        for (SplitGame.Block b : bl) {
            if (shown++ >= 14) { right.addView(Ui.text(c, "… " + (bl.size() - 14) + " more", 18, Ui.MUTED)); break; }
            boolean hide = fart && cf.surprise && shown > 1;
            String what = b.dist ? Fmt.length(true, b.len) + " in " + PaceHint.tenths(b.targetSec()) : hide ? "?" : Fmt.length(false, b.len);
            String spd = hide ? "surprise" : "set " + PaceHint.k(SplitGame.setKph(b)) + " km/h";
            TextView tv = Ui.text(c, (hide ? "?" : b.phase) + "   " + what + "   " + spd, 20, !hide && b.hard() ? 0xFFFFB020 : Ui.TEXT);
            tv.setPadding(0, 4, 0, 4);
            right.addView(tv);
        }
        ScrollView rs = new ScrollView(c);
        rs.addView(right);
        ScrollView ls = new ScrollView(c);
        ls.addView(left);
        row.addView(ls, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.1f, 8));
        row.addView(rs, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1, 8));
        return row;
    }

    // ------------------------------------------------------------------ challenges

    View challenges() {
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.TOP);
        LinearLayout list = Ui.col(c);
        List<Spec> all = Challenges.all(1);
        Spec.Tier lastTier = null;
        Spec sel = null;
        Bests b = m.store.bests;
        // 0.18: one "next step" per family (earned from runs or here; each step ~4 % harder)
        TextView nh = h("Your next steps");
        nh.setTextColor(Ui.ACCENT);
        list.addView(nh);
        for (RunCredit.Family fam : RunCredit.FAMILIES) {
            int k = RunCredit.nextStep(fam, m.store.book);
            final Spec s = k < 0 ? null : fam.spec(k);
            if (s == null) continue;
            if (s.id.equals(selChallenge)) sel = s;
            StringBuilder got = new StringBuilder();
            for (int j = 0; j < k; j++) {
                ChallengeBook.Rec er = m.store.book.get(fam.stepId(j));
                Spec es = fam.spec(j);
                if (er == null || es == null) continue;
                if (got.length() > 0) got.append(" · ");
                got.append(shortTitle(es)).append(' ').append(RunCredit.shortDate(er.runDate.length() > 0 ? er.runDate : er.badgeDate));
            }
            String rating;
            synchronized (m.eng) { rating = Challenges.rating(s, b); }
            LinearLayout r = Ui.row(c);
            r.setPadding(14, 10, 14, 10);
            r.setBackground(Ui.pressable(s.id.equals(selChallenge) ? Ui.SEL : Ui.PANEL, Ui.BTN_DOWN));
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { selChallenge = s.id; refresh(); } });
            r.addView(new MedalView(c, s.tier.name(), ""), Ui.lp(56, 56));
            LinearLayout tx = Ui.col(c);
            tx.setPadding(14, 0, 8, 0);
            TextView n = Ui.text(c, fam.name + ": next " + shortTitle(s), 21, Ui.TEXT);
            n.setTypeface(Ui.MEDIUM);
            tx.addView(n);
            tx.addView(Ui.text(c, got.length() > 0 ? "Earned: " + got : needLine(s), 15, got.length() > 0 ? 0xFF4CD964 : Ui.MUTED));
            r.addView(tx, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 0));
            TextView chip = Ui.text(c, rating, 16, Ui.ratingColor(rating));
            chip.setBackground(Ui.outline(0x00000000, Ui.ratingColor(rating), 20));
            chip.setPadding(14, 4, 14, 4);
            r.addView(chip);
            LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 4, 0, 4);
            list.addView(r, lp);
        }
        for (final Spec s : all) {
            if (s.tier != lastTier) {
                lastTier = s.tier;
                TextView th = h(cap(s.tier.name()));
                th.setTextColor(Ui.tierColor(s.tier.name()));
                list.addView(th);
            }
            if (s.id.equals(selChallenge)) sel = s;
            String rating;
            synchronized (m.eng) { rating = Challenges.rating(s, b); }
            LinearLayout r = Ui.row(c);
            r.setPadding(14, 10, 14, 10);
            r.setBackground(Ui.pressable(s.id.equals(selChallenge) ? Ui.SEL : Ui.PANEL, Ui.BTN_DOWN));
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { selChallenge = s.id; refresh(); } });
            MedalView mv = new MedalView(c, s.tier.name(), badgeOf(s.id), fromRun(s.id));
            r.addView(mv, Ui.lp(56, 56));
            LinearLayout tx = Ui.col(c);
            tx.setPadding(14, 0, 8, 0);
            TextView n = Ui.text(c, s.title, 21, Ui.TEXT);
            n.setTypeface(Ui.MEDIUM);
            tx.addView(n);
            tx.addView(Ui.text(c, needLine(s), 15, Ui.MUTED));
            r.addView(tx, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 0));
            TextView chip = Ui.text(c, rating, 16, Ui.ratingColor(rating));
            chip.setBackground(Ui.outline(0x00000000, Ui.ratingColor(rating), 20));
            chip.setPadding(14, 4, 14, 4);
            r.addView(chip);
            LinearLayout.LayoutParams p = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.setMargins(0, 4, 0, 4);
            list.addView(r, p);
        }
        ScrollView ls = new ScrollView(c);
        ls.addView(list);
        row.addView(ls, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.25f, 8));

        if (sel == null) sel = all.get(0);
        final Spec chosen = sel;
        LinearLayout d = Ui.col(c);
        d.setBackground(Ui.round(Ui.PANEL, 18));
        d.setPadding(26, 18, 26, 18);
        LinearLayout hdr = Ui.row(c);
        hdr.addView(new MedalView(c, sel.tier.name(), badgeOf(sel.id), fromRun(sel.id)), Ui.lp(96, 96));
        LinearLayout ht = Ui.col(c);
        ht.setPadding(18, 0, 0, 0);
        TextView tt = Ui.text(c, sel.title, 30, Ui.TEXT);
        tt.setTypeface(Ui.BOLD);
        ht.addView(tt);
        String rating;
        synchronized (m.eng) { rating = Challenges.rating(sel, b); }
        TextView tr = Ui.text(c, cap(sel.tier.name()) + " tier · " + rating + " for you", 19, Ui.ratingColor(rating));
        ht.addView(tr);
        hdr.addView(ht);
        d.addView(hdr);
        TextView bl = Ui.text(c, sel.blurb, 19, Ui.TEXT);
        bl.setPadding(0, 14, 0, 8);
        d.addView(bl);
        if (sel.needKph > 0) {
            TextView nk = Ui.text(c, "To hold: " + Keys.needText(sel.needKph), 18, Ui.ACCENT);
            nk.setPadding(0, 4, 0, 8);
            d.addView(nk);
            double prK;
            synchronized (m.eng) { prK = b.prKph(sel.refDist); }
            d.addView(Ui.text(c, "Your PR pace over " + Bests.distName(sel.refDist) + ": " + Keys.keyPace(prK), 17, Ui.MUTED));
        }
        ChallengeBook.Rec rec = m.store.book.get(sel.id);
        String hist = rec == null ? "No attempts yet." : rec.attempts + " attempt" + (rec.attempts == 1 ? "" : "s") + ", "
                + rec.passes + " passed" + (rec.hasBest() ? ". Best: " + rec.bestMetric + " (" + rec.bestMargText + ")" : "")
                + (rec.badge.length() > 0 && !rec.fromRun ? ". Badge earned " + rec.badgeDate.replace('T', ' ') : "");
        if (rec != null && rec.runDate.length() > 0) {
            String run = "Earned " + RunCredit.shortDate(rec.runDate) + " · " + rec.runMetric + " in a run";
            hist = rec.attempts == 0 ? run + "." : run + ". " + hist;
        }
        if (rec == null && RunCredit.judgeable(sel)) hist = "Not beaten in a run yet: it is credited automatically when you do.";
        TextView hi = Ui.text(c, hist, 17, Ui.MUTED);
        hi.setPadding(0, 10, 0, 10);
        d.addView(hi);
        d.addView(new View(c), Ui.lp(1, 0, 1, 0));
        Button go = Ui.button(c, "Start challenge", 0xFF0B7A55, new View.OnClickListener() {
            public void onClick(View v) { m.startRace(Challenges.byId(chosen.id, m.seed())); }
        });
        go.setTextSize(28);
        go.setTypeface(Ui.BOLD);
        d.addView(go, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 112));
        row.addView(d, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1, 8));
        return row;
    }

    static String needLine(Spec s) {
        if (s.needKph <= 0) return s.segs.size() > 1 ? s.workCount() + " parts" : "your pace, your call";
        return "hold " + Fmt.pace(3600 / s.needKph) + "/km → " + Keys.needText(s.needKph);
    }

    boolean fromRun(String id) {
        ChallengeBook.Rec r = m.store.book.get(id);
        return r != null && r.fromRun;
    }

    /** "Sub-24:00" / "≥ 2.60 km" / "60 m": a step's short name */
    static String shortTitle(Spec s) {
        Spec.Seg g = s.segs.get(0);
        if (g.check == Spec.Check.TIME_UNDER) return "Sub-" + Fmt.dur(g.target);
        if (g.check == Spec.Check.DIST_OVER) return "≥ " + Fmt.km(g.target) + " km";
        if (g.check == Spec.Check.CLIMB) return (int) g.len + " m up";
        return s.title;
    }

    String badgeOf(String id) {
        ChallengeBook.Rec r = m.store.book.get(id);
        return r == null ? "" : r.badge;
    }

    static String cap(String s) { return s.charAt(0) + s.substring(1).toLowerCase(Locale.US); }

    // ------------------------------------------------------------------ medals

    View medals() {
        LinearLayout col = Ui.col(c);
        List<Spec> all = Challenges.all(1);
        int earned = m.store.book.badges();
        TextView top = Ui.text(c, "Badges " + earned + " of " + all.size(), 28, Ui.TEXT);
        top.setTypeface(Ui.BOLD);
        top.setPadding(6, 10, 6, 6);
        col.addView(top);
        LinearLayout grid = null;
        int i = 0;
        for (Spec s : all) {
            if (i % 6 == 0) { grid = Ui.row(c); grid.setGravity(Gravity.TOP); col.addView(grid); }
            i++;
            ChallengeBook.Rec r = m.store.book.get(s.id);
            LinearLayout t = Ui.col(c);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setPadding(8, 12, 8, 12);
            t.setBackground(Ui.round(Ui.PANEL, 16));
            t.addView(new MedalView(c, s.tier.name(), r == null ? "" : r.badge, r != null && r.fromRun), Ui.lp(110, 110));
            TextView n = Ui.text(c, s.title, 16, r != null && r.badge.length() > 0 ? Ui.TEXT : Ui.MUTED);
            n.setGravity(Gravity.CENTER);
            t.addView(n);
            String best = r == null ? "not tried" : r.hasBest() ? "best " + r.bestMetric : r.runDate.length() > 0 ? r.runMetric + " in a run" : r.attempts + " tries";
            TextView bt = Ui.text(c, best, 14, Ui.MUTED);
            bt.setGravity(Gravity.CENTER);
            t.addView(bt);
            grid.addView(t, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 6));
        }
        while (grid != null && i % 6 != 0) { grid.addView(new View(c), Ui.lp(0, 1, 1, 6)); i++; }
        // 0.18: next-step chains: every step earned (from a run: RUN tag), then the open one
        col.addView(h("Next steps"));
        for (RunCredit.Family fam : RunCredit.FAMILIES) {
            int k = RunCredit.nextStep(fam, m.store.book);
            if (k <= 0) continue;
            LinearLayout fr0 = Ui.row(c);
            fr0.setGravity(Gravity.CENTER_VERTICAL);
            TextView fn = Ui.text(c, fam.name, 18, Ui.TEXT);
            fr0.addView(fn, Ui.lp(220, ViewGroup.LayoutParams.WRAP_CONTENT));
            for (int j = 0; j < k && j < 8; j++) {
                Spec es = fam.spec(j);
                ChallengeBook.Rec er = m.store.book.get(fam.stepId(j));
                LinearLayout t = Ui.col(c);
                t.setGravity(Gravity.CENTER_HORIZONTAL);
                t.addView(new MedalView(c, es.tier.name(), er == null ? "" : er.badge, er != null && er.fromRun), Ui.lp(70, 70));
                TextView tn = Ui.text(c, shortTitle(es) + "\n" + (er == null ? "" : RunCredit.shortDate(er.runDate.length() > 0 ? er.runDate : er.badgeDate)), 13, Ui.MUTED);
                tn.setGravity(Gravity.CENTER);
                t.addView(tn);
                fr0.addView(t, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 4));
            }
            Spec nx = fam.spec(k);
            TextView nt = Ui.text(c, nx == null ? "top of the belt" : "next: " + shortTitle(nx), 16, Ui.ACCENT);
            fr0.addView(nt, Ui.lp(200, ViewGroup.LayoutParams.WRAP_CONTENT));
            col.addView(fr0);
        }
        col.addView(h("HR Flow"));
        LinearLayout fr = Ui.row(c);
        fr.setGravity(Gravity.TOP);
        for (HrCourse k : HrCourse.all(RaceHost.today(), m.store.zones)) {
            ChallengeBook.Rec r = m.store.book.get("hrflow_" + k.id);
            String badge = r == null ? "" : r.badge;
            LinearLayout t = Ui.col(c);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setPadding(8, 12, 8, 12);
            t.setBackground(Ui.round(Ui.PANEL, 16));
            String tier = badge.startsWith("GOLD") ? "GOLD" : badge.startsWith("SILVER") ? "SILVER" : "BRONZE";
            t.addView(new MedalView(c, tier, badge), Ui.lp(110, 110));
            TextView n = Ui.text(c, k.id.equals("daily") ? "Daily course" : k.name, 16, badge.length() > 0 ? Ui.TEXT : Ui.MUTED);
            n.setGravity(Gravity.CENTER);
            t.addView(n);
            TextView bt = Ui.text(c, r == null || !r.hasBest() ? "not tried" : r.bestMetric, 14, Ui.MUTED);
            bt.setGravity(Gravity.CENTER);
            t.addView(bt);
            fr.addView(t, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 6));
        }
        col.addView(fr);
        col.addView(h("Race PRs"));
        LinearLayout prs = Ui.row(c);
        synchronized (m.eng) {
            Bests b = m.store.bests;
            for (double d : Bests.DISTS) {
                boolean known = b.known(d) > 0;
                String src = known ? b.where.get(d) : "predicted";
                TextView t = Ui.text(c, Bests.distName(d) + "\n" + Fmt.dur(b.prFor(d)) + "\n" + src, 17, known ? Ui.TEXT : Ui.MUTED);
                t.setGravity(Gravity.CENTER);
                t.setBackground(Ui.round(Ui.PANEL, 14));
                t.setPadding(6, 10, 6, 10);
                prs.addView(t, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 6));
            }
        }
        col.addView(prs);
        ScrollView sv = new ScrollView(c);
        sv.addView(col);
        return sv;
    }

    /** a medal: tier-coloured disc with a ribbon when earned, a dim outline when not */
    static final class MedalView extends View {
        final int color; final boolean earned, run;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        MedalView(Context c, String tier, String badge) { this(c, tier, badge, false); }
        /** run = earned in an ordinary run (0.18): the same medal with a small "RUN" tag */
        MedalView(Context c, String tier, String badge, boolean run) {
            super(c);
            color = Ui.tierColor(tier); earned = badge != null && badge.length() > 0; this.run = run && earned;
        }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), r = Math.min(w, h) * 0.34f, cx = w / 2, cy = h * 0.58f;
            if (earned) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF1F6FEB);
                cv.drawRect(cx - r * 0.75f, 0, cx - r * 0.15f, cy - r * 0.6f, p);
                p.setColor(0xFFE5484D);
                cv.drawRect(cx + r * 0.15f, 0, cx + r * 0.75f, cy - r * 0.6f, p);
                p.setColor(color);
                cv.drawCircle(cx, cy, r, p);
                p.setColor(0x55000000);
                cv.drawCircle(cx, cy, r * 0.68f, p);
                p.setColor(color);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextSize(r * 0.9f);
                cv.drawText("TR", cx, cy + r * 0.32f, p);
                if (run) {
                    float tw = r * 1.3f, th = r * 0.5f, ty = cy + r * 0.72f;
                    p.setColor(0xFF0B1015);
                    cv.drawRoundRect(new android.graphics.RectF(cx - tw / 2, ty, cx + tw / 2, ty + th), th / 2, th / 2, p);
                    p.setColor(0xFF4CD964);
                    p.setTextSize(th * 0.78f);
                    cv.drawText("RUN", cx, ty + th * 0.76f, p);
                }
            } else {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(2, r * 0.1f));
                p.setColor((color & 0x00FFFFFF) | 0x66000000);
                cv.drawCircle(cx, cy, r, p);
            }
        }
    }

    // ------------------------------------------------------------------ HR Flow

    View hrFlow() {
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.TOP);
        LinearLayout list = Ui.col(c);
        list.addView(h("Courses: stay inside the channel with your heart rate"));
        HrZones zs = m.store.zones;
        TextView zl = Ui.text(c, zs.label() + "   " + zs.ranges(), 17, zs.isDefault() ? Ui.MUTED : Ui.ACCENT);
        zl.setPadding(6, 0, 6, 8);
        list.addView(zl);
        HrCourse sel = null;
        for (final HrCourse k : HrCourse.all(RaceHost.today(), m.store.zones)) {
            if (k.id.equals(m.flowId)) sel = k;
            LinearLayout r = Ui.row(c);
            r.setPadding(16, 12, 16, 12);
            r.setBackground(Ui.pressable(k.id.equals(m.flowId) ? Ui.SEL : Ui.PANEL, Ui.BTN_DOWN));
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { m.flowId = k.id; m.savePrefs(); refresh(); } });
            CourseView cv = new CourseView(c, k);
            r.addView(cv, Ui.lp(200, 70));
            LinearLayout tx = Ui.col(c);
            tx.setPadding(16, 0, 8, 0);
            TextView n = Ui.text(c, k.name, 22, Ui.TEXT);
            n.setTypeface(Ui.MEDIUM);
            tx.addView(n);
            tx.addView(Ui.text(c, Fmt.length(false, k.duration()) + " · " + k.zoneRange() + " · "
                    + (int) Math.round(k.min()) + "-" + (int) Math.round(k.max()) + " bpm", 16, Ui.MUTED));
            r.addView(tx, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1, 0));
            ChallengeBook.Rec rec = m.store.book.get("hrflow_" + k.id);
            TextView best = Ui.text(c, rec == null || !rec.hasBest() ? "" : rec.bestMetric, 15, Ui.MUTED);
            best.setGravity(Gravity.END);
            r.addView(best, Ui.lp(260, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams p = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.setMargins(0, 5, 0, 5);
            list.addView(r, p);
        }
        list.addView(h("Band"));
        LinearLayout lv = Ui.row(c);
        for (final HrCourse.Level l : HrCourse.Level.values()) {
            Button b = Ui.button(c, l.label + "  ±" + l.tol + " bpm", l == m.flowLevel ? Ui.SEL : Ui.BTN, new View.OnClickListener() {
                public void onClick(View v) { m.flowLevel = l; m.savePrefs(); refresh(); }
            });
            lv.addView(b, Ui.lp(0, 84, 1, 6));
        }
        list.addView(lv);
        ScrollView ls = new ScrollView(c);
        ls.addView(list);
        row.addView(ls, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.25f, 8));

        if (sel == null) sel = HrCourse.byId("gentle", 0, m.store.zones);
        final HrCourse chosen = sel;
        LinearLayout d = Ui.col(c);
        d.setBackground(Ui.round(Ui.PANEL, 18));
        d.setPadding(26, 18, 26, 18);
        TextView tt = Ui.text(c, sel.name, 32, Ui.TEXT);
        tt.setTypeface(Ui.BOLD);
        d.addView(tt);
        d.addView(Ui.text(c, sel.blurb, 19, Ui.TEXT));
        CourseView big = new CourseView(c, sel);
        d.addView(big, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 240));
        TextView how = Ui.text(c, "Your heart rate is the glowing dot; keep it between the banks. The heart lags the belt by "
                + "20-40 s, so watch the next 90 s and change speed early: the coaching line tells you which key. "
                + "Combo x1-x5 for unbroken time inside. 3 stars at 80 % inside, 2 at 60 %. The course starts when the belt "
                + "moves and your strap sends a heart rate, and waits whenever the strap goes quiet.", 17, Ui.MUTED);
        how.setPadding(0, 10, 0, 10);
        d.addView(how);
        ChallengeBook.Rec rec = m.store.book.get("hrflow_" + sel.id);
        d.addView(Ui.text(c, rec == null ? "No runs yet." : rec.attempts + " run" + (rec.attempts == 1 ? "" : "s")
                + (rec.hasBest() ? ". Best: " + rec.bestMetric : "") + (rec.badge.length() > 0 ? ". Medal: " + rec.badge : ""), 17, Ui.MUTED));
        d.addView(new View(c), Ui.lp(1, 0, 1, 0));
        Button go = Ui.button(c, "Start course", 0xFF7A1F4E, new View.OnClickListener() {
            public void onClick(View v) { m.startFlow(HrCourse.byId(chosen.id, RaceHost.today(), m.store.zones)); }
        });
        go.setTextSize(28);
        go.setTypeface(Ui.BOLD);
        d.addView(go, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 112));
        row.addView(d, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1, 8));
        return row;
    }

    /** a course's heart-rate curve with the zone colours */
    static final class CourseView extends View {
        final HrCourse k;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        CourseView(Context c, HrCourse k) { super(c); this.k = k; }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            double lo = k.min() - 6, hi = k.max() + 6, D = k.duration();
            p.setColor(0xFF0E1621);
            cv.drawRect(0, 0, w, h, p);
            p.setStrokeWidth(Math.max(3, h / 40));
            float lx = 0, ly = 0;
            for (int i = 0; i <= 120; i++) {
                double t = D * i / 120, b = k.target(t);
                float x = (float) (t / D * w), y = (float) ((hi - b) / (hi - lo) * h);
                if (i > 0) {
                    p.setColor(HrFlowView.ZONE_COL[k.zones.zone(b)]);
                    cv.drawLine(lx, ly, x, y, p);
                }
                lx = x; ly = y;
            }
        }
    }
}