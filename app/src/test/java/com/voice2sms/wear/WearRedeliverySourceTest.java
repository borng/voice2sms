package com.voice2sms.wear;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** How WearSmsListenerService acts on {@link WearRequestLog}'s decision (no device needed). */
public class WearRedeliverySourceTest {

    private static String service() throws IOException {
        return new String(Files.readAllBytes(
                Paths.get("src/main/java/com/voice2sms/wear/WearSmsListenerService.java")),
                StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    private static String method(String src, String declaration) {
        int at = src.indexOf(declaration);
        assertTrue("missing " + declaration, at >= 0);
        int end = src.indexOf("\n    }\n", at);
        return src.substring(at, end);
    }

    private static int count(String s, String needle) {
        return s.split(java.util.regex.Pattern.quote(needle), -1).length - 1;
    }

    @Test public void theRequestIsRecordedBeforeAnythingIsLaunched() throws IOException {
        String h = method(service(), "private void handleRequest(");
        int claim = h.indexOf(".claim(");
        int build = h.indexOf("buildSendIntent(");
        assertTrue(claim > 0 && build > claim);
        assertTrue("every non-SEND decision returns before the auto-send intent is built",
                h.substring(claim, build).contains("if (decision != WearRequestLog.Decision.SEND)"));
    }

    @Test public void onlyTheFirstDeliveryCanBuildAnAutoSend() throws IOException {
        String s = service();
        assertEquals("declaration + one call", 2, count(s, "buildSendIntent("));
        assertEquals(1, count(s, "EXTRA_FORCE_AUTO_SEND"));
        assertEquals(1, count(s, "AutoSendAuth.attach("));
        for (String m : new String[]{"private Intent buildReviewIntent(", "private void showForReview("}) {
            String body = method(s, m);
            assertFalse(m, body.contains("FORCE_AUTO_SEND"));
            assertFalse(m, body.contains("AutoSendAuth"));
            assertFalse(m, body.contains("buildSendIntent"));
        }
    }

    @Test public void aMessageNobodyWasShownIsNotConsumed() throws IOException {
        String r = method(service(), "private void showForReview(");
        assertTrue(r.contains(".reviewed(req.requestId, shown)"));
        assertTrue(r.contains("if (shown) consumeDataItem(dataItemUri)"));
        String h = method(service(), "private void handleRequest(");
        assertTrue("a blocked launch without a notification is kept too",
                h.contains("if (!launched && !posted)"));
    }

    @Test public void theFallbackNoticeDoesNotDependOnTheSentNoticeSetting() throws IOException {
        // That setting hides "Sent"; a blocked launch without this notice would lose the message.
        assertFalse(service().contains("show_autosend_notification"));
    }

    @Test public void notSentNoticesCannotOverwriteEachOther() throws IOException {
        String p = method(service(), "private boolean postReviewNotification(");
        assertTrue("tagged with the request id",
                p.contains("post(req, reviewIntent, req.requestId, \"Watch message not sent\""));
    }

    @Test public void aRateLimitedMessageIsShown() throws IOException {
        String h = method(service(), "private void handleRequest(");
        String limited = h.substring(h.indexOf("if (!allowRate("));
        assertTrue(limited.substring(0, limited.indexOf("return;")).contains("showForReview("));
    }
}
