package com.voice2sms.nativecompose;

import static com.voice2sms.nativecompose.NcFixtures.ACCOUNT;
import static com.voice2sms.nativecompose.NcFixtures.ACCOUNT_ROW_2;
import static com.voice2sms.nativecompose.NcFixtures.ADD_CONTACT_ROW_BOUNDS;
import static com.voice2sms.nativecompose.NcFixtures.BODY;
import static com.voice2sms.nativecompose.NcFixtures.DISPLAY;
import static com.voice2sms.nativecompose.NcFixtures.Device;
import static com.voice2sms.nativecompose.NcFixtures.Drv;
import static com.voice2sms.nativecompose.NcFixtures.E164;
import static com.voice2sms.nativecompose.NcFixtures.GV;
import static com.voice2sms.nativecompose.NcFixtures.LAUNCHER;
import static com.voice2sms.nativecompose.NcFixtures.NAME;
import static com.voice2sms.nativecompose.NcFixtures.NATIONAL;
import static com.voice2sms.nativecompose.NcFixtures.NEW_CONVERSATION_BOUNDS;
import static com.voice2sms.nativecompose.NcFixtures.NEXT_BOUNDS;
import static com.voice2sms.nativecompose.NcFixtures.OTHER_DISPLAY;
import static com.voice2sms.nativecompose.NcFixtures.OTHER_NAME;
import static com.voice2sms.nativecompose.NcFixtures.OTHER_NATIONAL;
import static com.voice2sms.nativecompose.NcFixtures.S;
import static com.voice2sms.nativecompose.NcFixtures.SEND_TO_ROW_BOUNDS;
import static com.voice2sms.nativecompose.NcFixtures.SHOW_MORE_ROW;
import static com.voice2sms.nativecompose.NcFixtures.SUGGESTION_ROW_BOUNDS;
import static com.voice2sms.nativecompose.NcFixtures.SYSTEMUI;
import static com.voice2sms.nativecompose.NcFixtures.Screen;
import static com.voice2sms.nativecompose.NcFixtures.T_PICKED;
import static com.voice2sms.nativecompose.NcFixtures.T_THREAD;
import static com.voice2sms.nativecompose.NcFixtures.accountChooser;
import static com.voice2sms.nativecompose.NcFixtures.accountChooserNoMatch;
import static com.voice2sms.nativecompose.NcFixtures.accountChooserWithMatch;
import static com.voice2sms.nativecompose.NcFixtures.assertClick;
import static com.voice2sms.nativecompose.NcFixtures.assertNone;
import static com.voice2sms.nativecompose.NcFixtures.driveToNext;
import static com.voice2sms.nativecompose.NcFixtures.foreignRoot;
import static com.voice2sms.nativecompose.NcFixtures.newMessageNoRows;
import static com.voice2sms.nativecompose.NcFixtures.newMessageUnknown;
import static com.voice2sms.nativecompose.NcFixtures.newMessageWithRow;
import static com.voice2sms.nativecompose.NcFixtures.parse;
import static com.voice2sms.nativecompose.NcFixtures.picked;
import static com.voice2sms.nativecompose.NcFixtures.reasonHas;
import static com.voice2sms.nativecompose.NcFixtures.runCleanup;
import static com.voice2sms.nativecompose.NcFixtures.selectConversation;
import static com.voice2sms.nativecompose.NcFixtures.thread;
import static com.voice2sms.nativecompose.NcFixtures.toastHas;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.voice2sms.sendlater.voice.logic.UiNode;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * AC3 (R3, R5; OD67, OD69, OD70, OD81, OD82, OD87; F2, F10, F11, F15, F16, F21): the pure
 * {@code ShareDriver} state machine over the committed probe fixtures (read with
 * {@code UiNode.parseProbeDump}; synthetic names, numbers, emails and bodies substituted into the
 * masked values). Helpers and the pinned API: {@link NcFixtures}.
 */
public class ShareDriverTest {

    private static final List<String> MUTATING = Arrays.asList("CLICK", "SET_TEXT_TO", "CLEAR_COMPOSER", "BACK");

    // ------------------------------------------------------------------ happy path

