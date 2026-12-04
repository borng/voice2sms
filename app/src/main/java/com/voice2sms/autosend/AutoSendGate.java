package com.voice2sms.autosend;

/**
 * Pure fire gate for voice auto-sends (R9, D72, OD74, OD76). Native calls the page's
 * {@code v2sAutoSendFire(id)} only when every condition holds; anything else is a "Not sent".
 */
public final class AutoSendGate {

    private AutoSendGate() {}

    /**
     * @param justFired                 the id moved COUNTING to FIRED in this very tick
     * @param isCurrentRequest          the id is still the Activity's current authorized request
     * @param readyForLiveNonce         the page reported ready for the live bridge nonce, and no
     *                                  page start has revoked it since
     * @param scheduledActiveOrCovered  a scheduled send is running or claimed over this compose
     * @param activityAlive             {@code isActivityAlive()} at the moment of the fire
     */
    public static boolean mayFire(boolean justFired, boolean isCurrentRequest, boolean readyForLiveNonce,
                                  boolean scheduledActiveOrCovered, boolean activityAlive) {
        return justFired && isCurrentRequest && readyForLiveNonce && activityAlive
                && !scheduledActiveOrCovered;
    }
}
