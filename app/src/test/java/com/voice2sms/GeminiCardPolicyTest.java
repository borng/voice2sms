package com.voice2sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** OD106: Gemini's title-less SMS card. */
public class GeminiCardPolicyTest {

    // Card layout as Gemini 17.80.14 showed it on the S22 (2026-12-04); name and number are fakes.
    private static final List<String> CARD =
            Arrays.asList("Voice2SMS", "Jane Doe", "Mobile • +15551234567", "Modify test.");

    @Test public void titleLessCardWithSendButtonIsAnSmsCard() {
        assertTrue(GeminiCardPolicy.isSmsCard(true, CARD));
    }

    @Test public void noSendButtonIsNotAnSmsCard() {
        assertFalse(GeminiCardPolicy.isSmsCard(false, CARD));
    }

    @Test public void cardWithoutANumberIsNotAnSmsCard() {
        assertFalse(GeminiCardPolicy.isSmsCard(true, Arrays.asList("Calendar", "Lunch", "Tomorrow 12:00")));
        assertFalse(GeminiCardPolicy.isSmsCard(true, null));
    }

    // OD108: which data a Send tap sends.
    private static GeminiCardPolicy.TapSource src(boolean root, boolean send, boolean sms, boolean cache) {
        return GeminiCardPolicy.sendSource(root, send, sms, cache);
    }

    @Test public void liveSmsCardWinsOverTheCache() {
        assertEquals(GeminiCardPolicy.TapSource.LIVE, src(true, true, true, true));
        assertEquals(GeminiCardPolicy.TapSource.LIVE, src(true, true, true, false));
    }

    @Test public void liveNonSmsCardWithTheSameButtonNeverSendsTheCache() {
        assertEquals(GeminiCardPolicy.TapSource.NONE, src(true, true, false, true));
    }

    @Test public void cacheOnlyOnceTheCardHasGoneAndOnlyWhileFresh() {
        assertEquals(GeminiCardPolicy.TapSource.CACHE, src(true, false, false, true));
        assertEquals(GeminiCardPolicy.TapSource.CACHE, src(false, false, false, true));
        assertEquals(GeminiCardPolicy.TapSource.NONE, src(true, false, false, false));
        assertEquals(GeminiCardPolicy.TapSource.NONE, src(false, false, false, false));
    }

    @Test public void geminiScanWithoutAnSmsCardDropsTheCache() {
        assertTrue(GeminiCardPolicy.clearCacheOnScan(true, false));
        assertFalse(GeminiCardPolicy.clearCacheOnScan(true, true));
        assertFalse("another app's window or no window never touches the cache",
                GeminiCardPolicy.clearCacheOnScan(false, false));
    }
}
