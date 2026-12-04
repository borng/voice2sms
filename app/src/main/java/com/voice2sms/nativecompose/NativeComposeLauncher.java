package com.voice2sms.nativecompose;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.PowerManager;
import android.util.Log;

import com.voice2sms.BuildConfig;
import com.voice2sms.GVoiceWebViewActivity;
import com.voice2sms.sendlater.a11y.A11yWarning;

/**
 * Entry point of the native Google Voice compose (R2 -> R3; OD90), plus the device probes
 * {@code SmsHandlerActivity} feeds {@link NativeRoute.Input}.
 *
 * <p>nc-route stub: {@link #start} only logs (DEBUG) and opens today's WebView review compose
 * with the raw recipient, so a NATIVE decision is safe before the driver exists. nc-driver-android
 * replaces its body with the share-route drive and wires {@link #breakerTripped} to
 * {@code DriverBreaker.tripped(layout_fallbacks, layout_version, installed GV versionCode)}.
 *
 * <p>Never puts force_auto_send or an AutoSendAuth token on any intent (D63): a native compose is
 * always a review.
 */
public final class NativeComposeLauncher {

    private static final String TAG = "NativeCompose";

    /** Google Voice's package (also listed in the manifest {@code <queries>}, OD65). */
    public static final String GV_PACKAGE = "com.google.android.apps.googlevoice";

    private NativeComposeLauncher() {}

    /**
     * Opens the compose for {@code e164} with {@code body} in the native Google Voice app; on any
     * fallback, the WebView review compose for {@code fallbackRecipient} (the raw recipient).
     */
    public static void start(Context ctx, String e164, String body, String fallbackRecipient) {
        if (BuildConfig.DEBUG) Log.d(TAG, "native compose requested; driver not installed, WebView fallback");
        Intent web = new Intent(ctx, GVoiceWebViewActivity.class);
        if (fallbackRecipient != null) web.putExtra("recipient", fallbackRecipient);
        if (body != null) web.putExtra("body", body);
        if (!(ctx instanceof Activity)) web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(web);
    }

    // ------------------------------------------------------------------ device probes (fail closed)

    /** Screen on (interactive). */
    public static boolean screenOn(Context ctx) {
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isInteractive();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Keyguard not showing. */
    public static boolean unlocked(Context ctx) {
        try {
            KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && !km.isKeyguardLocked();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** voice2sms's accessibility service is on (the existing one test, read fail-closed). */
    public static boolean a11yBound(Context ctx) {
        return A11yWarning.isServiceEnabled(ctx, false);
    }

    /** Google Voice installed and enabled. */
    public static boolean gvInstalledEnabled(Context ctx) {
        try {
            ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(GV_PACKAGE, 0);
            return ai != null && ai.enabled;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Version breaker (R6). nc-route stub: false, since nothing counts layout fallbacks before the
     * driver lands; nc-driver-android replaces it with DriverBreaker.tripped over the
     * {@link NativeComposePrefs#DIAG_FILE} counters and the installed GV versionCode.
     */
    public static boolean breakerTripped(Context ctx) {
        return false;
    }
}
