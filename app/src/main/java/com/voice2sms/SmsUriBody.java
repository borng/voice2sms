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
        int at = encodedSsp == null ? -1 : encodedSsp.indexOf(KEY);
        if (at < 0) return null;
        String value = encodedSsp.substring(at + KEY.length());
        int end = value.indexOf('&');
        if (end >= 0) value = value.substring(0, end);
        try {
            // A bare % (a link nobody encoded) is text, not an escape.
            return URLDecoder.decode(value.replaceAll("%(?![0-9A-Fa-f]{2})", "%25"), "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new AssertionError(e); // UTF-8 always exists
        }
    }
}
