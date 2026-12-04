package com.voice2sms.sendlater.voice.logic;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Implementer's tests: the probe's real nesting (wrapper nodes around the back / call / more
 * controls, the avatar inside a holder, the composer inside a sub-row with the send control as the
 * sub-row's sibling) matches like the flat fixtures. Synthetic text only.
 */
public class ComposeMatcherRealShapeTest {

    private static String topBar(String avatars, String actions) {
        return "    android.view.View | flags=visible | bounds=0,75,1080,258\n"
                + "      android.view.View | flags=visible | bounds=34,98,169,233\n"
                + "        android.view.View | actions=0x1,0x10,0x40 | flags=visible | bounds=34,98,169,233\n"
                + "          android.view.View | desc=Go back | flags=visible | bounds=68,132,136,200\n"
                + "          android.widget.Button | flags=visible | bounds=45,109,158,222\n"
                + "      androidx.compose.ui.viewinterop.AndroidViewHolder | bounds=192,109,305,222\n"
                + "        android.view.ViewGroup | bounds=192,109,305,222\n"
                + avatars
                + "      android.widget.TextView | text=Sample Contact | flags=visible | bounds=339,130,776,201\n"
                + actions;
    }

    private static final String ONE_AVATAR =
            "          android.widget.ImageView | flags=visible | bounds=192,109,305,222\n";
    private static final String TWO_AVATARS = ONE_AVATAR
            + "          android.widget.ImageView | flags=visible | bounds=220,140,305,222\n";
    private static final String CALL_AND_MORE =
            "      android.view.View | flags=visible | bounds=776,98,911,233\n"
            + "        android.view.View | actions=0x1,0x10,0x40 | flags=visible | bounds=776,98,911,233\n"
            + "          android.view.View | desc=Voice call | flags=visible | bounds=810,132,878,200\n"
            + "      android.view.View | flags=visible | bounds=911,98,1046,233\n"
            + "        android.view.View | actions=0x1,0x10,0x40 | flags=visible | bounds=911,98,1046,233\n"
            + "          android.view.View | desc=More options | flags=visible | bounds=945,132,1013,200\n";
    private static final String MORE_ONLY =
            "      android.view.View | flags=visible | bounds=911,98,1046,233\n"
            + "        android.view.View | actions=0x1,0x10,0x40 | flags=visible | bounds=911,98,1046,233\n"
            + "          android.view.View | desc=More options | flags=visible | bounds=945,132,1013,200\n";

    private static String screen(String bar) {
        return "android.widget.FrameLayout | bounds=0,75,1080,1453\n"
                + "  android.view.View | flags=visible | bounds=0,75,1080,1453\n"
                + "    android.view.View | coll=4,1 | actions=0x2000,0x40 | flags=visible,scrollable | bounds=0,258,1080,1271\n"
                + "      android.view.View | actions=0x10 | flags=visible | bounds=23,522,586,1085\n"
                + "        android.widget.TextView | text=Synthetic bubble one | flags=visible | bounds=40,540,560,600\n"
                + bar
                + "    android.view.View | flags=visible | bounds=0,1271,1080,1453\n"
                + "      android.view.View | flags=visible | bounds=45,1294,1035,1430\n"
                + "        android.view.View | flags=visible | bounds=45,1294,866,1430\n"
                + "          android.widget.ImageView | desc=Add image | actions=0x10 | flags=visible | bounds=57,1295,192,1430\n"
                + "          android.widget.EditText | text=Synthetic draft words | actions=0x10,0x200000 | flags=visible,editable | bounds=192,1295,719,1430\n"
                + "          android.widget.ImageView | desc=Emoji | actions=0x10 | flags=visible | bounds=720,1295,855,1430\n"
                + "        android.view.View | actions=0x1,0x10,0x40 | flags=visible | bounds=900,1295,1035,1430\n"
                + "          android.view.View | desc=Send message | flags=visible | bounds=940,1322,996,1378\n"
                + "          android.widget.TextView | text=SMS | flags=visible | bounds=947,1372,990,1398\n";
    }

    private static ComposeThreadMatcher.Result match(String dump) {
        return ComposeThreadMatcher.match(UiNode.parseDump(dump));
    }

    @Test public void probeShapedOneToOneIsHigh() {
        ComposeThreadMatcher.Result r = match(screen(topBar(ONE_AVATAR, CALL_AND_MORE)));
        assertEquals(ComposeThreadMatcher.Level.HIGH, r.level);
        assertEquals("Sample Contact", r.title);
        assertEquals("Synthetic draft words", r.draft);
        assertArrayEquals("anchor = the row holding the sub-row and the send control",
                new int[] {45, 1294, 1035, 1430}, r.anchor);
        assertTrue(r.atNewest);
    }

    @Test public void probeShapedGroupIsNone() {
        assertEquals(ComposeThreadMatcher.Reason.AVATARS,
                match(screen(topBar(TWO_AVATARS, MORE_ONLY))).reason);
        assertEquals(ComposeThreadMatcher.Level.NONE, match(screen(topBar(ONE_AVATAR, MORE_ONLY))).level);
        assertEquals(ComposeThreadMatcher.Level.NONE, match(screen(topBar(TWO_AVATARS, CALL_AND_MORE))).level);
    }

    @Test public void resultToStringCarriesNoContent() {
        String s = String.valueOf(match(screen(topBar(ONE_AVATAR, CALL_AND_MORE))));
        assertTrue(s, !s.contains("Sample") && !s.contains("Synthetic"));
    }
}
