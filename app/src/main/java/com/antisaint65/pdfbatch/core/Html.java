package com.antisaint65.pdfbatch.core;

import com.antisaint65.pdfbatch.core.Block.Type;
import java.util.*;

/** Forgiving HTML reader: headings, paragraphs, lists, tables, preformatted text. */
final class Html {
    private Html() {}
    private static final Set<String> BLOCK = new HashSet<>(Arrays.asList(("p div section article header footer main nav aside ul ol dl dt dd "
            + "blockquote figure figcaption form fieldset address hr body center details summary").split(" ")));
    private static final Map<String, String> ENT = new HashMap<>();
    static {
        String[] e = {"amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", " ", "copy", "\u00A9", "reg", "\u00AE", "trade", "\u2122",
            "mdash", "\u2014", "ndash", "\u2013", "hellip", "\u2026", "lsquo", "\u2018", "rsquo", "\u2019", "ldquo", "\u201C", "rdquo", "\u201D",
            "bull", "\u2022", "middot", "\u00B7", "sect", "\u00A7", "para", "\u00B6", "deg", "\u00B0", "plusmn", "\u00B1", "times", "\u00D7", "divide", "\u00F7",
            "frac12", "\u00BD", "frac14", "\u00BC", "frac34", "\u00BE", "cent", "\u00A2", "pound", "\u00A3", "euro", "\u20AC", "yen", "\u00A5",
            "eacute", "\u00E9", "egrave", "\u00E8", "aacute", "\u00E1", "iacute", "\u00ED", "oacute", "\u00F3", "uacute", "\u00FA", "ntilde", "\u00F1",
            "uuml", "\u00FC", "ouml", "\u00F6", "auml", "\u00E4", "ccedil", "\u00E7", "larr", "\u2190", "rarr", "\u2192", "shy", "", "zwnj", "", "ensp", " ", "emsp", " ", "thinsp", " "};
        for (int i = 0; i < e.length; i += 2) ENT.put(e[i], e[i + 1]);
    }

