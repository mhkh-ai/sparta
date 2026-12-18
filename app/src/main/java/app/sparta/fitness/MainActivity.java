package app.sparta.fitness;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Sparta is one local page (assets/index.html) shown in a WebView.
 * The app has no INTERNET permission and no libraries; the page can never leave the app.
 */
public class MainActivity extends Activity {

    // Same colours as --bg in the page (light and dark), so the bars and the first frame match the app.
    private static final int LIGHT_BG = 0xFFF5F3FA;
    private static final int DARK_BG = 0xFF101015;

    private static final String PREFS = "sparta_host";
    private static final String KEY_BARS_DARK = "bars_dark";
    private static final String KEY_WARNED_WEBVIEW = "warned_webview";
    private static final String KEY_STATE = "state_json";
    private static final String START_URL = "file:///android_asset/index.html";
    /** The page uses flex gap, aspect-ratio and inset, which need WebView 88 or newer. */
    private static final int MIN_WEBVIEW = 88;

    private WebView web;

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        boolean dark = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_BARS_DARK, false);

        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);          // file:///android_asset stays readable; the rest of the storage does not
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setGeolocationEnabled(false);
        s.setSaveFormData(false);

        web.setWebViewClient(new WebViewClient() {
            // The app never navigates away from its own page.
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }
        });
        web.addJavascriptInterface(new Host(), "SpartaHost");

        setContentView(web, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        applyBars(dark);
        web.loadUrl(START_URL);
        warnIfWebViewIsOld();
    }

    /** What the page can ask of the phone: colour the system bars like the app, keep a copy of its data, and tell whether the phone is in night mode. */
    private final class Host {
        @JavascriptInterface
        public void setBars(final boolean dark) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_BARS_DARK, dark).apply();
                    applyBars(dark);
                }
            });
        }

        /** A second copy of the app data, kept by the app itself in case the WebView's own storage is ever wiped. */
        @JavascriptInterface
        public void saveState(String json) {
            if (json != null && json.length() < 3000000) {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_STATE, json).apply();
            }
        }

        @JavascriptInterface
        public String loadState() {
            return getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_STATE, null);
        }

        @JavascriptInterface
        public boolean isNight() {
            int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return mode == Configuration.UI_MODE_NIGHT_YES;
        }
    }

    /** Status bar, navigation bar, window and WebView background all use the page colour; icons switch between dark and light. */
    private void applyBars(boolean dark) {
        int bg = dark ? DARK_BG : LIGHT_BG;
        Window win = getWindow();
        win.setBackgroundDrawable(new ColorDrawable(bg));
        win.setStatusBarColor(bg);
        win.setNavigationBarColor(bg);
        if (web != null) {
            web.setBackgroundColor(bg);
        }
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = win.getInsetsController();
                if (c != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(dark ? 0 : mask, mask);
                }
            } else {
                View decor = win.getDecorView();
                int flags = decor.getSystemUiVisibility();
                flags = dark ? (flags & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (flags | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
                if (Build.VERSION.SDK_INT >= 26) {
                    flags = dark ? (flags & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : (flags | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                }
                decor.setSystemUiVisibility(flags);
            }
        } catch (RuntimeException ignored) {
            // cosmetic only
        }
    }

    /** One short notice (per WebView version) when the phone's WebView is too old for the page. */
    private void warnIfWebViewIsOld() {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        try {
            PackageInfo pkg = WebView.getCurrentWebViewPackage();
            if (pkg == null || pkg.versionName == null) {
                return;
            }
            String v = pkg.versionName;
            int dot = v.indexOf('.');
            final int major = Integer.parseInt(dot > 0 ? v.substring(0, dot) : v);
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            if (major >= MIN_WEBVIEW || prefs.getInt(KEY_WARNED_WEBVIEW, 0) == major) {
                return;
            }
            prefs.edit().putInt(KEY_WARNED_WEBVIEW, major).apply();
            new AlertDialog.Builder(this)
                    .setTitle("به‌روزرسانی WebView")
                    .setMessage("نسخهٔ Android System WebView این گوشی قدیمی است (" + major + "). "
                            + "برای نمایش کامل اسپارتا، WebView یا Chrome را از فروشگاه به‌روز کنید.")
                    .setPositiveButton("باشه", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            dialog.dismiss();
                        }
                    })
                    .show();
        } catch (RuntimeException ignored) {
            // the check is only a courtesy
        }
    }

    /** Back button: the page closes sheets and screens first; only at the top level does the app leave. */
    @Override
    public void onBackPressed() {
        if (web == null) {
            super.onBackPressed();
            return;
        }
        web.evaluateJavascript(
                "(function(){try{return !!(window.SpartaBack&&window.SpartaBack());}catch(e){return false;}})()",
                new ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String handled) {
                        if (!"true".equals(handled)) {
                            MainActivity.super.onBackPressed();
                        }
                    }
                });
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (web != null) {
            // night mode may have changed: let the page re-read it (only matters when the page theme is "auto")
            web.evaluateJavascript("(function(){try{if(window.UI&&UI.applyTheme){UI.applyTheme();}}catch(e){}})()", null);
        }
    }

    @Override
    protected void onPause() {
        if (web != null) {
            web.onPause();
            web.pauseTimers();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) {
            web.resumeTimers();
            web.onResume();
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            ViewGroup parent = (ViewGroup) web.getParent();
            if (parent != null) {
                parent.removeView(web);
            }
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
