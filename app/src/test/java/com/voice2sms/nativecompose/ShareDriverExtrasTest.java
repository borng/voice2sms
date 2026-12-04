package com.voice2sms.nativecompose;

import static com.voice2sms.nativecompose.NcFixtures.BODY;
import static com.voice2sms.nativecompose.NcFixtures.GV;
import static com.voice2sms.nativecompose.NcFixtures.LAUNCHER;
import static com.voice2sms.nativecompose.NcFixtures.NAME;
import static com.voice2sms.nativecompose.NcFixtures.OTHER_NAME;
import static com.voice2sms.nativecompose.NcFixtures.T_THREAD;
import static com.voice2sms.nativecompose.NcFixtures.parse;
import static com.voice2sms.nativecompose.NcFixtures.thread;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.voice2sms.sendlater.voice.logic.UiNode;

import org.junit.Test;

/** Implementer tests for the surface beyond the pinned contract (DriverBreaker.nextCount, abort, parser edges). */
public class ShareDriverExtrasTest {

    private static final long V = 4051257L;

    @Test public void breakerCounterCountsOnlyConsecutiveLayoutFallbacksPerVersion() {
        assertEquals(1, DriverBreaker.nextCount(0, V, V, true));
        assertEquals(3, DriverBreaker.nextCount(2, V, V, true));
        assertEquals("another outcome breaks the run", 0, DriverBreaker.nextCount(2, V, V, false));
        assertEquals("a new version starts over", 1, DriverBreaker.nextCount(5, V, V + 1, true));
        int c = 0;
        for (int i = 0; i < 3; i++) c = DriverBreaker.nextCount(c, V, V, true);
        assertTrue(DriverBreaker.tripped(c, V, V));
    }

    @Test public void adapterAbortEntersCleanupAndFallsBackWithItsReason() {
        ShareDriver d = new ShareDriver("r", NcFixtures.E164, BODY, NcFixtures.ACCOUNT, 0);
        assertEquals(ShareDriver.Action.NONE, d.abort(ShareDriver.Reason.LOCKED, 100).action);
        assertEquals(ShareDriver.State.CLEANUP, d.state());
        ShareDriver.Step s = d.onScreen(NcFixtures.foreignRoot(), LAUNCHER, 200);
        assertEquals(ShareDriver.Action.FALLBACK, s.action);
        assertEquals(ShareDriver.Reason.LOCKED, s.reason);
        assertEquals(ShareDriver.State.DEAD, d.state());
        assertEquals(ShareDriver.Action.NONE, d.abort(ShareDriver.Reason.LOCKED, 300).action);
    }

    @Test public void foreignClickAfterAProvenClearStillFallsBackSoTheTextIsNotLost() {
        NcFixtures.Drv d = NcFixtures.Drv.standard(0);
        NcFixtures.driveToNext(d, false);
        NcFixtures.S clear = d.screen(parse(thread(OTHER_NAME, BODY)), GV, T_THREAD);
        assertEquals("CLEAR_COMPOSER", clear.action);
        NcFixtures.S back = d.screen(parse(thread(OTHER_NAME, "")), GV, T_THREAD + 100);
        assertEquals("BACK", back.action);
        NcFixtures.S s = d.click(T_THREAD + 200);
        assertEquals("FALLBACK", s.action);
        assertEquals("WRONG_THREAD", s.reason);
    }

    @Test public void cleanupThatStallsFallsBackAfterFourSeconds() {
        NcFixtures.Drv d = NcFixtures.Drv.standard(0);
        NcFixtures.driveToNext(d, false);
        assertEquals("CLEAR_COMPOSER", d.screen(parse(thread(OTHER_NAME, BODY)), GV, T_THREAD).action);
        NcFixtures.assertNone("cleanup waits for the read-back", d.tick(T_THREAD + 4000));
        NcFixtures.S s = d.tick(T_THREAD + 4001);
        assertEquals("FALLBACK", s.action);
        assertTrue("unproven clear: draft may remain", NcFixtures.toastHas(s, "draft"));
    }

    @Test public void probeParserKeepsLineBreaksAndActionLabels() {
        String dump = NcFixtures.thread(NAME, "a\nb \"quoted\" c");
        UiNode root = parse(dump);
        UiNode composer = NcFixtures.findFirst(root, new NcFixtures.Pred() {
            @Override public boolean test(UiNode n) {
                return n.editable;
            }
        });
        assertNotNull(composer);
        assertEquals("a\nb \"quoted\" c", composer.text);
        // acts entries with labels (20:"…"(12)) still yield their ids.
        UiNode call = NcFixtures.byBounds(root, new int[] {776, 98, 911, 233});
        assertTrue(call.children.get(0).hasClickAction);
        assertTrue(call.children.get(0).hasAction(0x20));
    }

    @Test public void probeParserWithoutAnActiveWindowReturnsNull() {
        String dump = NcFixtures.load("share_select_conversation").replace("active=true", "active=false");
        assertNull(UiNode.parseProbeDump(dump));
        assertNull(UiNode.parseProbeDump(null));
    }

    @Test public void legacyConstructorLeavesTheNewFieldsEmpty() {
        UiNode n = new UiNode("X", null, null, false, true, false, true, new int[] {0x10}, null, -1, null);
        assertNull(n.viewId);
        assertNull(n.paneTitle);
        assertFalse(n.focused);
        assertTrue(n.hasClickAction);
    }
}
