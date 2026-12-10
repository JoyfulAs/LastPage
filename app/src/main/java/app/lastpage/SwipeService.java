package app.lastpage;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Optional video counter. It only hears "something scrolled" from your locked apps. It cannot read
 * the screen (canRetrieveWindowContent is off) and is told to ignore every other app.
 */
public class SwipeService extends AccessibilityService {
    private static final long GAP = 700;
    static SwipeService instance;
    private final Map<String, Long> last = new HashMap<>();
    private Store store;

    @Override protected void onServiceConnected() {
        store = new Store(this);
        instance = this;
        applyPackages();
    }

    /** Called when the locked apps change, so the service listens to exactly those apps. */
    void applyPackages() {
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        Set<String> locked = store.locked();
        // An empty list would mean "every app", so use a package that does not exist.
        info.packageNames = locked.isEmpty() ? new String[]{"app.lastpage.none"} : locked.toArray(new String[0]);
        setServiceInfo(info);
    }

    @Override public boolean onUnbind(android.content.Intent intent) { instance = null; return super.onUnbind(intent); }
    @Override public void onInterrupt() { }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (store == null || event.getEventType() != AccessibilityEvent.TYPE_VIEW_SCROLLED) return;
        String pkg = String.valueOf(event.getPackageName());
        if (!store.locked().contains(pkg)) return;
        String id = Rules.idFor(pkg);
        long now = SystemClock.elapsedRealtime();
        Long before = last.put(id, now);
        // One swipe sends a burst of events. Count the burst once.
        if (before == null || now - before >= GAP) store.addSwipe(id);
    }
}
