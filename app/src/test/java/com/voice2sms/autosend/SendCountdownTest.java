package com.voice2sms.autosend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Before;
import org.junit.Test;

/**
 * Acceptance AC7 (R8, OD77, OD73, OD83, OD91): table tests of the pure countdown core
 * {@link SendCountdown}. Each test constructs its own instance; time is passed in.
 *
 * States: IDLE (unknown id), PENDING (accepted, page not ready) -> COUNTING -> FIRED ->
 * SENT | FAILED; UNDONE; EXPIRED. Terminal ids are kept for the process life and never restart.
 */
public class SendCountdownTest {

    private static final long T0 = 1_000_000L;
    private static final String A = "req-a";
    private static final String B = "req-b";

    private SendCountdown c;

    @Before
    public void setUp() {
        c = new SendCountdown();
    }

    private void toCounting(String id, long acceptAt, long durationMs, long startAt) {
        assertTrue("accept " + id, c.accept(id, acceptAt));
        assertTrue("start " + id, c.start(id, durationMs, startAt));
        assertEquals(SendCountdown.State.COUNTING, c.state(id));
    }

    private void toFired(String id) {
        toCounting(id, T0, 3_000, T0 + 100);
        SendCountdown.Tick t = c.tick(T0 + 100 + 3_000 + 1);
        assertEquals(Collections.singletonList(id), t.fired);
        assertEquals(SendCountdown.State.FIRED, c.state(id));
    }

    // ------------------------------------------------------------------ constants / idle

    @Test public void readyTimeoutIs45Seconds() {
        assertEquals(45_000L, SendCountdown.READY_TIMEOUT_MS);
    }

    @Test public void unknownIdIsIdle() {
        assertEquals(SendCountdown.State.IDLE, c.state("never-seen"));
    }

    @Test public void enumHasExactlyTheSpecStates() {
        assertEquals(Arrays.asList("IDLE", "PENDING", "COUNTING", "FIRED", "SENT", "FAILED", "UNDONE", "EXPIRED"),
                Arrays.asList(names(SendCountdown.State.values())));
    }

    private static String[] names(SendCountdown.State[] v) {
        String[] out = new String[v.length];
        for (int i = 0; i < v.length; i++) out[i] = v[i].name();
        return out;
    }

    // ------------------------------------------------------------------ accept / start

    @Test public void acceptMovesToPending() {
        assertTrue(c.accept(A, T0));
        assertEquals(SendCountdown.State.PENDING, c.state(A));
    }

    @Test public void startFromPendingCountsWithDeadlineNowPlusDuration() {
        c.accept(A, T0);
        assertTrue(c.start(A, 5_000, T0 + 2_000));
        assertEquals(SendCountdown.State.COUNTING, c.state(A));
        assertEquals(T0 + 2_000 + 5_000, c.deadline(A));
    }

    @Test public void reloadStartWhileCountingKeepsOriginalDeadline() {
        toCounting(A, T0, 10_000, T0 + 1_000);
        long original = c.deadline(A);
        c.start(A, 10_000, T0 + 6_000);          // page reloaded, ready again
        assertEquals(SendCountdown.State.COUNTING, c.state(A));
        assertEquals("a reload must not extend or reset the deadline", original, c.deadline(A));
        c.start(A, 2_000, T0 + 6_500);           // a different duration must not shorten it either
        assertEquals(original, c.deadline(A));
        // it still fires at the original deadline, not at the reload's
        assertTrue(c.tick(original - 1).fired.isEmpty());
        assertEquals(Collections.singletonList(A), c.tick(original + 1).fired);
    }

    // ------------------------------------------------------------------ tick: fire

