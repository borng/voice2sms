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
    /** Full resource id as the framework reports it, or null (OD81); callers match it by suffix. */
    public final String viewId;
    /** The node's pane title, or null (OD81; the share route's root reads "Select conversation"). */
    public final String paneTitle;
    /** Input focus (OD81; the New message To field). */
    public final boolean focused;
    /** True iff the action list holds ACTION_CLICK (0x10): a CLICK-flagged node without it is disabled (OD82). */
    public final boolean hasClickAction;

    public UiNode(String className, String text, String contentDescription, boolean editable, boolean clickable,
                  boolean scrollable, boolean visible, int[] actions, int[] bounds, int collectionRows,
                  List<UiNode> children) {
        this(className, text, contentDescription, editable, clickable, scrollable, visible, actions, bounds,
                collectionRows, children, null, null, false);
    }

    /** The full snapshot (OD81): the Phase 1 fields plus viewId, paneTitle and focus. */
    public UiNode(String className, String text, String contentDescription, boolean editable, boolean clickable,
                  boolean scrollable, boolean visible, int[] actions, int[] bounds, int collectionRows,
                  List<UiNode> children, String viewId, String paneTitle, boolean focused) {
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
        this.viewId = viewId;
        this.paneTitle = paneTitle;
        this.focused = focused;
        this.hasClickAction = hasAction(ACTION_CLICK);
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

    // ------------------------------------------------------------------ raw probe format (OD81)

    /**
     * Parses the raw probe dump format of {@code src/test/resources/nativecompose/probe/README.md}:
     * {@code WINDOW} header lines, then node lines indented one space per depth:
     * {@code <class> id=<viewId|null> [text="…"(len)] [desc="…"(len)] [tip="…"(len)] [pane="…"(len)]
     * [flags] b=[l,t][r,b] acts=[hex,…] [coll=rows]}. A quoted value ends at the first {@code "(digits)}
     * followed by a separator, so values may hold quotes and line breaks. Flags: CLICK (clickable),
     * EDITABLE, FOCUSED, INVISIBLE (visible=false), SCROLL; others are ignored. The root is the tree of
     * the window whose header says {@code active=true}; other windows are ignored. Returns null when
     * there is no such tree.
     */
    public static UiNode parseProbeDump(String dump) {
        if (dump == null) return null;
        return new ProbeParser(dump.replace("\r\n", "\n")).parse();
    }

    private static final class ProbeNode {
        String className;
        String viewId;
        String text;
        String desc;
        String pane;
        boolean click;
        boolean editable;
        boolean focused;
        boolean invisible;
        boolean scroll;
        int[] actions = new int[0];
        int[] bounds = new int[4];
        int coll = -1;
        final List<ProbeNode> kids = new ArrayList<>();

        UiNode build() {
            List<UiNode> c = new ArrayList<>();
            for (ProbeNode k : kids) c.add(k.build());
            return new UiNode(className, text, desc, editable, click, scroll, !invisible, actions, bounds, coll, c,
                    viewId, pane, focused);
        }
    }

    private static final class ProbeParser {
        private final String s;
        private final int n;
        private int p;

        ProbeParser(String s) {
            this.s = s;
            this.n = s.length();
        }

        UiNode parse() {
            boolean ownerActive = false;
            boolean anyActive = false;
            List<ProbeNode> trees = new ArrayList<>();
            List<Boolean> treeActive = new ArrayList<>();
            List<ProbeNode> stack = new ArrayList<>();
            List<Integer> stackDepth = new ArrayList<>();
            while (p < n) {
                if (s.startsWith("=====", p)) {
                    skipLine();
                    stack.clear();
                    stackDepth.clear();
                    continue;
                }
                if (s.startsWith("WINDOW", p) && (p + 6 >= n || Character.isWhitespace(s.charAt(p + 6)))) {
                    p += 6;
                    ownerActive = false;
                    for (String[] kv : readRecord()) {
                        if ("active".equals(kv[0]) && "true".equals(kv[1])) ownerActive = true;
                    }
                    anyActive |= ownerActive;
                    stack.clear();
                    stackDepth.clear();
                    continue;
                }
                int depth = 0;
                while (p < n && s.charAt(p) == ' ') {
                    depth++;
                    p++;
                }
                if (p >= n) break;
                if (s.charAt(p) == '\n' || s.charAt(p) == '#') {
                    skipLine();
                    continue;
                }
                ProbeNode node = readNode();
                while (!stackDepth.isEmpty() && stackDepth.get(stackDepth.size() - 1) >= depth) {
                    stack.remove(stack.size() - 1);
                    stackDepth.remove(stackDepth.size() - 1);
                }
                if (stack.isEmpty()) {
                    trees.add(node);
                    treeActive.add(ownerActive);
                } else {
                    stack.get(stack.size() - 1).kids.add(node);
                }
                stack.add(node);
                stackDepth.add(depth);
            }
            for (int i = 0; i < trees.size(); i++) {
                if (treeActive.get(i)) return trees.get(i).build();
            }
            // The probe prints the active window's tree once after all headers.
            if (anyActive && trees.size() == 1) return trees.get(0).build();
            return null;
        }

        private ProbeNode readNode() {
            ProbeNode b = new ProbeNode();
            boolean first = true;
            for (String[] kv : readRecord()) {
                String key = kv[0];
                String val = kv[1];
                if (val == null) {
                    if (first) {
                        b.className = key;
                    } else if ("CLICK".equals(key)) {
                        b.click = true;
                    } else if ("EDITABLE".equals(key)) {
                        b.editable = true;
                    } else if ("FOCUSED".equals(key)) {
                        b.focused = true;
                    } else if ("INVISIBLE".equals(key)) {
                        b.invisible = true;
                    } else if ("SCROLL".equals(key)) {
                        b.scroll = true;
                    }
                } else {
                    switch (key) {
                        case "id":
                            b.viewId = "null".equals(val) ? null : val;
                            break;
                        case "text":
                            b.text = val;
                            break;
                        case "desc":
                            b.desc = val;
                            break;
                        case "pane":
                            b.pane = val;
                            break;
                        case "b": {
                            String[] v = val.replace("][", ",").replace("[", "").replace("]", "").split(",");
                            if (v.length == 4) {
                                for (int k = 0; k < 4; k++) b.bounds[k] = parseIntOr(v[k], 0);
                            }
                            break;
                        }
                        case "acts": {
                            List<Integer> ids = new ArrayList<>();
                            for (String a : val.replace("[", "").replace("]", "").split(",")) {
                                int colon = a.indexOf(':');
                                String h = (colon >= 0 ? a.substring(0, colon) : a).trim();
                                if (h.isEmpty()) continue;
                                try {
                                    ids.add((int) Long.parseLong(h, 16));
                                } catch (NumberFormatException ignored) {
                                    // not an action id
                                }
                            }
                            b.actions = new int[ids.size()];
                            for (int k = 0; k < ids.size(); k++) b.actions[k] = ids.get(k);
                            break;
                        }
                        case "coll":
                            b.coll = parseIntOr(val.split(",")[0], -1);
                            break;
                        default:
                            break;
                    }
                }
                first = false;
            }
            return b;
        }

        private static int parseIntOr(String v, int dflt) {
            try {
                return Integer.parseInt(v.trim());
            } catch (NumberFormatException e) {
                return dflt;
            }
        }

        /**
         * Reads the tokens of one record up to its end of line (a line break inside a quoted value does
         * not end it). Each token is {key, value}; a bare word has a null value; quoted values are
         * unquoted; bracket values keep their brackets with quoted parts dropped.
         */
        private List<String[]> readRecord() {
            List<String[]> out = new ArrayList<>();
            while (p < n) {
                char c = s.charAt(p);
                if (c == '\n') {
                    p++;
                    break;
                }
                if (c == ' ' || c == '\t' || c == '\r') {
                    p++;
                    continue;
                }
                int start = p;
                while (p < n && s.charAt(p) != '=' && !Character.isWhitespace(s.charAt(p))) p++;
                String key = s.substring(start, p);
                if (p < n && s.charAt(p) == '=') {
                    p++;
                    out.add(new String[] {key, readValue()});
                } else {
                    out.add(new String[] {key, null});
                }
            }
            return out;
        }

        private String readValue() {
            if (p >= n) return "";
            char c = s.charAt(p);
            if (c == '"') {
                String v = readQuoted();
                return v;
            }
            if (c == '[') {
                StringBuilder sb = new StringBuilder();
                while (p < n && s.charAt(p) == '[') {
                    p++;
                    sb.append('[');
                    while (p < n && s.charAt(p) != ']' && s.charAt(p) != '\n') {
                        if (s.charAt(p) == '"') {
                            readQuoted();
                        } else {
                            sb.append(s.charAt(p++));
                        }
                    }
                    if (p < n && s.charAt(p) == ']') p++;
                    sb.append(']');
                }
                return sb.toString();
            }
            int start = p;
            while (p < n && !Character.isWhitespace(s.charAt(p))) p++;
            return s.substring(start, p);
        }

        /** At an opening quote: returns the value and moves past its {@code "(len)} suffix. */
        private String readQuoted() {
            int open = p;
            for (int j = open + 1; j < n; j++) {
                if (s.charAt(j) != '"') continue;
                int end = lengthSuffixEnd(j + 1);
                if (end >= 0) {
                    p = end;
                    return s.substring(open + 1, j);
                }
            }
            // Unterminated: the rest of the line.
            int eol = s.indexOf('\n', open);
            if (eol < 0) eol = n;
            p = eol;
            return s.substring(open + 1, eol);
        }

        /** If {@code (digits)} followed by a separator or the end starts at k, the index after ')'; else -1. */
        private int lengthSuffixEnd(int k) {
            if (k >= n || s.charAt(k) != '(') return -1;
            int j = k + 1;
            while (j < n && Character.isDigit(s.charAt(j))) j++;
            if (j == k + 1 || j >= n || s.charAt(j) != ')') return -1;
            j++;
            if (j == n) return j;
            char c = s.charAt(j);
            return Character.isWhitespace(c) || c == ',' || c == ']' ? j : -1;
        }

        private void skipLine() {
            int eol = s.indexOf('\n', p);
            p = eol < 0 ? n : eol + 1;
        }
    }
}
