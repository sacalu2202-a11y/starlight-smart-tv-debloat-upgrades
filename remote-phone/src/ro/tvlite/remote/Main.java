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
import java.util.Map;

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
    private TextView snack;

    // control
    private FrameLayout sheetLayer, allLayer;
    private LinearLayout sheet, allGrid;
    private final TextView[] tabBtn = new TextView[3];
    private final View[] tabView = new View[3];
    private int tab;
    private TextView lastKey, mouseInfo, tvText, volLabel;
    private EditText kbd;
    private boolean suppress;
    private String sentText = "";
    private View volFill, volTrack;
    private TextView muteBtn, scrollBtn;
    private int vol, volMax = 100;
    private boolean muted, scrollMode;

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
        show(connectScreen);
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        String host = prefs.getString("host", "");
        if (!host.isEmpty() && !prefs.getString("token", "").isEmpty()) connectTo(host);
        else { show(connectScreen); search(); }
    }

    @Override protected void onStop() {
        super.onStop();
        started = false;
        ui.removeCallbacksAndMessages(null);
        if (conn != null) { conn.close(); conn = null; }
        authed = false;
    }

    @Override public void onBackPressed() {
        if (allLayer.getVisibility() == View.VISIBLE) { allLayer.setVisibility(View.GONE); return; }
        if (sheetLayer.getVisibility() == View.VISIBLE) { closeSheet(); return; }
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

    private void connectTo(String host) {
        if (conn != null) conn.close();
        authed = false;
        conn = new Conn(host, this);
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
        conn.send("hello", "token", prefs.getString("token", ""), "name", deviceName());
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
                prefs.edit().putString("token", m.optString("token")).putString("host", conn.host).apply();
                break;
            case "ok":
                authed = true; pairing = false;
                prefs.edit().putString("host", conn.host).putString("tvName", m.optString("name")).apply();
                codeBox.setVisibility(View.GONE);
                hideKeyboard(codeField);
                setStatus(true, shortName(m.optString("name")) + " · conectat");
                show(homeScreen);
                conn.send("apps");
                if (!m.optBoolean("ime", true)) toast("Pe televizor lipsește o permisiune pentru tastatură");
                break;
            case "state": state(m); break;
            case "vol": volState(m); break;
            case "apps": buildApps(m.optJSONArray("apps")); break;
            case "allapps": showAll(m.optJSONArray("apps")); break;
            case "editor":
                setKbdText(m.optString("text"));
                openSheet(1);
                kbd.requestFocus();
                kbd.setSelection(kbd.length());
                showKeyboard(kbd);
                break;
            case "noeditor":
                tvText.setText("Niciun câmp de text deschis pe televizor");
                break;
        }
    }

    @Override public void onClosed(String why) {
        authed = false;
        if (!started) return;
        if (homeScreen.getVisibility() == View.VISIBLE) {
            setStatus(false, "deconectat · reîncerc…");
            ui.postDelayed(() -> { if (started && !authed) connectTo(prefs.getString("host", "")); }, 3000);
        } else {
            connectStatus.setText(why + ". Caut din nou…");
            if (!pairing) search();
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
        ipField.setText(prefs.getString("host", ""));
        ipField.setTextColor(TEXT); ipField.setHintTextColor(DIM); ipField.setTextSize(17);
        ipField.setBackground(stroke(DEEP, LINE, 14));
        ipField.setPadding(px(14), 0, px(14), 0);
        ipRow.addView(ipField, lp(0, px(52), 1));
        ipRow.addView(pill("Conectează", ACCENT, ON_ACCENT, v -> {
            String ip = ipField.getText().toString().trim();
            if (!ip.isEmpty()) { hideKeyboard(ipField); connectTo(ip); }
        }), lp(-2, px(52), 0));
        manual.addView(ipRow);
        c.addView(manual);
        root.addView(connectScreen, new FrameLayout.LayoutParams(-1, -1));
    }

    private void search() {
        connectStatus.setText("Caut televizorul în rețea…");
        foundList.removeAllViews();
        Conn.discover(this::onFound);
    }

    private void onFound(Map<String, String> tvs) {
        if (!started || authed) return;
        foundList.removeAllViews();
        if (tvs.isEmpty()) {
            connectStatus.setText("N-am găsit niciun televizor. Verifică să fie pornit și pe același Wi-Fi, apoi apasă pe săgeata rotundă.");
            return;
        }
        for (final Map.Entry<String, String> e : tvs.entrySet()) {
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
            t.addView(tv(e.getValue(), 16, TEXT, true));
            t.addView(tv("TV Lite 2 · " + e.getKey(), 13, MUTED, false));
            r.addView(t, lp(0, -2, 1));
            r.setOnClickListener(v -> connectTo(e.getKey()));
            foundList.addView(r);
        }
        connectStatus.setText(tvs.size() == 1 ? "Mă conectez…" : "Alege televizorul.");
        if (tvs.size() == 1) connectTo(tvs.keySet().iterator().next());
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
        pill.setOnClickListener(v -> { if (!authed) connectTo(prefs.getString("host", "")); else toast("Conectat la televizor. Ține apăsat ca să schimbi televizorul."); });
        pill.setOnLongClickListener(v -> {
            prefs.edit().remove("token").remove("host").apply();
            if (conn != null) { conn.close(); conn = null; }
            authed = false;
            show(connectScreen); search();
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
        src.addView(section("Surse"));
        srcBox = col(0, 0, 0, 0, px(8));
        src.addView(srcBox);
        c.addView(src);
        buildSources();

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
        statusText.setText(s);
        statusDot.setBackground(round(ok ? GREEN : 0xFFE8A33A, 4));
    }

    private void state(JSONObject m) {
        volState(m);
        JSONArray s = m.optJSONArray("sources");
        if (s != null && s.length() > 0) sources = s;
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

    private void launch(String pkg, String label) {
        send("launch", "pkg", pkg);
        toast("Se deschide " + label + " pe televizor");
        allLayer.setVisibility(View.GONE);
    }

    private void buildSources() {
        srcBox.removeAllViews();
        java.util.List<String[]> items = new java.util.ArrayList<>(); // nume, subtitlu, id ("pkg:" pentru aplicatii)
        items.add(new String[]{"TV Online", lastCh.isEmpty() ? "canale internet" : lastCh, "iptv"});
        if (sources.length() == 0) {
            items.add(new String[]{"TV", "antenă", "0"}); items.add(new String[]{"AV", "", "1"});
            items.add(new String[]{"HDMI 1", "", "2"}); items.add(new String[]{"HDMI 2", "", "3"});
        } else for (int i = 0; i < sources.length(); i++) {
            JSONObject s = sources.optJSONObject(i);
            String n = s.optString("name");
            items.add(new String[]{n, "TV".equalsIgnoreCase(n) ? "antenă" : "", String.valueOf(s.optInt("id"))});
        }
        items.add(new String[]{"Android", "ecran start", "pkg:home"});
        items.add(new String[]{"Setări", "televizor", "pkg:settings"});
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

    // ================================================================== toate aplicatiile

    private void buildAll() {
        allLayer = new FrameLayout(this);
        allLayer.setBackgroundColor(BG);
        allLayer.setClickable(true);
        LinearLayout c = col(px(20), px(16), px(20), 0, px(14));
        LinearLayout head = row(px(10));
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv("Toate aplicațiile", 22, TEXT, false), lp(0, -2, 1));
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
            r.addView(appTile(a.optString("label"), a.optString("icon", ""), v -> launch(a.optString("pkg"), a.optString("label"))), lp(0, -2, 1));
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
        String[] names = {"Butoane", "Tastatură", "Mouse"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView t = tv(names[i], 14, TEXT2, true);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> selectTab(idx));
            tabBtn[i] = t;
            tabs.addView(t, lp(0, px(40), 1));
        }
        sheet.addView(tabs);

        FrameLayout content = new FrameLayout(this);
        tabView[0] = buildKeys();
        tabView[1] = buildKbd();
        tabView[2] = buildMouse();
        for (View v : tabView) content.addView(v, new FrameLayout.LayoutParams(-1, -1));
        sheet.addView(content, lp(-1, 0, 1));
        sheet.addView(buildVolume());

        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM);
        sheetLayer.addView(sheet, p);
        sheetLayer.addOnLayoutChangeListener((v, l, t, rr, b, ol, ot, orr, ob) -> fitSheet());
        sheetLayer.setVisibility(View.GONE);
        homeScreen.addView(sheetLayer, new FrameLayout.LayoutParams(-1, -1));
        selectTab(0);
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
        for (int i = 0; i < 3; i++) {
            boolean on = i == t;
            tabBtn[i].setBackground(on ? round(ACCENT, 12) : null);
            tabBtn[i].setTextColor(on ? ON_ACCENT : TEXT2);
            tabView[i].setVisibility(on ? View.VISIBLE : View.GONE);
        }
        if (t != 1) hideKeyboard(kbd);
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
        lastKey = tv("Apasă un buton: merge direct pe televizor", 13, MUTED, false);
        lastKey.setGravity(Gravity.CENTER);
        c.addView(lastKey, lp(-1, -2, 0));
        ScrollView sc = new ScrollView(this);
        sc.addView(c);
        return sc;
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
        final Runnable flush = () -> {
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
                        removeCallbacks(flush); postDelayed(flush, 16);
                    }
                    dotX = x; dotY = y; invalidate();
                    break;
                }
                case MotionEvent.ACTION_UP:
                    if (fingers == 1 && !scrollMode && moved < 12 * dp && SystemClock.uptimeMillis() - down < 260) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        send("click");
                    }
                    flush.run();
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
