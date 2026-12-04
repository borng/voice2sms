package com.voice2sms.autosend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.voice2sms.sendlater.voice.logic.PhoneNumbers;

import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * AC9a (R12a, OD88): JVM table of the pure {@code GeminiCachePolicy.consumeOnReview(cachedPhone,
 * cachedBody, phone, body)}. True iff both cached values are non-null, the phones normalize to the
 * same E.164 (the existing {@link PhoneNumbers} rule) and the bodies are equal after trimming.
 *
 * <p>The policy is called reflectively so the rest of the test source set still compiles while it
 * is missing; a missing or wrongly shaped policy fails these tests, not the build. Fictional
 * 555 numbers only.
 */
public class GeminiCachePolicyTest {

    private static final String CLS = "com.voice2sms.autosend.GeminiCachePolicy";

    /** Gemini's cache holds "+" and digits (its PHONE_PATTERN). */
    private static final String CACHED = "+12025550123";
    private static final String OTHER = "+12025550199";
    private static final String BODY = "Running late, be there at 6";

    static boolean consume(String cachedPhone, String cachedBody, String phone, String body) {
        try {
            Class<?> c = Class.forName(CLS);
            Method m = c.getDeclaredMethod("consumeOnReview",
                    String.class, String.class, String.class, String.class);
            assertTrue("consumeOnReview is static", Modifier.isStatic(m.getModifiers()));
            assertEquals("consumeOnReview returns boolean", boolean.class, m.getReturnType());
            m.setAccessible(true);
            return (Boolean) m.invoke(null, cachedPhone, cachedBody, phone, body);
        } catch (ClassNotFoundException e) {
            throw new AssertionError("missing: class " + CLS);
        } catch (NoSuchMethodException e) {
            throw new AssertionError("missing: static boolean " + CLS
                    + ".consumeOnReview(String, String, String, String)");
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        } catch (InvocationTargetException e) {
            throw new AssertionError("consumeOnReview threw", e.getCause());
        }
    }

    // ------------------------------------------------------------- fixture preconditions

    @Test
    public void fixtures_normalizeThroughTheExistingPhoneRule() {
        // Not an acceptance test: proves the fixtures mean what the table below assumes.
        assertEquals(CACHED, PhoneNumbers.toE164(CACHED, "US"));
        assertEquals(CACHED, PhoneNumbers.toE164("(202) 555-0123", "US"));
        assertEquals(CACHED, PhoneNumbers.toE164("202-555-0123", "US"));
        assertEquals(CACHED, PhoneNumbers.toE164("2025550123", "US"));
        assertEquals(CACHED, PhoneNumbers.toE164("1 202 555 0123", "US"));
        assertEquals(OTHER, PhoneNumbers.toE164(OTHER, "US"));
        assertNull(PhoneNumbers.toE164("12345", "US"));
        assertNull(PhoneNumbers.toE164("Sam", "US"));
    }

    // ------------------------------------------------------------- consumes

    @Test
    public void sameE164_sameBody_consumes() {
        assertTrue(consume(CACHED, BODY, CACHED, BODY));
    }

    @Test
    public void formattedRecipient_normalizesToCachedE164_consumes() {
        assertTrue("(xxx) xxx-xxxx", consume(CACHED, BODY, "(202) 555-0123", BODY));
        assertTrue("xxx-xxx-xxxx", consume(CACHED, BODY, "202-555-0123", BODY));
        assertTrue("ten digits", consume(CACHED, BODY, "2025550123", BODY));
        assertTrue("1 xxx xxx xxxx", consume(CACHED, BODY, "1 202 555 0123", BODY));
    }

    @Test
    public void bodiesEqualAfterTrimming_consumes() {
        assertTrue("trailing whitespace on the review body",
                consume(CACHED, BODY, CACHED, "  " + BODY + " \n"));
        assertTrue("whitespace on the cached body",
                consume(CACHED, "\t" + BODY + "  ", CACHED, BODY));
    }

    // ------------------------------------------------------------- keeps the cache

    @Test
    public void differentRecipient_keepsCache() {
        assertFalse(consume(CACHED, BODY, OTHER, BODY));
        assertFalse(consume(CACHED, BODY, "(202) 555-0199", BODY));
    }

    @Test
    public void editedBody_keepsCache() {
        assertFalse("edited text", consume(CACHED, BODY, CACHED, BODY + " sorry"));
        assertFalse("case differs", consume(CACHED, BODY, CACHED, BODY.toUpperCase()));
        assertFalse("inner whitespace differs",
                consume(CACHED, BODY, CACHED, BODY.replace(" ", "  ")));
        assertFalse("empty review body", consume(CACHED, BODY, CACHED, ""));
    }

    @Test
    public void nullCachedValues_neverConsume() {
        assertFalse("no cached phone", consume(null, BODY, CACHED, BODY));
        assertFalse("no cached body", consume(CACHED, null, CACHED, BODY));
        assertFalse("empty cache", consume(null, null, CACHED, BODY));
        assertFalse("empty cache, null review", consume(null, null, null, null));
    }

    @Test
    public void nullReviewValues_neverConsume() {
        assertFalse("no recipient", consume(CACHED, BODY, null, BODY));
        assertFalse("no body", consume(CACHED, BODY, CACHED, null));
    }

    @Test
    public void phonesThatDoNotNormalize_neverConsume_evenWhenTextEqual() {
        assertFalse("short code", consume("12345", BODY, "12345", BODY));
        assertFalse("a name is never a number", consume("Sam", BODY, "Sam", BODY));
        assertFalse("cached unparsable vs real number", consume("12345", BODY, CACHED, BODY));
        assertFalse("real cache vs unparsable recipient", consume(CACHED, BODY, "Sam", BODY));
    }
}
