package com.voice2sms;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import com.voice2sms.autosend.AutoSendNotices;
import com.voice2sms.autosend.AutoSendPending;
import com.voice2sms.nativecompose.NativeComposeLauncher;
import com.voice2sms.nativecompose.NativeComposePrefs;
import com.voice2sms.nativecompose.NativeRoute;
import com.voice2sms.telegram.TelegramNotices;
import com.voice2sms.telegram.TelegramRouting;
import com.voice2sms.telegram.TelegramSendSession;
import com.voice2sms.wear.WearSmsListenerService;

/**
 * Transparent activity that handles sms:/smsto: intents.
 * When launched from home screen (MAIN action), shows a prompt to set as default SMS app.
 * When launched via SMS intent, parses recipient + body and forwards to GVoiceWebViewActivity.
 */
public class SmsHandlerActivity extends Activity {

    private static final String TAG = "Voice2SMS";
    private static final int REQUEST_DEFAULT_SMS = 1001;

    /** Extra: skip the WebView review step and auto-send. Forwarded to GVoiceWebViewActivity. */
    public static final String EXTRA_FORCE_AUTO_SEND = "force_auto_send";

    /**
     * Timestamp of the last SENDTO intent received. Used by
     * GeminiSmsInterceptService to avoid double-firing when the Edit
     * button already sent a SENDTO intent to us.
     */
    static volatile long lastSendtoTimestamp = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent intent = getIntent();
        String action = intent.getAction();

