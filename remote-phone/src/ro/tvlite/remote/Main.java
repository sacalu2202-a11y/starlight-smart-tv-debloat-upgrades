package ro.tvlite.remote;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;

public class Main extends Activity implements Conn.Listener {
    static final int BG = 0xFF10141A, CARD = 0xFF1C232B, CARD2 = 0xFF232B35, SHEET = 0xFF161B22, DEEP = 0xFF0F1318,
            TEXT = 0xFFE8ECF1, TEXT2 = 0xFFC9D1D9, MUTED = 0xFFA9B2BC, DIM = 0xFF8E98A3, ACCENT = 0xFFF2675C,
            ON_ACCENT = 0xFF1A0B09, PINK = 0xFFFFB4AB, GREEN = 0xFF6FD39A, LINE = 0xFF262E38, SEL = 0xFF4A2422;

    private SharedPreferences prefs;
    private float dp;
    private final Handler ui = new Handler();
    private FrameLayout root;
    private Conn conn;
    private boolean started, authed, pairing;

    // conectare
    private ScrollView connectScreen;
    private LinearLayout foundList, codeBox;
    private TextView connectStatus;
    private EditText ipField, codeField;

    // acasa
    private FrameLayout homeScreen;
    private TextView statusText, greeting;
    private View statusDot;
    private LinearLayout nowBox, appsBox, srcBox;
    private ImageView nowImg;
    private TextView nowTitle, nowSub;
    private View nowFill;
    private JSONArray sources = new JSONArray();
    private String curSrc = "", lastCh = "";
    private TextView srcTitle;
    private TextView snack;

    // control
    private FrameLayout sheetLayer, allLayer;
    private LinearLayout sheet, allGrid;
    static final int TABS = 4, T_KEYS = 0, T_SWIPE = 1, T_KBD = 2, T_MOUSE = 3;
    private final TextView[] tabBtn = new TextView[TABS];
    private final View[] tabView = new View[TABS];
    private int tab;
    private TextView lastKey, mouseInfo, tvText, volLabel;
    private EditText kbd;
    private boolean suppress;
    private String sentText = "";
    private View volFill, volTrack;
    private TextView muteBtn, scrollBtn;
    private int vol, volMax = 100;
    private boolean muted, scrollMode;

    // panoul rapid (imagine si sunet)
    private LinearLayout quickBox, picRow, sndRow;
    private android.widget.SeekBar brightBar;
    private TextView brightLabel, blBtn;
    private boolean backlightOn = true, brightTouch;
    private int failCount;

    /** Activitatea vie (pentru notificare): legatura e a ei. */
    private static volatile Main live;

    // ================================================================== pentru notificare (RemoteService)

    static void cmd(String t, Object... kv) { Main m = live; if (m != null) m.ui.post(() -> { m.send(t, kv); m.idleKick(); }); }
    static boolean connected() { Main m = live; return m != null && m.conn != null && m.authed; }
    static String volText() { Main m = live; return m == null || !m.authed ? "" : m.muted ? "mut" : String.valueOf(m.vol); }
    static String tvName() { Main m = live; return m == null ? "Televizor" : shortName(m.cur.optString("name")) + " · TV Lite Remote"; }
    static void closeFromBackground() { Main m = live; if (m != null) m.ui.post(m::closeLink); }

    private void closeLink() {
        ui.removeCallbacks(closeIdle);
        ui.removeCallbacks(retry);
        if (conn != null) { conn.close(); conn = null; }
        authed = false;
        setStatus(false, "deconectat");
    }

    /** Fara notificare: legatura mai sta 30 s dupa iesirea din aplicatie, apoi se inchide. */
    private final Runnable closeIdle = () -> { if (!started) { closeLink(); RemoteService.stop(this); } };

    private void idleKick() { /* serviciul isi reporneste singur numaratoarea la fiecare actiune */ }

    // ================================================================== ciclu de viata

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("r", MODE_PRIVATE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                    in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        buildConnect();
        buildHome();
        buildSheet();
        buildAll();
        snack = tv("", 14, 0xFFF1F4F7, false);
        snack.setBackground(round(0xFF2E3A46, 12));
        snack.setPadding(px(16), px(12), px(16), px(12));
        snack.setGravity(Gravity.CENTER);
        snack.setVisibility(View.GONE);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        sp.setMargins(px(20), 0, px(20), px(104));
        root.addView(snack, sp);
        setContentView(root);
        live = this;
        // pornire instanta: ce stim de data trecuta, pana se conecteaza
        loadTvs();
        if (!tvs.isEmpty()) {
            loadCache();
            show(homeScreen);
            setStatus(false, "Se conectează…");
        } else show(connectScreen);
    }

    // ================================================================== televizoarele salvate
    // Fiecare: k (cheie locala), id, host, token, name, model, caps (ce functii are).

    private final java.util.List<JSONObject> tvs = new java.util.ArrayList<>();
    private JSONObject cur = new JSONObject(); // cel ales; cat timp adaugam unul nou nu e inca in lista
    private boolean adding;
    private String newToken;

    private static JSONObject fresh(String host) {
        JSONObject o = new JSONObject();
        try { o.put("k", Long.toHexString(new java.security.SecureRandom().nextLong())).put("host", host); } catch (Exception ignored) { }
        return o;
    }

    private void loadTvs() {
        try {
            JSONArray a = new JSONArray(prefs.getString("tvs", "[]"));
            for (int i = 0; i < a.length(); i++) tvs.add(a.getJSONObject(i));
            if (!prefs.contains("tvs") && !prefs.getString("token", "").isEmpty() && !prefs.getString("host", "").isEmpty()) {
                // versiunea veche stia un singur televizor: il pastram, fara cod nou
                JSONObject o = fresh(prefs.getString("host", "")).put("token", prefs.getString("token", "")).put("name", prefs.getString("tvName", ""));
                tvs.add(o);
                for (String n : new String[]{"apps.json", "state.json", "quick.json"})
                    new java.io.File(getCacheDir(), n).renameTo(new java.io.File(getCacheDir(), o.optString("k") + "-" + n));
                cur = o;
                saveTvs();
                prefs.edit().remove("token").remove("host").remove("tvName").apply();
            }
        } catch (Exception e) { android.util.Log.w(Conn.T, "tvs: " + e); }
        if (!tvs.isEmpty()) cur = savedTv();
    }

    private void saveTvs() {
        prefs.edit().putString("tvs", new JSONArray(tvs).toString()).putString("cur", cur.optString("k")).apply();
    }

    private JSONObject savedTv() {
        String k = prefs.getString("cur", "");
        for (JSONObject o : tvs) if (o.optString("k").equals(k)) return o;
        return tvs.get(0);
    }

    /** Are televizorul functia asta? Versiunile vechi de TV Lite 2 nu trimit lista, dar sunt toate pe Starlight. */
    private boolean has(String cap) {
        JSONArray a = cur.optJSONArray("caps");
        if (a == null) return true;
        for (int i = 0; i < a.length(); i++) if (cap.equals(a.optString(i))) return true;
        return false;
    }

    /** Uita tot ce arata ecranul despre televizorul dinainte. */
    private void resetUi() {
        sources = new JSONArray(); curSrc = ""; lastCh = "";
        appsBox.removeAllViews();
        nowBox.setVisibility(View.GONE); nowImg.setImageBitmap(null);
        quickBox.setVisibility(View.GONE);
        codeBox.setVisibility(View.GONE);
        allLayer.setVisibility(View.GONE); closeSheet();
        backlightOn = true; brightTouch = false; failCount = 0;
        buildSources();
    }

    private void select(JSONObject o) {
        adding = false;
        cur = o;
        saveTvs();
        resetUi();
        loadCache();
        show(homeScreen);
        connect();
    }

    private void addTv() {
        ui.removeCallbacks(retry);
        if (conn != null) { conn.close(); conn = null; }
        authed = false; pairing = false; adding = true;
        codeBox.setVisibility(View.GONE);
        show(connectScreen);
        search();
    }

    /** Un televizor ales din lista gasita sau scris de mana. */
    private void pick(JSONObject f) {
        for (JSONObject o : tvs)
            if (f.optString("name").isEmpty() ? o.optString("host").equals(f.optString("host")) : Conn.same(o, f)) {
                try { o.put("host", f.optString("host")); } catch (Exception ignored) { }
                select(o);
                return;
            }
        cur = fresh(f.optString("host"));
        connect();
    }

