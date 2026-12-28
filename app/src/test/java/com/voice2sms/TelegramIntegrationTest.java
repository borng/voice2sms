package com.voice2sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.voice2sms.telegram.TelegramRoute;
import com.voice2sms.telegram.TelegramRoutes;

import org.junit.Test;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Where Telegram routing meets 2.1.1's send paths (link decoding, watch, notices, smoke test). */
public class TelegramIntegrationTest {

    private static String code(String file) throws IOException {
        return read(Paths.get("src/main/java/com/voice2sms", file))
                .replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static String method(String src, String declaration) {
        int at = src.indexOf(declaration);
        assertTrue("missing " + declaration, at >= 0);
        return src.substring(at, src.indexOf("\n    }\n", at));
    }

    /** Gemini's Send tap: card text, smsto: link, SmsUriBody, Telegram link. */
    @Test public void theWholeTextReachesTelegram() throws Exception {
        TelegramRoute person = TelegramRoute.person("12125552368", null);
        for (String text : new String[]{"salt & pepper", "1+1=2", "100% sure", "a?b#c&body=d", "%26 stays",
                "two\nlines", "caf\u00e9 \ud83d\ude00", "https://example.com/?a=1&b=2"}) {
            String encoded = URLEncoder.encode(text, "UTF-8").replace("+", "%20"); // as Uri.encode
            String body = SmsUriBody.parse("%2B12125552368?body=" + encoded);
            assertEquals(text, body);
            URI link = new URI(TelegramRoutes.linkFor(person, body));
            assertEquals("/+12125552368", link.getPath());
            assertEquals("one parameter, no fragment", null, link.getRawFragment());
            assertTrue(link.getRawQuery().startsWith("text=") && !link.getRawQuery().contains("&"));
            assertEquals(text, URLDecoder.decode(link.getRawQuery().substring(5), "UTF-8"));
        }
    }

    /** Both Google Voice routes (WebView, native app) start in launchWebView. */
    @Test public void routingIsDecidedBeforeAnyGoogleVoicePath() throws IOException {
        String src = code("SmsHandlerActivity.java");
        String h = method(src, "private void handleSmsIntent(");
        int route = h.indexOf("if (routeToTelegram(recipient, body))");
        assertTrue(route > 0 && route < h.indexOf("launchWebView("));
        assertTrue(h.substring(route, h.indexOf("launchWebView(")).contains("return;"));
        assertFalse(h.contains("NativeComposeLauncher.start("));
        assertTrue(method(src, "private void launchWebView(").contains("NativeComposeLauncher.start("));
        assertEquals("one native start", 2, src.split("NativeComposeLauncher\\.start\\(", -1).length);
    }

    @Test public void aStoppedMessageLeavesANotice() throws IOException {
        String src = code("SmsHandlerActivity.java");
        String r = method(src, "private boolean routeToTelegram(");
        assertTrue(r.contains("TelegramRouting.Target.PLACEHOLDER"));
        assertTrue(r.contains("TelegramRouting.Target.NO_TELEGRAM"));
        assertTrue(r.contains("TelegramRouting.Target.CONTACT_PROBLEM"));
        assertEquals("every stop", 5, r.split("noticed = notSent\\(", -1).length);
        assertTrue("a toast alone loses a confirmed message",
                method(src, "private boolean notSent(").contains("TelegramNotices.notSent("));
    }

    /** A watch message can't wait for a tap in Telegram, and its notice must name the same app. */
    @Test public void theWatchSkipsThePeopleSwitch() throws IOException {
        assertTrue(method(code("SmsHandlerActivity.java"), "private boolean routeToTelegram(")
                .contains("allowsPeople(fromWatch, asText, body)"));
        assertTrue(code("wear/WearSmsListenerService.java").contains("forNumber(this, req.phone, false)"));
        assertTrue("a review opened from a watch notice too",
                method(code("wear/WearSmsListenerService.java"), "private Intent buildReviewIntent(")
                        .contains("putExtra(EXTRA_WEAR_REQUEST_ID"));
    }

    /** The link opens in the installed build only, so another build's entries must not count. */
    @Test public void onlyTheInstalledTelegramsLiveEntriesCount() throws IOException {
        String r = method(code("telegram/TelegramRouter.java"), "static Result person(");
        assertTrue(r.contains("TelegramSendSession.installedPackage(ctx)"));
        String p = method(code("telegram/ContactRoutes.java"), "static TelegramRoute person(");
        assertTrue(p.contains("new String[]{telegramPackage, PROFILE,"));
        assertTrue(p.contains("DELETED + \"=0 AND \""));
    }

    /** Someone Telegram can't open (a privacy setting, say) must still be reachable by text. */
    @Test public void aPersonTelegramCantOpenCanBeTexted() throws IOException {
        String s = code("telegram/TelegramSendSession.java");
        assertTrue(method(s, "private void evaluate(").contains("} else if (route.fromContacts) {\n                giveUp();"));
        assertTrue(method(s, "private void notSent(").contains("route.fromContacts"));
        String give = method(s, "private void giveUp(");
        assertTrue(give.contains("copyToClipboard();") && give.contains("notSent("));
        String n = code("telegram/TelegramNotices.java");
        assertTrue(n.contains("if (canText) {") && n.contains("addCategory(CATEGORY_AS_TEXT)"));
        String r = method(code("SmsHandlerActivity.java"), "private boolean routeToTelegram(");
        assertTrue("the open attempt must not post Not sent later",
                r.contains("TelegramSendSession.stopFor(recipient, body);"));
    }

    /** SmsHandlerActivity is exported: another app must not take down a watch notice. */
    @Test public void onlyOurOwnWatchIntentSettlesTheWatchNotice() throws IOException {
        String r = method(code("SmsHandlerActivity.java"), "private boolean routeToTelegram(");
        int auth = r.indexOf("AutoSendAuth.isAuthorized(");
        assertTrue(auth >= 0 && auth < r.indexOf("wear_request_id"));
    }

    @Test public void theSessionsNoticeIsUpBeforeTelegramOpens() throws IOException {
        String s = code("telegram/TelegramSendSession.java");
        String start = method(s, "public static boolean start(");
        int notice = start.indexOf("TelegramNotices.opening(");
        assertTrue("covers a lock, a timeout and the death of this process",
                notice > 0 && notice < start.indexOf(".fire()"));
        assertTrue("a replaced message says so", start.contains("\"A newer message took over.\""));
        assertEquals("taken down in one place: the text is in the box", 2,
                s.split("TelegramNotices\\.cancel\\(", -1).length);
        assertTrue(method(s, "private void ready(").contains("TelegramNotices.cancel("));
    }

    @Test public void aGroupsTitleIsReadOnlyAfterItsLinkOpened() throws IOException {
        String e = method(code("telegram/TelegramSendSession.java"), "private void evaluate(");
        int group = e.indexOf("if (route.typesText())"); // groups, and chats opened by id
        int right = e.indexOf("isTargetChat(");
        assertTrue(group > 0 && group < right);
        assertTrue(e.substring(group, right).contains("if (sawLock && unlockFires < MAX_UNLOCK_FIRES)"));
        assertTrue(e.substring(group, right).contains("< GROUP_OPEN_MS) return;"));
    }

    /** A quick Send empties the box; a late look would fill it again. */
    @Test public void thePersonsFilledBoxIsSeenBeforeTheDebounce() throws IOException {
        String e = method(code("telegram/TelegramSendSession.java"), "public static void onTelegramEvent(");
        assertTrue(e.indexOf("s.filledByLink()") > 0 && e.indexOf("s.filledByLink()") < e.indexOf("postDelayed("));
    }

    /**
     * Telegram's lock swallows the link. If the chat open before it holds the same unsent text
     * ("on my way" to Ann, then to Bob), that text must not count as Bob's: the link is opened
     * again and the notice stays. At once, and only once: a later look could find the box empty
     * after the user's Send and fill it again.
     */
    @Test public void theSameTextInTheChatBehindALockIsNotOurs() throws IOException {
        String s = code("telegram/TelegramSendSession.java");
        for (String m : new String[]{"private boolean filledByLink(", "private void handleComposer("}) {
            String b = method(s, m);
            int lock = b.indexOf("sawLock) reopenUnconfirmed();");
            assertTrue(m, lock > 0 && lock < b.indexOf("else ready();"));
            assertTrue(m, b.indexOf("finish();", lock) > 0);
        }
        assertTrue(method(s, "private boolean filledByLink(").contains("if (showsPasscodeScreen(root)) {"));
        String r = method(s, "private void reopenUnconfirmed(");
        assertTrue(r.contains("fire();") && r.contains("TelegramNotices.unconfirmed("));
        assertFalse(r.contains("cancel("));
    }

    /** Its own tag: an auto-send notice with the same id is neither replaced nor taken down. */
    @Test public void telegramNoticesHaveTheirOwnSlots() throws IOException {
        String n = code("telegram/TelegramNotices.java");
        assertTrue(n.contains("nm.notify(TAG, id,"));
        assertTrue(n.contains("nm.cancel(TAG, id("));
        assertFalse(n.contains("AutoSendNotices.cancel("));
    }

    /** After an unlock, the chat on screen is whatever was open before, not the recipient's. */
    @Test public void anotherChatsDraftIsNeverOfferedAsTheRecipients() throws IOException {
        String e = method(code("telegram/TelegramSendSession.java"), "private void evaluate(");
        String draft = e.substring(e.indexOf("if (!isEmptyBox("), e.indexOf("} else if (backs"));
        assertTrue(draft.contains("if (!sawLock)"));
        assertTrue(draft.contains("notSent("));
        assertFalse(draft.contains("then tap Send"));
    }

    /** Every way a session gives up keeps the message: clipboard and notice go together. */
    @Test public void everyGiveUpLeavesANotice() throws IOException {
        String s = code("telegram/TelegramSendSession.java");
        for (String m : new String[]{"private void check(", "private void evaluate(", "private void handleComposer("}) {
            String b = method(s, m);
            assertEquals(m, b.split("copyToClipboard\\(", -1).length, b.split("notSent\\(", -1).length);
        }
    }

    @Test public void telegramNoticesNeverCarryAnAutoSend() throws IOException {
        String n = code("telegram/TelegramNotices.java");
        assertFalse(n.contains("AutoSendAuth"));
        assertFalse(n.contains("force_auto_send"));
        assertFalse(n.contains("EXTRA_FORCE_AUTO_SEND"));
        assertFalse("no number or text in logs", n.contains("Log."));
    }

    @Test public void watchNoticesNameTheAppTheMessageGoesTo() throws IOException {
        String w = code("wear/WearSmsListenerService.java");
        assertTrue(method(w, "private boolean postSendNotification(").contains("goesToTelegram(req)"));
        assertTrue(method(w, "private boolean postReviewNotification(").contains("goesToTelegram(req)"));
    }

    /** The crash canary texted a 555-01xx number, which no longer reaches the WebView. */
    @Test public void theCrashCanaryStillReachesGoogleVoice() throws IOException {
        String sh = read(Paths.get("../tests/smoke/test-sms-intent.sh"));
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("RECIPIENT=\"\\$\\{RECIPIENT:-([^}]+)\\}\"").matcher(sh);
        assertTrue(m.find());
        assertFalse(com.voice2sms.telegram.PhoneKey.isPlaceholder(m.group(1)));
    }
}