    static void read(Doc d, String s, String base) {
        StringBuilder b = new StringBuilder();
        Type type = Type.P;
        Deque<int[]> lists = new ArrayDeque<>();  // {ordered, count}
        List<String[]> rows = null; List<String> row = null; StringBuilder cell = null;
        int table = 0, pre = 0, i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c != '<' || i + 1 >= n || !(Character.isLetter(s.charAt(i + 1)) || "/!?".indexOf(s.charAt(i + 1)) >= 0)) {
                int j = s.indexOf('<', i + 1);
                if (j < 0) j = n;
                String t = unescape(s.substring(i, j));
                StringBuilder to = cell != null ? cell : b;
                if (table > 0 && cell == null) { i = j; continue; }
                if (pre > 0) to.append(t);
                else for (int k = 0; k < t.length(); k++) {
                    char x = t.charAt(k);
                    if (Character.isWhitespace(x)) { if (to.length() > 0 && !Character.isWhitespace(to.charAt(to.length() - 1))) to.append(' '); }
                    else to.append(x);
                }
                i = j; continue;
            }
            if (s.startsWith("<!--", i)) { int e = s.indexOf("-->", i + 4); i = e < 0 ? n : e + 3; continue; }
            int e = i + 1; char qt = 0;
            for (; e < n; e++) { char x = s.charAt(e); if (qt != 0) { if (x == qt) qt = 0; } else if ((x == '"' || x == '\'') && s.charAt(i + 1) != '/') qt = x; else if (x == '>') break; }
            String tag = s.substring(i + 1, Math.min(e, n));
            i = Math.min(n, e + 1);
            boolean end = tag.startsWith("/");
            String name = tag.substring(end ? 1 : 0).split("[\\s/>]", 2)[0].toLowerCase(Locale.ROOT);
            if (!end && (name.equals("script") || name.equals("style") || name.equals("head") || name.equals("template") || name.equals("svg"))) {
                int x = find(s, "</" + name, i);
                if (x < 0) { if (name.equals("head")) continue; i = n; }
                else { int y = s.indexOf('>', x); i = y < 0 ? n : y + 1; }
                continue;
            }
            if (name.equals("table")) {
                if (!end) { if (table++ == 0) { flush(d, b, type, lists); type = Type.P; rows = new ArrayList<>(); } }
                else if (table > 0 && --table == 0) {
                    if (cell != null && row != null) row.add(cell.toString());
                    if (row != null) Readers.addRow(rows, row);
                    boolean single = true;
                    for (String[] r : rows) single &= r.length < 2;
                    if (single) for (String[] r : rows) for (String p : r[0].split("\n")) d.add(Type.P, p.trim());
                    else d.blocks.add(Block.table(rows));
                    rows = null; row = null; cell = null;
                }
                continue;
            }
            if (table == 1 && name.equals("tr")) {
                if (cell != null && row != null) row.add(cell.toString());
                cell = null;
                if (row != null) Readers.addRow(rows, row);
                row = end ? null : new ArrayList<>();
                continue;
            }
            if (table == 1 && (name.equals("td") || name.equals("th"))) {
                if (cell != null && row != null) row.add(cell.toString());
                if (!end && row == null) row = new ArrayList<>();
                cell = end ? null : new StringBuilder();
                continue;
            }
            if (name.equals("img") && base != null && !end) {
                String src = attribute(tag, "src");
                if (src != null && d.zip.getEntry(Readers.resolve(base, src)) != null) { if (cell == null) flush(d, b, type, lists); d.blocks.add(Block.of(Type.IMAGE, Readers.resolve(base, src))); }
                continue;
            }
            if (cell != null) { if (name.equals("br") || name.equals("li") || name.equals("tr") || BLOCK.contains(name)) cell.append('\n'); else if (name.equals("td") || name.equals("th")) cell.append(' '); continue; }
            if (name.equals("br")) { b.append('\n'); continue; }
            boolean h = name.length() == 2 && name.charAt(0) == 'h' && name.charAt(1) >= '1' && name.charAt(1) <= '6';
            if (h || name.equals("li") || name.equals("pre") || BLOCK.contains(name)) {
                // <li><p>text</p></li> stays one list item
                if (type == Type.LI && b.toString().trim().isEmpty() && !end && !name.equals("li")) { if (name.equals("ul") || name.equals("ol")) type = Type.P; else continue; }
                flush(d, b, type, lists);
                type = Type.P;
                if (name.equals("ul") || name.equals("ol")) { if (end) lists.poll(); else lists.push(new int[]{name.equals("ol") ? 1 : 0, 0}); }
                if (name.equals("pre")) { pre = end ? 0 : 1; if (!end) type = Type.MONO; }
                if (!end && h) type = name.equals("h1") ? Type.H1 : Type.H2;
                if (!end && name.equals("li")) { type = Type.LI; if (!lists.isEmpty()) lists.peek()[1]++; }
            }
        }
        flush(d, b, type, lists);
    }

    private static void flush(Doc d, StringBuilder b, Type t, Deque<int[]> lists) {
        String s = t == Type.MONO ? b.toString() : b.toString().trim();
        b.setLength(0);
        if (s.trim().isEmpty()) return;
        if (t == Type.MONO) Readers.text(d, s);
        else if (t == Type.LI) {
            int[] l = lists.peek();
            d.blocks.add(new Block(t, (l != null && l[0] == 1 ? l[1] + ". " : "\u2022 ") + s, Math.max(0, lists.size() - 1), null));
        } else d.add(t, s);
    }
    private static int find(String s, String what, int from) {
        for (int i = from; (i = s.indexOf("</", i)) >= 0; i++) if (s.regionMatches(true, i, what, 0, what.length())) return i;
        return -1;
    }
    private static String attribute(String tag, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)\\s" + name + "\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|(\\S+))").matcher(tag);
        if (!m.find()) return null;
        return unescape(m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(4));
    }
    static String unescape(String s) {
        if (s.indexOf('&') < 0) return s;
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int e = c == '&' ? s.indexOf(';', i) : -1;
            if (e < 0 || e - i > 10) { o.append(c); continue; }
            String k = s.substring(i + 1, e), r = ENT.get(k);
            if (r == null && k.startsWith("#")) try {
                int v = k.startsWith("#x") || k.startsWith("#X") ? Integer.parseInt(k.substring(2), 16) : Integer.parseInt(k.substring(1));
                r = v == 160 ? " " : new String(Character.toChars(v));
            } catch (IllegalArgumentException ignored) {}
            if (r == null) { o.append(c); continue; }
            o.append(r); i = e;
        }
        return o.toString();
    }
}
