package com.voice2sms.nativecompose;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.voice2sms.sendlater.voice.logic.UiNode;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Test helper for the native-compose driver (AC3, AC4; R3, R4, OD81, OD82, OD86, OD87).
 *
 * <p>Reaches the pinned classes by reflection so a missing class or member fails the test that needs
 * it (naming the contract) instead of breaking compilation of the whole test tree (the convention of
 * {@code ComposeFixtures}):
 * <ul>
 *   <li>{@code UiNode.parseProbeDump(String)} (static) and the additive UiNode fields {@code viewId,
 *       paneTitle, focused, hasClickAction};</li>
 *   <li>{@code com.voice2sms.nativecompose.ShareDriver(String requestId, String e164, String body,
 *       String account, long startMs)} with {@code Step onScreen(UiNode, String, long)},
 *       {@code Step onClickEvent(long)}, {@code Step onTimeoutCheck(long)}, {@code State state()};
 *       {@code Step{action, target, node, text, reason, toast}};</li>
 *   <li>{@code com.voice2sms.nativecompose.DriverBreaker.tripped(int, long, long)}.</li>
 * </ul>
 * Enum values are compared by {@code name()} so the tests do not depend on where the enums are
 * declared. A member is read as a public field of that name, else through a no-arg {@code name()},
 * {@code getName()} or {@code isName()} accessor.
 *
 * <p>Fixtures: the masked probe dumps under {@code src/test/resources/nativecompose/probe/} (see its
 * README). Tests substitute synthetic names, numbers, emails and bodies into the masked values
 * (fictional 555-01xx numbers, example.com emails); never real ones.
 */
final class NcFixtures {

    static final Path DIR = Paths.get("src/test/resources/nativecompose/probe");

    static final String DRIVER = "com.voice2sms.nativecompose.ShareDriver";
    static final String BREAKER = "com.voice2sms.nativecompose.DriverBreaker";

    static final String GV = "com.google.android.apps.googlevoice";
    static final String LAUNCHER = "com.example.launcher";
    static final String SYSTEMUI = "com.android.systemui";

    // Synthetic request data (fictional NANP 555-01xx numbers, example.* emails).
    static final String E164 = "+12025550123";
    static final String DISPLAY = "(202) 555-0123";
    static final String NATIONAL = "2025550123";
    static final String OTHER_DISPLAY = "(303) 555-0199";
    static final String OTHER_NATIONAL = "3035550199";
    static final String NAME = "Alex Doe";
    static final String OTHER_NAME = "Sam Roe";
    static final String ACCOUNT = "alex.test@example.com";
    static final String ACCOUNT_SHOWN = "Alex.Test@Example.com";
    static final String OTHER_ACCOUNT_1 = "other.one@example.com";
    static final String OTHER_ACCOUNT_2 = "other.two@example.org";
    static final String BODY = "Running late, see you at 6";
    static final String REQ = "req-1";

    private NcFixtures() {}

    // ------------------------------------------------------------------ fixture text

    static String load(String name) {
        Path p = DIR.resolve(name + ".txt");
        try {
            return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError("missing fixture " + p, e);
        }
    }

    /** A quoted probe value with its length, as the dump writes it: {@code "v"(len)}. */
    static String q(String v) {
        return "\"" + v + "\"(" + v.length() + ")";
    }

