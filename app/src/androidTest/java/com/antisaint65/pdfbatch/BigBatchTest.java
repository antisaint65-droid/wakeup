package com.antisaint65.pdfbatch;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.*;

/** Runs a mixed batch of 1,000 files through the real app: half are PDFs, and it is stopped and continued once. */
public class BigBatchTest extends Instrumentation {
    private static final int N = 1000;
    @Override public void onCreate(Bundle b) { super.onCreate(b); start(); }
    @Override public void onStart() {
        Bundle r = new Bundle();
        String msg;
        try { msg = "PASS " + test(); } catch (Throwable t) { StringWriter w = new StringWriter(); t.printStackTrace(new PrintWriter(w)); msg = "FAIL " + w.toString().replace("\n", " <- "); }
        r.putString("result", msg);
        finish(Activity.RESULT_OK, r);
    }
    private static void need(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    private String test() throws Exception {
        Context app = getTargetContext();
        File dir = new File(app.getFilesDir(), "in"); dir.mkdirs();
        List<String> kinds = new ArrayList<>();
        for (String a : getContext().getAssets().list("")) if (a.contains(".") && !a.equals("real.pdf")) kinds.add(a);
        int bad = 0;
        for (int i = 0; i < N; i++) {
            String a = i % 2 == 0 ? "real.pdf" : kinds.get(i / 2 % kinds.size());
            if (a.equals("k.doc")) bad++;
            File f = new File(dir, i + "_" + a);
            try (InputStream in = getContext().getAssets().open(a); OutputStream o = new FileOutputStream(f)) { byte[] b = new byte[65536]; for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n); }
            Batch.add(Uri.fromFile(f), f.getName());
        }
        // One long table and one long text, to exercise page breaks.
        File csv = new File(dir, "long.csv"), txt = new File(dir, "long.txt");
        try (PrintWriter w = new PrintWriter(csv)) { w.println("No,Name,Note"); for (int i = 1; i <= 5000; i++) w.println(i + ",Person " + i + ",\"Some longer note for row " + i + ", with a comma\""); }
        try (PrintWriter w = new PrintWriter(txt)) { for (int i = 0; i < 40000; i++) w.print("word" + i + " "); }
        Batch.add(Uri.fromFile(csv), "long.csv"); Batch.add(Uri.fromFile(txt), "long.txt");
        int total = N + 2;
        need(Batch.items.size() == total, "added " + Batch.items.size());

        Activity act = startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Intent go = new Intent(app, ConvertService.class);
        long t0 = SystemClock.elapsedRealtime();
        runOnMainSync(() -> act.startForegroundService(go));
        while (Batch.count(Batch.CONVERTED) < 60) { SystemClock.sleep(50); need(SystemClock.elapsedRealtime() - t0 < 300000, "slow start " + Batch.problem); }
        shot("working.png");
        Batch.cancel = true;
        while (Batch.running) SystemClock.sleep(50);
        SystemClock.sleep(1500);
        int left = Batch.count(Batch.WAITING);
        need(left > 0 && left < total, "stop left " + left);
        String folder = Batch.folder;
        runOnMainSync(() -> act.startForegroundService(go));
        SystemClock.sleep(500);
        while (Batch.running) { SystemClock.sleep(100); need(SystemClock.elapsedRealtime() - t0 < 1200000, "too slow"); }
        long secs = (SystemClock.elapsedRealtime() - t0) / 1000;
        SystemClock.sleep(1200);
        shot("done.png");

        StringBuilder why = new StringBuilder();
        for (Batch.Item i : Batch.items) if (i.state == Batch.FAILED && !i.name.endsWith("k.doc") && why.length() < 600) why.append(i.name).append(": ").append(i.note).append("; ");
        need(why.length() == 0, why.toString());
        need(Batch.count(Batch.PDF) == N / 2, "pdfs skipped " + Batch.count(Batch.PDF));
        need(Batch.count(Batch.FAILED) == bad, "failed " + Batch.count(Batch.FAILED));
        need(folder.equals(Batch.folder), "continue changed folder");
        int out = 0, pages = 0, biggest = 0;
        for (List<Uri> s : Batch.sets) {
            need(s.size() <= 50, "set of " + s.size());
            for (Uri u : s) {
                out++;
                try (ParcelFileDescriptor p = app.getContentResolver().openFileDescriptor(u, "r"); PdfRenderer d = new PdfRenderer(p)) { need(d.getPageCount() > 0, "empty pdf"); pages += d.getPageCount(); biggest = Math.max(biggest, d.getPageCount()); }
            }
        }
        need(out == total - N / 2 - bad, "output count " + out);
        return total + " files, " + N / 2 + " PDFs skipped, " + out + " converted and opened, " + bad + " old .doc refused, " + Batch.sets.size() + " sets, " + pages + " pages, longest " + biggest + ", " + secs + "s incl. stop+continue";
    }
    private void shot(String name) throws IOException {
        SystemClock.sleep(700);
        Bitmap b = getUiAutomation().takeScreenshot();
        if (b == null) return;
        try (OutputStream o = new FileOutputStream(new File(getTargetContext().getFilesDir(), name))) { b.compress(Bitmap.CompressFormat.PNG, 90, o); }
    }
}
