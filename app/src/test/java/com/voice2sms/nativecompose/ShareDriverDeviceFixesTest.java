package com.voice2sms.nativecompose;

import static com.voice2sms.nativecompose.NcFixtures.BODY;
import static com.voice2sms.nativecompose.NcFixtures.DISPLAY;
import static com.voice2sms.nativecompose.NcFixtures.GV;
import static com.voice2sms.nativecompose.NcFixtures.LAUNCHER;
import static com.voice2sms.nativecompose.NcFixtures.NAME;
import static com.voice2sms.nativecompose.NcFixtures.NATIONAL;
import static com.voice2sms.nativecompose.NcFixtures.OTHER_NAME;
import static com.voice2sms.nativecompose.NcFixtures.newMessageNoRows;
import static com.voice2sms.nativecompose.NcFixtures.newMessageUnknown;
import static com.voice2sms.nativecompose.NcFixtures.newMessageWithRow;
import static com.voice2sms.nativecompose.NcFixtures.parse;
import static com.voice2sms.nativecompose.NcFixtures.picked;
import static com.voice2sms.nativecompose.NcFixtures.runCleanup;
import static com.voice2sms.nativecompose.NcFixtures.selectConversation;
import static com.voice2sms.nativecompose.NcFixtures.thread;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import com.voice2sms.nativecompose.NcFixtures.Device;
import com.voice2sms.nativecompose.NcFixtures.Drv;
import com.voice2sms.nativecompose.NcFixtures.S;
import com.voice2sms.nativecompose.NcFixtures.Screen;
import java.util.Arrays;
import org.junit.Test;

/** Fixes found on the S22 during deliver (2026-12-04): OD100, OD101. */
public class ShareDriverDeviceFixesTest {

    private static final Screen HOME = Screen.foreign(LAUNCHER);

    /** Drives to the Next click but does not deliver Next's own click event yet. */
    private static void toNextClicked(Drv d) {
        assertEquals("NEW_CONVERSATION", d.screen(parse(selectConversation()), GV, 1000).target);
        d.click(1030);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1500).action);
        assertEquals("SUGGESTION_ROW", d.screen(parse(newMessageWithRow(NATIONAL, NAME, DISPLAY)), GV, 2000).target);
        d.click(2030);
        assertEquals("NEXT", d.screen(parse(picked(NAME, true)), GV, 2500).target);
    }

    @Test public void od100_ownNextClickEventArrivingAfterAnAbortIsNotATakeover() {
        Drv d = Drv.standard(0);
        toNextClicked(d);
        Screen wrong = Screen.gv(thread(OTHER_NAME, BODY), thread(OTHER_NAME, ""));
        Device dev = new Device(HOME, Screen.gv(selectConversation()), wrong);
        S first = d.screen(wrong.root, GV, 2600);
        assertEquals("CLEAR_COMPOSER", first.action);
        dev.apply(first);
        S late = d.click(2650); // the event for our own Next click, 150 ms after it
        assertFalse("own click event mid-cleanup is not a takeover: " + late, late.is("STOP"));
        S end = runCleanup(d, dev, null, 2700);
        assertEquals("FALLBACK", end.action);
        assertEquals(Arrays.asList("CLEAR_COMPOSER", "BACK", "BACK", "FALLBACK"), dev.actionNames());
    }

    @Test public void od101_aBareSendToRowWaitsForTheContactRow() {
        Drv d = Drv.standard(0);
        d.screen(parse(selectConversation()), GV, 500);
        d.click(510);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1000).action);
        S early = d.screen(parse(newMessageUnknown(NATIONAL, DISPLAY)), GV, 1100);
        assertFalse("Send-to row is not clicked within the wait: " + early, early.is("CLICK"));
        S named = d.screen(parse(newMessageWithRow(NATIONAL, NAME, DISPLAY)), GV, 1200);
        assertEquals("the contact row, once it shows, is clicked at once", "SUGGESTION_ROW", named.target);
    }

    @Test public void od101_anUnknownNumberStillGetsTheSendToRowAfterTheWait() {
        Drv d = Drv.standard(0);
        d.screen(parse(selectConversation()), GV, 500);
        d.click(510);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1000).action);
        assertFalse(d.screen(parse(newMessageUnknown(NATIONAL, DISPLAY)), GV, 1200).is("CLICK"));
        assertEquals("SUGGESTION_ROW", d.screen(parse(newMessageUnknown(NATIONAL, DISPLAY)), GV,
                1000 + ShareDriver.SEND_TO_WAIT_MS).target);
    }

    /**
     * S22, 2026-12-17: click events reach the service about 110 ms after the click. The suggestion row's
     * event (from before Next was clicked) was handled after it and used up Next's allowance, so Next's
     * own event read as the user taking over.
     */
    @Test public void aSuggestionClickEventHandledAfterNextDoesNotUseUpNextsOwnEvent() {
        Drv d = clickedRowThenNext();
        assertEquals("the row's event, from before Next", "NONE", d.click(2110).action);
        assertEquals("Next's own event", "NONE", d.click(2265).action);
        assertEquals("DONE", d.screen(parse(thread(NAME, BODY)), GV, 2600).action);
    }

    @Test public void aThirdClickEventAfterTheRowAndNextIsStillATakeover() {
        Drv d = clickedRowThenNext();
        d.click(2110);
        d.click(2265);
        assertEquals("STOP", d.click(2300).action);
    }

    @Test public void nextsOwnEventLeavesNoAllowanceFromAnOlderClick() {
        Drv d = clickedRowThenNext();
        assertEquals("Next's own event", "NONE", d.click(2265).action);
        assertEquals("the row's unused allowance does not cover a user tap", "STOP", d.click(2300).action);
    }

    /** Row clicked at 2000, Next at 2156; neither click event delivered yet. */
    private static Drv clickedRowThenNext() {
        Drv d = Drv.standard(0);
        d.screen(parse(selectConversation()), GV, 500);
        d.click(610);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1600).action);
        assertEquals("SUGGESTION_ROW", d.screen(parse(newMessageWithRow(NATIONAL, NAME, DISPLAY)), GV, 2000).target);
        assertEquals("NEXT", d.screen(parse(picked(NAME, true)), GV, 2156).target);
        return d;
    }

    /**
     * The driver orders click events against its own clicks, so it needs when the click happened. Delivery
     * adds the service's notificationTimeout plus any main-thread stall, which can pass the next click.
     */
    @Test public void theAdapterPassesTheClickEventsOwnTime() throws Exception {
        String src = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/com/voice2sms/nativecompose/NativeComposeDriver.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        int from = src.indexOf("type == AccessibilityEvent.TYPE_VIEW_CLICKED");
        String branch = src.substring(from, src.indexOf("return;", from));
        org.junit.Assert.assertTrue(branch.contains("final long at = event.getEventTime();"));
        assertFalse("delivery time is not the click's time", branch.contains("uptimeMillis"));
    }
}
