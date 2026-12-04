package com.voice2sms.autosend;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;

/** Deliver (S22 AC8): a contact-resolved chip keeps the number only in its remove button's label. */
public class RecipientChipButtonTest {
    @Test public void recipientCheckReadsTheChipButtonsAriaLabel() throws IOException {
        String js = new String(Files.readAllBytes(Paths.get("src/main/assets/inject.js")), StandardCharsets.UTF_8);
        int f = js.indexOf("function _v2sAsRecipientIs(phone)");
        assertTrue(f > 0);
        String fn = js.substring(f, js.indexOf("\n}\n", f));
        assertTrue(fn.contains("querySelectorAll('button[aria-label]')"));
        assertTrue("still exactly one chip", fn.contains("chips.length !== 1"));
        assertTrue("still compared through _v2sAsDigits", fn.contains("_v2sAsDigits(fields[i]) === want"));
    }
}
