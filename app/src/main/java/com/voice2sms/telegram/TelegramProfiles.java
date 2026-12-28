package com.voice2sms.telegram;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds a phone number among the entries Telegram writes into the phone's contacts. An entry has no
 * phone field and Android may keep it apart from the person's own contact, so the number is read
 * from the entry's label ("Message +12125552368"). The label is Telegram's own and is translated:
 * anything unexpected means "not on Telegram", and the message goes by SMS.
 *
 * Pure JVM (no Android types) so it is unit-tested directly.
 */
final class TelegramProfiles {

    /** One "Message …" entry. */
    static final class Row {
        /** The Telegram account that wrote it: that account's own user id. */
        final String account;
        /** The person's Telegram user id. */
        final String userId;
        final String label;
        /** The person's name as Telegram wrote it, which is also the chat's title. */
        final String name;

        Row(String account, String userId, String label, String name) {
            this.account = account;
            this.userId = userId;
            this.label = label;
            this.name = name;
        }
    }

    private static final Pattern NUMBER = Pattern.compile("(?<!\\d)\\+\\d{7,15}(?!\\d)");
    /** Direction marks a right-to-left translation may put around the number. */
    private static final Pattern MARKS = Pattern.compile("[\\u200e\\u200f\\u061c\\u202a-\\u202e\\u2066-\\u2069]");

    private TelegramProfiles() {}

    /** The {@link PhoneKey} of the one "+number" in the label, or null. */
    static String keyIn(String label) {
        if (label == null) return null;
        Matcher m = NUMBER.matcher(MARKS.matcher(label).replaceAll(""));
        if (!m.find()) return null;
        String number = m.group();
        return m.find() ? null : PhoneKey.of(number);
    }

    /**
     * The route to the person with this number, or null when no entry, or more than one person or
     * account, has it. With one Telegram account a link by number fills in the text. With several,
     * that link would open in whichever account is active, so the chat is opened by id in the
     * account that knows the person.
     */
    static TelegramRoute find(List<Row> rows, String key) {
        Set<String> accounts = new HashSet<>();
        Row match = null;
        for (Row r : rows) {
            accounts.add(r.account);
            if (!key.equals(keyIn(r.label))) continue;
            // Without a number for someone, Telegram puts their name in the label. A name that is
            // itself a number proves nothing about whose number it is.
            if (keyIn(r.name) != null) continue;
            if (match != null && !(same(match.userId, r.userId) && same(match.account, r.account))) return null;
            match = r;
        }
        if (match == null) return null;
        if (accounts.size() == 1) return TelegramRoute.person(key, null).fromContacts();
        long user = id(match.userId);
        long account = id(match.account);
        if (user == 0 || account == 0 || match.name == null || match.name.trim().isEmpty()) return null;
        return TelegramRoute.chat(key, user, account, match.name.trim()).fromContacts();
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /** A positive id, or 0. */
    private static long id(String s) {
        try {
            return s == null ? 0 : Math.max(0, Long.parseLong(s.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
