package app.lastpage;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class QuestRulesTest {
    private static final String TODAY = "2026-12-31";

    @Test public void overdueUnfinishedQuestCanMoveToTomorrow() {
        assertTrue(Rules.canMoveQuestToTomorrow("2026-12-30", false, TODAY));
    }

    @Test public void completedQuestCannotMove() {
        assertFalse(Rules.canMoveQuestToTomorrow("2026-12-30", true, TODAY));
    }

    @Test public void currentOrFutureQuestCannotMove() {
        assertFalse(Rules.canMoveQuestToTomorrow(TODAY, false, TODAY));
        assertFalse(Rules.canMoveQuestToTomorrow("2027-01-01", false, TODAY));
    }

    @Test public void malformedDatesCannotMove() {
        assertFalse(Rules.canMoveQuestToTomorrow("", false, TODAY));
        assertFalse(Rules.canMoveQuestToTomorrow("not-a-date", false, TODAY));
        assertFalse(Rules.canMoveQuestToTomorrow("2026-12-30", false, "today"));
    }
}
