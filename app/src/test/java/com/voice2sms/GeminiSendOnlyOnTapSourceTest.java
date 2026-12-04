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

    @Test public void fireSendIntentHasExactlyTwoCallers_bothInTheSendTapBranch() throws Exception {
        String s = src();
        // the declaration plus the two Send-tap calls (cached data / tree scan via handleSendButtonFromTree)
        assertEquals("fireSendIntent( appears: declaration + cached-tap + tree-scan", 3, count(s, "fireSendIntent("));
        int tap = s.indexOf("if (isSmsCardSend) {");
        assertTrue(tap >= 0);
        int tapEnd = s.indexOf("private void tryCacheSmsCardData()");
        assertTrue("the cached-data send is inside the Send-tap branch",
                s.substring(tap, tapEnd).contains("fireSendIntent(cachedPhone, cachedBody)"));
        assertEquals("handleSendButtonFromTree is called only from the Send-tap branch",
                1, count(s.substring(0, s.indexOf("private void handleSendButtonFromTree()")), "handleSendButtonFromTree()"));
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
