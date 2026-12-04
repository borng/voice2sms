package com.voice2sms;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.preference.PreferenceManager;

import com.voice2sms.autosend.GeminiCachePolicy;
import com.voice2sms.nativecompose.NativeComposeDriver;
import com.voice2sms.sendlater.voice.logic.VoiceScreenSignature;
import com.voice2sms.sendlater.voice.overlay.VoiceOverlayController;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Monitors Gemini's SMS compose overlay and intercepts the Send button tap.
 *
 * Strategy (revised after testing):
 *   - The SMS card Send button returns null source on TYPE_VIEW_CLICKED
 *   - So we CACHE phone+body when the SMS card appears (TYPE_WINDOW_STATE_CHANGED
 *     and TYPE_WINDOW_CONTENT_CHANGED)
 *   - When a null-source Button click occurs with cached data, we fire the intent
 *
 * Requires one-time ADB setup to block Gemini's direct SMS:
 *   adb shell pm revoke com.google.android.googlequicksearchbox android.permission.SEND_SMS
 *   adb shell pm set-permission-flags ... android.permission.SEND_SMS user-fixed
 *   adb shell appops set com.google.android.googlequicksearchbox SEND_SMS ignore
 */
public class GeminiSmsInterceptService extends AccessibilityService {

    private static final String TAG = "Voice2SMS";
    private static final String GEMINI_PACKAGE = "com.google.android.googlequicksearchbox";

    // Resource IDs from Gemini's FloatyActivity
    private static final String RES_SEND_BUTTON =
            GEMINI_PACKAGE + ":id/assistant_robin_lockscreen_compatible_action_card_button_element";
    private static final String RES_TITLE_TEXT =
            GEMINI_PACKAGE + ":id/assistant_robin_floaty_title_text";
    private static final String RES_ACTION_CARD_TEXT =
            GEMINI_PACKAGE + ":id/assistant_robin_action_card_text";

    private static final Pattern PHONE_PATTERN = Pattern.compile("\\+\\d{10,}");
    private static final long CACHE_TTL_MS = 60_000; // 1 minute

    // Cached SMS card data — populated when the card appears,
    // consumed when Send is tapped
    private String cachedPhone = null;
    private String cachedBody = null;
    private long cachedTimestamp = 0;
    private long lastScanTimestamp = 0;
    private static final long SCAN_THROTTLE_MS = 500;

    // Watchdog: fires if cache is populated but no click/SENDTO consumed it
    private final Handler watchdogHandler = new Handler(Looper.getMainLooper());
    private static final long WATCHDOG_DELAY_MS = 4000; // 4 seconds after last cache update
    private final Runnable watchdogRunnable = this::checkVoiceConfirmPath;

    // Send Later on the native Google Voice thread screen (A3: same service, same toggle).
    // Has its own debounce; never touches the Gemini cache or scan throttle.
    private final VoiceOverlayController voiceOverlay = new VoiceOverlayController();

    // R12a: the connected instance, so SmsHandlerActivity's review SENDTO can consume the cache.
    // Main thread only (set in onServiceConnected, cleared in onDestroy).
    private static GeminiSmsInterceptService instance;

