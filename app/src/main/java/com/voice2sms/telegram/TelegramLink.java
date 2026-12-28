package com.voice2sms.telegram;

import java.util.Locale;

/**
 * Reads the Telegram link stored on a contact (in its website field) to say
 * exactly which chat the contact stands for:
 * <pre>
 *   tg://openmessage?chat_id=1234567890&amp;account_user_id=987654321   a group
 *   tg://openmessage?user_id=1234567&amp;account_user_id=987654321       a bot or Saved Messages
 * </pre>
 * The chat id may also be written as Telegram Web shows it (-123 or -100123).
 * {@code account_user_id} is optional: without it Telegram uses whichever
 * account is active. Anything else is refused rather than guessed at.
 * Pure JVM so it is unit-tested directly.
 */
public final class TelegramLink {

    private TelegramLink() {}

    /** True when the text is meant as a Telegram open-chat link (valid or not). */
    public static boolean looksLikeLink(String s) {
        return s != null && s.trim().toLowerCase(Locale.ROOT).startsWith("tg://openmessage");
    }

    /**
     * Builds the route for a contact's link.
     *
     * @param link     the website value, e.g. "tg://openmessage?chat_id=…"
     * @param phoneKey the contact's number as a {@link PhoneKey}
     * @param title    the contact's name, checked against the chat header before typing
     * @throws IllegalArgumentException when the link is not a well-formed open-chat link
     */
    public static TelegramRoute toRoute(String link, String phoneKey, String title) {
        if (link == null) throw new IllegalArgumentException("not a tg://openmessage link");
        if (TelegramTitles.normalize(title).isEmpty()) {
            throw new IllegalArgumentException("contact has no name to check the chat title against");
        }
        String s = link.trim();
        int q = s.indexOf('?');
        if (q < 0 || !s.substring(0, q).equalsIgnoreCase("tg://openmessage")) {
            throw new IllegalArgumentException("not a tg://openmessage link");
        }
        String chatId = null, userId = null, account = null;
        for (String pair : s.substring(q + 1).split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            if (eq <= 0) throw new IllegalArgumentException("bad part: " + pair);
            String k = pair.substring(0, eq).toLowerCase(Locale.ROOT);
            String v = pair.substring(eq + 1);
            if (k.equals("chat_id")) chatId = once(chatId, v, k);
            else if (k.equals("user_id")) userId = once(userId, v, k);
            else if (k.equals("account_user_id")) account = once(account, v, k);
            else throw new IllegalArgumentException("unknown part: " + k);
        }
        if ((chatId == null) == (userId == null)) {
            throw new IllegalArgumentException("needs exactly one of chat_id or user_id");
        }
        long acct = account == null ? 0 : TelegramRoutes.parseId(account, false, "account_user_id");
        if (chatId != null) {
            return TelegramRoute.group(phoneKey, TelegramRoutes.parseId(chatId, true, "chat_id"), acct, title.trim());
        }
        return TelegramRoute.chat(phoneKey, TelegramRoutes.parseId(userId, false, "user_id"), acct, title.trim());
    }

    private static String once(String old, String v, String key) {
        if (old != null) throw new IllegalArgumentException(key + " given twice");
        return v;
    }
}
