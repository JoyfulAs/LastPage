package app.lastpage;

/** Pure rules, kept free of Android types so they can be unit tested. */
public final class Rules {
    public enum App { TIKTOK, INSTAGRAM, YOUTUBE }

    public static App appFor(String pkg) {
        if (pkg == null) return null;
        switch (pkg) {
            case "com.zhiliaoapp.musically":
            case "com.ss.android.ugc.trill":
            case "com.zhiliaoapp.musically.go": return App.TIKTOK;
            case "com.instagram.android": return App.INSTAGRAM;
            case "com.google.android.youtube": return App.YOUTUBE;
            default: return null;
        }
    }

    public static boolean limitReached(long usedMillis, int limitMinutes) {
        return limitMinutes > 0 && usedMillis >= limitMinutes * 60_000L;
    }

    /** The limit plus today's extra minutes. No limit chosen means nothing is blocked. */
    public static boolean limitReached(long usedMillis, int limitMinutes, int bonusMinutes) {
        return limitMinutes > 0 && limitReached(usedMillis, limitMinutes + bonusMinutes);
    }

    /** "+5 minutes" always leaves 5 minutes from now, even if the time ran a little past the limit. */
    public static int bonusAfterExtension(int bonus, long usedMillis, int limitMinutes) {
        int usedMinutes = (int) ((usedMillis + 59_999) / 60_000);
        return Math.max(bonus + 5, usedMinutes - limitMinutes + 5);
    }

    /** "lite-12" gives 12. Any other tag gives -1. */
    public static int liteVersion(String tag) {
        if (tag == null || !tag.startsWith("lite-")) return -1;
        try { return Integer.parseInt(tag.substring(5)); } catch (NumberFormatException e) { return -1; }
    }
}
