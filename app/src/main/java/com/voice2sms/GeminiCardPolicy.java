package com.voice2sms;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure rules for Gemini's SMS card and its Send tap (OD106/OD107, v2.1.1).
 *
 * <p>Gemini 17.78+ dropped the card title ({@code assistant_robin_floaty_title_text}) that v2.1.0
 * looked for, so the card was never cached. A card is now an SMS card when its Send button is on
 * screen and one of its text lines holds a +number, or its heading is a plain US number.
 *
 * <p>OD107: after a spoken "Yes" Gemini closes its window exactly as Back or Home would, and its
 * failed-send message ("Permission to send SMS denied") is text inside its own window, not a
 * toast. No signal tells a "Yes" apart, so the voice path is not intercepted: only a Send tap sends.
 */
final class GeminiCardPolicy {

    /** First line of an SMS card while Voice2SMS is the default SMS app: our own label. */
    private static final String OUR_LABEL = "Voice2SMS";
    /** A line that is a US number and nothing else. */
    private static final Pattern US_NUMBER = Pattern.compile(
            "(?:\\+?1[ .-]?)?\\(?([2-9]\\d{2})\\)?[ .-]?([2-9]\\d{2})[ .-]?(\\d{4})");

    private static final Pattern PLUS_NUMBER = Pattern.compile("\\+\\d{10,}");

    private GeminiCardPolicy() {}

    /** True for the card of our own SMS app; a call or contact card has another app's label. */
    static boolean isOurCard(List<String> cardTexts) {
        return cardTexts != null && !cardTexts.isEmpty() && OUR_LABEL.equals(cardTexts.get(0));
    }

    /** {@link #readNumberCard}: our card, but its recipient or message isn't certain. Nothing is sent. */
    static final String[] UNREADABLE = new String[0];

    /**
     * Asked to text a number rather than a contact, Gemini puts the number in our card's heading as
     * it was said: "Voice2SMS", "212-555-2368", message (no '+'; Pixel, 2026-12-17). That number is
     * then the recipient, as +1..., and the one other line is the message. A number in the message is
     * never the recipient, and a line we don't know is never sent as the message: any other shape is
     * {@link #UNREADABLE}. So are two cards at once, where an older one could be sent instead.
     *
     * @return [phone, body], {@link #UNREADABLE}, or null to let the +number rule read the card
     */
    static String[] readNumberCard(List<String> cardTexts) {
        if (!isOurCard(cardTexts)) return null;
        if (cardTexts.lastIndexOf(OUR_LABEL) > 0) return UNREADABLE;
        if (cardTexts.size() < 2) return null;
        String heading = plain(cardTexts.get(1));
        if (!isNumeric(heading)) return null; // a contact's name
        // Heading, "Mobile • +12125552368", message: the line with the +number is the recipient.
        if (cardTexts.size() > 3 && hasPlusNumber(cardTexts.get(2)) && !isNumeric(plain(cardTexts.get(2)))) {
            return null;
        }
        String phone = usNumber(heading);
        if (phone == null) return heading.matches("\\+\\d{10,}") ? null : UNREADABLE;
        String body = null;
        for (String line : cardTexts.subList(2, cardTexts.size())) {
            if (line == null || phone.equals(usNumber(plain(line)))) continue;
            if (body != null) return UNREADABLE;
            body = line;
        }
        return body == null ? UNREADABLE : new String[]{phone, body};
    }

    private static boolean hasPlusNumber(String line) {
        return line != null && PLUS_NUMBER.matcher(line).find();
    }

    /** Digits and punctuation only, with enough digits to be a phone number. */
    private static boolean isNumeric(String line) {
        return line.replaceAll("[^0-9]", "").length() >= 5 && !line.matches(".*\\p{L}.*");
    }

    /** Without hidden direction marks, and with plain spaces and hyphens. */
    private static String plain(String line) {
        return line == null ? "" : line.replaceAll("\\p{Cf}", "").replaceAll("\\p{Zs}", " ")
                .replaceAll("\\p{Pd}", "-").trim();
    }

    private static String usNumber(String plainLine) {
        Matcher m = US_NUMBER.matcher(plainLine);
        return m.matches() ? "+1" + m.group(1) + m.group(2) + m.group(3) : null;
    }

    /** True when the card on screen is Gemini's SMS card: its Send button plus a recipient number. */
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
