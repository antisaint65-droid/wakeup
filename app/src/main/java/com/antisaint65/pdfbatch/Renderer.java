package com.antisaint65.pdfbatch;

import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.text.*;
import com.antisaint65.pdfbatch.core.*;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Lays a Doc out on Letter pages with real, selectable text. */
final class Renderer {
    private static final int W = 612, H = 792, M = 54, PART = 400; // points; pages per output file
    private final File dir;
    private final BooleanSupplier stop;
    private final List<File> out = new ArrayList<>();
    private final TextPaint h1 = paint(20, true), h2 = paint(14, true), body = paint(11, false),
            mono = paint(10, false), cell = paint(9, false), cellBold = paint(9, true);
    private final Paint line = new Paint();
    private PdfDocument pdf;
    private PdfDocument.Page page;
    private int pages;
    private float y;

    Renderer(File dir, BooleanSupplier stop) {
        this.dir = dir; this.stop = stop;
        mono.setTypeface(Typeface.MONOSPACE);
        line.setColor(0xFFBBBBBB); line.setStrokeWidth(0.5f); line.setStyle(Paint.Style.STROKE);
    }
    private static TextPaint paint(float size, boolean bold) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(size); p.setColor(Color.BLACK);
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return p;
    }

    List<File> render(Doc d) throws IOException {
        try {
            for (Block b : d.blocks) block(d, b);
            finishFile();
            return out;
        } finally {
            if (pdf != null) { if (page != null) pdf.finishPage(page); page = null; pdf.close(); pdf = null; }
        }
    }

    private void block(Doc d, Block b) throws IOException {
        if (stop.getAsBoolean()) throw new IOException("Stopped");
        switch (b.type) {
            case H1: if (y > H - M - 60) newPage(); text(b.text, h1, 0, 10); break;
            case H2: if (y > H - M - 50) newPage(); text(b.text, h2, 0, 7); break;
            case P: text(b.text, body, b.indent * 16, 7); break;
            case LI: text(b.text, body, 12 + b.indent * 16, 4); break;
            case MONO: text(b.text, mono, 0, 0); break;
            case PAGE: if (page != null && y > M) newPage(); break;
            case IMAGE: image(d.image(b.text)); break;
            case TABLE:
                if (Tables.columns(b.rows) > Tables.MAX_GRID) for (Block r : Tables.records(b.rows)) block(d, r);
                else table(b.rows);
                break;
        }
    }

    private void newPage() throws IOException {
        if (page != null) { pdf.finishPage(page); page = null; }
        if (pages >= PART) finishFile();
        if (pdf == null) { pdf = new PdfDocument(); pages = 0; }
        page = pdf.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pages).create());
        y = M;
    }
    private void finishFile() throws IOException {
        if (pdf == null) return;
        if (page != null) { pdf.finishPage(page); page = null; }
        File f = new File(dir, "out" + out.size() + ".pdf");
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(f))) { pdf.writeTo(o); }
        pdf.close(); pdf = null; pages = 0;
        out.add(f);
    }

    private static StaticLayout layout(CharSequence s, TextPaint p, int w) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), p, Math.max(10, w)).setIncludePad(false).setLineSpacing(0, 1.12f).build();
    }

    private void text(String s, TextPaint p, int indent, float after) throws IOException {
        if (page == null) newPage();
        // Huge paragraphs are laid out in pieces to keep memory flat.
        for (int i = 0; i < s.length(); ) {
            int e = Math.min(s.length(), i + 6000);
            if (e < s.length()) { int sp = s.lastIndexOf(' ', e); if (sp > i) e = sp + 1; else if (Character.isLowSurrogate(s.charAt(e))) e--; }
            piece(s.substring(i, e), p, indent);
            i = e;
        }
        y += after;
    }
    private void piece(String s, TextPaint p, int indent) throws IOException {
        int w = W - 2 * M - indent;
        StaticLayout l = layout(s, p, w);
        for (int a = 0; a < l.getLineCount(); ) {
            int b = a, top = l.getLineTop(a);
            while (b < l.getLineCount() && y + l.getLineBottom(b) - top <= H - M) b++;
            if (b == a) {
                if (y > M) { newPage(); continue; }
                b++;
            }
            // Only this page's lines are drawn, so no hidden duplicate text ends up in the PDF.
            StaticLayout part = a == 0 && b == l.getLineCount() ? l : layout(s.substring(l.getLineStart(a), l.getLineEnd(b - 1)), p, w);
            draw(part, M + indent, y);
            y += l.getLineBottom(b - 1) - top;
            a = b;
            if (a < l.getLineCount()) newPage();
        }
    }
    private void draw(StaticLayout l, float x, float top) {
        Canvas c = page.getCanvas();
        c.save(); c.translate(x, top); l.draw(c); c.restore();
    }

    private void image(byte[] data) throws IOException {
        if (data == null) return;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth <= 0) { text("[Picture in a format this app can't draw]", body, 0, 7); return; }
        if (o.outWidth < 24 && o.outHeight < 24) return; // bullets and spacers
        o.inJustDecodeBounds = false;
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 1800) o.inSampleSize *= 2;
        Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (bm == null) return;
        float k = Math.min(1f, Math.min((W - 2f * M) / bm.getWidth(), (H - 2f * M) / bm.getHeight()));
        float w = bm.getWidth() * k, h = bm.getHeight() * k;
        if (page == null || y + h > H - M) newPage();
        page.getCanvas().drawBitmap(bm, null, new RectF(M, y, M + w, y + h), new Paint(Paint.FILTER_BITMAP_FLAG));
        y += h + 8;
        bm.recycle();
    }

    private void table(List<String[]> rows) throws IOException {
        int n = Tables.columns(rows);
        float[] want = new float[n];
        float sum = 0;
        for (int c = 0; c < n; c++) {
            int max = 4;
            for (int r = 0; r < Math.min(200, rows.size()); r++) if (c < rows.get(r).length) max = Math.max(max, Math.min(45, rows.get(r)[c].length()));
            sum += want[c] = max + 3;
        }
        for (int c = 0; c < n; c++) want[c] = want[c] / sum * (W - 2 * M);
        if (page == null) newPage();
        for (int r = 0; r < rows.size(); r++) {
            if (stop.getAsBoolean()) throw new IOException("Stopped");
            StaticLayout[] ls = cells(rows.get(r), want, r == 0);
            float h = height(ls);
            if (h > H - 2 * M - 40) { // taller than a page: let it flow as text
                text(String.join("\n", rows.get(r)), body, 0, 7);
                continue;
            }
            if (y + h > H - M) {
                newPage();
                if (r > 0 && rows.size() > 2) {
                    StaticLayout[] hd = cells(rows.get(0), want, true);
                    if (height(hd) < 80 && height(hd) + h < H - 2 * M) row(hd, want, height(hd));
                }
            }
            row(ls, want, h);
        }
        y += 10;
    }
    private StaticLayout[] cells(String[] r, float[] w, boolean head) {
        StaticLayout[] ls = new StaticLayout[r.length];
        for (int c = 0; c < r.length; c++) ls[c] = layout(r[c], head ? cellBold : cell, (int) w[c] - 6);
        return ls;
    }
    private static float height(StaticLayout[] ls) { float h = 10; for (StaticLayout l : ls) h = Math.max(h, l.getHeight()); return h + 6; }
    private void row(StaticLayout[] ls, float[] w, float h) {
        float x = M;
        for (int c = 0; c < w.length; c++) {
            page.getCanvas().drawRect(x, y, x + w[c], y + h, line);
            if (c < ls.length) draw(ls[c], x + 3, y + 3);
            x += w[c];
        }
        y += h;
    }
}
