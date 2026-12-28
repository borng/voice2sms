package com.voice2sms.telegram;

/**
 * Turns the many ways a phone number can be written into one matching key:
 * digits only, with a leading US country code. "(212) 555-2368",
 * "212-555-2368", "+1 212 555 2368" and "12125552368" all become "12125552368".
 *
 * Pure JVM (no Android types) so it is unit-tested directly.
 */
public final class PhoneKey {

    private PhoneKey() {}

    /** Returns the matching key, or null when the input has no digits. */
    public static String of(String raw) {
        if (raw == null) return null;
        StringBuilder digits = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= '0' && c <= '9') digits.append(c);
        }
        if (digits.length() == 0) return null;
        String d = digits.toString();
        // Bare 10-digit North American number: add the country code. After a '+' the country code
        // is already there: +64 6 463 1234 (New Zealand) is not 646-463-1234 (New York).
        if (d.length() == 10 && !raw.trim().startsWith("+")) d = "1" + d;
        return d;
    }

    /**
     * True for the numbers Voice2SMS uses for placeholder contacts: 555-0100
     * through 555-0199, with or without an area code. That range is reserved
     * for fictional use and never assigned to a real phone.
     *
     * <p>A list ("a,b" or "a;b", as in {@code sms:a,b}) counts as a placeholder when any
     * of its numbers is one, so a group text can't smuggle one through.
     */
    public static boolean isPlaceholder(String raw) {
        if (raw == null) return false;
        for (String part : raw.split("[,;]")) {
            if (isSinglePlaceholder(part)) return true;
        }
        return false;
    }

    private static boolean isSinglePlaceholder(String raw) {
        String k = of(raw);
        if (k == null) return false;
        // 1 + NPA + 555 01xx  (e.g. 18015550101)
        if (k.matches("1\\d{3}55501\\d{2}")) return true;
        // 555-01xx with no area code (with or without the leading 1)
        return k.matches("1?55501\\d{2}");
    }
}
