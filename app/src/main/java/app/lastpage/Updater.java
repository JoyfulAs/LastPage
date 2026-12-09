package app.lastpage;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.app.PendingIntent;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Looks for a newer release on GitHub, downloads it, checks it, and hands it to Android to install. */
final class Updater {
    private static final String API = "https://api.github.com/repos/JoyfulAs/LastPage/releases?per_page=20";
    private static volatile JSONObject state = make("idle", "", -1, "");
    private static String apkUrl = "", digest = "";

    static String state() { return state.toString(); }

    private static JSONObject make(String phase, String message, int version, String link) {
        JSONObject o = new JSONObject();
        try { o.put("phase", phase).put("message", message).put("version", version).put("link", link); }
        catch (JSONException e) { throw new IllegalStateException(e); }
        return o;
    }

    static void set(String phase, String message) { state = make(phase, message, -1, ""); }

    private static boolean busy() {
        String p = state.optString("phase");
        return p.equals("checking") || p.equals("downloading");
    }

    static long currentCode(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode(); }
        catch (Exception e) { return 0; }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15_000);
        h.setReadTimeout(30_000);
        h.setRequestProperty("Accept", "application/vnd.github+json");
        h.setRequestProperty("User-Agent", "LastPageLite");
        return h;
    }

    static void check(Context context) {
        if (busy()) return;
        Context c = context.getApplicationContext();
        set("checking", "Checking GitHub...");
        new Thread(() -> {
            try {
                HttpURLConnection h = open(API);
                int code = h.getResponseCode();
                if (code == 404) { set("error", "I cannot see the GitHub repository. It has to be public for update checks."); return; }
                if (code != 200) { set("error", "GitHub answered " + code + ". Try again later."); return; }
                StringBuilder body = new StringBuilder();
                try (InputStream in = h.getInputStream()) {
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) > 0; ) body.append(new String(buf, 0, n, "UTF-8"));
                }
                JSONArray releases = new JSONArray(body.toString());
                int best = -1;
                JSONObject bestRelease = null, bestAsset = null;
                for (int i = 0; i < releases.length(); i++) {
                    JSONObject r = releases.getJSONObject(i);
                    if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue;
                    int v = Rules.liteVersion(r.optString("tag_name"));
                    if (v <= best) continue;
                    JSONArray assets = r.optJSONArray("assets");
                    for (int j = 0; assets != null && j < assets.length(); j++) {
                        JSONObject a = assets.getJSONObject(j);
                        if ("LastPageLite.apk".equals(a.optString("name"))) { best = v; bestRelease = r; bestAsset = a; }
                    }
                }
                long current = currentCode(c);
                if (bestAsset == null || best <= current) {
                    set("none", "You have the latest version (" + String.format("v0.%02d", current) + ").");
                    return;
                }
                apkUrl = bestAsset.getString("browser_download_url");
                digest = bestAsset.optString("digest", "");
                state = make("found", "", best, bestRelease.optString("html_url"));
            } catch (Exception e) {
                set("error", "Could not reach GitHub. Check your internet and try again.");
            }
        }).start();
    }

    static void install(Context context) {
        if (busy() || apkUrl.isEmpty()) return;
        Context c = context.getApplicationContext();
        set("downloading", "Downloading the update...");
        new Thread(() -> {
            File file = new File(c.getCacheDir(), "update.apk");
            try {
                HttpURLConnection h = open(apkUrl);
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(file)) {
                    byte[] buf = new byte[16384];
                    for (int n; (n = in.read(buf)) > 0; ) { out.write(buf, 0, n); sha.update(buf, 0, n); }
                }
                if (digest.startsWith("sha256:")) {
                    StringBuilder hex = new StringBuilder();
                    for (byte b : sha.digest()) hex.append(String.format("%02x", b));
                    if (!hex.toString().equalsIgnoreCase(digest.substring(7))) {
                        set("error", "The download did not match GitHub's checksum, so I did not install it.");
                        return;
                    }
                }
                PackageInstaller installer = c.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(c.getPackageName());
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                int id = installer.createSession(params);
                try (PackageInstaller.Session session = installer.openSession(id)) {
                    try (OutputStream out = session.openWrite("update.apk", 0, file.length());
                         InputStream in = new FileInputStream(file)) {
                        byte[] buf = new byte[16384];
                        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                        session.fsync(out);
                    }
                    Intent result = new Intent(c, InstallReceiver.class);
                    PendingIntent pending = PendingIntent.getBroadcast(c, id, result,
                            PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                    session.commit(pending.getIntentSender());
                }
                set("installing", "Confirm the install when Android asks.");
            } catch (Exception e) {
                set("error", "The update could not be installed: " + e.getClass().getSimpleName());
            } finally {
                file.delete();
            }
        }).start();
    }
}
