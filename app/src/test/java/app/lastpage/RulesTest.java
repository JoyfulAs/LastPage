package app.lastpage;

import static app.lastpage.Rules.*;
import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class RulesTest {
    private static Set<String> of(String... s) { return new HashSet<>(Arrays.asList(s)); }
    private static Snapshot snap(Set<String> ids, Set<String> selIds, Set<String> labels, Set<String> hints) {
        return new Snapshot(ids, selIds, labels, hints);
    }

    @Test public void youtubeBlocksOnlyShorts() {
        assertEquals(Screen.SCROLLING, classify(App.YOUTUBE, snap(of("reel_recycler"), of(), of(), of())));
        assertEquals(Screen.OTHER, classify(App.YOUTUBE, snap(of("watch_player"), of(), of(), of())));
    }

    @Test public void instagramAllowsMessagesOnly() {
        assertEquals(Screen.MESSAGES, classify(App.INSTAGRAM, snap(of("direct_tab"), of("direct_tab"), of(), of())));
        assertEquals(Screen.MESSAGES, classify(App.INSTAGRAM, snap(of("row_thread_composer_edittext"), of(), of(), of())));
        // the messages tab is visible on the home feed but not selected
        assertEquals(Screen.SCROLLING, classify(App.INSTAGRAM, snap(of("direct_tab", "feed_tab"), of("feed_tab"), of(), of())));
        assertEquals(Screen.SCROLLING, classify(App.INSTAGRAM, snap(of("clips_viewer_view_pager", "message_list"), of(), of(), of())));
    }

    @Test public void tiktokAllowsInboxAndChatNotComments() {
        assertEquals(Screen.MESSAGES, classify(App.TIKTOK, snap(of(), of(), of("inbox"), of())));
        assertEquals(Screen.MESSAGES, classify(App.TIKTOK, snap(of(), of(), of(), of("send a message..."))));
        assertEquals(Screen.SCROLLING, classify(App.TIKTOK, snap(of(), of(), of("home"), of("add comment..."))));
    }

    @Test public void limit() {
        assertFalse(limitReached(59_999, 1));
        assertTrue(limitReached(60_000, 1));
        assertFalse("no limit chosen yet", limitReached(60_000, 0));
    }

    @Test public void packages() {
        assertEquals(App.TIKTOK, appFor("com.ss.android.ugc.trill"));
        assertNull(appFor("com.whatsapp"));
    }
}
