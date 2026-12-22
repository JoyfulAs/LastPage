package app.lastpage;

/**
 * Deterministic state holder for Android UsageEvents activity transitions.
 * A package stays foreground until its matching activity is paused/stopped,
 * or Android reports that the whole package moved to the background.
 */
final class ForegroundTracker {
    private String packageName;
    private String activityName;
    private long lastEventTimestamp = -1L;

    void accept(String pkg, String activity, long timestamp, boolean resumed, boolean background) {
        if (pkg == null || (!resumed && !background) || timestamp < lastEventTimestamp) return;
        if (resumed) {
            packageName = pkg;
            activityName = activity;
        } else if (pkg.equals(packageName)
                && (activity == null || activityName == null || activity.equals(activityName))) {
            packageName = null;
            activityName = null;
        }
        lastEventTimestamp = timestamp;
    }

    void clear() {
        packageName = null;
        activityName = null;
    }

    String packageName() {
        return packageName;
    }
}
