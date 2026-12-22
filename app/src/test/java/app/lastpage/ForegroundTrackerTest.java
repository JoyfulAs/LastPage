package app.lastpage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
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

    @Test public void screenOffClearPreventsAnOldAppFromBeingRestoredAfterIdle() {
        ForegroundTracker tracker = new ForegroundTracker();
        tracker.accept("com.example.locked", "MainActivity", 100L, true, false);
        tracker.clear();
        assertNull(tracker.packageName());
    }
}
