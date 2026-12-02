package dev.pages.matchaty.twa;

import android.content.*;

public class Boot extends BroadcastReceiver {
    @Override public void onReceive(final Context c, Intent i) {
        final PendingResult r = goAsync();
        new Thread(new Runnable() { public void run() {
            try { if (!Store.followed(c).isEmpty()) { Store.schedule(c); Store.sync(c); } } finally { r.finish(); }
        } }).start();
    }
}
