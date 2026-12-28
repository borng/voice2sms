package com.voice2sms.nativecompose;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.PowerManager;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.pm.PackageInfoCompat;

import com.voice2sms.BuildConfig;
import com.voice2sms.GVoiceWebViewActivity;
import com.voice2sms.sendlater.a11y.A11yWarning;

/**
 * Entry point of the native Google Voice compose (R2 -> R3; OD90), plus the device probes
 * {@code SmsHandlerActivity} feeds {@link NativeRoute.Input}.
 *
 * <p>{@link #start} fires Google Voice's share activity by explicit component ({@code ACTION_SEND
 * text/plain} + body) inside try/catch, then registers the drive with {@link NativeComposeDriver}, which
 * the accessibility service feeds. Any failure to reach GV falls back to today's WebView review compose
 * with the raw recipient, once (R3, R4). {@link #breakerTripped} is the R6 version breaker over the
 * {@link NativeComposePrefs#DIAG_FILE} counters and the installed GV versionCode.
 *
 * <p>Never puts force_auto_send or an AutoSendAuth token on any intent (D63): a native compose is
 * always a review. Nothing here logs the number, the body or the account (R5).
 */
public final class NativeComposeLauncher {

    private static final String TAG = "NativeCompose";

    /** Google Voice's package (also listed in the manifest {@code <queries>}, OD65). */
    public static final String GV_PACKAGE = "com.google.android.apps.googlevoice";
    /** GV's share entry (probe: lands on the account chooser / Select conversation with the body). */
    static final String GV_SHARE_ACTIVITY = "com.google.android.apps.voice.home.androidintents.AndroidIntentActivity";

    private NativeComposeLauncher() {}

    /**
     * Opens the compose for {@code e164} with {@code body} in the native Google Voice app; on any
     * fallback, the WebView review compose for {@code fallbackRecipient} (the raw recipient).
     */
    public static void start(Context ctx, String e164, String body, String fallbackRecipient) {
        NativeComposeDriver driver = NativeComposeDriver.get();
        if (!driver.isAttached()) {
            // The service is not running: nothing could drive GV (R2 checked, but it may have just died).
            fallback(ctx, ShareDriver.Reason.GV_UNAVAILABLE, fallbackRecipient, body);
            return;
        }
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setComponent(new ComponentName(GV_PACKAGE, GV_SHARE_ACTIVITY));
        share.setType("text/plain");
        // No text: GV 2026.12.13 drops an empty or blank share, so share the placeholder (ShareDriver clears it).
        share.putExtra(Intent.EXTRA_TEXT,
                body == null || ShareDriver.normalize(body).isEmpty() ? ShareDriver.PLACEHOLDER : body);
        // MULTIPLE_TASK: a share that timed out can leave GV's account picker open, holding its text. With
        // NEW_TASK alone Android brings that picker to the front and drops this share, so the old text would
        // go to the new recipient. (Not CLEAR_TASK: it could close the conversation the user has open.)
        share.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        try {
            ctx.startActivity(share);
        } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.d(TAG, "GV share not started: " + e.getClass().getSimpleName());
            fallback(ctx, ShareDriver.Reason.GV_UNAVAILABLE, fallbackRecipient, body);
            return;
        }
        driver.begin(ctx, e164, body, fallbackRecipient, NativeComposePrefs.getAccount(ctx));
    }

    /** No drive was registered: open the WebView, toast the reason, count it (R4, R6). */
    private static void fallback(Context ctx, ShareDriver.Reason reason, String fallbackRecipient, String body) {
        openWebView(ctx, fallbackRecipient, body);
        Toast.makeText(ctx.getApplicationContext(), ShareDriver.fallbackToast(reason, false), Toast.LENGTH_LONG).show();
        NativeComposeDriver.recordEnd(ctx.getApplicationContext(), reason, true);
    }

    /** Today's WebView review compose for the raw recipient and body (no force_auto_send, D63). */
    static void openWebView(Context ctx, String fallbackRecipient, String body) {
        Intent web = new Intent(ctx, GVoiceWebViewActivity.class);
        if (fallbackRecipient != null) web.putExtra("recipient", fallbackRecipient);
        if (body != null) web.putExtra("body", body);
        if (!(ctx instanceof Activity)) web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(web);
        } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.d(TAG, "WebView fallback not started: " + e.getClass().getSimpleName());
        }
    }

    /** Installed GV versionCode, or -1 when unknown. */
    static long gvVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(GV_PACKAGE, 0);
            return PackageInfoCompat.getLongVersionCode(pi);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return -1L;
        }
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
     * Version breaker (R6): {@link DriverBreaker#tripped} over the consecutive layout fallbacks and the
     * versionCode they were counted on (both in {@link NativeComposePrefs#DIAG_FILE}) against the
     * installed GV versionCode. Fails open to "not tripped" when either can't be read (the other route
     * checks still apply).
     */
    public static boolean breakerTripped(Context ctx) {
        long current = gvVersionCode(ctx);
        if (current < 0) return false;
        try {
            SharedPreferences p = ctx.getSharedPreferences(NativeComposePrefs.DIAG_FILE, Context.MODE_PRIVATE);
            return DriverBreaker.tripped(p.getInt(NativeComposePrefs.KEY_LAYOUT_FALLBACKS, 0),
                    p.getLong(NativeComposePrefs.KEY_LAYOUT_VERSION, -1L), current);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
