package com.voice2sms.telegram;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.voice2sms.autosend.AutoSendNotices;

import org.junit.Test;

/** Where a message for a number goes: Google Voice, Telegram, or nowhere with a notice. */
public class TelegramRoutingTest {

    private static final String ROUTES = "212-555-2368 = person\n"
            + "801-555-0101 = group 1234567890 987654321 Book Club\n";

    private static TelegramRouting.Target target(String number, boolean installed) {
        return TelegramRouting.decide(ROUTES, number, installed).target;
    }

    @Test public void routedNumbersGoToTelegram() {
        assertEquals(TelegramRouting.Target.TELEGRAM, target("+12125552368", true));
        assertEquals(TelegramRouting.Target.TELEGRAM, target("(801) 555-0101", true));
    }

    @Test public void aRoutedNumberNeverFallsBackToGoogleVoice() {
        assertEquals(TelegramRouting.Target.NO_TELEGRAM, target("+12125552368", false));
        assertEquals(TelegramRouting.Target.NO_TELEGRAM, target("+18015550101", false));
    }

    @Test public void anUnroutedPlaceholderIsStopped() {
        for (String n : new String[]{"+18015550102", "555-0142", "+12125552369,+18015550102",
                "+18015550101,+12125552368"}) {
            assertEquals(n, TelegramRouting.Target.PLACEHOLDER, target(n, true));
            assertEquals(n, TelegramRouting.Target.PLACEHOLDER, target(n, false));
        }
    }

    @Test public void everythingElseGoesToGoogleVoice() {
        assertEquals(TelegramRouting.Target.GOOGLE_VOICE, target("+12125552369", true));
        assertEquals(TelegramRouting.Target.GOOGLE_VOICE, target(null, true));
        assertEquals(TelegramRouting.Target.GOOGLE_VOICE,
                TelegramRouting.decide(null, "+12125552368", true).target);
    }

    /** +64 6 463 1234 (New Zealand) has the same ten digits as a US number. */
    @Test public void aTenDigitInternationalNumberIsNotTheUsOne() {
        String routes = "646-463-1234 = person";
        assertEquals(TelegramRouting.Target.TELEGRAM,
                TelegramRouting.decide(routes, "646-463-1234", true).target);
        assertEquals(TelegramRouting.Target.GOOGLE_VOICE,
                TelegramRouting.decide(routes, "+6464631234", true).target);
        assertEquals("6464631234", PhoneKey.of("+64 6 463 1234"));
        assertFalse(PhoneKey.isPlaceholder("+6465550123"));
        assertTrue(PhoneKey.isPlaceholder("646-555-0123"));
    }

    @Test public void theSameMessageKeepsItsNoticeAndAnotherGetsItsOwn() {
        String key = TelegramRouting.noticeKey("12125552368", "hi");
        assertEquals(key, TelegramRouting.noticeKey("12125552368", "hi"));
        assertNotEquals(key, TelegramRouting.noticeKey("12125552368", "hi again"));
        assertNotEquals(key, TelegramRouting.noticeKey("18015550101", "hi"));
    }

    /** Telegram trims a trailing newline and puts a space before a leading @. */
    @Test public void telegramsOwnTrimmingStillCountsAsOurText() {
        assertTrue(TelegramRouting.holds("see you at 6", "see you at 6\n"));
        assertTrue(TelegramRouting.holds(" @sam hi", "@sam hi"));
        assertTrue(TelegramRouting.holds("a\nb", "a\r\nb"));
        assertFalse(TelegramRouting.holds("something else", "see you"));
        assertFalse("another chat's draft", TelegramRouting.holds("look at this", "ok"));
        assertFalse(TelegramRouting.holds(null, "see you"));
    }

