package com.voice2sms.sendlater.voice.logic;

import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.actions;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.anchor;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.atNewest;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.bounds;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.boundsOfLine;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.children;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.draft;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.flag;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.indexOf;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.insertLine;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.level;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.load;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.match;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.matchFixture;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.nodeLines;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.parse;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.prop;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.removeSubtree;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.replaceLine;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.scaled;
import static com.voice2sms.sendlater.voice.logic.ComposeFixtures.subtreeEnd;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * AC21 (R46-R51, OD53-OD59): the pure-JVM {@code ComposeThreadMatcher} over synthetic fixtures of
 * the native GV Compose thread screen, plus mutation tests. HIGH only for a 1:1 thread (R47 (a)-(d)
 * as amended by OD54/OD55/OD58); anything else NONE (fail closed). Fixture format: see any file
 * under {@code src/test/resources/gv-compose/}. Pinned API: see {@link ComposeFixtures}.
 */
public class ComposeThreadMatcherTest {

    private static final int[] ROW = {0, 2050, 1080, 2200};
    private static final int[] SHARE_ROW = {0, 1240, 1080, 1420};

    // Needles that identify one node line in the HIGH fixtures.
    private static final String COMPOSER = "android.widget.EditText";
    private static final String SEND_CONTROL = "bounds=920,";
    private static final String BACK = "desc=Back";
    private static final String TITLE = "bounds=260,";
    private static final String CALL = "desc=Voice call";
    private static final String MORE = "desc=More options";
    private static final String AVATAR = "android.widget.ImageView | flags=visible | bounds=140,";
    private static final String LIST = "coll=";

    private static void assertHigh(String why, Object r, String title, String draft, int[] anchor, boolean atNewest) {
        assertEquals(why + ": level", "HIGH", level(r));
        assertEquals(why + ": title", title, title(r));
        assertEquals(why + ": draft", draft, draft(r));
        assertArrayEquals(why + ": anchor = composer row bounds", anchor, anchor(r));
        assertEquals(why + ": atNewest", atNewest, atNewest(r));
    }

    private static String title(Object r) {
        return ComposeFixtures.title(r);
    }

    private static String draft(Object r) {
        return ComposeFixtures.draft(r);
    }

    private static void assertNone(String why, Object r) {
        assertEquals(why, "NONE", level(r));
    }

    /** NONE, or HIGH with exactly the unmutated reading: never a different HIGH. */
    private static void assertNoneOrSame(String why, Object base, Object r) {
        if ("NONE".equals(level(r))) return;
        assertEquals(why + ": only HIGH or NONE", "HIGH", level(r));
        assertEquals(why + ": a HIGH must keep the title", title(base), title(r));
        assertEquals(why + ": a HIGH must keep the draft", draft(base), draft(r));
    }

    private static String sub(String dump, String needle, String from, String to) {
        List<String> lines = nodeLines(dump);
        int i = indexOf(lines, needle);
        String l = lines.get(i);
        assertTrue("fixture line has " + from, l.contains(from));
        return replaceLine(dump, i, l.replace(from, to));
    }

    // ================================================================== parseDump (OD59)

    private static final String SMALL = "# a comment line\n"
            + "android.widget.FrameLayout | bounds=0,0,100,200\n"
            + "\n"
            + "  android.widget.EditText | text= | actions=0x10,0x200000 | flags=visible,editable | bounds=1,2,3,4\n"
            + "  android.view.View | desc=Send message | actions=0x40,0x1000 | flags=visible,scrollable | bounds=5,6,7,8\n"
            + "    android.widget.TextView | text=SMS | flags=visible | bounds=9,10,11,12\n";

