package com.voice2sms.nativecompose;

import static com.voice2sms.nativecompose.NcFixtures.byBounds;
import static com.voice2sms.nativecompose.NcFixtures.byText;
import static com.voice2sms.nativecompose.NcFixtures.byViewIdSuffix;
import static com.voice2sms.nativecompose.NcFixtures.findAll;
import static com.voice2sms.nativecompose.NcFixtures.findFirst;
import static com.voice2sms.nativecompose.NcFixtures.focused;
import static com.voice2sms.nativecompose.NcFixtures.hasClickAction;
import static com.voice2sms.nativecompose.NcFixtures.paneTitle;
import static com.voice2sms.nativecompose.NcFixtures.parse;
import static com.voice2sms.nativecompose.NcFixtures.parseFixture;
import static com.voice2sms.nativecompose.NcFixtures.thread;
import static com.voice2sms.nativecompose.NcFixtures.viewId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.voice2sms.sendlater.voice.logic.ComposeThreadMatcher;
import com.voice2sms.sendlater.voice.logic.UiNode;

import org.junit.Test;

import java.util.List;

/**
 * AC3 (R3, OD81): {@code UiNode.parseProbeDump} reads the raw probe format of
 * {@code src/test/resources/nativecompose/probe/README.md} into UiNode with the additive fields
 * viewId, paneTitle, focused and hasClickAction (true iff the action list holds 0x10). The root is
 * the active window's tree; other windows are ignored. The Phase 1 matcher must still classify the
 * parsed thread dumps HIGH (THREAD = ComposeThreadMatcher HIGH).
 */
public class UiNodeProbeDumpTest {

    private static final NcFixtures.Pred EDITABLE = new NcFixtures.Pred() {
        @Override public boolean test(UiNode n) {
            return n.editable;
        }
    };

    @Test public void rootIsTheActiveWindowTreeWithItsPaneTitle() {
        UiNode root = parseFixture("share_newmsg_settext");
        assertEquals("android.widget.FrameLayout", root.className);
        assertEquals("root pane title", "Select conversation", paneTitle(root));
        assertEquals("root bounds", "[0, 0, 1080, 2316]", java.util.Arrays.toString(root.bounds));
        // The tree holds the New message screen, not the other windows' headers.
        assertNotNull(byText(root, "New message"));
        assertEquals("two depth-1 children (content + navigation bar background)", 2, root.children.size());
    }

    @Test public void viewIdIsReadFullAndSuffixMatchable() {
        UiNode root = parseFixture("share_select_conversation");
        UiNode pos = byViewIdSuffix(root, ":id/positive_button");
        assertNotNull("positive_button found by suffix", pos);
        assertEquals("com.google.android.apps.googlevoice:id/positive_button", viewId(pos));
        assertEquals("New conversation", pos.text);
        assertTrue("positive_button offers ACTION_CLICK", hasClickAction(pos));
        assertNull("id=null reads as null", viewId(root));
    }

    @Test public void multiLineAndQuotedValuesDoNotBreakTheTree() {
        UiNode root = parseFixture("share_select_conversation");
        UiNode footer = byViewIdSuffix(root, ":id/footer");
        assertNotNull("footer after the multi-line list rows", footer);
        assertEquals("footer children: divider + positive_button", 2, footer.children.size());
        assertTrue(viewId(footer.children.get(1)).endsWith(":id/positive_button"));
        UiNode list = findFirst(root, new NcFixtures.Pred() {
            @Override public boolean test(UiNode n) {
                return n.collectionRows == 100;
            }
        });
        assertNotNull("conversation list (coll=100)", list);
        assertEquals("ten list rows", 10, list.children.size());
        // A value with a line break stays one node's text.
        boolean multi = false;
        for (UiNode n : findAll(root, new NcFixtures.Pred() {
            @Override public boolean test(UiNode n) {
                return n.text != null && n.text.contains("\n");
            }
        })) {
            multi = true;
            assertTrue(n.isClass("TextView"));
        }
        assertTrue("a multi-line text value is kept inside one node", multi);
        // A value with inner quotes keeps them: text="You:  to "<w7>""(20).
        assertNotNull("inner quotes preserved", byText(root, "You:  to \"<w7>\""));
    }

    @Test public void focusedEditableToFieldAndPaneTitles() {
        UiNode root = parseFixture("share_newmsg_settext");
        List<UiNode> editables = findAll(root, EDITABLE);
        assertEquals("one editable (To)", 1, editables.size());
        UiNode to = editables.get(0);
        assertTrue("To is focused", focused(to));
        assertEquals("9999999999", to.text);
        assertTrue(to.hasAction(UiNode.ACTION_SET_TEXT));
        assertFalse("New message title is not focused", focused(byText(root, "New message")));

        UiNode chooser = parseFixture("share_account_chooser");
        assertNull("chooser root has no pane title", paneTitle(chooser));
        UiNode pane = findFirst(chooser, new NcFixtures.Pred() {
            @Override public boolean test(UiNode n) {
                return "Choose account".equals(paneTitle(n));
            }
        });
        assertNotNull("inner pane title read", pane);
        List<UiNode> subtitles = findAll(chooser, new NcFixtures.Pred() {
            @Override public boolean test(UiNode n) {
                String v = viewId(n);
                return v != null && v.endsWith(":id/account_view_subtitle");
            }
        });
        assertEquals("three account subtitle rows", 3, subtitles.size());
        UiNode accounts = byViewIdSuffix(chooser, ":id/accounts");
        assertEquals("coll=4 read as collectionRows", 4, accounts.collectionRows);
    }

    @Test public void hasClickActionIsTheActionListNotTheClickFlag() {
        int[] next = NcFixtures.NEXT_BOUNDS;
        UiNode before = byBounds(parseFixture("share_newmsg_settext"), next);
        UiNode after = byBounds(parseFixture("share_newmsg_picked"), next);
        assertNotNull(before);
        assertNotNull(after);
        assertEquals("Next text child", "Next", before.children.get(0).text);
        assertFalse("Next parent is CLICK-flagged but disabled before the pick (no 0x10)", hasClickAction(before));
        assertTrue("Next parent offers ACTION_CLICK after the pick", hasClickAction(after));
        assertTrue("action ids are hex", after.hasAction(0x10));
    }

    @Test public void invisibleFlagClearsVisible() {
        UiNode root = parseFixture("share_newmsg_settext");
        UiNode banner = byViewIdSuffix(root, ":id/top_banner_holder");
        assertFalse("INVISIBLE node", banner.visible);
        assertTrue("ordinary node", byText(root, "New message").visible);
    }

    @Test public void parsedShareThreadIsHighForThePhase1Matcher() {
        ComposeThreadMatcher.Result r = ComposeThreadMatcher.match(parse(thread("Alex Doe", "Hello there")));
        assertTrue("share thread HIGH: " + r, r.isHigh());
        assertEquals("Alex Doe", r.title);
        assertEquals("Hello there", r.draft);
        ComposeThreadMatcher.Result raw = ComposeThreadMatcher.match(parseFixture("launcher_new_thread_rawnumber"));
        assertTrue("raw-number thread HIGH: " + raw, raw.isHigh());
        assertFalse("New message is not a thread",
                ComposeThreadMatcher.match(parseFixture("share_newmsg_settext")).isHigh());
    }
}
