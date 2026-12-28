package com.voice2sms.telegram;

import android.content.Context;

import androidx.preference.PreferenceManager;

import java.util.List;

/** Where a message for a number goes. {@link #decide} is pure and unit-tested. */
public final class TelegramRouting {

    /** Preference holding the routes (see {@link TelegramRoutes} for the format). */
    public static final String KEY_ROUTES = "telegram_routes";

    public enum Target {
        GOOGLE_VOICE,
        TELEGRAM,
        /** Has a route, but Telegram is not installed. Never texted instead. */
        NO_TELEGRAM,
        /** Several recipients, one of them routed: Telegram has no such chat, and a text would reach it. */
        ROUTED_IN_LIST,
        /** A group's stand-in number (555-01xx) without a route: nobody to send to. */
        PLACEHOLDER,
        /** A placeholder's contact can't be used; {@link Decision#problem} says why. */
        CONTACT_PROBLEM
    }

    public static final class Decision {
        public final Target target;
        /** The matching route; set only for TELEGRAM and NO_TELEGRAM. */
        public final TelegramRoute route;

        /** Why nothing may be sent; set only for CONTACT_PROBLEM. */
        public final String problem;

        Decision(Target target, TelegramRoute route) {
            this(target, route, null);
        }

        private Decision(Target target, TelegramRoute route, String problem) {
            this.target = target;
            this.route = route;
            this.problem = problem;
        }
    }

    private TelegramRouting() {}

    /**
     * The route list wins; then contacts ({@link TelegramRouter}).
     *
     * @param allowPeople false to skip the "people on Telegram" switch for this message
     *                    (see {@link #allowsPeople})
     */
    public static Decision forNumber(Context ctx, String number, boolean allowPeople) {
        String routes = PreferenceManager.getDefaultSharedPreferences(ctx).getString(KEY_ROUTES, "");
        boolean installed = TelegramSendSession.isTelegramInstalled(ctx);
        Decision listed = decide(routes, number, installed);
        if (listed.target == Target.PLACEHOLDER) {
            return withContacts(listed, TelegramRouter.chatContact(ctx, number), installed);
        }
        if (listed.target == Target.GOOGLE_VOICE && allowPeople && installed) {
            return withContacts(listed, TelegramRouter.person(ctx, number), true);
        }
        return listed;
    }

    /**
     * Whether a message may go to a person the "people on Telegram" switch finds. Not from a watch
     * (it must send without a tap), not after "Send as text", and not without text: with nothing to
     * fill in, the right chat can't be confirmed and nothing could be kept if it doesn't open.
     */
    public static boolean allowsPeople(boolean fromWatch, boolean asText, String body) {
        return !fromWatch && !asText && body != null && !body.trim().isEmpty();
    }

    /** {@code listed}, unless the contacts gave a route or a reason to stop. */
    static Decision withContacts(Decision listed, TelegramRouter.Result contacts, boolean telegramInstalled) {
        if (contacts.problem != null) return new Decision(Target.CONTACT_PROBLEM, null, contacts.problem);
        if (contacts.route == null) return listed;
        return new Decision(telegramInstalled ? Target.TELEGRAM : Target.NO_TELEGRAM, contacts.route);
    }

    static Decision decide(String routesText, String number, boolean telegramInstalled) {
        List<TelegramRoute> routes = TelegramRoutes.parse(routesText);
        TelegramRoute route = TelegramRoutes.find(routes, number);
        if (route != null) return new Decision(telegramInstalled ? Target.TELEGRAM : Target.NO_TELEGRAM, route);
        if (PhoneKey.isPlaceholder(number)) return new Decision(Target.PLACEHOLDER, null);
        if (number != null) {
            for (String one : number.split("[,;]")) {
                if (TelegramRoutes.find(routes, one) != null) return new Decision(Target.ROUTED_IN_LIST, null);
            }
        }
        return new Decision(Target.GOOGLE_VOICE, null);
    }

    /** The route's number as a full number: without the '+', a 10-digit key would read as a US one. */
    static String numberOf(TelegramRoute route) {
        return "+" + route.phoneKey;
    }

    /** Identifies one message, so opening it again reuses its notice. */
    static String noticeKey(String phoneKey, String body) {
        return "telegram:" + phoneKey + "\n" + body;
    }

    /**
     * True when a message box showing {@code boxText} holds exactly {@code body}, apart from the
     * spaces and newlines Telegram changes at its ends. Not "contains": "ok" is part of another
     * chat's "look at this" draft.
     */
    static boolean holds(CharSequence boxText, String body) {
        return boxText != null && normalize(boxText.toString()).equals(normalize(body));
    }

    private static String normalize(String s) {
        return s.replace("\r\n", "\n").trim();
    }
}
