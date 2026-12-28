package com.voice2sms.nativecompose;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Source checks for the Android half of the native driver (nc-driver-android; R3, R4, R5, R6, F21,
 * OD81, OD82, OD86, OD90; AC3, AC4):
 * <ul>
 *   <li>{@code NativeComposeLauncher.start} fires Google Voice's explicit
 *       {@code AndroidIntentActivity} with {@code ACTION_SEND text/plain} + body, inside try/catch whose
 *       catch falls back (R3, OD90), never through a chooser;</li>
 *   <li>the adapter lives in the nativecompose package, is fed by the accessibility service, snapshots
 *       {@code getRootInActiveWindow()}, and its collection descent is gated on {@code positive_button}
 *       and the {@code voice_thread_host_container} (OD81);</li>
 *   <li>the nativecompose package performs only ACTION_CLICK, ACTION_SET_TEXT, GLOBAL_ACTION_BACK and, in
 *       NativeComposeDriver alone (cursor to the end of the composer on DONE), ACTION_SET_SELECTION
 *       (F21, R4), no gestures; the accessibility config keeps {@code canPerformGestures} off;</li>
 *   <li>no Log call in the package takes node text, the body, a number, a name or an email (R5);</li>
 *   <li>the breaker is wired (R6): {@code breakerTripped} uses {@code DriverBreaker.tripped} and the
 *       fallback counters are keyed with {@code DriverDiag.key} in {@code nativecompose_diag}.</li>
 * </ul>
 * Comments are stripped before matching (string literals kept), via {@link NativeRouteSourceTest#code}.
 */
public class NativeComposeAdapterSourceTest {

    private static final Path PKG = Paths.get("src/main/java/com/voice2sms/nativecompose");
    private static final Path LAUNCHER = PKG.resolve("NativeComposeLauncher.java");
    private static final Path SERVICE = Paths.get("src/main/java/com/voice2sms/GeminiSmsInterceptService.java");
    private static final Path A11Y_XML = Paths.get("src/main/res/xml/gemini_accessibility_config.xml");

    private static final String GV_ACTIVITY = "com.google.android.apps.voice.home.androidintents.AndroidIntentActivity";

    /** Pure files of the package (no accessibility calls expected there). */
    private static final List<String> PURE = java.util.Arrays.asList(
            "ShareDriver.java", "DriverBreaker.java", "DriveRegistry.java", "DriverDiag.java", "NativeRoute.java");

    private static String read(Path p) {
        assertTrue("missing " + p, Files.exists(p));
        try {
            return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static String code(Path p) {
        return NativeRouteSourceTest.code(read(p));
    }

    private static List<Path> pkgFiles() {
        try (Stream<Path> s = Files.walk(PKG)) {
            return s.filter(p -> p.toString().endsWith(".java")).sorted().collect(Collectors.toList());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** Android-side files of the package: everything but the pure classes. */
    private static List<Path> androidFiles() {
        List<Path> out = new ArrayList<>();
        for (Path p : pkgFiles()) {
            if (!PURE.contains(p.getFileName().toString())) out.add(p);
        }
        return out;
    }

    private static String androidCode() {
        StringBuilder sb = new StringBuilder();
        for (Path p : androidFiles()) sb.append(code(p)).append('\n');
        return sb.toString();
    }

    /** Index just past the '}' matching the '{' at {@code open}; -1 if unbalanced. */
    private static int matchBrace(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                char q = c;
                i++;
                while (i < s.length() && s.charAt(i) != q) {
                    if (s.charAt(i) == '\\') i++;
                    i++;
                }
                continue;
            }
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i + 1;
        }
        return -1;
    }

    /** Body (with braces) of the first method declaration matching {@code headerRegex}. */
    private static String methodBody(String c, String headerRegex) {
        Matcher m = Pattern.compile(headerRegex).matcher(c);
        if (!m.find()) return null;
        int open = c.indexOf('{', m.end());
        int end = matchBrace(c, open);
        return end < 0 ? null : c.substring(open, end);
    }

    /** Balanced-paren argument text starting at the '(' at {@code open}. */
    private static String parenArgs(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                char q = c;
                i++;
                while (i < s.length() && s.charAt(i) != q) {
                    if (s.charAt(i) == '\\') i++;
                    i++;
                }
                continue;
            }
            if (c == '(') depth++;
            else if (c == ')' && --depth == 0) return s.substring(open + 1, i);
        }
        return s.substring(open + 1);
    }

    private static String stripLiterals(String s) {
        return s.replaceAll("\"(\\\\.|[^\"\\\\])*\"", "\"\"").replaceAll("'(\\\\.|[^'\\\\])*'", "''");
    }

    // ------------------------------------------------------------------ launcher (R3, OD90)

    @Test public void launcherStartsGvExplicitShareActivityWithTextPlainBody() {
        String c = code(LAUNCHER);
        assertTrue("explicit GV component " + GV_ACTIVITY, c.contains("\"" + GV_ACTIVITY + "\""));
        assertTrue("explicit component set on the intent",
                Pattern.compile("setComponent\\s*\\(|setClassName\\s*\\(|new\\s+ComponentName\\s*\\(").matcher(c).find());
        assertTrue("ACTION_SEND", Pattern.compile("\\bACTION_SEND\\b").matcher(c).find());
        assertTrue("type text/plain", c.contains("\"text/plain\""));
        assertTrue("body carried as EXTRA_TEXT", Pattern.compile("\\bEXTRA_TEXT\\b").matcher(c).find());
        assertFalse("never a chooser (the share must land in GV)", c.contains("createChooser"));
        assertTrue("start(Context, String, String, String) still exists (one signature, OD90)",
                Pattern.compile("public\\s+static\\s+void\\s+start\\s*\\(\\s*Context\\s+\\w+\\s*,\\s*String\\s+\\w+\\s*,"
                        + "\\s*String\\s+\\w+\\s*,\\s*String\\s+\\w+\\s*\\)").matcher(c).find());
    }

    @Test public void gvLaunchIsInsideTryCatchThatFallsBack() {
        String c = code(LAUNCHER);
        Matcher t = Pattern.compile("\\btry\\s*\\{").matcher(c);
        boolean found = false;
        while (t.find() && !found) {
            int open = c.indexOf('{', t.start());
            int end = matchBrace(c, open);
            if (end < 0) continue;
            String tryBody = c.substring(open, end);
            if (!tryBody.contains("startActivity")) continue;
            Matcher k = Pattern.compile("\\G\\s*catch\\s*\\([^)]*\\)\\s*\\{").matcher(c);
            k.region(end, c.length());
            if (!k.find()) continue;
            int cOpen = c.indexOf('{', k.start());
            String catchBody = c.substring(cOpen, matchBrace(c, cOpen));
            if (Pattern.compile("(?i)fallback|GVoiceWebViewActivity|webview").matcher(catchBody).find()) found = true;
        }
        assertTrue("startActivity of GV sits in a try whose catch falls back to the WebView (R3)", found);
    }

    @Test public void launcherNoLongerIsTheWebViewStub() {
        String body = methodBody(code(LAUNCHER), "public\\s+static\\s+void\\s+start\\s*\\(");
        assertNotNull("start body", body);
        assertFalse("nc-route stub gone: start drives GV first", code(LAUNCHER).contains("driver not installed"));
    }

    // ------------------------------------------------------------------ adapter (R3, OD81, OD82)

    @Test public void adapterSnapshotsActiveRootAndIsFedByTheService() {
        String a = androidCode();
        assertTrue("adapter snapshots getRootInActiveWindow() (R3)", a.contains("getRootInActiveWindow"));
        assertTrue("adapter feeds the pure ShareDriver", Pattern.compile("\\bShareDriver\\b").matcher(a).find());
        String svc = code(SERVICE);
        assertTrue("the accessibility service hands events to the nativecompose adapter",
                svc.contains("com.voice2sms.nativecompose."));
    }

    @Test public void collectionDescentIsGatedOnPositiveButtonAndThreadHost() {
        String a = androidCode();
        assertTrue("collection nodes are recognised (OD81)",
                Pattern.compile("CollectionInfo|isCollection|RecyclerView").matcher(a).find());
        assertTrue("descent stops when positive_button is present",
                Pattern.compile("\"positive_button\"|ID_POSITIVE_BUTTON").matcher(a).find());
        assertTrue("descent never under voice_thread_host_container",
                a.contains("voice_thread_host_container"));
    }

    @Test public void packagePerformsOnlyClickSetTextAndBack() {
        String a = androidCode();
        assertTrue("adapter performs node actions", a.contains("performAction"));
        assertTrue("ACTION_CLICK used", Pattern.compile("\\bACTION_CLICK\\b").matcher(a).find());
        assertTrue("ACTION_SET_TEXT used", Pattern.compile("\\bACTION_SET_TEXT\\b").matcher(a).find());
        assertTrue("GLOBAL_ACTION_BACK used (R4 cleanup)", a.contains("GLOBAL_ACTION_BACK"));
        TreeSet<String> bad = new TreeSet<>();
        for (Path p : pkgFiles()) {
            String c = code(p);
            Matcher m = Pattern.compile("\\b(?:GLOBAL_)?ACTION_[A-Z0-9_]+\\b").matcher(c);
            while (m.find()) {
                String tok = m.group();
                String before = c.substring(Math.max(0, m.start() - 7), m.start());
                if (before.equals("Intent.")) continue; // intent actions (ACTION_SEND, ...)
                if (tok.equals("ACTION_CLICK") || tok.equals("ACTION_SET_TEXT") || tok.equals("GLOBAL_ACTION_BACK")
                        // the Bundle key ACTION_SET_TEXT requires (an argument name, not an action)
                        || tok.equals("ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE")
                        || tok.equals("ACTION_SEND")) {
                    continue;
                }
                // DONE only: the cursor to the end of the filled composer (and its two Bundle keys).
                if ((tok.equals("ACTION_SET_SELECTION") || tok.equals("ACTION_ARGUMENT_SELECTION_START_INT")
                        || tok.equals("ACTION_ARGUMENT_SELECTION_END_INT"))
                        && p.getFileName().toString().equals("NativeComposeDriver.java")) {
                    continue;
                }
                bad.add(p.getFileName() + ": " + tok);
            }
            Matcher g = Pattern.compile("performGlobalAction\\s*\\(").matcher(c);
            while (g.find()) {
                String args = parenArgs(c, c.indexOf('(', g.start()));
                if (!args.contains("GLOBAL_ACTION_BACK")) bad.add(p.getFileName() + ": performGlobalAction(" + args + ")");
            }
        }
        assertTrue("only ACTION_CLICK, ACTION_SET_TEXT, GLOBAL_ACTION_BACK and the DONE cursor move (F21, R4): "
                + bad, bad.isEmpty());
    }

    @Test public void noGesturesAnywhereInPackageAndConfigKeepsThemOff() {
        for (Path p : pkgFiles()) {
            String c = code(p);
            for (String g : new String[] {"dispatchGesture", "GestureDescription", "canPerformGestures",
                    "CAPABILITY_CAN_PERFORM_GESTURES"}) {
                assertFalse(p + ": " + g, c.contains(g));
            }
        }
        assertFalse("canPerformGestures stays off",
                Pattern.compile("canPerformGestures\\s*=\\s*\"true\"").matcher(read(A11Y_XML)).find());
        assertFalse("service never dispatches gestures", code(SERVICE).contains("dispatchGesture"));
    }

    @Test public void adapterNeverUsesForceAutoSendOrTapsSend() {
        String a = androidCode();
        for (String bad : new String[] {"force_auto_send", "EXTRA_FORCE_AUTO_SEND", "\"Send message\"", "send_button"}) {
            assertFalse("native-compose Android code: " + bad + " (D62, D63, I1)", a.contains(bad));
        }
    }

    // ------------------------------------------------------------------ privacy (R5)

    @Test public void noLogCallTakesNodeTextBodyNumberOrEmail() {
        Pattern logCall = Pattern.compile("\\bLog\\s*\\.\\s*(v|d|i|w|e|wtf|println)\\s*\\(");
        Pattern contentIdent = Pattern.compile("\\b\\w*(body|Body|e164|E164|phone|Phone|number|Number|email|Email"
                + "|account|Account|recipient|Recipient|digits|Digits|draft|Draft|title|Title|composer|Composer"
                + "|contact|Contact)\\w*\\b|\\btext\\b|getText\\s*\\(|getContentDescription\\s*\\(|getHintText\\s*\\("
                + "|getPaneTitle\\s*\\(|getStateDescription\\s*\\(");
        List<String> bad = new ArrayList<>();
        for (Path p : pkgFiles()) {
            String c = code(p);
            Matcher m = logCall.matcher(c);
            while (m.find()) {
                String args = stripLiterals(parenArgs(c, m.end() - 1));
                Matcher x = contentIdent.matcher(args);
                if (x.find()) bad.add(p.getFileName() + ": Log." + m.group(1) + "(... " + x.group() + " ...)");
            }
        }
        assertTrue("R5: logs carry state names, reasons and timings only: " + bad, bad.isEmpty());
    }

    // ------------------------------------------------------------------ diagnostics + breaker (R6)

    @Test public void breakerIsWiredToTheDiagCounters() {
        String body = methodBody(code(LAUNCHER), "public\\s+static\\s+boolean\\s+breakerTripped\\s*\\(");
        assertNotNull("breakerTripped(Context) present", body);
        assertFalse("breakerTripped is no longer the nc-route stub",
                body.replaceAll("\\s+", "").equals("{returnfalse;}"));
        String a = androidCode();
        assertTrue("DriverBreaker.tripped consulted (R6)", a.contains("DriverBreaker.tripped("));
        assertTrue("GV versionCode read for the breaker",
                Pattern.compile("versionCode|getLongVersionCode|PackageInfoCompat").matcher(a).find());
        assertTrue("fallback counters keyed with DriverDiag.key (R6)", a.contains("DriverDiag.key("));
        assertTrue("counters live in nativecompose_diag",
                Pattern.compile("\\bDIAG_FILE\\b|\"nativecompose_diag\"").matcher(stripPrefs(a)).find());
    }

    /** Android code minus NativeComposePrefs (where DIAG_FILE is declared). */
    private static String stripPrefs(String unused) {
        StringBuilder sb = new StringBuilder();
        for (Path p : androidFiles()) {
            if (p.getFileName().toString().equals("NativeComposePrefs.java")) continue;
            sb.append(code(p)).append('\n');
        }
        return sb.toString();
    }

    @Test public void dropAndDeadIdsGoThroughTheRegistry() {
        String a = androidCode();
        assertTrue("one live drive keyed by request id (N5, F16)", a.contains("DriveRegistry"));
        assertTrue("fallback exactly once per id (R4)", a.contains("fallbackOnce("));
        if (Pattern.compile("SharedPreferences[^;]*(requestId|request_id)").matcher(a).find()) {
            fail("request ids are never persisted (R3)");
        }
    }

    /** Seen on a phone: a timed-out share's picker came back with the old text for the next recipient. */
    @Test public void everyShareGetsItsOwnTask() throws Exception {
        String launcher = new String(java.nio.file.Files.readAllBytes(LAUNCHER), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(launcher.contains(
                "share.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);"));
    }
}
