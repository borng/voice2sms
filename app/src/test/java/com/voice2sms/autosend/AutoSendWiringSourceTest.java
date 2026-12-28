package com.voice2sms.autosend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Acceptance AC7 (source half) and R9-R11 / OD51, OD74, OD76-OD80, OD84, OD85, OD89, OD91, OD92:
 * the wiring of the voice auto-send countdown into the WebView, inject.js, the notifications and
 * the Wear fallback. Source-level checks (no Android runtime on the JVM test classpath).
 *
 * <p>"Auto-send corpus" = the files the Phase 2.1 wiring may live in: everything under
 * {@code com/voice2sms/autosend/}, {@code AutoSendNotifier}, {@code GVoiceWebViewActivity},
 * {@code Voice2SmsApplication}, the Wear listener, {@code res/values/autosend_*.xml} and
 * {@code res/layout/*.xml} (comments stripped). Gradle runs :app tests with cwd = app/.
 */
public class AutoSendWiringSourceTest {

    static final Path MAIN = Paths.get("src/main");
    static final Path JAVA = MAIN.resolve("java/com/voice2sms");
    static final Path INJECT_JS = MAIN.resolve("assets/inject.js");
    static final Path ACTIVITY = JAVA.resolve("GVoiceWebViewActivity.java");
    static final Path SMS_HANDLER = JAVA.resolve("SmsHandlerActivity.java");
    static final Path WEAR = JAVA.resolve("wear/WearSmsListenerService.java");
    static final Path STRINGS = MAIN.resolve("res/values/strings.xml");

    /** inject.js top-level functions on the base of this node (feature/native-compose @ a9ebf93). */
    private static final Set<String> BASE_FUNCTIONS = new HashSet<>(Arrays.asList(
            "_v2sGetZoneFromTask", "_v2sGetAngularZone", "_v2sFindAngularZoneGlobal", "voice2sms",
            "_v2sScheduledHolds", "_v2sScheduledSet", "v2sScheduledClear", "v2sScheduledRestoreDraft",
            "v2sScheduledCompose", "_v2sScheduledOwnThreadItem", "_v2sScheduledNewMessage", "sendImageToGV",
            "_v2sIsComposer", "_v2sIsPlainEnter", "_v2sInsertNewline", "v2sInstallEnterNewline",
            "v2sSendLaterInit", "_v2sSlE164FromItemId", "_v2sSlPageE164", "_v2sSlChipFieldE164",
            "_v2sSlRecipientChipScope", "_v2sSlChipLabelText", "_v2sSlNewComposeChip", "_v2sSlChipDigits",
            "_v2sSlThreadE164", "_v2sSlComposer", "_v2sSlHasDraft", "_v2sSlSetInputValue", "_v2sSlTick",
            "_v2sSlTickSoon", "_v2sSlFollowUp", "_v2sSlRefreshChip", "_v2sSlSchedule", "_v2sSlComposeRow",
            "_v2sSlSendButton", "_v2sSlOverlaps", "_v2sSlLayout", "_v2sSlCreateTab", "_v2sSlCreateChip",
            "_v2sSlChipTap", "_v2sSlCapture", "_v2sSlShowBar", "_v2sSlHideBar", "_v2sSlOnUndoTap",
            "_v2sSlThreadTitle", "_v2sSlNoteThreadTitle", "_v2sSlConfirmedName", "_v2sSlHasLetter",
            "_v2sSlScrapeDirectory", "_v2sSlItemE164", "_v2sSlReadBubbles", "_v2sSlClassWords",
            "_v2sSlBubbleDirection", "_v2sSlBubbleFailed", "_v2sSlBubbleSending", "_v2sSlBubbleStatus",
            "_v2sSlHoldsMessageText", "_v2sSlInMessageText", "_v2sSlLegacyDirection", "_v2sSlBubbleTime"));

    // ------------------------------------------------------------------ helpers

    static String read(Path p) throws IOException {
        assertTrue("missing " + p, Files.exists(p));
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    /** Strips Java/JS block and line comments (keeps "//" inside string literals such as URLs). */
    static String stripCode(String s) {
        s = s.replaceAll("(?s)/\\*.*?\\*/", "");
        return s.replaceAll("(?m)(^|[^:\"'\\\\])//.*$", "$1");
    }

    static String stripXml(String s) {
        return s.replaceAll("(?s)<!--.*?-->", "");
    }

    static String readStripped(Path p) throws IOException {
        String s = read(p);
        return p.toString().endsWith(".xml") ? stripXml(s) : stripCode(s);
    }

    /** Index just past the brace block that opens at or after {@code from}. */
    static int closingBrace(String src, int from) {
        int open = src.indexOf('{', from);
        assertTrue("no opening brace after " + from, open >= 0);
        int depth = 0;
        for (int i = open; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i + 1;
        }
        throw new AssertionError("unbalanced braces from " + open);
    }

    /** Body of the Java method whose header matches {@code headerRegex} (first match). */
    static String javaMethod(String src, String headerRegex) {
        Matcher m = Pattern.compile(headerRegex).matcher(src);
        assertTrue("method not found: " + headerRegex, m.find());
        return src.substring(m.start(), closingBrace(src, m.end() - 1));
    }

    /** Body of the top-level JS function {@code name}, or null when absent. */
    static String jsFunction(String src, String name) {
        Matcher m = Pattern.compile("(?m)^function " + Pattern.quote(name) + "\\s*\\(").matcher(src);
        if (!m.find()) return null;
        return src.substring(m.start(), closingBrace(src, m.end()));
    }

    static List<String> topLevelFunctions(String src) {
        Matcher m = Pattern.compile("(?m)^function ([A-Za-z0-9_$]+)\\s*\\(").matcher(src);
        List<String> out = new ArrayList<>();
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** The source text of the Java method that encloses {@code index}. */
    static String enclosingMethod(String src, int index) {
        Pattern header = Pattern.compile(
                "(?m)^\\s*(?:@\\w+\\s+)*(?:(?:public|protected|private|static|final|synchronized)\\s+)*"
                        + "([\\w<>\\[\\], .]+)\\s+(\\w+)\\s*\\([^;{)]*\\)\\s*(?:throws [\\w., ]+)?\\{");
        Set<String> keywords = new HashSet<>(Arrays.asList(
                "if", "for", "while", "switch", "catch", "synchronized", "try", "do", "return", "new", "else"));
        Matcher m = header.matcher(src);
        int best = -1, bestEnd = -1;
        while (m.find() && m.start() < index) {
            if (keywords.contains(m.group(2))
                    || Pattern.compile("\\b(?:new|return|else|throw)\\b").matcher(m.group(1)).find()) continue;
            int end = closingBrace(src, m.end() - 1);
            if (end > index) { best = m.start(); bestEnd = end; }
        }
        assertTrue("no method encloses index " + index, best >= 0);
        return src.substring(best, bestEnd);
    }

    static List<Path> autosendCorpus() throws IOException {
        List<Path> out = new ArrayList<>();
        Path pkg = JAVA.resolve("autosend");
        if (Files.isDirectory(pkg)) {
            try (Stream<Path> s = Files.walk(pkg)) {
                out.addAll(s.filter(p -> p.toString().endsWith(".java")).sorted().collect(Collectors.toList()));
            }
        }
        out.add(JAVA.resolve("AutoSendNotifier.java"));
        out.add(ACTIVITY);
        out.add(JAVA.resolve("Voice2SmsApplication.java"));
        out.add(WEAR);
        try (Stream<Path> s = Files.list(MAIN.resolve("res/values"))) {
            out.addAll(s.filter(p -> p.getFileName().toString().startsWith("autosend_")
                    && p.toString().endsWith(".xml")).sorted().collect(Collectors.toList()));
        }
        try (Stream<Path> s = Files.list(MAIN.resolve("res/layout"))) {
            out.addAll(s.filter(p -> p.toString().endsWith(".xml")).sorted().collect(Collectors.toList()));
        }
        return out;
    }

    static String corpusText() throws IOException {
        StringBuilder b = new StringBuilder();
        for (Path p : autosendCorpus()) b.append(readStripped(p)).append('\n');
        return b.toString();
    }

    /** Java files of the corpus whose stripped source contains {@code needle}. */
    static List<Path> javaFilesContaining(String needle) throws IOException {
        List<Path> out = new ArrayList<>();
        for (Path p : autosendCorpus()) {
            if (p.toString().endsWith(".java") && readStripped(p).contains(needle)) out.add(p);
        }
        return out;
    }

    static String allJavaContaining(String needle) throws IOException {
        List<Path> files = javaFilesContaining(needle);
        assertFalse("no auto-send source file contains " + needle, files.isEmpty());
        StringBuilder b = new StringBuilder();
        for (Path p : files) b.append(readStripped(p)).append('\n');
        return b.toString();
    }

    // ------------------------------------------------------------------ inject.js (R9, AC7)

    @Test
    public void injectJs_definesArmAndFireAsTopLevelFunctions() throws IOException {
        String js = read(INJECT_JS);
        assertTrue("top-level function v2sAutoSendArm(id, phone, body)",
                Pattern.compile("(?m)^function v2sAutoSendArm\\s*\\(\\s*id\\s*,\\s*phone\\s*,\\s*body\\s*\\)")
                        .matcher(js).find());
        assertTrue("top-level function v2sAutoSendFire(id)",
                Pattern.compile("(?m)^function v2sAutoSendFire\\s*\\(\\s*id\\s*\\)").matcher(js).find());
    }

    @Test
    public void injectJs_fireClicksOnce_hasNoRetryTimer_andReportsBothOutcomes() throws IOException {
        String fire = jsFunction(stripCode(read(INJECT_JS)), "v2sAutoSendFire");
        assertNotNull("v2sAutoSendFire missing", fire);
        Matcher clicks = Pattern.compile("\\.click\\s*\\(").matcher(fire);
        int n = 0;
        while (clicks.find()) n++;
        assertEquals("v2sAutoSendFire has exactly one .click( (Send, once)", 1, n);
        for (String timer : new String[] {"setTimeout", "setInterval", "requestAnimationFrame"}) {
            assertFalse("v2sAutoSendFire must not schedule a retry (" + timer + ")", fire.contains(timer));
        }
        assertFalse("v2sAutoSendFire must not reuse voice2sms()'s retrying clickSend", fire.contains("clickSend("));
        assertFalse("v2sAutoSendFire must not call voice2sms(", Pattern.compile("\\bvoice2sms\\s*\\(").matcher(fire).find());
        assertTrue("logs '[Voice2SMS] Clicking send'", fire.contains("[Voice2SMS] Clicking send"));
        assertTrue("logs '[Voice2SMS] Could not find send button'",
                fire.contains("[Voice2SMS] Could not find send button"));
        assertTrue("reports V2SBridge.autoSendClicked", fire.contains("autoSendClicked("));
        assertTrue("reports V2SBridge.autoSendFailed", fire.contains("autoSendFailed("));
    }

    @Test
    public void injectJs_fireIsTheOnlyNewCodePathThatClicks() throws IOException {
        String js = stripCode(read(INJECT_JS));
        List<String> fns = topLevelFunctions(js);
        assertTrue("v2sAutoSendFire is defined", fns.contains("v2sAutoSendFire"));
        assertTrue("v2sAutoSendArm is defined", fns.contains("v2sAutoSendArm"));
        for (String name : fns) {
            if (BASE_FUNCTIONS.contains(name) || name.equals("v2sAutoSendFire")) continue;
            String body = jsFunction(js, name);
            assertFalse("new function " + name + " clicks (only v2sAutoSendFire may click Send)",
                    Pattern.compile("\\.click\\s*\\(").matcher(body).find());
            assertFalse("new function " + name + " reaches voice2sms()'s clickSend", body.contains("clickSend("));
        }
    }

    @Test
    public void injectJs_armReportsReadyWithThePageNonce() throws IOException {
        String arm = jsFunction(stripCode(read(INJECT_JS)), "v2sAutoSendArm");
        assertNotNull("v2sAutoSendArm missing", arm);
        assertTrue("arm reports V2SBridge.autoSendReady", arm.contains("autoSendReady("));
        assertFalse("arm never clicks", Pattern.compile("\\.click\\s*\\(").matcher(arm).find());
    }

    // ------------------------------------------------------------------ injectComposer (R9, AC7)

    @Test
    public void injectComposer_neverPassesATrueAutoSendToVoice2sms_andArms() throws IOException {
        String act = stripCode(read(ACTIVITY));
        String ic = javaMethod(act, "(?m)^\\s*(?:private|public|protected)?\\s*void injectComposer\\s*\\(\\s*\\)\\s*\\{");
        Matcher calls = Pattern.compile("voice2sms\\(").matcher(ic);
        int seen = 0;
        while (calls.find()) {
            seen++;
            int end = ic.indexOf(';', calls.end());
            assertTrue("unterminated voice2sms( statement", end > 0);
            String stmt = ic.substring(calls.start(), end);
            assertFalse("voice2sms( must not take the autoSend flag: " + stmt,
                    Pattern.compile("\\b(?:regularAutoSend|autoSend)\\b").matcher(stmt).find());
            assertTrue("voice2sms( is passed a literal false autoSend: " + stmt, stmt.contains("false"));
        }
        assertTrue("injectComposer still composes through voice2sms(", seen >= 1);
        assertTrue("injectComposer arms the page with v2sAutoSendArm(", ic.contains("v2sAutoSendArm("));
    }

    @Test
    public void nativeFire_isGatedByAutoSendGateAndActivityAlive() throws IOException {
        int files = 0;
        try (Stream<Path> s = Files.walk(JAVA)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).collect(Collectors.toList())) {
                String src = stripCode(read(p));
                int i = src.indexOf("v2sAutoSendFire(");
                if (i < 0) continue;
                files++;
                while (i >= 0) {
                    String m = enclosingMethod(src, i);
                    assertTrue(p.getFileName() + ": the v2sAutoSendFire evaluate checks isActivityAlive()",
                            m.contains("isActivityAlive()"));
                    assertTrue(p.getFileName() + ": the native fire is gated by AutoSendGate.mayFire(",
                            src.contains("AutoSendGate.mayFire("));
                    i = src.indexOf("v2sAutoSendFire(", i + 1);
                }
            }
        }
        assertTrue("some native code evaluates v2sAutoSendFire(", files >= 1);
    }

    // ------------------------------------------------------------------ bridge (R9, AC7)

    private static String classBlock(String act, String header) {
        int i = act.indexOf(header);
        assertTrue(header + " not found", i >= 0);
        return act.substring(i, closingBrace(act, i));
    }

    @Test
    public void v2sBridge_declaresTheThreeAutoSendMethods_eachCheckingTheNonce() throws IOException {
        String act = stripCode(read(ACTIVITY));
        String bridge = classBlock(act, "private class V2SBridge");
        String[][] sigs = {
                {"autoSendReady", "String\\s+nonce\\s*,\\s*String\\s+id"},
                {"autoSendClicked", "String\\s+nonce\\s*,\\s*String\\s+id"},
                {"autoSendFailed", "String\\s+nonce\\s*,\\s*String\\s+id\\s*,\\s*String\\s+reason"}};
        for (String[] s : sigs) {
            Matcher m = Pattern.compile("@JavascriptInterface\\s+public\\s+\\w+\\s+" + s[0]
                    + "\\s*\\(\\s*" + s[1] + "\\s*\\)\\s*\\{").matcher(bridge);
            assertTrue("V2SBridge declares @JavascriptInterface " + s[0] + "(" + s[1] + ")", m.find());
            String body = bridge.substring(m.start(), closingBrace(bridge, m.end() - 1));
            assertTrue("V2SBridge." + s[0] + " checks the live nonce (BRIDGE_NONCE.accepts(nonce))",
                    body.contains("BRIDGE_NONCE.accepts(nonce)"));
        }
    }

    @Test
    public void pageBridge_forwardsTheThreeAutoSendMethods() throws IOException {
        String act = stripCode(read(ACTIVITY));
        String page = classBlock(act, "static final class PageBridge");
        for (String name : new String[] {"autoSendReady", "autoSendClicked", "autoSendFailed"}) {
            assertTrue("PageBridge declares " + name,
                    Pattern.compile("@JavascriptInterface\\s+public\\s+final\\s+\\w+\\s+" + name + "\\s*\\(")
                            .matcher(page).find());
            assertTrue("PageBridge." + name + " forwards to the live V2SBridge", page.contains("b." + name + "("));
        }
    }

    // ------------------------------------------------------------------ lifecycle (R9, OD80)

    @Test
    public void undo_turnsTheComposeIntoReview() throws IOException {
        // OD95: Undo releases the request in AutoSendRun; a later injection then fills a review
        // compose (regularAutoSend itself keeps its two pinned assignments, AutoSendCollisionTest).
        String act = stripCode(read(ACTIVITY));
        String inject = javaMethod(act, "private void injectComposer\\s*\\(\\s*\\)\\s*\\{");
        assertTrue("injectComposer clears autoSend when autoSendRun.currentId() is null (released by Undo)",
                Pattern.compile("if\\s*\\([^;{]*autoSendRun\\.currentId\\(\\)\\s*==\\s*null[^;{]*\\)\\s*autoSend\\s*=\\s*false\\s*;")
                        .matcher(inject).find());
        Matcher call = Pattern.compile("voice2sms\\(\"\\s*\\+\\s*\\w+\\s*\\+\\s*\",\\s*\"\\s*\\+\\s*\\w+\\s*\\+\\s*\",\\s*(\\w+)\\s*,")
                .matcher(inject);
        assertTrue("injectComposer calls voice2sms(recipient, body, <autoSend>, delay)", call.find());
        assertEquals("injectComposer's voice2sms( call passes false as its third argument",
                "false", call.group(1));
    }

    @Test
    public void back_duringTheCountdown_isUndo() throws IOException {
        String act = stripCode(read(ACTIVITY));
        String back = javaMethod(act, "public void onBackPressed\\s*\\(\\s*\\)\\s*\\{");
        assertTrue("onBackPressed routes to Undo during PENDING/COUNTING",
                Pattern.compile("(?i)undo").matcher(back).find());
    }

    @Test
    public void activityDestruction_endsTheRunningRequest() throws IOException {
        String act = stripCode(read(ACTIVITY));
        String destroy = javaMethod(act, "protected void onDestroy\\s*\\(\\s*\\)\\s*\\{");
        assertTrue("onDestroy ends a PENDING/COUNTING request (SendCountdown end / auto-send teardown)",
                Pattern.compile("(?i)SendCountdown|autoSend|countdown").matcher(destroy).find());
    }

    // ------------------------------------------------------------------ SmsHandlerActivity (R10, AC7)

    @Test
    public void smsHandler_noLongerPostsSentBeforeLaunching() throws IOException {
        String src = stripCode(read(SMS_HANDLER));
        assertFalse("SmsHandlerActivity must not post the pre-launch 'Sent' notification",
                src.contains("AutoSendNotifier.show("));
        assertFalse("no 'Sent via Google Voice' text in SmsHandlerActivity", src.contains("Sent via Google Voice"));
    }

    @Test
    public void aRequestReplacedBeforeItsPageLoaded_isReportedNotSent() throws IOException {
        String run = stripCode(read(JAVA.resolve("autosend/AutoSendRun.java")));
        String on = javaMethod(run, "public String onIntent\\s*\\([^)]*\\)\\s*\\{");
        int idle = on.indexOf("s == SendCountdown.State.IDLE && !same");
        assertTrue("a different intent over a never-accepted request", idle > 0);
        assertTrue(on.substring(idle, on.indexOf("req = null", idle)).contains("AutoSendNotices.notSent("));
    }

    @Test
    public void sentWithItsChannelBlocked_stillTakesDownTheTapToSendNotice() throws IOException {
        String sent = javaMethod(stripCode(read(JAVA.resolve("AutoSendNotifier.java"))),
                "public static void showSent\\s*\\([^)]*\\)\\s*\\{");
        int blocked = sent.indexOf("channelBlocked(nm)");
        assertTrue(blocked > 0);
        assertTrue(sent.indexOf("nm.cancel(notifId)", blocked) > 0);
    }

    // ------------------------------------------------------------------ Wear fallback (R10, AC7)

    @Test
    public void wearFallback_keepsContentIntentAndGuard_withPreSendTitle() throws IOException {
        String src = stripCode(read(WEAR));
        assertTrue("the fallback goes through the shared post()",
                javaMethod(src, "private boolean postSendNotification\\s*\\([^)]*\\)\\s*\\{")
                        .contains("return post(req, contentIntent, null, "));
        String post = javaMethod(src, "private boolean post\\s*\\([^)]*\\)\\s*\\{");
        assertTrue("content intent stays an activity PendingIntent", post.contains("PendingIntent.getActivity("));
        assertTrue("content intent stays attached", post.contains("setContentIntent("));
        assertTrue("PendingIntent stays immutable", post.contains("FLAG_IMMUTABLE"));
        assertTrue("POST_NOTIFICATIONS guard unchanged", post.contains("Manifest.permission.POST_NOTIFICATIONS"));
        assertTrue("listener still posts it before launching", src.contains("postSendNotification(req, sendIntent)"));
        String wearText = src + "\n" + corpusText();
        assertTrue("pre-send title 'Tap to send via Google Voice'",
                wearText.contains("Tap to send via Google Voice"));
        assertFalse("the Wear pre-launch notification no longer says 'Sent via Google Voice'",
                src.contains("\"Sent via Google Voice\""));
    }

    // ------------------------------------------------------------------ countdown notification + bar (R10)

    @Test
    public void countdownChannel_isHighImportance() throws IOException {
        String src = allJavaContaining("\"voice2sms_autosend_countdown\"");
        assertTrue("channel voice2sms_autosend_countdown is IMPORTANCE_HIGH", src.contains("IMPORTANCE_HIGH"));
    }

    @Test
    public void countdownNotification_alertsOnce_countsDown_andNamesTheRecipient() throws IOException {
        String corpus = corpusText();
        assertTrue("countdown notification uses setOnlyAlertOnce(true)", corpus.contains("setOnlyAlertOnce(true)"));
        assertTrue("COUNTING shows a count-down chronometer", corpus.contains("setChronometerCountDown(true)"));
        assertTrue("text 'Sending to <name or number>'", corpus.contains("Sending to"));
        assertTrue("an Undo action", Pattern.compile("\"Undo\"|>Undo<").matcher(corpus).find());
    }

    @Test
    public void undoBroadcast_isPackageScoped_immutable_andNotExported() throws IOException {
        String src = allJavaContaining("com.voice2sms.autosend.UNDO");
        assertTrue("Undo broadcast intent is setPackage(...)'d", src.contains("setPackage("));
        assertTrue("Undo is a broadcast PendingIntent", src.contains("PendingIntent.getBroadcast("));
        assertTrue("Undo PendingIntent is FLAG_IMMUTABLE", src.contains("FLAG_IMMUTABLE"));
        String corpus = corpusText();
        assertTrue("the Undo receiver is registered RECEIVER_NOT_EXPORTED",
                corpus.contains("ContextCompat.RECEIVER_NOT_EXPORTED"));
        Matcher reg = Pattern.compile("registerReceiver\\s*\\(").matcher(corpus);
        while (reg.find()) {
            int end = corpus.indexOf(';', reg.end());
            String stmt = corpus.substring(reg.start(), end);
            assertTrue("every auto-send registerReceiver is RECEIVER_NOT_EXPORTED: " + stmt,
                    stmt.contains("RECEIVER_NOT_EXPORTED"));
        }
    }

    @Test
    public void undoBar_isALiveRegionWithA48dpButton() throws IOException {
        Path found = null;
        for (Path p : autosendCorpus()) {
            String s = readStripped(p);
            if (s.contains("accessibilityLiveRegion") || s.contains("AccessibilityLiveRegion")) { found = p; break; }
        }
        assertNotNull("the in-activity Undo bar announces as a live region", found);
        assertTrue(found.getFileName() + ": Undo button is 48 dp", readStripped(found).contains("48"));
    }

    @Test
    public void sentNotification_stillHonoursItsOwnSwitch() throws IOException {
        String notifier = stripCode(read(JAVA.resolve("AutoSendNotifier.java")));
        assertTrue("the 'Sent' notification is still hidden by show_autosend_notification",
                notifier.contains("\"show_autosend_notification\""));
    }

    // ------------------------------------------------------------------ Undo and "Not sent" (R11)

    @Test
    public void undo_copiesTheBodyToTheClipboard() throws IOException {
        assertTrue("Undo copies the body to the clipboard", corpusText().contains("setPrimaryClip("));
    }

    @Test
    public void notSent_offersEditAndBackToGemini() throws IOException {
        String corpus = corpusText();
        assertTrue("'Not sent' text", corpus.contains("Not sent"));
        assertTrue("'Edit' action", Pattern.compile("\"Edit\"|>Edit<").matcher(corpus).find());
        assertTrue("'Back to Gemini' action", corpus.contains("Back to Gemini"));
        String src = allJavaContaining("ACTION_VOICE_COMMAND");
        assertTrue("Edit is an activity PendingIntent", src.contains("PendingIntent.getActivity("));
        assertTrue("Edit opens a fresh smsto: intent", src.contains("\"smsto:"));
        assertTrue("Edit targets SmsHandlerActivity", src.contains("SmsHandlerActivity.class"));
        assertTrue("PendingIntents are FLAG_IMMUTABLE", src.contains("FLAG_IMMUTABLE"));
    }

    @Test
    public void notSent_editNeverCarriesAutoSend() throws IOException {
        for (Path p : javaFilesContaining("ACTION_VOICE_COMMAND")) {
            String src = readStripped(p);
            assertFalse(p.getFileName() + ": Edit must not carry force_auto_send", src.contains("\"force_auto_send\""));
            assertFalse(p.getFileName() + ": Edit must not carry EXTRA_FORCE_AUTO_SEND",
                    src.contains("EXTRA_FORCE_AUTO_SEND"));
            assertFalse(p.getFileName() + ": Edit must not attach the auto-send token",
                    src.contains("AutoSendAuth.attach("));
        }
        assertFalse("some auto-send file builds the Back to Gemini action",
                javaFilesContaining("ACTION_VOICE_COMMAND").isEmpty());
    }

    @Test
    public void newUserTexts_stayOutOfStringsXml() throws IOException {
        String strings = read(STRINGS);
        for (String t : new String[] {"Back to Gemini", "Tap to send via Google Voice",
                "closed before sending", "May not have been sent"}) {
            assertFalse("res/values/strings.xml must not be edited (" + t + ")", strings.contains(t));
        }
    }
}
