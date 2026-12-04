package com.voice2sms.nativecompose;

import com.voice2sms.sendlater.voice.logic.PhoneNumbers;

/**
 * Routing for a compose handed to voice2sms (R2; D63, OD49, F14, F23, OD66, OD93): the voice2sms
 * WebView, or the native Google Voice app driven by the accessibility service.
 *
 * <p>Pure JVM: {@code SmsHandlerActivity} gathers the inputs (prefs, intent, device state) and
 * calls {@link #decide}; nothing here touches Android. {@code NATIVE} only when every
 * precondition holds; the first failing one names the reason. Auto-sends (any
 * {@code force_auto_send} extra, valid token or not), scheduled sends and non-review entries
 * (shares, unknown actions) are categorical WebView routes, never native (D63).
 */
public final class NativeRoute {

    private NativeRoute() {}

    /** Only NANP numbers go native (OD93). */
    private static final String NANP_PREFIX = "+1";

    public enum Kind { WEBVIEW, NATIVE }

    public enum Reason {
        /** NATIVE: every precondition held. */
        NONE,
        /** The user has not chosen the native app (unset or WebView). */
        NOT_CHOSEN,
        /** A force_auto_send extra is present (F23, D63). */
        AUTO_SEND,
        /** A scheduled send. */
        SCHEDULED,
        /** Not an sms:/smsto: VIEW or SENDTO (shares, unknown actions). */
        NOT_REVIEW_ENTRY,
        NO_RECIPIENT,
        MULTI_RECIPIENT,
        /** Not a full number, or not NANP (OD93). */
        BAD_NUMBER,
        /** Empty after trimming (OD66). */
        EMPTY_BODY,
        /** Screen off or keyguard locked. */
        LOCKED,
        /** voice2sms's accessibility service is not bound. */
        A11Y_OFF,
        /** Google Voice not installed or disabled. */
        GV_MISSING,
        /** No native account chosen. */
        NO_ACCOUNT,
        /** The version breaker (R6) is tripped: "Google Voice changed". */
        GV_CHANGED
    }

    /** Plain value class of every routing input. */
    public static final class Input {
        /** {@link NativeComposePrefs#NATIVE}, {@link NativeComposePrefs#WEBVIEW} or null (unset). */
        public String openIn;
        /** sms:/smsto: VIEW or SENDTO (Gemini Modify/Edit included). */
        public boolean reviewEntry;
        /** Any force_auto_send extra at all, whether or not its token is valid (F23). */
        public boolean hasForceAutoSendExtra;
        public boolean scheduled;
        /** Raw recipients as handed in (null or empty when none). */
        public String[] recipients;
        public String body;
        public boolean screenOn;
        public boolean unlocked;
        public boolean a11yBound;
        public boolean gvInstalledEnabled;
        public String account;
        public boolean breakerTripped;
    }

    /** The route; {@link #e164} is set only for {@link Kind#NATIVE}. */
    public static final class Decision {
        public final Kind kind;
        public final Reason reason;
        public final String e164;
        /** True iff native was chosen and a precondition failed: the handler names it in a toast. */
        public final boolean toastUser;

        Decision(Kind kind, Reason reason, String e164, boolean toastUser) {
            this.kind = kind;
            this.reason = reason;
            this.e164 = e164;
            this.toastUser = toastUser;
        }

        @Override public String toString() {
            return kind + "/" + reason + (toastUser ? " toast" : "");
        }
    }

    public static Decision decide(Input in) {
        if (in == null || !NativeComposePrefs.NATIVE.equals(in.openIn)) {
            return webview(Reason.NOT_CHOSEN, false);
        }
        // Categorical routes: never native, not a failed precondition.
        if (in.hasForceAutoSendExtra) return webview(Reason.AUTO_SEND, false);
        if (in.scheduled) return webview(Reason.SCHEDULED, false);
        if (!in.reviewEntry) return webview(Reason.NOT_REVIEW_ENTRY, false);

        // Preconditions of a native compose: a failure is toasted.
        String only = null;
        int count = 0;
        if (in.recipients != null) {
            for (String r : in.recipients) {
                if (r == null || r.trim().isEmpty()) continue;
                count++;
                only = r;
            }
        }
        if (count == 0) return webview(Reason.NO_RECIPIENT, true);
        if (count > 1) return webview(Reason.MULTI_RECIPIENT, true);
        String e164 = PhoneNumbers.toE164(only, "US");
        if (e164 == null || !e164.startsWith(NANP_PREFIX)) return webview(Reason.BAD_NUMBER, true);
        if (in.body == null || in.body.trim().isEmpty()) return webview(Reason.EMPTY_BODY, true);
        if (!in.screenOn || !in.unlocked) return webview(Reason.LOCKED, true);
        if (!in.a11yBound) return webview(Reason.A11Y_OFF, true);
        if (!in.gvInstalledEnabled) return webview(Reason.GV_MISSING, true);
        if (in.account == null || in.account.isEmpty()) return webview(Reason.NO_ACCOUNT, true);
        if (in.breakerTripped) return webview(Reason.GV_CHANGED, true);
        return new Decision(Kind.NATIVE, Reason.NONE, e164, false);
    }

    /**
     * Toast text naming why the compose opened in voice2sms instead of Google Voice; null for
     * reasons that are never toasted.
     */
    public static String toastText(Reason reason) {
        String why;
        switch (reason) {
            case NO_RECIPIENT: why = "no recipient"; break;
            case MULTI_RECIPIENT: why = "more than one recipient"; break;
            case BAD_NUMBER: why = "not a US or Canada phone number"; break;
            case EMPTY_BODY: why = "the message is empty"; break;
            case LOCKED: why = "the phone is locked"; break;
            case A11Y_OFF: why = "voice2sms accessibility is off"; break;
            case GV_MISSING: why = "the Google Voice app is missing or disabled"; break;
            case NO_ACCOUNT: why = "no Google Voice account chosen"; break;
            case GV_CHANGED: why = "Google Voice changed"; break;
            default: return null;
        }
        return "Opened in voice2sms: " + why;
    }

    private static Decision webview(Reason reason, boolean toast) {
        return new Decision(Kind.WEBVIEW, reason, null, toast);
    }
}
