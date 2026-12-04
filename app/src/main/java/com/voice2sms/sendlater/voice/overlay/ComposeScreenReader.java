package com.voice2sms.sendlater.voice.overlay;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.content.pm.PackageInfoCompat;

import com.voice2sms.BuildConfig;
import com.voice2sms.sendlater.voice.logic.ComposeThreadMatcher;
import com.voice2sms.sendlater.voice.logic.ConversationChanged;
import com.voice2sms.sendlater.voice.logic.UiNode;
import com.voice2sms.sendlater.voice.logic.VoiceScreenSignature;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The Compose reader (R46, R51, OD53): the only Send Later class that walks the accessibility tree.
 * It starts from the allowlisted {@link VoiceOverlayIds#THREAD_HOST} node that {@link ScreenNodes}
 * found under {@code getRootInActiveWindow()}, walks only that subtree, and builds a {@link UiNode}
 * snapshot for {@link ComposeThreadMatcher}.
 *
 * <p>Bounds (OD53): depth at most {@link #MAX_DEPTH} below the host, at most {@link #MAX_NODES}
 * nodes (more = NONE, fail closed), and never into the bubble collection (a node with
 * collectionInfo is recorded as a leaf: its rows, texts and descriptions are never read). Every
 * child is recycled. Refuses to run on the main thread (the {@code sendlater-voice} worker only).
 *
 * <p>Read (R51): class name, flags, action ids, bounds, collectionInfo row count, and text /
 * description of nodes outside the bubble list (text only for TextView/EditText). The snapshot is
 * dropped after the match. Nothing read is logged; debug logs carry reason codes only.
 *
 * <p>Diagnostics (OD62): a local counter "thread host present, matcher NONE" per reason code in
 * the {@link #DIAG_PREFS} SharedPreferences file (counted on reason changes, not per event), and
 * the installed Voice version code next to {@link #GV_COMPOSE_VERIFIED_VERSION}.
 */
final class ComposeScreenReader {

    private static final String TAG = "Voice2SMS-SLC";

    /** The GV versionCode the Compose matcher was verified against (S22, GV 2026.11.08). */
    static final long GV_COMPOSE_VERIFIED_VERSION = 4051257L;
    /** OD53: walk depth below the thread host. */
    static final int MAX_DEPTH = 40;
    /** OD53: nodes per walk. */
    static final int MAX_NODES = 300;
    /** OD62: local diagnostics file. */
    static final String DIAG_PREFS = "sendlater_compose_diag";

    private final Context app;
    private final AtomicBoolean versionNoted = new AtomicBoolean();
    private volatile ComposeThreadMatcher.Reason lastReason;

    ComposeScreenReader(Context app) {
        this.app = app;
    }

    static boolean onMainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    /** One walk: the snapshot, plus the editable nodes kept un-recycled for a write. */
    private static final class Walk {
        int count;
        boolean truncated;
        final boolean keepEditables;
        final List<AccessibilityNodeInfo> kept = new ArrayList<>();
        final List<UiNode> keptNodes = new ArrayList<>();

        Walk(boolean keepEditables) {
            this.keepEditables = keepEditables;
        }

        void release() {
            for (AccessibilityNodeInfo n : kept) n.recycle();
            kept.clear();
            keptNodes.clear();
        }
    }

    /** Classifies the Compose screen under {@code host}; NONE off the worker or when the walk is cut. */
    ComposeThreadMatcher.Result read(AccessibilityNodeInfo host) {
        Walk w = new Walk(false);
        try {
            return classify(host, w);
        } finally {
            w.release();
        }
    }

    /**
     * Compare and write (R48, OD57) on one walk: when the screen is HIGH and its title and draft
     * equal the expected ones, ACTION_SET_TEXT {@code text} on that same composer node. Returns
     * OK when written, CHANGED when nothing was written because the screen differs, and
     * {@code failed} when the write itself failed. The caller reads back.
     */
    VoiceNodeAccessor.DraftWrite write(AccessibilityNodeInfo host, String expectedTitle, String expectedDraft,
                                       String text, VoiceNodeAccessor.DraftWrite failed) {
        Walk w = new Walk(true);
        try {
            ComposeThreadMatcher.Result m = classify(host, w);
            if (!m.isHigh()) return VoiceNodeAccessor.DraftWrite.CHANGED;
            if (ConversationChanged.check(expectedTitle, expectedDraft, m.title, m.draft).isChanged()) {
                return VoiceNodeAccessor.DraftWrite.CHANGED;
            }
            // HIGH means exactly one editable outside the bubble list: the composer that was kept.
            if (w.kept.size() != 1) return VoiceNodeAccessor.DraftWrite.CHANGED;
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            boolean ok;
            try {
                ok = w.kept.get(0).performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            } catch (RuntimeException e) {
                ok = false;
            }
            return ok ? VoiceNodeAccessor.DraftWrite.OK : failed;
        } finally {
            w.release();
        }
    }

    private ComposeThreadMatcher.Result classify(AccessibilityNodeInfo host, Walk w) {
        if (onMainThread()) return none(ComposeThreadMatcher.Reason.NOT_WORKER);
        if (host == null) return none(ComposeThreadMatcher.Reason.NO_ROOT);
        noteVersionOnce();
        UiNode root = build(host, 0, w);
        ComposeThreadMatcher.Result m = w.truncated || root == null
                ? none(ComposeThreadMatcher.Reason.TRUNCATED) : ComposeThreadMatcher.match(root);
        noteReason(m.reason);
        return m;
    }

    private static ComposeThreadMatcher.Result none(ComposeThreadMatcher.Reason r) {
        return ComposeThreadMatcher.noneFor(r);
    }

    // ------------------------------------------------------------------ bounded walk (OD53)

    private UiNode build(AccessibilityNodeInfo n, int depth, Walk w) {
        if (++w.count > MAX_NODES) {
            w.truncated = true;
            return null;
        }
        CharSequence cn = n.getClassName();
        String cls = cn != null ? cn.toString() : "";
        boolean editable = n.isEditable();
        AccessibilityNodeInfo.CollectionInfo ci = n.getCollectionInfo();
        int rows = ci != null ? Math.max(0, ci.getRowCount()) : -1;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        List<AccessibilityNodeInfo.AccessibilityAction> acts = n.getActionList();
        int[] ids = new int[acts != null ? acts.size() : 0];
        for (int i = 0; i < ids.length; i++) ids[i] = acts.get(i).getId();
        boolean clickable = n.isClickable();
        for (int id : ids) if (id == UiNode.ACTION_CLICK) clickable = true;

        String text = null;
        String desc = null;
        if (rows < 0) {
            // Outside the bubble list only (a collection node is never read beyond its structure).
            if (cls.endsWith("TextView") || cls.endsWith("EditText") || editable) {
                if (editable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && n.isShowingHintText()) {
                    text = "";
                } else {
                    CharSequence t = n.getText();
                    text = t != null ? t.toString() : null;
                }
            }
            CharSequence d = n.getContentDescription();
            desc = d != null ? d.toString() : null;
        }

        List<UiNode> kids = new ArrayList<>();
        if (rows < 0 && depth < MAX_DEPTH) {
            int count = n.getChildCount();
            for (int i = 0; i < count && !w.truncated; i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c == null) continue;
                UiNode k = null;
                try {
                    k = build(c, depth + 1, w);
                    if (k != null) kids.add(k);
                } finally {
                    if (k == null || !w.keptNodes.contains(k)) c.recycle();
                }
            }
        }
        UiNode node = new UiNode(cls, text, desc, editable, clickable, n.isScrollable(), n.isVisibleToUser(), ids,
                new int[] {r.left, r.top, r.right, r.bottom}, rows, kids);
        if (w.keepEditables && editable && depth > 0) {
            w.kept.add(n);
            w.keptNodes.add(node);
        }
        return node;
    }

    // ------------------------------------------------------------------ diagnostics (OD62)

    private void noteReason(ComposeThreadMatcher.Reason r) {
        if (r == null || r == ComposeThreadMatcher.Reason.NOT_WORKER) return;
        ComposeThreadMatcher.Reason prev = lastReason;
        lastReason = r;
        if (r == ComposeThreadMatcher.Reason.MATCHED || r == prev || app == null) return;
        try {
            SharedPreferences p = app.getSharedPreferences(DIAG_PREFS, Context.MODE_PRIVATE);
            String key = "none_" + r;
            p.edit().putInt(key, p.getInt(key, 0) + 1).apply();
        } catch (RuntimeException ignored) {
            // diagnostics only
        }
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "compose host present, matcher NONE: " + r);
        }
    }

    private void noteVersionOnce() {
        if (app == null || !versionNoted.compareAndSet(false, true)) return;
        long code;
        try {
            PackageInfo pi = app.getPackageManager().getPackageInfo(VoiceScreenSignature.VOICE_PACKAGE, 0);
            code = PackageInfoCompat.getLongVersionCode(pi);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return;
        }
        try {
            app.getSharedPreferences(DIAG_PREFS, Context.MODE_PRIVATE).edit().putLong("gv_version", code).apply();
        } catch (RuntimeException ignored) {
            // diagnostics only
        }
        if (BuildConfig.DEBUG && code != GV_COMPOSE_VERIFIED_VERSION) {
            Log.d(TAG, "Voice version " + code + " differs from the verified " + GV_COMPOSE_VERIFIED_VERSION);
        }
    }
}
