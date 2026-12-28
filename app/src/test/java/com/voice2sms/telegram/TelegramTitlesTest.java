package com.voice2sms.telegram;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TelegramTitlesTest {

    private static boolean header(String shown, String expected) {
        return TelegramTitles.headerMatches(shown, TelegramTitles.normalize(expected));
    }

    @Test public void caseAndSpacesAreIgnored() {
        assertTrue(header("BOOK  club", "Book Club"));
        assertTrue(header("Mom and Dad 🤟", "mom and dad  🤟"));
        assertTrue(header("Rock Stars🤟", "Rock Stars🤟"));
    }

    @Test public void emojiMustMatch() {
        assertFalse(header("Family 🎄", "Family"));
        assertFalse(header("Rock Stars🤟", "Rock Stars"));
        assertFalse(header("Team 🤟🏽", "Team 🤟"));
    }

    @Test public void presentationSelectorsDoNotMatter() {
        assertTrue(header("Love \u2764\uFE0F", "Love \u2764"));
    }

    @Test public void composedAndDecomposedAccentsMatch() {
        assertTrue(header("Caf\u00e9", "Cafe\u0301"));
        assertFalse(header("Cafe", "Caf\u00e9"));
    }

    @Test public void memberCountAfterTitle() {
        assertTrue(header("Book Club, 4 members", "Book Club"));
        assertTrue(header("Book Club 📚, 4 members", "Book Club 📚"));
        assertTrue(header("Book Club\n4 members", "Book Club"));
        assertTrue(header("Ann, Bo and Cy, 3 members", "Ann, Bo and Cy"));
    }

    @Test public void otherChatsDoNotMatch() {
        assertFalse(header("Book Club 2", "Book Club"));
        assertFalse(header("Book Clubs", "Book Club"));
        assertFalse(header("The Book Club", "Book Club"));
        assertFalse(header("Book", "Book Club"));
    }

    @Test public void punctuationInTitlesIsKept() {
        assertTrue(header("Money/Numbers/Cards", "Money/Numbers/Cards"));
        assertFalse(header("Money Numbers Cards", "Money/Numbers/Cards"));
        assertTrue(header("Our 24/7 channel", "Our 24/7 channel"));
    }

    @Test public void anotherChatStartingWithTheTitleDoesNotMatch() {
        assertFalse(header("Ann, Bo and Cy, 3 members", "Ann"));
        assertFalse(header("Ann, Bo and Cy", "Ann"));
        assertTrue(header("Ann, last seen recently", "Ann"));
        assertTrue(header("Ann\nonline", "Ann"));
        assertTrue(header("Helper, bot", "Helper"));
        assertTrue(header("Big Group, 1,204 members, 12 online", "Big Group"));
    }

    @Test public void emptyNeverMatches() {
        assertEquals("", TelegramTitles.normalize("  "));
        assertFalse(TelegramTitles.headerMatches("anything", ""));
        assertFalse(TelegramTitles.headerMatches(null, "a"));
    }
}
