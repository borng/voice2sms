package com.voice2sms.nativecompose;

import static com.voice2sms.nativecompose.NcFixtures.tripped;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * AC5 (R6, OD62, F16): the pure {@code DriverBreaker.tripped(consecutiveLayoutFallbacks,
 * storedVersion, currentVersion)}. Three consecutive layout fallbacks on one GV versionCode trip it;
 * a different current versionCode means not tripped.
 */
public class DriverBreakerTest {

    private static final long V = 4051257L;

    @Test public void tripsAtThreeConsecutiveLayoutFallbacksOnTheSameVersion() {
        assertFalse("0", tripped(0, V, V));
        assertFalse("1", tripped(1, V, V));
        assertFalse("2", tripped(2, V, V));
        assertTrue("3", tripped(3, V, V));
        assertTrue("more than 3", tripped(7, V, V));
    }

    @Test public void aNewVersionCodeResetsTheBreaker() {
        assertFalse("GV updated", tripped(3, V, V + 1));
        assertFalse("GV downgraded", tripped(5, V, V - 1));
        assertFalse("never recorded", tripped(3, 0L, V));
    }
}
