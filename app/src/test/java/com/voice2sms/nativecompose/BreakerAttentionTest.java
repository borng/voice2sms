package com.voice2sms.nativecompose;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;

/** R6/OD97: the Settings Default SMS row shows "!" while the version breaker is tripped. */
public class BreakerAttentionTest {

    @Test public void onlyNativeWithATrippedBreakerNeedsAttention() {
        assertTrue(NativeComposePrefs.breakerNeedsAttention(NativeComposePrefs.NATIVE, true));
        assertFalse(NativeComposePrefs.breakerNeedsAttention(NativeComposePrefs.NATIVE, false));
        assertFalse(NativeComposePrefs.breakerNeedsAttention(NativeComposePrefs.WEBVIEW, true));
        assertFalse(NativeComposePrefs.breakerNeedsAttention(null, true));
    }

    @Test public void settingsGroupRowUsesTheBreaker() throws IOException {
        String s = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/voice2sms/SettingsActivity.java")), StandardCharsets.UTF_8);
        assertTrue(s.contains("NativeComposePrefs.breakerNeedsAttention(openIn,"));
        assertTrue(s.contains("NativeComposeLauncher.breakerTripped(c)"));
        assertTrue(s.contains("R.string.nativecompose_needs_rechoose"));
    }
}
