package com.voice2sms.sendlater.voice.overlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.voice2sms.sendlater.voice.logic.VoiceScreenSignature;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Source guards for the Compose reader (R46, R49, R51, OD52, OD53, OD56, OD62). Paths are relative
 * to the app module. The Compose reader is the one voice/overlay class other than ScreenNodes that
 * walks children (getChild); the legacy id reader (ScreenNodes) keeps its existing guards in
 * VoiceOverlaySourceTest.
 */
public class ComposeReaderSourceTest {

    private static final Path MAIN = Paths.get("src/main/java/com/voice2sms");
    private static final Path SENDLATER = MAIN.resolve("sendlater");
    private static final Path OVERLAY = SENDLATER.resolve("voice/overlay");

    private static String read(Path p) throws IOException {
        assertTrue("missing " + p, Files.exists(p));
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static List<Path> javaUnder(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return new ArrayList<>();
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> p.toString().endsWith(".java")).sorted().collect(Collectors.toList());
        }
    }

    private static String stripComments(String src) {
        return src.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//[^\\n]*", " ");
    }

    private static String stripStrings(String src) {
        return src.replaceAll("\"(?:\\\\.|[^\"\\\\])*\"", "\"\"");
    }

    private static String code(Path p) throws IOException {
        return stripStrings(stripComments(read(p)));
    }

    private static Path reader() throws IOException {
        List<Path> walkers = new ArrayList<>();
        for (Path p : javaUnder(SENDLATER)) {
            if (p.getFileName().toString().equals("ScreenNodes.java")) continue;
            if (code(p).contains("getChild(")) walkers.add(p);
        }
        assertEquals("R46/OD53: exactly one Compose reader class walks the tree: " + walkers, 1, walkers.size());
        assertTrue("the Compose reader lives in voice/overlay", walkers.get(0).startsWith(OVERLAY));
        return walkers.get(0);
    }

    private static String overlayCode() throws IOException {
        StringBuilder sb = new StringBuilder();
        for (Path p : javaUnder(OVERLAY)) sb.append(code(p)).append('\n');
        return sb.toString();
    }

    // ================================================================== R51: allowlist

    @SuppressWarnings("unchecked")
    @Test public void threadHostIsTheOneNewAllowlistedId() throws Exception {
        String host = VoiceScreenSignature.VOICE_PACKAGE + ":id/voice_thread_host_container";
        Field f;
        try {
            f = VoiceOverlayIds.class.getDeclaredField("THREAD_HOST");
        } catch (NoSuchFieldException e) {
            throw new AssertionError("R51: VoiceOverlayIds.THREAD_HOST missing");
        }
        assertEquals("R51: THREAD_HOST", host, f.get(null));
        Collection<String> ids = VoiceOverlayIds.R8_IDS;
        assertTrue("R8_IDS contains THREAD_HOST", ids.contains(host));
        assertTrue(VoiceOverlayIds.isAllowed(host));
        assertEquals("legacy six + the thread host, nothing else", 7, new HashSet<>(ids).size());
        assertTrue("the Compose host is looked up through the constant",
                overlayCode().contains("VoiceOverlayIds.THREAD_HOST") || overlayCode().contains("THREAD_HOST"));
    }

    // ================================================================== OD53: bounded walk

    @Test public void walkIsConfinedAndBounded() throws IOException {
        String r = code(reader());
        assertTrue("OD53: depth <= 40", r.matches("(?s).*=\\s*40\\s*;.*"));
        assertTrue("OD53: <= 300 nodes", r.matches("(?s).*=\\s*300\\s*;.*"));
        assertTrue("OD53/OD54: the bubble collection is recognised by collectionInfo (never descended)",
                r.contains("getCollectionInfo("));
        assertTrue("R2: nodes are recycled", r.contains(".recycle()"));
        assertFalse("no upward walks", r.contains("getParent("));
        assertFalse("R46: active window root only", r.contains("getWindows("));
        assertFalse("R8: no text search", r.contains("findAccessibilityNodeInfosByText("));
        assertTrue("R46: the walk starts from the allowlisted host",
                r.contains("THREAD_HOST") || code(OVERLAY.resolve("ScreenNodes.java")).contains("THREAD_HOST"));
        String all = overlayCode();
        assertTrue("R46: getRootInActiveWindow() is the root", all.contains("getRootInActiveWindow("));
        assertFalse("R46: no window enumeration", all.contains("getWindows("));
    }

    @Test public void walkIsNeverStartedFromTheEventCallback() throws IOException {
        String ctl = code(OVERLAY.resolve("VoiceOverlayController.java"));
        assertFalse("R46: the controller does not walk the tree itself", ctl.contains("getChild("));
        assertTrue("R46: the sendlater-voice worker still exists",
                stripComments(read(OVERLAY.resolve("VoiceOverlayController.java"))).contains("\"sendlater-voice\""));
    }

    // ================================================================== R51 / OD56: nothing read is logged

    private static final Pattern LOG_CALL =
            Pattern.compile("\\bLog\\s*\\.\\s*(v|d|i|w|e|wtf)\\s*\\(([^;]*)\\)\\s*;");
    private static final Pattern CONTENT = Pattern.compile(
            "(?i)(text|title|draft|desc|label|getText|getContentDescription|name|body|message)");

    @Test public void composeReaderLogsNoTextOrDescriptionValues() throws IOException {
        String r = code(reader());
        Set<String> tainted = new HashSet<>();
        Matcher a = Pattern.compile("(\\w+)\\s*=\\s*[^;]*\\b(getText|getContentDescription)\\s*\\(").matcher(r);
        while (a.find()) tainted.add(a.group(1));
        Matcher m = LOG_CALL.matcher(r);
        while (m.find()) {
            String args = m.group(2);
            assertFalse("R51: the Compose reader logs node text/descriptions: " + m.group(0),
                    CONTENT.matcher(args).find());
            for (String t : tainted) {
                assertFalse("R51: logs a value read with getText()/getContentDescription(): " + m.group(0),
                        args.matches("(?s).*\\b" + Pattern.quote(t) + "\\b.*"));
            }
            int start = m.start();
            String before = r.substring(Math.max(0, start - 300), start);
            assertTrue("R51: Compose reader logs are DEBUG-only: " + m.group(0), before.contains("BuildConfig.DEBUG"));
        }
        assertFalse("no System.out / printStackTrace", r.contains("System.out") || r.contains("printStackTrace"));
    }

    // ================================================================== R49 / OD52, OD62

    @Test public void composeCapturesUseTheNotReadWatermark() throws IOException {
        assertTrue("OD52: the Compose path captures with Watermark.Quality.NOT_READ",
                overlayCode().contains("NOT_READ"));
    }

    @Test public void verifiedVersionConstantIsPinned() throws IOException {
        boolean found = false;
        Pattern p = Pattern.compile("\\bGV_COMPOSE_VERIFIED_VERSION\\s*=\\s*4051257L?\\s*;");
        for (Path f : javaUnder(SENDLATER)) {
            if (p.matcher(stripComments(read(f))).find()) found = true;
        }
        assertTrue("OD62: GV_COMPOSE_VERIFIED_VERSION = 4051257", found);
    }
}
