package com.voice2sms.telegram;

import java.util.Collection;

/**
 * Recognises Telegram's own passcode screen from what the accessibility tree shows.
 * Pure JVM so it is unit-tested directly.
 *
 * <p>Telegram has two passcode types (PasscodeView). PASSWORD shows a password field, which
 * {@code AccessibilityNodeInfo.isPassword()} reports. PIN hides that field and draws its dots
 * in a custom view, so the only signal is the keypad: ten buttons whose content description
 * is a single digit (set in code as {@code a + ""}, so it is the same in every language).
 */
public final class LockScreenSignals {

    private LockScreenSignals() {}

    /**
     * True when the visible button descriptions include every digit 0-9 as its own button:
     * Telegram's PIN keypad. A chat screen never shows ten single-digit buttons.
     */
    public static boolean isPinKeypad(Collection<? extends CharSequence> buttonDescriptions) {
        if (buttonDescriptions == null) return false;
        boolean[] seen = new boolean[10];
        int count = 0;
        for (CharSequence cs : buttonDescriptions) {
            if (cs == null) continue;
            String s = cs.toString().trim();
            if (s.length() != 1) continue;
            char c = s.charAt(0);
            if (c < '0' || c > '9' || seen[c - '0']) continue;
            seen[c - '0'] = true;
            count++;
        }
        return count == 10;
    }
}
