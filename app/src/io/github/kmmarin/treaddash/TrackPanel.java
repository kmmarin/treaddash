package io.github.kmmarin.treaddash;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import io.github.kmmarin.treaddash.core.TrackState;

/**
 * Bottom-right track panel: mode chips [Just run] [Workout] [Race] + context buttons on top, the oval (TrackView)
 * below, or the HR Flow channel when a flow course runs. Anchored by TileGrid (not draggable).
 */
final class TrackPanel extends LinearLayout {
    private final Main m;
    final TrackView track;
    /** 0.18: HR strip on top (live HR over the zone bands, or the HR Flow course channel), the oval below */
    final HrStripView hrStrip;
    private final FrameLayout content, strip;
    private final LinearLayout stack;
    static final float STRIP = 0.28f;
    private final Button[] chips = new Button[5];
    private final Button act1, act2;
    /** 0.18: Pick race / Pick workout as a big button in the oval's infield (nothing running) */
    private final Button bigAct;
    private final FrameLayout trackFrame;
    private View flow;
    private String mode = "";
    private String actKey = "-";
    static final String[] MODES = {TrackState.RUN, TrackState.WORKOUT, TrackState.RACE, TrackState.FLOW, TrackState.SPLITS};
    static final String[] LABELS = {"Just run", "Workout", "Race", "HR Flow", "Splits"};

