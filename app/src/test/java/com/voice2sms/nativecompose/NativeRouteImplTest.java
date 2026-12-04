package com.voice2sms.nativecompose;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Implementer's own checks of NativeRoute beyond AC2 (nc-route). Fictional 555-01xx numbers. */
public class NativeRouteImplTest {

    private static NativeRoute.Input ok() {
        NativeRoute.Input in = new NativeRoute.Input();
        in.openIn = NativeComposePrefs.NATIVE;
        in.reviewEntry = true;
        in.recipients = new String[] {"2025550143"};
        in.body = "hi";
        in.screenOn = true;
        in.unlocked = true;
        in.a11yBound = true;
        in.gvInstalledEnabled = true;
        in.account = "someone@example.com";
        return in;
    }

    @Test public void nullInput_notChosen() {
        assertEquals(NativeRoute.Reason.NOT_CHOSEN, NativeRoute.decide(null).reason);
    }

    @Test public void blankEntriesFromSplitAreIgnored() {
        NativeRoute.Input in = ok();
        in.recipients = new String[] {"2025550143", " ", ""};
        NativeRoute.Decision d = NativeRoute.decide(in);
        assertEquals(NativeRoute.Kind.NATIVE, d.kind);
        assertEquals("+12025550143", d.e164);
        in.recipients = new String[] {" ", ""};
        assertEquals(NativeRoute.Reason.NO_RECIPIENT, NativeRoute.decide(in).reason);
    }

    @Test public void oneValidOneBad_isMultiRecipient() {
        NativeRoute.Input in = ok();
        in.recipients = new String[] {"2025550143", "Pat"};
        assertEquals(NativeRoute.Reason.MULTI_RECIPIENT, NativeRoute.decide(in).reason);
    }

    @Test public void toastText_presentExactlyForToastedReasons() {
        for (NativeRoute.Reason r : NativeRoute.Reason.values()) {
            boolean toasted = r != NativeRoute.Reason.NONE && r != NativeRoute.Reason.NOT_CHOSEN
                    && r != NativeRoute.Reason.AUTO_SEND && r != NativeRoute.Reason.SCHEDULED
                    && r != NativeRoute.Reason.NOT_REVIEW_ENTRY;
            if (toasted) assertNotNull(r.name(), NativeRoute.toastText(r));
            else assertNull(r.name(), NativeRoute.toastText(r));
        }
        assertEquals("Opened in voice2sms: Google Voice changed",
                NativeRoute.toastText(NativeRoute.Reason.GV_CHANGED));
    }
}
