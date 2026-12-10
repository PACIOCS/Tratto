package dev.paciocs.tratto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pannello «Importa in Tratto»: si apre da «Condividi» (o «Apri con») di un'altra app con un PDF o delle immagini.
 * Chiede dove mettere i file (nota nuova o in fondo a una esistente), lo spazio per scrivere, titolo e cartella.
 */
public class ImportActivity extends Activity {

    private static final int MODE_NEW = 0, MODE_APPEND = 1;

    private NoteStore store;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private File workDir;

    // file ricevuti: uri e nomi subito, copie nella cache appena pronte
    private final ArrayList<Uri> uris = new ArrayList<>();
    private final ArrayList<String> names = new ArrayList<>();
    private ArrayList<Importer.Source> sources;
    private Bitmap thumb;
    private boolean ready, importing;

    // scelte
    private int mode = MODE_NEW;
    private Note target;
    private int space = Importer.SPACE_NONE;
    private String title = "";
    private String subjectId = "";
    private ArrayList<NoteStore.Subject> subjects = new ArrayList<>();

    // viste
    private TextView importBtn, fileName, fileInfo, appendSub, spaceValue, folderName;
    private ImageView thumbView;
    private View newCheck, appendCheck, newGroup, folderDot;
    private EditText titleEdit;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.init(this);
        // finestra sopra l'app che condivide (tema trasparente), con i colori del tema scelto
        setTheme(Ui.dark ? R.style.Tratto_Dark_Panel : R.style.Tratto_Light_Panel);
        super.onCreate(savedInstanceState);
        store = new NoteStore(this);
        readIntent(getIntent());
        if (uris.isEmpty()) {
            Ui.toast(this, "Nessun file da importare");
            finish();
            return;
        }
        workDir = new File(new File(getCacheDir(), "import"), UUID.randomUUID().toString());
        title = stripExtension(names.get(0));
        setContentView(buildUi());
        Ui.styleWindow(this);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::close);
        }
        loadSources();
        io.execute(() -> {
            ArrayList<NoteStore.Subject> subs = store.loadSubjects();
            main.post(() -> { subjects = subs; refresh(); });
        });
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { close(); }

    private void close() { if (!importing) finish(); }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (titleEdit != null) title = titleEdit.getText().toString();
        setContentView(buildUi());
        Ui.styleWindow(this);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        // la copia nella cache si cancella dopo l'eventuale importazione in corso (stesso thread)
        final File dir = workDir;
        if (dir != null) io.execute(() -> NoteStore.deleteRec(dir));
        io.shutdown();
    }

    // =====================================================================
    // file ricevuti

    @SuppressWarnings("deprecation")
    private void readIntent(Intent in) {
        String action = in.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri u = in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> list = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null) for (Uri u : list) if (u != null) uris.add(u);
        } else if (in.getData() != null) {
            uris.add(in.getData());
        }
        if (uris.isEmpty()) {
            // alcune app mettono i file solo nella ClipData
            ClipData cd = in.getClipData();
            if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) {
                Uri u = cd.getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        }
        for (Uri u : uris) {
            String n = displayName(u);
            names.add(n == null || n.trim().isEmpty() ? "File importato" : n.trim());
        }
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (Exception ignored) {}
        return uri.getLastPathSegment();
    }

    private static String stripExtension(String n) {
        int dot = n.lastIndexOf('.');
        if (dot > 0 && n.length() - dot <= 6) n = n.substring(0, dot);
        return n.trim();
    }

    /** Copia i file nella cache (il permesso di lettura dell'altra app vale solo finché il pannello è aperto) e prepara l'anteprima. */
    private void loadSources() {
        final ArrayList<Uri> us = new ArrayList<>(uris);
        final ArrayList<String> ns = new ArrayList<>(names);
        io.execute(() -> {
            ArrayList<Importer.Source> list = new ArrayList<>();
            Bitmap preview = null;
            workDir.mkdirs();
            for (int i = 0; i < us.size(); i++) {
                try {
                    File f = new File(workDir, i + ".bin");
                    try (InputStream in = getContentResolver().openInputStream(us.get(i))) {
                        if (in == null) continue;
                        NoteStore.copyStream(in, f);
                    }
                    Importer.Source s = new Importer.Source();
                    s.file = f;
                    s.name = ns.get(i);
                    s.pdf = Importer.isPdf(f);
                    if (s.pdf) {
                        s.pages = Importer.pdfPageCount(f);
                        if (s.pages <= 0) continue;
                    } else if (Importer.imageSize(f) == null) continue;
                    list.add(s);
                } catch (Throwable e) { e.printStackTrace(); }
            }
            if (!list.isEmpty()) {
                try { preview = preview(list.get(0)); } catch (Throwable e) { e.printStackTrace(); }
            }
            final Bitmap pv = preview;
            main.post(() -> {
                if (isDestroyed()) { if (pv != null) pv.recycle(); return; }
                if (list.isEmpty()) {
                    Ui.toast(this, "Impossibile leggere il file");
                    finish();
                    return;
                }
                sources = list;
                thumb = pv;
                ready = true;
                // il primo file non era leggibile: il titolo proposto viene dal primo file buono
                if (!list.get(0).name.equals(names.get(0)) && titleEdit != null) titleEdit.setText(stripExtension(list.get(0).name));
                refresh();
            });
        });
    }

    private static Bitmap preview(Importer.Source s) throws Exception {
        if (!s.pdf) return PdfTools.loadImage(s.file, 480);
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(s.file, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(pfd)) {
            return PdfTools.renderPdfPage(r, 0, 320);
        }
    }

    // =====================================================================
    // interfaccia

    private View buildUi() {
        boolean floating = getResources().getConfiguration().screenWidthDp >= 600;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        final int maxH = dm.heightPixels - dp(96);

        LinearLayout root = new LinearLayout(this) {
            @Override protected void onMeasure(int w, int h) {
                // sui tablet la finestra cresce col contenuto fino quasi all'altezza dello schermo, poi scorre
                if (floating && MeasureSpec.getSize(h) > maxH) h = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST);
                super.onMeasure(w, h);
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setClickable(true);

        // barra: chiudi a sinistra, titolo al centro, «Importa» a destra
        FrameLayout bar = new FrameLayout(this);
        bar.setPadding(dp(12), 0, dp(12), 0);
        IconButton close = new IconButton(this, "close");
        close.setContentDescription("Chiudi");
        close.setIconColor(Ui.INK);
        close.setBackground(Ui.round(Ui.SURFACE, dp(20)));
        close.setOnClickListener(v -> close());
        bar.addView(close, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.START | Gravity.CENTER_VERTICAL));
        TextView head = Ui.text(this, "Importa in Tratto", 17, Ui.INK);
        head.setTypeface(Ui.MEDIUM);
        head.setSingleLine(true);
        bar.addView(head, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        importBtn = Ui.text(this, "Importa", 15, Ui.ON_ACCENT);
        importBtn.setTypeface(Ui.MEDIUM);
        importBtn.setGravity(Gravity.CENTER);
        importBtn.setPadding(dp(18), 0, dp(18), 0);
        importBtn.setBackground(Ui.round(Ui.ACCENT, dp(20)));
        importBtn.setForeground(Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(20))));
        importBtn.setOnClickListener(v -> doImport());
        bar.addView(importBtn, new FrameLayout.LayoutParams(-2, dp(40), Gravity.END | Gravity.CENTER_VERTICAL));
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(64)));

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(4), dp(16), dp(24));
        scroll.addView(col, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        // il file: anteprima e nome
        LinearLayout fileCard = card();
        LinearLayout fileRow = new LinearLayout(this);
        fileRow.setGravity(Gravity.CENTER_VERTICAL);
        fileRow.setPadding(dp(12), dp(12), dp(16), dp(12));
        thumbView = new ImageView(this);
        thumbView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbView.setBackground(Ui.outline(0xFFFFFFFF, Ui.LINE, Math.max(1, dp(1)), dp(6)));
        thumbView.setClipToOutline(true);
        fileRow.addView(thumbView, new LinearLayout.LayoutParams(dp(56), dp(72)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, 0, 0);
        fileName = Ui.text(this, "", 15, Ui.INK);
        fileName.setTypeface(Ui.MEDIUM);
        fileName.setMaxLines(2);
        fileName.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        texts.addView(fileName);
        fileInfo = Ui.text(this, "", 13, Ui.MUTED);
        fileInfo.setPadding(0, dp(2), 0, 0);
        texts.addView(fileInfo);
        fileRow.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        fileCard.addView(fileRow);
        col.addView(fileCard, cardLp(dp(8)));

        // dove importare
        col.addView(heading("Opzioni di importazione"));
        LinearLayout opts = card();
        View[] chk = new View[1];
        opts.addView(optionRow("Crea nuova nota", null, chk, v -> { mode = MODE_NEW; refresh(); }));
        newCheck = chk[0];
        opts.addView(divider());
        TextView[] sub = new TextView[1];
        LinearLayout appendRow = optionRow("Aggiungi a nota esistente", sub, chk, v -> pickNote());
        appendCheck = chk[0];
        appendSub = sub[0];
        opts.addView(appendRow);
        col.addView(opts, cardLp(0));

        // spazio per scrivere
        LinearLayout spaceCard = card();
        LinearLayout spaceRow = valueRow(null, "Aggiungi spazio");
        spaceValue = (TextView) spaceRow.getTag();
        spaceRow.setOnClickListener(this::pickSpace);
        spaceCard.addView(spaceRow);
        col.addView(spaceCard, cardLp(dp(16)));
        TextView hint = Ui.text(this, "Aggiunge a ciascuna pagina uno spazio per scrivere. Il file originale rimane invariato.", 13, Ui.MUTED);
        hint.setPadding(dp(16), dp(8), dp(16), 0);
        col.addView(hint);

        // titolo e cartella, solo per una nota nuova
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.addView(heading("Titolo della nota"));
        LinearLayout titleCard = card();
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setPadding(dp(16), 0, dp(6), 0);
        titleRow.setMinimumHeight(dp(52));
        titleEdit = new EditText(this);
        titleEdit.setBackground(null);
        titleEdit.setPadding(0, dp(12), 0, dp(12));
        titleEdit.setSingleLine(true);
        titleEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        titleEdit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        titleEdit.setTextColor(Ui.INK);
        titleEdit.setHintTextColor(Ui.FAINT);
        titleEdit.setHint("Senza titolo");
        titleEdit.setText(title);
        titleRow.addView(titleEdit, new LinearLayout.LayoutParams(0, -2, 1f));
        IconButton clear = new IconButton(this, "close");
        clear.setContentDescription("Cancella il titolo");
        clear.setIconColor(Ui.MUTED);
        clear.setOnClickListener(v -> { titleEdit.setText(""); titleEdit.requestFocus(); });
        clear.setVisibility(title.isEmpty() ? View.GONE : View.VISIBLE);
        titleRow.addView(clear, new LinearLayout.LayoutParams(dp(36), dp(36)));
        titleEdit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                title = s.toString();
                clear.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
            }
        });
        titleCard.addView(titleRow);
        group.addView(titleCard, cardLp(0));

        group.addView(heading("Cartella"));
        LinearLayout folderCard = card();
        folderDot = new View(this);
        LinearLayout folderRow = valueRow(folderDot, "");
        folderName = (TextView) folderRow.getChildAt(1);
        ((TextView) folderRow.getTag()).setVisibility(View.GONE);
        folderRow.setOnClickListener(v -> pickFolder());
        folderCard.addView(folderRow);
        group.addView(folderCard, cardLp(0));
        newGroup = group;
        col.addView(group);

        // sullo schermo oscurato: la finestra al centro (sui telefoni occupa tutto)
        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(floating ? 0x99000000 : Ui.BG);
        outer.setOnClickListener(v -> { if (floating) close(); });
        if (floating) {
            root.setBackground(Ui.round(Ui.BG, dp(24)));
            root.setClipToOutline(true);
            root.setElevation(dp(24));
            int w = Math.min(dm.widthPixels - dp(96), dp(560));
            outer.addView(root, new FrameLayout.LayoutParams(w, -2, Gravity.CENTER));
        } else {
            outer.addView(root, new FrameLayout.LayoutParams(-1, -1));
        }
        outer.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets b = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            android.graphics.Insets ime = ins.getInsets(WindowInsets.Type.ime());
            // la tastiera del titolo non deve coprire il campo
            v.setPadding(b.left, b.top, b.right, Math.max(b.bottom, ime.bottom));
            return WindowInsets.CONSUMED;
        });
        refresh();
        return outer;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.round(Ui.SURFACE, dp(16)));
        c.setClipToOutline(true);
        return c;
    }

    private LinearLayout.LayoutParams cardLp(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = top;
        return lp;
    }

    private TextView heading(String s) {
        TextView t = Ui.text(this, s, 13, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(dp(16), dp(20), dp(16), dp(8));
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        lp.leftMargin = dp(16);
        v.setLayoutParams(lp);
        return v;
    }

    /** Riga a scelta esclusiva con la spunta a destra; sub (se chiesto) è la riga di dettaglio sotto il titolo. */
    private LinearLayout optionRow(String label, TextView[] sub, View[] check, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(16), dp(8), dp(16), dp(8));
        row.setBackground(Ui.ripple(null, new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, label, 16, Ui.INK));
        if (sub != null) {
            TextView s = Ui.text(this, "", 13, Ui.MUTED);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            s.setVisibility(View.GONE);
            texts.addView(s);
            sub[0] = s;
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        View ck = new View(this);
        ck.setBackground(Sheet.icon("check", Ui.ACCENT));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(20), dp(20));
        cl.leftMargin = dp(12);
        row.addView(ck, cl);
        check[0] = ck;
        row.setOnClickListener(click);
        return row;
    }

    /** Riga «etichetta … valore ›». Il TextView del valore è nel tag della riga. */
    private LinearLayout valueRow(View lead, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(16), dp(8), dp(12), dp(8));
        row.setBackground(Ui.ripple(null, new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
        if (lead != null) {
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(dp(12), dp(12));
            ll.rightMargin = dp(12);
            row.addView(lead, ll);
        }
        TextView t = Ui.text(this, label, 16, Ui.INK);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView value = Ui.text(this, "", 15, Ui.MUTED);
        value.setSingleLine(true);
        value.setPadding(dp(12), 0, dp(4), 0);
        row.addView(value);
        View ch = new View(this);
        ch.setBackground(Sheet.icon("chevron_right", Ui.MUTED));
        row.addView(ch, new LinearLayout.LayoutParams(dp(18), dp(18)));
        row.setTag(value);
        return row;
    }

    /** Aggiorna le viste con lo stato attuale. */
    private void refresh() {
        if (importBtn == null) return;
        boolean append = mode == MODE_APPEND;
        newCheck.setVisibility(append ? View.INVISIBLE : View.VISIBLE);
        appendCheck.setVisibility(append ? View.VISIBLE : View.INVISIBLE);
        if (append && target != null) {
            appendSub.setText(noteTitle(target));
            appendSub.setVisibility(View.VISIBLE);
        } else appendSub.setVisibility(View.GONE);
        newGroup.setVisibility(append ? View.GONE : View.VISIBLE);
        spaceValue.setText(Importer.SPACE_NAMES[space]);

        NoteStore.Subject s = subject(subjectId);
        folderName.setText(s == null ? "Nessuna cartella" : s.name);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(s != null && s.color != 0 ? s.color : Ui.FAINT);
        folderDot.setBackground(dot);

        if (thumb != null) thumbView.setImageBitmap(thumb);
        String first = ready ? sources.get(0).name : names.get(0);
        int count = ready ? sources.size() : names.size();
        fileName.setText(count == 1 ? first : first + " e altri " + (count - 1));
        if (!ready) fileInfo.setText("Lettura del file…");
        else fileInfo.setText(describe());

        if (!importing) {
            importBtn.setText("Importa");
            importBtn.setEnabled(ready);
            importBtn.setAlpha(ready ? 1f : 0.5f);
        }
    }

    private String describe() {
        if (sources.size() == 1) {
            Importer.Source s = sources.get(0);
            if (!s.pdf) return "Immagine";
            return s.pages == 1 ? "PDF · 1 pagina" : "PDF · " + s.pages + " pagine";
        }
        int pages = 0;
        boolean anyPdf = false;
        for (Importer.Source s : sources) { pages += s.pdf ? s.pages : 1; anyPdf |= s.pdf; }
        return (anyPdf ? sources.size() + " file" : sources.size() + " immagini") + " · " + pages + " pagine";
    }

    private static String noteTitle(Note n) {
        return n.title == null || n.title.isEmpty() ? "Senza titolo" : n.title;
    }

    private NoteStore.Subject subject(String id) {
        if (id == null || id.isEmpty()) return null;
        for (NoteStore.Subject s : subjects) if (s.id.equals(id)) return s;
        return null;
    }

    // =====================================================================
    // scelte

    private void pickSpace(View anchor) {
        Sheet sh = new Sheet(this).width(260).heading("Aggiungi spazio");
        for (int i = 0; i < Importer.SPACE_NAMES.length; i++) {
            final int k = i;
            sh.item(null, Importer.SPACE_NAMES[i], null, i == space, false, () -> { space = k; refresh(); });
        }
        sh.show(anchor);
    }

    /** Sottocartelle di una cartella, nell'ordine della libreria (le cartelle con un genitore sparito vanno in cima). */
    private ArrayList<NoteStore.Subject> children(String parent) {
        HashSet<String> known = new HashSet<>();
        for (NoteStore.Subject x : subjects) known.add(x.id);
        ArrayList<NoteStore.Subject> kids = new ArrayList<>();
        for (NoteStore.Subject x : subjects) {
            String par = x.parent == null || !known.contains(x.parent) || x.parent.equals(x.id) ? "" : x.parent;
            if (par.equals(parent)) kids.add(x);
        }
        kids.sort((p1, p2) -> p1.order != p2.order ? Integer.compare(p1.order, p2.order) : p1.name.compareToIgnoreCase(p2.name));
        return kids;
    }

    private void tree(String parent, int depth, ArrayList<NoteStore.Subject> out, ArrayList<Integer> depths) {
        if (depth > 32) return;
        for (NoteStore.Subject s : children(parent)) {
            out.add(s);
            depths.add(depth);
            tree(s.id, depth + 1, out, depths);
        }
    }

    private void pickFolder() {
        ArrayList<NoteStore.Subject> list = new ArrayList<>();
        ArrayList<Integer> depths = new ArrayList<>();
        tree("", 0, list, depths);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(4), dp(8), dp(8));
        AlertDialog[] dlg = new AlertDialog[1];
        box.addView(folderRow(null, 0, () -> { dlg[0].dismiss(); subjectId = ""; refresh(); }));
        for (int i = 0; i < list.size(); i++) {
            NoteStore.Subject s = list.get(i);
            box.addView(folderRow(s, depths.get(i), () -> { dlg[0].dismiss(); subjectId = s.id; refresh(); }));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(this).setTitle("Cartella").setView(sv).setNegativeButton("Annulla", null).create();
        dlg[0].show();
    }

    private View folderRow(NoteStore.Subject s, int depth, Runnable r) {
        boolean sel = s == null ? subjectId.isEmpty() : s.id.equals(subjectId);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12 + 20 * depth), dp(12), dp(12), dp(12));
        row.setBackground(Ui.ripple(sel ? Ui.round(Ui.ACCENT_SOFT, dp(12)) : null, Ui.round(0xFFFFFFFF, dp(12))));
        View dot = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(s != null && s.color != 0 ? s.color : Ui.FAINT);
        dot.setBackground(g);
        row.addView(dot, new LinearLayout.LayoutParams(dp(12), dp(12)));
        TextView t = Ui.text(this, s == null ? "Nessuna cartella" : s.name, 16, sel ? Ui.ACCENT : Ui.INK);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(14), 0, 0, 0);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        if (sel) {
            View ck = new View(this);
            ck.setBackground(Sheet.icon("check", Ui.ACCENT));
            row.addView(ck, new LinearLayout.LayoutParams(dp(18), dp(18)));
        }
        row.setOnClickListener(v -> r.run());
        return row;
    }

    private void pickNote() {
        io.execute(() -> {
            ArrayList<Note> all = new ArrayList<>();
            // le lavagne non hanno pagine da aggiungere
            for (Note n : store.listNotes()) if (!n.whiteboard) all.add(n);
            ArrayList<NoteStore.Subject> subs = store.loadSubjects();
            main.post(() -> {
                if (isDestroyed()) return;
                subjects = subs;
                if (all.isEmpty()) { Ui.toast(this, "Non ci sono note"); return; }
                String start = target != null && subject(target.subject) != null ? target.subject : "";
                showNotePicker(all, start);
            });
        });
    }

    /** Scelta della nota cartella per cartella, come nella libreria: sottocartelle in cima, poi le note più recenti. */
    private void showNotePicker(ArrayList<Note> all, String folder) {
        HashSet<String> known = new HashSet<>();
        for (NoteStore.Subject x : subjects) known.add(x.id);
        NoteStore.Subject cur = subject(folder);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(4), dp(8), dp(8));
        AlertDialog[] dlg = new AlertDialog[1];
        if (cur != null) {
            NoteStore.Subject parent = subject(cur.parent);
            String up = parent == null ? "Tutte le cartelle" : parent.name;
            String upId = parent == null ? "" : parent.id;
            box.addView(pickerRow("chevron_left", Ui.ACCENT, up, null, () -> { dlg[0].dismiss(); showNotePicker(all, upId); }));
        }
        ArrayList<NoteStore.Subject> kids = children(folder);
        for (NoteStore.Subject k : kids) {
            int n = countNotes(all, k.id, 0);
            box.addView(pickerRow("folder", k.color != 0 ? k.color : Ui.MUTED, k.name, n == 1 ? "1 nota" : n + " note",
                    () -> { dlg[0].dismiss(); showNotePicker(all, k.id); }));
        }
        ArrayList<Note> here = new ArrayList<>();
        for (Note n : all) {
            String sub = n.subject == null || !known.contains(n.subject) ? "" : n.subject;
            if (sub.equals(folder)) here.add(n);
        }
        here.sort((a1, a2) -> Long.compare(a2.modified, a1.modified));
        if (!here.isEmpty() && (!kids.isEmpty() || cur == null)) {
            TextView h = Ui.text(this, cur == null ? "Senza cartella" : "Note", 12, Ui.MUTED);
            h.setTypeface(Ui.MEDIUM);
            h.setPadding(dp(12), dp(12), dp(12), dp(4));
            box.addView(h);
        }
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("d MMM yyyy", Locale.ITALIAN);
        for (Note n : here) {
            boolean sel = target != null && n.id.equals(target.id);
            String pages = n.pageCount == 1 ? "1 pagina" : n.pageCount + " pagine";
            box.addView(pickerRow("pen", sel ? Ui.ACCENT : Ui.MUTED, noteTitle(n),
                    pages + " · " + df.format(new java.util.Date(n.modified)), () -> {
                        dlg[0].dismiss();
                        target = n;
                        mode = MODE_APPEND;
                        refresh();
                    }));
        }
        if (kids.isEmpty() && here.isEmpty()) {
            TextView e = Ui.text(this, "Questa cartella è vuota", 14, Ui.MUTED);
            e.setPadding(dp(12), dp(12), dp(12), dp(12));
            box.addView(e);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(this).setTitle(cur == null ? "Scegli la nota" : cur.name).setView(sv)
                .setNegativeButton("Annulla", null).create();
        dlg[0].show();
    }

    private int countNotes(ArrayList<Note> all, String folder, int depth) {
        if (depth > 32) return 0;
        int n = 0;
        for (Note x : all) if (folder.equals(x.subject)) n++;
        for (NoteStore.Subject s : subjects) if (folder.equals(s.parent) && !s.id.equals(folder)) n += countNotes(all, s.id, depth + 1);
        return n;
    }

    private View pickerRow(String icon, int iconColor, String label, String sub, Runnable r) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setBackground(Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(12))));
        View ic = new View(this);
        ic.setBackground(Sheet.icon(icon, iconColor));
        row.addView(ic, new LinearLayout.LayoutParams(dp(20), dp(20)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), 0, 0, 0);
        TextView t = Ui.text(this, label, 16, Ui.INK);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(t);
        if (sub != null) col.addView(Ui.text(this, sub, 14, Ui.MUTED));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        if ("folder".equals(icon)) {
            View ch = new View(this);
            ch.setBackground(Sheet.icon("chevron_right", Ui.MUTED));
            row.addView(ch, new LinearLayout.LayoutParams(dp(18), dp(18)));
        }
        row.setOnClickListener(v -> r.run());
        return row;
    }

    // =====================================================================
    // importazione

    private void doImport() {
        if (!ready || importing) return;
        if (mode == MODE_APPEND && target == null) { pickNote(); return; }
        importing = true;
        importBtn.setEnabled(false);
        importBtn.setAlpha(0.7f);
        importBtn.setText("Importazione…");
        final ArrayList<Importer.Source> src = new ArrayList<>(sources);
        final int sp = space;
        final boolean append = mode == MODE_APPEND;
        final String noteId = append ? target.id : null;
        final String t = title.trim().isEmpty() ? (names.isEmpty() ? "Senza titolo" : stripExtension(names.get(0))) : title.trim();
        final String subj = subjectId;
        Importer.Progress pr = (done, total) -> main.post(() -> {
            if (importing && total > 1) importBtn.setText(done + " di " + total);
        });
        io.execute(() -> {
            Note n = null;
            try {
                n = append ? Importer.appendTo(this, store, noteId, src, sp, pr)
                        : Importer.toNewNote(this, store, src, t, subj, sp, pr);
            } catch (Throwable e) { e.printStackTrace(); }
            final Note fn = n;
            main.post(() -> {
                importing = false;
                if (isDestroyed()) return;
                if (fn == null) {
                    Ui.toast(this, "Impossibile importare il file");
                    refresh();
                    return;
                }
                // l'editor si apre nel task di Tratto, non in quello dell'app che ha condiviso il file
                startActivity(new Intent(this, EditorActivity.class).putExtra("noteId", fn.id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                finish();
            });
        });
    }
}
