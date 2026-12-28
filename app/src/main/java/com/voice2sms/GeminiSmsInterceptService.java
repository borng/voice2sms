package com.voice2sms;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.preference.PreferenceManager;

import com.voice2sms.autosend.GeminiCachePolicy;
import com.voice2sms.nativecompose.NativeComposeDriver;
import com.voice2sms.sendlater.voice.logic.VoiceScreenSignature;
import com.voice2sms.sendlater.voice.overlay.VoiceOverlayController;
import com.voice2sms.telegram.TelegramSendSession;

import android.widget.Toast;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Monitors Gemini's SMS compose overlay and intercepts the Send button tap.
 *
 * Strategy (OD106, v2.1.1):
 *   - CACHE phone+body while the SMS card is on screen (Send button + a +number line;
 *     TYPE_WINDOW_STATE_CHANGED and TYPE_WINDOW_CONTENT_CHANGED)
 *   - Send tap (matched by resource id) fires the intent with the cached or scanned data
 *   - Voice "Yes" is NOT intercepted (OD107): Gemini closes the card exactly as Back or Home
 *     would, and its failed-send message stays inside its own window. A card that goes away
 *     never sends; the user taps Send.
 *   - Modify sends its own review SENDTO, which consumes the cache (R12a)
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
        TelegramSendSession.setService(this);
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
            // OD107: nothing here sends. Gemini's failed send after a voice "Yes" is text inside
            // its own window, not a toast, so voice "Yes" is not intercepted; tap Send instead.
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

        // A Telegram send in progress watches Telegram's screens (see TelegramSendSession).
        // After the overlay forwarding above, so the Send Later overlay still sees Telegram windows.
        if (TelegramSendSession.isTelegramPackage(eventPkg)) {
            TelegramSendSession.onTelegramEvent(event);
            return;
        }

        // For non-Gemini packages, only handle notifications (above)
        if (eventPkg != null && !GEMINI_PACKAGE.equals(eventPkg.toString())) {
            return;
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence className = event.getClassName();
            if (BuildConfig.DEBUG) Log.d(TAG, "WINDOW_STATE_CHANGED: class=" + className
                    + " cached=" + hasCachedSmsData());
            // OD106/OD107: a card that goes away never sends by itself.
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
        } else if (BuildConfig.DEBUG) {
            // OD106: a null-source click is never treated as Send (Modify and other card buttons
            // can arrive this way); only the Send button's resource id sends.
            Log.d(TAG, "Null-source click, class=" + event.getClassName()
                    + " cached=" + hasCachedSmsData());
        }

        if (isSmsCardSend) {
            handleSendTap();
        }
    }

    /**
     * OD108: a Send tap sends the card on screen at that moment; the cache only when the card has
     * already left Gemini's window (see {@link GeminiCardPolicy#sendSource}).
     */
    private void handleSendTap() {
        LiveCard live = readGeminiCard();
        GeminiCardPolicy.TapSource from = GeminiCardPolicy.sendSource(
                live != null, live != null && live.sendButton, live != null && live.data != null,
                hasCachedSmsData());
        Log.d(TAG, "Send tap: source=" + from);
        if (from == GeminiCardPolicy.TapSource.NONE && live != null && live.ourCard) {
            // Gemini can't text by itself here, so without this the message vanishes silently.
            Toast.makeText(this, "Not sent. Voice2SMS couldn't read Gemini's card for sure. Ask again in a new chat.",
                    Toast.LENGTH_LONG).show();
        }
        if (from == GeminiCardPolicy.TapSource.LIVE) {
            fireSendIntent(live.data[0], live.data[1]);
        } else if (from == GeminiCardPolicy.TapSource.CACHE) {
            fireSendIntent(cachedPhone, cachedBody);
        }
        clearSmsCache();
    }

    /** Gemini's window as one read: its Send button, and the card's phone + body if an SMS card. */
    private static final class LiveCard {
        final boolean sendButton;
        final String[] data;
        /** The card carries our own label: an SMS card, whether or not its number could be read. */
        final boolean ourCard;
        LiveCard(boolean sendButton, String[] data, boolean ourCard) {
            this.sendButton = sendButton;
            this.data = data;
            this.ourCard = ourCard;
        }
    }

    /**
     * Reads the active window only when it is Gemini's own (OD108: never another app's views,
     * whatever ids they carry). Null when there is no readable Gemini window.
     */
    private LiveCard readGeminiCard() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        try {
            CharSequence pkg = root.getPackageName();
            if (pkg == null || !GEMINI_PACKAGE.contentEquals(pkg)) return null;
            // OD106: Gemini 17.78+ has no card title; the card is its Send button plus a +number.
            List<AccessibilityNodeInfo> sendNodes =
                    root.findAccessibilityNodeInfosByViewId(RES_SEND_BUTTON);
            boolean sendButton = !sendNodes.isEmpty();
            for (AccessibilityNodeInfo n : sendNodes) n.recycle();
            if (!sendButton) return new LiveCard(false, null, false);
            List<String> texts = cardTexts(root);
            String[] data = GeminiCardPolicy.isSmsCard(true, texts) ? pickPhoneAndBody(texts) : null;
            return new LiveCard(true, data, GeminiCardPolicy.isOurCard(texts));
        } finally {
            root.recycle();
        }
    }

    /**
     * Scans Gemini's window for an SMS compose card and caches its phone + body. A scan of
     * Gemini's window that shows no SMS card drops the cache (OD108).
     */
    private void tryCacheSmsCardData() {
        LiveCard live = readGeminiCard();
        if (live != null && live.data != null) {
            cachedPhone = live.data[0];
            cachedBody = live.data[1];
            cachedTimestamp = System.currentTimeMillis();
            if (BuildConfig.DEBUG) Log.d(TAG, "Cached SMS card: phone=" + cachedPhone
                    + " body=" + cachedBody);
        } else if (GeminiCardPolicy.clearCacheOnScan(live != null, live != null && live.data != null) && hasCachedSmsData()) {
            Log.d(TAG, "Gemini window shows no SMS card: cache dropped");
            clearSmsCache();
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
     * The card's assistant_robin_action_card_text lines, in traversal order.
     *
     * The assistant_robin_action_card_text nodes appear in traversal order:
     *   [0] "Voice2SMS"              (app name)
     *   [1] "Jane Doe"              (contact name)
     *   [2] "Mobile . +15551234567"  (phone — matched by regex)
     *   [3] "Hello"                  (body — first text after phone)
     */
    private static List<String> cardTexts(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> textNodes =
                root.findAccessibilityNodeInfosByViewId(RES_ACTION_CARD_TEXT);
        List<String> texts = new java.util.ArrayList<>();
        for (AccessibilityNodeInfo node : textNodes) {
            CharSequence text = node.getText();
            texts.add(text != null ? text.toString() : null);
        }
        for (AccessibilityNodeInfo n : textNodes) n.recycle();
        return texts;
    }

    /**
     * Picks [phoneNumber, messageBody] from {@link #cardTexts}. A number as the card's heading is
     * the recipient ({@link GeminiCardPolicy#readNumberCard}); otherwise the first text holding a +number is the phone;
     * the body is the first later text that holds no phone number. Gemini's card can show the
     * number twice (title and subtitle when there is no contact name, 2026-12 layout); the second
     * copy must never become the body (deliver, S22 AC8).
     */
    static String[] pickPhoneAndBody(List<String> texts) {
        String[] card = GeminiCardPolicy.readNumberCard(texts);
        if (card == GeminiCardPolicy.UNREADABLE) return null;
        if (card != null) return card;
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
    }

    /**
     * R12a (OD88): a review SENDTO reached SmsHandlerActivity. If it carries the cached recipient
     * and body (Gemini's Modify/Edit), consume the cache so the unedited text
     * isn't sent by a later tap. Called on the main thread; a no-op when the service isn't running.
     */
    static void onReviewSendto(String recipient, String body) {
        GeminiSmsInterceptService svc = instance;
        if (svc == null) return;
        svc.consumeCacheOnReview(recipient, body);
    }

    private void consumeCacheOnReview(String recipient, String body) {
        if (!GeminiCachePolicy.consumeOnReview(cachedPhone, cachedBody, recipient, body)) return;
        Log.d(TAG, "Review SENDTO matches Gemini cache: consumed");
        clearSmsCache();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        TelegramSendSession.setService(null);
        return super.onUnbind(intent);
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
