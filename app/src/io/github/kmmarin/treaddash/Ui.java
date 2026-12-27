package io.github.kmmarin.treaddash;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small helpers for the code-built dark UI. */
final class Ui {
    private Ui() {}

    static final int BG = 0xFF000000, PANEL = 0xFF141618, PANEL2 = 0xFF1E2124, BTN = 0xFF2A2E33, BTN_DOWN = 0xFF3C424A,
            TEXT = 0xFFF2F2F2, MUTED = 0xFF9AA0A6, ACCENT = 0xFF4FC3F7, ACCENT_DARK = 0xFF0D3B52;

    static final Typeface BOLD = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);

    static GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }

    static StateListDrawable pressable(int color, int down) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(down, 14));
        s.addState(new int[]{}, round(color, 14));
        return s;
    }

    static Button button(Context c, String text, View.OnClickListener l) {
        return button(c, text, BTN, l);
    }

    static Button button(Context c, String text, int color, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(TEXT);
        b.setTextSize(24);
        b.setTypeface(MEDIUM);
        b.setBackground(pressable(color, color == BTN ? BTN_DOWN : lighten(color)));
        b.setPadding(16, 4, 16, 4);
        b.setMinHeight(76);
        b.setMinimumHeight(76);
        b.setMinWidth(76);
        b.setMinimumWidth(76);
        b.setStateListAnimator(null);
        b.setOnClickListener(l);
        return b;
    }

    static int lighten(int c) {
        int r = Math.min(255, ((c >> 16) & 255) + 40), g = Math.min(255, ((c >> 8) & 255) + 40), b = Math.min(255, (c & 255) + 40);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(REGULAR);
        return t;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    static LinearLayout.LayoutParams lp(int w, int h, float weight, int margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.setMargins(margin, margin, margin, margin);
        return p;
    }

    /** largest text size (px) so that s fits in maxW x maxH, capped at maxSize */
    static float fit(Paint p, String s, float maxW, float maxH, float maxSize) {
        float size = Math.min(maxSize, maxH);
        p.setTextSize(size);
        float w = p.measureText(s);
        if (w > maxW && w > 0) size = size * maxW / w;
        return Math.max(8, size);
    }
}
