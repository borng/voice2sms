package com.voice2sms.autosend;

import java.security.SecureRandom;

/**
 * Pure request helpers for the voice auto-send delay (R9, OD76): the native request id and the
 * "same request" rule that lets a repeated authorized intent adopt the running countdown.
 */
public final class AutoSendRequest {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private AutoSendRequest() {}

    /** A fresh request id: 16 random hex chars (safe inside a JS string literal, never content). */
    public static String mintId() {
        byte[] b = new byte[8];
        RANDOM.nextBytes(b);
        char[] out = new char[16];
        for (int i = 0; i < b.length; i++) {
            out[2 * i] = HEX[(b[i] >> 4) & 0xF];
            out[2 * i + 1] = HEX[b[i] & 0xF];
        }
        return new String(out);
    }

    /** Digits of a number without a leading US country code; "" for null. */
    static String digits(String number) {
        if (number == null) return "";
        String d = number.replaceAll("[^0-9]", "");
        return d.length() == 11 && d.charAt(0) == '1' ? d.substring(1) : d;
    }

    /**
     * A new authorized intent for the same recipient (same digits) and exactly the same body adopts
     * the running request (R9). Anything else, or a missing value, is a different request.
     */
    public static boolean same(String recipientA, String bodyA, String recipientB, String bodyB) {
        if (bodyA == null || bodyB == null || !bodyA.equals(bodyB)) return false;
        String a = digits(recipientA);
        return !a.isEmpty() && a.equals(digits(recipientB));
    }
}
