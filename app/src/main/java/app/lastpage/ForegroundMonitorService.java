package app.lastpage;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/**
 * Reports only which app receives a top-level window-state event.
 * Window content retrieval is disabled in the service configuration.
 */
public final class ForegroundMonitorService extends AccessibilityService {
    static final String PREFS = "foreground_monitor";
    static final String KEY_PACKAGE = "package";
    static final String KEY_TIME = "observed_at";
    static final String KEY_BOOT_OFFSET = "boot_offset";

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence packageValue = event.getPackageName();
        if (packageValue == null) return;

        String packageName = packageValue.toString();
        // Ignore this app's overlay windows, but allow the real Last Page activity to be opened.
        if (getPackageName().equals(packageName)) {
            CharSequence classValue = event.getClassName();
            if (classValue == null || !classValue.toString().endsWith("MainActivity")) return;
        }

        long now = System.currentTimeMillis();
        long elapsed = android.os.SystemClock.elapsedRealtime();
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_PACKAGE, packageName)
                .putLong(KEY_TIME, now)
                .putLong(KEY_BOOT_OFFSET, now - elapsed)
                .apply();
    }

    @Override public void onInterrupt() {
        // No content or gestures are collected; there is nothing to interrupt.
    }
}
