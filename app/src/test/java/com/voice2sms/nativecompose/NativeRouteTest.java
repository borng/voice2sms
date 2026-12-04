package com.voice2sms.nativecompose;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Acceptance AC2 (R2, D63, OD49, F14, F23, OD66, OD93): JVM table test of the pure routing
 * function {@code com.voice2sms.nativecompose.NativeRoute.decide(NativeRoute.Input)}.
 *
 * <p>Pinned contract: {@code static Decision decide(Input in)}; {@code Input} is a plain value
 * class with public fields {@code String openIn; boolean reviewEntry; boolean
 * hasForceAutoSendExtra; boolean scheduled; String[] recipients (raw); String body; boolean
 * screenOn; boolean unlocked; boolean a11yBound; boolean gvInstalledEnabled; String account;
 * boolean breakerTripped}. {@code Decision} carries {@code kind} (WEBVIEW | NATIVE), {@code reason}
 * (NONE, NOT_CHOSEN, AUTO_SEND, SCHEDULED, NOT_REVIEW_ENTRY, NO_RECIPIENT, MULTI_RECIPIENT,
 * BAD_NUMBER, EMPTY_BODY, LOCKED, A11Y_OFF, GV_MISSING, NO_ACCOUNT, GV_CHANGED), {@code e164}
 * (when NATIVE) and {@code toastUser} (true iff openIn == native, kind == WEBVIEW and the reason
 * is a precondition failure).
 *
 * <p>Method: start from one input where every precondition holds (NATIVE), then break exactly one
 * precondition per row and expect WEBVIEW with that row's reason. The spec does not order the
 * reasons when several preconditions fail at once, so no row breaks two (except the share entry,
 * which by definition is both "not a review entry" and "no recipient": either reason is accepted).
 *
 * <p>Interpretation recorded in the tests report: NOT_CHOSEN never toasts (the user did not choose
 * native). Auto-send, scheduled and share entries "always get WEBVIEW" (R2) and are categorical
 * routes, not failed preconditions of a native compose; these tests assert only their kind and
 * reason, not their toast flag.
 *
 * <p>Numbers are fictional (NANP 555-01xx range; UK Ofcom drama range). The class is reached by
 * reflection so the rest of the suite still compiles before it exists; enum values are compared by
 * {@code name()} so the tests do not depend on where Kind/Reason are nested.
 */
public class NativeRouteTest {

    private static final String CLS = "com.voice2sms.nativecompose.NativeRoute";

    /** Fictional NANP number used across the table, and its E.164 form. */
    private static final String RAW = "(202) 555-0143";
    private static final String E164 = "+12025550143";
    private static final String RAW_2 = "202-555-0178";

    private static final Set<String> PRECONDITION_REASONS = new HashSet<>(Arrays.asList(
            "NO_RECIPIENT", "MULTI_RECIPIENT", "BAD_NUMBER", "EMPTY_BODY", "LOCKED", "A11Y_OFF",
            "GV_MISSING", "NO_ACCOUNT", "GV_CHANGED"));

    // ------------------------------------------------------------------ reflection harness

    private static Class<?> routeClass() {
        try {
            return Class.forName(CLS);
        } catch (ClassNotFoundException e) {
            fail("missing class " + CLS + " (R2)");
            return null;
        }
    }

    private static Class<?> inputClass() {
        try {
            return Class.forName(CLS + "$Input");
        } catch (ClassNotFoundException e) {
            fail("missing nested value class NativeRoute.Input (R2)");
            return null;
        }
    }

    /** A plain builder over the pinned Input fields; every precondition holds by default. */
    private static final class In {
        final Map<String, Object> f = new HashMap<>();

        In() {
            f.put("openIn", "native");
            f.put("reviewEntry", true);
            f.put("hasForceAutoSendExtra", false);
            f.put("scheduled", false);
            f.put("recipients", new String[] {RAW});
            f.put("body", "see you at six");
            f.put("screenOn", true);
            f.put("unlocked", true);
            f.put("a11yBound", true);
            f.put("gvInstalledEnabled", true);
            f.put("account", "someone@example.com");
            f.put("breakerTripped", false);
        }

        In set(String name, Object value) {
            assertTrue("unknown Input field in test: " + name, f.containsKey(name));
            f.put(name, value);
            return this;
        }

        Object build() throws Exception {
            Class<?> c = inputClass();
            Object in = c.getDeclaredConstructor().newInstance();
            for (Map.Entry<String, Object> e : f.entrySet()) {
                Field fld;
                try {
                    fld = c.getField(e.getKey());
                } catch (NoSuchFieldException nf) {
                    fail("NativeRoute.Input lacks public field " + e.getKey());
                    return null;
                }
                fld.set(in, e.getValue());
            }
            return in;
        }
    }

