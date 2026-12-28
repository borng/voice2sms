package com.voice2sms.wear;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which watch requests this phone has already taken on. A request may be sent without asking only
 * once, ever: its id is on disk before the send starts, so a redelivery after an app restart or
 * hours later is recognized.
 *
 * <p>What a redelivery means depends on how it comes:
 * <ul>
 *   <li>Within {@link #RECENT_MS} in the same process it is the same delivery twice
 *       ({@link Decision#DUPLICATE}).</li>
 *   <li>Otherwise the phone cannot know whether the first one was sent, so the user is asked once
 *       ({@link Decision#REVIEW_MAYBE_SENT}): never a second send by itself, never a message
 *       dropped unseen.</li>
 * </ul>
 * Holds request ids only, never a number or a text.
 */
final class WearRequestLog {

    enum Decision {
        /** First delivery, recorded: hand it to the auto-send path. */
        SEND,
        /** Already handled, or already shown for review: nothing to do. */
        DUPLICATE,
        /** Taken on earlier, outcome unknown here: show it for review. */
        REVIEW_MAYBE_SENT,
        /** New, but it could not be recorded (disk full): show it for review instead of sending. */
        REVIEW_NOT_SENT
    }

    /** Persistence of the log as one string. */
    interface Store {
        String load();

        /** Durable when it returns true. */
        boolean save(String value);
    }

    static final long RECENT_MS = 5 * 60 * 1000L;
    /** Ids kept on disk, oldest dropped first. By count, not age: a watch can be off for weeks. */
    static final int MAX_IDS = 1000;

    static final String PREFS_NAME = "wear_request_log";
    private static final String KEY_IDS = "ids";
    /** Line prefix of an id whose review was shown; cannot start a valid request id. */
    private static final char SHOWN = '!';

    private static WearRequestLog instance;

    private final Store store;
    /** Ids taken on by this process and when (elapsed realtime). */
    private final Map<String, Long> recent = new HashMap<>();

    WearRequestLog(Store store) {
        this.store = store;
    }

    /** The process-wide log over the private prefs file {@link #PREFS_NAME}. */
    static synchronized WearRequestLog get(Context context) {
        if (instance == null) {
            final SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            instance = new WearRequestLog(new Store() {
                @Override
                public String load() {
                    return prefs.getString(KEY_IDS, "");
                }

                @Override
                public boolean save(String value) {
                    return prefs.edit().putString(KEY_IDS, value).commit();
                }
            });
        }
        return instance;
    }

    /** Takes on request {@code id}, delivered at {@code nowMs} (elapsed realtime). */
    synchronized Decision claim(String id, long nowMs) {
        recent.values().removeIf(at -> nowMs - at >= RECENT_MS);
        if (recent.containsKey(id)) return Decision.DUPLICATE;

        LinkedHashMap<String, Boolean> ids = read();
        Boolean shown = ids.get(id);
        if (shown != null) return shown ? Decision.DUPLICATE : Decision.REVIEW_MAYBE_SENT;

        ids.put(id, false);
        recent.put(id, nowMs);
        return write(ids) ? Decision.SEND : Decision.REVIEW_NOT_SENT;
    }

    /**
     * Request {@code id} went to the user instead of being sent. {@code shown} false (no
     * notification possible) keeps it open, so the next redelivery offers it again.
     */
    synchronized void reviewed(String id, boolean shown) {
        if (!shown) {
            recent.remove(id);
            return;
        }
        LinkedHashMap<String, Boolean> ids = read();
        ids.put(id, true);
        write(ids);
    }

    /** id → review shown, oldest first. */
    private LinkedHashMap<String, Boolean> read() {
        LinkedHashMap<String, Boolean> ids = new LinkedHashMap<>();
        String value = store.load();
        if (value == null) return ids;
        for (String line : value.split("\n")) {
            if (line.isEmpty()) continue;
            boolean shown = line.charAt(0) == SHOWN;
            ids.put(shown ? line.substring(1) : line, shown);
        }
        return ids;
    }

    private boolean write(LinkedHashMap<String, Boolean> ids) {
        int drop = ids.size() - MAX_IDS;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Boolean> e : ids.entrySet()) {
            if (drop-- > 0) continue;
            if (sb.length() > 0) sb.append('\n');
            if (e.getValue()) sb.append(SHOWN);
            sb.append(e.getKey());
        }
        return store.save(sb.toString());
    }
}
