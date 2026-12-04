package com.voice2sms.autosend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/** R9-R11, implementer's own: request ids, the adopt rule and the user texts (fictional values). */
public class AutoSendRequestTextsTest {

    @Test
    public void mintId_isSixteenHex_andFresh() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String id = AutoSendRequest.mintId();
            assertTrue(id, id.matches("[0-9a-f]{16}"));
            assertTrue("ids repeat", seen.add(id));
        }
    }

    @Test
    public void same_needsTheSameDigitsAndExactlyTheSameBody() {
        assertTrue(AutoSendRequest.same("+12025550123", "On my way", "(202) 555-0123", "On my way"));
        assertTrue(AutoSendRequest.same("2025550123", "On my way", "12025550123", "On my way"));
        assertFalse(AutoSendRequest.same("2025550123", "On my way", "2025550124", "On my way"));
        assertFalse(AutoSendRequest.same("2025550123", "On my way", "2025550123", "On my way."));
        assertFalse(AutoSendRequest.same("2025550123", null, "2025550123", null));
        assertFalse(AutoSendRequest.same("", "x", "", "x"));
        assertFalse(AutoSendRequest.same(null, "x", "2025550123", "x"));
    }

    @Test
    public void notificationIds_stayInTheirOwnRange() {
        for (int i = 0; i < 200; i++) {
            int n = AutoSendNotices.notificationId(AutoSendRequest.mintId());
            assertTrue(n >= 44000 && n <= 44000 + 0x3FF);
        }
        assertEquals(AutoSendNotices.notificationId("abc"), AutoSendNotices.notificationId("abc"));
    }

    @Test
    public void texts() {
        assertEquals("Sending to Alex", AutoSendTexts.sendingTo(" Alex "));
        assertEquals("Sending to your contact", AutoSendTexts.sendingTo(null));
        assertEquals("Sent to (202) 555-0123", AutoSendTexts.sentTo("(202) 555-0123"));
        assertTrue(AutoSendTexts.notSentDetail(AutoSendTexts.Outcome.UNDONE, "ignored").contains("clipboard"));
        assertEquals("The Send button wasn't available.",
                AutoSendTexts.notSentDetail(AutoSendTexts.Outcome.FAILED, AutoSendTexts.failedWhy("send_disabled")));
        assertEquals(AutoSendTexts.failedWhy("send_disabled"), AutoSendTexts.failedWhy("no_send_button"));
        assertNotEquals(AutoSendTexts.failedWhy("composer_changed"), AutoSendTexts.failedWhy("recipient_changed"));
        assertEquals("Google Voice didn't send it.", AutoSendTexts.failedWhy("anything else"));
        assertEquals("Google Voice didn't send it.", AutoSendTexts.failedWhy(null));
        for (AutoSendTexts.Ended e : AutoSendTexts.Ended.values()) {
            assertFalse(AutoSendTexts.endedWhy(e).isEmpty());
        }
    }
}
