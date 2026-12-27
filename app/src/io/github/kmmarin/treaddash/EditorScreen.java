package io.github.kmmarin.treaddash;

import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import io.github.kmmarin.treaddash.core.Fmt;
import io.github.kmmarin.treaddash.core.Program;

/** Simple touch editor: name + steps (kind, length m/s, target pace/speed) with -/+ buttons; add/remove steps. */
final class EditorScreen {
    private final Main m;
    private final Program p;
    private final String oldFile;
    private LinearLayout list;
    private EditText name;
    private TextView total;

    EditorScreen(Main m, Program p) { this.m = m; this.p = p; this.oldFile = p.file; }

    View build() {
        LinearLayout root = Ui.col(m);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(16, 10, 16, 10);

        LinearLayout top = Ui.row(m);
        name = new EditText(m);
        name.setText(p.name);
        name.setTextSize(26);
        name.setTextColor(Ui.TEXT);
        name.setHintTextColor(Ui.MUTED);
        name.setHint("Workout name");
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setBackground(Ui.round(Ui.PANEL2, 12));
        name.setPadding(18, 10, 18, 10);
        top.addView(name, new LinearLayout.LayoutParams(0, 76, 1));
        top.addView(Ui.button(m, "Save", 0xFF1B5E20, new View.OnClickListener() {
            public void onClick(View v) { save(); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 4));
        top.addView(Ui.button(m, "Cancel", new View.OnClickListener() {
            public void onClick(View v) { m.showWorkouts(); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 4));
        root.addView(top);

        total = Ui.text(m, "", 20, Ui.MUTED);
        total.setPadding(4, 8, 4, 8);
        root.addView(total);

        ScrollView sv = new ScrollView(m);
        LinearLayout body = Ui.col(m);
        list = Ui.col(m);
        body.addView(list, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(Ui.button(m, "+ Add step", new View.OnClickListener() {
            public void onClick(View v) {
                Program.Step last = p.steps.isEmpty() ? null : p.steps.get(p.steps.size() - 1);
                p.steps.add(last != null ? last.copy() : Program.Step.ofKey(Program.RUN, true, 400, 9));
                fill();
            }
        }), Ui.lp(300, 76, 0, 4));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        fill();
        return root;
    }

    private void save() {
        String n = name.getText().toString().trim();
        if (n.length() == 0) { toast("Give the workout a name"); return; }
        if (p.steps.isEmpty()) { toast("Add at least one step"); return; }
        p.name = n;
        String err = m.saveProgram(p, oldFile);
        if (err != null) { toast(err); return; }
        toast("Saved");
        m.showWorkouts();
    }

    private void toast(String s) { Toast.makeText(m, s, Toast.LENGTH_LONG).show(); }

    private void fill() {
        list.removeAllViews();
        total.setText(p.steps.isEmpty() ? "No steps" : p.summary());
        for (int i = 0; i < p.steps.size(); i++) {
            final Program.Step s = p.steps.get(i);
            final int idx = i;
            LinearLayout r = Ui.row(m);
            r.setBackground(Ui.round(Ui.PANEL, 14));
            r.setPadding(8, 4, 8, 4);
            TextView no = Ui.text(m, String.valueOf(i + 1), 24, Ui.MUTED);
            no.setGravity(Gravity.CENTER);
            r.addView(no, Ui.lp(50, ViewGroup.LayoutParams.WRAP_CONTENT));
            r.addView(Ui.button(m, Program.KIND_NAMES[s.kind], kindColor(s.kind), new View.OnClickListener() {
                public void onClick(View v) { s.kind = (s.kind + 1) % 4; fill(); }
            }), Ui.lp(180, 76, 0, 4));
            // length
            r.addView(small("−", new Runnable() { public void run() { bumpLen(s, -1); } }));
            r.addView(val(Fmt.length(s.byMeters, s.length)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            r.addView(small("+", new Runnable() { public void run() { bumpLen(s, 1); } }));
            r.addView(Ui.button(m, s.byMeters ? "dist" : "time", new View.OnClickListener() {
                public void onClick(View v) { toggleLen(s); fill(); }
            }), Ui.lp(100, 76, 0, 4));
            spacer(r);
            // target
            r.addView(small("−", new Runnable() { public void run() { bumpTarget(s, -1); } }));
            r.addView(val(s.isHr() ? (s.hrZone > 0 ? "Z" + s.hrZone + " " + io.github.kmmarin.treaddash.core.Program.zones.range(s.hrZone) : s.hrLo + "–" + s.hrHi) + " bpm"
                    : s.key > 0 ? s.key + " / " + Fmt.pace(s.targetPace()) : s.byPace ? Fmt.pace(s.target) + "/km" : Fmt.kph(s.target) + " km/h"),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f));
            r.addView(small("+", new Runnable() { public void run() { bumpTarget(s, 1); } }));
            r.addView(Ui.button(m, s.hrZone > 0 ? "zone" : s.isHr() ? "bpm" : s.key > 0 ? "key" : s.byPace ? "pace" : "speed", new View.OnClickListener() {
                public void onClick(View v) { toggleTarget(s); fill(); }
            }), Ui.lp(130, 76, 0, 4));
            spacer(r);
            r.addView(Ui.button(m, "✕", 0xFF5A1E1E, new View.OnClickListener() {
                public void onClick(View v) { p.steps.remove(idx); fill(); }
            }), Ui.lp(76, 76, 0, 4));
            LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, s.isHr() && s.hrZone == 0 ? 0 : 8);
            list.addView(r, lp);
            if (s.isHr() && s.hrZone == 0) {          // custom HR band: low and high bpm
                LinearLayout r2 = Ui.row(m);
                r2.setBackground(Ui.round(Ui.PANEL, 14));
                r2.setPadding(8, 0, 8, 4);
                r2.addView(new View(m), new LinearLayout.LayoutParams(0, 1, 1));
                r2.addView(Ui.text(m, "low", 22, Ui.MUTED));
                r2.addView(small("−", new Runnable() { public void run() { s.hrLo = Math.max(40, s.hrLo - 1); } }));
                r2.addView(val(String.valueOf(s.hrLo)), Ui.lp(110, ViewGroup.LayoutParams.WRAP_CONTENT));
                r2.addView(small("+", new Runnable() { public void run() { s.hrLo = Math.min(s.hrHi - 1, s.hrLo + 1); } }));
                spacer(r2);
                r2.addView(Ui.text(m, "high", 22, Ui.MUTED));
                r2.addView(small("−", new Runnable() { public void run() { s.hrHi = Math.max(s.hrLo + 1, s.hrHi - 1); } }));
                r2.addView(val(String.valueOf(s.hrHi)), Ui.lp(110, ViewGroup.LayoutParams.WRAP_CONTENT));
                r2.addView(small("+", new Runnable() { public void run() { s.hrHi = Math.min(230, s.hrHi + 1); } }));
                r2.addView(new View(m), Ui.lp(92, 1));
                LinearLayout.LayoutParams lp2 = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp2.setMargins(0, 0, 0, 8);
                list.addView(r2, lp2);
            }
        }
    }

    private static int kindColor(int k) {
        return k == Program.WARMUP ? 0xFF0D3B52 : k == Program.RUN ? 0xFF6B3A10 : k == Program.RECOVER ? 0xFF1B4D2A : 0xFF3F2B66;
    }

    private void spacer(LinearLayout r) { r.addView(new View(m), Ui.lp(14, 1)); }

    private TextView val(String s) {
        TextView t = Ui.text(m, s, 28, Ui.TEXT);
        t.setTypeface(Ui.BOLD);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private View small(String txt, final Runnable r) {
        View b = Ui.button(m, txt, new View.OnClickListener() { public void onClick(View v) { r.run(); fill(); } });
        b.setPadding(0, 0, 0, 0);
        b.setLayoutParams(Ui.lp(76, 76, 0, 4));
        return b;
    }

    private static void bumpLen(Program.Step s, int d) {
        if (s.byMeters) {
            double st = s.length < 1000 || (d < 0 && s.length <= 1000) ? 50 : 250;
            s.length = Math.max(50, Math.min(50000, s.length + d * st));
        } else {
            double st = s.length < 120 || (d < 0 && s.length <= 120) ? 15 : 30;
            s.length = Math.max(15, Math.min(4 * 3600, s.length + d * st));
        }
    }

    private static void bumpTarget(Program.Step s, int d) {
        if (s.hrZone > 0) s.hrZone = Math.max(1, Math.min(5, s.hrZone + d));
        else if (s.isHr()) {                      // shift the custom band
            if (s.hrLo + d >= 40 && s.hrHi + d <= 230) { s.hrLo += d; s.hrHi += d; }
        } else if (s.key > 0) { s.key = Math.max(1, Math.min(12, s.key + d)); s.target = Program.keyKph(s.key); }
        else if (s.byPace) s.target = Math.max(150, Math.min(1200, Math.round(s.target) - d * 5));   // + = faster
        else s.target = Math.max(1, Math.min(22, Math.round((s.target + d * 0.1) * 10) / 10.0));
    }

    private static void toggleLen(Program.Step s) {
        double v = s.estKph() / 3.6;
        if (v <= 0) v = 2.5;
        if (s.byMeters) { s.length = Math.max(15, Math.round(s.length / v / 15) * 15); s.byMeters = false; }
        else { s.length = Math.max(50, Math.round(s.length * v / 50) * 50); s.byMeters = true; }
    }

    /** key -> pace -> speed -> HR zone -> HR bpm band -> key */
    private static void toggleTarget(Program.Step s) {
        if (s.hrZone > 0) {                       // zone -> custom band (same bpm)
            int[] b = s.band();
            s.hrLo = Math.max(40, b[0] == 0 ? b[1] - 10 : b[0]); s.hrHi = Math.min(230, b[1] >= 250 ? b[0] + 10 : b[1]);
            s.hrZone = 0;
        } else if (s.isHr()) {                    // custom band -> key 6
            s.hrLo = 0; s.hrHi = 0; s.key = 6; s.byPace = false; s.target = Program.keyKph(6);
        } else if (!s.byPace && s.key == 0) {     // speed -> HR zone 2
            s.hrZone = 2; s.key = 0;
        } else if (s.key > 0) { s.target = Math.round(3600.0 / Program.keyKph(s.key)); s.key = 0; s.byPace = true; }
        else if (s.byPace) { s.target = Math.round(3600.0 / s.target * 10) / 10.0; s.byPace = false; }
        else { s.key = Math.max(1, Math.min(12, (int) Math.round(s.target / Program.MPH))); s.target = Program.keyKph(s.key); }
    }
}