    @Test public void parseDumpReadsTheProbeLineFormat() {
        Object root = parse(SMALL);
        assertNotNull(root);
        assertEquals("android.widget.FrameLayout", prop(root, "className"));
        assertFalse("no flags -> not visible (the host is flagged not visible-to-user)", flag(root, "visible"));
        assertFalse(flag(root, "editable"));
        assertFalse("no 0x10 -> not clickable", flag(root, "clickable"));
        assertArrayEquals(new int[] {0, 0, 100, 200}, bounds(root));
        List<Object> kids = children(root);
        assertEquals("comments and blank lines are skipped; depth from indentation", 2, kids.size());

        Object edit = kids.get(0);
        assertEquals("android.widget.EditText", prop(edit, "className"));
        assertEquals("'text=' with nothing after it is the empty string", "", prop(edit, "text"));
        assertNull("absent desc is null", prop(edit, "contentDescription"));
        assertTrue(flag(edit, "editable"));
        assertTrue(flag(edit, "visible"));
        assertFalse(flag(edit, "scrollable"));
        assertTrue("OD59: clickable = has action 0x10", flag(edit, "clickable"));
        assertTrue("hex action ids", actions(edit).containsAll(Arrays.asList(0x10, 0x200000)));
        assertArrayEquals(new int[] {1, 2, 3, 4}, bounds(edit));
        assertTrue(children(edit).isEmpty());

        Object send = kids.get(1);
        assertEquals("Send message", prop(send, "contentDescription"));
        assertNull("absent text is null", prop(send, "text"));
        assertTrue(flag(send, "scrollable"));
        assertFalse("OD59: no 0x10 -> not clickable", flag(send, "clickable"));
        assertTrue(actions(send).containsAll(Arrays.asList(0x40, 0x1000)));
        List<Object> grand = children(send);
        assertEquals(1, grand.size());
        assertEquals("SMS", prop(grand.get(0), "text"));
        assertArrayEquals(new int[] {9, 10, 11, 12}, bounds(grand.get(0)));
    }

    @Test public void everyFixtureParses() {
        for (String name : ComposeFixtures.NAMES) {
            Object root = parse(load(name));
            assertNotNull(name, root);
            assertFalse(name + ": root has children", children(root).isEmpty());
        }
    }

    @Test public void uiNodeToStringPrintsNoTextOrDescription() {
        // OD56 / R51: class, flags and lengths only.
        Object leaf = parse("android.widget.TextView | text=ZqxSynthTitle | desc=ZqxSynthDesc | flags=visible"
                + " | bounds=0,0,10,10\n");
        String s = String.valueOf(leaf);
        assertFalse("UiNode.toString leaks text: " + s, s.contains("ZqxSynth"));
        assertTrue("UiNode.toString names the class: " + s, s.contains("TextView"));
        for (String name : ComposeFixtures.NAMES) {
            String dump = load(name);
            String all = String.valueOf(parse(dump));
            for (String v : ComposeFixtures.textValues(dump)) {
                if (v.length() < 4) continue;
                assertFalse(name + ": UiNode.toString leaks '" + v + "'", all.contains(v));
            }
        }
    }

    // ================================================================== fixtures (AC21)

    @Test public void oneToOneEmptyThreadIsHigh() {
        assertHigh("thread_empty", matchFixture("thread_empty"), "Sample Contact", "", ROW, true);
    }

    @Test public void oneToOneThreadWithDraftIsHigh() {
        assertHigh("thread_draft", matchFixture("thread_draft"), "Sample Contact", "Synthetic draft words", ROW, true);
    }

    @Test public void newRawNumberThreadWithEmptyNonScrollableListIsHigh() {
        // OD54: the list is found by collectionInfo (rowCount 0, not scrollable): no list scroll = at newest.
        assertHigh("new_thread_rawnumber", matchFixture("new_thread_rawnumber"), "(555) 010-0199", "", ROW, true);
    }

    @Test public void shareTaskThreadIsHigh() {
        // R50: same Compose subtree under the "Select conversation" pane.
        assertHigh("share_thread", matchFixture("share_thread"), "Sample Friend", "Shared synthetic link text",
                SHARE_ROW, true);
    }

