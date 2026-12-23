package app.lastpage;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class StoreImportTest {
    @Test public void importedLimitUsesIntegerAndIsClampedOnApply() {
        assertTrue(Store.validImportedValue("limit", 180));
        assertTrue(Store.validImportedValue("limit", 1440)); // accepted for old backups, applied as 180
        assertFalse(Store.validImportedValue("limit", Long.valueOf(180)));
        assertFalse(Store.validImportedValue("limit", "180"));
    }

    @Test public void importedPerAppLimitCannotUseTheWrongPreferenceType() {
        assertTrue(Store.validImportedValue("appLimit.com.instagram.android", 180));
        assertTrue(Store.validImportedValue("appLimit.com.instagram.android", 1440));
        assertFalse(Store.validImportedValue("appLimit.com.instagram.android", Long.valueOf(180)));
    }

    @Test public void importedBooleansCannotBeStoredAsStrings() {
        assertTrue(Store.validImportedValue("bedOn", Boolean.TRUE));
        assertTrue(Store.validImportedValue("asked.2026-12-23.TIKTOK", Boolean.FALSE));
        assertFalse(Store.validImportedValue("bedOn", "true"));
        assertFalse(Store.validImportedValue("asked.2026-12-23.TIKTOK", 1));
    }

    @Test public void malformedBackupArraysAreRejected() {
        assertFalse(Store.validImportedValue("quests", "[not-json"));
        assertFalse(Store.validImportedValue("events", "{}"));
        assertFalse(Store.validImportedValue("locked", "[\"com.example.app\", 4]"));
    }


    @Test public void tutorialSeenBackupFieldMustBeBoolean() {
        assertTrue(Store.validImportedValue("tutorialSeen", Boolean.TRUE));
        assertFalse(Store.validImportedValue("tutorialSeen", "true"));
        assertFalse(Store.validImportedValue("tutorialSeen", 1));
    }

    @Test public void questDoneMustBeBoolean() {
        String valid = "[{\"id\":1,\"text\":\"Read\",\"day\":\"2026-12-23\",\"time\":\"09:30\",\"done\":false,\"doneAt\":0}]";
        String invalid = "[{\"id\":1,\"text\":\"Read\",\"day\":\"2026-12-23\",\"time\":\"09:30\",\"done\":\"false\",\"doneAt\":0}]";
        assertTrue(Store.validImportedValue("quests", valid));
        assertFalse(Store.validImportedValue("quests", invalid));
    }
}
