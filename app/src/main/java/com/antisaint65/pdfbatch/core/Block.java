package com.antisaint65.pdfbatch.core;

import java.util.List;

/** One piece of a document, in reading order. */
public class Block {
    public enum Type { H1, H2, P, LI, MONO, TABLE, IMAGE, PAGE }
    public final Type type;
    public final String text;        // text, or the zip entry name for IMAGE
    public final int indent;
    public final List<String[]> rows; // TABLE only

    public Block(Type t, String s, int indent, List<String[]> rows) {
        this.type = t; this.text = s; this.indent = indent; this.rows = rows;
    }
    public static Block of(Type t, String s) { return new Block(t, s, 0, null); }
    public static Block table(List<String[]> r) { return new Block(Type.TABLE, "", 0, r); }
}
