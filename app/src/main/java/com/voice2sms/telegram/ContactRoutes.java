package com.voice2sms.telegram;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads Telegram routes from the phone's contacts. Two lookups with opposite
 * failure rules, kept apart on purpose:
 * <ul>
 *   <li>{@link #chatContact}: a placeholder number (555-0100 to 555-0199) stands
 *       for a Telegram chat. Its contact's website field holds a
 *       {@link TelegramLink tg://openmessage link} and its name is the chat's title.
 *       Fails closed: a bad link, or contacts that disagree, is a problem and
 *       nothing is sent.</li>
 *   <li>{@link #person}: a real number belongs to someone on Telegram (Telegram's
 *       own contact entry has it, see {@link TelegramProfiles}). Fails open: anything unclear means "not
 *       Telegram", and the message goes by SMS. Links on a real number's contact are
 *       ignored: a real number never opens a group or a chat by id.</li>
 * </ul>
 * Callers must hold READ_CONTACTS. Each lookup is a few small queries.
 */
final class ContactRoutes {

    private ContactRoutes() {}

    /** Route for a placeholder number's contact, a problem, or neither when no contact has it. */
    static TelegramRouter.Result chatContact(ContentResolver cr, String recipient, String key) {
        // Each contact with this number, and the chat its link points at (null: no link).
        List<TelegramRoute> chats = new ArrayList<>();
        for (Map.Entry<Long, String> c : contactsWithNumber(cr, recipient, key).entrySet()) {
            String name = c.getValue();
            TelegramRoute mine = null;
            for (String site : websites(cr, c.getKey())) {
                if (!TelegramLink.looksLikeLink(site)) continue;
                TelegramRoute r;
                try {
                    r = TelegramLink.toRoute(site, key, name);
                } catch (IllegalArgumentException e) {
                    return TelegramRouter.Result.problem("The Telegram link on \"" + name
                            + "\" isn't valid (" + e.getMessage() + "). Not sent.");
                }
                if (mine != null && !sameChat(mine, r)) return conflict(recipient);
                mine = r;
            }
            chats.add(mine);
        }
        TelegramRoute first = null;
        boolean unlinked = false;
        for (TelegramRoute r : chats) {
            if (r == null) {
                unlinked = true;
            } else if (first == null) {
                first = r;
            } else if (!sameChat(first, r)) {
                return conflict(recipient);
            }
        }
        if (first == null) return TelegramRouter.Result.NONE;
        // A second contact with this number but no link: we can't tell who the message is for.
        if (unlinked) return conflict(recipient);
        return TelegramRouter.Result.route(first);
    }

    private static TelegramRouter.Result conflict(String recipient) {
        return TelegramRouter.Result.problem("Contacts with " + recipient
                + " don't all point at the same Telegram chat. Not sent.");
    }

    private static boolean sameChat(TelegramRoute a, TelegramRoute b) {
        return a.type == b.type && a.chatId == b.chatId && a.accountUserId == b.accountUserId
                && TelegramTitles.normalize(a.title).equals(TelegramTitles.normalize(b.title));
    }

    /**
     * Telegram's "Message +number" entry on a person.
     * @see TelegramProfiles
     */
    private static final String PROFILE =
            "vnd.android.cursor.item/vnd.org.telegram.messenger.android.profile";

    /** Route for a real number that the installed Telegram has an entry for, or null. */
    static TelegramRoute person(ContentResolver cr, String key, String telegramPackage) {
        Map<Long, String[]> entries = new LinkedHashMap<>(); // raw contact: account, user id, label
        Map<Long, String> names = new HashMap<>();
        // Telegram's package is also its account type. Only the build the link opens in counts.
        try (Cursor c = cr.query(ContactsContract.RawContactsEntity.CONTENT_URI,
                new String[]{ContactsContract.RawContactsEntity._ID,
                        ContactsContract.RawContacts.ACCOUNT_NAME,
                        ContactsContract.RawContactsEntity.MIMETYPE,
                        ContactsContract.RawContactsEntity.DATA1,
                        ContactsContract.RawContactsEntity.DATA3},
                ContactsContract.RawContacts.ACCOUNT_TYPE + "=? AND "
                        + ContactsContract.RawContactsEntity.DELETED + "=0 AND "
                        + ContactsContract.RawContactsEntity.MIMETYPE + " IN (?,?)",
                new String[]{telegramPackage, PROFILE,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE}, null)) {
            if (c == null) return null;
            while (c.moveToNext()) {
                if (PROFILE.equals(c.getString(2))) {
                    entries.put(c.getLong(0), new String[]{c.getString(1), c.getString(3), c.getString(4)});
                } else {
                    names.put(c.getLong(0), c.getString(3)); // display name
                }
            }
        }
        List<TelegramProfiles.Row> rows = new ArrayList<>();
        for (Map.Entry<Long, String[]> e : entries.entrySet()) {
            String[] v = e.getValue();
            rows.add(new TelegramProfiles.Row(v[0], v[1], v[2], names.get(e.getKey())));
        }
        return TelegramProfiles.find(rows, key);
    }

    /** Names of the contacts with a number whose key is exactly {@code key}, by contact id. */
    private static Map<Long, String> contactsWithNumber(ContentResolver cr, String recipient, String key) {
        Map<Long, String> out = new LinkedHashMap<>();
        Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(recipient));
        try (Cursor c = cr.query(uri, new String[]{
                ContactsContract.PhoneLookup._ID,
                ContactsContract.PhoneLookup.NUMBER,
                ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null)) {
            if (c == null) return out;
            while (c.moveToNext()) {
                // The lookup matches loosely (the last digits); insist on the whole number.
                if (!key.equals(PhoneKey.of(c.getString(1)))) continue;
                out.put(c.getLong(0), c.getString(2));
            }
        }
        return out;
    }

    private static List<String> websites(ContentResolver cr, long contactId) {
        List<String> out = new ArrayList<>();
        try (Cursor c = cr.query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Website.URL},
                ContactsContract.Data.CONTACT_ID + "=? AND " + ContactsContract.Data.MIMETYPE + "=?",
                new String[]{String.valueOf(contactId),
                        ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE}, null)) {
            if (c == null) return out;
            while (c.moveToNext()) {
                String s = c.getString(0);
                if (s != null) out.add(s);
            }
        }
        return out;
    }
}
