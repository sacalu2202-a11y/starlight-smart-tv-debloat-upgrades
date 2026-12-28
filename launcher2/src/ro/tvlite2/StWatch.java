package ro.tvlite2;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Serviciu de accesibilitate limitat DOAR la SmartTube: citeste titlul, canalul si minutul din ecranul
 *  playerului, pentru placa "Continua". Nu vede nimic din alte aplicatii (packageNames in res/xml/stwatch.xml).
 *  Pentru clip nou cauta o data pe YouTube codul clipului si imaginea lui. */
public class StWatch extends AccessibilityService {
    @Override protected void attachBaseContext(android.content.Context c) { super.attachBaseContext(Dev.scaled(c)); }

    private String lastTitle = "";
    private long lastSave;

    // ---------------------------------------------------------------- telecomanda din telefon
    private static volatile StWatch inst;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private android.view.View cursor;
    private android.view.WindowManager.LayoutParams clp;
    private float cx = -1, cy = -1;
    private final Runnable hideCursor = () -> { if (cursor != null) cursor.setVisibility(android.view.View.GONE); };

    /** Serviciul e "directBootAware" ca Android 7 sa nu-l scoata din lista la repornire; pana la deblocare
     *  (cateva secunde la pornire) nu atingem setarile salvate, care nu sunt inca disponibile. */
    private boolean unlocked() {
        return android.os.Build.VERSION.SDK_INT < 24 || ((android.os.UserManager) getSystemService(USER_SERVICE)).isUserUnlocked();
    }

