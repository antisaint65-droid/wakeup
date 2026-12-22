package com.antisaint65.pdfbatch;

import android.net.Uri;
import java.util.*;

/** The current batch. Lives as long as the app process, so the screen and the service share it. */
final class Batch {
    static final int WAITING = 0, WORKING = 1, COPIED = 2, CONVERTED = 3, FAILED = 4;
    static final class Item {
        final Uri uri; final String name;
        volatile int state = WAITING;
        volatile String note = "";
        Item(Uri u, String n) { uri = u; name = n; }
    }
    static final List<Item> items = Collections.synchronizedList(new ArrayList<>());
    /** Finished PDFs, one list per folder of the batch. */
    static final List<ArrayList<Uri>> sets = Collections.synchronizedList(new ArrayList<>());
    static volatile boolean running, cancel;
    static volatile int perSet = 50;
    static volatile String folder = "";

    static boolean add(Uri u, String name) {
        synchronized (items) {
            for (Item i : items) if (i.uri.equals(u)) return false;
            return items.add(new Item(u, name));
        }
    }
    static int count(int state) { int n = 0; synchronized (items) { for (Item i : items) if (i.state == state) n++; } return n; }
    private Batch() {}
}
