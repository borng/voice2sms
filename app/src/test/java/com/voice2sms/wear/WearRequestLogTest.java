package com.voice2sms.wear;

import static org.junit.Assert.assertEquals;

import com.voice2sms.wear.WearRequestLog.Decision;

import org.junit.Test;

/**
 * A watch request may be sent without asking once only. A redelivery that is not plainly the same
 * delivery twice is shown for review: never sent again by itself, never dropped unseen.
 */
public class WearRequestLogTest {

    private static final String ID = "0b0c7a52-1111-2222-3333-444455556666";
    private static final long T0 = 50_000L;
    private static final long LATER = T0 + WearRequestLog.RECENT_MS;

    /** The prefs file: outlives a {@link WearRequestLog} (one per process). */
    private static final class Disk implements WearRequestLog.Store {
        String value;
        boolean full;

        @Override public String load() { return value; }

        @Override public boolean save(String v) {
            if (full) return false;
            value = v;
            return true;
        }
    }

    private final Disk disk = new Disk();
    private WearRequestLog log = new WearRequestLog(disk);

    private void restartApp() {
        log = new WearRequestLog(disk);
    }

    @Test public void aNewRequestIsSent() {
        assertEquals(Decision.SEND, log.claim(ID, T0));
        assertEquals(Decision.SEND, log.claim("another", T0));
    }

    @Test public void theSameDeliveryTwiceIsADuplicate() {
        log.claim(ID, T0);
        assertEquals(Decision.DUPLICATE, log.claim(ID, T0 + 10));
        assertEquals(Decision.DUPLICATE, log.claim(ID, LATER - 1));
    }

    @Test public void redeliveredAfterFiveMinutes_isReviewedNotSent() {
        log.claim(ID, T0);
        assertEquals(Decision.REVIEW_MAYBE_SENT, log.claim(ID, LATER));
    }

    @Test public void redeliveredAfterFiveMinutes_onABusyPhone_isReviewedNotSent() {
        log.claim(ID, T0);
        for (int i = 0; i < 200; i++) log.claim("r" + i, T0);
        assertEquals(Decision.REVIEW_MAYBE_SENT, log.claim(ID, LATER));
    }

    @Test public void redeliveredAfterAnAppRestart_isReviewedNotSent() {
        log.claim(ID, T0);
        restartApp();
        assertEquals(Decision.REVIEW_MAYBE_SENT, log.claim(ID, T0 + 10));
    }

    @Test public void aShownReviewIsNotShownAgain() {
        log.claim(ID, T0);
        restartApp();
        log.claim(ID, T0);
        log.reviewed(ID, true);
        assertEquals(Decision.DUPLICATE, log.claim(ID, LATER));
        restartApp();
        assertEquals(Decision.DUPLICATE, log.claim(ID, T0));
    }

    @Test public void aReviewThatCouldNotBeShownIsOfferedAgain() {
        log.claim(ID, T0);
        log.reviewed(ID, false);
        assertEquals("even seconds later", Decision.REVIEW_MAYBE_SENT, log.claim(ID, T0 + 10));
        log.reviewed(ID, false);
        restartApp();
        assertEquals(Decision.REVIEW_MAYBE_SENT, log.claim(ID, T0 + 20));
    }

    @Test public void aRequestThatCannotBeRecordedIsReviewedNotSent() {
        disk.full = true;
        assertEquals(Decision.REVIEW_NOT_SENT, log.claim(ID, T0));
    }

    @Test public void theLogIsBoundedAndForgetsTheOldestFirst() {
        for (int i = 0; i <= WearRequestLog.MAX_IDS; i++) log.claim("r" + i, T0);
        assertEquals(WearRequestLog.MAX_IDS, disk.value.split("\n").length);
        restartApp();
        assertEquals(Decision.REVIEW_MAYBE_SENT, log.claim("r1", T0));
        assertEquals(Decision.REVIEW_MAYBE_SENT, log.claim("r" + WearRequestLog.MAX_IDS, T0));
    }
}
