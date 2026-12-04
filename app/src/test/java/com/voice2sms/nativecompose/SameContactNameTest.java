package com.voice2sms.nativecompose;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** OD99: the F2 thread-title check tolerates GV's fuller name for the picked contact. */
public class SameContactNameTest {

    @Test public void acceptsTheSamePersonUnderAFullerName() {
        assertTrue(ShareDriver.sameContactName("Gregory Born", "Greg Born"));
        assertTrue(ShareDriver.sameContactName("Greg Born", "Gregory Born"));
        assertTrue(ShareDriver.sameContactName("alex doe", "Alex Doe"));
        assertTrue(ShareDriver.sameContactName("Alexander", "Alex"));
        assertTrue(ShareDriver.sameContactName("Alex Doe", "Alex Doe"));
    }

    @Test public void rejectsAnyoneElse() {
        assertFalse("family member", ShareDriver.sameContactName("Sam Doe", "Alex Doe"));
        assertFalse("different last name", ShareDriver.sameContactName("Gregory Smith", "Greg Born"));
        assertFalse("too short a prefix", ShareDriver.sameContactName("Al Doe", "Alex Doe"));
        assertFalse("word count differs", ShareDriver.sameContactName("Greg A Born", "Greg Born"));
        assertFalse("group title", ShareDriver.sameContactName("Greg Born, Sam Roe", "Greg Born"));
        assertFalse(ShareDriver.sameContactName("Sam Roe", "Alex Doe"));
        assertFalse(ShareDriver.sameContactName("", "Alex Doe"));
        assertFalse(ShareDriver.sameContactName("Alex Doe", null));
    }
}
