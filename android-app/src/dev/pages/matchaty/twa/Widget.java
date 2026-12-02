package dev.pages.matchaty.twa;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.widget.RemoteViews;
import org.json.*;

public class Widget extends AppWidgetProvider {
    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, Widget.class));
        if (ids.length > 0) new Widget().onUpdate(c, m, ids);
    }

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        String match, when;
        long now = System.currentTimeMillis();
        JSONObject nx = null;
        JSONArray a = Store.events(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optLong("t") > now - 2 * 3600000L) { nx = o; break; }
        }
        if (nx != null) {
            match = nx.optString("s");
            long t = nx.optLong("t");
            boolean today = Store.day(t).equals(Store.day(now));
            when = (today ? "النهارده  " : "") + Store.when(t);
        } else if (Store.followed(c).isEmpty()) {
            match = "اختار فرقك المفضلة"; when = "افتح التطبيق وفعّل التنبيهات";
        } else { match = "مفيش ماتشات قريبة"; when = ""; }
        PendingIntent open = PendingIntent.getActivity(c, 2, new Intent(c, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        for (int id : ids) {
            RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.widget);
            r.setTextViewText(R.id.w_m, match);
            r.setTextViewText(R.id.w_t, when);
            r.setOnClickPendingIntent(R.id.root, open);
            m.updateAppWidget(id, r);
        }
    }
}
