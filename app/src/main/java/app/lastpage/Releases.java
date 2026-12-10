package app.lastpage;

import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Picks the newest "lite-N" release from GitHub's release list. Kept apart so it can be tested. */
final class Releases {
    static final class Pick {
        final int version;
        final String apkUrl, digest, pageUrl;
        Pick(int version, String apkUrl, String digest, String pageUrl) {
            this.version = version; this.apkUrl = apkUrl; this.digest = digest; this.pageUrl = pageUrl;
        }
    }

    /** The newest release that is newer than the installed build, or null if you are up to date. */
    static Pick pick(String json, long installed) throws JSONException {
        JSONArray releases = new JSONArray(json);
        Pick best = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject r = releases.getJSONObject(i);
            if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue;
            int version = Rules.liteVersion(r.optString("tag_name"));
            if (version <= installed || (best != null && version <= best.version)) continue;
            JSONArray assets = r.optJSONArray("assets");
            for (int j = 0; assets != null && j < assets.length(); j++) {
                JSONObject a = assets.getJSONObject(j);
                if (!"LastPageLite.apk".equals(a.optString("name"))) continue;
                best = new Pick(version, a.getString("browser_download_url"),
                        a.isNull("digest") ? "" : a.getString("digest"), r.optString("html_url"));
            }
        }
        return best;
    }

    static String sha256Hex(byte[] data) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(data)) hex.append(String.format("%02x", b));
        return hex.toString();
    }
}
