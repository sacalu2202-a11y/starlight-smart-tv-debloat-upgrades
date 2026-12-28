package ro.tvlite2;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/** Fereastra cu codul de asociere a telefonului. Se inchide singura dupa asociere sau dupa 90 s. */
public class PairActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context c) { super.attachBaseContext(c); Dev.scale(this, c); }

    private static WeakReference<PairActivity> cur;
    private final Handler h = new Handler();
    private TextView code, who;

    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        if (code != null) { code.setText(spaced(Remote.pairCode)); who.setText(Remote.pairName); }
        h.removeCallbacksAndMessages(null);
        h.postDelayed(this::finish, 90000);
    }

    static void closeAll() {
        PairActivity a = cur == null ? null : cur.get();
        if (a != null) a.runOnUiThread(a::finish);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        PairActivity old = cur == null ? null : cur.get();
        if (old != null && old != this) old.finish();
        cur = new WeakReference<>(this);
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(0x99000000);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = (int) (40 * dp);
        card.setPadding(p, (int) (32 * dp), p, (int) (32 * dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1C232B); bg.setCornerRadius(24 * dp);
        card.setBackground(bg);
        card.addView(tv("Telefon nou vrea să se conecteze", 26, 0xFFE8ECF1));
        code = tv(spaced(Remote.pairCode), 72, 0xFFFFB4AB);
        code.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        code.setPadding(0, (int) (12 * dp), 0, (int) (8 * dp));
        card.addView(code);
        who = tv(Remote.pairName, 20, 0xFFA9B2BC);
        card.addView(who);
        card.addView(tv("Scrie codul în aplicația de pe telefon.  Înapoi = refuză", 18, 0xFF8E98A3));
        root.addView(card);
        setContentView(root);
        h.postDelayed(this::finish, 90000);
    }

    private static String spaced(String c) {
        if (c == null) return "----";
        StringBuilder s = new StringBuilder();
        for (char ch : c.toCharArray()) { if (s.length() > 0) s.append(' '); s.append(ch); }
        return s.toString();
    }

    private TextView tv(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color); t.setGravity(Gravity.CENTER);
        return t;
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_BACK) { Remote.pairCode = null; finish(); return true; }
        return super.onKeyDown(k, e);
    }

    @Override protected void onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy(); }
}
