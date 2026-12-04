package com.voice2sms.sendlater.voice.overlay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.voice2sms.sendlater.domain.ConversationRef;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.TimeZone;

/**
 * gv-compose-signature, JVM side of R48/R49 (OD57):
 * <ul>
 *   <li>{@code VoiceNodeAccessor.replaceDraft(String expectedTitle, String expectedDraft, String newText)}
 *       returns an enum with {@code OK, CHANGED, CLEAR_FAILED, NOT_RESTORED}; {@link VoiceDraftFlow}
 *       writes the draft only through it: clear = {@code replaceDraft(title, draft, "")}, Undo
 *       restore = {@code replaceDraft(title, "", draft)}. A mismatch (CHANGED) is "conversation
 *       changed"; a failed read-back is CLEAR_FAILED / NOT_RESTORED; nothing is written when the
 *       record is not verified or the cancel failed (no-op).</li>
 *   <li>{@link OnScreenThreadSource} is unavailable while the open screen came from the Compose
 *       reader (R49). Seam pinned here: {@code OnScreenThreadSource.OpenThread(String title,
 *       boolean atNewest, boolean fromCompose)}; the existing two-argument constructor stays the
 *       legacy reading.</li>
 * </ul>
 * The accessor is a {@link Proxy}, so the test does not depend on how the result enum is named.
 */
public class ComposeOverlayFlowTest {

    private static final TimeZone ZONE = TimeZone.getTimeZone("America/Denver");
    private static final String NAME = "Sample Contact";
    private static final String DRAFT = "Synthetic draft words";
    private static final long ID = 42L;
    private static final long NOW = 1_793_000_000_000L;

    /** Scripted accessor: reads return the fields; replaceDraft answers from {@link #results}. */
    static final class Script implements InvocationHandler {
        String title = NAME;
        String draft = DRAFT;
        final Deque<String> results = new ArrayDeque<>();
        final List<String[]> replaceCalls = new ArrayList<>();
        final List<String> setDraftCalls = new ArrayList<>();

