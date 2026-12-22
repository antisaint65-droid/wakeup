package com.antisaint65.pdfbatch.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Wraps one JPEG in a one-page PDF without re-compressing it. */
public final class JpegPdf {
    private JpegPdf() {}
    public static void write(File out, byte[] jpg, int w, int h) throws IOException {
        int pw = w > h ? 792 : 612, ph = w > h ? 612 : 792, m = 18;
        double k = Math.min((pw - 2.0 * m) / w, (ph - 2.0 * m) / h);
        String draw = String.format(Locale.ROOT, "q %.2f 0 0 %.2f %.2f %.2f cm /I Do Q", w * k, h * k, (pw - w * k) / 2, (ph - h * k) / 2);
        ByteArrayOutputStream o = new ByteArrayOutputStream(jpg.length + 2048);
        List<Integer> at = new ArrayList<>();
        put(o, "%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n");
        obj(o, at, "<</Type/Catalog/Pages 2 0 R>>");
        obj(o, at, "<</Type/Pages/Kids[3 0 R]/Count 1>>");
        obj(o, at, "<</Type/Page/Parent 2 0 R/MediaBox[0 0 " + pw + " " + ph + "]/Resources<</XObject<</I 4 0 R>>>>/Contents 5 0 R>>");
        at.add(o.size());
        put(o, "4 0 obj\n<</Type/XObject/Subtype/Image/Width " + w + "/Height " + h + "/ColorSpace/DeviceRGB/BitsPerComponent 8/Filter/DCTDecode/Length " + jpg.length + ">>\nstream\n");
        o.write(jpg);
        put(o, "\nendstream\nendobj\n");
        obj(o, at, "<</Length " + draw.length() + ">>\nstream\n" + draw + "\nendstream");
        int x = o.size();
        StringBuilder t = new StringBuilder("xref\n0 6\n0000000000 65535 f \n");
        for (int a : at) t.append(String.format(Locale.ROOT, "%010d 00000 n \n", a));
        put(o, t + "trailer\n<</Size 6/Root 1 0 R>>\nstartxref\n" + x + "\n%%EOF\n");
        try (OutputStream f = new FileOutputStream(out)) { o.writeTo(f); }
    }
    private static void obj(ByteArrayOutputStream o, List<Integer> at, String s) throws IOException {
        at.add(o.size()); put(o, at.size() + " 0 obj\n" + s + "\nendobj\n");
    }
    private static void put(ByteArrayOutputStream o, String s) throws IOException { o.write(s.getBytes(StandardCharsets.ISO_8859_1)); }
}
