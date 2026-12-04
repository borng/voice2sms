package com.voice2sms.autosend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Acceptance AC7 / R7 (OD72), XML and source half: the two Settings rows for the voice auto-send
 * delay sit in the compose/SMS group ({@code group_default_sms}) under the pinned keys, the switch
 * defaults to on, the duration (when the XML carries a default) defaults to 3 s, and the scheduled
 * path keeps reading the legacy {@code auto_send_delay}.
 */
public class AutoSendDelaySettingsSourceTest {

    private static final Path PREFS_XML = Paths.get("src/main/res/xml/preferences.xml");
    private static final Path GVOICE = Paths.get("src/main/java/com/voice2sms/GVoiceWebViewActivity.java");

    private static String read(Path p) throws IOException {
        assertTrue("missing " + p, Files.exists(p));
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    /** The XML of the PreferenceScreen whose key is group_default_sms (up to its closing tag). */
    private static String defaultSmsGroup() throws IOException {
        String xml = read(PREFS_XML);
        int key = xml.indexOf("android:key=\"group_default_sms\"");
        assertTrue("preferences.xml has group_default_sms", key >= 0);
        int open = xml.lastIndexOf("<PreferenceScreen", key);
        int close = xml.indexOf("</PreferenceScreen>", key);
        assertTrue("group_default_sms is a PreferenceScreen", open >= 0 && close > key);
        return xml.substring(open, close);
    }

    /** The full element (from '<' to its '/>' or '>') that declares android:key="key". */
    private static String element(String xml, String key) {
        int k = xml.indexOf("android:key=\"" + key + "\"");
        assertTrue("row with key " + key + " in group_default_sms", k >= 0);
        int start = xml.lastIndexOf('<', k);
        int end = xml.indexOf('>', k);
        return xml.substring(start, end + 1);
    }

    private static String attr(String el, String name) {
        Matcher m = Pattern.compile("android:" + name + "=\"([^\"]*)\"").matcher(el);
        return m.find() ? m.group(1) : null;
    }

    @Test public void delaySwitchRowIsInComposeSmsGroup() throws IOException {
        String row = element(defaultSmsGroup(), "voice_send_delay_enabled");
        String def = attr(row, "defaultValue");
        if (def != null) assertEquals("delay is on by default", "true", def);
        assertTrue("row has a title", attr(row, "title") != null);
    }

    @Test public void delayDurationRowIsInComposeSmsGroup() throws IOException {
        String row = element(defaultSmsGroup(), "voice_send_delay_s");
        String def = attr(row, "defaultValue");
        if (def != null) assertEquals("duration defaults to 3 s", "3", def);
        assertTrue("row has a title", attr(row, "title") != null);
    }

    @Test public void delayKeysAppearOnlyOnceInPreferences() throws IOException {
        String xml = read(PREFS_XML);
        for (String key : new String[] {"voice_send_delay_enabled", "voice_send_delay_s"}) {
            int first = xml.indexOf("android:key=\"" + key + "\"");
            assertTrue(key + " declared", first >= 0);
            assertEquals(key + " declared once", -1, xml.indexOf("android:key=\"" + key + "\"", first + 1));
        }
    }

    @Test public void scheduledPathKeepsLegacyAutoSendDelay() throws IOException {
        String src = read(GVOICE);
        assertTrue("scheduled send delay still from auto_send_delay (OD72)",
                Pattern.compile("ScheduledSendController\\.sendDelayMs\\(\\s*prefs\\.getInt\\(\\s*\"auto_send_delay\"")
                        .matcher(src).find());
    }
}
