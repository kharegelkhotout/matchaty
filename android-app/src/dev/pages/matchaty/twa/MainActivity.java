package dev.pages.matchaty.twa;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.graphics.Color;
import android.net.*;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
    WebView w;
    String host = "matchaty.pages.dev";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setUserAgentString(s.getUserAgentString() + " Matchaty-App/3");
        s.setSupportZoom(false);
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (host.equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { }
                return true;
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame() && !online()) {
                    v.loadData("<html dir=rtl><meta charset=utf-8><meta name=viewport content='width=device-width'><body style='font-family:sans-serif;text-align:center;padding:40px;background:#0b1f14;color:#fff'><h2>مفيش إنترنت</h2><p>افتح 🔔 ومبارياتي القادمة تظهر من غير نت.</p></body></html>", "text/html; charset=utf-8", "UTF-8");
                }
            }
        });
        root.addView(w, new FrameLayout.LayoutParams(-1, -1));
        TextView fab = new TextView(this);
        fab.setText("🔔"); fab.setTextSize(22); fab.setGravity(Gravity.CENTER);
        fab.setBackgroundResource(R.drawable.fab);
        int sz = (int) (52 * getResources().getDisplayMetrics().density), mg = (int) (16 * getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(sz, sz, Gravity.BOTTOM | Gravity.LEFT);
        lp.setMargins(mg, 0, 0, mg * 4);
        fab.setElevation(8 * getResources().getDisplayMetrics().density);
        fab.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { menu(); } });
        root.addView(fab, lp);
        setContentView(root);
        Rx.channel(this);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != 0 && !Store.followed(this).isEmpty())
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        load(getIntent());
        if (!Store.followed(this).isEmpty()) new Thread(new Runnable() { public void run() { Store.sync(MainActivity.this); } }).start();
    }

    boolean online() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo n = cm.getActiveNetworkInfo();
        return n != null && n.isConnected();
    }

    void load(Intent i) {
        String u = Store.BASE + "/";
        Uri d = i == null ? null : i.getData();
        if (d != null && host.equals(d.getHost())) u = d.toString();
        w.getSettings().setCacheMode(online() ? WebSettings.LOAD_DEFAULT : WebSettings.LOAD_CACHE_ELSE_NETWORK);
        w.loadUrl(u);
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); load(i); }

    @Override public void onBackPressed() { if (w.canGoBack()) w.goBack(); else super.onBackPressed(); }

    void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_LONG).show(); }

    void menu() {
        final String[] it = {"⭐ فرقي وتنبيهات الماتشات", "📅 مبارياتي القادمة (من غير نت)", "⚙ أنواع التنبيهات (قبل الماتش / الأهداف / النهاية)", "⏰ وقت التذكير: قبل " + Store.lead(this) + " دقيقة", "↗ مشاركة الصفحة", "⟳ تحديث", "🏠 الرئيسية"};
        new AlertDialog.Builder(this).setItems(it, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int k) {
                if (k == 0) pickTeams(); else if (k == 1) upcoming(); else if (k == 2) pickTypes(); else if (k == 3) pickLead();
                else if (k == 4) share(w.getTitle() + "\n" + w.getUrl() + "\nمن تطبيق ماتشاتي");
                else if (k == 5) w.reload(); else w.loadUrl(Store.BASE + "/");
            }
        }).show();
    }

    void share(String t) {
        Intent s = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t);
        startActivity(Intent.createChooser(s, "مشاركة"));
    }

    void pickTypes() {
        final String[] n = {"تذكير قبل الماتش", "إشعار كل هدف (لايف)", "نتيجة نهاية الماتش"};
        final String[] k = {"rem", "goal", "ft"};
        final boolean[] on = new boolean[3];
        for (int i = 0; i < 3; i++) on[i] = Store.p(this).getBoolean(k[i], true);
        new AlertDialog.Builder(this).setTitle("نبهني بـ").setMultiChoiceItems(n, on, new DialogInterface.OnMultiChoiceClickListener() {
            public void onClick(DialogInterface d, int i, boolean c) { on[i] = c; }
        }).setPositiveButton("حفظ", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int x) {
                SharedPreferences.Editor e = Store.p(MainActivity.this).edit();
                for (int i = 0; i < 3; i++) e.putBoolean(k[i], on[i]);
                e.apply();
                new Thread(new Runnable() { public void run() { Store.schedule(MainActivity.this); } }).start();
                toast("تم");
            }
        }).setNegativeButton("إلغاء", null).show();
    }

    void pickLead() {
        final int[] v = {10, 15, 30, 60, 120};
        String[] n = {"10 دقايق", "15 دقيقة", "30 دقيقة", "ساعة", "ساعتين"};
        int cur = 2; for (int i = 0; i < v.length; i++) if (v[i] == Store.lead(this)) cur = i;
        new AlertDialog.Builder(this).setTitle("نبهني قبل الماتش بـ").setSingleChoiceItems(n, cur, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int k) {
                Store.p(MainActivity.this).edit().putInt("lead", v[k]).apply();
                d.dismiss();
                new Thread(new Runnable() { public void run() { Store.schedule(MainActivity.this); } }).start();
                toast("تم");
            }
        }).show();
    }

    void pickTeams() {
        toast("بحمّل الفرق...");
        new Thread(new Runnable() { public void run() {
            final JSONArray a = Store.teams(MainActivity.this);
            runOnUiThread(new Runnable() { public void run() { showTeams(a); } });
        } }).start();
    }

    void showTeams(JSONArray a) {
        if (a.length() == 0) { toast("محتاج إنترنت أول مرة"); return; }
        final Set<String> fol = Store.followed(this);
        final String[] keys = new String[a.length()], names = new String[a.length()];
        final boolean[] on = new boolean[a.length()];
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            keys[i] = o.optString("k"); names[i] = o.optString("n"); on[i] = fol.contains(keys[i]);
        }
        new AlertDialog.Builder(this).setTitle("اختار فرقك")
            .setMultiChoiceItems(names, on, new DialogInterface.OnMultiChoiceClickListener() {
                public void onClick(DialogInterface d, int k, boolean c) { on[k] = c; }
            })
            .setPositiveButton("حفظ", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int k) {
                    Set<String> n = new HashSet<String>();
                    for (int i = 0; i < keys.length; i++) if (on[i]) n.add(keys[i]);
                    Store.p(MainActivity.this).edit().putStringSet("fol", n).apply();
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != 0)
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                    toast(n.isEmpty() ? "اتلغت التنبيهات" : "بحدّث مواعيد فرقك...");
                    new Thread(new Runnable() { public void run() {
                        final int c = Store.sync(MainActivity.this);
                        runOnUiThread(new Runnable() { public void run() {
                            toast(c < 0 ? "مفيش نت، هنحاول تاني" : "جاهز: " + c + " ماتش قادم");
                        } });
                    } }).start();
                }
            }).setNegativeButton("إلغاء", null).show();
    }

    void upcoming() {
        JSONArray a = Store.events(this);
        if (a.length() == 0) { toast(Store.followed(this).isEmpty() ? "اختار فرقك الأول من ⭐" : "مفيش ماتشات قادمة لفرقك"); return; }
        final String[] items = new String[a.length()], tx = new String[a.length()];
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            items[i] = o.optString("s") + "\n" + Store.when(o.optLong("t"));
            tx[i] = "⚽ " + o.optString("s") + "\n🕒 " + Store.when(o.optLong("t")) + (o.optString("l").length() > 0 ? "\n📍 " + o.optString("l") : "") + "\nماتشاتي: " + Store.BASE;
        }
        new AlertDialog.Builder(this).setTitle("مبارياتي القادمة (اضغط للمشاركة)").setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int k) { share(tx[k]); }
        }).setNegativeButton("إغلاق", null).show();
    }
}
