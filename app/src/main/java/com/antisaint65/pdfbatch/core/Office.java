package com.antisaint65.pdfbatch.core;

import static com.antisaint65.pdfbatch.core.Readers.*;
import com.antisaint65.pdfbatch.core.Block.Type;
import java.io.IOException;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.zip.ZipFile;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

/** Word, Excel and PowerPoint (2007 and later). */
final class Office {
    private Office() {}

    static Map<String, String> rels(ZipFile z, String part) throws Exception {
        int s = part.lastIndexOf('/');
        Map<String, String> m = new LinkedHashMap<>();
        xml(z, part.substring(0, s + 1) + "_rels/" + part.substring(s + 1) + ".rels", new DefaultHandler() {
            @Override public void startElement(String u, String l, String q, Attributes a) {
                if (l.equals("Relationship") && !"External".equals(attr(a, "TargetMode"))) {
                    String p = resolve(part, attr(a, "Target"));
                    m.put(attr(a, "Id"), p);
                    String t = attr(a, "Type");
                    if (t != null) m.putIfAbsent("type:" + t.substring(t.lastIndexOf('/') + 1), p);
                }
            }
        });
        return m;
    }
    static String relId(Attributes a, String local) {
        for (int i = 0; i < a.getLength(); i++)
            if (local.equals(a.getLocalName(i)) && a.getURI(i).contains("relationships")) return a.getValue(i);
        return null;
    }

    // ---- Word and PowerPoint text share element names, so one handler reads both ----

    static class Body extends DefaultHandler {
        final Doc d; final Map<String, String> rels; final Numbering num;
        static class Para { StringBuilder s = new StringBuilder(); String style = "", numId; int lvl; }
        static class Table { List<String[]> rows = new ArrayList<>(); List<String> row; StringBuilder cell; }
        final Deque<Para> paras = new ArrayDeque<>();
        final Deque<Table> tables = new ArrayDeque<>();
        final List<String> images = new ArrayList<>();
        int skip; boolean inT, inPPr; String ph, prefix;

        Body(Doc d, Map<String, String> rels, Numbering num) { this.d = d; this.rels = rels; this.num = num; }