    /** Snapshot of a Decision with enums flattened to their names. */
    private static final class Out {
        String kind;
        String reason;
        String e164;
        boolean toastUser;

        @Override public String toString() {
            return kind + "/" + reason + " e164=" + (e164 == null ? "null" : "set") + " toast=" + toastUser;
        }
    }

    private static Out decide(In in) throws Exception {
        Class<?> rc = routeClass();
        Class<?> ic = inputClass();
        Method m;
        try {
            m = rc.getMethod("decide", ic);
        } catch (NoSuchMethodException e) {
            fail("missing static NativeRoute.decide(NativeRoute.Input)");
            return null;
        }
        assertTrue("decide must be static", Modifier.isStatic(m.getModifiers()));
        Object d;
        try {
            d = m.invoke(null, in.build());
        } catch (InvocationTargetException e) {
            throw new AssertionError("decide threw " + e.getCause(), e.getCause());
        }
        assertTrue("decide returned null", d != null);
        Out o = new Out();
        o.kind = name(field(d, "kind"));
        o.reason = name(field(d, "reason"));
        Object e = field(d, "e164");
        o.e164 = e == null ? null : (String) e;
        o.toastUser = (Boolean) field(d, "toastUser");
        return o;
    }

    private static Object field(Object d, String name) throws Exception {
        try {
            Field f = d.getClass().getField(name);
            return f.get(d);
        } catch (NoSuchFieldException e) {
            fail("NativeRoute.Decision lacks public field " + name);
            return null;
        }
    }

    private static String name(Object enumValue) {
        assertTrue("Decision enum field is null", enumValue != null);
        assertTrue("Decision kind/reason must be enums", enumValue instanceof Enum);
        return ((Enum<?>) enumValue).name();
    }

    private static void assertWebview(String row, In in, String reason, boolean toast) throws Exception {
        Out o = decide(in);
        assertEquals(row + ": kind (" + o + ")", "WEBVIEW", o.kind);
        assertEquals(row + ": reason (" + o + ")", reason, o.reason);
        assertEquals(row + ": toastUser (" + o + ")", toast, o.toastUser);
    }

    private static void assertNative(String row, In in, String e164) throws Exception {
        Out o = decide(in);
        assertEquals(row + ": kind (" + o + ")", "NATIVE", o.kind);
        assertEquals(row + ": reason (" + o + ")", "NONE", o.reason);
        assertEquals(row + ": e164", e164, o.e164);
        assertFalse(row + ": NATIVE never toasts", o.toastUser);
    }

    // ------------------------------------------------------------------ contract shape

    @Test public void reasonEnumHoldsExactlyThePinnedValues() throws Exception {
        Out o = decide(new In());
        Object reason = field(newDecisionVia(new In()), "reason");
        Object[] all = reason.getClass().getEnumConstants();
        Set<String> names = new HashSet<>();
        for (Object v : all) names.add(((Enum<?>) v).name());
        assertEquals(new HashSet<>(Arrays.asList("NONE", "NOT_CHOSEN", "AUTO_SEND", "SCHEDULED",
                "NOT_REVIEW_ENTRY", "NO_RECIPIENT", "MULTI_RECIPIENT", "BAD_NUMBER", "EMPTY_BODY",
                "LOCKED", "A11Y_OFF", "GV_MISSING", "NO_ACCOUNT", "GV_CHANGED")), names);
        Object kind = field(newDecisionVia(new In()), "kind");
        Set<String> kinds = new HashSet<>();
        for (Object v : kind.getClass().getEnumConstants()) kinds.add(((Enum<?>) v).name());
        assertEquals(new HashSet<>(Arrays.asList("WEBVIEW", "NATIVE")), kinds);
        assertEquals("NATIVE", o.kind);
    }

    private static Object newDecisionVia(In in) throws Exception {
        Method m = routeClass().getMethod("decide", inputClass());
        return m.invoke(null, in.build());
    }

    // ------------------------------------------------------------------ the one NATIVE row

    @Test public void allPreconditionsHold_native_withE164() throws Exception {
        assertNative("all hold", new In(), E164);
    }

    @Test public void recipientFormatsNormalizeThroughPhoneNumbersRule() throws Exception {
        String[] raws = {"2025550143", "+12025550143", "1 202 555 0143", "+1 (202) 555-0143",
                "202.555.0143", "  (202) 555-0143  "};
        for (String raw : raws) {
            assertNative("raw '" + raw + "'", new In().set("recipients", new String[] {raw}), E164);
        }
    }

    @Test public void bodyWithSurroundingWhitespace_stillNative() throws Exception {
        assertNative("padded body", new In().set("body", "  ok  \n"), E164);
    }

