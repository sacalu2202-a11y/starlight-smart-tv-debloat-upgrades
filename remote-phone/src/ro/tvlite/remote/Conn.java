package ro.tvlite.remote;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Legatura cu TV Lite 2 de pe televizor: un JSON pe linie, pe TCP 47811. */
class Conn {
    static final String T = "TVRemote";
    static final int UDP = 47810, TCP = 47811;

    interface Listener {
        void onConnected();
        void onMessage(JSONObject m);
        void onClosed(String why);
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Listener l;
    private volatile Socket sock;
    private volatile boolean closing;
    private ExecutorService tx;
    final String host;
    private final JSONObject expect;

    /** expect = televizorul salvat pe care il cautam la adresa asta (null = oricare). */
    Conn(String host, JSONObject expect, Listener l) { this.host = host; this.expect = expect; this.l = l; }

    static final String MOVED = "La adresa asta e alt televizor";

    /** Acelasi televizor? Dupa id; versiunile vechi de TV Lite 2 nu au id, deci dupa nume. */
    static boolean same(JSONObject saved, JSONObject seen) {
        String a = saved.optString("id"), b = seen.optString("id");
        if (!a.isEmpty()) return a.equals(b);
        return saved.optString("name").equals(seen.optString("name"));
    }

    private static JSONObject parse(DatagramPacket p) {
        try {
            String r = new String(p.getData(), 0, p.getLength(), "UTF-8");
            String[] a = r.split(" ", 3);
            JSONObject o;
            if (r.startsWith("TVLITE2 ") && a.length > 2) o = new JSONObject(a[2]);
            else if (r.startsWith("TVLITE ")) o = new JSONObject().put("name", a.length > 2 ? a[2] : "Televizor");
            else return null;
            return o.put("host", p.getAddress().getHostAddress());
        } catch (Exception e) { return null; }
    }

    /** Cine e la adresa asta? null daca nu raspunde. */
    private static JSONObject probe(String host) {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(700);
            byte[] q = ASK.getBytes("UTF-8");
            InetAddress a = InetAddress.getByName(host);
            for (int i = 0; i < 2; i++) {
                s.send(new DatagramPacket(q, q.length, a, UDP));
                DatagramPacket p = new DatagramPacket(new byte[1400], 1400);
                try { s.receive(p); return parse(p); } catch (java.net.SocketTimeoutException ignored) { }
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** Versiunile vechi raspund si ele la intrebarea asta, doar cu numele. */
    private static final String ASK = "TVLITE?2";

    void open() {
        tx = Executors.newSingleThreadExecutor();
        new Thread(() -> {
            try {
                if (expect != null) {
                    // routerul poate da adresa altui televizor: nu trimitem codul salvat la cel gresit
                    JSONObject who = probe(host);
                    if (who != null && !same(expect, who)) { closed(MOVED); return; }
                }
                if (closing) return;
                Socket s = new Socket();
                s.connect(new InetSocketAddress(host, TCP), 3000);
                s.setTcpNoDelay(true);
                s.setKeepAlive(true);
                sock = s;
                if (closing) { s.close(); return; }
                ui.post(() -> { if (!closing) l.onConnected(); });
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"), 65536);
                String line;
                while ((line = in.readLine()) != null) {
                    final JSONObject m;
                    try { m = new JSONObject(line); } catch (Exception e) { continue; }
                    ui.post(() -> { if (!closing) l.onMessage(m); });
                }
                closed("Televizorul a închis legătura");
            } catch (Exception e) {
                Log.w(T, "conn: " + e);
                closed("Nu mă pot conecta la televizor");
            }
        }, "conn").start();
        ui.postDelayed(ping, 15000);
    }

    private void closed(String why) { ui.post(() -> { if (!closing) l.onClosed(why); }); }

    private final Runnable ping = new Runnable() {
        @Override public void run() {
            if (closing) return;
            send("ping");
            ui.postDelayed(this, 15000);
        }
    };

    void send(String type, Object... kv) {
        try {
            JSONObject o = new JSONObject().put("t", type);
            for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
            send(o);
        } catch (Exception ignored) { }
    }

    void send(final JSONObject o) {
        final Socket s = sock;
        if (s == null || tx == null || tx.isShutdown()) return;
        try {
            tx.execute(() -> {
                try {
                    OutputStream out = s.getOutputStream();
                    out.write((o.toString() + "\n").getBytes("UTF-8"));
                    out.flush();
                } catch (Exception e) { Log.w(T, "send: " + e); }
            });
        } catch (Exception ignored) { }
    }

    boolean isOpen() { Socket s = sock; return s != null && s.isConnected() && !s.isClosed() && !closing; }

    void close() {
        closing = true;
        ui.removeCallbacks(ping);
        if (tx != null) tx.shutdown();
        final Socket s = sock;
        if (s != null) new Thread(() -> { try { s.close(); } catch (Exception ignored) { } }).start();
    }

    // ------------------------------------------------------------------ cautarea televizorului

    interface Found { void onFound(List<JSONObject> tvs); }

    /** Intreaba in retea (broadcast) cine e TV Lite; daca nu raspunde nimeni, incearca (deep) toate adresele din retea. */
    static void discover(final boolean deep, final Found cb) {
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            final Map<String, JSONObject> found = Collections.synchronizedMap(new LinkedHashMap<>());
            try (DatagramSocket s = new DatagramSocket()) {
                s.setBroadcast(true);
                s.setSoTimeout(400);
                byte[] q = ASK.getBytes("UTF-8");
                List<InetAddress> targets = new ArrayList<>();
                targets.add(InetAddress.getByName("255.255.255.255"));
                for (InterfaceAddress ia : localAddrs()) if (ia.getBroadcast() != null) targets.add(ia.getBroadcast());
                // unele TV box-uri nu primesc broadcast pe Wi-Fi: intrebam si fiecare adresa in parte
                List<InetAddress> each = neighbours();
                long t0 = System.currentTimeMillis(), end = t0 + 4000;
                int round = 0;
                while (System.currentTimeMillis() < end) {
                    if (System.currentTimeMillis() - t0 >= round * 1000L && round < 3) {
                        round++;
                        for (InetAddress t : targets) try { s.send(new DatagramPacket(q, q.length, t, UDP)); } catch (Exception ignored) { }
                        for (InetAddress t : each) try { s.send(new DatagramPacket(q, q.length, t, UDP)); } catch (Exception ignored) { }
                    }
                    try {
                        byte[] b = new byte[1400];
                        DatagramPacket p = new DatagramPacket(b, b.length);
                        s.receive(p);
                        JSONObject o = parse(p);
                        if (o != null) found.put(o.optString("host"), o);
                    } catch (java.net.SocketTimeoutException ignored) { }
                }
            } catch (Exception e) { Log.w(T, "udp: " + e); }
            if (deep && found.isEmpty()) scan(found);
            final List<JSONObject> l = new ArrayList<>(found.values());
            h.post(() -> cb.onFound(l));
        }, "discover").start();
    }

