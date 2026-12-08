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

/** Checks the open screen twice a second while TikTok, Instagram or YouTube is in front. */
public class GuardService extends AccessibilityService {
    private static final long TICK = 500, GRACE = 900, RETRY = 1500;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Store store;
    private Rules.App countingApp;
    private long lastTick, blockedSince, lastAction;
    private int attempts;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try { check(); } finally { handler.postDelayed(this, TICK); }
        }
    };

    @Override protected void onServiceConnected() {
        store = new Store(this);
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { /* the timer does the work */ }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        handler.removeCallbacks(tick);
        super.onDestroy();
    }

    private void check() {
        long now = SystemClock.elapsedRealtime();
        long elapsed = Math.min(now - lastTick, 2 * TICK);
        lastTick = now;

        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        AccessibilityNodeInfo root = power.isInteractive() ? getRootInActiveWindow() : null;
        Rules.App app = root == null ? null : Rules.appFor(String.valueOf(root.getPackageName()));
        if (app == null) { reset(); return; }

        Rules.Snapshot snapshot = read(root);
        // A screen that is still loading has almost no views. Do not judge it.
        if (snapshot.ids.size() + snapshot.selectedLabels.size() + snapshot.inputHints.size() == 0) { reset(); return; }
        Rules.Screen screen = Rules.classify(app, snapshot);
        if (screen != Rules.Screen.SCROLLING) { reset(); return; }

        if (countingApp == app) store.add(app, elapsed);
        countingApp = app;

        if (!Rules.limitReached(store.usedToday(), store.limit())) { blockedSince = 0; attempts = 0; return; }
        if (blockedSince == 0) blockedSince = now;
        // YouTube Shorts is certain from its view ids. The others get a moment to finish loading.
        if (app != Rules.App.YOUTUBE && now - blockedSince < GRACE) return;
        if (now - lastAction < RETRY) return;
        lastAction = now;
        block(app, root);
    }

    private void reset() { countingApp = null; blockedSince = 0; attempts = 0; }

    private void block(Rules.App app, AccessibilityNodeInfo root) {
        if (attempts == 0) {
            Toast.makeText(this, app == Rules.App.YOUTUBE
                    ? "Last Page: limit used up. Shorts are off until tomorrow."
                    : "Last Page: limit used up. Messages only until tomorrow.", Toast.LENGTH_LONG).show();
        }
        int step = attempts++;
        // 1) go to messages, 2) go back, 3) leave the app
        if (app != Rules.App.YOUTUBE && step == 0 && openMessages(app, root)) return;
        performGlobalAction(step < 2 ? GLOBAL_ACTION_BACK : GLOBAL_ACTION_HOME);
    }

    private boolean openMessages(Rules.App app, AccessibilityNodeInfo root) {
        if (app == Rules.App.INSTAGRAM) {
            for (String id : new String[]{"direct_tab", "action_bar_inbox_button"}) {
                List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByViewId("com.instagram.android:id/" + id);
                for (AccessibilityNodeInfo n : found) if (click(n)) return true;
            }
            return false;
        }
        for (String label : Rules.TIKTOK_INBOX) {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(label)) {
                if (n.isVisibleToUser() && (lower(n.getText()).startsWith(label)
                        || lower(n.getContentDescription()).startsWith(label)) && click(n)) return true;
            }
        }
        return false;
    }

    private static boolean click(AccessibilityNodeInfo node) {
        for (int i = 0; node != null && i < 4; i++, node = node.getParent())
            if (node.isClickable()) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        return false;
    }

    private static String lower(CharSequence s) { return s == null ? "" : s.toString().toLowerCase(Locale.ROOT); }

    private Rules.Snapshot read(AccessibilityNodeInfo root) {
        Set<String> ids = new TreeSet<>(), selectedIds = new HashSet<>(), labels = new HashSet<>(), hints = new HashSet<>();
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        for (int seen = 0; !queue.isEmpty() && seen < 1500; seen++) {
            AccessibilityNodeInfo n = queue.poll();
            boolean visible = n.isVisibleToUser();
            if (visible) {
                String id = n.getViewIdResourceName();
                if (id != null) {
                    id = id.substring(id.indexOf('/') + 1);
                    ids.add(id);
                    if (n.isSelected()) selectedIds.add(id);
                }
                if (n.isSelected()) {
                    addText(labels, n);
                    for (int i = 0; i < n.getChildCount(); i++) addText(labels, n.getChild(i));
                }
                if (n.isEditable()) {
                    addText(hints, n);
                    if (n.getHintText() != null) hints.add(lower(n.getHintText()));
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo child = n.getChild(i);
                if (child != null) queue.add(child);
            }
        }
        Rules.App app = Rules.appFor(String.valueOf(root.getPackageName()));
        // Screen names only (view ids), never message text. Used to fix detection after an app update.
        String report = Rules.classify(app, new Rules.Snapshot(ids, selectedIds, labels, hints)) + " " + ids;
        store.setReport(app, report.length() > 3000 ? report.substring(0, 3000) : report);
        return new Rules.Snapshot(ids, selectedIds, labels, hints);
    }

    private static void addText(Set<String> into, AccessibilityNodeInfo n) {
        if (n == null) return;
        if (n.getText() != null) into.add(lower(n.getText()));
        if (n.getContentDescription() != null) into.add(lower(n.getContentDescription()));
    }
}
