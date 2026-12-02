package dev.pages.matchaty.twa;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.util.*;
import org.json.*;

/** Runs only while a followed match is on: polls the free /api/live endpoint and posts goal / full-time notifications. */
public class LiveService extends Service {
    static final String CH = "live", CHG = "goals";
    static volatile boolean running;
    volatile boolean stop;
    PowerManager.WakeLock wl;

    /** Followed matches in their live window right now. Each: u=uid, s=summary, i=ESPN id when the event is an ESPN one. */
    static List<JSONObject> active(Context c) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        long now = System.currentTimeMillis();
        JSONArray a = Store.events(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i); if (o == null) continue;
            String u = o.optString("u"); long t = o.optLong("t");
            if (now >= t - 180000L && now <= t + Store.WIN) {
                try {
                    JSONObject w = new JSONObject();
                    w.put("u", u);
                    w.put("s", o.optString("s"));
                    if (u.startsWith("espn-")) w.put("i", u.substring(5, u.indexOf('@') > 0 ? u.indexOf('@') : u.length()));
                    out.add(w);
                } catch (Exception e) { }
            }
        }
        return out;
    }

    static String keyOf(JSONObject w) { return w.optString("i").length() > 0 ? w.optString("i") : w.optString("u"); }

    static void maybeStart(Context c) {
        SharedPreferences sp = Store.p(c);
        if (!(sp.getBoolean("goal", true) || sp.getBoolean("ft", true)) || running) return;
        Set<String> d = sp.getStringSet("done", new HashSet<String>());
        boolean any = false;
        for (JSONObject w : active(c)) if (!d.contains(keyOf(w))) any = true;
        if (!any) return;
        try {
            Intent i = new Intent(c, LiveService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception e) { }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent in, int f, int id) {
        if (running) return START_NOT_STICKY;
        running = true;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CH, "متابعة الماتش لايف", NotificationManager.IMPORTANCE_LOW));
            nm.createNotificationChannel(new NotificationChannel(CHG, "الأهداف", NotificationManager.IMPORTANCE_HIGH));
        }
        PendingIntent open = PendingIntent.getActivity(this, 3, new Intent(this, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("ماتشاتي ⚽").setContentText("بتابع ماتش فريقك لايف وهنبلغك بالأهداف").setContentIntent(open).setOngoing(true);
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(77, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(77, b.build());
        } catch (Exception e) { running = false; stopSelf(); return START_NOT_STICKY; }
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "matchaty:live");
        wl.acquire(Store.WIN + 600000L);
        new Thread(new Runnable() { public void run() { loop(); } }).start();
        return START_NOT_STICKY;
    }

    void loop() {
        try {
            while (!stop) {
                List<JSONObject> act = active(this);
                if (act.isEmpty()) break;
                List<JSONObject> names = new ArrayList<JSONObject>();
                StringBuilder q = new StringBuilder();
                for (JSONObject w : act) {
                    String id = w.optString("i");
                    if (id.length() > 0) { if (q.length() > 0) q.append(','); q.append(id); }
                    else names.add(w);
                }
                boolean ok = false;
                try {
                    // Name-matched (Egyptian league) matches need the full list: filgoal ids are not in the calendars.
                    String url = Store.BASE + (names.isEmpty() ? "/api/live?ids=" + q : "/api/live");
                    JSONArray m = new JSONObject(Store.get(url)).optJSONArray("m");
                    if (m != null) { handle(m, names); ok = true; }
                } catch (Exception e) { }
                if (allDone(act)) break;
                try { Thread.sleep(ok ? 45000 : 70000); } catch (InterruptedException e) { break; }
            }
        } finally {
            running = false;
            if (wl != null && wl.isHeld()) wl.release();
            stopForeground(true);
            stopSelf();
            Store.schedule(this);
        }
    }

    boolean allDone(List<JSONObject> act) {
        Set<String> d = Store.p(this).getStringSet("done", new HashSet<String>());
        for (JSONObject w : act) if (!d.contains(keyOf(w))) return false;
        return true;
    }

    /** Arabic-insensitive compare: hamza variants -> ا, ة->ه, ى->ي, letters only. */
    static String norm(String s) {
        return s.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي')
                .replaceAll("[^\\p{L}]", "");
    }

    /** Match an API item without an ESPN id (fg-…) to a watched calendar event by team names in "X ضد Y". */
    static String matchName(List<JSONObject> names, String h, String a) {
        String nh = norm(h), na = norm(a);
        for (JSONObject w : names) {
            String[] p = w.optString("s").split(" ضد ");
            if (p.length != 2) continue;
            String x = norm(p[0]), y = norm(p[1]);
            if ((x.equals(nh) && y.equals(na)) || (x.equals(na) && y.equals(nh))) return w.optString("u");
        }
        return null;
    }

    void handle(JSONArray m, List<JSONObject> names) {
        SharedPreferences sp = Store.p(this);
        boolean goal = sp.getBoolean("goal", true), ft = sp.getBoolean("ft", true);
        JSONObject sc;
        try { sc = new JSONObject(sp.getString("sc", "{}")); } catch (Exception e) { sc = new JSONObject(); }
        Set<String> done = new HashSet<String>(sp.getStringSet("done", new HashSet<String>()));
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        for (int i = 0; i < m.length(); i++) {
            JSONObject o = m.optJSONObject(i); if (o == null) continue;
            String id = o.optString("i");
            if (id.startsWith("fg-")) {
                id = matchName(names, o.optString("h"), o.optString("a"));
                if (id == null) continue;
            }
            int tot = o.optInt("x") + o.optInt("y");
            String line = o.optString("h") + " " + o.optInt("x") + " - " + o.optInt("y") + " " + o.optString("a");
            int prev = sc.optInt(id, -1);
            if (prev >= 0 && tot > prev && goal) {
                String who = o.optString("p"), mn = o.optString("m");
                String txt = line + (who.length() > 0 ? "\n" + who + " " + mn : "");
                post(nm, id.hashCode(), "⚽ جووول!", txt);
            }
            try { sc.put(id, tot); } catch (Exception e) { }
            if (o.optInt("s") == 2 && !done.contains(id)) {
                done.add(id);
                if (ft) post(nm, (id + "F").hashCode(), "🏁 انتهى الماتش", line);
            }
        }
        sp.edit().putString("sc", sc.toString()).putStringSet("done", done).apply();
    }

    void post(NotificationManager nm, int nid, String title, String txt) {
        PendingIntent open = PendingIntent.getActivity(this, 4, new Intent(this, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHG) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(title).setContentText(txt.split("\n")[0])
            .setStyle(new Notification.BigTextStyle().bigText(txt)).setContentIntent(open).setAutoCancel(true);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
        nm.notify(nid, b.build());
    }

    @Override public void onDestroy() { stop = true; super.onDestroy(); }
}
