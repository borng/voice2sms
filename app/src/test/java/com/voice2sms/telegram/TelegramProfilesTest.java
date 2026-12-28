package com.voice2sms.telegram;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.voice2sms.telegram.TelegramProfiles.Row;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** Who is on Telegram, from the entries Telegram adds to the phone's contacts. */
public class TelegramProfilesTest {

    private static final String KEY = "12125552368";

    private static Row row(String account, String user, String label) {
        return new Row(account, user, label, "Sam Doe");
    }

    private static TelegramRoute find(Row... rows) {
        return TelegramProfiles.find(Arrays.asList(rows), KEY);
    }

    @Test public void theNumberIsReadFromAnyTranslationOfTheLabel() {
        for (String label : new String[]{"Message +12125552368", "+12125552368 anschreiben",
                "Envoyer un message \u00e0 +12125552368 maintenant",
                "\u200f\u202a+12125552368\u202c \u05d4\u05d5\u05d3\u05e2\u05d4"}) {
            assertEquals(label, KEY, TelegramProfiles.keyIn(label));
        }
    }

    @Test public void anUnclearLabelHasNoNumber() {
        for (String label : new String[]{null, "", "Message Sam Doe", "Message Agent 0012125552368",
                "Message +12125552368 +12125552369", "Message +12", "Message +1234567890123456"}) {
            assertNull(String.valueOf(label), TelegramProfiles.keyIn(label));
        }
    }

    @Test public void aTenDigitForeignNumberIsNotTheUsOne() {
        assertEquals("6464631234", TelegramProfiles.keyIn("Message +6464631234"));
        assertNull(TelegramProfiles.find(Collections.singletonList(
                row("9", "1", "Message +6464631234")), PhoneKey.of("646-463-1234")));
    }

    @Test public void oneAccountOpensThePersonByNumber() {
        for (String typed : new String[]{"2125552368", "1 212 555 2368", "+1 (212) 555-2368"}) {
            TelegramRoute r = TelegramProfiles.find(Arrays.asList(
                    row("9", "2", "Message +12125552369"), row("9", "1", "Message +12125552368")),
                    PhoneKey.of(typed));
            assertNotNull(typed, r);
            assertEquals("https://t.me/+12125552368?text=hi", TelegramRoutes.linkFor(r, "hi"));
            assertTrue(r.fromContacts);
        }
    }

    /** A link by number opens in the active account, which may be the wrong one to write from. */
    @Test public void severalAccountsOpenTheOneThatKnowsThePerson() {
        TelegramRoute r = find(row("8", "2", "Message +12125552369"), row("9", "1", "Message +12125552368"));
        assertEquals("tg://openmessage?user_id=1&account_user_id=9", TelegramRoutes.linkFor(r, "hi"));
        assertEquals("Sam Doe", r.title);
        assertTrue(r.fromContacts);
    }

    @Test public void anythingUnclearGoesBySms() {
        assertNull("nobody", find());
        assertNull("someone else", find(row("9", "1", "Message +12125552369")));
        assertNull("two people", find(row("9", "1", "Message +12125552368"), row("9", "2", "Message +12125552368")));
        assertNull("two accounts", find(row("8", "1", "Message +12125552368"), row("9", "1", "Message +12125552368")));
        assertNull("no usable id", find(row("8", "2", "Message +12125552369"), row("9", "x", "Message +12125552368")));
        assertNull("no name to check the chat by", find(row("8", "2", "Message +12125552369"),
                new Row("9", "1", "Message +12125552368", " ")));
    }

    /** Telegram's label holds the name when it has no number, and people choose their own names. */
    @Test public void aNumberUsedAsANameIsNotThatPersonsNumber() {
        for (String name : new String[]{"+12125552368", "Sam +12125552368"}) {
            Row posing = new Row("9", "1", "Message " + name, name);
            assertNull(name, find(posing));
            assertNull(name, find(row("8", "2", "Message +12125552369"), posing));
        }
    }

    @Test public void theSameEntryTwiceIsOnePerson() {
        assertNotNull(find(row("9", "1", "Message +12125552368"), row("9", "1", "Message +12125552368")));
    }

    @Test public void theUsersOwnRoutesHaveNoTextFallback() {
        assertFalse(TelegramRoutes.parse("212-555-2368 = person").get(0).fromContacts);
    }
}
