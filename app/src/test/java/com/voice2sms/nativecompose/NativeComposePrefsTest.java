package com.voice2sms.nativecompose;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Acceptance AC1 (R1, OD93): the "Open SMS links in" choice and the native account live in their
 * own prefs file behind {@code com.voice2sms.nativecompose.NativeComposePrefs}; the wizard step
 * and the Settings row read and write the same keys through it, so a change in one shows in the
 * other.
 *
 * <p>Pinned contract (landed.md / DAG node): {@code static String FILE = "nativecompose_prefs"};
 * {@code KEY_OPEN_IN = "sms_links_open_in"} with values "webview" | "native" | absent;
 * {@code KEY_ACCOUNT = "native_account"}; {@code static String getOpenIn(Context)} returns null
 * when unset; {@code static boolean isNativeChosen(Context)}; {@code static String
 * getAccount(Context)}; setters; {@code static void resetBreaker(Context)} zeroes
 * {@code layout_fallbacks} in the {@code nativecompose_diag} file.
 *
 * <p>Reached by reflection so the rest of the suite still compiles before the class exists. The
 * Context is a ContextWrapper whose getSharedPreferences serves one in-memory map per file name.
 * The setters' exact names are not pinned: the test takes the public static (Context, String)
 * method whose name starts with "set" and names the open-in choice or the account.
 */
public class NativeComposePrefsTest {

    private static final String CLASS = "com.voice2sms.nativecompose.NativeComposePrefs";
    private static final String FILE = "nativecompose_prefs";
    private static final String DIAG = "nativecompose_diag";
    private static final String KEY_OPEN_IN = "sms_links_open_in";
    private static final String KEY_ACCOUNT = "native_account";
    /** Placeholder only: never a real address (public repo). */
    private static final String ACCOUNT = "someone@example.com";

    // ------------------------------------------------------------------ fakes

    /** SharedPreferences over a map, with a working editor; typed getters cast like the real one. */
    static final class MapPrefs implements SharedPreferences {
        final Map<String, Object> m = new HashMap<>();

        @Override public Map<String, ?> getAll() { return new HashMap<>(m); }
        @Override public String getString(String k, String d) { String v = (String) m.get(k); return v != null ? v : d; }
        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String k, Set<String> d) { Set<String> v = (Set<String>) m.get(k); return v != null ? v : d; }
        @Override public int getInt(String k, int d) { Integer v = (Integer) m.get(k); return v != null ? v : d; }
        @Override public long getLong(String k, long d) { Long v = (Long) m.get(k); return v != null ? v : d; }
        @Override public float getFloat(String k, float d) { Float v = (Float) m.get(k); return v != null ? v : d; }
        @Override public boolean getBoolean(String k, boolean d) { Boolean v = (Boolean) m.get(k); return v != null ? v : d; }
        @Override public boolean contains(String k) { return m.containsKey(k); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }

