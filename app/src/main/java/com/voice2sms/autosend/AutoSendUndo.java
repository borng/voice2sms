package com.voice2sms.autosend;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import androidx.core.content.ContextCompat;

/**
 * R10: the countdown notification's Undo. One receiver for the process life, registered from
 * Voice2SmsApplication with RECEIVER_NOT_EXPORTED (the notification's PendingIntent is
 * package-scoped and immutable), forwarding to the live {@link AutoSendRun}. Main thread.
 */
public final class AutoSendUndo {

    /** The run that owns the countdown on screen. */
    public interface Target {
        void undoFromNotification(String id);
    }

    private static volatile Target target;
    private static boolean installed;

    private static final BroadcastReceiver RECEIVER = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !AutoSendNotices.ACTION_UNDO.equals(intent.getAction())) return;
            String id = intent.getStringExtra(AutoSendNotices.EXTRA_ID);
            Target t = target;
            if (t != null && id != null) t.undoFromNotification(id);
        }
    };

    private AutoSendUndo() {}

    /** Process start: register the Undo receiver once. */
    public static synchronized void install(Context context) {
        if (installed) return;
        installed = true;
        IntentFilter filter = new IntentFilter(AutoSendNotices.ACTION_UNDO);
        ContextCompat.registerReceiver(context.getApplicationContext(), RECEIVER, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    static void attach(Target t) {
        target = t;
    }

    static void detach(Target t) {
        if (target == t) target = null;
    }
}