        @Override public void startElement(String u, String l, String q, Attributes a) {
            if (skip > 0 || l.equals("Fallback")) { skip++; return; }
            Para p = paras.peek();
            switch (l) {
                case "sp": ph = null; break;
                case "ph": ph = attr(a, "type"); break;
                case "footnote": case "endnote":
                    if (attr(a, "type") != null) skip++;
                    else prefix = (l.equals("endnote") ? "[end " : "[") + attr(a, "id") + "] ";
                    break;
                case "footnoteReference": if (p != null) p.s.append('[').append(attr(a, "id")).append(']'); break;
                case "endnoteReference": if (p != null) p.s.append("[end ").append(attr(a, "id")).append(']'); break;
                case "p": p = new Para(); if (prefix != null) { p.s.append(prefix); prefix = null; } paras.push(p); break;
                case "pPr": inPPr = true; if (p != null && attr(a, "lvl") != null) p.lvl = num(attr(a, "lvl")); break;
                case "pStyle": if (p != null) p.style = attr(a, "val"); break;
                case "numId": if (p != null) p.numId = attr(a, "val"); break;
                case "ilvl": if (p != null) p.lvl = num(attr(a, "val")); break;
                case "t": inT = true; break;
                case "tab": if (p != null && !inPPr) p.s.append("    "); break;
                case "br": case "cr": if (p != null) p.s.append('\n'); break;
                case "noBreakHyphen": if (p != null) p.s.append('-'); break;
                case "tbl": tables.push(new Table()); break;
                case "tr": if (!tables.isEmpty()) tables.peek().row = new ArrayList<>(); break;
                case "tc": if (!tables.isEmpty()) tables.peek().cell = new StringBuilder(); break;
                case "blip": { String r = relId(a, "embed"); if (r != null && rels.get(r) != null) images.add(rels.get(r)); break; }
                default:
            }
        }
        @Override public void characters(char[] c, int s, int n) {
            if (skip == 0 && inT && !paras.isEmpty()) paras.peek().s.append(c, s, n);
        }
        @Override public void endElement(String u, String l, String q) {
            if (skip > 0) { skip--; return; }
            switch (l) {
                case "t": inT = false; break;
                case "pPr": inPPr = false; break;
                case "p": if (!paras.isEmpty()) endPara(paras.pop()); break;
                case "tc": { Table t = tables.peek(); if (t != null && t.row != null && t.cell != null) { t.row.add(t.cell.toString().trim()); t.cell = null; } break; }
                case "tr": { Table t = tables.peek(); if (t != null && t.row != null) { addRow(t.rows, t.row); t.row = null; } break; }
                case "tbl": if (!tables.isEmpty()) endTable(tables.pop()); break;
                case "pic": if (tables.isEmpty() && paras.isEmpty()) flushImages(); break;
                default:
            }
        }
        private void endPara(Para p) {
            if (p.numId == null && num != null) { String[] sn = num.ofStyle(p.style); if (sn != null) { p.numId = sn[0]; p.lvl = num(sn[1]); } }
            String s = p.s.toString();
            boolean blank = s.trim().isEmpty();
            if (ph != null && (ph.equals("sldNum") || ph.equals("dt") || ph.equals("ftr") || ph.equals("hdr"))) return;
            String mark = blank || p.numId == null || num == null ? null : num.next(p.numId, p.lvl);
            Table t = tables.peek();
            if (t != null && t.cell != null) {
                if (!blank) t.cell.append(mark == null ? "" : mark + " ").append(s).append('\n');
                return;
            }
            if (!blank) {
                String st = p.style == null ? "" : p.style.toLowerCase(Locale.ROOT);
                boolean title = st.equals("title") || st.equals("heading1") || "title".equals(ph) || "ctrTitle".equals(ph);
                String full = mark == null ? s : mark + " " + s;
                if (title) d.add(Type.H1, full);
                else if (st.startsWith("heading") || st.equals("subtitle")) d.add(Type.H2, full);
                else if (mark != null) d.blocks.add(new Block(Type.LI, full, p.lvl, null));
                else d.blocks.add(new Block(Type.P, s, p.lvl, null));
            }
            if (tables.isEmpty() && paras.isEmpty()) flushImages();
        }
        private void endTable(Table t) {
            Table outer = tables.peek();
            if (outer != null && outer.cell != null) {
                for (String[] r : t.rows) outer.cell.append(String.join(" | ", r)).append('\n');
                return;
            }
            if (!t.rows.isEmpty()) d.blocks.add(Block.table(t.rows));
            if (paras.isEmpty()) flushImages();
        }
        void flushImages() { for (String i : images) d.blocks.add(Block.of(Type.IMAGE, i)); images.clear(); }
        @Override public void endDocument() { flushImages(); }
    }
    static int num(String s) { try { return Integer.parseInt(s); } catch (Exception e) { return 0; } }

