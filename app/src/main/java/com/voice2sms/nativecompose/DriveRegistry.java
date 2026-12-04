package com.voice2sms.nativecompose;

import java.util.HashSet;
import java.util.Set;

/**
 * One live native-compose drive at a time, keyed by an in-memory request id (R3, R4; N5, F16, F27).
 * Pure: no android.* imports, nothing persisted or logged. Not thread-safe on its own: the adapter
 * calls it from its single driver thread only.
 * <ul>
 *   <li>{@link #start} registers a drive; a drive still running is dropped and its id returned so the
 *       caller can say so (N5, F27).</li>
 *   <li>{@link #isLive}: a stopped, ended or replaced id is dead, so later events for it cause zero
 *       actions (F16).</li>
 *   <li>{@link #fallbackOnce}: the WebView fallback opens exactly once per request id (R4).</li>
 * </ul>
 */
public final class DriveRegistry {

    private String live;
    /** Ids whose single fallback was already granted (in memory, for this process only). */
    private final Set<String> fellBack = new HashSet<>();

    public DriveRegistry() {}

    /** Makes {@code id} the live drive; returns the id it replaced, or null when none was running. */
    public String start(String id) {
        String dropped = live != null && !live.equals(id) ? live : null;
        live = id;
        return dropped;
    }

    /** True while {@code id} is the running drive. */
    public boolean isLive(String id) {
        return id != null && id.equals(live);
    }

    /** True the first time it is asked for {@code id}, false ever after (R4). */
    public boolean fallbackOnce(String id) {
        if (id == null) return false;
        return fellBack.add(id);
    }

    /** Ends {@code id}; a stale id leaves the live drive alone. */
    public void end(String id) {
        if (id != null && id.equals(live)) live = null;
    }
}