        @Override public Object invoke(Object proxy, Method m, Object[] args) {
            switch (m.getName()) {
                case "readTitle":
                    return title;
                case "readDraft":
                    return draft;
                case "readBubbleDescriptions":
                    return Collections.<String>emptyList();
                case "setDraft":
                    setDraftCalls.add((String) args[0]);
                    draft = (String) args[0];
                    return true;
                case "replaceDraft": {
                    replaceCalls.add(new String[] {(String) args[0], (String) args[1], (String) args[2]});
                    String r = results.isEmpty() ? "OK" : results.poll();
                    if (r.equals("OK")) draft = (String) args[2];
                    return constant(m.getReturnType(), r);
                }
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                case "toString":
                    return "Script";
                default:
                    throw new UnsupportedOperationException(m.getName());
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object constant(Class<?> type, String name) {
        assertTrue("replaceDraft returns an enum", type.isEnum());
        try {
            return Enum.valueOf((Class) type, name);
        } catch (IllegalArgumentException e) {
            fail("replaceDraft result enum lacks " + name + " (OK, CHANGED, CLEAR_FAILED, NOT_RESTORED)");
            return null;
        }
    }

    private Script script;
    private VoiceNodeAccessor nodes;
    private FakeRecords records;
    private VoiceDraftSnapshot snap;

    @Before public void setUp() {
        script = new Script();
        nodes = (VoiceNodeAccessor) Proxy.newProxyInstance(VoiceNodeAccessor.class.getClassLoader(),
                new Class<?>[] {VoiceNodeAccessor.class}, script);
        records = new FakeRecords(new ArrayList<String>());
        records.persisted.add(ID);
        snap = VoiceDraftSnapshot.capture(nodes, NOW, ZONE, Collections.<String>emptyList(),
                Collections.singletonList("+14355550101"));
        assertNotNull(snap);
    }

    @After public void unbind() {
        OnScreenThreadSource.INSTANCE.bind(null);
    }

    private static Method replaceDraftMethod() {
        try {
            return VoiceNodeAccessor.class.getMethod("replaceDraft", String.class, String.class, String.class);
        } catch (NoSuchMethodException e) {
            fail("OD57: VoiceNodeAccessor.replaceDraft(String expectedTitle, String expectedDraft, String newText) missing");
            return null;
        }
    }

    private VoiceDraftFlow flow() {
        replaceDraftMethod();
        return new VoiceDraftFlow(nodes, records);
    }

    // ================================================================== replaceDraft contract

    @Test public void accessorDeclaresReplaceDraftWithAnOutcomeEnum() {
        Method m = replaceDraftMethod();
        Class<?> r = m.getReturnType();
        assertTrue("OD57: replaceDraft returns an enum outcome", r.isEnum());
        for (String c : new String[] {"OK", "CHANGED", "CLEAR_FAILED", "NOT_RESTORED"}) constant(r, c);
    }

    // ================================================================== clear (R5 via replaceDraft)

    @Test public void clearGoesThroughOneReplaceDraftCall() {
        assertEquals(VoiceDraftFlow.ScheduledOutcome.CLEARED, flow().onScheduled(snap, ID));
        assertEquals("one replaceDraft call", 1, script.replaceCalls.size());
        assertArrayEquals("clear = replaceDraft(title, draft, \"\")", new String[] {NAME, DRAFT, ""},
                script.replaceCalls.get(0));
        assertTrue("OD57: the write goes through replaceDraft, not a bare setDraft", script.setDraftCalls.isEmpty());
        assertTrue("record kept", records.canceled.isEmpty());
    }

    @Test public void clearMismatchIsConversationChanged() {
        for (int i = 0; i < 8; i++) script.results.add("CHANGED");
        assertEquals(VoiceDraftFlow.ScheduledOutcome.CONVERSATION_CHANGED, flow().onScheduled(snap, ID));
        assertTrue("no bare setDraft", script.setDraftCalls.isEmpty());
        assertTrue("record kept", records.canceled.isEmpty());
    }

    @Test public void clearReadBackFailureIsClearFailed() {
        script.results.add("CLEAR_FAILED");
        assertEquals(VoiceDraftFlow.ScheduledOutcome.CLEAR_FAILED, flow().onScheduled(snap, ID));
        assertTrue("no bare setDraft", script.setDraftCalls.isEmpty());
        assertTrue("R5: the schedule is kept", records.canceled.isEmpty());
    }

    @Test public void unverifiedRecordWritesNothing() {
        records.persisted.clear();
        assertEquals(VoiceDraftFlow.ScheduledOutcome.NOT_PERSISTED, flow().onScheduled(snap, ID));
        assertTrue("I1: no replaceDraft before the record is verified", script.replaceCalls.isEmpty());
        assertTrue(script.setDraftCalls.isEmpty());
    }

    // ================================================================== Undo restore (R6 via replaceDraft)

    private void cleared() {
        assertEquals(VoiceDraftFlow.ScheduledOutcome.CLEARED, flow().onScheduled(snap, ID));
        script.replaceCalls.clear();
        assertEquals("", script.draft);
    }

    @Test public void undoRestoresThroughOneReplaceDraftCall() {
        cleared();
        assertEquals(VoiceDraftFlow.UndoOutcome.RESTORED, flow().undo(snap, ID));
        assertEquals(1, script.replaceCalls.size());
        assertArrayEquals("restore = replaceDraft(title, \"\", draft)", new String[] {NAME, "", DRAFT},
                script.replaceCalls.get(0));
        assertTrue("no bare setDraft", script.setDraftCalls.isEmpty());
        assertEquals(Collections.singletonList(ID), records.canceled);
    }

    @Test public void undoReadBackFailureIsNotRestored() {
        cleared();
        script.results.add("NOT_RESTORED");
        assertEquals(VoiceDraftFlow.UndoOutcome.NOT_RESTORED, flow().undo(snap, ID));
        assertTrue(script.setDraftCalls.isEmpty());
    }

    @Test public void undoMismatchIsNotRestored() {
        cleared();
        script.results.add("CHANGED");
        assertEquals(VoiceDraftFlow.UndoOutcome.NOT_RESTORED, flow().undo(snap, ID));
        assertTrue(script.setDraftCalls.isEmpty());
    }

    @Test public void undoWithAFailedCancelWritesNothing() {
        cleared();
        records.cancelResult = false;
        assertEquals(VoiceDraftFlow.UndoOutcome.NOT_RESTORED, flow().undo(snap, ID));
        assertTrue("I4: no write when the cancel failed", script.replaceCalls.isEmpty());
        assertTrue(script.setDraftCalls.isEmpty());
    }

    // ================================================================== R49: on-screen source off on Compose

    private static OnScreenThreadSource.OpenThread open(String title, boolean atNewest, boolean compose) {
        try {
            Constructor<OnScreenThreadSource.OpenThread> c = OnScreenThreadSource.OpenThread.class
                    .getDeclaredConstructor(String.class, boolean.class, boolean.class);
            c.setAccessible(true);
            return c.newInstance(title, atNewest, compose);
        } catch (NoSuchMethodException e) {
            fail("R49: OnScreenThreadSource.OpenThread(String title, boolean atNewest, boolean fromCompose) missing");
            return null;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test public void composeReadingMakesTheOnScreenSourceUnavailable() {
        OnScreenThreadSource src = OnScreenThreadSource.INSTANCE;
        src.bind(nodes);
        ConversationRef ref = new ConversationRef(null, NAME);

        src.setOpen(open(NAME, true, true));
        assertFalse("R49: Compose HIGH -> unavailable", src.isAvailable());
        assertFalse("R49: Compose HIGH -> unavailable for the open conversation", src.isAvailableFor(ref));
        try {
            src.readSince(ref, null);
            fail("readSince must refuse while unavailable");
        } catch (IllegalStateException expected) {
            // unavailable
        }

        src.setOpen(open(NAME, true, false));
        assertTrue("legacy reading through the new constructor", src.isAvailable());
        assertTrue(src.isAvailableFor(ref));

        src.setOpen(new OnScreenThreadSource.OpenThread(NAME, true));
        assertTrue("the two-argument constructor is the legacy reading", src.isAvailable());
    }
}