    @Test public void groupThreadIsNone() {
        assertNone("group: two avatars, no call action", matchFixture("group_thread"));
    }

    @Test public void newMessageScreenIsNone() {
        assertNone("R50: the New message screen has no composer row", matchFixture("newmsg"));
    }

    @Test public void missingSendControlIsNone() {
        assertNone("thread_draft without send", match(removeSubtree(load("thread_draft"), SEND_CONTROL)));
        assertNone("thread_empty without send", match(removeSubtree(load("thread_empty"), SEND_CONTROL)));
    }

    @Test public void sendControlWithoutItsLabelIsNone() {
        assertNone("no 'Send...' description", match(removeSubtree(load("thread_draft"), "desc=Send message")));
        assertNone("no SMS text", match(removeSubtree(load("thread_empty"), "text=SMS")));
        assertNone("other label", match(sub(load("thread_draft"), "desc=Send message", "desc=Send message",
                "desc=Options")));
        assertNone("other text", match(sub(load("thread_empty"), "text=SMS", "text=SMS", "text=Schedule")));
    }

    @Test public void sendLabelVariantsAreHigh() {
        assertEquals("MMS text", "HIGH", level(match(sub(load("thread_empty"), "text=SMS", "text=SMS", "text=MMS"))));
        assertEquals("description starting 'Send'", "HIGH", level(match(sub(load("thread_draft"),
                "desc=Send message", "desc=Send message", "desc=Send SMS"))));
        // The label on the control node itself (its subtree includes it).
        String d = load("thread_draft");
        d = removeSubtree(d, "desc=Send message");
        d = sub(d, SEND_CONTROL, "actions=0x10,0x40", "desc=Send message | actions=0x10,0x40");
        assertEquals("label on the control itself", "HIGH", level(match(d)));
    }

    @Test public void sendControlLeftOfTheComposerIsNone() {
        String d = load("thread_draft");
        // Swap the send control (with its label) and the attach button.
        d = sub(d, SEND_CONTROL, "bounds=920,2070,1060,2180", "bounds=20,2070,140,2180");
        d = sub(d, "desc=Send message", "bounds=950,2100,1030,2150", "bounds=50,2100,110,2150");
        d = sub(d, "desc=Attach", "bounds=20,2070,140,2180", "bounds=920,2070,1060,2180");
        assertNone("R47(b): the send control must be right of the composer", match(d));
    }

    @Test public void twoEditablesAreNone() {
        String d = load("thread_draft");
        int i = indexOf(nodeLines(d), COMPOSER);
        d = insertLine(d, i + 1, "      android.widget.EditText | text= | actions=0x1,0x10,0x200000"
                + " | flags=visible,editable | bounds=160,1960,900,2040");
        assertNone("R47(a): exactly one editable", match(d));
    }

    @Test public void composerWithoutSetTextOrNotEditableIsNone() {
        assertNone("no ACTION_SET_TEXT", match(sub(load("thread_draft"), COMPOSER, ",0x200000", "")));
        assertNone("not editable", match(sub(load("thread_draft"), COMPOSER, "flags=visible,editable",
                "flags=visible")));
    }

    @Test public void composerOrTitleNotVisibleToUserIsNone() {
        // OD58: image viewer, overflow menu, details screen, attach sheet over the thread.
        assertNone("composer hidden", match(sub(load("thread_draft"), COMPOSER, "flags=visible,editable",
                "flags=editable")));
        assertNone("title hidden", match(sub(load("thread_draft"), TITLE, "flags=visible", "flags=")));
    }

    @Test public void titleMustBeOneNonEmptyTextView() {
        assertNone("empty title", match(sub(load("thread_draft"), TITLE, "text=Sample Contact", "text=")));
        String d = load("thread_draft");
        int i = indexOf(nodeLines(d), TITLE);
        d = insertLine(d, i + 1, "      android.widget.TextView | text=Mobile | flags=visible | bounds=260,200,700,240");
        assertNone("two title texts", match(d));
    }

