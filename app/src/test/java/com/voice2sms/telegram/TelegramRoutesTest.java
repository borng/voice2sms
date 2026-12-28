package com.voice2sms.telegram;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class TelegramRoutesTest {

    @Test
    public void phoneKeyNormalizesCommonFormats() {
        assertEquals("12125552368", PhoneKey.of("(212) 555-2368"));
        assertEquals("12125552368", PhoneKey.of("212-555-2368"));
        assertEquals("12125552368", PhoneKey.of("+1 212 555 2368"));
        assertEquals("12125552368", PhoneKey.of("12125552368"));
        assertNull(PhoneKey.of("no digits"));
        assertNull(PhoneKey.of(null));
    }

    @Test
    public void placeholderRangeIsDetected() {
        assertTrue(PhoneKey.isPlaceholder("801-555-0101"));
        assertTrue(PhoneKey.isPlaceholder("+1 (801) 555-0199"));
        assertTrue(PhoneKey.isPlaceholder("+1-555-0100"));
        assertTrue(PhoneKey.isPlaceholder("555-0142"));
        assertFalse(PhoneKey.isPlaceholder("801-555-0200"));
        assertFalse(PhoneKey.isPlaceholder("801-555-1212"));
        assertFalse(PhoneKey.isPlaceholder("212-555-2368"));
        assertFalse(PhoneKey.isPlaceholder(null));
    }

    @Test
    public void parsesPeopleAndGroupsAndSkipsComments() {
        String cfg = "# my routes\n"
                + "212-555-2368 = person\n"
                + "\n"
                + "(801) 555-1234 = person @some_user  # with username\n"
                + "801-555-0101 = group 1234567890 987654321 Book Club\n"
                + "801-555-0102 = group -1001234567 - Soccer Team\n";
        List<TelegramRoutes.ParseError> errors = new ArrayList<>();
        List<TelegramRoute> routes = TelegramRoutes.parse(cfg, errors);
        assertTrue(errors.toString(), errors.isEmpty());
        assertEquals(4, routes.size());

        TelegramRoute p = routes.get(0);
        assertSame(TelegramRoute.Type.PERSON, p.type);
        assertEquals("12125552368", p.phoneKey);
        assertNull(p.username);

        assertEquals("some_user", routes.get(1).username);

        TelegramRoute g = routes.get(2);
        assertSame(TelegramRoute.Type.GROUP, g.type);
        assertEquals(1234567890L, g.chatId);
        assertEquals(987654321L, g.accountUserId);
        assertEquals("Book Club", g.title);

        TelegramRoute g2 = routes.get(3);
        assertEquals("-100 prefix from Telegram Web is stripped", 1234567L, g2.chatId);
        assertEquals(0L, g2.accountUserId);
        assertEquals("Soccer Team", g2.title);
    }

    @Test
    public void badLinesAreReportedNotFatal() {
        List<TelegramRoutes.ParseError> errors = new ArrayList<>();
        List<TelegramRoute> routes = TelegramRoutes.parse(
                "no equals sign\n"
                        + "212-555-2368 = carrier pigeon\n"
                        + "801-555-0101 = group abc - Title\n"
                        + "801-555-0102 = group 123\n"
                        + "212-555-2368 = person\n", errors);
        assertEquals(1, routes.size());
        assertEquals(4, errors.size());
        assertEquals(1, errors.get(0).lineNumber);
    }

    @Test
    public void findMatchesWhateverFormatGeminiUses() {
        List<TelegramRoute> routes = TelegramRoutes.parse("212-555-2368 = person");
        assertEquals(routes.get(0), TelegramRoutes.find(routes, "+12125552368"));
        assertEquals(routes.get(0), TelegramRoutes.find(routes, "2125552368"));
        assertNull(TelegramRoutes.find(routes, "+18015550000"));
        assertNull(TelegramRoutes.find(routes, null));
    }

    @Test
    public void personLinkCarriesEncodedText() {
        TelegramRoute byPhone = TelegramRoute.person("12125552368", null);
        assertEquals("https://t.me/+12125552368?text=Running%2010%20min%20late%20%26%20sorry",
                TelegramRoutes.linkFor(byPhone, "Running 10 min late & sorry"));
        TelegramRoute byName = TelegramRoute.person("12125552368", "some_user");
        assertEquals("https://t.me/some_user", TelegramRoutes.linkFor(byName, null));
    }

    @Test
    public void groupLinkUsesChatIdAndAccount() {
        assertEquals("tg://openmessage?chat_id=1234567890&account_user_id=987654321",
                TelegramRoutes.linkFor(TelegramRoute.group("18015550101", 1234567890L, 987654321L, "T"), "hi"));
        assertEquals("tg://openmessage?chat_id=42",
                TelegramRoutes.linkFor(TelegramRoute.group("18015550101", 42L, 0L, "T"), "hi"));
    }

    @Test
    public void hashInsideATitleIsNotAComment() {
        java.util.List<TelegramRoute> r = TelegramRoutes.parse(
                "801-555-0103 = group 123 - Team #1  # the chess club\n# whole-line comment");
        assertEquals(1, r.size());
        assertEquals("Team #1", r.get(0).title);
    }

    @Test
    public void aListWithAPlaceholderIsAPlaceholder() {
        assertTrue(PhoneKey.isPlaceholder("801-555-0101,212-555-2368"));
        assertTrue(PhoneKey.isPlaceholder("212-555-2368; 555-0150"));
        assertFalse(PhoneKey.isPlaceholder("212-555-2368,212-555-2369"));
        assertFalse(PhoneKey.isPlaceholder(null));
    }
}
