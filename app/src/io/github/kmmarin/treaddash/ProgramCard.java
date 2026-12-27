package io.github.kmmarin.treaddash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import io.github.kmmarin.treaddash.core.Display;

/** The programmed-workout card: current step big, progress bar, speed vs target, next step; summary at the end. */
final class ProgramCard extends View {
    private Display.Card k;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    ProgramCard(Context c) { super(c); }

    void set(Display.Card card) { k = card; invalidate(); }

    private float text(Canvas c, String s, float x, float y, float maxW, float maxH, int color, android.graphics.Typeface tf) {
        p.setTypeface(tf);
        p.setColor(color);
        float size = Ui.fit(p, s, maxW, maxH, 400);
        p.setTextSize(size);
        c.drawText(s, x, y + (maxH + size * 0.72f) / 2f, p);
        return p.measureText(s);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        p.setColor(Ui.PANEL);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, 16, 16, p);
        if (k == null) return;
        float pad = Math.max(12, Math.min(w, h) * 0.05f);
        float aw = w - 2 * pad, ah = h - 2 * pad;
        float y = pad;

        if (k.done) {
            float th = Math.min(ah * 0.14f, 44);
            text(c, "Workout complete · " + k.title, pad, y, aw, th, Display.GREEN, Ui.BOLD);
            y += th * 1.25f;
            p.setTypeface(Ui.MEDIUM);
            int n = k.summary.size();
            // choose a font size so all lines fit in columns
            float size = Math.min(34, ah * 0.12f);
            for (; size > 12; size -= 1) {
                p.setTextSize(size);
                float lineH = size * 1.28f;
                int rows = Math.max(1, (int) ((h - pad - y) / lineH));
                float colW = 0;
                for (String s : k.summary) colW = Math.max(colW, p.measureText(s));
                colW += size * 1.2f;
                int cols = Math.max(1, (int) ((aw + size * 1.2f) / colW));
                if (rows * cols >= n) break;
            }
            p.setTextSize(size);
            float lineH = size * 1.28f;
            int rows = Math.max(1, (int) ((h - pad - y) / lineH));
            float colW = 0;
            for (String s : k.summary) colW = Math.max(colW, p.measureText(s));
            colW += size * 1.2f;
            int cols = (n + rows - 1) / rows;
            rows = (n + cols - 1) / cols;           // balance the columns
            for (int i = 0; i < n; i++) {
                int col = i / rows, row = i % rows;
                p.setColor(k.summaryColors.get(i));
                c.drawText(k.summary.get(i), pad + col * colW, y + lineH * (row + 1) - size * 0.25f, p);
            }
            return;
        }

        if (k.isTest) {                        // max HR test: big peak box on the right
            float bw = Math.min(aw * 0.27f, 420);
            float bx = w - pad - bw;
            p.setColor(Ui.PANEL2);
            r.set(bx, pad, w - pad, h - pad);
            c.drawRoundRect(r, 14, 14, p);
            float ip = Math.max(8, bw * 0.06f), iw = bw - 2 * ip;
            text(c, "PEAK HR", bx + ip, pad + ip * 0.5f, iw, ah * 0.12f, Display.GREY, Ui.MEDIUM);
            text(c, k.peak > 0 ? String.valueOf(k.peak) : "--", bx + ip, pad + ah * 0.17f, iw, ah * 0.42f, k.peak > 0 ? Display.RED : Display.DIM, Ui.BOLD);
            text(c, k.peakSub, bx + ip, pad + ah * 0.62f, iw, ah * 0.11f, Display.GREY, Ui.REGULAR);
            text(c, k.curHr > 0 ? "now " + k.curHr + " bpm" : "no HR", bx + ip, pad + ah * 0.78f, iw, ah * 0.17f,
                    k.curHr > 0 ? Display.WHITE : Display.ORANGE, Ui.BOLD);
            aw -= bw + pad;
            w = bx;      // the step text uses the left part
        }
        float h1 = ah * 0.13f, h2 = ah * 0.26f, h3 = ah * 0.22f, h4 = ah * 0.17f, h5 = ah * 0.13f, gap = ah * 0.0225f;
        text(c, k.stepNo + " · " + k.title, pad, y, aw, h1, Display.GREY, Ui.MEDIUM);
        y += h1 + gap;
        // kind colour bar + step description
        p.setColor(k.kindColor);
        r.set(pad, y + h2 * 0.08f, pad + 10, y + h2 * 0.92f);
        c.drawRoundRect(r, 5, 5, p);
        text(c, k.main, pad + 26, y, aw - 26, h2, Display.WHITE, Ui.BOLD);
        y += h2 + gap;
        if (k.isWaiting) {
            text(c, k.waiting, pad, y, aw, h3, Display.ORANGE, Ui.BOLD);
        } else {
            // progress bar with the "left" text to its right
            p.setTypeface(Ui.BOLD);
            float ls = Ui.fit(p, "8.88 km left", aw * 0.4f, h3, 400);
            p.setTextSize(ls);
            float lw = p.measureText(k.left);
            float barW = aw - lw - pad;
            r.set(pad, y + h3 * 0.2f, pad + barW, y + h3 * 0.8f);
            p.setColor(Ui.PANEL2);
            c.drawRoundRect(r, h3 * 0.3f, h3 * 0.3f, p);
            r.right = pad + (float) Math.max(h3 * 0.6f, barW * k.progress);
            p.setColor(k.kindColor);
            c.drawRoundRect(r, h3 * 0.3f, h3 * 0.3f, p);
            p.setColor(Display.WHITE);
            c.drawText(k.left, w - pad - lw, y + (h3 + ls * 0.72f) / 2f, p);
        }
        y += h3 + gap;
        text(c, k.delta, pad, y, aw, h4, k.deltaColor, Ui.BOLD);
        y += h4 + gap;
        text(c, k.next, pad, y, aw, h5, Display.GREY, Ui.MEDIUM);
    }
}
