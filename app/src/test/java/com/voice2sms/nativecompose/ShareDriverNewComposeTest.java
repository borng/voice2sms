package com.voice2sms.nativecompose;

import static com.voice2sms.nativecompose.NcFixtures.BODY;
import static com.voice2sms.nativecompose.NcFixtures.DISPLAY;
import static com.voice2sms.nativecompose.NcFixtures.GV;
import static com.voice2sms.nativecompose.NcFixtures.LAUNCHER;
import static com.voice2sms.nativecompose.NcFixtures.NAME;
import static com.voice2sms.nativecompose.NcFixtures.NATIONAL;
import static com.voice2sms.nativecompose.NcFixtures.OTHER_DISPLAY;
import static com.voice2sms.nativecompose.NcFixtures.OTHER_NAME;
import static com.voice2sms.nativecompose.NcFixtures.T_THREAD;
import static com.voice2sms.nativecompose.NcFixtures.assertNone;
import static com.voice2sms.nativecompose.NcFixtures.driveToNext;
import static com.voice2sms.nativecompose.NcFixtures.newCompose;
import static com.voice2sms.nativecompose.NcFixtures.newComposeFocused;
import static com.voice2sms.nativecompose.NcFixtures.newComposeGroup;
import static com.voice2sms.nativecompose.NcFixtures.newComposeNoChip;
import static com.voice2sms.nativecompose.NcFixtures.newMessageNoRows;
import static com.voice2sms.nativecompose.NcFixtures.newMessageUnknown;
import static com.voice2sms.nativecompose.NcFixtures.newMessageWithRow;
import static com.voice2sms.nativecompose.NcFixtures.parse;
import static com.voice2sms.nativecompose.NcFixtures.picked;
import static com.voice2sms.nativecompose.NcFixtures.runCleanup;
import static com.voice2sms.nativecompose.NcFixtures.selectConversation;
import static com.voice2sms.nativecompose.NcFixtures.toastHas;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.voice2sms.nativecompose.NcFixtures.Device;
import com.voice2sms.nativecompose.NcFixtures.Drv;
import com.voice2sms.nativecompose.NcFixtures.S;
import com.voice2sms.nativecompose.NcFixtures.Screen;
import java.util.Arrays;
import org.junit.Test;

/**
 * Google Voice 2026.11.29: after Next it can stay on "New message" (chip in To, the body in the composer)
 * instead of opening a conversation. That screen is ready only with our one recipient and our text.
 */
public class ShareDriverNewComposeTest {

    private static Drv afterNext() {
        Drv d = Drv.standard(0);
        driveToNext(d, false);
        return d;
    }

    // ------------------------------------------------------------------ ready

    @Test public void ourContactAndOurTextIsDone() {
        assertEquals("DONE", afterNext().screen(newCompose(NAME, BODY), T_THREAD).action);
    }

    @Test public void googleVoicesOwnFormOfTheContactNameIsDone() {
        assertEquals("DONE", afterNext().screen(newCompose("Alexander Doe", BODY), T_THREAD).action);
    }

    @Test public void aNumberWithNoContactIsDone() {
        Drv d = Drv.standard(0);
        d.screen(selectConversation(), 1000);
        d.click(1030);
        assertEquals("SET_TEXT_TO", d.screen(newMessageNoRows(""), 1500).action);
        assertEquals("SUGGESTION_ROW", d.screen(newMessageUnknown(NATIONAL, DISPLAY), 2100).target);
        d.click(2130);
        assertEquals("NEXT", d.screen(picked(DISPLAY, true), 2500).target);
        d.click(2530);
        assertEquals("DONE", d.screen(newCompose(DISPLAY, BODY), T_THREAD).action);
    }

    @Test public void aFocusedComposerIsNotMistakenForTheToField() {
        assertEquals("DONE", afterNext().screen(newComposeFocused(NAME, BODY), T_THREAD).action);
    }

    // ------------------------------------------------------------------ still loading

    @Test public void waitsForTheTextToAppear() {
        Drv d = afterNext();
        assertNone("no text yet", d.screen(newCompose(NAME, ""), T_THREAD));
        assertEquals("DONE", d.screen(newCompose(NAME, BODY), T_THREAD + 300).action);
    }

