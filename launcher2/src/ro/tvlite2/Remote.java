package ro.tvlite2;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/** Telecomanda din telefon: server in reteaua de acasa.
 *  UDP 47810 = descoperire ("TVLITE?" -> "TVLITE <nume>"), TCP 47811 = comenzi, cate un JSON pe linie.
 *  Primul mesaj: hello cu token (telefon deja asociat) sau pair (cere cod afisat pe TV). */
public class Remote {
    static final int UDP = 47810, TCP = 47811;
    static final String IME_ID = "ro.tvlite2/.RemoteIme";

    private static Remote inst;
    final Context ctx;
    final SharedPreferences prefs;
    final Handler ui = new Handler(Looper.getMainLooper());
    final CopyOnWriteArrayList<Client> clients = new CopyOnWriteArrayList<>();
    static volatile String pairCode;      // cod afisat acum pe TV
    static volatile String pairName = "";

    static synchronized void start(Context c) {
        if (inst != null) return;
        inst = new Remote(c.getApplicationContext());
        inst.go();
    }

    static Remote get() { return inst; }

    private Remote(Context c) { ctx = c; prefs = c.getSharedPreferences("p", Context.MODE_PRIVATE); }

    /** Android 7 scoate la repornire serviciul de accesibilitate (nu e "encryption-aware"): il punem la loc.
     *  Tot aici: daca telefonul era conectat cand s-a stins televizorul, revine tastatura obisnuita. */
    static void selfHeal(Context c) {
        try {
            if (c.checkCallingOrSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return;
            String svc = "ro.tvlite2/ro.tvlite2.StWatch";
            String en = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (en == null) en = "";
            if (!(":" + en + ":").contains(":" + svc + ":")) {
                Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, en.isEmpty() ? svc : en + ":" + svc);
                Log.i(Tv.T, "remote: serviciul de accesibilitate repus");
            }
            if (Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1)
                Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            Remote r = inst;
            if (RemoteIme.own(c)) useOwnIme(c);
            else if (r == null || !r.anyClient()) restoreIme(c);
        } catch (Throwable t) { Log.w(Tv.T, "selfHeal: " + t); }
    }

    private void go() {
        new Thread(this::udpLoop, "remote-udp").start();
        new Thread(this::tcpLoop, "remote-tcp").start();
        Log.i(Tv.T, "remote: pornit pe " + TCP);
    }