    @Test public void tickFiresOnlyAfterDeadlineAndOnlyOnce() {
        toCounting(A, T0, 3_000, T0);
        long d = c.deadline(A);
        SendCountdown.Tick early = c.tick(d - 1);
        assertNotNull(early.fired);
        assertNotNull(early.expired);
        assertTrue(early.fired.isEmpty());
        assertEquals(SendCountdown.State.COUNTING, c.state(A));

        SendCountdown.Tick t = c.tick(d + 1);
        assertEquals(Collections.singletonList(A), t.fired);
        assertTrue(t.expired.isEmpty());
        assertEquals(SendCountdown.State.FIRED, c.state(A));

        SendCountdown.Tick again = c.tick(d + 5_000);
        assertTrue("an id fires exactly once", again.fired.isEmpty());
        assertTrue(again.expired.isEmpty());
        assertEquals(SendCountdown.State.FIRED, c.state(A));
    }

    @Test public void tickWithNothingTrackedReturnsEmptyLists() {
        SendCountdown.Tick t = c.tick(T0);
        assertNotNull(t.fired);
        assertNotNull(t.expired);
        assertTrue(t.fired.isEmpty());
        assertTrue(t.expired.isEmpty());
    }

    @Test public void tickHandlesIdsIndependently() {
        toCounting(A, T0, 3_000, T0);
        toCounting(B, T0, 10_000, T0);
        SendCountdown.Tick t = c.tick(T0 + 5_000);
        assertEquals(Collections.singletonList(A), t.fired);
        assertEquals(SendCountdown.State.COUNTING, c.state(B));
        assertEquals(Collections.singletonList(B), c.tick(T0 + 11_000).fired);
    }

    // ------------------------------------------------------------------ tick: 45 s ready timeout

    @Test public void pendingExpiresAfter45SecondsWithoutReady() {
        c.accept(A, T0);
        SendCountdown.Tick before = c.tick(T0 + 44_999);
        assertTrue(before.expired.isEmpty());
        assertEquals(SendCountdown.State.PENDING, c.state(A));

        SendCountdown.Tick after = c.tick(T0 + 45_001);
        assertEquals(Collections.singletonList(A), after.expired);
        assertTrue(after.fired.isEmpty());
        assertEquals(SendCountdown.State.EXPIRED, c.state(A));

        assertTrue("expired reported once", c.tick(T0 + 60_000).expired.isEmpty());
    }

    @Test public void readyTimeoutAppliesOnlyToPending() {
        c.accept(A, T0);
        c.start(A, 30_000, T0 + 40_000);      // ready just in time; deadline T0+70s
        SendCountdown.Tick t = c.tick(T0 + 50_000);
        assertTrue("a counting id never expires by the ready timeout", t.expired.isEmpty());
        assertTrue(t.fired.isEmpty());
        assertEquals(SendCountdown.State.COUNTING, c.state(A));
        assertEquals(Collections.singletonList(A), c.tick(T0 + 70_001).fired);
    }

    @Test public void expiredPendingCannotStartLate() {
        c.accept(A, T0);
        c.tick(T0 + 46_000);
        assertFalse("the page became ready too late", c.start(A, 3_000, T0 + 47_000));
        assertEquals(SendCountdown.State.EXPIRED, c.state(A));
        assertTrue(c.tick(T0 + 100_000).fired.isEmpty());
    }

    // ------------------------------------------------------------------ undo

    @Test public void undoFromPending() {
        c.accept(A, T0);
        assertTrue(c.undo(A));
        assertEquals(SendCountdown.State.UNDONE, c.state(A));
        assertTrue(c.tick(T0 + 60_000).expired.isEmpty());
    }

    @Test public void undoFromCountingPreventsFire() {
        toCounting(A, T0, 3_000, T0);
        assertTrue(c.undo(A));
        assertEquals(SendCountdown.State.UNDONE, c.state(A));
        SendCountdown.Tick t = c.tick(T0 + 10_000);
        assertTrue(t.fired.isEmpty());
        assertTrue(t.expired.isEmpty());
        assertEquals(SendCountdown.State.UNDONE, c.state(A));
    }

