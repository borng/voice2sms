package com.voice2sms.autosend;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Acceptance AC7 (R9 via the pure gate this node owns): {@code AutoSendGate.mayFire} is true only
 * when the id just moved to FIRED, it is still the current request, readiness holds for the live
 * nonce, the Activity is alive, and no scheduled send is active or covered. Full 32-row table.
 */
public class AutoSendGateTest {

    @Test public void mayFireFullTruthTable() {
        int trues = 0;
        for (int bits = 0; bits < 32; bits++) {
            boolean justFired = (bits & 1) != 0;
            boolean isCurrent = (bits & 2) != 0;
            boolean ready = (bits & 4) != 0;
            boolean scheduled = (bits & 8) != 0;
            boolean alive = (bits & 16) != 0;
            boolean want = justFired && isCurrent && ready && !scheduled && alive;
            if (want) trues++;
            assertEquals("justFired=" + justFired + " current=" + isCurrent + " ready=" + ready
                            + " scheduledActiveOrCovered=" + scheduled + " alive=" + alive,
                    want, AutoSendGate.mayFire(justFired, isCurrent, ready, scheduled, alive));
        }
        assertEquals(1, trues);
    }

    @Test public void eachSingleFailingConditionBlocks() {
        assertEquals(true, AutoSendGate.mayFire(true, true, true, false, true));
        assertEquals("not just fired", false, AutoSendGate.mayFire(false, true, true, false, true));
        assertEquals("superseded request", false, AutoSendGate.mayFire(true, false, true, false, true));
        assertEquals("stale nonce / readiness revoked", false, AutoSendGate.mayFire(true, true, false, false, true));
        assertEquals("scheduled send active or covered", false, AutoSendGate.mayFire(true, true, true, true, true));
        assertEquals("activity dead", false, AutoSendGate.mayFire(true, true, true, false, false));
    }
}
