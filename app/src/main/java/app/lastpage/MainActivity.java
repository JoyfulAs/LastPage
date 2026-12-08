package app.lastpage;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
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
        web.evaluateJavascript("window.refresh && refresh()", null);
    }

    private boolean serviceOn() {
        String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName mine = new ComponentName(this, GuardService.class);
        for (String s : enabled.split(":")) if (mine.equals(ComponentName.unflattenFromString(s))) return true;
        return false;
    }

    private class Bridge {
        @JavascriptInterface public String state() { return store.stateJson(serviceOn()); }
        @JavascriptInterface public void setLimit(int minutes) { store.setLimit(minutes); }
        @JavascriptInterface public void openAccessibility() {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }
        @JavascriptInterface public void openAppInfo() {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
        @JavascriptInterface public void copyReport() {
            ClipboardManager clip = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            clip.setPrimaryClip(ClipData.newPlainText("Last Page screen report", store.reports()));
        }
    }
}
