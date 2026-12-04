package com.voice2sms.nativecompose;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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
 * Acceptance AC1 (R1, R6, OD93), source and XML half:
 * <ul>
 *   <li>both backup rule files the manifest names exclude {@code nativecompose_prefs} and
 *       {@code nativecompose_diag} (full backup, cloud backup and device transfer);</li>
 *   <li>the setup wizard and the Settings screen both read and write the choice and the account
 *       through {@code NativeComposePrefs} (the same keys, so a change in one shows in the other)
 *       and re-read them when they come back to the front;</li>
 *   <li>neither screen stores the keys anywhere else: no raw key literals in the Activities, and a
 *       preference row bound to one of the keys must not persist into the backed-up default
 *       prefs;</li>
 *   <li>choosing "Google Voice" in either place resets the breaker (OD93).</li>
 * </ul>
 */
public class NativeComposeSettingSourceTest {

    private static final Path MANIFEST = Paths.get("src/main/AndroidManifest.xml");
    private static final Path XML_DIR = Paths.get("src/main/res/xml");
    private static final Path PREFS_XML = Paths.get("src/main/res/xml/preferences.xml");
    private static final Path SETTINGS = Paths.get("src/main/java/com/voice2sms/SettingsActivity.java");
    private static final Path SETUP = Paths.get("src/main/java/com/voice2sms/SetupActivity.java");

