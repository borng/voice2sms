package com.voice2sms.autosend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import org.junit.Test;

/** Final review S1 (late fire after suspend) and S2 (user's own Send during the countdown). */
public class FinalReviewFixesTest {

    @Test public void s1_aCountdownFoundFarPastItsDeadlineExpiresInsteadOfFiring() {
        SendCountdown c = new SendCountdown();
        c.accept("a", 0);
        assertTrue(c.start("a", 3000, 0));
        SendCountdown.Tick t = c.tick(3000 + SendCountdown.LATE_LIMIT_MS + 1);
        assertEquals(Collections.emptyList(), t.fired);
        assertEquals(Collections.singletonList("a"), t.expired);
        assertEquals(SendCountdown.State.EXPIRED, c.state("a"));
    }

    @Test public void s1_aSlightlyLateTickStillFires() {
        SendCountdown c = new SendCountdown();
        c.accept("a", 0);
        assertTrue(c.start("a", 3000, 0));
        assertEquals(Collections.singletonList("a"), c.tick(3000 + SendCountdown.LATE_LIMIT_MS).fired);
    }

    @Test public void s1_lateHasItsOwnWording() {
        assertTrue(AutoSendTexts.endedWhy(AutoSendTexts.Ended.LATE).contains("asleep"));
    }

    @Test public void s2_anEmptiedBoxEndsWithoutEdit() throws IOException {
        String js = read("src/main/assets/inject.js");
        assertTrue(js.contains("'composer_empty' : 'composer_changed'"));
        String run = read("src/main/java/com/voice2sms/autosend/AutoSendRun.java");
        int i = run.indexOf("\"composer_empty\".equals(reason)");
        assertTrue(i > 0);
        String branch = run.substring(i, run.indexOf("return;", i));
        assertTrue("no Edit notice: maybeSent", branch.contains("AutoSendNotices.maybeSent("));
        assertTrue(!branch.contains("notSent("));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
