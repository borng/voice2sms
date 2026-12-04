package com.voice2sms.nativecompose;

import static com.voice2sms.nativecompose.NcFixtures.BODY;
import static com.voice2sms.nativecompose.NcFixtures.Device;
import static com.voice2sms.nativecompose.NcFixtures.Drv;
import static com.voice2sms.nativecompose.NcFixtures.GV;
import static com.voice2sms.nativecompose.NcFixtures.LAUNCHER;
import static com.voice2sms.nativecompose.NcFixtures.NAME;
import static com.voice2sms.nativecompose.NcFixtures.NATIONAL;
import static com.voice2sms.nativecompose.NcFixtures.OTHER_DISPLAY;
import static com.voice2sms.nativecompose.NcFixtures.OTHER_NAME;
import static com.voice2sms.nativecompose.NcFixtures.S;
import static com.voice2sms.nativecompose.NcFixtures.SYSTEMUI;
import static com.voice2sms.nativecompose.NcFixtures.Screen;
import static com.voice2sms.nativecompose.NcFixtures.T_THREAD;
import static com.voice2sms.nativecompose.NcFixtures.driveToNext;
import static com.voice2sms.nativecompose.NcFixtures.newMessageNoRows;
import static com.voice2sms.nativecompose.NcFixtures.newMessageWithRow;
import static com.voice2sms.nativecompose.NcFixtures.parse;
import static com.voice2sms.nativecompose.NcFixtures.reasonHas;
import static com.voice2sms.nativecompose.NcFixtures.runCleanup;
import static com.voice2sms.nativecompose.NcFixtures.selectConversation;
import static com.voice2sms.nativecompose.NcFixtures.thread;
import static com.voice2sms.nativecompose.NcFixtures.toastHas;
import static com.voice2sms.nativecompose.NcFixtures.unrecognizedThread;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

/**
 * AC4 (R4; OD68, OD86, OD87A; F3): every abort runs CLEANUP in order: (1) after Next only, clear the
 * one composer that holds exactly the body and read back ""; (2) BACK while the active root is GV with
 * root pane "Select conversation", at most twice, never when the root isn't GV; (3) exactly one
 * FALLBACK. Right thread with other text: STOP, no clear, no fallback. Takeover: STOP, no clear, no
 * fallback, except OD87A. The device is modelled by {@link NcFixtures.Device}.
 */
public class ShareDriverCleanupTest {

    private static final Screen HOME = Screen.foreign(LAUNCHER);

