package app.lastpage;

import static app.lastpage.Rules.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class RulesTest {
    @Test public void limit() {
        assertFalse(limitReached(59_999, 1));
        assertTrue(limitReached(60_000, 1));
        assertFalse("no limit chosen yet", limitReached(60_000, 0));
    }

    @Test public void extraMinutesMoveTheLimit() {
        assertTrue(limitReached(60 * 60_000L, 60, 0));
        assertFalse(limitReached(60 * 60_000L, 60, 5));
        assertTrue(limitReached(65 * 60_000L, 60, 5));
        assertFalse("no limit chosen yet", limitReached(10 * 60_000L, 0, 5));
    }

    @Test public void extensionAlwaysLeavesFiveMinutes() {
        assertEquals(5, bonusAfterExtension(0, 60 * 60_000L, 60));
        assertEquals(10, bonusAfterExtension(5, 65 * 60_000L, 60));
        assertEquals(7, bonusAfterExtension(0, 61 * 60_000L + 1_000, 60));
        assertEquals("pressed early", 5, bonusAfterExtension(0, 10 * 60_000L, 60));
        int bonus = bonusAfterExtension(0, 61 * 60_000L + 1_000, 60);
        assertFalse(limitReached(61 * 60_000L + 1_000, 60, bonus));
    }

    @Test public void packages() {
        assertEquals(App.TIKTOK, appFor("com.ss.android.ugc.trill"));
        assertEquals(App.YOUTUBE, appFor("com.google.android.youtube"));
        assertNull(appFor("com.whatsapp"));
    }

    @Test public void releaseTags() {
        assertEquals(12, liteVersion("lite-12"));
        assertEquals(-1, liteVersion("build-3"));
        assertEquals(-1, liteVersion("lite-x"));
        assertEquals(-1, liteVersion(null));
    }
}
