package com.voice2sms.nativecompose;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import com.voice2sms.BuildConfig;
import com.voice2sms.R;
import com.voice2sms.sendlater.voice.logic.UiNode;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Android adapter of the native driver (R3-R6; N5, F16, F21, F27, OD81, OD82, OD86, OD87). It lives
 * in the accessibility service: {@code GeminiSmsInterceptService} attaches it and hands it every event;
 * {@link NativeComposeLauncher#start} registers a drive after firing Google Voice's share.
 *
 * <p>All driving runs on one worker thread. Per GV event (debounced) and per tick it takes a fresh
 * {@code getRootInActiveWindow()}, converts it to a {@link UiNode} snapshot (collection nodes are read only
 * where {@link SnapshotRules} allows: account chooser and New message, never with a positive_button,
 * never under the thread host), feeds the pure {@link ShareDriver}, and performs the returned step on the
 * node of that same snapshot. The only node actions are ACTION_CLICK, ACTION_SET_TEXT and, on DONE only,
 * ACTION_SET_SELECTION (cursor to the end of the composer after a click on it raised the keyboard); the only global
 * action is GLOBAL_ACTION_BACK. No gestures, no coordinates, never a send control (D62).
 *
 * <p>One drive at a time ({@link DriveRegistry}): a new request replaces the running one with a toast
 * (N5, F27); a dead id causes no actions (F16); the WebView fallback opens once per id (R4). Fallback
 * counts and the breaker's layout counter live in {@link NativeComposePrefs#DIAG_FILE} (R6). Request ids,
 * names, numbers, accounts and message text stay in memory and are never logged (R5): debug logs carry
 * state names, step kinds, reasons and timings only.
 */
public final class NativeComposeDriver {

    private static final String TAG = "NativeCompose";

    /** Clock tick while a drive is live (timeouts, lock check, a fresh look without events). */
    static final long TICK_MS = 500;
    /** Debounce of GV content events before a snapshot. */
    static final long SETTLE_MS = 120;
    /** Wait after a write or a Back before the read-back snapshot. */
    static final long AFTER_WRITE_MS = 300;
    /** Snapshot bounds: nodes per walk (more = skip this look) and depth. */
    static final int MAX_NODES = 400;
    static final int MAX_DEPTH = 40;

    private static final NativeComposeDriver INSTANCE = new NativeComposeDriver();

    public static NativeComposeDriver get() {
        return INSTANCE;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile AccessibilityService service;
    private volatile Context app;
    /** Cheap gate for the event callback: true while a drive may be live. */
    private volatile boolean active;
    private Handler worker;

    // Worker-thread state.
    private final DriveRegistry registry = new DriveRegistry();
    private Drive drive;

    private final Runnable lookRunnable = new Runnable() {
        @Override public void run() {
            look();
        }
    };

    private final Runnable tickRunnable = new Runnable() {
        @Override public void run() {
            tick();
        }
    };

    private NativeComposeDriver() {}

    /** One request: kept in memory only (R5); the id is never persisted. */
    private static final class Drive {
        final String id;
        final ShareDriver driver;
        final String body;
        final String fallbackRecipient;

        Drive(String id, ShareDriver driver, String body, String fallbackRecipient) {
            this.id = id;
            this.driver = driver;
            this.body = body;
            this.fallbackRecipient = fallbackRecipient;
        }
    }

    // ------------------------------------------------------------------ service lifecycle

    /** Called from the service's onServiceConnected. */
    public void attach(AccessibilityService s) {
        app = s.getApplicationContext();
        service = s;
        ensureWorker();
    }

    /** Called from the service's onDestroy / onUnbind: a live drive falls back (no more actions possible). */
    public void detach(AccessibilityService s) {
        if (service != s) return;
        service = null;
        Handler w = worker;
        if (w != null) {
            w.post(new Runnable() {
                @Override public void run() {
                    Drive d = drive;
                    if (d != null) finish(d, ShareDriver.Action.FALLBACK, ShareDriver.Reason.TIMEOUT,
                            ShareDriver.fallbackToast(ShareDriver.Reason.TIMEOUT,
                                    !ShareDriver.normalize(d.body).isEmpty()));
                }
            });
        }
    }

    /** True while the accessibility service is connected (a drive can run). */
    public boolean isAttached() {
        return service != null;
    }

    private synchronized void ensureWorker() {
        if (worker != null) return;
        HandlerThread t = new HandlerThread("nativecompose-driver");
        t.start();
        worker = new Handler(t.getLooper());
    }

    // ------------------------------------------------------------------ requests

    /**
     * Registers a drive for a share already fired at Google Voice. A drive still running is dropped with
     * a toast (N5, F27). Without the service, falls back at once.
     */
    public void begin(Context ctx, String e164, String body, String fallbackRecipient, String account) {
        final Context c = ctx.getApplicationContext();
        if (app == null) app = c;
        ensureWorker();
        final String id = UUID.randomUUID().toString();
        final long now = SystemClock.uptimeMillis();
        final Drive d = new Drive(id, new ShareDriver(id, e164, body, account, now), body, fallbackRecipient);
        worker.post(new Runnable() {
            @Override public void run() {
                String dropped = registry.start(id);
                if (dropped != null) {
                    if (BuildConfig.DEBUG) Log.d(TAG, "drive replaced by a new request");
                    toast(c.getString(R.string.nativecompose_drive_replaced));
                }
                drive = d;
                active = true;
                if (service == null) {
                    finish(d, ShareDriver.Action.FALLBACK, ShareDriver.Reason.GV_UNAVAILABLE,
                            ShareDriver.fallbackToast(ShareDriver.Reason.GV_UNAVAILABLE, false));
                    return;
                }
                if (BuildConfig.DEBUG) Log.d(TAG, "drive started");
                worker.removeCallbacks(tickRunnable);
                worker.postDelayed(tickRunnable, TICK_MS);
            }
        });
    }

    // ------------------------------------------------------------------ events (service main thread)

    /**
     * Every accessibility event the service receives. GV clicks go to the driver's attribution
     * (OD87); GV content/state changes and any window change schedule a fresh look.
     */
    public void onEvent(AccessibilityEvent event) {
        if (!active || event == null) return;
        Handler w = worker;
        if (w == null) return;
        int type = event.getEventType();
        CharSequence pkg = event.getPackageName();
        boolean gv = pkg != null && ShareDriver.GV_PACKAGE.contentEquals(pkg);
        if (gv && type == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            final long at = event.getEventTime(); // when it was clicked, not when it got here
            w.post(new Runnable() {
                @Override public void run() {
                    onClick(at);
                }
            });
            return;
        }
        if (gv || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            w.removeCallbacks(lookRunnable);
            w.postDelayed(lookRunnable, SETTLE_MS);
        }
    }

    // ------------------------------------------------------------------ worker

    private void onClick(long at) {
        Drive d = drive;
        if (d == null || !registry.isLive(d.id)) return;
        perform(d, d.driver.onClickEvent(at), null);
    }

    private void tick() {
        Drive d = drive;
        if (d == null || !registry.isLive(d.id)) return;
        long now = SystemClock.uptimeMillis();
        Context c = app;
        if (c != null && (!NativeComposeLauncher.screenOn(c) || !NativeComposeLauncher.unlocked(c))) {
            d.driver.abort(ShareDriver.Reason.LOCKED, now);
        }
        perform(d, d.driver.onTimeoutCheck(now), null);
        if (registry.isLive(d.id)) look();
        if (registry.isLive(d.id)) {
            worker.removeCallbacks(tickRunnable);
            worker.postDelayed(tickRunnable, TICK_MS);
        }
    }

    /** One fresh active root → snapshot → driver → step on that same snapshot. */
    private void look() {
        Drive d = drive;
        if (d == null || !registry.isLive(d.id)) return;
        AccessibilityService s = service;
        if (s == null) return;
        AccessibilityNodeInfo root;
        try {
            root = s.getRootInActiveWindow();
        } catch (RuntimeException e) {
            root = null;
        }
        Snapshot snap = null;
        try {
            CharSequence p = root != null ? root.getPackageName() : null;
            String pkg = p != null ? p.toString() : null;
            UiNode uiRoot = null;
            if (root != null && ShareDriver.GV_PACKAGE.equals(pkg)) {
                snap = Snapshot.take(root);
                if (snap == null) {
                    if (BuildConfig.DEBUG) Log.d(TAG, "snapshot over bounds; skipped");
                    return;
                }
                uiRoot = snap.root;
            }
            long now = SystemClock.uptimeMillis();
            perform(d, d.driver.onScreen(uiRoot, pkg, now), snap);
        } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.d(TAG, "look failed: " + e.getClass().getSimpleName());
        } finally {
            if (snap != null) snap.release();
            if (root != null) recycle(root);
        }
    }

    private void perform(Drive d, ShareDriver.Step step, Snapshot snap) {
        if (step == null || step.action == ShareDriver.Action.NONE) return;
        if (BuildConfig.DEBUG) Log.d(TAG, step + " in " + d.driver.state());
        switch (step.action) {
            case CLICK: {
                AccessibilityNodeInfo n = snap != null ? snap.info(step.node) : null;
                boolean ok = false;
                try {
                    ok = n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                } catch (RuntimeException ignored) {
                    ok = false;
                }
                if (!ok && BuildConfig.DEBUG) Log.d(TAG, "click not performed: " + step.target);
                return;
            }
            case SET_TEXT_TO:
            case CLEAR_COMPOSER: {
                AccessibilityNodeInfo n = snap != null ? snap.info(step.node) : null;
                boolean ok = n != null && writeText(n, step.text != null ? step.text : "");
                if (!ok && BuildConfig.DEBUG) Log.d(TAG, "write not performed: " + step.action);
                lookSoon();
                return;
            }
            case BACK: {
                AccessibilityService s = service;
                if (s != null) s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                lookSoon();
                return;
            }
            case DONE: {
                // The composer is filled and ours: focus it with the keyboard up and the cursor at the end.
                AccessibilityNodeInfo n = snap != null && step.node != null ? snap.info(step.node) : null;
                if (n != null) focusAtEnd(n);
                finish(d, step.action, step.reason, step.toast);
                return;
            }
            case FALLBACK:
            case STOP:
                finish(d, step.action, step.reason, step.toast);
                return;
            default:
        }
    }

    private void lookSoon() {
        worker.removeCallbacks(lookRunnable);
        worker.postDelayed(lookRunnable, AFTER_WRITE_MS);
    }

    /** A click on the composer (focus + keyboard), then the cursor to the end of its text. */
    private static void focusAtEnd(AccessibilityNodeInfo n) {
        try {
            n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            n.refresh();
            CharSequence t = n.getText();
            int end = t != null ? t.length() : 0;
            Bundle args = new Bundle();
            args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, end);
            args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end);
            n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args);
        } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.d(TAG, "focus not performed: " + e.getClass().getSimpleName());
        }
    }

    private static boolean writeText(AccessibilityNodeInfo n, String value) {
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        try {
            return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Ends the drive: DONE, STOP (toast only) or FALLBACK (WebView once per id, toast, counters). */
    private void finish(Drive d, ShareDriver.Action how, ShareDriver.Reason reason, String toastText) {
        registry.end(d.id);
        if (drive == d) {
            drive = null;
            active = false;
            worker.removeCallbacks(tickRunnable);
            worker.removeCallbacks(lookRunnable);
        }
        Context c = app;
        if (how == ShareDriver.Action.FALLBACK) {
            if (registry.fallbackOnce(d.id) && c != null) {
                NativeComposeLauncher.openWebView(c, d.fallbackRecipient, d.body);
                if (toastText != null) toast(toastText);
                recordEnd(c, reason, true);
            }
            return;
        }
        if (toastText != null) toast(toastText);
        if (c != null) recordEnd(c, how == ShareDriver.Action.DONE ? null : reason, false);
        if (BuildConfig.DEBUG) Log.d(TAG, "drive ended: " + how + (reason != null ? " " + reason : ""));
    }

    /**
     * R6: a fallback counts under {@link DriverDiag#key}; every end moves the breaker's consecutive
     * layout counter on the installed GV versionCode ({@code endReason} null = DONE).
     */
    static void recordEnd(Context c, ShareDriver.Reason endReason, boolean fellBack) {
        try {
            SharedPreferences p = c.getSharedPreferences(NativeComposePrefs.DIAG_FILE, Context.MODE_PRIVATE);
            SharedPreferences.Editor e = p.edit();
            int count = -1;
            if (fellBack) {
                String k = DriverDiag.key(endReason);
                count = p.getInt(k, 0) + 1;
                e.putInt(k, count);
            }
            long version = NativeComposeLauncher.gvVersionCode(c);
            if (version >= 0) {
                int layout = DriverDiag.nextLayoutCount(p.getInt(NativeComposePrefs.KEY_LAYOUT_FALLBACKS, 0),
                        p.getLong(NativeComposePrefs.KEY_LAYOUT_VERSION, -1L), version, endReason);
                e.putInt(NativeComposePrefs.KEY_LAYOUT_FALLBACKS, layout);
                e.putLong(NativeComposePrefs.KEY_LAYOUT_VERSION, version);
            }
            e.apply();
            if (fellBack && BuildConfig.DEBUG) Log.d(TAG, "fallback " + endReason + " count=" + count);
        } catch (RuntimeException ignored) {
            // diagnostics only
        }
    }

    private void toast(final String msg) {
        final Context c = app;
        if (c == null || msg == null) return;
        main.post(new Runnable() {
            @Override public void run() {
                Toast.makeText(c, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    @SuppressWarnings("deprecation")
    static void recycle(AccessibilityNodeInfo n) {
        try {
            n.recycle();
        } catch (RuntimeException ignored) {
            // already recycled
        }
    }

    // ------------------------------------------------------------------ snapshot (OD81)

    /**
     * A {@link UiNode} copy of one active root, plus the live node behind each copied node so a step acts
     * on exactly the node it was computed from. Collections are leaves unless {@link SnapshotRules} lets
     * this screen's lists be read; never under the thread host.
     */
    static final class Snapshot {
        final UiNode root;
        private final Map<UiNode, AccessibilityNodeInfo> infos;
        private final List<AccessibilityNodeInfo> owned;

        private Snapshot(UiNode root, Map<UiNode, AccessibilityNodeInfo> infos, List<AccessibilityNodeInfo> owned) {
            this.root = root;
            this.infos = infos;
            this.owned = owned;
        }

        /** Null when the walk went over {@link #MAX_NODES} (fail closed: no step on a partial screen). */
        static Snapshot take(AccessibilityNodeInfo rootInfo) {
            Walk shallow = new Walk(false);
            UiNode top = shallow.build(rootInfo, 0, false);
            if (shallow.truncated || top == null) {
                shallow.release();
                return null;
            }
            if (!SnapshotRules.descendCollections(top)) return shallow.snapshot(top);
            shallow.release();
            Walk deep = new Walk(true);
            UiNode full = deep.build(rootInfo, 0, false);
            if (deep.truncated || full == null) {
                deep.release();
                return null;
            }
            return deep.snapshot(full);
        }

        AccessibilityNodeInfo info(UiNode n) {
            return n != null ? infos.get(n) : null;
        }

        void release() {
            for (AccessibilityNodeInfo n : owned) recycle(n);
            owned.clear();
            infos.clear();
        }
    }

    private static final class Walk {
        final boolean descend;
        int count;
        boolean truncated;
        final Map<UiNode, AccessibilityNodeInfo> infos = new IdentityHashMap<>();
        /** Child infos this walk obtained (the root belongs to the caller). */
        final List<AccessibilityNodeInfo> owned = new ArrayList<>();

        Walk(boolean descend) {
            this.descend = descend;
        }

        Snapshot snapshot(UiNode top) {
            return new Snapshot(top, infos, owned);
        }

        void release() {
            for (AccessibilityNodeInfo n : owned) recycle(n);
            owned.clear();
            infos.clear();
        }

        UiNode build(AccessibilityNodeInfo n, int depth, boolean underHost) {
            if (++count > MAX_NODES) {
                truncated = true;
                return null;
            }
            CharSequence cn = n.getClassName();
            String cls = cn != null ? cn.toString() : "";
            String viewId = n.getViewIdResourceName();
            boolean host = underHost || SnapshotRules.isThreadHost(viewId);
            AccessibilityNodeInfo.CollectionInfo ci = n.getCollectionInfo();
            int rows = ci != null ? Math.max(0, ci.getRowCount()) : -1;
            boolean editable = n.isEditable();
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            List<AccessibilityNodeInfo.AccessibilityAction> acts = n.getActionList();
            int[] ids = new int[acts != null ? acts.size() : 0];
            for (int i = 0; i < ids.length; i++) ids[i] = acts.get(i).getId();

            String text = null;
            String desc = null;
            if (rows < 0) {
                if (editable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && n.isShowingHintText()) {
                    text = "";
                } else {
                    CharSequence t = n.getText();
                    text = t != null ? t.toString() : null;
                }
                CharSequence dsc = n.getContentDescription();
                desc = dsc != null ? dsc.toString() : null;
            }
            String pane = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                CharSequence pt = n.getPaneTitle();
                pane = pt != null ? pt.toString() : null;
            }

            // A list is read only on the account chooser / New message, never under the thread host.
            boolean readChildren = depth < MAX_DEPTH && (rows < 0 || (descend && !host));
            List<UiNode> kids = new ArrayList<>();
            if (readChildren) {
                int k = n.getChildCount();
                for (int i = 0; i < k && !truncated; i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c == null) continue;
                    owned.add(c);
                    UiNode u = build(c, depth + 1, host);
                    if (u != null) kids.add(u);
                }
            }
            UiNode node = new UiNode(cls, text, desc, editable, n.isClickable(), n.isScrollable(),
                    n.isVisibleToUser(), ids, new int[] {r.left, r.top, r.right, r.bottom}, rows, kids,
                    viewId, pane, n.isFocused());
            infos.put(node, n);
            return node;
        }
    }
}
