package app.lastpage;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class OverlayHandoffTest {
    @Test public void suppressesOnlyTheAppBeingLeftDuringHandoff() {
        OverlayHandoff handoff = new OverlayHandoff();
        handoff.begin("TIKTOK", 1000L, 3000L);
        assertTrue(handoff.shouldSuppress("TIKTOK", 1500L));
        assertFalse(handoff.shouldSuppress("INSTAGRAM", 1500L));
        assertFalse(handoff.shouldSuppress("TIKTOK", 1500L));
    }

    @Test public void stopsSuppressingAfterTheGracePeriod() {
        OverlayHandoff handoff = new OverlayHandoff();
        handoff.begin("TIKTOK", 1000L, 3000L);
        assertTrue(handoff.shouldSuppress("TIKTOK", 3999L));
        assertFalse(handoff.shouldSuppress("TIKTOK", 4000L));
    }

    @Test public void nullForegroundGapDoesNotEndTheHandoff() {
        OverlayHandoff handoff = new OverlayHandoff();
        handoff.begin("TIKTOK", 1000L, 3000L);
        assertTrue(handoff.shouldSuppress(null, 1500L));
        assertTrue(handoff.shouldSuppress("TIKTOK", 2000L));
        assertFalse(handoff.shouldSuppress("TIKTOK", 4000L));
    }

    @Test public void invalidHandoffDoesNotSuppressAnything() {
        OverlayHandoff handoff = new OverlayHandoff();
        handoff.begin(null, 1000L, 3000L);
        assertFalse(handoff.shouldSuppress("TIKTOK", 1500L));
        handoff.begin("TIKTOK", 1000L, 0L);
        assertFalse(handoff.shouldSuppress("TIKTOK", 1500L));
    }
}
