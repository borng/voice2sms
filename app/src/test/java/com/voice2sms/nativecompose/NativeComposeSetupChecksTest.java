package com.voice2sms.nativecompose;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.voice2sms.sendlater.ui.SetupChecks;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * nc-prefs-setting (R1, OD50, F13): accessibility is a required SetupChecks item in the Default
 * SMS group only while "Open SMS links in" is set to Google Voice; the D59 "!" rule for the
 * choice itself (unset, or native with no account).
 */
public class NativeComposeSetupChecksTest {

    private static SetupChecks.Probes probes(SetupChecks.Item... failing) {
        final Set<SetupChecks.Item> bad = failing.length == 0
                ? EnumSet.noneOf(SetupChecks.Item.class) : EnumSet.copyOf(Arrays.asList(failing));
        return new SetupChecks.Probes() {
            @Override public boolean sendLaterEnabled() { return true; }
            @Override public int sdkInt() { return 34; }
            @Override public boolean isOk(SetupChecks.Item item) { return !bad.contains(item); }
        };
    }

    private static List<SetupChecks.Item> list(SetupChecks.Item... items) {
        return new ArrayList<>(Arrays.asList(items));
    }

    @Test public void accessibilityOffFlagsDefaultSmsOnlyWhileNativeIsChosen() {
        SetupChecks.Probes p = probes(SetupChecks.Item.ACCESSIBILITY);
        assertEquals(Collections.emptyList(),
                SetupChecks.missing(p, SetupChecks.GROUP_DEFAULT_SMS, false));
        assertEquals(list(SetupChecks.Item.ACCESSIBILITY),
                SetupChecks.missing(p, SetupChecks.GROUP_DEFAULT_SMS, true));
        // The two-argument form keeps today's behaviour (native not chosen).
        assertEquals(Collections.emptyList(), SetupChecks.missing(p, SetupChecks.GROUP_DEFAULT_SMS));
    }

    @Test public void otherGroupsDoNotChangeWithTheChoice() {
        SetupChecks.Probes p = probes(SetupChecks.Item.values());
        for (String g : new String[] {SetupChecks.GROUP_SEND_LATER, SetupChecks.GROUP_ACCOUNT,
                SetupChecks.GROUP_GEMINI}) {
            assertEquals(g, SetupChecks.missing(p, g, false), SetupChecks.missing(p, g, true));
        }
        assertEquals(list(SetupChecks.Item.DEFAULT_SMS, SetupChecks.Item.ACCESSIBILITY),
                SetupChecks.missing(p, SetupChecks.GROUP_DEFAULT_SMS, true));
    }

    @Test public void accessibilityOnNothingExtraFlagged() {
        assertEquals(Collections.emptyList(),
                SetupChecks.missing(probes(), SetupChecks.GROUP_DEFAULT_SMS, true));
    }

    @Test public void accessibilityRowOfTheDefaultSmsGroup() {
        assertEquals("nativecompose_accessibility",
                SetupChecks.rowKey(SetupChecks.Item.ACCESSIBILITY, SetupChecks.GROUP_DEFAULT_SMS));
        assertEquals(SetupChecks.KEY_NATIVE_ACCESSIBILITY_ROW,
                SetupChecks.rowKey(SetupChecks.Item.ACCESSIBILITY, SetupChecks.GROUP_DEFAULT_SMS));
    }

    @Test public void needsAttentionWhileUnsetOrNativeWithoutAccount() {
        assertTrue("unset", NativeComposePrefs.needsAttention(null, null));
        assertTrue("unset, stray account", NativeComposePrefs.needsAttention(null, "someone@example.com"));
        assertTrue("native, no account", NativeComposePrefs.needsAttention("native", null));
        assertTrue("native, empty account", NativeComposePrefs.needsAttention("native", ""));
        assertFalse("native with account", NativeComposePrefs.needsAttention("native", "someone@example.com"));
        assertFalse("webview", NativeComposePrefs.needsAttention("webview", null));
    }
}
