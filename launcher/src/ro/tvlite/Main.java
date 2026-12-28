package ro.tvlite;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** Launcher minimalist pentru televizoare CVTE (MT5510). Fara animatii, fara biblioteci. */
public class Main extends Activity {

    // --- Serviciul TV CVTE (acelasi pe care il foloseste launcher-ul original Zeasn) ---
    private static final String SVC_ACTION = "com.cvte.tv.api.TV_API_SERVICE";
    private static final String SVC_PKG = "com.cvte.tv.api.impl";

    static final class Source {
        int id; String name; String status; String category;
    }

    static final class App {
        String label; ComponentName cn; Drawable icon;
    }

    private final Handler ui = new Handler();
    private volatile Object srcApi;
    private boolean bound;

    private LinearLayout sourceRow;
    private TextView clock, date;
    private GridView grid;
    private AppAdapter adapter;
    private final List<App> apps = new ArrayList<>();
    private volatile boolean appsDirty = true;
    private SharedPreferences prefs;
    private float dp;

    /** Televizor CVTE (cu surse proprii) sau un TV box? */
    private boolean cvte() {
        try { return getPackageManager().getApplicationInfo(SVC_PKG, 0).enabled; } catch (Exception e) { return false; }
    }

    /** Interfata e desenata pentru 1280x720 dp; unele aparate folosesc alta densitate. */
    @Override protected void attachBaseContext(Context c) {
        super.attachBaseContext(c);
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        ((android.view.WindowManager) c.getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(m);
        android.content.res.Configuration k = new android.content.res.Configuration();
        k.densityDpi = Math.max(120, Math.round(Math.max(m.widthPixels, m.heightPixels) * 160f / 1280f));
        applyOverrideConfiguration(k);
    }

    // ------------------------------------------------------------------ ciclul de viata

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("p", MODE_PRIVATE);
        setContentView(buildUi());
        showFallbackSources();
        if (cvte()) bindTvService();

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);
    }

    @Override
    protected void onResume() {
        super.onResume();
        tick.run();
        if (appsDirty) loadApps();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) { }
        if (bound) try { unbindService(conn); } catch (Exception ignored) { }
    }

    @Override
    public void onBackPressed() { /* launcher: Back nu face nimic */ }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        focusLastSource();
    }

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            appsDirty = true;
            if (hasWindowFocus()) loadApps();
        }
    };

    // ------------------------------------------------------------------ interfata

    private int px(float v) { return Math.round(v * dp); }

    private Drawable focusBg(int normal, int focused) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setColor(focused); on.setCornerRadius(px(10)); on.setStroke(px(3), Color.WHITE);
        GradientDrawable off = new GradientDrawable();
        off.setColor(normal); off.setCornerRadius(px(10));
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[]{android.R.attr.state_selected}, on);
        s.addState(new int[]{android.R.attr.state_pressed}, on);
        s.addState(new int[]{}, off);
        s.setExitFadeDuration(0); s.setEnterFadeDuration(0);
        return s;
    }

    private TextView label(String t, float sp, int color) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        return v;
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF101418);
        root.setPadding(px(48), px(28), px(48), px(16));

        // Bara de sus: titlu + ceas
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label(cvte() ? "Surse" : "TV Lite", 26, 0xFFB0BEC5);
        title.setGravity(Gravity.START);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout clk = new LinearLayout(this);
        clk.setOrientation(LinearLayout.VERTICAL);
        clk.setGravity(Gravity.END);
        clock = label("", 44, Color.WHITE);
        date = label("", 18, 0xFFB0BEC5);
        clock.setGravity(Gravity.END); date.setGravity(Gravity.END);
        clk.addView(clock); clk.addView(date);
        top.addView(clk);
        root.addView(top);

        // Randul cu surse (butoane mari)
        sourceRow = new LinearLayout(this);
        sourceRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(-1, px(130));
        srp.topMargin = px(10);
        root.addView(sourceRow, srp);

        TextView at = label("Aplicații", 26, 0xFFB0BEC5);
        LinearLayout.LayoutParams atp = new LinearLayout.LayoutParams(-2, -2);
        atp.topMargin = px(26); atp.bottomMargin = px(8);
        root.addView(at, atp);

        grid = new GridView(this);
        grid.setNumColumns(6);
        grid.setVerticalSpacing(px(12));
        grid.setHorizontalSpacing(px(12));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(focusBg(0x00000000, 0xFF1E88E5));
        grid.setDrawSelectorOnTop(false);
        grid.setVerticalScrollBarEnabled(false);
        grid.setCacheColorHint(0);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid.setLayoutAnimation(null);
        grid.setPadding(px(4), px(4), px(4), px(4));
        grid.setClipToPadding(false);
        adapter = new AppAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                launch(apps.get(pos).cn);
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", apps.get(pos).cn.getPackageName(), null));
                start(i);
                return true;
            }
        });
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        return root;
    }

    private View sourceButton(String text, String sub, View.OnClickListener l) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        b.setClickable(true);
        b.setBackground(focusBg(0xFF263238, 0xFF1E88E5));
        b.addView(label(text, 30, Color.WHITE));
        if (sub != null) b.addView(label(sub, 15, 0xFFCFD8DC));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.rightMargin = px(14);
        b.setLayoutParams(lp);
        return b;
    }

    private final View.OnClickListener settingsClick = new View.OnClickListener() {
        @Override public void onClick(View v) {
            start(new Intent(android.provider.Settings.ACTION_SETTINGS));
        }
    };

    /** Inainte sa raspunda serviciul TV: un buton care deschide ecranul TV (ultima sursa). */
    private void showFallbackSources() {
        sourceRow.removeAllViews();
        final Intent lite2 = getPackageManager().getLaunchIntentForPackage("ro.tvlite2");
        if (!cvte()) {
            if (lite2 != null) sourceRow.addView(sourceButton("TV Lite 2", "TV Online, ghid, vreme", new View.OnClickListener() {
                @Override public void onClick(View v) { start(lite2); }
            }));
        } else sourceRow.addView(sourceButton("Ecran TV", "ultima sursă", new View.OnClickListener() {
            @Override public void onClick(View v) { gotoTv(); }
        }));
        sourceRow.addView(sourceButton("Setări", null, settingsClick));
        sourceRow.getChildAt(0).requestFocus();
    }

    private void showSources(List<Source> list) {
        sourceRow.removeAllViews();
        for (final Source s : list) {
            String name = s.name;
            if ("TV".equalsIgnoreCase(name)) name = "TV";
            String sub = "TV".equalsIgnoreCase(s.name) ? "antenă" : null;
            View b = sourceButton(name, sub, new View.OnClickListener() {
                @Override public void onClick(View v) { switchSource(s.id); }
            });
            b.setTag(s.id);
            sourceRow.addView(b);
        }
        sourceRow.addView(sourceButton("Setări", null, settingsClick));
        focusLastSource();
    }

    private void focusLastSource() {
        if (sourceRow == null) return;
        int last = prefs.getInt("last", Integer.MIN_VALUE);
        for (int i = 0; i < sourceRow.getChildCount(); i++) {
            View c = sourceRow.getChildAt(i);
            if (c.getTag() instanceof Integer && (Integer) c.getTag() == last) { c.requestFocus(); return; }
        }
        if (sourceRow.getChildCount() > 0) sourceRow.getChildAt(0).requestFocus();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Date d = new Date();
            Locale ro = new Locale("ro", "RO");
            clock.setText(new SimpleDateFormat("HH:mm", ro).format(d));
            String ds = new SimpleDateFormat("EEEE, d MMMM", ro).format(d);
            date.setText(ds.substring(0, 1).toUpperCase(ro) + ds.substring(1));
            ui.removeCallbacks(this);
            ui.postDelayed(this, 60000 - (System.currentTimeMillis() % 60000) + 50);
        }
    };

    // ------------------------------------------------------------------ pornire aplicatii

    private void start(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            overridePendingTransition(0, 0);
        } catch (Exception ignored) { }
    }

    private void launch(ComponentName cn) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setComponent(cn);
        i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        start(i);
    }

    private void gotoTv() {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory("android.intent.category.TV_HOME");
        i.putExtra("isLauncherGoToTv", true);
        start(i);
    }

    // ------------------------------------------------------------------ surse (serviciul CVTE)

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, final IBinder mgr) {
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        Object api = getSourceApi(mgr);
                        srcApi = api;
                        final List<Source> list = getSources(api);
                        if (list != null && !list.isEmpty()) {
                            ui.post(new Runnable() { @Override public void run() { showSources(list); } });
                        }
                        android.util.Log.i("TVLite", "surse: " + (list == null ? "null" : list.size()));
                    } catch (Throwable e) { android.util.Log.e("TVLite", "eroare surse", e); }
                }
            }).start();
        }
        @Override public void onServiceDisconnected(ComponentName n) { srcApi = null; }
    };

    private void bindTvService() {
        try {
            Intent i = new Intent(SVC_ACTION);
            i.setPackage(SVC_PKG);
            bound = bindService(i, conn, BIND_AUTO_CREATE);
            android.util.Log.i("TVLite", "bind=" + bound);
        } catch (Exception e) { bound = false; android.util.Log.e("TVLite", "bind fail", e); }
    }

    /** Biblioteca CVTE (cn.cvte.tv.api.jar) e in BOOTCLASSPATH, deci clasele ei sunt disponibile
     *  oricarei aplicatii. Le folosim prin reflectie, exact ca launcher-ul original. */
    private static Object getSourceApi(IBinder mgr) throws Exception {
        Class<?> stub = Class.forName("com.cvte.tv.api.aidl.ITvApiManager$Stub");
        Object m = stub.getMethod("asInterface", IBinder.class).invoke(null, mgr);
        return m.getClass().getMethod("getTVApiSystemInputSource").invoke(m);
    }

    private static List<Source> getSources(Object api) throws Exception {
        List<Source> out = new ArrayList<>();
        if (api == null) return out;
        List<?> l = (List<?>) api.getClass().getMethod("eventSystemInputSourceGetList").invoke(api);
        if (l == null) return out;
        for (Object e : l) {
            if (e == null) continue;
            Class<?> c = e.getClass();
            Source s = new Source();
            s.id = c.getField("id").getInt(e);
            Object n = c.getField("name").get(e);
            s.name = n == null ? null : n.toString();
            Object st = null, ca = null;
            try { st = c.getField("status").get(e); } catch (Exception ignored) { }
            try { ca = c.getField("category").get(e); } catch (Exception ignored) { }
            s.status = st == null ? null : st.toString();
            s.category = ca == null ? null : ca.toString();
            android.util.Log.i("TVLite", "sursa id=" + s.id + " name=" + s.name + " " + s.status + " " + s.category);
            if (s.id < 0 || "INPUT_STATUS_HIDE".equals(s.status) || TextUtils.isEmpty(s.name)) continue;
            out.add(s);
        }
        return out;
    }

    private void switchSource(final int id) {
        prefs.edit().putInt("last", id).apply();
        final Object api = srcApi;
        if (api == null) { gotoTv(); return; }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Object ok = api.getClass().getMethod("eventSystemInputSourceSetInputSource", int.class).invoke(api, id);
                    android.util.Log.i("TVLite", "setInputSource(" + id + ") = " + ok);
                } catch (Throwable e) { android.util.Log.e("TVLite", "setInputSource", e); }
                ui.post(new Runnable() { @Override public void run() { gotoTv(); } });
            }
        }).start();
    }

    // ------------------------------------------------------------------ lista de aplicatii

    private void loadApps() {
        appsDirty = false;
        new Thread(new Runnable() {
            @Override public void run() {
                final List<App> list = queryApps();
                ui.post(new Runnable() {
                    @Override public void run() {
                        apps.clear(); apps.addAll(list); adapter.notifyDataSetChanged();
                    }
                });
            }
        }).start();
    }

    private List<App> queryApps() {
        PackageManager pm = getPackageManager();
        List<App> list = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        seen.add(getPackageName());
        String[] cats = {"android.intent.category.LEANBACK_LAUNCHER", Intent.CATEGORY_LAUNCHER};
        int icon = px(64);
        for (String cat : cats) {
            Intent q = new Intent(Intent.ACTION_MAIN);
            q.addCategory(cat);
            List<ResolveInfo> ris = pm.queryIntentActivities(q, 0);
            for (ResolveInfo ri : ris) {
                String pkg = ri.activityInfo.packageName;
                if (!seen.add(pkg)) continue;
                App a = new App();
                a.cn = new ComponentName(pkg, ri.activityInfo.name);
                CharSequence l = ri.loadLabel(pm);
                a.label = l == null ? pkg : l.toString();
                try {
                    Drawable d = ri.loadIcon(pm);
                    d.setBounds(0, 0, icon, icon);
                    a.icon = d;
                } catch (Exception e) { a.icon = new ColorDrawable(Color.GRAY); }
                list.add(a);
            }
        }
        Collections.sort(list, new Comparator<App>() {
            @Override public int compare(App x, App y) { return x.label.compareToIgnoreCase(y.label); }
        });
        return list;
    }

    private final class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return apps.size(); }
        @Override public Object getItem(int p) { return apps.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) {
                LinearLayout c = new LinearLayout(Main.this);
                c.setOrientation(LinearLayout.VERTICAL);
                c.setGravity(Gravity.CENTER);
                c.setPadding(px(6), px(10), px(6), px(8));
                c.setBackgroundColor(0x00000000);
                ImageView iv = new ImageView(Main.this);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                c.addView(iv, new LinearLayout.LayoutParams(px(64), px(64)));
                TextView tv = label("", 16, Color.WHITE);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
                tl.topMargin = px(6);
                c.addView(tv, tl);
                c.setLayoutParams(new GridView.LayoutParams(-1, px(120)));
                v = c;
            }
            App a = apps.get(pos);
            LinearLayout c = (LinearLayout) v;
            ((ImageView) c.getChildAt(0)).setImageDrawable(a.icon);
            ((TextView) c.getChildAt(1)).setText(a.label);
            return v;
        }
    }
}