    @Test public void happyPathWithAccountChooserEndsDoneWithoutSending() {
        Drv d = Drv.standard(0);
        assertEquals("initial state", "WAIT_GV", d.state());
        driveToNext(d, true);
        S done = d.screen(parse(thread(NAME, BODY)), GV, T_THREAD);
        assertEquals("right thread, composer = body -> DONE (" + done + ")", "DONE", done.action);
        assertEquals("DONE", d.state());
        assertDead(d, T_THREAD);
    }

    @Test public void happyPathWithoutAccountChooser() {
        Drv d = Drv.standard(0);
        driveToNext(d, false);
        assertEquals("DONE", d.screen(parse(thread(NAME, BODY)), GV, T_THREAD).action);
        assertEquals("DONE", d.state());
    }

    @Test public void threadTitleThatParsesToTheRequestNumberIsAccepted() {
        Drv d = Drv.standard(0);
        driveToNext(d, false);
        // F2: title equals the remembered name OR parses to the request number.
        assertEquals("DONE", d.screen(parse(thread(DISPLAY, BODY)), GV, T_THREAD).action);
    }

    @Test public void composerComparisonNormalizesLineEndingsAndTrailingWhitespace() {
        String body = "Line one\r\nLine two  \n";
        Drv d = new Drv("req-nl", E164, body, ACCOUNT, 0);
        driveToNext(d, false);
        S s = d.screen(parse(thread(NAME, "Line one\nLine two")), GV, T_THREAD);
        assertEquals("CRLF + trailing whitespace normalized (" + s + ")", "DONE", s.action);
    }

    @Test public void accountRowMatchIsCaseInsensitiveAndClicksTheRowTwoUp() {
        Drv d = Drv.standard(0);
        UiNode chooser = parse(accountChooserWithMatch());
        S s = d.screen(chooser, GV, 500);
        assertClick("account row (subtitle matches case-insensitively)", s, "ACCOUNT_ROW", chooser, ACCOUNT_ROW_2);
        assertEquals("ACCOUNT", d.state());
    }

    @Test public void accountMustMatchExactlyNotByPrefix() {
        Drv d = Drv.standard(0);
        UiNode chooser = parse(accountChooser("x" + ACCOUNT, ACCOUNT + ".au", "alex.test@example.co"));
        S s = d.screen(chooser, GV, 500);
        assertClick("no exact match -> Show more", s, "SHOW_MORE", chooser, SHOW_MORE_ROW);
    }

    @Test public void noAccountMatchClicksShowMoreOnceThenFallsBackForAccount() {
        Drv d = Drv.standard(0);
        UiNode chooser = parse(accountChooserNoMatch());
        assertClick("no match -> Show more once", d.screen(chooser, GV, 500), "SHOW_MORE", chooser, SHOW_MORE_ROW);
        assertNone("own Show more click", d.click(520));
        Screen again = new Screen(parse(accountChooserNoMatch()), GV, null);
        Device dev = new Device(Screen.foreign(LAUNCHER), again);
        S first = d.screen(again.root, GV, 1000);
        assertFalse("no second Show more / no row click", "CLICK".equals(first.action));
        S end = runCleanup(d, dev, first, 1000);
        assertEquals("FALLBACK", end.action);
        assertTrue("reason names the account: " + end, reasonHas(end, "ACCOUNT"));
        // The chooser root is not the 'Select conversation' share task: no Back.
        assertEquals("chooser cleanup = FALLBACK only", Arrays.asList("FALLBACK"), dev.actionNames());
        assertEquals("DEAD", d.state());
    }

