package com.voice2sms.nativecompose;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** nc-driver-android (R6): DriverDiag.nextLayoutCount, the breaker counter after each drive end. */
public class DriverDiagCountTest {

    @Test public void layoutFallbacksCountUpOnOneVersionAndTripAtThree() {
        int c = 0;
        long v = 4051257L;
        long stored = -1L;
        for (int i = 1; i <= 3; i++) {
            c = DriverDiag.nextLayoutCount(c, stored, v, ShareDriver.Reason.LAYOUT);
            stored = v;
            assertEquals(i, c);
        }
        assertEquals(true, DriverBreaker.tripped(c, stored, v));
        assertEquals("a new GV version un-trips", false, DriverBreaker.tripped(c, stored, v + 1));
    }

    @Test public void doneAndOtherOutcomesReset() {
        assertEquals(0, DriverDiag.nextLayoutCount(2, 7L, 7L, null));
        assertEquals(0, DriverDiag.nextLayoutCount(2, 7L, 7L, ShareDriver.Reason.RECIPIENT));
        assertEquals(0, DriverDiag.nextLayoutCount(2, 7L, 7L, ShareDriver.Reason.TAKEOVER));
    }

    @Test public void layoutOnANewVersionStartsFromOne() {
        assertEquals(1, DriverDiag.nextLayoutCount(5, 7L, 8L, ShareDriver.Reason.LAYOUT));
    }

    @Test public void stopReasonsHaveTheirOwnKeys() {
        assertEquals("fallback_layout", DriverDiag.key(ShareDriver.Reason.LAYOUT));
        assertEquals("fallback_gv_unavailable", DriverDiag.key(ShareDriver.Reason.GV_UNAVAILABLE));
    }
}
