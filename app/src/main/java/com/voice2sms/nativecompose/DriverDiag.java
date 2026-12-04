package com.voice2sms.nativecompose;

import java.util.Locale;

/**
 * Pure diagnostics helper for the native driver (R6; N8, OD62, F16). The adapter stores the counters in
 * {@code NativeComposePrefs.DIAG_FILE}; this class only names them and decides how the breaker's
 * consecutive-layout counter moves. Keys and counts are derived from the {@link ShareDriver.Reason}
 * only, never from screen content (R5).
 */
public final class DriverDiag {

    private DriverDiag() {}

    /** The per-reason fallback counter key, e.g. {@code fallback_layout}. */
    public static String key(ShareDriver.Reason r) {
        String name = r != null ? r.name() : "unknown";
        return NativeComposePrefs.FALLBACK_PREFIX + name.toLowerCase(Locale.ROOT);
    }

    /** True only for LAYOUT (SELECT / New message / thread not recognized): what the breaker counts. */
    public static boolean isLayoutReason(ShareDriver.Reason r) {
        return r == ShareDriver.Reason.LAYOUT;
    }

    /**
     * The consecutive layout-fallback count after a drive ends on {@code currentVersion}.
     * {@code endReason} is the fallback or stop reason, or null for DONE. A LAYOUT fallback adds one;
     * DONE and every other outcome reset it to 0 ({@link DriverBreaker#nextCount}).
     */
    public static int nextLayoutCount(int count, long storedVersion, long currentVersion, ShareDriver.Reason endReason) {
        return DriverBreaker.nextCount(count, storedVersion, currentVersion, isLayoutReason(endReason));
    }
}