    private static void scan(final Map<String, JSONObject> found) {
        ExecutorService pool = Executors.newFixedThreadPool(48);
        for (InterfaceAddress ia : localAddrs()) {
            if (ia.getNetworkPrefixLength() < 22) continue;
            byte[] a = ia.getAddress().getAddress();
            int me = ((a[0] & 255) << 24) | ((a[1] & 255) << 16) | ((a[2] & 255) << 8) | (a[3] & 255);
            int bits = 32 - ia.getNetworkPrefixLength();
            int net = me & (-1 << bits);
            for (int i = 1; i < (1 << bits) - 1; i++) {
                final int ip = net | i;
                if (ip == me) continue;
                pool.execute(() -> {
                    String host = ((ip >>> 24) & 255) + "." + ((ip >>> 16) & 255) + "." + ((ip >>> 8) & 255) + "." + (ip & 255);
                    try (Socket s = new Socket()) {
                        s.connect(new InetSocketAddress(host, TCP), 350);
                        JSONObject o = probe(host);
                        found.put(host, o != null ? o : new JSONObject().put("host", host).put("name", "Televizor cu TV Lite"));
                    } catch (Exception ignored) { }
                });
            }
        }
        pool.shutdown();
        try { pool.awaitTermination(8, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
    }

    /** Toate adresele din reteaua Wi-Fi de acasa (cel mult 254). */
    private static List<InetAddress> neighbours() {
        List<InetAddress> l = new ArrayList<>();
        for (InterfaceAddress ia : localAddrs()) {
            byte[] a = ia.getAddress().getAddress();
            if ((a[0] & 255) == 10 && ia.getBroadcast() == null) continue; // date mobile
            if (ia.getNetworkPrefixLength() < 24) continue;
            int bits = 32 - ia.getNetworkPrefixLength(), base = (a[3] & 255) & (-1 << bits);
            for (int i = 1; i < (1 << bits) - 1; i++)
                try { l.add(InetAddress.getByAddress(new byte[]{a[0], a[1], a[2], (byte) (base | i)})); } catch (Exception ignored) { }
        }
        return l;
    }

    static List<InterfaceAddress> localAddrs() {
        List<InterfaceAddress> l = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.getName().startsWith("rmnet")) continue; // nu si datele mobile
                for (InterfaceAddress ia : ni.getInterfaceAddresses())
                    if (ia.getAddress() instanceof Inet4Address && ia.getAddress().isSiteLocalAddress()) l.add(ia);
            }
        } catch (Exception ignored) { }
        return l;
    }
}