        if (Intent.ACTION_MAIN.equals(action)) {
            handleLauncherStart();
        } else if (Intent.ACTION_SENDTO.equals(action) || Intent.ACTION_VIEW.equals(action)) {
            handleSmsIntent(intent);
        } else if (Intent.ACTION_SEND.equals(action)) {
            handleShareIntent(intent);
        } else {
            // Unknown action — just open GV web
            launchWebView(null, null);
        }
    }

    private void handleLauncherStart() {
        // First launch? Show setup wizard
        boolean setupDone = getSharedPreferences("voice2sms", MODE_PRIVATE)
                .getBoolean("setup_completed", false);
        if (!setupDone) {
            startActivity(new Intent(this, SetupActivity.class));
            finish();
            return;
        }

        // Offer to become default SMS app
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = getSystemService(RoleManager.class);
            if (roleManager != null && !DefaultSms.isDefault(this)) {
                Intent roleIntent = roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS);
                startActivityForResult(roleIntent, REQUEST_DEFAULT_SMS);
                return;
            }
        }

        // Already default or old Android — open settings
        Intent settingsIntent = new Intent(this, SettingsActivity.class);
        startActivity(settingsIntent);
        finish();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_DEFAULT_SMS) {
            if (resultCode == RESULT_OK) {
                Toast.makeText(this, "Voice2SMS set as default SMS app", Toast.LENGTH_SHORT).show();
            }
            Intent settingsIntent = new Intent(this, SettingsActivity.class);
            startActivity(settingsIntent);
            finish();
        }
    }

    private void handleSmsIntent(Intent intent) {
        // Record timestamp so AccessibilityService can avoid double-fire
        lastSendtoTimestamp = System.currentTimeMillis();
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "SmsHandler intent: action=" + intent.getAction()
                    + ", data=" + intent.getData());
        }

        Uri data = intent.getData();
        String recipient = null;
        String body = null;

        if (data != null) {
            // Parse phone number from URI: sms:+15551234567 or smsto:+15551234567
            // Some callers use '&' instead of '?' (e.g. sms:+1234&body=Hello)
            String ssp = data.getSchemeSpecificPart();
            if (ssp != null) {
                // Strip query params at '?' or '&', whichever comes first
                int qIdx = ssp.indexOf('?');
                int aIdx = ssp.indexOf('&');
                int sepIdx = -1;
                if (qIdx >= 0 && aIdx >= 0) sepIdx = Math.min(qIdx, aIdx);
                else if (qIdx >= 0) sepIdx = qIdx;
                else if (aIdx >= 0) sepIdx = aIdx;
                if (sepIdx >= 0) {
                    ssp = ssp.substring(0, sepIdx);
                }
                recipient = ssp.trim();
                if (recipient.isEmpty()) {
                    recipient = null;
                }
            }

            // Try to get body from URI query param.
            // sms:/smsto: URIs are opaque (not hierarchical), so getQueryParameter()
            // throws UnsupportedOperationException. Parse manually for opaque URIs.
            if (data.isHierarchical()) {
                String queryBody = data.getQueryParameter("body");
                if (queryBody != null) {
                    body = queryBody;
                }
            } else {
                // Opaque URI, e.g. smsto:+1234?body=Hello
                body = SmsUriBody.parse(data.getEncodedSchemeSpecificPart());
                if (BuildConfig.DEBUG && body != null) Log.d(TAG, "Parsed body from opaque URI");
            }
        }

        // Fallback: body from intent extras
        if (body == null) {
            body = intent.getStringExtra("sms_body");
        }
        if (body == null) {
            body = intent.getStringExtra(Intent.EXTRA_TEXT);
        }

        if (BuildConfig.DEBUG) Log.d(TAG, "SmsHandler: recipient=" + recipient
                + ", body=" + (body != null ? "[present]" : "null"));
        if (routeToTelegram(recipient, body)) {
            finish();
            return;
        }
        launchWebView(recipient, body);
    }

    /**
     * Sends to Telegram when the number has a Telegram route. Also stops
     * placeholder numbers (555-01xx, used for Telegram group contacts) from
     * ever reaching Google Voice. Returns true when the message was handled here.
     */
    private boolean routeToTelegram(String recipient, String body) {
        if (recipient == null) return false;
        // A watch reply is meant to send on its own with the phone in a pocket; Telegram would wait
        // for a tap nobody makes. So the "people on Telegram" switch skips it (listed numbers and
        // placeholder chats still go to Telegram).
        boolean fromWatch = getIntent().hasExtra(WearSmsListenerService.EXTRA_WEAR_REQUEST_ID);
        // "Send as text" on a Telegram notice: open this one message in Google Voice for review.
        boolean asText = getIntent().hasCategory(TelegramNotices.CATEGORY_AS_TEXT);
        TelegramRouting.Decision to = TelegramRouting.forNumber(this, recipient,
                TelegramRouting.allowsPeople(fromWatch, asText, body));
        if (to.target == TelegramRouting.Target.GOOGLE_VOICE) {
            if (asText) {
                TelegramSendSession.stopFor(recipient, body);
                TelegramNotices.cancel(this, recipient, body);
            }
            return false;
        }
        boolean noticed;
        if (to.target == TelegramRouting.Target.PLACEHOLDER) {
            noticed = notSent(recipient, body, recipient + " is a placeholder number with no Telegram route.");
        } else if (to.target == TelegramRouting.Target.ROUTED_IN_LIST) {
            noticed = notSent(recipient, body, "One of the recipients goes to Telegram. Send to each one separately.");
        } else if (to.target == TelegramRouting.Target.CONTACT_PROBLEM) {
            noticed = notSent(recipient, body, to.problem);
        } else if (to.target == TelegramRouting.Target.NO_TELEGRAM) {
            noticed = notSent(recipient, body, "Telegram isn't installed.");
        } else {
            // The message is handed off: consume Gemini's cached copy (if it matches) so a later
            // Send tap can't repeat it.
            GeminiSmsInterceptService.onReviewSendto(recipient, body);
            // Settle a pending auto-send notice for this compose, as the Google Voice path does.
            AutoSendPending.onReviewTap(this, getIntent());
            noticed = TelegramSendSession.start(this, to.route, body);
        }
        // The notice above replaces the watch's own. Only for our own intent: this activity is
        // exported, and another app must not take a watch notice down.
        if (noticed && AutoSendAuth.isAuthorized(getIntent())) {
            String wearId = getIntent().getStringExtra("wear_request_id");
            if (wearId != null) {
                AutoSendNotices.cancel(this, WearSmsListenerService.notificationIdFor(wearId));
            }
        }
        return true;
    }

    /** Toast plus a notice that keeps the message; false when the notice can't be shown. */
    private boolean notSent(String recipient, String body, String why) {
        Toast.makeText(this, "Not sent. " + why, Toast.LENGTH_LONG).show();
        return TelegramNotices.notSent(this, recipient, body, why);
    }

    private void handleShareIntent(Intent intent) {
        String body = intent.getStringExtra(Intent.EXTRA_TEXT);
        launchWebView(null, body);
    }

    private void launchWebView(String recipient, String body) {
        Intent webIntent = new Intent(this, GVoiceWebViewActivity.class);
        if (recipient != null) {
            webIntent.putExtra("recipient", recipient);
        }
        if (body != null) {
            webIntent.putExtra("body", body);
        }
        Intent src = getIntent();
        // This activity is exported: force_auto_send counts only with this process's
        // AutoSendAuth token (Gemini, Wear, RESPOND_VIA_MESSAGE). Any other caller's flag is
        // dropped and the compose opens in review mode.
        boolean autoSend = AutoSendAuth.isAuthorized(src);
        AutoSendAuth.strip(src);
        if (autoSend) {
            webIntent.putExtra(EXTRA_FORCE_AUTO_SEND, true);
            AutoSendAuth.attach(webIntent);
            // Phase 2.1 (R10): no "Sent" before launching; the WebView posts it after the click.
            // The Wear request id lets the countdown replace Wear's pre-launch notification.
            String wearRequestId = src.getStringExtra("wear_request_id");
            if (wearRequestId != null) webIntent.putExtra("wear_request_id", wearRequestId);
        }
        // R12a: a review sms:/smsto: carrying Gemini's cached recipient and body (Modify/Edit)
        // consumes that cache so its watchdog can't auto-send the unedited text.
        if (!autoSend && isReviewEntry(src)) {
            GeminiSmsInterceptService.onReviewSendto(recipient, body);
        }
        // R12: a Review/Edit tap from an auto-send notice settles its marker.
        AutoSendPending.onReviewTap(this, src);
        // R2: after the AutoSendAuth check, route review composes to the native GV app when the
        // user chose it and every precondition holds. Auto-sends always stay here (D63, F23).
        NativeRoute.Decision route = NativeRoute.decide(nativeRouteInput(src, recipient, body));
        if (BuildConfig.DEBUG) Log.d(TAG, "SmsHandler route: " + route);
        if (route.kind == NativeRoute.Kind.NATIVE) {
            NativeComposeLauncher.start(this, route.e164, body, recipient);
            finish();
            return;
        }
        if (route.toastUser) {
            String text = NativeRoute.toastText(route.reason);
            if (text != null) Toast.makeText(getApplicationContext(), text, Toast.LENGTH_LONG).show();
        }
        startActivity(webIntent);
        finish();
    }

    /**
     * Inputs of {@link NativeRoute#decide}. Device probes run only when native is chosen, so the
     * WebView-only path does no extra work. Scheduled sends never enter this activity (they open
     * GVoiceWebViewActivity directly), so {@code scheduled} stays false here.
     */
    private NativeRoute.Input nativeRouteInput(Intent src, String recipient, String body) {
        NativeRoute.Input in = new NativeRoute.Input();
        in.openIn = NativeComposePrefs.getOpenIn(this);
        boolean forceExtra;
        try {
            // F23: presence alone, valid token or not.
            forceExtra = src.hasExtra(EXTRA_FORCE_AUTO_SEND);
        } catch (RuntimeException e) {
            forceExtra = true; // unreadable extras: keep it on the WebView path
        }
        in.hasForceAutoSendExtra = forceExtra;
        in.scheduled = false;
        in.reviewEntry = isReviewEntry(src);
        in.recipients = recipient == null ? null : recipient.split("[,;]");
        in.body = body;
        if (NativeComposePrefs.NATIVE.equals(in.openIn)) {
            in.screenOn = NativeComposeLauncher.screenOn(this);
            in.unlocked = NativeComposeLauncher.unlocked(this);
            in.a11yBound = NativeComposeLauncher.a11yBound(this);
            in.gvInstalledEnabled = NativeComposeLauncher.gvInstalledEnabled(this);
            in.account = NativeComposePrefs.getAccount(this);
            in.breakerTripped = NativeComposeLauncher.breakerTripped(this);
        }
        return in;
    }

    /** sms:/smsto: VIEW or SENDTO (links, Gemini Modify/Edit). Shares and mms: are not. */
    private static boolean isReviewEntry(Intent src) {
        String action = src.getAction();
        if (!Intent.ACTION_SENDTO.equals(action) && !Intent.ACTION_VIEW.equals(action)) return false;
        Uri data = src.getData();
        String scheme = data == null ? null : data.getScheme();
        return "sms".equalsIgnoreCase(scheme) || "smsto".equalsIgnoreCase(scheme);
    }
}
