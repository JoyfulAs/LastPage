package app.lastpage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import java.util.Collections;
import org.junit.Test;

public class ForegroundTrackerTest {
    @Test public void matchingBackgroundTransitionClearsForegroundPackage() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept("com.example.locked", "MainActivity", 100L, true, false);
        assertEquals("com.example.locked", tracker.packageName());
        tracker.accept("com.example.locked", "MainActivity", 250L, false, true);
        assertNull(tracker.packageName());
    }

    @Test public void delayedBackgroundFromPreviousPackageDoesNotClearNewForegroundApp() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept("com.example.locked", "MainActivity", 100L, true, false);
        tracker.accept("com.android.launcher", "HomeActivity", 200L, true, false);
        tracker.accept("com.example.locked", "MainActivity", 220L, false, true);
        assertEquals("com.android.launcher", tracker.packageName());
    }

    @Test public void stoppedOldActivityDoesNotClearNewActivityInSamePackage() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept("com.example.app", "FirstActivity", 100L, true, false);
        tracker.accept("com.example.app", "SecondActivity", 200L, true, false);
        tracker.accept("com.example.app", "FirstActivity", 220L, false, true);
        assertEquals("com.example.app", tracker.packageName());
    }

    @Test public void outOfOrderOldResumeCannotRestoreAStalePackage() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept("com.android.launcher", "HomeActivity", 300L, true, false);
        tracker.accept("com.example.locked", "OldActivity", 150L, true, false);
        assertEquals("com.android.launcher", tracker.packageName());
    }

    @Test public void unknownAndUnrelatedEventsDoNotSetForegroundPackage() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept(null, null, 100L, true, false);
        tracker.accept("com.example.app", "MainActivity", 110L, false, true);
        assertNull(tracker.packageName());
    }

    @Test public void clockRollbackCanBeFollowedByFreshForegroundEvents() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept("com.example.before", "OldActivity", 10_000L, true, false);
        tracker.resetEventTimestamp();
        tracker.accept("com.example.after", "NewActivity", 1_000L, true, false);
        assertEquals("com.example.after", tracker.packageName());
    }

    @Test public void screenOffClearPreventsAnOldAppFromBeingRestoredAfterIdle() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept("com.example.locked", "MainActivity", 100L, true, false);
        tracker.clear();
        assertNull(tracker.packageName());
    }

    @Test public void pausedLockedActivityRemainsGuardedInSplitScreenUntilInvisible() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept("com.example.locked", "MainActivity", 100L, true, false, false, false);
        tracker.accept("com.example.other", "OtherActivity", 200L, true, false, false, false);
        tracker.accept("com.example.locked", "MainActivity", 250L, false, true, false, false);
        assertEquals("com.example.locked",
                tracker.lockedPackage(Collections.singleton("com.example.locked")));
        tracker.accept("com.example.locked", "MainActivity", 300L, false, false, true, false);
        assertNull(tracker.lockedPackage(Collections.singleton("com.example.locked")));
    }

    @Test public void stoppingOneActivityDoesNotHideAnotherVisibleActivityInSamePackage() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept("com.example.locked", "FirstActivity", 100L, true, false, false, false);
        tracker.accept("com.example.locked", "SecondActivity", 200L, true, false, false, false);
        tracker.accept("com.example.locked", "FirstActivity", 220L, false, false, true, false);
        assertEquals("com.example.locked",
                tracker.lockedPackage(Collections.singleton("com.example.locked")));
        tracker.accept("com.example.locked", "SecondActivity", 250L, false, false, true, false);
        assertNull(tracker.lockedPackage(Collections.singleton("com.example.locked")));
    }

    @Test public void nonLockedForegroundDoesNotMaskVisibleLockedPackage() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept("com.example.locked", "MainActivity", 100L, true, false, false, false);
        tracker.accept("com.android.launcher", "HomeActivity", 200L, true, false, false, false);
        assertEquals("com.example.locked",
                tracker.lockedPackage(Collections.singleton("com.example.locked")));
    }
}
