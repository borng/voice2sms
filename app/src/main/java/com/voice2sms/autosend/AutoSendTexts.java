package com.voice2sms.autosend;

/**
 * User-visible texts of the voice auto-send delay (R10-R12). Pure: no Android, no message text,
 * no number; {@code who} is the contact name or formatted number the caller resolved.
 */
public final class AutoSendTexts {

    /** How a request ended without a send. */
    public enum Outcome { UNDONE, EXPIRED, FAILED }

    /** Why an EXPIRED request ended. */
    public enum Ended { NOT_READY, CLOSED, SUPERSEDED, SCHEDULED, LATE }

    public static final String UNDO = "Undo";
    public static final String EDIT = "Edit";
    public static final String BACK_TO_GEMINI = "Back to Gemini";
    public static final String REVIEW = "Review";
    public static final String NOT_SENT = "Not sent";
    /** Next process start, marker not fired (R12). */
    public static final String CLOSED_BEFORE_SENDING = "Not sent: voice2sms closed before sending";
    /** Next process start, marker fired; also a fire whose answer never came (R12). */
    public static final String MAY_NOT_HAVE_BEEN_SENT = "May not have been sent: check Google Voice";

    private AutoSendTexts() {}

    /** Countdown notification and in-activity bar. */
    public static String sendingTo(String who) {
        return "Sending to " + (who == null || who.trim().isEmpty() ? "your contact" : who.trim());
    }

    /** The "Sent" notification that replaces the countdown after the click. */
    public static String sentTo(String who) {
        return "Sent to " + (who == null || who.trim().isEmpty() ? "your contact" : who.trim());
    }

    /** Body line of the "Not sent" notification (R11): what happened and, for EXPIRED/FAILED, why. */
    public static String notSentDetail(Outcome outcome, String why) {
        if (outcome == Outcome.UNDONE) return "Undone. Your text is still in voice2sms and on the clipboard.";
        return why == null || why.isEmpty() ? "Google Voice didn't send it." : why;
    }

    /** Why an EXPIRED request ended. */
    public static String endedWhy(Ended ended) {
        if (ended == null) return "voice2sms stopped before sending.";
        switch (ended) {
            case NOT_READY: return "Google Voice didn't get ready in time.";
            case LATE: return "The phone was asleep past the send time.";
            case SUPERSEDED: return "A newer message took over.";
            case SCHEDULED: return "A scheduled message took over.";
            case CLOSED:
            default: return "voice2sms closed before sending.";
        }
    }

    /** Why a FAILED request ended, from the page's reason code (v2sAutoSendFire) or the gate. */
    public static String failedWhy(String reason) {
        if (reason == null) return "Google Voice didn't send it.";
        switch (reason) {
            case "send_disabled":
            case "no_send_button":
                return "The Send button wasn't available.";
            case "composer_changed":
                return "The message box changed.";
            case "recipient_changed":
                return "The recipient changed.";
            case "not_armed":
            case "page_changed":
                return "Google Voice reloaded before sending.";
            default:
                return "Google Voice didn't send it.";
        }
    }
}