    @Test public void undoIsRefusedOutsidePendingAndCounting() {
        assertFalse("unknown id", c.undo("nobody"));
        assertEquals(SendCountdown.State.IDLE, c.state("nobody"));

        toFired(A);
        assertFalse("too late once fired", c.undo(A));
        assertEquals(SendCountdown.State.FIRED, c.state(A));

        assertTrue(c.clicked(A));
        assertFalse(c.undo(A));
        assertEquals(SendCountdown.State.SENT, c.state(A));

        c.accept(B, T0);
        assertTrue(c.undo(B));
        assertFalse("undo twice", c.undo(B));
        assertEquals(SendCountdown.State.UNDONE, c.state(B));
    }

    // ------------------------------------------------------------------ clicked / failed

    @Test public void clickedMovesFiredToSent() {
        toFired(A);
        assertTrue(c.clicked(A));
        assertEquals(SendCountdown.State.SENT, c.state(A));
        assertFalse("second click report", c.clicked(A));
        assertEquals(SendCountdown.State.SENT, c.state(A));
    }

    @Test public void failedMovesFiredToFailed() {
        toFired(A);
        assertTrue(c.failed(A));
        assertEquals(SendCountdown.State.FAILED, c.state(A));
        assertFalse(c.clicked(A));
        assertEquals(SendCountdown.State.FAILED, c.state(A));
    }

    @Test public void clickedAndFailedRefusedBeforeFire() {
        c.accept(A, T0);
        assertFalse(c.clicked(A));
        assertFalse(c.failed(A));
        assertEquals(SendCountdown.State.PENDING, c.state(A));

        c.start(A, 3_000, T0);
        assertFalse("a page report cannot skip the countdown", c.clicked(A));
        assertFalse(c.failed(A));
        assertEquals(SendCountdown.State.COUNTING, c.state(A));

        assertFalse(c.clicked("nobody"));
        assertFalse(c.failed("nobody"));
        assertEquals(SendCountdown.State.IDLE, c.state("nobody"));
    }

    @Test public void clickedRefusedAfterUndo() {
        toCounting(A, T0, 3_000, T0);
        c.undo(A);
        assertFalse(c.clicked(A));
        assertFalse(c.failed(A));
        assertEquals(SendCountdown.State.UNDONE, c.state(A));
    }

    // ------------------------------------------------------------------ end (superseded / destroyed)

    @Test public void endExpiresPending() {
        c.accept(A, T0);
        assertTrue(c.end(A));
        assertEquals(SendCountdown.State.EXPIRED, c.state(A));
    }

    @Test public void endExpiresCountingAndItNeverFires() {
        toCounting(A, T0, 3_000, T0);
        assertTrue(c.end(A));
        assertEquals(SendCountdown.State.EXPIRED, c.state(A));
        SendCountdown.Tick t = c.tick(T0 + 10_000);
        assertTrue(t.fired.isEmpty());
        assertEquals(SendCountdown.State.EXPIRED, c.state(A));
    }

    @Test public void endIsRefusedOutsidePendingAndCounting() {
        assertFalse(c.end("nobody"));
        toFired(A);
        assertFalse(c.end(A));
        assertEquals(SendCountdown.State.FIRED, c.state(A));
        c.clicked(A);
        assertFalse(c.end(A));
        assertEquals(SendCountdown.State.SENT, c.state(A));
    }

    // ------------------------------------------------------------------ terminal ids never restart (OD77)

    @Test public void terminalIdsCannotRestart() {
        String sent = "sent", failed = "failed", undone = "undone", expiredByEnd = "ended", timedOut = "timedout";

        c.accept(sent, T0); c.start(sent, 1_000, T0);
        c.accept(failed, T0); c.start(failed, 1_000, T0);
        c.tick(T0 + 2_000);
        assertTrue(c.clicked(sent));
        assertTrue(c.failed(failed));

        c.accept(undone, T0); c.undo(undone);
        c.accept(expiredByEnd, T0); c.end(expiredByEnd);
        c.accept(timedOut, T0); c.tick(T0 + 46_000);

        String[] ids = {sent, failed, undone, expiredByEnd, timedOut};
        SendCountdown.State[] want = {SendCountdown.State.SENT, SendCountdown.State.FAILED,
                SendCountdown.State.UNDONE, SendCountdown.State.EXPIRED, SendCountdown.State.EXPIRED};
        long later = T0 + 120_000;
        for (int i = 0; i < ids.length; i++) {
            assertEquals(ids[i], want[i], c.state(ids[i]));
            assertFalse(ids[i] + ": start on a terminal id", c.start(ids[i], 3_000, later));
            assertEquals(ids[i] + ": unchanged after start", want[i], c.state(ids[i]));
            assertFalse(ids[i] + ": accept on a terminal id", c.accept(ids[i], later));
            assertEquals(ids[i] + ": unchanged after accept", want[i], c.state(ids[i]));
            assertFalse(ids[i] + ": start after re-accept", c.start(ids[i], 3_000, later));
            assertEquals(ids[i] + ": still unchanged", want[i], c.state(ids[i]));
        }
        SendCountdown.Tick t = c.tick(later + 60_000);
        assertTrue("no terminal id ever fires again", t.fired.isEmpty());
        assertTrue(t.expired.isEmpty());
    }