    @Test public void waitsForTheRecipientToAppear() {
        Drv d = afterNext();
        assertNone("no recipient yet", d.screen(newComposeNoChip(BODY), T_THREAD));
        assertEquals("DONE", d.screen(newCompose(NAME, BODY), T_THREAD + 300).action);
    }

    @Test public void neverReadyWithoutARecipient() {
        Drv d = afterNext();
        Device dev = device(newComposeNoChip(BODY), newComposeNoChip(""));
        assertNone("no recipient", d.screen(dev.top().root, GV, T_THREAD));
        S end = runCleanup(d, dev, d.tick(T_THREAD + 4001), T_THREAD + 4001);
        assertEquals("FALLBACK", end.action);
        assertEquals("CLEAR_COMPOSER", dev.actionNames().get(0));
    }

    @Test public void textThatNeverAppearsFallsBackWithoutCountingAsAChangedLayout() {
        Drv d = afterNext();
        Device dev = device(newCompose(NAME, ""), newCompose(NAME, ""));
        assertNone("no text", d.screen(dev.top().root, GV, T_THREAD));
        S end = runCleanup(d, dev, d.tick(T_THREAD + 4001), T_THREAD + 4001);
        assertEquals("FALLBACK", end.action);
        assertEquals("a recognized screen never trips the 'Google Voice changed' switch", "TIMEOUT", end.reason);
    }

    // ------------------------------------------------------------------ fail safe

    @Test public void anotherContactIsClearedAndFallsBack() {
        assertRefused(newCompose(OTHER_NAME, BODY), newCompose(OTHER_NAME, ""));
    }

    @Test public void anotherNumberIsClearedAndFallsBack() {
        assertRefused(newCompose(OTHER_DISPLAY, BODY), newCompose(OTHER_DISPLAY, ""));
    }

    @Test public void aSecondRecipientIsClearedAndFallsBack() {
        assertRefused(newComposeGroup(NAME, OTHER_NAME, BODY), newComposeGroup(NAME, OTHER_NAME, ""));
        assertRefused(newComposeGroup(OTHER_NAME, NAME, BODY), newComposeGroup(OTHER_NAME, NAME, ""));
    }

    @Test public void twoRecipientsThatBothLookLikeOursAreAmbiguous() {
        assertRefused(newComposeGroup(NAME, NAME, BODY), newComposeGroup(NAME, NAME, ""));
    }

    @Test public void otherTextInTheComposerStopsWithoutTouchingIt() {
        S s = afterNext().screen(newCompose(NAME, "Something else entirely"), T_THREAD);
        assertEquals("STOP", s.action);
        assertEquals("COMPOSER_TEXT", s.reason);
    }

    @Test public void thePickerPageIsNotReady() {
        assertNone("the picker is still up after Next", afterNext().screen(picked(NAME, true), T_THREAD));
    }

    @Test public void reachingItBeforeOurNextIsATakeover() {
        Drv d = Drv.standard(0);
        d.screen(selectConversation(), 1000);
        d.click(1030);
        d.screen(newMessageNoRows(""), 1500);
        assertEquals("SUGGESTION_ROW", d.screen(newMessageWithRow(NATIONAL, NAME, DISPLAY), 2000).target);
        d.click(2030);
        S s = d.screen(newCompose(NAME, BODY), 2500);
        assertEquals("STOP", s.action);
        assertEquals("TAKEOVER", s.reason);
    }

    /** Select conversation, the picker and the new-message screen on top, as captured on the S22. */
    private static Device device(String top, String cleared) {
        return new Device(Screen.foreign(LAUNCHER), Screen.gv(selectConversation()), Screen.gv(picked(NAME, true)),
                Screen.gv(top, cleared));
    }

    private static void assertRefused(String shown, String cleared) {
        Drv d = afterNext();
        Device dev = device(shown, cleared);
        S first = d.screen(dev.top().root, GV, T_THREAD);
        assertFalse("never ready: " + first, first.is("DONE"));
        S end = runCleanup(d, dev, first, T_THREAD);
        assertEquals("WRONG_THREAD", end.reason);
        assertEquals("cleared, and the share fully cancelled: no list left where a tap would place the text",
                Arrays.asList("CLEAR_COMPOSER", "BACK", "BACK", "BACK", "FALLBACK"), dev.actionNames());
        assertFalse("nothing was left behind: " + end.toast, toastHas(end, "draft"));
        assertTrue(dev.stack.isEmpty());
    }
}
