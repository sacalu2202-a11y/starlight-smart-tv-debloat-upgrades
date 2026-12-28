package ro.tvlite2;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** TV Lite 2: lansator usor pentru televizoare CVTE (MT5510), cu TV Online integrat,
 *  "Continua" live (canal online sau sursa TV/HDMI in fereastra mica), favorite, vreme si screensaver.
 *  Fara biblioteci externe si fara servicii proprii in fundal. */
public class Main extends Activity implements SurfaceHolder.Callback {
    static final String T = Tv.T;
    static final int BG = 0xFF0E1114, CARD = 0xFF1C2329, MUTED = 0xFF8FA0B0, SOFT = 0xFFA9B6C2, TXT = 0xFFE8EDF2;
    static final int HOME = 0, TV = 1;
    static final String[] DEFAULT_FAVS = {"org.smarttube.stable", "com.ottplay.ottplay", "org.localsend.localsend_app",
            "com.alphainventor.filemanager", "com.ecloud.eshare.server", "com.android.vending", "com.cvte.tv.media"};
    static final Locale RO = new Locale("ro", "RO");

    private final Handler ui = new Handler();
    private SharedPreferences prefs;
    private float dp;
    private Tv tv;
    private Channels chs;
    private List<Tv.Source> sources = new ArrayList<>();
    // semnal HDMI: rezultatul ultimei verificari, eticheta de pe butonul sursei
    private final java.util.Map<Integer, Boolean> sigMap = new java.util.HashMap<>();
    private final java.util.Map<Integer, TextView> srcSub = new java.util.HashMap<>();
    private AlertDialog sigDialog;
    private final List<App> apps = new ArrayList<>();

    // vederi
    private Hole root;
    private LinearLayout home, favRow, srcRow, panel, chFavRow;
    static final String FAV = "★ Favorite";
    interface PosAction { void run(int pos); }
    private FrameLayout quickLayer, wxLayer;
    private LinearLayout quickList, wxBody, netBox, chHead;
    private TextView netTop, netSub, quickNet, phTop, phSub;
    private LinearLayout phoneBox;
    private PhoneIcon phIcon;
    private boolean screenOff, okArmed, okPendingTv;
    private View quickReturn;
    private long lastRx = -1, lastRxT;
    private PosAction chListLong, gChLong;
    private SurfaceView sv;
    private FrameLayout tvLayer, saver, appsLayer, liveTile;
    private TextView clock, date, greet, wxTemp, wxCity, hint, ramText, saverText;
    private TextView liveKicker, liveTitle, liveEmpty, stTitle, stSub, info, infoSub, numBox, msg;
    private TextView svClock, svDate, svTemp, svText;
    private LinearLayout svDays, saverBox, liveStrip, infoBox;
    private View stBar, stBarBg;
    private ImageView stThumb;
    private ListView catList, chList, gCat, gCh, gDay;
    private FrameLayout guideLayer;
    private TextView gtKick, gtTitle, gtSub, gChName, gDesc, gClock;
    private Epg epg = new Epg();
    private List<Channels.Ch> gChannels = new ArrayList<>();
    private List<String> gCatNames = new ArrayList<>();
    private boolean epgLoading;
    private GridView allGrid;

    // stare
    private int mode = HOME;
    private boolean resumed, saverOn, leavingToTv, surfaceReady;
    private MediaPlayer mp;
    private int curCh = -1;
    private long lastKey;
    private String numBuf = "";
    private List<String> catNames = new ArrayList<>();
    private List<Channels.Ch> catChannels = new ArrayList<>();
    private int consumedKey = -1;

    static final class App { String label, pkg; ComponentName cn; Drawable icon; }

    // ================================================================== ciclul de viata

