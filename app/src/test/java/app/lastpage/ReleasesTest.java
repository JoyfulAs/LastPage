package app.lastpage;

import static org.junit.Assert.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class ReleasesTest {
    private JSONObject release(String tag, String assetName, String ignoredUrl) throws Exception {
        String url = "https://github.com/JoyfulAs/LastPage/releases/download/" + tag + "/" + assetName;
        JSONObject asset = new JSONObject().put("name", assetName)
                .put("browser_download_url", url).put("digest", "sha256:" + "a".repeat(64));
        return new JSONObject().put("tag_name", tag).put("draft", false).put("prerelease", false)
                .put("html_url", "https://github.com/JoyfulAs/LastPage/releases/tag/" + tag)
                .put("assets", new JSONArray().put(asset));
    }

    @Test public void guardFixChoosesHighestCompatibleVersionAndDisplaysV032() throws Exception {
        JSONArray releases = new JSONArray()
                .put(release("guardfix-35", "LastPageLite-v0.35-GuardFix.apk", "https://example.test/35.apk"))
                .put(release("guardfix-39", "LastPageLite-v0.32-GuardFix.apk", "https://example.test/32.apk"))
                .put(release("guardfix-36", "LastPageLite-v0.36-GuardFix.apk", "https://example.test/36.apk"));
        Releases.Pick pick = Releases.pick(releases.toString(), 38, true);
        assertNotNull(pick);
        assertEquals(39, pick.version);
        assertEquals("v0.32", pick.displayVersion);
        assertEquals("https://github.com/JoyfulAs/LastPage/releases/download/guardfix-39/LastPageLite-v0.32-GuardFix.apk", pick.apkUrl);
    }

    @Test public void guardFixDoesNotOfferLiteOrTestTrackPackages() throws Exception {
        JSONArray releases = new JSONArray()
                .put(release("lite-99", "LastPageLite.apk", "https://example.test/lite.apk"))
                .put(release("test-100", "LastPageLite-Test.apk", "https://example.test/test.apk"));
        assertNull(Releases.pick(releases.toString(), 35, true));
    }

    @Test public void guardFixRequiresItsMatchingVersionedAsset() throws Exception {
        JSONArray releases = new JSONArray()
                .put(release("guardfix-38", "LastPageLite.apk", "https://example.test/wrong-package.apk"));
        assertNull(Releases.pick(releases.toString(), 35, true));
    }

    @Test public void liteTrackStillUsesItsOwnNewestRelease() throws Exception {
        JSONArray releases = new JSONArray()
                .put(release("guardfix-38", "LastPageLite-v0.32-GuardFix.apk", "https://example.test/guard.apk"))
                .put(release("lite-32", "LastPageLite.apk", "https://example.test/32.apk"))
                .put(release("lite-34", "LastPageLite.apk", "https://example.test/34.apk"));
        Releases.Pick pick = Releases.pick(releases.toString(), 32, false);
        assertNotNull(pick);
        assertEquals(34, pick.version);
        assertEquals("https://github.com/JoyfulAs/LastPage/releases/download/lite-34/LastPageLite.apk", pick.apkUrl);
    }

    @Test public void refusesAnUpdateWithoutASha256Digest() throws Exception {
        JSONObject release = release("guardfix-40", "LastPageLite-v0.40-GuardFix.apk", "");
        release.getJSONArray("assets").getJSONObject(0).put("digest", "");
        assertNull(Releases.pick(new JSONArray().put(release).toString(), 39, true));
    }

    @Test public void refusesAnAssetOutsideTheExactRepositoryDownloadPath() throws Exception {
        JSONObject release = release("guardfix-40", "LastPageLite-v0.40-GuardFix.apk", "");
        release.getJSONArray("assets").getJSONObject(0)
                .put("browser_download_url", "https://github.com.evil/JoyfulAs/LastPage/releases/download/guardfix-40/LastPageLite-v0.40-GuardFix.apk");
        assertNull(Releases.pick(new JSONArray().put(release).toString(), 39, true));
    }

    @Test public void requiresAFullSha256Digest() {
        assertTrue(Releases.validSha256("sha256:" + "a".repeat(64)));
        assertFalse(Releases.validSha256("sha256:abc"));
        assertFalse(Releases.validSha256(null));
    }

    @Test public void skipsDraftsAndPrereleases() throws Exception {
        JSONObject draft = release("guardfix-40", "LastPageLite-v0.40-GuardFix.apk", "https://example.test/draft.apk");
        draft.put("draft", true);
        JSONObject prerelease = release("guardfix-39", "LastPageLite-v0.39-GuardFix.apk", "https://example.test/pre.apk");
        prerelease.put("prerelease", true);
        JSONArray releases = new JSONArray().put(draft).put(prerelease)
                .put(release("guardfix-36", "LastPageLite-v0.36-GuardFix.apk", "https://example.test/36.apk"));
        assertEquals(36, Releases.pick(releases.toString(), 35, true).version);
    }
}