    /** Drives to "Select conversation" clicked and the To field written (before Next). */
    private static Drv toNewMessage() {
        Drv d = Drv.standard(0);
        assertEquals("CLICK", d.screen(parse(selectConversation()), GV, 500).action);
        d.click(510);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1000).action);
        return d;
    }

    @Test public void beforeNextAbortBacksOutOfTheShareTaskAndFallsBackExactlyOnce() {
        Drv d = toNewMessage();
        Screen select = Screen.gv(selectConversation());
        Screen nm = Screen.gv(newMessageWithRow(NATIONAL, OTHER_NAME, OTHER_DISPLAY));
        Device dev = new Device(HOME, select, nm);
        S first = d.screen(nm.root, GV, 1500);
        if (first.is("NONE")) first = d.tick(1500 + 4001);
        S end = runCleanup(d, dev, first, 6000);
        assertEquals("FALLBACK", end.action);
        assertEquals("before Next: no clear; Back x2 (New message, Select conversation); one fallback",
                Arrays.asList("BACK", "BACK", "FALLBACK"), dev.actionNames());
        assertEquals("DEAD", d.state());
    }

    @Test public void neverBackWhenTheActiveRootIsNotGv() {
        Drv d = toNewMessage();
        // The abort happens while a non-GV root is active (system UI over GV).
        Screen nmForeign = new Screen(parse(newMessageWithRow(NATIONAL, OTHER_NAME, OTHER_DISPLAY)), SYSTEMUI, null);
        Device dev = new Device(HOME, Screen.gv(selectConversation()), nmForeign);
        S first = d.tick(1000 + 4001);
        S end = runCleanup(d, dev, first, 5001);
        assertEquals("FALLBACK", end.action);
        assertEquals("no Back off GV (Device asserts it), one fallback", 0, dev.backs);
        assertEquals(1, dev.fallbacks);
    }

    @Test public void backAtMostTwiceThenFallBackSayingADraftMayRemain() {
        Drv d = toNewMessage();
        // A share task that doesn't go away: every Back lands on another 'Select conversation' root.
        Screen s1 = Screen.gv(selectConversation());
        Screen s2 = Screen.gv(selectConversation());
        Screen s3 = Screen.gv(selectConversation());
        Screen nm = Screen.gv(newMessageNoRows(NATIONAL));
        Device dev = new Device(HOME, s1, s2, s3, nm);
        S end = runCleanup(d, dev, d.tick(1000 + 4001), 5001);
        assertEquals("FALLBACK", end.action);
        assertEquals("at most two Backs", 2, dev.backs);
        assertEquals(1, dev.fallbacks);
        assertTrue("toast says a draft may remain in Google Voice: " + end.toast, toastHas(end, "draft"));
    }

    @Test public void afterNextUnrecognizedThreadWithBodyIsClearedThenBackThenFallback() {
        Drv d = Drv.standard(0);
        driveToNext(d, false);
        Screen select = Screen.gv(selectConversation());
        Screen th = Screen.gv(unrecognizedThread(NAME, BODY), unrecognizedThread(NAME, ""));
        Device dev = new Device(HOME, select, th);
        S first = d.screen(th.root, GV, T_THREAD);
        assertFalse("an unrecognized thread is not DONE (" + first + ")", first.is("DONE"));
        if (first.is("NONE")) first = d.tick(T_THREAD + 4001);
        S end = runCleanup(d, dev, first, T_THREAD + 4001);
        assertEquals("FALLBACK", end.action);
        assertEquals("clear -> Back while share task (x2) -> fallback",
                Arrays.asList("CLEAR_COMPOSER", "BACK", "BACK", "FALLBACK"), dev.actionNames());
        assertTrue("layout/timeout reason: " + end, reasonHas(end, "LAYOUT") || reasonHas(end, "TIMEOUT"));
    }

    @Test public void clearThatCannotBeProvenFallsBackSayingADraftMayRemain() {
        Drv d = Drv.standard(0);
        driveToNext(d, false);
        // SET_TEXT("") has no effect: the composer still reads the body.
        Screen th = new Screen(parse(unrecognizedThread(NAME, BODY)), GV, null);
        Device dev = new Device(HOME, Screen.gv(selectConversation()), th);
        S first = d.screen(th.root, GV, T_THREAD);
        if (first.is("NONE")) first = d.tick(T_THREAD + 4001);
        S end = runCleanup(d, dev, first, T_THREAD + 4001);
        assertEquals("FALLBACK", end.action);
        assertTrue("clear attempted", dev.clears >= 1);
        assertEquals(1, dev.fallbacks);
        assertTrue("toast says a draft may remain: " + end.toast, toastHas(end, "draft"));
    }

    @Test public void afterNextAbortWithoutTheBodyInAnyComposerDoesNotClear() {
        Drv d = Drv.standard(0);
        driveToNext(d, false);
        // GV merged the share into an existing draft: no editable equals the body exactly.
        Screen th = Screen.gv(unrecognizedThread(NAME, "Earlier draft " + BODY));
        Device dev = new Device(HOME, Screen.gv(selectConversation()), th);
        S first = d.screen(th.root, GV, T_THREAD);
        if (first.is("NONE")) first = d.tick(T_THREAD + 4001);
        S end = runCleanup(d, dev, first, T_THREAD + 4001);
        assertEquals("FALLBACK", end.action);
        assertEquals("never clears text that isn't exactly the body", 0, dev.clears);
        assertTrue("a clear couldn't be proven: draft may remain: " + end.toast, toastHas(end, "draft"));
    }

    @Test public void rightThreadWithOtherTextStopsWithoutClearOrFallback() {
        Drv d = Drv.standard(0);
        driveToNext(d, false);
        S s = d.screen(parse(thread(NAME, "Something else entirely")), GV, T_THREAD);
        assertEquals("STOP (" + s + ")", "STOP", s.action);
        assertTrue("toast: Google Voice already had text here: " + s.toast, toastHas(s, "already had text"));
        assertNoActionsAfter(d, Screen.gv(thread(NAME, "Something else entirely")), T_THREAD);
    }

    @Test public void od87aWrongThreadHoldingTheBodyIsClearedAndFallsBack() {
        Drv d = Drv.standard(0);
        driveToNext(d, false);
        Screen select = Screen.gv(selectConversation());
        Screen wrong = Screen.gv(thread(OTHER_NAME, BODY), thread(OTHER_NAME, ""));
        Device dev = new Device(HOME, select, wrong);
        S first = d.screen(wrong.root, GV, T_THREAD);
        assertFalse("wrong thread is not DONE", first.is("DONE"));
        assertFalse("OD87A is not a plain takeover stop", first.is("STOP"));
        S end = runCleanup(d, dev, first, T_THREAD);
        assertEquals("FALLBACK", end.action);
        assertEquals("clear, Back x2, fallback", Arrays.asList("CLEAR_COMPOSER", "BACK", "BACK", "FALLBACK"),
                dev.actionNames());
        assertTrue("reason WRONG_THREAD: " + end, reasonHas(end, "WRONG_THREAD"));
        assertTrue("toast: Google Voice opened a different conversation: " + end.toast,
                toastHas(end, "different conversation"));
    }

    @Test public void wrongThreadTitleThatParsesToAnotherNumberIsNotConfirmed() {
        Drv d = Drv.standard(0);
        driveToNext(d, false);
        Screen wrong = Screen.gv(thread(OTHER_DISPLAY, BODY), thread(OTHER_DISPLAY, ""));
        Device dev = new Device(HOME, Screen.gv(selectConversation()), wrong);
        S s = d.screen(wrong.root, GV, T_THREAD);
        assertFalse("title parses to another number: not DONE (" + s + ")", s.is("DONE"));
        S end = runCleanup(d, dev, s, T_THREAD);
        // Holding exactly the body, it takes the OD87A path: clear first, then fall back.
        assertEquals("CLEAR_COMPOSER", dev.actionNames().get(0));
        assertEquals("FALLBACK", end.action);
        assertTrue("reason WRONG_THREAD: " + end, reasonHas(end, "WRONG_THREAD"));
    }

    @Test public void takeoverStopsWithoutClearOrFallback() {
        Drv d = Drv.standard(0);
        driveToNext(d, false);
        // A foreign click after Next's own click: takeover. Nothing is cleared, nothing opens.
        S stop = d.click(NcFixtures.T_PICKED + 60);
        assertEquals("STOP", stop.action);
        assertTrue("toast 'You took over': " + stop.toast, toastHas(stop, "took over"));
        assertNoActionsAfter(d, Screen.gv(thread(NAME, BODY)), T_THREAD);
    }

    /** After STOP: no clear, no Back, no fallback, whatever the screen or the clock says. */
    private static void assertNoActionsAfter(Drv d, Screen top, long now) {
        Device dev = new Device(HOME, Screen.gv(selectConversation()), top);
        for (int i = 0; i < 3; i++) {
            dev.apply(d.screen(dev.top().root, GV, now + 100 + i * 100));
            dev.apply(d.click(now + 150 + i * 100));
            dev.apply(d.tick(now + 20_000 + i));
        }
        assertEquals("no action after STOP: " + dev.actions, 0, dev.actions.size());
        assertEquals("DEAD", d.state());
    }
}
