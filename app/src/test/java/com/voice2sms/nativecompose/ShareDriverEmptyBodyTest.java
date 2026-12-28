package com.voice2sms.nativecompose;

import static com.voice2sms.nativecompose.NcFixtures.ACCOUNT;
import static com.voice2sms.nativecompose.NcFixtures.BODY;
import static com.voice2sms.nativecompose.NcFixtures.containsIdentity;
import static com.voice2sms.nativecompose.NcFixtures.E164;
import static com.voice2sms.nativecompose.NcFixtures.GV;
import static com.voice2sms.nativecompose.NcFixtures.LAUNCHER;
import static com.voice2sms.nativecompose.NcFixtures.NAME;
import static com.voice2sms.nativecompose.NcFixtures.OTHER_NAME;
import static com.voice2sms.nativecompose.NcFixtures.T_THREAD;
import static com.voice2sms.nativecompose.NcFixtures.assertNone;
import static com.voice2sms.nativecompose.NcFixtures.driveToNext;
import static com.voice2sms.nativecompose.NcFixtures.newCompose;
import static com.voice2sms.nativecompose.NcFixtures.newComposeNoChip;
import static com.voice2sms.nativecompose.NcFixtures.parse;
import static com.voice2sms.nativecompose.NcFixtures.picked;
import static com.voice2sms.nativecompose.NcFixtures.runCleanup;
import static com.voice2sms.nativecompose.NcFixtures.selectConversation;
import static com.voice2sms.nativecompose.NcFixtures.thread;
import static com.voice2sms.nativecompose.NcFixtures.toastHas;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.voice2sms.nativecompose.NcFixtures.Device;
import com.voice2sms.nativecompose.NcFixtures.Drv;
import com.voice2sms.nativecompose.NcFixtures.S;
import com.voice2sms.nativecompose.NcFixtures.Screen;
import com.voice2sms.sendlater.voice.logic.UiNode;
import org.junit.Test;

/**
 * An SMS link with no text (a contact card's or Member Tools' SMS button) still opens in the Google Voice
 * app. GV 2026.12.13 drops an empty share, so a zero-width space ({@link ShareDriver#PLACEHOLDER}) is
 * shared instead: the drive checks for it like any body, clears it on our conversation, then ends DONE on
 * the composer (cursor and keyboard there). Anything else in the box is the user's and is left alone.
 */
public class ShareDriverEmptyBodyTest {

    private static final String PH = ShareDriver.PLACEHOLDER;

    private static Drv afterNext(String body) {
        Drv d = new Drv("req-empty", E164, body, ACCOUNT, 0);
        driveToNext(d, false);
        return d;
    }

    /** The placeholder screen gets a clear of the composer; the next look (box empty) is DONE on it. */
    private static S clearThenDone(Drv d, UiNode withPlaceholder, UiNode cleared) {
        S c = d.screen(withPlaceholder, GV, T_THREAD);
        assertEquals("the placeholder is cleared first (" + c + ")", "CLEAR_COMPOSER", c.action);
        assertEquals("cleared to empty", "", c.text);
        assertNotNull(c.node);
        assertTrue("the message box", c.node.editable && c.node.bounds[1] > 1500);
        assertEquals("CLEARING", d.state());
        S done = d.screen(cleared, GV, T_THREAD + 300);
        assertEquals("then DONE (" + done + ")", "DONE", done.action);
        return done;
    }

    // ------------------------------------------------------------------ ready

    @Test public void ourConversationShowingThePlaceholderIsClearedThenDone() {
        clearThenDone(afterNext(""), parse(thread(NAME, PH)), parse(thread(NAME, "")));
    }

    @Test public void nullAndWhitespaceBodiesCountAsEmpty() {
        clearThenDone(afterNext(null), parse(thread(NAME, PH)), parse(thread(NAME, "")));
        clearThenDone(afterNext("  \n\t "), parse(thread(NAME, PH)), parse(thread(NAME, "")));
    }

    @Test public void newMessageScreenShowingThePlaceholderIsClearedThenDone() {
        clearThenDone(afterNext(""), parse(newCompose(NAME, PH)), parse(newCompose(NAME, "")));
    }

    @Test public void newMessageScreenWaitsForTheChipAndThePlaceholder() {
        Drv d = afterNext("");
        assertNone("no recipient yet", d.screen(newComposeNoChip(PH), T_THREAD));
        assertNone("placeholder not in yet", d.screen(newCompose(NAME, ""), T_THREAD + 100));
        assertEquals("CLEAR_COMPOSER", d.screen(newCompose(NAME, PH), T_THREAD + 200).action);
    }

    @Test public void theUsersOwnDraftInOurConversationIsLeftAndDone() {
        S s = afterNext("").screen(parse(thread(NAME, "half-typed reply")), GV, T_THREAD);
        assertEquals("not ours: never cleared (" + s + ")", "DONE", s.action);
    }

    @Test public void anEmptyBoxOnTheFirstLookWaitsForThePlaceholder() {
        Drv d = afterNext("");
        assertNone("GV may not have put the share in yet", d.screen(parse(thread(NAME, "")), GV, T_THREAD));
        assertEquals("CLEAR_COMPOSER", d.screen(parse(thread(NAME, PH)), GV, T_THREAD + 300).action);
    }

    @Test public void aBoxThatStaysEmptyIsDoneAfterAShortWait() {
        Drv d = afterNext("");
        assertNone("first look", d.screen(parse(thread(NAME, "")), GV, T_THREAD));
        assertNone("still waiting", d.screen(parse(thread(NAME, "")), GV, T_THREAD + 500));
        assertEquals("DONE", d.screen(parse(thread(NAME, "")), GV, T_THREAD + 1000).action);
    }

