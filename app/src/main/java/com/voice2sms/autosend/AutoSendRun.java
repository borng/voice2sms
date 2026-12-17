package com.voice2sms.autosend;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityManager;

import androidx.preference.PreferenceManager;

import com.voice2sms.AutoSendNotifier;
import com.voice2sms.sendlater.send.RegularSend;
import com.voice2sms.wear.WearSmsListenerService;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Phase 2.1 wiring (R9-R12): one voice auto-send request of one GVoiceWebViewActivity, driven
 * through the process-wide {@link SendCountdown}. Main thread only. The Activity owns the WebView:
 * it injects, receives the page's bridge calls, and evaluates the fire behind
 * {@link AutoSendGate#mayFire} ({@link Host#fire}). This class owns the countdown, the marker
 * ({@link AutoSendPending}), the notifications ({@link AutoSendNotices}), the clipboard copy on
 * Undo and the RegularSend hold. Never logs the number or the text.
 */
public final class AutoSendRun implements AutoSendUndo.Target {

    /** The Activity side. */
    public interface Host {
        /** {@code id} just moved COUNTING to FIRED: evaluate the page's fire behind the gate. */
        void fire(String id);

        /** The request ended unsent (Undo or end): the compose stays for review, the page is disarmed. */
        void stopped(String id, boolean undone);

        /** The in-activity bar: {@code text} with or without Undo; null hides it. */
        void bar(String text, boolean undo);
    }

    static final long TICK_MS = 250L;
    /** After the fire, the page's answer (clicked/failed) is expected within this time. */
    static final long ANSWER_TIMEOUT_MS = 10_000L;

    /** Which run owns which accepted id (ticks of the singleton reach the right Activity). */
    private static final Map<String, AutoSendRun> OWNERS = new HashMap<>();
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static final Random JITTER = new Random();

    private static final class Req {
        final String id;
        final String recipient;
        final String body;
        final String wearId;
        int notifId;
        String who;
        boolean ui;
        long durationMs;

        Req(String id, String recipient, String body, String wearId) {
            this.id = id;
            this.recipient = recipient;
            this.body = body;
            this.wearId = wearId;
        }
    }

    private final Context ctx;
    private final Host host;
    private final SendCountdown countdown = SendCountdown.get();
    private Req req;
    /** The nonce the page reported ready with; dropped by every page start (R9). */
    private String readyNonce;

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            SendCountdown.Tick t = SendCountdown.get().tick(SystemClock.elapsedRealtime());
            for (String id : t.expired) {
                AutoSendRun r = OWNERS.get(id);
                if (r != null) r.onExpired(id);
            }
            for (String id : t.fired) {
                AutoSendRun r = OWNERS.get(id);
                if (r != null) r.onFired(id);
            }
            HANDLER.removeCallbacks(this);
            if (!OWNERS.isEmpty()) HANDLER.postDelayed(this, TICK_MS);
        }
    };

    public AutoSendRun(Context activity, Host host) {
        this.ctx = activity;
        this.host = host;
    }

    // ------------------------------------------------------------------ request lifecycle

    private boolean live(String id) {
        SendCountdown.State s = countdown.state(id);
        return s == SendCountdown.State.PENDING || s == SendCountdown.State.COUNTING;
    }

    /**
     * A regular compose intent arrived (onCreate / onNewIntent). An authorized one for the same
     * recipient and body adopts the running request; anything else ends it ("Not sent"). Returns
     * the request id the compose is bound to, or null when it is not a voice auto-send.
     */
    public String onIntent(boolean authorized, String recipient, String body, String wearId) {
        if (req != null) {
            SendCountdown.State s = countdown.state(req.id);
            boolean same = AutoSendRequest.same(req.recipient, req.body, recipient, body);
            if (s == SendCountdown.State.PENDING || s == SendCountdown.State.COUNTING) {
                if (authorized && same) return req.id;
                end(AutoSendTexts.Ended.SUPERSEDED);
            } else if (s != SendCountdown.State.FIRED) {
                if (s == SendCountdown.State.IDLE && !same) {
                    // Replaced while its page was still loading: a confirmed message never goes
                    // away unseen.
                    AutoSendNotices.notSent(ctx, notificationId(req), req.recipient, req.body,
                            AutoSendTexts.endedWhy(AutoSendTexts.Ended.SUPERSEDED));
                }
                req = null; // minted but never accepted
            }
        }
        if (!authorized || recipient == null || body == null || body.isEmpty()) return null;
        // A fire is in flight (milliseconds): this intent opens as a review compose, never a 2nd send.
        if (req != null) return null;
        readyNonce = null;
        req = new Req(AutoSendRequest.mintId(), recipient, body, wearId);
        return req.id;
    }

    private static int notificationId(Req r) {
        return r.wearId != null
                ? WearSmsListenerService.notificationIdFor(r.wearId)
                : AutoSendNotices.notificationId(r.id);
    }

    /** The current request id (minted, accepted or running), or null. */
    public String currentId() {
        return req == null ? null : req.id;
    }

    public boolean isCurrent(String id) {
        return req != null && id != null && req.id.equals(id);
    }

    /** The rate limiter refused the request before acceptance: forget it (review compose). */
    public void drop() {
        if (req != null && countdown.state(req.id) == SendCountdown.State.IDLE) req = null;
    }

    /** True when the request is already accepted (a re-injection does not count against the limiter). */
    public boolean isAccepted() {
        return req != null && live(req.id);
    }

    /**
     * injectComposer, after the rate limiter: accept the request (PENDING), write the marker,
     * show the countdown surfaces when the delay is on, start ticking. A re-injection of the
     * running request keeps it. False when there is nothing to accept (review compose).
     */
    public boolean accept() {
        if (req == null) return false;
        if (live(req.id)) return true;
        SendCountdown.State s = countdown.state(req.id);
        // A fire in flight keeps its request: onClicked / onFailed / onNoAnswer settle it (its
        // notice, marker and OWNERS entry). Only a never-accepted request may be dropped here.
        if (s == SendCountdown.State.FIRED) return false;
        if (s != SendCountdown.State.IDLE
                || !countdown.accept(req.id, SystemClock.elapsedRealtime())) {
            req = null;
            return false;
        }
        req.ui = SendCountdownPrefs.isEnabled(ctx);
        req.durationMs = durationMs(req.ui);
        req.notifId = notificationId(req);
        req.who = AutoSendNotices.who(ctx, req.recipient);
        OWNERS.put(req.id, this);
        AutoSendUndo.attach(this);
        AutoSendPending.write(ctx, req.id, req.recipient, req.body, req.notifId, System.currentTimeMillis());
        if (req.ui) {
            AutoSendNotices.countdown(ctx, req.notifId, req.id, req.who, 0L, true);
            host.bar(AutoSendTexts.sendingTo(req.who), true);
        }
        TICK.run();
        return true;
    }

    /** Effective countdown (R8): the setting (raised to the a11y recommendation, capped) or the legacy delay. */
    private long durationMs(boolean enabled) {
        int seconds = SendCountdownPrefs.getSeconds(ctx);
        long recommended = 0L;
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            AccessibilityManager am = (AccessibilityManager) ctx.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null) {
                recommended = am.getRecommendedTimeoutMillis(seconds * 1000,
                        AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS);
            }
        }
        long legacy = 0L;
        if (!enabled) {
            int legacyS = PreferenceManager.getDefaultSharedPreferences(ctx).getInt("auto_send_delay", 2);
            legacy = Math.max(0L, legacyS * 1000L + (JITTER.nextInt(801) - 300));
        }
        return SendCountdown.effectiveDurationMs(enabled, seconds, recommended, legacy);
    }

    /** V2SBridge.autoSendReady (live nonce, trusted page): PENDING starts counting; a re-arm refreshes readiness. */
    public void onReady(String nonce, String id) {
        if (!isCurrent(id)) return;
        long now = SystemClock.elapsedRealtime();
        SendCountdown.State s = countdown.state(id);
        if (s == SendCountdown.State.PENDING) {
            if (!countdown.start(id, req.durationMs, now)) return;
            readyNonce = nonce;
            // The click line or a "Not sent" ends this hold; it never outlives RegularSend.MAX_MS.
            RegularSend.begin(System.currentTimeMillis(), true);
            if (req.ui) {
                long left = Math.max(0L, countdown.deadline(id) - now);
                AutoSendNotices.countdown(ctx, req.notifId, id, req.who, System.currentTimeMillis() + left, true);
            }
            TICK.run();
        } else if (s == SendCountdown.State.COUNTING) {
            readyNonce = nonce; // the reloaded page armed again: the original deadline stands (OD77)
        }
    }

    /** onPageStarted: the page that reported ready is gone. */
    public void onPageStarted() {
        readyNonce = null;
    }

    public String readyNonce() {
        return readyNonce;
    }

    private void onExpired(String id) {
        if (!isCurrent(id)) return;
        // Final review S1: a counted id that expired slept through its deadline.
        AutoSendTexts.Ended why = countdown.deadline(id) != 0
                ? AutoSendTexts.Ended.LATE : AutoSendTexts.Ended.NOT_READY;
        finishNotSent(AutoSendTexts.Outcome.EXPIRED, AutoSendTexts.endedWhy(why));
    }

    private void onFired(final String id) {
        if (!isCurrent(id)) return;
        AutoSendPending.markFired(ctx, id);
        if (req.ui) {
            AutoSendNotices.countdown(ctx, req.notifId, id, req.who, 0L, false);
            host.bar(AutoSendTexts.sendingTo(req.who), false);
        }
        HANDLER.postDelayed(new Runnable() {
            @Override
            public void run() {
                onNoAnswer(id);
            }
        }, ANSWER_TIMEOUT_MS);
        host.fire(id);
    }

    /** The Activity's gate refused the fire (page changed, scheduled send, Activity gone). */
    public void onFireRefused(String id) {
        if (!isCurrent(id) || !countdown.failed(id)) return;
        finishNotSent(AutoSendTexts.Outcome.FAILED, AutoSendTexts.failedWhy("page_changed"));
    }

    /** V2SBridge.autoSendClicked: SENT. */
    public void onClicked(String id) {
        if (!isCurrent(id) || !countdown.clicked(id)) return;
        Req r = release();
        AutoSendPending.deleteIf(ctx, r.id);
        host.bar(null, false);
        AutoSendNotifier.showSent(ctx, r.notifId, r.who);
    }

    /** V2SBridge.autoSendFailed: FAILED, with the page's reason. */
    public void onFailed(String id, String reason) {
        if (!isCurrent(id) || !countdown.failed(id)) return;
        if ("composer_empty".equals(reason)) {
            // Final review S2: the box was emptied (most likely the user's own Send). No Edit,
            // so a second copy is never one tap away; the user checks Google Voice.
            Req r = release();
            AutoSendPending.deleteIf(ctx, r.id);
            RegularSend.clear();
            host.bar(null, false);
            AutoSendNotices.maybeSent(ctx, r.notifId);
            return;
        }
        finishNotSent(AutoSendTexts.Outcome.FAILED, AutoSendTexts.failedWhy(reason));
    }

    /** No answer after the fire: the click may have happened. */
    private void onNoAnswer(String id) {
        if (!isCurrent(id) || countdown.state(id) != SendCountdown.State.FIRED || !countdown.failed(id)) return;
        Req r = release();
        AutoSendPending.deleteIf(ctx, r.id);
        host.bar(null, false);
        AutoSendNotices.maybeSent(ctx, r.notifId);
    }

    /** Back or the bar's Undo during PENDING/COUNTING. False when there is nothing to undo. */
    public boolean undo() {
        if (req == null || !countdown.undo(req.id)) return false;
        copyToClipboard(req.body);
        finishNotSent(AutoSendTexts.Outcome.UNDONE, null);
        return true;
    }

    @Override
    public void undoFromNotification(String id) {
        if (isCurrent(id)) undo();
    }

    /** A new regular intent, a scheduled claim or the Activity's end: PENDING/COUNTING → "Not sent". */
    public void end(AutoSendTexts.Ended why) {
        if (req == null || !countdown.end(req.id)) return;
        finishNotSent(AutoSendTexts.Outcome.EXPIRED, AutoSendTexts.endedWhy(why));
    }

    /** onDestroy (also recreate()): end the running request; a fire in flight gets its "maybe" notice. */
    public void destroy() {
        end(AutoSendTexts.Ended.CLOSED);
        if (req != null && countdown.state(req.id) == SendCountdown.State.FIRED) onNoAnswer(req.id);
        req = null;
        AutoSendUndo.detach(this);
    }

    private Req release() {
        Req r = req;
        req = null;
        readyNonce = null;
        OWNERS.remove(r.id);
        AutoSendUndo.detach(this);
        return r;
    }

    private void finishNotSent(AutoSendTexts.Outcome outcome, String why) {
        Req r = release();
        // The in-process notice tells the user; a restart must not repeat it.
        AutoSendPending.deleteIf(ctx, r.id);
        RegularSend.clear();
        host.bar(null, false);
        host.stopped(r.id, outcome == AutoSendTexts.Outcome.UNDONE);
        AutoSendNotices.notSent(ctx, r.notifId, r.recipient, r.body, AutoSendTexts.notSentDetail(outcome, why));
    }

    private void copyToClipboard(String body) {
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || body == null) return;
        try {
            cm.setPrimaryClip(ClipData.newPlainText("voice2sms message", body));
        } catch (RuntimeException e) {
            // A clipboard failure never blocks the Undo.
        }
    }
}
