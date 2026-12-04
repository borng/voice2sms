package com.voice2sms.nativecompose;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * "Open SMS links in" (R1; D62, D65, OD47, OD48, F13, F22): where a review SMS link opens, the
 * voice2sms WebView or the native Google Voice app, and the Google Voice account the native
 * driver will pick.
 *
 * <p>Both live in their own prefs file {@link #FILE}, which both backup rule files exclude (F22:
 * the rules exclude files, not keys), so an upgrade or a restore leaves the choice unset. An unset
 * choice behaves as the WebView (OD47); the wizard step and the Settings row show the D59 "!"
 * mark until a choice is made, and while native is chosen with no account (F13).
 *
 * <p>The wizard step (SetupActivity) and the Settings row (SettingsActivity, Default SMS group)
 * read and write the keys only through this class, so a change in one shows in the other.
 *
 * <p>The diagnostics / version-breaker file {@link #DIAG_FILE} (R6) is backup-excluded too.
 * {@link #resetBreaker} zeroes its layout-fallback count; both screens call it whenever the user
 * picks "Google Voice" (OD93). Reads never write: no default is stored.
 */
public final class NativeComposePrefs {

    /** SharedPreferences file of the choice and the account (backup-excluded). */
    public static final String FILE = "nativecompose_prefs";
    /** {@link #WEBVIEW} | {@link #NATIVE} | absent (not chosen yet). */
    public static final String KEY_OPEN_IN = "sms_links_open_in";
    /** The Google Voice account email the native driver picks; absent when not set. */
    public static final String KEY_ACCOUNT = "native_account";

    public static final String WEBVIEW = "webview";
    public static final String NATIVE = "native";

    /** Diagnostics and breaker file (R6, backup-excluded). */
    public static final String DIAG_FILE = "nativecompose_diag";
    /** Consecutive layout fallbacks on {@link #KEY_LAYOUT_VERSION} (int). */
    public static final String KEY_LAYOUT_FALLBACKS = "layout_fallbacks";
    /** GV versionCode the layout fallbacks were counted on (long). */
    public static final String KEY_LAYOUT_VERSION = "layout_version";
    /** Prefix of the per-reason fallback counters (int), e.g. fallback_LOCKED. */
    public static final String FALLBACK_PREFIX = "fallback_";

    /** voice2sms's own saved Google account (default prefs), the native account's default. */
    private static final String KEY_GOOGLE_ACCOUNT = "google_account";

    private NativeComposePrefs() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static SharedPreferences diag(Context c) {
        return c.getSharedPreferences(DIAG_FILE, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ reads

    /** The stored choice, or null while not chosen (upgrade, restore, fresh install). */
    public static String getOpenIn(Context c) {
        return prefs(c).getString(KEY_OPEN_IN, null);
    }

    /** True only when the stored choice is exactly {@link #NATIVE}. */
    public static boolean isNativeChosen(Context c) {
        return NATIVE.equals(getOpenIn(c));
    }

    /** The account the native driver picks, or null when not set. */
    public static String getAccount(Context c) {
        String a = prefs(c).getString(KEY_ACCOUNT, null);
        return a == null || a.isEmpty() ? null : a;
    }

    /**
     * voice2sms's saved {@code google_account} (default prefs), the account shown as the default
     * when native is chosen with none set; null when none is saved.
     */
    public static String savedGoogleAccount(Context c) {
        String a = c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE)
                .getString(KEY_GOOGLE_ACCOUNT, null);
        return a == null || a.isEmpty() ? null : a;
    }

    /** D59 "!" on the wizard step and the Settings row: unset choice, or native with no account. */
    public static boolean needsAttention(Context c) {
        return needsAttention(getOpenIn(c), getAccount(c));
    }

    /** Pure form of {@link #needsAttention(Context)}. */
    public static boolean needsAttention(String openIn, String account) {
        if (openIn == null) return true;
        return NATIVE.equals(openIn) && (account == null || account.isEmpty());
    }

    /**
     * R6/OD97: the breaker tripped (Google Voice's layout changed) while native is chosen. Links
     * open in voice2sms until the user picks the Google Voice app again, which resets it (OD93).
     */
    public static boolean breakerNeedsAttention(String openIn, boolean breakerTripped) {
        return NATIVE.equals(openIn) && breakerTripped;
    }

    // ------------------------------------------------------------------ writes

    /** Stores the choice ({@link #WEBVIEW} or {@link #NATIVE}); null clears it. */
    public static void setOpenIn(Context c, String value) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (value == null) e.remove(KEY_OPEN_IN); else e.putString(KEY_OPEN_IN, value);
        e.apply();
    }

    /** Stores the native account; null or empty clears it. */
    public static void setAccount(Context c, String account) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (account == null || account.isEmpty()) e.remove(KEY_ACCOUNT); else e.putString(KEY_ACCOUNT, account);
        e.apply();
    }

    /**
     * OD93: zeroes the consecutive layout-fallback count, so the version breaker (R6) lets native
     * run again. Called whenever the user picks "Google Voice". Touches nothing else.
     */
    public static void resetBreaker(Context c) {
        diag(c).edit().putInt(KEY_LAYOUT_FALLBACKS, 0).apply();
    }
}