    @Test public void aClearThatDidNotTakeIsRetriedOnceThenDone() {
        Drv d = afterNext("");
        assertEquals("CLEAR_COMPOSER", d.screen(parse(thread(NAME, PH)), GV, T_THREAD).action);
        S again = d.screen(parse(thread(NAME, PH)), GV, T_THREAD + 300);
        assertEquals("the box still holds it: clear once more (" + again + ")", "CLEAR_COMPOSER", again.action);
        assertEquals("DONE", d.screen(parse(thread(NAME, PH)), GV, T_THREAD + 600).action);
    }

    @Test public void aDifferentConversationAfterTheClearFallsBack() {
        Drv d = afterNext("");
        Device dev = new Device(Screen.foreign(LAUNCHER), Screen.gv(selectConversation()),
                Screen.gv(picked(NAME, true)), Screen.gv(thread(OTHER_NAME, ""), thread(OTHER_NAME, "")));
        assertEquals("CLEAR_COMPOSER", d.screen(parse(thread(NAME, PH)), GV, T_THREAD).action);
        S end = runCleanup(d, dev, d.screen(dev.top().root, GV, T_THREAD + 300), T_THREAD + 300);
        assertEquals("never DONE on another person (" + end + ")", "FALLBACK", end.action);
        assertEquals("WRONG_THREAD", end.reason);
    }

    @Test public void thePlaceholderAddedToADraftIsStrippedAndTheDraftKept() {
        Drv d = afterNext("");
        S c = d.screen(parse(thread(NAME, "see you soon" + PH)), GV, T_THREAD);
        assertEquals("CLEAR_COMPOSER", c.action);
        assertEquals("only the placeholder goes", "see you soon", c.text);
        assertEquals("DONE", d.screen(parse(thread(NAME, "see you soon")), GV, T_THREAD + 300).action);
    }

    // ------------------------------------------------------------------ cursor at the end

    @Test public void doneCarriesTheComposerForTheCursor() {
        UiNode cleared = parse(thread(NAME, ""));
        assertOnComposer(clearThenDone(afterNext(""), parse(thread(NAME, PH)), cleared), cleared);
        UiNode clearedNew = parse(newCompose(NAME, ""));
        assertOnComposer(clearThenDone(afterNext(""), parse(newCompose(NAME, PH)), clearedNew), clearedNew);
        UiNode withText = parse(thread(NAME, BODY));
        assertOnComposer(afterNext(BODY).screen(withText, GV, T_THREAD), withText);
        UiNode newWithText = parse(newCompose(NAME, BODY));
        assertOnComposer(afterNext(BODY).screen(newWithText, GV, T_THREAD), newWithText);
    }

    private static void assertOnComposer(S s, UiNode root) {
        assertEquals("DONE", s.action);
        assertNotNull("DONE names the composer (" + s + ")", s.node);
        assertTrue("the composer is an editable", s.node.editable);
        assertTrue("it is in this screen", containsIdentity(root, s.node));
        assertTrue("it is the message box, not the To field", s.node.bounds[1] > 1500);
    }

    // ------------------------------------------------------------------ fail safe

    @Test public void anotherContactsConversationFallsBack() {
        assertWrongThread(thread(OTHER_NAME, PH), thread(OTHER_NAME, ""));
        assertWrongThread(thread(OTHER_NAME, ""), thread(OTHER_NAME, ""));
    }

    @Test public void anotherContactsNewMessageFallsBack() {
        assertWrongThread(newCompose(OTHER_NAME, PH), newCompose(OTHER_NAME, ""));
    }

    private static void assertWrongThread(String shown, String cleared) {
        Drv d = afterNext("");
        Device dev = new Device(Screen.foreign(LAUNCHER), Screen.gv(selectConversation()),
                Screen.gv(picked(NAME, true)), Screen.gv(shown, cleared));
        S end = runCleanup(d, dev, d.screen(dev.top().root, GV, T_THREAD), T_THREAD);
        assertEquals("never DONE, never 'You took over' (" + end + ")", "FALLBACK", end.action);
        assertEquals("WRONG_THREAD", end.reason);
        assertFalse("there is no text of ours (" + end.toast + ")", toastHas(end, "your text"));
        assertFalse("no draft of ours (" + end.toast + ")", toastHas(end, "draft"));
    }

    @Test public void aTimeoutAfterNextNeverWarnsOfADraft() {
        Drv d = afterNext("");
        Device dev = new Device(Screen.foreign(LAUNCHER), Screen.gv(selectConversation()),
                Screen.gv(picked(NAME, true)), Screen.gv(newComposeNoChip(PH), newComposeNoChip("")));
        assertNone("no recipient", d.screen(dev.top().root, GV, T_THREAD));
        S end = runCleanup(d, dev, d.tick(T_THREAD + 4001), T_THREAD + 4001);
        assertEquals("FALLBACK", end.action);
        assertEquals("the placeholder is cleared out of GV", "CLEAR_COMPOSER", dev.actionNames().get(0));
        assertFalse("only an invisible character could remain (" + end.toast + ")", toastHas(end, "draft"));
    }

    @Test public void thePlaceholderIsAZeroWidthSpaceThatNormalizeKeeps() {
        assertEquals("\u200B", PH);
        assertEquals(PH, ShareDriver.normalize(PH));
    }
}
