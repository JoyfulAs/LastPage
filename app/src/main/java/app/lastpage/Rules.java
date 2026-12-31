package app.lastpage;

/** Pure rules, kept free of Android types so they can be unit tested. */
public final class Rules {
    public static final String[] DEFAULT_PACKAGES = {
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go",
        "com.instagram.android", "com.google.android.youtube"};

    /** Hard upper bound for all user-configurable daily usage limits. */
    public static final int MAX_DAILY_LIMIT_MINUTES = 180;

    public static boolean validDailyLimit(int minutes) {
        return minutes >= 1 && minutes <= MAX_DAILY_LIMIT_MINUTES;
    }

    /** Clamp legacy settings and backups safely to the current product limit. */
    public static int clampDailyLimit(int minutes) {
        return Math.max(0, Math.min(MAX_DAILY_LIMIT_MINUTES, minutes));
    }

    /** Existing installs that already picked a limit skip the new first-run guide. */
    public static boolean shouldShowTutorial(boolean alreadySeen, int currentLimitMinutes) {
        return !alreadySeen && currentLimitMinutes <= 0;
    }

    /**
     * Prefer the event-only accessibility sample when it is from this boot and newer than the
     * latest UsageStats event. The boot offset invalidates persisted samples after a device reboot.
     */
    public static String preferAccessibilityForeground(String monitorPackage, long monitorAt,
            long monitorBootOffset, long currentBootOffset, long usageAt, String usagePackage) {
        if (monitorPackage == null || monitorPackage.isEmpty() || monitorAt <= 0) return usagePackage;
        if (Math.abs(monitorBootOffset - currentBootOffset) > 5_000L || monitorAt < usageAt)
            return usagePackage;
        return monitorPackage;
    }

    /** An overdue, unfinished quest can be carried forward; current and future quests stay put. */
    public static boolean canMoveQuestToTomorrow(String questDay, boolean done, String today) {
        return !done && isIsoDay(questDay) && isIsoDay(today) && questDay.compareTo(today) < 0;
    }

    private static boolean isIsoDay(String day) {
        return day != null && day.matches("\\d{4}-\\d{2}-\\d{2}");
    }

    /** Stable id for an app. The first three keep their old ids so saved history still matches. */
    public static String idFor(String pkg) {
        if (pkg == null) return null;
        switch (pkg) {
            case "com.zhiliaoapp.musically":
            case "com.ss.android.ugc.trill":
            case "com.zhiliaoapp.musically.go": return "TIKTOK";
            case "com.instagram.android": return "INSTAGRAM";
            case "com.google.android.youtube": return "YOUTUBE";
            default: return pkg;
        }
    }

    /** TikTok, Instagram and YouTube can never be removed from the locked list. */
    public static boolean isMain(String id) {
        return "TIKTOK".equals(id) || "INSTAGRAM".equals(id) || "YOUTUBE".equals(id);
    }

    /** Largest whole number of minutes that is still strictly under 15% of the daily limit. */
    public static int maxFirstCapMinutes(int limitMinutes) {
        if (limitMinutes <= 0) return 0;
        return (limitMinutes * 15 - 1) / 100;
    }

    /** The saved choice, kept inside 0..max. 0 means no first-opening limit. */
    public static int effectiveFirstCap(int saved, int limitMinutes) {
        return Math.max(0, Math.min(saved, maxFirstCapMinutes(limitMinutes)));
    }

    public static boolean firstCapReached(long usedMillis, int capMinutes) {
        return capMinutes > 0 && usedMillis >= capMinutes * 60_000L;
    }

    /** The first-session cap is applied only to a main app until its first session has ended. */
    public static boolean shouldEnforceFirstSessionCap(String id, boolean done, long usedMillis, int capMinutes) {
        return isMain(id) && !done && firstCapReached(usedMillis, capMinutes);
    }

    /** A first session is completed when the user has actually spent time in the app and leaves it. */
    public static boolean shouldCompleteFirstSessionOnExit(long usedMillis) {
        return usedMillis > 0;
    }

    /** Time allowed so far, without extra minutes. Set 1 is open from the start. */
    public static long baseMillis(int limitMinutes, int sets, int unlocked) {
        long total = limitMinutes * 60_000L;
        int n = Math.max(1, sets);
        int u = Math.max(1, Math.min(unlocked, n));
        return u >= n ? total : total * u / n;
    }