    // ------------------------------------------------------------------ choice

    @Test public void choiceUnset_webviewNotChosen_noToast() throws Exception {
        assertWebview("openIn null", new In().set("openIn", null), "NOT_CHOSEN", false);
    }

    @Test public void choiceWebview_webviewNotChosen_noToast() throws Exception {
        assertWebview("openIn webview", new In().set("openIn", "webview"), "NOT_CHOSEN", false);
    }

    @Test public void choiceNotNative_neverNative_neverToasts_evenWhenEverythingElseFails() throws Exception {
        In bad = new In().set("openIn", "webview").set("screenOn", false).set("unlocked", false)
                .set("a11yBound", false).set("gvInstalledEnabled", false).set("account", null)
                .set("breakerTripped", true).set("body", "").set("recipients", new String[0]);
        Out o = decide(bad);
        assertEquals("WEBVIEW", o.kind);
        assertFalse("user did not choose native: no toast (" + o + ")", o.toastUser);
        Out o2 = decide(bad.set("openIn", null));
        assertEquals("WEBVIEW", o2.kind);
        assertFalse("choice unset: no toast (" + o2 + ")", o2.toastUser);
    }

    // ------------------------------------------------------------------ categorical WEBVIEW entries

    @Test public void autoSend_validTokenOrNot_alwaysWebview() throws Exception {
        // F23: the mere presence of force_auto_send sends the compose to the WebView, whether or
        // not AutoSendAuth accepted the token (a forged flag on a review SENDTO included).
        Out o = decide(new In().set("hasForceAutoSendExtra", true));
        assertEquals("F23 kind (" + o + ")", "WEBVIEW", o.kind);
        assertEquals("F23 reason (" + o + ")", "AUTO_SEND", o.reason);
    }

    @Test public void autoSend_onGeminiStyleNonReviewEntry_webview() throws Exception {
        Out o = decide(new In().set("hasForceAutoSendExtra", true).set("reviewEntry", false));
        assertEquals("WEBVIEW", o.kind);
        assertTrue("auto-send without review entry (" + o + ")",
                "AUTO_SEND".equals(o.reason) || "NOT_REVIEW_ENTRY".equals(o.reason));
    }

    @Test public void scheduledSend_alwaysWebview() throws Exception {
        Out o = decide(new In().set("scheduled", true));
        assertEquals("scheduled kind (" + o + ")", "WEBVIEW", o.kind);
        assertEquals("scheduled reason (" + o + ")", "SCHEDULED", o.reason);
    }

    @Test public void notAReviewEntry_webview() throws Exception {
        Out o = decide(new In().set("reviewEntry", false));
        assertEquals("non-review kind (" + o + ")", "WEBVIEW", o.kind);
        assertEquals("non-review reason (" + o + ")", "NOT_REVIEW_ENTRY", o.reason);
    }

    @Test public void shareIntoVoice2sms_noRecipient_webview() throws Exception {
        // ACTION_SEND share: not a review entry and carries no recipient.
        for (Object recips : new Object[] {null, new String[0]}) {
            Out o = decide(new In().set("reviewEntry", false).set("recipients", recips));
            assertEquals("share kind (" + o + ")", "WEBVIEW", o.kind);
            assertTrue("share reason (" + o + ")",
                    "NOT_REVIEW_ENTRY".equals(o.reason) || "NO_RECIPIENT".equals(o.reason));
            assertEquals("share: no e164", null, o.e164);
        }
    }

    @Test public void autoSendAndScheduled_neverNative_acrossEveryOtherInputCombination() throws Exception {
        // I2: whatever else holds, force_auto_send or scheduled never route native.
        boolean[] tf = {true, false};
        for (boolean force : tf) for (boolean sched : tf) {
            if (!force && !sched) continue;
            for (boolean review : tf) for (boolean screen : tf) for (boolean unlocked : tf)
            for (boolean a11y : tf) for (boolean gv : tf) for (boolean breaker : tf) {
                In in = new In().set("hasForceAutoSendExtra", force).set("scheduled", sched)
                        .set("reviewEntry", review).set("screenOn", screen).set("unlocked", unlocked)
                        .set("a11yBound", a11y).set("gvInstalledEnabled", gv).set("breakerTripped", breaker);
                Out o = decide(in);
                assertEquals("force=" + force + " sched=" + sched + " -> " + o, "WEBVIEW", o.kind);
                assertNotEquals("WEBVIEW never carries reason NONE", "NONE", o.reason);
            }
        }
    }

    // ------------------------------------------------------------------ recipient preconditions