    static class Numbering extends DefaultHandler {
        static class Lvl { String fmt = "bullet", text = ""; int start = 1; }
        final Map<String, Lvl[]> abs = new HashMap<>();
        final Map<String, String> nums = new HashMap<>();
        final Map<String, int[]> counts = new HashMap<>();
        String curAbs, curNum; Lvl cur;
        @Override public void startElement(String u, String l, String q, Attributes a) {
            String v = attr(a, "val");
            switch (l) {
                case "abstractNum": curAbs = attr(a, "abstractNumId"); abs.put(curAbs, new Lvl[9]); break;
                case "num": curNum = attr(a, "numId"); curAbs = null; cur = null; break;
                case "abstractNumId": if (curNum != null) nums.put(curNum, v); break;
                case "lvl": cur = new Lvl(); if (curAbs != null) { int i = Office.num(attr(a, "ilvl")); if (i < 9) abs.get(curAbs)[i] = cur; } break;
                case "start": if (cur != null) cur.start = Office.num(v); break;
                case "numFmt": if (cur != null) cur.fmt = v; break;
                case "lvlText": if (cur != null && v != null) cur.text = v; break;
                default:
            }
        }
        final Map<String, String[]> styles = new HashMap<>(); // id -> {numId, level, basedOn}
        String[] ofStyle(String id) {
            for (int i = 0; i < 10 && id != null; i++) {
                String[] s = styles.get(id);
                if (s == null) return null;
                if (s[0] != null) return s;
                id = s[2];
            }
            return null;
        }
        void readStyles(ZipFile z) throws Exception {
            xml(z, "word/styles.xml", new DefaultHandler() {
                String[] c;
                @Override public void startElement(String u, String l, String q, Attributes a) {
                    if (l.equals("style")) styles.put(attr(a, "styleId"), c = new String[3]);
                    else if (c == null) return;
                    else if (l.equals("numId")) c[0] = attr(a, "val");
                    else if (l.equals("ilvl")) c[1] = attr(a, "val");
                    else if (l.equals("basedOn")) c[2] = attr(a, "val");
                }
            });
        }
        String next(String numId, int lvl) {
            if ("0".equals(numId)) return null;
            Lvl[] ls = abs.get(nums.get(numId));
            if (ls == null || lvl > 8 || ls[lvl] == null) return "\u2022";
            Lvl l = ls[lvl];
            if (l.fmt.equals("none")) return null;
            if (l.fmt.equals("bullet")) return "\u2022";
            int[] c = counts.computeIfAbsent(numId, k -> { int[] x = new int[9]; Arrays.fill(x, Integer.MIN_VALUE); return x; });
            for (int i = 0; i <= lvl; i++)
                if (c[i] == Integer.MIN_VALUE) c[i] = (ls[i] == null ? 1 : ls[i].start) - (i == lvl ? 1 : 0);
            c[lvl]++;
            for (int i = lvl + 1; i < 9; i++) c[i] = Integer.MIN_VALUE;
            String out = l.text;
            for (int i = 0; i <= lvl; i++) out = out.replace("%" + (i + 1), format(c[i], ls[i] == null ? "decimal" : ls[i].fmt));
            return out;
        }
        static String format(int n, String f) {
            if (n < 1) return "" + n;
            switch (f) {
                case "lowerLetter": case "upperLetter": {
                    char[] x = new char[(n - 1) / 26 + 1];
                    Arrays.fill(x, (char) ((f.startsWith("l") ? 'a' : 'A') + (n - 1) % 26));
                    return new String(x);
                }
                case "lowerRoman": case "upperRoman": {
                    int[] v = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
                    String[] r = {"m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i"};
                    StringBuilder s = new StringBuilder();
                    for (int i = 0; i < 13; i++) while (n >= v[i]) { s.append(r[i]); n -= v[i]; }
                    return f.startsWith("l") ? s.toString() : s.toString().toUpperCase(Locale.ROOT);
                }
                default: return "" + n;
            }
        }
    }

    static void docx(Doc d) throws Exception {
        String main = "word/document.xml";
        Numbering n = new Numbering();
        xml(d.zip, "word/numbering.xml", n);
        n.readStyles(d.zip);
        xml(d.zip, main, new Body(d, rels(d.zip, main), n));
        for (String part : new String[]{"footnotes", "endnotes"}) {
            Doc notes = new Doc();
            String path = "word/" + part + ".xml";
            xml(d.zip, path, new Body(notes, rels(d.zip, path), n));
            if (notes.blocks.isEmpty()) continue;
            d.add(Type.H2, part.equals("footnotes") ? "Footnotes" : "Endnotes");
            d.blocks.addAll(notes.blocks);
        }
    }

