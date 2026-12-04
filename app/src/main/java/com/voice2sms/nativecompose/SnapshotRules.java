package com.voice2sms.nativecompose;

import com.voice2sms.sendlater.voice.logic.UiNode;

/**
 * Pure rules for how far the accessibility adapter's snapshot may read (R3, OD81). The adapter first
 * builds a shallow snapshot in which every collection node (a list: account rows, suggestions, the
 * conversation list, the bubble list) is a leaf, then asks {@link #descendCollections} whether this
 * screen may have its lists read:
 * <ul>
 *   <li>never while a {@code positive_button} is on screen (the "Select conversation" list of the share
 *       route is never read);</li>
 *   <li>only on the account chooser and on New message;</li>
 *   <li>never under {@code voice_thread_host_container} ({@link #isThreadHost}): the thread's bubble
 *       list stays a leaf; its title and composer, outside the list, are what ComposeThreadMatcher
 *       reads.</li>
 * </ul>
 */
public final class SnapshotRules {

    static final String ID_POSITIVE_BUTTON = "positive_button";
    static final String ID_THREAD_HOST = "voice_thread_host_container";
    /** The account chooser's RecyclerView. */
    static final String ID_ACCOUNTS = "accounts";
    static final String PANE_CHOOSE_ACCOUNT = "Choose account";
    static final String TEXT_NEW_MESSAGE = "New message";

    private SnapshotRules() {}

    /** True when the shallow snapshot is the account chooser or New message, with no positive_button. */
    public static boolean descendCollections(UiNode shallow) {
        if (shallow == null) return false;
        Scan s = new Scan();
        s.walk(shallow);
        if (s.positiveButton) return false;
        if (s.accountChooser) return true;
        return s.newMessageText && s.focusedEditable;
    }

    /** True when {@code viewId} is the thread host (full "pkg:id/name" or the bare name). */
    public static boolean isThreadHost(String viewId) {
        return matches(viewId, ID_THREAD_HOST);
    }

    static boolean matches(String viewId, String name) {
        return viewId != null && (viewId.equals(name) || viewId.endsWith(":id/" + name));
    }

    private static final class Scan {
        boolean positiveButton;
        boolean accountChooser;
        boolean newMessageText;
        boolean focusedEditable;

        void walk(UiNode n) {
            if (matches(n.viewId, ID_POSITIVE_BUTTON)) positiveButton = true;
            if (PANE_CHOOSE_ACCOUNT.equals(n.paneTitle) || (n.isCollection() && matches(n.viewId, ID_ACCOUNTS))) {
                accountChooser = true;
            }
            if (n.text != null && TEXT_NEW_MESSAGE.equals(n.text.trim())) newMessageText = true;
            if (n.editable && n.focused) focusedEditable = true;
            for (UiNode c : n.children) walk(c);
        }
    }
}
