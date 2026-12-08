package app.lastpage;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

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

    private class Bridge {
        @JavascriptInterface public String state() {
            return store.stateJson(GuardService.hasUsageAccess(MainActivity.this), Settings.canDrawOverlays(MainActivity.this));
        }
        @JavascriptInterface public void setLimit(int minutes) { store.setLimit(minutes); }
        @JavascriptInterface public void openUsage() { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
        @JavascriptInterface public void openOverlay() {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        }
        @JavascriptInterface public void openAppInfo() {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }
}
