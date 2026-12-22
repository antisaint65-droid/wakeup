package com.antisaint65.pdfbatch;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.*;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    private static final int FILES = 1, FOLDER = 2;
    private static final int[] SIZES = {50, 100, 300, 0};
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status, empty;
    private ProgressBar bar;
    private Button addFiles, addFolder, clear, convert, share, open;
    private Spinner size;
    private CheckBox copy;
    private boolean was = true;
    private BaseAdapter list;
    private volatile int scanning;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = column();
        root.setPadding(dp(16), dp(12), dp(16), dp(12));

        addFiles = button("Add files", v -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), FILES));
        addFolder = button("Add a folder", v -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), FOLDER));
        root.addView(row(addFiles, addFolder));

        LinearLayout opt = new LinearLayout(this);
        opt.setGravity(Gravity.CENTER_VERTICAL);
        opt.addView(label("Files per folder", 16));
        size = new Spinner(this);
        ArrayAdapter<String> sizes = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, new String[]{"50", "100", "300", "All in one"});
        sizes.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        size.setAdapter(sizes);
        size.setMinimumHeight(dp(48));
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        size.setSelection(prefs.getInt("perFolder", 3));
        opt.addView(size, new LinearLayout.LayoutParams(0, -2, 1));
        clear = button("Clear list", v -> { Batch.clear(); refresh(); });
        opt.addView(clear);
        root.addView(opt);
        copy = new CheckBox(this);
        copy.setText("Put existing PDFs in the folder too");
        copy.setTextSize(16); copy.setMinHeight(dp(48));
        copy.setChecked(prefs.getBoolean("copyPdfs", true));
        root.addView(copy);

        status = label("", 16);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setPadding(0, dp(8), 0, dp(4));
        root.addView(status);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout mid = new FrameLayout(this);
        ListView lv = new ListView(this);
        lv.setAdapter(list = adapter());
        mid.addView(lv);
        empty = label("Add the files you want as PDFs. Everything ends up in one folder: PDFs are copied as they are, other files are converted, and audio is copied because NotebookLM can use it. Your originals are never changed.\n\nFor a really big batch, use Add a folder.\n\n"
                + "Works with Word, Excel, PowerPoint, photos, text, CSV, web pages, RTF, OpenDocument and e-books.", 16);
        empty.setPadding(0, dp(24), 0, 0);
        mid.addView(empty);
        root.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1));

        convert = button("Convert", v -> convertOrStop());
        root.addView(convert, new LinearLayout.LayoutParams(-1, dp(56)));
        share = button("Share files", v -> chooseSet());
        open = button("Open folder", v -> openFolder());
        root.addView(row(share, open));
        setContentView(root);

        if (b == null) shared(getIntent());
        refresh();
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); shared(i); }
    @Override protected void onResume() { super.onResume(); was = true; ui.post(tick); }
    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(tick); }
    private final Runnable tick = new Runnable() {
        @Override public void run() { boolean busy = Batch.running || scanning > 0; if (busy || was) refresh(); was = busy; ui.removeCallbacks(this); ui.postDelayed(this, 500); }
    };

    // ---- choosing files ----

    private void pick(Intent i, int code) {
        try { startActivityForResult(i, code); } catch (ActivityNotFoundException e) { toast("No file picker on this phone"); }
    }
    @Override protected void onActivityResult(int code, int result, Intent d) {
        if (result != RESULT_OK || d == null) return;
        if (code == FOLDER && d.getData() != null) {
            Uri tree = d.getData();
            background(() -> walk(tree, DocumentsContract.getTreeDocumentId(tree), 0));
        } else if (code == FILES) {
            List<Uri> us = new ArrayList<>();
            if (d.getClipData() != null) for (int i = 0; i < d.getClipData().getItemCount(); i++) us.add(d.getClipData().getItemAt(i).getUri());
            else if (d.getData() != null) us.add(d.getData());
            add(us);
        }
    }
    @SuppressWarnings("deprecation")
    private void shared(Intent i) {
        List<Uri> us = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(i.getAction())) { Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM); if (u != null) us.add(u); }
        else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) { List<Uri> l = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM); if (l != null) us.addAll(l); }
        // Only accept files other apps hand over, never this app's own private paths.
        us.removeIf(u -> u == null || !"content".equals(u.getScheme()));
        if (!us.isEmpty()) add(us);
    }
    private void add(List<Uri> us) {
        if (Batch.running) { toast("Wait for this batch to finish first"); return; }
        background(() -> { for (Uri u : us) Batch.add(u, name(u)); });
    }
    private void background(Runnable r) {
        fresh();
        scanning++;
        refresh();
        new Thread(() -> {
            try { r.run(); } catch (RuntimeException e) { ui.post(() -> toast("Couldn't read that folder")); }
            ui.post(() -> { scanning--; refresh(); });
        }).start();
    }
    /** Adding files after a finished batch starts a new list. */
    private void fresh() { if (!Batch.running && !Batch.items.isEmpty() && Batch.count(Batch.WAITING) == 0) Batch.clear(); }

    private String name(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {}
        return u.getLastPathSegment() == null ? "File" : u.getLastPathSegment();
    }
    private void walk(Uri tree, String id, int depth) {
        List<String> dirs = new ArrayList<>();
        try (Cursor c = getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
            while (c != null && c.moveToNext()) {
                String name = c.getString(1) == null ? "File" : c.getString(1);
                if (name.startsWith(".")) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2))) { if (!name.equals("PDF Batches")) dirs.add(c.getString(0)); }
                else Batch.add(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), name);
            }
        }
        if (depth < 20) for (String d : dirs) walk(tree, d, depth + 1);
    }

    // ---- converting and handing over ----

    private void convertOrStop() {
        if (Batch.running) { Batch.cancel = true; return; }
        int at = size.getSelectedItemPosition();
        getPreferences(MODE_PRIVATE).edit().putInt("perFolder", at).putBoolean("copyPdfs", copy.isChecked()).apply();
        Batch.copyPdfs = copy.isChecked();
        Batch.perSet = SIZES[at];
        if (Batch.count(Batch.WAITING) == 0) { // finished: run the whole list again into a new folder
            Batch.forgetOutput();
            synchronized (Batch.items) { for (Batch.Item i : Batch.items) { i.state = Batch.WAITING; i.note = ""; } }
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0); // only for the progress note; converting works without it
        startForegroundService(new Intent(this, ConvertService.class));
    }
    private void chooseSet() {
        int n = Batch.sets.size();
        if (n == 1) { send(0); return; }
        String[] names = new String[n];
        for (int i = 0; i < n; i++) names[i] = "Set " + (i + 1) + " (" + Batch.sets.get(i).size() + " files)";
        new AlertDialog.Builder(this).setTitle("Share which set?").setItems(names, (d, i) -> send(i)).show();
    }
    private void send(int set) {
        ArrayList<Uri> us = new ArrayList<>(Batch.sets.get(set));
        if (us.size() > 500) { toast("Too many to share at once. Pick them from the folder instead"); return; }
        Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType(Batch.count(Batch.KEPT) > 0 ? "*/*" : "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, us);
        ClipData c = ClipData.newRawUri("Files", us.get(0));
        for (int k = 1; k < us.size(); k++) c.addItem(new ClipData.Item(us.get(k)));
        i.setClipData(c);
        startActivity(Intent.createChooser(i, "Send files to"));
    }
    private void openFolder() {
        Uri u = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:" + Batch.folder);
        try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(u, DocumentsContract.Document.MIME_TYPE_DIR).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); }
        catch (RuntimeException e) {
            new AlertDialog.Builder(this).setTitle("Your files are here").setMessage("Open My Files, then Internal storage, then:\n\n" + Batch.folder).setPositiveButton("OK", null).show();
        }
    }

    // ---- screen ----

    private void refresh() {
        int n = Batch.items.size(), pdf = Batch.count(Batch.PDF), made = Batch.count(Batch.CONVERTED), bad = Batch.count(Batch.FAILED), kept = Batch.count(Batch.KEPT), ok = pdf + made + kept;
        boolean run = Batch.running, has = !run && !Batch.sets.isEmpty(), idle = !run && scanning == 0;
        empty.setVisibility(n == 0 && scanning == 0 ? View.VISIBLE : View.GONE);
        status.setText(scanning > 0 ? "Finding files\u2026 " + n : n == 0 ? "" : run ? "Working: " + (ok + bad) + " of " + n
                : ok + bad == 0 ? n + (n == 1 ? " file ready" : " files ready")
                : (Batch.problem.isEmpty() ? "" : Batch.problem + "\n") + made + " converted, " + pdf + (Batch.copyPdfs ? " PDFs copied" : " PDFs skipped") + (kept > 0 ? ", " + kept + " kept as they are" : "") + (bad > 0 ? ", " + bad + " left out" : "") + (ok + bad < n ? ", " + (n - ok - bad) + " left" : ""));
        bar.setVisibility(run ? View.VISIBLE : View.GONE);
        bar.setMax(Math.max(1, n)); bar.setProgress(ok + bad);
        addFiles.setEnabled(idle); addFolder.setEnabled(idle); size.setEnabled(idle && (ok + bad == 0 || ok + bad == n)); copy.setEnabled(size.isEnabled()); clear.setEnabled(idle && n > 0);
        convert.setText(run ? (Batch.cancel ? "Stopping\u2026" : "Stop") : ok + bad == n && n > 0 ? "Convert again" : ok + bad > 0 ? "Continue" : "Convert to PDF");
        convert.setEnabled(run ? !Batch.cancel : idle && n > 0);
        share.setVisibility(has ? View.VISIBLE : View.GONE); open.setVisibility(has ? View.VISIBLE : View.GONE);
        list.notifyDataSetChanged();
    }
    private BaseAdapter adapter() {
        return new BaseAdapter() {
            List<Batch.Item> shown = new ArrayList<>();
            @Override public void notifyDataSetChanged() {
                synchronized (Batch.items) { shown = new ArrayList<>(Batch.items); }
                // Problems first once the batch is done, so they can't be missed.
                if (!Batch.running) shown.sort(Comparator.comparingInt(i -> i.state == Batch.FAILED ? 0 : 1));
                super.notifyDataSetChanged();
            }
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int p) { return shown.get(p); }
            @Override public long getItemId(int p) { return p; }
            @Override public View getView(int p, View v, ViewGroup g) {
                if (v == null) v = getLayoutInflater().inflate(android.R.layout.simple_list_item_2, g, false);
                Batch.Item i = shown.get(p);
                ((TextView) v.findViewById(android.R.id.text1)).setText(i.name);
                TextView t = v.findViewById(android.R.id.text2);
                t.setText(i.state == Batch.WAITING ? "Waiting" : i.state == Batch.WORKING ? "Working\u2026" : i.state == Batch.FAILED ? "Left out: " + i.note : i.note);
                boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                t.setTextColor(i.state == Batch.FAILED ? (dark ? 0xFFFF8A80 : 0xFFB3261E) : (dark ? 0xFFBDBDBD : 0xFF5F5F5F));
                return v;
            }
        };
    }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row(View... vs) {
        LinearLayout l = new LinearLayout(this);
        for (View v : vs) l.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
        return l;
    }
    private Button button(String s, View.OnClickListener c) { Button b = new Button(this); b.setText(s); b.setAllCaps(false); b.setTextSize(16); b.setOnClickListener(c); return b; }
    private TextView label(String s, float sp) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); return t; }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
