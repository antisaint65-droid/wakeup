package com.antisaint65.pdfbatch.core;

import com.antisaint65.pdfbatch.core.Block.Type;
import java.util.*;

public final class Tables {
    private Tables() {}
    public static final int MAX_GRID = 7;
    public static int columns(List<String[]> rows) { int n = 0; for (String[] r : rows) n = Math.max(n, r.length); return n; }

    /** A table too wide for a page becomes one labelled record per row, so no value loses its heading. */
    public static List<Block> records(List<String[]> rows) {
        List<Block> out = new ArrayList<>();
        int cols = columns(rows), h = 0;
        for (int i = 0; i < Math.min(10, rows.size()); i++) {
            int full = 0;
            for (String c : rows.get(i)) if (!c.isEmpty()) full++;
            if (full * 2 >= cols) { h = i; break; }
        }
        for (int i = 0; i < h; i++) out.add(Block.of(Type.P, String.join("  ", rows.get(i)).trim()));
        String[] head = rows.get(h);
        for (int i = h + 1; i < rows.size(); i++) {
            StringBuilder s = new StringBuilder("Row " + (i - h));
            String[] r = rows.get(i);
            for (int c = 0; c < r.length; c++) if (!r[c].isEmpty())
                s.append('\n').append(c < head.length && !head[c].isEmpty() ? head[c].replace('\n', ' ') : "Column " + letter(c)).append(": ").append(r[c]);
            out.add(Block.of(Type.P, s.toString()));
        }
        if (h + 1 >= rows.size()) out.add(Block.of(Type.P, String.join(", ", head)));
        return out;
    }
    static String letter(int c) { String s = ""; for (c++; c > 0; c = (c - 1) / 26) s = (char) ('A' + (c - 1) % 26) + s; return s; }
}
