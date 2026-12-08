package ro.tvlite2;

import android.content.Context;
import android.util.Log;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/** Programul TV pentru canalele TV Online (epgshare01, gratuit).
 *  Se descarca cel mult o data la 8 ore; pastram doar canalele noastre, de acum 3 ore pana peste 36 de ore,
 *  intr-un fisier mic (epg.tsv). Totul pe un fir separat. */
final class Epg {
    static final String URL = "https://epgshare01.online/epgshare01/epg_ripper_RO1.xml.gz";
    static final long MAX_AGE = 8 * 3600 * 1000L;

    static final class Prog {
        long start, stop; String title, desc;
        boolean now(long t) { return start <= t && t < stop; }
    }

    private final Map<String, List<Prog>> map = new HashMap<>();

    boolean isEmpty() { return map.isEmpty(); }

    static File file(Context c) { return new File(c.getFilesDir(), "epg.tsv"); }

    static boolean stale(Context c) {
        File f = file(c);
        return !f.exists() || System.currentTimeMillis() - f.lastModified() > MAX_AGE;
    }

    /** Descarca si filtreaza. Intoarce true daca s-a scris un ghid nou. */
    static boolean refresh(Context c, Set<String> wanted) {
        if (wanted.isEmpty()) return false;
        HttpURLConnection h = null;
        File tmp = new File(c.getFilesDir(), "epg.tmp");
        long t0 = System.currentTimeMillis();
        try {
            h = Proxy.open(c, URL);
            h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 7.0) TVLite2");
            if (h.getResponseCode() != 200) { Log.w(Tv.T, "ghid: HTTP " + h.getResponseCode()); return false; }
            InputStream in = new GZIPInputStream(new BufferedInputStream(h.getInputStream(), 65536), 65536);
            XmlPullParser x = Xml.newPullParser();
            x.setInput(in, "UTF-8");
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US);
            long from = t0 - 3 * 3600 * 1000L, to = t0 + 36 * 3600 * 1000L;
            Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8");
            int count = 0;
            String ch = null, title = null, desc = null; long start = 0, stop = 0; boolean keep = false;
            for (int ev = x.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = x.next()) {
                if (ev == XmlPullParser.START_TAG) {
                    String n = x.getName();
                    if ("programme".equals(n)) {
                        ch = x.getAttributeValue(null, "channel");
                        keep = ch != null && wanted.contains(ch);
                        title = null; desc = null;
                        if (keep) {
                            try {
                                start = f.parse(x.getAttributeValue(null, "start")).getTime();
                                stop = f.parse(x.getAttributeValue(null, "stop")).getTime();
                                keep = stop > from && start < to;
                            } catch (Exception e) { keep = false; }
                        }
                    } else if (keep && "title".equals(n) && title == null) {
                        title = x.nextText();
                    } else if (keep && "desc".equals(n) && desc == null) {
                        desc = x.nextText();
                    }
                } else if (ev == XmlPullParser.END_TAG && "programme".equals(x.getName())) {
                    if (keep && title != null) {
                        w.write(ch + "\t" + start + "\t" + stop + "\t" + clean(title, 120) + "\t" + clean(desc, 260) + "\n");
                        count++;
                    }
                    keep = false;
                }
            }
            w.close();
            in.close();
            if (count == 0) { tmp.delete(); return false; }
            tmp.renameTo(file(c));
            Log.i(Tv.T, "ghid: " + count + " emisiuni in " + (System.currentTimeMillis() - t0) + " ms");
            return true;
        } catch (Throwable e) {
            Log.w(Tv.T, "ghid: " + e);
            tmp.delete();
            return false;
        } finally { if (h != null) h.disconnect(); }
    }

    private static String clean(String s, int max) {
        if (s == null) return "";
        s = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }

    static Epg load(Context c) {
        Epg e = new Epg();
        File f = file(c);
        if (!f.exists()) return e;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            String l;
            while ((l = r.readLine()) != null) {
                String[] p = l.split("\t", -1);
                if (p.length < 5) continue;
                Prog g = new Prog();
                g.start = Long.parseLong(p[1]); g.stop = Long.parseLong(p[2]); g.title = p[3]; g.desc = p[4];
                List<Prog> list = e.map.get(p[0]);
                if (list == null) { list = new ArrayList<>(); e.map.put(p[0], list); }
                list.add(g);
            }
            for (List<Prog> list : e.map.values()) Collections.sort(list, (a, b) -> Long.compare(a.start, b.start));
        } catch (Exception ex) { Log.w(Tv.T, "ghid citire: " + ex); }
        return e;
    }

    List<Prog> day(String id) {
        List<Prog> l = id == null ? null : map.get(id);
        return l == null ? Collections.<Prog>emptyList() : l;
    }

    /** Emisiunea de acum (index in day()), sau -1. */
    int nowIndex(String id, long t) {
        List<Prog> l = day(id);
        for (int i = 0; i < l.size(); i++) if (l.get(i).now(t)) return i;
        return -1;
    }

    Prog now(String id, long t) { int i = nowIndex(id, t); return i < 0 ? null : day(id).get(i); }

    Prog next(String id, long t) {
        for (Prog p : day(id)) if (p.start >= t) return p;
        return null;
    }

    static Set<String> ids(Channels chs) {
        Set<String> s = new HashSet<>();
        for (Channels.Ch c : chs.all) if (c.epg != null) s.add(c.epg);
        return s;
    }
}
