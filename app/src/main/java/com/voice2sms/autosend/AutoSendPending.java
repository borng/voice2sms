package com.voice2sms.autosend;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * R12 (OD75, OD80): the process-death marker of a voice auto-send. Written at acceptance into
 * the private prefs file {@code autosend_pending} (excluded from backup and device transfer in
 * both rule files): {id, recipient, body, timestamp, notification id, fired}. {@code fired} turns
 * true at FIRED. Deleted on SENT, UNDONE, a Review/Edit tap and the notice's dismissal (and when
 * the in-process "Not sent" notice already told the user); deleted unread when older than 10 min.
 *
 * <p>At the next process start a younger marker posts "Not sent: voice2sms closed before sending"
 * (or, once fired, "May not have been sent: check Google Voice") with Review. It never sends:
 * Review opens an ordinary review compose (OD27, OD75). Never logged.
 */
public final class AutoSendPending {

    static final String FILE = "autosend_pending";
    static final String KEY_ID = "id";
    static final String KEY_RECIPIENT = "recipient";
    static final String KEY_BODY = "body";
    static final String KEY_TIMESTAMP = "timestamp";
    static final String KEY_NOTIFICATION = "notification";
    static final String KEY_FIRED = "fired";

    /** A marker this old is stale: deleted unread. */
    public static final long EXPIRY_MS = 10 * 60 * 1000L;

    /** Extra on a Review/Edit intent: the marker it settles (SmsHandlerActivity deletes it). */
    public static final String EXTRA_MARKER_ID = "com.voice2sms.autosend.MARKER_ID";

    /** What the next process start does with the marker it finds. */
    public enum Next { NONE, DELETE, NOT_SENT, MAY_HAVE_SENT }

    private AutoSendPending() {}

    /** Pure: the next-start decision for a marker (present or not) at wall time {@code nowMs}. */
    public static Next onStart(boolean present, long timestampMs, boolean fired, long nowMs) {
        if (!present) return Next.NONE;
        if (timestampMs <= 0 || nowMs - timestampMs >= EXPIRY_MS) return Next.DELETE;
        return fired ? Next.MAY_HAVE_SENT : Next.NOT_SENT;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Acceptance: the marker for request {@code id} (replaces any older one). */
    public static void write(Context c, String id, String recipient, String body, int notificationId, long nowMs) {
        write(prefs(c), id, recipient, body, notificationId, nowMs);
    }

    static void write(SharedPreferences p, String id, String recipient, String body, int notificationId, long nowMs) {
        p.edit().clear()
                .putString(KEY_ID, id)
                .putString(KEY_RECIPIENT, recipient)
                .putString(KEY_BODY, body)
                .putLong(KEY_TIMESTAMP, nowMs)
                .putInt(KEY_NOTIFICATION, notificationId)
                .putBoolean(KEY_FIRED, false)
                .commit();
    }

    /** FIRED: the page may click Send from now on. */
    public static void markFired(Context c, String id) {
        markFired(prefs(c), id);
    }

    static void markFired(SharedPreferences p, String id) {
        if (id == null || !id.equals(p.getString(KEY_ID, null))) return;
        p.edit().putBoolean(KEY_FIRED, true).commit();
    }

    /** Deletes the marker when it belongs to request {@code id}. */
    public static void deleteIf(Context c, String id) {
        deleteIf(prefs(c), id);
    }

    static void deleteIf(SharedPreferences p, String id) {
        if (id == null || !id.equals(p.getString(KEY_ID, null))) return;
        p.edit().clear().commit();
    }

    /**
     * The next-start decision for the stored marker at wall time {@code nowMs}; a stale marker
     * is deleted here, unread.
     */
    static Next check(SharedPreferences p, long nowMs) {
        String id = p.getString(KEY_ID, null);
        Next next = onStart(id != null, p.getLong(KEY_TIMESTAMP, 0L), p.getBoolean(KEY_FIRED, false), nowMs);
        if (next == Next.DELETE) p.edit().clear().commit();
        return next;
    }

    /** Process start (Voice2SmsApplication): post the next-start notice, or drop a stale marker. */
    public static void checkAtProcessStart(Context c) {
        SharedPreferences p = prefs(c);
        Next next = check(p, System.currentTimeMillis());
        if (next != Next.NOT_SENT && next != Next.MAY_HAVE_SENT) return;
        String id = p.getString(KEY_ID, null);
        AutoSendNotices.nextStart(c, p.getInt(KEY_NOTIFICATION, AutoSendNotices.notificationId(id)), id,
                p.getString(KEY_RECIPIENT, null), p.getString(KEY_BODY, null),
                next == Next.MAY_HAVE_SENT);
    }

    /** The next-start notice's title for a decision (R12 wording); null when nothing is posted. */
    static String nextStartTitle(Next next) {
        if (next == Next.NOT_SENT) return AutoSendTexts.CLOSED_BEFORE_SENDING;
        if (next == Next.MAY_HAVE_SENT) return AutoSendTexts.MAY_NOT_HAVE_BEEN_SENT;
        return null;
    }

    /**
     * OD98: a Review/Edit tap settles the stored marker only when {@code markerId} is its id.
     * Then the marker is deleted and the notification id stored in it is returned; otherwise
     * nothing changes and 0 ("cancel nothing") is returned.
     */
    static int settleReviewTap(SharedPreferences p, String markerId) {
        if (markerId == null || !markerId.equals(p.getString(KEY_ID, null))) return 0;
        int stored = p.getInt(KEY_NOTIFICATION, 0);
        p.edit().clear().commit();
        return stored;
    }

    /**
     * A Review/Edit tap reached SmsHandlerActivity (exported, so the extras may come from any
     * caller). The marker is settled only when the id matches it, and only the notification id
     * stored in that marker is taken down; the intent's notification id is never trusted.
     */
    public static void onReviewTap(Context c, Intent intent) {
        if (intent == null) return;
        String id;
        try {
            id = intent.getStringExtra(EXTRA_MARKER_ID);
        } catch (RuntimeException e) {
            return; // unreadable extras from some other caller
        }
        if (id == null) return;
        int settled = settleReviewTap(prefs(c), id);
        if (settled != 0) AutoSendNotices.cancel(c, settled);
    }
}