    private final android.content.BroadcastReceiver unlockRx = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, android.content.Intent i) {
            try { unregisterReceiver(this); } catch (Exception ignored) { }
            Log.i(Tv.T, "StWatch: deblocat, pornesc");
            Remote.selfHeal(StWatch.this);
            Remote.start(StWatch.this);
            Wake.boot(getApplicationContext());
        }
    };

    private final android.content.BroadcastReceiver screenRx = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, android.content.Intent i) {
            if (unlocked()) Wake.screenOn(getApplicationContext());
        }
    };

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        inst = this;
        if (unlocked()) Remote.start(this);
        else registerReceiver(unlockRx, new android.content.IntentFilter(android.content.Intent.ACTION_USER_UNLOCKED));
        // SCREEN_ON vine doar la receptoare inregistrate din cod; serviciul asta ruleaza mereu
        registerReceiver(screenRx, new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_ON));
    }

    @Override public boolean onUnbind(android.content.Intent i) {
        try { unregisterReceiver(screenRx); } catch (Exception ignored) { }
        if (inst == this) inst = null;
        return super.onUnbind(i);
    }

    static void global(int action) { StWatch s = inst; if (s != null) s.performGlobalAction(action); }

    private android.util.DisplayMetrics screen() {
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(m);
        return m;
    }

    static void move(final int dx, final int dy) {
        final StWatch s = inst;
        if (s == null) return;
        // mai multe miscari venite odata = o singura redesenare pe cadru, ca sageata sa nu ramana in urma
        synchronized (s.moveLock) {
            s.pdx += dx; s.pdy += dy;
            if (s.movePending) return;
            s.movePending = true;
        }
        s.ui.post(() -> android.view.Choreographer.getInstance().postFrameCallback(t -> s.flushMove()));
    }

    private final Object moveLock = new Object();
    private int pdx, pdy;
    private boolean movePending;

    private void flushMove() {
        int x, y;
        synchronized (moveLock) { x = pdx; y = pdy; pdx = pdy = 0; movePending = false; }
        doMove(x, y);
        if (Log.isLoggable(Tv.T, Log.DEBUG)) Log.d(Tv.T, "mouse " + x + "," + y);
    }

    private void doMove(int dx, int dy) {
        android.util.DisplayMetrics m = screen();
        if (cx < 0) { cx = m.widthPixels / 2f; cy = m.heightPixels / 2f; }
        cx = Math.max(0, Math.min(m.widthPixels - 1, cx + dx * 1.8f));
        cy = Math.max(0, Math.min(m.heightPixels - 1, cy + dy * 1.8f));
        showCursor();
    }

    private void showCursor() {
        android.view.WindowManager wm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
        if (cursor == null) {
            cursor = new CursorView(this);
            int size = (int) (34 * getResources().getDisplayMetrics().density);
            clp = new android.view.WindowManager.LayoutParams(size, size,
                    android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    android.graphics.PixelFormat.TRANSLUCENT);
            clp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
            try { wm.addView(cursor, clp); } catch (Exception e) { Log.w(Tv.T, "cursor: " + e); cursor = null; return; }
        }
        clp.x = (int) cx; clp.y = (int) cy;
        cursor.setVisibility(android.view.View.VISIBLE);
        try { wm.updateViewLayout(cursor, clp); } catch (Exception ignored) { }
        ui.removeCallbacks(hideCursor);
        ui.postDelayed(hideCursor, 8000);
    }

    static void click() {
        final StWatch s = inst;
        if (s == null) return;
        s.ui.post(() -> {
            if (s.movePending) s.flushMove(); // clic exact unde a ajuns degetul
            if (s.cx < 0) { s.doMove(0, 0); return; }
            s.showCursor();
            android.graphics.Path p = new android.graphics.Path();
            p.moveTo(s.cx, s.cy);
            s.gesture(p, 60);
        });
    }

    static void scroll(final int dy) {
        final StWatch s = inst;
        if (s == null) return;
        s.ui.post(() -> {
            android.util.DisplayMetrics m = s.screen();
            float x = s.cx < 0 ? m.widthPixels / 2f : s.cx, y = s.cy < 0 ? m.heightPixels / 2f : s.cy;
            float len = Math.max(-m.heightPixels / 3f, Math.min(m.heightPixels / 3f, dy * 4f));
            float y0 = Math.max(10, Math.min(m.heightPixels - 10, y)), y1 = Math.max(10, Math.min(m.heightPixels - 10, y0 + len));
            android.graphics.Path p = new android.graphics.Path();
            p.moveTo(x, y0); p.lineTo(x, y1);
            s.gesture(p, 250);
        });
    }

    private void gesture(android.graphics.Path p, long ms) {
        if (android.os.Build.VERSION.SDK_INT < 24) return;
        try {
            android.accessibilityservice.GestureDescription g = new android.accessibilityservice.GestureDescription.Builder()
                    .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(p, 0, ms)).build();
            dispatchGesture(g, null, null);
        } catch (Exception e) { Log.w(Tv.T, "gest: " + e); }
    }

    /** Sageata de mouse desenata pe ecran. */
    // ------------------------------------------------------------------ bara de volum
    // Bara CVTE apare doar la tastele IR; cand volumul vine de pe telefon o desenam noi, peste orice aplicatie.
    private VolView vol;
    private final Runnable hideVol = () -> { if (vol != null) vol.setVisibility(android.view.View.GONE); };

    /** Arata bara de volum ~2,5 s. Se poate apela de pe orice fir. */
    static void showVolume(final int v, final int max, final boolean muted) {
        final StWatch s = inst;
        if (s == null) return;
        s.ui.post(() -> s.doVolume(v, max, muted));
    }

    private void doVolume(int v, int max, boolean muted) {
        if (vol == null) {
            float d = getResources().getDisplayMetrics().density;
            vol = new VolView(this);
            android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams((int) (380 * d), (int) (64 * d),
                    android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    android.graphics.PixelFormat.TRANSLUCENT);
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL;
            lp.y = (int) (36 * d);
            try { ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).addView(vol, lp); }
            catch (Exception e) { Log.w(Tv.T, "vol overlay: " + e); vol = null; return; }
        }
        vol.set(v, max, muted);
        vol.setVisibility(android.view.View.VISIBLE);
        ui.removeCallbacks(hideVol);
        ui.postDelayed(hideVol, 2500);
    }

    static class VolView extends android.view.View {
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final android.graphics.Path icon = new android.graphics.Path();
        final android.graphics.RectF r = new android.graphics.RectF();
        int v, max = 100; boolean muted;
        final float d;
        VolView(android.content.Context c) { super(c); d = c.getResources().getDisplayMetrics().density; }
        void set(int v, int max, boolean muted) { this.v = v; this.max = Math.max(1, max); this.muted = muted; invalidate(); }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), h = getHeight(), cy = h / 2;
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(0xF01C2329);
            r.set(0, 0, w, h); c.drawRoundRect(r, h / 2, h / 2, p);
            // difuzor
            float x0 = 24 * d, s = 9 * d;
            int ic = muted ? 0xFFFFB4B4 : 0xFFE8EDF2;
            p.setColor(ic);
            icon.reset();
            icon.moveTo(x0, cy - s * 0.45f); icon.lineTo(x0 + s * 0.7f, cy - s * 0.45f); icon.lineTo(x0 + s * 1.5f, cy - s * 1.1f);
            icon.lineTo(x0 + s * 1.5f, cy + s * 1.1f); icon.lineTo(x0 + s * 0.7f, cy + s * 0.45f); icon.lineTo(x0, cy + s * 0.45f); icon.close();
            c.drawPath(icon, p);
            p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(2.2f * d); p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            float ax = x0 + s * 2.1f;
            if (muted) {
                c.drawLine(ax, cy - s * 0.6f, ax + s * 1.2f, cy + s * 0.6f, p);
                c.drawLine(ax, cy + s * 0.6f, ax + s * 1.2f, cy - s * 0.6f, p);
            } else {
                r.set(ax - s * 0.9f, cy - s * 0.9f, ax + s * 0.9f, cy + s * 0.9f); c.drawArc(r, -45, 90, false, p);
                if (v > max / 2) { r.set(ax - s * 1.6f, cy - s * 1.6f, ax + s * 1.6f, cy + s * 1.6f); c.drawArc(r, -45, 90, false, p); }
            }
            // bara
            float bx = 72 * d, bw = w - bx - 74 * d, bh = 6 * d;
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(0x33FFFFFF);
            r.set(bx, cy - bh / 2, bx + bw, cy + bh / 2); c.drawRoundRect(r, bh / 2, bh / 2, p);
            float f = muted ? 0 : Math.max(0, Math.min(1, v / (float) max));
            if (f > 0) {
                p.setColor(0xFFFFB4B4);
                r.set(bx, cy - bh / 2, bx + Math.max(bh, bw * f), cy + bh / 2); c.drawRoundRect(r, bh / 2, bh / 2, p);
            }
            // numarul
            p.setColor(ic);
            p.setTextSize(22 * d);
            p.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            p.setTextAlign(android.graphics.Paint.Align.RIGHT);
            String t = muted ? "mut" : String.valueOf(v);
            android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
            c.drawText(t, w - 26 * d, cy - (fm.ascent + fm.descent) / 2, p);
        }
    }

    static class CursorView extends android.view.View {
        final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final android.graphics.Paint line = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        CursorView(android.content.Context c) {
            super(c);
            fill.setColor(0xFFFFFFFF);
            line.setColor(0xFF111111); line.setStyle(android.graphics.Paint.Style.STROKE); line.setStrokeWidth(2.5f);
            line.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float s = getWidth() / 34f;
            android.graphics.Path p = new android.graphics.Path();
            p.moveTo(2 * s, 2 * s); p.lineTo(2 * s, 28 * s); p.lineTo(9 * s, 21 * s); p.lineTo(14 * s, 32 * s);
            p.lineTo(19 * s, 30 * s); p.lineTo(14 * s, 19 * s); p.lineTo(24 * s, 19 * s); p.close();
            c.drawPath(p, fill); c.drawPath(p, line);
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (!unlocked()) return;
        CharSequence pkg = e.getPackageName();
        if (pkg == null) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        try {
            String p = pkg.toString();
            String title = text(root, p, "lb_details_description_title");
            if (title == null || title.trim().isEmpty()) return;
            title = title.trim();
            if (title.replace(".", "").replace("…", "").trim().length() < 2) return; // "..." cat se incarca
            String sub = text(root, p, "lb_details_description_subtitle");
            String channel = sub == null ? "" : sub.split(" • ")[0].trim();
            long pos = parse(text(root, p, "current_time")), dur = parse(text(root, p, "total_time"));
            long now = System.currentTimeMillis();
            boolean changed = !title.equals(lastTitle);
            if (!changed && now - lastSave < 3000) return;
            lastTitle = title; lastSave = now;
            SharedPreferences prefs = getSharedPreferences("p", MODE_PRIVATE);
            boolean newVideo = !title.equals(prefs.getString("stTitle", ""));
            SharedPreferences.Editor ed = prefs.edit()
                    .putString("stTitle", title).putString("stSub", channel).putString("stPkg", p)
                    .putLong("stTime", now);
            if (pos >= 0) ed.putLong("stPos", pos);
            if (dur > 0) ed.putLong("stDur", dur);
            if (newVideo) { ed.putString("stId", "").putString("stUri", ""); deleteFile("st.png"); }
            ed.apply();
            if (newVideo) lookup(title, channel);
        } catch (Throwable t) {
            Log.w(Tv.T, "StWatch: " + t);
        } finally { root.recycle(); }
    }

    private static String text(AccessibilityNodeInfo root, String pkg, String id) {
        List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId(pkg + ":id/" + id);
        if (l == null || l.isEmpty()) return null;
        CharSequence t = l.get(0).getText();
        for (AccessibilityNodeInfo n : l) n.recycle();
        return t == null ? null : t.toString();
    }

    /** "1:02:03" / "4:05" -> milisecunde; -1 daca nu se poate. */
    static long parse(String s) {
        if (s == null) return -1;
        try {
            long v = 0;
            for (String part : s.trim().split(":")) v = v * 60 + Long.parseLong(part.trim());
            return v * 1000;
        } catch (Exception e) { return -1; }
    }

    private static final Pattern VID = Pattern.compile("\"videoRenderer\":\\{\"videoId\":\"([A-Za-z0-9_-]{11})\"");

    private static final Pattern VID2 = Pattern.compile("\"videoId\":\"([A-Za-z0-9_-]{11})\"");

    private void lookup(final String title, final String channel) {
        new Thread(() -> {
            HttpURLConnection h = null;
            try {
                String q = URLEncoder.encode(title + " " + channel, "UTF-8");
                h = Proxy.open(this, "https://www.youtube.com/results?search_query=" + q);
                h.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36");
                h.setRequestProperty("Cookie", "SOCS=CAI; CONSENT=YES+");
                h.setRequestProperty("Accept-Language", "ro");
                InputStream in = h.getInputStream();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[16384]; int n;
                String id = null;
                while ((n = in.read(buf)) > 0 && b.size() < 3 * 1024 * 1024) {
                    b.write(buf, 0, n);
                    if (b.size() > 200000) {
                        Matcher m = VID.matcher(b.toString("UTF-8"));
                        if (m.find()) { id = m.group(1); break; }
                    }
                }
                String page = b.toString("UTF-8");
                if (id == null) { Matcher m = VID.matcher(page); if (m.find()) id = m.group(1); }
                if (id == null) { Matcher m = VID2.matcher(page); if (m.find()) id = m.group(1); }
                Log.i(Tv.T, "StWatch: cautare '" + title + " " + channel + "' HTTP " + h.getResponseCode() + " " + b.size() + " B " + h.getURL().getHost());
                in.close(); h.disconnect(); h = null;
                if (id == null) { Log.w(Tv.T, "StWatch: nu am gasit clipul pe YouTube"); return; }
                SharedPreferences prefs = getSharedPreferences("p", MODE_PRIVATE);
                if (!title.equals(prefs.getString("stTitle", ""))) return; // intre timp alt clip
                prefs.edit().putString("stId", id).apply();
                h = Proxy.open(this, "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg");
                Bitmap bm = BitmapFactory.decodeStream(h.getInputStream());
                if (bm != null) {
                    FileOutputStream o = openFileOutput("st.png", MODE_PRIVATE);
                    bm.compress(Bitmap.CompressFormat.JPEG, 85, o);
                    o.close();
                    prefs.edit().putLong("stArt", System.currentTimeMillis()).apply();
                }
                Log.i(Tv.T, "StWatch: " + title + " -> " + id);
            } catch (Throwable t) {
                Log.w(Tv.T, "StWatch cautare: " + t);
            } finally { if (h != null) h.disconnect(); }
        }, "st-lookup").start();
    }

    @Override public void onInterrupt() { }
}
