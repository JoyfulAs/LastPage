package app.lastpage;

import java.util.Set;

/** Pure screen-classification rules, kept free of Android types so they can be unit tested. */
public final class Rules {
    public enum App { TIKTOK, INSTAGRAM, YOUTUBE }
    public enum Screen { SCROLLING, MESSAGES, OTHER }

    /** What is visible right now. Ids are without the package prefix; text is lower case. */
    public static final class Snapshot {
        public final Set<String> ids, selectedIds, selectedLabels, inputHints;
        public Snapshot(Set<String> ids, Set<String> selectedIds, Set<String> selectedLabels, Set<String> inputHints) {
            this.ids = ids; this.selectedIds = selectedIds;
            this.selectedLabels = selectedLabels; this.inputHints = inputHints;
        }
    }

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

    private static final String[] SHORTS_IDS = {
        "reel_recycler", "reel_player_page_container", "reel_watch_fragment_root", "reel_player_underlay"};
    private static final String[] INSTA_MESSAGE_IDS = {
        "inbox_refreshable_thread_list_recyclerview", "direct_inbox_action_bar", "thread_fragment_container",
        "direct_thread_header", "row_thread_composer_edittext", "message_list"};
    public static final String[] TIKTOK_INBOX = {"inbox", "صندوق الوارد", "البريد الوارد"};
    private static final String[] TIKTOK_CHAT_HINTS = {"message", "رسالة"};

    public static Screen classify(App app, Snapshot s) {
        if (app == App.YOUTUBE) return containsAny(s.ids, SHORTS_IDS) ? Screen.SCROLLING : Screen.OTHER;
        if (app == App.INSTAGRAM) {
            // A reel opened from a chat is still a reel.
            if (s.ids.contains("clips_viewer_view_pager")) return Screen.SCROLLING;
            if (s.selectedIds.contains("direct_tab") || containsAny(s.ids, INSTA_MESSAGE_IDS)) return Screen.MESSAGES;
            return Screen.SCROLLING;
        }
        for (String label : s.selectedLabels)
            for (String inbox : TIKTOK_INBOX) if (label.startsWith(inbox)) return Screen.MESSAGES;
        for (String hint : s.inputHints)
            for (String word : TIKTOK_CHAT_HINTS) if (hint.contains(word)) return Screen.MESSAGES;
        return Screen.SCROLLING;
    }

    public static boolean limitReached(long usedMillis, int limitMinutes) {
        return limitMinutes > 0 && usedMillis >= limitMinutes * 60_000L;
    }

    private static boolean containsAny(Set<String> set, String[] values) {
        for (String v : values) if (set.contains(v)) return true;
        return false;
    }
}
