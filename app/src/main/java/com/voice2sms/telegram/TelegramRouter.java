package com.voice2sms.telegram;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import androidx.preference.PreferenceManager;

/**
 * The contacts step of {@link TelegramRouting}: a placeholder number's contact with a tg:// link
 * ({@link ContactRoutes#chatContact}), or a person on Telegram, only with the "use Telegram for
 * people" switch on.
 */
public final class TelegramRouter {

    /** Preference: send to people on Telegram via Telegram instead of SMS. */
    public static final String KEY_PREFER_TELEGRAM = "telegram_for_contacts";

    private TelegramRouter() {}

    /** The outcome: a route, a problem to show (nothing is sent), or neither (use SMS). */
    public static final class Result {
        public static final Result NONE = new Result(null, null);

        /** The route to use, or null. */
        public final TelegramRoute route;
        /** Why nothing may be sent (shown to the user), or null. */
        public final String problem;

        private Result(TelegramRoute route, String problem) {
            this.route = route;
            this.problem = problem;
        }

        static Result route(TelegramRoute r) { return new Result(r, null); }
        static Result problem(String p) { return new Result(null, p); }
    }

    /** Route for a placeholder number's contact, a problem, or neither when no contact has it. */
    static Result chatContact(Context ctx, String recipient) {
        String key = PhoneKey.of(recipient);
        // A list ("a,b") holding a placeholder is never a single chat.
        if (key == null || recipient.contains(",") || recipient.contains(";")) return Result.NONE;
        if (!canReadContacts(ctx)) {
            return Result.problem("Voice2SMS needs the Contacts permission to find this Telegram chat.");
        }
        try {
            return ContactRoutes.chatContact(ctx.getContentResolver(), recipient, key);
        } catch (RuntimeException e) {
            return Result.problem("Couldn't read contacts. Not sent.");
        }
    }

    /** Route for a person on Telegram, or neither. Never a problem: people fall back to SMS. */
    static Result person(Context ctx, String recipient) {
        if (recipient == null) return Result.NONE;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(ctx);
        boolean preferTelegram = prefs.getBoolean(KEY_PREFER_TELEGRAM, false);
        String key = PhoneKey.of(recipient);
        if (!preferTelegram || key == null || recipient.contains(",") || recipient.contains(";")
                || !canReadContacts(ctx)) {
            return Result.NONE;
        }
        String telegram = TelegramSendSession.installedPackage(ctx);
        if (telegram == null) return Result.NONE;
        try {
            TelegramRoute r = ContactRoutes.person(ctx.getContentResolver(), key, telegram);
            return r != null ? Result.route(r) : Result.NONE;
        } catch (RuntimeException e) {
            return Result.NONE; // people fall back to SMS
        }
    }

    private static boolean canReadContacts(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;
    }
}
