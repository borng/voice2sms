package com.voice2sms.sendlater.send;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.voice2sms.sendlater.domain.Classification;
import com.voice2sms.sendlater.domain.LatenessPolicy;
import com.voice2sms.sendlater.domain.OutboundPolicy;
import com.voice2sms.sendlater.domain.PreSendCheck;
import com.voice2sms.sendlater.domain.PreSendCheck.Verdict;
import com.voice2sms.sendlater.domain.Rung;
import com.voice2sms.sendlater.domain.ScheduledMessage;
import com.voice2sms.sendlater.domain.ThreadEvent;
import com.voice2sms.sendlater.domain.ThreadEventClassifier;
import com.voice2sms.sendlater.domain.Watermark;
import com.voice2sms.sendlater.store.StoreMapping;
import com.voice2sms.sendlater.store.WatermarkEntity;
import com.voice2sms.sendlater.web.ThreadBubble;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * OD52 / R49 / AC21: a Compose capture reads no bubble, so its watermark has the quality
 * {@code Watermark.Quality.NOT_READ}: classified like DEVICE_ONLY, but "nothing seen" is false for
 * it, so an agreed EMPTY pre-send read yields HOLD_UNVERIFIED and never the empty-conversation SEND.
 * Fictional numbers and texts only.
 */
public class ComposeNotReadWatermarkTest {

    private static final long MIN = 60_000L;
    private static final long T0 = 1_781_092_800_000L;
    private static final long NOW = T0 + 60 * MIN;

    private static Watermark.Quality notRead() {
        try {
            return Watermark.Quality.valueOf("NOT_READ");
        } catch (IllegalArgumentException e) {
            fail("OD52: Watermark.Quality.NOT_READ is missing");
            return null;
        }
    }

    private static Watermark wm(Watermark.Quality q) {
        return new Watermark(q, null, null, null, T0, null);
    }

    private static ScheduledMessage message(Watermark wm, Watermark original) {
        return new ScheduledMessage.Builder()
                .id(9L).createdAt(T0 + MIN).scheduledFor(T0 + 60 * MIN).text("See you at the station")
                .recipientE164("+15555550123").recipientDisplayName("Sample Contact")
                .source(ScheduledMessage.Source.NATIVE_GV).rung(Rung.R1).holdIfReplied(true)
                .latenessPolicy(LatenessPolicy.DEFAULT).status(ScheduledMessage.Status.IN_FLIGHT)
                .watermark(wm).originalWatermark(original).build();
    }

    private static PreSendCheck required(boolean on, boolean saw) {
        return PreSendCheck.required(OutboundPolicy.STILL_SEND).withListenerFacts(on, saw);
    }

    /** The controller's routing of an agreed read (as ThreadModeEmptyReadTest pins it). */
    private static Verdict agreedVerdict(PreSendCheck check, ScheduledMessage m, List<ThreadBubble> bubbles) {
        boolean emptyRead = PreSendRead.readsAsEmpty(false, bubbles);
        Classification c = emptyRead
                ? PreSendRead.classifyNoConversation(m, ScheduledSendController.READ_LIMIT, NOW)
                : PreSendRead.classify(m, bubbles, ScheduledSendController.READ_LIMIT, NOW);
        return emptyRead ? PreSendRead.noConversationVerdict(check, m, c) : check.decide(m, c);
    }

    private static List<ThreadBubble> agreedEmptyRead() {
        PreSendRead reads = new PreSendRead();
        assertEquals(null, reads.onRead(new ArrayList<ThreadBubble>(), NOW - 10_000L));
        List<ThreadBubble> agreed = reads.onRead(new ArrayList<ThreadBubble>(), NOW);
        assertNotNull("two [] reads far enough apart agree", agreed);
        assertTrue(agreed.isEmpty());
        return agreed;
    }

    @Test public void notReadWatermarkWithAnEmptyAgreedReadIsHoldUnverified() {
        Watermark nr = wm(notRead());
        for (ScheduledMessage m : Arrays.asList(message(nr, null), message(nr, nr))) {
            assertFalse("OD52: nothingSeen() is false for NOT_READ",
                    required(true, false).mayClearEmptyConversation(m));
            assertEquals("OD52: empty agreed read on a NOT_READ watermark", Verdict.HOLD_UNVERIFIED,
                    agreedVerdict(required(true, false), m, agreedEmptyRead()));
            assertEquals("CHECK mode too", Verdict.HOLD_UNVERIFIED, agreedVerdict(
                    PreSendCheck.check(OutboundPolicy.STILL_SEND).withListenerFacts(true, false), m, agreedEmptyRead()));
            assertEquals("new-conversation empty read too", Verdict.HOLD_UNVERIFIED, PreSendRead.noConversationVerdict(
                    required(true, false), m,
                    PreSendRead.classifyNoConversation(m, ScheduledSendController.READ_LIMIT, NOW)));
        }
    }

    @Test public void notReadAsTheSelfPreemptionBaselineAloneAlsoHolds() {
        Watermark device = wm(Watermark.Quality.DEVICE_ONLY);
        Watermark nr = wm(notRead());
        assertFalse(required(true, false).mayClearEmptyConversation(message(device, nr)));
        assertEquals(Verdict.HOLD_UNVERIFIED, agreedVerdict(required(true, false), message(device, nr),
                agreedEmptyRead()));
    }

    @Test public void deviceOnlyControlStillClearsTheEmptyConversation() {
        // Unchanged behaviour (live-presend-failclosed): the difference above is NOT_READ itself.
        Watermark device = wm(Watermark.Quality.DEVICE_ONLY);
        notRead();
        assertEquals(Verdict.SEND, agreedVerdict(required(true, false), message(device, null), agreedEmptyRead()));
    }

    @Test public void notReadIsClassifiedLikeDeviceOnly() {
        Watermark nr = wm(notRead());
        Watermark device = wm(Watermark.Quality.DEVICE_ONLY);
        String body = "See you at the station";
        List<List<ThreadEvent>> cases = Arrays.asList(
                Collections.<ThreadEvent>emptyList(),
                Collections.singletonList(ev(ThreadEvent.Direction.IN, T0 + 5 * MIN, "Sounds good")),
                Collections.singletonList(ev(ThreadEvent.Direction.IN, T0 - 60_000L, "Early words here")),
                Collections.singletonList(ev(ThreadEvent.Direction.IN, T0 - 10 * MIN, "Old words here")),
                Collections.singletonList(ev(ThreadEvent.Direction.OUT, T0 + 5 * MIN, body)),
                Collections.singletonList(ev(ThreadEvent.Direction.OUT, T0 + 5 * MIN, "Something else entirely")),
                null);
        for (List<ThreadEvent> events : cases) {
            for (boolean listener : new boolean[] {true, false}) {
                assertEquals("OD52: NOT_READ classified like DEVICE_ONLY for " + events + " listener=" + listener,
                        ThreadEventClassifier.classify(message(device, device), events, listener),
                        ThreadEventClassifier.classify(message(nr, nr), events, listener));
            }
        }
    }

    @Test public void notReadSurvivesTheStore() {
        Watermark nr = wm(notRead());
        WatermarkEntity e = StoreMapping.toEntity(7L, nr);
        assertEquals("NOT_READ", e.quality);
        assertEquals(nr, StoreMapping.toDomain(e));
    }

    private static ThreadEvent ev(ThreadEvent.Direction d, long t, String text) {
        return new ThreadEvent(d, ThreadEvent.Kind.SMS, t, ThreadEvent.hashOf(text), text);
    }
}