    /**
     * Replaces {@code oldFrag} with {@code newFrag} in the first line that contains both
     * {@code lineNeedle} (null = any line) and {@code oldFrag}. Fails when there is no such line.
     */
    static String sub(String dump, String lineNeedle, String oldFrag, String newFrag) {
        String[] lines = dump.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if ((lineNeedle == null || lines[i].contains(lineNeedle)) && lines[i].contains(oldFrag)) {
                lines[i] = lines[i].replace(oldFrag, newFrag);
                return String.join("\n", lines);
            }
        }
        throw new AssertionError("fixture edit: no line with [" + lineNeedle + "] and [" + oldFrag + "]");
    }

    /** Removes the node line containing {@code needle} and its whole subtree (deeper-indented lines). */
    static String removeSubtree(String dump, String needle) {
        List<String> lines = new ArrayList<>(Arrays.asList(dump.split("\n", -1)));
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).contains(needle)) continue;
            int d = indent(lines.get(i));
            int j = i + 1;
            while (j < lines.size() && !lines.get(j).startsWith("=====") && indent(lines.get(j)) > d) j++;
            lines.subList(i, j).clear();
            return String.join("\n", lines);
        }
        throw new AssertionError("fixture edit: no line with [" + needle + "]");
    }

    private static int indent(String line) {
        int k = 0;
        while (k < line.length() && line.charAt(k) == ' ') k++;
        return k;
    }

    // ------------------------------------------------------------------ screens (synthetic variants)

    /** Account chooser with three account rows (subtitles) and the "Show more…" row. */
    static String accountChooser(String s1, String s2, String s3) {
        String d = load("share_account_chooser");
        d = sub(d, "account_view_subtitle", "text=\"<w3>\"(23)", "text=" + q(s1));
        d = sub(d, "account_view_subtitle", "text=\"<w3>\"(18)", "text=" + q(s2));
        d = sub(d, "account_view_subtitle", "text=\"<w3>\"(19)", "text=" + q(s3));
        d = sub(d, "account_view_title", "text=\"<w4> more…\"(10)", "text=" + q("Show more…"));
        return d;
    }

    /** Chooser whose second row is the configured account (shown in mixed case). */
    static String accountChooserWithMatch() {
        return accountChooser(OTHER_ACCOUNT_1, ACCOUNT_SHOWN, OTHER_ACCOUNT_2);
    }

    static String accountChooserNoMatch() {
        return accountChooser(OTHER_ACCOUNT_1, "third.person@example.net", OTHER_ACCOUNT_2);
    }

    static final int[] ACCOUNT_ROW_2 = {95, 925, 985, 1128};
    static final int[] SHOW_MORE_ROW = {95, 1331, 985, 1534};

    static String selectConversation() {
        return load("share_select_conversation");
    }

    static final int[] NEW_CONVERSATION_BOUNDS = {364, 2046, 716, 2181};

    private static final String TO_FIELD = "android.widget.EditText id=null text=\"9999999999\"(10) EDITABLE FOCUSED";
    private static final String SUGGESTIONS = "android.view.View id=null coll=2 b=[0,413][1080,1453]";

    /** Share-route New message with the To field holding {@code toText} and no suggestion rows yet. */
    static String newMessageNoRows(String toText) {
        String d = load("share_newmsg_settext");
        d = sub(d, TO_FIELD, "text=\"9999999999\"(10)", "text=" + q(toText));
        return removeSubtree(d, SUGGESTIONS);
    }

    /**
     * Share-route New message after the To write: To = {@code toText}; one contact suggestion row
     * named {@code rowName} with number {@code rowNumber} and label "Mobile".
     */
    static String newMessageWithRow(String toText, String rowName, String rowNumber) {
        String d = load("share_newmsg_settext");
        d = sub(d, TO_FIELD, "text=\"9999999999\"(10)", "text=" + q(toText));
        d = sub(d, "b=[204,572][390,633]", "text=\"<w4> <w4>\"(9)", "text=" + q(rowName));
        d = sub(d, "b=[204,633][441,684]", "text=\"(999) 999-9999\"(14)", "text=" + q(rowNumber));
        d = sub(d, "b=[915,607][1010,648]", "text=\"<w6>\"(6)", "text=" + q("Mobile"));
        return d;
    }

    static final int[] SUGGESTION_ROW_BOUNDS = {0, 532, 1080, 723};

    /**
     * New message for a number with no contact ("Send to (…)" row, then "Add to contacts"), taken from
     * the launcher-route dump with its root pane set to the share route's "Select conversation".
     */
    static String newMessageUnknown(String toText, String number) {
        String d = load("launcher_newmsg_unknown");
        d = sub(d, "pane=", "pane=\"Messages\"(8)", "pane=" + q("Select conversation"));
        d = sub(d, TO_FIELD, "text=\"9999999999\"(10)", "text=" + q(toText));
        d = sub(d, "Send to", "text=\"Send to (999) 999-9999\"(22)", "text=" + q("Send to " + number));
        return d;
    }

    static final int[] SEND_TO_ROW_BOUNDS = {0, 424, 1080, 605};
    static final int[] ADD_CONTACT_ROW_BOUNDS = {0, 616, 1080, 797};

    private static final String NEXT_PARENT = "android.view.View id=null CLICK b=[812,98][1024,233]";

    /** New message after the suggestion click: chip {@code chipName}, empty To, Next enabled or not. */
    static String picked(String chipName, boolean nextEnabled) {
        String d = load("share_newmsg_picked");
        d = sub(d, "b=[258,298][428,349]", "text=\"<w4> <w4>\"(9)", "text=" + q(chipName));
        if (!nextEnabled) d = sub(d, NEXT_PARENT, "acts=[1,40,10,]", "acts=[40,]");
        return d;
    }

    static final int[] NEXT_BOUNDS = {812, 98, 1024, 233};

    private static final String THREAD_TITLE = "b=[339,130][776,201]";
    private static final String COMPOSER = "android.widget.EditText id=null text=\"<w1>\"(2) EDITABLE";

    /** Share-route thread (root pane "Select conversation") with the given title and composer text. */
    static String thread(String title, String composer) {
        String d = load("share_thread_after_next");
        d = sub(d, THREAD_TITLE, "text=\"<w7> <w4>\"(12)", "text=" + q(title));
        d = sub(d, COMPOSER, "text=\"<w1>\"(2)", "text=" + q(composer));
        return d;
    }

    /** The same thread, but not recognizable as a 1:1 thread (its call action relabelled). */
    static String unrecognizedThread(String title, String composer) {
        return sub(thread(title, composer), "desc=\"Voice call\"(10)", "desc=\"Voice call\"(10)",
                "desc=\"Details\"(7)");
    }

    private static final String NEW_COMPOSE_COMPOSER = "android.widget.EditText id=null text=\"<w3>, <w3> you";
    private static final String CHIP_2 = "CLICK b=[528,256][865,391]";

    /**
     * Google Voice 2026.11.29 after Next for a recipient set with no conversation yet: still titled "New
     * message", the recipient chips in To, the shared body in the composer, no Next and no call action.
     */
    static String newComposeGroup(String chip1, String chip2, String composer) {
        String d = load("share_new_compose_group");
        d = sub(d, "b=[258,298][483,349]", "text=\"<w7> <w4>\"(12)", "text=" + q(chip1));
        d = sub(d, "b=[630,298][831,349]", "text=\"<w6> <w4>\"(11)", "text=" + q(chip2));
        return sub(d, NEW_COMPOSE_COMPOSER, "text=\"<w3>, <w3> you <w4> <w4> <w3> <w5> <w2> <w8>?\"(45)",
                "text=" + q(composer));
    }

    /** The same screen with one recipient (the captured group screen without its second chip). */
    static String newCompose(String chip, String composer) {
        String d = removeSubtree(newComposeGroup(chip, "unused", composer), CHIP_2);
        return sub(d, null, "text=\"MMS\"(3)", "text=\"SMS\"(3)");
    }

    /** {@link #newCompose} before the chip has been drawn: the To row holds only its label. */
    static String newComposeNoChip(String composer) {
        return removeSubtree(newCompose(NAME, composer), "CLICK b=[156,256][517,391]");
    }

    /** {@link #newCompose} with the cursor in the composer. */
    static String newComposeFocused(String chip, String composer) {
        return sub(newCompose(chip, composer), "b=[192,1996][719,2131]", "EDITABLE CLICK", "EDITABLE FOCUSED CLICK");
    }

    // ------------------------------------------------------------------ UiNode (pinned additive API)

    static UiNode parse(String dump) {
        Method m;
        try {
            m = UiNode.class.getMethod("parseProbeDump", String.class);
        } catch (NoSuchMethodException e) {
            fail("missing static UiNode.parseProbeDump(String) (pinned by the nc-driver-core contract)");
            return null;
        }
        Object r = invoke(m, null, dump);
        assertNotNull("parseProbeDump returned null", r);
        return (UiNode) r;
    }

    static UiNode parseFixture(String name) {
        return parse(load(name));
    }

    /** A minimal non-GV root (launcher, voice2sms, system UI): one FrameLayout. */
    static UiNode foreignRoot() {
        return new UiNode("android.widget.FrameLayout", null, null, false, false, false, true, new int[0],
                new int[] {0, 0, 1080, 2316}, -1, null);
    }

    static String viewId(UiNode n) {
        return (String) prop(n, "viewId");
    }

    static String paneTitle(UiNode n) {
        return (String) prop(n, "paneTitle");
    }

    static boolean focused(UiNode n) {
        return (Boolean) prop(n, "focused");
    }

    static boolean hasClickAction(UiNode n) {
        return (Boolean) prop(n, "hasClickAction");
    }

    interface Pred {
        boolean test(UiNode n);
    }

    static List<UiNode> findAll(UiNode root, Pred p) {
        List<UiNode> out = new ArrayList<>();
        walk(root, p, out);
        return out;
    }

    private static void walk(UiNode n, Pred p, List<UiNode> out) {
        if (p.test(n)) out.add(n);
        for (UiNode c : n.children) walk(c, p, out);
    }

    static UiNode findFirst(UiNode root, Pred p) {
        List<UiNode> all = findAll(root, p);
        return all.isEmpty() ? null : all.get(0);
    }

    static UiNode byText(UiNode root, final String text) {
        return findFirst(root, new Pred() {
            @Override public boolean test(UiNode n) {
                return text.equals(n.text);
            }
        });
    }

    static UiNode byViewIdSuffix(UiNode root, final String suffix) {
        return findFirst(root, new Pred() {
            @Override public boolean test(UiNode n) {
                String v = viewId(n);
                return v != null && v.endsWith(suffix);
            }
        });
    }

    static UiNode byBounds(UiNode root, final int[] b) {
        return findFirst(root, new Pred() {
            @Override public boolean test(UiNode n) {
                return Arrays.equals(n.bounds, b);
            }
        });
    }

    static boolean containsIdentity(UiNode root, UiNode node) {
        if (root == node) return true;
        for (UiNode c : root.children) if (containsIdentity(c, node)) return true;
        return false;
    }

    // ------------------------------------------------------------------ reflection

    static Class<?> cls(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            fail("missing pure-JVM class " + name + " (pinned by the nc-driver-core contract)");
            return null;
        }
    }

    static Object invoke(Method m, Object target, Object... args) {
        try {
            return m.invoke(target, args);
        } catch (IllegalAccessException e) {
            throw new AssertionError("not accessible: " + m, e);
        } catch (InvocationTargetException e) {
            Throwable t = e.getCause();
            if (t instanceof RuntimeException) throw (RuntimeException) t;
            if (t instanceof Error) throw (Error) t;
            throw new AssertionError(t);
        }
    }

    static Object prop(Object o, String name) {
        assertNotNull("prop " + name + " of null", o);
        Class<?> c = o.getClass();
        try {
            Field f = c.getField(name);
            return f.get(o);
        } catch (NoSuchFieldException ignored) {
            // fall through to accessors
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        for (String mn : new String[] {name, "get" + cap, "is" + cap}) {
            try {
                Method m = c.getMethod(mn);
                return invoke(m, o);
            } catch (NoSuchMethodException ignored) {
                // next
            }
        }
        fail("missing member " + name + " on " + c.getName() + " (pinned by the nc-driver-core contract)");
        return null;
    }

    static String enumName(Object e) {
        if (e == null) return null;
        if (e instanceof Enum) return ((Enum<?>) e).name();
        return e.toString();
    }

    // ------------------------------------------------------------------ DriverBreaker

    static boolean tripped(int consecutive, long stored, long current) {
        Class<?> c = cls(BREAKER);
        try {
            Method m = c.getMethod("tripped", int.class, long.class, long.class);
            return (Boolean) invoke(m, null, consecutive, stored, current);
        } catch (NoSuchMethodException e) {
            fail("missing static DriverBreaker.tripped(int, long, long)");
            return false;
        }
    }

    // ------------------------------------------------------------------ ShareDriver wrapper

    /** One Step, read by reflection. */
    static final class S {
        final Object raw;
        final String action;
        final String target;
        final UiNode node;
        final String text;
        final String reason;
        final String toast;

        S(Object raw) {
            assertNotNull("ShareDriver returned a null Step (NONE is a Step with action NONE)", raw);
            this.raw = raw;
            this.action = enumName(prop(raw, "action"));
            this.target = enumName(prop(raw, "target"));
            this.node = (UiNode) prop(raw, "node");
            this.text = (String) prop(raw, "text");
            this.reason = enumName(prop(raw, "reason"));
            this.toast = (String) prop(raw, "toast");
        }

        boolean is(String a) {
            return a.equals(action);
        }

        boolean isTerminal() {
            return is("FALLBACK") || is("STOP") || is("DONE");
        }

        @Override public String toString() {
            return action + (target != null ? "/" + target : "") + (reason != null ? " reason=" + reason : "");
        }
    }

    static final class Drv {
        final Object d;
        private final Method onScreen;
        private final Method onClickEvent;
        private final Method onTimeoutCheck;
        private final Method state;

        Drv(String requestId, String e164, String body, String account, long startMs) {
            Class<?> c = cls(DRIVER);
            try {
                Constructor<?> k = c.getConstructor(String.class, String.class, String.class, String.class, long.class);
                d = k.newInstance(requestId, e164, body, account, startMs);
                onScreen = c.getMethod("onScreen", UiNode.class, String.class, long.class);
                onClickEvent = c.getMethod("onClickEvent", long.class);
                onTimeoutCheck = c.getMethod("onTimeoutCheck", long.class);
                state = c.getMethod("state");
            } catch (NoSuchMethodException e) {
                throw new AssertionError("ShareDriver API missing (pinned by the nc-driver-core contract): "
                        + e.getMessage(), e);
            } catch (InvocationTargetException e) {
                throw new AssertionError("ShareDriver constructor threw", e.getCause());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }

        /** The standard request: E164, BODY, ACCOUNT, started at {@code startMs}. */
        static Drv standard(long startMs) {
            return new Drv(REQ, E164, BODY, ACCOUNT, startMs);
        }

        S screen(UiNode root, String pkg, long now) {
            return new S(invoke(onScreen, d, root, pkg, now));
        }

        S screen(String dump, long now) {
            return screen(parse(dump), GV, now);
        }

        S click(long now) {
            return new S(invoke(onClickEvent, d, now));
        }

        S tick(long now) {
            return new S(invoke(onTimeoutCheck, d, now));
        }

        String state() {
            return enumName(invoke(state, d));
        }
    }

    // ------------------------------------------------------------------ assertions

    /** A CLICK step on {@code target} whose node lies in {@code root}, offers ACTION_CLICK and has {@code bounds}. */
    static void assertClick(String why, S s, String target, UiNode root, int[] bounds) {
        assertEquals(why + ": action (" + s + ")", "CLICK", s.action);
        assertEquals(why + ": target", target, s.target);
        assertNotNull(why + ": CLICK carries the node to act on", s.node);
        assertTrue(why + ": node is in THIS root", containsIdentity(root, s.node));
        assertTrue(why + ": node offers ACTION_CLICK (0x10)", hasClickAction(s.node));
        if (bounds != null) {
            assertEquals(why + ": clicked node bounds", Arrays.toString(bounds), Arrays.toString(s.node.bounds));
        }
    }

    static void assertNone(String why, S s) {
        assertEquals(why + " (" + s + ")", "NONE", s.action);
    }

    static boolean reasonHas(S s, String key) {
        return s.reason != null && s.reason.toUpperCase(Locale.ROOT).contains(key);
    }

    static boolean toastHas(S s, String needle) {
        return s.toast != null && s.toast.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------------ happy-path driving

    /** Times of the happy path. */
    static final long T_CHOOSER = 500, T_SELECT = 1000, T_NEWMSG = 1500, T_TYPED = 2000, T_PICKED = 2500,
            T_THREAD = 3000;

    /**
     * Drives a standard request through the account chooser (optional), Select conversation, New
     * message (To write + suggestion pick), the picked screen and Next, asserting each step. Returns
     * nothing; the driver is then waiting for the thread.
     */
    static void driveToNext(Drv d, boolean withChooser) {
        if (withChooser) {
            UiNode chooser = parse(accountChooserWithMatch());
            assertClick("account chooser", d.screen(chooser, GV, T_CHOOSER), "ACCOUNT_ROW", chooser, ACCOUNT_ROW_2);
            assertNone("own account click event", d.click(T_CHOOSER + 30));
        }
        UiNode select = parse(selectConversation());
        assertClick("select conversation", d.screen(select, GV, T_SELECT), "NEW_CONVERSATION", select,
                NEW_CONVERSATION_BOUNDS);
        assertNone("own New conversation click event", d.click(T_SELECT + 30));

        UiNode empty = parse(newMessageNoRows(""));
        S w = d.screen(empty, GV, T_NEWMSG);
        assertEquals("New message: write the To field (" + w + ")", "SET_TEXT_TO", w.action);
        assertEquals("To write = national digits", NATIONAL, w.text);
        assertNotNull("SET_TEXT_TO carries the To node", w.node);
        assertTrue("SET_TEXT_TO node is the focused editable", w.node.editable && focused(w.node));
        assertTrue("SET_TEXT_TO node is in THIS root", containsIdentity(empty, w.node));

        UiNode typed = parse(newMessageWithRow(NATIONAL, NAME, DISPLAY));
        assertClick("qualifying suggestion row", d.screen(typed, GV, T_TYPED), "SUGGESTION_ROW", typed,
                SUGGESTION_ROW_BOUNDS);
        assertNone("own suggestion click event", d.click(T_TYPED + 30));

        UiNode picked = parse(picked(NAME, true));
        assertClick("Next after the pick", d.screen(picked, GV, T_PICKED), "NEXT", picked, NEXT_BOUNDS);
        assertNone("own Next click event", d.click(T_PICKED + 30));
    }

    // ------------------------------------------------------------------ device model for CLEANUP

    /** One active root as the accessibility service would see it. */
    static final class Screen {
        final UiNode root;
        final String pkg;
        /** What this screen becomes after a proven SET_TEXT("") on its composer, or null (clear has no effect). */
        final Screen cleared;

        Screen(UiNode root, String pkg, Screen cleared) {
            this.root = root;
            this.pkg = pkg;
            this.cleared = cleared;
        }

        static Screen gv(String dump) {
            return new Screen(parse(dump), GV, null);
        }

        static Screen gv(String dump, String clearedDump) {
            return new Screen(parse(dump), GV, new Screen(parse(clearedDump), GV, null));
        }

        static Screen foreign(String pkg) {
            return new Screen(foreignRoot(), pkg, null);
        }
    }

    /**
     * A tiny device: a back stack of GV screens over a non-GV home. BACK pops (asserting the active
     * root was GV: never Back when the root isn't GV); CLEAR_COMPOSER swaps in the cleared variant.
     */
    static final class Device {
        final Deque<Screen> stack = new ArrayDeque<>();
        final Screen home;
        final List<S> actions = new ArrayList<>();
        int backs;
        int fallbacks;
        int clears;

        Device(Screen home, Screen... bottomToTop) {
            this.home = home;
            for (Screen s : bottomToTop) stack.push(s);
        }

        Screen top() {
            return stack.isEmpty() ? home : stack.peek();
        }

        void apply(S s) {
            if (s.is("NONE")) return;
            actions.add(s);
            if (s.is("BACK")) {
                assertEquals("BACK only while the active root is GV (R4)", GV, top().pkg);
                backs++;
                if (!stack.isEmpty()) stack.pop();
            } else if (s.is("CLEAR_COMPOSER")) {
                clears++;
                assertNotNull("CLEAR_COMPOSER carries the composer node", s.node);
                assertTrue("CLEAR_COMPOSER node is in the active root", containsIdentity(top().root, s.node));
                assertTrue("CLEAR_COMPOSER node is editable", s.node.editable);
                Screen t = stack.isEmpty() ? null : stack.peek();
                if (t != null && t.cleared != null) {
                    stack.pop();
                    stack.push(t.cleared);
                }
            } else if (s.is("FALLBACK")) {
                fallbacks++;
            }
        }

        List<String> actionNames() {
            List<String> out = new ArrayList<>();
            for (S s : actions) out.add(s.action);
            return out;
        }

        S last() {
            return actions.isEmpty() ? null : actions.get(actions.size() - 1);
        }
    }

    /**
     * Runs a drive's CLEANUP on {@code dev}: applies {@code first} (the step that aborted, if any),
     * then re-checks the active root until a terminal step, letting time pass (timeout checks) when
     * the driver waits. Afterwards it pokes the driver a few more times to prove the id is dead.
     */
    static S runCleanup(Drv d, Device dev, S first, long now) {
        if (first != null) dev.apply(first);
        S lastTerminal = first != null && first.isTerminal() ? first : null;
        for (int i = 0; i < 16 && lastTerminal == null; i++) {
            now += 100;
            S s = d.screen(dev.top().root, dev.top().pkg, now);
            dev.apply(s);
            if (s.isTerminal()) {
                lastTerminal = s;
                break;
            }
            if (s.is("NONE")) {
                now += 4100;
                S t = d.tick(now);
                dev.apply(t);
                if (t.isTerminal()) lastTerminal = t;
            }
        }
        assertNotNull("cleanup ends in a terminal step; got " + dev.actions, lastTerminal);
        // Dead id (F16): later events cause zero actions.
        for (int i = 0; i < 3; i++) {
            now += 500;
            assertNone("after " + lastTerminal.action + ": screen", d.screen(dev.top().root, dev.top().pkg, now));
            assertNone("after " + lastTerminal.action + ": click event", d.click(now + 1));
            assertNone("after " + lastTerminal.action + ": timeout check", d.tick(now + 20_000));
        }
        return lastTerminal;
    }
}
