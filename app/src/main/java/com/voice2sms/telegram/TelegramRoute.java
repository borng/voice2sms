package com.voice2sms.telegram;

/**
 * One "send this number's messages via Telegram" rule.
 *
 * PERSON routes open the person's chat with the text already in the message
 * box (Telegram's own ?text= link). GROUP routes open the group by id; the
 * accessibility service then types the text in, because Telegram ignores
 * ?text= for groups. CHAT routes do the same for a one-to-one chat opened by
 * Telegram user id (a bot, or Saved Messages), which has no phone number to link to.
 */
public final class TelegramRoute {

    public enum Type { PERSON, GROUP, CHAT }

    /** Matching key from {@link PhoneKey#of}. */
    public final String phoneKey;
    public final Type type;
    /** PERSON only: Telegram @username without the @, or null to use the phone number. */
    public final String username;
    /** GROUP: Telegram chat id (positive, no -100 prefix). CHAT: the Telegram user id. */
    public final long chatId;
    /** GROUP and CHAT: Telegram user id of the account that is in the group, or 0 for the active account. */
    public final long accountUserId;
    /** GROUP and CHAT: the chat's title as Telegram shows it; used to confirm the right chat is open. */
    public final String title;
    /** Chosen by the "people on Telegram" switch, not by the user's own list: a text is a fallback. */
    public final boolean fromContacts;

    private TelegramRoute(String phoneKey, Type type, String username,
                          long chatId, long accountUserId, String title, boolean fromContacts) {
        this.phoneKey = phoneKey;
        this.type = type;
        this.username = username;
        this.chatId = chatId;
        this.accountUserId = accountUserId;
        this.title = title;
        this.fromContacts = fromContacts;
    }

    /** This route, marked as found by the "people on Telegram" switch. */
    TelegramRoute fromContacts() {
        return new TelegramRoute(phoneKey, type, username, chatId, accountUserId, title, true);
    }

    public static TelegramRoute person(String phoneKey, String username) {
        return new TelegramRoute(phoneKey, Type.PERSON, username, 0, 0, null, false);
    }

    public static TelegramRoute group(String phoneKey, long chatId, long accountUserId, String title) {
        return new TelegramRoute(phoneKey, Type.GROUP, null, chatId, accountUserId, title, false);
    }

    /** A one-to-one chat opened by Telegram user id; the text is typed in like a group's. */
    public static TelegramRoute chat(String phoneKey, long userId, long accountUserId, String title) {
        return new TelegramRoute(phoneKey, Type.CHAT, null, userId, accountUserId, title, false);
    }

    /** True when the text has to be typed in (Telegram can't pre-fill it from a link). */
    public boolean typesText() {
        return type != Type.PERSON;
    }

    /** Name to show the user in toasts. */
    public String displayName() {
        if (typesText()) return title;
        return username != null ? "@" + username : "+" + phoneKey;
    }
}
