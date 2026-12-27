package io.github.kmmarin.treaddash;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.kmmarin.treaddash.core.Display;
import io.github.kmmarin.treaddash.core.Fmt;
import io.github.kmmarin.treaddash.core.MaxHrTest;
import io.github.kmmarin.treaddash.core.Program;
import io.github.kmmarin.treaddash.core.Zones;

/** Max HR test: safety note + start options, and the result screen (proposed zones, Apply / Keep). */
final class MaxTestScreen {
    private final Main m;

    MaxTestScreen(Main m) { this.m = m; }

    private LinearLayout frame(String title) {
        LinearLayout root = Ui.col(m);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(24, 14, 24, 14);
        TextView t = Ui.text(m, title, 32, Ui.TEXT);
        t.setTypeface(Ui.BOLD);
        root.addView(t);
        return root;
    }

    private TextView para(String s, float sp, int color) {
        TextView t = Ui.text(m, s, sp, color);
        t.setPadding(0, 8, 0, 8);
        return t;
    }

    private LinearLayout.LayoutParams btnLp() { return Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 84, 0, 6); }

    View intro(final Program p) {
        LinearLayout root = frame(p.name);
        TextView warn = para("⚠  Maximal effort. Only do this test if you are healthy and cleared for hard exercise. "
                + "Stop immediately if you feel dizzy, have chest pain or feel unwell (STOP on the card or the console).", 26, 0xFF000000);
        warn.setTypeface(Ui.BOLD);
        warn.setBackground(Ui.round(Display.ORANGE, 16));
        warn.setPadding(22, 16, 22, 16);
        LinearLayout.LayoutParams wl = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wl.setMargins(0, 12, 0, 12);
        root.addView(warn, wl);
        StringBuilder plan = new StringBuilder("Plan (you set the speed; each step follows the last):\n");
        plan.append("  0–8 min  warm-up at keys 5 → 6 → 7\n");
        Program.Step r0 = p.steps.get(3), r7 = p.steps.get(10);
        plan.append("  8–16 min  ramp: 1 min steps +0.5 km/h, ").append(Fmt.kph(r0.targetKph())).append(" → ")
            .append(Fmt.kph(r7.targetKph())).append(" km/h\n");
        plan.append("  16–18 min  ALL-OUT: fastest you can hold, finish strong\n");
        plan.append("  18–20 min  cool-down at key 4\n");
        plan.append("Peak HR = highest 5 s average (strap glitches ignored). Wear the HR strap.");
        root.addView(para(plan.toString(), 23, Ui.TEXT));
        if (m.restHr > 0) root.addView(para("Resting HR from settings: " + m.restHr + " bpm", 21, Ui.MUTED));
        LinearLayout row = Ui.row(m);
        row.addView(Ui.button(m, "Measure resting HR first (2 min standing)", Ui.ACCENT_DARK, new View.OnClickListener() {
            public void onClick(View v) { m.eng.setProgram(p.copy()); m.eng.startRest(); m.setTrackMode(io.github.kmmarin.treaddash.core.TrackState.WORKOUT); m.showDash(); }
        }), btnLp());
        row.addView(Ui.button(m, "Start test", 0xFF1B5E20, new View.OnClickListener() {
            public void onClick(View v) { m.eng.setProgram(p.copy()); m.setTrackMode(io.github.kmmarin.treaddash.core.TrackState.WORKOUT); m.showDash(); }
        }), btnLp());
        row.addView(Ui.button(m, "Cancel", new View.OnClickListener() {
            public void onClick(View v) { m.showWorkouts(); }
        }), btnLp());
        root.addView(row);
        return root;
    }

    View result(MaxHrTest t) {
        LinearLayout root = frame("Max HR test result" + (t.stopped ? " (stopped early)" : ""));
        ScrollView sv = new ScrollView(m);
        LinearLayout body = Ui.col(m);
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        int peak = t.peak;
        int rest = t.rest > 0 ? t.rest : m.restHr;
        if (t != m.shownTestLogged) { m.shownTestLogged = t; if (peak > 0 && !m.replaying) m.addTestHistory(peak, t.rest); }   // replays are not real tests

        LinearLayout top = Ui.row(m);
        TextView pk = Ui.text(m, peak > 0 ? String.valueOf(peak) : "--", 96, Display.RED);
        pk.setTypeface(Ui.BOLD);
        top.addView(pk);
        LinearLayout pc = Ui.col(m);
        pc.setPadding(24, 0, 0, 0);
        pc.addView(Ui.text(m, "peak HR (bpm)", 26, Ui.MUTED));
        if (peak > 0) pc.addView(Ui.text(m, "reached at " + Fmt.dur(t.peakAtSec) + " · resting HR "
                + (t.rest > 0 ? t.rest + " (measured)" : m.restHr > 0 ? m.restHr + " (settings)" : "unknown"), 24, Ui.TEXT));
        if (t.rejected > 0) pc.addView(Ui.text(m, t.rejected + " strap glitches ignored", 20, Ui.MUTED));
        top.addView(pc);
        body.addView(top);

        if (peak <= 0) {
            body.addView(para("No heart rate was recorded, so there is nothing to apply.", 24, Display.ORANGE));
            body.addView(Ui.button(m, "Close", new View.OnClickListener() {
                public void onClick(View v) { m.eng.setProgram(null); m.showDash(); }
            }), btnLp());
            return root;
        }
        final boolean low = peak < m.maxHr;
        if (low) body.addView(para("Peak " + peak + " is below your max HR setting (" + m.maxHr + "): you may not have reached max. "
                + "Keeping the current zones is suggested.", 24, Display.YELLOW));
        final int[] prop = MaxHrTest.cuts(peak, rest);
        final int restF = rest;
        final int peakF = peak;
        body.addView(para("Proposed zones from max " + peak + (rest > 0 ? " and rest " + rest : "") + " — " + MaxHrTest.method(rest)
                + (rest > 0 ? ": Z2 from 60 %, Z3 70 %, Z4 80 %, Z5 90 % of the reserve" : ": Z2 from 70 %, Z3 78 %, Z4 85 %, Z5 92 % of max"), 21, Ui.MUTED));
        Zones cur = m.zonePct ? Zones.pct(m.maxHr) : Zones.bpm(m.zoneCut);
        Zones nz = Zones.bpm(prop);
        LinearLayout hdr = Ui.row(m);
        hdr.addView(cell("Zone", 22, Ui.MUTED, 2.2f));
        hdr.addView(cell("Current", 22, Ui.MUTED, 1.4f));
        hdr.addView(cell("Proposed", 22, Ui.MUTED, 1.4f));
        body.addView(hdr);
        for (int z = 5; z >= 1; z--) {
            LinearLayout r = Ui.row(m);
            r.addView(cell("Zone " + z + " · " + Zones.NAMES[z], 26, Display.ZONE_COLORS[z], 2.2f));
            r.addView(cell(cur.range(z) + " bpm", 26, Ui.TEXT, 1.4f));
            boolean diff = !cur.range(z).equals(nz.range(z));
            r.addView(cell(nz.range(z) + " bpm", 26, diff ? Display.WHITE : Ui.MUTED, 1.4f));
            r.setPadding(0, 4, 0, 4);
            body.addView(r);
        }
        LinearLayout row = Ui.row(m);
        View apply = Ui.button(m, "Apply zones", low ? Ui.BTN : 0xFF1B5E20, new View.OnClickListener() {
            public void onClick(View v) {
                m.zoneCut = prop.clone();
                m.zonePct = false;
                m.maxHr = peakF;
                if (restF > 0) m.restHr = restF;
                m.zonesSource = "test";
                m.zonesDate = Main.today();
                m.savePrefs();
                m.eng.setProgram(null);
                m.showDash();
            }
        });
        View keep = Ui.button(m, "Keep current", low ? 0xFF1B5E20 : Ui.BTN, new View.OnClickListener() {
            public void onClick(View v) { m.eng.setProgram(null); m.showDash(); }
        });
        if (low) { row.addView(keep, btnLp()); row.addView(apply, btnLp()); }
        else { row.addView(apply, btnLp()); row.addView(keep, btnLp()); }
        body.addView(row);
        body.addView(para("Nothing changes until you tap Apply. Applied zones also set max HR " + peak
                + " and are written to " + m.runnerName() + "'s zones.json.", 19, Ui.MUTED));
        return root;
    }

    private TextView cell(String s, float sp, int color, float w) {
        TextView t = Ui.text(m, s, sp, color);
        t.setTypeface(Ui.MEDIUM);
        t.setGravity(Gravity.START);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w));
        return t;
    }
}
