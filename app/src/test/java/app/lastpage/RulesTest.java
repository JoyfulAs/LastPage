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

    @Test public void packages() {
        assertEquals(App.TIKTOK, appFor("com.ss.android.ugc.trill"));
        assertEquals(App.YOUTUBE, appFor("com.google.android.youtube"));
        assertNull(appFor("com.whatsapp"));
    }
}
