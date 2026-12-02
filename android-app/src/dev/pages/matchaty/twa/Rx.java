package dev.pages.matchaty.twa;

import android.app.*;
import android.content.*;
import android.graphics.BitmapFactory;
import android.os.Build;

public class Rx extends BroadcastReceiver {
    static final String CH = "matches";

    static void channel(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel(CH, "تنبيهات المباريات", NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(ch);
        }
    }

    @Override public void onReceive(final Context c, Intent i) {
        String a = i.getAction();
        if (Store.A_LIVE.equals(a)) {
            LiveService.maybeStart(c);
        } else if (Store.A_NOTIFY.equals(a)) {
            channel(c);
            long t = i.getLongExtra("t", 0);
            long mins = Math.max(0, (t - System.currentTimeMillis()) / 60000);
            String s = i.getStringExtra("s"), l = i.getStringExtra("l");
            String txt = (mins > 1 ? "بعد " + mins + " دقيقة: " : "دلوقتي: ") + s;
            String big = txt + "\n" + Store.when(t) + (l != null && l.length() > 0 ? "\n" + l : "");
            PendingIntent open = PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("ماتشاتي ⚽").setContentText(txt)
                .setStyle(new Notification.BigTextStyle().bigText(big)).setContentIntent(open).setAutoCancel(true)
                .setLargeIcon(BitmapFactory.decodeResource(c.getResources(), R.mipmap.ic));
            if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
            ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(i.getIntExtra("id", 0), b.build());
        } else if (Store.A_SYNC.equals(a)) {
            final PendingResult r = goAsync();
            new Thread(new Runnable() { public void run() {
                try { Store.sync(c); } finally { r.finish(); }
            } }).start();
        }
    }
}
