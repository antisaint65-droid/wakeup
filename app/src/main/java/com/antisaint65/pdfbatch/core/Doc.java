package com.antisaint65.pdfbatch.core;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** A parsed document. Images stay in the zip until the renderer asks for them. */
public class Doc implements Closeable {
    public final List<Block> blocks = new ArrayList<>();
    ZipFile zip;

    public byte[] image(String entry) throws IOException {
        ZipEntry e = zip == null ? null : zip.getEntry(entry);
        if (e == null) return null;
        try (InputStream in = zip.getInputStream(e)) { return Readers.readAll(in); }
    }
    void add(Block.Type t, String s) {
        if (s != null && !s.trim().isEmpty()) blocks.add(Block.of(t, s));
    }
    @Override public void close() throws IOException { if (zip != null) zip.close(); }
}