    /**
     * Changing the number of sets must never open more time than is open now.
     * Returns how many sets of the new split are open, so the open time stays the same or shrinks.
     */
    public static int unlockedAfterResize(int limitMinutes, int oldSets, int oldUnlocked, int newSets) {
        long total = limitMinutes * 60_000L, open = baseMillis(limitMinutes, oldSets, oldUnlocked);
        if (open >= total) return newSets;
        long u = open * newSets / total;
        return (int) Math.max(1, Math.min(u, newSets - 1 > 0 ? newSets - 1 : 1));
    }

    /** A cap (0 = none) keeps today's open time from growing after the number of sets changed. */
    public static long effectiveBase(long naturalMillis, long capMillis) {
        return capMillis > 0 && capMillis < naturalMillis ? capMillis : naturalMillis;
    }

    public static long budgetMillis(int limitMinutes, int sets, int unlocked, int bonusMinutes) {
        return baseMillis(limitMinutes, sets, unlocked) + bonusMinutes * 60_000L;
    }

    /** No limit chosen yet means nothing is blocked. */
    public static boolean limitReached(long usedMillis, int limitMinutes, int sets, int unlocked, int bonusMinutes) {
        return limitMinutes > 0 && usedMillis >= budgetMillis(limitMinutes, sets, unlocked, bonusMinutes);
    }

    /** "+5 minutes" always leaves 5 minutes from now, even if the time ran a little past the limit. */
    public static int bonusAfterExtension(int bonusMinutes, long usedMillis, long baseMillis) {
        long need = (usedMillis + 300_000 - baseMillis + 59_999) / 60_000;
        return (int) Math.max(bonusMinutes + 5, need);
    }

    /** Once any time is used today the number of sets can only go up, never down. */
    public static int minSetsToday(long usedMillis, int currentSets) {
        return usedMillis > 0 ? currentSets : 1;
    }

    /** Once the whole daily total is used, the sets have nothing left to hand out. */
    public static boolean totalSpent(long usedMillis, int limitMinutes) {
        return limitMinutes > 0 && usedMillis >= limitMinutes * 60_000L;
    }

    /** "HH:mm" to minutes after midnight, or -1 when it is not a valid time. */
    public static int parseHm(String s) {
        if (s == null || !s.matches("([01]\\d|2[0-3]):[0-5]\\d")) return -1;
        return Integer.parseInt(s.substring(0, 2)) * 60 + Integer.parseInt(s.substring(3));
    }

    /** True when now is inside the bedtime window. The window may cross midnight. */
    public static boolean inBedtime(int start, int end, int now) {
        if (start < 0 || end < 0 || start == end) return false;
        return start < end ? now >= start && now < end : now >= start || now < end;
    }

    public static final int PLUS_WAIT_SECONDS = 30;
    /** "See messages" can be used this many times a day. Fixed, not a setting. */
    public static final int MESSAGE_PASSES_PER_DAY = 2;

    /** Each "+5 minutes" today makes the next wait 5% longer than the one before it. */
    public static int plusWaitSeconds(int extrasToday) {
        return (int) Math.min(3600, Math.round(PLUS_WAIT_SECONDS * Math.pow(1.05, Math.max(0, extrasToday))));
    }
    public static final long DAY_MS = 24L * 60 * 60 * 1000;

    /** Quest dates may be scheduled from today through 30 days ahead. */
    public static boolean validQuestOffset(int offset) {
        return offset >= 0 && offset <= 30;
    }

    /** A finished quest goes a day after it was finished. An unfinished one goes 6 days after its day. */
    public static boolean questExpired(boolean done, long doneAt, long dueDayStart, long now) {
        return done ? now - doneAt >= DAY_MS : now - dueDayStart >= 6 * DAY_MS;
    }

    /** "lite-12" gives 12. Any other tag gives -1. */
    public static int liteVersion(String tag) {
        if (tag == null || !tag.startsWith("lite-")) return -1;
        try { return Integer.parseInt(tag.substring(5)); } catch (NumberFormatException e) { return -1; }
    }
}
