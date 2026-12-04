package com.voice2sms.sendlater.voice.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Classifies a structural snapshot of the native Google Voice Compose thread screen (R47, R48, R50;
 * OD54, OD55, OD58). Pure JVM. HIGH only for a 1:1 thread; anything else is NONE (fail closed: no
 * tab, no chip). Never looks inside the bubble collection (any node with collectionInfo is a leaf).
 *
 * <p>HIGH requires all of:
 * <ol>
 *   <li>(a) exactly one editable node / EditText outside the bubble list: a visible, editable
 *       EditText offering ACTION_SET_TEXT (the composer);</li>
 *   <li>(b) the composer row: the lowest ancestor of the composer with exactly one other child whose
 *       subtree carries a send label (description starting "Send", or text "SMS"/"MMS"); that
 *       child (the send control) lies right of the composer. The row's bounds are the anchor;</li>
 *   <li>(c) one top bar above the composer row: a node whose direct children hold the title
 *       TextView and, left of it, a back control (a child with something clickable). It holds
 *       exactly one TextView child (the title, non-empty), fewer than two avatar images, and
 *       exactly two action children right of the title, the first labelled with "call"
 *       (case-insensitive);</li>
 *   <li>(d) the composer and the title are visible to the user.</li>
 * </ol>
 * atNewest: no bubble list, or the list does not offer ACTION_SCROLL_FORWARD. The list is found by
 * collectionInfo, never by isScrollable (OD54).
 */
public final class ComposeThreadMatcher {

    /** The reading's level: the same HIGH/NONE as the legacy id signature. */
    public enum Level { HIGH, NONE }

    /** Why a reading is NONE (diagnostic counter, OD62); MATCHED for HIGH. Carries no screen content. */
    public enum Reason {
        MATCHED, NO_ROOT, TRUNCATED, NOT_WORKER, COMPOSER_COUNT, COMPOSER, SEND_CONTROL, SEND_POSITION, TOP_BAR, TITLE, AVATARS,
        ACTIONS, CALL_ACTION
    }

    /** One classification. title/draft/anchor are null for NONE. toString shows no content. */
    public static final class Result {
        public final Level level;
        public final Reason reason;
        public final String title;
        public final String draft;
        /** Composer row bounds l, t, r, b, or null. */
        public final int[] anchor;
        public final boolean atNewest;

        Result(Level level, Reason reason, String title, String draft, int[] anchor, boolean atNewest) {
            this.level = level;
            this.reason = reason;
            this.title = title;
            this.draft = draft;
            this.anchor = anchor;
            this.atNewest = atNewest;
        }

        static Result none(Reason r) {
            return new Result(Level.NONE, r, null, null, null, false);
        }

        public boolean isHigh() {
            return level == Level.HIGH;
        }

        @Override public String toString() {
            return "ComposeThreadMatcher.Result{" + level + ", " + reason + ", atNewest=" + atNewest + "}";
        }
    }

    private ComposeThreadMatcher() {}

    /** A NONE result for a reason found outside the matcher (the reader: cut walk, wrong thread). */
    public static Result noneFor(Reason reason) {
        return Result.none(reason != null ? reason : Reason.NO_ROOT);
    }

