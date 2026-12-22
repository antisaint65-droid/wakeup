package com.antisaint65.pdfbatch.core;

import com.antisaint65.pdfbatch.core.Block.Type;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Turns each supported format into a Doc. No Android classes, so it runs on any JVM. */
public final class Readers {
    private Readers() {}

    public static Doc read(File f, Kind k) throws Exception {
        Doc d = new Doc();
        try {
            switch (k) {
                case DOCX: d.zip = new ZipFile(f); Office.docx(d); break;
                case XLSX: d.zip = new ZipFile(f); Office.xlsx(d); break;
                case PPTX: d.zip = new ZipFile(f); Office.pptx(d); break;
                case ODF:  d.zip = new ZipFile(f); Odf.read(d); break;
                case EPUB: d.zip = new ZipFile(f); epub(d); break;
                case RTF:  text(d, Rtf.toText(new String(bytes(f), StandardCharsets.ISO_8859_1))); break;
                case HTML: Html.read(d, decode(bytes(f)), null); break;
                case CSV:  d.blocks.add(Block.table(csv(decode(bytes(f))))); break;
                case MARKDOWN: markdown(d, decode(bytes(f))); break;
                default: text(d, decode(bytes(f)));
            }
        } catch (Exception | Error e) { d.close(); throw e; }
        if (d.blocks.isEmpty()) { d.close(); throw new IOException("No readable content found"); }
        return d;
    }

