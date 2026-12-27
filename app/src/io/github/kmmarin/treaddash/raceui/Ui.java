package io.github.kmmarin.treaddash.raceui;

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

    static final int BG = 0xFF070A0E, PANEL = 0xFF10151B, PANEL2 = 0xFF18202A, BTN = 0xFF222C38, BTN_DOWN = 0xFF33414F,
            TEXT = 0xFFF2F4F7, MUTED = 0xFF8C99A6, ACCENT = 0xFF29E6FF, SEL = 0xFF0E4A5C;
    static final int BRONZE = 0xFFCD7F32, SILVER = 0xFFC0C8D0, GOLD = 0xFFFFC83D, PLATINUM = 0xFF9BE7FF;

    static final Typeface BOLD = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    static final Typeface MONO = Typeface.create("sans-serif-condensed", Typeface.NORMAL);

    static int tierColor(String tier) {
        if ("SILVER".equals(tier)) return SILVER;
        if ("GOLD".equals(tier)) return GOLD;
        if ("PLATINUM".equals(tier)) return PLATINUM;
        return BRONZE;
    }

    static int ratingColor(String r) {
        if ("Achievable".equals(r)) return 0xFF4CD964;
        if ("Stretch".equals(r)) return 0xFFFFC107;
        return 0xFFFF5A8A;
    }

    static GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }

    static GradientDrawable outline(int fill, int stroke, float r) {
        GradientDrawable g = round(fill, r);
        g.setStroke(3, stroke);
        return g;
    }

    static StateListDrawable pressable(int color, int down) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(down, 14));
        s.addState(new int[]{}, round(color, 14));
        return s;
    }

    static Button button(Context c, String text, View.OnClickListener l) { return button(c, text, BTN, l); }

    static Button button(Context c, String text, int color, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(TEXT);
        b.setTextSize(22);
        b.setTypeface(MEDIUM);
        b.setBackground(pressable(color, color == BTN ? BTN_DOWN : lighten(color)));
        b.setPadding(18, 4, 18, 4);
        b.setMinHeight(72);
        b.setMinimumHeight(72);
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
