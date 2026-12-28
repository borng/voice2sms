package com.voice2sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;

/**
 * OD106/OD107: the Gemini interceptor sends only after a Send tap. A card that goes away (Back,
 * Home, or a voice "Yes", which look the same) and any notification or toast never send.
 */
public class GeminiSendOnlyOnTapSourceTest {

    private static String src() throws Exception {
        return new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/voice2sms/GeminiSmsInterceptService.java")), StandardCharsets.UTF_8);
    }

    private static int count(String s, String needle) {
        int n = 0;
        for (int i = s.indexOf(needle); i >= 0; i = s.indexOf(needle, i + 1)) n++;
        return n;
    }

    @Test public void fireSendIntentHasExactlyTwoCallers_bothInTheSendTap() throws Exception {
        String s = src();
        // the declaration plus the two calls in handleSendTap (live card / fresh cache)
        assertEquals("fireSendIntent( appears: declaration + live + cache", 3, count(s, "fireSendIntent("));
        int tap = s.indexOf("private void handleSendTap() {");
        int tapEnd = s.indexOf("private static final class LiveCard");
        assertTrue(tap >= 0 && tapEnd > tap);
        assertEquals("both sends are in handleSendTap", 2, count(s.substring(tap, tapEnd), "fireSendIntent("));
        assertEquals("handleSendTap is called once, from the Send-tap branch", 1,
                count(s.substring(0, tap), "handleSendTap()"));
        int branch = s.indexOf("if (isSmsCardSend) {");
        assertTrue(branch >= 0 && s.indexOf("handleSendTap()", branch) - branch < 60);
    }

    /** OD108: the tap decides from GeminiCardPolicy.sendSource, and only Gemini's window is read. */
    @Test public void sendTapUsesTheLiveCardPolicyAndReadsOnlyGemini() throws Exception {
        String s = src();
        int tap = s.indexOf("private void handleSendTap() {");
        assertTrue(s.substring(tap, s.indexOf("private static final class LiveCard"))
                .contains("GeminiCardPolicy.sendSource("));
        int r = s.indexOf("private LiveCard readGeminiCard() {");
        String read = s.substring(r, s.indexOf("private void tryCacheSmsCardData()"));
        assertTrue(read.contains("GEMINI_PACKAGE.contentEquals(pkg)"));
        assertEquals("getRootInActiveWindow only in readGeminiCard", 1, count(s, "getRootInActiveWindow()"));
    }

    @Test public void notificationBranchNeverSends() throws Exception {
        String s = src();
        int n = s.indexOf("if (eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {");
        int end = s.indexOf("NativeComposeDriver.get().onEvent(event);");
        assertTrue(n >= 0 && end > n);
        assertFalse(s.substring(n, end).contains("fireSendIntent"));
    }

    @Test public void noWatchdogAndNoTitleLookup() throws Exception {
        String s = src();
        assertFalse(s.contains("watchdog"));
        assertFalse(s.contains("checkVoiceConfirmPath"));
        assertFalse(s.contains("floaty_title_text"));
        assertFalse("no null-source click treated as Send", s.contains("treating as Send"));
    }
}
