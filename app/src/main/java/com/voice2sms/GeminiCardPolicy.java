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
}