    private static String read(Path p) throws IOException {
        assertTrue("missing " + p, Files.exists(p));
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    /** The res/xml file the manifest's application attribute names, e.g. @xml/foo -> foo.xml. */
    private static String ruleFile(String attr) throws IOException {
        Matcher m = Pattern.compile("android:" + attr + "=\"@xml/([A-Za-z0-9_]+)\"").matcher(read(MANIFEST));
        assertTrue("manifest declares android:" + attr, m.find());
        return read(XML_DIR.resolve(m.group(1) + ".xml"));
    }

    private static String section(String xml, String tag) {
        int a = xml.indexOf("<" + tag + ">"), b = xml.indexOf("</" + tag + ">");
        assertTrue("rule file has <" + tag + ">", a >= 0 && b > a);
        return xml.substring(a, b);
    }

    private static void assertExcludes(String where, String xml, String prefsFile) {
        Pattern p = Pattern.compile("<exclude\\s+domain=\"sharedpref\"\\s+path=\"" + Pattern.quote(prefsFile)
                + "\\.xml\"\\s*/>");
        assertTrue(where + " excludes " + prefsFile + ".xml", p.matcher(xml).find());
    }

    // ------------------------------------------------------------------ backup rules

    @Test public void prefsFileExcludedFromFullBackup() throws IOException {
        String full = ruleFile("fullBackupContent");
        assertExcludes("fullBackupContent", full, "nativecompose_prefs");
    }

    @Test public void prefsFileExcludedFromCloudBackupAndDeviceTransfer() throws IOException {
        String x = ruleFile("dataExtractionRules");
        assertExcludes("cloud-backup", section(x, "cloud-backup"), "nativecompose_prefs");
        assertExcludes("device-transfer", section(x, "device-transfer"), "nativecompose_prefs");
    }

    @Test public void diagFileExcludedFromBothRuleFiles() throws IOException {
        assertExcludes("fullBackupContent", ruleFile("fullBackupContent"), "nativecompose_diag");
        String x = ruleFile("dataExtractionRules");
        assertExcludes("cloud-backup", section(x, "cloud-backup"), "nativecompose_diag");
        assertExcludes("device-transfer", section(x, "device-transfer"), "nativecompose_diag");
    }

    @Test public void existingExclusionsStay() throws IOException {
        // Additive edit: Send Later's exclusions are unchanged.
        assertExcludes("fullBackupContent", ruleFile("fullBackupContent"), "sendlater_switch");
        String x = ruleFile("dataExtractionRules");
        assertExcludes("cloud-backup", section(x, "cloud-backup"), "sendlater_switch");
        assertExcludes("device-transfer", section(x, "device-transfer"), "sendlater_switch");
    }

    // ------------------------------------------------------------------ both screens, same keys

    private static void assertUsesAccessor(String name, String src) {
        assertTrue(name + " reads the choice through NativeComposePrefs",
                src.contains("NativeComposePrefs.getOpenIn(") || src.contains("NativeComposePrefs.isNativeChosen("));
        assertTrue(name + " shows the account through NativeComposePrefs.getAccount",
                src.contains("NativeComposePrefs.getAccount("));
        assertTrue(name + " writes through a NativeComposePrefs setter",
                Pattern.compile("NativeComposePrefs\\.set[A-Za-z]*\\(").matcher(src).find());
    }

    @Test public void settingsRowUsesTheAccessor() throws IOException {
        assertUsesAccessor("SettingsActivity", read(SETTINGS));
    }

    @Test public void wizardStepUsesTheAccessor() throws IOException {
        assertUsesAccessor("SetupActivity", read(SETUP));
    }

    @Test public void neitherScreenStoresTheKeysDirectly() throws IOException {
        for (Path p : new Path[] {SETTINGS, SETUP}) {
            String src = read(p);
            assertFalse(p + " must not use the raw key sms_links_open_in", src.contains("\"sms_links_open_in\""));
            assertFalse(p + " must not use the raw key native_account", src.contains("\"native_account\""));
            assertFalse(p + " must not open nativecompose_prefs itself", src.contains("\"nativecompose_prefs\""));
        }
    }

    @Test public void aPreferenceRowBoundToTheKeysDoesNotPersistToDefaultPrefs() throws IOException {
        // A row keyed sms_links_open_in / native_account that persisted would write the backed-up
        // default prefs and drift from nativecompose_prefs.
        String prefs = read(PREFS_XML);
        for (String key : new String[] {"sms_links_open_in", "native_account"}) {
            int k = prefs.indexOf("android:key=\"" + key + "\"");
            if (k < 0) continue;
            int start = prefs.lastIndexOf('<', k);
            int end = prefs.indexOf('>', k);
            assertTrue(end > start);
            String element = prefs.substring(start, end);
            assertTrue(key + " row must be android:persistent=\"false\"",
                    element.contains("android:persistent=\"false\""));
        }
    }

    /** The body of a method, from its signature to the closing brace at its own indent. */
    private static String methodBody(String src, String signature) {
        int at = src.indexOf(signature);
        if (at < 0) return null;
        int line = src.lastIndexOf('\n', at) + 1;
        String indent = src.substring(line, at).replaceAll("[^ \t].*", "");
        int open = src.indexOf('{', at);
        int close = src.indexOf("\n" + indent + "}", open);
        return close > open ? src.substring(open, close) : null;
    }

    /** Collects the onResume body plus the bodies of same-class methods it calls, two levels deep. */
    private static String resumePath(String src, String resumeSignature) {
        String body = methodBody(src, resumeSignature);
        assertNotNull("has " + resumeSignature, body);
        StringBuilder all = new StringBuilder(body);
        String frontier = body;
        for (int depth = 0; depth < 2; depth++) {
            StringBuilder next = new StringBuilder();
            Matcher m = Pattern.compile("(?<![.\\w])([a-z][A-Za-z0-9]*)\\(").matcher(frontier);
            while (m.find()) {
                String name = m.group(1);
                Matcher decl = Pattern.compile("(private|public|protected|static|void|\\s)+[\\w<>\\[\\]]*\\s+"
                        + name + "\\([^)]*\\)\\s*\\{").matcher(src);
                if (!decl.find()) continue;
                String b = methodBody(src, decl.group().trim());
                if (b != null) next.append(b);
            }
            all.append(next);
            frontier = next.toString();
        }
        return all.toString();
    }

    @Test public void bothScreensReReadTheChoiceOnResume() throws IOException {
        // A change made in the wizard shows in Settings (and back) when that screen returns:
        // re-read on resume, or a change listener on the shared file.
        String s = read(SETTINGS);
        assertTrue("SettingsActivity re-reads NativeComposePrefs on resume",
                resumePath(s, "public void onResume()").contains("NativeComposePrefs.")
                        || s.contains("registerOnSharedPreferenceChangeListener"));
        String w = read(SETUP);
        assertTrue("SetupActivity re-reads NativeComposePrefs on resume",
                resumePath(w, "protected void onResume()").contains("NativeComposePrefs.")
                        || w.contains("registerOnSharedPreferenceChangeListener"));
    }

    // ------------------------------------------------------------------ OD93

    @Test public void choosingGoogleVoiceResetsTheBreakerInBothPlaces() throws IOException {
        assertTrue("Settings row calls NativeComposePrefs.resetBreaker",
                read(SETTINGS).contains("NativeComposePrefs.resetBreaker("));
        assertTrue("wizard step calls NativeComposePrefs.resetBreaker",
                read(SETUP).contains("NativeComposePrefs.resetBreaker("));
    }

    @Test public void prefsAccessorLivesInTheNativeComposePackage() {
        Path p = Paths.get("src/main/java/com/voice2sms/nativecompose/NativeComposePrefs.java");
        assertTrue("NativeComposePrefs.java under nativecompose/", Files.exists(p));
    }
}
