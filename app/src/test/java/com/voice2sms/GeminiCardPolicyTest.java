package com.voice2sms;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** OD106: Gemini's title-less SMS card and the toast-only voice "Yes". */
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

    @Test public void geminiToastRightAfterTheCardIsAYes() {
        assertTrue(GeminiCardPolicy.isVoiceYes(true, true, true, 1_000, 60_000));
        assertTrue(GeminiCardPolicy.isVoiceYes(true, true, true, GeminiCardPolicy.YES_GRACE_MS, 60_000));
    }

    @Test public void aRealNotificationIsNotAYes() {
        assertFalse(GeminiCardPolicy.isVoiceYes(true, false, true, 1_000, 60_000));
    }

    @Test public void anotherAppsToastIsNotAYes() {
        assertFalse(GeminiCardPolicy.isVoiceYes(false, true, true, 1_000, 60_000));
    }

    @Test public void noCachedCardIsNotAYes() {
        assertFalse(GeminiCardPolicy.isVoiceYes(true, true, false, 1_000, 60_000));
    }

    @Test public void aToastLongAfterTheCardWentAwayIsNotAYes() {
        // Back on a card, then minutes later some other Gemini toast: must never send the old text.
        assertFalse(GeminiCardPolicy.isVoiceYes(true, true, true, GeminiCardPolicy.YES_GRACE_MS + 1, 60_000));
        assertFalse(GeminiCardPolicy.isVoiceYes(true, true, true, -1, 60_000));
    }

    @Test public void aToastRightAfterModifysSendtoIsNotAYes() {
        assertFalse(GeminiCardPolicy.isVoiceYes(true, true, true, 1_000, 500));
        assertFalse(GeminiCardPolicy.isVoiceYes(true, true, true, 1_000, GeminiCardPolicy.SENDTO_GUARD_MS));
    }
}