    @Override protected void attachBaseContext(Context c) { super.attachBaseContext(c); Dev.scale(this, c); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setFormat(PixelFormat.TRANSLUCENT);
        getWindow().setBackgroundDrawable(new ColorDrawable(0));
        dp = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("p", MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(favListener);
        Remote.selfHeal(this);
        chs = Channels.load(this);
        tv = new Tv(ui);
        tv.signalListener = this::onLiveSignal;
        setContentView(buildUi());
        showSources(null);
        liveTile.post(() -> { if (getCurrentFocus() == null || getCurrentFocus() == wxTemp.getParent()) liveTile.requestFocus(); });
        tv.bind(this, list -> { sources = list; showSources(list); if (resumed && mode == HOME && !saverOn) schedulePreview(300); });
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED); f.addAction(Intent.ACTION_PACKAGE_REMOVED); f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);
        loadApps();
        loadEpg();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        lastKey = System.currentTimeMillis();
        Remote.selfHeal(this);
        Remote.start(this);
        tick.run();
        refreshRam();
        refreshSmartTube();
        refreshWeather();
        refreshGuideTile();
        buildChFavs();
        applyHomePrefs(false);
        if (Epg.stale(this)) loadEpg();
        ui.removeCallbacks(saverCheck); ui.postDelayed(saverCheck, 20000);
        if (mode == HOME && !saverOn) { updateLiveTile(); schedulePreview(900); }
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        ui.removeCallbacks(tick); ui.removeCallbacks(saverCheck); ui.removeCallbacks(startPreview); ui.removeCallbacks(netTick);
    }

    @Override protected void onStop() {
        super.onStop();
        // a pornit alta aplicatie: opreste tot ce rula (memorie si sunet)
        if (mode == TV) { mode = HOME; hidePanel(); tvLayer.setVisibility(View.GONE); home.setVisibility(View.VISIBLE); }
        if (saverOn) { saverOn = false; saver.setVisibility(View.GONE); }
        overlay(guideLayer, View.GONE);
        overlay(quickLayer, View.GONE); overlay(wxLayer, View.GONE);
        if (screenOff) screenOn();
        stopPreview(!leavingToTv);
        leavingToTv = false;
        if (sigDialog != null && sigDialog.isShowing()) sigDialog.dismiss();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        releasePlayer();
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) { }
        tv.unbind(this);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (appsLayer.getVisibility() == View.VISIBLE) overlay(appsLayer, View.GONE);
        if (guideLayer.getVisibility() == View.VISIBLE) overlay(guideLayer, View.GONE);
        if (quickLayer.getVisibility() == View.VISIBLE) overlay(quickLayer, View.GONE);
        if (wxLayer.getVisibility() == View.VISIBLE) overlay(wxLayer, View.GONE);
        if (screenOff) screenOn();
        if (saverOn) hideSaver();
        if (mode == TV) exitTv(); else liveTile.requestFocus();
        if ("ro.tvlite2.REMOTE".equals(i.getAction())) {
            if (i.hasExtra("src")) {
                int id = i.getIntExtra("src", -99);
                if (id == -99) gotoTv(); else selectInput(id, i.getStringExtra("srcName"));
            } else if (i.getBooleanExtra("iptv", false)) enterTv(validCh(prefs.getInt("lastCh", 0)));
            else if (i.getBooleanExtra("cont", false)) openSmartTube();
        }
    }

    @Override public void onBackPressed() { /* lansator: Inapoi nu face nimic pe ecranul principal */ }

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };

    // ================================================================== taste

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        lastKey = System.currentTimeMillis();
        int code = e.getKeyCode();
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER;
        if (e.getAction() == KeyEvent.ACTION_UP) {
            // OK scurt in TV Online = lista de canale (OK tinut = panoul rapid)
            if (ok && okPendingTv) { okPendingTv = false; consumedKey = -1; showPanel(); return true; }
            if (code == consumedKey) { consumedKey = -1; return true; }
            return super.dispatchKeyEvent(e);
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e);
        if (screenOff) { screenOn(); consumedKey = code; return true; }
        if (ok) {
            if (e.getRepeatCount() == 0 && (e.getFlags() & KeyEvent.FLAG_LONG_PRESS) == 0) {
                okArmed = (guideLayer.getVisibility() == View.VISIBLE && gCh.hasFocus())
                        || (mode == TV && panel.getVisibility() == View.VISIBLE && chList.hasFocus());
            } else {
                // OK tinut apasat
                if (okPendingTv) { okPendingTv = false; openQuick(); consumedKey = code; return true; }
                if (okArmed) {
                    okArmed = false;
                    if (guideLayer.getVisibility() == View.VISIBLE && gCh.hasFocus()) { gCh.setPressed(false); gChLong.run(gCh.getSelectedItemPosition()); consumedKey = code; return true; }
                    if (mode == TV && panel.getVisibility() == View.VISIBLE && chList.hasFocus()) { chList.setPressed(false); chListLong.run(chList.getSelectedItemPosition()); consumedKey = code; return true; }
                }
            }
        }
        if (e.getRepeatCount() > 0 && code == consumedKey) return true;
        if (saverOn) { hideSaver(); consumedKey = code; return true; }
        boolean used = false;
        if (wxLayer.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_BACK || ok) { overlay(wxLayer, View.GONE); ((View) wxTemp.getParent()).requestFocus(); used = true; }
        } else if (quickLayer.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU) { closeQuick(); used = true; }
            else if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                View f = getCurrentFocus();
                if (f != null && f.getTag() instanceof QRow) { ((QRow) f.getTag()).change(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1); showRow(f); }
                used = true;
            }
        } else if (guideLayer.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_BACK) { closeGuide(); used = true; }
        } else if (appsLayer.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_BACK) { overlay(appsLayer, View.GONE); favRow.getChildAt(favRow.getChildCount() - 1).requestFocus(); used = true; }
        } else if (mode == TV) {
            used = tvKey(code);
        } else if (code == KeyEvent.KEYCODE_MENU) {
            openQuick();
            used = true;
        } else if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9 && chs.all.size() > 0) {
            enterTv(validCh(prefs.getInt("lastCh", 0)));
            digit(code - KeyEvent.KEYCODE_0);
            used = true;
        }
        if (used) { consumedKey = code; return true; }
        return super.dispatchKeyEvent(e);
    }

    private boolean tvKey(int code) {
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) { digit(code - KeyEvent.KEYCODE_0); return true; }
        if (panel.getVisibility() == View.VISIBLE) {
            ui.removeCallbacks(hidePanelLater); ui.postDelayed(hidePanelLater, 10000);
            if (code == KeyEvent.KEYCODE_BACK) { hidePanel(); return true; }
            return false;
        }
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_CHANNEL_DOWN: zap(-1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_CHANNEL_UP: zap(1); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: okPendingTv = true; return true;
            case KeyEvent.KEYCODE_MENU: openQuick(); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_INFO: showInfo(); return true;
            case KeyEvent.KEYCODE_BACK: exitTv(); return true;
        }
        return false;
    }

    private void digit(int d) {
        numBuf += d;
        numBox.setText(numBuf); numBox.setVisibility(View.VISIBLE);
        ui.removeCallbacks(numGo);
        ui.postDelayed(numGo, numBuf.length() >= 3 ? 300 : 1500);
    }

    private final Runnable numGo = () -> {
        numBox.setVisibility(View.GONE);
        int n = 0;
        try { n = Integer.parseInt(numBuf); } catch (Exception ignored) { }
        numBuf = "";
        if (n >= 1 && n <= chs.all.size()) { if (n - 1 != curCh || mp == null) play(n - 1); showInfo(); }
        else { showMsg("Nu există canalul " + n, 2000); }
    };

    // ================================================================== interfata

    private int px(float v) { return Math.round(v * dp); }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(color); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setIncludeFontPadding(false);
        return t;
    }

    private TextView text(String s, float sp, int color, String family) {
        TextView t = text(s, sp, color); t.setTypeface(Typeface.create(family, Typeface.NORMAL)); return t;
    }

    private GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(px(r)); return g;
    }

    /** Fundal cu inel alb cand e selectat (focus) */
    private Drawable focusBg(int color, float r) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable on = round(color, r); on.setStroke(px(3), Color.WHITE);
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[]{android.R.attr.state_pressed}, on);
        s.addState(new int[]{}, round(color, r));
        s.setEnterFadeDuration(0); s.setExitFadeDuration(0);
        return s;
    }

    private LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }

    private void hintOn(View v, final String h) {
        v.setOnFocusChangeListener((x, has) -> { if (has) hint.setText(h); });
    }

    private TextView sectionLabel(String s) {
        TextView t = text(s, 15, MUTED, "sans-serif-medium");
        return t;
    }

    private View buildUi() {
        root = new Hole(this);

        sv = new SurfaceView(this);
        sv.getHolder().addCallback(this);
        sv.setVisibility(View.GONE);
        root.addView(sv, new FrameLayout.LayoutParams(px(400), px(225)));

        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(px(40), px(26), px(40), px(16));
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));

        // --- antet: salut, vreme, ceas
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.BOTTOM);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView brand = text("TV LITE 2", 14, MUTED); brand.setLetterSpacing(0.08f);
        left.addView(brand);
        greet = text("", 22, TXT, "sans-serif-medium");
        LinearLayout.LayoutParams gp = lp(-2, -2, 0); gp.topMargin = px(4);
        left.addView(greet, gp);
        top.addView(left, lp(0, -2, 1));
        netBox = new LinearLayout(this);
        netBox.setOrientation(LinearLayout.VERTICAL);
        netBox.setGravity(Gravity.START);
        netTop = text("", 18, TXT, "sans-serif-medium");
        netSub = text("", 13, MUTED);
        netBox.addView(netTop, lp(-2, -2, 0)); LinearLayout.LayoutParams nsp = lp(-2, -2, 0); nsp.topMargin = px(4); netBox.addView(netSub, nsp);
        LinearLayout.LayoutParams nbp2 = lp(-2, -2, 0); nbp2.rightMargin = px(30); nbp2.bottomMargin = px(6);

        LinearLayout wx = new LinearLayout(this);
        wx.setOrientation(LinearLayout.VERTICAL);
        wx.setFocusable(true); wx.setClickable(true);
        wx.setPadding(px(10), px(4), px(10), px(4));
        wx.setBackground(focusBg(0, 10));
        wx.setOnClickListener(v -> openWeather());
        hintOn(wx, "Vremea pe ore și zile. Orașul se schimbă din Panou rapid (MENU).");
        wxTemp = text("", 22, TXT, "sans-serif-medium");
        wxCity = text(Weather.city(prefs), 13, MUTED);
        wx.addView(wxTemp, lp(-2, -2, 0)); LinearLayout.LayoutParams cp = lp(-2, -2, 0); cp.topMargin = px(4); wx.addView(wxCity, cp);
        LinearLayout.LayoutParams wxp = lp(-2, -2, 0); wxp.rightMargin = px(18); wxp.bottomMargin = px(0);
        top.addView(wx, wxp);
        // telefoane conectate (TV Lite Remote)
        phoneBox = new LinearLayout(this);
        phoneBox.setGravity(Gravity.CENTER_VERTICAL);
        phIcon = new PhoneIcon(this);
        phoneBox.addView(phIcon, lp(px(20), px(32), 0));
        LinearLayout pht = new LinearLayout(this);
        pht.setOrientation(LinearLayout.VERTICAL);
        phTop = text("", 18, TXT, "sans-serif-medium");
        phSub = text("", 13, MUTED);
        phTop.setSingleLine(true); phTop.setEllipsize(TextUtils.TruncateAt.END); phTop.setMaxWidth(px(220));
        phSub.setSingleLine(true); phSub.setEllipsize(TextUtils.TruncateAt.END); phSub.setMaxWidth(px(220));
        pht.addView(phTop, lp(-2, -2, 0)); LinearLayout.LayoutParams psp = lp(-2, -2, 0); psp.topMargin = px(4); pht.addView(phSub, psp);
        LinearLayout.LayoutParams ptp = lp(-2, -2, 0); ptp.leftMargin = px(10); phoneBox.addView(pht, ptp);
        LinearLayout.LayoutParams pbp = lp(-2, -2, 0); pbp.rightMargin = px(20); pbp.bottomMargin = px(2);
        phoneBox.setPadding(px(10), px(4), px(10), px(4));
        phoneBox.setFocusable(true); phoneBox.setClickable(true);
        phoneBox.setBackground(focusBg(0, 10));
        phoneBox.setOnClickListener(v -> openQr());
        hintOn(phoneBox, "Telecomanda pe telefon: arată un cod QR pentru instalarea aplicației.");
        top.addView(phoneBox, pbp);
        Remote.onClients = this::showPhones;
        showPhones();
        top.addView(netBox, nbp2);
        LinearLayout clk = new LinearLayout(this);
        clk.setOrientation(LinearLayout.VERTICAL); clk.setGravity(Gravity.END);
        clock = text("", 52, TXT, "sans-serif-light");
        clock.setSingleLine(true); clock.setPadding(px(2), 0, px(4), 0);
        date = text("", 15, MUTED);
        clk.addView(clock, lp(-2, -2, 0)); LinearLayout.LayoutParams dpp = lp(-2, -2, 0); dpp.topMargin = px(4); clk.addView(date, dpp);
        top.addView(clk);
        home.addView(top);

        // --- Continua
        LinearLayout.LayoutParams sl = lp(-2, -2, 0); sl.topMargin = px(10); sl.bottomMargin = px(6);
        home.addView(sectionLabel("Continuă"), sl);
        LinearLayout cont = new LinearLayout(this);
        home.addView(cont, lp(-1, px(196), 0));
        cont.addView(buildLiveTile(), lp(px(348), -1, 0));
        LinearLayout.LayoutParams stp = lp(0, -1, 1); stp.leftMargin = px(16);
        cont.addView(buildSmartTubeTile(), stp);
        LinearLayout.LayoutParams gtp = lp(px(260), -1, 0); gtp.leftMargin = px(16);
        cont.addView(buildGuideTile(), gtp);

        // --- favorite
        LinearLayout favHead = new LinearLayout(this);
        favHead.setGravity(Gravity.BOTTOM);
        favHead.addView(sectionLabel("Aplicații favorite"), lp(0, -2, 1));
        favHead.addView(text("Ține apăsat OK pe o aplicație: mută / scoate", 13, 0xFF6F7E8C));
        LinearLayout.LayoutParams fh = lp(-1, -2, 0); fh.topMargin = px(10); fh.bottomMargin = px(2);
        home.addView(favHead, fh);
        favRow = new LinearLayout(this);
        home.addView(favRow, lp(-1, px(84), 0));

        // --- canale favorite
        chHead = new LinearLayout(this);
        chHead.setGravity(Gravity.BOTTOM);
        chHead.addView(sectionLabel("Canale favorite"), lp(0, -2, 1));
        chHead.addView(text("În TV Online sau în Ghid: ține apăsat OK pe un canal ca să-l adaugi", 13, 0xFF6F7E8C));
        LinearLayout.LayoutParams ch2 = lp(-1, -2, 0); ch2.topMargin = px(8); ch2.bottomMargin = px(6);
        home.addView(chHead, ch2);
        chFavRow = new LinearLayout(this);
        home.addView(chFavRow, lp(-1, px(56), 0));

        // --- surse
        LinearLayout.LayoutParams sl2 = lp(-2, -2, 0); sl2.topMargin = px(10); sl2.bottomMargin = px(6);
        home.addView(sectionLabel(Dev.cvte(this) ? "Surse" : "TV și setări"), sl2);
        srcRow = new LinearLayout(this);
        home.addView(srcRow, lp(-1, px(62), 0));

        home.addView(new View(this), lp(-1, 0, 1));

        // --- subsol: memorie, indiciu, screensaver
        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout ram = pill();
        ramText = text("", 14, 0xFFC9D3DC);
        ram.addView(ramText);
        ram.setOnClickListener(v -> freeRam());
        foot.addView(ram);
        hint = text("", 14, SOFT);
        hint.setSingleLine(true); hint.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hp = lp(0, -2, 1); hp.leftMargin = px(16); hp.rightMargin = px(16);
        foot.addView(hint, hp);
        LinearLayout sav = pill();
        saverText = text("", 14, 0xFFC9D3DC);
        sav.addView(saverText);
        sav.setOnClickListener(v -> openQuick());
        foot.addView(sav);
        home.addView(foot, lp(-1, px(36), 0));
        hintOn(ram, "Închide aplicațiile rămase deschise în fundal și arată memoria eliberată.");
        hintOn(sav, (Dev.cvte(this) ? "Imagine, sunet, ecran stins, internet" : "Internet") + ", screensaver și ce apare pe ecranul principal. (Și tasta Meniu.)");
        updateSaverText();

        root.addView(tvLayer = buildTvLayer(), new FrameLayout.LayoutParams(-1, -1));
        root.addView(appsLayer = buildAppsLayer(), new FrameLayout.LayoutParams(-1, -1));
        root.addView(guideLayer = buildGuideLayer(), new FrameLayout.LayoutParams(-1, -1));
        root.addView(wxLayer = buildWxLayer(), new FrameLayout.LayoutParams(-1, -1));
        root.addView(quickLayer = buildQuickLayer(), new FrameLayout.LayoutParams(-1, -1));
        root.addView(saver = buildSaver(), new FrameLayout.LayoutParams(-1, -1));
        return root;
    }

    private LinearLayout pill() {
        LinearLayout p = new LinearLayout(this);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(px(14), 0, px(14), 0);
        p.setFocusable(true); p.setClickable(true);
        p.setBackground(focusBg(0xFF161C21, 20));
        p.setLayoutParams(lp(-2, px(34), 0));
        return p;
    }

    private View buildLiveTile() {
        liveTile = new FrameLayout(this);
        liveTile.setFocusable(true); liveTile.setClickable(true);
        liveTile.setForeground(focusBg(0, 14));
        liveEmpty = text(Dev.cvte(this) ? "Nimic de continuat încă.\nPornește TV Online sau o sursă de jos." : "Nimic de continuat încă.\nPornește TV Online de jos.", 15, SOFT);
        liveEmpty.setGravity(Gravity.CENTER); liveEmpty.setLineSpacing(px(4), 1);
        liveTile.addView(liveEmpty, new FrameLayout.LayoutParams(-1, -1));
        liveStrip = new LinearLayout(this);
        liveStrip.setOrientation(LinearLayout.VERTICAL);
        liveStrip.setPadding(px(14), px(8), px(14), px(10));
        liveStrip.setBackgroundColor(0xCC0E1114);
        liveKicker = text("", 12, 0xFFFFB4B4, "sans-serif-medium"); liveKicker.setLetterSpacing(0.05f);
        liveTitle = text("", 18, 0xFFF2F5F8, "sans-serif-medium"); liveTitle.setSingleLine(true); liveTitle.setEllipsize(TextUtils.TruncateAt.END);
        liveStrip.addView(liveKicker);
        LinearLayout.LayoutParams tp = lp(-2, -2, 0); tp.topMargin = px(4);
        liveStrip.addView(liveTitle, tp);
        liveTile.addView(liveStrip, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        liveTile.setOnClickListener(v -> openLive());
        hintOn(liveTile, Dev.cvte(this) ? "Continuă pe tot ecranul. Merge pentru canalele TV Online și pentru antenă, HDMI sau AV." : "Continuă pe tot ecranul ultimul canal TV Online.");
        return liveTile;
    }

    private View buildSmartTubeTile() {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(px(18), px(16), px(18), px(16));
        t.setFocusable(true); t.setClickable(true);
        t.setBackground(focusBg(CARD, 14));
        TextView k = text("SMARTTUBE · CONTINUĂ", 12, 0xFFFFC2BA, "sans-serif-medium"); k.setLetterSpacing(0.05f);
        t.addView(k);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        stThumb = new ImageView(this);
        stThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        stThumb.setBackground(round(0xFF2B333B, 8));
        stThumb.setClipToOutline(true);
        row.addView(stThumb, lp(px(176), px(99), 0));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        stTitle = text("", 19, 0xFFF2F5F8, "sans-serif-medium"); stTitle.setMaxLines(3); stTitle.setEllipsize(TextUtils.TruncateAt.END);
        stTitle.setLineSpacing(px(2), 1);
        stSub = text("", 14, SOFT); stSub.setSingleLine(true); stSub.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(stTitle);
        LinearLayout.LayoutParams sp = lp(-2, -2, 0); sp.topMargin = px(8); col.addView(stSub, sp);
        LinearLayout.LayoutParams cp = lp(0, -2, 1); cp.leftMargin = px(16);
        row.addView(col, cp);
        LinearLayout.LayoutParams rp = lp(-1, 0, 1); rp.topMargin = px(10);
        t.addView(row, rp);
        FrameLayout bar = new FrameLayout(this);
        stBarBg = bar; bar.setBackground(round(0xFF2B333B, 2));
        stBar = new View(this); stBar.setBackground(round(0xFFFF6B5E, 2));
        bar.addView(stBar, new FrameLayout.LayoutParams(0, -1));
        LinearLayout.LayoutParams bp = lp(-1, px(4), 0); bp.topMargin = px(12);
        t.addView(bar, bp);
        t.setOnClickListener(v -> openSmartTube());
        hintOn(t, "Deschide SmartTube la ultimul clip văzut.");
        return t;
    }

    private View buildGuideTile() {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(px(18), px(16), px(18), px(16));
        t.setFocusable(true); t.setClickable(true);
        t.setBackground(focusBg(CARD, 14));
        gtKick = text("GHID TV", 12, 0xFFB8C4CF, "sans-serif-medium"); gtKick.setLetterSpacing(0.05f);
        gtKick.setSingleLine(true); gtKick.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(gtKick);
        t.addView(new View(this), lp(-1, 0, 1));
        gtTitle = text("Program TV", 21, 0xFFF2F5F8, "sans-serif-medium");
        gtTitle.setMaxLines(3); gtTitle.setEllipsize(TextUtils.TruncateAt.END); gtTitle.setLineSpacing(px(2), 1);
        t.addView(gtTitle);
        gtSub = text("", 14, SOFT); gtSub.setMaxLines(2); gtSub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams p = lp(-2, -2, 0); p.topMargin = px(6);
        t.addView(gtSub, p);
        t.setOnClickListener(v -> openGuide());
        hintOn(t, "Ghidul TV Online: ce rulează acum și programul zilei pe fiecare canal.");
        return t;
    }

    private View sourceButton(String name, String sub, boolean live, View.OnClickListener l, String h) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true); b.setClickable(true);
        b.setBackground(focusBg(live ? 0xFF3A1F24 : CARD, 14));
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER);
        if (live) {
            View dot = new View(this); dot.setBackground(round(0xFFFF5A5A, 5));
            LinearLayout.LayoutParams dl = lp(px(10), px(10), 0); dl.rightMargin = px(8);
            r.addView(dot, dl);
        }
        r.addView(text(name, live ? 21 : 18, TXT, "sans-serif-medium"));
        b.addView(r, lp(-2, -2, 0));
        if (sub != null) {
            TextView s = text(sub, 12, live ? 0xFFFFB4B4 : MUTED);
            s.setTag("sub");
            LinearLayout.LayoutParams sp = lp(-2, -2, 0); sp.topMargin = px(4);
            b.addView(s, sp);
        }
        b.setOnClickListener(l);
        hintOn(b, h);
        return b;
    }

    private void showSources(List<Tv.Source> list) {
        srcRow.removeAllViews();
        if (list != null) {
            StringBuilder sb = new StringBuilder();
            for (Tv.Source s : list) sb.append(s.id).append('|').append(nice(s.name)).append('\n');
            prefs.edit().putString("srcList", sb.toString()).apply();
        }
        int n = chs.all.size();
        Channels.Ch last = chs.get(prefs.getInt("lastCh", -1));
        addSrc(sourceButton("TV Online", n + " canale" + (last != null ? " · " + last.name : ""), true,
                v -> enterTv(validCh(prefs.getInt("lastCh", 0))),
                "TV Online: ultimul canal pe tot ecranul. OK = lista de canale, sus/jos = alt canal, cifre = canal direct."), 1.6f);
        if (!Dev.cvte(this)) {
            srcSub.clear(); // TV box: nu are surse proprii
        } else if (list == null || list.isEmpty()) {
            addSrc(sourceButton("Ecran TV", "ultima sursă", false, v -> gotoTv(), "Deschide ecranul TV al televizorului."), 1);
        } else {
            srcSub.clear();
            for (final Tv.Source s : list) {
                String nm = nice(s.name);
                boolean hdmi = isHdmi(s);
                View b = sourceButton(nm, "TV".equalsIgnoreCase(s.name) ? "antenă" : hdmi ? "" : null, false, v -> selectInput(s.id, nm),
                        "Comută pe " + nm + "." + (hdmi ? " Eticheta arată dacă aparatul de pe " + nm + " trimite imagine." : ""));
                if (hdmi) { TextView t = b.findViewWithTag("sub"); srcSub.put(s.id, t); paintSig(s.id); }
                addSrc(b, 1);
            }
        }
        addSrc(sourceButton("Setări", Dev.cvte(this) ? "televizor" : "TV box", false, v -> start(new Intent(android.provider.Settings.ACTION_SETTINGS)),
                Dev.cvte(this) ? "Setările televizorului." : "Setările boxului."), 1);
    }

    // ================================================================== semnal HDMI

    private static boolean isHdmi(Tv.Source s) { return s.name != null && s.name.toUpperCase(java.util.Locale.ROOT).contains("HDMI"); }

    private boolean sigOn() { return prefs.getBoolean("sigAsk", true); }

    /** Eticheta apare doar pe ultima sursa folosita: doar pe ea o urmareste televizorul. */
    private void paintSig(int id) {
        TextView t = srcSub.get(id);
        if (t == null) return;
        boolean watched = "input".equals(prefs.getString("lastType", "")) && prefs.getInt("lastInput", -1) == id
                && prefs.getBoolean("liveInput", true);
        Boolean v = sigOn() && watched ? sigMap.get(id) : null;
        t.setText(v == null ? "" : v ? "● semnal" : "fără semnal");
        t.setTextColor(v != null && v ? 0xFF7BE495 : MUTED);
        t.setVisibility(v == null ? View.GONE : View.VISIBLE);
    }

    /** Semnalul sursei pornite de launcher (previzualizarea sau sursa pe tot ecranul) s-a schimbat. */
    private void onLiveSignal(int id, boolean present) {
        if (!srcSub.containsKey(id)) return;
        gotSignal(id, present);
    }

    /** @return true daca a aparut intrebarea de comutare */
    private boolean gotSignal(int id, boolean present) {
        Boolean prev = sigMap.put(id, present);
        paintSig(id);
        // prima verificare doar retine starea; intrebam doar cand semnalul APARE
        boolean ask = present && prev != null && !prev && resumed && mode == HOME && sigOn();
        if (ask) askSwitch(id);
        if (!present && sigDialog != null && sigDialog.isShowing() && id == (Integer) sigDialog.getWindow().getDecorView().getTag()) { sigDialog.dismiss(); }
        return ask;
    }

    private void askSwitch(final int id) {
        if (!resumed || mode != HOME) return;
        String nm = "HDMI";
        for (Tv.Source s : sources) if (s.id == id) nm = nice(s.name);
        final String name = nm;
        if (sigDialog != null && sigDialog.isShowing()) sigDialog.dismiss();
        sigDialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Semnal pe " + name)
                .setMessage("Aparatul de pe " + name + " a pornit. Comuți acum?")
                .setPositiveButton("Comută", (d, w) -> selectInput(id, name))
                .setNegativeButton("Nu acum", null)
                .create();
        sigDialog.getWindow().getDecorView().setTag(id);
        sigDialog.show();
        final AlertDialog d = sigDialog;
        ui.postDelayed(() -> { if (d.isShowing()) d.dismiss(); }, 20000);
    }

    private static String nice(String n) {
        if (n == null) return "?";
        if ("TV".equalsIgnoreCase(n)) return "TV";
        return n.replace("HDMI", "HDMI ").replace("  ", " ").trim();
    }

    private void addSrc(View v, float w) {
        LinearLayout.LayoutParams p = lp(0, -1, w);
        if (srcRow.getChildCount() > 0) p.leftMargin = px(14);
        srcRow.addView(v, p);
    }

    // ================================================================== TV Online (player propriu)

    private FrameLayout buildTvLayer() {
        FrameLayout l = new FrameLayout(this);
        l.setVisibility(View.GONE);

        panel = new LinearLayout(this);
        panel.setBackgroundColor(0xF00E1114);
        panel.setVisibility(View.GONE);
        catList = list();
        chList = list();
        panel.addView(catList, lp(px(230), -1, 0));
        View sep = new View(this); sep.setBackgroundColor(0xFF1E252B);
        panel.addView(sep, lp(px(1), -1, 0));
        panel.addView(chList, lp(0, -1, 1));
        l.addView(panel, new FrameLayout.LayoutParams(px(640), -1));

        catList.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { fillChannels(pos, -1); }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        catList.setOnItemClickListener((p, v, pos, id) -> { fillChannels(pos, 0); chList.requestFocus(); });
        chList.setOnItemClickListener((p, v, pos, id) -> { Channels.Ch c = catChannels.get(pos); play(c.num - 1); showInfo(); ui.postDelayed(hidePanelLater, 1500); });
        chListLong = pos -> {
            if (pos < 0 || pos >= catChannels.size()) return;
            Channels.Ch c = catChannels.get(pos);
            boolean hadFav = catNames.contains(FAV);
            int cat = catList.getSelectedItemPosition();
            final String cur = cat >= 0 && cat < catNames.size() ? catNames.get(cat) : null;
            boolean on = toggleFav(c);
            showMsg(on ? "★ " + c.name + " adăugat la favorite" : c.name + " scos de la favorite", 2000);
            boolean hasFav = !favChannels().isEmpty();
            if (hadFav != hasFav) {
                fillCategories();
                final int ncat = (cur == null || !catNames.contains(cur)) ? 0 : catNames.indexOf(cur);
                ui.post(() -> {
                    catList.setSelection(ncat);
                    fillChannels(ncat, Math.min(pos, Math.max(0, group(catNames.get(ncat)).size() - 1)));
                    chList.requestFocus();
                });
            } else {
                if (hasFav) { String[] r = (String[]) catList.getAdapter().getItem(0); r[2] = String.valueOf(favChannels().size()); ((BaseAdapter) catList.getAdapter()).notifyDataSetChanged(); }
                fillChannels(cat, Math.min(pos, Math.max(0, group(cur).size() - 1)));
                chList.requestFocus();
            }
        };

        infoBox = new LinearLayout(this);
        infoBox.setOrientation(LinearLayout.VERTICAL);
        infoBox.setBackground(round(0xE60E1114, 16));
        infoBox.setPadding(px(20), px(14), px(20), px(14));
        infoBox.setVisibility(View.GONE);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView liveTag = text("LIVE", 13, 0xFFFFB4B4, "sans-serif-medium");
        r.addView(liveTag);
        info = text("", 22, TXT, "sans-serif-medium");
        LinearLayout.LayoutParams ip = lp(-2, -2, 0); ip.leftMargin = px(12);
        r.addView(info, ip);
        infoBox.addView(r);
        infoSub = text("", 14, SOFT);
        LinearLayout.LayoutParams isp = lp(-2, -2, 0); isp.topMargin = px(6);
        infoBox.addView(infoSub, isp);
        TextView keys = text("OK = canale · OK ținut = panou rapid · sus/jos = alt canal · cifre = canal direct · Înapoi = ecranul principal", 12, 0xFF6F7E8C);
        LinearLayout.LayoutParams kp = lp(-2, -2, 0); kp.topMargin = px(6);
        infoBox.addView(keys, kp);
        FrameLayout.LayoutParams ibp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        ibp.rightMargin = px(32); ibp.bottomMargin = px(28);
        l.addView(infoBox, ibp);

        numBox = text("", 56, TXT, "sans-serif-light");
        numBox.setBackground(round(0xE60E1114, 16));
        numBox.setPadding(px(24), px(10), px(24), px(10));
        numBox.setVisibility(View.GONE);
        FrameLayout.LayoutParams nbp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        nbp.rightMargin = px(40); nbp.topMargin = px(32);
        l.addView(numBox, nbp);

        msg = text("", 20, TXT);
        msg.setBackground(round(0xE60E1114, 14));
        msg.setPadding(px(22), px(12), px(22), px(12));
        msg.setVisibility(View.GONE);
        l.addView(msg, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        return l;
    }

    private ListView list() {
        ListView v = new ListView(this);
        v.setDivider(null);
        v.setSelector(focusBg(0xFF262E35, 10));
        v.setDrawSelectorOnTop(false);
        v.setCacheColorHint(0);
        v.setVerticalScrollBarEnabled(false);
        v.setPadding(px(12), px(24), px(12), px(24));
        v.setClipToPadding(false);
        v.setItemsCanFocus(false);
        return v;
    }

    private final class RowAdapter extends BaseAdapter {
        final List<String[]> rows;
        RowAdapter(List<String[]> rows) { this.rows = rows; }
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }
        @Override public View getView(int p, View v, ViewGroup parent) {
            LinearLayout row;
            if (v == null) {
                row = new LinearLayout(Main.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(px(12), px(11), px(12), px(11));
                TextView a = text("", 14, 0xFF6F7E8C); a.setMinWidth(px(34));
                LinearLayout col = new LinearLayout(Main.this);
                col.setOrientation(LinearLayout.VERTICAL);
                TextView b = text("", 17, TXT); b.setSingleLine(true); b.setEllipsize(TextUtils.TruncateAt.END);
                TextView d = text("", 13, MUTED); d.setSingleLine(true); d.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(b); col.addView(d);
                row.addView(a); row.addView(col, lp(0, -2, 1));
                TextView c = text("", 12, 0xFFFFB4B4);
                LinearLayout.LayoutParams cp = lp(-2, -2, 0); cp.leftMargin = px(8);
                row.addView(c, cp);
            } else row = (LinearLayout) v;
            String[] r = rows.get(p);
            LinearLayout col = (LinearLayout) row.getChildAt(1);
            TextView first = (TextView) row.getChildAt(0);
            first.setText(r[0]);
            first.setMinWidth(px(r[0].contains(":") ? 62 : 34));
            ((TextView) col.getChildAt(0)).setText(r[1]);
            TextView d = (TextView) col.getChildAt(1);
            String sub = r.length > 3 ? r[3] : null;
            d.setText(sub == null ? "" : sub);
            d.setVisibility(sub == null || sub.isEmpty() ? View.GONE : View.VISIBLE);
            ((TextView) row.getChildAt(2)).setText(r[2]);
            return row;
        }
    }

    private void fillCategories() {
        catNames = new ArrayList<>();
        if (!favChannels().isEmpty()) catNames.add(FAV);
        catNames.addAll(chs.groups.keySet());
        List<String[]> rows = new ArrayList<>();
        for (String g : catNames) rows.add(new String[]{"", g, String.valueOf(group(g).size())});
        catList.setAdapter(new RowAdapter(rows));
    }

    private void fillChannels(int cat, int select) {
        if (cat < 0 || cat >= catNames.size()) return;
        catChannels = group(catNames.get(cat));
        List<String[]> rows = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Channels.Ch c : catChannels) {
            Epg.Prog g = epg.now(c.epg, now);
            rows.add(new String[]{String.valueOf(c.num), c.name, c.num - 1 == curCh ? "● rulează" : isFav(c) ? "★" : "", g == null ? "" : "Acum: " + g.title});
        }
        chList.setAdapter(new RowAdapter(rows));
        if (select >= 0) chList.setSelection(select);
    }

    private void showPanel() {
        fillCategories();
        Channels.Ch c = chs.get(curCh);
        int cat = c == null ? 0 : (isFav(c) && catNames.contains(FAV)) ? 0 : Math.max(0, catNames.indexOf(c.group));
        catList.setSelection(cat);
        fillChannels(cat, c == null ? 0 : Math.max(0, catChannels.indexOf(c)));
        panel.setVisibility(View.VISIBLE);
        chList.requestFocus();
        ui.removeCallbacks(hidePanelLater); ui.postDelayed(hidePanelLater, 10000);
    }

    private void hidePanel() { panel.setVisibility(View.GONE); ui.removeCallbacks(hidePanelLater); root.requestFocus(); }

    private final Runnable hidePanelLater = this::hidePanel;

    private int validCh(int i) { return (i >= 0 && i < chs.all.size()) ? i : 0; }

    private void zap(int d) {
        int n = chs.all.size();
        if (n == 0) return;
        List<Channels.Ch> fav = favChannels();
        Channels.Ch cur = chs.get(curCh);
        if (cur != null && fav.size() >= 2 && fav.contains(cur)) {
            int i = fav.indexOf(cur);
            play(fav.get((i + d + fav.size()) % fav.size()).num - 1);
            showInfo();
            return;
        }
        play(((curCh < 0 ? 0 : curCh) + d + n) % n);
        showInfo();
    }

    private void enterTv(int idx) {
        if (chs.all.isEmpty()) { hint.setText("Lista de canale lipsește."); return; }
        ui.removeCallbacks(startPreview);
        if ("input".equals(prefs.getString("lastType", "")) && tv.ready()) { tv.full(); tv.mute(true); }
        mode = TV;
        overlay(appsLayer, View.GONE);
        home.setVisibility(View.INVISIBLE);
        tvLayer.setVisibility(View.VISIBLE);
        sv.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        sv.setVisibility(View.VISIBLE);
        root.all();
        root.setFocusable(true); root.requestFocus();
        if (mp == null || curCh != idx) play(idx);
        showInfo();
    }

    private void exitTv() {
        mode = HOME;
        hidePanel();
        numBox.setVisibility(View.GONE); msg.setVisibility(View.GONE); infoBox.setVisibility(View.GONE);
        tvLayer.setVisibility(View.GONE);
        home.setVisibility(View.VISIBLE);
        updateLiveTile();
        showSources(sources);
        buildChFavs();
        refreshGuideTile();
        placeSurfaceOnTile();
        liveTile.requestFocus();
    }

    private void showInfo() {
        Channels.Ch c = chs.get(curCh);
        if (c == null) return;
        info.setText(c.num + "   " + c.name);
        long now = System.currentTimeMillis();
        Epg.Prog g = epg.now(c.epg, now), n = epg.next(c.epg, now);
        if (g == null) infoSub.setText(c.group);
        else infoSub.setText("Acum: " + g.title + "  (" + hm(g.start) + "–" + hm(g.stop) + ")"
                + (n != null ? "\nApoi: " + hm(n.start) + "  " + n.title : ""));
        infoBox.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideInfo); ui.postDelayed(hideInfo, 4000);
    }

    private final Runnable hideInfo = () -> infoBox.setVisibility(View.GONE);

    private void showMsg(String s, long ms) {
        msg.setText(s); msg.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideMsg);
        if (ms > 0) ui.postDelayed(hideMsg, ms);
    }

    private final Runnable hideMsg = () -> msg.setVisibility(View.GONE);

    private void play(int idx) {
        Channels.Ch c = chs.get(idx);
        if (c == null) return;
        curCh = idx;
        Channels.Ch lc = chs.get(idx);
        prefs.edit().putString("lastType", "iptv").putInt("lastCh", idx).putString("lastChName", lc != null ? lc.num + " · " + lc.name : "").apply();
        releasePlayer();
        final MediaPlayer m = new MediaPlayer();
        mp = m;
        try {
            m.setAudioStreamType(AudioManager.STREAM_MUSIC);
            m.setScreenOnWhilePlaying(true);
            m.setOnPreparedListener(x -> { if (x == mp) { msg.setVisibility(View.GONE); x.start(); } });
            m.setOnErrorListener((x, what, extra) -> {
                Log.w(T, "player eroare " + what + "/" + extra + " " + c.name);
                if (x == mp) showMsg(mode == TV ? "Canalul nu merge acum. Încearcă altul (sus/jos)." : "", mode == TV ? 0 : 1);
                return true;
            });
            m.setOnInfoListener((x, what, extra) -> {
                if (x != mp || mode != TV) return false;
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) showMsg("Se încarcă…", 0);
                else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) msg.setVisibility(View.GONE);
                return false;
            });
            Proxy px = Proxy.get(this);
            if (px != null) m.setDataSource(px.url(c.url, c.ua, c.referer));
            else m.setDataSource(this, Uri.parse(c.url), chs.headers(c));
            if (surfaceReady) m.setDisplay(sv.getHolder());
            m.prepareAsync();
            if (mode == TV) showMsg("Se încarcă…", 0);
        } catch (Exception e) {
            Log.e(T, "play", e);
            showMsg("Canalul nu merge acum.", 3000);
        }
        if (panel.getVisibility() == View.VISIBLE && chList.getAdapter() != null) ((BaseAdapter) chList.getAdapter()).notifyDataSetChanged();
    }

    private void releasePlayer() {
        MediaPlayer m = mp;
        mp = null;
        if (m != null) {
            try { m.reset(); } catch (Exception ignored) { }
            final MediaPlayer r = m;
            new Thread(() -> { try { r.release(); } catch (Exception ignored) { } }).start();
        }
    }

    @Override public void surfaceCreated(SurfaceHolder h) { surfaceReady = true; if (mp != null) try { mp.setDisplay(h); } catch (Exception ignored) { } }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
    @Override public void surfaceDestroyed(SurfaceHolder h) { surfaceReady = false; if (mp != null) try { mp.setDisplay(null); } catch (Exception ignored) { } }

    // ================================================================== Continua (fereastra mica live)

    private void schedulePreview(long ms) { ui.removeCallbacks(startPreview); ui.postDelayed(startPreview, ms); }

    private Rect tileRect() {
        int[] a = new int[2], b = new int[2];
        liveTile.getLocationInWindow(a); root.getLocationInWindow(b);
        return new Rect(a[0] - b[0], a[1] - b[1], a[0] - b[0] + liveTile.getWidth(), a[1] - b[1] + liveTile.getHeight());
    }

    private void placeSurfaceOnTile() {
        Rect r = tileRect();
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(r.width(), r.height());
        p.leftMargin = r.left; p.topMargin = r.top;
        sv.setLayoutParams(p);
        if (mp != null) { sv.setVisibility(View.VISIBLE); root.hole(r); liveTile.setBackground(null); }
    }

    private final Runnable startPreview = () -> {
        if (!resumed || mode != HOME || saverOn || liveTile.getWidth() == 0) return;
        String type = prefs.getString("lastType", "");
        Rect r = tileRect();
        boolean liveIptv = prefs.getBoolean("liveIptv", true), liveInput = prefs.getBoolean("liveInput", true);
        if (liveIptv && "iptv".equals(type) && chs.get(prefs.getInt("lastCh", -1)) != null) {
            placeSurfaceOnTile();
            sv.setVisibility(View.VISIBLE);
            root.hole(r);
            liveTile.setBackground(null);
            int idx = prefs.getInt("lastCh", 0);
            if (mp == null || curCh != idx) play(idx);
        } else if (liveInput && "input".equals(type) && tv.ready()) {
            sv.setVisibility(View.GONE);
            root.hole(r);
            liveTile.setBackground(null);
            int[] a = new int[2]; liveTile.getLocationOnScreen(a);
            tv.mute(false);
            tv.setSource(prefs.getInt("lastInput", 0));
            tv.pip(a[0], a[1], liveTile.getWidth(), liveTile.getHeight());
        } else {
            root.none();
            liveTile.setBackground(round(0xFF2E1E22, 14));
        }
    };

    private void stopPreview(boolean muteInput) {
        ui.removeCallbacks(startPreview);
        releasePlayer();
        sv.setVisibility(View.GONE);
        root.none();
        liveTile.setBackground(round(0xFF2E1E22, 14));
        if (muteInput && "input".equals(prefs.getString("lastType", "")) && tv.ready()) { tv.full(); tv.mute(true); }
    }

    private void updateLiveTile() {
        String type = prefs.getString("lastType", "");
        Channels.Ch c = chs.get(prefs.getInt("lastCh", -1));
        if ("iptv".equals(type) && c != null) {
            liveKicker.setText("TV ONLINE · CONTINUĂ"); liveTitle.setText(c.num + " · " + c.name);
            liveStrip.setVisibility(View.VISIBLE); liveEmpty.setVisibility(View.GONE);
        } else if ("input".equals(type)) {
            liveKicker.setText("SURSĂ · CONTINUĂ"); liveTitle.setText(prefs.getString("lastInputName", "TV"));
            liveStrip.setVisibility(View.VISIBLE); liveEmpty.setVisibility(View.GONE);
        } else {
            liveStrip.setVisibility(View.GONE); liveEmpty.setVisibility(View.VISIBLE);
        }
        if (liveTile.getBackground() != null || mp == null) liveTile.setBackground(round(0xFF2E1E22, 14));
    }

    private void openLive() {
        String type = prefs.getString("lastType", "");
        if ("iptv".equals(type)) enterTv(validCh(prefs.getInt("lastCh", 0)));
        else if ("input".equals(type)) selectInput(prefs.getInt("lastInput", 0), prefs.getString("lastInputName", "TV"));
        else enterTv(0);
    }

    /** Sursa TV/HDMI/AV pe tot ecranul, in aplicatia TV a televizorului. */
    private void selectInput(final int id, String name) {
        if (!Dev.cvte(this)) return; // TV box: nu are surse proprii
        prefs.edit().putString("lastType", "input").putInt("lastInput", id).putString("lastInputName", name).apply();
        releasePlayer();
        leavingToTv = true;
        if (!tv.ready()) { gotoTv(); return; }
        tv.full(); tv.mute(false); tv.setSource(id);
        tv.then(() -> ui.post(this::gotoTv));
    }

    private void gotoTv() {
        if (!Dev.cvte(this)) { leavingToTv = false; return; }
        leavingToTv = true;
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory("android.intent.category.TV_HOME");
        i.putExtra("isLauncherGoToTv", true);
        start(i);
    }

    // ================================================================== SmartTube

    private void refreshSmartTube() {
        String t = prefs.getString("stTitle", "");
        if (t.isEmpty()) {
            stTitle.setText("Nimic văzut încă");
            stSub.setText(isA11yOn() ? "Deschide SmartTube" : "Lipsește permisiunea „Continuă”");
            stBarBg.setVisibility(View.INVISIBLE);
            stThumb.setImageDrawable(null);
            return;
        }
        stTitle.setText(t);
        long pos = prefs.getLong("stPos", 0), dur = prefs.getLong("stDur", 0);
        String sub = prefs.getString("stSub", "");
        if (dur > 0) sub = (sub.isEmpty() ? "" : sub + " · ") + "rămas la " + time(pos) + " din " + time(dur);
        stSub.setText(sub);
        if (dur > 0) {
            stBarBg.setVisibility(View.VISIBLE);
            final float f = Math.max(0, Math.min(1, pos / (float) dur));
            stBarBg.post(() -> { ViewGroup.LayoutParams p = stBar.getLayoutParams(); p.width = Math.round(stBarBg.getWidth() * f); stBar.setLayoutParams(p); });
        } else stBarBg.setVisibility(View.INVISIBLE);
        File f = new File(getFilesDir(), "st.png");
        if (f.exists()) {
            Bitmap bm = BitmapFactory.decodeFile(f.getPath());
            stThumb.setImageBitmap(bm);
        }
    }

    private boolean isA11yOn() {
        String s = android.provider.Settings.Secure.getString(getContentResolver(), "enabled_accessibility_services");
        return s != null && s.contains(getPackageName());
    }

    private static String time(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private void openSmartTube() {
        String pkg = prefs.getString("stPkg", "org.smarttube.stable");
        String uri = prefs.getString("stUri", ""), id = prefs.getString("stId", "");
        String link = null;
        if (uri.contains("youtu")) link = uri;
        else if (id.matches("[A-Za-z0-9_-]{11}")) link = "https://www.youtube.com/watch?v=" + id;
        if (link != null) {
            long pos = prefs.getLong("stPos", 0) / 1000;
            if (pos > 5 && !link.contains("t=")) link += (link.contains("?") ? "&" : "?") + "t=" + pos;
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(link));
            i.setPackage(pkg);
            if (start(i)) return;
        }
        launchPkg(pkg);
    }

    // ================================================================== aplicatii si favorite

    private void loadApps() {
        new Thread(() -> {
            final List<App> list = queryApps();
            ui.post(() -> { apps.clear(); apps.addAll(list); buildFavs(); if (allGrid != null) ((BaseAdapter) allGrid.getAdapter()).notifyDataSetChanged(); });
        }).start();
    }

    private List<App> queryApps() {
        PackageManager pm = getPackageManager();
        List<App> list = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        seen.add(getPackageName()); seen.add("ro.tvlite");
        int icon = px(52);
        for (String cat : new String[]{"android.intent.category.LEANBACK_LAUNCHER", Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN); q.addCategory(cat);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                String pkg = ri.activityInfo.packageName;
                if (!seen.add(pkg)) continue;
                App a = new App();
                a.pkg = pkg;
                a.cn = new ComponentName(pkg, ri.activityInfo.name);
                CharSequence l = ri.loadLabel(pm);
                a.label = l == null ? pkg : l.toString();
                try { a.icon = ri.loadIcon(pm); a.icon.setBounds(0, 0, icon, icon); } catch (Exception e) { a.icon = new ColorDrawable(Color.GRAY); }
                list.add(a);
            }
        }
        Collections.sort(list, (x, y) -> x.label.compareToIgnoreCase(y.label));
        return list;
    }

    private App app(String pkg) { for (App a : apps) if (a.pkg.equals(pkg)) return a; return null; }

    private List<String> favs() {
        String s = prefs.getString("favs", null);
        List<String> l = new ArrayList<>(s == null ? Arrays.asList(DEFAULT_FAVS) : Arrays.asList(s.split(",")));
        l.remove("");
        return l;
    }

    /** Favoritele schimbate de pe telefon (Remote.fav): refacem randul de pe ecran. */
    private final SharedPreferences.OnSharedPreferenceChangeListener favListener = (p, key) -> {
        if ("favs".equals(key)) ui.post(() -> { if (apps != null && !apps.isEmpty()) buildFavs(); });
    };

    private void saveFavs(List<String> l) { prefs.edit().putString("favs", TextUtils.join(",", l)).apply(); buildFavs(); }

    private void buildFavs() {
        View focused = getCurrentFocus();
        int focusIdx = focused != null && focused.getParent() == favRow ? favRow.indexOfChild(focused) : -1;
        favRow.removeAllViews();
        int n = 0;
        for (String pkg : favs()) {
            final App a = app(pkg);
            if (a == null || n >= 7) continue;
            n++;
            View c = appCell(a.label, a.icon, null);
            c.setOnClickListener(v -> launch(a.cn));
            c.setOnLongClickListener(v -> { favMenu(a.pkg); return true; });
            hintOn(c, "Deschide " + a.label + ". Ține apăsat OK: mută sau scoate.");
            favRow.addView(c, lp(0, -1, 1));
        }
        while (n < 7) { favRow.addView(new View(this), lp(0, -1, 1)); n++; }
        View all = appCell("Toate", null, "+");
        all.setOnClickListener(v -> openAllApps());
        hintOn(all, "Toate aplicațiile. Ține apăsat OK pe una ca s-o adaugi pe ecranul principal.");
        favRow.addView(all, lp(0, -1, 1));
        if (focusIdx >= 0 && focusIdx < favRow.getChildCount()) favRow.getChildAt(focusIdx).requestFocus();
    }

    private View appCell(String label, Drawable icon, String letter) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setFocusable(true); c.setClickable(true); c.setLongClickable(true);
        c.setBackground(focusBg(0, 14));
        View ic;
        if (icon != null) { ImageView iv = new ImageView(this); iv.setImageDrawable(icon); iv.setScaleType(ImageView.ScaleType.FIT_CENTER); ic = iv; }
        else { TextView t = text(letter, 26, BG, "sans-serif-medium"); t.setGravity(Gravity.CENTER); t.setBackground(round(0xFF9CC3FF, 14)); ic = t; }
        c.addView(ic, lp(px(52), px(52), 0));
        TextView t = text(label, 13, 0xFFD5DDE4);
        t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END); t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = lp(-1, -2, 0); tp.topMargin = px(8); tp.leftMargin = px(4); tp.rightMargin = px(4);
        c.addView(t, tp);
        return c;
    }

    private void favMenu(final String pkg) {
        final List<String> l = favs();
        final int i = l.indexOf(pkg);
        String[] items = {"Mută la stânga", "Mută la dreapta", "Scoate de pe ecranul principal", "Informații aplicație"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(app(pkg) != null ? app(pkg).label : pkg)
                .setItems(items, (d, w) -> {
                    if (w == 0 && i > 0) { Collections.swap(l, i, i - 1); saveFavs(l); }
                    else if (w == 1 && i >= 0 && i < l.size() - 1) { Collections.swap(l, i, i + 1); saveFavs(l); }
                    else if (w == 2) { l.remove(pkg); saveFavs(l); }
                    else if (w == 3) appInfo(pkg);
                }).show();
    }

    private FrameLayout buildAppsLayer() {
        FrameLayout l = new FrameLayout(this);
        l.setBackgroundColor(0xFA0E1114);
        l.setVisibility(View.GONE);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(px(40), px(30), px(40), px(20));
        c.addView(text("Toate aplicațiile", 26, TXT, "sans-serif-medium"));
        TextView sub = text("OK = deschide · ține apăsat OK = adaugă / scoate de pe ecranul principal · Înapoi = închide", 14, MUTED);
        LinearLayout.LayoutParams sp = lp(-2, -2, 0); sp.topMargin = px(8); sp.bottomMargin = px(16);
        c.addView(sub, sp);
        allGrid = new GridView(this);
        allGrid.setNumColumns(7);
        allGrid.setVerticalSpacing(px(10)); allGrid.setHorizontalSpacing(px(10));
        allGrid.setSelector(focusBg(0xFF1C2329, 14));
        allGrid.setDrawSelectorOnTop(false);
        allGrid.setCacheColorHint(0);
        allGrid.setVerticalScrollBarEnabled(false);
        allGrid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return apps.size(); }
            @Override public Object getItem(int p) { return apps.get(p); }
            @Override public long getItemId(int p) { return p; }
            @Override public View getView(int p, View v, ViewGroup parent) {
                App a = apps.get(p);
                LinearLayout cell = (LinearLayout) appCell(a.label, a.icon, null);
                cell.setFocusable(false); cell.setClickable(false); cell.setLongClickable(false); cell.setBackground(null);
                cell.setLayoutParams(new GridView.LayoutParams(-1, px(110)));
                if (favs().contains(a.pkg)) ((TextView) cell.getChildAt(1)).setTextColor(0xFFF5D77A);
                return cell;
            }
        });
        allGrid.setOnItemClickListener((p, v, pos, id) -> { overlay(appsLayer, View.GONE); launch(apps.get(pos).cn); });
        allGrid.setOnItemLongClickListener((p, v, pos, id) -> { allMenu(apps.get(pos)); return true; });
        c.addView(allGrid, lp(-1, 0, 1));
        l.addView(c, new FrameLayout.LayoutParams(-1, -1));
        return l;
    }

    private void openAllApps() {
        overlay(appsLayer, View.VISIBLE);
        ((BaseAdapter) allGrid.getAdapter()).notifyDataSetChanged();
        allGrid.requestFocus();
    }

    private void allMenu(final App a) {
        final List<String> l = favs();
        final boolean fav = l.contains(a.pkg);
        String[] items = {fav ? "Scoate de pe ecranul principal" : "Adaugă pe ecranul principal", "Informații aplicație"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(a.label)
                .setItems(items, (d, w) -> {
                    if (w == 0) {
                        if (fav) l.remove(a.pkg);
                        else { l.remove(a.pkg); l.add(Math.min(l.size(), 6), a.pkg); if (l.size() > 7) hint.setText("Ai deja 7 favorite: ultima nu mai încape pe rând."); }
                        saveFavs(l);
                        ((BaseAdapter) allGrid.getAdapter()).notifyDataSetChanged();
                    } else appInfo(a.pkg);
                }).show();
    }

    private void appInfo(String pkg) {
        start(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)));
    }

    private boolean start(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            overridePendingTransition(0, 0);
            return true;
        } catch (Exception e) { Log.w(T, "start: " + e); return false; }
    }

    private void launch(ComponentName cn) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setComponent(cn);
        i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        start(i);
    }

    private void launchPkg(String pkg) {
        Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) start(i); else hint.setText("Aplicația nu e instalată.");
    }

    // ================================================================== memorie

    private long availMb() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem / (1024 * 1024);
    }

    private long totalMb() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.totalMem / (1024 * 1024);
    }

    private void refreshRam() { ramText.setText("Memorie liberă: " + availMb() + " MB din " + totalMb() + "  · Eliberează"); }

    private void freeRam() {
        final long before = availMb();
        hint.setText("Se eliberează memoria…");
        new Thread(() -> {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            for (ApplicationInfo ai : getPackageManager().getInstalledApplications(0)) {
                if (ai.packageName.equals(getPackageName())) continue;
                if ((ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0) continue;
                try { am.killBackgroundProcesses(ai.packageName); } catch (Exception ignored) { }
            }
            ui.postDelayed(() -> { long now = availMb(); refreshRam(); hint.setText("Gata: " + Math.max(0, now - before) + " MB eliberați, " + now + " MB liberi acum."); }, 1500);
        }).start();
    }

    // ================================================================== panou rapid

    abstract class QRow {
        final String label;
        QRow(String l) { label = l; }
        abstract String value();
        void change(int d) { }
        void ok() { change(1); }
        boolean arrows() { return true; }
    }

    static String modeName(String id) {
        if (id == null) return "?";
        String k = id.replace("OPTION_PICTURE_MODE_", "").replace("OPTION_SOUND_MODE_", "");
        switch (k) {
            case "STANDARD": return "Standard";
            case "MOVIE": return "Film";
            case "VIVID": return "Viu";
            case "USER": return "Personal";
            case "DYNAMIC": return "Dinamic";
            case "SOFT": return "Moale";
            case "ENERGY_SAVING": return "Economic";
            case "AUTO": return "Automat";
            case "MUSIC": return "Muzică";
            case "THEATER": return "Teatru";
            case "NEWS": return "Știri";
            case "CLASSIC": return "Clasic";
            case "VOICE": return "Voce";
            default: return k.substring(0, 1) + k.substring(1).toLowerCase(Locale.US);
        }
    }

    private FrameLayout buildQuickLayer() {
        FrameLayout l = new FrameLayout(this);
        l.setVisibility(View.GONE);
        l.setClickable(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(0xF7121820);
        box.setPadding(px(26), px(26), px(26), px(16));
        box.addView(text("Panou rapid", 26, TXT, "sans-serif-medium"));
        quickNet = text("", 14, SOFT);
        LinearLayout.LayoutParams qn = lp(-2, -2, 0); qn.topMargin = px(6);
        box.addView(quickNet, qn);
        TextView help = text("sus/jos = alege · stânga/dreapta = schimbă · OK = pornește · Înapoi = închide", 12, 0xFF6F7E8C);
        LinearLayout.LayoutParams hp = lp(-2, -2, 0); hp.topMargin = px(4); hp.bottomMargin = px(10);
        box.addView(help, hp);
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        quickList = new LinearLayout(this);
        quickList.setOrientation(LinearLayout.VERTICAL);
        sc.addView(quickList, new FrameLayout.LayoutParams(-1, -2));
        box.addView(sc, lp(-1, 0, 1));
        l.addView(box, new FrameLayout.LayoutParams(px(470), -1, Gravity.END));
        return l;
    }

    private void openQuick() {
        if (quickLayer.getVisibility() == View.VISIBLE) return;
        quickReturn = getCurrentFocus();
        if (mode == TV) hidePanel();
        tv.quick(q -> {
            buildQuick(q);
            overlay(quickLayer, View.VISIBLE);
            for (int i = 0; i < quickList.getChildCount(); i++) {
                View v = quickList.getChildAt(i);
                if (v.isFocusable()) { v.requestFocus(); break; }
            }
            updateNet();
        });
    }

    private void closeQuick() {
        overlay(quickLayer, View.GONE);
        if (mode == TV) root.requestFocus();
        else if (quickReturn != null && quickReturn.isShown()) quickReturn.requestFocus();
        else liveTile.requestFocus();
    }

    private void qSection(String s) {
        TextView t = text(s, 13, MUTED, "sans-serif-medium");
        t.setLetterSpacing(0.05f);
        LinearLayout.LayoutParams p = lp(-2, -2, 0); p.topMargin = px(quickList.getChildCount() == 0 ? 2 : 14); p.bottomMargin = px(4); p.leftMargin = px(12);
        quickList.addView(t, p);
    }

    private void qRow(final QRow r) {
        LinearLayout v = new LinearLayout(this);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(px(14), 0, px(14), 0);
        v.setFocusable(true); v.setClickable(true);
        v.setBackground(focusBg(0, 12));
        v.setTag(r);
        TextView a = text(r.label, 16, TXT);
        a.setSingleLine(true); a.setEllipsize(TextUtils.TruncateAt.END);
        v.addView(a, lp(0, -2, 1));
        TextView b = text("", 15, 0xFF9CC3FF, "sans-serif-medium");
        LinearLayout.LayoutParams bp = lp(-2, -2, 0); bp.leftMargin = px(10);
        v.addView(b, bp);
        v.setOnClickListener(x -> { r.ok(); showRow(x); });
        quickList.addView(v, lp(-1, px(46), 0));
        showRow(v);
    }

    private void showRow(View v) {
        if (!(v.getTag() instanceof QRow) || !(v instanceof LinearLayout)) return;
        QRow r = (QRow) v.getTag();
        TextView b = (TextView) ((LinearLayout) v).getChildAt(1);
        b.setText(r.arrows() ? "‹  " + r.value() + "  ›" : r.value());
    }

    private QRow modeRow(String label, final List<String> opts, final String[] cur, final boolean picture) {
        return new QRow(label) {
            String value() { return opts.isEmpty() ? "indisponibil" : modeName(cur[0]); }
            void change(int d) {
                if (opts.isEmpty()) return;
                int i = Math.max(0, opts.indexOf(cur[0]));
                cur[0] = opts.get((i + d + opts.size()) % opts.size());
                if (picture) tv.setPictureMode(cur[0]); else tv.setSoundMode(cur[0]);
            }
        };
    }

    private QRow toggleRow(String label, final String key, final String on, final String off) {
        return toggleRow(label, key, on, off, true);
    }

    private QRow toggleRow(String label, final String key, final String on, final String off, final boolean def) {
        return new QRow(label) {
            String value() { return prefs.getBoolean(key, def) ? on : off; }
            void change(int d) { prefs.edit().putBoolean(key, !prefs.getBoolean(key, def)).apply(); applyHomePrefs(true); }
        };
    }

    private void buildQuick(final Tv.Quick q) {
        quickList.removeAllViews();
        final boolean cvte = Dev.cvte(this);
        if (cvte) {
        qSection("IMAGINE ȘI SUNET");
        qRow(modeRow("Mod imagine", q.picModes, new String[]{q.picMode}, true));
        qRow(modeRow("Mod sunet", q.sndModes, new String[]{q.sndMode}, false));
        final int[] br = {q.brightness};
        qRow(new QRow("Luminozitate") {
            String value() { return br[0] < 0 ? "indisponibil" : String.valueOf(br[0]); }
            void change(int d) { if (br[0] < 0) return; br[0] = Math.max(0, Math.min(100, br[0] + d * 5)); tv.setBrightness(br[0]); }
            void ok() { }
        });
        qRow(new QRow("Stinge ecranul (rămâne sunetul)") {
            String value() { return "OK"; }
            boolean arrows() { return false; }
            void ok() { screenOffNow(); }
        });
        }
        qSection("ECRAN PRINCIPAL");
        if (cvte) qRow(toggleRow("Continuă live: antenă / HDMI", "liveInput", "pornit", "oprit"));
        qRow(toggleRow("Continuă live: TV Online", "liveIptv", "pornit", "oprit"));
        if (cvte) qRow(toggleRow("Semnal HDMI: etichetă + întrebare", "sigAsk", "pornit", "oprit"));
        if (cvte) qSection("LA PORNIREA TELEVIZORULUI");
        if (cvte) qRow(toggleRow("Pornire de la zero (priză)", "bootHome", "launcher", "ultima sursă"));
        qRow(toggleRow("Trezire din sleep (telecomandă)", "wakeHome", "launcher", "unde era", false));
        qRow(toggleRow("Rândul „Canale favorite”", "showChFav", "arată", "ascunde"));
        qRow(toggleRow("Internet: semnal și viteză", "showNet", "arată", "ascunde"));
        qRow(toggleRow("Telefon conectat (telecomandă)", "showPhone", "arată", "ascunde"));
        qRow(new QRow("Screensaver") {
            final int[] opts = {0, 2, 5, 10, 20};
            String value() { int m = prefs.getInt("saver", 5); return m == 0 ? "oprit" : "după " + m + " min"; }
            void change(int d) {
                int cur = prefs.getInt("saver", 5), i = 2;
                for (int k = 0; k < opts.length; k++) if (opts[k] == cur) i = k;
                prefs.edit().putInt("saver", opts[(i + d + opts.length) % opts.length]).apply();
            }
        });
        qRow(new QRow("Vremea: oraș") {
            String value() { return Weather.city(prefs); }
            boolean arrows() { return false; }
            void ok() { pickCity(); }
        });
        qRow(new QRow("Vremea: câte ore") {
            final int[] opts = {12, 24, 36, 48};
            String value() { return Weather.hours(prefs) + " ore"; }
            void change(int d) {
                int cur = Weather.hours(prefs), i = 0;
                for (int k = 0; k < opts.length; k++) if (opts[k] == cur) i = k;
                prefs.edit().putInt("wxHours", opts[(i + d + opts.length) % opts.length]).apply();
                refreshWeather();
            }
        });
        qRow(new QRow("Vremea: câte zile") {
            final int[] opts = {7, 10, 14, 16};
            String value() { return Weather.days(prefs) + " zile"; }
            void change(int d) {
                int cur = Weather.days(prefs), i = 0;
                for (int k = 0; k < opts.length; k++) if (opts[k] == cur) i = k;
                prefs.edit().putInt("wxDays", opts[(i + d + opts.length) % opts.length]).apply();
                refreshWeather();
            }
        });
        qSection("ALTELE");
        qRow(new QRow("Numele televizorului") {
            String value() { return Dev.name(Main.this); }
            boolean arrows() { return false; }
            void ok() { pickName(); }
        });
        qRow(new QRow("Aplicația de telefon: cod QR") {
            String value() { return "OK"; }
            boolean arrows() { return false; }
            void ok() { closeQuick(); openQr(); }
        });
        qRow(new QRow("Tastatură pe ecran") {
            String value() { return RemoteIme.own(Main.this) ? "TV Lite" : "Google"; }
            void change(int d) {
                boolean own = !RemoteIme.own(Main.this);
                prefs.edit().putBoolean("ownKb", own).apply();
                if (own) Remote.useOwnIme(Main.this); else Remote.restoreIme(Main.this);
            }
        });
        qRow(new QRow("Vremea pe ore și zile") {
            String value() { return "OK"; }
            boolean arrows() { return false; }
            void ok() { closeQuick(); if (mode == TV) exitTv(); openWeather(); }
        });
    }

    /** Numele sub care apare televizorul in aplicatia de telefon (gol = cel implicit). */
    private void pickName() {
        final android.widget.EditText in = new android.widget.EditText(this);
        in.setSingleLine(true);
        in.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(30)});
        in.setText(Dev.name(this));
        in.selectAll();
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Numele televizorului (apare pe telefon)")
                .setView(in)
                .setPositiveButton("Salvează", (d, w) -> {
                    prefs.edit().putString("devName", in.getText().toString().trim()).apply();
                    if (quickList != null) for (int i = 0; i < quickList.getChildCount(); i++) showRow(quickList.getChildAt(i));
                })
                .setNegativeButton("Renunță", null)
                .show();
    }

    /** Alege orasul pentru vreme: scrii numele, apoi alegi din lista gasita. */
    private void pickCity() {
        final android.widget.EditText in = new android.widget.EditText(this);
        in.setSingleLine(true);
        in.setHint("ex. Cluj-Napoca");
        in.setText(Weather.city(prefs));
        in.selectAll();
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Orașul pentru vreme")
                .setView(in)
                .setPositiveButton("Caută", (d, w) -> {
                    final String q = in.getText().toString().trim();
                    if (q.isEmpty()) return;
                    new Thread(() -> {
                        List<String[]> r;
                        try { r = Weather.search(q); } catch (Exception e) { r = null; Log.w(Tv.T, "oras: " + e); }
                        final List<String[]> res = r;
                        ui.post(() -> showCities(q, res));
                    }).start();
                })
                .setNegativeButton("Renunță", null)
                .show();
    }

    private void showCities(String q, final List<String[]> res) {
        if (res == null) { Toast.makeText(this, "Nu am putut căuta (internet?)", Toast.LENGTH_LONG).show(); return; }
        if (res.isEmpty()) { Toast.makeText(this, "Nu am găsit „" + q + "”", Toast.LENGTH_LONG).show(); return; }
        String[] items = new String[res.size()];
        for (int i = 0; i < items.length; i++) items[i] = res.get(i)[0] + (res.get(i)[1].isEmpty() ? "" : "  ·  " + res.get(i)[1]);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Alege orașul")
                .setItems(items, (d, w) -> {
                    String[] c = res.get(w);
                    prefs.edit().putString("wxCity", c[0]).putString("wxLat", c[2]).putString("wxLon", c[3])
                            .putString("wxTz", c[4]).remove("wxTime").apply();
                    if (quickList != null) for (int i = 0; i < quickList.getChildCount(); i++) showRow(quickList.getChildAt(i));
                    refreshWeather();
                }).show();
    }

    private void openQr() { start(new Intent(this, QrActivity.class)); }

    /** Iconita din antet: niciun telefon / numele telefonului / cate telefoane. */
    private void showPhones() {
        if (phTop == null) return;
        Remote r = Remote.get();
        List<String[]> l = r == null ? new ArrayList<>() : r.phones();
        if (l.isEmpty()) {
            phTop.setText("Telefon"); phTop.setTextColor(MUTED);
            phSub.setText("neconectat");
            phIcon.set(0xFF5A6773, 0);
        } else if (l.size() == 1) {
            phTop.setText(l.get(0)[0]); phTop.setTextColor(TXT);
            phSub.setText("fg".equals(l.get(0)[1]) ? "telecomandă conectată" : "conectat · în fundal");
            phIcon.set(0xFFFFB4B4, 1);
        } else {
            phTop.setText(l.size() + " telefoane"); phTop.setTextColor(TXT);
            StringBuilder b = new StringBuilder();
            for (String[] x : l) { if (b.length() > 0) b.append(", "); b.append(x[0]); }
            phSub.setText(b.toString());
            phIcon.set(0xFFFFB4B4, l.size());
        }
    }

    /** Un telefon desenat (contur), cu numarul de telefoane cand sunt mai multe. */
    static final class PhoneIcon extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();
        private int color = 0xFF5A6773, n;
        PhoneIcon(Context c) { super(c); }
        void set(int color, int n) { this.color = color; this.n = n; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density, w = getWidth(), h = getHeight();
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2 * d);
            r.set(2 * d, 2 * d, w - 2 * d, h - 2 * d);
            c.drawRoundRect(r, 4 * d, 4 * d, p);
            p.setStyle(Paint.Style.FILL);
            if (n >= 2) {
                p.setTextSize(13 * d); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD);
                Paint.FontMetrics fm = p.getFontMetrics();
                c.drawText(String.valueOf(n), w / 2, h / 2 - (fm.ascent + fm.descent) / 2, p);
            } else c.drawCircle(w / 2, h - 7 * d, 1.6f * d, p);
            if (n == 0) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2 * d); c.drawLine(0, h, w, 0, p); }
        }
    }

    /** Aplica optiunile din panou pe ecranul principal. */
    private void applyHomePrefs(boolean fromPanel) {
        for (Integer id : srcSub.keySet()) paintSig(id);
        boolean fav = prefs.getBoolean("showChFav", true);
        chHead.setVisibility(fav ? View.VISIBLE : View.GONE);
        chFavRow.setVisibility(fav ? View.VISIBLE : View.GONE);
        if (phoneBox != null) phoneBox.setVisibility(prefs.getBoolean("showPhone", true) ? View.VISIBLE : View.GONE);
        boolean net = prefs.getBoolean("showNet", true);
        netBox.setVisibility(net ? View.VISIBLE : View.GONE);
        ui.removeCallbacks(netTick);
        if (resumed && (net || quickLayer.getVisibility() == View.VISIBLE)) netTick.run();
        if (fromPanel && mode == HOME && resumed && !saverOn) {
            stopPreview(true);
            updateLiveTile();
            ui.postDelayed(() -> { if (resumed && mode == HOME) startPreview.run(); }, 400);
        }
    }

    // ------------------------------------------------------------------ ecran stins (doar sunet)

    private void screenOffNow() {
        closeQuick();
        screenOff = true;
        tv.backlight(false);
    }

    private void screenOn() {
        screenOff = false;
        tv.backlight(true);
        lastKey = System.currentTimeMillis();
    }

    // ------------------------------------------------------------------ internet: semnal si viteza

    private final Runnable netTick = new Runnable() {
        @Override public void run() {
            updateNet();
            ui.removeCallbacks(this);
            if (resumed && (prefs.getBoolean("showNet", true) || quickLayer.getVisibility() == View.VISIBLE)) ui.postDelayed(this, 2000);
        }
    };

    private static String speed(double bps) {
        if (bps >= 1024 * 1024) return String.format(Locale.US, "%.1f MB/s", bps / (1024 * 1024));
        return Math.round(bps / 1024) + " KB/s";
    }

    private void updateNet() {
        long rx = android.net.TrafficStats.getTotalRxBytes(), t = android.os.SystemClock.elapsedRealtime();
        String sp = "…";
        if (lastRx >= 0 && t > lastRxT) sp = speed((rx - lastRx) * 1000.0 / (t - lastRxT));
        lastRx = rx; lastRxT = t;
        String top, sub, line;
        int color = TXT;
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni == null || !ni.isConnected()) {
                top = "Fără internet"; sub = "verifică routerul"; color = 0xFFFF8A80;
                line = "Internet: deconectat";
            } else if (ni.getType() == android.net.ConnectivityManager.TYPE_WIFI) {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                android.net.wifi.WifiInfo wi = wm.getConnectionInfo();
                int pct = android.net.wifi.WifiManager.calculateSignalLevel(wi.getRssi(), 101);
                if (pct < 30) color = 0xFFFFC27A;
                top = "Wi-Fi " + pct + "%"; sub = "↓ " + sp;
                line = "Wi-Fi " + pct + "% · legătură " + wi.getLinkSpeed() + " Mbps · acum ↓ " + sp;
            } else {
                top = "Cablu"; sub = "↓ " + sp;
                line = "Internet prin cablu · acum ↓ " + sp;
            }
        } catch (Exception e) { top = "Internet"; sub = "↓ " + sp; line = top; }
        netTop.setText(top); netTop.setTextColor(color); netSub.setText(sub);
        if (quickNet != null) quickNet.setText(line);
    }

    // ================================================================== vremea pe ore si zile

    private FrameLayout buildWxLayer() {
        FrameLayout l = new FrameLayout(this);
        l.setBackgroundColor(BG);
        l.setVisibility(View.GONE);
        l.setClickable(true);
        l.setFocusable(true);
        wxBody = new LinearLayout(this);
        wxBody.setOrientation(LinearLayout.VERTICAL);
        wxBody.setPadding(px(40), px(30), px(40), px(24));
        l.addView(wxBody, new FrameLayout.LayoutParams(-1, -1));
        return l;
    }

    private void openWeather() {
        Weather.Detail d = Weather.detail(prefs);
        wxBody.removeAllViews();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.BOTTOM);
        head.addView(text("Vremea în " + Weather.city(prefs), 28, TXT, "sans-serif-medium"), lp(0, -2, 1));
        head.addView(text("actualizat la " + d.updated + " · OK sau Înapoi = închide", 13, MUTED));
        wxBody.addView(head);

        LinearLayout now = new LinearLayout(this);
        now.setGravity(Gravity.CENTER_VERTICAL);
        now.addView(text(d.temp.isEmpty() ? "–" : d.temp, 64, TXT, "sans-serif-light"));
        LinearLayout nc = new LinearLayout(this);
        nc.setOrientation(LinearLayout.VERTICAL);
        nc.addView(text(d.text, 24, TXT, "sans-serif-medium"));
        TextView ex = text(d.extra, 15, SOFT);
        LinearLayout.LayoutParams exp = lp(-2, -2, 0); exp.topMargin = px(6);
        nc.addView(ex, exp);
        LinearLayout.LayoutParams ncp = lp(0, -2, 1); ncp.leftMargin = px(24);
        now.addView(nc, ncp);
        LinearLayout.LayoutParams nwp = lp(-1, -2, 0); nwp.topMargin = px(14);
        wxBody.addView(now, nwp);

        LinearLayout.LayoutParams s1 = lp(-2, -2, 0); s1.topMargin = px(18); s1.bottomMargin = px(8);
        boolean more = d.hours.size() > 12 || d.days.size() > 7;
        wxBody.addView(sectionLabel("Următoarele " + d.hours.size() + " ore" + (more ? "   ·   stânga/dreapta = mai departe, sus/jos = ore sau zile" : "")), s1);
        LinearLayout hours = new LinearLayout(this);
        for (int i = 0; i < d.hours.size(); i++) {
            String[] h = d.hours.get(i);
            hours.addView(wxCell(h[0], h[1], h[2], h[3], false), cellLp(i, 90));
        }
        wxBody.addView(hscroll(hours), lp(-1, px(124), 0));

        LinearLayout.LayoutParams s2 = lp(-2, -2, 0); s2.topMargin = px(18); s2.bottomMargin = px(8);
        wxBody.addView(sectionLabel("Următoarele " + d.days.size() + " zile"), s2);
        LinearLayout days = new LinearLayout(this);
        for (int i = 0; i < d.days.size(); i++) {
            String[] x = d.days.get(i);
            days.addView(wxCell(x[0], x[1], x[2], x[3], true), cellLp(i, 162));
        }
        wxBody.addView(hscroll(days), lp(-1, px(128), 0));
        if (d.hours.isEmpty()) {
            TextView w = text("Prognoza pe ore se descarcă… încearcă din nou peste câteva secunde.", 14, MUTED);
            LinearLayout.LayoutParams wp = lp(-2, -2, 0); wp.topMargin = px(12);
            wxBody.addView(w, wp);
            prefs.edit().putLong("wxTime", 0).apply();
            refreshWeather();
        }
        overlay(wxLayer, View.VISIBLE);
        if (hours.getChildCount() > 0) hours.getChildAt(0).requestFocus(); else wxLayer.requestFocus();
    }

    private View hscroll(View content) {
        android.widget.HorizontalScrollView h = new android.widget.HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.setSmoothScrollingEnabled(true);
        h.addView(content, new FrameLayout.LayoutParams(-2, -1));
        return h;
    }

    private LinearLayout.LayoutParams cellLp(int i, int w) {
        LinearLayout.LayoutParams p = lp(px(w), -1, 0);
        if (i > 0) p.leftMargin = px(10);
        return p;
    }

    private View wxCell(String top, String temp, String desc, String rain, boolean day) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(px(6), px(12), px(6), px(10));
        c.setFocusable(true);
        c.setBackground(focusBg(CARD, 12));
        c.addView(text(top, 14, !day && top.length() > 5 ? 0xFFFFC2BA : MUTED, "sans-serif-medium"), lp(-2, -2, 0));
        TextView t = text(temp, day ? 18 : 22, TXT, "sans-serif-medium");
        LinearLayout.LayoutParams tp = lp(-2, -2, 0); tp.topMargin = px(8);
        c.addView(t, tp);
        TextView ds = text(desc, 12, SOFT);
        ds.setGravity(Gravity.CENTER); ds.setMaxLines(2);
        LinearLayout.LayoutParams dp2 = lp(-2, -2, 0); dp2.topMargin = px(6);
        c.addView(ds, dp2);
        c.addView(new View(this), lp(-1, 0, 1));
        if (!rain.isEmpty() && !rain.equals("0%")) c.addView(text("precip. " + rain, 12, 0xFF8EC5FF), lp(-2, -2, 0));
        return c;
    }

    // ================================================================== canale favorite

    private List<String> favNames() {
        String s = prefs.getString("favCh", "");
        List<String> l = new ArrayList<>();
        for (String x : s.split("\n")) if (!x.isEmpty()) l.add(x);
        return l;
    }

    private void saveFavNames(List<String> l) { prefs.edit().putString("favCh", TextUtils.join("\n", l)).apply(); buildChFavs(); }

    private Channels.Ch byName(String n) {
        for (Channels.Ch c : chs.all) if (c.name.equals(n)) return c;
        return null;
    }

    private List<Channels.Ch> favChannels() {
        List<Channels.Ch> l = new ArrayList<>();
        for (String n : favNames()) { Channels.Ch c = byName(n); if (c != null) l.add(c); }
        return l;
    }

    private boolean isFav(Channels.Ch c) { return c != null && favNames().contains(c.name); }

    /** Adauga sau scoate; intoarce true daca acum e favorit. */
    private boolean toggleFav(Channels.Ch c) {
        List<String> l = favNames();
        boolean on = !l.remove(c.name);
        if (on) l.add(c.name);
        saveFavNames(l);
        return on;
    }

    private List<Channels.Ch> group(String g) {
        if (FAV.equals(g)) return favChannels();
        List<Channels.Ch> l = chs.groups.get(g);
        return l == null ? new ArrayList<Channels.Ch>() : l;
    }

    private Toast lastToast;
    private void hintToast(String s) {
        if (lastToast != null) lastToast.cancel();
        lastToast = Toast.makeText(this, s, Toast.LENGTH_SHORT);
        lastToast.show();
    }

    static final int MAX_CH_FAV = 6;

    private void buildChFavs() {
        if (chFavRow == null) return;
        View focused = getCurrentFocus();
        int focusIdx = focused != null && focused.getParent() == chFavRow ? chFavRow.indexOfChild(focused) : -1;
        chFavRow.removeAllViews();
        List<Channels.Ch> fav = favChannels();
        long now = System.currentTimeMillis();
        int n = 0;
        for (final Channels.Ch c : fav) {
            if (n >= MAX_CH_FAV) break;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(px(14), px(4), px(12), px(4));
            card.setFocusable(true); card.setClickable(true); card.setLongClickable(true);
            boolean playing = "iptv".equals(prefs.getString("lastType", "")) && prefs.getInt("lastCh", -1) == c.num - 1;
            card.setBackground(focusBg(playing ? 0xFF3A1F24 : CARD, 12));
            TextView a = text(c.num + "  " + c.name, 15, TXT, "sans-serif-medium");
            a.setSingleLine(true); a.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(a);
            Epg.Prog g = epg.now(c.epg, now);
            TextView b = text(g != null ? g.title : c.group, 12, g != null ? SOFT : MUTED);
            b.setSingleLine(true); b.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams bp = lp(-1, -2, 0); bp.topMargin = px(2);
            card.addView(b, bp);
            card.setOnClickListener(v -> enterTv(c.num - 1));
            card.setOnLongClickListener(v -> { chFavMenu(c); return true; });
            hintOn(card, "Pornește " + c.name + (g != null ? " · acum: " + g.title + " (" + hm(g.start) + "–" + hm(g.stop) + ")" : "") + " · ține apăsat OK: mută / scoate");
            LinearLayout.LayoutParams p = lp(0, -1, 1);
            if (n > 0) p.leftMargin = px(12);
            chFavRow.addView(card, p);
            n++;
        }
        if (n == 0) {
            TextView e = text("Niciun canal favorit încă. Deschide TV Online, apasă OK pentru listă și ține apăsat OK pe un canal.", 14, MUTED);
            e.setGravity(Gravity.CENTER_VERTICAL);
            e.setPadding(px(16), 0, px(16), 0);
            e.setBackground(round(0xFF161C21, 12));
            chFavRow.addView(e, lp(-1, -1, 0));
            return;
        }
        while (n < MAX_CH_FAV) { LinearLayout.LayoutParams p = lp(0, -1, 1); p.leftMargin = px(12); chFavRow.addView(new View(this), p); n++; }
        if (focusIdx >= 0 && focusIdx < chFavRow.getChildCount() && chFavRow.getChildAt(focusIdx).isFocusable()) chFavRow.getChildAt(focusIdx).requestFocus();
    }

    private void chFavMenu(final Channels.Ch c) {
        final List<String> l = favNames();
        final int i = l.indexOf(c.name);
        String[] items = {"Mută la stânga", "Mută la dreapta", "Scoate de la favorite"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(c.num + "  " + c.name)
                .setItems(items, (d, w) -> {
                    if (w == 0 && i > 0) { Collections.swap(l, i, i - 1); saveFavNames(l); }
                    else if (w == 1 && i >= 0 && i < l.size() - 1) { Collections.swap(l, i, i + 1); saveFavNames(l); }
                    else if (w == 2) { l.remove(c.name); saveFavNames(l); }
                }).show();
    }

    // ================================================================== Ghid TV (TV Online)

    private static String hm(long t) { return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(t)); }

    private void loadEpg() {
        if (epgLoading) return;
        epgLoading = true;
        new Thread(() -> {
            final Epg first = Epg.load(this);
            ui.post(() -> { epg = first; refreshGuideTile(); buildChFavs(); });
            if (Epg.stale(this) && Epg.refresh(this, Epg.ids(chs))) {
                final Epg fresh = Epg.load(this);
                ui.post(() -> { epg = fresh; refreshGuideTile(); buildChFavs(); });
            }
            ui.post(() -> epgLoading = false);
        }, "ghid").start();
    }

    /** Canalul pentru placa: ultimul vazut daca are program, altfel primul cu program. */
    private Channels.Ch guideChannel() {
        Channels.Ch c = chs.get(prefs.getInt("lastCh", 0));
        if (c != null && !epg.day(c.epg).isEmpty()) return c;
        for (Channels.Ch x : chs.all) if (!epg.day(x.epg).isEmpty()) return x;
        return null;
    }

    private void refreshGuideTile() {
        if (gtTitle == null) return;
        long now = System.currentTimeMillis();
        Channels.Ch c = guideChannel();
        Epg.Prog g = c == null ? null : epg.now(c.epg, now);
        if (g == null) {
            gtKick.setText("GHID TV");
            gtTitle.setText("Program TV");
            gtSub.setText(epg.isEmpty() ? (epgLoading ? "Se descarcă ghidul…" : "Ghidul nu e încă descărcat") : "pentru canalele TV Online");
            return;
        }
        Epg.Prog n = epg.next(c.epg, now);
        gtKick.setText("GHID · ACUM PE " + c.name.toUpperCase(RO));
        gtTitle.setText(g.title);
        gtSub.setText(hm(g.start) + "–" + hm(g.stop) + (n != null ? "\nApoi: " + n.title : ""));
    }

    private FrameLayout buildGuideLayer() {
        FrameLayout l = new FrameLayout(this);
        l.setBackgroundColor(BG);
        l.setVisibility(View.GONE);
        l.setClickable(true);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(px(28), px(22), px(28), px(16));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text("Ghid TV", 28, TXT, "sans-serif-medium"));
        TextView hh = text("OK = pornește canalul · stânga/dreapta = coloane · Înapoi = închide", 13, MUTED);
        LinearLayout.LayoutParams hp = lp(0, -2, 1); hp.leftMargin = px(24);
        head.addView(hh, hp);
        gClock = text("", 22, SOFT, "sans-serif-light");
        head.addView(gClock);
        v.addView(head, lp(-1, -2, 0));

        LinearLayout cols = new LinearLayout(this);
        LinearLayout.LayoutParams cp = lp(-1, 0, 1); cp.topMargin = px(14);
        v.addView(cols, cp);
        gCat = list(); gCh = list(); gDay = list();
        cols.addView(gCat, lp(px(220), -1, 0));
        cols.addView(sepV(), lp(px(1), -1, 0));
        cols.addView(gCh, lp(0, -1, 1));
        cols.addView(sepV(), lp(px(1), -1, 0));
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(px(18), px(20), px(6), 0);
        gChName = text("", 20, TXT, "sans-serif-medium");
        right.addView(gChName);
        gDesc = text("", 14, SOFT); gDesc.setMaxLines(4); gDesc.setEllipsize(TextUtils.TruncateAt.END); gDesc.setLineSpacing(px(2), 1);
        LinearLayout.LayoutParams dp2 = lp(-1, -2, 0); dp2.topMargin = px(6); dp2.bottomMargin = px(4);
        right.addView(gDesc, dp2);
        right.addView(gDay, lp(-1, 0, 1));
        cols.addView(right, lp(px(470), -1, 0));
        l.addView(v, new FrameLayout.LayoutParams(-1, -1));

        gCat.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View x, int pos, long id) { fillGuideChannels(pos); }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        gCat.setOnItemClickListener((p, x, pos, id) -> gCh.requestFocus());
        gCh.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View x, int pos, long id) { fillGuideDay(pos); }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        gCh.setOnItemClickListener((p, x, pos, id) -> playFromGuide(pos));
        gChLong = pos -> {
            if (pos < 0 || pos >= gChannels.size()) return;
            Channels.Ch c = gChannels.get(pos);
            boolean on = toggleFav(c);
            hintToast(on ? "★ " + c.name + " adăugat la favorite" : c.name + " scos de la favorite");
            int fi = gCatNames.indexOf(FAV);
            if (fi >= 0) { String[] r = (String[]) gCat.getAdapter().getItem(fi); r[2] = String.valueOf(favChannels().size()); ((BaseAdapter) gCat.getAdapter()).notifyDataSetChanged(); }
            fillGuideChannels(gCat.getSelectedItemPosition());
            gCh.setSelection(Math.min(pos, Math.max(0, gChannels.size() - 1)));
            fillGuideDay(gCh.getSelectedItemPosition());
        };
        gDay.setOnItemClickListener((p, x, pos, id) -> playFromGuide(gCh.getSelectedItemPosition()));
        gDay.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View x, int pos, long id) {
                Channels.Ch c = gSelCh();
                List<Epg.Prog> d = c == null ? null : epg.day(c.epg);
                if (d != null && pos < d.size()) gDesc.setText(d.get(pos).desc);
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        return l;
    }

    /** Arata/ascunde un strat peste ecranul principal; cat e deschis, focusul nu poate ajunge pe ecranul de dedesubt. */
    private void overlay(View layer, int vis) {
        layer.setVisibility(vis);
        boolean covered = (guideLayer != null && guideLayer.getVisibility() == View.VISIBLE)
                || (appsLayer != null && appsLayer.getVisibility() == View.VISIBLE)
                || (wxLayer != null && wxLayer.getVisibility() == View.VISIBLE)
                || (quickLayer != null && quickLayer.getVisibility() == View.VISIBLE);
        if (tvLayer != null) tvLayer.setDescendantFocusability(quickLayer != null && quickLayer.getVisibility() == View.VISIBLE
                ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
        home.setDescendantFocusability(covered ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
    }

    private View sepV() { View s = new View(this); s.setBackgroundColor(0xFF1E252B); return s; }

    private void openGuide() {
        if (chs.all.isEmpty()) return;
        if (Epg.stale(this)) loadEpg();
        gClock.setText(hm(System.currentTimeMillis()));
        gCatNames = new ArrayList<>();
        List<String[]> rows = new ArrayList<>();
        int with = 0;
        for (Channels.Ch c : chs.all) if (!epg.day(c.epg).isEmpty()) with++;
        List<Channels.Ch> fav = favChannels();
        if (!fav.isEmpty()) { gCatNames.add(FAV); rows.add(new String[]{"", FAV, String.valueOf(fav.size())}); }
        if (with > 0) { gCatNames.add(""); rows.add(new String[]{"", "Cu program", String.valueOf(with)}); }
        for (String g : chs.groups.keySet()) { gCatNames.add(g); rows.add(new String[]{"", g, String.valueOf(chs.groups.get(g).size())}); }
        gCat.setAdapter(new RowAdapter(rows));
        overlay(guideLayer, View.VISIBLE);
        gCat.setSelection(0);
        fillGuideChannels(0);
        Channels.Ch last = chs.get(prefs.getInt("lastCh", 0));
        int sel = last == null ? 0 : Math.max(0, gChannels.indexOf(last));
        gCh.setSelection(sel);
        fillGuideDay(sel);
        gCh.requestFocus();
    }

    private void closeGuide() { overlay(guideLayer, View.GONE); liveTile.requestFocus(); }

    private void fillGuideChannels(int cat) {
        if (cat < 0 || cat >= gCatNames.size()) return;
        String g = gCatNames.get(cat);
        gChannels = new ArrayList<>();
        if (g.isEmpty()) { for (Channels.Ch c : chs.all) if (!epg.day(c.epg).isEmpty()) gChannels.add(c); }
        else gChannels.addAll(group(g));
        long now = System.currentTimeMillis();
        List<String[]> rows = new ArrayList<>();
        for (Channels.Ch c : gChannels) {
            Epg.Prog p = epg.now(c.epg, now);
            rows.add(new String[]{String.valueOf(c.num), (isFav(c) ? "★ " : "") + c.name, p == null ? "" : hm(p.start) + "–" + hm(p.stop),
                    p == null ? (c.epg == null ? "fără program" : "") : p.title});
        }
        gCh.setAdapter(new RowAdapter(rows));
        fillGuideDay(0);
    }

    private Channels.Ch gSelCh() {
        int i = gCh.getSelectedItemPosition();
        return i >= 0 && i < gChannels.size() ? gChannels.get(i) : (gChannels.isEmpty() ? null : gChannels.get(0));
    }

    private void fillGuideDay(int pos) {
        Channels.Ch c = pos >= 0 && pos < gChannels.size() ? gChannels.get(pos) : null;
        List<String[]> rows = new ArrayList<>();
        if (c == null) { gChName.setText(""); gDesc.setText(""); gDay.setAdapter(new RowAdapter(rows)); return; }
        gChName.setText(c.num + "  " + c.name);
        long now = System.currentTimeMillis();
        List<Epg.Prog> d = epg.day(c.epg);
        int cur = epg.nowIndex(c.epg, now);
        String lastDay = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(now));
        for (int i = 0; i < d.size(); i++) {
            Epg.Prog p = d.get(i);
            String day = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(p.start));
            String tag = i == cur ? "● acum" : (!day.equals(lastDay) ? "mâine" : "");
            rows.add(new String[]{hm(p.start), p.title, tag});
        }
        gDay.setAdapter(new RowAdapter(rows));
        if (cur >= 0) gDay.setSelection(cur);
        gDesc.setText(cur >= 0 ? d.get(cur).desc : (d.isEmpty() ? "Pentru acest canal nu există program." : ""));
    }

    private void playFromGuide(int pos) {
        if (pos < 0 || pos >= gChannels.size()) return;
        overlay(guideLayer, View.GONE);
        enterTv(gChannels.get(pos).num - 1);
    }

    // ================================================================== ceas, vreme

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Date d = new Date();
            String hm = new SimpleDateFormat("HH:mm", RO).format(d);
            String ds = new SimpleDateFormat("EEEE, d MMMM", RO).format(d);
            ds = ds.substring(0, 1).toUpperCase(RO) + ds.substring(1);
            clock.setText(hm); date.setText(ds);
            int h = Integer.parseInt(new SimpleDateFormat("H", RO).format(d));
            greet.setText(h >= 5 && h < 11 ? "Bună dimineața" : h < 18 && h >= 11 ? "Bună ziua" : "Bună seara");
            if (saverOn) { svClock.setText(hm); svDate.setText(ds); moveSaver(); }
            refreshGuideTile();
            if (mode == HOME && !saverOn) buildChFavs();
            if (d.getTime() % (5 * 60000) < 61000) refreshRam();
            ui.removeCallbacks(this);
            ui.postDelayed(this, 60000 - (System.currentTimeMillis() % 60000) + 50);
        }
    };

    private void refreshWeather() {
        showWeather();
        new Thread(() -> { if (Weather.refresh(prefs)) ui.post(this::showWeather); }).start();
    }

    private void showWeather() {
        Weather.Now w = Weather.read(prefs);
        wxTemp.setText(w.temp.isEmpty() ? "" : w.temp + "  " + w.text);
        wxCity.setText(Weather.city(prefs));
        svTemp.setText(w.temp);
        svText.setText(Weather.city(prefs) + (w.text.isEmpty() ? "" : " · " + w.text));
        svDays.removeAllViews();
        for (int i = 0; i < w.days.length; i++) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.addView(text(w.days[i], 16, 0xFF8C99A5));
            TextView t = text(w.dayTemps[i], 18, 0xFFC3CCD4); LinearLayout.LayoutParams p = lp(-2, -2, 0); p.topMargin = px(6); col.addView(t, p);
            TextView x = text(w.dayText[i], 13, 0xFF6F7B86); LinearLayout.LayoutParams p2 = lp(-2, -2, 0); p2.topMargin = px(4); col.addView(x, p2);
            LinearLayout.LayoutParams cp = lp(-2, -2, 0); cp.rightMargin = px(36);
            svDays.addView(col, cp);
        }
    }

    // ================================================================== screensaver

    private FrameLayout buildSaver() {
        FrameLayout s = new FrameLayout(this);
        s.setBackgroundColor(Color.BLACK);
        s.setVisibility(View.GONE);
        saverBox = new LinearLayout(this);
        saverBox.setOrientation(LinearLayout.VERTICAL);
        svClock = text("", 170, 0xFFE6EBEF, "sans-serif-thin");
        svDate = text("", 30, 0xFF8C99A5, "sans-serif-light");
        saverBox.addView(svClock, lp(-2, -2, 0));
        LinearLayout.LayoutParams dp1 = lp(-2, -2, 0); dp1.leftMargin = px(8); dp1.topMargin = px(6);
        saverBox.addView(svDate, dp1);
        LinearLayout w = new LinearLayout(this);
        w.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout now = new LinearLayout(this);
        now.setOrientation(LinearLayout.VERTICAL);
        svTemp = text("", 44, 0xFFD9E0E6, "sans-serif-light");
        svText = text("", 18, 0xFF8C99A5);
        now.addView(svTemp, lp(-2, -2, 0)); LinearLayout.LayoutParams tp = lp(-2, -2, 0); tp.topMargin = px(4); now.addView(svText, tp);
        LinearLayout.LayoutParams np = lp(-2, -2, 0); np.rightMargin = px(40);
        w.addView(now, np);
        View sep = new View(this); sep.setBackgroundColor(0xFF2A3138);
        LinearLayout.LayoutParams spp = lp(px(1), px(64), 0); spp.rightMargin = px(40);
        w.addView(sep, spp);
        svDays = new LinearLayout(this);
        w.addView(svDays);
        LinearLayout.LayoutParams wp = lp(-2, -2, 0); wp.leftMargin = px(8); wp.topMargin = px(32);
        saverBox.addView(w, wp);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2);
        bp.leftMargin = px(150); bp.topMargin = px(130);
        s.addView(saverBox, bp);
        TextView h = text("Orice tastă = înapoi", 14, 0xFF4F5A64);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        hp.rightMargin = px(40); hp.bottomMargin = px(30);
        s.addView(h, hp);
        return s;
    }

    private final Runnable saverCheck = new Runnable() {
        @Override public void run() {
            int min = prefs.getInt("saver", 5);
            if (resumed && mode == HOME && !saverOn && min > 0 && appsLayer.getVisibility() != View.VISIBLE
                    && guideLayer.getVisibility() != View.VISIBLE && !screenOff
                    && quickLayer.getVisibility() != View.VISIBLE && wxLayer.getVisibility() != View.VISIBLE
                    && System.currentTimeMillis() - lastKey >= min * 60000L) showSaver();
            ui.removeCallbacks(this);
            if (resumed) ui.postDelayed(this, 20000);
        }
    };

    private void showSaver() {
        saverOn = true;
        stopPreview(true);
        showWeather();
        saver.setVisibility(View.VISIBLE);
        tick.run();
    }

    private void hideSaver() {
        saverOn = false;
        saver.setVisibility(View.GONE);
        lastKey = System.currentTimeMillis();
        refreshWeather();
        schedulePreview(300);
    }

    private final Random rnd = new Random();

    private void moveSaver() {
        saverBox.setTranslationX(px(rnd.nextInt(121) - 60));
        saverBox.setTranslationY(px(rnd.nextInt(101) - 50));
    }

    private void cycleSaver() {
        int[] opts = {0, 2, 5, 10};
        int cur = prefs.getInt("saver", 5), next = 5;
        for (int i = 0; i < opts.length; i++) if (opts[i] == cur) next = opts[(i + 1) % opts.length];
        prefs.edit().putInt("saver", next).apply();
        updateSaverText();
    }

    private void updateSaverText() {
        int m = prefs.getInt("saver", 5);
        saverText.setText("⚙  Panou rapid");
    }

    // ================================================================== fundal cu "gaura" pentru video

    /** Deseneaza fundalul inchis peste tot, mai putin in dreptunghiul in care se vede video-ul
     *  (planul video hardware pentru TV/HDMI sau SurfaceView pentru TV Online). */
    static final class Hole extends FrameLayout {
        private final Rect hole = new Rect();
        private boolean full;
        private final Paint clear = new Paint();

        Hole(Context c) {
            super(c);
            setWillNotDraw(false);
            clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        }

        void hole(Rect r) { hole.set(r); full = false; invalidate(); }
        void none() { hole.setEmpty(); full = false; invalidate(); }
        void all() { full = true; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            if (full) { c.drawColor(0, PorterDuff.Mode.CLEAR); return; }
            c.drawColor(BG, PorterDuff.Mode.SRC);
            if (!hole.isEmpty()) c.drawRect(hole, clear);
        }
    }
}
