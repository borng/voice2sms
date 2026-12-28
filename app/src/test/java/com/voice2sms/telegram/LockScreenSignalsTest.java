package com.voice2sms.telegram;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class LockScreenSignalsTest {

    private static List<CharSequence> keypad() {
        List<CharSequence> l = new ArrayList<>();
        for (int i = 0; i < 10; i++) l.add(String.valueOf(i));
        l.add("Backspace");
        l.add("Fingerprint");
        return l;
    }

    @Test
    public void pinKeypadIsALock() {
        assertTrue(LockScreenSignals.isPinKeypad(keypad()));
    }

    @Test
    public void keypadInAnyOrderWithSpacesIsALock() {
        List<CharSequence> l = keypad();
        Collections.reverse(l);
        l.set(0, " 7 ");
        assertTrue(LockScreenSignals.isPinKeypad(l));
    }

    @Test
    public void missingDigitIsNotALock() {
        List<CharSequence> l = keypad();
        l.remove("5");
        assertFalse(LockScreenSignals.isPinKeypad(l));
    }

    @Test
    public void repeatedDigitsDoNotCountTwice() {
        assertFalse(LockScreenSignals.isPinKeypad(Arrays.asList(
                "1", "1", "2", "3", "4", "5", "6", "7", "8", "8", "9")));
    }

    @Test
    public void chatScreenButtonsAreNotALock() {
        assertFalse(LockScreenSignals.isPinKeypad(Arrays.asList(
                "Go back", "Book Club", "More options", "Emoji", "Attach", "Send", "12", "3")));
        assertFalse(LockScreenSignals.isPinKeypad(null));
        assertFalse(LockScreenSignals.isPinKeypad(Collections.<CharSequence>emptyList()));
    }
}
