package app.lastpage;

import android.accessibilityservice.AccessibilityService;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import java.util.EnumMap;
import java.util.Map;

/**
 * Optional video counter. It only hears "something scrolled" from TikTok, Instagram and YouTube.
 * It cannot read the screen (canRetrieveWindowContent is off) and ignores every other app.
 */
public class SwipeService extends AccessibilityService {
    private static final long GAP = 700;
    private final Map<Rules.App, Long> last = new EnumMap<>(Rules.App.class);
    private Store store;

    @Override protected void onServiceConnected() { store = new Store(this); }
    @Override public void onInterrupt() { }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (store == null || event.getEventType() != AccessibilityEvent.TYPE_VIEW_SCROLLED) return;
        Rules.App app = Rules.appFor(String.valueOf(event.getPackageName()));
        if (app == null) return;
        long now = SystemClock.elapsedRealtime();
        Long before = last.put(app, now);
        // One swipe sends a burst of events. Count the burst once.
        if (before == null || now - before >= GAP) store.addSwipe(app);
    }
}
