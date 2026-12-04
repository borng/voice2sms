package com.voice2sms.sendlater.voice.overlay;

import com.voice2sms.sendlater.voice.logic.ConversationChanged;

import java.util.List;

/**
 * The live native Voice thread screen, as the overlay flows see it. Every call re-acquires the
 * nodes (R2): nothing is cached between calls. Implementations read only {@link VoiceOverlayIds}
 * (the legacy id reader) or, under {@link VoiceOverlayIds#THREAD_HOST}, the R51 structure of the
 * Compose thread screen (the Compose reader).
 */
public interface VoiceNodeAccessor {

    /** Outcome of {@link #replaceDraft} (OD57). */
    enum DraftWrite {
        /** Written, and the read-back shows the new text in the same thread. */
        OK,
        /** The live title or draft did not match the expected ones: nothing was written. */
        CHANGED,
        /** Clearing (new text "") failed, or the read-back did not show an empty composer. */
        CLEAR_FAILED,
        /** Restoring (new text non-empty) failed, or the read-back did not show it. */
        NOT_RESTORED
    }

    /**
     * The 1:1 title: {@code toolbar_title} text, else the text of the single recipient {@code chip}
     * on the new-conversation screen (LIVE-F1), else the top-bar title of a Compose HIGH reading;
     * null when none gives one (or Voice is not in front).
     */
    String readTitle();

    /**
     * {@code send_message_text} text with hint text stripped ("" when the field shows its hint),
     * or the Compose composer's text; null when the field node is missing.
     */
    String readDraft();

    /** Content descriptions of the visible bubble-list rows, top to bottom; empty when none (always on Compose). */
    List<String> readBubbleDescriptions();

    /** ACTION_SET_TEXT on {@code send_message_text}; false when it fails or the node is missing. */
    boolean setDraft(String text);

    /**
     * The one draft write of the overlay flows (R48, OD57): checks that the live title and draft
     * equal {@code expectedTitle} / {@code expectedDraft} (exact, R7), writes {@code newText}, then
     * reads back. Live implementations compare and write on one screen reading and re-read after
     * about 300 ms. This default (for simple accessors) uses the four calls above.
     */
    default DraftWrite replaceDraft(String expectedTitle, String expectedDraft, String newText) {
        DraftWrite failed = newText == null || newText.isEmpty() ? DraftWrite.CLEAR_FAILED : DraftWrite.NOT_RESTORED;
        String text = newText == null ? "" : newText;
        String liveTitle = readTitle();
        String liveDraft = readDraft();
        if (liveTitle == null || liveDraft == null
                || ConversationChanged.check(expectedTitle, expectedDraft, liveTitle, liveDraft).isChanged()) {
            return DraftWrite.CHANGED;
        }
        if (!setDraft(text)) return failed;
        return readBack(this, expectedTitle, text) ? DraftWrite.OK : failed;
    }

    /** True when the live title is {@code expectedTitle} and the live draft is exactly {@code text}. */
    static boolean readBack(VoiceNodeAccessor nodes, String expectedTitle, String text) {
        String t = nodes.readTitle();
        String d = nodes.readDraft();
        return t != null && d != null && t.equals(expectedTitle) && d.equals(text);
    }
}