        @Override public Editor edit() {
            return new Editor() {
                final Map<String, Object> put = new HashMap<>();
                final List<String> removed = new ArrayList<>();
                boolean clear;
                @Override public Editor putString(String k, String v) { if (v == null) removed.add(k); else put.put(k, v); return this; }
                @Override public Editor putStringSet(String k, Set<String> v) { put.put(k, v); return this; }
                @Override public Editor putInt(String k, int v) { put.put(k, v); return this; }
                @Override public Editor putLong(String k, long v) { put.put(k, v); return this; }
                @Override public Editor putFloat(String k, float v) { put.put(k, v); return this; }
                @Override public Editor putBoolean(String k, boolean v) { put.put(k, v); return this; }
                @Override public Editor remove(String k) { removed.add(k); return this; }
                @Override public Editor clear() { clear = true; return this; }
                @Override public boolean commit() { apply(); return true; }
                @Override public void apply() {
                    if (clear) m.clear();
                    for (String k : removed) m.remove(k);
                    m.putAll(put);
                }
            };
        }
    }

    /** A Context that serves one MapPrefs per file name and records the modes asked for. */
    static final class FakeContext extends ContextWrapper {
        final Map<String, MapPrefs> files = new HashMap<>();
        final Map<String, Integer> modes = new HashMap<>();

        FakeContext() { super(null); }

        MapPrefs file(String name) {
            MapPrefs p = files.get(name);
            if (p == null) { p = new MapPrefs(); files.put(name, p); }
            return p;
        }

        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            modes.put(name, mode);
            return file(name);
        }
        @Override public String getPackageName() { return "com.voice2sms"; }
        @Override public Context getApplicationContext() { return this; }
        @Override public Context createDeviceProtectedStorageContext() { return this; }
    }

    // ------------------------------------------------------------------ reflection helpers

    private static Class<?> cls() {
        try {
            return Class.forName(CLASS);
        } catch (ClassNotFoundException e) {
            fail(CLASS + " does not exist yet");
            return null;
        }
    }

    private static Object constant(String name) throws Exception {
        Field f = cls().getDeclaredField(name);
        assertTrue(name + " is static", Modifier.isStatic(f.getModifiers()));
        f.setAccessible(true);
        return f.get(null);
    }

    private static Object call(String name, Object... args) throws Throwable {
        Class<?>[] types = new Class<?>[args.length];
        types[0] = Context.class;
        for (int i = 1; i < args.length; i++) types[i] = String.class;
        Method m;
        try {
            m = cls().getMethod(name, types);
        } catch (NoSuchMethodException e) {
            fail("missing public static " + name + " on " + CLASS);
            return null;
        }
        assertTrue(name + " is static", Modifier.isStatic(m.getModifiers()));
        try {
            return m.invoke(null, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    /** The public static setter (Context, String) whose name starts with "set" and contains hint. */
    private static Method setter(String... hints) {
        List<Method> found = new ArrayList<>();
        for (Method m : cls().getMethods()) {
            if (!Modifier.isStatic(m.getModifiers())) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length != 2 || p[0] != Context.class || p[1] != String.class) continue;
            String n = m.getName().toLowerCase(java.util.Locale.ROOT);
            if (!n.startsWith("set")) continue;
            for (String h : hints) {
                if (n.contains(h)) { found.add(m); break; }
            }
        }
        assertEquals("exactly one public static set...(Context, String) for " + java.util.Arrays.toString(hints)
                + " on " + CLASS + ", found " + found, 1, found.size());
        return found.get(0);
    }

    private static void set(Method setter, Context c, String v) throws Throwable {
        try {
            setter.invoke(null, c, v);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Method openInSetter() { return setter("openin", "open_in", "choice"); }

    private static Method accountSetter() { return setter("account"); }

    // ------------------------------------------------------------------ pinned constants

    @Test public void pinnedFileAndKeyNames() throws Exception {
        assertEquals(FILE, constant("FILE"));
        assertEquals(KEY_OPEN_IN, constant("KEY_OPEN_IN"));
        assertEquals(KEY_ACCOUNT, constant("KEY_ACCOUNT"));
    }

    // ------------------------------------------------------------------ unset (upgrade/restore)

    @Test public void unsetChoiceReadsNullAndBehavesAsWebview() throws Throwable {
        FakeContext c = new FakeContext();
        assertNull("getOpenIn is null while unset", call("getOpenIn", c));
        assertEquals("unset behaves as webview", Boolean.FALSE, call("isNativeChosen", c));
        assertNull("no account while unset", call("getAccount", c));
    }

    @Test public void readingNeverWritesADefault() throws Throwable {
        // Upgrades and restores leave the choice unset: reads must not store one.
        FakeContext c = new FakeContext();
        call("getOpenIn", c);
        call("isNativeChosen", c);
        call("getAccount", c);
        for (Map.Entry<String, MapPrefs> e : c.files.entrySet()) {
            assertTrue("reads wrote to " + e.getKey() + ": " + e.getValue().m, e.getValue().m.isEmpty());
        }
    }

    // ------------------------------------------------------------------ reads from the file

    @Test public void readsTheChoiceFromTheNativeComposeFile() throws Throwable {
        FakeContext c = new FakeContext();
        c.file(FILE).m.put(KEY_OPEN_IN, "native");
        assertEquals("native", call("getOpenIn", c));
        assertEquals(Boolean.TRUE, call("isNativeChosen", c));
        assertEquals("private file", Integer.valueOf(Context.MODE_PRIVATE), c.modes.get(FILE));

        c.file(FILE).m.put(KEY_OPEN_IN, "webview");
        assertEquals("webview", call("getOpenIn", c));
        assertEquals(Boolean.FALSE, call("isNativeChosen", c));
    }

    @Test public void onlyNativeCountsAsNativeChosen() throws Throwable {
        for (String v : new String[] {"webview", "", "NATIVE_X", "nativ"}) {
            FakeContext c = new FakeContext();
            c.file(FILE).m.put(KEY_OPEN_IN, v);
            assertEquals("value " + v, Boolean.FALSE, call("isNativeChosen", c));
        }
    }

    @Test public void choiceInTheDefaultPrefsIsNotRead() throws Throwable {
        // The keys live in nativecompose_prefs only (backup-excluded); a same-named key in the
        // backed-up default prefs (e.g. a persisting ListPreference, or a restore) is ignored.
        FakeContext c = new FakeContext();
        c.file("com.voice2sms_preferences").m.put(KEY_OPEN_IN, "native");
        c.file("com.voice2sms_preferences").m.put(KEY_ACCOUNT, ACCOUNT);
        assertNull(call("getOpenIn", c));
        assertEquals(Boolean.FALSE, call("isNativeChosen", c));
        assertNull(call("getAccount", c));
    }

    @Test public void readsTheStoredAccount() throws Throwable {
        FakeContext c = new FakeContext();
        c.file(FILE).m.put(KEY_OPEN_IN, "native");
        c.file(FILE).m.put(KEY_ACCOUNT, ACCOUNT);
        assertEquals(ACCOUNT, call("getAccount", c));
    }

    // ------------------------------------------------------------------ setters write the same keys

    @Test public void choiceSetterWritesTheSameKeyBothScreensRead() throws Throwable {
        Method setOpenIn = openInSetter();
        FakeContext c = new FakeContext();
        set(setOpenIn, c, "native");
        assertEquals("native", c.file(FILE).m.get(KEY_OPEN_IN));
        assertEquals("native", call("getOpenIn", c));
        assertEquals(Boolean.TRUE, call("isNativeChosen", c));

        set(setOpenIn, c, "webview");
        assertEquals("webview", c.file(FILE).m.get(KEY_OPEN_IN));
        assertEquals("webview", call("getOpenIn", c));
        assertEquals(Boolean.FALSE, call("isNativeChosen", c));
        assertFalse("nothing written to the backed-up default prefs",
                c.file("com.voice2sms_preferences").m.containsKey(KEY_OPEN_IN));
    }

    @Test public void accountSetterWritesTheSameKeyBothScreensRead() throws Throwable {
        Method setAccount = accountSetter();
        FakeContext c = new FakeContext();
        c.file(FILE).m.put(KEY_OPEN_IN, "native");
        set(setAccount, c, ACCOUNT);
        assertEquals(ACCOUNT, c.file(FILE).m.get(KEY_ACCOUNT));
        assertEquals(ACCOUNT, call("getAccount", c));
        assertEquals("the account does not change the choice", "native", call("getOpenIn", c));
    }

    @Test public void aWriteThroughOneContextShowsThroughAnother() throws Throwable {
        // Wizard and Settings are different Activities; both go through the same file.
        FakeContext wizard = new FakeContext();
        FakeContext settings = new FakeContext();
        settings.files.put(FILE, wizard.file(FILE));
        set(openInSetter(), wizard, "native");
        set(accountSetter(), wizard, ACCOUNT);
        assertEquals("native", call("getOpenIn", settings));
        assertEquals(ACCOUNT, call("getAccount", settings));
        set(openInSetter(), settings, "webview");
        assertEquals(Boolean.FALSE, call("isNativeChosen", wizard));
    }

    // ------------------------------------------------------------------ breaker reset (OD93)

    @Test public void resetBreakerZeroesLayoutFallbacks() throws Throwable {
        FakeContext c = new FakeContext();
        c.file(DIAG).m.put("layout_fallbacks", 3);
        c.file(DIAG).m.put("layout_version", 4051257L);
        c.file(FILE).m.put(KEY_OPEN_IN, "native");
        c.file(FILE).m.put(KEY_ACCOUNT, ACCOUNT);
        call("resetBreaker", c);
        assertEquals("layout_fallbacks zeroed", 0, c.file(DIAG).getInt("layout_fallbacks", 0));
        assertEquals("diag file is private", Integer.valueOf(Context.MODE_PRIVATE), c.modes.get(DIAG));
        assertEquals("choice untouched", "native", c.file(FILE).m.get(KEY_OPEN_IN));
        assertEquals("account untouched", ACCOUNT, c.file(FILE).m.get(KEY_ACCOUNT));
    }

    @Test public void resetBreakerOnAFreshInstallIsHarmless() throws Throwable {
        FakeContext c = new FakeContext();
        call("resetBreaker", c);
        assertEquals(0, c.file(DIAG).getInt("layout_fallbacks", 0));
        assertNull("does not set a choice", call("getOpenIn", c));
    }

    @Test public void classIsPresent() {
        assertNotNull(cls());
        assertFalse("utility class, not an Activity", android.app.Activity.class.isAssignableFrom(cls()));
    }
}
