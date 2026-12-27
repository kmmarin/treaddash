package io.github.kmmarin.treaddash.core;

/**
 * Tile grid maths (used by the Android TileGrid; here so it can be tested on the PC). Tiles have a column span
 * (1 or 2). The column count is chosen for the biggest ~1.6:1 tiles. An optional anchored panel (the track) takes
 * the bottom-right block: 2 columns x 2 rows when there are 4+ columns, else the full width of the last 2 rows.
 * Tiles fill the other cells row by row (a wide tile that does not fit moves to the next row) and every row is
 * stretched over its free width, so there are no holes. No Android imports.
 */
public final class GridLayout {
    private GridLayout() {}

    public static final int GAP = 10;

    /** result: rects {x, y, w, h} per tile, the panel rect (null without), columns and rows */
    public static final class Result {
        public int[][] tiles;
        public int[] panel;
        public int cols, rows;
    }

    /** panel width in columns: 2 when there are 4+ columns and 2 columns are at least 480 px, else the full width */
    public static int panelCols(int c, int w) {
        float uw = (w - GAP * (c - 1)) / (float) c;
        return c >= 4 && 2 * uw + GAP >= 480 ? 2 : c;
    }

    /** greedy packing with c columns and R rows (panel in the last 2 rows); returns {row, col, span} or null */
    static int[][] pack(int[] spans, int c, int rows, boolean panel, int w) {
        int pc = panel ? panelCols(c, w) : 0;
        int[][] at = new int[spans.length][3];
        int row = 0, col = 0;
        for (int k = 0; k < spans.length; k++) {
            int cap = panel && row >= rows - 2 ? c - pc : c;
            int sp = Math.min(spans[k], Math.max(1, cap));
            if (col + sp > cap) {
                row++; col = 0;
                cap = panel && row >= rows - 2 ? c - pc : c;
                sp = Math.min(spans[k], Math.max(1, cap));
            }
            if (row >= rows || cap <= 0) {
                // rows fully taken by the panel (narrow): skip them
                while (row < rows && (panel && row >= rows - 2 ? c - pc : c) <= 0) row++;
                if (row >= rows) return null;
                cap = panel && row >= rows - 2 ? c - pc : c;
                sp = Math.min(spans[k], cap);
            }
            at[k][0] = row; at[k][1] = col; at[k][2] = sp;
            col += sp;
        }
        return at;
    }

    /** the fewest rows the tiles fit in with c columns */
    static int rowsFor(int[] spans, int c, boolean panel, int w) {
        int units = 0;
        for (int s : spans) units += Math.min(s, c);
        int min = Math.max(panel ? 2 : 1, (units + (panel ? 2 * panelCols(c, w) : 0) + c - 1) / c);
        for (int r = min; r < min + spans.length + 3; r++) if (pack(spans, c, r, panel, w) != null) return r;
        return min + spans.length + 3;
    }

    public static Result layout(int[] spans, boolean panel, int w, int h) {
        Result res = new Result();
        int n = spans.length;
        int best = 1; float bestScore = -1;
        int maxC = 1;
        for (int s : spans) maxC += s;
        maxC = Math.max(maxC + (panel ? 2 : 0), 2);
        for (int c = 1; c <= maxC; c++) {
            int rows = rowsFor(spans, c, panel, w);
            float tw = (w - GAP * (c - 1)) / (float) c;
            float th = (h - GAP * (rows - 1)) / (float) rows;
            float score = Math.min(tw, th * 1.6f);
            if (score > bestScore + 0.5f) { bestScore = score; best = c; }
        }
        int c = best, rows = rowsFor(spans, c, panel, w);
        res.cols = c; res.rows = rows;
        int th = (h - GAP * (rows - 1)) / rows;
        float uw = (w - GAP * (c - 1)) / (float) c;
        int pc = panel ? panelCols(c, w) : 0;
        int panelX = panel ? (pc >= c ? 0 : Math.round((c - pc) * (uw + GAP))) : w;
        if (panel) res.panel = new int[]{panelX, (rows - 2) * (th + GAP), w - panelX, h - (rows - 2) * (th + GAP)};
        int[][] at = pack(spans, c, rows, panel, w);
        res.tiles = new int[n][4];
        int k = 0;
        while (k < n) {
            int row = at[k][0], e = k, units = 0;
            while (e < n && at[e][0] == row) { units += at[e][2]; e++; }
            int rowW = panel && row >= rows - 2 ? panelX - GAP : w;
            float ruw = (rowW - GAP * (units - 1)) / (float) units;
            int ucol = 0;
            for (int i = k; i < e; i++) {
                int x = Math.round(ucol * (ruw + GAP));
                int x2 = i == e - 1 ? rowW : Math.round((ucol + at[i][2]) * (ruw + GAP) - GAP);
                res.tiles[i][0] = x; res.tiles[i][1] = row * (th + GAP); res.tiles[i][2] = x2 - x; res.tiles[i][3] = th;
                ucol += at[i][2];
            }
            k = e;
        }
        return res;
    }
}