    @Test public void callActionRules() {
        // OD55: two action nodes right of the title, the first one's label contains "call".
        assertEquals("case-insensitive", "HIGH", level(match(sub(load("thread_draft"), CALL, "desc=Voice call",
                "desc=VOICE CALL"))));
        assertEquals("just 'Call'", "HIGH", level(match(sub(load("thread_draft"), CALL, "desc=Voice call",
                "desc=Call"))));
        assertNone("first action is not a call", match(sub(load("thread_draft"), CALL, "desc=Voice call",
                "desc=Video chat")));
        String swapped = sub(load("thread_draft"), CALL, "desc=Voice call", "desc=Zzz options");
        swapped = sub(swapped, MORE, "desc=More options", "desc=Voice call");
        swapped = sub(swapped, "desc=Zzz options", "desc=Zzz options", "desc=More options");
        assertNone("call is second, not first", match(swapped));
        assertNone("only one action (short code / number without call, OD55)",
                match(removeSubtree(load("thread_draft"), CALL)));
    }

    @Test public void twoAvatarsInTheTopBarAreNone() {
        String d = load("thread_draft");
        int i = indexOf(nodeLines(d), AVATAR);
        d = insertLine(d, i + 1, "      android.widget.ImageView | flags=visible | bounds=170,140,250,220");
        assertNone("OD55: fewer than two avatar images", match(d));
    }

    @Test public void groupWithOneAvatarRemovedIsStillNone() {
        String g = load("group_thread");
        assertNone("first avatar removed", match(removeSubtree(g, "bounds=140,110,220,190")));
        assertNone("second avatar removed", match(removeSubtree(g, "bounds=170,140,250,220")));
        assertNone("both removed", match(removeSubtree(removeSubtree(g, "bounds=140,110,220,190"),
                "bounds=170,140,250,220")));
    }

    @Test public void atNewestFollowsTheCollectionsScrollForward() {
        String d = sub(load("thread_draft"), LIST, "actions=0x2000,0x40", "actions=0x1000,0x2000,0x40");
        assertHigh("list can still scroll forward", match(d), "Sample Contact", "Synthetic draft words", ROW, false);
        String notScrollable = sub(d, LIST, "flags=visible,scrollable", "flags=visible");
        assertHigh("list found by collectionInfo, not isScrollable (OD54)", match(notScrollable), "Sample Contact",
                "Synthetic draft words", ROW, false);
        assertHigh("no list at all", match(removeSubtree(load("thread_draft"), LIST)), "Sample Contact",
                "Synthetic draft words", ROW, true);
    }

    @Test public void bubbleContentIsNeverConsulted() {
        Object base = matchFixture("thread_draft");
        String d = load("thread_draft");
        d = sub(d, "text=Synthetic bubble one", "text=Synthetic bubble one", "text=SMS");
        d = sub(d, "text=Synthetic bubble two", "text=Synthetic bubble two", "text=Voice call");
        d = sub(d, "text=Synthetic bubble three", "text=Synthetic bubble three", "text=Send message");
        int i = indexOf(nodeLines(d), "text=SMS");
        d = insertLine(d, i + 1, "        android.widget.ImageView | desc=Voice call | actions=0x10 | flags=visible"
                + " | bounds=60,330,120,390");
        Object r = match(d);
        assertHigh("decoys inside the bubble collection change nothing", r, title(base), draft(base), anchor(base),
                atNewest(base));
        List<String> lines = nodeLines(load("thread_draft"));
        int list = indexOf(lines, LIST);
        String empty = load("thread_draft");
        while (subtreeEnd(nodeLines(empty), list) > list + 1) empty = removeSubtree(empty, list + 1);
        assertHigh("no bubbles at all", match(empty), title(base), draft(base), anchor(base), atNewest(base));
    }

    // ================================================================== mutations (AC21)

