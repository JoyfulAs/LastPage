package app.lastpage;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.Base64;
import android.util.Log;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private Store store;
    private volatile String cachedAppIconDataUri;

    private void launchIntent(Intent intent) {
        if (intent == null) return;
        runOnUiThread(() -> {
            try {
                startActivity(intent);
            } catch (ActivityNotFoundException | SecurityException e) {
                Log.w("LastPage", "Unable to launch intent: " + intent.getAction(), e);
            }
        });
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(this);
        web = new WebView(this);
        web.setBackgroundColor(0xFF101214);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(true); // required only for the bundled android_asset page and its font
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setBlockNetworkLoads(true); // networking is handled by the native, checksum-verified updater
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setSafeBrowsingEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !isBundledDocument(request.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !isBundledDocument(Uri.parse(url));
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
    }

    private static boolean isBundledDocument(Uri uri) {
        return uri != null
                && "file".equalsIgnoreCase(uri.getScheme())
                && uri.getAuthority() == null
                && "/android_asset/index.html".equals(uri.getPath())
                && uri.getQuery() == null;
    }

    @Override protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        GuardService.startIfAllowed(this);
        GuardService.setMainActivityVisible(this, true);
        // Back from the "install unknown apps" screen: carry on with the update by itself.
        if (Updater.waitingForPermission && getPackageManager().canRequestPackageInstalls()) Updater.install(this);
        web.evaluateJavascript("window.refresh && refresh()", null);
    }

    @Override protected void onPause() {
        GuardService.setMainActivityVisible(this, false);
        if (web != null) web.onPause();
        super.onPause();
    }

    private class Bridge {
        @JavascriptInterface public synchronized String appIconDataUri() {
            if (cachedAppIconDataUri != null) return cachedAppIconDataUri;
            Bitmap bitmap = null;
            try {
                Drawable icon = getPackageManager().getApplicationIcon(getPackageName());
                int size = 96;
                bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(bitmap);
                icon.setBounds(0, 0, size, size);
                icon.draw(canvas);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    cachedAppIconDataUri = "";
                    return cachedAppIconDataUri;
                }
                cachedAppIconDataUri = "data:image/png;base64,"
                        + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                return cachedAppIconDataUri;
            } catch (Exception ignored) {
                cachedAppIconDataUri = "";
                return cachedAppIconDataUri;
            } finally {
                if (bitmap != null) bitmap.recycle();
            }
        }
        @JavascriptInterface public String state() {
            try {
                JSONObject o = new JSONObject(store.stateJson(GuardService.hasUsageAccess(MainActivity.this),
                        Settings.canDrawOverlays(MainActivity.this)));
                o.put("guardAgeMs", GuardService.heartbeatAgeMs(MainActivity.this));
                o.put("versionName", getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
                o.put("versionCode", Updater.currentCode(MainActivity.this));
                return o.toString();
            } catch (Exception e) { throw new IllegalStateException(e); }
        }
        @JavascriptInterface public void setLimit(int minutes) { store.setLimit(minutes); }
        @JavascriptInterface public void markTutorialSeen() { store.markTutorialSeen(); }
        @JavascriptInterface public void setAppLimit(String id, int minutes) { store.setAppLimit(id, minutes); }
        @JavascriptInterface public void restartGuard() { GuardService.startIfAllowed(MainActivity.this); }
        @JavascriptInterface public void extend() { store.extend(null); }
        @JavascriptInterface public void setLang(String lang) { store.setLang(lang); }
        @JavascriptInterface public void setSets(int n) { store.setSets(n); }
        @JavascriptInterface public void setBedtime(boolean on, String start, String end) { store.setBedtime(on, start, end); }
        @JavascriptInterface public void startBreak(int hours) { store.startBreak(hours); }
        @JavascriptInterface public void setNote(String text) { store.setNote(text); }
        @JavascriptInterface public void setAskWhy(boolean on) { store.setAskWhy(on); }
        @JavascriptInterface public String exportBackup() { return store.exportJson(); }
        @JavascriptInterface public String importBackup(String json) { return store.importJson(json); }
        @JavascriptInterface public void copy(String text) {
            ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                    .setPrimaryClip(android.content.ClipData.newPlainText("Last Page backup", text));
        }
        @JavascriptInterface public void share(String text) {
            launchIntent(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, text), null));
        }
        @JavascriptInterface public void askNotifications() {
            if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED)
                runOnUiThread(() -> requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7));
        }
        @JavascriptInterface public void setFirstCap(int n) { store.setFirstCap(n); }
        @JavascriptInterface public void addQuest(String text, int dayOffset, String time) { store.addQuest(text, dayOffset, time); LastPageWidget.refresh(MainActivity.this); }
        @JavascriptInterface public void doneQuest(String id, boolean done) { try { store.setQuestDone(Long.parseLong(id), done); LastPageWidget.refresh(MainActivity.this); } catch (NumberFormatException e) { /* ignore */ } }
        @JavascriptInterface public void moveQuestToTomorrow(String id) { try { if (store.moveQuestToTomorrow(Long.parseLong(id))) LastPageWidget.refresh(MainActivity.this); } catch (NumberFormatException e) { /* ignore */ } }
        @JavascriptInterface public void removeQuest(String id) { try { store.removeQuest(Long.parseLong(id)); LastPageWidget.refresh(MainActivity.this); } catch (NumberFormatException e) { /* ignore */ } }
        @JavascriptInterface public void startSet() { store.startNextSet(); }
        @JavascriptInterface public void lock(String pkg, String label) { store.lock(pkg, label); }
        @JavascriptInterface public void unlock(String label) { store.unlockLabel(label); }
        @JavascriptInterface public String installedApps() {
            try {
                PackageManager pm = getPackageManager();
                Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                Set<String> seen = new HashSet<>();
                List<String[]> apps = new ArrayList<>();
                for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
                    String pkg = ri.activityInfo.packageName;
                    if (!pkg.equals(getPackageName()) && seen.add(pkg)) apps.add(new String[]{pkg, ri.loadLabel(pm).toString()});
                }
                Collections.sort(apps, (a, b) -> a[1].compareToIgnoreCase(b[1]));
                JSONArray out = new JSONArray();
                for (String[] a : apps) out.put(new JSONObject().put("pkg", a[0]).put("label", a[1]));
                return out.toString();
            } catch (Exception e) { return "[]"; }
        }
        @JavascriptInterface public void openUsage() { launchIntent(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
        @JavascriptInterface public void openOverlay() {
            launchIntent(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        }
        @JavascriptInterface public void openAppInfo() {
            launchIntent(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
        @JavascriptInterface public void checkUpdate() { Updater.check(MainActivity.this); }
        @JavascriptInterface public String updateState() { return Updater.state(); }
        @JavascriptInterface public void installUpdate() {
            if (!getPackageManager().canRequestPackageInstalls()) {
                Updater.waitingForPermission = true;
                Updater.set("needperm", "allow", "");
                launchIntent(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                return;
            }
            Updater.install(MainActivity.this);
        }
        @JavascriptInterface public void openLink(String url) {
            if (url == null) return;
            Uri uri = Uri.parse(url);
            String path = uri.getPath();
            if ("https".equalsIgnoreCase(uri.getScheme())
                    && "github.com".equalsIgnoreCase(uri.getHost())
                    && uri.getUserInfo() == null && uri.getPort() == -1
                    && path != null && path.startsWith("/JoyfulAs/LastPage/")) {
                launchIntent(new Intent(Intent.ACTION_VIEW, uri));
            }
        }
    }
}
