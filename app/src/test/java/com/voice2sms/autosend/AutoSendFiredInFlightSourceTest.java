package com.voice2sms.autosend;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Pattern;

/**
 * Fix pass 1 (R9/R11): a request that has FIRED and waits for the page's answer is never dropped by
 * a later intent's injectComposer. accept() returns false for it WITHOUT clearing the request, so
 * onClicked / onNoAnswer still settle its notice, marker and OWNERS entry; injectComposer arms only
 * the id onIntent minted for the current intent.
 */
public class AutoSendFiredInFlightSourceTest {

    private static String read(String rel) throws IOException {
        Path p = Paths.get(rel);
        if (!Files.exists(p)) p = Paths.get("app").resolve(rel);
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static String body(String src, String headerRegex) {
        java.util.regex.Matcher m = Pattern.compile(headerRegex).matcher(src);
        assertTrue("method not found: " + headerRegex, m.find());
        int i = src.indexOf('{', m.start());
        int depth = 0;
        for (int j = i; j < src.length(); j++) {
            char c = src.charAt(j);
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return src.substring(i, j + 1);
        }
        throw new AssertionError("unbalanced: " + headerRegex);
    }

    @Test
    public void accept_keepsAFiredRequestForItsAnswer() throws IOException {
        String run = read("src/main/java/com/voice2sms/autosend/AutoSendRun.java");
        String accept = body(run, "public boolean accept\\s*\\(\\s*\\)");
        int fired = accept.indexOf("State.FIRED) return false;");
        int nulling = accept.indexOf("req = null;");
        assertTrue("accept() returns false for a FIRED request", fired >= 0);
        assertTrue("accept() checks FIRED before any req = null", nulling < 0 || fired < nulling);
    }

    @Test
    public void injectComposer_armsOnlyTheIdMintedForThisIntent() throws IOException {
        String act = read("src/main/java/com/voice2sms/GVoiceWebViewActivity.java");
        String ic = body(act, "private void injectComposer\\s*\\(\\s*\\)");
        assertTrue("injectComposer requires the current request to be this intent's id",
                Pattern.compile("if\\s*\\(\\s*autoSend\\s*&&\\s*!autoSendRun\\.isCurrent\\(autoSendIntentId\\)\\s*\\)\\s*autoSend\\s*=\\s*false\\s*;")
                        .matcher(ic).find());
        int assignments = 0;
        java.util.regex.Matcher m = Pattern.compile("autoSendIntentId\\s*=\\s*autoSendRun\\.onIntent\\(").matcher(act);
        while (m.find()) assignments++;
        assertTrue("both onIntent call sites (onCreate, onNewIntent) record the minted id", assignments >= 2);
        assertFalse("injectComposer never assigns autoSendIntentId", ic.contains("autoSendIntentId ="));
    }
}