    /** The notice opens the number again; it must find the same route, not a US stranger. */
    @Test public void aNoticesNumberFindsItsRouteAgain() {
        String routes = "+64 6 463 1234 = person\n+65 9123 4567 = person\n" + ROUTES;
        for (TelegramRoute r : TelegramRoutes.parse(routes)) {
            TelegramRouting.Decision d = TelegramRouting.decide(routes, TelegramRouting.numberOf(r), true);
            assertEquals(TelegramRouting.Target.TELEGRAM, d.target);
            assertEquals(r.phoneKey, d.route.phoneKey);
        }
    }

    @Test public void aListWithARoutedNumberIsNotTexted() {
        assertEquals(TelegramRouting.Target.ROUTED_IN_LIST, target("+12125552368,+13105552368", true));
        assertEquals(TelegramRouting.Target.ROUTED_IN_LIST, target("+13105552368;2125552368", true));
        assertEquals(TelegramRouting.Target.GOOGLE_VOICE, target("+13105552368,+13105552369", true));
    }

    @Test public void aContactsChatReplacesAnUnroutedPlaceholder() {
        TelegramRouting.Decision listed = TelegramRouting.decide(ROUTES, "+18015550102", true);
        TelegramRoute bot = TelegramRoute.chat("18015550102", 7654321L, 0, "Some Bot");
        TelegramRouter.Result found = TelegramRouter.Result.route(bot);
        assertEquals(TelegramRouting.Target.TELEGRAM, TelegramRouting.withContacts(listed, found, true).target);
        assertEquals(bot, TelegramRouting.withContacts(listed, found, true).route);
        assertEquals(TelegramRouting.Target.NO_TELEGRAM, TelegramRouting.withContacts(listed, found, false).target);
        assertEquals(TelegramRouting.Target.PLACEHOLDER,
                TelegramRouting.withContacts(listed, TelegramRouter.Result.NONE, true).target);
    }

    @Test public void aContactProblemStopsTheMessageAndSaysWhy() {
        TelegramRouting.Decision d = TelegramRouting.withContacts(
                TelegramRouting.decide(ROUTES, "+18015550102", true),
                TelegramRouter.Result.problem("why"), true);
        assertEquals(TelegramRouting.Target.CONTACT_PROBLEM, d.target);
        assertEquals("why", d.problem);
        assertNull(d.route);
    }

    @Test public void googleVoiceTargetsCarryNoRoute() {
        assertNull(TelegramRouting.decide(ROUTES, "+12125552369", true).route);
    }

    /** Two messages waiting for Telegram: the second notice must not replace the first one's. */
    @Test public void twoWaitingMessagesNeverShareANotice() {
        java.util.Map<Integer, String> slots = new java.util.HashMap<>();
        int shared = 0;
        for (int i = 0; i < 2000; i++) {
            String body = "message " + i;
            int slot = AutoSendNotices.notificationId(
                    TelegramRouting.noticeKey("12125552368", body));
            String other = slots.put(slot, body);
            if (other == null) continue;
            shared++;
            assertNotEquals(other + " / " + body,
                    TelegramNotices.id("+12125552368", other), TelegramNotices.id("+12125552368", body));
        }
        assertTrue("the 1024 auto-send slots do collide", shared > 0);
        assertEquals("reopening the same message finds its notice",
                TelegramNotices.id("+12125552368", "hi"), TelegramNotices.id("212-555-2368", "hi"));
    }

    @Test public void onlyAMessageWithTextLooksForPeopleOnTelegram() {
        assertTrue(TelegramRouting.allowsPeople(false, false, "Lunch?"));
        // A contact card's SMS button: there is nothing to fill in, so no way to tell the right
        // chat opened, and no message to keep if it doesn't.
        for (String empty : new String[]{null, "", " \n"}) {
            assertFalse("no text", TelegramRouting.allowsPeople(false, false, empty));
        }
        assertFalse("watch", TelegramRouting.allowsPeople(true, false, "Lunch?"));
        assertFalse("Send as text", TelegramRouting.allowsPeople(false, true, "Lunch?"));
    }
}
