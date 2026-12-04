package com.voice2sms.autosend;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * R12: the next-start notice was dismissed. Deletes its marker and takes the notice down (the
 * process start that delivered this broadcast may have just posted it again). Not exported; only
 * the notice's own immutable delete PendingIntent reaches it.
 */
public final class AutoSendDismissReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !AutoSendNotices.ACTION_DISMISSED.equals(intent.getAction())) return;
        String id = intent.getStringExtra(AutoSendNotices.EXTRA_ID);
        int notifId = intent.getIntExtra(AutoSendNotices.EXTRA_NOTIFICATION_ID, 0);
        AutoSendPending.deleteIf(context, id);
        if (notifId != 0) AutoSendNotices.cancel(context, notifId);
    }
}
