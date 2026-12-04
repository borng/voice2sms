package com.voice2sms.autosend;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

/**
 * R7 (OD72, OD73): the two voice auto-send delay settings, in the default SharedPreferences.
 * The scheduled path keeps reading the legacy {@code auto_send_delay}; nothing here touches it.
 */
public final class SendCountdownPrefs {

    /** Switch: "Delay voice auto-sends" (default on). */
    public static final String KEY_ENABLED = "voice_send_delay_enabled";
    /** Duration in whole seconds, one of {@link #CHOICES_S} (default 3). */
    public static final String KEY_SECONDS = "voice_send_delay_s";

    public static final boolean DEFAULT_ENABLED = true;
    public static final int DEFAULT_SECONDS = 3;
    /** The only durations the Settings row offers. */
    static final int[] CHOICES_S = {2, 3, 5, 10};

    private SendCountdownPrefs() {}

    /** A copy of the offered durations, in seconds, ascending. */
    public static int[] choices() {
        return CHOICES_S.clone();
    }

    /** {@code s} if it is an offered duration, else the default (a stale or hand-edited value). */
    public static int sanitize(int s) {
        for (int c : CHOICES_S) if (c == s) return s;
        return DEFAULT_SECONDS;
    }

    public static boolean isEnabled(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
    }

    public static int getSeconds(Context c) {
        try {
            return sanitize(prefs(c).getInt(KEY_SECONDS, DEFAULT_SECONDS));
        } catch (ClassCastException e) {
            return DEFAULT_SECONDS;
        }
    }

    public static void setSeconds(Context c, int s) {
        prefs(c).edit().putInt(KEY_SECONDS, sanitize(s)).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return PreferenceManager.getDefaultSharedPreferences(c);
    }
}