    @Test public void noRecipient_webviewNoRecipient_toast() throws Exception {
        assertWebview("recipients null", new In().set("recipients", null), "NO_RECIPIENT", true);
        assertWebview("recipients empty", new In().set("recipients", new String[0]), "NO_RECIPIENT", true);
    }

    @Test public void twoRecipients_webviewMultiRecipient_toast() throws Exception {
        assertWebview("two valid numbers", new In().set("recipients", new String[] {RAW, RAW_2}),
                "MULTI_RECIPIENT", true);
    }

    @Test public void unparseableRecipient_webviewBadNumber_toast() throws Exception {
        String[] bad = {"12345", "555-0143", "Pat", "20255501430000", "(102) 555-0143"};
        for (String raw : bad) {
            assertWebview("raw '" + raw + "'", new In().set("recipients", new String[] {raw}),
                    "BAD_NUMBER", true);
        }
    }

    @Test public void nonNanpRecipient_webviewBadNumber_toast() throws Exception {
        // OD93: a valid E.164 outside +1 is still BAD_NUMBER (NANP only).
        assertWebview("UK number", new In().set("recipients", new String[] {"+447700900123"}),
                "BAD_NUMBER", true);
    }

    // ------------------------------------------------------------------ body (OD66)

    @Test public void emptyBody_webviewEmptyBody_toast() throws Exception {
        assertWebview("body null", new In().set("body", null), "EMPTY_BODY", true);
        assertWebview("body empty", new In().set("body", ""), "EMPTY_BODY", true);
        assertWebview("body whitespace", new In().set("body", "  \n\t "), "EMPTY_BODY", true);
    }

    // ------------------------------------------------------------------ device preconditions

    @Test public void screenOff_webviewLocked_toast() throws Exception {
        assertWebview("screen off", new In().set("screenOn", false), "LOCKED", true);
    }

    @Test public void keyguardLocked_webviewLocked_toast() throws Exception {
        assertWebview("keyguard locked", new In().set("unlocked", false), "LOCKED", true);
    }

    @Test public void accessibilityNotBound_webviewA11yOff_toast() throws Exception {
        assertWebview("a11y unbound", new In().set("a11yBound", false), "A11Y_OFF", true);
    }

    @Test public void gvMissingOrDisabled_webviewGvMissing_toast() throws Exception {
        assertWebview("GV missing", new In().set("gvInstalledEnabled", false), "GV_MISSING", true);
    }

    @Test public void noNativeAccount_webviewNoAccount_toast() throws Exception {
        assertWebview("account null", new In().set("account", null), "NO_ACCOUNT", true);
        assertWebview("account empty", new In().set("account", ""), "NO_ACCOUNT", true);
    }

    @Test public void breakerTripped_webviewGvChanged_toast() throws Exception {
        assertWebview("breaker tripped", new In().set("breakerTripped", true), "GV_CHANGED", true);
    }

    // ------------------------------------------------------------------ toast rule

    @Test public void toastUser_trueExactlyForPreconditionFailuresWhenNativeChosen() throws Exception {
        In[] rows = {
            new In().set("recipients", null),
            new In().set("recipients", new String[] {RAW, RAW_2}),
            new In().set("recipients", new String[] {"+447700900123"}),
            new In().set("body", " "),
            new In().set("screenOn", false),
            new In().set("unlocked", false),
            new In().set("a11yBound", false),
            new In().set("gvInstalledEnabled", false),
            new In().set("account", null),
            new In().set("breakerTripped", true),
        };
        for (In in : rows) {
            Out o = decide(in);
            assertEquals("WEBVIEW", o.kind);
            assertTrue("reason is a precondition failure (" + o + ")", PRECONDITION_REASONS.contains(o.reason));
            assertTrue("native chosen + precondition failure -> toast (" + o + ")", o.toastUser);
            // Same input with the choice not native: same kind, never a toast.
            Out off = decide(in.set("openIn", "webview"));
            assertEquals("WEBVIEW", off.kind);
            assertFalse("not chosen -> no toast (" + off + ")", off.toastUser);
        }
    }

    @Test public void decide_isDeterministic_andDoesNotMutateInput() throws Exception {
        In in = new In();
        Object built = in.build();
        String[] recips = (String[]) inputClass().getField("recipients").get(built);
        Method m = routeClass().getMethod("decide", inputClass());
        Object d1 = m.invoke(null, built);
        Object d2 = m.invoke(null, built);
        assertEquals(name(field(d1, "kind")), name(field(d2, "kind")));
        assertEquals(field(d1, "e164"), field(d2, "e164"));
        assertEquals("recipients array untouched", RAW, recips[0]);
        assertEquals("body untouched", "see you at six", inputClass().getField("body").get(built));
    }
}
