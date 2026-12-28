package com.voice2sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Paths;

/** The text of an sms:/smsto: link, read from the still-encoded URI (Gemini's own sends use it). */
public class SmsUriBodyTest {

    @Test public void anEncodedAmpersandDoesNotCutTheText() {
        assertEquals("salt & pepper", SmsUriBody.parse("+12025550123?body=salt%20%26%20pepper"));
    }

    @Test public void encodedPlusAndPercentSurvive() {
        assertEquals("1+1", SmsUriBody.parse("+12025550123?body=1%2B1"));
        assertEquals("%41 is 100%", SmsUriBody.parse("+12025550123?body=%2541%20is%20100%25"));
    }

    @Test public void aRealSeparatorEndsTheText() {
        assertEquals("Hello", SmsUriBody.parse("+12025550123?body=Hello&x=1"));
        assertEquals("Hello", SmsUriBody.parse("+12025550123&body=Hello"));
    }

    @Test public void sloppyLinksStillRead() {
        assertEquals("plus as space", "Hello there", SmsUriBody.parse("+12025550123?body=Hello+there"));
        assertEquals("bare percent", "100% sure", SmsUriBody.parse("+12025550123?body=100% sure"));
    }

    @Test public void onlyTheBodyParameterIsRead() {
        assertEquals("Hi", SmsUriBody.parse("+12125552368?foo=bar&body=Hi"));
        assertEquals("Hi", SmsUriBody.parse("+12125552368?antibody=no&body=Hi"));
        assertEquals("a?b", SmsUriBody.parse("+12125552368?body=a?b"));
        assertEquals("How are you?", SmsUriBody.parse("+12125552368&body=How%20are%20you?"));
    }

    /** What Uri.encode produces. */
    @Test public void encodedSymbolsAndAccentsSurvive() {
        assertEquals("Caf\u00e9 & #1 + 50% \u2713", SmsUriBody.parse(
                "+12125552368?body=Caf%C3%A9%20%26%20%231%20%2B%2050%25%20%E2%9C%93"));
    }

    @Test public void noBody() {
        assertNull(SmsUriBody.parse("+12025550123"));
        assertNull(SmsUriBody.parse(null));
    }

    @Test public void theHandlerPassesTheEncodedPart() throws Exception {
        String src = new String(Files.readAllBytes(
                Paths.get("src/main/java/com/voice2sms/SmsHandlerActivity.java")), "UTF-8");
        assertTrue(src.contains("SmsUriBody.parse(data.getEncodedSchemeSpecificPart())"));
    }
}
