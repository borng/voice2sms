package com.voice2sms.autosend;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** R7: pinned keys, defaults and the offered durations; stale values fall back to the default. */
public class SendCountdownPrefsTest {

    @Test public void keysAndDefaultsArePinned() {
        assertEquals("voice_send_delay_enabled", SendCountdownPrefs.KEY_ENABLED);
        assertEquals("voice_send_delay_s", SendCountdownPrefs.KEY_SECONDS);
        assertTrue(SendCountdownPrefs.DEFAULT_ENABLED);
        assertEquals(3, SendCountdownPrefs.DEFAULT_SECONDS);
        assertArrayEquals(new int[] {2, 3, 5, 10}, SendCountdownPrefs.choices());
    }

    @Test public void sanitizeKeepsOfferedValuesOnly() {
        for (int s : new int[] {2, 3, 5, 10}) assertEquals(s, SendCountdownPrefs.sanitize(s));
        for (int s : new int[] {-1, 0, 1, 4, 30, Integer.MAX_VALUE}) assertEquals(3, SendCountdownPrefs.sanitize(s));
    }

    @Test public void choicesIsADefensiveCopy() {
        SendCountdownPrefs.choices()[0] = 99;
        assertEquals(2, SendCountdownPrefs.choices()[0]);
    }

    @Test public void processSingletonIsStable() {
        assertTrue(SendCountdown.get() == SendCountdown.get());
        assertFalse(SendCountdown.get() == new SendCountdown());
    }
}
