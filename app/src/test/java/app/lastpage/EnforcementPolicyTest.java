package app.lastpage;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class EnforcementPolicyTest {
    @Test public void socialAppsTryMessagesBeforeHome() {
        assertEquals(EnforcementPolicy.Action.OPEN_MESSAGES,
                EnforcementPolicy.next(Rules.App.TIKTOK, false, 0, 1000));
        assertEquals(EnforcementPolicy.Action.OPEN_MESSAGES,
                EnforcementPolicy.next(Rules.App.INSTAGRAM, false, 0, 1000));
    }

    @Test public void waitsBrieflyForInboxThenFallsBackHome() {
        assertEquals(EnforcementPolicy.Action.WAIT,
                EnforcementPolicy.next(Rules.App.INSTAGRAM, true, 2000, 1999));
        assertEquals(EnforcementPolicy.Action.HOME,
                EnforcementPolicy.next(Rules.App.INSTAGRAM, true, 2000, 2000));
    }

    @Test public void youtubeShortsGoHomeImmediately() {
        assertEquals(EnforcementPolicy.Action.HOME,
                EnforcementPolicy.next(Rules.App.YOUTUBE, false, 0, 1000));
    }
}
