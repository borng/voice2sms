package com.voice2sms.nativecompose;

/**
 * Pure version breaker for the native driver (R6, OD62, F16). Three consecutive LAYOUT fallbacks
 * ({@link ShareDriver.Reason#LAYOUT}: SELECT / New message / thread not recognized) on the same Google
 * Voice versionCode trip it: routing then skips native until the versionCode changes or the user picks
 * Google Voice again (which resets the counter, OD93). No android.* imports; the caller keeps the counter
 * and the version in {@code nativecompose_diag}.
 */
public final class DriverBreaker {

    /** Consecutive layout fallbacks on one versionCode that trip the breaker. */
    public static final int THRESHOLD = 3;

    private DriverBreaker() {}

    /** Tripped iff the count reached {@link #THRESHOLD} on the version still installed. */
    public static boolean tripped(int consecutiveLayoutFallbacks, long storedVersion, long currentVersion) {
        return storedVersion == currentVersion && consecutiveLayoutFallbacks >= THRESHOLD;
    }

    /**
     * The counter after a drive ends on {@code currentVersion}: a LAYOUT fallback adds one (starting
     * from 0 when the stored count belongs to another version); any other outcome (DONE, STOP, another
     * fallback reason) breaks the run and resets it to 0. Store {@code currentVersion} with it.
     */
    public static int nextCount(int consecutiveLayoutFallbacks, long storedVersion, long currentVersion,
                                boolean layoutFallback) {
        if (!layoutFallback) return 0;
        int base = storedVersion == currentVersion ? Math.max(0, consecutiveLayoutFallbacks) : 0;
        return base + 1;
    }
}