    static byte[] bytes(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) { return readAll(in); }
    }
    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[65536];
        for (int r; (r = in.read(b)) > 0; ) o.write(b, 0, r);
        return o.toByteArray();
    }

    /** UTF-8 if it is valid UTF-8, UTF-16 if marked, otherwise Windows-1252. */
    static String decode(byte[] b) {
        if (b.length > 1 && ((b[0] == -1 && b[1] == -2) || (b[0] == -2 && b[1] == -1)))
            return new String(b, StandardCharsets.UTF_16);
        int off = b.length > 2 && b[0] == (byte) 0xEF && b[1] == (byte) 0xBB && b[2] == (byte) 0xBF ? 3 : 0;
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b, off, b.length - off)).toString();
        } catch (CharacterCodingException e) {
            return new String(b, Charset.forName("windows-1252"));
        }
    }

    static void text(Doc d, String s) {
        // Blank lines are kept so the file keeps its spacing.
        boolean any = false;
        for (String line : s.split("\r\n|\r|\n", -1)) {
            if (line.trim().isEmpty()) { if (any) d.blocks.add(Block.of(Type.MONO, " ")); }
            else { any = true; d.blocks.add(Block.of(Type.MONO, line.replace("\t", "    ").replace("\f", ""))); }
        }
    }

    static void markdown(Doc d, String s) {
        StringBuilder p = new StringBuilder();
        boolean code = false;
        for (String line : s.split("\r\n|\r|\n", -1)) {
            String t = line.trim();
            if (t.startsWith("```")) { flush(d, p); code = !code; continue; }
            if (code) { d.blocks.add(Block.of(Type.MONO, line.isEmpty() ? " " : line)); continue; }
            int h = 0;
            while (h < t.length() && t.charAt(h) == '#') h++;
            if (t.isEmpty()) flush(d, p);
            else if (h > 0 && h < 7 && h < t.length() && t.charAt(h) == ' ') {
                flush(d, p); d.add(h == 1 ? Type.H1 : Type.H2, inline(t.substring(h).trim()));
            } else if (t.matches("[-*+] .*")) {
                flush(d, p); d.blocks.add(new Block(Type.LI, "\u2022 " + inline(t.substring(2)), lead(line), null));
            } else if (t.matches("\\d+[.)] .*")) {
                flush(d, p); d.blocks.add(new Block(Type.LI, inline(t), lead(line), null));
            } else if (t.startsWith("|")) {
                flush(d, p); if (!t.matches("[|:\\- ]+")) d.add(Type.P, inline(t));
            } else p.append(p.length() > 0 ? " " : "").append(t);
        }
        flush(d, p);
    }
    private static int lead(String l) { int i = 0; while (i < l.length() && l.charAt(i) == ' ') i++; return Math.min(6, i / 2); }
    private static void flush(Doc d, StringBuilder p) { d.add(Type.P, inline(p.toString())); p.setLength(0); }
    private static String inline(String s) { return s.replace("**", "").replace("`", ""); }

    static List<String[]> csv(String s) {
        int nl = s.indexOf('\n');
        String first = nl < 0 ? s : s.substring(0, nl);
        char sep = ',';
        long best = 0;
        for (char c : new char[]{',', ';', '\t', '|'}) {
            long n = first.chars().filter(x -> x == c).count();
            if (n > best) { best = n; sep = c; }
        }
        List<String[]> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder c = new StringBuilder();
        boolean q = false;
        for (int i = 0; i <= s.length(); i++) {
            char ch = i < s.length() ? s.charAt(i) : '\n';
            if (q && i < s.length()) {
                if (ch != '"') c.append(ch);
                else if (i + 1 < s.length() && s.charAt(i + 1) == '"') { c.append('"'); i++; }
                else q = false;
            } else if (ch == '"' && c.length() == 0) q = true;
            else if (ch == sep) { row.add(c.toString()); c.setLength(0); }
            else if (ch == '\n') {
                row.add(c.toString()); c.setLength(0);
                addRow(rows, row); row = new ArrayList<>();
            } else if (ch != '\r') c.append(ch);
        }
        return rows;
    }

    /** Adds a row without its empty tail; skips rows that are blank. */
    static void addRow(List<String[]> rows, List<String> row) {
        int n = row.size();
        while (n > 0 && (row.get(n - 1) == null || row.get(n - 1).trim().isEmpty())) n--;
        if (n == 0) return;
        String[] a = new String[n];
        for (int i = 0; i < n; i++) a[i] = row.get(i) == null ? "" : row.get(i).trim();
        rows.add(a);
    }

    private static void epub(Doc d) throws Exception {
        String[] opf = {null};
        xml(d.zip, "META-INF/container.xml", new DefaultHandler() {
            @Override public void startElement(String u, String l, String q, Attributes a) {
                if (l.equals("rootfile") && opf[0] == null) opf[0] = attr(a, "full-path");
            }
        });
        if (opf[0] == null) throw new IOException("The e-book is damaged");
        Map<String, String> items = new HashMap<>();
        List<String> spine = new ArrayList<>();
        xml(d.zip, opf[0], new DefaultHandler() {
            @Override public void startElement(String u, String l, String q, Attributes a) {
                if (l.equals("item")) items.put(attr(a, "id"), attr(a, "href"));
                if (l.equals("itemref")) spine.add(attr(a, "idref"));
            }
        });
        for (String id : spine) {
            String href = items.get(id);
            if (href == null) continue;
            String path = resolve(opf[0], href);
            ZipEntry e = d.zip.getEntry(path);
            if (e == null) continue;
            if (!d.blocks.isEmpty()) d.blocks.add(Block.of(Type.PAGE, ""));
            try (InputStream in = d.zip.getInputStream(e)) { Html.read(d, decode(readAll(in)), path); }
        }
        if (d.blocks.stream().allMatch(b -> b.type == Type.PAGE)) d.blocks.clear();
    }

    /** Resolves a relative path found inside the zip part `base`. */
    static String resolve(String base, String rel) {
        int cut = rel.indexOf('#');
        if (cut >= 0) rel = rel.substring(0, cut);
        if (rel.contains("%")) try { rel = java.net.URLDecoder.decode(rel.replace("+", "%2B"), "UTF-8"); } catch (Exception ignored) {}
        if (rel.startsWith("/")) return rel.substring(1);
        Deque<String> parts = new ArrayDeque<>();
        int s = base.lastIndexOf('/');
        for (String x : ((s < 0 ? "" : base.substring(0, s + 1)) + rel).split("/")) {
            if (x.equals("..")) parts.pollLast();
            else if (!x.isEmpty() && !x.equals(".")) parts.addLast(x);
        }
        return String.join("/", parts);
    }

    static boolean xml(ZipFile z, String entry, DefaultHandler h) throws Exception {
        ZipEntry e = z.getEntry(entry);
        if (e == null) return false;
        SAXParserFactory f = SAXParserFactory.newInstance();
        f.setNamespaceAware(true);
        XMLReader r = f.newSAXParser().getXMLReader();
        r.setContentHandler(h);
        r.setErrorHandler(new DefaultHandler());
        r.setEntityResolver((p, s) -> new InputSource(new StringReader(""))); // never load anything external
        try (InputStream in = z.getInputStream(e)) { r.parse(new InputSource(in)); }
        return true;
    }
    static String attr(Attributes a, String local) {
        for (int i = 0; i < a.getLength(); i++) if (local.equals(a.getLocalName(i))) return a.getValue(i);
        return null;
    }
}
