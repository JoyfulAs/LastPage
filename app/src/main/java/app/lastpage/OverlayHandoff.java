package app.lastpage;

/**
 * Prevents an overlay from being recreated while an explicit Close/Open action
 * is handing control to Android's launcher or the Last Page activity.
 */
final class OverlayHandoff {
    private String appId;
    private long expiresAt;

    void begin(String appId, long now, long durationMs) {
        if (appId == null || appId.isEmpty() || durationMs <= 0) {
            clear();
            return;
        }
        this.appId = appId;
        expiresAt = now + durationMs;
    }

    boolean shouldSuppress(String currentAppId, long now) {
        if (appId == null) return false;
        if (now >= expiresAt || (currentAppId != null && !appId.equals(currentAppId))) {
            clear();
            return false;
        }
        // A null app during an Activity/launcher transition is not proof that
        // the user returned to the protected app; keep the handoff grace active.
        return true;
    }

    void clear() {
        appId = null;
        expiresAt = 0L;
    }
}
