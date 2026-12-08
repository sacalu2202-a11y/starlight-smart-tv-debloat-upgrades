package ro.tvlite2;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/** Intermediar HTTP local (127.0.0.1) intre playerul Android si serverele canalelor.
 *  1) Android 7.0 nu are certificatele Let's Encrypt (ISRG Root X1/X2): le aducem noi, doar pentru aceste cereri.
 *  2) Repara listele HLS pe care playerul vechi nu le intelege (ex. grup audio declarat dar lipsa la Digi 24).
 *  Ruleaza doar cat merge un canal; firele se termina odata cu cererile. */
final class Proxy implements Runnable {
    private static Proxy instance;
    private final ServerSocket ss;
    private final SSLSocketFactory sf;

    static synchronized Proxy get(Context c) {
        if (instance == null) {
            try { instance = new Proxy(c); } catch (Exception e) { Log.e(Tv.T, "proxy", e); }
        }
        return instance;
    }

    private Proxy(Context c) throws Exception {
        sf = ssl(c);
        ss = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(this, "proxy");
        t.setDaemon(true);
        t.start();
    }

    String url(String u, String ua, String ref) {
        return "http://127.0.0.1:" + ss.getLocalPort() + "/s?u=" + enc(u) + (ua != null ? "&a=" + enc(ua) : "") + (ref != null ? "&r=" + enc(ref) : "");
    }

