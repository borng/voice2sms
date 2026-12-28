package com.voice2sms.nativecompose;

import com.voice2sms.sendlater.voice.logic.ComposeThreadMatcher;
import com.voice2sms.sendlater.voice.logic.PhoneNumbers;
import com.voice2sms.sendlater.voice.logic.UiNode;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure state machine that fills Google Voice's share route for one review compose (R3, R4, R5;
 * OD67-OD70, OD81, OD82, OD86, OD87; F2, F3, F10-F12, F15, F16, F21). No android.* imports: the
 * accessibility adapter feeds it fresh active-root snapshots ({@link #onScreen}), its own
 * TYPE_VIEW_CLICKED events ({@link #onClickEvent}) and a clock ({@link #onTimeoutCheck}), and performs
 * the returned {@link Step} on the node the step carries. One instance = one request id; after DONE,
 * FALLBACK or STOP every call returns {@link Action#NONE} (dead id, F16).
 *
 * <p>Route: [ACCOUNT chooser] → SELECT ("New conversation") → NEW_MESSAGE (SET_TEXT the national
 * digits on To, click the first suggestion row whose number, or "Send to &lt;number&gt;", normalizes to
 * the request E.164) → PICKED (chip is ours, click Next once enabled) → THREAD → DONE. After Next, Google
 * Voice shows one of two screens: the conversation (Phase 1 {@link ComposeThreadMatcher} HIGH, F2 title
 * check, composer = body), or, since 2026.11.29, a "New message" screen that keeps the recipient chip in
 * To and holds the body in its composer (ready only with our one chip and composer = body). The driver never clicks a
 * send control: its click targets are exactly the five {@link Target}s (I1).
 *
 * <p>Every abort runs CLEANUP (OD86): (1) after Next only, clear the one editable that holds exactly the
 * body and read back ""; (2) Back while the active root is GV with root pane "Select conversation", at
 * most twice (three times from the "New message" screen after Next), never off GV; (3) one FALLBACK. Takeover (an unexpected recognized screen, a missing own
 * write, a foreign click) stops with no clear and no fallback, except OD87A (a wrong thread holding
 * exactly the body: clear, cleanup, fallback WRONG_THREAD).
 *
 * <p>Privacy (R5): names, numbers, account emails, the title and the composer text are compared in
 * memory only; {@link Step#toString()}, {@link #toString()} and every toast carry none of them.
 */
public final class ShareDriver {

    public static final String GV_PACKAGE = "com.google.android.apps.googlevoice";
    /** Per-state timeout ("waiting for GV" included). */
    public static final long STATE_TIMEOUT_MS = 4000;
    /** Whole-drive timeout. */
    public static final long DRIVE_TIMEOUT_MS = 15000;
    /** At most one click event this soon after an own CLICK step is the driver's own (OD87B). */
    public static final long OWN_CLICK_WINDOW_MS = 1000;
    /** Most Backs CLEANUP takes out of the share task. */
    public static final int MAX_BACKS = 2;
    /** The same from the "New message" screen after Next: the picker is still under it. */
    static final int MAX_BACKS_NEW_COMPOSE = 3;
    /** Nearest ancestor with ACTION_CLICK, at most this many levels up (OD82). */
    static final int MAX_CLICK_LEVELS_UP = 3;

    static final String PANE_SELECT = "Select conversation";
    static final String TEXT_NEW_CONVERSATION = "New conversation";
    static final String TEXT_NEW_MESSAGE = "New message";
    static final String TEXT_TO = "To:";
    static final String TEXT_NEXT = "Next";
    static final String SEND_TO_PREFIX = "Send to ";
    static final String ID_ACCOUNT_SUBTITLE = "account_view_subtitle";
    static final String ID_ACCOUNT_TITLE = "account_view_title";
    static final String ID_POSITIVE_BUTTON = "positive_button";

    static final String TOAST_TOOK_OVER = "You took over: voice2sms stopped filling in Google Voice";
    static final String TOAST_HAD_TEXT = "Google Voice already had text here: check it";
    static final String TOAST_WRONG_THREAD =
            "Google Voice opened a different conversation: your text is in voice2sms";
    static final String TOAST_WRONG_THREAD_NO_TEXT =
            "Google Voice opened a different conversation: opening in voice2sms";
    static final String TOAST_DRAFT = " A draft may remain in Google Voice.";

    public enum State { WAIT_GV, ACCOUNT, SELECT, NEW_MESSAGE, PICKED, THREAD, CLEARING, CLEANUP, DONE, DEAD }

    /**
     * Shared in place of an empty body. Google Voice 2026.12.13 drops a share whose text is empty or only
     * spaces once the account is picked; a zero-width space goes through, and is invisible if it is ever
     * left behind. The driver treats it as the body (waits for it, checks it, clears it in cleanup) and,
     * on our conversation, clears it before DONE.
     */
    public static final String PLACEHOLDER = "\u200B";

    /** No text: how long an empty box on our conversation is given for GV to put the placeholder in. */
    static final long EMPTY_GRACE_MS = 1000;

    public enum Action { NONE, CLICK, SET_TEXT_TO, CLEAR_COMPOSER, BACK, FALLBACK, DONE, STOP }

    /** The only things the driver may click (F21, I1). */
    public enum Target { ACCOUNT_ROW, SHOW_MORE, NEW_CONVERSATION, SUGGESTION_ROW, NEXT }

    /**
     * Why a drive ended early. LAYOUT (an expected screen never recognized) is the one the version
     * breaker counts (R6). GV_UNAVAILABLE: GV never showed a screen. LOCKED: the adapter aborted for a
     * locked or off screen. TAKEOVER / COMPOSER_TEXT: STOP reasons.
     */
    public enum Reason { ACCOUNT, RECIPIENT, TIMEOUT, LAYOUT, GV_UNAVAILABLE, LOCKED, WRONG_THREAD, TAKEOVER, COMPOSER_TEXT }

    /** One decision. {@code node} is the node to act on in the root the step was computed from. */
    public static final class Step {
        public final Action action;
        public final Target target;
        public final UiNode node;
        /** SET_TEXT_TO: the digits to write; CLEAR_COMPOSER: "" (or, with no text, the box minus the placeholder). Null otherwise. */
        public final String text;
        public final Reason reason;
        /** User-facing toast (no content: names, numbers, accounts or message text), or null. */
        public final String toast;

        static final Step NONE = new Step(Action.NONE, null, null, null, null, null);

        Step(Action action, Target target, UiNode node, String text, Reason reason, String toast) {
            this.action = action;
            this.target = target;
            this.node = node;
            this.text = text;
            this.reason = reason;
            this.toast = toast;
        }

        /** Action, target, reason and the text length only (R5). */
        @Override public String toString() {
            StringBuilder sb = new StringBuilder("Step{").append(action);
            if (target != null) sb.append(' ').append(target);
            if (reason != null) sb.append(" reason=").append(reason);
            if (text != null) sb.append(" textLen=").append(text.length());
            return sb.append('}').toString();
        }
    }

    // ------------------------------------------------------------------ request (memory only, R5)

    private final String requestId;
    private final String e164;
    private final String national;
    private final String body;
    /** The request had no text: {@link #body} is {@link #PLACEHOLDER}. */
    private final boolean noText;
    /** CLEARING: clears issued after the first, at most one. */
    private int clearRetries;
    /** No text: when our conversation was first seen with an empty box, or -1. */
    private long emptySinceMs = -1;
    private final String account;
    private final long startMs;

    // ------------------------------------------------------------------ drive state

    private State state = State.WAIT_GV;
    private long stageStartMs;
    private boolean sawGv;
    private Kind lastKind;
    private boolean accountClicked;
    private boolean showMoreClicked;
    private int subtitlesAtShowMore;
    private String rememberedName;
    private boolean nextClicked;

    /** Times of own CLICK steps whose click event hasn't been seen yet, oldest first. */
    private final List<Long> ownClicks = new ArrayList<>();

    // ------------------------------------------------------------------ cleanup state

    private Reason cleanupReason;
    private long cleanupStepMs;
    private boolean clearPhaseDone;
    private boolean clearIssued;
    private boolean clearProven;
    private int[] clearedBounds;
    private int backs;
    private boolean sawNewCompose;
    private boolean draftMayRemain;

    public ShareDriver(String requestId, String e164, String body, String account, long startMs) {
        this.requestId = requestId;
        this.e164 = e164;
        this.national = nationalDigits(e164);
        this.noText = normalize(body).isEmpty();
        this.body = noText ? PLACEHOLDER : body;
        this.account = account;
        this.startMs = startMs;
        this.stageStartMs = startMs;
    }

    public State state() {
        return state;
    }

    /** The request id this driver serves (an in-memory key, never persisted). */
    public String requestId() {
        return requestId;
    }

    // ------------------------------------------------------------------ inputs

    /** A fresh active root ({@code rootPackage} = its package) at {@code nowMs}. */
    public Step onScreen(UiNode root, String rootPackage, long nowMs) {
        if (isFinished()) return Step.NONE;
        Snap s = new Snap(root, rootPackage);
        if (s.kind == Kind.NEW_COMPOSE) sawNewCompose = true;
        if (state == State.CLEANUP) return cleanup(s, nowMs);
        if (timedOut(nowMs)) {
            enterCleanup(timeoutReason(), nowMs);
            return cleanup(s, nowMs);
        }
        if (s.kind == Kind.FOREIGN) return Step.NONE; // F11: never act on a non-GV root
        sawGv = true;
        lastKind = s.kind;
        switch (state) {
            case WAIT_GV:
                if (s.kind == Kind.CHOOSER) {
                    state = State.ACCOUNT;
                    stageStartMs = nowMs;
                    return account(s, nowMs);
                }
                if (s.kind == Kind.SELECT) return newConversation(s, nowMs);
                return Step.NONE;
            case ACCOUNT:
                if (s.kind == Kind.CHOOSER) return accountClicked ? Step.NONE : account(s, nowMs);
                if (s.kind == Kind.SELECT) return newConversation(s, nowMs);
                return Step.NONE;
            case SELECT:
                if (s.kind == Kind.NEWMSG) return writeTo(s, nowMs);
                if (s.kind == Kind.CHOOSER || s.isAfterNext()) return takeover();
                return Step.NONE;
            case NEW_MESSAGE:
                if (s.kind == Kind.NEWMSG) return newMessage(s, nowMs);
                if (s.kind == Kind.CHOOSER || s.kind == Kind.SELECT || s.isAfterNext()) return takeover();
                return Step.NONE;
            case PICKED:
                if (s.kind == Kind.NEWMSG) return picked(s, nowMs);
                if (s.kind == Kind.CHOOSER || s.kind == Kind.SELECT || s.isAfterNext()) return takeover();
                return Step.NONE;
            case CLEARING:
                return cleared(s, nowMs);
            case THREAD:
                if (s.kind == Kind.THREAD) return thread(s, nowMs);
                if (s.kind == Kind.NEW_COMPOSE) return newCompose(s, nowMs);
                if (s.kind == Kind.CHOOSER || s.kind == Kind.SELECT) return takeover();
                return Step.NONE;
            default:
                return Step.NONE;
        }
    }

    /**
     * A TYPE_VIEW_CLICKED event from GV (OD87B): the first one within {@link #OWN_CLICK_WINDOW_MS} after
     * an own CLICK step is the driver's; any other is a takeover. {@code eventMs} is the event's own
     * uptime stamp. It is delivered about 110 ms later, so the next own click can come in between: an event
     * belongs to the latest own click before it, and uses up that click's allowance and every older one.
     */
    public Step onClickEvent(long eventMs) {
        if (isFinished()) return Step.NONE;
        for (int i = ownClicks.size() - 1; i >= 0; i--) {
            long age = eventMs - ownClicks.get(i);
            if (age < 0) continue; // the event predates this click
            if (age > OWN_CLICK_WINDOW_MS) break;
            ownClicks.subList(0, i + 1).clear();
            return Step.NONE;
        }
        ownClicks.clear();
        // Mid-cleanup, once the body was cleared out of GV, the text must still reach the WebView.
        if (state == State.CLEANUP && clearProven) return fallback();
        return takeover();
    }

    /** Clock tick: per-state and whole-drive timeouts, and the CLEANUP step timeout. */
    public Step onTimeoutCheck(long nowMs) {
        if (isFinished()) return Step.NONE;
        if (state == State.CLEANUP) {
            if (nowMs - cleanupStepMs > STATE_TIMEOUT_MS) {
                if (clearIssued && !clearPhaseDone) draftMayRemain = true;
                if (nextClicked && !clearProven) draftMayRemain = true;
                return fallback();
            }
            return Step.NONE;
        }
        if (timedOut(nowMs)) enterCleanup(timeoutReason(), nowMs);
        // CLEANUP decides on the next fresh root.
        return Step.NONE;
    }

    /**
     * An abort decided by the adapter (screen locked, GV start failed): enters CLEANUP, which decides on
     * the next fresh root. No effect once the drive is finished or already cleaning up.
     */
    public Step abort(Reason reason, long nowMs) {
        if (isFinished() || state == State.CLEANUP) return Step.NONE;
        enterCleanup(reason != null ? reason : Reason.TIMEOUT, nowMs);
        return Step.NONE;
    }

    /** State only (R5). */
    @Override public String toString() {
        return "ShareDriver{" + state + (state == State.CLEANUP ? " backs=" + backs : "") + "}";
    }

    // ------------------------------------------------------------------ stages

    private Step account(Snap s, long nowMs) {
        List<UiNode> subtitles = s.withViewId(ID_ACCOUNT_SUBTITLE);
        if (account != null && !account.trim().isEmpty()) {
            String want = account.trim();
            for (UiNode sub : subtitles) {
                if (sub.text != null && sub.text.trim().equalsIgnoreCase(want)) {
                    UiNode row = s.clickable(sub);
                    if (row == null) return Step.NONE;
                    accountClicked = true;
                    return click(Target.ACCOUNT_ROW, row, nowMs);
                }
            }
        }
        if (!showMoreClicked) {
            UiNode more = showMoreRow(s);
            if (more == null) return abortNow(Reason.ACCOUNT, s, nowMs);
            showMoreClicked = true;
            subtitlesAtShowMore = subtitles.size();
            return click(Target.SHOW_MORE, more, nowMs);
        }
        // After the one Show more: a longer list without the account = not there; else wait for it.
        if (subtitles.size() > subtitlesAtShowMore) return abortNow(Reason.ACCOUNT, s, nowMs);
        return Step.NONE;
    }

    /** The chooser row with a title and no subtitle ("… more…"); the one saying "more" if several. */
    private static UiNode showMoreRow(Snap s) {
        List<UiNode> rows = new ArrayList<>();
        List<UiNode> moreRows = new ArrayList<>();
        for (UiNode title : s.withViewId(ID_ACCOUNT_TITLE)) {
            UiNode row = s.clickable(title);
            if (row == null || containsViewId(row, ID_ACCOUNT_SUBTITLE)) continue;
            rows.add(row);
            if (title.text != null && title.text.toLowerCase(java.util.Locale.ROOT).contains("more")) moreRows.add(row);
        }
        if (rows.size() == 1) return rows.get(0);
        return moreRows.size() == 1 ? moreRows.get(0) : null;
    }

    private Step newConversation(Snap s, long nowMs) {
        UiNode button = s.newConversationButton();
        UiNode target = button != null ? s.clickable(button) : null;
        if (target == null) return Step.NONE;
        state = State.SELECT;
        return click(Target.NEW_CONVERSATION, target, nowMs);
    }

    private Step writeTo(Snap s, long nowMs) {
        state = State.NEW_MESSAGE;
        stageStartMs = nowMs;
        return new Step(Action.SET_TEXT_TO, null, s.to, national, null, null);
    }

    /** To written: wait for the rows; click the first qualifying one (F15). */
    private Step newMessage(Snap s, long nowMs) {
        if (!s.chipTexts().isEmpty()) return takeover(); // a recipient the driver didn't pick
        String to = digits(s.to.text);
        if (to.isEmpty()) return Step.NONE; // the write hasn't landed yet
        if (!isOwnDigits(to)) return takeover(); // F10: the driver's own write is gone
        Row row = qualifyingRow(s);
        if (row == null) return Step.NONE;
        // OD101: GV lists "Send to <number>" at once and the contact's own row a moment later. The
        // contact row carries the name the thread title is checked against, so give it time.
        if (row.name == null && nowMs - stageStartMs < SEND_TO_WAIT_MS) return Step.NONE;
        rememberedName = row.name;
        state = State.PICKED;
        return click(Target.SUGGESTION_ROW, row.click, nowMs);
    }

    /** Row clicked: the chip must be ours; click Next once it offers ACTION_CLICK. */
    private Step picked(Snap s, long nowMs) {
        List<String> chips = s.chipTexts();
        String to = digits(s.to.text);
        String toText = s.to.text != null ? s.to.text.trim() : "";
        if (chips.isEmpty()) {
            if (toText.isEmpty() || isOwnDigits(to)) return Step.NONE; // the pick hasn't landed yet
            return takeover();
        }
        for (String chip : chips) {
            if (!isOurRecipient(chip)) return takeover();
        }
        if (!toText.isEmpty()) return isOwnDigits(to) ? Step.NONE : takeover();
        UiNode label = s.byText(TEXT_NEXT);
        UiNode next = label != null ? s.clickable(label) : null;
        if (next == null) return Step.NONE; // disabled: no ACTION_CLICK yet
        state = State.THREAD;
        nextClicked = true;
        return click(Target.NEXT, next, nowMs);
    }

    /** After Next: F2 title check, then composer = body → DONE. */
    private Step thread(Snap s, long nowMs) {
        ComposeThreadMatcher.Result r = s.thread;
        if (isOurRecipient(r.title)) return composerCheck(r.draft, s.composerIn(r.anchor), nowMs);
        // OD87A; with no text the placeholder may not show, but a wrong conversation after Next is still GV's.
        if (emptyBody() || s.editablesHolding(body).size() == 1) return abortNow(Reason.WRONG_THREAD, s, nowMs);
        return takeover();
    }

    /**
     * After Next, when GV stays on "New message": ready only with exactly one chip, ours, and composer =
     * body. No chip or no text yet = still loading. Any other recipient set is the wrong conversation.
     */
    private Step newCompose(Snap s, long nowMs) {
        List<String> chips = s.newComposeChips;
        String draft = s.newComposer.text;
        if (chips.isEmpty() || (!noText && normalize(draft).isEmpty())) return Step.NONE;
        if (chips.size() == 1 && isOurRecipient(chips.get(0))) return composerCheck(draft, s.newComposer, nowMs);
        if (emptyBody() || s.editablesHolding(body).size() == 1) return abortNow(Reason.WRONG_THREAD, s, nowMs); // OD87A
        return takeover();
    }

    /**
     * Our recipient is confirmed: DONE with exactly the body, else STOP and leave the text alone. With no
     * text, the box holding exactly the placeholder is cleared first (CLEARING, then DONE); anything else
     * in it is the user's and is left as it is. DONE carries the composer (null if not found): the adapter
     * puts the cursor at its end and raises the keyboard there, so the user can type or send at once.
     */
    private Step composerCheck(String draft, UiNode composer, long nowMs) {
        if (noText) return noTextCheck(draft != null ? draft : "", composer, nowMs);
        if (normalize(draft).equals(normalize(body))) {
            state = State.DONE;
            return new Step(Action.DONE, null, composer, null, null, null);
        }
        state = State.DEAD;
        return new Step(Action.STOP, null, null, null, Reason.COMPOSER_TEXT, TOAST_HAD_TEXT);
    }

    // ------------------------------------------------------------------ CLEANUP (OD86)

    private void enterCleanup(Reason reason, long nowMs) {
        state = State.CLEANUP;
        cleanupReason = reason;
        cleanupStepMs = nowMs;
        clearPhaseDone = !nextClicked; // the clear is for after Next only
        // OD100: keep ownClicks; the event for our own last click (often Next) can arrive after
        // the first look that aborts, and must not read as a takeover mid-cleanup.
    }

    private Step abortNow(Reason reason, Snap s, long nowMs) {
        enterCleanup(reason, nowMs);
        return cleanup(s, nowMs);
    }

    private Step cleanup(Snap s, long nowMs) {
        cleanupStepMs = nowMs;
        boolean gv = s.kind != Kind.FOREIGN;
        if (!clearPhaseDone) {
            if (clearIssued) {
                // Read back: the cleared composer must now read "".
                clearPhaseDone = true;
                UiNode e = gv ? s.clearedComposer(clearedBounds) : null;
                if (e != null && normalize(e.text).isEmpty()) {
                    clearProven = true;
                } else {
                    draftMayRemain = true;
                }
            } else {
                List<UiNode> holding = gv ? s.editablesHolding(body) : new ArrayList<UiNode>();
                if (holding.size() == 1) {
                    clearIssued = true;
                    clearedBounds = holding.get(0).bounds.clone();
                    return new Step(Action.CLEAR_COMPOSER, null, holding.get(0), "", null, null);
                }
                clearPhaseDone = true;
                draftMayRemain = true; // after Next, nothing provably ours to clear
            }
        }
        if (gv && s.root != null && PANE_SELECT.equals(s.root.paneTitle)) {
            if (backs < (sawNewCompose ? MAX_BACKS_NEW_COMPOSE : MAX_BACKS)) {
                backs++;
                return new Step(Action.BACK, null, null, null, null, null);
            }
            draftMayRemain = true; // the share task is still up
        }
        return fallback();
    }

    private Step fallback() {
        Reason reason = cleanupReason != null ? cleanupReason : Reason.TIMEOUT;
        state = State.DEAD;
        // No body: no text of ours was ever in GV, so no draft of ours can remain.
        String toast = emptyBody() && reason == Reason.WRONG_THREAD ? TOAST_WRONG_THREAD_NO_TEXT
                : fallbackToast(reason, draftMayRemain && !emptyBody());
        return new Step(Action.FALLBACK, null, null, null, reason, toast);
    }

    static String fallbackToast(Reason reason, boolean draftMayRemain) {
        String t;
        switch (reason) {
            case WRONG_THREAD:
                t = TOAST_WRONG_THREAD;
                break;
            case ACCOUNT:
                t = "Opening in voice2sms: the Google Voice account wasn't found";
                break;
            case RECIPIENT:
                t = "Opening in voice2sms: the number wasn't found in Google Voice";
                break;
            case LAYOUT:
                t = "Opening in voice2sms: Google Voice's screen wasn't recognized";
                break;
            case GV_UNAVAILABLE:
                t = "Opening in voice2sms: Google Voice didn't open";
                break;
            case LOCKED:
                t = "Opening in voice2sms: the screen is locked";
                break;
            case TAKEOVER:
                t = "Opening in voice2sms: you took over";
                break;
            case TIMEOUT:
            default:
                t = "Opening in voice2sms: Google Voice took too long";
                break;
        }
        return draftMayRemain ? t + "." + TOAST_DRAFT : t;
    }

    // ------------------------------------------------------------------ helpers

    private boolean isFinished() {
        return state == State.DONE || state == State.DEAD;
    }

    private boolean timedOut(long nowMs) {
        return nowMs - startMs > DRIVE_TIMEOUT_MS || nowMs - stageStartMs > STATE_TIMEOUT_MS;
    }

    private Reason timeoutReason() {
        if (state == State.WAIT_GV && !sawGv) return Reason.GV_UNAVAILABLE;
        if (lastKind == Kind.OTHER) return Reason.LAYOUT;
        if (state == State.ACCOUNT && showMoreClicked && !accountClicked) return Reason.ACCOUNT;
        if (state == State.NEW_MESSAGE && lastKind == Kind.NEWMSG) return Reason.RECIPIENT;
        return Reason.TIMEOUT;
    }

    private Step click(Target target, UiNode node, long nowMs) {
        ownClicks.add(nowMs);
        stageStartMs = nowMs;
        return new Step(Action.CLICK, target, node, null, null, null);
    }

    private Step takeover() {
        state = State.DEAD;
        ownClicks.clear();
        return new Step(Action.STOP, null, null, null, Reason.TAKEOVER, TOAST_TOOK_OVER);
    }

    private boolean isOwnDigits(String digits) {
        return digits.equals(national) || digits.equals("1" + national);
    }

    /** F2: equals the remembered row name, or parses to the request number. */
    private boolean isOurRecipient(String label) {
        if (label == null) return false;
        String t = label.trim();
        if (t.isEmpty()) return false;
        if (rememberedName != null && sameContactName(t, rememberedName)) return true;
        return e164 != null && e164.equals(PhoneNumbers.toE164(t, "US"));
    }

    /**
     * OD99: the suggestion row shows the phone's contact name ("Greg Born") while GV's thread title
     * can show its own name for the same person ("Gregory Born"). Equal ignoring case, or the same
     * number of words where the last words are equal and each other word is a prefix (3+ letters)
     * of its counterpart. "Sam Doe" never matches "Alex Doe". Anything else is not confirmed.
     */
    static boolean sameContactName(String title, String rowName) {
        if (title == null || rowName == null) return false;
        String a = title.trim().toLowerCase(java.util.Locale.ROOT);
        String b = rowName.trim().toLowerCase(java.util.Locale.ROOT);
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        String[] x = a.split("\\s+");
        String[] y = b.split("\\s+");
        if (x.length != y.length) return false;
        int last = x.length - 1;
        if (last > 0 && !x[last].equals(y[last])) return false;
        for (int i = 0; i < x.length; i++) {
            if (i == last && last > 0) continue;
            String shorter = x[i].length() <= y[i].length() ? x[i] : y[i];
            String longer = shorter == x[i] ? y[i] : x[i];
            if (shorter.length() < 3 || !longer.startsWith(shorter)) return false;
        }
        return true;
    }

    /** OD101: how long a bare "Send to" row waits for the contact's own row after the To write. */
    static final long SEND_TO_WAIT_MS = 500;

    /** The first qualifying contact row (with a name); else the first qualifying "Send to" row. */
    private Row qualifyingRow(Snap s) {
        Row bareRow = null;
        for (UiNode n : s.flat) {
            if (n.text == null || n.editable || !s.insideCollection(n) || s.inside(n, s.to)) continue;
            String t = n.text.trim();
            boolean sendTo = t.startsWith(SEND_TO_PREFIX);
            String number = sendTo ? t.substring(SEND_TO_PREFIX.length()) : t;
            if (e164 == null || !e164.equals(PhoneNumbers.toE164(number, "US"))) continue;
            UiNode click = s.clickable(n);
            if (click == null) continue;
            String name = sendTo ? null : rowName(click, n);
            if (name != null) return new Row(click, name);
            if (bareRow == null) bareRow = new Row(click, null);
        }
        return bareRow;
    }

    /** The row's first text that is not a number (the contact name), or null. */
    private static String rowName(UiNode row, UiNode numberNode) {
        List<UiNode> all = new ArrayList<>();
        flatten(row, all);
        for (UiNode n : all) {
            if (n == numberNode || n.text == null) continue;
            String t = n.text.trim();
            if (!t.isEmpty() && PhoneNumbers.toE164(t, "US") == null) return t;
        }
        return null;
    }

    static String nationalDigits(String e164) {
        String d = digits(e164);
        if (e164 != null && e164.startsWith("+1") && d.length() == 11) return d.substring(1);
        return d;
    }

    static String digits(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        return sb.toString();
    }

    /** The request had no text (a contact card's SMS button): the placeholder stands in for it. */
    private boolean emptyBody() {
        return noText;
    }

    /**
     * No text, our recipient confirmed. An empty box gets {@link #EMPTY_GRACE_MS} for GV to put the
     * placeholder in, then DONE. A box holding the placeholder (alone, or added to a draft) has just the
     * placeholder taken out (CLEARING); a box without it is the user's and is left as it is.
     */
    private Step noTextCheck(String draft, UiNode composer, long nowMs) {
        if (draft.isEmpty()) {
            if (emptySinceMs < 0) emptySinceMs = nowMs;
            if (nowMs - emptySinceMs < EMPTY_GRACE_MS) return Step.NONE;
            state = State.DONE;
            return new Step(Action.DONE, null, composer, null, null, null);
        }
        if (draft.contains(PLACEHOLDER) && composer != null) {
            state = State.CLEARING;
            stageStartMs = nowMs;
            return clearPlaceholder(composer);
        }
        state = State.DONE;
        return new Step(Action.DONE, null, composer, null, null, null);
    }

    /** Writes the box back without the placeholder (for a box holding only it: ""). */
    private static Step clearPlaceholder(UiNode composer) {
        String rest = composer.text != null ? composer.text.replace(PLACEHOLDER, "") : "";
        return new Step(Action.CLEAR_COMPOSER, null, composer, rest, null, null);
    }

    /**
     * CLEARING: the look after the placeholder was taken out. The recipient is checked again (another
     * conversation now = WRONG_THREAD fallback); a box still holding the placeholder gets one more clear;
     * then DONE on the composer. Off GV or on a screen not yet recognized, wait (the stage timeout holds).
     */
    private Step cleared(Snap s, long nowMs) {
        UiNode composer;
        if (s.kind == Kind.THREAD) {
            if (!isOurRecipient(s.thread.title)) return abortNow(Reason.WRONG_THREAD, s, nowMs);
            composer = s.composerIn(s.thread.anchor);
        } else if (s.kind == Kind.NEW_COMPOSE) {
            List<String> chips = s.newComposeChips;
            if (chips.isEmpty()) return Step.NONE;
            if (chips.size() != 1 || !isOurRecipient(chips.get(0))) return abortNow(Reason.WRONG_THREAD, s, nowMs);
            composer = s.newComposer;
        } else {
            return Step.NONE;
        }
        if (composer != null && composer.text != null && composer.text.contains(PLACEHOLDER) && clearRetries < 1) {
            clearRetries++;
            return clearPlaceholder(composer);
        }
        state = State.DONE;
        return new Step(Action.DONE, null, composer, null, null, null);
    }

    /** Line endings to "\n" and trailing whitespace dropped. */
    static String normalize(String s) {
        if (s == null) return "";
        String t = s.replace("\r\n", "\n").replace('\r', '\n');
        int end = t.length();
        while (end > 0 && Character.isWhitespace(t.charAt(end - 1))) end--;
        return t.substring(0, end);
    }

    /** True when the node's viewId is {@code name} or ends with ":id/" + {@code name} (OD81). */
    static boolean hasViewId(UiNode n, String name) {
        String v = n.viewId;
        return v != null && name != null && (v.equals(name) || v.endsWith(":id/" + name));
    }

    private static boolean containsViewId(UiNode n, String id) {
        if (hasViewId(n, id)) return true;
        for (UiNode c : n.children) if (containsViewId(c, id)) return true;
        return false;
    }

    private static void flatten(UiNode n, List<UiNode> out) {
        out.add(n);
        for (UiNode c : n.children) flatten(c, out);
    }

    private static final class Row {
        final UiNode click;
        final String name;

        Row(UiNode click, String name) {
            this.click = click;
            this.name = name;
        }
    }

    // ------------------------------------------------------------------ screen signatures

    private enum Kind { FOREIGN, CHOOSER, SELECT, NEWMSG, NEW_COMPOSE, THREAD, OTHER }

    /** One classified root (R3 signatures over the fixture README). */
    private final class Snap {
        final UiNode root;
        final Kind kind;
        final List<UiNode> flat = new ArrayList<>();
        final Map<UiNode, UiNode> parent = new IdentityHashMap<>();
        UiNode to;
        ComposeThreadMatcher.Result thread;
        /** NEW_COMPOSE only: the message box and the To row's texts other than its label. */
        UiNode newComposer;
        List<String> newComposeChips;

        Snap(UiNode root, String pkg) {
            this.root = root;
            if (root == null || !GV_PACKAGE.equals(pkg)) {
                kind = Kind.FOREIGN;
                return;
            }
            walk(root, null);
            kind = classify();
        }

        private void walk(UiNode n, UiNode p) {
            if (p != null) parent.put(n, p);
            flat.add(n);
            for (UiNode c : n.children) walk(c, n);
        }

        private Kind classify() {
            if (!withViewId(ID_ACCOUNT_SUBTITLE).isEmpty()) return Kind.CHOOSER;
            if (PANE_SELECT.equals(root.paneTitle) && newConversationButton() != null) return Kind.SELECT;
            // Before NEWMSG: with the cursor in its composer this screen would pass for the picker.
            if (isNewCompose()) return Kind.NEW_COMPOSE;
            if (byText(TEXT_NEW_MESSAGE) != null) {
                for (UiNode n : flat) {
                    if (n.editable && n.focused) {
                        to = n;
                        return Kind.NEWMSG;
                    }
                }
            }
            ComposeThreadMatcher.Result r = ComposeThreadMatcher.match(root);
            if (r.isHigh()) {
                thread = r;
                return Kind.THREAD;
            }
            return Kind.OTHER;
        }

        /** A screen only Next leads to. */
        boolean isAfterNext() {
            return kind == Kind.THREAD || kind == Kind.NEW_COMPOSE;
        }

        /**
         * "New message" after Next: the title, a "To:" row, and exactly one editable, a writable
         * EditText below that row. On the picker the one editable is the To field, inside the row.
         */
        private boolean isNewCompose() {
            UiNode composer = null;
            UiNode label = null;
            boolean title = false;
            for (UiNode n : flat) {
                if (n.editable) {
                    if (composer != null) return false;
                    composer = n;
                } else if (n.text != null) {
                    String t = n.text.trim();
                    if (TEXT_NEW_MESSAGE.equals(t)) title = true;
                    if (label == null && TEXT_TO.equals(t)) label = n;
                }
            }
            UiNode row = label != null ? parent.get(label) : null;
            if (!title || row == null || composer == null || inside(composer, row)) return false;
            if (!composer.isClass("EditText") || !composer.hasAction(UiNode.ACTION_SET_TEXT) || !composer.visible
                    || composer.top() < row.bottom()) {
                return false;
            }
            newComposer = composer;
            newComposeChips = new ArrayList<>();
            List<UiNode> inRow = new ArrayList<>();
            flatten(row, inRow);
            for (UiNode n : inRow) {
                if (n != label && n.text != null && !n.text.trim().isEmpty()) newComposeChips.add(n.text);
            }
            return true;
        }

        List<UiNode> withViewId(String id) {
            List<UiNode> out = new ArrayList<>();
            for (UiNode n : flat) if (hasViewId(n, id)) out.add(n);
            return out;
        }

        UiNode newConversationButton() {
            for (UiNode n : withViewId(ID_POSITIVE_BUTTON)) {
                if (n.text != null && TEXT_NEW_CONVERSATION.equals(n.text.trim())) return n;
            }
            return null;
        }

        UiNode byText(String text) {
            for (UiNode n : flat) if (n.text != null && text.equals(n.text.trim())) return n;
            return null;
        }

        /** The node itself or its nearest ancestor (at most 3 up) offering ACTION_CLICK (OD82). */
        UiNode clickable(UiNode n) {
            UiNode cur = n;
            for (int up = 0; cur != null && up <= MAX_CLICK_LEVELS_UP; up++, cur = parent.get(cur)) {
                if (cur.hasClickAction) return cur;
            }
            return null;
        }

        boolean insideCollection(UiNode n) {
            for (UiNode a = parent.get(n); a != null; a = parent.get(a)) {
                if (a.isCollection()) return true;
            }
            return false;
        }

        /** True when {@code n} is {@code anc} or below it. */
        boolean inside(UiNode n, UiNode anc) {
            if (anc == null) return false;
            for (UiNode a = n; a != null; a = parent.get(a)) {
                if (a == anc) return true;
            }
            return false;
        }

        /** Texts next to the To field inside its container (the recipient chip), not inside the field. */
        List<String> chipTexts() {
            List<String> out = new ArrayList<>();
            UiNode box = to != null ? parent.get(to) : null;
            if (box == null) return out;
            List<UiNode> all = new ArrayList<>();
            flatten(box, all);
            for (UiNode n : all) {
                if (n == box || inside(n, to) || n.text == null) continue;
                if (!n.text.trim().isEmpty()) out.add(n.text);
            }
            return out;
        }

        List<UiNode> editablesHolding(String text) {
            String want = normalize(text);
            List<UiNode> out = new ArrayList<>();
            if (want.isEmpty()) return out; // an empty field never proves anything is ours
            for (UiNode n : flat) {
                if (n.editable && normalize(n.text).equals(want)) out.add(n);
            }
            return out;
        }

        /** The one editable inside the thread's composer row ({@code anchor}), else null. */
        UiNode composerIn(int[] anchor) {
            if (anchor == null) return null;
            UiNode found = null;
            for (UiNode n : flat) {
                if (!n.editable || n.bounds == null) continue;
                if (n.bounds[0] >= anchor[0] && n.bounds[1] >= anchor[1]
                        && n.bounds[2] <= anchor[2] && n.bounds[3] <= anchor[3]) {
                    if (found != null) return null;
                    found = n;
                }
            }
            return found;
        }

        /** The editable at the cleared composer's bounds, else the only editable, else null. */
        UiNode clearedComposer(int[] bounds) {
            List<UiNode> editables = new ArrayList<>();
            for (UiNode n : flat) {
                if (!n.editable) continue;
                if (bounds != null && java.util.Arrays.equals(bounds, n.bounds)) return n;
                editables.add(n);
            }
            return editables.size() == 1 ? editables.get(0) : null;
        }
    }
}
