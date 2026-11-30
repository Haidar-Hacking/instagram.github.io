package com.haidar.tvhome;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TV home screen. The UI is assets/home.html in a WebView; this class only
 * lists installed apps, launches them and opens Settings. It changes nothing
 * in the system, so uninstalling the app restores the TV exactly as it was.
 */
public class MainActivity extends Activity {
    private static final String HOME_URL = "file:///android_asset/home.html";
    private static final int PICK_IMAGE = 1;

    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private final Map<String, ResolveInfo> apps = new HashMap<String, ResolveInfo>();
    private final Map<String, String> iconCache = new HashMap<String, String>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        web.addJavascriptInterface(new Bridge(), "Android");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                // Only the bundled page runs inside the launcher; links open in a real browser.
                if (url.startsWith("file:///android_asset/")) return false;
                openUrl(url);
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("image/*");
                try {
                    fileCallback = cb;
                    startActivityForResult(pick, PICK_IMAGE);
                    return true;
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    toast("ما أكو تطبيق لاختيار الصور على هالجهاز، استخدم رابط صورة أو إيموجي");
                    return false;
                }
            }
        });

        setContentView(web);
        web.loadUrl(HOME_URL);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == PICK_IMAGE && fileCallback != null) {
            Uri[] picked = null;
            if (result == RESULT_OK && data != null && data.getData() != null) picked = new Uri[]{data.getData()};
            fileCallback.onReceiveValue(picked);
            fileCallback = null;
            return;
        }
        super.onActivityResult(request, result, data);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // pick up apps installed or removed while we were in the background
        if (web != null) web.evaluateJavascript("window.tvResume && window.tvResume()", null);
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("!!(window.tvBack && window.tvBack())", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String handled) {
                if ("true".equals(handled)) return;
                // As the home screen, Back has nowhere to go. Opened from the app list, just step aside.
                if (!isDefaultHome()) moveTaskToBack(true);
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }

    private boolean isDefaultHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
    }

    private void openUrl(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("ما أكو متصفح على التلفاز يفتح هذا الرابط");
        }
    }

    private void toast(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() { Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show(); }
        });
    }

    private void collect(PackageManager pm, String category, Map<String, ResolveInfo> out) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(category);
        List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            if (!out.containsKey(pkg) && !pkg.equals(getPackageName())) out.put(pkg, ri);
        }
    }

    private static String encode(Drawable d, int w, int h) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        d.setBounds(0, 0, w, h);
        d.draw(c);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        bmp.recycle();
        return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    /** Methods the page calls as window.Android.* */
    private class Bridge {
        @JavascriptInterface
        public String getApps() {
            PackageManager pm = getPackageManager();
            Map<String, ResolveInfo> found = new LinkedHashMap<String, ResolveInfo>();
            collect(pm, Intent.CATEGORY_LEANBACK_LAUNCHER, found);  // TV apps first
            collect(pm, Intent.CATEGORY_LAUNCHER, found);
            JSONArray arr = new JSONArray();
            synchronized (apps) {
                apps.clear();
                apps.putAll(found);
                for (Map.Entry<String, ResolveInfo> e : found.entrySet()) {
                    try {
                        ResolveInfo ri = e.getValue();
                        JSONObject o = new JSONObject();
                        o.put("pkg", e.getKey());
                        o.put("name", String.valueOf(ri.loadLabel(pm)));
                        o.put("banner", ri.activityInfo.loadBanner(pm) != null);
                        arr.put(o);
                    } catch (Exception ignored) { }
                }
            }
            return arr.toString();
        }

        /** The app's TV banner (wide) if it has one, otherwise its square icon, as a data: URL. */
        @JavascriptInterface
        public String getIcon(String pkg) {
            synchronized (apps) {
                if (iconCache.containsKey(pkg)) return iconCache.get(pkg);
                ResolveInfo ri = apps.get(pkg);
                if (ri == null) return "";
                try {
                    PackageManager pm = getPackageManager();
                    Drawable banner = ri.activityInfo.loadBanner(pm);
                    String url = banner != null ? encode(banner, 320, 180) : encode(ri.loadIcon(pm), 128, 128);
                    iconCache.put(pkg, url);
                    return url;
                } catch (Exception e) {
                    return "";
                }
            }
        }

        @JavascriptInterface
        public void launch(String pkg) {
            PackageManager pm = getPackageManager();
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            if (i == null) { toast("ما كدرت أفتح التطبيق"); return; }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i); } catch (Exception e) { toast("ما كدرت أفتح التطبيق"); }
        }

        @JavascriptInterface
        public void openSettings() {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e) { toast("ما كدرت أفتح الإعدادات"); }
        }

        @JavascriptInterface
        public void openUrl(String url) { MainActivity.this.openUrl(url); }
    }
}
