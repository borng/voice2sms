package com.voice2sms.nativecompose;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Pattern;

/**
 * AC3/AC4 (R3, R4, N5, F16, F27, OD86): the pure one-live-drive registry
 * {@code com.voice2sms.nativecompose.DriveRegistry}.
 * <ul>
 *   <li>{@code String start(String id)} registers a drive and returns the id it dropped (or null): one
 *       live drive at a time, a new request replaces the running one (N5, F27);</li>
 *   <li>{@code boolean isLive(String id)}: after a stop/replacement the id is dead, so later events
 *       cause zero actions (F16);</li>
 *   <li>{@code boolean fallbackOnce(String id)} is true exactly once per id (R4: the WebView fallback
 *       opens exactly once per request id);</li>
 *   <li>{@code void end(String id)}.</li>
 * </ul>
 * Reached by reflection so a missing class fails these tests instead of the whole test tree.
 */
public class DriveRegistryTest {

    private static final String CLS = "com.voice2sms.nativecompose.DriveRegistry";

    private Object reg;

    private Object registry() {
        if (reg != null) return reg;
        try {
            Class<?> c = Class.forName(CLS);
            Constructor<?> k = c.getDeclaredConstructor();
            k.setAccessible(true);
            reg = k.newInstance();
            return reg;
        } catch (ClassNotFoundException e) {
            throw new AssertionError("missing pinned class " + CLS, e);
        } catch (NoSuchMethodException e) {
            throw new AssertionError(CLS + " needs a no-arg constructor (pure instance class)", e);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private Object call(String name, String id) {
        Object r = registry();
        try {
            Method m = r.getClass().getMethod(name, String.class);
            return m.invoke(r, id);
        } catch (NoSuchMethodException e) {
            throw new AssertionError("missing pinned method " + CLS + "." + name + "(String)", e);
        } catch (InvocationTargetException e) {
            Throwable t = e.getCause();
            if (t instanceof RuntimeException) throw (RuntimeException) t;
            throw new AssertionError(t);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private String start(String id) {
        return (String) call("start", id);
    }

    private boolean isLive(String id) {
        return (Boolean) call("isLive", id);
    }

    private boolean fallbackOnce(String id) {
        return (Boolean) call("fallbackOnce", id);
    }

    private void end(String id) {
        call("end", id);
    }

    @Test public void signaturesArePinned() throws Exception {
        Class<?> c = registry().getClass();
        assertEquals(String.class, c.getMethod("start", String.class).getReturnType());
        assertEquals(boolean.class, c.getMethod("isLive", String.class).getReturnType());
        assertEquals(boolean.class, c.getMethod("fallbackOnce", String.class).getReturnType());
        assertEquals(void.class, c.getMethod("end", String.class).getReturnType());
    }

    @Test public void firstStartDropsNothingAndIsLive() {
        assertFalse("nothing live before start", isLive("req-a"));
        assertNull("no drive to drop", start("req-a"));
        assertTrue(isLive("req-a"));
    }

    @Test public void newRequestReplacesTheRunningOneAndReturnsItsId() {
        start("req-a");
        assertEquals("N5/F27: the dropped id is reported (for its toast)", "req-a", start("req-b"));
        assertFalse("F16: the replaced id is dead", isLive("req-a"));
        assertTrue(isLive("req-b"));
        assertEquals("req-b", start("req-c"));
        assertFalse(isLive("req-b"));
        assertTrue(isLive("req-c"));
    }

    @Test public void endKillsTheIdAndLeavesNothingToDrop() {
        start("req-a");
        end("req-a");
        assertFalse("F16: dead after end", isLive("req-a"));
        assertNull("an ended drive is not reported as dropped", start("req-b"));
        assertTrue(isLive("req-b"));
    }

    @Test public void endOfAStaleIdDoesNotKillTheLiveDrive() {
        start("req-a");
        start("req-b");
        end("req-a");
        assertTrue("ending a dead id must not touch the live drive", isLive("req-b"));
    }

    @Test public void fallbackIsGrantedExactlyOncePerId() {
        start("req-a");
        assertTrue("R4: first fallback for the id", fallbackOnce("req-a"));
        assertFalse("R4: a second fallback for the same id is refused", fallbackOnce("req-a"));
        assertFalse(fallbackOnce("req-a"));
    }

    @Test public void fallbackOnceIsPerIdNotGlobal() {
        start("req-a");
        assertTrue(fallbackOnce("req-a"));
        end("req-a");
        start("req-b");
        assertTrue("a new request id gets its own single fallback", fallbackOnce("req-b"));
        assertFalse(fallbackOnce("req-b"));
        assertFalse("the old id stays spent", fallbackOnce("req-a"));
    }

    @Test public void registryIsPureAndNeverPersistsOrLogs() throws IOException {
        Path p = Paths.get("src/main/java/com/voice2sms/nativecompose/DriveRegistry.java");
        assertTrue("missing " + p, Files.exists(p));
        String c = NativeRouteSourceTest.code(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
        assertFalse("pure: no android.* imports",
                Pattern.compile("(?m)^\\s*import\\s+(static\\s+)?androidx?\\.").matcher(c).find());
        for (String bad : new String[] {"SharedPreferences", "Log.", "System.out", "System.err", "java.io", "java.nio"}) {
            if (c.contains(bad)) fail("DriveRegistry: request ids are in-memory only and never logged (" + bad + ")");
        }
    }
}
