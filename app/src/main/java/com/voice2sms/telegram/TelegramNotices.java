package com.voice2sms.telegram;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.core.app.NotificationCompat;

import com.voice2sms.SmsHandlerActivity;
import com.voice2sms.autosend.AutoSendNotices;

/**
 * The notice of a message on its way to Telegram. Posted before Telegram opens and taken down once
 * the text is in the message box, so a lock, a timeout, a newer message or the death of this process
 * leaves the message on screen instead of losing it. Opening it routes the message again, as a link
 * would: it never sends. Never logs the number or the text.
 */
public final class TelegramNotices {

    /** Keeps these notices apart from the auto-send ones, which have only 1024 ids. */
    private static final String TAG = "telegram";

    /**
     * On the "Send as text" action's intent: skip the "people on Telegram" switch for this message.
     * A category, unlike an extra, also keeps it apart from the notice's other PendingIntent.
     */
    public static final String CATEGORY_AS_TEXT = "com.voice2sms.category.AS_TEXT";

    private TelegramNotices() {}

    /** Silent: it normally lasts a few seconds. False when Android would not show it. */
    static boolean opening(Context c, String number, String body, String who, boolean canText) {
        return post(c, number, body, "Not in Telegram yet", "For " + who + ". Tap to open it again.", true, canText);
    }

    /** Opened without accessibility, so whether the text arrived isn't known. */
    static boolean unconfirmed(Context c, String number, String body, String who, boolean canText) {
        return post(c, number, body, "Check Telegram", "Your message for " + who
                + " may already be there or sent. Tap only if it isn't.", true, canText);
    }

    /** The message went nowhere; {@code why} is a sentence. False when Android would not show it. */
    public static boolean notSent(Context c, String number, String body, String why) {
        return notSent(c, number, body, why, false);
    }

    /** {@code canText}: also offer "Send as text", which opens the message for review. */
    static boolean notSent(Context c, String number, String body, String why, boolean canText) {
        return post(c, number, body, "Not sent", why + " Tap to try again.", false, canText);
    }

    public static void cancel(Context c, String number, String body) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(TAG, id(number, body));
    }

    static int id(String number, String body) {
        return TelegramRouting.noticeKey(PhoneKey.of(number), body).hashCode();
    }

    private static boolean post(Context c, String number, String body, String title, String text,
            boolean silent, boolean canText) {
        if (body == null || body.isEmpty()) return false;
        NotificationManager nm = AutoSendNotices.visibleManager(c);
        if (nm == null) return false;
        int id = id(number, body);
        Intent again = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)))
                .setClass(c, SmsHandlerActivity.class)
                .putExtra("sms_body", body)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent open = PendingIntent.getActivity(c, id, again,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, AutoSendNotices.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setSilent(silent);
        if (canText) {
            Intent asText = new Intent(again).addCategory(CATEGORY_AS_TEXT);
            b.addAction(0, "Send as text", PendingIntent.getActivity(c, id, asText,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        nm.notify(TAG, id, b.build());
        return true;
    }
}