    private void tvMenu() {
        final int n = tvs.size();
        String[] items = new String[n + 1];
        for (int i = 0; i < n; i++) {
            JSONObject o = tvs.get(i);
            items[i] = (o == cur ? "●  " : "○  ") + o.optString("name", "Televizor") + (o != cur ? "" : authed ? "  (conectat)" : "  (reîncearcă)");
        }
        items[n] = "+  Adaugă televizor";
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Televizoare")
                .setItems(items, (d, w) -> {
                    if (w == n) addTv();
                    else if (tvs.get(w) != cur) select(tvs.get(w));
                    else if (!authed) connect();
                }).show();
    }

    private void forgetMenu() {
        final JSONObject o = cur;
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Uiți televizorul " + shortName(o.optString("name")) + "?")
                .setMessage("Data viitoare va cere din nou codul de pe ecran.")
                .setPositiveButton("Uită", (d, w) -> {
                    tvs.remove(o);
                    for (String n : new String[]{"apps.json", "state.json", "quick.json"}) new java.io.File(getCacheDir(), o.optString("k") + "-" + n).delete();
                    if (tvs.isEmpty()) { cur = new JSONObject(); saveTvs(); resetUi(); addTv(); adding = false; }
                    else select(tvs.get(0));
                })
                .setNegativeButton("Renunță", null).show();
    }

    /** Televizorul nu raspunde la adresa stiuta: poate i-a dat routerul alta. */
    private void relocate() {
        final JSONObject o = cur;
        Conn.discover(false, l -> {
            if (!started || authed || o != cur || homeScreen.getVisibility() != View.VISIBLE) return;
            for (JSONObject f : l) if (Conn.same(o, f)) {
                try { o.put("host", f.optString("host")); } catch (Exception ignored) { }
                saveTvs();
                connect();
                return;
            }
            ui.removeCallbacks(retry);
            ui.postDelayed(retry, failCount >= 4 ? 6000 : 2000);
        });
    }

    private final Runnable retry = () -> { if (started && !authed && homeScreen.getVisibility() == View.VISIBLE) connect(); };

    private java.io.File cacheFile(String n) { return new java.io.File(getCacheDir(), cur.optString("k") + "-" + n); }