    @Test public void nextIsNotClickedWhileDisabled() {
        Drv d = Drv.standard(0);
        UiNode select = parse(selectConversation());
        assertClick("select", d.screen(select, GV, 500), "NEW_CONVERSATION", select, NEW_CONVERSATION_BOUNDS);
        d.click(510);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1000).action);
        UiNode typed = parse(newMessageWithRow(NATIONAL, NAME, DISPLAY));
        S row = d.screen(typed, GV, 1500);
        assertClick("the suggestion row, not the disabled Next", row, "SUGGESTION_ROW", typed, SUGGESTION_ROW_BOUNDS);
        d.click(1510);
        // Picked screen whose Next parent has no ACTION_CLICK yet: wait, never click it.
        S wait = d.screen(parse(picked(NAME, false)), GV, 2000);
        assertFalse("disabled Next is not clicked (" + wait + ")", wait.is("CLICK"));
        UiNode enabled = parse(picked(NAME, true));
        assertClick("enabled Next", d.screen(enabled, GV, 2200), "NEXT", enabled, NEXT_BOUNDS);
    }

    @Test public void waitsForSuggestionRowsAfterTheToWrite() {
        Drv d = Drv.standard(0);
        UiNode select = parse(selectConversation());
        d.screen(select, GV, 500);
        d.click(510);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1000).action);
        assertNone("To holds our digits, no rows yet: wait", d.screen(parse(newMessageNoRows(NATIONAL)), GV, 1200));
        UiNode typed = parse(newMessageWithRow(NATIONAL, NAME, DISPLAY));
        assertClick("rows arrive", d.screen(typed, GV, 1400), "SUGGESTION_ROW", typed, SUGGESTION_ROW_BOUNDS);
    }

    // ------------------------------------------------------------------ unknown number / zero matches

    @Test public void unknownNumberPicksTheSendToRow() {
        Drv d = Drv.standard(0);
        UiNode select = parse(selectConversation());
        d.screen(select, GV, 500);
        d.click(510);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1000).action);
        UiNode unknown = parse(newMessageUnknown(NATIONAL, DISPLAY));
        S s = d.screen(unknown, GV, 1500);
        assertClick("'Send to <number>' row qualifies", s, "SUGGESTION_ROW", unknown, SEND_TO_ROW_BOUNDS);
        assertFalse("not 'Add to contacts'", Arrays.equals(ADD_CONTACT_ROW_BOUNDS, s.node.bounds));
    }

    @Test public void zeroQualifyingRowsFallsBackForRecipient() {
        Drv d = Drv.standard(0);
        Screen select = Screen.gv(selectConversation());
        d.screen(select.root, GV, 500);
        d.click(510);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1000).action);
        // The only row is another contact with another number.
        Screen other = Screen.gv(newMessageWithRow(NATIONAL, OTHER_NAME, OTHER_DISPLAY));
        Device dev = new Device(Screen.foreign(LAUNCHER), select, other);
        S first = d.screen(other.root, GV, 1500);
        assertFalse("never clicks a non-qualifying row (" + first + ")", first.is("CLICK"));
        if (first.is("NONE")) first = d.tick(1500 + 4001);
        S end = runCleanup(d, dev, first, 6000);
        assertEquals("FALLBACK", end.action);
        assertTrue("reason recipient: " + end, reasonHas(end, "RECIPIENT"));
        assertEquals("exactly one fallback", 1, dev.fallbacks);
        assertEquals("no clear before Next", 0, dev.clears);
    }

    @Test public void sendToRowForAnotherNumberDoesNotQualify() {
        Drv d = Drv.standard(0);
        d.screen(parse(selectConversation()), GV, 500);
        d.click(510);
        d.screen(parse(newMessageNoRows("")), GV, 1000);
        S s = d.screen(parse(newMessageUnknown(NATIONAL, OTHER_DISPLAY)), GV, 1500);
        assertFalse("'Send to' another number is not clicked (" + s + ")", s.is("CLICK"));
    }

    // ------------------------------------------------------------------ own-click attribution (OD87B)

    @Test public void ownClickWithinOneSecondIsAttributedToTheDriver() {
        Drv d = Drv.standard(0);
        UiNode select = parse(selectConversation());
        assertEquals("CLICK", d.screen(select, GV, 1000).action);
        assertNone("own click at +999 ms", d.click(1999));
        assertEquals("drive continues", "SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 2100).action);
    }

    @Test public void lateOwnClickIsATakeover() {
        Drv d = Drv.standard(0);
        assertEquals("CLICK", d.screen(parse(selectConversation()), GV, 1000).action);
        S s = d.click(2001);
        assertTakeover("click event 1001 ms after the CLICK step", s);
        assertDead(d, 2100);
    }

    @Test public void secondClickEventIsATakeover() {
        Drv d = Drv.standard(0);
        assertEquals("CLICK", d.screen(parse(selectConversation()), GV, 1000).action);
        assertNone("first click event is ours", d.click(1010));
        assertTakeover("second click event", d.click(1020));
        assertDead(d, 1100);
    }

    @Test public void clickEventWithNoOutstandingClickIsATakeover() {
        Drv d = Drv.standard(0);
        d.screen(parse(selectConversation()), GV, 500);
        d.click(510);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1000).action);
        assertTakeover("a click after a SET_TEXT (no CLICK step outstanding)", d.click(1100));
    }

    // ------------------------------------------------------------------ takeover (F10, OD69)

    @Test public void unexpectedScreenIsATakeover() {
        Drv d = Drv.standard(0);
        assertEquals("CLICK", d.screen(parse(selectConversation()), GV, 500).action);
        d.click(510);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1000).action);
        // The account chooser can't follow New message: the user (or something else) is driving.
        S s = d.screen(parse(accountChooserWithMatch()), GV, 1500);
        assertTakeover("account chooser in NEW_MESSAGE", s);
        assertDead(d, 1600);
    }

    @Test public void missingOwnToWriteIsATakeover() {
        Drv d = Drv.standard(0);
        d.screen(parse(selectConversation()), GV, 500);
        d.click(510);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 1000).action);
        // To no longer holds our digits (user typed another number), though a qualifying row is shown.
        S s = d.screen(parse(newMessageWithRow(OTHER_NATIONAL, NAME, DISPLAY)), GV, 1500);
        assertTakeover("To field lost the driver's write", s);
    }

    @Test public void missingOwnChipIsATakeover() {
        Drv d = Drv.standard(0);
        d.screen(parse(selectConversation()), GV, 500);
        d.click(510);
        d.screen(parse(newMessageNoRows("")), GV, 1000);
        assertEquals("CLICK", d.screen(parse(newMessageWithRow(NATIONAL, NAME, DISPLAY)), GV, 1500).action);
        d.click(1510);
        // The chip shows someone else (the user picked another contact): Next must not be clicked.
        S s = d.screen(parse(picked(OTHER_NAME, true)), GV, 2000);
        assertTakeover("chip is not the remembered pick", s);
    }

    // ------------------------------------------------------------------ foreign root (F11)

    @Test public void foreignRootIsNeverActedOn() {
        Drv d = Drv.standard(0);
        // GV's chooser tree but reported under another package: not GV, no click.
        S s = d.screen(parse(accountChooserWithMatch()), "other.app", 300);
        assertNone("foreign root while waiting for GV", s);
        assertEquals("WAIT_GV", d.state());
        assertNone("voice2sms itself still on top", d.screen(foreignRoot(), "com.voice2sms", 400));
        UiNode chooser = parse(accountChooserWithMatch());
        assertClick("GV arrives", d.screen(chooser, GV, 600), "ACCOUNT_ROW", chooser, ACCOUNT_ROW_2);
        d.click(610);
        S f = d.screen(parse(selectConversation()), SYSTEMUI, 900);
        assertFalse("never acts on a foreign root mid-drive (" + f + ")", MUTATING.contains(f.action));
    }

    @Test public void gvNeverAppearingFallsBackWithoutBack() {
        Drv d = Drv.standard(0);
        assertNone("still waiting at 3999 ms", d.tick(3999));
        assertEquals("WAIT_GV", d.state());
        Device dev = new Device(Screen.foreign(LAUNCHER));
        S end = runCleanup(d, dev, d.tick(4001), 4001);
        assertEquals("FALLBACK", end.action);
        assertEquals("no Back off GV", 0, dev.backs);
        assertEquals(1, dev.fallbacks);
        assertNotNull("fallback toast", end.toast);
    }

    // ------------------------------------------------------------------ timeouts

    /** Per-state 4 s timeout: stage k is reached at time T(k); 3999 ms later nothing, 4001 ms later abort. */
    @Test public void eachStateTimesOutAfterFourSeconds() {
        String[] stages = {"WAIT_GV", "ACCOUNT", "SELECT", "NEW_MESSAGE(To written)", "NEW_MESSAGE(row clicked)",
                "after Next"};
        for (int k = 0; k < stages.length; k++) {
            Drv d = Drv.standard(0);
            Screen select = Screen.gv(selectConversation());
            Screen chooser = Screen.gv(accountChooserWithMatch());
            long t = 0;
            Device dev;
            if (k == 0) {
                dev = new Device(Screen.foreign(LAUNCHER));
            } else {
                t = 1000;
                assertEquals("CLICK", d.screen(chooser.root, GV, t).action);
                d.click(t);
                dev = new Device(Screen.foreign(LAUNCHER), chooser);
            }
            if (k >= 2) {
                t = 2000;
                assertEquals("CLICK", d.screen(select.root, GV, t).action);
                d.click(t);
                dev = new Device(Screen.foreign(LAUNCHER), select);
            }
            if (k >= 3) {
                t = 3000;
                Screen nm = Screen.gv(newMessageNoRows(""));
                assertEquals("SET_TEXT_TO", d.screen(nm.root, GV, t).action);
                dev = new Device(Screen.foreign(LAUNCHER), select, Screen.gv(newMessageNoRows(NATIONAL)));
            }
            if (k >= 4) {
                Screen typed = Screen.gv(newMessageWithRow(NATIONAL, NAME, DISPLAY));
                assertEquals("CLICK", d.screen(typed.root, GV, t).action);
                d.click(t);
                dev = new Device(Screen.foreign(LAUNCHER), select, Screen.gv(picked(NAME, true)));
            }
            if (k >= 5) {
                t = 4000;
                assertEquals("NEXT", d.screen(parse(picked(NAME, true)), GV, t).target);
                d.click(t);
                dev = new Device(Screen.foreign(LAUNCHER), select, Screen.gv(picked(NAME, true)));
            }
            String why = "stage " + stages[k];
            S early = d.tick(t + 3999);
            assertNone(why + ": 3999 ms is not a timeout", early);
            S abort = d.tick(t + 4001);
            assertFalse(why + ": abort never clicks", abort.is("CLICK") || abort.is("SET_TEXT_TO"));
            assertTrue(why + ": abort enters CLEANUP or finishes (" + abort + ", " + d.state() + ")",
                    !abort.is("NONE") || "CLEANUP".equals(d.state()));
            S end = runCleanup(d, dev, abort, t + 4001);
            assertEquals(why + ": timeout ends in FALLBACK", "FALLBACK", end.action);
            assertEquals(why + ": exactly one fallback", 1, dev.fallbacks);
            assertNotNull(why + ": fallback toast names the reason", end.toast);
            assertNotNull(why + ": fallback reason", end.reason);
            for (S a : dev.actions) {
                assertFalse(why + ": no CLICK/SET_TEXT during cleanup", a.is("CLICK") || a.is("SET_TEXT_TO"));
            }
        }
    }

    @Test public void wholeDriveTimesOutAfterFifteenSeconds() {
        Drv d = Drv.standard(0);
        UiNode chooser = parse(accountChooserWithMatch());
        assertEquals("CLICK", d.screen(chooser, GV, 3500).action);
        d.click(3500);
        assertEquals("CLICK", d.screen(parse(selectConversation()), GV, 7000).action);
        d.click(7000);
        assertEquals("SET_TEXT_TO", d.screen(parse(newMessageNoRows("")), GV, 10500).action);
        assertEquals("CLICK", d.screen(parse(newMessageWithRow(NATIONAL, NAME, DISPLAY)), GV, 12000).action);
        d.click(12000);
        assertEquals("NEXT", d.screen(parse(picked(NAME, true)), GV, 13500).target);
        d.click(13500);
        assertNone("14999 ms: inside the whole-drive budget", d.tick(14999));
        S abort = d.tick(15001);
        Device dev = new Device(Screen.foreign(LAUNCHER), Screen.gv(selectConversation()),
                Screen.gv(picked(NAME, true)));
        S end = runCleanup(d, dev, abort, 15001);
        assertEquals("15 s whole-drive timeout -> FALLBACK", "FALLBACK", end.action);
        assertEquals(1, dev.fallbacks);
    }

    // ------------------------------------------------------------------ dead id (F16) / replacement

    @Test public void deadRequestIdAfterStopFallbackAndDone() {
        // STOP (takeover)
        Drv stop = Drv.standard(0);
        stop.screen(parse(selectConversation()), GV, 500);
        stop.click(510);
        assertTakeover("second click", stop.click(520));
        assertDead(stop, 600);
        // DONE
        Drv done = Drv.standard(0);
        driveToNext(done, true);
        assertEquals("DONE", done.screen(parse(thread(NAME, BODY)), GV, T_THREAD).action);
        assertDead(done, T_THREAD);
        // FALLBACK
        Drv fb = Drv.standard(0);
        S end = runCleanup(fb, new Device(Screen.foreign(LAUNCHER)), fb.tick(4001), 4001);
        assertEquals("FALLBACK", end.action);
        assertDead(fb, 30_000);
        assertEquals("DEAD", fb.state());
    }

    @Test public void aNewRequestStartsFreshAndIndependentOfARunningDrive() {
        Drv a = Drv.standard(0);
        a.screen(parse(selectConversation()), GV, 500);
        a.click(510);
        assertEquals("SET_TEXT_TO", a.screen(parse(newMessageNoRows("")), GV, 1000).action);
        Drv b = new Drv("req-2", "+13035550199", "Second body", ACCOUNT, 1100);
        assertEquals("replacement starts at WAIT_GV", "WAIT_GV", b.state());
        UiNode chooser = parse(accountChooserWithMatch());
        assertClick("replacement drives from the start", b.screen(chooser, GV, 1200), "ACCOUNT_ROW", chooser,
                ACCOUNT_ROW_2);
        UiNode typed = parse(newMessageWithRow(NATIONAL, NAME, DISPLAY));
        assertClick("the first driver's state is its own", a.screen(typed, GV, 1300), "SUGGESTION_ROW", typed,
                SUGGESTION_ROW_BOUNDS);
    }

    // ------------------------------------------------------------------ privacy (R5)

    @Test public void stepsAndToastsCarryNoMessageTextNamesNumbersOrAccounts() {
        Drv d = Drv.standard(0);
        List<S> steps = new ArrayList<>();
        UiNode chooser = parse(accountChooserWithMatch());
        steps.add(d.screen(chooser, GV, 500));
        steps.add(d.click(510));
        steps.add(d.screen(parse(selectConversation()), GV, 1000));
        steps.add(d.click(1010));
        steps.add(d.screen(parse(newMessageNoRows("")), GV, 1500));
        steps.add(d.screen(parse(newMessageWithRow(NATIONAL, NAME, DISPLAY)), GV, 2000));
        steps.add(d.click(2010));
        steps.add(d.screen(parse(picked(NAME, true)), GV, T_PICKED));
        steps.add(d.click(T_PICKED + 10));
        // A wrong thread holding the body (OD87A) produces a toast; it must not echo content either.
        steps.add(d.screen(parse(thread(OTHER_NAME, BODY)), GV, T_THREAD));
        String[] secrets = {BODY, NAME, OTHER_NAME, ACCOUNT, "Alex.Test", NATIONAL, E164, DISPLAY};
        for (S s : steps) {
            String str = String.valueOf(s.raw);
            for (String secret : secrets) {
                assertFalse("Step.toString leaks content", str.contains(secret));
                if (s.toast != null) assertFalse("toast leaks content: " + s.toast, s.toast.contains(secret));
            }
        }
        String ds = String.valueOf(d.d);
        for (String secret : secrets) assertFalse("ShareDriver.toString leaks content", ds.contains(secret));
    }

    // ------------------------------------------------------------------ helpers

    static void assertTakeover(String why, S s) {
        assertEquals(why + ": STOP (" + s + ")", "STOP", s.action);
        assertTrue(why + ": toast 'You took over': " + s.toast, toastHas(s, "took over"));
    }

    /** F16: after a terminal step every later call returns NONE. */
    static void assertDead(Drv d, long now) {
        UiNode[] roots = {parse(accountChooserWithMatch()), parse(selectConversation()),
                parse(newMessageWithRow(NATIONAL, NAME, DISPLAY)), parse(picked(NAME, true)),
                parse(thread(NAME, BODY)), parse(thread(OTHER_NAME, BODY))};
        for (UiNode r : roots) {
            now += 100;
            assertNone("dead id: screen", d.screen(r, GV, now));
            assertNone("dead id: click", d.click(now + 1));
        }
        assertNone("dead id: timeout check", d.tick(now + 60_000));
    }
}
