package com.voice2sms.telegram;

import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import com.voice2sms.BuildConfig;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * One message on its way to Telegram. Opens the target chat, then watches
 * Telegram (through Voice2SMS's accessibility service) until the text is in
 * the right chat's message box. The user always taps Send themselves.
 *
 * - People: Telegram's ?text= link fills the message box.
 * - Groups: Telegram ignores ?text= for groups, so we type the text in,
 *   but only after the group's title is on screen (never into another chat)
 *   and only into an empty message box (never over the user's draft).
 * - Telegram's passcode lock swallows a link opened while it is showing.
 *   If the chat isn't up within a few seconds, we toast "unlock Telegram",
 *   and once Telegram is unlocked we open the link again.
 * - After {@link #WAIT_MS} we give up and put the text on the clipboard.
 * - Until the text is in the message box, {@link TelegramNotices} keeps the message.
 *
 * All state lives on the main thread.
 */
public final class TelegramSendSession {

    private static final String TAG = "Voice2SMS";
    /** Play Store build first, then the telegram.org download. */
    static final String[] TELEGRAM_PACKAGES = {"org.telegram.messenger", "org.telegram.messenger.web"};
    /** Wait this long after Telegram's last window event, so a slide animation has finished. */
    private static final long SETTLE_MS = 400;

    static final long WAIT_MS = 90_000;
    private static final long FIRST_CHECK_MS = 3_000;
    private static final long CHECK_EVERY_MS = 1_500;
    private static final long REFIRE_GAP_MS = 4_000;
    private static final int MAX_REFIRES = 6;
    /** Someone the "people on Telegram" switch found may not be reachable there: say so soon. */
    private static final int MAX_REFIRES_FROM_CONTACTS = 2;
    /** Before this long after the link, a group's title may still be the previous chat's. */
    private static final long GROUP_OPEN_MS = 1_000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** Set by the accessibility service while it is connected. */
    private static AccessibilityService service;
    private static TelegramSendSession current;

    private final Context app;
    private final TelegramRoute route;
    private final String body;
    private final String link;
    private final long startedAt;
    private final String telegramPackage;
    private final Runnable settled = () -> evaluate(false);
    private long lastFireAt;
    private static final long QUICK_LOOK_MS = 100;
    private long lastQuickLookAt;
    private int refires;
    private int unlockFires;
    private static final int MAX_UNLOCK_FIRES = 3;
    private int backs;
    private static final int MAX_BACKS = 2;
    private boolean lockToastShown;
    /** Set while a lock is showing; the first unlocked look afterwards may reopen the link. */
    private boolean sawLock;
    private boolean finished;

    private TelegramSendSession(Context app, TelegramRoute route, String body) {
        this.app = app;
        this.route = route;
        this.body = body;
        this.link = TelegramRoutes.linkFor(route, body);
        this.startedAt = System.currentTimeMillis();
        String pkg = installedPackage(app);
        this.telegramPackage = pkg != null ? pkg : TELEGRAM_PACKAGES[0];
    }

    public static void setService(AccessibilityService s) {
        service = s;
    }

    /** True when the Telegram app this feature drives is installed. */
    public static boolean isTelegramInstalled(Context ctx) {
        return installedPackage(ctx) != null;
    }

    /** The installed Telegram build, or null. */
    static String installedPackage(Context ctx) {
        for (String p : TELEGRAM_PACKAGES) {
            if (ctx.getPackageManager().getLaunchIntentForPackage(p) != null) return p;
        }
        return null;
    }

    /** True for an event or window from one of the Telegram builds. */
    public static boolean isTelegramPackage(CharSequence pkg) {
        if (pkg == null) return false;
        for (String p : TELEGRAM_PACKAGES) if (p.contentEquals(pkg)) return true;
        return false;
    }

    /**
     * Starts sending {@code body} to {@code route}. Replaces any session still running. True when a
     * notice keeps the message until its text is in Telegram's message box.
     */
    public static boolean start(Context ctx, TelegramRoute route, String body) {
        TelegramSendSession old = current;
        if (old != null) {
            old.finish();
            // Its message isn't in Telegram yet. The same message again just keeps its notice.
            if (!old.isFor(route, body)) old.notSent("A newer message took over.");
        }
        TelegramSendSession s = new TelegramSendSession(ctx.getApplicationContext(), route, body);
        current = s;
        String number = TelegramRouting.numberOf(route);
        boolean noticed = service == null
                ? TelegramNotices.unconfirmed(s.app, number, body, route.displayName(), route.fromContacts)
                : TelegramNotices.opening(s.app, number, body, route.displayName(), route.fromContacts);

        if (service == null) {
            // Without the accessibility service we can only open the chat, not see whether the text
            // got there: the clipboard and the notice stay as the way back.
            s.copyToClipboard();
            s.toast("Opening " + route.displayName() + " in Telegram." + (body == null || body.isEmpty()
                    ? "" : " Message copied: paste it if it isn't there, then tap Send."));
            s.fire();
            s.finish();
            return noticed;
        }
        s.toast("Opening " + route.displayName() + " in Telegram…");
        s.fire();
        MAIN.postDelayed(s::check, FIRST_CHECK_MS);
        return noticed;
    }

    private boolean isFor(TelegramRoute other, String otherBody) {
        return route.phoneKey.equals(other.phoneKey) && java.util.Objects.equals(body, otherBody);
    }

    /** The user chose to text this message instead: stop trying to open it in Telegram. */
    public static void stopFor(String number, String body) {
        TelegramSendSession s = current;
        if (s != null && s.route.phoneKey.equals(PhoneKey.of(number))
                && java.util.Objects.equals(s.body, body)) s.finish();
    }

    private void notSent(String why) {
        TelegramNotices.notSent(app, TelegramRouting.numberOf(route), body, why, route.fromContacts);
    }

    /** The text is in the right chat's message box. */
    private void ready() {
        TelegramNotices.cancel(app, TelegramRouting.numberOf(route), body);
        toast("Tap Send in Telegram");
    }

    /**
     * PERSON only: the first look after a lock found our text. The lock may have swallowed the link,
     * and the same text may be waiting in someone else's chat, so open the link again (it does
     * nothing in the right chat) and keep the notice.
     */
    private void reopenUnconfirmed() {
        fire();
        TelegramNotices.unconfirmed(app, TelegramRouting.numberOf(route), body, route.displayName(),
                route.fromContacts);
        toast("Check that the chat is " + route.displayName() + ", then tap Send in Telegram");
    }

    /** Called by the accessibility service for every Telegram event. */
    public static void onTelegramEvent(AccessibilityEvent event) {
        TelegramSendSession s = current;
        if (s == null || s.finished) return;
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (s.filledByLink()) return;
            // Debounced: during Telegram's slide animation the new header and the old chat's
            // message box are both on screen, so only look once the screen has settled.
            MAIN.removeCallbacks(s.settled);
            MAIN.postDelayed(s.settled, SETTLE_MS);
        }
    }

    /**
     * PERSON only: ends the session as soon as the box holds exactly our text. Waiting for the
     * screen to settle could miss a quick Send, and the empty box would then be filled again.
     */
    private boolean filledByLink() {
        AccessibilityService svc = service;
        if (svc == null || route.type != TelegramRoute.Type.PERSON || body == null || body.isEmpty()) return false;
        long now = System.currentTimeMillis();
        if (now - lastQuickLookAt < QUICK_LOOK_MS) return false;
        lastQuickLookAt = now;
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        if (root == null) return false;
        try {
            if (!isTelegramPackage(root.getPackageName())) return false;
            if (showsPasscodeScreen(root)) {
                sawLock = true;
                return false;
            }
            AccessibilityNodeInfo composer = findComposer(root);
            if (composer == null || !TelegramRouting.holds(composer.getText(), body)) return false;
            if (sawLock) reopenUnconfirmed();
            else ready();
            finish();
            return true;
        } finally {
            root.recycle();
        }
    }

    private void fire() {
        lastFireAt = System.currentTimeMillis();
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(link));
        i.setPackage(telegramPackage);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            app.startActivity(i);
        } catch (Exception e) {
            Log.w(TAG, "Telegram: could not open link", e);
        }
    }

    /** Periodic check: drives the lock toast, re-opens, and the time limit. */
    private void check() {
        if (finished || current != this) return;
        long now = System.currentTimeMillis();
        if (now - startedAt > WAIT_MS) {
            giveUp();
            return;
        }
        evaluate(true);
        if (!finished) MAIN.postDelayed(this::check, CHECK_EVERY_MS);
    }

    private void giveUp() {
        copyToClipboard();
        toast("Couldn't open " + route.displayName() + " in Telegram. Message copied to the clipboard.");
        notSent("Couldn't open " + route.displayName() + " in Telegram.");
        finish();
    }

    private void evaluate(boolean fromTimer) {
        AccessibilityService svc = service;
        if (svc == null) return;
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        try {
            boolean inTelegram = root != null && root.getPackageName() != null
                    && isTelegramPackage(root.getPackageName());
            boolean locked = !inTelegram || showsPasscodeScreen(root);
            if (locked) {
                // Telegram's passcode screen, the fingerprint prompt, or another app on top.
                sawLock = true;
                if (fromTimer && !lockToastShown) {
                    lockToastShown = true;
                    toast("Unlock Telegram to finish sending to " + route.displayName());
                }
                return;
            }

            if (route.typesText()) {
                // A title is weaker proof than our own text: never read it off the chat that was
                // open before a lock, or before the link just opened has taken effect.
                // Bounded: a window that can't be read for a moment also counts as a lock.
                if (sawLock && unlockFires < MAX_UNLOCK_FIRES) {
                    unlockFires++;
                    sawLock = false;
                    fire();
                    return;
                }
                if (System.currentTimeMillis() - lastFireAt < GROUP_OPEN_MS) return;
            }

            AccessibilityNodeInfo composer = findComposer(root);
            boolean rightChat = composer != null && isTargetChat(root, composer);
            if (rightChat) {
                handleComposer(composer);
                return;
            }

            long sinceFire = System.currentTimeMillis() - lastFireAt;
            if (route.type == TelegramRoute.Type.PERSON && composer != null && sinceFire > REFIRE_GAP_MS) {
                // A chat is open but our text never arrived. Telegram drops a link's text when
                // that chat is already the top screen (it only shakes it), so leave the chat
                // and open the link again. Never leave a chat that holds the user's own draft.
                CharSequence t = composer.getText();
                if (!isEmptyBox(composer, t == null ? "" : t.toString())) {
                    // After a lock this is whatever chat was open before: the link was swallowed,
                    // so it is opened again below.
                    if (!sawLock) {
                        // Which chat this is isn't known, so never say "paste it, then tap Send".
                        copyToClipboard();
                        toast("Couldn't fill in the message for " + route.displayName()
                                + ". It's on the clipboard: check the chat's name before you paste it.");
                        notSent("The open Telegram chat already has a draft.");
                        finish();
                        return;
                    }
                } else if (backs < MAX_BACKS) {
                    backs++;
                    if (BuildConfig.DEBUG) Log.d(TAG, "Telegram: chat open without text, going back (" + backs + ")");
                    lastFireAt = System.currentTimeMillis() - REFIRE_GAP_MS / 2;
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                    return;
                }
            }

            // Telegram is unlocked but the chat isn't showing: the passcode screen
            // probably swallowed the link. Open it again.
            long now = System.currentTimeMillis();
            if (sawLock) {
                // Just unlocked: the lock swallowed the link, so open it once more right away,
                // even if the reopen budget was spent while the lock screen was up.
                sawLock = false;
                if (BuildConfig.DEBUG) Log.d(TAG, "Telegram: unlocked, reopening");
                fire();
                return;
            }
            boolean settled = now - lastFireAt > REFIRE_GAP_MS;
            if (!settled) return;
            if (refires < (route.fromContacts ? MAX_REFIRES_FROM_CONTACTS : MAX_REFIRES)) {
                refires++;
                if (BuildConfig.DEBUG) Log.d(TAG, "Telegram: chat not showing, reopening (" + refires + ")");
                fire();
            } else if (route.fromContacts) {
                giveUp();
            }
        } finally {
            if (root != null) root.recycle();
        }
    }

    private boolean isTargetChat(AccessibilityNodeInfo root, AccessibilityNodeInfo composer) {
        if (route.type == TelegramRoute.Type.PERSON) {
            // The ?text= link fills the box, so our text in the box means our chat.
            CharSequence t = composer.getText();
            return body == null || body.isEmpty()
                    || TelegramRouting.holds(t, body);
        }
        return titleOnScreen(root, route.title);
    }

    private void handleComposer(AccessibilityNodeInfo composer) {
        CharSequence existing = composer.getText();
        String text = existing == null ? "" : existing.toString();
        if (body == null || body.isEmpty() || TelegramRouting.holds(text, body)) {
            if (route.type == TelegramRoute.Type.PERSON && sawLock) reopenUnconfirmed();
            else ready();
            finish();
            return;
        }
        // Telegram shows its "Message" hint as the node's text on some versions.
        if (!isEmptyBox(composer, text)) {
            copyToClipboard();
            toast("There's already a draft in " + route.displayName()
                    + ". Your message is on the clipboard.");
            notSent("There's already a draft in " + route.displayName() + ".");
            finish();
            return;
        }
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, body);
        boolean ok = composer.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        if (ok) {
            ready();
        } else {
            copyToClipboard();
            toast("Couldn't fill in the message. It's on the clipboard: paste it, then tap Send.");
            notSent("Couldn't fill in the message in Telegram.");
        }
        finish();
    }

    // ---- node helpers ----

    /** Empty, or showing only Telegram's "Message" hint (some versions report it as text). */
    private static boolean isEmptyBox(AccessibilityNodeInfo composer, String text) {
        CharSequence hint = Build.VERSION.SDK_INT >= 26 ? composer.getHintText() : null;
        return text.isEmpty() || (hint != null && text.contentEquals(hint))
                || text.equalsIgnoreCase("Message");
    }

    /** Telegram's message box: an editable, non-password field in the lower part of the screen. */
    private static AccessibilityNodeInfo findComposer(AccessibilityNodeInfo root) {
        Rect screen = new Rect();
        root.getBoundsInScreen(screen);
        int lowerHalf = screen.top + screen.height() / 2;
        AccessibilityNodeInfo best = null;
        int bestTop = -1;
        int found = 0;
        Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        Rect r = new Rect();
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo n = stack.pop();
            if (n.isEditable() && !n.isPassword() && n.isVisibleToUser()) {
                n.getBoundsInScreen(r);
                if (r.top >= lowerHalf) {
                    found++;
                    if (r.top > bestTop) {
                        best = n;
                        bestTop = r.top;
                    }
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) stack.push(c);
            }
        }
        // Two message boxes means two chats on screen (mid-transition): don't guess.
        return found == 1 ? best : null;
    }

    /**
     * Telegram's passcode screen: a password field (PASSWORD type) or the PIN keypad, whose
     * password field is hidden (see {@link LockScreenSignals}).
     */
    private static boolean showsPasscodeScreen(AccessibilityNodeInfo root) {
        java.util.List<CharSequence> buttons = new java.util.ArrayList<>();
        Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo n = stack.pop();
            if (n.isPassword()) return true;
            CharSequence cls = n.getClassName();
            if (n.isVisibleToUser() && cls != null && "android.widget.Button".contentEquals(cls)) {
                buttons.add(n.getContentDescription());
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) stack.push(c);
            }
        }
        return LockScreenSignals.isPinKeypad(buttons);
    }

    /** True when {@code title} appears in the top fifth of the screen (the chat's header). */
    private static boolean titleOnScreen(AccessibilityNodeInfo root, String title) {
        if (title == null || title.isEmpty()) return false;
        Rect screen = new Rect();
        root.getBoundsInScreen(screen);
        int headerBottom = screen.top + screen.height() / 5;
        String want = TelegramTitles.normalize(title);
        if (want.isEmpty()) return false;
        Deque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        Rect r = new Rect();
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo n = stack.pop();
            n.getBoundsInScreen(r);
            if (r.top < headerBottom && n.isVisibleToUser()) {
                if (matches(n.getText(), want) || matches(n.getContentDescription(), want)) {
                    return true;
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) stack.push(c);
            }
        }
        return false;
    }

    private static boolean matches(CharSequence cs, String want) {
        return cs != null && TelegramTitles.headerMatches(cs.toString(), want);
    }

    // ---- small helpers ----

    private void copyToClipboard() {
        if (body == null || body.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        ClipData clip = ClipData.newPlainText("Voice2SMS message", body);
        if (Build.VERSION.SDK_INT >= 33) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);
    }

    /** The toast on screen, so a newer message replaces it instead of queueing behind it. */
    private static Toast lastToast;

    private void toast(String msg) {
        MAIN.post(() -> {
            if (lastToast != null) lastToast.cancel();
            lastToast = Toast.makeText(app, msg, Toast.LENGTH_LONG);
            lastToast.show();
        });
    }

    private void finish() {
        finished = true;
        MAIN.removeCallbacks(settled);
        if (current == this) current = null;
    }
}
