package dev.pages.matchaty.twa;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

final class Store {
    static final String BASE = "https://matchaty.pages.dev";
    static final String A_NOTIFY = "dev.pages.matchaty.twa.NOTIFY";
    static final String A_LIVE = "dev.pages.matchaty.twa.LIVE";
    static final String A_SYNC = "dev.pages.matchaty.twa.SYNC";
    static final int MAX = 40;
    static final long WIN = 170 * 60000L;

    static SharedPreferences p(Context c) { return c.getSharedPreferences("m", 0); }

    static String get(String u) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
        h.setConnectTimeout(12000); h.setReadTimeout(15000);
        h.setRequestProperty("User-Agent", "Matchaty-App/3");
        BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"));
        StringBuilder b = new StringBuilder(); String l;
        while ((l = r.readLine()) != null) b.append(l).append('\n');
        r.close(); return b.toString();
    }

    static JSONArray teams(Context c) {
        try {
            String s = get(BASE + "/cal/teams.json");
            JSONArray a = new JSONArray(s);
            p(c).edit().putString("teams", s).apply();
            return a;
        } catch (Exception e) {
            try { return new JSONArray(p(c).getString("teams", "[]")); } catch (Exception x) { return new JSONArray(); }
        }
    }

    static Set<String> followed(Context c) { return new TreeSet<String>(p(c).getStringSet("fol", new HashSet<String>())); }
    static int lead(Context c) { return p(c).getInt("lead", 30); }

    static long parseZ(String v) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.parse(v).getTime();
    }

    static String unesc(String s) { return s.replace("\\n", " ").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\"); }

    static void parse(String ics, String key, long now, List<JSONObject> out) {
        ics = ics.replace("\r", "").replace("\n ", "");
        String uid = null, sum = null, loc = "", st = null; boolean in = false;
        for (String ln : ics.split("\n")) {
            if (ln.startsWith("BEGIN:VEVENT")) { in = true; uid = sum = st = null; loc = ""; }
            else if (ln.startsWith("END:VEVENT")) {
                if (in && uid != null && st != null && sum != null) {
                    try {
                        long t = parseZ(st);
                        if (t > now - WIN) {
                            JSONObject o = new JSONObject();
                            o.put("u", uid); o.put("t", t); o.put("s", unesc(sum)); o.put("l", unesc(loc)); o.put("k", key);
                            out.add(o);
                        }
                    } catch (Exception e) { }
                }
                in = false;
            } else if (in) {
                if (ln.startsWith("UID:")) uid = ln.substring(4);
                else if (ln.startsWith("SUMMARY:")) sum = ln.substring(8);
                else if (ln.startsWith("DTSTART:")) st = ln.substring(8);
                else if (ln.startsWith("LOCATION:")) loc = ln.substring(9);
            }
        }
    }

    /** Download calendars of followed teams, store next matches, schedule alarms. Blocking: call off the UI thread. */
    static int sync(Context c) {
        Set<String> fol = followed(c);
        long now = System.currentTimeMillis();
        List<JSONObject> ev = new ArrayList<JSONObject>();
        boolean netOk = true;
        for (String k : fol) {
            try { parse(get(BASE + "/cal/" + k + ".ics"), k, now, ev); }
            catch (Exception e) { netOk = false; }
        }
        if (!netOk && ev.isEmpty()) { schedule(c); return -1; }
        Collections.sort(ev, new Comparator<JSONObject>() {
            public int compare(JSONObject a, JSONObject b) { return Long.compare(a.optLong("t"), b.optLong("t")); }
        });
        // one entry per UID
        JSONArray arr = new JSONArray(); Set<String> seen = new HashSet<String>();
        for (JSONObject o : ev) { if (seen.add(o.optString("u")) && arr.length() < MAX) arr.put(o); }
        p(c).edit().putString("ev", arr.toString()).putLong("sync", now).apply();
        schedule(c);
        Widget.refresh(c);
        return arr.length();
    }

    static JSONArray events(Context c) {
        try { return new JSONArray(p(c).getString("ev", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static PendingIntent pi(Context c, int code, Intent i) {
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void setAlarm(Context c, long at, PendingIntent pi) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        try {
            if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); }
    }

    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        SharedPreferences sp = p(c);
        // cancel old reminders
        for (String code : sp.getStringSet("codes", new HashSet<String>())) {
            try {
                am.cancel(pi(c, Integer.parseInt(code), new Intent(c, Rx.class).setAction(A_NOTIFY)));
                am.cancel(pi(c, Integer.parseInt(code), new Intent(c, Rx.class).setAction(A_LIVE)));
            } catch (Exception e) { }
        }
        Set<String> codes = new HashSet<String>();
        long now = System.currentTimeMillis(); int lead = lead(c);
        boolean rem = sp.getBoolean("rem", true), live = sp.getBoolean("goal", true) || sp.getBoolean("ft", true);
        JSONArray a = events(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i); if (o == null) continue;
            long t = o.optLong("t"); long at = t - lead * 60000L;
            if (live && o.optString("u").startsWith("espn-") && t - 120000L > now) {
                int lc = (o.optString("u") + "L").hashCode();
                setAlarm(c, t - 120000L, pi(c, lc, new Intent(c, Rx.class).setAction(A_LIVE)));
                codes.add(String.valueOf(lc));
            }
            if (!rem || at <= now) continue;
            int code = (o.optString("u") + lead).hashCode();
            Intent in = new Intent(c, Rx.class).setAction(A_NOTIFY)
                .putExtra("s", o.optString("s")).putExtra("l", o.optString("l")).putExtra("t", t).putExtra("id", code);
            setAlarm(c, at, pi(c, code, in));
            codes.add(String.valueOf(code));
        }
        sp.edit().putStringSet("codes", codes).apply();
        // periodic refresh every ~12h while any team is followed
        PendingIntent sy = pi(c, 7, new Intent(c, Rx.class).setAction(A_SYNC));
        if (followed(c).isEmpty()) am.cancel(sy);
        else setAlarm(c, now + 12 * 3600 * 1000L, sy);
        LiveService.maybeStart(c);
    }

    static String day(long t) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Africa/Cairo"));
        return f.format(new Date(t));
    }

    static String when(long t) {
        SimpleDateFormat f = new SimpleDateFormat("EEEE d MMMM  h:mm a", new Locale("ar"));
        f.setTimeZone(TimeZone.getTimeZone("Africa/Cairo"));
        return f.format(new Date(t));
    }
}