    private void saveCache(String n, JSONObject m) {
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(cacheFile(n))) { o.write(m.toString().getBytes("UTF-8")); }
        catch (Exception ignored) { }
    }

    private JSONObject readCache(String n) {
        java.io.File f = cacheFile(n);
        if (!f.exists() || f.length() > 4_000_000) return null;
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int r = 0; while (r < b.length) { int k = in.read(b, r, b.length - r); if (k < 0) break; r += k; }
            return new JSONObject(new String(b, 0, r, "UTF-8"));
        } catch (Exception e) { return null; }
    }

    private boolean loadCache() {
        JSONObject a = readCache("apps.json"), st = readCache("state.json"), q = readCache("quick.json");
        if (a == null && st == null) return false;
        if (a != null) buildApps(a.optJSONArray("apps"));
        if (st != null) state(st);
        if (q != null) quick(q);
        return true;
    }

    @Override protected void onDestroy() {
        if (live == this) live = null;
        RemoteService.stop(this);
        if (conn != null) { conn.close(); conn = null; }
        super.onDestroy();
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        ui.removeCallbacks(closeIdle);
        RemoteService.stop(this);
        if (conn != null && authed && conn.isOpen()) {
            // legatura a ramas deschisa cat am fost in fundal
            send("fg");
            send("quick");
            setStatus(true, shortName(cur.optString("name")) + " · conectat");
            return;
        }
        if (!adding && !tvs.isEmpty()) { cur = savedTv(); show(homeScreen); connect(); }
        else { pairing = false; codeBox.setVisibility(View.GONE); show(connectScreen); search(); }
    }

    @Override protected void onStop() {
        super.onStop();
        started = false;
        ui.removeCallbacks(hideSnack);
        if (conn == null || !authed) { if (conn != null) { conn.close(); conn = null; } authed = false; return; }
        send("bg");
        // cu notificare: legatura ramane (Vol / Pauza din notificare); fara: se inchide dupa 30 s
        if (!RemoteService.start(this)) ui.postDelayed(closeIdle, 30_000);
    }

    private void askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("askedNotif", false)) {
            prefs.edit().putBoolean("askedNotif", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
    }

    @Override public void onBackPressed() {
        if (allLayer.getVisibility() == View.VISIBLE) { allLayer.setVisibility(View.GONE); return; }
        if (sheetLayer.getVisibility() == View.VISIBLE) { closeSheet(); return; }
        if (connectScreen.getVisibility() == View.VISIBLE && !tvs.isEmpty()) { select(savedTv()); return; }
        super.onBackPressed();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (authed && sheetLayer.getVisibility() == View.VISIBLE
                && (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) volume(k == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void show(View screen) {
        connectScreen.setVisibility(screen == connectScreen ? View.VISIBLE : View.GONE);
        homeScreen.setVisibility(screen == homeScreen ? View.VISIBLE : View.GONE);
        if (screen != homeScreen) { sheetLayer.setVisibility(View.GONE); allLayer.setVisibility(View.GONE); }
    }

    // ================================================================== legatura

    /** Se conecteaza la televizorul ales (cur). */
    private void connect() {
        ui.removeCallbacks(retry);
        if (conn != null) conn.close();
        authed = false; pairing = false; newToken = null;
        String host = cur.optString("host");
        conn = new Conn(host, tvs.contains(cur) ? cur : null, this);
        conn.open();
        setStatus(false, "Se conectează…");
        connectStatus.setText("Se conectează la " + host + "…");
    }

    private String deviceName() {
        String n = null;
        try { n = Settings.Global.getString(getContentResolver(), "device_name"); } catch (Exception ignored) { }
        if (TextUtils.isEmpty(n)) n = Build.MANUFACTURER.substring(0, 1).toUpperCase() + Build.MANUFACTURER.substring(1) + " " + Build.MODEL;
        return n;
    }

    @Override public void onConnected() {
        if (conn == null) return;
        conn.send("hello", "token", cur.optString("token"), "name", deviceName());
    }

    @Override public void onMessage(JSONObject m) {
        switch (m.optString("t")) {
            case "needpair":
                pairing = true;
                show(connectScreen);
                connectStatus.setText("Televizorul cere un cod. Uită-te pe ecranul lui.");
                conn.send("pair", "name", deviceName());
                break;
            case "code?":
                codeBox.setVisibility(View.VISIBLE);
                codeField.setText("");
                codeField.requestFocus();
                showKeyboard(codeField);
                break;
            case "badcode":
                codeField.setText("");
                connectStatus.setText("Cod greșit. Încearcă din nou.");
                break;
            case "token":
                newToken = m.optString("token");
                break;
            case "ok":
                authed = true; pairing = false;
                welcome(m);
                codeBox.setVisibility(View.GONE);
                hideKeyboard(codeField);
                failCount = 0;
                setStatus(true, shortName(m.optString("name")) + " · conectat");
                show(homeScreen);
                conn.send("apps");
                conn.send("quick");
                askNotifications();
                if (!m.optBoolean("ime", true)) toast("Pe televizor lipsește o permisiune pentru tastatură");
                break;
            case "state": state(m); saveCache("state.json", m); break;
            case "vol": volState(m); RemoteService.refresh(); break;
            case "apps": buildApps(m.optJSONArray("apps")); saveCache("apps.json", m); break;
            case "quick": quick(m); saveCache("quick.json", m); break;
            case "allapps": showAll(m.optJSONArray("apps")); break;
            case "editor":
                if (!started) break; // in fundal: nu deschidem tastatura
                setKbdText(m.optString("text"));
                openSheet(T_KBD);
                kbd.requestFocus();
                kbd.setSelection(kbd.length());
                showKeyboard(kbd);
                break;
            case "noeditor":
                tvText.setText("Niciun câmp de text deschis pe televizor");
                break;
        }
    }

    /** Conectat: pastram televizorul in lista, cu functiile lui. */
    private void welcome(JSONObject m) {
        String id = m.optString("id");
        JSONObject e = null;
        if (!id.isEmpty()) for (JSONObject o : tvs) if (id.equals(o.optString("id"))) e = o;
        if (e == null) e = !cur.optString("id").isEmpty() && !cur.optString("id").equals(id) ? fresh(conn.host) : cur;
        try {
            if (newToken != null) e.put("token", newToken);
            else if (e != cur) e.put("token", cur.optString("token"));
            e.put("host", conn.host).put("name", m.optString("name")).put("id", id).put("model", m.optString("model"));
            e.remove("caps");
            if (m.optJSONArray("caps") != null) e.put("caps", m.optJSONArray("caps"));
        } catch (Exception ignored) { }
        newToken = null; adding = false;
        if (!tvs.contains(e)) tvs.add(e);
        cur = e;
        saveTvs();
        resetUi();
        loadCache();
    }

    @Override public void onClosed(String why) {
        authed = false;
        if (!started) { RemoteService.stop(this); conn = null; return; }
        if (homeScreen.getVisibility() == View.VISIBLE) {
            failCount++;
            String n = shortName(cur.optString("name"));
            setStatus(false, failCount >= 4 ? n + " nu răspunde" : n + " · reîncerc…");
            if (Conn.MOVED.equals(why) || failCount % 4 == 1) relocate();
            else { ui.removeCallbacks(retry); ui.postDelayed(retry, failCount >= 4 ? 6000 : 3000); }
        } else {
            connectStatus.setText(why + ". Caut din nou…");
            if (!pairing) ui.postDelayed(() -> { if (started && !authed && !pairing && connectScreen.getVisibility() == View.VISIBLE) search(); }, 1500);
        }
    }

    private static String shortName(String n) { return n == null || n.isEmpty() ? "Televizor" : n.split(" ")[0]; }

    // ================================================================== ecran: conectare

    private void buildConnect() {
        connectScreen = new ScrollView(this);
        LinearLayout c = col(px(24), px(28), px(24), px(28), px(22));
        connectScreen.addView(c);
        LinearLayout head = col(0, 0, 0, 0, px(6));
        head.addView(kicker("TV LITE REMOTE"));
        head.addView(tv("Conectare la televizor", 26, TEXT, false));
        head.addView(tv("Telefonul și televizorul trebuie să fie pe același Wi-Fi. Pe televizor trebuie să fie pornit TV Lite 2.", 14, MUTED, false));
        c.addView(head);

        LinearLayout foundHead = row(px(8));
        foundHead.setGravity(Gravity.CENTER_VERTICAL);
        foundHead.addView(section("Televizoare găsite"), lp(0, -2, 1));
        View refresh = iconBtn(Ico.K.REFRESH, CARD2, TEXT, 44, "Caută din nou", v -> search());
        foundHead.addView(refresh);
        c.addView(foundHead);
        foundList = col(0, 0, 0, 0, px(10));
        c.addView(foundList);
        connectStatus = tv("Caut televizorul…", 14, MUTED, false);
        c.addView(connectStatus);

        codeBox = col(px(16), px(16), px(16), px(16), px(12));
        codeBox.setBackground(round(CARD, 16));
        codeBox.addView(tv("Scrie codul care apare pe televizor", 16, TEXT, true));
        codeField = new EditText(this);
        codeField.setInputType(InputType.TYPE_CLASS_NUMBER);
        codeField.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        codeField.setTextSize(34);
        codeField.setLetterSpacing(0.5f);
        codeField.setGravity(Gravity.CENTER);
        codeField.setTextColor(TEXT);
        codeField.setHintTextColor(DIM);
        codeField.setHint("····");
        codeField.setBackground(stroke(DEEP, ACCENT, 14));
        codeField.setPadding(px(12), px(10), px(12), px(10));
        codeField.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                if (s.length() == 4 && conn != null) { conn.send("code", "code", s.toString()); connectStatus.setText("Verific codul…"); }
            }
        });
        codeBox.addView(codeField, lp(-1, px(72), 0));
        codeBox.addView(tv("Codul se cere doar prima dată. După aceea telefonul se conectează singur.", 13, MUTED, false));
        codeBox.setVisibility(View.GONE);
        c.addView(codeBox);

        LinearLayout manual = col(px(16), px(16), px(16), px(16), px(10));
        manual.setBackground(round(CARD, 16));
        manual.addView(tv("Nu apare? Scrie adresa televizorului", 15, TEXT2, true));
        LinearLayout ipRow = row(px(10));
        ipField = new EditText(this);
        ipField.setInputType(InputType.TYPE_CLASS_PHONE);
        ipField.setHint("192.168.0.213");
        ipField.setTextColor(TEXT); ipField.setHintTextColor(DIM); ipField.setTextSize(17);
        ipField.setBackground(stroke(DEEP, LINE, 14));
        ipField.setPadding(px(14), 0, px(14), 0);
        ipRow.addView(ipField, lp(0, px(52), 1));
        ipRow.addView(pill("Conectează", ACCENT, ON_ACCENT, v -> {
            String ip = ipField.getText().toString().trim();
            if (!ip.isEmpty()) { hideKeyboard(ipField); try { pick(new JSONObject().put("host", ip)); } catch (Exception ignored) { } }
        }), lp(-2, px(52), 0));
        manual.addView(ipRow);
        c.addView(manual);
        root.addView(connectScreen, new FrameLayout.LayoutParams(-1, -1));
    }

    private void search() {
        connectStatus.setText("Caut televizorul în rețea…");
        foundList.removeAllViews();
        Conn.discover(true, this::onFound);
    }

    private void onFound(java.util.List<JSONObject> found) {
        if (!started || authed || pairing || connectScreen.getVisibility() != View.VISIBLE) return;
        foundList.removeAllViews();
        if (found.isEmpty()) {
            connectStatus.setText("N-am găsit niciun televizor. Verifică să fie pornit și pe același Wi-Fi, apoi apasă pe săgeata rotundă.");
            return;
        }
        for (final JSONObject f : found) {
            LinearLayout r = row(px(14));
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(px(14), px(14), px(14), px(14));
            r.setBackground(ripple(CARD, 16));
            ImageView ic = new ImageView(this);
            ic.setImageDrawable(new Ico(Ico.K.TV, TEXT, px(24)));
            ic.setScaleType(ImageView.ScaleType.CENTER);
            ic.setBackground(round(0xFF2C3540, 12));
            r.addView(ic, lp(px(44), px(44), 0));
            LinearLayout t = col(0, 0, 0, 0, px(2));
            t.addView(tv(f.optString("name"), 16, TEXT, true));
            boolean known = false;
            for (JSONObject o : tvs) known |= Conn.same(o, f);
            t.addView(tv((known ? "Deja adăugat · " : "TV Lite 2 · ") + f.optString("host"), 13, MUTED, false));
            r.addView(t, lp(0, -2, 1));
            r.setOnClickListener(v -> pick(f));
            foundList.addView(r);
        }
        boolean auto = found.size() == 1 && tvs.isEmpty();
        connectStatus.setText(auto ? "Mă conectez…" : "Alege televizorul.");
        if (auto) pick(found.get(0));
    }

    // ================================================================== ecran: acasa

    private void buildHome() {
        homeScreen = new FrameLayout(this);
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout c = col(px(20), px(20), px(20), px(24), px(20));
        sc.addView(c);

        LinearLayout head = row(px(10));
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout hl = col(0, 0, 0, 0, px(2));
        hl.addView(kicker("TV LITE REMOTE"));
        greeting = tv("Bună seara", 24, TEXT, false);
        hl.addView(greeting);
        head.addView(hl, lp(0, -2, 1));
        LinearLayout pill = row(px(8));
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(px(12), px(8), px(12), px(8));
        pill.setBackground(ripple(CARD, 20));
        statusDot = new View(this);
        statusDot.setBackground(round(GREEN, 4));
        pill.addView(statusDot, lp(px(8), px(8), 0));
        statusText = tv("conectat", 13, TEXT2, false);
        pill.addView(statusText);
        pill.setOnClickListener(v -> tvMenu());
        pill.setOnLongClickListener(v -> {
            forgetMenu();
            return true;
        });
        head.addView(pill);
        c.addView(head);

        nowBox = col(0, 0, 0, 0, px(10));
        nowBox.addView(section("Pe televizor acum"));
        LinearLayout card = row(px(14));
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(12), px(12), px(12), px(12));
        card.setBackground(ripple(CARD, 18));
        nowImg = new ImageView(this);
        nowImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        nowImg.setClipToOutline(true);
        nowImg.setBackground(round(0xFF2C3540, 10));
        card.addView(nowImg, lp(px(112), px(63), 0));
        LinearLayout nt = col(0, 0, 0, 0, px(4));
        TextView k = tv("SMARTTUBE · CONTINUĂ", 11, 0xFFFF9D93, true);
        k.setLetterSpacing(0.12f);
        nt.addView(k);
        nowTitle = tv("", 15, TEXT, true);
        nowTitle.setMaxLines(2); nowTitle.setEllipsize(TextUtils.TruncateAt.END);
        nt.addView(nowTitle);
        nowSub = tv("", 12, MUTED, false);
        nt.addView(nowSub);
        FrameLayout bar = new FrameLayout(this);
        bar.setBackground(round(0xFF2C3540, 2));
        nowFill = new View(this);
        nowFill.setBackground(round(ACCENT, 2));
        bar.addView(nowFill, new FrameLayout.LayoutParams(0, -1));
        LinearLayout.LayoutParams bp = lp(-1, px(4), 0); bp.topMargin = px(4);
        nt.addView(bar, bp);
        card.addView(nt, lp(0, -2, 1));
        card.setOnClickListener(v -> { send("cont"); toast("Continuă în SmartTube pe televizor"); });
        nowBox.addView(card);
        nowBox.setVisibility(View.GONE);
        c.addView(nowBox);

        LinearLayout apps = col(0, 0, 0, 0, px(10));
        apps.addView(section("Aplicații favorite"));
        appsBox = col(0, 0, 0, 0, px(12));
        apps.addView(appsBox);
        c.addView(apps);

        LinearLayout src = col(0, 0, 0, 0, px(10));
        srcTitle = section("Surse");
        src.addView(srcTitle);
        srcBox = col(0, 0, 0, 0, px(8));
        src.addView(srcBox);
        c.addView(src);
        buildSources();
        c.addView(buildQuick());

        FrameLayout.LayoutParams scp = new FrameLayout.LayoutParams(-1, -1);
        scp.bottomMargin = px(96);
        homeScreen.addView(sc, scp);

        FrameLayout bottom = new FrameLayout(this);
        bottom.setBackgroundColor(BG);
        View line = new View(this);
        line.setBackgroundColor(0xFF222A33);
        bottom.addView(line, new FrameLayout.LayoutParams(-1, px(1), Gravity.TOP));
        LinearLayout ctl = row(px(10));
        ctl.setGravity(Gravity.CENTER);
        ctl.setBackground(ripple(ACCENT, 28));
        ImageView ci = new ImageView(this);
        ci.setImageDrawable(new Ico(Ico.K.REMOTE, ON_ACCENT, px(22)));
        ctl.addView(ci, lp(px(22), px(22), 0));
        ctl.addView(tv("Control", 17, ON_ACCENT, true));
        ctl.setOnClickListener(v -> openSheet(tab));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, px(56), Gravity.CENTER);
        cp.leftMargin = cp.rightMargin = px(20);
        bottom.addView(ctl, cp);
        homeScreen.addView(bottom, new FrameLayout.LayoutParams(-1, px(96), Gravity.BOTTOM));
        root.addView(homeScreen, new FrameLayout.LayoutParams(-1, -1));
    }

    @Override protected void onResume() {
        super.onResume();
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        greeting.setText(h >= 5 && h < 11 ? "Bună dimineața" : h < 18 && h >= 11 ? "Bună ziua" : "Bună seara");
    }

    private void setStatus(boolean ok, String s) {
        statusText.setText(s + "  ▾");
        statusDot.setBackground(round(ok ? GREEN : 0xFFE8A33A, 4));
    }

    private void state(JSONObject m) {
        volState(m);
        JSONArray s = m.optJSONArray("sources");
        if (s != null) sources = s;
        curSrc = m.optString("cur", "");
        lastCh = m.optString("iptv", "");
        buildSources();
        JSONObject st = m.optJSONObject("st");
        if (st == null) { nowBox.setVisibility(View.GONE); return; }
        nowBox.setVisibility(View.VISIBLE);
        nowTitle.setText(st.optString("title"));
        long pos = st.optLong("pos"), dur = st.optLong("dur");
        nowSub.setText(st.optString("sub") + (dur > 0 ? " · rămas la " + time(pos) + " din " + time(dur) : ""));
        final float frac = dur > 0 ? Math.min(1f, pos / (float) dur) : 0;
        nowFill.post(() -> {
            ViewGroup.LayoutParams p = nowFill.getLayoutParams();
            p.width = (int) (((View) nowFill.getParent()).getWidth() * frac);
            nowFill.setLayoutParams(p);
        });
        String img = st.optString("img", "");
        if (!img.isEmpty()) {
            try { byte[] b = Base64.decode(img, Base64.DEFAULT); nowImg.setImageBitmap(BitmapFactory.decodeByteArray(b, 0, b.length)); }
            catch (Exception ignored) { }
        }
    }

    private static String time(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    private void buildApps(JSONArray list) {
        appsBox.removeAllViews();
        if (list == null) return;
        LinearLayout r = null;
        int n = 0;
        for (int i = 0; i <= list.length(); i++) {
            if (n % 4 == 0) { r = row(px(8)); appsBox.addView(r); }
            View tile;
            if (i == list.length()) {
                tile = appTile("Toate", null, v -> { send("apps", "all", true); toast("Încarc toate aplicațiile…"); });
            } else {
                final JSONObject a = list.optJSONObject(i);
                tile = appTile(a.optString("label"), a.optString("icon", ""), v -> launch(a.optString("pkg"), a.optString("label")));
                tile.setOnLongClickListener(v -> { favMenu(a, true); return true; });
            }
            r.addView(tile, lp(0, -2, 1));
            n++;
        }
        while (n % 4 != 0) { r.addView(new View(this), lp(0, 1, 1)); n++; }
    }

    private View appTile(String label, String icon, View.OnClickListener l) {
        LinearLayout t = col(0, px(4), 0, px(4), px(6));
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setBackground(ripple(0, 14));
        ImageView iv = new ImageView(this);
        if (icon == null) {
            iv.setImageDrawable(new Ico(Ico.K.APPS, TEXT, px(26)));
            iv.setScaleType(ImageView.ScaleType.CENTER);
            iv.setBackground(round(0xFF3A4552, 16));
        } else if (!icon.isEmpty()) {
            try { byte[] b = Base64.decode(icon, Base64.DEFAULT); iv.setImageBitmap(BitmapFactory.decodeByteArray(b, 0, b.length)); }
            catch (Exception ignored) { }
        }
        t.addView(iv, lp(px(56), px(56), 0));
        TextView tl = tv(label, 12, TEXT2, false);
        tl.setGravity(Gravity.CENTER);
        tl.setMaxLines(2); tl.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(tl, lp(-1, -2, 0));
        t.setOnClickListener(l);
        return t;
    }

    /** Tii apasat pe o aplicatie: o adaugi / scoti din favoritele de pe televizor. */
    private void favMenu(final JSONObject a, final boolean isFav) {
        if (!authed) { toast("Nu sunt conectat la televizor"); return; }
        final String pkg = a.optString("pkg"), label = a.optString("label");
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(label)
                .setItems(new String[]{isFav ? "Scoate din favoritele televizorului" : "Adaugă la favoritele televizorului", "Deschide pe televizor"}, (d, w) -> {
                    if (w == 0) {
                        send("fav", "pkg", pkg, "on", !isFav);
                        try { a.put("fav", isFav ? -1 : 99); } catch (Exception ignored) { }
                        toast(isFav ? label + " scos din favorite" : label + " adăugat la favorite");
                    } else launch(pkg, label);
                }).show();
    }

    private void launch(String pkg, String label) {
        send("launch", "pkg", pkg);
        toast("Se deschide " + label + " pe televizor");
        allLayer.setVisibility(View.GONE);
    }

    private void buildSources() {
        srcBox.removeAllViews();
        final boolean src = has("src");
        srcTitle.setText(src ? "Surse" : "TV și setări");
        java.util.List<String[]> items = new java.util.ArrayList<>(); // nume, subtitlu, id ("pkg:" pentru aplicatii)
        items.add(new String[]{"TV Online", lastCh.isEmpty() ? "canale internet" : lastCh, "iptv"});
        if (!src) { /* TV box: fara antena / HDMI */ }
        else if (sources.length() == 0) {
            items.add(new String[]{"TV", "antenă", "0"}); items.add(new String[]{"AV", "", "1"});
            items.add(new String[]{"HDMI 1", "", "2"}); items.add(new String[]{"HDMI 2", "", "3"});
        } else for (int i = 0; i < sources.length(); i++) {
            JSONObject s = sources.optJSONObject(i);
            String n = s.optString("name");
            items.add(new String[]{n, "TV".equalsIgnoreCase(n) ? "antenă" : "", String.valueOf(s.optInt("id"))});
        }
        items.add(new String[]{"Android", "ecran start", "pkg:home"});
        items.add(new String[]{"Setări", src ? "televizor" : "TV box", "pkg:settings"});
        LinearLayout r = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % 3 == 0) { r = row(px(8)); srcBox.addView(r); }
            final String[] it = items.get(i);
            boolean on = !curSrc.isEmpty() && curSrc.equalsIgnoreCase(it[0]);
            LinearLayout b = col(px(6), px(10), px(6), px(10), px(2));
            b.setGravity(Gravity.CENTER);
            b.setBackground(ripple(on ? SEL : CARD, 14));
            b.addView(tv(it[0], 15, TEXT, true));
            String sub = on ? "● pornit" : it[1];
            if (!sub.isEmpty()) b.addView(tv(sub, 11, on ? PINK : MUTED, false));
            b.setMinimumHeight(px(56));
            b.setOnClickListener(v -> {
                if (it[2].equals("iptv")) {
                    send("iptv");
                    curSrc = it[0]; buildSources();
                    toast("Pornește TV Online pe televizor");
                } else if (it[2].startsWith("pkg:")) {
                    send("launch", "pkg", it[2].substring(4));
                    toast(it[2].endsWith("settings") ? "Se deschid setările televizorului" : "Televizorul trece pe ecranul de start");
                    if (it[2].endsWith("home")) { curSrc = ""; buildSources(); }
                } else {
                    send("src", "id", Integer.parseInt(it[2]), "name", it[0]);
                    curSrc = it[0]; buildSources();
                    toast("Televizorul trece pe " + it[0]);
                }
            });
            r.addView(b, lp(0, -2, 1));
        }
        int rest = items.size() % 3;
        if (rest != 0) for (int i = rest; i < 3; i++) r.addView(new View(this), lp(0, 1, 1));
    }

    // ================================================================== panoul rapid: imagine si sunet

    private View buildQuick() {
        quickBox = col(0, 0, 0, 0, px(10));
        quickBox.addView(section("Imagine și sunet"));
        LinearLayout card = col(px(14), px(14), px(14), px(14), px(12));
        card.setBackground(round(CARD, 18));
        card.addView(tv("Mod imagine", 13, MUTED, false));
        android.widget.HorizontalScrollView ps = new android.widget.HorizontalScrollView(this);
        ps.setHorizontalScrollBarEnabled(false);
        picRow = row(px(8)); ps.addView(picRow); card.addView(ps);
        card.addView(tv("Mod sunet", 13, MUTED, false));
        android.widget.HorizontalScrollView ss = new android.widget.HorizontalScrollView(this);
        ss.setHorizontalScrollBarEnabled(false);
        sndRow = row(px(8)); ss.addView(sndRow); card.addView(ss);
        LinearLayout bl = row(px(8));
        bl.setGravity(Gravity.CENTER_VERTICAL);
        ImageView sun = new ImageView(this);
        sun.setImageDrawable(new Ico(Ico.K.SUN, MUTED, px(20)));
        bl.addView(sun, lp(px(22), px(22), 0));
        bl.addView(tv("Lumină de fundal", 13, MUTED, false), lp(0, -2, 1));
        brightLabel = tv("–", 13, TEXT, true);
        bl.addView(brightLabel);
        card.addView(bl);
        brightBar = new android.widget.SeekBar(this);
        brightBar.setMax(100);
        brightBar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        brightBar.setThumbTintList(ColorStateList.valueOf(ACCENT));
        brightBar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            long last;
            public void onProgressChanged(android.widget.SeekBar b, int v, boolean user) {
                if (!user) return;
                brightLabel.setText(String.valueOf(v));
                long now = SystemClock.uptimeMillis();
                if (now - last > 150) { last = now; send("bklt", "v", Math.max(5, v)); }
            }
            public void onStartTrackingTouch(android.widget.SeekBar b) { brightTouch = true; }
            public void onStopTrackingTouch(android.widget.SeekBar b) { brightTouch = false; send("bklt", "v", Math.max(5, b.getProgress())); }
        });
        card.addView(brightBar, lp(-1, px(36), 0));
        blBtn = pill("Stinge ecranul (rămâne sunetul)", CARD2, TEXT, v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            backlightOn = !backlightOn;
            send("bl", "on", backlightOn);
            drawBl();
            toast(backlightOn ? "Ecranul televizorului se aprinde" : "Ecranul televizorului se stinge; sunetul continuă");
        });
        card.addView(blBtn, lp(-1, px(48), 0));
        quickBox.addView(card);
        quickBox.setVisibility(View.GONE);
        return quickBox;
    }

    private void drawBl() {
        blBtn.setText(backlightOn ? "Stinge ecranul (rămâne sunetul)" : "Aprinde ecranul");
        blBtn.setBackground(ripple(backlightOn ? CARD2 : SEL, 14));
        blBtn.setTextColor(backlightOn ? TEXT : PINK);
    }

    private void quick(JSONObject m) {
        chips(picRow, m.optJSONArray("pic"), m.optString("picCur"), "pic");
        chips(sndRow, m.optJSONArray("snd"), m.optString("sndCur"), "snd");
        int b = m.optInt("bklt", -1);
        if (!brightTouch) { brightBar.setEnabled(b >= 0); if (b >= 0) brightBar.setProgress(b); brightLabel.setText(b >= 0 ? String.valueOf(b) : "–"); }
        backlightOn = m.optBoolean("bl", true);
        drawBl();
        quickBox.setVisibility(has("pic") && (m.optJSONArray("pic") != null && m.optJSONArray("pic").length() > 0 || b >= 0) ? View.VISIBLE : View.GONE);
    }

    private void chips(LinearLayout row, JSONArray opts, String cur, final String cmd) {
        row.removeAllViews();
        if (opts == null) return;
        for (int i = 0; i < opts.length(); i++) {
            final JSONObject o = opts.optJSONObject(i);
            boolean on = o.optString("id").equals(cur);
            TextView t = tv(o.optString("name"), 14, on ? ON_ACCENT : TEXT, on);
            t.setGravity(Gravity.CENTER);
            t.setPadding(px(16), 0, px(16), 0);
            t.setBackground(ripple(on ? ACCENT : CARD2, 18));
            t.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                send(cmd, "id", o.optString("id"));
                for (int j = 0; j < row.getChildCount(); j++) {
                    TextView x = (TextView) row.getChildAt(j);
                    boolean sel = x == v;
                    x.setBackground(ripple(sel ? ACCENT : CARD2, 18));
                    x.setTextColor(sel ? ON_ACCENT : TEXT);
                }
            });
            row.addView(t, lp(-2, px(40), 0));
        }
    }

    // ================================================================== toate aplicatiile

    private void buildAll() {
        allLayer = new FrameLayout(this);
        allLayer.setBackgroundColor(BG);
        allLayer.setClickable(true);
        LinearLayout c = col(px(20), px(16), px(20), 0, px(14));
        LinearLayout head = row(px(10));
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout ht = col(0, 0, 0, 0, px(2));
        ht.addView(tv("Toate aplicațiile", 22, TEXT, false));
        ht.addView(tv("Ține apăsat ca s-o pui la favorite", 12, MUTED, false));
        head.addView(ht, lp(0, -2, 1));
        head.addView(iconBtn(Ico.K.CLOSE, CARD2, TEXT, 44, "Închide", v -> allLayer.setVisibility(View.GONE)));
        c.addView(head);
        ScrollView sc = new ScrollView(this);
        allGrid = col(0, 0, 0, px(24), px(14));
        sc.addView(allGrid);
        c.addView(sc, lp(-1, 0, 1));
        allLayer.addView(c, new FrameLayout.LayoutParams(-1, -1));
        allLayer.setVisibility(View.GONE);
        root.addView(allLayer, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showAll(JSONArray list) {
        allGrid.removeAllViews();
        if (list == null) return;
        LinearLayout r = null;
        for (int i = 0; i < list.length(); i++) {
            if (i % 4 == 0) { r = row(px(8)); allGrid.addView(r); }
            final JSONObject a = list.optJSONObject(i);
            View tile = appTile(a.optString("label"), a.optString("icon", ""), v -> launch(a.optString("pkg"), a.optString("label")));
            tile.setOnLongClickListener(v -> { favMenu(a, a.optInt("fav", -1) >= 0); return true; });
            r.addView(tile, lp(0, -2, 1));
        }
        if (r != null) for (int i = list.length() % 4; i > 0 && i < 4; i++) r.addView(new View(this), lp(0, 1, 1));
        allLayer.setVisibility(View.VISIBLE);
    }

    // ================================================================== panoul Control

    private void buildSheet() {
        sheetLayer = new FrameLayout(this);
        sheetLayer.setBackgroundColor(0x99050709);
        sheetLayer.setOnClickListener(v -> closeSheet());
        sheet = col(px(20), px(12), px(20), px(16), px(14));
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(SHEET);
        float r = 28 * dp;
        sb.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(sb);
        sheet.setClickable(true);

        LinearLayout head = row(px(10));
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv("Control", 18, TEXT, true), lp(0, -2, 1));
        head.addView(iconBtn(Ico.K.CLOSE, CARD2, TEXT, 44, "Închide controlul", v -> closeSheet()));
        sheet.addView(head);

        LinearLayout tabs = row(px(6));
        tabs.setPadding(px(4), px(4), px(4), px(4));
        tabs.setBackground(round(DEEP, 16));
        String[] names = {"Butoane", "Glisare", "Tastatură", "Mouse"};
        for (int i = 0; i < TABS; i++) {
            final int idx = i;
            TextView t = tv(names[i], 14, TEXT2, true);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> selectTab(idx));
            tabBtn[i] = t;
            t.setTextSize(13);
            tabs.addView(t, lp(0, px(40), 1));
        }
        sheet.addView(tabs);

        FrameLayout content = new FrameLayout(this);
        tabView[T_KEYS] = buildKeys();
        tabView[T_SWIPE] = buildSwipe();
        tabView[T_KBD] = buildKbd();
        tabView[T_MOUSE] = buildMouse();
        for (View v : tabView) content.addView(v, new FrameLayout.LayoutParams(-1, -1));
        sheet.addView(content, lp(-1, 0, 1));
        sheet.addView(buildVolume());

        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM);
        sheetLayer.addView(sheet, p);
        sheetLayer.addOnLayoutChangeListener((v, l, t, rr, b, ol, ot, orr, ob) -> fitSheet());
        sheetLayer.setVisibility(View.GONE);
        homeScreen.addView(sheetLayer, new FrameLayout.LayoutParams(-1, -1));
        int t0 = prefs.getInt("tab", T_KEYS);
        selectTab(t0 == T_KBD ? T_KEYS : Math.max(0, Math.min(TABS - 1, t0)));
    }

    /** Panoul ocupa cel mult 700dp de jos; deasupra ramane o margine prin care se vede ecranul de start. */
    private void fitSheet() {
        int h = sheetLayer.getHeight();
        if (h == 0) return;
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) sheet.getLayoutParams();
        int top = Math.max(px(24), h - px(700));
        if (p.topMargin != top) { p.topMargin = top; sheet.setLayoutParams(p); }
    }

    private void openSheet(int t) {
        if (!authed) { toast("Nu sunt conectat la televizor"); }
        selectTab(t);
        sheetLayer.setVisibility(View.VISIBLE);
    }

    private void closeSheet() {
        hideKeyboard(kbd);
        sheetLayer.setVisibility(View.GONE);
    }

    private void selectTab(int t) {
        tab = t;
        for (int i = 0; i < TABS; i++) {
            boolean on = i == t;
            tabBtn[i].setBackground(on ? round(ACCENT, 12) : null);
            tabBtn[i].setTextColor(on ? ON_ACCENT : TEXT2);
            tabView[i].setVisibility(on ? View.VISIBLE : View.GONE);
        }
        if (t != T_KBD) hideKeyboard(kbd);
        prefs.edit().putInt("tab", t).apply();
    }

    private View buildKeys() {
        LinearLayout c = col(0, px(4), 0, 0, px(18));
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout pad = new FrameLayout(this);
        pad.setBackground(round(CARD2, 120));
        int D = 240;
        pad.addView(arrow(Ico.K.UP, "up", "Sus"), fp(72, 72, (D - 72) / 2, 6));
        pad.addView(arrow(Ico.K.DOWN, "down", "Jos"), fp(72, 72, (D - 72) / 2, D - 78));
        pad.addView(arrow(Ico.K.LEFT, "left", "Stânga"), fp(72, 72, 6, (D - 72) / 2));
        pad.addView(arrow(Ico.K.RIGHT, "right", "Dreapta"), fp(72, 72, D - 78, (D - 72) / 2));
        TextView ok = tv("OK", 20, ON_ACCENT, true);
        ok.setGravity(Gravity.CENTER);
        ok.setBackground(ripple(ACCENT, 48));
        ok.setOnClickListener(v -> key(v, "ok", "OK"));
        pad.addView(ok, fp(96, 96, (D - 96) / 2, (D - 96) / 2));
        c.addView(pad, lp(px(D), px(D), 0));

        LinearLayout r = row(px(10));
        r.addView(keyBtn(Ico.K.BACK, "Înapoi", "back"), lp(0, px(52), 1));
        r.addView(keyBtn(Ico.K.HOME, "Acasă", "home"), lp(0, px(52), 1));
        r.addView(keyBtn(Ico.K.MENU, "Meniu", "menu"), lp(0, px(52), 1));
        c.addView(r, lp(-1, -2, 0));
        c.addView(mediaRow(), lp(-1, -2, 0));
        lastKey = tv("Apasă un buton: merge direct pe televizor", 13, MUTED, false);
        lastKey.setGravity(Gravity.CENTER);
        c.addView(lastKey, lp(-1, -2, 0));
        ScrollView sc = new ScrollView(this);
        sc.addView(c);
        return sc;
    }

    /** Pauza / Play si derulare (SmartTube): tastele media ale televizorului. */
    private View mediaRow() {
        LinearLayout r = row(px(10));
        r.addView(keyBtn(Ico.K.REW, "Înapoi", "rew"), lp(0, px(52), 1));
        View pp = keyBtn(Ico.K.PLAY, "Pauză", "play");
        pp.setBackground(ripple(SEL, 16));
        r.addView(pp, lp(0, px(52), 1));
        r.addView(keyBtn(Ico.K.FFWD, "Înainte", "ffwd"), lp(0, px(52), 1));
        return r;
    }

    private View arrow(Ico.K k, final String key, final String name) {
        ImageView b = new ImageView(this);
        b.setImageDrawable(new Ico(k, TEXT, px(30)));
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setBackground(ripple(0, 36));
        b.setContentDescription(name);
        b.setOnClickListener(v -> key(v, key, name.toLowerCase()));
        return b;
    }

    private View keyBtn(Ico.K k, String label, final String key) {
        LinearLayout b = row(px(6));
        b.setGravity(Gravity.CENTER);
        b.setBackground(ripple(CARD2, 16));
        ImageView i = new ImageView(this);
        i.setImageDrawable(new Ico(k, TEXT, px(18)));
        b.addView(i, lp(px(18), px(18), 0));
        b.addView(tv(label, 14, TEXT, false));
        b.setOnClickListener(v -> key(v, key, label));
        return b;
    }

    private void key(View v, String k, String name) {
        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        send("key", "k", k);
        lastKey.setText("Trimis la televizor: " + name);
    }

    private TextView swipeInfo;

    private View buildSwipe() {
        LinearLayout c = col(0, 0, 0, 0, px(12));
        Swipe pad = new Swipe(this);
        pad.setBackground(stroke(DEEP, 0xFF2A333D, 20));
        c.addView(pad, lp(-1, 0, 1));
        LinearLayout r = row(px(10));
        r.addView(keyBtn(Ico.K.BACK, "Înapoi", "back"), lp(0, px(52), 1));
        r.addView(keyBtn(Ico.K.HOME, "Acasă", "home"), lp(0, px(52), 1));
        r.addView(keyBtn(Ico.K.MENU, "Meniu", "menu"), lp(0, px(52), 1));
        c.addView(r);
        swipeInfo = tv("Glisează = săgeți · ține degetul la capăt = repetă · atinge = OK", 13, MUTED, false);
        swipeInfo.setGravity(Gravity.CENTER);
        c.addView(swipeInfo, lp(-1, -2, 0));
        return c;
    }

    /** Zona de glisare: sus/jos/stanga/dreapta = sageti, atingere = OK, degetul tinut la capat = repeta. */
    class Swipe extends View {
        float sx, sy;
        long down;
        String dir;
        boolean sent;
        final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG), hint = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        float flashA;
        String flashDir;
        final Runnable repeat = new Runnable() {
            @Override public void run() {
                if (dir == null) return;
                fire(dir);
                postDelayed(this, 150);
            }
        };

        Swipe(Context c) {
            super(c);
            hint.setColor(DIM); hint.setTextSize(13 * dp * getResources().getConfiguration().fontScale); hint.setTextAlign(Paint.Align.CENTER);
            arrow.setColor(0xFF3A4552); arrow.setStyle(Paint.Style.STROKE); arrow.setStrokeWidth(3 * dp); arrow.setStrokeCap(Paint.Cap.ROUND);
            glow.setColor(ACCENT); glow.setStyle(Paint.Style.STROKE); glow.setStrokeWidth(4 * dp); glow.setStrokeCap(Paint.Cap.ROUND);
        }

        private void fire(String d) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            send("key", "k", d);
            flashDir = d; flashA = 1; invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2, a = 14 * dp, m = 34 * dp;
            c.drawText("Glisează aici", cx, cy + 5 * dp, hint);
            String[] ds = {"up", "down", "left", "right"};
            for (String d : ds) {
                Paint p = d.equals(flashDir) && flashA > 0 ? glow : arrow;
                float x = d.equals("left") ? m : d.equals("right") ? w - m : cx, y = d.equals("up") ? m : d.equals("down") ? h - m : cy;
                if (d.equals("up")) { c.drawLine(x - a, y + a / 2, x, y - a / 2, p); c.drawLine(x, y - a / 2, x + a, y + a / 2, p); }
                if (d.equals("down")) { c.drawLine(x - a, y - a / 2, x, y + a / 2, p); c.drawLine(x, y + a / 2, x + a, y - a / 2, p); }
                if (d.equals("left")) { c.drawLine(x + a / 2, y - a, x - a / 2, y, p); c.drawLine(x - a / 2, y, x + a / 2, y + a, p); }
                if (d.equals("right")) { c.drawLine(x - a / 2, y - a, x + a / 2, y, p); c.drawLine(x + a / 2, y, x - a / 2, y + a, p); }
            }
            if (flashA > 0) { flashA -= 0.12f; postInvalidateOnAnimation(); }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    sx = e.getX(); sy = e.getY(); down = SystemClock.uptimeMillis(); dir = null; sent = false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    break;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getX() - sx, dy = e.getY() - sy, th = 36 * dp;
                    if (Math.abs(dx) < th && Math.abs(dy) < th) break;
                    String d = Math.abs(dx) > Math.abs(dy) ? (dx > 0 ? "right" : "left") : (dy > 0 ? "down" : "up");
                    if (!d.equals(dir)) {
                        removeCallbacks(repeat);
                        dir = d; sent = true;
                        fire(d);
                        postDelayed(repeat, 450);
                    }
                    // o noua glisare din locul in care e degetul acum (poti schimba directia fara sa ridici degetul)
                    if (Math.abs(dx) > th * 3 || Math.abs(dy) > th * 3) { sx = e.getX(); sy = e.getY(); }
                    break;
                }
                case MotionEvent.ACTION_UP:
                    removeCallbacks(repeat);
                    if (!sent && SystemClock.uptimeMillis() - down < 400) { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); send("key", "k", "ok"); flashDir = null; }
                    dir = null;
                    break;
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(repeat); dir = null; break;
            }
            return true;
        }
    }

    private View buildKbd() {
        LinearLayout c = col(0, 0, 0, 0, px(12));
        LinearLayout box = col(px(14), px(12), px(14), px(12), px(4));
        box.setBackground(round(CARD2, 14));
        box.addView(tv("Pe televizor", 12, MUTED, false));
        tvText = tv("Niciun câmp de text deschis pe televizor", 15, TEXT, false);
        tvText.setMaxLines(3); tvText.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(tvText);
        c.addView(box);
        c.addView(tv("Scrie aici, apare direct pe televizor", 13, MUTED, false));
        kbd = new EditText(this);
        kbd.setSingleLine(true);
        kbd.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        kbd.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        kbd.setTextColor(TEXT); kbd.setHintTextColor(DIM); kbd.setTextSize(17);
        kbd.setHint("ex: muzică de Crăciun");
        kbd.setBackground(stroke(DEEP, ACCENT, 14));
        kbd.setPadding(px(14), 0, px(14), 0);
        kbd.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { if (!suppress) typed(s.toString()); }
        });
        kbd.setOnEditorActionListener((v, action, ev) -> { send("enter"); toast("Trimis Enter"); return true; });
        c.addView(kbd, lp(-1, px(52), 0));
        LinearLayout r = row(px(8));
        r.addView(pill("Șterge tot", CARD2, TEXT, v -> { send("clear"); setKbdText(""); }), lp(0, px(48), 1));
        r.addView(pill("⌫ Șterge", CARD2, TEXT, v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            Editable e = kbd.getText();
            if (e.length() > 0) e.delete(e.length() - 1, e.length());
        }), lp(0, px(48), 1));
        r.addView(pill("Enter", ACCENT, ON_ACCENT, v -> { send("enter"); toast("Trimis Enter"); }), lp(0, px(48), 1));
        c.addView(r);
        LinearLayout info = row(px(10));
        info.setPadding(px(14), px(12), px(14), px(12));
        info.setBackground(round(0xFF1B2A22, 14));
        View dot = new View(this);
        dot.setBackground(round(GREEN, 4));
        LinearLayout.LayoutParams dp8 = lp(px(8), px(8), 0); dp8.topMargin = px(6);
        info.addView(dot, dp8);
        info.addView(tv("Tastatura de pe televizor e ascunsă cât timp e deschisă aplicația. Când un câmp de text apare pe televizor, tastatura se deschide singură aici.", 13, 0xFFCFE9D9, false), lp(0, -2, 1));
        c.addView(info);
        ScrollView sc = new ScrollView(this);
        sc.addView(c);
        return sc;
    }

    private void typed(String now) {
        int p = 0, max = Math.min(now.length(), sentText.length());
        while (p < max && now.charAt(p) == sentText.charAt(p)) p++;
        int del = sentText.length() - p;
        String ins = now.substring(p);
        if (del > 0 || !ins.isEmpty()) send("text", "del", del, "ins", ins);
        sentText = now;
        tvText.setText(now.isEmpty() ? "(gol)" : now);
    }

    private void setKbdText(String s) {
        suppress = true;
        kbd.setText(s);
        kbd.setSelection(s.length());
        suppress = false;
        sentText = s;
        tvText.setText(s.isEmpty() ? "(gol)" : s);
    }

    private View buildMouse() {
        LinearLayout c = col(0, 0, 0, 0, px(12));
        Pad pad = new Pad(this);
        pad.setBackground(stroke(DEEP, 0xFF2A333D, 20));
        c.addView(pad, lp(-1, 0, 1));
        LinearLayout r = row(px(8));
        r.addView(pill("Clic", ACCENT, ON_ACCENT, v -> { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); send("click"); }), lp(0, px(52), 1));
        scrollBtn = pill("Derulare", CARD2, TEXT, v -> {
            scrollMode = !scrollMode;
            scrollBtn.setBackground(ripple(scrollMode ? SEL : CARD2, 14));
            scrollBtn.setTextColor(scrollMode ? PINK : TEXT);
            mouseInfo.setText(scrollMode ? "Derulare: glisează sus/jos ca să derulezi pagina" : "Glisează ca să miști săgeata · atinge = clic · două degete = derulare");
        });
        r.addView(scrollBtn, lp(0, px(52), 1));
        r.addView(pill("Înapoi", CARD2, TEXT, v -> send("key", "k", "back")), lp(0, px(52), 1));
        c.addView(r);
        mouseInfo = tv("Glisează ca să miști săgeata · atinge = clic · două degete = derulare", 13, MUTED, false);
        mouseInfo.setGravity(Gravity.CENTER);
        c.addView(mouseInfo, lp(-1, -2, 0));
        return c;
    }

    /** Touchpad: misca sageata pe televizor, atingere = clic, doua degete = derulare. */
    class Pad extends View {
        float lx, ly, mx, my, sx, sy, moved, scrollAcc;
        long down, lastScroll;
        int fingers;
        float dotX = -1, dotY = -1;
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), hint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean queued;
        final Runnable flush = () -> {
            queued = false;
            if (Math.abs(mx) >= 1 || Math.abs(my) >= 1) {
                send("mv", "dx", Math.round(mx), "dy", Math.round(my));
                mx -= Math.round(mx); my -= Math.round(my);
            }
        };

        Pad(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE); ring.setStrokeWidth(2 * dp); ring.setColor(ACCENT);
            fill.setColor(0x59F2675C);
            hint.setColor(DIM); hint.setTextSize(13 * dp * getResources().getConfiguration().fontScale); hint.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas c) {
            c.drawText("Touchpad", getWidth() / 2f, 28 * dp, hint);
            if (dotX >= 0) { c.drawCircle(dotX, dotY, 18 * dp, fill); c.drawCircle(dotX, dotY, 18 * dp, ring); }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lx = sx = e.getX(); ly = sy = e.getY(); moved = 0; down = SystemClock.uptimeMillis(); fingers = 1; scrollAcc = 0;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    fingers = Math.max(fingers, e.getPointerCount()); scrollAcc = 0;
                    break;
                case MotionEvent.ACTION_MOVE: {
                    float x = e.getX(), y = e.getY();
                    float dx = x - lx, dy = y - ly;
                    lx = x; ly = y;
                    moved += Math.abs(dx) + Math.abs(dy);
                    if (fingers >= 2 || scrollMode) {
                        scrollAcc += dy;
                        long now = SystemClock.uptimeMillis();
                        if (Math.abs(scrollAcc) > 24 * dp && now - lastScroll > 260) {
                            send("scroll", "dy", Math.round(scrollAcc / dp * 2));
                            scrollAcc = 0; lastScroll = now;
                        }
                    } else {
                        float speed = (float) Math.hypot(dx, dy) / dp;
                        float gain = 1.2f + Math.min(2.2f, speed / 6f);
                        mx += dx / dp * gain; my += dy / dp * gain;
                        // la cel mult 16 ms, fara amanare: pe ecrane de 120 Hz amanarea oprea sageata pana la ridicarea degetului
                        if (!queued) { queued = true; postDelayed(flush, 16); }
                    }
                    dotX = x; dotY = y; invalidate();
                    break;
                }
                case MotionEvent.ACTION_UP:
                    if (fingers == 1 && !scrollMode && moved < 12 * dp && SystemClock.uptimeMillis() - down < 260) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        send("click");
                    }
                    removeCallbacks(flush); flush.run();
                    break;
            }
            return true;
        }
    }

    private View buildVolume() {
        LinearLayout c = col(0, px(12), 0, 0, px(6));
        View line = new View(this);
        line.setBackgroundColor(LINE);
        LinearLayout r = row(px(10));
        r.setGravity(Gravity.CENTER_VERTICAL);
        muteBtn = new TextView(this);
        muteBtn.setGravity(Gravity.CENTER);
        muteBtn.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); send("mute"); });
        muteBtn.setContentDescription("Mut");
        r.addView(muteBtn, lp(px(52), px(52), 0));
        r.addView(pill("−", CARD2, TEXT, v -> volume(-1)), lp(px(52), px(52), 0));
        LinearLayout mid = col(0, 0, 0, 0, px(6));
        LinearLayout lab = row(0);
        lab.addView(tv("Volum TV", 13, MUTED, false), lp(0, -2, 1));
        volLabel = tv("–", 13, TEXT, true);
        lab.addView(volLabel);
        mid.addView(lab);
        FrameLayout track = new FrameLayout(this);
        track.setBackground(round(0xFF2C3540, 4));
        volFill = new View(this);
        volFill.setBackground(round(ACCENT, 4));
        track.addView(volFill, new FrameLayout.LayoutParams(0, -1));
        volTrack = track;
        mid.addView(track, lp(-1, px(8), 0));
        r.addView(mid, lp(0, -2, 1));
        r.addView(pill("+", CARD2, TEXT, v -> volume(1)), lp(px(52), px(52), 0));
        c.addView(line, lp(-1, px(1), 0));
        c.addView(r);
        TextView note = tv("Merg și butoanele de volum de pe marginea telefonului", 12, DIM, false);
        note.setGravity(Gravity.CENTER);
        c.addView(note, lp(-1, -2, 0));
        drawVol();
        return c;
    }

    private void volume(int d) {
        send("vol", "d", d);
        if (!muted) { vol = Math.max(0, Math.min(volMax, vol + d)); drawVol(); }
    }

    private void volState(JSONObject m) {
        if (!m.has("v")) return;
        vol = m.optInt("v"); volMax = Math.max(1, m.optInt("max", 100)); muted = m.optBoolean("mute");
        drawVol();
    }

    private void drawVol() {
        volLabel.setText(muted ? "mut" : String.valueOf(vol));
        muteBtn.setBackground(ripple(muted ? ACCENT : CARD2, 16));
        muteBtn.setCompoundDrawablesWithIntrinsicBounds(new Ico(Ico.K.MUTE, muted ? ON_ACCENT : TEXT, px(22)), null, null, null);
        muteBtn.setPadding(px(15), 0, 0, 0);
        final float f = muted ? 0 : vol / (float) volMax;
        volTrack.post(() -> {
            ViewGroup.LayoutParams p = volFill.getLayoutParams();
            p.width = (int) (volTrack.getWidth() * f);
            volFill.setLayoutParams(p);
        });
    }

    // ================================================================== ajutoare

    private void send(String t, Object... kv) { if (conn != null && authed) conn.send(t, kv); }

    private void toast(String s) {
        snack.setText(s);
        snack.setVisibility(View.VISIBLE);
        snack.bringToFront();
        ui.removeCallbacks(hideSnack);
        ui.postDelayed(hideSnack, 1800);
    }

    private final Runnable hideSnack = () -> snack.setVisibility(View.GONE);

    private void showKeyboard(View v) {
        v.post(() -> ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(v, InputMethodManager.SHOW_IMPLICIT));
    }

    private void hideKeyboard(View v) {
        if (v != null) ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    int px(float v) { return Math.round(v * dp); }

    private LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }

    private FrameLayout.LayoutParams fp(int w, int h, int x, int y) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(px(w), px(h));
        p.leftMargin = px(x); p.topMargin = px(y);
        return p;
    }

    private LinearLayout col(int l, int t, int r, int b, int gap) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(l, t, r, b);
        if (gap > 0) c.setDividerDrawable(space(gap)); c.setShowDividers(gap > 0 ? LinearLayout.SHOW_DIVIDER_MIDDLE : LinearLayout.SHOW_DIVIDER_NONE);
        return c;
    }

    private LinearLayout row(int gap) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.HORIZONTAL);
        if (gap > 0) { c.setDividerDrawable(space(gap)); c.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE); }
        return c;
    }

    private static Drawable space(int px) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0);
        d.setSize(px, px);
        return d;
    }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif" + (bold ? "-medium" : ""), Typeface.NORMAL));
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private TextView kicker(String s) {
        TextView t = tv(s, 12, MUTED, false);
        t.setLetterSpacing(0.16f);
        return t;
    }

    private TextView section(String s) { return tv(s, 15, MUTED, true); }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusDp * dp);
        return d;
    }

    private GradientDrawable stroke(int color, int line, float radiusDp) {
        GradientDrawable d = round(color, radiusDp);
        d.setStroke(px(2), line);
        return d;
    }

    private Drawable ripple(int color, float radiusDp) {
        GradientDrawable mask = round(0xFFFFFFFF, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), color == 0 ? null : round(color, radiusDp), mask);
    }

    private TextView pill(String label, int bg, int fg, View.OnClickListener l) {
        TextView t = tv(label, label.length() <= 2 ? 24 : 14, fg, bg == ACCENT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(16), 0, px(16), 0);
        t.setBackground(ripple(bg, 14));
        t.setOnClickListener(l);
        return t;
    }

    private View iconBtn(Ico.K k, int bg, int fg, int sizeDp, String desc, View.OnClickListener l) {
        ImageView b = new ImageView(this);
        b.setImageDrawable(new Ico(k, fg, px(20)));
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setBackground(ripple(bg, sizeDp / 2f));
        b.setContentDescription(desc);
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(px(sizeDp), px(sizeDp)));
        return b;
    }
}
