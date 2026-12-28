package com.voice2sms.autosend;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.voice2sms.SmsHandlerActivity;
import com.voice2sms.sendlater.domain.ChipLabel;
import com.voice2sms.sendlater.listener.AndroidContactNames;
import com.voice2sms.sendlater.voice.logic.PhoneNumbers;

/**
 * Notifications of the voice auto-send delay (R10-R12; OD79, OD85, OD92).
 *
 * <ul>
 *   <li>Countdown: channel {@code voice2sms_autosend_countdown} (IMPORTANCE_HIGH), "Sending to
 *       &lt;name or number&gt;" with Undo (a package-scoped, immutable broadcast received by
 *       {@link AutoSendUndo}, registered RECEIVER_NOT_EXPORTED), alerting once, ongoing; while
 *       COUNTING a chronometer counts down (no per-second updates). At FIRED Undo goes away.</li>
 *   <li>"Not sent" (UNDONE/EXPIRED/FAILED) with Edit (an activity PendingIntent: a fresh
 *       {@code smsto:} review intent to SmsHandlerActivity, never an auto-send) and Back to Gemini
 *       ({@code ACTION_VOICE_COMMAND}).</li>
 *   <li>Next process start (R12): "Not sent: voice2sms closed before sending" or "May not have
 *       been sent: check Google Voice", with Review; dismissing it deletes the marker.</li>
 * </ul>
 * One notification per request: the id is derived from the request id (or from the Wear request
 * id, so the countdown replaces Wear's pre-launch notification). Nothing here is logged.
 */
public final class AutoSendNotices {

    public static final String CHANNEL_ID = "voice2sms_autosend_countdown";
    /** Undo from the countdown notification (setPackage, RECEIVER_NOT_EXPORTED, FLAG_IMMUTABLE). */
    public static final String ACTION_UNDO = "com.voice2sms.autosend.UNDO";
    /** The next-start notice was dismissed: delete its marker (AutoSendDismissReceiver). */
    public static final String ACTION_DISMISSED = "com.voice2sms.autosend.DISMISSED";
    public static final String EXTRA_ID = "com.voice2sms.autosend.ID";
    public static final String EXTRA_NOTIFICATION_ID = "com.voice2sms.autosend.NOTIFICATION";

    static final int NOTIF_ID_BASE = 44000;
    static final int NOTIF_SLOT_MASK = 0x3FF;

    private AutoSendNotices() {}

    /** The notification id of request {@code id} (44000..45023). */
    public static int notificationId(String id) {
        return NOTIF_ID_BASE + ((id == null ? 0 : id.hashCode()) & NOTIF_SLOT_MASK);
    }

    /** "name or number" for the texts: the contact's name when readable, else the formatted number. */
    public static String who(Context c, String recipient) {
        String e164 = PhoneNumbers.toE164(recipient, "US");
        String name = null;
        if (e164 != null) {
            try {
                name = new AndroidContactNames(c).displayNameFor(e164);
            } catch (RuntimeException e) {
                name = null;
            }
        }
        return ChipLabel.recipient(name, e164, recipient == null ? "" : recipient.trim());
    }

    private static NotificationManager manager(Context c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return null;
        ensureChannel(nm);
        return nm;
    }

    /** The manager, or null when Android would not show a notice on this channel. */
    public static NotificationManager visibleManager(Context c) {
        NotificationManager nm = manager(c);
        if (nm == null || !nm.areNotificationsEnabled()) return null;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return nm;
        NotificationChannel ch = nm.getNotificationChannel(CHANNEL_ID);
        return ch != null && ch.getImportance() != NotificationManager.IMPORTANCE_NONE ? nm : null;
    }

