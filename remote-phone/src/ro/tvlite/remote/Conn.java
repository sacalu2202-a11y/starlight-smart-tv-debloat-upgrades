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

    Conn(String host, Listener l) { this.host = host; this.l = l; }

    void open() {
        tx = Executors.newSingleThreadExecutor();
        new Thread(() -> {
            try {
                Socket s = new Socket();
                s.connect(new InetSocketAddress(host, TCP), 3000);
                s.setTcpNoDelay(true);
                s.setKeepAlive(true);
                sock = s;
                ui.post(l::onConnected);
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"), 65536);
                String line;
                while ((line = in.readLine()) != null) {
                    final JSONObject m;
                    try { m = new JSONObject(line); } catch (Exception e) { continue; }
                    ui.post(() -> l.onMessage(m));
                }
                if (!closing) ui.post(() -> l.onClosed("Televizorul a închis legătura"));
            } catch (Exception e) {
                Log.w(T, "conn: " + e);
                if (!closing) ui.post(() -> l.onClosed("Nu mă pot conecta la televizor"));
            }
        }, "conn").start();
        ui.postDelayed(ping, 20000);
    }

    private final Runnable ping = new Runnable() {
        @Override public void run() {
            if (closing) return;
            send("ping");
            ui.postDelayed(this, 20000);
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

    interface Found { void onFound(Map<String, String> tvs); }

    /** Intreaba in retea (broadcast) cine e TV Lite; daca nu raspunde nimeni, incearca toate adresele din retea. */
    static void discover(final Found cb) {
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            final Map<String, String> found = Collections.synchronizedMap(new LinkedHashMap<>());
            try (DatagramSocket s = new DatagramSocket()) {
                s.setBroadcast(true);
                s.setSoTimeout(400);
                byte[] q = "TVLITE?".getBytes("UTF-8");
                List<InetAddress> targets = new ArrayList<>();
                targets.add(InetAddress.getByName("255.255.255.255"));
                for (InterfaceAddress ia : localAddrs()) if (ia.getBroadcast() != null) targets.add(ia.getBroadcast());
                long end = System.currentTimeMillis() + 1600;
                int round = 0;
                while (System.currentTimeMillis() < end) {
                    if (round++ < 3) for (InetAddress t : targets) {
                        try { s.send(new DatagramPacket(q, q.length, t, UDP)); } catch (Exception ignored) { }
                    }
                    try {
                        byte[] b = new byte[256];
                        DatagramPacket p = new DatagramPacket(b, b.length);
                        s.receive(p);
                        String r = new String(p.getData(), 0, p.getLength(), "UTF-8");
                        if (r.startsWith("TVLITE ")) {
                            String[] parts = r.split(" ", 3);
                            found.put(p.getAddress().getHostAddress(), parts.length > 2 ? parts[2] : "Televizor");
                        }
                    } catch (java.net.SocketTimeoutException ignored) { }
                }
            } catch (Exception e) { Log.w(T, "udp: " + e); }
            if (found.isEmpty()) scan(found);
            h.post(() -> cb.onFound(found));
        }, "discover").start();
    }

    private static void scan(final Map<String, String> found) {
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
                        found.put(host, "Televizor cu TV Lite");
                    } catch (Exception ignored) { }
                });
            }
        }
        pool.shutdown();
        try { pool.awaitTermination(8, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
    }

    static List<InterfaceAddress> localAddrs() {
        List<InterfaceAddress> l = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses())
                    if (ia.getAddress() instanceof Inet4Address && ia.getAddress().isSiteLocalAddress()) l.add(ia);
            }
        } catch (Exception ignored) { }
        return l;
    }
}
