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
