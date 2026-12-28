package com.voice2sms.telegram;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Parses the "Telegram routes" setting and builds the Telegram link for a
 * route. Pure JVM so it is unit-tested directly.
 *
 * Format, one route per line. A comment is '#' at the start of a line, or ' # '
 * (a '#' with a space on each side) later in it, so a title like "Team #1" keeps its '#':
 * <pre>
 *   212-555-2368 = person
 *   212-555-2368 = person @username
 *   801-555-0101 = group 1234567890 987654321 Book Club
 *   801-555-0102 = group 1234567890 - Book Club
 * </pre>
 * For a group: chat id, then the Telegram user id of the account that is in
 * the group ('-' for whichever account is active), then the group's title.
 */
public final class TelegramRoutes {

    private TelegramRoutes() {}

    /** A line that could not be parsed, for showing in Settings. */
    public static final class ParseError {
        public final int lineNumber;
        public final String message;
        ParseError(int lineNumber, String message) {
            this.lineNumber = lineNumber;
            this.message = message;
        }
        @Override public String toString() { return "Line " + lineNumber + ": " + message; }
    }

    public static List<TelegramRoute> parse(String text) {
        return parse(text, null);
    }

    /** Parses every valid line; invalid lines are skipped and reported in {@code errors}. */
    public static List<TelegramRoute> parse(String text, List<ParseError> errors) {
        if (text == null || text.trim().isEmpty()) return Collections.emptyList();
        List<TelegramRoute> routes = new ArrayList<>();
        String[] lines = text.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            line = stripComment(line).trim();
            if (line.isEmpty()) continue;
            try {
                routes.add(parseLine(line));
            } catch (IllegalArgumentException e) {
                if (errors != null) errors.add(new ParseError(i + 1, e.getMessage()));
            }
        }
        return routes;
    }

    private static TelegramRoute parseLine(String line) {
        int eq = line.indexOf('=');
        if (eq < 0) throw new IllegalArgumentException("missing '='");
        String phoneKey = PhoneKey.of(line.substring(0, eq));
        if (phoneKey == null) throw new IllegalArgumentException("no phone number before '='");
        String[] parts = line.substring(eq + 1).trim().split("\\s+");
        String kind = parts[0].toLowerCase(java.util.Locale.ROOT);
        if (kind.equals("person")) {
            String username = null;
            if (parts.length >= 2) {
                username = parts[1].startsWith("@") ? parts[1].substring(1) : parts[1];
                if (!username.matches("[A-Za-z0-9_]{4,32}")) {
                    throw new IllegalArgumentException("not a Telegram username: " + parts[1]);
                }
            }
            return TelegramRoute.person(phoneKey, username);
        }
        if (kind.equals("group")) {
            if (parts.length < 4) {
                throw new IllegalArgumentException("group needs: chat id, account id (or -), title");
            }
            long chatId = parseId(parts[1], true, "chat id");
            long account = parts[2].equals("-") ? 0 : parseId(parts[2], false, "account id");
            StringBuilder title = new StringBuilder();
            for (int j = 3; j < parts.length; j++) {
                if (title.length() > 0) title.append(' ');
                title.append(parts[j]);
            }
            return TelegramRoute.group(phoneKey, chatId, account, title.toString());
        }
        throw new IllegalArgumentException("expected 'person' or 'group', got '" + parts[0] + "'");
    }

    /**
     * A positive Telegram id of up to 15 digits. With {@code webForm}, a group id as
     * Telegram Web shows it (-123 or -100123) is accepted and the prefix stripped.
     */
    static long parseId(String s, boolean webForm, String what) {
        String t = s;
        if (webForm) {
            if (t.startsWith("-100") && t.length() > 4) t = t.substring(4);
            else if (t.startsWith("-")) t = t.substring(1);
        }
        if (!t.matches("[0-9]{1,15}") || Long.parseLong(t) <= 0) {
            throw new IllegalArgumentException("bad " + what + ": " + s);
        }
        return Long.parseLong(t);
    }

    /** Returns the route for this number, or null. */
    public static TelegramRoute find(List<TelegramRoute> routes, String rawNumber) {
        String key = PhoneKey.of(rawNumber);
        if (key == null) return null;
        for (TelegramRoute r : routes) {
            if (r.phoneKey.equals(key)) return r;
        }
        return null;
    }

    /** The link that opens the route's chat (with the text filled in, for people). */
    public static String linkFor(TelegramRoute route, String body) {
        if (route.typesText()) {
            StringBuilder sb = new StringBuilder("tg://openmessage?")
                    .append(route.type == TelegramRoute.Type.CHAT ? "user_id=" : "chat_id=")
                    .append(route.chatId);
            if (route.accountUserId != 0) sb.append("&account_user_id=").append(route.accountUserId);
            return sb.toString();
        }
        String target = route.username != null ? route.username : "+" + route.phoneKey;
        String url = "https://t.me/" + target;
        if (body != null && !body.isEmpty()) url += "?text=" + encode(body);
        return url;
    }

    /** Drops a comment: '#' at the start of the line, or a '#' with whitespace on both sides. */
    static String stripComment(String line) {
        if (line.trim().startsWith("#")) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\s#(\\s|$)").matcher(line);
        return m.find() ? line.substring(0, m.start()) : line;
    }

    private static String encode(String s) {
        try {
            // URLEncoder writes spaces as '+', which Telegram would show literally.
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }
}
