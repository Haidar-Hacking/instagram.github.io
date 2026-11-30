package com.haidar.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.Base64;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.TextView;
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

    private void showTextDialog(String title, String value, String type) {
        final EditText et = new EditText(this);
        et.setText(value == null ? "" : value);
        et.setSelection(et.getText().length());
        et.setSingleLine(true);
        et.setInputType("url".equals(type)
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                : InputType.TYPE_CLASS_TEXT);
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);

        final AlertDialog dialog = new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(title)
                .setView(et)
                .setPositiveButton("تم", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) { sendText(et.getText().toString()); }
                })
                .setNegativeButton("إلغاء", null)
                .create();
        et.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                    sendText(et.getText().toString());
                    dialog.dismiss();
                    return true;
                }
                return false;
            }
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        dialog.show();
        et.requestFocus();
    }

    private void sendText(String text) {
        web.evaluateJavascript("window.tvTextDone && window.tvTextDone(" + JSONObject.quote(text) + ")", null);
    }

    private boolean tryStart(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); return true; } catch (Exception e) { return false; }
    }

    private TvInputManager inputs() {
        try { return (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE); } catch (Exception e) { return null; }
    }

    /** Whether the user hid this input in the TV's settings (API 24+; older TVs have no such setting). */
    private boolean hiddenInput(TvInputInfo info) {
        try {
            Object h = TvInputInfo.class.getMethod("isHidden", Context.class).invoke(info, this);
            return Boolean.TRUE.equals(h);
        } catch (Exception e) {
            return false;
        }
    }

    /** The name the user gave the input in the TV's settings (API 24+), else the system name. */
    private String inputName(TvInputInfo info) {
        try {
            Object c = TvInputInfo.class.getMethod("loadCustomLabel", Context.class).invoke(info, this);
            if (c != null && c.toString().trim().length() > 0) return c.toString();
        } catch (Exception ignored) { }
        CharSequence l = info.loadLabel(this);
        return l == null ? info.getId() : l.toString();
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
                    String url = banner != null ? encode(banner, 288, 162) : encode(ri.loadIcon(pm), 96, 96);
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

        /** The TV's inputs (HDMI ports, antenna/cable tuner...) as JSON: [{id, name, type}]. */
        @JavascriptInterface
        public String getInputs() {
            JSONArray arr = new JSONArray();
            TvInputManager tim = inputs();
            if (tim == null) return "[]";
            try {
                for (TvInputInfo info : tim.getTvInputList()) {
                    if (hiddenInput(info) || info.getParentId() != null) continue;  // skip hidden and CEC sub-devices
                    int t = info.getType();
                    JSONObject o = new JSONObject();
                    o.put("id", info.getId());
                    o.put("name", inputName(info));
                    o.put("type", t == TvInputInfo.TYPE_HDMI ? "hdmi" : t == TvInputInfo.TYPE_TUNER ? "tuner" : "other");
                    arr.put(o);
                }
            } catch (Exception ignored) { }
            return arr.toString();
        }

        /** Switch the TV to an input: HDMI passthrough, or the channels of a tuner input. */
        @JavascriptInterface
        public void openInput(String id) {
            Uri uri = null;
            TvInputManager tim = inputs();
            try {
                TvInputInfo info = tim == null ? null : tim.getTvInputInfo(id);
                uri = info != null && info.isPassthroughInput()
                        ? TvContract.buildChannelUriForPassthroughInput(id)
                        : TvContract.buildChannelsUriForInput(id);
            } catch (Exception ignored) { }
            if (uri != null && tryStart(new Intent(Intent.ACTION_VIEW, uri))) return;
            if (tryStart(new Intent(Intent.ACTION_VIEW, TvContract.Channels.CONTENT_URI))) return;
            toast("ما كدرت أفتح هذا المدخل");
        }

        /**
         * Text entry in a native dialog: the keyboard comes up reliably for a native EditText, whereas
         * Chrome may hide a keyboard it did not open itself. The result goes back to window.tvTextDone(text).
         */
        @JavascriptInterface
        public void promptText(final String title, final String value, final String type) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() { showTextDialog(title, value, type); }
            });
        }

        /** Bring up the on-screen keyboard for the focused field (only when the user asks for it). */
        @JavascriptInterface
        public void showKeyboard() {
            // give the page a moment to focus the field; don't re-take focus if the WebView already has it
            web.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!web.hasFocus()) web.requestFocus();
                    InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(web, 0);
                }
            }, 200);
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