    TrackPanel(Main m) {
        super(m);
        this.m = m;
        // 0.12: a narrow column of compact chips + action buttons on the left, the track fills the rest
        setOrientation(HORIZONTAL);
        setBackground(Ui.round(Ui.PANEL, 16));
        setPadding(6, 6, 6, 6);
        // 0.18: easy to hit while running: the mode chips share the column height evenly (tall, 16 px apart), then a
        // divider, the context action, and Stop last with the biggest gap above it
        LinearLayout col = Ui.col(m);
        for (int i = 0; i < 5; i++) {
            final String md = MODES[i];
            final int idx = i;
            chips[i] = compact(Ui.button(m, LABELS[i], new OnClickListener() { public void onClick(View v) { pickMode(idx, md); } }));
            chips[i].setTextSize(16);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
            lp.topMargin = i == 0 ? 0 : 8; lp.bottomMargin = 8;
            col.addView(chips[i], lp);
        }
        View div = new View(m);
        div.setBackgroundColor(0xFF2A3440);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2);
        dl.topMargin = 10; dl.bottomMargin = 14;
        col.addView(div, dl);
        act1 = compact(Ui.button(m, "", null));
        act2 = compact(Ui.button(m, "", 0xFF5A1E1E, null));
        act1.setTextSize(16); act2.setTextSize(16);
        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 58);
        LinearLayout.LayoutParams a2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 58);
        a2.topMargin = 24;
        col.addView(act1, a1);
        col.addView(act2, a2);
        addView(col, new LayoutParams(150, ViewGroup.LayoutParams.MATCH_PARENT));
        content = new FrameLayout(m);
        track = new TrackView(m);
        stack = Ui.col(m);
        strip = new FrameLayout(m);
        hrStrip = new HrStripView(m);
        strip.addView(hrStrip, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, STRIP);
        sl.bottomMargin = 6;
        stack.addView(strip, sl);
        trackFrame = new FrameLayout(m);
        trackFrame.addView(track, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        bigAct = Ui.button(m, "", 0xFF0D5A7A, null);
        bigAct.setTextSize(22);
        bigAct.setTypeface(Ui.BOLD);
        bigAct.setVisibility(GONE);
        trackFrame.addView(bigAct, new FrameLayout.LayoutParams(280, 84, android.view.Gravity.CENTER));
        trackFrame.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int tp, int r, int b, int ol, int ot, int or, int ob) {
                int w = Math.max(200, Math.round((r - l) * 0.4f)), h = Math.max(70, Math.min(90, Math.round((b - tp) * 0.24f)));
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bigAct.getLayoutParams();
                if (lp.width != w || lp.height != h) { lp.width = w; lp.height = h; bigAct.post(new Runnable() { public void run() { bigAct.requestLayout(); } }); }
            }
        });
        stack.addView(trackFrame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1 - STRIP));
        content.addView(stack, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LayoutParams cl = new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        cl.leftMargin = 6;
        addView(content, cl);
    }

    private long armedAt;
    private int armedIdx = -1;

    /**
     * a mode chip: while a race / splits / HR Flow session runs, leaving its mode takes a second tap within 3 s (the
     * session keeps running either way; this only stops a stray tap from hiding it)
     */
    private void pickMode(int idx, String md) {
        boolean busy = m.race.racing() && !m.race.raceDone() || m.race.splitting() && !m.race.splitDone() || m.race.flowing() && !m.race.flowDone();
        String sess = m.race.splitting() ? TrackState.SPLITS : m.race.flowing() ? TrackState.FLOW : TrackState.RACE;
        boolean leaving = busy && mode.equals(sess) && !md.equals(sess);
        if (leaving && !(armedIdx == idx && System.currentTimeMillis() - armedAt < 3000)) {
            armedIdx = idx; armedAt = System.currentTimeMillis();
            chips[idx].setText("Tap again");
            final int k = idx;
            chips[idx].postDelayed(new Runnable() { public void run() { chips[k].setText(LABELS[k]); if (armedIdx == k) armedIdx = -1; } }, 3000);
            return;
        }
        armedIdx = -1;
        chips[idx].setText(LABELS[idx]);
        m.setTrackMode(md);
    }

    private static Button compact(Button b) {
        b.setTextSize(12);
        b.setMinHeight(30); b.setMinimumHeight(30);
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setPadding(4, 0, 4, 0);
        b.setSingleLine(true);
        return b;
    }
    /** a = "pickWorkout" | "workout" (skip+stop) | "pickRace" | "race" (full screen+stop) | "flow" (stop) | "" */
    void set(TrackState ts, String md, String actions, View flowView) {
        if (!md.equals(mode)) {
            mode = md;
            for (int i = 0; i < 5; i++) chips[i].setBackground(Ui.pressable(MODES[i].equals(md) ? 0xFF0D5A7A : Ui.BTN, Ui.BTN_DOWN));
        }
        if (!actions.equals(actKey)) {
            actKey = actions;
            act1.setVisibility(GONE); act2.setVisibility(GONE); bigAct.setVisibility(GONE);
            if (actions.equals("pickWorkout")) show(bigAct, "Pick workout", new OnClickListener() { public void onClick(View v) { m.showWorkouts(); } });
            else if (actions.equals("workout")) {
                show(act1, "Skip", new OnClickListener() { public void onClick(View v) { m.doSkip(); } });
                show(act2, "Stop", new OnClickListener() { public void onClick(View v) { m.doStop(); } });
            } else if (actions.equals("workoutDone")) show(act2, "Close", new OnClickListener() { public void onClick(View v) { m.doStop(); } });
            else if (actions.equals("pickRace")) show(bigAct, "Pick race", new OnClickListener() { public void onClick(View v) { m.race.openPicker(); } });
            else if (actions.equals("race")) {
                show(act1, "Full screen", new OnClickListener() { public void onClick(View v) { m.race.openRaceView(); } });
                show(act2, "Stop", new OnClickListener() { public void onClick(View v) { m.race.quitRace(); } });
            } else if (actions.equals("raceDone")) {          // 0.18: queue the next race from the small panel
                show(act1, "Race again", new OnClickListener() { public void onClick(View v) { m.race.raceAgainPublic(); } });
                show(act2, "Close", new OnClickListener() { public void onClick(View v) { m.race.quitRace(); } });
            } else if (actions.equals("pickSplits")) show(bigAct, "Pick splits", new OnClickListener() { public void onClick(View v) { m.race.openSplitPicker(); } });
            else if (actions.equals("split")) {
                show(act1, "Full screen", new OnClickListener() { public void onClick(View v) { m.race.openSplitView(); } });
                show(act2, "Stop", new OnClickListener() { public void onClick(View v) { m.race.quitSplit(); } });
            } else if (actions.equals("splitDone")) {
                show(act1, "Again", new OnClickListener() { public void onClick(View v) { m.race.splitAgain(); } });
                show(act2, "Close", new OnClickListener() { public void onClick(View v) { m.race.quitSplit(); } });
            } else if (actions.equals("flow")) {
                show(act1, "Full screen", new OnClickListener() { public void onClick(View v) { m.race.openFlowView(); } });
                show(act2, "Stop", new OnClickListener() { public void onClick(View v) { m.race.closeFlow(); m.update(); } });
            } else if (actions.equals("flowDone")) {
                show(act1, "Again", new OnClickListener() { public void onClick(View v) { m.race.flowAgainPublic(); } });
                show(act2, "Menu", new OnClickListener() { public void onClick(View v) { m.race.closeFlow(); m.update(); } });
            }
        }
        if (flowView != flow) {
            if (flow != null && flow.getParent() != null) ((ViewGroup) flow.getParent()).removeView(flow);
            flow = flowView;
            boolean inStrip = flow instanceof CompactFlowView;   // a running course: its channel in the strip, the oval stays
            if (flow != null) {
                if (flow.getParent() != null) ((ViewGroup) flow.getParent()).removeView(flow);
                (inStrip ? strip : content).addView(flow, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            hrStrip.setVisibility(inStrip ? GONE : VISIBLE);
            stack.setVisibility(flow == null || inStrip ? VISIBLE : GONE);    // the course picker covers the panel
        }
        track.noInfield = bigAct.getVisibility() == VISIBLE;     // the button says it: no "Tap Pick ..." text under it
        track.set(ts);
        if (flow != null) flow.invalidate();
    }

    private static void show(Button b, String text, OnClickListener l) {
        b.setText(text);
        b.setOnClickListener(l);
        b.setVisibility(VISIBLE);
    }
}
