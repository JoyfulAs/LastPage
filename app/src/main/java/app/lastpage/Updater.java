package app.lastpage;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Looks for a newer release on GitHub, downloads it, checks it, and hands it to Android to install.
 * Messages are sent as keys so the screen can show them in the chosen language.
 */
final class Updater {
    private static final String API = "https://api.github.com/repos/JoyfulAs/LastPage/releases?per_page=100";
    private static final Object STATE_LOCK = new Object();
    private static volatile JSONObject state = make("idle", "", "", -1, "", "");
    private static volatile Releases.Pick found;
    /** True while the user is in Android's settings turning on "install unknown apps" for this app. */
    static volatile boolean waitingForPermission;

    static String state() {
        synchronized (STATE_LOCK) { return state.toString(); }
    }

    private static JSONObject make(String phase, String key, String arg, int version, String link, String displayVersion) {
        JSONObject o = new JSONObject();
        try { o.put("phase", phase).put("key", key).put("arg", arg).put("version", version).put("link", link).put("displayVersion", displayVersion); }
        catch (JSONException e) { throw new IllegalStateException(e); }
        return o;
    }

    /** Changes the message but keeps the update that was found, so Install stays available after a problem. */
    static void set(String phase, String key, String arg) {
        synchronized (STATE_LOCK) { setLocked(phase, key, arg); }
    }

    private static void setLocked(String phase, String key, String arg) {
        Releases.Pick p = found;
        state = make(phase, key, arg, p == null ? -1 : p.version, p == null ? "" : p.pageUrl, p == null ? "" : p.displayVersion);
    }

    private static boolean busyLocked() {
        String phase = state.optString("phase");
        return phase.equals("checking") || phase.equals("downloading");
    }

    private static String packageVersionName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "unknown"; }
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
        Context c = context.getApplicationContext();
        synchronized (STATE_LOCK) {
            if (busyLocked()) return;
            found = null;
            waitingForPermission = false;
            setLocked("checking", "checking", "");
        }
        new Thread(() -> {
            HttpURLConnection h = null;
            try {
                h = open(API);
                int code = h.getResponseCode();
                if (code == 404) { set("error", "private", ""); return; }
                if (code != 200) { set("error", "http", String.valueOf(code)); return; }
                long declared = h.getContentLengthLong();
                if (declared > 2L * 1024 * 1024) throw new java.io.IOException("Release listing too large");
                StringBuilder body = new StringBuilder();
                int received = 0;
                try (InputStream in = h.getInputStream()) {
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) > 0; ) {
                        received += n;
                        if (received > 2 * 1024 * 1024) throw new java.io.IOException("Release listing too large");
                        body.append(new String(buf, 0, n, "UTF-8"));
                    }
                }
                long current = currentCode(c);
                Releases.Pick pick = Releases.pick(body.toString(), current, c.getPackageName().endsWith(".guardfix"));
                if (pick == null) { set("none", "none", "v" + packageVersionName(c)); return; }
                synchronized (STATE_LOCK) {
                    found = pick;
                    setLocked("found", "", "");
                }
            } catch (Exception e) {
                set("error", "nonet", "");
            } finally {
                if (h != null) h.disconnect();
            }
        }).start();
    }

    /** Needs "install unknown apps" to be allowed. The screen checks that first. */
    static void install(Context context) {
        Context c = context.getApplicationContext();
        final Releases.Pick pick;
        synchronized (STATE_LOCK) {
            if (busyLocked()) return;
            pick = found;
            if (pick == null) return;
            if (!Releases.validSha256(pick.digest)) {
                setLocked("error", "checksum", "");
                return;
            }
            waitingForPermission = false;
            setLocked("downloading", "downloading", "");
        }
        new Thread(() -> {
            File file = new File(c.getCacheDir(), "update.apk");
            try {
                HttpURLConnection h = open(pick.apkUrl);
                h.setInstanceFollowRedirects(true);
                int response = h.getResponseCode();
                if (response != HttpURLConnection.HTTP_OK) throw new java.io.IOException("HTTP " + response);
                long declared = h.getContentLengthLong();
                if (declared == 0 || declared > 200L * 1024 * 1024) throw new java.io.IOException("Invalid APK size");
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                long received = 0;
                try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(file)) {
                    byte[] buf = new byte[16384];
                    for (int n; (n = in.read(buf)) > 0; ) {
                        received += n;
                        if (received > 200L * 1024 * 1024) throw new java.io.IOException("APK too large");
                        out.write(buf, 0, n); sha.update(buf, 0, n);
                    }
                } finally {
                    h.disconnect();
                }
                if (received == 0 || (declared > 0 && received != declared)) throw new java.io.IOException("Incomplete APK download");
                StringBuilder hex = new StringBuilder();
                for (byte b : sha.digest()) hex.append(String.format("%02x", b));
                if (!hex.toString().equalsIgnoreCase(pick.digest.substring(7))) {
                    set("error", "checksum", "");
                    return;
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
                    PendingIntent pending = PendingIntent.getBroadcast(c, id, new Intent(c, InstallReceiver.class),
                            PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                    session.commit(pending.getIntentSender());
                }
                set("installing", "confirm", "");
            } catch (Exception e) {
                set("error", "installfail", e.getClass().getSimpleName());
            } finally {
                file.delete();
            }
        }).start();
    }
}
