package com.voice2sms.nativecompose;

import static com.voice2sms.nativecompose.NcFixtures.ACCOUNT;
import static com.voice2sms.nativecompose.NcFixtures.BODY;
import static com.voice2sms.nativecompose.NcFixtures.DISPLAY;
import static com.voice2sms.nativecompose.NcFixtures.E164;
import static com.voice2sms.nativecompose.NcFixtures.GV;
import static com.voice2sms.nativecompose.NcFixtures.NAME;
import static com.voice2sms.nativecompose.NcFixtures.NATIONAL;
import static com.voice2sms.nativecompose.NcFixtures.accountChooserWithMatch;
import static com.voice2sms.nativecompose.NcFixtures.newMessageNoRows;
import static com.voice2sms.nativecompose.NcFixtures.newMessageWithRow;
import static com.voice2sms.nativecompose.NcFixtures.parse;
import static com.voice2sms.nativecompose.NcFixtures.parseFixture;
import static com.voice2sms.nativecompose.NcFixtures.picked;
import static com.voice2sms.nativecompose.NcFixtures.selectConversation;
import static com.voice2sms.nativecompose.NcFixtures.thread;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.voice2sms.sendlater.voice.logic.UiNode;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * nc-driver-android (R3, OD81): the adapter's snapshot policy over the committed probe fixtures. The
 * helper {@link #adapterView} mirrors {@code NativeComposeDriver.Walk}: a shallow pass with every
 * collection as a leaf, then a full pass only when {@link SnapshotRules#descendCollections} allows it,
 * never descending into a collection under the thread host. The pure {@link ShareDriver} must still
 * complete the happy path on those snapshots.
 */
public class SnapshotRulesTest {

    /** Copy of {@code full} as the adapter would read it. */
    static UiNode view(UiNode n, boolean descend, boolean underHost) {
        boolean host = underHost || SnapshotRules.isThreadHost(n.viewId);
        boolean coll = n.isCollection();
        List<UiNode> kids = new ArrayList<>();
        if (!coll || (descend && !host)) {
            for (UiNode c : n.children) kids.add(view(c, descend, host));
        }
        return new UiNode(n.className, coll ? null : n.text, coll ? null : n.contentDescription, n.editable,
                n.clickable, n.scrollable, n.visible, n.actions, n.bounds, n.collectionRows, kids, n.viewId,
                n.paneTitle, n.focused);
    }

    static UiNode adapterView(UiNode full) {
        UiNode shallow = view(full, false, false);
        return SnapshotRules.descendCollections(shallow) ? view(full, true, false) : shallow;
    }

    private static boolean descends(String fixture) {
        return SnapshotRules.descendCollections(view(parseFixture(fixture), false, false));
    }

    /** Count of nodes below collection nodes in {@code n}. */
    private static int insideCollections(UiNode n, boolean inside) {
        int k = inside ? 1 : 0;
        for (UiNode c : n.children) k += insideCollections(c, inside || n.isCollection());
        return k;
    }

    @Test public void listsAreReadOnlyOnTheAccountChooserAndNewMessage() {
        assertTrue("account chooser", descends("share_account_chooser"));
        assertTrue("New message after SET_TEXT", descends("share_newmsg_settext"));
        assertTrue("New message after the pick", descends("share_newmsg_picked"));
        assertTrue("launcher-route New message", descends("launcher_newmsg"));
        assertTrue("unknown number New message", descends("launcher_newmsg_unknown"));
    }

    @Test public void selectConversationListIsNeverReadBecauseOfPositiveButton() {
        assertFalse(descends("share_select_conversation"));
        UiNode v = adapterView(parseFixture("share_select_conversation"));
        assertEquals("no node under the conversation list", 0, insideCollections(v, false));
    }

    @Test public void threadBubbleListIsNeverRead() {
        for (String f : new String[] {"share_thread_after_next", "share_share_into_thread", "launcher_share_thread",
                "launcher_new_thread_rawnumber"}) {
            assertFalse(f, descends(f));
            assertEquals(f + ": nothing under the bubble list", 0, insideCollections(adapterView(parseFixture(f)), false));
        }
    }

    @Test public void threadHostListsStayLeavesEvenWhenDescentIsAllowed() {
        UiNode host = new UiNode("android.widget.FrameLayout", null, null, false, false, false, true, new int[0],
                new int[] {0, 0, 10, 10}, -1, java.util.Collections.singletonList(
                        new UiNode("android.view.View", null, null, false, false, true, true, new int[0],
                                new int[] {0, 0, 10, 10}, 1, java.util.Collections.singletonList(
                                        new UiNode("android.widget.TextView", "row", null, false, false, false, true,
                                                new int[0], new int[] {0, 0, 1, 1}, -1, null)),
                                null, null, false)),
                "com.google.android.apps.googlevoice:id/voice_thread_host_container", null, false);
        assertEquals(0, insideCollections(view(host, true, false), false));
        assertTrue(SnapshotRules.isThreadHost("voice_thread_host_container"));
        assertFalse(SnapshotRules.isThreadHost("com.example:id/voice_thread_host_container_x"));
        assertFalse(SnapshotRules.isThreadHost(null));
    }

    @Test public void nullSnapshotNeverDescends() {
        assertFalse(SnapshotRules.descendCollections(null));
    }

    @Test public void driverCompletesTheHappyPathOnAdapterSnapshots() {
        ShareDriver d = new ShareDriver("req-snap", E164, BODY, ACCOUNT, 0);
        ShareDriver.Step s = d.onScreen(adapterView(parse(accountChooserWithMatch())), GV, 100);
        assertEquals(ShareDriver.Action.CLICK, s.action);
        assertEquals(ShareDriver.Target.ACCOUNT_ROW, s.target);
        s = d.onScreen(adapterView(parse(selectConversation())), GV, 600);
        assertEquals(ShareDriver.Target.NEW_CONVERSATION, s.target);
        s = d.onScreen(adapterView(parse(newMessageNoRows(""))), GV, 1100);
        assertEquals(ShareDriver.Action.SET_TEXT_TO, s.action);
        s = d.onScreen(adapterView(parse(newMessageWithRow(NATIONAL, NAME, DISPLAY))), GV, 1600);
        assertEquals(ShareDriver.Target.SUGGESTION_ROW, s.target);
        s = d.onScreen(adapterView(parse(picked(NAME, true))), GV, 2100);
        assertEquals(ShareDriver.Target.NEXT, s.target);
        s = d.onScreen(adapterView(parse(thread(NAME, BODY))), GV, 2600);
        assertEquals("DONE on the thread snapshot (" + s + ")", ShareDriver.Action.DONE, s.action);
    }
}
