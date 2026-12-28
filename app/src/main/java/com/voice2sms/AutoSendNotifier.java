package com.voice2sms;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

/**
 * The "Sent" notification of an auto-send, hidden by {@code show_autosend_notification}.
 * Phase 2.1 (R10): voice auto-sends post it after the page clicked Send
 * ({@link #showSent}), replacing their countdown notification; SmsHandlerActivity no longer
 * posts it before launching. {@link #show} is kept for any other caller.
 */
public final class AutoSendNotifier {

    static final String CHANNEL_ID = "voice2sms_autosend";
    private static final int NOTIF_ID_BASE = 43000;
    private static final int NOTIF_SLOT_MASK = 0xFF;

    private AutoSendNotifier() {}

    public static void show(Context context, String phone, String body) {
        if (!PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean("show_autosend_notification", true)) return;

        NotificationManager nm = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        ensureChannel(nm);

        String preview = truncate(
                (phone != null ? phone : "") + " \u2014 " + (body != null ? body : ""), 80);
        int id = NOTIF_ID_BASE + (stableId(phone, body) & NOTIF_SLOT_MASK);

        Notification notif = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle("Sent via Google Voice")
                .setContentText(preview)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .build();

        nm.notify(id, notif);
    }

    /**
     * R10: request {@code notifId}'s countdown notification becomes "Sent to &lt;who&gt;". With
     * {@code show_autosend_notification} off (it hides only this one) the countdown is taken down.
     */
    public static void showSent(Context context, int notifId, String who) {
        NotificationManager nm = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (!PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean("show_autosend_notification", true)) {
            nm.cancel(notifId);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        ensureChannel(nm);
        if (channelBlocked(nm)) {
            // Android would drop "Sent" and leave the watch's "Tap to send" in this slot: one tap
            // from sending a second copy.
            nm.cancel(notifId);
            return;
        }
        Notification notif = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(com.voice2sms.autosend.AutoSendTexts.sentTo(who))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setOngoing(false)
                .setAutoCancel(true)
                .build();
        nm.notify(notifId, notif);
    }

    private static boolean channelBlocked(NotificationManager nm) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        NotificationChannel ch = nm.getNotificationChannel(CHANNEL_ID);
        return ch != null && ch.getImportance() == NotificationManager.IMPORTANCE_NONE;
    }

    static void ensureChannel(NotificationManager nm) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "Auto-send confirmations",
                NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Shows when Voice2SMS auto-sends a message.");
        nm.createNotificationChannel(ch);
    }

    private static int stableId(String phone, String body) {
        int h = 17;
        if (phone != null) h = 31 * h + phone.hashCode();
        if (body != null) h = 31 * h + body.hashCode();
        return h;
    }

    private static String truncate(String s, int max) {
        if (s.length() <= max) return s;
        return s.substring(0, max - 1) + "\u2026";
    }
}
