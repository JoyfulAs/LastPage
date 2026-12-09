package app.lastpage;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private Store store;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(this);
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        web.getSettings().setJavaScriptEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Android"); // only the bundled page is ever loaded
        web.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
    }

    @Override protected void onResume() {
        super.onResume();
        GuardService.startIfAllowed(this);
        web.evaluateJavascript("window.refresh && refresh()", null);
    }

    private boolean counterOn() {
        String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName mine = new ComponentName(this, SwipeService.class);
        for (String s : enabled.split(":")) if (mine.equals(ComponentName.unflattenFromString(s))) return true;
        return false;
    }

    private class Bridge {
        @JavascriptInterface public String state() {
            try {
                JSONObject o = new JSONObject(store.stateJson(GuardService.hasUsageAccess(MainActivity.this),
                        Settings.canDrawOverlays(MainActivity.this), counterOn()));
                o.put("versionName", getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
                o.put("versionCode", Updater.currentCode(MainActivity.this));
                return o.toString();
            } catch (Exception e) { throw new IllegalStateException(e); }
        }
        @JavascriptInterface public void setLimit(int minutes) { store.setLimit(minutes); }
        @JavascriptInterface public void extend() { store.extend(null); }
        @JavascriptInterface public void openUsage() { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
        @JavascriptInterface public void openOverlay() {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        }
        @JavascriptInterface public void openAccessibility() { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
        @JavascriptInterface public void openAppInfo() {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
        @JavascriptInterface public void checkUpdate() { Updater.check(MainActivity.this); }
        @JavascriptInterface public String updateState() { return Updater.state(); }
        @JavascriptInterface public void installUpdate() {
            if (!getPackageManager().canRequestPackageInstalls()) {
                Updater.set("error", "Allow Last Page Lite to install apps, come back, and tap Install again.");
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                return;
            }
            Updater.install(MainActivity.this);
        }
        @JavascriptInterface public void openLink(String url) {
            if (url != null && url.startsWith("https://github.com/JoyfulAs/")) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        }
    }
}
