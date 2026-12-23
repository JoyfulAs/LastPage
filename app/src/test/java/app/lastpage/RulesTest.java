package app.lastpage;

import static app.lastpage.Rules.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class RulesTest {
    private static final long MIN = 60_000L;

    @Test public void firstRunTutorialDoesNotInterruptExistingInstallations() {
        assertTrue(shouldShowTutorial(false, 0));
        assertFalse(shouldShowTutorial(true, 0));
        assertFalse(shouldShowTutorial(false, 30));
        assertFalse(shouldShowTutorial(true, 180));
    }

    @Test public void dailyLimitCannotExceedThreeHours() {
        assertTrue(validDailyLimit(1));
        assertTrue(validDailyLimit(180));
        assertFalse(validDailyLimit(0));
        assertFalse(validDailyLimit(181));
        assertFalse(validDailyLimit(1440));
        assertEquals(0, clampDailyLimit(-1));
        assertEquals(180, clampDailyLimit(180));
        assertEquals(180, clampDailyLimit(1440));
    }

    @Test public void noLimitChosenBlocksNothing() {
        assertFalse(limitReached(10 * MIN, 0, 1, 1, 5));
    }

    @Test public void oneSetBehavesLikeAPlainLimit() {
        assertFalse(limitReached(60 * MIN - 1, 60, 1, 1, 0));
        assertTrue(limitReached(60 * MIN, 60, 1, 1, 0));
        assertFalse(limitReached(60 * MIN, 60, 1, 1, 5));
        assertTrue(limitReached(65 * MIN, 60, 1, 1, 5));
    }

    @Test public void splitLimitOpensOneSetAtATime() {
        assertEquals(30 * MIN, baseMillis(60, 2, 1));
        assertEquals(60 * MIN, baseMillis(60, 2, 2));
        assertEquals("unlocked cannot exceed sets", 60 * MIN, baseMillis(60, 2, 5));
        assertFalse(limitReached(30 * MIN - 1, 60, 2, 1, 0));
        assertTrue("first set used up", limitReached(30 * MIN, 60, 2, 1, 0));
        assertFalse("second set started", limitReached(30 * MIN, 60, 2, 2, 0));
        assertTrue("all sets used", limitReached(60 * MIN, 60, 2, 2, 0));
    }

    @Test public void allSetsAlwaysAddUpToTheWholeLimit() {
        for (int limit : new int[]{1, 7, 45, 61, 100, 1440})
            for (int sets = 1; sets <= 12; sets++)
                assertEquals(limit * MIN, baseMillis(limit, sets, sets));
        assertEquals(61 * MIN / 3, baseMillis(61, 3, 1));
    }

    @Test public void extensionAlwaysLeavesFiveMinutes() {
        assertEquals(5, bonusAfterExtension(0, 3600_000L, 3600_000L));
        assertEquals(10, bonusAfterExtension(5, 65 * MIN, 60 * MIN));
        assertEquals(7, bonusAfterExtension(0, 61 * MIN + 1_000, 60 * MIN));
        assertEquals("pressed early", 5, bonusAfterExtension(0, 10 * MIN, 60 * MIN));
        long used = 61 * MIN + 1_000;
        int bonus = bonusAfterExtension(0, used, 60 * MIN);
        assertFalse(limitReached(used, 60, 1, 1, bonus));
        long base = baseMillis(60, 2, 1);
        int b2 = bonusAfterExtension(0, base, base);
        assertFalse("extra time works inside a set", limitReached(base, 60, 2, 1, b2));
    }

    @Test public void appIds() {
        assertEquals("TIKTOK", idFor("com.ss.android.ugc.trill"));
        assertEquals("YOUTUBE", idFor("com.google.android.youtube"));
        assertEquals("com.whatsapp", idFor("com.whatsapp"));
    }

    @Test public void freshAccessibilityForegroundWinsOverStaleUsageStats() {
        long now = 50_000L;
        assertEquals("com.zhiliaoapp.musically", preferAccessibilityForeground(
                "com.zhiliaoapp.musically", now, 1_000_000L, 1_000_000L, now - 5_000L,
                "com.android.launcher"));
    }

    @Test public void newerUsageEventWinsOverOlderAccessibilitySample() {
        assertEquals("com.android.launcher", preferAccessibilityForeground(
                "com.zhiliaoapp.musically", 40_000L, 1_000_000L, 1_000_000L, 40_001L,
                "com.android.launcher"));
    }

    @Test public void accessibilitySampleFromPreviousBootIsIgnored() {
        assertEquals("com.android.launcher", preferAccessibilityForeground(
                "com.zhiliaoapp.musically", 40_000L, 900_000L, 1_000_000L, 0,
                "com.android.launcher"));
    }

    @Test public void missingAccessibilitySampleUsesUsageStatsFallback() {
        assertEquals("com.android.launcher", preferAccessibilityForeground(
                null, 0, 1_000_000L, 1_000_000L, 40_001L, "com.android.launcher"));
    }

    @Test public void releaseTags() {
        assertEquals(12, liteVersion("lite-12"));
        assertEquals(-1, liteVersion("build-3"));
        assertEquals(-1, liteVersion("lite-x"));
        assertEquals(-1, liteVersion(null));
    }

    @Test public void mainAppsAreFixed() {
        assertTrue(isMain("TIKTOK"));
        assertTrue(isMain("INSTAGRAM"));
        assertTrue(isMain("YOUTUBE"));
        assertFalse(isMain("com.whatsapp"));
    }

    @Test public void firstOpeningCapStaysUnder15Percent() {
        assertEquals(8, maxFirstCapMinutes(60));
        assertEquals(14, maxFirstCapMinutes(100));
        assertEquals(2, maxFirstCapMinutes(20));
        assertEquals(0, maxFirstCapMinutes(6));
        assertEquals(0, maxFirstCapMinutes(0));
        for (int limit = 1; limit <= 1440; limit++) {
            int max = maxFirstCapMinutes(limit);
            assertTrue("strictly under 15% for " + limit, max * 100 < limit * 15);
            assertTrue("largest such number for " + limit, (max + 1) * 100 >= limit * 15);
        }
    }

    @Test public void firstSessionCapStopsAfterTheFirstConfirmedExit() {
        long cap = 4 * MIN;
        assertTrue(shouldEnforceFirstSessionCap("TIKTOK", false, cap, 4));
        assertTrue(shouldEnforceFirstSessionCap("INSTAGRAM", false, cap, 4));
        assertFalse("once exited, later openings are not capped again today",
                shouldEnforceFirstSessionCap("TIKTOK", true, cap, 4));
        assertFalse("the rule does not affect other apps",
                shouldEnforceFirstSessionCap("com.whatsapp", false, cap, 4));
        assertFalse("a disabled cap never blocks",
                shouldEnforceFirstSessionCap("YOUTUBE", false, cap, 0));
    }

    @Test public void firstSessionCompletesOnlyAfterActualUsageAndExit() {
        assertFalse(shouldCompleteFirstSessionOnExit(0));
        assertTrue(shouldCompleteFirstSessionOnExit(1));
        assertTrue(shouldCompleteFirstSessionOnExit(4 * MIN));
    }

    @Test public void firstOpeningCapIsClamped() {
        assertEquals(8, effectiveFirstCap(30, 60));
        assertEquals(5, effectiveFirstCap(5, 60));
        assertEquals(0, effectiveFirstCap(-3, 60));
        assertEquals("shrinks with a smaller daily limit", 2, effectiveFirstCap(8, 20));
        assertFalse(firstCapReached(10 * MIN, 0));
        assertFalse(firstCapReached(4 * MIN, 5));
        assertTrue(firstCapReached(5 * MIN, 5));
    }

    @Test public void questDatesCanBeScheduledThirtyDaysAhead() {
        assertTrue(validQuestOffset(0));
        assertTrue(validQuestOffset(1));
        assertTrue(validQuestOffset(30));
        assertFalse(validQuestOffset(-1));
        assertFalse(validQuestOffset(31));
    }

    @Test public void questsExpire() {
        long day = 1_000 * DAY_MS, now = day + 3 * DAY_MS;
        assertFalse("unfinished, 3 days old", questExpired(false, 0, day, now));
        assertFalse("unfinished, just under 6 days", questExpired(false, 0, day, day + 6 * DAY_MS - 1));
        assertTrue("unfinished, 6 days old", questExpired(false, 0, day, day + 6 * DAY_MS));
        assertFalse("finished a moment ago", questExpired(true, now - 1000, day, now));
        assertFalse("finished 23h ago", questExpired(true, now - 23 * 3600_000L, day, now));
        assertTrue("finished a day ago", questExpired(true, now - DAY_MS, day, now));
    }

    @Test public void changingSetsNeverOpensMoreTime() {
        for (int oldSets = 1; oldSets <= 12; oldSets++)
            for (int u = 1; u <= oldSets; u++)
                for (int n = 2; n <= 12; n++) {
                    long before = baseMillis(60, oldSets, u);
                    long cap = before < 60 * MIN ? before : 0;
                    long after = effectiveBase(baseMillis(60, n, unlockedAfterResize(60, oldSets, u, n)), cap);
                    assertTrue(oldSets + "/" + u + " -> " + n, after <= before || before >= 60 * MIN);
                    if (before < 60 * MIN) assertEquals(oldSets + "/" + u + " -> " + n + " keeps the same open time or less", true, after <= before);
                }
        assertEquals("5 sets, 3 open (36 min) to 3 sets: one 20 min set, not 36 or 60", 1, unlockedAfterResize(60, 5, 3, 3));
        assertEquals("everything already open stays open", 4, unlockedAfterResize(60, 2, 2, 4));
    }

    @Test public void setsOnlyGoUpDuringTheDay() {
        assertEquals("fresh day: any number", 1, minSetsToday(0, 5));
        assertEquals("time used: no lower than now", 5, minSetsToday(1, 5));
        assertEquals(3, minSetsToday(60_000, 3));
    }

    @Test public void spentTotalMeansNoMoreSets() {
        assertFalse(totalSpent(59 * MIN, 60));
        assertTrue(totalSpent(60 * MIN, 60));
        assertFalse("no limit chosen", totalSpent(10 * MIN, 0));
    }

    @Test public void bedtimeWindow() {
        assertEquals(23 * 60, parseHm("23:00"));
        assertEquals(-1, parseHm("24:00"));
        assertEquals(-1, parseHm("7:5"));
        int start = parseHm("23:00"), end = parseHm("06:00");
        assertTrue(inBedtime(start, end, parseHm("23:30")));
        assertTrue(inBedtime(start, end, parseHm("00:30")));
        assertTrue(inBedtime(start, end, parseHm("05:59")));
        assertFalse(inBedtime(start, end, parseHm("06:00")));
        assertFalse(inBedtime(start, end, parseHm("14:00")));
        assertTrue("same day window", inBedtime(parseHm("13:00"), parseHm("15:00"), parseHm("14:00")));
        assertFalse("empty window", inBedtime(60, 60, 60));
    }

    @Test public void plusWaitGrowsFivePercentEachTime() {
        assertEquals(30, plusWaitSeconds(0));
        assertEquals(32, plusWaitSeconds(1));
        int prev = plusWaitSeconds(0);
        for (int n = 1; n < 60; n++) {
            int w = plusWaitSeconds(n);
            assertTrue("never shorter than the one before", w >= prev);
            prev = w;
        }
        assertTrue("20 presses wait over a minute", plusWaitSeconds(20) > 60);
        assertEquals("capped at an hour", 3600, plusWaitSeconds(500));
        assertEquals(2, MESSAGE_PASSES_PER_DAY);
    }
}