    @Test public void terminalIdsAreKeptLongAfterwards() {
        c.accept(A, T0);
        c.undo(A);
        c.tick(T0 + 24L * 3600_000L);   // a day of ticks
        assertEquals(SendCountdown.State.UNDONE, c.state(A));
        assertFalse(c.start(A, 3_000, T0 + 24L * 3600_000L));
    }

    @Test public void startOnFiredDoesNotRestartTheCountdown() {
        toFired(A);
        c.start(A, 3_000, T0 + 20_000);
        assertEquals(SendCountdown.State.FIRED, c.state(A));
        assertTrue("never fires twice", c.tick(T0 + 60_000).fired.isEmpty());
    }

    @Test public void separateInstancesDoNotShareState() {
        SendCountdown other = new SendCountdown();
        c.accept(A, T0);
        assertEquals(SendCountdown.State.IDLE, other.state(A));
    }

    // ------------------------------------------------------------------ effective duration (OD73, OD83, OD91)

    @Test public void effectiveDurationUsesSettingWhenRecommendedIsShorter() {
        assertEquals(3_000L, SendCountdown.effectiveDurationMs(true, 3, 0L, 2_000L));
        assertEquals(3_000L, SendCountdown.effectiveDurationMs(true, 3, 2_500L, 2_000L));
        assertEquals(2_000L, SendCountdown.effectiveDurationMs(true, 2, 1_000L, 9_000L));
        assertEquals(5_000L, SendCountdown.effectiveDurationMs(true, 5, 5_000L, 2_000L));
        assertEquals(10_000L, SendCountdown.effectiveDurationMs(true, 10, 4_000L, 2_000L));
    }

    @Test public void effectiveDurationRecommendedWinsWhenLongerAndUnderCap() {
        assertEquals(7_000L, SendCountdown.effectiveDurationMs(true, 3, 7_000L, 2_000L));
        assertEquals(20_000L, SendCountdown.effectiveDurationMs(true, 10, 20_000L, 2_000L));
        assertEquals(30_000L, SendCountdown.effectiveDurationMs(true, 2, 30_000L, 2_000L));
    }

    @Test public void effectiveDurationIsCappedAt30Seconds() {
        assertEquals(30_000L, SendCountdown.effectiveDurationMs(true, 3, 30_001L, 2_000L));
        assertEquals(30_000L, SendCountdown.effectiveDurationMs(true, 10, 120_000L, 2_000L));
        assertEquals(30_000L, SendCountdown.effectiveDurationMs(true, 3, Long.MAX_VALUE, 2_000L));
    }

    @Test public void effectiveDurationDelayOffUsesLegacyDelay() {
        assertEquals(2_000L, SendCountdown.effectiveDurationMs(false, 3, 0L, 2_000L));
        assertEquals(2_000L, SendCountdown.effectiveDurationMs(false, 10, 25_000L, 2_000L));
        assertEquals(5_000L, SendCountdown.effectiveDurationMs(false, 3, 60_000L, 5_000L));
        assertEquals("legacy delay is not capped or raised", 0L,
                SendCountdown.effectiveDurationMs(false, 3, 7_000L, 0L));
    }
}
