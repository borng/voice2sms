package com.voice2sms.sendlater.voice.logic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * OD59 / AC21: the Compose fixtures hold synthetic text only. This repo is public: no 7+ digit run
 * anywhere in a fixture (phone numbers, real counts), no e-mail address, no denylisted name, and
 * every word of every text/description comes from a small synthetic vocabulary (so a real contact
 * name copied from a probe dump fails here). Denylisted names are stored as SHA-256 hashes of the
 * lower-case word, never in clear.
 */
public class ComposeFixtureHygieneTest {

    /** SHA-256 of lower-case words that must never appear in a fixture. */
    private static final Set<String> DENYLIST_SHA256 = new HashSet<>(Arrays.asList(
            "0d2c690e7dd5f94780383e9dfa1f4def044319104ad16ab15e45eeb2a8dfc81b",
            "0822963756ce70ec17b89df33f24e1199bb7199a2e41819fc35b475a3509762e"));

    /** Every word a fixture text or description may use (GV control labels + synthetic filler). */
    private static final Set<String> VOCABULARY = new HashSet<>(Arrays.asList(
            "attach", "back", "call", "contact", "crew", "draft", "friend", "link", "message", "more",
            "name", "neighbor", "new", "number", "one", "options", "or", "person", "phone", "sample", "send",
            "shared", "sms", "mms", "synthetic", "text", "three", "to", "two", "type", "voice", "words", "a",
            "bubble"));

    private static List<Path> fixtures() throws IOException {
        assertTrue("fixture directory " + ComposeFixtures.DIR, Files.isDirectory(ComposeFixtures.DIR));
        try (Stream<Path> s = Files.list(ComposeFixtures.DIR)) {
            return s.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
        }
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static String sha(String s) throws Exception {
        byte[] b = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    @Test public void everyPinnedFixtureExists() throws IOException {
        Set<String> names = new TreeSet<>();
        for (Path p : fixtures()) names.add(p.getFileName().toString());
        for (String n : ComposeFixtures.NAMES) assertTrue("missing fixture " + n + ".txt", names.contains(n + ".txt"));
    }

    @Test public void noLongDigitRuns() throws IOException {
        Pattern run = Pattern.compile("\\d{7,}");
        for (Path p : fixtures()) {
            Matcher m = run.matcher(read(p));
            assertFalse(p + ": 7+ digit run (phone number or real count)", m.find());
        }
    }

    @Test public void noEmailAddresses() throws IOException {
        Pattern mail = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");
        for (Path p : fixtures()) assertFalse(p + ": e-mail address", mail.matcher(read(p)).find());
    }

    @Test public void noDenylistedNames() throws Exception {
        Pattern word = Pattern.compile("[\\p{L}]+");
        for (Path p : fixtures()) {
            Matcher m = word.matcher(read(p));
            while (m.find()) {
                String w = m.group().toLowerCase(Locale.ROOT);
                assertFalse(p + ": denylisted name", DENYLIST_SHA256.contains(sha(w)));
            }
        }
    }

    @Test public void textsUseTheSyntheticVocabularyOnly() throws IOException {
        Pattern word = Pattern.compile("[\\p{L}]+");
        for (Path p : fixtures()) {
            List<String> bad = new ArrayList<>();
            for (String v : ComposeFixtures.textValues(read(p))) {
                Matcher m = word.matcher(v);
                while (m.find()) {
                    String w = m.group().toLowerCase(Locale.ROOT);
                    if (!VOCABULARY.contains(w)) bad.add(m.group());
                }
            }
            assertEquals(p + ": words outside the synthetic vocabulary (real names?)", new ArrayList<String>(), bad);
        }
    }

    @Test public void denylistCheckWorks() throws Exception {
        // The hashes above are lower-case single words; a sanity check of the hashing itself.
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", sha("hello"));
    }
}
