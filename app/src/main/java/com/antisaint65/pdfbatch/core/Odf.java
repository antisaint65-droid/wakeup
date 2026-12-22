package com.antisaint65.pdfbatch.core;

import static com.antisaint65.pdfbatch.core.Readers.*;
import com.antisaint65.pdfbatch.core.Block.Type;
import java.util.*;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

/** OpenDocument text, spreadsheets and presentations. */
final class Odf {
    private Odf() {}
    static void read(Doc d) throws Exception {
        xml(d.zip, "content.xml", new DefaultHandler() {
            final Deque<StringBuilder> ps = new ArrayDeque<>();
            final List<String> images = new ArrayList<>();
            List<String[]> rows; List<String> row; StringBuilder cell;
            int skip, list, tableDepth, repCol, repRow, page;
            @Override public void startElement(String u, String l, String q, Attributes a) {
                if (skip > 0 || l.equals("tracked-changes") || l.equals("annotation")) { skip++; return; }
                StringBuilder p = ps.peek();
                switch (l) {
                    case "page": if (page++ > 0) d.blocks.add(Block.of(Type.PAGE, "")); d.add(Type.H2, "Slide " + page); break;
                    case "notes": d.add(Type.H2, "Speaker notes"); break;
                    case "h": case "p": ps.push(new StringBuilder()); break;
                    case "list": list++; break;
                    case "s": if (p != null) for (int i = Math.max(1, Office.num(attr(a, "c"))); i > 0; i--) p.append(' '); break;
                    case "tab": if (p != null) p.append("    "); break;
                    case "line-break": if (p != null) p.append('\n'); break;
                    case "table": if (tableDepth++ == 0) { rows = new ArrayList<>(); name = attr(a, "name"); } break;
                    case "table-row": if (tableDepth == 1) { row = new ArrayList<>(); repRow = rep(a, "number-rows-repeated"); } break;
                    case "table-cell": case "covered-table-cell":
                        if (tableDepth == 1) { cell = new StringBuilder(); repCol = rep(a, "number-columns-repeated"); } break;
                    case "image": { String h = attr(a, "href"); if (h != null && d.zip.getEntry(h) != null) images.add(h); break; }
                    default:
                }
            }
            String name;
            int rep(Attributes a, String n) { return Math.max(1, Office.num(attr(a, n))); }
            @Override public void characters(char[] c, int s, int n) { if (skip == 0 && !ps.isEmpty()) ps.peek().append(c, s, n); }
            @Override public void endElement(String u, String l, String q) {
                if (skip > 0) { skip--; return; }
                switch (l) {
                    case "h": case "p": {
                        String s = ps.pop().toString();
                        if (s.equals("<number>")) break;
                        if (cell != null) { if (!s.trim().isEmpty()) cell.append(s).append('\n'); break; }
                        if (l.equals("h")) d.add(Type.H2, s);
                        else if (list > 0 && !s.trim().isEmpty()) d.blocks.add(new Block(Type.LI, "\u2022 " + s, list - 1, null));
                        else d.add(Type.P, s);
                        if (ps.isEmpty()) flush();
                        break;
                    }
                    case "list": list--; break;
                    case "table-cell": case "covered-table-cell":
                        if (tableDepth == 1 && cell != null) {
                            String s = cell.toString().trim(); cell = null;
                            for (int i = 0; i < Math.min(repCol, s.isEmpty() ? 200 : 1000); i++) row.add(s);
                        }
                        break;
                    case "table-row": if (tableDepth == 1) for (int i = 0; i < Math.min(repRow, 1000); i++) addRow(rows, row); break;
                    case "table":
                        if (--tableDepth == 0) {
                            if (sheet && !rows.isEmpty()) d.add(Type.H1, name);
                            if (!rows.isEmpty()) d.blocks.add(Block.table(rows));
                            flush();
                        }
                        break;
                    case "page": flush(); break;
                    default:
                }
            }
            final boolean sheet = mime().contains("spreadsheet");
            String mime() { try { return new String(d.image("mimetype")); } catch (Exception e) { return ""; } }
            void flush() { for (String i : images) d.blocks.add(Block.of(Type.IMAGE, i)); images.clear(); }
            @Override public void endDocument() { flush(); }
        });
    }
}