    @Override
    public void onServiceConnected() {
        instance = this;
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPE_VIEW_CLICKED
                | AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                | AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        // Monitor all packages so we can catch Toast/notification from SMS failure
        info.packageNames = null;
        info.flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        info.notificationTimeout = 100;
        setServiceInfo(info);
        Log.d(TAG, "GeminiSmsInterceptService connected");
        voiceOverlay.attach(this);
        // Native compose (R3): the driver acts only while a drive it registered is live.
        NativeComposeDriver.get().attach(this);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        int eventType = event.getEventType();
        CharSequence eventPkg = event.getPackageName();

        // Log all notification events (from any package) for diagnostics
        if (eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            // I7: notification text (incoming SMS bodies from Voice and any other app) is
            // debug-only.
            if (BuildConfig.DEBUG) Log.d(TAG, "NOTIFICATION: pkg=" + eventPkg
                    + " text=" + event.getText()
                    + " class=" + event.getClassName()
                    + " cached=" + hasCachedSmsData());
            // If we see a Toast/notification while SMS data is cached,
            // Gemini likely tried SmsManager and got denied.
            // Fire our intent to handle it.
            if (hasCachedSmsData() && GEMINI_PACKAGE.equals(
                    eventPkg != null ? eventPkg.toString() : "")) {
                long msSinceSendto = System.currentTimeMillis()
                        - SmsHandlerActivity.lastSendtoTimestamp;
                if (msSinceSendto > 2000) {
                    Log.d(TAG, "Gemini notification with cached data — voice confirm path");
                    fireSendIntent(cachedPhone, cachedBody);
                    clearSmsCache();
                }
            }
            return;
        }

        // Native compose (R3): a cheap no-op unless a drive is live; it never consumes the event.
        NativeComposeDriver.get().onEvent(event);

        // Send Later (A3): Google Voice events go to the overlay controller, which only debounces
        // here. Other packages' window changes are forwarded only while an overlay is up, so it
        // can be removed when Voice leaves the screen.
        if (eventPkg != null && VoiceScreenSignature.VOICE_PACKAGE.contentEquals(eventPkg)) {
            voiceOverlay.onEvent(event);
        } else if (voiceOverlay.isShowing()) {
            voiceOverlay.onForeignEvent(event);
        }

        // For non-Gemini packages, only handle notifications (above)
        if (eventPkg != null && !GEMINI_PACKAGE.equals(eventPkg.toString())) {
            return;
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence className = event.getClassName();
            if (BuildConfig.DEBUG) Log.d(TAG, "WINDOW_STATE_CHANGED: class=" + className
                    + " cached=" + hasCachedSmsData());
            // If the Gemini overlay dismisses while we have cached SMS data
            // and no recent SENDTO (i.e. Edit button wasn't tapped), this
            // likely means voice-confirm "Yes" triggered SmsManager directly.
            // Fire our intent to catch that path.
            if (hasCachedSmsData()) {
                long msSinceSendto = System.currentTimeMillis()
                        - SmsHandlerActivity.lastSendtoTimestamp;
                if (msSinceSendto > 2000) {
                    // Check if the SMS card is still visible
                    AccessibilityNodeInfo root = getRootInActiveWindow();
                    boolean cardStillVisible = false;
                    if (root != null) {
                        try {
                            List<AccessibilityNodeInfo> titleNodes =
                                    root.findAccessibilityNodeInfosByViewId(RES_TITLE_TEXT);
                            for (AccessibilityNodeInfo n : titleNodes) {
                                CharSequence t = n.getText();
                                if (t != null && (t.toString().contains("Text")
                                        || t.toString().contains("SMS")
                                        || t.toString().contains("Message"))) {
                                    cardStillVisible = true;
                                }
                                n.recycle();
                            }
                        } finally {
                            root.recycle();
                        }
                    }
                    Log.d(TAG, "Card still visible: " + cardStillVisible);
                    if (!cardStillVisible) {
                        Log.d(TAG, "SMS card disappeared with cached data — voice confirm path");
                        fireSendIntent(cachedPhone, cachedBody);
                        clearSmsCache();
                        return;
                    }
                }
            }
            // Fall through to cache scan
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            // Throttle scans — content changes fire rapidly
            long now = System.currentTimeMillis();
            if (now - lastScanTimestamp < SCAN_THROTTLE_MS) return;
            lastScanTimestamp = now;
            tryCacheSmsCardData();
            return;
        }

        if (eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) return;

        AccessibilityNodeInfo source = event.getSource();
        boolean isSmsCardSend = false;

        if (source != null) {
            try {
                String resourceId = source.getViewIdResourceName();
                CharSequence contentDesc = source.getContentDescription();
                CharSequence text = source.getText();
                if (BuildConfig.DEBUG) Log.d(TAG, "Click: resId=" + resourceId
                        + " desc=" + contentDesc
                        + " text=" + text);

                // Match the SMS card Send button by resource ID only.
                // Do NOT match by content-desc alone — the chat input also
                // has a "Send" button (assistant_robin_send_icon_button).
                // Do NOT use null-source fallback — the Edit/Modify button
                // also produces null source, and its SENDTO intent already
                // routes through SmsHandlerActivity.
                if (RES_SEND_BUTTON.equals(resourceId)) {
                    isSmsCardSend = true;
                    Log.d(TAG, "Send button matched by resource ID");
                }
            } finally {
                source.recycle();
            }
        } else {
            // Null source — could be the Send OR Edit button.
            // Guard: if SmsHandlerActivity just received a SENDTO (within 2s),
            // the Edit button already handled it — skip to avoid double-fire.
            CharSequence className = event.getClassName();
            long msSinceSendto = System.currentTimeMillis()
                    - SmsHandlerActivity.lastSendtoTimestamp;
            if ("android.widget.Button".equals(className != null ? className.toString() : "")
                    && hasCachedSmsData()
                    && msSinceSendto > 2000) {
                isSmsCardSend = true;
                Log.d(TAG, "Null-source Button click with cached data, no recent SENDTO ("
                        + msSinceSendto + "ms ago) — treating as Send");
            } else {
                Log.d(TAG, "Null-source click, class=" + className
                        + " cached=" + hasCachedSmsData()
                        + " msSinceSendto=" + msSinceSendto);
            }
        }

        if (isSmsCardSend) {
            if (hasCachedSmsData()) {
                if (BuildConfig.DEBUG) Log.d(TAG, "Firing with cached data: phone=" + cachedPhone
                        + " body=" + cachedBody);
                fireSendIntent(cachedPhone, cachedBody);
                clearSmsCache();
            } else {
                // No cached data — try reading the tree right now
                Log.d(TAG, "Send matched but no cached data — scanning tree directly");
                handleSendButtonFromTree();
            }
        } else if (source == null
                && "android.widget.Button".equals(
                        event.getClassName() != null ? event.getClassName().toString() : "")
                && !isSmsCardSend) {
            // Null-source Button click that wasn't matched above — try scanning
            // the tree as last resort (the card might still be visible)
            long msSinceSendto = System.currentTimeMillis()
                    - SmsHandlerActivity.lastSendtoTimestamp;
            if (msSinceSendto > 2000) {
                Log.d(TAG, "Last-resort scan for null-source Button click");
                handleSendButtonFromTree();
            }
        }
    }

