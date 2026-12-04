package com.voice2sms;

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
}
