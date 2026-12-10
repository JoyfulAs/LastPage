package app.lastpage;

import static org.junit.Assert.*;
import java.io.InputStream;
import java.util.Scanner;
import org.junit.Test;

/** Uses a real answer saved from GitHub's releases API for this repository. */
public class ReleasesTest {
    private static String sample() throws Exception {
        try (InputStream in = ReleasesTest.class.getResourceAsStream("/releases.json");
             Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A")) { return s.next(); }
    }

    @Test public void olderBuildIsOfferedTheNewestRelease() throws Exception {
        Releases.Pick pick = Releases.pick(sample(), 3);
        assertNotNull(pick);
        assertEquals(4, pick.version);
        assertTrue(pick.apkUrl, pick.apkUrl.endsWith("/lite-4/LastPageLite.apk"));
        assertTrue(pick.digest.startsWith("sha256:"));
        assertTrue(pick.pageUrl.startsWith("https://github.com/JoyfulAs/LastPage/releases"));
    }

    @Test public void upToDateBuildGetsNothing() throws Exception {
        assertNull(Releases.pick(sample(), 4));
        assertNull(Releases.pick(sample(), 99));
    }

    @Test public void fullVersionReleasesAreIgnored() throws Exception {
        Releases.Pick pick = Releases.pick(sample(), 0);
        assertEquals("build-1 is the full version and must not count", 4, pick.version);
    }

    @Test public void emptyListGetsNothing() throws Exception {
        assertNull(Releases.pick("[]", 1));
    }

    @Test public void missingDigestIsAllowed() throws Exception {
        String json = "[{\"tag_name\":\"lite-9\",\"html_url\":\"https://github.com/x\",\"assets\":"
                + "[{\"name\":\"LastPageLite.apk\",\"digest\":null,\"browser_download_url\":\"https://github.com/a.apk\"}]}]";
        Releases.Pick pick = Releases.pick(json, 1);
        assertEquals(9, pick.version);
        assertEquals("", pick.digest);
    }

    @Test public void checksumMatchesKnownValue() throws Exception {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Releases.sha256Hex("abc".getBytes("UTF-8")));
    }
}
