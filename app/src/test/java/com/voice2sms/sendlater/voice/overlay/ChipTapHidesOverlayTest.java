package com.voice2sms.sendlater.voice.overlay;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import org.junit.Test;

/**
 * LIVE-F17: own-package window events never refresh the overlay, so a chip tap must hide the tab
 * and chip itself before it opens voice2sms's edit sheet or Upcoming (else they cover the sheet's
 * Update button). The Undo toast stays: hideTabAndChip, not hideAll.
 */
public class ChipTapHidesOverlayTest {

    @Test public void chipTapHidesTabAndChipBeforeStartingTheSheet() throws IOException {
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/voice2sms/sendlater/voice/overlay/VoiceOverlayController.java")),
                StandardCharsets.UTF_8);
        int tap = src.indexOf("private void onChipTap()");
        assertTrue(tap >= 0);
        String body = src.substring(tap, src.indexOf("\n    }\n", tap));
        int hide = body.indexOf("windows.hideTabAndChip()");
        int start = body.indexOf("start(i)");
        assertTrue("chip tap hides the tab and chip", hide >= 0);
        assertTrue("before opening the sheet", start > hide);
        assertTrue("the Undo toast is not hidden by a chip tap", !body.contains("hideAll()"));
    }
}
