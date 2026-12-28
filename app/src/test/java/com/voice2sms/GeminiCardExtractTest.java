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

    /** "Text 212-555-2368 saying ...": the heading is the number, with no '+' (Pixel, 2026-12-17). */
    @Test public void aPlainNumberInTheHeadingIsTheRecipient() {
        for (String shown : new String[]{"212-555-2368", "(212) 555-2368", "212.555.2368", "2125552368",
                "1 212-555-2368", "+1 (212) 555-2368"}) {
            assertArrayEquals(shown, new String[]{"+12125552368", "Salt & pepper"},
                    GeminiSmsInterceptService.pickPhoneAndBody(Arrays.asList("Voice2SMS", shown, "Salt & pepper")));
        }
    }

    @Test public void aNumberInTheMessageNeverReplacesTheHeadingsRecipient() {
        assertArrayEquals(new String[]{"+12125552368", "Call +13105552368"}, GeminiSmsInterceptService.pickPhoneAndBody(
                Arrays.asList("Voice2SMS", "212-555-2368", "Call +13105552368")));
        assertArrayEquals(new String[]{"+12125552368", "310-555-2368"}, GeminiSmsInterceptService.pickPhoneAndBody(
                Arrays.asList("Voice2SMS", "212-555-2368", "+12125552368", "310-555-2368")));
    }

    private static String[] pick(String... lines) {
        return GeminiSmsInterceptService.pickPhoneAndBody(Arrays.asList(lines));
    }

    /** A contact saved without a name: the "Mobile" line is never the message. */
    @Test public void aNumberHeadingWithALabelledNumberBelow() {
        for (String h : new String[]{"(212) 555-2368", "+12125552368", "+1 212-555-2368"}) {
            assertArrayEquals(h, new String[]{"+12125552368", "Hello"},
                    pick("Voice2SMS", h, "Mobile \u2022 +12125552368", "Hello"));
        }
        assertArrayEquals("the labelled number is the one Gemini texts", new String[]{"+13105552368", "Hello"},
                pick("Voice2SMS", "(212) 555-2368", "Mobile \u2022 +13105552368", "Hello"));
    }

    @Test public void anUnknownLineIsNeverSentAsTheMessage() {
        assertNull(pick("Voice2SMS", "212-555-2368", "Mobile", "Hello"));
        assertNull(pick("Voice2SMS", "212-555-2368", "Unknown", "Call +13105552368"));
        assertNull(pick("Voice2SMS", "212-555-2368"));
        assertNull(pick("Voice2SMS", "212-555-2368", "212-555-2368"));
    }

    /** The message's number must not become the recipient when the heading can't be read. */
    @Test public void anUnreadableNumberHeadingStopsTheCard() {
        for (String h : new String[]{"555-2368", "+64 6 463 1234", "020 7946 0958"}) {
            assertNull(h, pick("Voice2SMS", h, "Call +13105552368"));
        }
        assertArrayEquals(new String[]{"+6464631234", "Hi"}, pick("Voice2SMS", "+6464631234", "Hi"));
    }

    @Test public void unicodeSeparatorsInTheHeadingAreRead() {
        assertArrayEquals(new String[]{"+12125552368", "Hi"},
                pick("Voice2SMS", "\u202A(212)\u00A0555\u20112368\u202C", "Hi"));
    }

    /** An older card still on screen must not be sent in place of the tapped one. */
    @Test public void twoCardsAtOnceAreNeverGuessed() {
        assertNull(pick("Voice2SMS", "212-555-2368", "Old", "Voice2SMS", "Jane Doe", "Mobile \u2022 +13105552368", "New"));
        assertNull(pick("Voice2SMS", "Jane Doe", "Mobile \u2022 +13105552368", "Old",
                "Voice2SMS", "Jane Doe", "Mobile \u2022 +13105552368", "New"));
    }

    /** Only the heading of our own card: anywhere else a plain number may be the message or an address. */
    @Test public void aPlainNumberElsewhereIsNotARecipient() {
        assertNull(GeminiSmsInterceptService.pickPhoneAndBody(Arrays.asList("Voice2SMS", "Jane Doe", "212-555-2368")));
        assertNull(GeminiSmsInterceptService.pickPhoneAndBody(Arrays.asList("Phone", "212-555-2368", "Call")));
        assertNull(GeminiSmsInterceptService.pickPhoneAndBody(Arrays.asList("Voice2SMS", "Order 2125552368", "Hi")));
        assertNull(GeminiSmsInterceptService.pickPhoneAndBody(Arrays.asList("Voice2SMS")));
        assertNull(GeminiSmsInterceptService.pickPhoneAndBody(Arrays.asList("Voice2SMS", null, "Hi")));
    }

    @Test public void noPhone() {
        assertNull(GeminiSmsInterceptService.pickPhoneAndBody(Arrays.asList("Voice2SMS", "5551234567", "Hi")));
    }
}
