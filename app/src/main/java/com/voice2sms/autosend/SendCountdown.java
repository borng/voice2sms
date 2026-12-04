package com.voice2sms.autosend;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure countdown core for voice auto-sends (R8; D72, OD73, OD77, OD80, OD83, OD91).
 *
 * <p>One instance per process ({@link #get()}); tests construct their own. Time is always passed
 * in. States: IDLE (unknown id), PENDING (accepted, page not ready) -> COUNTING -> FIRED ->
 * SENT | FAILED; UNDONE; EXPIRED. SENT, FAILED, UNDONE and EXPIRED are terminal: the id is kept
 * for the process life and never restarts (OD77), so a stale intent or a reload can't re-arm it.
 *
 * <p>Thread-safe: every method is synchronized (UI thread, bridge thread and receivers call it).
 */
public final class SendCountdown {

    /** A PENDING id whose page never reported ready within this time is EXPIRED by {@link #tick}. */
    public static final long READY_TIMEOUT_MS = 45_000L;
    /** Upper bound of the countdown when the delay is on (OD83). */
    public static final long MAX_DURATION_MS = 30_000L;

    public enum State { IDLE, PENDING, COUNTING, FIRED, SENT, FAILED, UNDONE, EXPIRED }

    /** What one {@link #tick} moved: ids that just FIRED and ids that just EXPIRED, each once. */
    public static final class Tick {
        public final List<String> fired;
        public final List<String> expired;

        Tick(List<String> fired, List<String> expired) {
            this.fired = Collections.unmodifiableList(fired);
            this.expired = Collections.unmodifiableList(expired);
        }
    }

    private static final class Entry {
        State state;
        final long acceptedAt;
        long deadline;

        Entry(long acceptedAt) {
            this.state = State.PENDING;
            this.acceptedAt = acceptedAt;
        }
    }

    private static final SendCountdown INSTANCE = new SendCountdown();

    /** The process-wide countdown. */
    public static SendCountdown get() {
        return INSTANCE;
    }

    /** Insertion-ordered so a tick reports ids in the order they were accepted. */
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public SendCountdown() {}

    /**
     * Effective countdown length (OD73, OD83, OD91). Delay on: the setting, raised to the
     * accessibility recommended timeout when that is longer, capped at 30 s. Delay off: the legacy
     * {@code auto_send_delay}×1000 unchanged (the caller adds the jitter; no countdown UI).
     */
    public static long effectiveDurationMs(boolean enabled, int settingS, long recommendedMs, long legacyMs) {
        if (!enabled) return legacyMs;
        return Math.min(MAX_DURATION_MS, Math.max(settingS * 1000L, recommendedMs));
    }

    /** IDLE -> PENDING. Any id already seen (live or terminal) is refused, unchanged. */
    public synchronized boolean accept(String id, long now) {
        if (id == null || entries.containsKey(id)) return false;
        entries.put(id, new Entry(now));
        return true;
    }

    /**
     * PENDING -> COUNTING with deadline {@code now + durationMs}. COUNTING: no change, the original
     * deadline is kept (a reload re-reports ready), returns true. Anything else: false, no change.
     */
    public synchronized boolean start(String id, long durationMs, long now) {
        Entry e = id == null ? null : entries.get(id);
        if (e == null) return false;
        if (e.state == State.COUNTING) return true;
        if (e.state != State.PENDING) return false;
        e.state = State.COUNTING;
        e.deadline = now + Math.max(0L, durationMs);
        return true;
    }

    /** PENDING/COUNTING -> UNDONE; else false. */
    public synchronized boolean undo(String id) {
        return move(id, State.UNDONE, State.PENDING, State.COUNTING);
    }

    /** The page clicked Send: FIRED -> SENT; else false. */
    public synchronized boolean clicked(String id) {
        return move(id, State.SENT, State.FIRED);
    }

    /** The page could not click Send: FIRED -> FAILED; else false. */
    public synchronized boolean failed(String id) {
        return move(id, State.FAILED, State.FIRED);
    }

    /** Superseded or destroyed: PENDING/COUNTING -> EXPIRED; else false. */
    public synchronized boolean end(String id) {
        return move(id, State.EXPIRED, State.PENDING, State.COUNTING);
    }

    /**
     * Moves COUNTING ids whose deadline has passed to FIRED and PENDING ids accepted more than
     * {@link #READY_TIMEOUT_MS} ago to EXPIRED. Each id is reported once, in acceptance order.
     */
    /** Final review S1: a COUNTING id found more than this past its deadline expires, never fires. */
    public static final long LATE_LIMIT_MS = 10_000;

    public synchronized Tick tick(long now) {
        List<String> fired = new ArrayList<>();
        List<String> expired = new ArrayList<>();
        for (Map.Entry<String, Entry> me : entries.entrySet()) {
            Entry e = me.getValue();
            if (e.state == State.COUNTING && now - e.deadline > LATE_LIMIT_MS) {
                // Final review S1: the tick slept (device suspend) far past the deadline: a send
                // minutes later would surprise the user, so it ends "Not sent" instead.
                e.state = State.EXPIRED;
                expired.add(me.getKey());
            } else if (e.state == State.COUNTING && now >= e.deadline) {
                e.state = State.FIRED;
                fired.add(me.getKey());
            } else if (e.state == State.PENDING && now - e.acceptedAt > READY_TIMEOUT_MS) {
                e.state = State.EXPIRED;
                expired.add(me.getKey());
            }
        }
        return new Tick(fired, expired);
    }

    public synchronized State state(String id) {
        Entry e = id == null ? null : entries.get(id);
        return e == null ? State.IDLE : e.state;
    }

    /** The fire time of a COUNTING (or later) id; 0 when it never counted. */
    public synchronized long deadline(String id) {
        Entry e = id == null ? null : entries.get(id);
        return e == null ? 0L : e.deadline;
    }

    private boolean move(String id, State to, State... from) {
        Entry e = id == null ? null : entries.get(id);
        if (e == null) return false;
        for (State f : from) {
            if (e.state == f) {
                e.state = to;
                return true;
            }
        }
        return false;
    }
}
