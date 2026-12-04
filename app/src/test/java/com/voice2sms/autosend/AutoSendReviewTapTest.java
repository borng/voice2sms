package com.voice2sms.autosend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * R12 / OD98 (orchestrator security ruling): a Review/Edit tap reaches the exported
 * SmsHandlerActivity, so any app can send it any marker id and notification id. The tap may
 * delete the stored autosend_pending marker only when the id matches it, and may cancel a
 * notification only when that delete happened, using the notification id stored in the marker,
 * never the intent's extra.
 *
 * <p>Seam (package-private, pure over SharedPreferences): {@code static int
 * AutoSendPending.settleReviewTap(SharedPreferences p, String markerId)} deletes the marker when
 * {@code markerId} equals its stored id and returns the notification id stored in it; otherwise
 * it changes nothing and returns 0 ("cancel nothing"). {@code onReviewTap} cancels only that
 * returned id. Fictional values only.
 */
public class AutoSendReviewTapTest {

    private static final String ID = "00112233aabbccdd";
    private static final String OTHER = "ffffffffffffffff";
    private static final String RECIPIENT = "+12025550123";
    private static final String BODY = "Running late";
    private static final int STORED_NOTIF = 44001;
    private static final long T0 = 1_700_000_000_000L;

    /**
     * Calls the seam reflectively so the rest of the test source set still compiles while it is
     * missing; a missing or wrongly shaped seam fails these tests, not the build.
     */
    private static int settle(SharedPreferences p, String markerId) {
        try {
            Method m = AutoSendPending.class.getDeclaredMethod("settleReviewTap", SharedPreferences.class, String.class);
            assertTrue("settleReviewTap is static", Modifier.isStatic(m.getModifiers()));
            assertEquals("settleReviewTap returns the int notification id", int.class, m.getReturnType());
            m.setAccessible(true);
            return (Integer) m.invoke(null, p, markerId);
        } catch (NoSuchMethodException e) {
            throw new AssertionError("missing: static int AutoSendPending.settleReviewTap(SharedPreferences, String)");
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        } catch (InvocationTargetException e) {
            throw new AssertionError("settleReviewTap threw", e.getCause());
        }
    }

    private static AutoSendPendingLifecycleTest.FakePrefs withMarker() {
        AutoSendPendingLifecycleTest.FakePrefs p = new AutoSendPendingLifecycleTest.FakePrefs();
        AutoSendPending.write(p, ID, RECIPIENT, BODY, STORED_NOTIF, T0);
        return p;
    }

    @Test
    public void reviewTap_nonMatchingId_deletesNothingAndCancelsNothing() {
        AutoSendPendingLifecycleTest.FakePrefs p = withMarker();
        assertEquals("a foreign id cancels nothing", 0, settle(p, OTHER));
        assertEquals("the marker is untouched", ID, p.getString(AutoSendPending.KEY_ID, null));
        assertEquals(BODY, p.getString(AutoSendPending.KEY_BODY, null));
        assertEquals(STORED_NOTIF, p.getInt(AutoSendPending.KEY_NOTIFICATION, 0));
    }

    @Test
    public void reviewTap_nullId_deletesNothingAndCancelsNothing() {
        AutoSendPendingLifecycleTest.FakePrefs p = withMarker();
        assertEquals(0, settle(p, null));
        assertEquals(ID, p.getString(AutoSendPending.KEY_ID, null));
    }

    @Test
    public void reviewTap_noStoredMarker_cancelsNothing() {
        AutoSendPendingLifecycleTest.FakePrefs p = new AutoSendPendingLifecycleTest.FakePrefs();
        assertEquals(0, settle(p, ID));
        assertTrue(p.getAll().isEmpty());
    }

    @Test
    public void reviewTap_matchingId_deletesMarkerAndCancelsTheStoredNotificationId() {
        AutoSendPendingLifecycleTest.FakePrefs p = withMarker();
        assertEquals("cancels the notification id stored in the marker",
                STORED_NOTIF, settle(p, ID));
        assertNull("the marker is deleted", p.getString(AutoSendPending.KEY_ID, null));
        assertNull(p.getString(AutoSendPending.KEY_BODY, null));
        assertFalse(p.contains(AutoSendPending.KEY_NOTIFICATION));
        assertEquals("a second tap finds nothing to settle", 0, settle(p, ID));
    }

    @Test
    public void reviewTap_staleMatchAfterNewAcceptance_cancelsNothing() {
        // An Edit tap from an older request must not take down the newer request's notice.
        AutoSendPendingLifecycleTest.FakePrefs p = withMarker();
        AutoSendPending.write(p, "0000000000000001", RECIPIENT, "Other", 44002, T0 + 5);
        assertEquals(0, settle(p, ID));
        assertEquals("0000000000000001", p.getString(AutoSendPending.KEY_ID, null));
        assertEquals(44002, p.getInt(AutoSendPending.KEY_NOTIFICATION, 0));
    }

    /** onReviewTap's body, from its signature to the matching closing brace. */
    private static String onReviewTapBody() throws IOException {
        String src = AutoSendWiringSourceTest.read(
                AutoSendWiringSourceTest.JAVA.resolve("autosend/AutoSendPending.java"));
        int sig = src.indexOf("void onReviewTap(");
        assertTrue("AutoSendPending.onReviewTap exists", sig >= 0);
        int open = src.indexOf('{', sig);
        int depth = 0;
        for (int i = open; i < src.length(); i++) {
            char ch = src.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}' && --depth == 0) return src.substring(open, i + 1);
        }
        throw new AssertionError("unbalanced onReviewTap body");
    }

    @Test
    public void onReviewTap_neverTrustsTheIntentNotificationId_andCancelsOnlyWhatSettleReturned()
            throws IOException {
        String body = onReviewTapBody();
        assertFalse("onReviewTap must not read the notification id from the intent",
                body.contains("EXTRA_NOTIFICATION_ID"));
        Matcher assign = Pattern.compile("int\\s+(\\w+)\\s*=\\s*settleReviewTap\\(").matcher(body);
        String var = assign.find() ? assign.group(1) : null;
        boolean inlined = Pattern.compile("cancel\\(\\s*\\w+\\s*,\\s*settleReviewTap\\(").matcher(body).find();
        assertTrue("onReviewTap settles through settleReviewTap", var != null || inlined);
        Matcher cancel = Pattern.compile("AutoSendNotices\\.cancel\\(\\s*\\w+\\s*,\\s*([^;]+?)\\)\\s*;").matcher(body);
        while (cancel.find()) {
            String arg = cancel.group(1).trim();
            boolean ok = arg.startsWith("settleReviewTap(") || arg.equals(var);
            assertTrue("onReviewTap cancels only the id settleReviewTap returned, not: " + arg, ok);
        }
    }
}