    private void udpLoop() {
        while (true) {
            try (DatagramSocket s = new DatagramSocket(null)) {
                s.setReuseAddress(true);
                s.setBroadcast(true);
                s.bind(new InetSocketAddress(UDP));
                byte[] buf = new byte[256];
                while (true) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    s.receive(p);
                    String m = new String(p.getData(), 0, p.getLength(), "UTF-8");
                    if (!m.startsWith("TVLITE?")) continue;
                    // telefoanele noi intreaba "TVLITE?2" si primesc si id + functii; cele vechi, doar numele
                    byte[] r = (m.startsWith("TVLITE?2") ? "TVLITE2 " + TCP + " " + Dev.describe(ctx)
                            : "TVLITE " + TCP + " " + Dev.name(ctx)).getBytes("UTF-8");
                    s.send(new DatagramPacket(r, r.length, p.getAddress(), p.getPort()));
                }
            } catch (Throwable t) {
                Log.w(Tv.T, "remote udp: " + t);
                sleep(5000);
            }
        }
    }

    private void tcpLoop() {
        while (true) {
            try (ServerSocket ss = new ServerSocket()) {
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(TCP));
                while (true) {
                    Socket s = ss.accept();
                    new Thread(new Client(s), "remote-client").start();
                }
            } catch (Throwable t) {
                Log.w(Tv.T, "remote tcp: " + t);
                if (t instanceof java.net.BindException) askOldToQuit();
                sleep(3000);
            }
        }
    }

    /** Un proces vechi (dupa reinstalare) tine portul: ii cerem sa iasa. */
    private void askOldToQuit() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", TCP), 1000);
            s.getOutputStream().write("{\"t\":\"quit\"}\n".getBytes("UTF-8"));
            s.getOutputStream().flush();
        } catch (Exception ignored) { }
    }

    static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

    /** Trimite tuturor telefoanelor conectate. */
    void broadcast(JSONObject o) { for (Client c : clients) c.send(o); }

    boolean anyClient() { return !clients.isEmpty(); }

    /** Main se aboneaza: telefoanele conectate s-au schimbat (pentru iconita din antet). */
    static volatile Runnable onClients;
    void clientsChanged() { Runnable r = onClients; if (r != null) ui.post(r); }

    /** Telefoanele conectate: {nume, "fg"/"bg"}, fara dubluri (acelasi telefon reconectat). */
    List<String[]> phones() {
        List<String[]> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Client c : clients) if (c.authed && seen.add(c.name)) out.add(new String[]{c.name, c.fg ? "fg" : "bg"});
        return out;
    }

    /** Un telefon are aplicatia deschisa (nu doar in fundal / din notificare). */
    boolean anyFg() { for (Client c : clients) if (c.fg) return true; return false; }

    // ------------------------------------------------------------------ un telefon

    class Client implements Runnable {
        final Socket sock;
        OutputStream out;
        boolean authed;
        volatile boolean fg = true;
        String name = "telefon";

        Client(Socket s) { sock = s; }

        final java.util.concurrent.ExecutorService tx = java.util.concurrent.Executors.newSingleThreadExecutor();

        /** Trimite pe firul clientului (niciodata pe firul principal). */
        void send(final JSONObject o) {
            if (tx.isShutdown()) return;
            try {
                tx.execute(() -> {
                    try { out.write((o.toString() + "\n").getBytes("UTF-8")); out.flush(); }
                    catch (Exception e) { Log.w(Tv.T, "remote send: " + e); try { sock.close(); } catch (Exception ignored) { } }
                });
            } catch (Exception ignored) { }
        }

        @Override public void run() {
            try {
                sock.setTcpNoDelay(true);
                sock.setKeepAlive(true);
                out = sock.getOutputStream();
                java.io.InputStream in = new java.io.BufferedInputStream(sock.getInputStream());
                sock.setSoTimeout(20000); // pana la asociere; apoi telefonul trimite ping
                String line;
                while ((line = readLine(in, authed ? 65536 : 2048)) != null) {
                    if (authed) sock.setSoTimeout(60000);
                    JSONObject m;
                    try { m = new JSONObject(line); } catch (Exception e) { continue; }
                    if ("quit".equals(m.optString("t")) && sock.getInetAddress().isLoopbackAddress()) {
                        Log.i(Tv.T, "remote: versiune noua pornita, ies"); System.exit(0);
                    }
                    try { handle(m); } catch (Throwable t) { Log.w(Tv.T, "remote cmd: " + t); }
                }
            } catch (Exception e) {
                Log.i(Tv.T, "remote: " + name + " deconectat (" + e.getMessage() + ")");
            } finally {
                clients.remove(this);
                clientsChanged();
                tx.shutdown();
                try { sock.close(); } catch (Exception ignored) { }
                if (authed && clients.isEmpty()) ui.postDelayed(() -> { if (clients.isEmpty()) { imeOff(); RemoteIme.phoneChanged(); } }, 1500);
            }
        }

        private void handle(JSONObject m) throws Exception {
            String t = m.optString("t");
            if (!authed) {
                if ("hello".equals(t)) {
                    name = m.optString("name", "telefon");
                    if (tokens().contains(m.optString("token", "-"))) { welcome(); return; }
                    send(new JSONObject().put("t", "needpair"));
                } else if ("pair".equals(t)) {
                    name = m.optString("name", "telefon");
                    pairCode = String.format(Locale.US, "%04d", new SecureRandom().nextInt(10000));
                    pairName = name;
                    Intent i = new Intent(ctx, PairActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                    send(new JSONObject().put("t", "code?"));
                } else if ("code".equals(t)) {
                    String c = pairCode;
                    if (c != null && c.equals(m.optString("code"))) {
                        pairCode = null;
                        String tok = Long.toHexString(new SecureRandom().nextLong()) + Long.toHexString(new SecureRandom().nextLong());
                        List<String> l = tokens(); l.add(tok);
                        while (l.size() > 8) l.remove(0);
                        prefs.edit().putString("rTokens", android.text.TextUtils.join(",", l)).apply();
                        PairActivity.closeAll();
                        QrActivity.closeAll();
                        send(new JSONObject().put("t", "token").put("token", tok));
                        welcome();
                    } else send(new JSONObject().put("t", "badcode"));
                }
                return;
            }
            if (!Dev.cvte(ctx) && java.util.Arrays.asList("src", "pic", "snd", "bright", "bklt", "bl").contains(t)) return;
            switch (t) {
                case "key": key(m.optString("k")); break;
                case "vol": vol(m.optInt("d")); break;
                case "mute": mute(); break;
                case "text": RemoteIme.text(m.optInt("del"), m.optString("ins")); break;
                case "clear": RemoteIme.clear(); break;
                case "enter": RemoteIme.enter(); break;
                case "apps": send(apps(m.optBoolean("all"))); break;
                case "launch": launch(m.optString("pkg")); break;
                case "src": source(m.optInt("id", -99), m.optString("name")); break;
                case "cont": main(new Intent().putExtra("cont", true)); break;
                case "iptv": main(new Intent().putExtra("iptv", true)); break;
                case "fg": fg = true; clientsChanged(); ui.post(() -> { imeOn(); RemoteIme.phoneChanged(); }); send(state()); break;
                case "bg": fg = false; clientsChanged(); ui.post(() -> { if (!anyFg()) imeOff(); RemoteIme.phoneChanged(); }); break;
                case "quick": sendQuick(this); break;
                case "pic": { Tv t2 = Tv.inst; if (t2 != null) t2.setPictureMode(m.optString("id")); quickSoon(this); break; }
                case "snd": { Tv t2 = Tv.inst; if (t2 != null) t2.setSoundMode(m.optString("id")); quickSoon(this); break; }
                case "bright": { Tv t2 = Tv.inst; if (t2 != null) t2.setBrightness(Math.max(0, Math.min(100, m.optInt("v")))); break; }
                case "bklt": { Tv t2 = Tv.inst; if (t2 != null) t2.setBacklightLevel(m.optInt("v")); break; }
                case "bl": { Tv t2 = Tv.inst; if (t2 != null) t2.backlight(m.optBoolean("on", true)); quickSoon(this); break; }
                case "fav": fav(m.optString("pkg"), m.optBoolean("on")); send(apps(false)); break;
                case "mv": StWatch.move(m.optInt("dx"), m.optInt("dy")); break;
                case "click": StWatch.click(); break;
                case "scroll": StWatch.scroll(m.optInt("dy")); break;
                case "state": send(state()); break;
                case "ping": send(new JSONObject().put("t", "pong")); break;
            }
        }

        private void welcome() throws Exception {
            authed = true;
            clients.add(this);
            clientsChanged();
            Log.i(Tv.T, "remote: conectat " + name);
            ui.post(() -> { imeOn(); RemoteIme.phoneChanged(); });
            send(Dev.describe(ctx).put("t", "ok").put("ime", imeReady()));
            send(state());
            String ed = RemoteIme.editorText();
            if (ed != null) send(new JSONObject().put("t", "editor").put("text", ed));
        }
    }

    /** O linie, cel mult max octeti (altfel inchide conexiunea). */
    static String readLine(java.io.InputStream in, int max) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(256);
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') return b.toString("UTF-8");
            if (b.size() >= max) throw new java.io.IOException("mesaj prea lung");
            b.write(c);
        }
        return b.size() > 0 ? b.toString("UTF-8") : null;
    }

    List<String> tokens() {
        // fara elemente goale: altfel un telefon care trimite token "" ar fi acceptat fara cod
        List<String> l = new ArrayList<>();
        for (String t : prefs.getString("rTokens", "").split(",")) if (t.trim().length() >= 8) l.add(t.trim());
        return l;
    }

    // ------------------------------------------------------------------ comenzi

    void key(String k) {
        switch (k) {
            case "home": StWatch.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME); return;
            case "back":
                if (!RemoteIme.key(android.view.KeyEvent.KEYCODE_BACK))
                    StWatch.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
                return;
        }
        int code;
        switch (k) {
            case "up": code = android.view.KeyEvent.KEYCODE_DPAD_UP; break;
            case "down": code = android.view.KeyEvent.KEYCODE_DPAD_DOWN; break;
            case "left": code = android.view.KeyEvent.KEYCODE_DPAD_LEFT; break;
            case "right": code = android.view.KeyEvent.KEYCODE_DPAD_RIGHT; break;
            case "ok": code = android.view.KeyEvent.KEYCODE_DPAD_CENTER; break;
            case "menu": code = android.view.KeyEvent.KEYCODE_MENU; break;
            case "play": code = android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; break;
            case "rew": code = android.view.KeyEvent.KEYCODE_MEDIA_REWIND; break;
            case "ffwd": code = android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD; break;
            default: return;
        }
        // telefonul e in fundal (notificare): tastatura TV Lite poate sa nu fie activa -> o activam pentru tasta asta
        if (RemoteIme.key(code)) return;
        ui.post(this::imeOn);
        for (int i = 0; i < 8; i++) {           // imediat dupa conectare tastatura noastra abia porneste
            if (RemoteIme.key(code)) return;
            sleep(250);
        }
        Log.w(Tv.T, "remote: tastatura TV Lite nu e activa, tasta " + k + " pierduta");
    }

    private AudioManager am() { return (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE); }

    /** Volumul boxelor prin API-ul CVTE (AudioManager singur nu se aude pe acest TV). */
    void vol(int d) {
        Tv t = Tv.inst;
        if (t != null && t.speakerReady()) {
            int cur = t.speakerVolume();
            if (cur >= 0) {
                if (t.speakerMuted()) t.setSpeakerMute(false);
                int v = Math.max(0, Math.min(100, cur + (d > 0 ? 1 : -1)));
                t.setSpeakerVolume(v);
                StWatch.showVolume(v, 100, false);
                // tine si volumul Android la fel, ca tastele telecomenzii IR sa continue de aici
                try { am().setStreamVolume(AudioManager.STREAM_MUSIC, Math.min(v, am().getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0); } catch (Exception ignored) { }
                sendVolSoon();
                return;
            }
        }
        am().adjustStreamVolume(AudioManager.STREAM_MUSIC, d > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
        sendVolSoon();
    }

    void mute() {
        Tv t = Tv.inst;
        if (t != null && t.speakerReady()) {
            boolean m = !t.speakerMuted();
            if (t.setSpeakerMute(m)) { StWatch.showVolume(Math.max(0, t.speakerVolume()), 100, m); sendVolSoon(); return; }
        }
        if (Build.VERSION.SDK_INT >= 23)
            am().adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
        sendVolSoon();
    }

    private void sendVolSoon() { ui.postDelayed(() -> new Thread(() -> broadcast(volState())).start(), 150); }

    JSONObject volState() {
        try {
            Tv t = Tv.inst;
            if (t != null && t.speakerReady()) {
                int v = t.speakerVolume();
                if (v >= 0) return new JSONObject().put("t", "vol").put("v", v).put("max", 100).put("mute", t.speakerMuted());
            }
            AudioManager a = am();
            boolean muted = Build.VERSION.SDK_INT >= 23 && a.isStreamMute(AudioManager.STREAM_MUSIC);
            return new JSONObject().put("t", "vol").put("v", a.getStreamVolume(AudioManager.STREAM_MUSIC))
                    .put("max", a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).put("mute", muted);
        } catch (Exception e) { return new JSONObject(); }
    }

    // ------------------------------------------------------------------ panoul rapid si favorite (de pe telefon)

    private void sendQuick(final Client c) {
        Tv t = Tv.inst;
        if (t == null) return;
        t.quick(q -> new Thread(() -> {
            try {
                JSONObject o = new JSONObject().put("t", "quick");
                JSONArray pic = new JSONArray(), snd = new JSONArray();
                for (String id : q.picModes) pic.put(new JSONObject().put("id", id).put("name", Main.modeName(id)));
                for (String id : q.sndModes) snd.put(new JSONObject().put("id", id).put("name", Main.modeName(id)));
                o.put("pic", pic).put("picCur", q.picMode == null ? "" : q.picMode)
                 .put("snd", snd).put("sndCur", q.sndMode == null ? "" : q.sndMode)
                 .put("bright", q.brightness).put("bklt", q.bklt).put("bl", q.backlight);
                c.send(o);
            } catch (Exception ignored) { }
        }).start());
    }

    private void quickSoon(final Client c) { ui.postDelayed(() -> sendQuick(c), 400); }

    /** Adauga / scoate o aplicatie din favoritele de pe ecranul principal (Main asculta schimbarea). */
    private synchronized void fav(String pkg, boolean on) {
        if (pkg == null || pkg.isEmpty()) return;
        String s = prefs.getString("favs", null);
        List<String> l = new ArrayList<>(s == null ? Arrays.asList(Main.DEFAULT_FAVS) : Arrays.asList(s.split(",")));
        l.remove("");
        l.remove(pkg);
        if (on) l.add(Math.min(l.size(), 6), pkg);
        prefs.edit().putString("favs", android.text.TextUtils.join(",", l)).apply();
        Log.i(Tv.T, "remote: favorit " + pkg + " = " + on);
    }

    /** Volum, sursa curenta, ce rula in SmartTube, sursele. */
    JSONObject state() throws Exception {
        JSONObject o = volState();
        o.put("t", "state");
        JSONArray src = new JSONArray();
        for (String s : prefs.getString("srcList", "").split("\n")) {
            int i = s.indexOf('|');
            if (i > 0) src.put(new JSONObject().put("id", Integer.parseInt(s.substring(0, i))).put("name", s.substring(i + 1)));
        }
        o.put("sources", src);
        String type = prefs.getString("lastType", "");
        o.put("cur", "input".equals(type) ? prefs.getString("lastInputName", "") : "iptv".equals(type) ? "TV Online" : "");
        o.put("iptv", prefs.getString("lastChName", ""));
        String st = prefs.getString("stTitle", "");
        if (!st.isEmpty()) {
            JSONObject s = new JSONObject().put("title", st).put("sub", prefs.getString("stSub", ""))
                    .put("pos", prefs.getLong("stPos", 0)).put("dur", prefs.getLong("stDur", 0));
            File f = new File(ctx.getFilesDir(), "st.png");
            if (f.exists() && f.length() < 200000) {
                byte[] b = new byte[(int) f.length()];
                try (FileInputStream in = new FileInputStream(f)) { int n = 0; while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; } }
                s.put("img", Base64.encodeToString(b, Base64.NO_WRAP));
            }
            o.put("st", s);
        }
        return o;
    }

    JSONObject apps(boolean all) throws Exception {
        PackageManager pm = ctx.getPackageManager();
        List<String> favs;
        String s = prefs.getString("favs", null);
        favs = new ArrayList<>(s == null ? Arrays.asList(Main.DEFAULT_FAVS) : Arrays.asList(s.split(",")));
        favs.remove("");
        List<ResolveInfo> found = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        seen.add(ctx.getPackageName()); seen.add("ro.tvlite");
        for (String cat : new String[]{"android.intent.category.LEANBACK_LAUNCHER", Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN); q.addCategory(cat);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0))
                if (seen.add(ri.activityInfo.packageName)) found.add(ri);
        }
        JSONArray arr = new JSONArray();
        List<JSONObject> rest = new ArrayList<>();
        for (ResolveInfo ri : found) {
            String pkg = ri.activityInfo.packageName;
            int fi = favs.indexOf(pkg);
            if (!all && fi < 0) continue;
            JSONObject a = new JSONObject().put("pkg", pkg).put("label", String.valueOf(ri.loadLabel(pm))).put("fav", fi);
            try { a.put("icon", png(ri.loadIcon(pm), 96)); } catch (Throwable ignored) { }
            rest.add(a);
        }
        Collections.sort(rest, (x, y) -> {
            int fx = x.optInt("fav"), fy = y.optInt("fav");
            if (!all && fx != fy) return fx - fy;
            return x.optString("label").compareToIgnoreCase(y.optString("label"));
        });
        for (JSONObject a : rest) arr.put(a);
        return new JSONObject().put("t", all ? "allapps" : "apps").put("apps", arr);
    }

    static String png(Drawable d, int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, size, size);
        d.draw(c);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, o);
        b.recycle();
        return Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
    }

    void launch(String pkg) {
        if ("settings".equals(pkg)) { startAct(new Intent(Settings.ACTION_SETTINGS)); return; }
        if ("home".equals(pkg)) { main(new Intent()); return; }
        PackageManager pm = ctx.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i != null) startAct(i);
    }

    void source(int id, String name) { main(new Intent().putExtra("src", id).putExtra("srcName", name)); }

    private void main(Intent i) {
        i.setComponent(new ComponentName(ctx, Main.class)).setAction("ro.tvlite2.REMOTE");
        startAct(i);
    }

    private void startAct(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        ui.post(() -> { try { ctx.startActivity(i); } catch (Exception e) { Log.w(Tv.T, "remote start: " + e); } });
    }

    // ------------------------------------------------------------------ tastatura TV Lite (IME)

    boolean imeReady() {
        return ctx.checkCallingOrSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    }

    /** Cat timp e conectat un telefon, tastatura activa e a noastra: primeste tastele si textul,
     *  iar tastatura obisnuita nu mai apare pe ecran. */
    void imeOn() {
        if (!imeReady()) { Log.w(Tv.T, "remote: lipseste WRITE_SECURE_SETTINGS"); return; }
        useOwnIme(ctx);
    }

    /** Face tastatura TV Lite cea implicita (tine minte tastatura de dinainte, pentru revenire). */
    static void useOwnIme(Context c) {
        try {
            String cur = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (IME_ID.equals(cur)) return;
            if (cur != null && !cur.isEmpty()) c.getSharedPreferences("p", Context.MODE_PRIVATE).edit().putString("prevIme", cur).apply();
            String en = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_INPUT_METHODS);
            if (en == null) en = "";
            if (!(":" + en + ":").contains(":" + IME_ID + ":"))
                Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_INPUT_METHODS, en.isEmpty() ? IME_ID : en + ":" + IME_ID);
            Settings.Secure.putString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD, IME_ID);
            Log.i(Tv.T, "remote: tastatura TV Lite activa (inainte: " + cur + ")");
        } catch (Throwable t) { Log.w(Tv.T, "useOwnIme: " + t); }
    }

    void imeOff() { if (!RemoteIme.own(ctx)) restoreIme(ctx); }

    /** Pune la loc tastatura obisnuita (si dupa o cadere a aplicatiei). */
    static void restoreIme(Context c) {
        try {
            String cur = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (!IME_ID.equals(cur)) return;
            String prev = c.getSharedPreferences("p", Context.MODE_PRIVATE).getString("prevIme", "com.android.inputmethod.latin/.LatinIME");
            Settings.Secure.putString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD, prev);
            Log.i(Tv.T, "remote: tastatura obisnuita la loc: " + prev);
        } catch (Throwable t) { Log.w(Tv.T, "remote restoreIme: " + t); }
    }
}
