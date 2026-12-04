package com.voice2sms.nativecompose;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * AC4/R6 (N8, OD62, F16): the pure diagnostics helper {@code com.voice2sms.nativecompose.DriverDiag}.
 * <ul>
 *   <li>{@code static String key(Reason r)}: the {@code nativecompose_diag} counter key of a fallback
 *       reason, under the landed {@code NativeComposePrefs.FALLBACK_PREFIX} ("fallback_"), one distinct
 *       key per reason, content-free (derived from the reason only, R5);</li>
 *   <li>{@code static boolean isLayoutReason(Reason r)}: true for a LAYOUT fallback (SELECT / New
 *       message / thread not recognized), false for account / recipient / locked / GV unavailable /
 *       takeover.</li>
 * </ul>
 * The Reason type is the parameter type of {@code key}; constants are looked up by name.
 */
public class DriverDiagTest {

    private static final String CLS = "com.voice2sms.nativecompose.DriverDiag";

    /** Reasons the driver falls back on (R4 toast list plus OD87A's different-thread fallback). */
    private static final String[] FALLBACK_REASONS = {
        "ACCOUNT", "RECIPIENT", "TIMEOUT", "LAYOUT", "GV_UNAVAILABLE", "LOCKED", "WRONG_THREAD"
    };

    private static Class<?> diag() {
        try {
            return Class.forName(CLS);
        } catch (ClassNotFoundException e) {
            throw new AssertionError("missing pinned class " + CLS, e);
        }
    }

    private static Method staticMethod(String name) {
        for (Method m : diag().getMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == 1
                    && m.getParameterTypes()[0].isEnum() && Modifier.isStatic(m.getModifiers())) {
                return m;
            }
        }
        throw new AssertionError("missing pinned static method " + CLS + "." + name + "(Reason)");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object reason(Method m, String name) {
        Class<? extends Enum> e = (Class<? extends Enum>) m.getParameterTypes()[0];
        try {
            return Enum.valueOf(e, name);
        } catch (IllegalArgumentException ex) {
            throw new AssertionError("Reason." + name + " missing (pinned by the nc-driver-core contract)", ex);
        }
    }

    private static Object invoke(Method m, Object arg) {
        try {
            return m.invoke(null, arg);
        } catch (InvocationTargetException e) {
            Throwable t = e.getCause();
            if (t instanceof RuntimeException) throw (RuntimeException) t;
            throw new AssertionError(t);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static String key(String reason) {
        Method m = staticMethod("key");
        return (String) invoke(m, reason(m, reason));
    }

    private static boolean isLayout(String reason) {
        Method m = staticMethod("isLayoutReason");
        return (Boolean) invoke(m, reason(m, reason));
    }

    @Test public void signaturesArePinned() {
        assertEquals(String.class, staticMethod("key").getReturnType());
        assertEquals(boolean.class, staticMethod("isLayoutReason").getReturnType());
        assertEquals("both take the driver's Reason enum",
                "com.voice2sms.nativecompose.ShareDriver$Reason",
                staticMethod("key").getParameterTypes()[0].getName());
    }

    @Test public void keysUseTheLandedFallbackPrefixAndAreDistinct() {
        Set<String> seen = new HashSet<>();
        for (String r : FALLBACK_REASONS) {
            String k = key(r);
            assertNotNull("key(" + r + ")", k);
            assertTrue("key(" + r + ") = " + k + " under " + NativeComposePrefs.FALLBACK_PREFIX,
                    k.startsWith(NativeComposePrefs.FALLBACK_PREFIX));
            assertTrue("key(" + r + ") names the reason", k.length() > NativeComposePrefs.FALLBACK_PREFIX.length());
            assertTrue("key(" + r + ") is a plain prefs key: " + k, k.matches("[a-z0-9_]+"));
            assertTrue("one counter per reason: " + k, seen.add(k));
        }
    }

    @Test public void keysNeverCollideWithTheBreakerKeys() {
        for (String r : FALLBACK_REASONS) {
            String k = key(r);
            assertFalse(k.equals(NativeComposePrefs.KEY_LAYOUT_FALLBACKS));
            assertFalse(k.equals(NativeComposePrefs.KEY_LAYOUT_VERSION));
        }
    }

    @Test public void keyIsStable() {
        for (String r : FALLBACK_REASONS) assertEquals(key(r), key(r));
    }

    @Test public void onlyLayoutCountsTowardTheBreaker() {
        assertTrue("R6: SELECT/NEW_MESSAGE/THREAD not recognized", isLayout("LAYOUT"));
        for (String r : new String[] {"ACCOUNT", "RECIPIENT", "GV_UNAVAILABLE", "LOCKED", "TAKEOVER"}) {
            assertFalse("R6: " + r + " is not a layout fallback", isLayout(r));
        }
    }

    @Test public void diagIsPureAndNeverLogsContent() throws IOException {
        Path p = Paths.get("src/main/java/com/voice2sms/nativecompose/DriverDiag.java");
        assertTrue("missing " + p, Files.exists(p));
        String c = NativeRouteSourceTest.code(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
        assertFalse("pure: no android.* imports",
                Pattern.compile("(?m)^\\s*import\\s+(static\\s+)?androidx?\\.").matcher(c).find());
        for (String bad : new String[] {"Log.", "System.out", "System.err"}) {
            if (c.contains(bad)) fail("DriverDiag must not log (" + bad + ")");
        }
    }
}