    /**
     * Scans the current window for an SMS compose card. If found, caches
     * the phone number and message body for use when Send is tapped.
     */
    private void tryCacheSmsCardData() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;

        try {
            // Look for a title that indicates SMS/text
            List<AccessibilityNodeInfo> titleNodes =
                    root.findAccessibilityNodeInfosByViewId(RES_TITLE_TEXT);
            if (titleNodes.isEmpty()) return;

            CharSequence titleText = titleNodes.get(0).getText();
            for (AccessibilityNodeInfo n : titleNodes) n.recycle();

            if (titleText == null) return;
            String title = titleText.toString();

            // Match various SMS-related titles Gemini shows
            boolean isSmsCard = title.contains("Text Message")
                    || title.contains("Text")
                    || title.contains("SMS")
                    || title.contains("Message");

            if (!isSmsCard) return;

            // Extract phone + body
            String[] data = extractPhoneAndBody(root);
            if (data != null && data[0] != null) {
                cachedPhone = data[0];
                cachedBody = data[1];
                cachedTimestamp = System.currentTimeMillis();
                if (BuildConfig.DEBUG) Log.d(TAG, "Cached SMS card: title=\"" + title
                        + "\" phone=" + cachedPhone + " body=" + cachedBody);
                // Reset watchdog — fires WATCHDOG_DELAY_MS after last cache update.
                // If voice "Yes" triggers SmsManager (which produces no accessibility
                // events), the watchdog will detect the card is gone and fire our intent.
                watchdogHandler.removeCallbacks(watchdogRunnable);
                watchdogHandler.postDelayed(watchdogRunnable, WATCHDOG_DELAY_MS);
            }
        } finally {
            root.recycle();
        }
    }

    /**
     * Fallback: reads the tree directly when we caught a Send click
     * but have no cached data.
     */
    private void handleSendButtonFromTree() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            Log.w(TAG, "No root window available");
            return;
        }

        try {
            String[] extracted = extractPhoneAndBody(root);
            if (extracted == null || extracted[0] == null) {
                Log.w(TAG, "Could not extract phone number from Gemini UI");
                return;
            }
            fireSendIntent(extracted[0], extracted[1]);
        } finally {
            root.recycle();
        }
    }

    private void fireSendIntent(String phoneNumber, String messageBody) {
        if (BuildConfig.DEBUG) Log.d(TAG, "Intercepted SMS: phone=" + phoneNumber
                + ", body=" + (messageBody != null ? "[present]" : "null"));

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        boolean autoSend = prefs.getBoolean("gemini_auto_send", true);

        StringBuilder uriStr = new StringBuilder("smsto:");
        uriStr.append(Uri.encode(phoneNumber));
        if (messageBody != null) {
            uriStr.append("?body=");
            uriStr.append(Uri.encode(messageBody));
        }

        Intent sendIntent = new Intent(Intent.ACTION_SENDTO);
        sendIntent.setData(Uri.parse(uriStr.toString()));
        // Package-scoped: the auto-send token must never reach another SENDTO handler.
        sendIntent.setPackage(getPackageName());
        if (autoSend) {
            sendIntent.putExtra("force_auto_send", true);
            AutoSendAuth.attach(sendIntent);
        }
        sendIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(sendIntent);

        Log.d(TAG, "Launched Voice2SMS: auto_send=" + autoSend);
    }

    /**
     * Extracts [phoneNumber, messageBody] from Gemini's SMS compose card.
     *
     * The assistant_robin_action_card_text nodes appear in traversal order:
     *   [0] "Voice2SMS"              (app name)
     *   [1] "Jane Doe"              (contact name)
     *   [2] "Mobile . +15551234567"  (phone — matched by regex)
     *   [3] "Hello"                  (body — first text after phone)
     */
    private String[] extractPhoneAndBody(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> textNodes =
                root.findAccessibilityNodeInfosByViewId(RES_ACTION_CARD_TEXT);
        List<String> texts = new java.util.ArrayList<>();
        for (AccessibilityNodeInfo node : textNodes) {
            CharSequence text = node.getText();
            texts.add(text != null ? text.toString() : null);
        }
        for (AccessibilityNodeInfo n : textNodes) n.recycle();
        return pickPhoneAndBody(texts);
    }

    /**
     * Pure core of {@link #extractPhoneAndBody}: the first text holding a +number is the phone;
     * the body is the first later text that holds no phone number. Gemini's card can show the
     * number twice (title and subtitle when there is no contact name, 2026-12 layout); the second
     * copy must never become the body (deliver, S22 AC8).
     */
    static String[] pickPhoneAndBody(List<String> texts) {
        String phoneNumber = null;
        String messageBody = null;
        for (String textStr : texts) {
            if (textStr == null) continue;
            Matcher m = PHONE_PATTERN.matcher(textStr);
            if (phoneNumber == null) {
                if (m.find()) phoneNumber = m.group();
            } else if (messageBody == null && !m.find()) {
                messageBody = textStr;
            }
        }
        if (phoneNumber == null) return null;
        return new String[]{phoneNumber, messageBody};
    }

    private boolean hasCachedSmsData() {
        return cachedPhone != null
                && (System.currentTimeMillis() - cachedTimestamp) < CACHE_TTL_MS;
    }

    private void clearSmsCache() {
        cachedPhone = null;
        cachedBody = null;
        cachedTimestamp = 0;
        watchdogHandler.removeCallbacks(watchdogRunnable);
    }

    /**
     * Watchdog: fires WATCHDOG_DELAY_MS after the last cache update.
     * If cache is still populated (no click handler consumed it),
     * check whether the SMS card is still visible. If gone, the user
     * likely voice-confirmed "Yes" and Gemini tried SmsManager (blocked).
     * Fire our intent to handle it.
     */
    private void checkVoiceConfirmPath() {
        if (!hasCachedSmsData()) {
            Log.d(TAG, "Watchdog: cache already consumed, skipping");
            return;
        }

        long msSinceSendto = System.currentTimeMillis()
                - SmsHandlerActivity.lastSendtoTimestamp;
        if (msSinceSendto <= 2000) {
            Log.d(TAG, "Watchdog: recent SENDTO (" + msSinceSendto + "ms ago), skipping");
            return;
        }

        // Check if the SMS card is still visible
        AccessibilityNodeInfo root = getRootInActiveWindow();
        boolean cardStillVisible = false;
        if (root != null) {
            try {
                List<AccessibilityNodeInfo> titleNodes =
                        root.findAccessibilityNodeInfosByViewId(RES_TITLE_TEXT);
                for (AccessibilityNodeInfo n : titleNodes) {
                    CharSequence t = n.getText();
                    if (t != null && (t.toString().contains("Text")
                            || t.toString().contains("SMS")
                            || t.toString().contains("Message"))) {
                        cardStillVisible = true;
                    }
                    n.recycle();
                }
            } finally {
                root.recycle();
            }
        }

        if (BuildConfig.DEBUG) Log.d(TAG, "Watchdog: card visible=" + cardStillVisible);

        if (!cardStillVisible) {
            Log.d(TAG, "Watchdog: SMS card gone with unconsumed cache — voice confirm path");
            fireSendIntent(cachedPhone, cachedBody);
            clearSmsCache();
        } else {
            // Card still visible — user hasn't acted yet, reschedule
            Log.d(TAG, "Watchdog: card still visible, rescheduling");
            watchdogHandler.postDelayed(watchdogRunnable, WATCHDOG_DELAY_MS);
        }
    }

    /**
     * R12a (OD88): a review SENDTO reached SmsHandlerActivity. If it carries the cached recipient
     * and body (Gemini's Modify/Edit), consume the cache and stop the watchdog so the unedited text
     * can't be auto-sent. Called on the main thread; a no-op when the service isn't running.
     */
    static void onReviewSendto(String recipient, String body) {
        GeminiSmsInterceptService svc = instance;
        if (svc == null) return;
        svc.consumeCacheOnReview(recipient, body);
    }

    private void consumeCacheOnReview(String recipient, String body) {
        if (!GeminiCachePolicy.consumeOnReview(cachedPhone, cachedBody, recipient, body)) return;
        Log.d(TAG, "Review SENDTO matches Gemini cache: consumed, watchdog stopped");
        clearSmsCache();
    }

    @Override
    public void onInterrupt() {
        Log.d(TAG, "GeminiSmsInterceptService interrupted");
        voiceOverlay.hideOverlays();
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        NativeComposeDriver.get().detach(this);
        voiceOverlay.detach();
        super.onDestroy();
    }
}
