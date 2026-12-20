package app.lastpage;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Enforces the daily short-video limit while the accessibility service is enabled.
 * Window events provide fast checks; the timer remains as a recovery watchdog.
 */
public class GuardService extends AccessibilityService {
    private static final long TICK = 500;
    private static final long EVENT_DEBOUNCE = 45;
    private static final long ACTION_COOLDOWN = 650;
    private static final long REDIRECT_SETTLE = 1200;
    private static final long UNKNOWN_VIEW_GRACE = 2000;
    private static final long UNKNOWN_ROOT_GRACE = 1500;
    private static final long WARNING_COOLDOWN = 30000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Store store;
    private Rules.App countingApp;
    private long lastTick;
    private long lastAction;
    private long lastWarning;
    private long redirectDeadline;
    private long emptySince;
    private long rootUnavailableSince;
    private boolean redirectAttempted;
    private boolean eventCheckPending;

    private final Runnable eventCheck = new Runnable() {
        @Override public void run() {
            eventCheckPending = false;
            check();
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try {
                check();
            } finally {
                handler.postDelayed(this, TICK);
            }
        }
    };

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        store = new Store(this);
        lastTick = SystemClock.elapsedRealtime();
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        if (Rules.appFor(event.getPackageName().toString()) == null) return;
        if (eventCheckPending) return;

