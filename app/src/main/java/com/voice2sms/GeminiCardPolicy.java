package com.voice2sms;

import java.util.List;

/**
 * Pure rules for Gemini's SMS card and its Send tap (OD106/OD107, v2.1.1).
 *
 * <p>Gemini 17.78+ dropped the card title ({@code assistant_robin_floaty_title_text}) that v2.1.0
 * looked for, so the card was never cached. A card is now an SMS card when its Send button is on
 * screen and one of its text lines holds a +number.
 *
 * <p>OD107: after a spoken "Yes" Gemini closes its window exactly as Back or Home would, and its
 * failed-send message ("Permission to send SMS denied") is text inside its own window, not a
 * toast. No signal tells a "Yes" apart, so the voice path is not intercepted: only a Send tap sends.
 */
final class GeminiCardPolicy {

    private GeminiCardPolicy() {}

    /** True when the card on screen is Gemini's SMS card: its Send button plus a +number line. */
    static boolean isSmsCard(boolean sendButtonPresent, List<String> cardTexts) {
        return sendButtonPresent
                && cardTexts != null
                && GeminiSmsInterceptService.pickPhoneAndBody(cardTexts) != null;
    }

    /** Where a Send tap's recipient and body come from (OD108). */
    enum TapSource { LIVE, CACHE, NONE }

    /**
     * OD108: the card on screen at the Send tap decides, not the cache. When Gemini's window
     * still shows a Send button, it sends that card's data only if it is an SMS card now (a
     * revised card, or a different card with the same button id, never sends an older card's
     * text). The cache is used only when the card has already gone from Gemini's window, or that
     * window can't be read, and only while it is fresh.
     *
     * @param geminiRootRead Gemini's own window was read (another app's window never counts)
     * @param liveSendButton that window still shows the card's Send button
     * @param liveIsSmsCard  that window is an SMS card ({@link #isSmsCard})
     * @param cacheFresh     a card cached within the TTL
     */
    static TapSource sendSource(boolean geminiRootRead, boolean liveSendButton,
            boolean liveIsSmsCard, boolean cacheFresh) {
        if (geminiRootRead && liveSendButton) return liveIsSmsCard ? TapSource.LIVE : TapSource.NONE;
        return cacheFresh ? TapSource.CACHE : TapSource.NONE;
    }

    /** OD108: a scan of Gemini's own window that shows no SMS card drops the cached card. */
    static boolean clearCacheOnScan(boolean geminiRootRead, boolean liveIsSmsCard) {
        return geminiRootRead && !liveIsSmsCard;
    }
}
