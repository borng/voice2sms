package com.voice2sms.sendlater.voice.overlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Implementer's tests: the default VoiceNodeAccessor.replaceDraft compare / write / read-back (OD57). */
public class ReplaceDraftDefaultTest {

    private static final String NAME = "Sample Contact";
    private static final String DRAFT = "Synthetic draft words";

    /** Accepts ACTION_SET_TEXT but the field keeps its old text (the write did not stick). */
    private static final class Sticky implements VoiceNodeAccessor {
        String title = NAME;
        String draft = DRAFT;
        final List<String> writes = new ArrayList<>();

        @Override public String readTitle() { return title; }
        @Override public String readDraft() { return draft; }
        @Override public List<String> readBubbleDescriptions() { return new ArrayList<>(); }
        @Override public boolean setDraft(String text) {
            writes.add(text);
            return true;
        }
    }

    @Test public void clearThatDoesNotStickIsClearFailed() {
        Sticky s = new Sticky();
        assertEquals(VoiceNodeAccessor.DraftWrite.CLEAR_FAILED, s.replaceDraft(NAME, DRAFT, ""));
        assertEquals(1, s.writes.size());
    }

    @Test public void restoreThatDoesNotStickIsNotRestored() {
        Sticky s = new Sticky();
        s.draft = "";
        assertEquals(VoiceNodeAccessor.DraftWrite.NOT_RESTORED, s.replaceDraft(NAME, "", DRAFT));
    }

    @Test public void mismatchWritesNothing() {
        Sticky s = new Sticky();
        s.title = "Other Sample";
        assertEquals(VoiceNodeAccessor.DraftWrite.CHANGED, s.replaceDraft(NAME, DRAFT, ""));
        s.title = NAME;
        s.draft = DRAFT + " more";
        assertEquals(VoiceNodeAccessor.DraftWrite.CHANGED, s.replaceDraft(NAME, DRAFT, ""));
        s.draft = null;
        assertEquals("missing field", VoiceNodeAccessor.DraftWrite.CHANGED, s.replaceDraft(NAME, DRAFT, ""));
        assertTrue(s.writes.isEmpty());
    }

    @Test public void fakeThatAppliesTheWriteIsOk() {
        FakeVoiceNodes f = new FakeVoiceNodes(new ArrayList<String>(), NAME, DRAFT);
        assertEquals(VoiceNodeAccessor.DraftWrite.OK, f.replaceDraft(NAME, DRAFT, ""));
        assertEquals("", f.draft);
        assertEquals(VoiceNodeAccessor.DraftWrite.OK, f.replaceDraft(NAME, "", DRAFT));
        assertEquals(DRAFT, f.draft);
    }
}
