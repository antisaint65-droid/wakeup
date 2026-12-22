package com.antisaint65.pdfbatch.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.*;

/** Works out what a file really is from its contents, not just its name. */
public enum Kind {
    PDF, IMAGE, DOCX, XLSX, PPTX, ODF, EPUB, RTF, HTML, CSV, MARKDOWN, TEXT;

    public static Kind detect(File f, String name) throws IOException {
        String n = name.toLowerCase(Locale.ROOT);
        String ext = n.substring(n.lastIndexOf('.') + 1);
        byte[] h = new byte[4096];
        int len = 0;
        try (InputStream in = new FileInputStream(f)) {
            int r;
            while (len < h.length && (r = in.read(h, len, h.length - len)) > 0) len += r;
        }
        if (len == 0) throw new IOException("The file is empty");
        String s = new String(h, 0, len, StandardCharsets.ISO_8859_1);
        int p = s.indexOf("%PDF-");
        if (p >= 0 && p < 1024) return PDF;
        if (s.startsWith("\u00FF\u00D8\u00FF") || s.startsWith("\u0089PNG") || s.startsWith("GIF8")
                || (s.startsWith("BM") && ext.equals("bmp"))
                || (s.startsWith("RIFF") && s.startsWith("WEBP", 8))) return IMAGE;
        if (s.startsWith("ftyp", 4)) {
            String b = s.substring(8, Math.min(12, s.length()));
            if (b.startsWith("he") || b.equals("mif1") || b.equals("msf1") || b.equals("avif")) return IMAGE;
            throw new IOException("Video and audio can't become a PDF");
        }
        if (s.startsWith("PK")) return zipKind(f);
        if (s.startsWith("\u00D0\u00CF\u0011\u00E0")) {
            if (ext.equals("docx") || ext.equals("xlsx") || ext.equals("pptx"))
                throw new IOException("Password-protected Office file. Remove the password first");
            throw new IOException("Old Office format (." + ext + "). Save it as ." + ext + "x or PDF first");
        }
        if (s.startsWith("{\\rtf")) return RTF;
        if (ext.equals("svg") || ext.equals("tif") || ext.equals("tiff"))
            throw new IOException("." + ext + " images aren't supported");
        boolean utf16 = s.startsWith("\u00FF\u00FE") || s.startsWith("\u00FE\u00FF");
        if (!utf16 && s.indexOf('\0') >= 0) throw new IOException("Not a document type this app can read");
        String low = s.toLowerCase(Locale.ROOT);
        if (ext.equals("html") || ext.equals("htm") || ext.equals("xhtml")
                || low.trim().startsWith("<!doctype html") || low.trim().startsWith("<html")) return HTML;
        if (ext.equals("csv") || ext.equals("tsv")) return CSV;
        if (ext.equals("md") || ext.equals("markdown")) return MARKDOWN;
        return TEXT;
    }

    private static Kind zipKind(File f) throws IOException {
        try (ZipFile z = new ZipFile(f)) {
            if (z.getEntry("word/document.xml") != null) return DOCX;
            if (z.getEntry("xl/workbook.xml") != null) return XLSX;
            if (z.getEntry("ppt/presentation.xml") != null) return PPTX;
            if (z.getEntry("META-INF/container.xml") != null && z.getEntry("content.xml") == null) return EPUB;
            if (z.getEntry("content.xml") != null) return ODF;
        } catch (ZipException e) {
            throw new IOException("The file is damaged");
        }
        throw new IOException("Zip archive. Unzip it first, then add the files");
    }
}
