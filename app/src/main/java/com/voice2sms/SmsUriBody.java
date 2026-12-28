package com.voice2sms;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;

/**
 * The {@code body=} text of an opaque {@code sms:} / {@code smsto:} URI. It must be cut at the
 * {@code &} separator before decoding, and decoded once: reading the already decoded part sent
 * "salt & pepper" as "salt".
 */
final class SmsUriBody {

    private static final String KEY = "body=";

    private SmsUriBody() {}

    /** The text in {@code encodedSsp} (Uri.getEncodedSchemeSpecificPart), or null without one. */
    static String parse(String encodedSsp) {
        if (encodedSsp == null) return null;
        // Some links use '&' for the first separator too (sms:+1234&body=Hello).
        String value = null;
        // So the parameters start after the first of either; a later '?' is text.
        for (String param : encodedSsp.replaceFirst("^[^?&]*[?&]", "").split("&", -1)) {
            if (value == null && param.startsWith(KEY)) value = param.substring(KEY.length());
        }
        if (value == null) return null;
        try {
            // A bare % (a link nobody encoded) is text, not an escape.
            return URLDecoder.decode(value.replaceAll("%(?![0-9A-Fa-f]{2})", "%25"), "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new AssertionError(e); // UTF-8 always exists
        }
    }
}
