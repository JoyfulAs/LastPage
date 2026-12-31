package app.lastpage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tracks visible activities rather than only the last resumed package.
 * Android may pause an activity that is still visible in split-screen or PiP.
 */
final class ForegroundTracker {
    private final LinkedHashMap<String, String> visibleActivities = new LinkedHashMap<>();
    private String foregroundPackage;
    private String foregroundActivity;
    private long lastEventTimestamp = -1L;

    void accept(String pkg, String activity, long timestamp,
                boolean resumed, boolean paused, boolean stopped, boolean packageBackground) {
        if (pkg == null || timestamp < lastEventTimestamp
                || (!resumed && !paused && !stopped && !packageBackground)) return;

        if (packageBackground) {
            removePackage(pkg);
            restoreForegroundIfNeeded(pkg, null);
        } else if (stopped) {
            if (activity == null) removePackage(pkg);
            else visibleActivities.remove(activityKey(pkg, activity));
            restoreForegroundIfNeeded(pkg, activity);
        } else if (resumed) {
            String key = activityKey(pkg, activity);
            visibleActivities.remove(key);
            visibleActivities.put(key, pkg);
            foregroundPackage = pkg;
            foregroundActivity = activity;
        }
        // PAUSED deliberately does not remove an activity: it can still be visible.

        lastEventTimestamp = timestamp;
    }

    /** Compatibility helper for tests and old package-level transitions. */
    void accept(String pkg, String activity, long timestamp, boolean resumed, boolean background) {
        accept(pkg, activity, timestamp, resumed, false, background, false);
    }

    private static String activityKey(String pkg, String activity) {
        return pkg + "\u0000" + (activity == null ? "" : activity);
    }

    private void removePackage(String pkg) {
        List<String> remove = new ArrayList<>();
        for (Map.Entry<String, String> entry : visibleActivities.entrySet())
            if (pkg.equals(entry.getValue())) remove.add(entry.getKey());
        for (String key : remove) visibleActivities.remove(key);
    }

    private void restoreForegroundIfNeeded(String pkg, String activity) {
        if (!pkg.equals(foregroundPackage)
                || (activity != null && foregroundActivity != null && !activity.equals(foregroundActivity))) return;
        foregroundPackage = null;
        foregroundActivity = null;
        for (String visible : visibleActivities.values()) foregroundPackage = visible;
    }

    String packageName() {
        return foregroundPackage;
    }

    /** Returns a locked package if any locked activity is still visible, even when paused. */
    String lockedPackage(Set<String> lockedPackages) {
        if (lockedPackages == null || lockedPackages.isEmpty()) return null;
        List<String> visible = new ArrayList<>(visibleActivities.values());
        for (int i = visible.size() - 1; i >= 0; i--)
            if (lockedPackages.contains(visible.get(i))) return visible.get(i);
        return null;
    }

    void resetEventTimestamp() {
        lastEventTimestamp = -1L;
    }

    void clear() {
        visibleActivities.clear();
        foregroundPackage = null;
        foregroundActivity = null;
        // Keep the timestamp so old events from before screen-off cannot restore stale state.
    }
}
