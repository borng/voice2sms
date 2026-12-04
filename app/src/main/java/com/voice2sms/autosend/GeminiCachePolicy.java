package com.voice2sms.autosend;

import com.voice2sms.sendlater.voice.logic.PhoneNumbers;
import com.voice2sms.sendlater.voice.logic.RecipientResolver;

/**
 * R12a (OD88): whether a review SENDTO consumes the Gemini interceptor's cached SMS.
 *
 * <p>When the user taps Gemini's Modify/Edit, Gemini sends a SENDTO carrying the same recipient and
 * body it showed on its card. If the interceptor kept that cache, its watchdog could later read the
 * card's disappearance as a voice "Yes" and auto-send the unedited text. A matching review SENDTO
 * therefore consumes the cache. Pure Java: no Android types.
 */
public final class GeminiCachePolicy {

    private GeminiCachePolicy() {}

    /**
     * True iff both cached values are non-null, both phones normalize to the same E.164 under the
     * existing {@link PhoneNumbers} rule, and the bodies are equal after trimming.
     */
    public static boolean consumeOnReview(String cachedPhone, String cachedBody,
                                          String phone, String body) {
        if (cachedPhone == null || cachedBody == null || phone == null || body == null) {
            return false;
        }
        String cachedE164 = PhoneNumbers.toE164(cachedPhone, RecipientResolver.DEFAULT_REGION);
        if (cachedE164 == null) return false;
        if (!cachedE164.equals(PhoneNumbers.toE164(phone, RecipientResolver.DEFAULT_REGION))) {
            return false;
        }
        return cachedBody.trim().equals(body.trim());
    }
}
