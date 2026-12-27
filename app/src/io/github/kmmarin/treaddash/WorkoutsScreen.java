package io.github.kmmarin.treaddash;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;

import io.github.kmmarin.treaddash.core.Program;

/** List of programmed workouts (built-in + /sdcard/TreadDash/workouts/*.json): start, edit, delete, new. */
final class WorkoutsScreen {
    private final Main m;

    WorkoutsScreen(Main m) { this.m = m; }

    View build() {
        LinearLayout root = Ui.col(m);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(16, 10, 16, 10);

        LinearLayout top = Ui.row(m);
        TextView t = Ui.text(m, "Workouts", 30, Ui.TEXT);
        t.setTypeface(Ui.BOLD);
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        top.addView(Ui.button(m, "+ New", new View.OnClickListener() {
            public void onClick(View v) {
                Program p = new Program("My workout");
                p.add(Program.WARMUP, false, 300, false, 9.0);
                p.add(Program.RUN, true, 1000, true, 300);
                p.add(Program.COOLDOWN, false, 300, false, 8.0);
                m.showEditor(p);
            }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 4));
        top.addView(Ui.button(m, "Back", Ui.ACCENT_DARK, new View.OnClickListener() {
            public void onClick(View v) { m.showDash(); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 4));
        root.addView(top);

        ScrollView sv = new ScrollView(m);
        LinearLayout body = Ui.col(m);
        body.setPadding(0, 10, 0, 10);
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        Program active;
        synchronized (m.eng) { active = m.eng.runner == null ? null : m.eng.runner.program; }
        if (active != null) {
            LinearLayout r = Ui.row(m);
            r.setBackground(Ui.round(0xFF143D22, 14));
            r.setPadding(18, 8, 8, 8);
            TextView n = Ui.text(m, "Running: " + active.name, 24, Ui.TEXT);
            r.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            r.addView(Ui.button(m, "Stop", 0xFF5A1E1E, new View.OnClickListener() {
                public void onClick(View v) {
                    io.github.kmmarin.treaddash.core.MaxHrTest t;
                    synchronized (m.eng) { t = m.eng.test; if (t != null) t.stop(); }
                    m.eng.setProgram(null);
                    if (t != null && t != m.shownTest) m.showMaxResult(t); else m.showWorkouts();
                }
            }), Ui.lp(150, 76, 0, 4));
            body.addView(r, margin());
        }

        for (final Program p : m.programs) {
            LinearLayout r = Ui.row(m);
            r.setBackground(Ui.round(Ui.PANEL, 14));
            r.setPadding(18, 8, 8, 8);
            LinearLayout txt = Ui.col(m);
            TextView n = Ui.text(m, p.name, 26, p.error == null ? Ui.TEXT : 0xFFFF5252);
            n.setTypeface(Ui.MEDIUM);
            txt.addView(n);
            String sub = p.error != null ? "Error: " + p.error
                    : p.summary() + (p.file == null ? " · built-in" : " · " + new File(p.file).getName());
            txt.addView(Ui.text(m, sub, 19, p.error == null ? Ui.MUTED : 0xFFFF8A80));
            r.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (p.error == null) {
                r.addView(Ui.button(m, "Start", 0xFF1B5E20, new View.OnClickListener() {
                    public void onClick(View v) {
                        if (p.maxTest) { m.showMaxTestIntro(p); return; }   // safety note first
                        m.eng.setProgram(p.copy()); m.setTrackMode(io.github.kmmarin.treaddash.core.TrackState.WORKOUT); m.showDash();
                    }
                }), Ui.lp(150, 76, 0, 4));
                r.addView(Ui.button(m, p.file == null ? "Copy" : "Edit", new View.OnClickListener() {
                    public void onClick(View v) {
                        Program c = p.copy();
                        if (p.file == null) { c.name = p.name + " (mine)"; c.file = null; }
                        m.showEditor(c);
                    }
                }), Ui.lp(150, 76, 0, 4));
            }
            if (p.file != null) {
                r.addView(Ui.button(m, "Delete", 0xFF5A1E1E, new View.OnClickListener() {
                    public void onClick(View v) { confirmDelete(p); }
                }), Ui.lp(150, 76, 0, 4));
            }
            body.addView(r, margin());
        }
        TextView hint = Ui.text(m, "Add your own as JSON files in /sdcard/TreadDash/workouts/ (see README.md).", 19, Ui.MUTED);
        hint.setPadding(4, 10, 4, 10);
        body.addView(hint);
        return root;
    }

    private LinearLayout.LayoutParams margin() {
        LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, 10);
        return lp;
    }

    private void confirmDelete(final Program p) {
        new AlertDialog.Builder(m, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Delete workout?")
                .setMessage("Delete \"" + p.name + "\" (" + new File(p.file).getName() + ")? This cannot be undone.")
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { new File(p.file).delete(); m.showWorkouts(); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
