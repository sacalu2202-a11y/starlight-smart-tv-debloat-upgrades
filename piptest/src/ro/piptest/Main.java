package ro.piptest;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Test: micsoreaza imaginea TV (antena/HDMI) intr-o fereastra, prin API-ul CVTE ScreenWindow. */
public class Main extends Activity {
    static final String T = "PIPTest";
    Object win;            // ITVApiScreenWindowAidl
    Object src;            // ITVApiSystemInputSourceAidl
    TextView info;
    android.os.Handler bg;
    // fereastra de test, in pixeli 1920x1080: dreapta-sus
    static final int X = 1200, Y = 120, W = 640, H = 360;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        android.os.HandlerThread ht = new android.os.HandlerThread("api"); ht.start(); bg = new android.os.Handler(ht.getLooper());
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        // panou intunecat stanga, cu instructiuni; zona din dreapta ramane transparenta
        info = new TextView(this);
        info.setTextColor(Color.WHITE); info.setTextSize(22); info.setPadding(60, 60, 60, 60);
        info.setBackgroundColor(0xE0101418);
        info.setText("Test fereastra TV\n\n1 = micsoreaza (pixeli 1920x1080)\n2 = micsoreaza (coordonate 1280x720)\n3 = micsoreaza (procente)\n0 = ecran complet\n\nse conecteaza...");
        root.addView(info, new FrameLayout.LayoutParams(1100, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.LEFT));
        setContentView(root);
        Intent i = new Intent("com.cvte.tv.api.TV_API_SERVICE");
        i.setPackage("com.cvte.tv.api.impl");
        Log.i(T, "bind=" + bindService(i, conn, BIND_AUTO_CREATE));
    }

    final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, final IBinder mgr) {
            bg.post(new Runnable() { @Override public void run() {
            try {
                Class<?> stub = Class.forName("com.cvte.tv.api.aidl.ITvApiManager$Stub");
                Object m = stub.getMethod("asInterface", IBinder.class).invoke(null, mgr);
                win = m.getClass().getMethod("getTVApiScreenWindow").invoke(m);
                Log.i(T, "window api=" + win);
                Log.i(T, "cer api surse...");
                src = m.getClass().getMethod("getTVApiSystemInputSource").invoke(m);
                Log.i(T, "src api=" + src);
                say("conectat: " + (win != null));
            } catch (Throwable e) { Log.e(T, "connect", e); say("eroare: " + e); }
            }});
        }
        @Override public void onServiceDisconnected(ComponentName n) { win = null; }
    };

    void say(final String s) {
        runOnUiThread(new Runnable() { @Override public void run() {
            CharSequence t = info.getText(); String base = t.toString();
            int k = base.lastIndexOf("\n\n"); info.setText(base.substring(0, k) + "\n\n" + s);
        }});
    }

    void pip(int x, int y, int w, int h) {
        try {
            Object r = win.getClass().getMethod("eventScreenWindowSetPipValue", int.class, int.class, int.class, int.class).invoke(win, x, y, w, h);
            Log.i(T, "pip(" + x + "," + y + "," + w + "," + h + ")=" + r); say("pip " + x + "," + y + "," + w + "," + h + " -> " + r);
        } catch (Throwable e) { Log.e(T, "pip", e); say("eroare pip: " + e.getCause()); }
    }

    void source(int id) {
        try {
            Object r = src.getClass().getMethod("eventSystemInputSourceSetInputSource", int.class).invoke(src, id);
            Log.i(T, "source(" + id + ")=" + r); say("sursa " + id + " -> " + r);
        } catch (Throwable e) { Log.e(T, "source", e); say("eroare sursa: " + e.getCause()); }
    }

    void mute(boolean m) {
        try {
            Object r = win.getClass().getMethod("eventScreenWindowMute", boolean.class).invoke(win, m);
            Object g = win.getClass().getMethod("eventScreenWindowGetMute").invoke(win);
            Log.i(T, "mute(" + m + ")=" + r + " get=" + g); say("mute " + m + " -> " + r + " / " + g);
        } catch (Throwable e) { Log.e(T, "mute", e); say("eroare mute: " + e.getCause()); }
    }

    void full() {
        try {
            Object r = win.getClass().getMethod("eventScreenWindowSetFull").invoke(win);
            Log.i(T, "full=" + r); say("ecran complet -> " + r);
        } catch (Throwable e) { Log.e(T, "full", e); say("eroare full: " + e.getCause()); }
    }

    @Override public boolean onKeyDown(final int code, KeyEvent e) {
        Log.i(T, "key " + code);
        if (win == null) return super.onKeyDown(code, e);
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
            bg.post(new Runnable() { @Override public void run() { act(code); } });
            return true;
        }
        return super.onKeyDown(code, e);
    }

    void act(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_1: pip(X, Y, W, H); return;
            case KeyEvent.KEYCODE_2: pip(800, 80, 427, 240); return;
            case KeyEvent.KEYCODE_3: pip(62, 11, 33, 33); return;
            case KeyEvent.KEYCODE_0: full(); return;
            case KeyEvent.KEYCODE_5: source(2); pip(X, Y, W, H); return;
            case KeyEvent.KEYCODE_6: source(0); pip(X, Y, W, H); return;
            case KeyEvent.KEYCODE_8: mute(true); return;
            case KeyEvent.KEYCODE_9: mute(false); return;
            case KeyEvent.KEYCODE_7: pip(X, Y, W, H); source(2); return;
        }
    }

    @Override protected void onDestroy() {
        if (win != null) full();
        try { unbindService(conn); } catch (Exception ignored) { }
        super.onDestroy();
    }
}
