package ro.tvlite2;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Tastatura TV Lite desenata: se foloseste din telecomanda (sageti + OK).
 *  Doua pagini: litere (cu diacritice) si cifre/simboluri. Deasupra, un rand cu textul scris. */
final class Kb extends View {
    // taste speciale
    static final String SHIFT = "⇧", DEL = "⌫", SPACE = "spațiu", SYM = "?123", ABC = "ABC", LEFT = "‹", RIGHT = "›", ENTER = "⏎", HIDE = "▾";

    static final class Key {
        final String label; final float weight; final RectF r = new RectF();
        Key(String l, float w) { label = l; weight = w; }
        boolean special() { return label.length() > 1 || label.equals(SHIFT) || label.equals(DEL) || label.equals(LEFT)
                || label.equals(RIGHT) || label.equals(ENTER) || label.equals(HIDE); }
    }

    interface Listener { void onKey(String label, boolean repeat); }

    private static final String[][] LETTERS = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"},
            {"a", "s", "d", "f", "g", "h", "j", "k", "l", "ă"},
            {"z", "x", "c", "v", "b", "n", "m", "â", "î", "ș", "ț"},
    };
    private static final String[][] SYMBOLS = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"@", "#", "&", "_", "-", "+", "(", ")", "/", "*"},
            {"!", "?", "\"", "'", ":", ";", ",", ".", "=", "%"},
            {"€", "$", "<", ">", "[", "]", "{", "}", "\\", "|", "~"},
    };

    private final List<List<Key>> rows = new ArrayList<>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmp = new RectF();
    private final float d;
    private int row = 1, col = 0;
    boolean symbols, shift, caps;
    String enterLabel = "OK", text = "", hint = "";
    Listener listener;

    Kb(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        build();
    }

    private void build() {
        String keepLabel = rows.isEmpty() ? null : cur().label;
        rows.clear();
        for (String[] r : symbols ? SYMBOLS : LETTERS) {
            List<Key> l = new ArrayList<>();
            for (String s : r) l.add(new Key(s, 1));
            rows.add(l);
        }
        List<Key> last = new ArrayList<>();
        if (symbols) last.add(new Key(ABC, 2.8f));
        else { last.add(new Key(SHIFT, 1.4f)); last.add(new Key(SYM, 1.4f)); }
        last.add(new Key(SPACE, 4f));
        last.add(new Key(LEFT, 1));
        last.add(new Key(RIGHT, 1));
        last.add(new Key(DEL, 1.4f));
        last.add(new Key(ENTER, 1.8f));
        last.add(new Key(HIDE, 1));
        rows.add(last);
        row = Math.min(row, rows.size() - 1);
        col = Math.min(col, rows.get(row).size() - 1);
        if (keepLabel != null) for (int i = 0; i < rows.size(); i++) for (int j = 0; j < rows.get(i).size(); j++)
            if (rows.get(i).get(j).label.equals(keepLabel)) { row = i; col = j; }
        requestLayout();
        invalidate();
    }

    Key cur() { return rows.get(row).get(col); }

    void reset() { row = 1; col = 0; shift = false; caps = false; if (symbols) { symbols = false; build(); } invalidate(); }

    void toggleSymbols() { symbols = !symbols; build(); }

    void setText(String t, String h) { text = t == null ? "" : t; hint = h == null ? "" : h; invalidate(); }

    String charFor(Key k) {
        return (shift || caps) && !symbols ? k.label.toUpperCase(java.util.Locale.ROOT) : k.label;
    }

    // ------------------------------------------------------------------ navigare

    void move(int dr, int dc) {
        if (dc != 0) {
            int n = rows.get(row).size();
            col = (col + dc + n) % n;
        } else {
            int nr = row + dr;
            if (nr < 0 || nr >= rows.size()) return;
            float cx = cur().r.centerX();
            List<Key> l = rows.get(nr);
            int best = 0; float bd = Float.MAX_VALUE;
            for (int j = 0; j < l.size(); j++) { float dd = Math.abs(l.get(j).r.centerX() - cx); if (dd < bd) { bd = dd; best = j; } }
            row = nr; col = best;
        }
        invalidate();
    }

    boolean atTop() { return row == 0; }

    void press(boolean repeat) { if (listener != null) listener.onKey(cur().label, repeat); }

    // ------------------------------------------------------------------ desen

    private float textH() { return 46 * d; }
    private float keyH() { return 46 * d; }
    private float gap() { return 6 * d; }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        int height = (int) (textH() + gap() * 2 + rows.size() * (keyH() + gap()) + 14 * d);
        setMeasuredDimension(width, height);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), g = gap();
        float kw = Math.min(w - 48 * d, 880 * d), x0 = (w - kw) / 2;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xF20E1114);
        c.drawRect(0, 0, w, getHeight(), p);
        p.setColor(0xFF262E35);
        c.drawRect(0, 0, w, 1 * d, p);

        // randul cu textul
        float ty = 10 * d;
        tmp.set(x0, ty, x0 + kw, ty + textH());
        p.setColor(0xFF1C2329);
        c.drawRoundRect(tmp, 12 * d, 12 * d, p);
        p.setTextSize(20 * d);
        p.setTypeface(Typeface.DEFAULT);
        p.setTextAlign(Paint.Align.LEFT);
        Paint.FontMetrics fm = p.getFontMetrics();
        float base = tmp.centerY() - (fm.ascent + fm.descent) / 2;
        String shown = text.isEmpty() ? hint : text;
        p.setColor(text.isEmpty() ? 0xFF6F7E8C : 0xFFE8EDF2);
        float maxW = kw - 40 * d;
        String s = shown;
        while (s.length() > 1 && p.measureText(s) > maxW) s = s.substring(1); // arata sfarsitul
        if (!s.equals(shown)) s = "…" + s.substring(1);
        c.drawText(s, x0 + 16 * d, base, p);
        if (!text.isEmpty() || hint.isEmpty()) {
            float cx = x0 + 16 * d + (text.isEmpty() ? 0 : p.measureText(s)) + 2 * d;
            p.setColor(0xFFFFB4B4);
            c.drawRect(cx, tmp.top + 11 * d, cx + 2 * d, tmp.bottom - 11 * d, p);
        }

        // tastele
        float y = ty + textH() + g * 2;
        for (int i = 0; i < rows.size(); i++) {
            List<Key> l = rows.get(i);
            float tw = 0; for (Key k : l) tw += k.weight;
            float unit = (kw - g * (l.size() - 1)) / tw, x = x0;
            for (int j = 0; j < l.size(); j++) {
                Key k = l.get(j);
                float kwid = unit * k.weight;
                k.r.set(x, y, x + kwid, y + keyH());
                boolean sel = i == row && j == col;
                boolean on = (k.label.equals(SHIFT) && (shift || caps));
                p.setColor(sel ? 0xFFFFB4B4 : k.special() ? 0xFF262E35 : 0xFF1C2329);
                c.drawRoundRect(k.r, 10 * d, 10 * d, p);
                String lab = k.label.equals(ENTER) ? enterLabel : k.special() ? k.label : charFor(k);
                if (k.label.equals(SHIFT) && caps) lab = "⇪";
                p.setColor(sel ? 0xFF2E1E22 : on ? 0xFFFFB4B4 : k.special() ? 0xFFA9B6C2 : 0xFFE8EDF2);
                p.setTextSize((k.special() && lab.length() > 1 ? 16 : 21) * d);
                p.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                p.setTextAlign(Paint.Align.CENTER);
                fm = p.getFontMetrics();
                c.drawText(lab, k.r.centerX(), k.r.centerY() - (fm.ascent + fm.descent) / 2, p);
                x += kwid + g;
            }
            y += keyH() + g;
        }
    }
}
