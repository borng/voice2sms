package com.voice2sms.sendlater.voice.logic;

import static org.junit.Assert.fail;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Test helper for the Compose thread-screen fixtures (AC21, OD59). Reaches the pinned pure-JVM
 * classes by reflection so a missing class or member fails the test that needs it (with the
 * contract named) instead of breaking compilation of the whole test tree:
 * <ul>
 *   <li>{@code com.voice2sms.sendlater.voice.logic.UiNode}: {@code static UiNode parseDump(String)};
 *       fields {@code className, text, contentDescription, editable, clickable, scrollable, visible,
 *       actions (int ids), bounds int[4], children};</li>
 *   <li>{@code com.voice2sms.sendlater.voice.logic.ComposeThreadMatcher}: {@code static Result
 *       match(UiNode root)}, {@code Result{Level level; String title; String draft; int[] anchor;
 *       boolean atNewest}}.</li>
 * </ul>
 * A member is read as a field of that name, else through a no-arg {@code name()}, {@code getName()}
 * or {@code isName()} accessor. Dump mutations work on the fixture text (see the header of any
 * fixture for the line format). Paths are relative to the app module.
 */
public final class ComposeFixtures {

    public static final Path DIR = Paths.get("src/test/resources/gv-compose");
    public static final List<String> NAMES = Arrays.asList("thread_empty", "thread_draft", "share_thread",
            "group_thread", "newmsg", "new_thread_rawnumber");
    public static final List<String> HIGH_NAMES = Arrays.asList("thread_empty", "thread_draft", "share_thread",
            "new_thread_rawnumber");

    static final String UI_NODE = "com.voice2sms.sendlater.voice.logic.UiNode";
    static final String MATCHER = "com.voice2sms.sendlater.voice.logic.ComposeThreadMatcher";

    /** Screen width of every fixture (for the RTL mirror). */
    public static final int WIDTH = 1080;

    private static final Pattern BOUNDS = Pattern.compile("bounds=(-?\\d+),(-?\\d+),(-?\\d+),(-?\\d+)");

    private ComposeFixtures() {}

    // ------------------------------------------------------------------ files

    public static String load(String name) {
        Path p = DIR.resolve(name + ".txt");
        try {
            return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError("missing fixture " + p, e);
        }
    }

    // ------------------------------------------------------------------ reflection on the pinned classes

