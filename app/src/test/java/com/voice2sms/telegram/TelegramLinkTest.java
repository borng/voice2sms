package com.voice2sms.telegram;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class TelegramLinkTest {

    private static final String KEY = "18015550101";

    @Test public void groupLink() {
        TelegramRoute r = TelegramLink.toRoute(
                "tg://openmessage?chat_id=1234567890&account_user_id=987654321", KEY, "Book Club");
        assertEquals(TelegramRoute.Type.GROUP, r.type);
        assertEquals(1234567890L, r.chatId);
        assertEquals(987654321L, r.accountUserId);
        assertEquals("Book Club", r.title);
        assertEquals(KEY, r.phoneKey);
        assertTrue(r.typesText());
    }

    @Test public void webFormChatIdsAreAccepted() {
        assertEquals(1234567890L, TelegramLink.toRoute("tg://openmessage?chat_id=-1234567890", KEY, "A").chatId);
        assertEquals(2222333344L, TelegramLink.toRoute("tg://openmessage?chat_id=-1002222333344", KEY, "A").chatId);
    }

    @Test public void userLinkIsAChat() {
        TelegramRoute r = TelegramLink.toRoute("TG://openmessage?user_id=7654321", KEY, "Some Bot");
        assertEquals(TelegramRoute.Type.CHAT, r.type);
        assertEquals(7654321L, r.chatId);
        assertEquals(0L, r.accountUserId);
        assertEquals("tg://openmessage?user_id=7654321", TelegramRoutes.linkFor(r, "hi"));
    }

    @Test public void groupLinkRoundTrips() {
        TelegramRoute r = TelegramLink.toRoute("tg://openmessage?chat_id=55&account_user_id=9", KEY, "A");
        assertEquals("tg://openmessage?chat_id=55&account_user_id=9", TelegramRoutes.linkFor(r, "hi"));
    }

    @Test public void refusesBadLinks() {
        String[] bad = {
                "tg://openmessage",
                "tg://openmessage?",
                "tg://openmessage?chat_id=",
                "tg://openmessage?chat_id=abc",
                "tg://openmessage?chat_id=0",
                "tg://openmessage?user_id=-5",
                "tg://openmessage?chat_id=1&user_id=2",
                "tg://openmessage?chat_id=1&chat_id=2",
                "tg://openmessage?chat_id=1&account_user_id=x",
                "tg://openmessage?chat_id=1234567890123456",
                "tg://openmessagex?chat_id=1",
                "https://t.me/c/123/4",
                "tg://openmessage?chat_id=1&account_id=9",
                "tg://openmessage?chat_id=1&account_user_id9",
        };
        for (String b : bad) {
            try {
                TelegramLink.toRoute(b, KEY, "A");
                fail("accepted " + b);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    @Test public void refusesAContactWithNoUsableName() {
        try {
            TelegramLink.toRoute("tg://openmessage?chat_id=1", KEY, " \uFE0F ");
            fail();
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test public void looksLikeLink() {
        assertTrue(TelegramLink.looksLikeLink(" tg://openmessage?chat_id=1"));
        assertFalse(TelegramLink.looksLikeLink("https://example.com"));
        assertFalse(TelegramLink.looksLikeLink(null));
    }
}
