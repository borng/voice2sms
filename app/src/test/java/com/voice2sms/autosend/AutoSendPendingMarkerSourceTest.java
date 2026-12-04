package com.voice2sms.autosend;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Acceptance AC9 / R12 (OD75, OD80; no automatic resend, OD27): the process-death marker.
 *
 * <p>The spec pins the marker's prefs file name ({@code autosend_pending}, private and
 * backup-excluded in both rule files), its content {id, recipient, body, timestamp, fired}, the
 * 10-minute expiry, the delete paths (SENT, UNDONE, Review/Edit tap, notification dismissal) and
 * the two next-start texts, but no Java interface for it. These checks are therefore made on the
 * source and resources; the implementer is expected to add its own pure lifecycle unit tests.
 * Gradle runs :app tests with cwd = app/.
 */
public class AutoSendPendingMarkerSourceTest {

    private static final Path MANIFEST = Paths.get("src/main/AndroidManifest.xml");
    private static final Path XML_DIR = Paths.get("src/main/res/xml");
    private static final Path APPLICATION = AutoSendWiringSourceTest.JAVA.resolve("Voice2SmsApplication.java");

    private static String markerSource() throws IOException {
        return AutoSendWiringSourceTest.allJavaContaining("\"autosend_pending\"");
    }

    private static String ruleFile(String attr) throws IOException {
        Matcher m = Pattern.compile("android:" + attr + "=\"@xml/([A-Za-z0-9_]+)\"")
                .matcher(AutoSendWiringSourceTest.read(MANIFEST));
        assertTrue("manifest declares android:" + attr, m.find());
        return AutoSendWiringSourceTest.read(XML_DIR.resolve(m.group(1) + ".xml"));
    }

    private static String section(String xml, String tag) {
        int a = xml.indexOf("<" + tag + ">"), b = xml.indexOf("</" + tag + ">");
        assertTrue("rule file has <" + tag + ">", a >= 0 && b > a);
        return xml.substring(a, b);
    }

    private static void assertExcludes(String where, String xml) {
        Pattern p = Pattern.compile("<exclude\\s+domain=\"sharedpref\"\\s+path=\"autosend_pending\\.xml\"\\s*/>");
        assertTrue(where + " excludes autosend_pending.xml", p.matcher(xml).find());
    }

    // ------------------------------------------------------------------ storage

    @Test
    public void marker_isAPrivatePrefsFileNamedAutosendPending() throws IOException {
        String src = markerSource();
        assertTrue("autosend_pending is opened MODE_PRIVATE", src.contains("MODE_PRIVATE"));
        assertTrue("written with getSharedPreferences(\"autosend_pending\"",
                src.contains("getSharedPreferences("));
    }

    @Test
    public void marker_isExcludedFromFullBackup() throws IOException {
        assertExcludes("fullBackupContent", ruleFile("fullBackupContent"));
    }

    @Test
    public void marker_isExcludedFromCloudBackupAndDeviceTransfer() throws IOException {
        String x = ruleFile("dataExtractionRules");
        assertExcludes("cloud-backup", section(x, "cloud-backup"));
        assertExcludes("device-transfer", section(x, "device-transfer"));
    }

    @Test
    public void marker_holdsTheFiredFlag() throws IOException {
        assertTrue("marker carries fired (false at acceptance, true at FIRED)",
                Pattern.compile("\"fired\"").matcher(markerSource()).find());
    }

    // ------------------------------------------------------------------ lifecycle

    @Test
    public void marker_expiresAfterTenMinutes() throws IOException {
        assertTrue("10 min expiry constant next to the marker",
                Pattern.compile("10\\s*\\*\\s*60\\s*\\*\\s*1000|600_?000L?|MINUTES\\.toMillis\\(\\s*10")
                        .matcher(markerSource()).find());
    }

    @Test
    public void marker_isCheckedAtProcessStart() throws IOException {
        String app = AutoSendWiringSourceTest.readStripped(APPLICATION);
        assertTrue("Voice2SmsApplication checks the marker on process start (an autosend.* class)",
                Pattern.compile("com\\.voice2sms\\.autosend\\.|\\bautosend\\.[A-Z]").matcher(app).find());
    }

    @Test
    public void marker_isDeletedWhenTheNotificationIsDismissed() throws IOException {
        assertTrue("the marker notification has a delete intent (dismissal deletes the marker)",
                AutoSendWiringSourceTest.corpusText().contains("setDeleteIntent("));
    }

    @Test
    public void nextStart_texts_notSentAndMayNotHaveBeenSent_withReview() throws IOException {
        String corpus = AutoSendWiringSourceTest.corpusText();
        assertTrue("unfired marker: 'Not sent: voice2sms closed before sending'",
                corpus.contains("Not sent: voice2sms closed before sending"));
        assertTrue("fired marker: 'May not have been sent: check Google Voice'",
                corpus.contains("May not have been sent: check Google Voice"));
        assertTrue("a 'Review' action", Pattern.compile("\"Review\"|>Review<").matcher(corpus).find());
    }

    @Test
    public void marker_neverResendsAutomatically() throws IOException {
        List<Path> files = AutoSendWiringSourceTest.javaFilesContaining("\"autosend_pending\"");
        assertFalse("some auto-send source owns the autosend_pending marker", files.isEmpty());
        for (Path p : files) {
            String src = AutoSendWiringSourceTest.readStripped(p);
            if (p.getFileName().toString().equals("GVoiceWebViewActivity.java")) continue;
            assertFalse(p.getFileName() + ": no force_auto_send from the marker", src.contains("\"force_auto_send\""));
            assertFalse(p.getFileName() + ": no EXTRA_FORCE_AUTO_SEND from the marker",
                    src.contains("EXTRA_FORCE_AUTO_SEND"));
            assertFalse(p.getFileName() + ": no auto-send token from the marker", src.contains("AutoSendAuth.attach("));
            assertFalse(p.getFileName() + ": the marker never fires the page", src.contains("v2sAutoSendFire("));
        }
    }
}
