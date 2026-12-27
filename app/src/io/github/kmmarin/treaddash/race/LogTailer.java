package io.github.kmmarin.treaddash.race;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Tails today's iFit log (DIR/YYYY-MM-DD_logs.txt, local date). On start it reads the last ~8 MB to recover a
 * running workout, then polls for new bytes every 250 ms. Handles the day rollover (keeps draining the old file
 * through its open handle, which survives the rename to _logs.0.txt, then switches to the new day's file once it
 * exists) and a file that shrinks (truncated/replaced: re-read from the start). No Android imports.
 */
public final class LogTailer implements Engine.Stoppable {
    static final long TAIL_BYTES = 8L * 1024 * 1024;
    static final Charset UTF8 = Charset.forName("UTF-8");

    private final String dir;
    private final Engine eng;
    private volatile boolean stop;
    private String curPath;
    private RandomAccessFile raf;
    private long pos;
    private byte[] partial = new byte[0];
    private final byte[] buf = new byte[256 * 1024];

    public LogTailer(String dir, Engine eng) { this.dir = dir; this.eng = eng; }

    public void stop() { stop = true; }

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()); }

    public void run() {
        while (!stop) {
            try {
                poll();
            } catch (IOException e) {
                eng.setStatus("Log read error: " + e.getMessage());
                close();
            } catch (RuntimeException e) {
                eng.setStatus("Error: " + e);
                close();
            }
            try { Thread.sleep(250); } catch (InterruptedException e) { break; }
        }
        close();
    }

    private void poll() throws IOException {
        String want = dir + "/" + today() + "_logs.txt";
        if (raf == null) {
            File w = new File(want);
            if (!w.exists()) {
                eng.setStatus(new File(dir).canRead() ? "No log for today yet (" + w.getName() + ")"
                                                      : "Cannot read " + dir + " (storage permission?)");
                return;
            }
            open(want, true);
        }
        drain(false);
        if (!curPath.equals(want) && new File(want).exists()) {
            // new day: finish the old file (renamed or not, the handle still works), then switch
            drain(false);
            close();
            open(want, false);
            drain(false);
            return;
        }
        File f = new File(curPath);
        if (!f.exists() && !curPath.equals(want)) return;          // renamed at day end, keep draining the handle
        if (!f.exists() || f.length() < pos) {                       // replaced/truncated
            close();
            if (new File(want).exists()) { open(want, false); drain(false); }
        }
    }

    private void open(String path, boolean tail) throws IOException {
        raf = new RandomAccessFile(path, "r");
        curPath = path;
        long len = raf.length();
        pos = tail ? Math.max(0, len - TAIL_BYTES) : 0;
        partial = new byte[0];
        boolean skipFirst = pos > 0;
        eng.source = new File(path).getName();
        if (tail) {
            eng.catchingUp = true;
            eng.setStatus("Reading " + eng.source + "…");
            raf.seek(pos);
            if (skipFirst) { raf.readLine(); pos = raf.getFilePointer(); }  // drop the partial first line
            drain(true);
            eng.catchingUp = false;
        }
        eng.setStatus("Live · " + eng.source);
    }

    private void drain(boolean quiet) throws IOException {
        if (raf == null) return;
        long len = raf.length();
        if (len < pos) { pos = 0; partial = new byte[0]; }        // shrank in place
        while (pos < len && !stop) {
            raf.seek(pos);
            int n = raf.read(buf, 0, (int) Math.min(buf.length, len - pos));
            if (n <= 0) break;
            pos += n;
            List<String> lines = new ArrayList<String>();
            int st = 0;
            for (int i = 0; i < n; i++) {
                if (buf[i] == '\n') {
                    byte[] line;
                    if (partial.length > 0) {
                        line = new byte[partial.length + i - st];
                        System.arraycopy(partial, 0, line, 0, partial.length);
                        System.arraycopy(buf, st, line, partial.length, i - st);
                        partial = new byte[0];
                    } else {
                        line = new byte[i - st];
                        System.arraycopy(buf, st, line, 0, i - st);
                    }
                    int ln = line.length;
                    if (ln > 0 && line[ln - 1] == '\r') ln--;
                    lines.add(new String(line, 0, ln, UTF8));
                    st = i + 1;
                }
            }
            if (st < n) {
                byte[] np = new byte[partial.length + n - st];
                System.arraycopy(partial, 0, np, 0, partial.length);
                System.arraycopy(buf, st, np, partial.length, n - st);
                partial = np.length > 1 << 20 ? new byte[0] : np;   // runaway line guard
            }
            eng.feed(lines, quiet);
        }
    }

    private void close() {
        if (raf != null) { try { raf.close(); } catch (IOException e) { /* ignore */ } }
        raf = null;
    }
}