    static void ensureChannel(NotificationManager nm) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "Voice auto-send countdown", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Counts down before a voice auto-send, with Undo.");
        nm.createNotificationChannel(ch);
    }

    private static int immutable(int flags) {
        return flags | PendingIntent.FLAG_IMMUTABLE;
    }

    /**
     * The countdown notification. {@code deadlineWallMs} &gt; 0 shows a count-down chronometer to
     * that wall time (COUNTING); 0 shows the plain text (PENDING, FIRED). {@code undo} adds Undo.
     */
    public static void countdown(Context c, int notifId, String id, String who, long deadlineWallMs, boolean undo) {
        NotificationManager nm = manager(c);
        if (nm == null) return;
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(AutoSendTexts.sendingTo(who))
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setAutoCancel(false);
        if (deadlineWallMs > 0) {
            b.setWhen(deadlineWallMs).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true);
        } else {
            b.setShowWhen(false);
        }
        if (undo) {
            Intent i = new Intent(ACTION_UNDO).setPackage(c.getPackageName()).putExtra(EXTRA_ID, id);
            PendingIntent pi = PendingIntent.getBroadcast(c, notifId, i,
                    immutable(PendingIntent.FLAG_UPDATE_CURRENT));
            b.addAction(0, AutoSendTexts.UNDO, pi);
        }
        nm.notify(notifId, b.build());
    }

    /** UNDONE / EXPIRED / FAILED: "Not sent" with Edit and Back to Gemini (R11). */
    public static void notSent(Context c, int notifId, String recipient, String body, String detail) {
        NotificationManager nm = manager(c);
        if (nm == null) return;
        Notification n = new NotificationCompat.Builder(c, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(AutoSendTexts.NOT_SENT)
                .setContentText(detail)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(detail))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setOnlyAlertOnce(true)
                .setOngoing(false)
                .setAutoCancel(true)
                .addAction(0, AutoSendTexts.EDIT, review(c, notifId, recipient, body, null))
                .addAction(0, AutoSendTexts.BACK_TO_GEMINI, backToGemini(c, notifId))
                .build();
        nm.notify(notifId, n);
    }

    /** A fire whose answer never came: the click may have happened (no Edit: it could send twice). */
    public static void maybeSent(Context c, int notifId) {
        NotificationManager nm = manager(c);
        if (nm == null) return;
        Notification n = new NotificationCompat.Builder(c, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(AutoSendTexts.MAY_NOT_HAVE_BEEN_SENT)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setOngoing(false)
                .setAutoCancel(true)
                .build();
        nm.notify(notifId, n);
    }

    /** R12: the next process start found a marker younger than 10 min. */
    public static void nextStart(Context c, int notifId, String id, String recipient, String body, boolean fired) {
        NotificationManager nm = manager(c);
        if (nm == null) return;
        String title = AutoSendPending.nextStartTitle(
                fired ? AutoSendPending.Next.MAY_HAVE_SENT : AutoSendPending.Next.NOT_SENT);
        Intent dismissed = new Intent(ACTION_DISMISSED)
                .setClass(c, AutoSendDismissReceiver.class)
                .setPackage(c.getPackageName())
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_NOTIFICATION_ID, notifId);
        PendingIntent onDismiss = PendingIntent.getBroadcast(c, notifId * 4 + 3, dismissed,
                immutable(PendingIntent.FLAG_UPDATE_CURRENT));
        Notification n = new NotificationCompat.Builder(c, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(title)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setOnlyAlertOnce(true)
                .setOngoing(false)
                .setAutoCancel(true)
                .setDeleteIntent(onDismiss)
                .addAction(0, AutoSendTexts.REVIEW, review(c, notifId, recipient, body, id))
                .build();
        nm.notify(notifId, n);
    }

    public static void cancel(Context c, int notifId) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(notifId);
    }

    /**
     * Edit / Review: a fresh {@code smsto:} review intent to SmsHandlerActivity, routed (R2) like
     * any link. It carries no auto-send flag and no token, so it can only open a review compose.
     */
    private static PendingIntent review(Context c, int notifId, String recipient, String body, String markerId) {
        Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(recipient == null ? "" : recipient)))
                .setClass(c, SmsHandlerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (body != null) i.putExtra("sms_body", body);
        if (markerId != null) i.putExtra(AutoSendPending.EXTRA_MARKER_ID, markerId);
        return PendingIntent.getActivity(c, notifId * 4 + 1, i, immutable(PendingIntent.FLAG_UPDATE_CURRENT));
    }

    /** Back to Gemini: the voice assistant (ACTION_VOICE_COMMAND); the draft is not reopened there. */
    private static PendingIntent backToGemini(Context c, int notifId) {
        Intent i = new Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, notifId * 4 + 2, i, immutable(PendingIntent.FLAG_UPDATE_CURRENT));
    }
}