    private static String enc(String s) { try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; } }

    // ------------------------------------------------------------------ certificate

    private static SSLSocketFactory shared;

    /** Aceeasi incredere (sistem + certificatele aduse de noi) pentru alte descarcari: ghid, imagini. */
    static synchronized SSLSocketFactory ssl(Context c) {
        if (shared == null) try { shared = sslFactory(c); } catch (Exception e) { Log.e(Tv.T, "ssl", e); }
        return shared;
    }

    static HttpURLConnection open(Context c, String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        if (h instanceof HttpsURLConnection && ssl(c) != null) ((HttpsURLConnection) h).setSSLSocketFactory(ssl(c));
        h.setConnectTimeout(15000); h.setReadTimeout(30000);
        return h;
    }

    private static SSLSocketFactory sslFactory(Context c) throws Exception {
        TrustManagerFactory sys = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        sys.init((KeyStore) null);
        final X509TrustManager sysTm = (X509TrustManager) sys.getTrustManagers()[0];

        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        InputStream in = c.getAssets().open("roots.pem");
        int i = 0;
        for (java.security.cert.Certificate cert : cf.generateCertificates(in)) ks.setCertificateEntry("extra" + (i++), cert);
        in.close();
        TrustManagerFactory ext = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        ext.init(ks);
        final X509TrustManager extTm = (X509TrustManager) ext.getTrustManagers()[0];

        X509TrustManager both = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] ch, String a) throws java.security.cert.CertificateException { sysTm.checkClientTrusted(ch, a); }
            @Override public void checkServerTrusted(X509Certificate[] ch, String a) throws java.security.cert.CertificateException {
                try { sysTm.checkServerTrusted(ch, a); } catch (java.security.cert.CertificateException e) { extTm.checkServerTrusted(ch, a); }
            }
            @Override public X509Certificate[] getAcceptedIssuers() { return sysTm.getAcceptedIssuers(); }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{both}, null);
        return ctx.getSocketFactory();
    }

    // ------------------------------------------------------------------ server

    @Override public void run() {
        while (true) {
            try {
                final Socket s = ss.accept();
                Thread t = new Thread(() -> handle(s), "proxy-req");
                t.setDaemon(true);
                t.start();
            } catch (Exception e) { Log.w(Tv.T, "proxy accept: " + e); }
        }
    }

    private void handle(Socket s) {
        HttpURLConnection c = null;
        try {
            s.setSoTimeout(20000);
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), "ISO-8859-1"));
            String req = r.readLine();
            if (req == null) return;
            String range = null, line;
            while ((line = r.readLine()) != null && !line.isEmpty()) {
                if (line.toLowerCase().startsWith("range:")) range = line.substring(6).trim();
            }
            String path = req.split(" ")[1];
            Map<String, String> q = query(path.substring(path.indexOf('?') + 1));
            String u = q.get("u"), ua = q.get("a"), ref = q.get("r");
            OutputStream out = s.getOutputStream();
            if (u == null) { out.write("HTTP/1.1 400 Bad\r\nConnection: close\r\n\r\n".getBytes()); return; }

            c = open(u, ua, ref, range);
            int code = c.getResponseCode();
            String type = c.getContentType() == null ? "" : c.getContentType();
            String finalUrl = c.getURL().toString();
            boolean playlist = type.contains("mpegurl") || finalUrl.contains(".m3u8") || u.contains(".m3u8");
            if (code >= 400) {
                out.write(("HTTP/1.1 " + code + " Err\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes());
                return;
            }
            InputStream in = c.getInputStream();
            if (playlist) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0 && b.size() < 4 * 1024 * 1024) b.write(buf, 0, n);
                byte[] body = rewrite(b.toString("UTF-8"), finalUrl, ua, ref).getBytes("UTF-8");
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: " + body.length
                        + "\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n").getBytes());
                out.write(body);
            } else {
                StringBuilder h = new StringBuilder("HTTP/1.1 ").append(code).append(code == 206 ? " Partial Content" : " OK").append("\r\n");
                if (!type.isEmpty()) h.append("Content-Type: ").append(type).append("\r\n");
                long len = c.getContentLength();
                if (len >= 0) h.append("Content-Length: ").append(len).append("\r\n");
                String cr = c.getHeaderField("Content-Range");
                if (cr != null) h.append("Content-Range: ").append(cr).append("\r\n");
                h.append("Connection: close\r\n\r\n");
                out.write(h.toString().getBytes("ISO-8859-1"));
                byte[] buf = new byte[32768]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            out.flush();
        } catch (Exception e) {
            Log.w(Tv.T, "proxy: " + e);
        } finally {
            if (c != null) c.disconnect();
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    private HttpURLConnection open(String u, String ua, String ref, String range) throws Exception {
        String cur = u;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            if (c instanceof HttpsURLConnection) ((HttpsURLConnection) c).setSSLSocketFactory(sf);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(10000); c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", ua != null ? ua : "Mozilla/5.0 (Linux; Android 7.0) TVLite2");
            if (ref != null) c.setRequestProperty("Referer", ref);
            if (range != null) c.setRequestProperty("Range", range);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                cur = new URL(new URL(cur), c.getHeaderField("Location")).toString();
                c.disconnect();
                continue;
            }
            return c;
        }
        throw new Exception("prea multe redirectionari");
    }

    private static Map<String, String> query(String qs) {
        Map<String, String> m = new HashMap<>();
        for (String p : qs.split("&")) {
            int e = p.indexOf('=');
            if (e <= 0) continue;
            try { m.put(p.substring(0, e), URLDecoder.decode(p.substring(e + 1), "UTF-8")); } catch (Exception ignored) { }
        }
        return m;
    }

    private static final Pattern URI_ATTR = Pattern.compile("URI=\"([^\"]+)\"");
    private static final Pattern AUDIO_ATTR = Pattern.compile(",?AUDIO=\"([^\"]+)\"");
    private static final Pattern GROUP = Pattern.compile("GROUP-ID=\"([^\"]+)\"");

    /** Linkuri absolute prin intermediar; scoate grupurile audio inexistente si liniile "##". */
    private String rewrite(String text, String base, String ua, String ref) throws Exception {
        URI b = new URI(base);
        Set<String> groups = new HashSet<>();
        for (String l : text.split("\n")) if (l.startsWith("#EXT-X-MEDIA")) { Matcher g = GROUP.matcher(l); if (g.find()) groups.add(g.group(1)); }
        StringBuilder out = new StringBuilder();
        for (String raw : text.split("\n")) {
            String l = raw.trim();
            if (l.isEmpty() || l.startsWith("##")) continue;
            if (l.startsWith("#")) {
                if (l.startsWith("#EXT-X-STREAM-INF")) {
                    Matcher a = AUDIO_ATTR.matcher(l);
                    if (a.find() && !groups.contains(a.group(1))) l = l.substring(0, a.start()) + l.substring(a.end());
                }
                Matcher m = URI_ATTR.matcher(l);
                if (m.find()) l = l.substring(0, m.start(1)) + url(b.resolve(m.group(1)).toString(), ua, ref) + l.substring(m.end(1));
                out.append(l).append('\n');
            } else {
                out.append(url(b.resolve(l).toString(), ua, ref)).append('\n');
            }
        }
        return out.toString();
    }
}
