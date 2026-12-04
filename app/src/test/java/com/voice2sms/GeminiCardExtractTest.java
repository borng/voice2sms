package com.voice2sms;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import org.junit.Test;

/** Gemini's SMS card: phone and body (deliver, S22 AC8: the number shown twice). */
public class GeminiCardExtractTest {

    @Test public void contactCard() {
        assertArrayEquals(new String[]{"+15551234567", "Hello"}, GeminiSmsInterceptService.pickPhoneAndBody(
                Arrays.asList("Voice2SMS", "Jane Doe", "Mobile . +15551234567", "Hello")));
    }

    @Test public void numberShownTwiceNeverBecomesTheBody() {
        assertArrayEquals(new String[]{"+15551234567", "Undo test."}, GeminiSmsInterceptService.pickPhoneAndBody(
                Arrays.asList("Voice2SMS", "+15551234567", "+15551234567", "Undo test.")));
    }

    @Test public void noBodyIsNull() {
        assertArrayEquals(new String[]{"+15551234567", null}, GeminiSmsInterceptService.pickPhoneAndBody(
                Arrays.asList("+15551234567", "+15551234567")));
    }

    @Test public void noPhone() {
        assertNull(GeminiSmsInterceptService.pickPhoneAndBody(Arrays.asList("Voice2SMS", "5551234567", "Hi")));
    }
}