    @Test public void removingAnyRequiredPartIsNone() {
        String[] required = {COMPOSER, SEND_CONTROL, BACK, TITLE, CALL, MORE};
        for (String name : ComposeFixtures.HIGH_NAMES) {
            String dump = load(name);
            for (String need : required) {
                assertNone(name + " without " + need, match(removeSubtree(dump, need)));
            }
        }
    }

    @Test public void removingAnySingleNodeNeverGivesADifferentHigh() {
        for (String name : ComposeFixtures.HIGH_NAMES) {
            String dump = load(name);
            Object base = match(dump);
            List<String> lines = nodeLines(dump);
            for (int i = 1; i < lines.size(); i++) {
                Object r = match(removeSubtree(dump, i));
                assertNoneOrSame(name + " minus line " + i + " [" + lines.get(i).trim() + "]", base, r);
                List<String> gone = lines.subList(i, subtreeEnd(lines, i));
                for (String g : gone) {
                    for (String need : new String[] {COMPOSER, SEND_CONTROL, BACK, TITLE, CALL, MORE}) {
                        if (g.contains(need)) {
                            assertNone(name + " minus line " + i + " (removes " + need + ")", r);
                        }
                    }
                }
            }
        }
    }

    @Test public void randomMissingChildrenNeverGiveADifferentHigh() {
        for (String name : ComposeFixtures.NAMES) {
            String dump = load(name);
            Object base = match(dump);
            for (int seed = 1; seed <= 60; seed++) {
                Random rnd = new Random(seed * 31L + name.hashCode());
                String d = dump;
                int cuts = 2 + rnd.nextInt(3);
                for (int k = 0; k < cuts; k++) {
                    int n = nodeLines(d).size();
                    if (n <= 1) break;
                    d = removeSubtree(d, 1 + rnd.nextInt(n - 1));
                }
                Object r = match(d);
                if ("NONE".equals(level(base))) {
                    assertNone(name + " seed " + seed + ": a NONE screen never becomes HIGH by losing nodes", r);
                } else {
                    assertNoneOrSame(name + " seed " + seed, base, r);
                }
            }
        }
    }

    @Test public void mirroredXNeverGivesADifferentHigh() {
        for (String name : ComposeFixtures.NAMES) {
            String dump = load(name);
            Object base = match(dump);
            Object r = match(ComposeFixtures.mirrorX(dump));
            if ("NONE".equals(level(base))) {
                assertNone(name + " mirrored (RTL) stays NONE", r);
                continue;
            }
            assertNoneOrSame(name + " mirrored (RTL)", base, r);
            if ("HIGH".equals(level(r))) {
                int[] a = anchor(base);
                assertArrayEquals(name + " mirrored anchor", new int[] {ComposeFixtures.WIDTH - a[2], a[1],
                        ComposeFixtures.WIDTH - a[0], a[3]}, anchor(r));
            }
        }
    }

    @Test public void scaledBoundsKeepTheReading() {
        for (double f : new double[] {0.5, 0.75, 1.5, 2.0}) {
            for (String name : ComposeFixtures.NAMES) {
                String dump = load(name);
                Object base = match(dump);
                Object r = match(ComposeFixtures.scale(dump, f));
                assertEquals(name + " scaled x" + f + ": same level", level(base), level(r));
                if (!"HIGH".equals(level(base))) continue;
                int[] a = anchor(base);
                assertHigh(name + " scaled x" + f, r, title(base), draft(base), new int[] {scaled(a[0], f),
                        scaled(a[1], f), scaled(a[2], f), scaled(a[3], f)}, atNewest(base));
            }
        }
    }

    @Test public void anchorIsTheComposerRowNotTheField() {
        String d = load("thread_draft");
        assertArrayEquals(ROW, boundsOfLine(d, "bounds=0,2050,1080,2200"));
        assertFalse("anchor is the row, not the EditText",
                Arrays.equals(boundsOfLine(d, COMPOSER), anchor(match(d))));
    }
}