    static void pptx(Doc d) throws Exception {
        String main = "ppt/presentation.xml";
        Map<String, String> r = rels(d.zip, main);
        List<String> slides = new ArrayList<>();
        xml(d.zip, main, new DefaultHandler() {
            @Override public void startElement(String u, String l, String q, Attributes a) {
                if (l.equals("sldId") && r.get(relId(a, "id")) != null) slides.add(r.get(relId(a, "id")));
            }
        });
        int i = 0;
        for (String s : slides) {
            if (i++ > 0) d.blocks.add(Block.of(Type.PAGE, ""));
            d.add(Type.H2, "Slide " + i);
            Map<String, String> sr = rels(d.zip, s);
            xml(d.zip, s, new Body(d, sr, null));
            String np = sr.get("type:notesSlide");
            if (np == null) continue;
            Doc notes = new Doc();
            xml(d.zip, np, new Body(notes, new HashMap<>(), null));
            if (notes.blocks.isEmpty()) continue;
            d.add(Type.H2, "Speaker notes");
            d.blocks.addAll(notes.blocks);
        }
    }

    // ---- Excel ----

    static void xlsx(Doc d) throws Exception {
        String main = "xl/workbook.xml";
        Map<String, String> r = rels(d.zip, main);
        List<String[]> sheets = new ArrayList<>();
        boolean[] d1904 = {false};
        xml(d.zip, main, new DefaultHandler() {
            @Override public void startElement(String u, String l, String q, Attributes a) {
                if (l.equals("sheet")) sheets.add(new String[]{attr(a, "name"), r.get(relId(a, "id"))});
                if (l.equals("workbookPr")) { String v = attr(a, "date1904"); d1904[0] = "1".equals(v) || "true".equals(v); }
            }
        });
        List<String> strings = new ArrayList<>();
        xml(d.zip, r.getOrDefault("type:sharedStrings", "xl/sharedStrings.xml"), new DefaultHandler() {
            final StringBuilder s = new StringBuilder(); boolean t; int ph;
            @Override public void startElement(String u, String l, String q, Attributes a) {
                if (l.equals("si")) s.setLength(0); else if (l.equals("rPh")) ph++; else if (l.equals("t")) t = true;
            }
            @Override public void characters(char[] c, int o, int n) { if (t && ph == 0) s.append(c, o, n); }
            @Override public void endElement(String u, String l, String q) {
                if (l.equals("si")) strings.add(s.toString()); else if (l.equals("rPh")) ph--; else if (l.equals("t")) t = false;
            }
        });
        Map<Integer, String> codes = new HashMap<>();
        List<String> styles = new ArrayList<>();
        xml(d.zip, r.getOrDefault("type:styles", "xl/styles.xml"), new DefaultHandler() {
            boolean xfs;
            @Override public void startElement(String u, String l, String q, Attributes a) {
                if (l.equals("numFmt")) codes.put(num(attr(a, "numFmtId")), attr(a, "formatCode"));
                if (l.equals("cellXfs")) xfs = true;
                if (l.equals("xf") && xfs) styles.add(style(num(attr(a, "numFmtId")), codes));
            }
            @Override public void endElement(String u, String l, String q) { if (l.equals("cellXfs")) xfs = false; }
        });
        boolean first = true;
        for (String[] sh : sheets) {
            if (sh[1] == null) continue;
            List<String[]> rows = new ArrayList<>();
            xml(d.zip, sh[1], new DefaultHandler() {
                List<String> row = new ArrayList<>(); String type; int col, st; boolean on; final StringBuilder v = new StringBuilder();
                @Override public void startElement(String u, String l, String q, Attributes a) {
                    switch (l) {
                        case "row": row = new ArrayList<>(); col = -1; break;
                        case "c": {
                            String ref = attr(a, "r");
                            col = ref == null ? col + 1 : column(ref);
                            type = attr(a, "t"); st = attr(a, "s") == null ? -1 : num(attr(a, "s")); v.setLength(0); break;
                        }
                        case "v": on = true; break;
                        case "t": on = "inlineStr".equals(type); break;
                        default:
                    }
                }
                @Override public void characters(char[] c, int o, int n) { if (on) v.append(c, o, n); }
                @Override public void endElement(String u, String l, String q) {
                    if (l.equals("v") || l.equals("t")) on = false;
                    else if (l.equals("c") && v.length() > 0) {
                        while (row.size() <= col) row.add("");
                        row.set(col, value(v.toString(), type, st < 0 || st >= styles.size() ? "" : styles.get(st)));
                    } else if (l.equals("row")) addRow(rows, row);
                }
                String value(String s, String t, String fmt) {
                    if ("s".equals(t)) { int i = num(s.trim()); return i < strings.size() ? strings.get(i) : ""; }
                    if ("b".equals(t)) return s.trim().equals("1") ? "TRUE" : "FALSE";
                    if (t != null && !t.equals("n")) return s;
                    return number(s, fmt, d1904[0]);
                }
            });
            if (rows.isEmpty()) continue;
            if (!first) d.blocks.add(Block.of(Type.PAGE, ""));
            first = false;
            d.add(Type.H1, sh[0]);
            d.blocks.add(Block.table(rows));
        }
    }
    static int column(String ref) {
        int c = 0;
        for (int i = 0; i < ref.length() && Character.isLetter(ref.charAt(i)); i++) c = c * 26 + Character.toUpperCase(ref.charAt(i)) - 64;
        return Math.max(0, c - 1);
    }
    /** "d" date, "t" time, "dt" both, "%" percent, "" plain. */
    static String style(int id, Map<Integer, String> codes) {
        if (codes.get(id) == null) {
            if ((id >= 14 && id <= 17)) return "d";
            if (id == 22) return "dt";
            if ((id >= 18 && id <= 21) || (id >= 45 && id <= 47)) return "t";
            return id == 9 || id == 10 ? "%" : "";
        }
        String c = codes.get(id).split(";")[0].replaceAll("\"[^\"]*\"|\\\\.|\\[[^\\]]*\\]|_.|\\*.", "").toLowerCase(Locale.ROOT);
        if (c.contains("%")) return "%";
        if (c.contains("general")) return "";
        boolean date = c.contains("y") || c.contains("d"), time = c.contains("h") || c.contains("s");
        if (!date && !time && c.contains("m")) date = true;
        return (date ? "d" : "") + (time ? "t" : "");
    }
    static String number(String s, String fmt, boolean d1904) {
        try {
            BigDecimal b = new BigDecimal(s.trim());
            if (fmt.equals("%")) return plain(b.movePointRight(2)) + "%";
            if (!fmt.isEmpty()) {
                double x = b.doubleValue();
                if (x < 0 || x > 2958466) return plain(b);
                long sec = Math.round(x * 86400);
                if (fmt.equals("t") && x >= 1) return sec / 3600 + ":" + two(sec / 60 % 60) + ":" + two(sec % 60);
                LocalDateTime t = LocalDate.of(1899, 12, 30).plusDays(d1904 ? 1462 : x < 60 ? 1 : 0).atStartOfDay().plusSeconds(sec);
                String day = t.toLocalDate().toString(), clock = two(t.getHour()) + ":" + two(t.getMinute()) + (t.getSecond() > 0 ? ":" + two(t.getSecond()) : "");
                return fmt.equals("t") ? clock : fmt.equals("d") ? day : day + " " + clock;
            }
            return plain(b);
        } catch (NumberFormatException e) { return s; }
    }
    private static String two(long n) { return n < 10 ? "0" + n : "" + n; }
    private static String plain(BigDecimal b) {
        b = b.round(new MathContext(15));
        return b.signum() == 0 ? "0" : b.stripTrailingZeros().toPlainString();
    }
}