    public static Result match(UiNode root) {
        if (root == null) return Result.none(Reason.NO_ROOT);
        Map<UiNode, UiNode> parent = new IdentityHashMap<>();
        List<UiNode> flat = new ArrayList<>();
        flatten(root, null, parent, flat);

        UiNode list = null;
        List<UiNode> editables = new ArrayList<>();
        for (UiNode n : flat) {
            if (list == null && n.isCollection()) list = n;
            if (n.editable || n.isClass("EditText")) editables.add(n);
        }
        // (a) exactly one composer.
        if (editables.size() != 1) return Result.none(Reason.COMPOSER_COUNT);
        UiNode composer = editables.get(0);
        if (!composer.isClass("EditText") || !composer.editable || !composer.hasAction(UiNode.ACTION_SET_TEXT)
                || !composer.visible) {
            return Result.none(Reason.COMPOSER);
        }

        // (b) composer row + send control.
        UiNode row = null;
        UiNode send = null;
        UiNode child = composer;
        for (UiNode anc = parent.get(composer); anc != null; child = anc, anc = parent.get(anc)) {
            List<UiNode> labelled = new ArrayList<>();
            for (UiNode c : anc.children) {
                if (c != child && hasSendLabel(c)) labelled.add(c);
            }
            if (labelled.isEmpty()) continue;
            if (labelled.size() != 1) return Result.none(Reason.SEND_CONTROL);
            row = anc;
            send = labelled.get(0);
            break;
        }
        if (row == null) return Result.none(Reason.SEND_CONTROL);
        if (send.centerX() < composer.right()) return Result.none(Reason.SEND_POSITION);

        // (c) top bar above the composer row.
        Set<UiNode> inRow = Collections.newSetFromMap(new IdentityHashMap<UiNode, Boolean>());
        collect(row, inRow);
        Set<UiNode> bars = new LinkedHashSet<>();
        for (UiNode n : flat) {
            if (inRow.contains(n) || n.isCollection() || n.children.isEmpty()) continue;
            if (n.bottom() > row.top()) continue;
            UiNode firstText = null;
            for (UiNode c : n.children) {
                if (isTextView(c)) {
                    firstText = c;
                    break;
                }
            }
            if (firstText == null) continue;
            if (backControl(n, firstText) != null) bars.add(n);
        }
        if (bars.size() != 1) return Result.none(Reason.TOP_BAR);
        UiNode bar = bars.iterator().next();
        UiNode title = null;
        int texts = 0;
        for (UiNode c : bar.children) {
            if (isTextView(c)) {
                texts++;
                title = c;
            }
        }
        if (texts != 1 || title.text == null || title.text.trim().isEmpty() || !title.visible) {
            return Result.none(Reason.TITLE);
        }
        int avatars = 0;
        List<UiNode> actions = new ArrayList<>();
        for (UiNode c : bar.children) {
            if (c == title) continue;
            boolean click = containsClickable(c);
            if (!click) {
                avatars += countImages(c);
            } else if (c.centerX() >= title.right()) {
                actions.add(c);
            }
        }
        if (avatars >= 2) return Result.none(Reason.AVATARS);
        if (actions.size() != 2) return Result.none(Reason.ACTIONS);
        Collections.sort(actions, new Comparator<UiNode>() {
            @Override public int compare(UiNode a, UiNode b) {
                return Integer.compare(a.left(), b.left());
            }
        });
        String callLabel = firstLabel(actions.get(0));
        if (callLabel == null || !callLabel.toLowerCase(Locale.ROOT).contains("call")) {
            return Result.none(Reason.CALL_ACTION);
        }

        String draft = composer.text != null ? composer.text : "";
        boolean atNewest = list == null || !list.hasAction(UiNode.ACTION_SCROLL_FORWARD);
        return new Result(Level.HIGH, Reason.MATCHED, title.text, draft, row.bounds.clone(), atNewest);
    }

    // ------------------------------------------------------------------ helpers

    /** Pre-order, never below a collection node (the bubble list is a leaf here). */
    private static void flatten(UiNode n, UiNode p, Map<UiNode, UiNode> parent, List<UiNode> out) {
        if (p != null) parent.put(n, p);
        out.add(n);
        if (n.isCollection()) return;
        for (UiNode c : n.children) flatten(c, n, parent, out);
    }

    private static void collect(UiNode n, Set<UiNode> out) {
        out.add(n);
        if (n.isCollection()) return;
        for (UiNode c : n.children) collect(c, out);
    }

    private static boolean isTextView(UiNode n) {
        return n.isClass("TextView");
    }

    /** A child left of the title with something clickable in it, or null. */
    private static UiNode backControl(UiNode bar, UiNode title) {
        for (UiNode c : bar.children) {
            if (c == title || isTextView(c)) continue;
            if (c.centerX() <= title.left() && containsClickable(c)) return c;
        }
        return null;
    }

    private static boolean hasSendLabel(UiNode n) {
        if (n.contentDescription != null && n.contentDescription.startsWith("Send")) return true;
        if ("SMS".equals(n.text) || "MMS".equals(n.text)) return true;
        if (n.isCollection()) return false;
        for (UiNode c : n.children) if (hasSendLabel(c)) return true;
        return false;
    }

    private static boolean containsClickable(UiNode n) {
        if (n.clickable) return true;
        if (n.isCollection()) return false;
        for (UiNode c : n.children) if (containsClickable(c)) return true;
        return false;
    }

    private static int countImages(UiNode n) {
        int k = n.isClass("ImageView") ? 1 : 0;
        if (n.isCollection()) return k;
        for (UiNode c : n.children) k += countImages(c);
        return k;
    }

    /** First non-empty description, else text, in pre-order. */
    private static String firstLabel(UiNode n) {
        if (n.contentDescription != null && !n.contentDescription.isEmpty()) return n.contentDescription;
        if (n.text != null && !n.text.isEmpty()) return n.text;
        if (n.isCollection()) return null;
        for (UiNode c : n.children) {
            String s = firstLabel(c);
            if (s != null) return s;
        }
        return null;
    }
}
