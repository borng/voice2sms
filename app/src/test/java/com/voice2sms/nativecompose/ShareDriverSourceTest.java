package com.voice2sms.nativecompose;

import static com.voice2sms.nativecompose.NcFixtures.cls;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AC3 source checks (R3, R5, I1, F21, OD82): the driver is pure (no android.* imports), never logs,
 * can only click the five pinned targets (no send control), never uses gestures or coordinates, and
 * no accessibility config turns {@code canPerformGestures} on.
 */
public class ShareDriverSourceTest {

    private static final Path PKG = Paths.get("src/main/java/com/voice2sms/nativecompose");
    private static final Path XML = Paths.get("src/main/res/xml");

    private static String read(Path p) {
        try {
            return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError("missing source " + p, e);
        }
    }

    /** Source with comments removed (so a comment naming a forbidden API doesn't count). */
    private static String code(Path p) {
        String s = read(p);
        s = s.replaceAll("(?s)/\\*.*?\\*/", " ");
        return s.replaceAll("//[^\n]*", " ");
    }

    private static List<Path> files(Path dir, String glob) {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, glob)) {
            for (Path p : ds) out.add(p);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return out;
    }

    private static List<Path> javaTree(Path dir) {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try {
            java.util.stream.Stream<Path> st = Files.walk(dir);
            try {
                st.filter(p -> p.toString().endsWith(".java")).forEach(out::add);
            } finally {
                st.close();
            }
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return out;
    }

    @Test public void driverAndBreakerArePureAndNeverLog() {
        for (String name : new String[] {"ShareDriver.java", "DriverBreaker.java"}) {
            Path p = PKG.resolve(name);
            assertTrue("missing " + p, Files.exists(p));
            String c = code(p);
            assertFalse(name + ": no android.* imports", Pattern.compile("(?m)^\\s*import\\s+(static\\s+)?android\\.")
                    .matcher(c).find());
            assertFalse(name + ": no androidx.* imports", Pattern.compile("(?m)^\\s*import\\s+(static\\s+)?androidx\\.")
                    .matcher(c).find());
            for (String bad : new String[] {"Log.", "System.out", "System.err", "printStackTrace", "Timber"}) {
                assertFalse(name + ": never logs (" + bad + ")", c.contains(bad));
            }
        }
    }

    @Test public void clickTargetsAreExactlyThePinnedFiveAndActionsThePinnedEight() throws Exception {
        Class<?> step = stepClass();
        assertEquals("Target enum", new TreeSet<>(Arrays.asList("ACCOUNT_ROW", "SHOW_MORE", "NEW_CONVERSATION",
                "SUGGESTION_ROW", "NEXT")), constants(memberType(step, "target")));
        assertEquals("Action enum", new TreeSet<>(Arrays.asList("NONE", "CLICK", "SET_TEXT_TO", "CLEAR_COMPOSER",
                "BACK", "FALLBACK", "DONE", "STOP")), constants(memberType(step, "action")));
        Class<?> drv = cls(NcFixtures.DRIVER);
        assertEquals("State enum", new TreeSet<>(Arrays.asList("WAIT_GV", "ACCOUNT", "SELECT", "NEW_MESSAGE",
                "PICKED", "THREAD", "CLEARING", "CLEANUP", "DONE", "DEAD")),
                constants(drv.getMethod("state").getReturnType()));
    }

    @Test public void driverNeverTouchesASendControl() {
        String c = code(PKG.resolve("ShareDriver.java"));
        // Send-control labels of the thread screen (desc "Send message", text "SMS"/"MMS").
        for (String bad : new String[] {"\"Send message\"", "\"SMS\"", "\"MMS\"", "send_button", "SEND_MESSAGE"}) {
            assertFalse("ShareDriver references a send control: " + bad, c.contains(bad));
        }
    }

    @Test public void noGesturesOrCoordinateClicksInNativeCompose() {
        Pattern forbidden = Pattern.compile("dispatchGesture|GestureDescription|StrokeDescription|canPerformGestures"
                + "|\\binput\\s+tap\\b|MotionEvent|performGlobalAction\\s*\\(\\s*[^)]*GESTURE");
        for (Path p : javaTree(PKG)) {
            Matcher m = forbidden.matcher(code(p));
            boolean found = m.find();
            assertFalse(p + ": gesture/coordinate API " + (found ? m.group() : ""), found);
        }
    }

    @Test public void noAccessibilityConfigEnablesGestures() {
        List<Path> xmls = files(XML, "*.xml");
        assertFalse("res/xml present", xmls.isEmpty());
        Pattern on = Pattern.compile("canPerformGestures\\s*=\\s*\"true\"");
        for (Path p : xmls) {
            assertFalse(p + ": canPerformGestures stays off", on.matcher(read(p)).find());
        }
    }

    private static Class<?> stepClass() throws NoSuchMethodException {
        Class<?> drv = cls(NcFixtures.DRIVER);
        return drv.getMethod("onClickEvent", long.class).getReturnType();
    }

    /** Type of a public field, else of a no-arg accessor of that name. */
    private static Class<?> memberType(Class<?> c, String name) {
        try {
            return c.getField(name).getType();
        } catch (NoSuchFieldException e) {
            String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
            for (String mn : new String[] {name, "get" + cap}) {
                try {
                    return c.getMethod(mn).getReturnType();
                } catch (NoSuchMethodException ignored) {
                    // next
                }
            }
            throw new AssertionError("Step." + name + " missing (pinned by the nc-driver-core contract)");
        }
    }

    private static TreeSet<String> constants(Class<?> e) {
        assertTrue(e.getName() + " is an enum", e.isEnum());
        TreeSet<String> out = new TreeSet<>();
        for (Object o : e.getEnumConstants()) out.add(((Enum<?>) o).name());
        return out;
    }

}
