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
}
