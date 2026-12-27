package io.github.kmmarin.treaddash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * Lays its children out in a grid filling the space; picks the column count that gives the biggest tiles. The
 * last row is stretched so the grid has no holes.
 * Long-press a tile (500 ms, without moving) to pick it up; drag it over another place and the other tiles shift;
 * release to drop. The new order is reported to the listener.
 */
final class TileGrid extends ViewGroup {
    static final int GAP = io.github.kmmarin.treaddash.core.GridLayout.GAP;
    static final long LONG_PRESS_MS = 500;
    static final float LIFT_SCALE = 1.07f;

    interface Listener {
        void onReorder(List<View> order);              // after a drop (regions may have changed too)
        void onTap(View tile, float x, float y);       // x, y inside the tile
        void onSplits(float main, float track, float[] ipad);   // editor: a divider or the iPad box was moved
    }

    // ---- region layout (full screen): Main / Insights / Behind iPad
    /** tile region per tile id (shared with Main, changed by drags in the editor); null = flat grid */
    int[] region;
    float mainSplit = io.github.kmmarin.treaddash.core.Regions.DEF_MAIN, trackShare = io.github.kmmarin.treaddash.core.Regions.DEF_TRACK;
    float[] ipad = io.github.kmmarin.treaddash.core.Regions.DEF_IPAD.clone();
    private float[] ipadDown;
    private float handleDownX, handleDownY;
    boolean gridPreset;                 // user picked the flat grid even at full width
    boolean editing;
    private io.github.kmmarin.treaddash.core.Regions.Result lastRegions;
    private int divider;                // 0 none, 1 = left (behind/insights), 2 = right (stats/track)
    private int[] regionBackup;
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG), tag = new Paint(Paint.ANTI_ALIAS_FLAG);

    boolean regionMode() { return region != null && !gridPreset && getWidth() >= io.github.kmmarin.treaddash.core.Regions.MIN_REGION_WIDTH; }

    private boolean regionMode(int w) { return region != null && !gridPreset && w >= io.github.kmmarin.treaddash.core.Regions.MIN_REGION_WIDTH; }

    private Listener listener;
    private final int slop;
    private final Paint slotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint slotFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();

    // touch / drag state
    private final List<View> dragOrder = new ArrayList<View>();   // visible children in display order while dragging
    private View pressed, drag;
    private float downX, downY, grabDx, grabDy, lastX, lastY;
    private long downTime;
    private boolean dragging;

    private final Runnable longPress = new Runnable() {
        public void run() { if (pressed != null && !dragging) startDrag(); }
    };

    TileGrid(Context c) {
        super(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setWillNotDraw(false);
        setClipChildren(false);
        slotPaint.setStyle(Paint.Style.STROKE);
        slotPaint.setStrokeWidth(4);
        slotPaint.setColor(Ui.ACCENT);
        slotPaint.setPathEffect(new DashPathEffect(new float[]{18, 10}, 0));
        slotFill.setColor(0x334FC3F7);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(3);
        edge.setColor(0xCCFFD54F);
        edge.setPathEffect(new DashPathEffect(new float[]{16, 10}, 0));
        tag.setTypeface(Ui.BOLD);
        tag.setTextSize(26);
    }

    void setListener(Listener l) { listener = l; }

    boolean isDragging() { return dragging; }

    private static int span(View v) { return v instanceof TileView ? ((TileView) v).span : 1; }

    /** the anchored bottom-right panel (track), not draggable; null = none */
    private View anchor;

    void setAnchor(View v) { anchor = v; }

    /** visible tiles in display order (the anchor is laid out separately) */
    private List<View> visible() {
        if (dragging) return dragOrder;
        List<View> l = new ArrayList<View>();
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v != anchor && v.getVisibility() != GONE) l.add(v);
        }
        return l;
    }

    private boolean anchorOn() { return anchor != null && anchor.getParent() == this && anchor.getVisibility() != GONE; }

    /** the iPad box is stored in SCREEN fractions (where the real iPad sits); this converts it to fractions of
     *  this grid (which starts below the top bar / banner) */
    private float[] gridIpad(int w, int h) {
        int[] loc = new int[2];
        getLocationOnScreen(loc);
        android.graphics.Point real = screen();
        float x0 = (ipad[0] * real.x - loc[0]) / w, x1 = (ipad[1] * real.x - loc[0]) / w;
        float y0 = (ipad[2] * real.y - loc[1]) / h, y1 = (ipad[3] * real.y - loc[1]) / h;
        return new float[]{Math.max(0, x0), Math.min(1, x1), Math.max(0, y0), Math.min(1, y1)};
    }

    private android.graphics.Point screen() {
        android.graphics.Point p = new android.graphics.Point();
        android.view.WindowManager wm = (android.view.WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) wm.getDefaultDisplay().getRealSize(p);
        if (p.x <= 0) { p.x = getWidth(); p.y = getHeight(); }
        return p;
    }

    private static int idOf(View v) { return v instanceof TileView ? ((TileView) v).id : -1; }

    /** rects for vs (same order) + the anchor rect (or null), flat grid or regions */
    private static final class Lay { int[][] tiles; int[] panel; }

    private Lay lay(List<View> vs, int w, int h) {
        Lay out = new Lay();
        int[] spans = new int[vs.size()];
        for (int i = 0; i < spans.length; i++) spans[i] = span(vs.get(i));
        if (!regionMode(w)) {
            lastRegions = null;
            io.github.kmmarin.treaddash.core.GridLayout.Result g = io.github.kmmarin.treaddash.core.GridLayout.layout(spans, anchorOn(), w, h);
            out.tiles = g.tiles; out.panel = g.panel;
            return out;
        }
        int n = io.github.kmmarin.treaddash.core.Display.COUNT;
        int[] order = new int[vs.size()];
        boolean[] shown = new boolean[n];
        int[] sp = new int[n];
        for (int i = 0; i < vs.size(); i++) { int id = idOf(vs.get(i)); order[i] = id; shown[id] = true; sp[id] = spans[i]; }
        io.github.kmmarin.treaddash.core.Regions.Result r = io.github.kmmarin.treaddash.core.Regions.layout(order, shown, region, sp, anchorOn(),
                gridIpad(w, h), mainSplit, trackShare, w, h, editing);
        lastRegions = r;
        out.tiles = new int[vs.size()][];
        for (int i = 0; i < vs.size(); i++) {
            int id = order[i];
            for (int k = 0; k < r.tileIds.length; k++) if (r.tileIds[k] == id) out.tiles[i] = r.tiles[k];
            if (out.tiles[i] == null) out.tiles[i] = new int[]{0, 0, 1, 1};
        }
        out.panel = r.track;
        return out;
    }
    @Override
    protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
        List<View> vs = visible();
        int n = vs.size();
        Lay g = lay(vs, w, h);
        int[][] cs = g.tiles;
        for (int k = 0; k < n; k++) {
            int[] r = cs[k];
            vs.get(k).measure(MeasureSpec.makeMeasureSpec(r[2], MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(r[3], MeasureSpec.EXACTLY));
        }
        if (g.panel != null) anchor.measure(MeasureSpec.makeMeasureSpec(g.panel[2], MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(g.panel[3], MeasureSpec.EXACTLY));
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        List<View> vs = visible();
        int n = vs.size();
        Lay g = lay(vs, w, h);
        int[][] cs = g.tiles;
        if (g.panel != null) {
            int[] pr = g.panel;
            if (pr[2] != anchor.getMeasuredWidth() || pr[3] != anchor.getMeasuredHeight())
                anchor.measure(MeasureSpec.makeMeasureSpec(pr[2], MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(pr[3], MeasureSpec.EXACTLY));
            anchor.layout(pr[0], pr[1], pr[0] + pr[2], pr[1] + pr[3]);
        }
        for (int k = 0; k < n; k++) {
            View v = vs.get(k);
            int[] c = cs[k];
            int ox = v.getLeft(), oy = v.getTop();
            boolean had = v.getRight() > v.getLeft();
            if (c[2] != v.getMeasuredWidth() || c[3] != v.getMeasuredHeight())
                v.measure(MeasureSpec.makeMeasureSpec(c[2], MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(c[3], MeasureSpec.EXACTLY));
            v.layout(c[0], c[1], c[0] + c[2], c[1] + c[3]);
            if (dragging && v != drag && had && (ox != c[0] || oy != c[1])) {
                // slide from where it was to its new cell
                v.animate().cancel();
                v.setTranslationX(v.getTranslationX() + ox - c[0]);
                v.setTranslationY(v.getTranslationY() + oy - c[1]);
                v.animate().translationX(0).translationY(0).setDuration(160).setInterpolator(new DecelerateInterpolator()).start();
            }
        }
        if (dragging && drag != null) followFinger();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (dragging && drag != null) {           // drop target: where the tile lands
            rf.set(drag.getLeft() + 2, drag.getTop() + 2, drag.getRight() - 2, drag.getBottom() - 2);
            c.drawRoundRect(rf, 16, 16, slotFill);
            c.drawRoundRect(rf, 16, 16, slotPaint);
        }
    }

    /** editor: region outlines + labels, the translucent iPad box with its handles, the Main strip dividers */
    @Override
    protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        if (!editing || lastRegions == null) return;
        io.github.kmmarin.treaddash.core.Regions.Result r = lastRegions;
        outline(c, r.regionRect[io.github.kmmarin.treaddash.core.Regions.MAIN], "Main");
        for (int[] b : r.insightBands) outline(c, b, "Insights");
        // the iPad box
        int[] a = r.ipad;
        tag.setColor(0xA0000000);
        rf.set(a[0], a[1], a[0] + a[2], a[1] + a[3]);
        c.drawRoundRect(rf, 22, 22, tag);
        edge.setColor(0xFFB0BEC5);
        c.drawRoundRect(rf, 22, 22, edge);
        edge.setColor(0xCCFFD54F);
        tag.setColor(0xFFE0E0E0);
        tag.setTextSize(40);
        String s1 = "iPad (Behind)";
        c.drawText(s1, a[0] + a[2] / 2f - tag.measureText(s1) / 2, a[1] + a[3] / 2f - 30, tag);
        tag.setTextSize(24);
        String s2 = "Drag the box to cover what your iPad hides";
        c.drawText(s2, a[0] + a[2] / 2f - tag.measureText(s2) / 2, a[1] + a[3] / 2f + 6, tag);
        tag.setTextSize(26);
        for (int k = 10; k <= 14; k++) { float[] hp = handlePos(k); drawHandle(c, hp[0], hp[1], k == 14 ? "✥ move" : k <= 11 ? "⇔" : "⇕"); }
        if (r.dividerMainY > 0) drawHandle(c, r.mainStrip[0] + r.mainStrip[2] / 2f, r.dividerMainY, "⇕ drag");
        if (r.dividerTrackY > 0) drawHandle(c, r.mainStrip[0] + r.mainStrip[2] / 2f, r.dividerTrackY, "⇕ drag");
    }

    private void outline(Canvas c, int[] a, String label) {
        if (a == null || a[2] <= 0 || a[3] <= 0) return;
        rf.set(a[0] + 2, a[1] + 2, a[0] + a[2] - 2, a[1] + a[3] - 2);
        c.drawRoundRect(rf, 18, 18, edge);
        tag.setTextSize(26);
        float tw = tag.measureText(label);
        tag.setColor(0xE6FFD54F);
        rf.set(a[0] + 10, a[1] + 8, a[0] + 30 + tw, a[1] + 46);
        c.drawRoundRect(rf, 10, 10, tag);
        tag.setColor(0xFF000000);
        c.drawText(label, a[0] + 20, a[1] + 37, tag);
    }

    /** iPad box handles: 10 left, 11 right, 12 top, 13 bottom edge, 14 move (centre-low) */
    private float[] handlePos(int k) {
        int[] a = lastRegions.ipad;
        float cx = a[0] + a[2] / 2f, cy = a[1] + a[3] / 2f;
        switch (k) {
            case 10: return new float[]{a[0] + 50, cy};
            case 11: return new float[]{a[0] + a[2] - 50, cy};
            case 12: return new float[]{cx, a[1] + 30};
            case 13: return new float[]{cx, a[1] + a[3] - 30};
            default: return new float[]{cx, cy + 70};
        }
    }

    private void drawHandle(Canvas c, float x, float y, String s) {
        tag.setTextSize(26);
        float tw = tag.measureText(s);
        float hw = Math.max(50, tw / 2 + 18);
        tag.setColor(0xF0FFD54F);
        rf.set(x - hw, y - 18, x + hw, y + 18);
        c.drawRoundRect(rf, 18, 18, tag);
        tag.setColor(0xFF000000);
        c.drawText(s, x - tw / 2, y + 9, tag);
    }

    /** handle under (x, y): 1 Main stats divider, 2 track divider, 10..14 iPad box, 0 none */
    private int dividerAt(float x, float y) {
        if (!editing || lastRegions == null) return 0;
        io.github.kmmarin.treaddash.core.Regions.Result r = lastRegions;
        for (int k = 14; k >= 10; k--) { float[] hp = handlePos(k); if (Math.abs(x - hp[0]) < 70 && Math.abs(y - hp[1]) < 34) return k; }
        boolean inMain = x >= r.mainStrip[0] && x < r.mainStrip[0] + r.mainStrip[2];
        if (inMain && r.dividerMainY > 0 && Math.abs(y - r.dividerMainY) < 30) return 1;
        if (inMain && r.dividerTrackY > 0 && Math.abs(y - r.dividerTrackY) < 30) return 2;
        return 0;
    }
    private View childAt(float x, float y) {
        List<View> vs = visible();
        for (View v : vs) {
            if (v == drag) continue;
            if (x >= v.getLeft() && x < v.getRight() && y >= v.getTop() && y < v.getBottom()) return v;
        }
        return null;
    }

    /** drop target while dragging: the finger must be over the middle of another tile (no flip-flopping
     *  between tiles of different widths) */
    private View targetAt(float x, float y) {
        View v = childAt(x, y);
        if (v == null) return null;
        float mx = v.getWidth() * 0.2f, my = v.getHeight() * 0.2f;
        return x >= v.getLeft() + mx && x < v.getRight() - mx && y >= v.getTop() + my && y < v.getBottom() - my ? v : null;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) { return dragging; }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                divider = dividerAt(x, y);
                if (divider != 0) {
                    ipadDown = ipad.clone(); handleDownX = x; handleDownY = y;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                pressed = childAt(x, y);
                if (pressed == null) return false;
                downX = x; downY = y; lastX = x; lastY = y;
                downTime = e.getEventTime();
                removeCallbacks(longPress);
                postDelayed(longPress, LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (divider != 0) {
                    float W = Math.max(1, getWidth()), H = Math.max(1, getHeight());
                    android.graphics.Point sc = screen();          // the iPad box moves in screen fractions
                    float SW = Math.max(1, sc.x), SH = Math.max(1, sc.y);
                    if (divider == 1) mainSplit = io.github.kmmarin.treaddash.core.Regions.clampSplit(y / H, mainSplit);
                    else if (divider == 2) trackShare = io.github.kmmarin.treaddash.core.Regions.clampSplit(1 - y / H, trackShare);
                    else {
                        float dx = (x - handleDownX) / SW, dy = (y - handleDownY) / SH;
                        float[] n = ipadDown.clone();
                        if (divider == 10) n[0] += dx; else if (divider == 11) n[1] += dx;
                        else if (divider == 12) n[2] += dy; else if (divider == 13) n[3] += dy;
                        else {      // move, keeping the size
                            float bw = n[1] - n[0], bh = n[3] - n[2];
                            n[0] = Math.max(0, Math.min(1 - bw, n[0] + dx)); n[1] = n[0] + bw;
                            n[2] = Math.max(0, Math.min(1 - bh, n[2] + dy)); n[3] = n[2] + bh;
                        }
                        ipad = io.github.kmmarin.treaddash.core.Regions.clampIpad(n);
                    }
                    requestLayout();
                    invalidate();
                    return true;
                }
                lastX = x; lastY = y;
                if (!dragging) {
                    if (pressed == null) return false;
                    float dx = x - downX, dy = y - downY;
                    boolean still = dx * dx + dy * dy <= (float) slop * slop;
                    if (still && e.getEventTime() - downTime >= LONG_PRESS_MS) startDrag();   // handler late
                    else if (!still) { removeCallbacks(longPress); pressed = null; }
                    if (!dragging) return true;
                }
                followFinger();
                View over = targetAt(x, y);
                if (over != null) {
                    int from = dragOrder.indexOf(drag), to = dragOrder.indexOf(over);
                    boolean regionChange = lastRegions != null && region[idOf(over)] != region[idOf(drag)];
                    if (from >= 0 && to >= 0 && (from != to || regionChange)) {
                        if (lastRegions != null) region[idOf(drag)] = region[idOf(over)];
                        dragOrder.remove(from);
                        dragOrder.add(to, drag);
                        requestLayout();
                        invalidate();
                    }
                } else if (lastRegions != null && childAt(x, y) == null) {
                    // empty part of a region: move the tile to the end of that region
                    int k = io.github.kmmarin.treaddash.core.Regions.regionAt(lastRegions, x, y);
                    if (k >= 0 && k != region[idOf(drag)]) {
                        region[idOf(drag)] = k;
                        dragOrder.remove(drag);
                        int at = dragOrder.size();
                        for (int i = dragOrder.size() - 1; i >= 0; i--) if (region[idOf(dragOrder.get(i))] == k) { at = i + 1; break; }
                        dragOrder.add(at, drag);
                        requestLayout();
                        invalidate();
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (divider != 0) { divider = 0; if (listener != null) listener.onSplits(mainSplit, trackShare, ipad.clone()); return true; }
                removeCallbacks(longPress);
                if (!dragging && pressed != null && e.getActionMasked() == MotionEvent.ACTION_UP
                        && e.getEventTime() - downTime < LONG_PRESS_MS && listener != null)
                    listener.onTap(pressed, x - pressed.getLeft(), y - pressed.getTop());
                pressed = null;
                if (dragging) drop(e.getActionMasked() == MotionEvent.ACTION_UP);
                return true;
            default:
                return true;
        }
    }

    private void startDrag() {
        if (pressed == null) return;
        drag = pressed;
        dragOrder.clear();
        dragOrder.addAll(visible());
        regionBackup = region == null ? null : region.clone();
        dragging = true;
        grabDx = downX - drag.getLeft();
        grabDy = downY - drag.getTop();
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (drag instanceof TileView) ((TileView) drag).setLifted(true);
        drag.animate().cancel();
        drag.setTranslationZ(24);
        drag.animate().scaleX(LIFT_SCALE).scaleY(LIFT_SCALE).setDuration(120).start();
        followFinger();
        invalidate();
    }

    /** keeps the lifted tile under the finger (it may have a new cell after a reorder) */
    private void followFinger() {
        if (drag == null) return;
        float tx = lastX - grabDx - drag.getLeft(), ty = lastY - grabDy - drag.getTop();
        // stay inside the grid (roughly)
        float minX = -drag.getLeft(), maxX = getWidth() - drag.getRight();
        float minY = -drag.getTop(), maxY = getHeight() - drag.getBottom();
        drag.setTranslationX(Math.max(minX, Math.min(maxX, tx)));
        drag.setTranslationY(Math.max(minY, Math.min(maxY, ty)));
        invalidate();
    }

    private void drop(boolean commit) {
        final View d = drag;
        List<View> order = new ArrayList<View>(dragOrder);
        dragging = false;
        drag = null;
        dragOrder.clear();
        if (d != null) {
            if (d instanceof TileView) ((TileView) d).setLifted(false);
            d.animate().cancel();
            d.animate().translationX(0).translationY(0).scaleX(1f).scaleY(1f).setDuration(160)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(new Runnable() { public void run() { d.setTranslationZ(0); } }).start();
        }
        invalidate();
        if (commit && listener != null) listener.onReorder(order);
        else {
            if (regionBackup != null && region != null) System.arraycopy(regionBackup, 0, region, 0, region.length);
            requestLayout();
        }
    }
}
