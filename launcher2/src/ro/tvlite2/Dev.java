package ro.tvlite2;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONObject;

/** Pe ce aparat rulam si ce stie sa faca. Televizoarele CVTE au surse, PIP, mod imagine/sunet;
 *  un TV box are doar partea comuna. Telefonul primeste lista ("caps") si arata doar ce exista. */
final class Dev {
    private static Boolean cvte;

    /** Televizor CVTE (serviciul TV exista)? */
    static synchronized boolean cvte(Context c) {
        if (cvte == null) {
            try { cvte = c.getPackageManager().getApplicationInfo("com.cvte.tv.api.impl", 0).enabled; }
            catch (Exception e) { cvte = false; }
        }
        return cvte;
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("p", Context.MODE_PRIVATE); }

    static String name(Context c) {
        String s = prefs(c).getString("devName", "");
        return !s.isEmpty() ? s : cvte(c) ? "Starlight 24DM6500" : "TV box";
    }

    static String model(Context c) { return cvte(c) ? "Starlight 24DM6500" : "TV box " + Build.DEVICE; }

    /** Identificator stabil, ca telefonul sa recunoasca televizorul si dupa ce i se schimba IP-ul. */
    static synchronized String id(Context c) {
        String s = prefs(c).getString("devId", "");
        if (s.isEmpty()) {
            s = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            prefs(c).edit().putString("devId", s).commit();
        }
        return s;
    }

    static JSONObject describe(Context c) throws org.json.JSONException {
        JSONArray a = new JSONArray();
        for (String s : new String[]{"iptv", "st", "apps", "vol", "media", "kb", "mouse"}) a.put(s);
        if (cvte(c)) for (String s : new String[]{"src", "pic", "snd", "bright", "bklt", "bl"}) a.put(s);
        return new JSONObject().put("id", id(c)).put("name", name(c)).put("model", model(c)).put("caps", a);
    }

    // ------------------------------------------------------------------ marimea interfetei
    // Interfata e desenata pentru 1280x720 dp (1080p la 240 dpi, ca pe Starlight). Alte aparate
    // folosesc 320 dpi (960x540 dp) si randul de jos ar iesi din ecran.

    private static Configuration config(Context c) {
        DisplayMetrics m = new DisplayMetrics();
        ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(m);
        Configuration k = new Configuration();
        k.densityDpi = Math.max(120, Math.round(Math.max(m.widthPixels, m.heightPixels) * 160f / 1280f));
        return k;
    }

    static void scale(Activity a, Context base) { a.applyOverrideConfiguration(config(base)); }

    static Context scaled(Context base) {
        try { return base.createConfigurationContext(config(base)); } catch (Exception e) { return base; }
    }
}