        eventCheckPending = true;
        handler.postDelayed(eventCheck, EVENT_DEBOUNCE);
    }

    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(eventCheck);
        eventCheckPending = false;
        super.onDestroy();
    }

    private void check() {
        if (store == null) return;

        long now = SystemClock.elapsedRealtime();
        long delta = now - lastTick;
        long elapsed = delta < 0 ? 0 : Math.min(delta, 2 * TICK);
        lastTick = now;

        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (power == null || !power.isInteractive()) {
            reset();
            return;
        }

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            handleUnavailableRoot(now, elapsed);
            return;
        }

        rootUnavailableSince = 0;
        Rules.App app = Rules.appFor(String.valueOf(root.getPackageName()));
        if (app == null) {
            reset();
            return;
        }

        Rules.Snapshot snapshot = read(root);
        if (snapshot.ids.size() + snapshot.selectedLabels.size() + snapshot.inputHints.size() == 0) {
            handleEmptyWindow(app, now, elapsed);
            return;
        }

        emptySince = 0;
        Rules.Screen screen = Rules.classify(app, snapshot);
        if (screen != Rules.Screen.SCROLLING) {
            reset();
            return;
        }

        if (countingApp == app) store.add(app, elapsed);
        countingApp = app;

        if (!Rules.limitReached(store.usedToday(), store.limit())) {
            clearEnforcement();
            return;
        }

        enforce(app, root, now);
    }

    /**
     * A temporarily unavailable root must not immediately clear a blocked session.
     * Keep counting a recently observed scrolling app briefly, then recover cleanly.
     */
    private void handleUnavailableRoot(long now, long elapsed) {
        if (rootUnavailableSince == 0) rootUnavailableSince = now;
        long unavailableFor = now - rootUnavailableSince;

        if (countingApp != null && unavailableFor <= UNKNOWN_ROOT_GRACE) {
            store.add(countingApp, elapsed);
        } else if (unavailableFor > UNKNOWN_ROOT_GRACE) {
            reset();
        }
    }

    /**
     * Some app transitions expose a package root before child views arrive.
     * Preserve a recently active scrolling session and fail closed if the blank
     * target window persists after the user's limit has already been reached.
     */
    private void handleEmptyWindow(Rules.App app, long now, long elapsed) {
        if (countingApp == app) {
            store.add(app, elapsed);
        } else if (app != Rules.App.YOUTUBE) {
            // TikTok and Instagram are treated as scrolling unless a message screen is identified.
            countingApp = app;
        }

        if (emptySince == 0) emptySince = now;
        if (now - emptySince < UNKNOWN_VIEW_GRACE) return;
        if (!Rules.limitReached(store.usedToday(), store.limit())) return;

        showBlockedNotice(app, now);
        if (now - lastAction >= ACTION_COOLDOWN) {
            lastAction = now;
            performGlobalAction(GLOBAL_ACTION_HOME);
        }
    }

    private void enforce(Rules.App app, AccessibilityNodeInfo root, long now) {
        showBlockedNotice(app, now);
        if (now - lastAction < ACTION_COOLDOWN) return;

        EnforcementPolicy.Action action = EnforcementPolicy.next(
                app, redirectAttempted, redirectDeadline, now);

        if (action == EnforcementPolicy.Action.OPEN_MESSAGES) {
            redirectAttempted = true;
            if (openMessages(app, root)) {
                // Give the app a moment to finish switching to the inbox.
                redirectDeadline = now + REDIRECT_SETTLE;
                lastAction = now;
                return;
            }

            // If the inbox cannot be found, do not walk back through several screens.
            lastAction = now;
            performGlobalAction(GLOBAL_ACTION_HOME);
            return;
        }

        if (action == EnforcementPolicy.Action.WAIT) return;

        // YouTube Shorts, failed redirects, and stale feed screens go straight Home.
        lastAction = now;
        performGlobalAction(GLOBAL_ACTION_HOME);
    }

    private void showBlockedNotice(Rules.App app, long now) {
        if (lastWarning != 0 && now - lastWarning < WARNING_COOLDOWN) return;
        lastWarning = now;
        String message = app == Rules.App.YOUTUBE
                ? "Last Page: Shorts are off until tomorrow."
                : "Last Page: scrolling time is used up. Messages remain available.";
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void clearEnforcement() {
        redirectAttempted = false;
        redirectDeadline = 0;
        lastAction = 0;
    }

    private void reset() {
        countingApp = null;
        emptySince = 0;
        rootUnavailableSince = 0;
        clearEnforcement();
    }

    private boolean openMessages(Rules.App app, AccessibilityNodeInfo root) {
        if (app == Rules.App.INSTAGRAM) {
            for (String id : new String[]{"direct_tab", "action_bar_inbox_button"}) {
                List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByViewId(
                        "com.instagram.android:id/" + id);
                for (AccessibilityNodeInfo node : found) {
                    if (click(node)) return true;
                }
            }
            return false;
        }

        for (String label : Rules.TIKTOK_INBOX) {
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label)) {
                if (node.isVisibleToUser()
                        && (lower(node.getText()).startsWith(label)
                        || lower(node.getContentDescription()).startsWith(label))
                        && click(node)) return true;
            }
        }
        return false;
    }

    private static boolean click(AccessibilityNodeInfo node) {
        for (int i = 0; node != null && i < 4; i++, node = node.getParent()) {
            if (node.isClickable()) {
                return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
        }
        return false;
    }

    private static String lower(CharSequence value) {
        return value == null ? "" : value.toString().toLowerCase(Locale.ROOT);
    }

    private Rules.Snapshot read(AccessibilityNodeInfo root) {
        Set<String> ids = new TreeSet<>();
        Set<String> selectedIds = new HashSet<>();
        Set<String> labels = new HashSet<>();
        Set<String> hints = new HashSet<>();
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);

        for (int seen = 0; !queue.isEmpty() && seen < 1500; seen++) {
            AccessibilityNodeInfo node = queue.poll();
            if (node == null) continue;

            if (node.isVisibleToUser()) {
                String id = node.getViewIdResourceName();
                if (id != null) {
                    id = id.substring(id.indexOf('/') + 1);
                    ids.add(id);
                    if (node.isSelected()) selectedIds.add(id);
                }
                if (node.isSelected()) {
                    addText(labels, node);
                    for (int i = 0; i < node.getChildCount(); i++) {
                        addText(labels, node.getChild(i));
                    }
                }
                if (node.isEditable()) {
                    addText(hints, node);
                    if (node.getHintText() != null) {
                        hints.add(lower(node.getHintText()));
                    }
                }
            }

            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.add(child);
            }
        }

        Rules.App app = Rules.appFor(String.valueOf(root.getPackageName()));
        // Report view identifiers only; never store message text or message content.
        String report = Rules.classify(app, new Rules.Snapshot(ids, selectedIds, labels, hints))
                + " " + ids;
        String safeReport = report.length() > 3000 ? report.substring(0, 3000) : report;
        store.setReport(app, safeReport);
        return new Rules.Snapshot(ids, selectedIds, labels, hints);
    }

    private static void addText(Set<String> into, AccessibilityNodeInfo node) {
        if (node == null) return;
        if (node.getText() != null) into.add(lower(node.getText()));
        if (node.getContentDescription() != null) {
            into.add(lower(node.getContentDescription()));
        }
    }
}
