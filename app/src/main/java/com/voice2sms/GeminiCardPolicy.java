package com.voice2sms;

import java.util.List;

/**
 * Pure rules for Gemini's SMS card and its voice "Yes" (OD106, v2.1.1).
 *
 * <p>Gemini 17.78+ dropped the card title ({@code assistant_robin_floaty_title_text}) that v2.1.0
 * looked for, so the card was never cached. A card is now an SMS card when its Send button is on
 * screen and one of its text lines holds a +number.
 *
 * <p>After a spoken "Yes" Gemini closes its window, which looks exactly like Back or Home. The one
 * signal only a "Yes" produces is Gemini's own failed send (its SEND_SMS is blocked by setup step
 * 3): a toast such as "Permission to send SMS denied". So the voice path fires only on a Gemini
 * toast that arrives soon after the cached card was last on screen; a card that merely goes away
 * never sends.
 */
final class GeminiCardPolicy {

    /** A "Yes" toast must arrive within this long of the card last being seen on screen. */
    static final long YES_GRACE_MS = 15_000;
    /** A review SENDTO (Modify) this recent means the toast is not a "Yes". */
    static final long SENDTO_GUARD_MS = 2_000;

    private GeminiCardPolicy() {}

    /** True when the card on screen is Gemini's SMS card: its Send button plus a +number line. */
    static boolean isSmsCard(boolean sendButtonPresent, List<String> cardTexts) {
        return sendButtonPresent
                && cardTexts != null
                && GeminiSmsInterceptService.pickPhoneAndBody(cardTexts) != null;
    }

    /**
     * True when a notification-state event is Gemini's failed send after a voice "Yes".
     *
     * @param fromGemini       the event's package is Gemini's
     * @param isToast          the event is a toast (no {@code Notification} payload), not a notification
     * @param cached           a card's phone is cached and within its TTL
     * @param msSinceCardSeen  time since a scan last saw the card on screen
     * @param msSinceSendto    time since SmsHandlerActivity last received a SENDTO
     */
    static boolean isVoiceYes(boolean fromGemini, boolean isToast, boolean cached,
            long msSinceCardSeen, long msSinceSendto) {
        return fromGemini
                && isToast
                && cached
                && msSinceCardSeen >= 0
                && msSinceCardSeen <= YES_GRACE_MS
                && msSinceSendto > SENDTO_GUARD_MS;
    }
}
