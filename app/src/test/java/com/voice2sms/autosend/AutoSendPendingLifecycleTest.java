package com.voice2sms.autosend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * AC9 (R12, JVM half), implementer's own: the autosend_pending marker lifecycle over an in-memory
 * SharedPreferences: written at acceptance with fired=false, fired at FIRED, every delete path,
 * the 10 min expiry and the next-start wording. Fictional values only.
 */
public class AutoSendPendingLifecycleTest {

    private static final String ID = "00112233aabbccdd";
    private static final String RECIPIENT = "+12025550123";
    private static final String BODY = "Running late";
    private static final long T0 = 1_700_000_000_000L;

    @Test
    public void writtenAtAcceptance_withFiredFalse() {
        FakePrefs p = new FakePrefs();
        AutoSendPending.write(p, ID, RECIPIENT, BODY, 44001, T0);
        assertEquals(ID, p.getString(AutoSendPending.KEY_ID, null));
        assertEquals(RECIPIENT, p.getString(AutoSendPending.KEY_RECIPIENT, null));
        assertEquals(BODY, p.getString(AutoSendPending.KEY_BODY, null));
        assertEquals(T0, p.getLong(AutoSendPending.KEY_TIMESTAMP, 0L));
        assertEquals(44001, p.getInt(AutoSendPending.KEY_NOTIFICATION, 0));
        assertFalse(p.getBoolean(AutoSendPending.KEY_FIRED, true));
        assertEquals(AutoSendPending.Next.NOT_SENT, AutoSendPending.check(p, T0 + 1_000L));
    }

    @Test
    public void firedAtFired_onlyForItsOwnId() {
        FakePrefs p = new FakePrefs();
        AutoSendPending.write(p, ID, RECIPIENT, BODY, 44001, T0);
        AutoSendPending.markFired(p, "ffffffffffffffff");
        assertFalse(p.getBoolean(AutoSendPending.KEY_FIRED, false));
        AutoSendPending.markFired(p, ID);
        assertTrue(p.getBoolean(AutoSendPending.KEY_FIRED, false));
        assertEquals(AutoSendPending.Next.MAY_HAVE_SENT, AutoSendPending.check(p, T0 + 1_000L));
    }

    @Test
    public void deletePaths_removeOnlyTheirOwnMarker() {
        // SENT, UNDONE, a Review/Edit tap and the dismissal all go through deleteIf(id).
        FakePrefs p = new FakePrefs();
        AutoSendPending.write(p, ID, RECIPIENT, BODY, 44001, T0);
        AutoSendPending.deleteIf(p, "ffffffffffffffff");
        assertEquals(ID, p.getString(AutoSendPending.KEY_ID, null));
        AutoSendPending.deleteIf(p, null);
        assertEquals(ID, p.getString(AutoSendPending.KEY_ID, null));
        AutoSendPending.deleteIf(p, ID);
        assertNull(p.getString(AutoSendPending.KEY_ID, null));
        assertNull(p.getString(AutoSendPending.KEY_BODY, null));
        assertEquals(AutoSendPending.Next.NONE, AutoSendPending.check(p, T0));
    }

    @Test
    public void aNewAcceptanceReplacesTheOldMarker() {
        FakePrefs p = new FakePrefs();
        AutoSendPending.write(p, ID, RECIPIENT, BODY, 44001, T0);
        AutoSendPending.markFired(p, ID);
        AutoSendPending.write(p, "0000000000000001", RECIPIENT, "Other", 44002, T0 + 5);
        assertEquals("0000000000000001", p.getString(AutoSendPending.KEY_ID, null));
        assertFalse(p.getBoolean(AutoSendPending.KEY_FIRED, true));
    }

    @Test
    public void expiry_tenMinutes_deletesUnread() {
        assertEquals(10 * 60 * 1000L, AutoSendPending.EXPIRY_MS);
        FakePrefs p = new FakePrefs();
        AutoSendPending.write(p, ID, RECIPIENT, BODY, 44001, T0);
        assertEquals(AutoSendPending.Next.NOT_SENT, AutoSendPending.check(p, T0 + AutoSendPending.EXPIRY_MS - 1));
        assertEquals(AutoSendPending.Next.DELETE, AutoSendPending.check(p, T0 + AutoSendPending.EXPIRY_MS));
        assertNull("a stale marker is deleted unread", p.getString(AutoSendPending.KEY_ID, null));
    }

    @Test
    public void onStart_table() {
        assertEquals(AutoSendPending.Next.NONE, AutoSendPending.onStart(false, T0, true, T0));
        assertEquals(AutoSendPending.Next.DELETE, AutoSendPending.onStart(true, 0L, false, T0));
        assertEquals(AutoSendPending.Next.NOT_SENT, AutoSendPending.onStart(true, T0, false, T0));
        assertEquals(AutoSendPending.Next.MAY_HAVE_SENT, AutoSendPending.onStart(true, T0, true, T0 + 599_999L));
        assertEquals(AutoSendPending.Next.DELETE, AutoSendPending.onStart(true, T0, true, T0 + 600_000L));
    }

    @Test
    public void nextStartWording() {
        assertEquals("Not sent: voice2sms closed before sending",
                AutoSendPending.nextStartTitle(AutoSendPending.Next.NOT_SENT));
        assertEquals("May not have been sent: check Google Voice",
                AutoSendPending.nextStartTitle(AutoSendPending.Next.MAY_HAVE_SENT));
        assertNull(AutoSendPending.nextStartTitle(AutoSendPending.Next.NONE));
        assertNull(AutoSendPending.nextStartTitle(AutoSendPending.Next.DELETE));
    }

    /** In-memory SharedPreferences (the interface only; no Android runtime). */
    static final class FakePrefs implements SharedPreferences {
        final Map<String, Object> map = new HashMap<>();

        @Override public Map<String, ?> getAll() { return new HashMap<>(map); }
        @Override public String getString(String k, String d) { Object v = map.get(k); return v instanceof String ? (String) v : d; }
        @Override public Set<String> getStringSet(String k, Set<String> d) { return d; }
        @Override public int getInt(String k, int d) { Object v = map.get(k); return v instanceof Integer ? (Integer) v : d; }
        @Override public long getLong(String k, long d) { Object v = map.get(k); return v instanceof Long ? (Long) v : d; }
        @Override public float getFloat(String k, float d) { return d; }
        @Override public boolean getBoolean(String k, boolean d) { Object v = map.get(k); return v instanceof Boolean ? (Boolean) v : d; }
        @Override public boolean contains(String k) { return map.containsKey(k); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}

        @Override public Editor edit() {
            return new Editor() {
                final Map<String, Object> puts = new HashMap<>();
                final Set<String> removes = new HashSet<>();
                boolean clear;

                @Override public Editor putString(String k, String v) { puts.put(k, v); return this; }
                @Override public Editor putStringSet(String k, Set<String> v) { puts.put(k, v); return this; }
                @Override public Editor putInt(String k, int v) { puts.put(k, v); return this; }
                @Override public Editor putLong(String k, long v) { puts.put(k, v); return this; }
                @Override public Editor putFloat(String k, float v) { puts.put(k, v); return this; }
                @Override public Editor putBoolean(String k, boolean v) { puts.put(k, v); return this; }
                @Override public Editor remove(String k) { removes.add(k); return this; }
                @Override public Editor clear() { clear = true; return this; }
                @Override public boolean commit() {
                    if (clear) map.clear();
                    for (String k : removes) map.remove(k);
                    map.putAll(puts);
                    return true;
                }
                @Override public void apply() { commit(); }
            };
        }
    }
}
