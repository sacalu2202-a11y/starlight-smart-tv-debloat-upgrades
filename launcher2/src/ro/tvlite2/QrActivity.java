package ro.tvlite2;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;

/** Cod QR pentru instalarea aplicatiei de telefon. APK-ul e in assets si e dat direct de televizor,
 *  in reteaua din casa, doar cat timp ecranul asta e deschis. */
public class QrActivity extends Activity {
    static final int PORT = 47812;
    private static final String APK = "tv-lite-remote.apk";
    private static WeakReference<QrActivity> cur;
    private final Handler h = new Handler();
    private ServerSocket server;
    private TextView status;

    @Override protected void attachBaseContext(android.content.Context c) { super.attachBaseContext(c); Dev.scale(this, c); }

    static void closeAll() {
        QrActivity a = cur == null ? null : cur.get();
        if (a != null) a.runOnUiThread(a::finish);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cur = new WeakReference<>(this);
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(0xCC000000);
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        int p = (int) (36 * dp);
        card.setPadding(p, p, p, p);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1C232B); bg.setCornerRadius(24 * dp);
        card.setBackground(bg);
        String ip = ip(), url = "http://" + ip + ":" + PORT;
        boolean ok = ip != null && serve();
        if (ok) {
            ImageView q = new ImageView(this);
            q.setImageBitmap(Qr.bitmap(url, Math.max(4, (int) (9 * dp))));
            card.addView(q);
        }
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(ok ? p : 0, 0, 0, 0);
        t.addView(tv("Telecomanda pe telefon", 28, 0xFFE8ECF1, 0));
        if (ok) {
            t.addView(tv("1.  Leagă telefonul (Android) la același Wi-Fi", 19, 0xFFC9D3DC, 18 * dp));
            t.addView(tv("2.  Scanează codul cu camera telefonului", 19, 0xFFC9D3DC, 10 * dp));
            t.addView(tv("3.  Apasă „Descarcă”, apoi instalează", 19, 0xFFC9D3DC, 10 * dp));
            t.addView(tv("4.  Deschide TV Lite Remote și alege „" + Dev.name(this) + "”", 19, 0xFFC9D3DC, 10 * dp));
            t.addView(tv("Sau scrie în browser:  " + url.substring(7), 17, 0xFF8FA0B0, 20 * dp));
            status = tv("Înapoi = închide", 17, 0xFF8FA0B0, 8 * dp);
        } else status = tv("Televizorul nu e conectat la rețea. Verifică internetul și încearcă din nou.", 19, 0xFFFFB4AB, 18 * dp);
        t.addView(status);
        card.addView(t, new LinearLayout.LayoutParams((int) (520 * dp), -2));
        root.addView(card);
        setContentView(root);
        h.postDelayed(this::finish, 10 * 60_000);
    }

    private TextView tv(String s, int sp, int color, float top) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color); t.setPadding(0, (int) top, 0, 0);
        return t;
    }

    /** Adresa din reteaua casei (cablu sau Wi-Fi). */
    private static String ip() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback() || !(n.getName().startsWith("eth") || n.getName().startsWith("wlan"))) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
            }
        } catch (Exception ignored) { }
        return null;
    }

    private boolean serve() {
        final ServerSocket s;
        try {
            s = new ServerSocket();
            s.setReuseAddress(true);
            s.bind(new java.net.InetSocketAddress(PORT), 4);
        } catch (Exception e) { Log.w(Tv.T, "qr: " + e); return false; }
        server = s;
        new Thread(() -> {
            while (!s.isClosed()) {
                try { final Socket c = s.accept(); new Thread(() -> answer(c), "qr-client").start(); }
                catch (Exception e) { if (!s.isClosed()) Log.w(Tv.T, "qr: " + e); }
            }
        }, "qr-server").start();
        return true;
    }

    /** Doua raspunsuri posibile: pagina cu butonul si APK-ul. Nimic altceva nu e accesibil. */
    private void answer(Socket c) {
        try (Socket x = c) {
            x.setSoTimeout(5000);
            String[] rq = String.valueOf(Remote.readLine(new java.io.BufferedInputStream(x.getInputStream()), 2048)).split(" ");
            String path = rq.length > 1 ? rq[1] : "";
            byte[] body; String type, code = "200 OK", extra = "";
            if (path.equals("/" + APK)) {
                body = asset();
                type = "application/vnd.android.package-archive";
                extra = "Content-Disposition: attachment; filename=\"" + APK + "\"\r\n";
                if (rq[0].equals("GET")) say("Se descarcă pe telefon…  Apoi deschide fișierul și instalează.");
            } else if (path.equals("/") || path.isEmpty()) {
                body = page().getBytes("UTF-8"); type = "text/html; charset=utf-8";
            } else { body = new byte[0]; type = "text/plain"; code = "404 Not Found"; }
            OutputStream o = x.getOutputStream();
            o.write(("HTTP/1.1 " + code + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length + "\r\n" + extra
                    + "Cache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            if (!rq[0].equals("HEAD")) o.write(body);
            o.flush();
        } catch (Exception e) { Log.w(Tv.T, "qr client: " + e); }
    }

    private void say(String s) { runOnUiThread(() -> { if (status != null) status.setText(s); }); }

    private byte[] asset() throws java.io.IOException {
        try (InputStream in = getAssets().open("telefon.apk")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream(70000);
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    private static String page() {
        return "<!DOCTYPE html><html lang=ro><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<title>TV Lite Remote</title><style>body{background:#10141A;color:#E8ECF1;font:18px/1.5 sans-serif;margin:0;padding:32px 24px}"
                + "h1{font-size:26px;margin:0 0 8px}a{display:block;background:#F2675C;color:#1A0B09;text-align:center;text-decoration:none;"
                + "font-weight:bold;padding:18px;border-radius:28px;margin:24px 0}p,li{color:#A9B6C2}</style>"
                + "<h1>TV Lite Remote</h1><p>Telecomanda televizorului, pe telefonul Android.</p><a href='/" + APK + "'>Descarcă aplicația</a>"
                + "<ol><li>Dacă browserul întreabă, alege „Descarcă oricum”.<li>Deschide fișierul descărcat.<li>Dacă telefonul cere, permite instalarea din această sursă.</ol></html>";
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) { finish(); return true; }
        return super.onKeyDown(k, e);
    }

    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (server != null) try { server.close(); } catch (Exception ignored) { }
        super.onDestroy();
    }
}
