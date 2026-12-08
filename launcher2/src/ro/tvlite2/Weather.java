package ro.tvlite2;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Vremea de la Open-Meteo (gratuit, fara cont). O cerere la cel mult 30 de minute.
 *  Orasul se alege din panoul rapid (MENU > "Vremea: oraș"); implicit Bucuresti. */
final class Weather {
    /** Cate ore / zile se afiseaza (setari din panoul rapid). */
    static int hours(SharedPreferences p) { return p.getInt("wxHours", 12); }
    static int days(SharedPreferences p) { return p.getInt("wxDays", 7); }
    static String key(SharedPreferences p) { return hours(p) + "/" + days(p) + "/" + lat(p) + "," + lon(p); }

    /** Orasul implicit, pana il schimba utilizatorul din panoul rapid. */
    static final String DEF_CITY = "București", DEF_LAT = "44.4323", DEF_LON = "26.1063", DEF_TZ = "Europe/Bucharest";
    static String city(SharedPreferences p) { return p.getString("wxCity", DEF_CITY); }
    static String lat(SharedPreferences p) { return p.getString("wxLat", DEF_LAT); }
    static String lon(SharedPreferences p) { return p.getString("wxLon", DEF_LON); }
    static String tz(SharedPreferences p) { return p.getString("wxTz", DEF_TZ); }

    /** Cauta un oras dupa nume (Open-Meteo geocoding). Intoarce {nume afisat, judet/tara, lat, lon, fus orar}. Pe un fir separat. */
    static java.util.List<String[]> search(String name) throws Exception {
        String u = "http://geocoding-api.open-meteo.com/v1/search?count=8&language=ro&format=json&name="
                + java.net.URLEncoder.encode(name.trim(), "UTF-8");
        JSONObject o = new JSONObject(get(u));
        java.util.List<String[]> out = new java.util.ArrayList<>();
        JSONArray r = o.optJSONArray("results");
        for (int i = 0; r != null && i < r.length(); i++) {
            JSONObject c = r.getJSONObject(i);
            String where = c.optString("admin1", "");
            if (!c.optString("country", "").isEmpty()) where += (where.isEmpty() ? "" : ", ") + c.optString("country");
            out.add(new String[]{fixRo(c.getString("name")), fixRo(where), String.valueOf(c.getDouble("latitude")),
                    String.valueOf(c.getDouble("longitude")), c.optString("timezone", DEF_TZ)});
        }
        return out;
    }

    /** Diacritice vechi cu sedila (ş ţ) -> virgula (ș ț). */
    static String fixRo(String s) {
        return s.replace('ş', 'ș').replace('Ş', 'Ș').replace('ţ', 'ț').replace('Ţ', 'Ț');
    }

    private static String get(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        try {
            c.setConnectTimeout(8000); c.setReadTimeout(8000);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[4096]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return out.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    static String url(SharedPreferences p) {
        int h = hours(p), d = Math.max(days(p), h / 24 + 2);
        return "http://api.open-meteo.com/v1/forecast?latitude=" + lat(p) + "&longitude=" + lon(p)
            + "&current=temperature_2m,weather_code,apparent_temperature,relative_humidity_2m,wind_speed_10m"
            + "&hourly=temperature_2m,weather_code,precipitation_probability"
            + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset"
            + "&timezone=" + tz(p).replace("/", "%2F") + "&forecast_days=" + Math.min(16, d) + "&forecast_hours=" + (h + 1);
    }
    static final long MAX_AGE = 30 * 60 * 1000L;

    /** Descarca daca datele sunt mai vechi de 30 min. Ruleaza pe un fir separat. Intoarce true daca s-a actualizat. */
    static boolean refresh(SharedPreferences p) {
        if (System.currentTimeMillis() - p.getLong("wxTime", 0) < MAX_AGE && key(p).equals(p.getString("wxKey", ""))) return false;
        String want = key(p);
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url(p)).openConnection();
            c.setConnectTimeout(8000); c.setReadTimeout(8000);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[4096]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            String s = out.toString("UTF-8");
            new JSONObject(s); // verificare
            p.edit().putString("wx", s).putString("wxKey", want).putLong("wxTime", System.currentTimeMillis()).apply();
            return true;
        } catch (Exception e) {
            android.util.Log.w(Tv.T, "vreme: " + e);
            return false;
        } finally { if (c != null) c.disconnect(); }
    }

    static final class Now { String temp = "", text = ""; String[] days = new String[0], dayTemps = new String[0], dayText = new String[0]; }

    static Now read(SharedPreferences p) {
        Now w = new Now();
        try {
            JSONObject o = new JSONObject(p.getString("wx", "{}"));
            JSONObject cur = o.getJSONObject("current");
            w.temp = fmt(cur.getDouble("temperature_2m")) + "°";
            w.text = text(cur.getInt("weather_code"));
            JSONObject d = o.getJSONObject("daily");
            JSONArray t = d.getJSONArray("time"), mx = d.getJSONArray("temperature_2m_max"),
                    mn = d.getJSONArray("temperature_2m_min"), code = d.getJSONArray("weather_code");
            int n = Math.min(3, t.length() - 1);
            w.days = new String[n]; w.dayTemps = new String[n]; w.dayText = new String[n];
            String[] zile = {"Dum", "Lun", "Mar", "Mie", "Joi", "Vin", "Sâm"};
            for (int i = 0; i < n; i++) {
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.setTime(new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(t.getString(i + 1)));
                w.days[i] = zile[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1];
                w.dayTemps[i] = fmt(mx.getDouble(i + 1)) + "° / " + fmt(mn.getDouble(i + 1)) + "°";
                w.dayText[i] = text(code.getInt(i + 1));
            }
        } catch (Exception ignored) { }
        return w;
    }

