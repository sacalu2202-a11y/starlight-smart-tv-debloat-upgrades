package ro.tvlite2;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lista de canale TV Online, citita din M3U.
 *  Intai /sdcard/Download/canale.m3u (se poate actualiza fara reinstalare), altfel copia din aplicatie. */
final class Channels {
    static final class Ch {
        int num; String name, group, url, ua, referer, epg;
    }

    final List<Ch> all = new ArrayList<>();
    final LinkedHashMap<String, List<Ch>> groups = new LinkedHashMap<>();

    private static final Pattern ATTR = Pattern.compile("([a-zA-Z-]+)=\"([^\"]*)\"");

    static Channels load(Context c) {
        Channels ch = new Channels();
        InputStream in = null;
        try {
            File f = new File("/sdcard/Download/canale.m3u");
            in = (f.canRead() && f.length() > 100) ? new FileInputStream(f) : c.getAssets().open("canale.m3u");
            ch.parse(in);
        } catch (Exception e) {
            android.util.Log.e(Tv.T, "m3u", e);
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
        }
        return ch;
    }

    private void parse(InputStream in) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        String line, name = null, group = null, ua = null, ref = null, epg = null;
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.startsWith("#EXTINF")) {
                int comma = line.lastIndexOf(',');
                name = comma >= 0 ? line.substring(comma + 1).trim() : "?";
                group = "Altele"; ua = null; ref = null; epg = null;
                Matcher m = ATTR.matcher(comma >= 0 ? line.substring(0, comma) : line);
                while (m.find()) {
                    if ("group-title".equals(m.group(1)) && !m.group(2).isEmpty()) group = m.group(2);
                    if ("tvg-id".equals(m.group(1)) && !m.group(2).isEmpty()) epg = m.group(2);
                }
            } else if (line.startsWith("#EXTVLCOPT:http-user-agent=")) {
                ua = line.substring(line.indexOf('=') + 1);
            } else if (line.startsWith("#EXTVLCOPT:http-referrer=")) {
                ref = line.substring(line.indexOf('=') + 1);
            } else if (!line.isEmpty() && !line.startsWith("#") && name != null) {
                Ch c = new Ch();
                c.num = all.size() + 1; c.name = name; c.group = group; c.url = line; c.ua = ua; c.referer = ref; c.epg = epg;
                all.add(c);
                List<Ch> g = groups.get(group);
                if (g == null) { g = new ArrayList<>(); groups.put(group, g); }
                g.add(c);
                name = null;
            }
        }
    }

    Ch get(int index) { return (index >= 0 && index < all.size()) ? all.get(index) : null; }

    Map<String, String> headers(Ch c) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("User-Agent", c.ua != null ? c.ua : "Mozilla/5.0 (Linux; Android 7.0) TVLite2");
        if (c.referer != null) h.put("Referer", c.referer);
        return h;
    }
}
