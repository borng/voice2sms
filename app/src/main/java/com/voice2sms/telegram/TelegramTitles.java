package com.voice2sms.telegram;

import java.text.Normalizer;

/**
 * Compares a chat title we expect (a contact's name, or a route's title) with
 * what Telegram shows in the chat header. Case, repeated spaces and emoji
 * presentation selectors (U+FE0E/U+FE0F) don't matter; everything else,
 * emoji included, must match, so "Family" never matches "Family 🎄".
 * Pure JVM so it is unit-tested directly.
 */
public final class TelegramTitles {

    private TelegramTitles() {}

    /** NFC, lower case, presentation selectors removed, spaces collapsed; line breaks kept. */
    public static String normalize(String s) {
        if (s == null) return "";
        s = Normalizer.normalize(s, Normalizer.Form.NFC);
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n') {
                trimTrailingSpace(out);
                out.append('\n');
            } else if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
                int n = out.length();
                if (n > 0 && out.charAt(n - 1) != ' ' && out.charAt(n - 1) != '\n') out.append(' ');
            } else if (cp != 0xFE0E && cp != 0xFE0F) {
                if (cp == ',') trimTrailingSpace(out);
                out.appendCodePoint(Character.toLowerCase(cp));
            }
        }
        trimTrailingSpace(out);
        return out.toString();
    }

    /**
     * True when the header text is the title, alone or followed by what Telegram
     * appends to it in the header ("Title, 4 members" or "Title\n4 members").
     * {@code want} must already be {@link #normalize normalized} and not empty.
     */
    public static boolean headerMatches(String headerText, String want) {
        if (headerText == null || want == null || want.isEmpty()) return false;
        String s = normalize(headerText);
        if (s.equals(want)) return true;
        for (String sep : new String[]{",", "\n"}) {
            if (s.startsWith(want + sep) && isStatus(s.substring(want.length() + 1).trim())) return true;
        }
        return false;
    }

    /**
     * What Telegram puts after the title in the header: a member count, or a person's or
     * bot's status. Anything else ("Ann, Bo and Cy" when we want "Ann") is another chat.
     */
    static boolean isStatus(String rest) {
        return rest.matches("[0-9][0-9,. ]*(member|members|subscriber|subscribers|online)\\b.*")
                || rest.matches("(online|offline|bot|typing|recording|last seen|was online|"
                        + "recently|within|lately|long time|service notifications)\\b.*");
    }

    private static void trimTrailingSpace(StringBuilder sb) {
        while (sb.length() > 0 && sb.charAt(sb.length() - 1) == ' ') sb.setLength(sb.length() - 1);
    }
}