    /** Pentru ecranul de vreme: ore si zile. */
    static final class Detail {
        String temp = "", text = "", extra = "", updated = "";
        final java.util.List<String[]> hours = new java.util.ArrayList<>(); // ora, temp, text, ploaie%
        final java.util.List<String[]> days = new java.util.ArrayList<>();  // zi, max/min, text, ploaie%
    }

    static Detail detail(SharedPreferences p) {
        Detail d = new Detail();
        try {
            JSONObject o = new JSONObject(p.getString("wx", "{}"));
            JSONObject cur = o.getJSONObject("current");
            d.temp = fmt(cur.getDouble("temperature_2m")) + "°";
            d.text = text(cur.getInt("weather_code"));
            JSONObject dl = o.getJSONObject("daily");
            StringBuilder x = new StringBuilder();
            if (cur.has("apparent_temperature")) x.append("Se simte ca ").append(fmt(cur.getDouble("apparent_temperature"))).append("°");
            if (cur.has("relative_humidity_2m")) x.append("  ·  umiditate ").append(cur.getInt("relative_humidity_2m")).append("%");
            if (cur.has("wind_speed_10m")) x.append("  ·  vânt ").append(Math.round(cur.getDouble("wind_speed_10m"))).append(" km/h");
            if (dl.has("sunrise")) x.append("  ·  răsărit ").append(dl.getJSONArray("sunrise").getString(0).substring(11))
                    .append(", apus ").append(dl.getJSONArray("sunset").getString(0).substring(11));
            d.extra = x.toString();
            d.updated = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(new java.util.Date(p.getLong("wxTime", 0)));
            if (o.has("hourly")) {
                JSONObject h = o.getJSONObject("hourly");
                JSONArray t = h.getJSONArray("time"), tp = h.getJSONArray("temperature_2m"), c = h.getJSONArray("weather_code"),
                        pr = h.getJSONArray("precipitation_probability");
                String[] scurt = {"Dum", "Lun", "Mar", "Mie", "Joi", "Vin", "Sâm"};
                for (int i = 1; i < t.length() && d.hours.size() < hours(p); i++) {
                    String hh = t.getString(i).substring(11, 13);
                    String label = hh + ":00";
                    if (hh.equals("00")) {
                        java.util.Calendar cal = java.util.Calendar.getInstance();
                        cal.setTime(new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(t.getString(i).substring(0, 10)));
                        label = scurt[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1] + " 00:00";
                    }
                    d.hours.add(new String[]{label, fmt(tp.getDouble(i)) + "°", text(c.getInt(i)), pr.isNull(i) ? "" : pr.getInt(i) + "%"});
                }
            }
            JSONArray t = dl.getJSONArray("time"), mx = dl.getJSONArray("temperature_2m_max"), mn = dl.getJSONArray("temperature_2m_min"),
                    code = dl.getJSONArray("weather_code");
            JSONArray pr = dl.has("precipitation_probability_max") ? dl.getJSONArray("precipitation_probability_max") : null;
            String[] zile = {"Duminică", "Luni", "Marți", "Miercuri", "Joi", "Vineri", "Sâmbătă"};
            for (int i = 0; i < t.length() && i < days(p); i++) {
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.setTime(new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(t.getString(i)));
                String name = i == 0 ? "Azi" : i == 1 ? "Mâine" : zile[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]
                        + (i >= 7 ? " " + cal.get(java.util.Calendar.DAY_OF_MONTH) : "");
                d.days.add(new String[]{name, fmt(mx.getDouble(i)) + "° / " + fmt(mn.getDouble(i)) + "°", text(code.getInt(i)),
                        pr == null || pr.isNull(i) ? "" : pr.getInt(i) + "%"});
            }
        } catch (Exception ignored) { }
        return d;
    }

    private static String fmt(double v) {
        long r = Math.round(v);
        return (r < 0 ? "−" : "") + Math.abs(r);
    }

    static String text(int c) {
        if (c == 0) return "senin";
        if (c <= 2) return "parțial noros";
        if (c == 3) return "înnorat";
        if (c == 45 || c == 48) return "ceață";
        if (c >= 51 && c <= 57) return "burniță";
        if (c == 66 || c == 67) return "ploaie înghețată";
        if (c >= 61 && c <= 65) return "ploaie";
        if (c >= 71 && c <= 77) return "ninsoare";
        if (c >= 80 && c <= 82) return "averse";
        if (c == 85 || c == 86) return "averse de ninsoare";
        if (c >= 95) return "furtună";
        return "";
    }
}