    public static Class<?> cls(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            fail("missing pure-JVM class " + name + " (pinned by the gv-compose-signature contract)");
            return null;
        }
    }

    /** {@code UiNode.parseDump(dump)}. */
    public static Object parse(String dump) {
        Class<?> c = cls(UI_NODE);
        try {
            Method m = c.getMethod("parseDump", String.class);
            return m.invoke(null, dump);
        } catch (NoSuchMethodException e) {
            fail("UiNode.parseDump(String) missing");
        } catch (IllegalAccessException e) {
            fail("UiNode.parseDump(String) must be public static");
        } catch (InvocationTargetException e) {
            throw new AssertionError("UiNode.parseDump threw", e.getCause());
        }
        return null;
    }

    /** {@code ComposeThreadMatcher.match(root)}. */
    public static Object matchNode(Object root) {
        Class<?> c = cls(MATCHER);
        Class<?> node = cls(UI_NODE);
        try {
            Method m = c.getMethod("match", node);
            return m.invoke(null, root);
        } catch (NoSuchMethodException e) {
            fail("ComposeThreadMatcher.match(UiNode) missing");
        } catch (IllegalAccessException e) {
            fail("ComposeThreadMatcher.match(UiNode) must be public static");
        } catch (InvocationTargetException e) {
            throw new AssertionError("ComposeThreadMatcher.match threw", e.getCause());
        }
        return null;
    }

    public static Object match(String dump) {
        return matchNode(parse(dump));
    }

    public static Object matchFixture(String name) {
        return match(load(name));
    }

    /** A field, else a no-arg accessor, of {@code o}. */
    public static Object prop(Object o, String name) {
        if (o == null) throw new AssertionError("null object, wanted ." + name);
        Class<?> c = o.getClass();
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException ignored) {
                // try the next
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        for (String m : new String[] {name, "get" + cap, "is" + cap}) {
            try {
                Method mm = c.getMethod(m);
                mm.setAccessible(true);
                return mm.invoke(o);
            } catch (NoSuchMethodException ignored) {
                // try the next
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            } catch (InvocationTargetException e) {
                throw new AssertionError(e.getCause());
            }
        }
        fail(c.getName() + " has no field or accessor '" + name + "' (pinned by the contract)");
        return null;
    }

    public static String level(Object result) {
        Object l = prop(result, "level");
        if (l == null) throw new AssertionError("Result.level is null");
        return l instanceof Enum ? ((Enum<?>) l).name() : l.toString();
    }

    public static String title(Object result) {
        return (String) prop(result, "title");
    }

    public static String draft(Object result) {
        return (String) prop(result, "draft");
    }

    public static int[] anchor(Object result) {
        return (int[]) prop(result, "anchor");
    }

    public static boolean atNewest(Object result) {
        return (Boolean) prop(result, "atNewest");
    }

    public static boolean flag(Object node, String name) {
        return (Boolean) prop(node, name);
    }

    public static int[] bounds(Object node) {
        return (int[]) prop(node, "bounds");
    }

    /** {@code actions} as a sorted set of ids, whatever the collection type. */
    public static TreeSet<Integer> actions(Object node) {
        Object a = prop(node, "actions");
        TreeSet<Integer> out = new TreeSet<>();
        if (a instanceof int[]) {
            for (int x : (int[]) a) out.add(x);
        } else if (a instanceof Integer[]) {
            out.addAll(Arrays.asList((Integer[]) a));
        } else if (a instanceof Collection) {
            for (Object x : (Collection<?>) a) out.add(((Number) x).intValue());
        } else if (a != null) {
            throw new AssertionError("UiNode.actions has an unexpected type " + a.getClass());
        }
        return out;
    }

    /** {@code children} as a list, whatever the collection type. */
    public static List<Object> children(Object node) {
        Object c = prop(node, "children");
        List<Object> out = new ArrayList<>();
        if (c instanceof Object[]) {
            out.addAll(Arrays.asList((Object[]) c));
        } else if (c instanceof Collection) {
            out.addAll((Collection<?>) c);
        } else if (c != null) {
            throw new AssertionError("UiNode.children has an unexpected type " + c.getClass());
        }
        return out;
    }

    // ------------------------------------------------------------------ dump text mutations

    /** Node lines of the dump (comments and blank lines dropped), in order. */
    public static List<String> nodeLines(String dump) {
        List<String> out = new ArrayList<>();
        for (String l : dump.split("\n", -1)) {
            String t = l.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            out.add(l.replace("\r", ""));
        }
        return out;
    }

    public static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append('\n');
        return sb.toString();
    }

    public static int depth(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == ' ') i++;
        return i / 2;
    }

    /** Index of the only node line containing {@code needle}. */
    public static int indexOf(List<String> lines, String needle) {
        int found = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(needle)) {
                if (found >= 0) throw new AssertionError("fixture has two lines with " + needle);
                found = i;
            }
        }
        if (found < 0) throw new AssertionError("fixture has no line with " + needle);
        return found;
    }

    /** End (exclusive) of the subtree that starts at {@code i}. */
    public static int subtreeEnd(List<String> lines, int i) {
        int d = depth(lines.get(i));
        int j = i + 1;
        while (j < lines.size() && depth(lines.get(j)) > d) j++;
        return j;
    }

    /** The dump without the node at node-line {@code i} and its subtree. */
    public static String removeSubtree(String dump, int i) {
        List<String> lines = nodeLines(dump);
        List<String> out = new ArrayList<>(lines.subList(0, i));
        out.addAll(lines.subList(subtreeEnd(lines, i), lines.size()));
        return join(out);
    }

    /** The dump without the node line containing {@code needle} and its subtree. */
    public static String removeSubtree(String dump, String needle) {
        return removeSubtree(dump, indexOf(nodeLines(dump), needle));
    }

    /** The dump with node line {@code i} replaced by {@code line}. */
    public static String replaceLine(String dump, int i, String line) {
        List<String> lines = nodeLines(dump);
        lines.set(i, line);
        return join(lines);
    }

    /** The dump with {@code extra} inserted as node line {@code i}. */
    public static String insertLine(String dump, int i, String extra) {
        List<String> lines = nodeLines(dump);
        lines.add(i, extra);
        return join(lines);
    }

    /** Every x mirrored about the screen width (RTL layout of the same screen). */
    public static String mirrorX(String dump) {
        Matcher m = BOUNDS.matcher(dump);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            int l = Integer.parseInt(m.group(1)), t = Integer.parseInt(m.group(2));
            int r = Integer.parseInt(m.group(3)), b = Integer.parseInt(m.group(4));
            m.appendReplacement(sb, "bounds=" + (WIDTH - r) + "," + t + "," + (WIDTH - l) + "," + b);
        }
        m.appendTail(sb);
        return sb.toString();
    }

    public static int scaled(int v, double f) {
        return (int) Math.round(v * f);
    }

    /** Every coordinate scaled by {@code f} (another screen density). */
    public static String scale(String dump, double f) {
        Matcher m = BOUNDS.matcher(dump);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            StringBuilder b = new StringBuilder("bounds=");
            for (int g = 1; g <= 4; g++) {
                if (g > 1) b.append(',');
                b.append(scaled(Integer.parseInt(m.group(g)), f));
            }
            m.appendReplacement(sb, b.toString());
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** The bounds written on node line {@code i}. */
    public static int[] boundsOfLine(String dump, String needle) {
        List<String> lines = nodeLines(dump);
        Matcher m = BOUNDS.matcher(lines.get(indexOf(lines, needle)));
        if (!m.find()) throw new AssertionError("no bounds on " + needle);
        return new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4))};
    }

    /** Values of {@code text=} and {@code desc=} fields in the dump. */
    public static List<String> textValues(String dump) {
        List<String> out = new ArrayList<>();
        for (String l : nodeLines(dump)) {
            for (String part : l.split(" \\| ")) {
                String p = part.trim();
                if (p.startsWith("text=")) out.add(p.substring(5));
                else if (p.startsWith("desc=")) out.add(p.substring(5));
            }
        }
        return out;
    }

    public static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
