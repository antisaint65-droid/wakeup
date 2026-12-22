package com.antisaint65.pdfbatch;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import com.antisaint65.pdfbatch.core.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Converts the batch in the background, so it keeps going with the screen off. */
public class ConvertService extends Service {
    private static final String CH = "convert";
    /** Can't become a PDF here, but NotebookLM takes them directly (Google's list, Dec 2026): audio, and a few picture types. */
    private static final Set<String> AS_IS = new HashSet<>(Arrays.asList(("mp3 wav m4a aac ogg opus wma aif aiff aifc amr au avi mp4 mpeg 3gp 3g2 mid ra ram snd cda "
            + "tif tiff jp2 ico").split(" ")));

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CH, "Converting", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, note(0, 1), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        if (Batch.running) return START_NOT_STICKY;
        Batch.running = true; Batch.cancel = false; Batch.problem = "";
        PowerManager.WakeLock wl = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pdfbatch:convert");
        wl.acquire(6 * 3600 * 1000L);
        new Thread(() -> {
            try { run(); } finally {
                Batch.running = false;
                if (wl.isHeld()) wl.release();
                new Handler(Looper.getMainLooper()).post(() -> { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); });
            }
        }, "convert").start();
        return START_NOT_STICKY;
    }

    private Notification note(int done, int total) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_note).setContentTitle("Making PDFs")
                .setContentText(done + " of " + total).setProgress(total, done, false).setOngoing(true).setContentIntent(open).build();
    }

    private void run() {
        if (Batch.folder.isEmpty()) Batch.folder = "Documents/PDF Batches/" + new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(new Date());
        List<Batch.Item> todo = new ArrayList<>(Batch.items);
        File tmp = new File(getCacheDir(), "work");
        int done = 0;
        long shown = 0;
        for (Batch.Item it : todo) {
            if (Batch.cancel) break;
            done++;
            if (it.state != Batch.WAITING) continue; // done before Stop was pressed
            if (getCacheDir().getUsableSpace() < 150L << 20) { Batch.problem = "Stopped: phone storage is almost full. Free some space, then continue."; break; }
            it.state = Batch.WORKING;
            try { one(it, tmp); }
            catch (OutOfMemoryError e) { fail(it, "Too big for the phone's memory"); }
            catch (Throwable e) {
                if (Batch.cancel) it.state = Batch.WAITING;
                else fail(it, e instanceof IOException && e.getMessage() != null ? e.getMessage()
                        : e instanceof SecurityException ? "No permission to open it. Add it again" : "Couldn't read this file; it may be damaged");
            }
            wipe(tmp);
            if (SystemClock.elapsedRealtime() - shown > 700) {
                shown = SystemClock.elapsedRealtime();
                getSystemService(NotificationManager.class).notify(1, note(done, todo.size()));
            }
        }
    }
    private static void fail(Batch.Item it, String why) { it.note = why; it.state = Batch.FAILED; }
    private static void wipe(File d) { File[] fs = d.listFiles(); if (fs != null) for (File f : fs) f.delete(); }

    private void one(Batch.Item it, File tmp) throws Exception {
        if (!tmp.isDirectory() && !tmp.mkdirs()) throw new IOException("Phone storage is full");
        wipe(tmp);
        String ext = it.name.substring(it.name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        boolean asIs = AS_IS.contains(ext);
        if ((asIs || !Batch.copyPdfs) && isPdf(it.uri)) {
            asIs = false;
            if (!Batch.copyPdfs) { it.note = "Already a PDF, skipped"; it.state = Batch.PDF; return; }
        }
        File in = new File(tmp, "in");
        try (InputStream s = open(it.uri); OutputStream o = new FileOutputStream(in)) { copy(s, o); }
        if (asIs) {
            if (in.length() == 0) throw new IOException("The file is empty");
            if (in.length() > 200L << 20) throw new IOException("Over 200 MB, too big for NotebookLM");
            save(in, it.name.replaceFirst("\\.[^.]*$", ""), ext);
            it.note = "Not a PDF, but NotebookLM can use it. Copied as it is";
            it.state = Batch.KEPT;
            return;
        }
        Kind k = Kind.detect(in, it.name);
        List<File> out;
        if (k == Kind.PDF) { check(in); out = Collections.singletonList(in); }
        else if (k == Kind.IMAGE) out = Collections.singletonList(photo(in, new File(tmp, "out.pdf")));
        else try (Doc d = Readers.read(in, k)) { out = new Renderer(tmp, () -> Batch.cancel).render(d); }
        String base = k == Kind.PDF || it.name.lastIndexOf('.') > 0 ? it.name.replaceFirst("\\.[^.]*$", "") : it.name;
        for (int i = 0; i < out.size(); i++) save(out.get(i), base + (out.size() > 1 ? " part " + (i + 1) : ""), "pdf");
        it.note = (k == Kind.PDF ? "Already a PDF, copied" : "Converted") + (out.size() > 1 ? " in " + out.size() + " parts" : "")
                + (out.get(0).length() > 200L << 20 ? ". Over 200 MB, may be too big for NotebookLM" : "");
        it.state = k == Kind.PDF ? Batch.PDF : Batch.CONVERTED;
    }

    /** Reads only the first bytes, so PDFs of any size are skipped at once. */
    private boolean isPdf(Uri u) throws IOException {
        byte[] b = new byte[1024];
        int n = 0;
        try (InputStream s = open(u)) { for (int r; n < b.length && (r = s.read(b, n, b.length - n)) > 0; ) n += r; }
        return new String(b, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1).contains("%PDF-");
    }

    private InputStream open(Uri u) throws IOException {
        ContentResolver r = getContentResolver();
        String[] t = null;
        try { t = r.getStreamTypes(u, "application/pdf"); } catch (RuntimeException ignored) {}
        InputStream s = null;
        try { s = r.openInputStream(u); }
        catch (FileNotFoundException e) { if (t == null) throw new IOException("File not found, or it needs internet to open"); }
        if (s == null && t != null) { // e.g. a Google Doc, which only exists as an export
            AssetFileDescriptor fd = r.openTypedAssetFileDescriptor(u, "application/pdf", null);
            if (fd != null) s = fd.createInputStream();
        }
        if (s == null) throw new IOException("Couldn't open this file");
        return s;
    }

    private static void check(File f) throws IOException {
        try (ParcelFileDescriptor p = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY); PdfRenderer r = new PdfRenderer(p)) {
            if (r.getPageCount() == 0) throw new IOException("This PDF has no pages");
        } catch (SecurityException e) { throw new IOException("Password-protected PDF. Remove the password first"); }
        catch (IOException e) { throw new IOException("This PDF is damaged"); }
    }

    private static File photo(File in, File out) throws IOException {
        // ImageDecoder also turns the photo the right way up.
        Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(in), (d, info, src) -> {
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            float k = 2600f / Math.max(w, h);
            if (k < 1) d.setTargetSize(Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)));
        });
        if (b.hasAlpha()) { // see-through areas become white, not black
            Bitmap w = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(w); c.drawColor(Color.WHITE); c.drawBitmap(b, 0, 0, null);
            b.recycle(); b = w;
        }
        ByteArrayOutputStream j = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 88, j);
        JpegPdf.write(out, j.toByteArray(), b.getWidth(), b.getHeight());
        b.recycle();
        return out;
    }

    private void save(File f, String base, String ext) throws IOException {
        base = base.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (base.isEmpty()) base = "Untitled";
        if (base.length() > 80) base = base.substring(0, 80).trim();
        String name = base;
        for (int i = 2; !Batch.used.add((name + "." + ext).toLowerCase(Locale.ROOT)); i++) name = base + " (" + i + ")";
        int per = Batch.perSet, set = per > 0 ? Batch.written / per : 0;
        ContentResolver r = getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name + "." + ext);
        String mime = ext.equals("pdf") ? "application/pdf" : android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime == null ? "application/octet-stream" : mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Batch.folder + (per > 0 ? "/Set " + (set + 1) : "") + "/");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri u = r.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
        if (u == null) throw new IOException("Couldn't save to the Documents folder");
        try (InputStream i = new FileInputStream(f); OutputStream o = r.openOutputStream(u)) {
            if (o == null) throw new IOException("Couldn't save to the Documents folder");
            copy(i, o);
        } catch (IOException e) { r.delete(u, null, null); throw new IOException("Couldn't save. Phone storage may be full"); }
        v.clear(); v.put(MediaStore.MediaColumns.IS_PENDING, 0);
        r.update(u, v, null, null);
        while (Batch.sets.size() <= set) Batch.sets.add(new ArrayList<>());
        Batch.sets.get(set).add(u);
        Batch.written++;
    }
    private static void copy(InputStream i, OutputStream o) throws IOException {
        byte[] b = new byte[1 << 16];
        for (int n; (n = i.read(b)) > 0; ) { if (Batch.cancel) throw new IOException("Stopped"); o.write(b, 0, n); }
    }
}
