package com.voice2sms.sendlater.voice.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-JVM structural snapshot of one accessibility node under the native Google Voice Compose
 * thread host (R46, R51). Built by the Compose reader from the live tree (bounded walk, OD53), and
 * by {@link #parseDump(String)} from the synthetic test fixtures (OD59).
 *
 * <p>Holds class name, flags, action ids, bounds and children; {@code text} and
 * {@code contentDescription} only where the reader read them. {@link #toString()} prints the class,
 * flags and lengths, never a text or description value (OD56).
 */
public final class UiNode {

    /** ACTION_CLICK id (clickable = offers it, OD59). */
    public static final int ACTION_CLICK = 0x10;
    /** ACTION_SCROLL_FORWARD id. */
    public static final int ACTION_SCROLL_FORWARD = 0x1000;
    /** ACTION_SET_TEXT id. */
    public static final int ACTION_SET_TEXT = 0x200000;

    public final String className;
    public final String text;
    public final String contentDescription;
    public final boolean editable;
    public final boolean clickable;
    public final boolean scrollable;
    public final boolean visible;
    /** Action ids the node offers. */
    public final int[] actions;
    /** Screen bounds l, t, r, b. */
    public final int[] bounds;
    /** Row count of the node's collectionInfo, or -1 when it has none (the bubble list has one). */
    public final int collectionRows;
    /** Children in order; never descended into for a collection node by the matcher. */
    public final List<UiNode> children;

    public UiNode(String className, String text, String contentDescription, boolean editable, boolean clickable,
                  boolean scrollable, boolean visible, int[] actions, int[] bounds, int collectionRows,
                  List<UiNode> children) {
        this.className = className;
        this.text = text;
        this.contentDescription = contentDescription;
        this.editable = editable;
        this.clickable = clickable;
        this.scrollable = scrollable;
        this.visible = visible;
        this.actions = actions != null ? actions.clone() : new int[0];
        this.bounds = bounds != null && bounds.length == 4 ? bounds.clone() : new int[4];
        this.collectionRows = collectionRows;
        this.children = children != null
                ? Collections.unmodifiableList(new ArrayList<>(children)) : Collections.<UiNode>emptyList();
    }

    public boolean hasAction(int id) {
        for (int a : actions) if (a == id) return true;
        return false;
    }

    /** True for the bubble list (collectionInfo present, any row count, OD54). */
    public boolean isCollection() {
        return collectionRows >= 0;
    }

    public int left() { return bounds[0]; }
    public int top() { return bounds[1]; }
    public int right() { return bounds[2]; }
    public int bottom() { return bounds[3]; }
    public int centerX() { return (bounds[0] + bounds[2]) / 2; }

    public boolean isClass(String simpleName) {
        return className != null && (className.equals(simpleName) || className.endsWith("." + simpleName));
    }

    /** Class, flags and lengths only (OD56): never a text or description value. */
    @Override public String toString() {
        StringBuilder sb = new StringBuilder("UiNode{");
        sb.append(className);
        if (text != null) sb.append(" textLen=").append(text.length());
        if (contentDescription != null) sb.append(" descLen=").append(contentDescription.length());
        if (visible) sb.append(" visible");
        if (editable) sb.append(" editable");
        if (clickable) sb.append(" clickable");
        if (scrollable) sb.append(" scrollable");
        if (isCollection()) sb.append(" coll=").append(collectionRows);
        sb.append(" actions=").append(actions.length);
        sb.append(" b=").append(bounds[0]).append(',').append(bounds[1]).append(',').append(bounds[2])
                .append(',').append(bounds[3]);
        if (!children.isEmpty()) {
            sb.append(" [");
            for (int i = 0; i < children.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(children.get(i));
            }
            sb.append(']');
        }
        return sb.append('}').toString();
    }

    // ------------------------------------------------------------------ fixture format (OD59)

    /**
     * Parses the fixture dump format: one node per line, depth = leading spaces / 2, fields after the
     * class separated by {@code " | "}: {@code text=}, {@code desc=} (absent = null, empty after
     * '=' = ""), {@code flags=} (visible, editable, scrollable), {@code actions=} (hex ids;
     * clickable = has 0x10), {@code bounds=l,t,r,b}, {@code coll=rows,cols}. Lines starting with
     * '#' and blank lines are skipped. Returns the first depth-0 node, or null when there is none.
     */
    public static UiNode parseDump(String dump) {
        if (dump == null) return null;
        List<int[]> depths = new ArrayList<>();
        List<Builder> nodes = new ArrayList<>();
        for (String raw : dump.split("\n", -1)) {
            String line = raw.replace("\r", "");
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            int sp = 0;
            while (sp < line.length() && line.charAt(sp) == ' ') sp++;
            depths.add(new int[] {sp / 2});
            nodes.add(Builder.parseLine(t));
        }
        // Link children by depth with a stack.
        Builder root = null;
        List<Builder> stack = new ArrayList<>();
        List<Integer> stackDepth = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            int d = depths.get(i)[0];
            Builder b = nodes.get(i);
            while (!stackDepth.isEmpty() && stackDepth.get(stackDepth.size() - 1) >= d) {
                stack.remove(stack.size() - 1);
                stackDepth.remove(stackDepth.size() - 1);
            }
            if (stack.isEmpty()) {
                if (root != null) break; // a second root ends the tree
                root = b;
            } else {
                stack.get(stack.size() - 1).kids.add(b);
            }
            stack.add(b);
            stackDepth.add(d);
        }
        return root != null ? root.build() : null;
    }

    private static final class Builder {
        String className;
        String text;
        String desc;
        boolean editable;
        boolean scrollable;
        boolean visible;
        int[] actions = new int[0];
        int[] bounds = new int[4];
        int coll = -1;
        final List<Builder> kids = new ArrayList<>();

        static Builder parseLine(String line) {
            Builder b = new Builder();
            String[] parts = line.split(" \\| ", -1);
            b.className = parts[0].trim();
            for (int i = 1; i < parts.length; i++) {
                String p = parts[i];
                int eq = p.indexOf('=');
                if (eq < 0) continue;
                String key = p.substring(0, eq).trim();
                String val = p.substring(eq + 1);
                switch (key) {
                    case "text":
                        b.text = val;
                        break;
                    case "desc":
                        b.desc = val;
                        break;
                    case "flags":
                        for (String f : val.split(",")) {
                            String ff = f.trim();
                            if (ff.equals("visible")) b.visible = true;
                            else if (ff.equals("editable")) b.editable = true;
                            else if (ff.equals("scrollable")) b.scrollable = true;
                        }
                        break;
                    case "actions": {
                        List<Integer> ids = new ArrayList<>();
                        for (String a : val.split(",")) {
                            String aa = a.trim();
                            if (aa.isEmpty()) continue;
                            if (aa.startsWith("0x") || aa.startsWith("0X")) aa = aa.substring(2);
                            ids.add((int) Long.parseLong(aa, 16));
                        }
                        b.actions = new int[ids.size()];
                        for (int k = 0; k < ids.size(); k++) b.actions[k] = ids.get(k);
                        break;
                    }
                    case "bounds": {
                        String[] v = val.split(",");
                        if (v.length == 4) {
                            for (int k = 0; k < 4; k++) b.bounds[k] = Integer.parseInt(v[k].trim());
                        }
                        break;
                    }
                    case "coll": {
                        String[] v = val.split(",");
                        b.coll = Integer.parseInt(v[0].trim());
                        break;
                    }
                    default:
                        break;
                }
            }
            return b;
        }

        UiNode build() {
            List<UiNode> c = new ArrayList<>();
            for (Builder k : kids) c.add(k.build());
            boolean click = false;
            for (int a : actions) if (a == ACTION_CLICK) click = true;
            return new UiNode(className, text, desc, editable, click, scrollable, visible, actions, bounds, coll, c);
        }
    }
}
