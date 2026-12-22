package com.antisaint65.pdfbatch;

import android.net.Uri;
import java.util.*;

/** The current batch. Lives as long as the app process, so the screen and the service share it. */
final class Batch {
    static final int WAITING = 0, WORKING = 1, PDF = 2, CONVERTED = 3, FAILED = 4, KEPT = 5;
    static final class Item {
        final Uri uri; final String name;
        volatile int state = WAITING;
        volatile String note = "";
        Item(Uri u, String n) { uri = u; name = n; }
    }
    static final List<Item> items = Collections.synchronizedList(new ArrayList<>());
    /** Finished PDFs, one list per folder of the batch. */
    static final List<ArrayList<Uri>> sets = Collections.synchronizedList(new ArrayList<>());
    private static final Set<Uri> known = new HashSet<>();
    static final Set<String> used = new HashSet<>(); // names taken in the output folder
    static volatile int written;
    static volatile boolean running, cancel, copyPdfs = true;
    static volatile String problem = "";
    static volatile int perSet = 0;
    static volatile String folder = "";

    static boolean add(Uri u, String name) {
        synchronized (items) {
            return known.add(u) && items.add(new Item(u, name));
        }
    }
    static void clear() { synchronized (items) { items.clear(); known.clear(); } forgetOutput(); }
    static void forgetOutput() { sets.clear(); used.clear(); written = 0; folder = ""; problem = ""; }
    static int count(int state) { int n = 0; synchronized (items) { for (Item i : items) if (i.state == state) n++; } return n; }
    private Batch() {}
}
