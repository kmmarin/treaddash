package io.github.kmmarin.treaddash;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.kmmarin.treaddash.core.Display;
import io.github.kmmarin.treaddash.core.Fmt;

/** Settings: max HR, goal distance, and which tiles are shown in what order (big touch buttons). */
final class SettingsScreen {
    private final Main m;
    private LinearLayout list;
    private TextView hrTv, goalTv;
    private TextView[] cutTv;
    private TextView restTv;
    private TextView weightTv, heightTv;
    private io.github.kmmarin.treaddash.core.Profiles.Profile profRef;

    SettingsScreen(Main m) { this.m = m; }

    View build() {
        LinearLayout root = Ui.col(m);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(16, 10, 16, 10);

        LinearLayout top = Ui.row(m);
        TextView t = Ui.text(m, "Tiles & settings", 30, Ui.TEXT);
        t.setTypeface(Ui.BOLD);
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        top.addView(Ui.button(m, "Reset tiles", new View.OnClickListener() {
            public void onClick(View v) {
                for (int i = 0; i < Display.COUNT; i++) { m.order[i] = i; m.shown[i] = Display.DEFAULT_SHOWN[i]; }
                m.savePrefs();
                fillList();
            }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 4));
        top.addView(Ui.button(m, "Done", Ui.ACCENT_DARK, new View.OnClickListener() {
            public void onClick(View v) { m.showDash(); }
        }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 4));
        root.addView(top);

        ScrollView sv = new ScrollView(m);
        LinearLayout body = Ui.col(m);
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // max HR
        LinearLayout hr = Ui.row(m);
        hr.setPadding(0, 16, 0, 8);
        hr.addView(label("Max heart rate"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        hr.addView(step("−5", new Runnable() { public void run() { m.maxHr = Math.max(100, m.maxHr - 5); m.maxHrManual(); } }));
        hr.addView(step("−1", new Runnable() { public void run() { m.maxHr = Math.max(100, m.maxHr - 1); m.maxHrManual(); } }));
        hrTv = value();
        hr.addView(hrTv, Ui.lp(200, ViewGroup.LayoutParams.WRAP_CONTENT));
        hr.addView(step("+1", new Runnable() { public void run() { m.maxHr = Math.min(230, m.maxHr + 1); m.maxHrManual(); } }));
        hr.addView(step("+5", new Runnable() { public void run() { m.maxHr = Math.min(230, m.maxHr + 5); m.maxHrManual(); } }));
        body.addView(hr);
        TextView mh = Ui.text(m, m.maxHrIsAgeEstimate() ? "Max HR in use: " + m.hrMaxUsed() + " (age estimate: 208 − 0.7 × age; set your max above to override)" : "Max HR in use: " + m.hrMaxUsed() + " bpm", 19, Ui.MUTED);
        body.addView(mh);

        // 0.18: birth date + sex of this runner (VO2max est. and its fitness category); stored on the device only
        final io.github.kmmarin.treaddash.core.Profiles.Profile prof = m.profiles == null ? null : m.profiles.active();
        if (prof != null) {
            LinearLayout br = Ui.row(m);
            br.setPadding(0, 16, 0, 8);
            br.addView(label("Born (yyyy-mm-dd)"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            final android.widget.EditText be = new android.widget.EditText(m);
            be.setText(prof.birth);
            be.setHint("1990-01-31");
            be.setTextColor(Ui.TEXT); be.setHintTextColor(Ui.MUTED); be.setTextSize(26);
            be.setSingleLine(true);
            be.setInputType(android.text.InputType.TYPE_CLASS_DATETIME | android.text.InputType.TYPE_DATETIME_VARIATION_DATE);
            br.addView(be, Ui.lp(260, ViewGroup.LayoutParams.WRAP_CONTENT));
            br.addView(Ui.button(m, "Save", new View.OnClickListener() {
                public void onClick(View v) {
                    String s = be.getText().toString().trim();
                    if (s.length() == 0 || io.github.kmmarin.treaddash.core.Vo2.age(s, m.todayStr()) >= 3) { prof.birth = s; m.profiles.save(); }
                    m.showSettings();
                }
            }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76));
            body.addView(br);
            LinearLayout sr = Ui.row(m);
            sr.setPadding(0, 8, 0, 8);
            sr.addView(label("Sex" + (prof.age(m.todayStr()) >= 0 ? " · age " + prof.age(m.todayStr()) : "")), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            String[] sv2 = {"male", "female", ""}, sl = {"Male", "Female", "Not set"};
            for (int i = 0; i < 3; i++) {
                final String val = sv2[i];
                sr.addView(Ui.button(m, sl[i], val.equals(prof.sex) ? 0xFF0D5A7A : Ui.BTN, new View.OnClickListener() {
                    public void onClick(View v) { prof.sex = val; m.profiles.save(); m.showSettings(); }
                }), Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 6));
            }
            body.addView(sr);
            // weight (calories, non-exercise VO2max) and height (BMI for the non-exercise VO2max)
            LinearLayout wr = Ui.row(m);
            wr.setPadding(0, 8, 0, 8);
            wr.addView(label("Weight"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            final TextView wv = value();
            wr.addView(step("−1", new Runnable() { public void run() { prof.weightKg = Math.max(0, Math.round((prof.weightKg == 0 ? 75 : prof.weightKg) * 10 - 10) / 10.0); m.profiles.save(); } }));
            wr.addView(step("−0.1", new Runnable() { public void run() { prof.weightKg = Math.max(0, Math.round((prof.weightKg == 0 ? 75 : prof.weightKg) * 10 - 1) / 10.0); m.profiles.save(); } }));
            wr.addView(wv, Ui.lp(200, ViewGroup.LayoutParams.WRAP_CONTENT));
            wr.addView(step("+0.1", new Runnable() { public void run() { prof.weightKg = Math.min(250, Math.round((prof.weightKg == 0 ? 75 : prof.weightKg) * 10 + 1) / 10.0); m.profiles.save(); } }));
            wr.addView(step("+1", new Runnable() { public void run() { prof.weightKg = Math.min(250, Math.round((prof.weightKg == 0 ? 75 : prof.weightKg) * 10 + 10) / 10.0); m.profiles.save(); } }));
            body.addView(wr);
            LinearLayout hr2 = Ui.row(m);
            hr2.setPadding(0, 8, 0, 8);
            hr2.addView(label("Height"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            final TextView hv = value();
            hr2.addView(step("−5", new Runnable() { public void run() { prof.heightCm = Math.max(0, (prof.heightCm == 0 ? 170 : prof.heightCm) - 5); m.profiles.save(); } }));
            hr2.addView(step("−1", new Runnable() { public void run() { prof.heightCm = Math.max(0, (prof.heightCm == 0 ? 170 : prof.heightCm) - 1); m.profiles.save(); } }));
            hr2.addView(hv, Ui.lp(200, ViewGroup.LayoutParams.WRAP_CONTENT));
            hr2.addView(step("+1", new Runnable() { public void run() { prof.heightCm = Math.min(230, (prof.heightCm == 0 ? 170 : prof.heightCm) + 1); m.profiles.save(); } }));
            hr2.addView(step("+5", new Runnable() { public void run() { prof.heightCm = Math.min(230, (prof.heightCm == 0 ? 170 : prof.heightCm) + 5); m.profiles.save(); } }));
            body.addView(hr2);
            weightTv = wv; heightTv = hv; profRef = prof;
        }

        // goal
        LinearLayout g = Ui.row(m);
        g.setPadding(0, 8, 0, 16);
        g.addView(label("Goal distance"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        g.addView(step("−1", new Runnable() { public void run() { m.goalM = Math.max(0, m.goalM - 1000); } }));
        g.addView(step("−0.5", new Runnable() { public void run() { m.goalM = Math.max(0, m.goalM - 500); } }));
        goalTv = value();
        g.addView(goalTv, Ui.lp(200, ViewGroup.LayoutParams.WRAP_CONTENT));
        g.addView(step("+0.5", new Runnable() { public void run() { m.goalM = Math.min(100000, m.goalM + 500); } }));
        g.addView(step("+1", new Runnable() { public void run() { m.goalM = Math.min(100000, m.goalM + 1000); } }));
        body.addView(g);

        // HR zones: bpm cut-offs (Apple Fitness, default) or % of max HR
        LinearLayout zm = Ui.row(m);
        zm.setPadding(0, 8, 0, 8);
        zm.addView(label("HR zones"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        View mode = Ui.button(m, m.zonePct ? "% of max HR" : "bpm thresholds", Ui.ACCENT_DARK, new View.OnClickListener() {
            public void onClick(View v) { m.zonePct = !m.zonePct; m.zonesEdited(); m.savePrefs(); m.showSettings(); }
        });
        zm.addView(mode, Ui.lp(360, 76, 0, 4));
        body.addView(zm);
        if (!m.zonePct) {
            cutTv = new TextView[4];
            for (int i = 0; i < 4; i++) {
                final int k = i;
                LinearLayout zr = Ui.row(m);
                zr.setPadding(0, 4, 0, 4);
                zr.addView(label("   Zone " + (i + 1) + " up to"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                zr.addView(step("−5", new Runnable() { public void run() { cut(k, -5); } }));
                zr.addView(step("−1", new Runnable() { public void run() { cut(k, -1); } }));
                cutTv[i] = value();
                zr.addView(cutTv[i], Ui.lp(200, ViewGroup.LayoutParams.WRAP_CONTENT));
                zr.addView(step("+1", new Runnable() { public void run() { cut(k, 1); } }));
                zr.addView(step("+5", new Runnable() { public void run() { cut(k, 5); } }));
                body.addView(zr);
            }
            View ap = Ui.button(m, "Apple defaults (134 / 145 / 155 / 166)", new View.OnClickListener() {
                public void onClick(View v) {
                    m.zoneCut = io.github.kmmarin.treaddash.core.Zones.APPLE.clone();
                    m.zonesSource = "apple-default"; m.zonesDate = Main.today();
                    m.savePrefs();
                    refreshValues();
                }
            });
            LinearLayout.LayoutParams alp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 76, 0, 4);
            alp.gravity = Gravity.END;
            body.addView(ap, alp);
        }
        // resting HR (used by the max HR test for heart-rate-reserve zones)
        LinearLayout rr = Ui.row(m);
        rr.setPadding(0, 8, 0, 8);
        rr.addView(label("Resting heart rate"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        rr.addView(step("−5", new Runnable() { public void run() { m.restHr = m.restHr <= 30 ? 0 : m.restHr - 5; } }));
        rr.addView(step("−1", new Runnable() { public void run() { m.restHr = m.restHr <= 30 ? 0 : m.restHr - 1; } }));
        restTv = value();
        rr.addView(restTv, Ui.lp(200, ViewGroup.LayoutParams.WRAP_CONTENT));
        rr.addView(step("+1", new Runnable() { public void run() { m.restHr = m.restHr == 0 ? 60 : Math.min(120, m.restHr + 1); } }));
        rr.addView(step("+5", new Runnable() { public void run() { m.restHr = m.restHr == 0 ? 60 : Math.min(120, m.restHr + 5); } }));
        body.addView(rr);
        java.util.List<String> hist = m.testHistory();
        if (!hist.isEmpty()) {
            StringBuilder hb = new StringBuilder("Max HR tests (date · peak · rest):");
            for (int i = hist.size() - 1; i >= 0 && i >= hist.size() - 8; i--) {
                String[] f = (hist.get(i) + ",,").split(",", -1);
                hb.append("\n   ").append(f[0]).append("  ·  ").append(f[1]).append(" bpm  ·  ").append(f[2].length() > 0 ? f[2] + " bpm" : "--");
            }
            TextView ht = Ui.text(m, hb.toString(), 22, Ui.MUTED);
            ht.setPadding(0, 6, 0, 10);
            body.addView(ht);
        }
        TextView zf = Ui.text(m, "Zones of runner " + m.runnerName() + ", saved in /sdcard/TreadDash/profiles/" + m.pid + "/zones.json" + (io.github.kmmarin.treaddash.core.Profiles.ME.equals(m.pid) ? " and /sdcard/TreadDash/zones.json (shared with TreadRace)" : "") + " (source: " + m.zonesSource + ").", 19, Ui.MUTED);
        zf.setPadding(0, 0, 0, 10);
        body.addView(zf);
        refreshValues();

        TextView h = Ui.text(m, "Tiles — tap to show/hide, arrows to reorder", 22, Ui.MUTED);
        h.setPadding(0, 10, 0, 8);
        body.addView(h);
        LinearLayout tr = Ui.row(m);
        tr.setBackground(Ui.round(Ui.PANEL, 14));
        tr.setPadding(16, 6, 8, 6);
        tr.addView(Ui.text(m, "Show track (bottom-right: Just run / Workout / Race)", 26, Ui.TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        tr.addView(Ui.button(m, m.showTrack ? "Shown" : "Hidden", m.showTrack ? 0xFF1B5E20 : Ui.BTN, new View.OnClickListener() {
            public void onClick(View v) { m.showTrack = !m.showTrack; m.savePrefs(); m.showSettings(); }
        }), Ui.lp(180, 76, 0, 4));
        LinearLayout.LayoutParams tlp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(0, 0, 0, 12);
        body.addView(tr, tlp);
        list = Ui.col(m);
        body.addView(list);
        fillList();
        return root;
    }

    private TextView label(String s) {
        TextView t = Ui.text(m, s, 26, Ui.TEXT);
        t.setTypeface(Ui.MEDIUM);
        return t;
    }

    private TextView value() {
        TextView t = Ui.text(m, "", 30, Ui.TEXT);
        t.setTypeface(Ui.BOLD);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private View step(String txt, final Runnable r) {
        View b = Ui.button(m, txt, new View.OnClickListener() {
            public void onClick(View v) { r.run(); m.savePrefs(); refreshValues(); }
        });
        b.setLayoutParams(Ui.lp(110, 76, 0, 4));
        return b;
    }

    private void refreshValues() {
        hrTv.setText(m.maxHr + " bpm");
        goalTv.setText(m.goalM <= 0 ? "off" : Fmt.length(true, m.goalM));
        restTv.setText(m.restHr > 0 ? m.restHr + " bpm" : "unknown");
        if (weightTv != null) weightTv.setText(profRef.weightKg > 0 ? String.format(java.util.Locale.US, "%.1f kg", profRef.weightKg) : "not set");
        if (heightTv != null) heightTv.setText(profRef.heightCm > 0 ? profRef.heightCm + " cm" : "not set");
        if (cutTv != null) for (int i = 0; i < 4; i++) cutTv[i].setText(m.zoneCut[i] + " bpm");
    }

    /** moves cut-off k, kept between its neighbours (strictly increasing) */
    private void cut(int k, int d) {
        int lo = k == 0 ? 60 : m.zoneCut[k - 1] + 1, hi = k == 3 ? 230 : m.zoneCut[k + 1] - 1;
        m.zoneCut[k] = Math.max(lo, Math.min(hi, m.zoneCut[k] + d));
        m.zonesEdited();
    }

    private void fillList() {
        list.removeAllViews();
        for (int k = 0; k < Display.COUNT; k++) {
            final int pos = k;
            final int id = m.order[k];
            LinearLayout r = Ui.row(m);
            r.setBackground(Ui.round(Ui.PANEL, 14));
            r.setPadding(16, 6, 8, 6);
            TextView name = Ui.text(m, Display.NAMES[id], 26, m.shown[id] ? Ui.TEXT : Ui.MUTED);
            r.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            View tg = Ui.button(m, m.shown[id] ? "Shown" : "Hidden", m.shown[id] ? 0xFF1B5E20 : Ui.BTN, new View.OnClickListener() {
                public void onClick(View v) { m.shown[id] = !m.shown[id]; m.savePrefs(); fillList(); }
            });
            r.addView(tg, Ui.lp(180, 76, 0, 4));
            r.addView(Ui.button(m, "▲", new View.OnClickListener() {
                public void onClick(View v) { move(pos, -1); }
            }), Ui.lp(100, 76, 0, 4));
            r.addView(Ui.button(m, "▼", new View.OnClickListener() {
                public void onClick(View v) { move(pos, 1); }
            }), Ui.lp(100, 76, 0, 4));
            LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, 8);
            list.addView(r, lp);
        }
    }

    private void move(int pos, int d) {
        int q = pos + d;
        if (q < 0 || q >= Display.COUNT) return;
        int t = m.order[pos]; m.order[pos] = m.order[q]; m.order[q] = t;
        m.savePrefs();
        fillList();
    }
}
