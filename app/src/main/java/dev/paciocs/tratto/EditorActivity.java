package dev.paciocs.tratto;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class EditorActivity extends Activity implements CanvasView.Host {

    private static final int REQ_IMAGE = 11, REQ_SAVE_PDF = 12, REQ_MIC = 13, REQ_DIAGRAM = 15;
    private View diagramAction;
    /** Nota creata da «Nuova mappa» nella libreria: finita la mappa si torna alla libreria. */
    private boolean fromNewDiagram, discardNote;

    private NoteStore store;
    private Note note;
    private CanvasView canvas;
    private PdfRenderer pdf;
    private ParcelFileDescriptor pdfFd;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;

    // barre
    private TextView titleView, pageIndicator, recLabel;
    private IconButton bUndo, bRedo;
    private final IconButton[] toolButtons = new IconButton[7];
    private IconButton bShapes;
    private LinearLayout swatchRow, widthRow;
    private FrameLayout stage;
    private Flow selectionBar;
    private LinearLayout playerBar, zoomPanel;
    private ZoomPadView zoomPad;
    private SeekBar playerSeek;
    private TextView playerTime, playerName;
    private IconButton playerPlay;

    // strumenti: colori rapidi e spessori per penna / evidenziatore
    private int[] penSwatches = {0xFF1B1B1F, 0xFF1F4E9C, 0xFFC62828, 0xFF2E7D32, 0xFF6A1B9A};
    private int[] hlSwatches = {0xFFFFD54F, 0xFF81D4FA, 0xFFA5D6A7, 0xFFF48FB1, 0xFFFFAB91};
    private float[] penWidths = {1.8f, 3.2f, 6f};
    private float[] hlWidths = {14f, 22f, 34f};
    private int laserColorIdx = 0;

    // testo
    private EditText textEdit;
    private LinearLayout textBar;
    private TextItem editingText, editingBefore;
    private int editingPage;
    private boolean editingNew;

    // audio
    private MediaRecorder recorder;
    private Note.Recording recording;
    private long recStart;
    private MediaPlayer player;
    private Note.Recording playing;
    private boolean playerOpen;

    private boolean dirty;
    private final Runnable saveRunnable = this::saveNow;

    public static final int[] PALETTE = {
            0xFF000000, 0xFF1B1B1F, 0xFF424242, 0xFF757575, 0xFFBDBDBD, 0xFFFFFFFF,
            0xFF0D2A5C, 0xFF1F4E9C, 0xFF1E88E5, 0xFF4FC3F7, 0xFF00ACC1, 0xFF80DEEA,
            0xFF1B5E20, 0xFF2E7D32, 0xFF43A047, 0xFF9CCC65, 0xFF827717, 0xFFD4E157,
            0xFF8D1D1D, 0xFFC62828, 0xFFE53935, 0xFFFF7043, 0xFFF4511E, 0xFFFFAB91,
            0xFFE65100, 0xFFFB8C00, 0xFFFFB300, 0xFFFFD54F, 0xFFFFF176, 0xFFFFF9C4,
            0xFF4A148C, 0xFF6A1B9A, 0xFF8E24AA, 0xFFBA68C8, 0xFFD81B60, 0xFFF48FB1,
            0xFF3E2723, 0xFF6D4C41, 0xFFA1887F, 0xFF37474F, 0xFF78909C, 0xFFCFD8DC,
            // colori da gesso per la lavagna
            0xFFF5F5F0, 0xFFFFF59D, 0xFFFFCC80, 0xFFF8BBD0, 0xFFB3E5FC, 0xFFC5E1A5,
    };
    private static final int[] LASER_COLORS = {0xFFFF3B30, 0xFF34C759, 0xFF007AFF, 0xFFFFCC00};

    private int dp(float v) { return Ui.dp(this, v); }

    // ======================================================================= ciclo di vita

    @Override protected void onCreate(Bundle b) {
        Ui.init(this);
        super.onCreate(b);
        store = new NoteStore(this);
        prefs = getSharedPreferences("tools", MODE_PRIVATE);
        String id = getIntent().getStringExtra("noteId");
        try {
            note = store.load(id);
        } catch (Exception e) {
            Ui.toast(this, "Impossibile aprire la nota");
            finish();
            return;
        }
        if (note.hasPdf) {
            try {
                pdfFd = ParcelFileDescriptor.open(note.file("source.pdf"), ParcelFileDescriptor.MODE_READ_ONLY);
                pdf = new PdfRenderer(pdfFd);
            } catch (Exception e) { e.printStackTrace(); }
        }
        buildUi();
        loadToolPrefs();
        canvas.applySettings(this);
        canvas.setHost(this);
        canvas.setInitialView(loadView());
        canvas.setNote(note, pdf);
        selectTool(CanvasView.TOOL_PEN);
        refreshHistory();
        Ui.styleWindow(this);
        // «Nuova mappa» dalla libreria: si apre subito l'editor delle mappe
        fromNewDiagram = getIntent().getBooleanExtra("newDiagram", false);
        if (b == null && fromNewDiagram) canvas.post(() -> openDiagram(null, null));
        // una mappa rimasta a metà (app chiusa mentre la si faceva) si riapre da sola, dov'era
        else if (b == null && note != null && new File(note.dir, DiagramActivity.DRAFT).exists())
            canvas.post(this::resumeDiagramDraft);
    }

    private void resumeDiagramDraft() {
        if (note == null) return;
        commitText();
        saveNow();
        Intent i = new Intent(this, DiagramActivity.class);
        i.putExtra("dir", note.dir.getAbsolutePath());
        i.putExtra("noteId", note.id);
        i.putExtra("page", canvas.currentPage());
        i.putExtra("draft", true);
        // se la bozza veniva da «Nuova mappa», annullare deve comportarsi allo stesso modo
        org.json.JSONObject d = DiagramActivity.readDraft(note.dir);
        if (d != null && d.optBoolean("isNew") && getIntent().getBooleanExtra("newDiagram", false)) fromNewDiagram = true;
        startActivityForResult(i, REQ_DIAGRAM);
    }

    private int themeAtCreate = -1;

    @Override protected void onResume() {
        super.onResume();
        if (themeAtCreate == -1) themeAtCreate = Ui.themePref(this);
        else if (themeAtCreate != Ui.themePref(this)) { recreate(); return; }
        if (canvas != null) { canvas.applySettings(this); refreshSwatches(); }
    }

    @Override protected void onPause() {
        super.onPause();
        if (discardNote) {
            // «Nuova mappa» annullata: si toglie la nota vuota creata per lei
            discardNote = false;
            final Note n = note;
            note = null;
            if (n != null) bg.execute(() -> store.delete(n));
            return;
        }
        commitText();
        if (recorder != null) stopRecording();
        if (player != null && player.isPlaying()) player.pause();
        saveNow(true);
        // indice della scrittura (per la ricerca): alla chiusura, non a ogni salvataggio automatico
        if (indexDirty && note != null && Settings.indexing(this) && Ink.available(this)) {
            indexDirty = false;
            Ink.indexNote(this, note);
        }
        if (changedForBackup && DriveBackup.connected(this)) { DriveBackup.schedule(this, true); changedForBackup = false; }
        saveToolPrefs();
        saveView();
        // miniatura: solo se la nota è cambiata (o non c'è), disegnata da una copia della prima pagina fuori dal thread
        // principale, così il ritorno alla libreria è immediato
        if (note != null && note.pages != null && !note.pages.isEmpty() && (thumbDirty || !note.file("thumb.png").exists())) {
            thumbDirty = false;
            final Note n = new Note();
            n.id = note.id; n.dir = note.dir; n.whiteboard = note.whiteboard; n.hasPdf = note.hasPdf;
            n.paper = note.paper; n.template = note.template; n.sizeIndex = note.sizeIndex; n.title = note.title;
            n.pages = new ArrayList<>();
            n.pages.add(note.pages.get(0).deepCopy());
            bg.execute(() -> {
                try {
                    Bitmap th = PdfTools.renderThumbnail(n);
                    PdfTools.saveThumbnail(n, th);
                } catch (Throwable t) { t.printStackTrace(); }
            });
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        if (canvas != null) canvas.release();
        if (player != null) { player.release(); player = null; }
        try { if (pdf != null) pdf.close(); if (pdfFd != null) pdfFd.close(); } catch (Exception ignored) { }
        bg.shutdown();
    }

    // ---------------------------------------------------------------- posizione nella nota
    // Alla chiusura si ricorda dove si stava guardando (e con che zoom), per riaprire la nota lì.

    private android.content.SharedPreferences viewPrefs() {
        return getSharedPreferences("note_views", MODE_PRIVATE);
    }

    private float[] loadView() {
        if (note == null || note.id == null) return null;
        String s = viewPrefs().getString(note.id, null);
        if (s == null) return null;
        try {
            String[] p = s.split(",");
            return new float[]{Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2])};
        } catch (RuntimeException e) { return null; }
    }

    private void saveView() {
        if (note == null || note.id == null || canvas == null) return;
        float[] v = canvas.viewState();
        if (v == null) return;
        viewPrefs().edit().putString(note.id, v[0] + "," + v[1] + "," + v[2]).apply();
    }

    /** La prima pagina va ridisegnata nella miniatura alla chiusura. */
    private boolean thumbDirty, indexDirty;

    private void saveNow() { saveNow(false); }

    private void saveNow(boolean sync) {
        handler.removeCallbacks(saveRunnable);
        if (!dirty || note == null) return;
        try {
            note.modified = System.currentTimeMillis();
            final NoteStore.Snapshot snap = store.snapshot(note);
            if (sync) store.write(snap);
            else bg.execute(() -> {
                try { store.write(snap); }
                catch (Exception ex) { runOnUiThread(() -> Ui.toast(this, "Errore di salvataggio: " + ex.getMessage())); }
            });
            dirty = false;
        } catch (Exception e) {
            Ui.toast(this, "Errore di salvataggio: " + e.getMessage());
        }
    }

    // ======================================================================= costruzione interfaccia

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.WORKSPACE);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets sys = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
            v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            return WindowInsets.CONSUMED;
        });

        playerBar = buildPlayerBar();
        playerBar.setVisibility(View.GONE);
        root.addView(playerBar);

        stage = new FrameLayout(this);
        canvas = new CanvasView(this);
        stage.addView(canvas, new FrameLayout.LayoutParams(-1, -1));
        // strato trasparente sopra la tela: il tratto in corso compare subito sotto la punta
        if (Settings.lowLatency(this)) {
            android.view.SurfaceView inkLayer = new android.view.SurfaceView(this);
            inkLayer.setZOrderOnTop(true);
            inkLayer.getHolder().setFormat(android.graphics.PixelFormat.TRANSLUCENT);
            inkLayer.setFocusable(false);
            stage.addView(inkLayer, new FrameLayout.LayoutParams(-1, -1));
            canvas.attachFrontBuffer(inkLayer);
        }

        pageIndicator = Ui.text(this, "1 / 1", 12, Ui.MUTED);
        pageIndicator.setTypeface(Typeface.MONOSPACE);
        pageIndicator.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, 1, dp(12)));
        pageIndicator.setPadding(dp(12), dp(4), dp(12), dp(4));
        pageIndicator.setOnClickListener(v -> showPageManager());
        zoomLabel = Ui.text(this, "100%", 12, Ui.MUTED);
        zoomLabel.setTypeface(Typeface.MONOSPACE);
        zoomLabel.setGravity(Gravity.CENTER);
        zoomLabel.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, 1, dp(12)));
        zoomLabel.setPadding(dp(12), dp(4), dp(12), dp(4));
        zoomLabel.setContentDescription("Zoom, tocca per tornare a pagina intera");
        zoomLabel.setOnClickListener(v -> canvas.zoomReset());
        pageIndicator.setGravity(Gravity.CENTER);
        pageCol = new LinearLayout(this);
        pageCol.setOrientation(LinearLayout.VERTICAL);
        pageCol.setGravity(Gravity.END);
        LinearLayout.LayoutParams zl = new LinearLayout.LayoutParams(-2, -2);
        zl.gravity = Gravity.END;
        zl.bottomMargin = dp(8);
        pageCol.addView(zoomLabel, zl);
        LinearLayout.LayoutParams pl2 = new LinearLayout.LayoutParams(-2, -2);
        pl2.gravity = Gravity.END;
        pageCol.addView(pageIndicator, pl2);
        FrameLayout.LayoutParams pil = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        pil.setMargins(0, 0, dp(16), dp(16));
        stage.addView(pageCol, pil);


        // azioni della selezione: vanno a capo sugli schermi stretti, così si vedono tutte
        selectionBar = new Flow(this);
        selectionBar.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(20)));
        selectionBar.setElevation(dp(8));
        selectionBar.setPadding(dp(4), dp(2), dp(4), dp(2));
        selectionBar.setVisibility(View.GONE);
        addSelAction("Modifica mappa", this::editSelectedDiagram);
        diagramAction = selectionBar.getChildAt(selectionBar.getChildCount() - 1);
        addSelAction("In testo", this::convertSelectionToText);
        addSelAction("Taglia", () -> canvas.cutSelection());
        addSelAction("Copia", () -> { canvas.copySelection(); Ui.toast(this, "Copiato"); });
        addSelAction("Duplica", () -> canvas.duplicateSelection());
        addSelAction("Colore", () -> showPalette(selectionBar, c -> canvas.recolorSelection(c)));
        addSelAction("Stile", this::showRestyleMenu);
        addSelAction("Ordina", this::showArrangeMenu);
        addSelAction("Elimina", () -> canvas.deleteSelection());
        stage.addView(selectionBar, new FrameLayout.LayoutParams(-2, -2));

        // niente barra in alto: indietro, strumenti e azioni galleggiano sopra la pagina
        buildFloatingBars(stage);
        canvas.frontHoles.add(pageCol);
        canvas.frontHoles.add(selectionBar);

        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, 0, 1f);
        root.addView(stage, sl);

        zoomPanel = buildZoomPanel();
        zoomPanel.setVisibility(View.GONE);
        root.addView(zoomPanel, new LinearLayout.LayoutParams(-1, prefs.getInt("zoomH", dp(240))));

        setContentView(root);
    }

    private android.graphics.drawable.Drawable iconDrawable(String name, int color, int size) {
        android.graphics.drawable.Drawable d = new android.graphics.drawable.Drawable() {
            @Override public void draw(Canvas c) { Icons.draw(c, name, new RectF(getBounds()), color); }
            @Override public void setAlpha(int a) { }
            @Override public void setColorFilter(android.graphics.ColorFilter f) { }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
        d.setBounds(0, 0, size, size);
        return d;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, 1));
        return v;
    }

    private View space(int wDp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(wDp), 1));
        return v;
    }

    private View flex() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return v;
    }

    private IconButton icon(String name, View.OnClickListener l) {
        IconButton b = new IconButton(this, name);
        b.setOnClickListener(l);
        return b;
    }

    // ----------------------------------------------------------------- barra superiore: solo strumenti e menu

    /** Fascia delle opzioni dello strumento, sotto la barra; si apre e si chiude toccando lo strumento attivo. */
    private Flow toolStrip;
    private LinearLayout optionsPanel, optionsBar;
    private boolean optionsOpen;
    private int optionsPage = -1;

    private boolean narrowScreen() { return getResources().getConfiguration().screenWidthDp < 600; }

    /**
     * Pannello degli strumenti largo quanto serve: lo decidono gli strumenti e la riga dei colori
     * (i "sizers"), mai le opzioni, che si adattano. Al massimo maxW, per non coprire i pulsanti ai lati.
     */
    private static class MaxWidthLayout extends LinearLayout {
        int maxW = Integer.MAX_VALUE;
        boolean side;
        final ArrayList<View> sizers = new ArrayList<>();
        /** Trascinamento della dock: parte quando il dito si sposta (i tocchi brevi restano ai pulsanti). */
        interface Drag { void start(float rx, float ry); void move(float rx, float ry); void end(); boolean blocked(float rx, float ry); }
        Drag drag;
        private float dRx, dRy;
        private boolean dragging;
        private final int slop;
        MaxWidthLayout(android.content.Context c) {
            super(c);
            slop = android.view.ViewConfiguration.get(c).getScaledTouchSlop() * 2;
        }
        private boolean track(MotionEvent e) {
            if (drag == null) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dRx = e.getRawX(); dRy = e.getRawY(); dragging = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && Math.hypot(e.getRawX() - dRx, e.getRawY() - dRy) > slop && !drag.blocked(dRx, dRy)) {
                        dragging = true;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        drag.start(e.getRawX(), e.getRawY());
                    }
                    if (dragging) drag.move(e.getRawX(), e.getRawY());
                    return dragging;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) { dragging = false; drag.end(); return true; }
                    return false;
            }
            return dragging;
        }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return track(e); }
        @Override public boolean onTouchEvent(MotionEvent e) {
            // tocco sul fondo del pannello (fra un pulsante e l'altro): anche da lì si trascina
            track(e);
            return true;
        }
        @Override protected void onMeasure(int ws, int hs) {
            if (side) { super.onMeasure(ws, hs); return; }
            int mode = View.MeasureSpec.getMode(ws), size = View.MeasureSpec.getSize(ws);
            int cap = mode == View.MeasureSpec.UNSPECIFIED ? maxW : Math.min(maxW, size);
            int inner = Math.max(0, cap - getPaddingLeft() - getPaddingRight()), nat = 0;
            for (View v : sizers) {
                if (v.getVisibility() == GONE) continue;
                v.measure(View.MeasureSpec.makeMeasureSpec(inner, View.MeasureSpec.AT_MOST),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                nat = Math.max(nat, v.getMeasuredWidth());
            }
            int w = nat == 0 ? cap : Math.min(cap, nat + getPaddingLeft() + getPaddingRight());
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), hs);
        }
    }

    private LinearLayout floatingPill() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(4), dp(4), dp(4), dp(4));
        l.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(26)));
        l.setElevation(dp(2));
        return l;
    }

    private IconButton bMic, bPages, bMoreOpts;
    private View quickRow, quickDivider;
    private LinearLayout styleBox;
    private boolean quickOpen = true;

    /** Ritoccando lo strumento attivo si nascondono (o tornano) colori, spessori e opzioni. */
    private void setQuickOpen(boolean open) {
        quickOpen = open;
        prefs.edit().putBoolean("quickOpen", open).apply();
        if (quickRow != null) quickRow.setVisibility(open ? View.VISIBLE : View.GONE);
        if (quickDivider != null) quickDivider.setVisibility(open ? View.VISIBLE : View.GONE);
        if (!open && optionsOpen) setOptionsOpen(false);
        else refreshOptions();
    }

    /** Anteprima del tipo di tratto corrente: toccandola si sceglie fra i tipi. */
    private void refreshStyleBox() {
        if (styleBox == null) return;
        styleBox.removeAllViews();
        if (canvas.tool != CanvasView.TOOL_PEN) { styleBox.setVisibility(View.GONE); return; }
        styleBox.setVisibility(View.VISIBLE);
        View b = new View(this) {
            final Stroke sample = new Stroke();
            { sample.width = 4f; }
            @Override protected void onDraw(Canvas c) {
                sample.clearPoints();
                sample.style = canvas.penStyle;
                sample.color = canvas.penStyle == Stroke.NEON ? 0xFF00B8D4 : uiInk(canvas.penColor);
                for (int i = 0; i <= 24; i++) {
                    float x = 6 + i * 3.5f, y = 16 + (float) Math.sin(i / 24.0 * Math.PI * 2) * 7;
                    sample.add(x, y, 0.3f + 0.7f * (float) Math.sin(i / 24.0 * Math.PI));
                }
                c.save();
                float sc = getWidth() / 96f;
                c.scale(sc, sc);
                Renderer.drawStroke(c, sample, 1f);
                c.restore();
            }
        };
        b.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(8)));
        b.setForeground(menuRipple());
        b.setContentDescription("Tipo di tratto: " + Stroke.STYLE_NAMES[canvas.penStyle]);
        b.setOnClickListener(this::showStylePicker);
        boolean vert = dock >= DOCK_LEFT;
        LinearLayout.LayoutParams lp = vert ? new LinearLayout.LayoutParams(dp(40), dp(28)) : new LinearLayout.LayoutParams(dp(64), dp(32));
        if (vert) lp.setMargins(0, dp(4), 0, dp(4)); else lp.setMargins(dp(4), 0, dp(4), 0);
        styleBox.addView(b, lp);
        styleBox.addView(dockSep());
    }

    private void showStylePicker(View anchor) {
        LinearLayout box = menuBox();
        box.addView(menuHeading("Tipo di tratto"));
        final PopupWindow[] pw = new PopupWindow[1];
        GridLayout g = new GridLayout(this);
        g.setColumnCount(2);
        g.setPadding(dp(8), dp(4), dp(8), dp(4));
        for (int st = 0; st < Stroke.STYLE_NAMES.length; st++) {
            final int k = st;
            PenPreview pv = new PenPreview(st, canvas.penStyle == st);
            pv.setOnClickListener(v -> {
                canvas.penStyle = k;
                refreshSwatches();
                refreshOptions();
                if (pw[0] != null) pw[0].dismiss();
            });
            GridLayout.LayoutParams gl = new GridLayout.LayoutParams();
            gl.width = dp(124);
            gl.height = dp(52);
            gl.setMargins(dp(4), dp(4), dp(4), dp(4));
            g.addView(pv, gl);
        }
        box.addView(g);
        java.util.List<Plugins.Pen> pens = Plugins.pens(this);
        if (!pens.isEmpty()) {
            box.addView(menuHeading("Penne dei plugin"));
            GridLayout pg = new GridLayout(this);
            pg.setColumnCount(2);
            pg.setPadding(dp(8), dp(4), dp(8), dp(4));
            for (Plugins.Pen p : pens) {
                PenPreview pv = new PenPreview(p);
                pv.setOnClickListener(v -> {
                    if (p.highlighter) {
                        selectTool(CanvasView.TOOL_HIGHLIGHTER);
                        canvas.hlColor = p.color;
                        canvas.hlWidth = p.width;
                    } else {
                        selectTool(CanvasView.TOOL_PEN);
                        canvas.penStyle = p.style;
                        canvas.penColor = p.color;
                        canvas.penWidth = p.width;
                    }
                    refreshSwatches();
                    refreshOptions();
                    if (pw[0] != null) pw[0].dismiss();
                });
                GridLayout.LayoutParams gl = new GridLayout.LayoutParams();
                gl.width = dp(124);
                gl.height = dp(52);
                gl.setMargins(dp(4), dp(4), dp(4), dp(4));
                pg.addView(pv, gl);
            }
            box.addView(pg);
        }
        pw[0] = showMenu(anchor, box, 288);
    }
    private MaxWidthLayout toolCard;
    private int quickH;

    /**
     * Posizione e larghezza massima del pannello degli strumenti per lo schermo attuale: su schermi
     * larghi sta fra i pulsanti ai lati, su quelli stretti va sotto e prende tutta la larghezza.
     * Si ricalcola a ogni rotazione o cambio di finestra.
     */
    private int layoutToolCard() {
        int W = getResources().getConfiguration().screenWidthDp;
        int gap = 12, sideW = 5 * 44 + 8 + 2, below = gap + 52 + 8;
        boolean oneRow = W - 2 * (sideW + 2 * gap) >= 520;
        int cardTop = oneRow ? gap : below;
        FrameLayout.LayoutParams cp = (FrameLayout.LayoutParams) toolCard.getLayoutParams();
        toolCard.side = dock >= DOCK_LEFT;
        switch (dock) {
            case DOCK_BOTTOM:
                toolCard.maxW = dp(W - 2 * gap);
                if (cp != null) { cp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; cp.setMargins(dp(gap), 0, dp(gap), dp(gap)); }
                break;
            case DOCK_LEFT:
            case DOCK_RIGHT:
                // ai lati: sotto i pulsanti in alto, in colonna (va a capo in un'altra colonna se serve)
                toolCard.maxW = Integer.MAX_VALUE;
                if (cp != null) {
                    cp.gravity = Gravity.TOP | (dock == DOCK_LEFT ? Gravity.START : Gravity.END);
                    cp.setMargins(dp(gap), dp(below), dp(gap), dp(gap));
                }
                break;
            default:
                toolCard.maxW = oneRow ? dp(W - 2 * (sideW + 2 * gap)) : dp(W - 2 * gap);
                if (cp != null) { cp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; cp.setMargins(dp(gap), dp(cardTop), dp(gap), 0); }
        }
        if (cp != null) toolCard.setLayoutParams(cp);
        if (optionsFloat != null) optionsFloat.maxW = dp(Math.min(W - 2 * gap, 640));
        toolCard.requestLayout();
        return cardTop;
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (toolCard != null) layoutToolCard();
        if (canvas != null && canvas.hasSelection()) stage.post(this::positionSelectionBar);
    }

    private void buildFloatingBars(FrameLayout stage) {
        int gap = 12;

        // a sinistra: indietro e, durante la registrazione, il tempo
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.HORIZONTAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout backPill = floatingPill();
        IconButton back = icon("back", v -> finish());
        back.setContentDescription("Indietro");
        backPill.addView(back);
        left.addView(backPill);
        recLabel = Ui.text(this, "", 12, Ui.RECORD);
        recLabel.setTypeface(Typeface.MONOSPACE);
        recLabel.setGravity(Gravity.CENTER_VERTICAL);
        recLabel.setPadding(dp(12), 0, dp(16), 0);
        recLabel.setCompoundDrawablePadding(dp(4));
        recLabel.setCompoundDrawablesRelative(iconDrawable("record_dot", Ui.RECORD, dp(12)), null, null, null);
        recLabel.setBackground(Ui.outline(Ui.SURFACE, Ui.RECORD, Math.max(1, dp(1)), dp(18)));
        recLabel.setElevation(dp(2));
        recLabel.setContentDescription("Registrazione in corso, tocca per fermarla");
        recLabel.setOnClickListener(v -> toggleRecording());
        recLabel.setVisibility(View.GONE);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, dp(36));
        rl.setMargins(dp(8), 0, 0, 0);
        left.addView(recLabel, rl);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        ll.setMargins(dp(gap), dp(gap), 0, 0);
        stage.addView(left, ll);
        canvas.frontHoles.add(left);

        // a destra: annulla, ripeti, condividi, altre funzioni, pagine
        LinearLayout right = floatingPill();
        bUndo = icon("undo", v -> canvas.undo());
        bUndo.setContentDescription("Annulla");
        bRedo = icon("redo", v -> canvas.redo());
        bRedo.setContentDescription("Ripeti");
        IconButton share = icon("share", this::showShareMenu);
        share.setContentDescription("Condividi");
        IconButton more = icon("more", this::showMoreMenu);
        more.setContentDescription("Altre funzioni");
        bPages = icon("pages", v -> showPageManager());
        bPages.setContentDescription("Pagine");
        right.addView(bUndo);
        right.addView(bRedo);
        right.addView(share);
        right.addView(more);
        right.addView(bPages);
        if (note.whiteboard) bPages.setVisibility(View.GONE);
        FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        rp.setMargins(0, dp(gap), dp(gap), 0);
        stage.addView(right, rp);
        canvas.frontHoles.add(right);

        // al centro: il pannello degli strumenti, con colori e spessori sotto e le opzioni che si aprono
        toolCard = new MaxWidthLayout(this);
        toolCard.setOrientation(LinearLayout.VERTICAL);
        toolCard.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(20)));
        toolCard.setElevation(dp(2));
        toolCard.setClipToOutline(true);
        toolCard.setPadding(dp(4), 0, dp(4), 0);
        toolStrip = buildToolStrip();
        toolCard.addView(toolStrip, new LinearLayout.LayoutParams(-1, -2));
        toolCard.sizers.add(toolStrip);
        quickDivider = divider();
        toolCard.addView(quickDivider);
        // tipo di tratto, colori e spessori: vanno a capo anche loro se lo spazio non basta
        Flow quick = new Flow(this);
        quick.setPadding(0, dp(4), 0, dp(4));
        // tipo di tratto, colori e spessori sulla stessa riga
        styleBox = new LinearLayout(this);
        styleBox.setGravity(Gravity.CENTER);
        quick.addView(styleBox, new ViewGroup.MarginLayoutParams(-2, dp(40)));
        swatchRow = new LinearLayout(this);
        swatchRow.setGravity(Gravity.CENTER);
        quick.addView(swatchRow, new ViewGroup.MarginLayoutParams(-2, dp(40)));
        quick.addView(dockSep());
        widthRow = new LinearLayout(this);
        widthRow.setGravity(Gravity.CENTER);
        quick.addView(widthRow, new ViewGroup.MarginLayoutParams(-2, dp(40)));
        bMoreOpts = icon("settings", v -> setOptionsOpen(!optionsOpen));
        bMoreOpts.setContentDescription("Altre opzioni dello strumento");
        quick.addView(bMoreOpts);
        quickRow = quick;
        toolCard.addView(quickRow, new LinearLayout.LayoutParams(-1, -2));
        toolCard.sizers.add(quickRow);
        quickOpen = prefs.getBoolean("quickOpen", true);
        quickRow.setVisibility(quickOpen ? View.VISIBLE : View.GONE);
        quickDivider.setVisibility(quickOpen ? View.VISIBLE : View.GONE);
        toolCard.addView(buildOptionsPanel());
        stage.addView(toolCard, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        canvas.frontHoles.add(toolCard);
        // con la dock ai lati le opzioni dello strumento stanno in un pannello in basso
        optionsFloat = new MaxWidthLayout(this);
        optionsFloat.setOrientation(LinearLayout.VERTICAL);
        optionsFloat.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(20)));
        optionsFloat.setElevation(dp(2));
        optionsFloat.setClipToOutline(true);
        optionsFloat.setVisibility(View.GONE);
        FrameLayout.LayoutParams ofp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        ofp.setMargins(dp(gap), 0, dp(gap), dp(gap));
        stage.addView(optionsFloat, ofp);
        canvas.frontHoles.add(optionsFloat);

        dock = Math.max(DOCK_TOP, Math.min(DOCK_RIGHT, prefs.getInt("dock", DOCK_TOP)));
        applyDock();
        int cardTop = layoutToolCard();
        toolCard.drag = new MaxWidthLayout.Drag() {
            @Override public void start(float rx, float ry) { dockDragStart(rx, ry); }
            @Override public void move(float rx, float ry) { dockDragMove(rx, ry); }
            @Override public void end() { dockDragEnd(); }
            @Override public boolean blocked(float rx, float ry) {
                // la fascia delle opzioni scorre in orizzontale: da lì non si trascina
                if (optionsPanel.getVisibility() != View.VISIBLE || optionsPanel.getParent() != toolCard) return false;
                Rect r = new Rect();
                return optionsPanel.getGlobalVisibleRect(r) && r.contains((int) rx, (int) ry);
            }
        };

        // la prima pagina parte sotto il pannello (con le opzioni chiuse): si ricalcola quando
        // gli strumenti vanno a capo o tornano su una riga (rotazione, finestre affiancate)
        canvas.topInset = dock == DOCK_TOP ? dp(cardTop + 52 + 1 + 48 - 10) : dp(gap + 52 - 10);
        quickH = dp(48);
        toolCard.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (dockDragging) return;
            if (dock == DOCK_TOP) {
                if (quickRow.getVisibility() == View.VISIBLE && quickRow.getHeight() > 0) quickH = quickRow.getHeight();
                canvas.setTopInset(toolCard.getTop() + toolStrip.getHeight() + 1 + quickH - dp(10));
            } else {
                canvas.setTopInset(dp(12 + 52 - 10));
            }
            // con la dock in basso, numero di pagina e zoom salgono sopra di lei
            FrameLayout.LayoutParams pl = (FrameLayout.LayoutParams) pageCol.getLayoutParams();
            int want = dock == DOCK_BOTTOM ? toolCard.getHeight() + dp(24) : dp(16);
            if (pl.bottomMargin != want) { pl.bottomMargin = want; pageCol.setLayoutParams(pl); }
        });
    }

    // ----------------------------------------------------------------- dock: posizione e trascinamento

    private static final int DOCK_TOP = 0, DOCK_BOTTOM = 1, DOCK_LEFT = 2, DOCK_RIGHT = 3;
    private int dock = DOCK_TOP;
    private MaxWidthLayout optionsFloat;
    private boolean dockDragging;

    /** Orientamento e ordine dei pezzi della dock per la posizione attuale. */
    private void applyDock() {
        boolean v = dock >= DOCK_LEFT;
        toolCard.side = v;
        toolCard.setOrientation(v ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        toolCard.setPadding(v ? 0 : dp(4), v ? dp(4) : 0, v ? 0 : dp(4), v ? dp(4) : 0);
        toolStrip.setVertical(v);
        ((Flow) quickRow).setVertical(v);
        toolStrip.setPadding(v ? dp(4) : 0, v ? 0 : dp(4), v ? dp(4) : 0, v ? 0 : dp(4));
        quickRow.setPadding(v ? dp(4) : 0, v ? 0 : dp(4), v ? dp(4) : 0, v ? 0 : dp(4));
        for (LinearLayout row : new LinearLayout[]{styleBox, swatchRow, widthRow}) {
            row.setOrientation(v ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            row.setLayoutParams(v ? new ViewGroup.MarginLayoutParams(dp(40), -2) : new ViewGroup.MarginLayoutParams(-2, dp(40)));
        }
        fixSeps(toolCard, v);
        quickDivider.setLayoutParams(new LinearLayout.LayoutParams(v ? Math.max(1, dp(1)) : -1, v ? -1 : Math.max(1, dp(1))));
        // ordine: gli strumenti stanno sempre dal lato del bordo, colori e spessori verso la pagina
        toolCard.removeAllViews();
        if (optionsPanel.getParent() != null) ((ViewGroup) optionsPanel.getParent()).removeView(optionsPanel);
        View optDiv = optionsPanel.getChildAt(0);
        LinearLayout.LayoutParams row = v ? new LinearLayout.LayoutParams(-2, -2) : new LinearLayout.LayoutParams(-1, -2);
        switch (dock) {
            case DOCK_BOTTOM:
                // la linea delle opzioni va sotto di loro, verso i colori
                optionsPanel.removeView(optDiv);
                optionsPanel.addView(optDiv);
                toolCard.addView(optionsPanel, new LinearLayout.LayoutParams(-1, -2));
                toolCard.addView(quickRow, row);
                toolCard.addView(quickDivider);
                toolCard.addView(toolStrip, new LinearLayout.LayoutParams(-1, -2));
                break;
            case DOCK_LEFT:
                toolCard.addView(toolStrip, new LinearLayout.LayoutParams(-2, -2));
                toolCard.addView(quickDivider);
                toolCard.addView(quickRow, row);
                break;
            case DOCK_RIGHT:
                toolCard.addView(quickRow, row);
                toolCard.addView(quickDivider);
                toolCard.addView(toolStrip, new LinearLayout.LayoutParams(-2, -2));
                break;
            default:
                optionsPanel.removeView(optDiv);
                optionsPanel.addView(optDiv, 0);
                toolCard.addView(toolStrip, new LinearLayout.LayoutParams(-1, -2));
                toolCard.addView(quickDivider);
                toolCard.addView(quickRow, row);
                toolCard.addView(optionsPanel, new LinearLayout.LayoutParams(-1, -2));
        }
        optDiv.setVisibility(v ? View.GONE : View.VISIBLE);
        if (v) optionsFloat.addView(optionsPanel, new LinearLayout.LayoutParams(-1, -2));
        quickRow.setVisibility(quickOpen ? View.VISIBLE : View.GONE);
        quickDivider.setVisibility(quickOpen ? View.VISIBLE : View.GONE);
        refreshSwatches();
        refreshOptions();
    }

    /** Separatori dentro la dock: si girano con lei. */
    private void fixSeps(View v, boolean vertical) {
        if ("sep".equals(v.getTag())) { v.setLayoutParams(sepParams(vertical)); return; }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) fixSeps(g.getChildAt(i), vertical);
        }
    }

    private FrameLayout dockShade;
    private final View[] dockZones = new View[4];
    private final RectF[] zoneRects = new RectF[4];
    private int dragZone;
    private float dragCx, dragCy;
    private final int[] stageLoc = new int[2];
    private android.view.ViewTreeObserver.OnPreDrawListener dragFollow;

    /** La dock si stacca: lo schermo si scurisce e compaiono i quattro posti dove agganciarla. */
    private void dockDragStart(float rx, float ry) {
        dockDragging = true;
        stage.getLocationOnScreen(stageLoc);
        float W = stage.getWidth(), H = stage.getHeight();
        float g = dp(12), thick = dp(48), below = dp(12 + 52 + 8);
        float lenH = Math.min(W * 0.46f, dp(420)), lenV = Math.min((H - below - g) * 0.6f, dp(420));
        zoneRects[DOCK_TOP] = new RectF((W - lenH) / 2, g, (W + lenH) / 2, g + thick);
        zoneRects[DOCK_BOTTOM] = new RectF((W - lenH) / 2, H - g - thick, (W + lenH) / 2, H - g);
        zoneRects[DOCK_LEFT] = new RectF(g, below, g + thick, below + lenV);
        zoneRects[DOCK_RIGHT] = new RectF(W - g - thick, below, W - g, below + lenV);
        if (dockShade == null) {
            dockShade = new FrameLayout(this);
            dockShade.setBackgroundColor(Ui.dark ? 0x99000000 : 0x66000000);
            for (int i = 0; i < 4; i++) {
                dockZones[i] = new View(this);
                dockShade.addView(dockZones[i]);
            }
        }
        if (dockShade.getParent() == null) stage.addView(dockShade, stage.indexOfChild(toolCard), new FrameLayout.LayoutParams(-1, -1));
        for (int i = 0; i < 4; i++) {
            RectF r = zoneRects[i];
            FrameLayout.LayoutParams zl = new FrameLayout.LayoutParams((int) r.width(), (int) r.height());
            zl.leftMargin = (int) r.left;
            zl.topMargin = (int) r.top;
            dockZones[i].setLayoutParams(zl);
        }
        dragZone = dock;
        paintZones();
        dockShade.setAlpha(0f);
        dockShade.setVisibility(View.VISIBLE);
        dockShade.animate().alpha(1f).setDuration(160).start();
        // durante il trascinamento solo gli strumenti, un po' sollevati
        quickRow.setVisibility(View.GONE);
        quickDivider.setVisibility(View.GONE);
        optionsPanel.setVisibility(View.GONE);
        optionsFloat.setVisibility(View.GONE);
        toolCard.animate().scaleX(1.04f).scaleY(1.04f).setDuration(150).start();
        toolCard.setElevation(dp(8));
        dragCx = rx - stageLoc[0];
        dragCy = ry - stageLoc[1];
        dragFollow = () -> {
            // il centro della dock resta sotto il dito, anche quando cambia forma
            toolCard.setTranslationX(dragCx - (toolCard.getLeft() + toolCard.getWidth() / 2f));
            toolCard.setTranslationY(dragCy - (toolCard.getTop() + toolCard.getHeight() / 2f));
            return true;
        };
        toolCard.getViewTreeObserver().addOnPreDrawListener(dragFollow);
        toolCard.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
    }

    private void dockDragMove(float rx, float ry) {
        dragCx = rx - stageLoc[0];
        dragCy = ry - stageLoc[1];
        // il posto più vicino al dito
        int best = dragZone;
        float bd = Float.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            RectF r = zoneRects[i];
            float dx = Math.max(0, Math.max(r.left - dragCx, dragCx - r.right));
            float dy = Math.max(0, Math.max(r.top - dragCy, dragCy - r.bottom));
            float d = dx * dx + dy * dy;
            if (d < bd) { bd = d; best = i; }
        }
        if (best != dragZone) {
            dragZone = best;
            paintZones();
            toolCard.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        }
        // vicino ai lati la dock si mette in colonna, vicino a sopra e sotto in riga
        boolean v = dragZone >= DOCK_LEFT;
        if (toolStrip.isVertical() != v) {
            toolCard.side = v;
            toolCard.setOrientation(v ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            toolCard.setPadding(v ? 0 : dp(4), v ? dp(4) : 0, v ? 0 : dp(4), v ? dp(4) : 0);
            toolStrip.setVertical(v);
            toolStrip.setPadding(v ? dp(4) : 0, v ? 0 : dp(4), v ? dp(4) : 0, v ? 0 : dp(4));
            toolStrip.setLayoutParams(v ? new LinearLayout.LayoutParams(-2, -2) : new LinearLayout.LayoutParams(-1, -2));
            fixSeps(toolStrip, v);
        }
        toolCard.invalidate();
    }

    private void paintZones() {
        for (int i = 0; i < 4; i++) {
            boolean on = i == dragZone;
            int fill = on ? ((Ui.ACCENT & 0x00FFFFFF) | 0x40000000) : (Ui.dark ? 0x1FFFFFFF : 0x33FFFFFF);
            int line = on ? Ui.ACCENT : (Ui.dark ? 0x40FFFFFF : 0x80FFFFFF);
            dockZones[i].setBackground(Ui.outline(fill, line, Math.max(1, dp(on ? 2 : 1)), dp(24)));
        }
    }

    /** La dock si aggancia al posto scelto con un piccolo scivolamento. */
    private void dockDragEnd() {
        if (dragFollow != null) toolCard.getViewTreeObserver().removeOnPreDrawListener(dragFollow);
        dragFollow = null;
        final float fromX = toolCard.getLeft() + toolCard.getTranslationX() + toolCard.getWidth() / 2f;
        final float fromY = toolCard.getTop() + toolCard.getTranslationY() + toolCard.getHeight() / 2f;
        dock = dragZone;
        prefs.edit().putInt("dock", dock).apply();
        dockDragging = false;
        applyDock();
        layoutToolCard();
        toolCard.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                toolCard.getViewTreeObserver().removeOnPreDrawListener(this);
                toolCard.setTranslationX(fromX - (toolCard.getLeft() + toolCard.getWidth() / 2f));
                toolCard.setTranslationY(fromY - (toolCard.getTop() + toolCard.getHeight() / 2f));
                toolCard.animate().translationX(0).translationY(0).scaleX(1f).scaleY(1f)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator(2f))
                        .setDuration(250).start();
                quickRow.setAlpha(0f);
                quickRow.animate().alpha(1f).setStartDelay(120).setDuration(180).start();
                return true;
            }
        });
        toolCard.setElevation(dp(2));
        if (dockShade != null) dockShade.animate().alpha(0f).setDuration(200)
                .withEndAction(() -> { if (dockShade != null) dockShade.setVisibility(View.GONE); }).start();
    }

    private HorizontalScrollView scrollRow(View content) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setFillViewport(true);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.addView(content, new ViewGroup.LayoutParams(-2, -1));
        return hs;
    }

    private void renameNote() {
        Ui.prompt(this, "Rinomina nota", note.title, "Rinomina", s -> {
            if (s.isEmpty()) return;
            note.title = s;
            markDirty();
            canvas.invalidate();
        });
    }

    private void showShareMenu(View anchor) {
        LinearLayout box = menuBox();
        final PopupWindow[] pw = new PopupWindow[1];
        Runnable close = () -> { if (pw[0] != null) pw[0].dismiss(); };
        box.addView(menuHeading("Condividi"));
        box.addView(menuRow("share", "Condividi come PDF", null, false, v -> { close.run(); sharePdf(); }));
        box.addView(menuRow("pdf", "Salva PDF in…", null, false, v -> { close.run(); savePdfAs(); }));
        box.addView(menuRow("image", note.whiteboard ? "Condividi come immagine" : "Condividi pagina come immagine", null, false,
                v -> { close.run(); sharePageImage(); }));
        if (!note.recordings.isEmpty())
            box.addView(menuRow("mic", "Condividi registrazione audio", null, false, v -> { close.run(); shareAudio(); }));
        pw[0] = showMenu(anchor, box, 300);
    }

    private View dockSep() {
        View sep = new View(this);
        sep.setBackgroundColor(Ui.LINE);
        sep.setTag("sep");
        sep.setLayoutParams(sepParams(dock >= DOCK_LEFT));
        return sep;
    }

    /** Separatore verticale nella dock orizzontale, orizzontale in quella ai lati. */
    private LinearLayout.LayoutParams sepParams(boolean vertical) {
        LinearLayout.LayoutParams lp = vertical
                ? new LinearLayout.LayoutParams(dp(28), Math.max(1, dp(1)))
                : new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(28));
        if (vertical) lp.setMargins(0, dp(8), 0, dp(8)); else lp.setMargins(dp(8), 0, dp(8), 0);
        return lp;
    }

    /** Strumenti: vanno a capo da soli se lo schermo è stretto, così si vedono tutti. */
    private Flow buildToolStrip() {
        Flow bar = new Flow(this);
        bar.setPadding(0, dp(4), 0, dp(4));

        String[] names = {"pen", "highlighter", "eraser", "lasso", "text"};
        String[] labels = {"Penna", "Evidenziatore", "Gomma", "Lazo", "Testo"};
        int[] tools = {CanvasView.TOOL_PEN, CanvasView.TOOL_HIGHLIGHTER, CanvasView.TOOL_ERASER, CanvasView.TOOL_LASSO, CanvasView.TOOL_TEXT};
        for (int i = 0; i < names.length; i++) bar.addView(toolButton(names[i], labels[i], tools[i]));
        IconButton insert = icon("plus", this::showInsertMenu);
        insert.setContentDescription("Inserisci");
        bar.addView(insert);
        bMic = icon("mic", v -> toggleRecording());
        bMic.setContentDescription("Registra audio");
        bar.addView(bMic);
        bar.addView(dockSep());
        bShapes = icon("shapes", v -> {
            canvas.shapeAuto = !canvas.shapeAuto;
            Settings.setShapeAuto(this, canvas.shapeAuto);
            bShapes.setActive(canvas.shapeAuto);
            refreshOptions();
            Ui.toast(this, canvas.shapeAuto ? "Riconoscimento forme attivo" : "Riconoscimento forme disattivato");
        });
        bShapes.setContentDescription("Riconoscimento forme");
        bar.addView(bShapes);
        IconButton[] bRuler = new IconButton[1];
        bRuler[0] = icon("ruler", v -> {
            canvas.setRuler(!canvas.rulerOn);
            bRuler[0].setActive(canvas.rulerOn);
        });
        bRuler[0].setContentDescription("Righello");
        bar.addView(bRuler[0]);
        bar.addView(toolButton("laser", "Puntatore laser", CanvasView.TOOL_LASER));
        return bar;
    }

    private IconButton toolButton(String name, String label, int t) {
        // strumento già attivo: apre o chiude le sue opzioni sotto il pannello
        IconButton b = icon(name, v -> {
            if (canvas.tool == t) setQuickOpen(!quickOpen);
            else { selectTool(t); if (!quickOpen) setQuickOpen(true); }
        });
        b.setOnLongClickListener(v -> { selectTool(t); if (!quickOpen) setQuickOpen(true); setOptionsOpen(true); return true; });
        b.setContentDescription(label);
        toolButtons[t] = b;
        return b;
    }

    private View buildOptionsPanel() {
        optionsPanel = new LinearLayout(this);
        optionsPanel.setOrientation(LinearLayout.VERTICAL);
        optionsPanel.addView(divider());
        optionsBar = new LinearLayout(this);
        optionsBar.setOrientation(LinearLayout.HORIZONTAL);
        optionsBar.setGravity(Gravity.CENTER_VERTICAL);
        optionsBar.setPadding(dp(16), 0, dp(16), 0);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.setFillViewport(true);
        hs.addView(optionsBar, new ViewGroup.LayoutParams(-2, -1));
        optionsPanel.addView(hs, new LinearLayout.LayoutParams(-1, dp(56)));
        optionsOpen = prefs.getBoolean("optionsOpen", false);
        optionsPanel.setVisibility(View.GONE);
        return optionsPanel;
    }

    private void setOptionsOpen(boolean open) {
        optionsOpen = open;
        prefs.edit().putBoolean("optionsOpen", open).apply();
        refreshOptions();
    }

    private LinearLayout buildPlayerBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.BG);
        bar.setPadding(dp(8), dp(2), dp(8), dp(2));
        bar.setMinimumHeight(dp(48));
        playerPlay = icon("play", v -> playPause());
        bar.addView(playerPlay);
        playerName = Ui.text(this, "", 14, Ui.INK);
        playerName.setPadding(dp(8), dp(8), dp(8), dp(8));
        playerName.setCompoundDrawablePadding(dp(4));
        playerName.setCompoundDrawablesRelative(null, null, iconDrawable("chevron_down", Ui.MUTED, dp(18)), null);
        playerName.setTypeface(Ui.MEDIUM);
        playerName.setOnClickListener(this::showRecordingList);
        bar.addView(playerName);
        playerSeek = new SeekBar(this);
        playerSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user && player != null) { player.seekTo(p); updatePlayerUi(); }
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        bar.addView(playerSeek, new LinearLayout.LayoutParams(0, -2, 1f));
        playerTime = Ui.text(this, "0:00 / 0:00", 12, Ui.MUTED);
        playerTime.setPadding(dp(8), 0, dp(8), 0);
        bar.addView(playerTime);
        TextView hint = Ui.text(this, "Tocca l'inchiostro per riascoltare", 12, Ui.MUTED);
        hint.setPadding(dp(8), 0, dp(8), 0);
        bar.addView(hint);
        bar.addView(icon("close", v -> togglePlayerBar()));
        return bar;
    }

    private LinearLayout buildZoomPanel() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(Ui.BAR);
        View handle = new View(this) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                p.setColor(Ui.LINE);
                c.drawRect(0, 0, getWidth(), 1, p);
                p.setColor(Ui.FAINT);
                float w = dp(40), h = dp(4), cx = getWidth() / 2f, cy = getHeight() / 2f;
                c.drawRoundRect(new RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), h, h, p);
            }
        };
        handle.setContentDescription("Ridimensiona la finestra di zoom");
        handle.setOnTouchListener(new View.OnTouchListener() {
            float startY; int startH;
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        startY = e.getRawY(); startH = zoomPanel.getHeight(); return true;
                    case android.view.MotionEvent.ACTION_MOVE: {
                        int maxH = (int) (getWindow().getDecorView().getHeight() * 0.6f);
                        int nh = (int) Math.max(dp(140), Math.min(maxH, startH - (e.getRawY() - startY)));
                        ViewGroup.LayoutParams lp = zoomPanel.getLayoutParams();
                        lp.height = nh;
                        zoomPanel.setLayoutParams(lp);
                        zoomPad.post(() -> { zoomPad.fitAspect(); zoomPad.invalidate(); canvas.invalidate(); });
                        return true;
                    }
                    case android.view.MotionEvent.ACTION_UP:
                        prefs.edit().putInt("zoomH", zoomPanel.getHeight()).apply();
                        return true;
                }
                return false;
            }
        });
        outer.addView(handle, new LinearLayout.LayoutParams(-1, dp(20)));
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        outer.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1f));
        zoomPad = new ZoomPadView(this, canvas);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(0, -1, 1f);
        panel.addView(zoomPad, pl);
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER_HORIZONTAL);
        side.setPadding(dp(4), dp(4), dp(4), dp(4));
        side.addView(icon("arrow_right", v -> zoomPad.advance()));
        side.addView(icon("arrow_return", v -> zoomPad.newLine()));
        side.addView(icon("chevron_left", v -> zoomPad.back()));
        IconButton auto = icon("check", null);
        auto.setActive(true);
        auto.setOnClickListener(v -> {
            zoomPad.autoAdvance = !zoomPad.autoAdvance;
            auto.setActive(zoomPad.autoAdvance);
            zoomPad.invalidate();
            Ui.toast(this, zoomPad.autoAdvance ? "Avanzamento automatico attivo" : "Avanzamento automatico disattivato");
        });
        side.addView(auto);
        ScrollView sv = new ScrollView(this);
        sv.addView(side);
        panel.addView(sv, new LinearLayout.LayoutParams(dp(56), -1));
        LinearLayout side2 = new LinearLayout(this);
        side2.setOrientation(LinearLayout.VERTICAL);
        side2.setPadding(dp(4), dp(4), dp(4), dp(4));
        side2.addView(icon("plus", v -> zoomPad.setZoomWidth(canvas.zoomBox.width() * 0.8f)));
        side2.addView(icon("minus", v -> zoomPad.setZoomWidth(canvas.zoomBox.width() * 1.25f)));
        side2.addView(icon("chevron_down", v -> zoomPad.moveVertical(1)));
        panel.addView(side2, new LinearLayout.LayoutParams(dp(52), -1));
        return outer;
    }

    private void addSelAction(String label, Runnable r) {
        TextView t = Ui.text(this, label, 14, label.equals("Elimina") ? Ui.DANGER : Ui.INK);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setForeground(menuRipple());
        t.setOnClickListener(v -> r.run());
        selectionBar.addView(t, new ViewGroup.MarginLayoutParams(-2, dp(36)));
    }

    // ======================================================================= strumenti

    private int prevTool = CanvasView.TOOL_PEN;

    @Override public void onEraserDone() { selectTool(prevTool); }

    // ------------------------------------------------ tasto della penna e tavolozza rapida

    private QuickPalette quickPalette;

    @Override public void onStylusButtonClick(float x, float y) {
        stylusClick(canvas.getLeft() + x, canvas.getTop() + y);
    }

    /** Alcune penne (Android 14+, o con driver propri) mandano il tasto come tasto della tastiera. */
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        int k = e.getKeyCode();
        if (k == android.view.KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY || k == android.view.KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY
                || k == android.view.KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY || k == android.view.KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL
                || (editingText == null && PenTest.fromPen(e))) {
            if (e.getAction() == android.view.KeyEvent.ACTION_UP && canvas != null) {
                float x = canvas.lastPenX >= 0 ? canvas.lastPenX : canvas.getWidth() / 2f;
                float y = canvas.lastPenY >= 0 ? canvas.lastPenY : canvas.getHeight() / 2f;
                stylusClick(canvas.getLeft() + x, canvas.getTop() + y);
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** Penne (come alcune Honor) che mandano il tasto come rotella di scorrimento: un impulso = un clic. */
    private long lastWheelClick;
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_SCROLL && PenTest.penDevice(e.getDevice())
                && canvas != null && editingText == null) {
            if (e.getEventTime() - lastWheelClick > 500) {
                lastWheelClick = e.getEventTime();
                float x = canvas.lastPenX >= 0 ? canvas.lastPenX : canvas.getWidth() / 2f;
                float y = canvas.lastPenY >= 0 ? canvas.lastPenY : canvas.getHeight() / 2f;
                stylusClick(canvas.getLeft() + x, canvas.getTop() + y);
            }
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }

    private void stylusClick(float x, float y) {
        if (editingText != null) return;
        switch (Settings.stylusClick(this)) {
            case Settings.CLICK_PALETTE: toggleQuickPalette(x, y); break;
            case Settings.CLICK_ERASER: selectTool(canvas.tool == CanvasView.TOOL_ERASER ? prevTool : CanvasView.TOOL_ERASER); break;
            case Settings.CLICK_LASSO: selectTool(canvas.tool == CanvasView.TOOL_LASSO ? prevTool : CanvasView.TOOL_LASSO); break;
            case Settings.CLICK_PREVIOUS: {
                int t = prevTool;
                prevTool = canvas.tool;
                selectTool(t);
                break;
            }
            default: return;
        }
        if (Settings.haptics(this)) canvas.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
    }

    private void toggleQuickPalette(float x, float y) {
        if (quickPalette != null && quickPalette.isOpen()) { quickPalette.close(); return; }
        quickPalette = QuickPalette.show(stage, x, y, new QuickPalette.Host() {
            @Override public int tool() { return canvas.tool; }
            @Override public void pickTool(int t) { selectTool(t); }
            @Override public int[] colors() {
                int t = canvas.tool;
                if (t == CanvasView.TOOL_HIGHLIGHTER) return hlSwatches;
                return penSwatches;
            }
            @Override public int currentColor() { return EditorActivity.this.currentColor(); }
            @Override public void pickColor(int c) {
                int t = canvas.tool;
                if (t != CanvasView.TOOL_PEN && t != CanvasView.TOOL_HIGHLIGHTER && t != CanvasView.TOOL_TEXT) selectTool(CanvasView.TOOL_PEN);
                setCurrentColor(c);
            }
            @Override public float[] widths() {
                int t = canvas.tool;
                return t == CanvasView.TOOL_PEN ? penWidths : t == CanvasView.TOOL_HIGHLIGHTER ? hlWidths : null;
            }
            @Override public float currentWidth() { return canvas.tool == CanvasView.TOOL_HIGHLIGHTER ? canvas.hlWidth : canvas.penWidth; }
            @Override public void pickWidth(float w) { setWidth(w); }
            @Override public int uiColor(int c) { return uiInk(c); }
        }, () -> quickPalette = null);
    }

    @Override public void onTitleTap() { renameNote(); }

    private void selectTool(int t) {
        if (canvas.tool != t && canvas.tool != CanvasView.TOOL_ERASER) prevTool = canvas.tool;
        if (t != CanvasView.TOOL_TEXT) commitText();
        if (t != CanvasView.TOOL_LASSO) canvas.clearSelection();
        canvas.tool = t;
        for (int i = 0; i < toolButtons.length; i++) if (toolButtons[i] != null) toolButtons[i].setActive(i == t);
        refreshSwatches();
        refreshOptions();
        canvas.invalidate();
    }

    private int[] currentSwatches() {
        return canvas.tool == CanvasView.TOOL_HIGHLIGHTER ? hlSwatches : penSwatches;
    }

    private int currentColor() {
        return canvas.tool == CanvasView.TOOL_HIGHLIGHTER ? canvas.hlColor : canvas.penColor;
    }

    private void setCurrentColor(int c) {
        if (canvas.tool == CanvasView.TOOL_HIGHLIGHTER) canvas.hlColor = c; else canvas.penColor = c;
        int[] r = editingText != null ? textRange() : null;
        if (r != null) {
            Editable e = textEdit.getText();
            clearRun(e, TextItem.RUN_COLOR, r[0], r[1]);
            if (c != editingText.color) addRun(e, TextItem.RUN_COLOR, c, r[0], r[1]);
        } else if (editingText != null) { editingText.color = c; textEdit.setTextColor(canvas.shownColor(c)); }
        refreshSwatches();
        refreshTextBar();
    }

    private void refreshSwatches() {
        refreshStyleBox();
        if (bMoreOpts != null) bMoreOpts.setActive(optionsOpen);
        swatchRow.removeAllViews();
        widthRow.removeAllViews();
        int t = canvas.tool;
        boolean colors = t == CanvasView.TOOL_PEN || t == CanvasView.TOOL_HIGHLIGHTER || t == CanvasView.TOOL_TEXT;
        if (t == CanvasView.TOOL_LASER) {
            for (int i = 0; i < LASER_COLORS.length; i++) {
                final int idx = i;
                swatchRow.addView(swatch(LASER_COLORS[i], i == laserColorIdx, v -> {
                    laserColorIdx = idx;
                    canvas.laserColor = LASER_COLORS[idx];
                    refreshSwatches();
                }, null));
            }
        } else if (colors) {
            final int[] sw = currentSwatches();
            int cur = currentColor();
            for (int i = 0; i < sw.length; i++) {
                final int idx = i;
                boolean sel = sw[i] == cur;
                swatchRow.addView(swatch(sw[i], sel, v -> {
                    if (sw[idx] == currentColor()) {
                        showPalette(v, c -> { sw[idx] = c; setCurrentColor(c); });
                    } else setCurrentColor(sw[idx]);
                }, v -> { showPalette(v, c -> { sw[idx] = c; setCurrentColor(c); }); return true; }));
            }
            IconButton more = icon("palette", v -> showPalette(v, this::setCurrentColor));
            swatchRow.addView(more);
        }
        if (t == CanvasView.TOOL_PEN || t == CanvasView.TOOL_HIGHLIGHTER) {
            final float[] ws = t == CanvasView.TOOL_PEN ? penWidths : hlWidths;
            float cur = t == CanvasView.TOOL_PEN ? canvas.penWidth : canvas.hlWidth;
            for (int i = 0; i < ws.length; i++) {
                final int idx = i;
                WidthDot d = new WidthDot(i, ws[i] == cur);
                d.setOnClickListener(v -> {
                    float now = canvas.tool == CanvasView.TOOL_PEN ? canvas.penWidth : canvas.hlWidth;
                    if (ws[idx] == now) showWidthSlider(v, ws, idx);
                    else setWidth(ws[idx]);
                });
                d.setOnLongClickListener(v -> { showWidthSlider(v, ws, idx); return true; });
                widthRow.addView(d);
            }
        } else if (t == CanvasView.TOOL_ERASER) {
            int sel = eraserSizeIndex();
            for (int i = 0; i < ERASER_SIZES.length; i++) {
                final int idx = i;
                WidthDot d = new WidthDot(i, i == sel, true);
                d.setContentDescription("Gomma " + (i + 1) + " di " + ERASER_SIZES.length);
                d.setOnClickListener(v -> { canvas.eraserSizeDp = ERASER_SIZES[idx]; refreshSwatches(); refreshOptions(); });
                widthRow.addView(d);
            }
        } else if (t == CanvasView.TOOL_LASSO) {
            // due modalità sempre a vista: a mano libera o a rettangolo
            IconButton free = icon("free_select", v -> { canvas.lassoRect = false; saveToolPrefs(); refreshSwatches(); refreshOptions(); });
            free.setContentDescription("Selezione libera");
            free.setActive(!canvas.lassoRect);
            IconButton rect = icon("rect_select", v -> { canvas.lassoRect = true; saveToolPrefs(); refreshSwatches(); refreshOptions(); });
            rect.setContentDescription("Selezione rettangolare");
            rect.setActive(canvas.lassoRect);
            widthRow.addView(free);
            widthRow.addView(rect);
            TextView l = Ui.text(this, canvas.lassoRect ? "Rettangolo" : "Libera", 14, Ui.MUTED);
            l.setPadding(dp(4), 0, dp(8), 0);
            widthRow.addView(l);
        } else if (t == CanvasView.TOOL_TEXT) {
            TextView l = Ui.text(this, TextItem.FONT_NAMES[(canvas.textStyle >> 8) & 15] + " · " + canvas.textSizeUnits, 14, Ui.MUTED);
            l.setPadding(dp(8), 0, dp(8), 0);
            l.setOnClickListener(v -> showToolOptions(CanvasView.TOOL_TEXT, v));
            widthRow.addView(l);
        }
        if (toolButtons[CanvasView.TOOL_PEN] != null) toolButtons[CanvasView.TOOL_PEN].setBadgeColor(uiInk(canvas.penColor));
        if (toolButtons[CanvasView.TOOL_HIGHLIGHTER] != null) toolButtons[CanvasView.TOOL_HIGHLIGHTER].setBadgeColor(uiInk(canvas.hlColor));
        bShapes.setActive(canvas.shapeAuto);
    }

    private void setWidth(float w) {
        if (canvas.tool == CanvasView.TOOL_HIGHLIGHTER) canvas.hlWidth = w; else canvas.penWidth = w;
        refreshSwatches();
    }

    /** Pallino colore nella barra. */
    private static double luminance(int c) {
        double[] v = {((c >> 16) & 255) / 255.0, ((c >> 8) & 255) / 255.0, (c & 255) / 255.0};
        for (int i = 0; i < 3; i++) v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    /**
     * Colore dell'inchiostro come si vede nelle anteprime dei menu: se sul fondo del pannello non si vedrebbe
     * (nero in modalità scura, bianco in quella chiara) si usa il suo opposto.
     */
    private int uiInk(int c) {
        int s = canvas.shownColor(c);
        double a = luminance(s), b = luminance(Ui.SURFACE);
        double ratio = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
        return ratio < 1.6 ? (CanvasView.invertColor(s) & 0x00FFFFFF) | (s & 0xFF000000) : s;
    }

    private View swatch(int color, boolean selected, View.OnClickListener click, View.OnLongClickListener longClick) {
        View v = new View(this) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float cx = getWidth() / 2f, cy = getHeight() / 2f, r = dp(12);
                if (selected) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(dp(2));
                    p.setColor(Ui.ACCENT);
                    c.drawCircle(cx, cy, r + dp(4), p);
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor(canvas.tool == CanvasView.TOOL_LASER ? color : canvas.shownColor(color));
                c.drawCircle(cx, cy, r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(1));
                p.setColor(Ui.dark ? 0x66FFFFFF : 0x33000000);
                c.drawCircle(cx, cy, r, p);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(44)));
        v.setOnClickListener(click);
        if (longClick != null) v.setOnLongClickListener(longClick);
        return v;
    }

    /** Pallino spessore. */
    private class WidthDot extends View {
        final int idx; final boolean sel, ring;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        WidthDot(int idx, boolean sel) { this(idx, sel, false); }
        /** ring: cerchio vuoto (grandezza della gomma) invece del pallino pieno. */
        WidthDot(int idx, boolean sel, boolean ring) {
            super(EditorActivity.this);
            this.idx = idx; this.sel = sel; this.ring = ring;
            setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(44)));
        }
        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            if (sel) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Ui.ACCENT_SOFT);
                c.drawRoundRect(new RectF(dp(2), dp(8), getWidth() - dp(2), getHeight() - dp(8)), dp(8), dp(8), p);
            }
            p.setColor(sel ? Ui.ACCENT : Ui.INK);
            float r = dp(2.5f + idx * 2.5f);
            if (ring) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1, dp(1.5f)));
                c.drawCircle(cx, cy, r - p.getStrokeWidth() / 2f, p);
            } else {
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, r, p);
            }
        }
    }

    // ----------------------------------------------------------------- popup

    private PopupWindow popup(View anchor, View content) {
        content.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(16)));
        content.setClipToOutline(true);
        PopupWindow pw = new PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(8));
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        int[] loc = new int[2];
        anchor.getLocationInWindow(loc);
        boolean right = loc[0] + anchor.getWidth() / 2 > getWindow().getDecorView().getWidth() / 2;
        pw.showAsDropDown(anchor, 0, dp(4), right ? Gravity.END : Gravity.START);
        return pw;
    }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(16), dp(16), dp(16));
        return l;
    }

    private TextView heading(String s) {
        TextView t = Ui.text(this, s, 12, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(0, dp(8), 0, dp(8));
        return t;
    }

    private TextView chip(String label, boolean selected, View.OnClickListener l) {
        TextView t = Ui.text(this, label, 14, selected ? Ui.ACCENT : Ui.INK);
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        if (selected) t.setTypeface(Ui.MEDIUM);
        t.setBackground(selected ? Ui.round(Ui.ACCENT_SOFT, dp(16)) : Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(16)));
        t.setForeground(menuRipple());
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, 0, dp(8), dp(8));
        t.setLayoutParams(lp);
        return t;
    }

    private View toggleRow(String label, boolean on, java.util.function.Consumer<Boolean> cb) {
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setText(label);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        sw.setTextColor(Ui.INK);
        sw.setChecked(on);
        sw.setPadding(0, dp(8), 0, dp(8));
        sw.setOnCheckedChangeListener((b, c) -> cb.accept(c));
        return sw;
    }

    private SeekBar slider(int max, int value, java.util.function.IntConsumer cb) {
        SeekBar s = new SeekBar(this);
        s.setMax(max);
        s.setProgress(value);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int p, boolean u) { if (u) cb.accept(p); }
            public void onStartTrackingTouch(SeekBar b) { }
            public void onStopTrackingTouch(SeekBar b) { }
        });
        s.setLayoutParams(new LinearLayout.LayoutParams(dp(280), -2));
        return s;
    }

    private interface ColorCb { void pick(int c); }

    private void showPalette(View anchor, ColorCb cb) {
        LinearLayout box = vbox();
        box.addView(heading("Colori"));
        final PopupWindow[] pw = new PopupWindow[1];
        // tavolozza completa, come per le cartelle
        ColorGrid g = new ColorGrid(this, currentColor(), c -> { cb.pick(c); if (pw[0] != null) pw[0].dismiss(); });
        box.addView(g, new LinearLayout.LayoutParams(Math.min(dp(320), getResources().getDisplayMetrics().widthPixels - dp(48)), -2));
        // tavolozze dei plugin installati
        for (Plugins.Palette plp : Plugins.palettes(this)) {
            box.addView(heading(plp.name));
            Flow f = new Flow(this);
            for (int col : plp.colors) {
                View sw = new View(this);
                sw.setBackground(Ui.outline(col, Ui.LINE, Math.max(1, dp(1)), dp(14)));
                sw.setContentDescription(plp.name);
                sw.setOnClickListener(v -> { cb.pick(col); if (pw[0] != null) pw[0].dismiss(); });
                ViewGroup.MarginLayoutParams ml = new ViewGroup.MarginLayoutParams(dp(28), dp(28));
                ml.setMargins(0, 0, dp(8), dp(8));
                f.addView(sw, ml);
            }
            box.addView(f);
        }
        // colore personalizzato: tonalità + luminosità
        box.addView(heading("Personalizzato"));
        final float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(currentColor(), hsv);
        View preview = new View(this);
        preview.setBackground(Ui.round(currentColor(), dp(8)));
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, dp(24));
        preview.setLayoutParams(pl);
        Runnable upd = () -> preview.setBackground(Ui.round(android.graphics.Color.HSVToColor(hsv), dp(8)));
        box.addView(Ui.text(this, "Tonalità", 12, Ui.MUTED));
        box.addView(slider(360, (int) hsv[0], p -> { hsv[0] = p; upd.run(); }));
        box.addView(Ui.text(this, "Saturazione", 12, Ui.MUTED));
        box.addView(slider(100, (int) (hsv[1] * 100), p -> { hsv[1] = p / 100f; upd.run(); }));
        box.addView(Ui.text(this, "Luminosità", 12, Ui.MUTED));
        box.addView(slider(100, (int) (hsv[2] * 100), p -> { hsv[2] = p / 100f; upd.run(); }));
        box.addView(preview);
        TextView use = chip("Usa questo colore", true, v -> { cb.pick(android.graphics.Color.HSVToColor(hsv)); if (pw[0] != null) pw[0].dismiss(); });
        box.addView(use);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        pw[0] = popup(anchor, sv);
    }

    private void showWidthSlider(View anchor, float[] ws, int idx) {
        LinearLayout box = vbox();
        boolean pen = canvas.tool == CanvasView.TOOL_PEN;
        box.addView(heading(pen ? "Spessore penna" : "Spessore evidenziatore"));
        TextView val = Ui.text(this, String.format(Locale.ITALY, "%.1f", ws[idx]), 16, Ui.INK);
        box.addView(val);
        int max = pen ? 300 : 600;
        box.addView(slider(max, (int) (ws[idx] * 10), p -> {
            float w = Math.max(0.5f, p / 10f);
            ws[idx] = w;
            val.setText(String.format(Locale.ITALY, "%.1f", w));
            setWidth(w);
        }));
        popup(anchor, box);
    }

    /** Apre le opzioni dello strumento t nella fascia sotto la barra (lo seleziona se serve). */
    private void showToolOptions(int t, View anchor) {
        if (canvas.tool != t) selectTool(t);
        setOptionsOpen(true);
    }

    // ----------------------------------------------------------------- fascia delle opzioni

    private TextView optLabel(String s) {
        TextView t = Ui.text(this, s, 12, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setSingleLine(true);
        t.setPadding(0, 0, dp(8), 0);
        return t;
    }

    private TextView optHint(String s) {
        TextView t = Ui.text(this, s, 12, Ui.MUTED);
        t.setSingleLine(true);
        t.setPadding(dp(4), 0, 0, 0);
        return t;
    }

    private View optSep() {
        View sep = new View(this);
        sep.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(24));
        lp.setMargins(dp(8), 0, dp(16), 0);
        sep.setLayoutParams(lp);
        return sep;
    }

    private TextView optChip(String label, boolean on, View.OnClickListener l) {
        return optChip(label, on, on ? Ui.ACCENT : Ui.INK, l);
    }

    private TextView optChip(String label, boolean on, int color, View.OnClickListener l) {
        TextView t = Ui.text(this, label, 14, color);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(dp(12), 0, dp(12), 0);
        if (on) t.setTypeface(Ui.MEDIUM);
        t.setBackground(on ? Ui.round(Ui.ACCENT_SOFT, dp(16)) : Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(16)));
        t.setForeground(menuRipple());
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(32));
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView optValue(String s) {
        TextView t = Ui.text(this, s, 12, Ui.INK);
        t.setTypeface(Typeface.MONOSPACE);
        t.setMinWidth(dp(36));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private SeekBar optSlider(int max, int value, int widthDp, java.util.function.IntConsumer cb) {
        SeekBar s = slider(max, value, cb);
        s.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        s.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        s.setLayoutParams(new LinearLayout.LayoutParams(dp(widthDp), -2));
        return s;
    }

    private static String fmt1(float v) { return String.format(Locale.ITALY, "%.1f", v); }

    /** Grandezze della gomma (dp) mostrate come pallini nella barra. */
    private static final float[] ERASER_SIZES = {6f, 12f, 20f, 32f, 48f};

    private int eraserSizeIndex() {
        int best = 0;
        for (int i = 1; i < ERASER_SIZES.length; i++)
            if (Math.abs(ERASER_SIZES[i] - canvas.eraserSizeDp) < Math.abs(ERASER_SIZES[best] - canvas.eraserSizeDp)) best = i;
        return best;
    }

    /** Ricostruisce la fascia delle opzioni per lo strumento attivo (o la nasconde). */
    private void refreshOptions() {
        if (optionsPanel == null || canvas == null) return;
        optionsPanel.setVisibility(optionsOpen && quickOpen ? View.VISIBLE : View.GONE);
        if (optionsFloat != null)
            optionsFloat.setVisibility(optionsPanel.getParent() == optionsFloat && optionsOpen && quickOpen ? View.VISIBLE : View.GONE);
        if (bMoreOpts != null) bMoreOpts.setActive(optionsOpen);
        if (!optionsOpen || !quickOpen) return;
        LinearLayout o = optionsBar;
        o.removeAllViews();
        optionsPage = canvas.currentPage();
        switch (canvas.tool) {
            case CanvasView.TOOL_PEN: {
                o.addView(optLabel("Spessore"));
                TextView val = optValue(fmt1(canvas.penWidth));
                o.addView(optSlider(300, (int) (canvas.penWidth * 10), 160, p -> {
                    canvas.penWidth = Math.max(0.5f, p / 10f);
                    val.setText(fmt1(canvas.penWidth));
                    refreshSwatches();
                }));
                o.addView(val);
                o.addView(optSep());
                o.addView(optChip("Pressione", canvas.pressureOn, v -> {
                    canvas.pressureOn = !canvas.pressureOn;
                    Settings.setPressure(this, canvas.pressureOn);
                    refreshOptions();
                }));
                o.addView(optChip("Forme automatiche", canvas.shapeAuto, v -> {
                    canvas.shapeAuto = !canvas.shapeAuto;
                    Settings.setShapeAuto(this, canvas.shapeAuto);
                    refreshSwatches();
                    refreshOptions();
                }));
                o.addView(optHint("Tieni ferma la penna a fine tratto per una forma pulita"));
                break;
            }
            case CanvasView.TOOL_HIGHLIGHTER: {
                o.addView(optChip("Linea retta automatica", canvas.hlStraight, v -> { canvas.hlStraight = !canvas.hlStraight; refreshOptions(); }));
                o.addView(optSep());
                o.addView(optLabel("Spessore"));
                TextView val = optValue(fmt1(canvas.hlWidth));
                o.addView(optSlider(600, (int) (canvas.hlWidth * 10), 160, p -> {
                    canvas.hlWidth = Math.max(2, p / 10f);
                    val.setText(fmt1(canvas.hlWidth));
                    refreshSwatches();
                }));
                o.addView(val);
                o.addView(optSep());
                o.addView(optHint("Resta sotto l'inchiostro. Tieni ferma la penna per raddrizzare il tratto"));
                break;
            }
            case CanvasView.TOOL_ERASER: {
                String[] modes = {"Parziale", "Tratto intero", "Solo evidenziatore"};
                int[] vals = {CanvasView.ERASE_PARTIAL, CanvasView.ERASE_STROKE, CanvasView.ERASE_HIGHLIGHTER};
                for (int i = 0; i < modes.length; i++) {
                    final int m = vals[i];
                    o.addView(optChip(modes[i], canvas.eraserMode == m, v -> { canvas.eraserMode = m; refreshSwatches(); refreshOptions(); }));
                }
                o.addView(optSep());
                o.addView(optLabel("Grandezza"));
                int sel = eraserSizeIndex();
                for (int i = 0; i < ERASER_SIZES.length; i++) {
                    final int idx = i;
                    WidthDot d = new WidthDot(i, i == sel, true);
                    d.setContentDescription("Gomma " + (i + 1) + " di " + ERASER_SIZES.length);
                    d.setOnClickListener(v -> { canvas.eraserSizeDp = ERASER_SIZES[idx]; refreshSwatches(); refreshOptions(); });
                    o.addView(d);
                }
                TextView val = optValue(String.valueOf(Math.round(canvas.eraserSizeDp)));
                o.addView(optSlider(80, (int) canvas.eraserSizeDp, 120, p -> {
                    canvas.eraserSizeDp = Math.max(4, p);
                    val.setText(String.valueOf(Math.round(canvas.eraserSizeDp)));
                    refreshSwatches();
                }));
                o.addView(val);
                o.addView(optSep());
                o.addView(optChip("Cancella la pagina", false, Ui.DANGER, v ->
                        Ui.confirm(this, "Cancellare la pagina?", "Tutto il contenuto della pagina corrente verrà eliminato (puoi annullare).", "Cancella",
                                () -> canvas.clearPage(canvas.currentPage()))));
                o.addView(optHint("Tieni premuto il tasto della penna per cancellare al volo"));
                break;
            }
            case CanvasView.TOOL_LASSO: {
                o.addView(optChip("Libera", !canvas.lassoRect, v -> { canvas.lassoRect = false; refreshSwatches(); refreshOptions(); }));
                o.addView(optChip("Rettangolare", canvas.lassoRect, v -> { canvas.lassoRect = true; refreshSwatches(); refreshOptions(); }));
                o.addView(optSep());
                o.addView(optChip(note.whiteboard ? "Seleziona tutto" : "Seleziona tutta la pagina", false, v -> canvas.selectAllOnPage()));
                if (CanvasView.hasClipboard()) o.addView(optChip("Incolla", false, v -> canvas.paste()));
                break;
            }
            case CanvasView.TOOL_TEXT: {
                // zone del modello (es. Cornell: titolo, parole chiave, appunti, riassunto)
                Page zp = note.pages.get(Math.min(canvas.currentPage(), note.pages.size() - 1));
                java.util.List<Templates.Zone> zs = canvas.zones(zp);
                if (zs.isEmpty()) {
                    o.addView(optHint("Tocca la pagina dove vuoi scrivere"));
                    o.addView(optSep());
                } else {
                    o.addView(optLabel("Scrivi nel modello"));
                    for (Templates.Zone z : zs) o.addView(optChip(z.name, false, v -> canvas.insertTextInZone(z)));
                    o.addView(optChip("Testo libero", canvas.textFree, v -> {
                        canvas.textFree = !canvas.textFree;
                        prefs.edit().putBoolean("textFree", canvas.textFree).apply();
                        refreshOptions();
                    }));
                    o.addView(optSep());
                }
                int curFont = (canvas.textStyle >> 8) & 15;
                for (int f = 0; f < TextItem.FONT_NAMES.length; f++) {
                    final int ff = f;
                    TextView c = optChip(TextItem.FONT_NAMES[f], curFont == f, v -> {
                        canvas.textStyle = (canvas.textStyle & ~TextItem.FONT_MASK) | (ff << 8);
                        applyTextStyleToEditing();
                        refreshOptions();
                    });
                    c.setTypeface(TextItem.typeface(ff << 8));
                    o.addView(c);
                }
                o.addView(optSep());
                TextView size = optValue(String.valueOf(canvas.textSizeUnits));
                IconButton minus = icon("minus", v -> {
                    canvas.textSizeUnits = Math.max(10, canvas.textSizeUnits - 2);
                    size.setText(String.valueOf(canvas.textSizeUnits));
                    applyTextStyleToEditing();
                });
                minus.setContentDescription("Testo più piccolo");
                IconButton plus = icon("plus", v -> {
                    canvas.textSizeUnits = Math.min(120, canvas.textSizeUnits + 2);
                    size.setText(String.valueOf(canvas.textSizeUnits));
                    applyTextStyleToEditing();
                });
                plus.setContentDescription("Testo più grande");
                o.addView(minus);
                o.addView(size);
                o.addView(plus);
                o.addView(optSep());
                int[] bits = {TextItem.BOLD, TextItem.ITALIC, TextItem.UNDERLINE};
                String[] icons = {"bold", "italic", "underline"};
                String[] desc = {"Grassetto", "Corsivo", "Sottolineato"};
                for (int i = 0; i < bits.length; i++) {
                    final int bit = bits[i];
                    IconButton b = icon(icons[i], v -> { canvas.textStyle ^= bit; applyTextStyleToEditing(); refreshOptions(); });
                    b.setActive((canvas.textStyle & bit) != 0);
                    b.setContentDescription(desc[i]);
                    o.addView(b);
                }
                break;
            }
            case CanvasView.TOOL_LASER:
                o.addView(optHint("Il tratto del puntatore scompare da solo dopo un istante: scegli il colore nella barra"));
                break;
        }
    }

    /** Anteprima di uno stile di penna (nel menu). */
    private class PenPreview extends View {
        final Stroke sample;
        final boolean sel;
        final String name;
        final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        PenPreview(int style, boolean sel) { this(style, sel, Stroke.STYLE_NAMES[style], style == Stroke.NEON ? 0xFF00B8D4 : uiInk(canvas.penColor), 5f, false); }

        /** Penna di un plugin: il suo colore e il suo spessore (limitato perché l'anteprima resti leggibile). */
        PenPreview(Plugins.Pen p) { this(p.style, false, p.name, uiInk(p.color), Math.max(2f, Math.min(p.highlighter ? 16f : 9f, p.width * 1.5f)), p.highlighter); }

        PenPreview(int style, boolean sel, String name, int color, float width, boolean highlighter) {
            super(EditorActivity.this);
            this.sel = sel;
            this.name = name;
            sample = new Stroke();
            sample.style = style;
            sample.color = color;
            sample.width = width;
            if (highlighter) { sample.tool = Stroke.HIGHLIGHTER; sample.uniform = true; }
            for (int i = 0; i <= 40; i++) {
                float x = 8 + i * 3.6f;
                float y = 20 + (float) Math.sin(i / 40.0 * Math.PI * 2) * 9;
                float p = 0.25f + 0.75f * (float) Math.sin(i / 40.0 * Math.PI);
                sample.add(x, y, p);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(112), dp(48));
            lp.rightMargin = dp(8);
            setLayoutParams(lp);
            setForeground(menuRipple());
            setContentDescription(name);
            setBackground(sel ? Ui.round(Ui.ACCENT_SOFT, dp(10)) : Ui.outline(Ui.SURFACE, Ui.LINE, 1, dp(10)));
        }
        @Override protected void onDraw(Canvas c) {
            c.save();
            c.translate(dp(6), dp(2));
            float s = (getWidth() - dp(12)) / 160f;
            c.scale(s, s);
            Renderer.drawStroke(c, sample, 1f);
            c.restore();
            tp.setTextSize(dp(12));
            tp.setColor(sel ? Ui.ACCENT : Ui.MUTED);
            c.drawText(name, dp(12), getHeight() - dp(8), tp);
        }
    }

    // ----------------------------------------------------------------- selezione

    private void convertSelectionToText() {
        if (!Ink.available(this)) { Ui.toast(this, "Riconoscimento non disponibile su questo dispositivo"); return; }
        ArrayList<Stroke> strokes = canvas.selectedStrokes();
        if (strokes.isEmpty()) { Ui.toast(this, "Seleziona della scrittura a mano"); return; }
        Ui.toast(this, "Riconosco la scrittura…");
        Ink.recognize(this, strokes, (text, err) -> {
            if (err != null || text == null || text.trim().isEmpty()) {
                Ui.toast(this, err != null ? "Riconoscimento non riuscito: la prima volta serve la connessione" : "Nessun testo riconosciuto");
                return;
            }
            String[] opts = {"Sostituisci con il testo", "Copia il testo"};
            new AlertDialog.Builder(this).setTitle(text.length() > 140 ? text.substring(0, 140) + "…" : text)
                    .setItems(opts, (d, w) -> {
                        if (w == 0) canvas.replaceSelectionWithText(text);
                        else {
                            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("Tratto", text));
                            Ui.toast(this, "Testo copiato");
                        }
                    }).show();
        });
    }

    private void showRestyleMenu() {
        LinearLayout box = menuBox();
        final PopupWindow[] pw = new PopupWindow[1];
        box.addView(menuHeading("Cambia il tipo di penna"));
        for (int i = 0; i < Stroke.STYLE_NAMES.length; i++) {
            final int st = i;
            box.addView(menuRow("pen", Stroke.STYLE_NAMES[i], null, false, v -> { if (pw[0] != null) pw[0].dismiss(); canvas.restyleSelection(st); }));
        }
        pw[0] = showMenu(selectionBar, box, 260);
    }

    private void showArrangeMenu() {
        LinearLayout box = menuBox();
        final PopupWindow[] pw = new PopupWindow[1];
        box.addView(menuRow("bring_front", "Porta in primo piano", null, false, v -> { if (pw[0] != null) pw[0].dismiss(); canvas.arrangeSelection(true); }));
        box.addView(menuRow("send_back", "Porta sullo sfondo", null, false, v -> { if (pw[0] != null) pw[0].dismiss(); canvas.arrangeSelection(false); }));
        pw[0] = showMenu(selectionBar, box, 260);
    }

    private void positionSelectionBar() {
        if (!canvas.hasSelection()) { selectionBar.setVisibility(View.GONE); return; }
        selectionBar.setVisibility(View.VISIBLE);
        int dv = canvas.selectedDiagram() != null ? View.VISIBLE : View.GONE;
        if (diagramAction.getVisibility() != dv) diagramAction.setVisibility(dv);
        int maxW = Math.max(dp(120), stage.getWidth() - dp(16));
        selectionBar.measure(View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED);
        ViewGroup.LayoutParams slp = selectionBar.getLayoutParams();
        if (slp.width != selectionBar.getMeasuredWidth()) { slp.width = selectionBar.getMeasuredWidth(); selectionBar.setLayoutParams(slp); }
        RectF r = canvas.selectionScreenRect();
        float w = selectionBar.getMeasuredWidth(), h = selectionBar.getMeasuredHeight();
        float x = Math.max(dp(8), Math.min(stage.getWidth() - w - dp(8), r.centerX() - w / 2));
        float y = r.top - h - dp(36);
        if (y < dp(8)) y = Math.min(stage.getHeight() - h - dp(8), r.bottom + dp(16));
        selectionBar.setTranslationX(x);
        selectionBar.setTranslationY(y);
    }

    // ======================================================================= testo

    @Override public void onEditText(int pageIdx, TextItem item, boolean isNew) {
        commitText();
        editingText = item;
        editingBefore = (TextItem) item.copy();
        editingPage = pageIdx;
        editingNew = isNew;
        if (!isNew) {
            canvas.textStyle = item.style;
            canvas.textSizeUnits = (int) item.size;
        }
        item.hidden = true;
        canvas.getNote().pages.get(pageIdx).touch();
        canvas.invalidate();

        textEdit = new TextBox(this);
        textEdit.setBackground(null);
        textEdit.setPadding(0, 0, 0, 0);
        textEdit.setGravity(Gravity.TOP | Gravity.START);
        textEdit.setText(item.styledText(canvas::shownColor), TextView.BufferType.EDITABLE);
        textEdit.setTextColor(canvas.shownColor(item.color));
        textEdit.setTypeface(TextItem.typeface(item.style));
        textEdit.setPaintFlags((item.style & TextItem.UNDERLINE) != 0 ? textEdit.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG : textEdit.getPaintFlags() & ~Paint.UNDERLINE_TEXT_FLAG);
        textEdit.setIncludeFontPadding(item.lineStep <= 0);
        textEdit.addTextChangedListener(new TextWatcher() {
            int newlineAt = -1;
            boolean busy;
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                newlineAt = (!busy && c == 1 && b == 0 && a < s.length() && s.charAt(a) == '\n') ? a : -1;
            }
            public void afterTextChanged(Editable e) {
                if (newlineAt >= 0 && !busy) {
                    busy = true;
                    continueList(e, newlineAt);
                    busy = false;
                    newlineAt = -1;
                }
                if (editingText != null) editingText.text = e.toString();
                if ((canvas.textStyle & TextItem.HIGHLIGHT) != 0) applyEditorLook();
                handler.post(EditorActivity.this::keepCaretVisible);
            }
        });
        stage.addView(textEdit, new FrameLayout.LayoutParams(-2, -2));
        positionTextEdit();
        textEdit.requestFocus();
        textEdit.setSelection(textEdit.getText().length());
        handler.postDelayed(() -> {
            if (textEdit == null) return;
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.showSoftInput(textEdit, InputMethodManager.SHOW_IMPLICIT);
        }, 120);

        // barra di formattazione agganciata sopra la tastiera
        textBar = new LinearLayout(this);
        textBar.setBackgroundColor(Ui.SURFACE);
        textBar.setElevation(dp(8));
        textBar.setGravity(Gravity.CENTER_VERTICAL);
        stage.addView(textBar, new FrameLayout.LayoutParams(-1, dp(52), Gravity.BOTTOM));
        refreshTextBar();
        applyEditorLook();
        if (pageCol != null) pageCol.setVisibility(View.GONE);
        handler.postDelayed(this::keepCaretVisible, 400);
        textHandle = buildTextHandle();
        stage.addView(textHandle, new FrameLayout.LayoutParams(dp(28), dp(44)));
        positionTextEdit();
        refreshSwatches();
    }

    /** Ricostruisce la barra del testo con lo stato attuale (carattere, grandezza, colore, stili). */
    private void refreshTextBar() {
        if (textBar == null) return;
        textBar.removeAllViews();
        textToggles.clear();
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), 0, dp(8), 0);
        int st = canvas.textStyle;

        // carattere
        TextView font = Ui.text(this, TextItem.FONT_NAMES[Math.min(TextItem.FONT_NAMES.length - 1, (st >> 8) & 15)], 14, Ui.INK);
        font.setTypeface(TextItem.typeface(st & TextItem.FONT_MASK));
        font.setGravity(Gravity.CENTER_VERTICAL);
        font.setPadding(dp(12), 0, dp(8), 0);
        font.setMinWidth(dp(120));
        font.setBackground(Ui.round(Ui.BG, dp(10)));
        font.setCompoundDrawablesRelative(null, null, iconDrawable("chevron_down", Ui.MUTED, dp(18)), null);
        font.setCompoundDrawablePadding(dp(4));
        font.setOnClickListener(v -> {
            LinearLayout box = menuBox();
            final PopupWindow[] pw = new PopupWindow[1];
            int cur = (canvas.textStyle >> 8) & 15;
            for (int i = 0; i < TextItem.FONT_NAMES.length; i++) {
                final int ff = i;
                View r = menuRow(null, TextItem.FONT_NAMES[i], null, cur == i, x -> {
                    if (pw[0] != null) pw[0].dismiss();
                    canvas.textStyle = (canvas.textStyle & ~TextItem.FONT_MASK) | (ff << 8);
                    applyTextStyleToEditing();
                    refreshOptions();
                });
                ((TextView) r.findViewWithTag("title")).setTypeface(TextItem.typeface(ff << 8));
                box.addView(r);
            }
            pw[0] = showMenu(v, box, 220);
        });
        row.addView(font, new LinearLayout.LayoutParams(-2, dp(40)));
        row.addView(space(8));

        // grandezza in punti
        LinearLayout size = new LinearLayout(this);
        size.setGravity(Gravity.CENTER_VERTICAL);
        size.setBackground(Ui.round(Ui.BG, dp(10)));
        IconButton minus = icon("minus", v -> stepTextSize(-1));
        minus.setContentDescription("Testo più piccolo");
        size.addView(minus);
        int[] sr = textRange();
        float shownSize = sr != null && editingText != null ? editingText.size * sizeFactorAt(sr[0]) : canvas.textSizeUnits;
        TextView pt = Ui.text(this, String.valueOf(Math.round(shownSize * PT_PER_UNIT)), 14, Ui.INK);
        pt.setTypeface(Ui.MEDIUM);
        pt.setGravity(Gravity.CENTER);
        pt.setMinWidth(dp(32));
        size.addView(pt);
        IconButton plus = icon("plus", v -> stepTextSize(1));
        plus.setContentDescription("Testo più grande");
        size.addView(plus);
        row.addView(size, new LinearLayout.LayoutParams(-2, dp(40)));
        row.addView(space(8));

        // colore
        row.addView(swatch(canvas.penColor, false, v -> showPalette(v, this::setCurrentColor), null));
        row.addView(textBarSep());

        textToggle(row, "bold", TextItem.BOLD, "Grassetto");
        textToggle(row, "italic", TextItem.ITALIC, "Corsivo");
        textToggle(row, "underline", TextItem.UNDERLINE, "Sottolineato");
        textToggle(row, "strike", TextItem.STRIKE, "Barrato");
        textToggle(row, "highlighter", TextItem.HIGHLIGHT, "Evidenzia");
        row.addView(textBarSep());

        String cur = currentListType();
        textListButton(row, "checklist", "☐ ", cur, "Lista di controllo");
        textListButton(row, "bullets", "• ", cur, "Elenco puntato");
        textListButton(row, "numbers", "1. ", cur, "Elenco numerato");
        row.addView(textBarSep());
        IconButton in = icon("indent", v -> indentLines(true));
        in.setContentDescription("Aumenta rientro");
        row.addView(in);
        IconButton out = icon("outdent", v -> indentLines(false));
        out.setContentDescription("Riduci rientro");
        row.addView(out);
        row.addView(textBarSep());
        int al = (st >> TextItem.ALIGN_SHIFT) & 3;
        IconButton align = icon(al == 1 ? "align_center" : al == 2 ? "align_right" : "align_left", v -> {
            int n = (((canvas.textStyle >> TextItem.ALIGN_SHIFT) & 3) + 1) % 3;
            canvas.textStyle = (canvas.textStyle & ~TextItem.ALIGN_MASK) | (n << TextItem.ALIGN_SHIFT);
            applyTextStyleToEditing();
        });
        align.setContentDescription("Allineamento");
        row.addView(align);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(row);
        textBar.addView(hs, new LinearLayout.LayoutParams(0, -1, 1f));
        View sep = new View(this);
        sep.setBackgroundColor(Ui.LINE);
        textBar.addView(sep, new LinearLayout.LayoutParams(1, dp(28)));
        IconButton done = icon("check", v -> commitText());
        done.setContentDescription("Fatto");
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.setMargins(dp(4), 0, dp(8), 0);
        textBar.addView(done, dl);
    }

    private static final float PT_PER_UNIT = 0.595f;

    private void stepTextSize(int dir) {
        int[] r = editingText != null ? textRange() : null;
        if (r != null) {
            // solo la parte scelta: grandezza relativa a quella della casella
            float base = editingText.size;
            int cur = Math.round(base * sizeFactorAt(r[0]) * PT_PER_UNIT);
            int npt = Math.max(6, Math.min(96, cur + dir));
            float f = npt / PT_PER_UNIT / base;
            Editable e = textEdit.getText();
            clearRun(e, TextItem.RUN_SIZE, r[0], r[1]);
            if (Math.abs(f - 1f) > 0.01f) addRun(e, TextItem.RUN_SIZE, Float.floatToIntBits(f), r[0], r[1]);
            refreshTextBar();
            positionTextEdit();
            handler.post(this::keepCaretVisible);
            return;
        }
        int pt = Math.round(canvas.textSizeUnits * PT_PER_UNIT) + dir;
        pt = Math.max(6, Math.min(96, pt));
        canvas.textSizeUnits = Math.max(10, Math.round(pt / PT_PER_UNIT));
        applyTextStyleToEditing();
    }

    private View textBarSep() {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(1, dp(28));
        lp.setMargins(dp(8), 0, dp(8), 0);
        v.setLayoutParams(lp);
        return v;
    }

    private void textToggle(LinearLayout row, String icon, int bit, String desc) {
        IconButton b = icon(icon, v -> toggleTextBit(bit));
        b.setActive(textBitActive(bit));
        b.setContentDescription(desc);
        textToggles.put(bit, b);
        row.addView(b);
    }

    // ------------------------------------------------------------ formattazione di una parte del testo
    // Con una selezione (o il cursore dentro una parola) grassetto, corsivo, sottolineato, barrato,
    // evidenziato, colore e grandezza valgono solo per quella parte; senza, per tutta la casella.

    private final android.util.SparseArray<IconButton> textToggles = new android.util.SparseArray<>();

    /** Casella di testo che non scorre mai al suo interno: cresce con il testo e resta ferma sul foglio. */
    private final class TextBox extends EditText {
        TextBox(android.content.Context c) { super(c); setVerticalScrollBarEnabled(false); setHorizontallyScrolling(false); }

        @Override protected void onMeasure(int w, int h) {
            super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        }

        @Override public void scrollTo(int x, int y) { super.scrollTo(0, 0); }

        @Override protected void onSelectionChanged(int s, int e) {
            super.onSelectionChanged(s, e);
            if (textBar != null) updateTextToggles();
        }
    }

    /** Parte del testo su cui agire: la selezione o la parola col cursore dentro; null = tutta la casella. */
    private int[] textRange() {
        if (textEdit == null) return null;
        Editable e = textEdit.getText();
        int a = Math.min(textEdit.getSelectionStart(), textEdit.getSelectionEnd());
        int b = Math.max(textEdit.getSelectionStart(), textEdit.getSelectionEnd());
        if (a < 0) return null;
        if (b > a) return new int[]{a, b};
        int s = a, en = a;
        while (s > 0 && Character.isLetterOrDigit(e.charAt(s - 1))) s--;
        while (en < e.length() && Character.isLetterOrDigit(e.charAt(en))) en++;
        return s < a && en > a ? new int[]{s, en} : null;
    }

    private boolean textBitActive(int bit) {
        if ((canvas.textStyle & bit) != 0) return true;
        int[] r = textRange();
        return r != null && rangeHas(textEdit.getText(), bit, r[0], r[1]);
    }

    private void updateTextToggles() {
        for (int i = 0; i < textToggles.size(); i++) textToggles.valueAt(i).setActive(textBitActive(textToggles.keyAt(i)));
    }

    private void toggleTextBit(int bit) {
        int[] r = textRange();
        if (r == null || editingText == null) { canvas.textStyle ^= bit; applyTextStyleToEditing(); return; }
        Editable e = textEdit.getText();
        if ((canvas.textStyle & bit) != 0) {
            // era su tutta la casella: diventa un pezzo, così lo si può togliere solo da una parte
            canvas.textStyle &= ~bit;
            addRun(e, bit, 0, 0, e.length());
        }
        boolean on = rangeHas(e, bit, r[0], r[1]);
        clearRun(e, bit, r[0], r[1]);
        if (!on) addRun(e, bit, 0, r[0], r[1]);
        applyTextStyleToEditing();
    }

    /** Vero se ogni carattere di [a, b) ha già quel tipo di formattazione. */
    private static boolean rangeHas(android.text.Spanned e, int kind, int a, int b) {
        if (b <= a) return false;
        boolean[] cov = new boolean[b - a];
        for (TextItem.RunSpan sp : e.getSpans(a, b, TextItem.RunSpan.class)) {
            if (sp.kind != kind) continue;
            int s = Math.max(a, e.getSpanStart(sp)), en = Math.min(b, e.getSpanEnd(sp));
            for (int i = s; i < en; i++) cov[i - a] = true;
        }
        for (boolean c : cov) if (!c) return false;
        return true;
    }

    /** Toglie quel tipo di formattazione da [a, b), spezzando i pezzi che escono dai bordi. */
    private static void clearRun(Editable e, int kind, int a, int b) {
        for (TextItem.RunSpan sp : e.getSpans(a, b, TextItem.RunSpan.class)) {
            if (sp.kind != kind) continue;
            int s = e.getSpanStart(sp), en = e.getSpanEnd(sp);
            if (en <= a || s >= b) continue;
            e.removeSpan(sp);
            if (s < a) e.setSpan(new TextItem.RunSpan(sp.kind, sp.value, sp.shown), s, a, android.text.Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
            if (en > b) e.setSpan(new TextItem.RunSpan(sp.kind, sp.value, sp.shown), b, en, android.text.Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
        }
    }

    private void addRun(Editable e, int kind, int value, int a, int b) {
        if (b <= a) return;
        int shown = kind == TextItem.RUN_COLOR ? canvas.shownColor(value) : -1;
        e.setSpan(new TextItem.RunSpan(kind, value, shown), a, b, android.text.Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
    }

    /** Fattore di grandezza del pezzo in cui cade la posizione (1 = come la casella). */
    private float sizeFactorAt(int pos) {
        Editable e = textEdit.getText();
        float f = 1f;
        for (TextItem.RunSpan sp : e.getSpans(pos, Math.min(e.length(), pos + 1), TextItem.RunSpan.class))
            if (sp.kind == TextItem.RUN_SIZE && e.getSpanStart(sp) <= pos && e.getSpanEnd(sp) > pos) f = sp.factor();
        return f;
    }

    private void textListButton(LinearLayout row, String icon, String prefix, String cur, String desc) {
        IconButton b = icon(icon, v -> toggleList(prefix));
        boolean on = cur != null && (prefix.equals(cur)
                || (prefix.equals("☐ ") && cur.equals("☑ "))
                || (prefix.equals("1. ") && cur.matches("\\d+\\. ")));
        b.setActive(on);
        b.setContentDescription(desc);
        row.addView(b);
    }

    private static final java.util.regex.Pattern LIST_PREFIX = java.util.regex.Pattern.compile("^( *)(☐ |☑ |• |\\d+\\. )?");

    private String currentListType() {
        if (textEdit == null) return null;
        String t = textEdit.getText().toString();
        int pos = Math.max(0, Math.min(t.length(), textEdit.getSelectionStart()));
        int ls = t.lastIndexOf('\n', pos - 1) + 1;
        java.util.regex.Matcher m = LIST_PREFIX.matcher(t.substring(ls));
        return m.find() ? m.group(2) : null;
    }

    /** Attiva o toglie una lista sulle righe selezionate. */
    private void toggleList(String prefix) {
        if (textEdit == null) return;
        Editable e = textEdit.getText();
        String t = e.toString();
        int s0 = Math.max(0, Math.min(textEdit.getSelectionStart(), textEdit.getSelectionEnd()));
        int s1 = Math.max(0, Math.max(textEdit.getSelectionStart(), textEdit.getSelectionEnd()));
        int ls = t.lastIndexOf('\n', s0 - 1) + 1;
        int le = t.indexOf('\n', s1);
        if (le < 0) le = t.length();
        String[] lines = t.substring(ls, le).split("\n", -1);
        boolean numbered = prefix.equals("1. ");
        boolean all = true;
        for (String l : lines) {
            java.util.regex.Matcher m = LIST_PREFIX.matcher(l);
            m.find();
            String g = m.group(2);
            boolean same = g != null && (numbered ? g.matches("\\d+\\. ")
                    : prefix.equals("☐ ") ? (g.equals("☐ ") || g.equals("☑ ")) : g.equals(prefix));
            if (!same) all = false;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            java.util.regex.Matcher m = LIST_PREFIX.matcher(lines[i]);
            m.find();
            String indent = m.group(1), rest = lines[i].substring(m.end());
            if (i > 0) sb.append('\n');
            sb.append(indent);
            if (!all) sb.append(numbered ? (i + 1) + ". " : prefix);
            sb.append(rest);
        }
        e.replace(ls, le, sb.toString());
        textEdit.setSelection(Math.min(e.length(), ls + sb.length()));
        refreshTextBar();
    }

    /** Andando a capo dentro una lista la continua; su una voce vuota la chiude. */
    private void continueList(Editable e, int nl) {
        String t = e.toString();
        int ls = t.lastIndexOf('\n', nl - 1) + 1;
        String prev = t.substring(ls, nl);
        java.util.regex.Matcher m = LIST_PREFIX.matcher(prev);
        m.find();
        String g = m.group(2);
        if (g == null) {
            if (m.group(1).length() > 0) e.insert(nl + 1, m.group(1));
            return;
        }
        if (prev.substring(m.end()).trim().isEmpty()) {
            // voce vuota: la lista finisce
            e.replace(ls, nl + 1, m.group(1));
            return;
        }
        String next = g.matches("\\d+\\. ") ? (Integer.parseInt(g.substring(0, g.length() - 2)) + 1) + ". "
                : g.equals("☑ ") ? "☐ " : g;
        e.insert(nl + 1, m.group(1) + next);
    }

    private void indentLines(boolean in) {
        if (textEdit == null) return;
        Editable e = textEdit.getText();
        String t = e.toString();
        int s0 = Math.max(0, Math.min(textEdit.getSelectionStart(), textEdit.getSelectionEnd()));
        int s1 = Math.max(0, Math.max(textEdit.getSelectionStart(), textEdit.getSelectionEnd()));
        int ls = t.lastIndexOf('\n', s0 - 1) + 1;
        int le = t.indexOf('\n', s1);
        if (le < 0) le = t.length();
        String[] lines = t.substring(ls, le).split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append('\n');
            String l = lines[i];
            if (in) sb.append("    ").append(l);
            else {
                int k = 0;
                while (k < 4 && k < l.length() && l.charAt(k) == ' ') k++;
                sb.append(l.substring(k));
            }
        }
        e.replace(ls, le, sb.toString());
        textEdit.setSelection(Math.min(e.length(), ls + sb.length()));
    }

    /** Applica alla casella in modifica gli stili che l'EditText può mostrare da sola. */
    private void applyEditorLook() {
        if (textEdit == null) return;
        int st = canvas.textStyle;
        int flags = textEdit.getPaintFlags();
        flags = (st & TextItem.UNDERLINE) != 0 ? flags | Paint.UNDERLINE_TEXT_FLAG : flags & ~Paint.UNDERLINE_TEXT_FLAG;
        flags = (st & TextItem.STRIKE) != 0 ? flags | Paint.STRIKE_THRU_TEXT_FLAG : flags & ~Paint.STRIKE_THRU_TEXT_FLAG;
        textEdit.setPaintFlags(flags);
        int al = (st >> TextItem.ALIGN_SHIFT) & 3;
        textEdit.setGravity(Gravity.TOP | (al == 1 ? Gravity.CENTER_HORIZONTAL : al == 2 ? Gravity.END : Gravity.START));
        Editable e = textEdit.getText();
        for (android.text.style.BackgroundColorSpan sp : e.getSpans(0, e.length(), android.text.style.BackgroundColorSpan.class)) e.removeSpan(sp);
        if ((st & TextItem.HIGHLIGHT) != 0 && e.length() > 0)
            e.setSpan(new android.text.style.BackgroundColorSpan(canvas.shownColor(TextItem.HIGHLIGHT_COLOR)), 0, e.length(),
                    android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE);
    }

    /** Se la riga in cui si scrive finisce sotto la barra o la tastiera, sposta il foglio. */
    private void keepCaretVisible() {
        if (textEdit == null || textEdit.getLayout() == null) return;
        android.text.Layout l = textEdit.getLayout();
        int line = l.getLineForOffset(Math.max(0, textEdit.getSelectionEnd()));
        float caretBottom = textEdit.getTranslationY() + l.getLineBottom(line);
        float limit = stage.getHeight() - dp(52) - dp(16);
        if (caretBottom > limit) { canvas.panBy(0, -(caretBottom - limit + dp(24))); return; }
        float caretTop = textEdit.getTranslationY() + l.getLineTop(line);
        if (caretTop < dp(8)) canvas.panBy(0, dp(8) - caretTop + dp(24));
    }

    private void applyTextStyleToEditing() {
        refreshSwatches();
        if (editingText == null || textEdit == null) return;
        editingText.style = canvas.textStyle;
        editingText.size = canvas.textSizeUnits;
        if (editingText.lineStep > 0) {
            Page pg = canvas.getNote().pages.get(editingPage);
            float[] lg = canvas.textGrid(pg);
            if (lg != null) editingText.snapToLines(lg[0], lg[1]);
        }
        applyEditorLook();
        refreshTextBar();
        textEdit.setTypeface(TextItem.typeface(editingText.style));
        positionTextEdit();
    }

    private View textHandle;

    /** Maniglia sul bordo destro della casella: trascinandola cambia la larghezza del testo. */
    private View buildTextHandle() {
        View h = new View(this) {
            final Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float cx = getWidth() / 2f, cy = getHeight() / 2f;
                pp.setStyle(Paint.Style.FILL);
                pp.setColor(Ui.SURFACE);
                c.drawRoundRect(new RectF(cx - dp(5), cy - dp(14), cx + dp(5), cy + dp(14)), dp(5), dp(5), pp);
                pp.setStyle(Paint.Style.STROKE);
                pp.setStrokeWidth(dp(1.5f));
                pp.setColor(Ui.ACCENT);
                c.drawRoundRect(new RectF(cx - dp(5), cy - dp(14), cx + dp(5), cy + dp(14)), dp(5), dp(5), pp);
            }
        };
        h.setContentDescription("Cambia la larghezza della casella");
        h.setOnTouchListener((v, e) -> {
            if (editingText == null) return false;
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE || e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                float s = canvas.getScale();
                PointF p = canvas.pageToScreen(editingPage, editingText.x, editingText.y);
                float stageX = e.getRawX() - stageOriginX();
                Page pg = canvas.getNote().pages.get(editingPage);
                editingText.w = Math.max(60, Math.min(pg.w - editingText.x, (stageX - p.x) / s));
                pg.touch();
                positionTextEdit();
            }
            return true;
        });
        return h;
    }

    private float stageOriginX() {
        int[] loc = new int[2];
        stage.getLocationOnScreen(loc);
        return loc[0];
    }

    private void positionTextEdit() {
        if (textEdit == null || editingText == null) return;
        float s = canvas.getScale();
        PointF p = canvas.pageToScreen(editingPage, editingText.x, editingText.y);
        if (editingText.lineStep > 0) {
            Paint tp = new Paint();
            tp.setTextSize(editingText.size);
            tp.setTypeface(TextItem.typeface(editingText.style));
            textEdit.setIncludeFontPadding(false);
            textEdit.setLineSpacing(editingText.lineExtra(tp) * s, 1f);
        } else {
            textEdit.setIncludeFontPadding(true);
            textEdit.setLineSpacing(0, 1f);
        }
        if (textHandle != null) {
            textHandle.setTranslationX(p.x + editingText.w * s - dp(14));
            textHandle.setTranslationY(p.y + Math.max(0, textEdit.getHeight() / 2f - dp(22)));
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) textEdit.getLayoutParams();
        lp.width = (int) (editingText.w * s);
        lp.height = FrameLayout.LayoutParams.WRAP_CONTENT;
        textEdit.setLayoutParams(lp);
        textEdit.setMinHeight((int) (editingText.size * 1.4f * s));
        textEdit.setTextSize(TypedValue.COMPLEX_UNIT_PX, editingText.size * s);
        textEdit.setTranslationX(p.x);
        textEdit.setTranslationY(p.y);

    }

    private void commitText() {
        if (editingText == null) return;
        TextItem it = editingText;
        editingText = null;
        if (textEdit != null) {
            it.text = textEdit.getText().toString();
            it.setRuns(TextItem.runsOf(textEdit.getText()));
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.hideSoftInputFromWindow(textEdit.getWindowToken(), 0);
            stage.removeView(textEdit);
            textEdit = null;
        }
        if (textBar != null) { stage.removeView(textBar); textBar = null; }
        if (textHandle != null) { stage.removeView(textHandle); textHandle = null; }
        if (pageCol != null) pageCol.setVisibility(View.VISIBLE);
        canvas.finishText(editingPage, it, editingNew, editingBefore);
    }

    // ======================================================================= immagini

    private static final int REQ_SCAN = 14;

    private void showInsertMenu(View anchor) {
        LinearLayout box = menuBox();
        final PopupWindow[] pw = new PopupWindow[1];
        box.addView(menuRow("diagram", "Mappa o diagramma", "Con blocchi pronti, basi da cui partire" + (DiagramAI.available() ? " o con l'IA" : ""), false,
                v -> { if (pw[0] != null) pw[0].dismiss(); openDiagram(null, null); }));
        java.util.List<Plugins.Element> els = Plugins.elements(this);
        if (!els.isEmpty())
            box.addView(menuRow("blocks", "Elementi", "Tabelle, riquadri, frecce… dai plugin: si modificano come il resto della nota", false,
                    v -> { if (pw[0] != null) pw[0].dismiss(); showElements(anchor, els); }));
        java.util.List<Plugins.StudyTool> tools = Plugins.studyTools(this);
        if (!tools.isEmpty())
            box.addView(menuRow("sparkle", "Strumenti di studio", "Dai plugin: l'IA legge la pagina e scrive il risultato nella nota", false,
                    v -> { if (pw[0] != null) pw[0].dismiss(); showPluginTools(anchor, tools); }));
        box.addView(menuRow("image", "Immagine dalla galleria", null, false, v -> { if (pw[0] != null) pw[0].dismiss(); pickImage(); }));
        if (Ink.available(this))
            box.addView(menuRow("scan", "Scansiona documento", "Con la fotocamera, raddrizzato in automatico", false,
                    v -> { if (pw[0] != null) pw[0].dismiss(); DocScanner.start(this, REQ_SCAN); }));
        pw[0] = showMenu(anchor, box, 300);
    }

    /** Aggiunge le pagine scansionate come nuove pagine dopo quella corrente. */
    private void insertScannedPages(java.util.List<Uri> uris) {
        if (uris.isEmpty()) return;
        Ui.toast(this, "Inserisco " + uris.size() + (uris.size() == 1 ? " pagina" : " pagine"));
        final int after = canvas.currentPage();
        bg.execute(() -> {
            ArrayList<Page> pages = new ArrayList<>();
            for (Uri u : uris) {
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    String name = "scan_" + UUID.randomUUID() + ".jpg";
                    File dst = note.file(name);
                    NoteStore.copyStream(in, dst);
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(dst.getAbsolutePath(), o);
                    Page p = new Page();
                    p.template = Templates.BLANK;
                    p.paper = 0xFFFFFFFF;
                    p.w = Page.WIDTH;
                    p.h = Page.WIDTH * Math.max(1, o.outHeight) / Math.max(1f, o.outWidth);
                    ImageItem im = new ImageItem();
                    im.file = name; im.x = 0; im.y = 0; im.w = p.w; im.h = p.h;
                    p.items.add(im);
                    pages.add(p);
                } catch (Exception e) { e.printStackTrace(); }
            }
            runOnUiThread(() -> {
                int at = after;
                for (Page p : pages) { canvas.addPageAfter(at, p); at++; }
            });
        });
    }

    private void pickImage() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(i, "Inserisci immagine"), REQ_IMAGE);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DIAGRAM) {
            boolean ok = res == RESULT_OK && data != null && data.getStringExtra("file") != null;
            if (fromNewDiagram) {
                fromNewDiagram = false;
                if (!ok) {
                    // mappa annullata: la nota creata apposta è vuota e non serve
                    boolean empty = true;
                    for (Page p : note.pages) if (!p.items.isEmpty()) { empty = false; break; }
                    if (empty) { discardNote = true; finish(); }
                    return;
                }
                canvas.insertImage(data.getStringExtra("file"), data.getIntExtra("w", 1), data.getIntExtra("h", 1));
                canvas.clearSelection();
                finish();
                return;
            }
            if (!ok) return;
            String file = data.getStringExtra("file");
            int w = data.getIntExtra("w", 1), h = data.getIntExtra("h", 1);
            String old = data.getStringExtra("oldFile");
            selectTool(CanvasView.TOOL_LASSO);
            if (old != null) canvas.replaceDiagram(old, file, w, h);
            else canvas.insertImage(file, w, h);
            return;
        }
        if (req == REQ_SCAN) {
            if (res == RESULT_OK && data != null) insertScannedPages(DocScanner.pagesFromResult(data));
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_IMAGE) {
            final String name = "img_" + UUID.randomUUID() + ".jpg";
            final File dst = note.file(name);
            bg.execute(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    NoteStore.copyStream(in, dst);
                    Bitmap b = PdfTools.loadImage(dst, 2048);
                    if (b == null) throw new Exception("Formato non supportato");
                    int w = b.getWidth(), h = b.getHeight();
                    runOnUiThread(() -> { selectTool(CanvasView.TOOL_LASSO); canvas.insertImage(name, w, h); });
                } catch (Exception e) {
                    runOnUiThread(() -> Ui.toast(this, "Impossibile inserire l'immagine"));
                }
            });
        } else if (req == REQ_SAVE_PDF) {
            exportPdfTo(uri);
        }
    }

    // ======================================================================= plugin

    /** Elementi dei plugin: anteprime; quello scelto diventa tratti e caselle di testo nella pagina, già selezionati. */
    private void showElements(View anchor, java.util.List<Plugins.Element> els) {
        LinearLayout box = menuBox();
        box.addView(menuHeading("Elementi"));
        final PopupWindow[] pw = new PopupWindow[1];
        int paper = note.pages.get(Math.min(canvas.currentPage(), note.pages.size() - 1)).paper;
        GridLayout g = new GridLayout(this);
        g.setColumnCount(3);
        g.setPadding(dp(8), dp(4), dp(8), dp(4));
        for (Plugins.Element e : els) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(6), dp(6), dp(6), dp(8));
            card.setBackground(Ui.ripple(null, Ui.round(0x00000000, dp(12))));
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageBitmap(elementPreview(e, paper, dp(120), dp(84)));
            iv.setBackground(Ui.outline(paper, Ui.LINE, Math.max(1, dp(1)), dp(8)));
            iv.setClipToOutline(true);
            card.addView(iv, new LinearLayout.LayoutParams(dp(120), dp(84)));
            TextView name = Ui.text(this, e.name, 14, Ui.INK);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.setPadding(0, dp(4), 0, 0);
            card.addView(name, new LinearLayout.LayoutParams(dp(120), -2));
            TextView src = Ui.text(this, e.source, 12, Ui.MUTED);
            src.setSingleLine(true);
            src.setEllipsize(android.text.TextUtils.TruncateAt.END);
            card.addView(src, new LinearLayout.LayoutParams(dp(120), -2));
            card.setContentDescription(e.name + (e.description.isEmpty() ? "" : ". " + e.description));
            card.setOnClickListener(v -> {
                if (pw[0] != null) pw[0].dismiss();
                insertElement(e);
            });
            g.addView(card);
        }
        box.addView(g);
        pw[0] = showMenu(anchor, box, 3 * 132 + 24);
    }

    private android.graphics.Bitmap elementPreview(Plugins.Element e, int paper, int w, int h) {
        PluginElements.Built b = PluginElements.build(e.json, Templates.isDark(paper) ? 0xFFFFFFFF : 0xFF1B1B1F);
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(paper);
        Page tmp = new Page();
        tmp.w = b.w; tmp.h = b.h; tmp.paper = paper;
        tmp.items.addAll(b.items);
        float pad = dp(8), k = Math.min((w - 2 * pad) / Math.max(1f, b.w), (h - 2 * pad) / Math.max(1f, b.h));
        c.translate((w - b.w * k) / 2f, (h - b.h * k) / 2f);
        c.scale(k, k);
        Renderer.drawItems(c, tmp, f -> null, null);
        return bmp;
    }

    private void insertElement(Plugins.Element e) {
        commitText();
        PluginElements.Built b = PluginElements.build(e.json, canvas.penColor);
        if (b.items.isEmpty()) { Ui.toast(this, "Elemento vuoto"); return; }
        selectTool(CanvasView.TOOL_LASSO);
        canvas.insertItems(b.items, b.w, b.h);
    }

    /** Strumenti di studio dei plugin: il testo finisce nella pagina, le mappe si aprono nell'editor delle mappe. */
    private void showPluginTools(View anchor, java.util.List<Plugins.StudyTool> tools) {
        Sheet s = new Sheet(this).heading("Strumenti di studio");
        for (Plugins.StudyTool t : tools) {
            boolean map = "diagram".equals(t.output);
            String sub = (t.description.isEmpty() ? (map ? "Crea una mappa" : "Scrive nella nota") : t.description) + " · " + t.source;
            s.item(map ? "diagram" : "sparkle", t.name, sub, false, false, () -> {
                if (map) openDiagram(null, null, t.name);
                else DiagramAI.ready(this, true, () -> runPluginTool(t));
            });
        }
        s.show(anchor);
    }

    private void runPluginTool(Plugins.StudyTool tool) {
        commitText();
        saveNow();
        final int pi = Math.min(canvas.currentPage(), note.pages.size() - 1);
        final java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean(false);
        LinearLayout pb = new LinearLayout(this);
        pb.setGravity(Gravity.CENTER_VERTICAL);
        pb.setPadding(dp(24), dp(24), dp(24), dp(16));
        pb.addView(new android.widget.ProgressBar(this), new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView msg = Ui.text(this, tool.name + "…", 16, Ui.INK);
        msg.setPadding(dp(16), 0, 0, 0);
        pb.addView(msg);
        AlertDialog dlg = new AlertDialog.Builder(this).setView(pb).setCancelable(false)
                .setNegativeButton("Annulla", (d, w) -> cancel.set(true)).show();
        new Thread(() -> {
            String out = null, err = null;
            try {
                NoteContext.Pages pages = NoteContext.render(note, pi, pi);
                Gemini.Request r = new Gemini.Request();
                r.system = StudyTools.SYSTEM;
                r.effort = Gemini.MEDIUM;
                Gemini.Turn turn = new Gemini.Turn("user");
                NoteContext.addTo(turn, note, pages);
                turn.text("Compito: " + tool.prompt + "\n\nScrivi solo il risultato da mettere nella nota, senza preamboli né "
                        + "commenti finali. Testo semplice: titoletti su una riga, elenchi con il trattino.");
                r.turns.add(turn);
                out = Gemini.generate(this, r);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final String res = out, fail = err;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                dlg.dismiss();
                if (cancel.get()) return;
                if (fail != null || res == null || res.trim().isEmpty()) {
                    Ui.toast(this, fail != null ? "Non riuscito: " + fail : "Nessuna risposta");
                    return;
                }
                insertAiText(res, pi);
            });
        }, "plugin-tool").start();
    }

    /** Testo dell'IA nella nota: se è corto in una casella sulla pagina, se è lungo su pagine a righe nuove dopo quella. */
    private void insertAiText(String markdown, int pi) {
        String plain = Markdown.plain(markdown).trim();
        if (plain.isEmpty()) return;
        if (note.whiteboard || plain.length() <= 700) {
            selectTool(CanvasView.TOOL_LASSO);
            canvas.insertPlainText(plain);
            return;
        }
        java.util.List<Page> pages = StudyTools.textPages(markdown, () -> {
            Page p = note.newPage();
            p.template = Templates.LINES;
            return p;
        });
        int at = pi;
        for (Page p : pages) { canvas.addPageAfter(at, p); at++; }
        Ui.toast(this, pages.size() == 1 ? "Aggiunta una pagina dopo questa" : "Aggiunte " + pages.size() + " pagine dopo questa");
    }

    // ======================================================================= mappe

    /** Apre l'editor delle mappe: nuova (diagramId null) o da modificare. */
    void openDiagram(String diagramId, String oldFile) { openDiagram(diagramId, oldFile, null); }

    /** pluginTool: nome di uno strumento di studio dei plugin con cui creare subito la mappa con l'IA. */
    void openDiagram(String diagramId, String oldFile, String pluginTool) {
        commitText();
        saveNow();
        Intent i = new Intent(this, DiagramActivity.class);
        i.putExtra("dir", note.dir.getAbsolutePath());
        i.putExtra("noteId", note.id);
        i.putExtra("page", canvas.currentPage());
        if (diagramId != null) i.putExtra("diagramId", diagramId);
        if (oldFile != null) i.putExtra("oldFile", oldFile);
        if (pluginTool != null) { i.putExtra("ai", true); i.putExtra("pluginTool", pluginTool); }
        if (getIntent().getBooleanExtra("newDiagram", false)) {
            i.putExtra("ai", getIntent().getBooleanExtra("diagramAi", false));
            getIntent().removeExtra("newDiagram");
        }
        startActivityForResult(i, REQ_DIAGRAM);
    }

    private void editSelectedDiagram() {
        ImageItem im = canvas.selectedDiagram();
        if (im == null) return;
        String id = Diagram.idFromImage(im.file);
        if (!new File(note.dir, Diagram.jsonName(id)).exists()) { Ui.toast(this, "Questa mappa non si può più modificare"); return; }
        openDiagram(id, im.file);
    }

    // ======================================================================= esportazione

    /** Sceglie dove salvare il PDF della nota. */
    private void savePdfAs() {
        saveNow();
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_TITLE, safeName(note.title) + ".pdf");
        startActivityForResult(i, REQ_SAVE_PDF);
    }

    private static String safeName(String s) {
        String r = s.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return r.isEmpty() ? "Nota" : r;
    }

    private void sharePdf() {
        commitText();
        Ui.toast(this, "Preparo il PDF…");
        final File out = new File(ShareProvider.shareDir(this), safeName(note.title) + ".pdf");
        try {
            OutputStream os = new FileOutputStream(out);
            PdfTools.exportPdf(this, note, os);
            os.close();
            Intent s = new Intent(Intent.ACTION_SEND);
            s.setType("application/pdf");
            s.putExtra(Intent.EXTRA_STREAM, ShareProvider.uriFor(this, out));
            s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(s, "Condividi PDF"));
        } catch (Exception e) {
            Ui.toast(this, "Esportazione non riuscita: " + e.getMessage());
        }
    }

    private void exportPdfTo(Uri uri) {
        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
            PdfTools.exportPdf(this, note, os);
            Ui.toast(this, "PDF salvato");
        } catch (Exception e) {
            Ui.toast(this, "Esportazione non riuscita: " + e.getMessage());
        }
    }

    private void sharePageImage() {
        commitText();
        int pi = canvas.currentPage();
        Page p = note.pages.get(pi);
        Bitmap b;
        if (note.whiteboard) {
            // lavagna: solo la zona scritta, con il modello sotto
            RectF area = null;
            for (Item it : p.items) { if (area == null) area = new RectF(it.bounds()); else area.union(it.bounds()); }
            if (area == null) area = new RectF(p.w / 2 - 500, p.h / 2 - 700, p.w / 2 + 500, p.h / 2 + 700);
            area.inset(-80, -80);
            float sc = Math.min(2.4f, 4096f / Math.max(area.width(), area.height()));
            b = Bitmap.createBitmap(Math.max(1, (int) (area.width() * sc)), Math.max(1, (int) (area.height() * sc)), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.scale(sc, sc);
            c.translate(-area.left, -area.top);
            Paint bgp = new Paint();
            bgp.setColor(p.paper);
            c.drawRect(area, bgp);
            Templates.drawRegion(c, p.template, p.paper, area);
            Renderer.drawItems(c, p, f -> PdfTools.loadImage(note.file(f), 2048), null);
        } else {
            int w = 2000, h = (int) (w * p.h / p.w);
            b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.scale(w / p.w, w / p.w);
            Bitmap pdfBg = (p.pdfIndex >= 0 && pdf != null) ? PdfTools.renderPdfPage(pdf, p.pdfIndex, w) : null;
            Renderer.drawPage(c, p, pdfBg, f -> PdfTools.loadImage(note.file(f), 2048), null);
        }
        File out = new File(ShareProvider.shareDir(this), safeName(note.title) + " - pagina " + (pi + 1) + ".png");
        try (OutputStream os = new FileOutputStream(out)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, os);
            Intent s = new Intent(Intent.ACTION_SEND);
            s.setType("image/png");
            s.putExtra(Intent.EXTRA_STREAM, ShareProvider.uriFor(this, out));
            s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(s, "Condividi pagina"));
        } catch (Exception e) {
            Ui.toast(this, "Esportazione non riuscita");
        }
    }

    private void shareAudio() {
        Note.Recording r = playing != null ? playing : note.recordings.get(note.recordings.size() - 1);
        File src = note.file(r.file);
        File out = new File(ShareProvider.shareDir(this), safeName(note.title) + " - registrazione " + r.id + ".m4a");
        try (InputStream in = new java.io.FileInputStream(src)) {
            NoteStore.copyStream(in, out);
            Intent s = new Intent(Intent.ACTION_SEND);
            s.setType("audio/mp4");
            s.putExtra(Intent.EXTRA_STREAM, ShareProvider.uriFor(this, out));
            s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(s, "Condividi registrazione"));
        } catch (Exception e) {
            Ui.toast(this, "Impossibile condividere l'audio");
        }
    }

    // ======================================================================= menu "altro"

    // ----------------------------------------------------------------- menu a comparsa

    private LinearLayout menuBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(4), dp(4), dp(4), dp(8));
        return box;
    }

    /**
     * Mostra un menu a comparsa largo widthDp, allineato al bordo dell'ancora più vicino al centro
     * e alto al massimo quanto lo spazio libero (oltre scorre).
     */
    private PopupWindow showMenu(View anchor, LinearLayout box, int widthDp) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(box);
        View decor = getWindow().getDecorView();
        int w = Math.min(dp(widthDp), decor.getWidth() - dp(16));
        sv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int[] loc = new int[2];
        anchor.getLocationInWindow(loc);
        int below = decor.getHeight() - (loc[1] + anchor.getHeight()) - dp(24);
        int above = loc[1] - dp(24);
        int h = Math.min(sv.getMeasuredHeight(), Math.max(dp(160), Math.max(below, above)));
        PopupWindow pw = new PopupWindow(sv, w, h, true);
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(8));
        pw.setBackgroundDrawable(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(16)));
        boolean right = loc[0] + anchor.getWidth() / 2 > decor.getWidth() / 2;
        pw.showAsDropDown(anchor, 0, dp(4), right ? Gravity.END : Gravity.START);
        return pw;
    }

    private TextView menuHeading(String s) {
        TextView t = Ui.text(this, s, 12, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(dp(12), dp(8), dp(12), dp(4));
        return t;
    }

    private View menuDivider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        lp.setMargins(dp(12), dp(4), dp(12), dp(4));
        v.setLayoutParams(lp);
        return v;
    }

    private android.graphics.drawable.Drawable menuRipple() { return menuRipple(10); }

    /** Increspatura al tocco con la maschera arrotondata come il controllo (radiusDp). */
    private android.graphics.drawable.Drawable menuRipple(int radiusDp) {
        return Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(radiusDp)));
    }

    /** Riga con icona, titolo, sottotitolo facoltativo e spunta a destra se attiva. */
    private View menuRow(String icon, String title, String sub, boolean on, View.OnClickListener l) {
        return menuItem(icon, title, sub, on, on ? Ui.ACCENT : Ui.INK, l);
    }

    /** Come menuRow, con il colore del testo scelto (es. Ui.DANGER per le azioni distruttive). icon può essere null. */
    private View menuItem(String icon, String title, String sub, boolean on, int color, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(48));
        r.setPadding(dp(12), dp(4), dp(12), dp(4));
        // menu con raggio 16 e margine 4: le righe hanno raggio 12
        if (on) r.setBackground(Ui.round(Ui.ACCENT_SOFT, dp(12)));
        r.setForeground(menuRipple(12));
        if (icon != null) {
            View ic = new View(this);
            int icCol = on ? Ui.ACCENT : color != Ui.INK ? color : Ui.MUTED;
            ic.setBackground(iconDrawable(icon, icCol, dp(18)));
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(18), dp(18));
            il.rightMargin = dp(12);
            r.addView(ic, il);
        }
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = Ui.text(this, title, 16, color);
        t.setTag("title");
        if (on) t.setTypeface(Ui.MEDIUM);
        texts.addView(t);
        if (sub != null) texts.addView(Ui.text(this, sub, 12, Ui.MUTED));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        if (on) {
            View ck = new View(this);
            ck.setBackground(iconDrawable("check", Ui.ACCENT, dp(18)));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(18), dp(18));
            cl.leftMargin = dp(8);
            r.addView(ck, cl);
        }
        r.setOnClickListener(l);
        r.setContentDescription(sub != null ? title + ", " + sub : title);
        r.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    /** Riga con titolo e interruttore a destra; tutta la riga è toccabile. */
    private View menuSwitch(String title, boolean on, java.util.function.Consumer<Boolean> cb) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(48));
        r.setPadding(dp(12), dp(4), dp(8), dp(4));
        r.setForeground(menuRipple(12));
        TextView t = Ui.text(this, title, 16, Ui.INK);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(on);
        sw.setClickable(false);
        sw.setFocusable(false);
        sw.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new android.content.res.ColorStateList(states, new int[]{Ui.ACCENT, Ui.dark ? 0xFFB8B8BE : 0xFFFAFAFA}));
        sw.setTrackTintList(new android.content.res.ColorStateList(states, new int[]{Ui.ACCENT, Ui.dark ? 0xFF5A5A62 : 0xFFB8B8BE}));
        r.addView(sw);
        r.setOnClickListener(v -> { sw.setChecked(!sw.isChecked()); cb.accept(sw.isChecked()); });
        r.setContentDescription(title);
        r.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    // ----------------------------------------------------------------- menu "tre pallini"

    private void showMoreMenu(View anchor) {
        LinearLayout box = menuBox();
        final PopupWindow[] pw = new PopupWindow[1];
        Runnable close = () -> { if (pw[0] != null) pw[0].dismiss(); };

        box.addView(menuRow("text", "Rinomina", note.title, false, v -> { close.run(); renameNote(); }));
        box.addView(menuDivider());
        box.addView(menuHeading("Studio"));
        box.addView(menuRow("checklist", "Assistente di studio", "Riassunti, flashcard, quiz e domande sulla nota", false, v -> { close.run(); openStudy(); }));

        box.addView(menuDivider());
        box.addView(menuHeading("Registrazione"));
        boolean rec = recorder != null;
        box.addView(menuItem(rec ? "stop" : "mic", rec ? "Ferma la registrazione" : "Registra audio",
                rec ? null : "L'audio resta legato a quello che scrivi", false, rec ? Ui.RECORD : Ui.INK,
                v -> { close.run(); toggleRecording(); }));
        if (!note.recordings.isEmpty() || playerOpen) {
            int n = note.recordings.size();
            box.addView(menuRow("play", playerOpen ? "Chiudi il riascolto" : "Riascolta",
                    n == 1 ? "1 registrazione" : n + " registrazioni", playerOpen, v -> { close.run(); togglePlayerBar(); }));
        }

        box.addView(menuDivider());
        box.addView(menuHeading(note.whiteboard ? "Lavagna" : "Pagina"));
        if (!note.whiteboard)
            box.addView(menuRow("pages", "Pagine", "Vai, aggiungi, sposta o elimina", false, v -> { close.run(); showPageManager(); }));
        box.addView(menuRow("paper", "Carta e modello", null, false, v -> { close.run(); showPaperDialog(); }));
        box.addView(menuRow("zoom", "Finestra di zoom", "Scrivi in grande in un riquadro in basso",
                zoomPanel.getVisibility() == View.VISIBLE, v -> { close.run(); toggleZoomPanel(); }));
        if (!note.whiteboard) {
            box.addView(menuSwitch("Scorrimento orizzontale", note.horizontal, on -> {
                note.horizontal = on;
                canvas.resetView();
                markDirty();
            }));
        }


        box.addView(menuDivider());
        box.addView(menuHeading("Dito e penna"));
        String[] fmTitle = {"Automatico", "Il dito disegna", "Solo penna"};
        String[] fmSub = {"Il dito disegna finché non usi la penna", "Dito e penna scrivono allo stesso modo", "Il dito scorre e fa lo zoom"};
        String[] fmIcon = {"hand", "pen", "pen"};
        for (int i = 0; i < fmTitle.length; i++) {
            final int m = i;
            box.addView(menuRow(fmIcon[i], fmTitle[i], fmSub[i], canvas.fingerMode == m, v -> {
                canvas.fingerMode = m; Settings.setFingerMode(this, m); close.run();
            }));
        }
        box.addView(menuSwitch("Sensibilità alla pressione", canvas.pressureOn, on -> { canvas.pressureOn = on; Settings.setPressure(this, on); refreshOptions(); }));

        box.addView(menuDivider());
        box.addView(menuHeading("Modifica"));
        box.addView(menuRow("paste", "Incolla", null, false, v -> { close.run(); if (CanvasView.hasClipboard()) canvas.paste(); else Ui.toast(this, "Appunti vuoti"); }));
        box.addView(menuRow("lasso", note.whiteboard ? "Seleziona tutto" : "Seleziona tutta la pagina", null, false, v -> { close.run(); selectTool(CanvasView.TOOL_LASSO); canvas.selectAllOnPage(); }));
        if (note.whiteboard) box.addView(menuRow("search", "Mostra tutti gli appunti", null, false, v -> { close.run(); canvas.showAllContent(); }));
        box.addView(menuRow("zoom", note.whiteboard ? "Riporta lo zoom al 100%" : "Adatta alla larghezza", null, false, v -> { close.run(); canvas.zoomReset(); }));

        box.addView(menuDivider());
        box.addView(menuRow("duplicate", "Apri un'altra nota affiancata", null, false, v -> { close.run(); openSideBySide(); }));
        box.addView(menuRow("settings", "Impostazioni", null, false, v -> { close.run(); startActivity(new Intent(this, SettingsActivity.class)); }));
        TextView g = Ui.text(this, "Due dita: annulla · Tre dita: ripeti · Pizzica: zoom · Tasto della penna: tienilo premuto per la gomma, un clic apre la tavolozza rapida", 12, Ui.FAINT);
        g.setPadding(dp(12), dp(8), dp(12), dp(4));
        box.addView(g);
        pw[0] = showMenu(anchor, box, 340);
    }

    /** Apre l'assistente di studio sulla nota e sulla pagina correnti. */
    private void openStudy() {
        commitText();
        saveNow(true);
        startActivity(new Intent(this, StudyActivity.class).putExtra("noteId", note.id).putExtra("page", canvas.currentPage()));
    }

    /** Apre un'altra nota nella finestra affiancata (schermo diviso di Android). */
    private void openSideBySide() {
        saveNow();
        ArrayList<Note> all = store.listNotes();
        ArrayList<Note> others = new ArrayList<>();
        for (Note n : all) if (!n.id.equals(note.id)) others.add(n);
        if (others.isEmpty()) { Ui.toast(this, "Non ci sono altre note"); return; }
        String[] names = new String[others.size()];
        for (int i = 0; i < names.length; i++) names[i] = others.get(i).title;
        new AlertDialog.Builder(this).setTitle("Apri accanto")
                .setItems(names, (d, w) -> {
                    Intent i = new Intent(this, EditorActivity.class).putExtra("noteId", others.get(w).id);
                    i.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
                    startActivity(i);
                }).show();
    }

    // ======================================================================= carta e pagine

    private void showPaperDialog() {
        final int cur = canvas.currentPage();
        final Page page = note.pages.get(cur);
        final boolean[] all = {note.whiteboard};
        LinearLayout box = vbox();
        if (!note.whiteboard) {
            LinearLayout scope = new LinearLayout(this);
            box.addView(scope);
            final Runnable[] rs = new Runnable[1];
            rs[0] = () -> {
                scope.removeAllViews();
                scope.addView(chip("Questa pagina", !all[0], v -> { all[0] = false; rs[0].run(); }));
                scope.addView(chip("Tutte le pagine", all[0], v -> { all[0] = true; rs[0].run(); }));
            };
            rs[0].run();
        }
        PaperPicker picker = new PaperPicker(this, page.template, page.paper, sizeIndexOf(page), !note.whiteboard && page.pdfIndex < 0, note.whiteboard);
        box.addView(picker, new LinearLayout.LayoutParams(-1, -2));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("Carta")
                .setView(sv)
                .setPositiveButton("Applica", (d, w) -> {
                    int t = picker.template(), pap = picker.paper(), si = picker.sizeIndex();
                    float[] sz = note.whiteboard ? new float[]{page.w, page.h} : Page.SIZES[si];
                    if (all[0]) {
                        for (Page p : note.pages) applyPaper(p, t, pap, note.whiteboard ? new float[]{p.w, p.h} : sz);
                        note.template = t; note.paper = pap; if (!note.whiteboard) note.sizeIndex = si;
                    } else {
                        applyPaper(page, t, pap, sz);
                        if (cur == note.pages.size() - 1) { note.template = t; note.paper = pap; note.sizeIndex = si; }
                    }
                    if (Templates.isDark(pap) && isDarkInk(canvas.penColor)) {
                        canvas.penColor = 0xFFF5F5F0;
                        canvas.penStyle = Templates.isBoard(pap) ? Stroke.CHALK : Stroke.BALLPOINT;
                        Ui.toast(this, Templates.isBoard(pap) ? "Lavagna: penna impostata su gesso bianco" : "Penna impostata su bianco");
                    }
                    canvas.layoutPages();
                    canvas.touchAllPages();
                    refreshSwatches();
                    markDirty();
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private static boolean isDarkInk(int c) { return Templates.isDark(c); }

    private void applyPaper(Page p, int template, int paper, float[] size) {
        p.template = template;
        p.paper = paper;
        if (p.pdfIndex < 0) { p.w = size[0]; p.h = size[1]; }
        p.touch();
    }

    private int sizeIndexOf(Page p) {
        for (int i = 0; i < Page.SIZES.length; i++) if (Math.abs(Page.SIZES[i][1] - p.h) < 1) return i;
        return 0;
    }

    private void showPageManager() {
        commitText();
        LinearLayout box = vbox();
        TextView info = Ui.text(this, "Tocca una pagina per le opzioni", 14, Ui.MUTED);
        box.addView(info);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(Math.max(2, getResources().getDisplayMetrics().widthPixels / dp(150) - 1));
        box.addView(grid);
        final AlertDialog[] dlg = new AlertDialog[1];
        for (int i = 0; i < note.pages.size(); i++) {
            final int pi = i;
            Page p = note.pages.get(i);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(dp(8), dp(8), dp(8), dp(8));
            int tw = dp(104), th = (int) (tw * p.h / p.w);
            android.widget.ImageView iv = new android.widget.ImageView(this);
            boolean invP = canvas.inverted(p);
            iv.setBackground(Ui.outline(invP ? CanvasView.invertColor(p.paper) : p.paper, pi == canvas.currentPage() ? Ui.ACCENT : Ui.LINE, pi == canvas.currentPage() ? dp(2.5f) : 1, dp(4)));
            if (invP) iv.setColorFilter(CanvasView.invertFilter());
            iv.setPadding(dp(2), dp(2), dp(2), dp(2));
            cell.addView(iv, new LinearLayout.LayoutParams(tw, Math.min(th, dp(220))));
            TextView n = Ui.text(this, String.valueOf(i + 1), 12, Ui.MUTED);
            cell.addView(n);
            cell.setOnClickListener(v -> showPageActions(v, pi, dlg));
            grid.addView(cell);
            final PdfRenderer r = pdf;
            bg.execute(() -> {
                try {
                    Bitmap b = Bitmap.createBitmap(tw, Math.min(th, dp(220)), Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(b);
                    float s = tw / p.w;
                    c.scale(s, s);
                    Bitmap pb = (p.pdfIndex >= 0 && r != null) ? PdfTools.renderPdfPage(r, p.pdfIndex, tw * 2) : null;
                    synchronized (p) {
                        synchronized (Renderer.class) {
                            Renderer.invertImages = invP;
                            try { Renderer.drawPage(c, p, pb, f -> PdfTools.loadImage(note.file(f), 256), null); }
                            finally { Renderer.invertImages = false; }
                        }
                    }
                    runOnUiThread(() -> iv.setImageBitmap(b));
                } catch (Throwable t) { t.printStackTrace(); }
            });
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(this)
                .setTitle("Pagine (" + note.pages.size() + ")")
                .setView(sv)
                .setPositiveButton("Chiudi", null)
                .setNeutralButton("Aggiungi pagina", (d, w) -> {
                    int last = note.pages.size() - 1;
                    canvas.addPageAfter(last, note.newPage());
                })
                .show();
    }

    private void showPageActions(View anchor, int pi, AlertDialog[] dlg) {
        LinearLayout box = menuBox();
        final PopupWindow[] pw = new PopupWindow[1];
        java.util.function.Consumer<Runnable> act = r -> {
            if (pw[0] != null) pw[0].dismiss();
            if (dlg[0] != null) dlg[0].dismiss();
            r.run();
        };
        box.addView(menuHeading("Pagina " + (pi + 1)));
        box.addView(menuRow("arrow_right", "Vai alla pagina", null, false, v -> act.accept(() -> canvas.scrollToPage(pi))));
        box.addView(menuRow("plus", "Inserisci pagina dopo", null, false, v -> act.accept(() -> {
            Page base = note.pages.get(pi);
            Page np = base.pdfIndex >= 0 ? note.newPage() : base.blankLike();
            canvas.addPageAfter(pi, np);
        })));
        box.addView(menuRow("duplicate", "Duplica", null, false, v -> act.accept(() -> canvas.duplicatePage(pi))));
        if (pi > 0) box.addView(menuRow("chevron_left", "Sposta prima", null, false, v -> act.accept(() -> { canvas.movePage(pi, pi - 1); showPageManager(); })));
        if (pi < note.pages.size() - 1) box.addView(menuRow("chevron_right", "Sposta dopo", null, false, v -> act.accept(() -> { canvas.movePage(pi, pi + 1); showPageManager(); })));
        box.addView(menuDivider());
        box.addView(menuRow("eraser", "Svuota pagina", null, false, v -> act.accept(() -> canvas.clearPage(pi))));
        if (note.pages.size() > 1)
            box.addView(menuItem("trash", "Elimina pagina", null, false, Ui.DANGER, v -> act.accept(() ->
                    Ui.confirm(this, "Eliminare la pagina " + (pi + 1) + "?", "Puoi annullare con il pulsante Annulla.", "Elimina", () -> canvas.deletePage(pi)))));
        pw[0] = showMenu(anchor, box, 260);
    }

    // ======================================================================= zoom

    private void toggleZoomPanel() {
        boolean on = zoomPanel.getVisibility() != View.VISIBLE;
        commitText();
        zoomPanel.setVisibility(on ? View.VISIBLE : View.GONE);
        canvas.zoomBoxOn = on;
        if (on) {
            canvas.zoomPage = canvas.currentPage();
            Page p = note.pages.get(canvas.zoomPage);
            float top = Math.max(20, Math.min(p.h - 120, (canvas.getHeight() * 0.3f - canvas.pageToScreen(canvas.zoomPage, 0, 0).y) / canvas.getScale()));
            float w = canvas.zoomBox.width();
            canvas.zoomBox.set(30, top, 30 + w, top + 100);
            zoomPad.post(() -> { zoomPad.fitAspect(); zoomPad.invalidate(); });
            if (canvas.tool != CanvasView.TOOL_PEN && canvas.tool != CanvasView.TOOL_HIGHLIGHTER && canvas.tool != CanvasView.TOOL_ERASER)
                selectTool(CanvasView.TOOL_PEN);
            Ui.toast(this, "Scrivi nel riquadro in basso, tocca la pagina col dito per spostarlo");
        }
        canvas.invalidate();
    }

    @Override public void onZoomBoxMoved() {
        zoomPad.fitAspect();
        zoomPad.invalidate();
    }

    // ======================================================================= audio

    private void toggleRecording() {
        if (recorder != null) { stopRecording(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        startRecording();
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_MIC) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) startRecording();
            else Ui.toast(this, "Serve il permesso del microfono per registrare");
        }
    }

    private void startRecording() {
        if (player != null && player.isPlaying()) player.pause();
        Note.Recording r = new Note.Recording();
        r.id = note.nextRecId++;
        r.file = "rec_" + r.id + ".m4a";
        r.created = System.currentTimeMillis();
        try {
            MediaRecorder m = new MediaRecorder(this);
            m.setAudioSource(MediaRecorder.AudioSource.MIC);
            m.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            m.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            m.setAudioEncodingBitRate(Settings.audioBitrate(this));
            m.setAudioSamplingRate(44100);
            m.setOutputFile(note.file(r.file).getAbsolutePath());
            m.prepare();
            m.start();
            recorder = m;
            recording = r;
            recStart = SystemClock.elapsedRealtime();
            recLabel.setVisibility(View.VISIBLE);
            if (bMic != null) bMic.setActive(true);
            if (Settings.keepScreenOn(this)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            tickRecording();
        } catch (Exception e) {
            Ui.toast(this, "Impossibile avviare la registrazione");
        }
    }

    private void tickRecording() {
        if (recorder == null) return;
        recLabel.setText(Ui.time(SystemClock.elapsedRealtime() - recStart));
        handler.postDelayed(this::tickRecording, 500);
    }

    private void stopRecording() {
        if (recorder == null) return;
        try { recorder.stop(); } catch (Exception ignored) { }
        recorder.release();
        recorder = null;
        recording.durationMs = SystemClock.elapsedRealtime() - recStart;
        note.recordings.add(recording);
        Note.Recording done = recording;
        recording = null;
        recLabel.setVisibility(View.GONE);
        if (bMic != null) bMic.setActive(false);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        markDirty();
        Ui.toast(this, "Registrazione salvata (" + Ui.time(done.durationMs) + ")");
    }

    @Override public int recordingId() { return recording != null ? recording.id : -1; }

    @Override public int recordingTimeMs() { return (int) (SystemClock.elapsedRealtime() - recStart); }

    private void togglePlayerBar() {
        if (playerOpen) {
            playerOpen = false;
            playerBar.setVisibility(View.GONE);
            if (player != null) player.pause();
            canvas.playbackMode = false;
            canvas.setPlayback(null);
            return;
        }
        if (note.recordings.isEmpty()) {
            Ui.toast(this, "Nessuna registrazione: usa il microfono mentre scrivi");
            return;
        }
        playerOpen = true;
        playerBar.setVisibility(View.VISIBLE);
        if (playing == null) loadRecording(note.recordings.get(note.recordings.size() - 1));
        canvas.playbackMode = true;
        canvas.setPlayback(s -> playing != null && player != null && s.recId == playing.id && s.timeMs > player.getCurrentPosition());
        updatePlayerUi();
    }

    private void loadRecording(Note.Recording r) {
        if (player != null) { player.release(); player = null; }
        playing = r;
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(note.file(r.file).getAbsolutePath());
            mp.prepare();
            mp.setOnCompletionListener(m -> updatePlayerUi());
            player = mp;
            playerSeek.setMax(mp.getDuration());
        } catch (Exception e) {
            Ui.toast(this, "Impossibile aprire la registrazione");
        }
        playerName.setText("Registrazione " + (note.recordings.indexOf(r) + 1));
        canvas.playbackTick();
        updatePlayerUi();
    }

    private void showRecordingList(View anchor) {
        LinearLayout box = menuBox();
        final PopupWindow[] pw = new PopupWindow[1];
        SimpleDateFormat f = new SimpleDateFormat("d MMM, HH:mm", Locale.ITALY);
        box.addView(menuHeading("Registrazioni"));
        for (int i = 0; i < note.recordings.size(); i++) {
            Note.Recording r = note.recordings.get(i);
            box.addView(menuRow("mic", "Registrazione " + (i + 1), Ui.time(r.durationMs) + " · " + f.format(new Date(r.created)),
                    r == playing, v -> { if (pw[0] != null) pw[0].dismiss(); loadRecording(r); }));
        }
        box.addView(menuDivider());
        box.addView(menuItem("trash", "Elimina la registrazione corrente", null, false, Ui.DANGER, v -> {
            if (pw[0] != null) pw[0].dismiss();
            Ui.confirm(this, "Eliminare la registrazione?", "L'audio verrà eliminato; l'inchiostro resta.", "Elimina", this::deleteCurrentRecording);
        }));
        pw[0] = showMenu(anchor, box, 320);
    }

    private void deleteCurrentRecording() {
        if (playing == null) return;
        if (player != null) { player.release(); player = null; }
        note.file(playing.file).delete();
        for (Page p : note.pages) for (Item it : p.items)
            if (it instanceof Stroke && ((Stroke) it).recId == playing.id) ((Stroke) it).recId = -1;
        note.recordings.remove(playing);
        playing = null;
        markDirty();
        canvas.touchAllPages();
        togglePlayerBar();
    }

    private void playPause() {
        if (player == null) return;
        if (player.isPlaying()) player.pause();
        else {
            if (player.getCurrentPosition() >= player.getDuration() - 50) player.seekTo(0);
            player.start();
            tickPlayer();
        }
        updatePlayerUi();
    }

    private void tickPlayer() {
        if (player == null || !player.isPlaying()) { updatePlayerUi(); return; }
        updatePlayerUi();
        canvas.playbackTick();
        if (Settings.playbackFollow(this)) followPlayback();
        handler.postDelayed(this::tickPlayer, 80);
    }

    private int lastFollowPage = -1;

    /** Durante la riproduzione porta in vista la pagina dove si stava scrivendo. */
    private void followPlayback() {
        if (player == null || playing == null) return;
        int pos = player.getCurrentPosition(), bestT = -1, bestPage = -1;
        for (int i = 0; i < note.pages.size(); i++)
            for (Item it : note.pages.get(i).items)
                if (it instanceof Stroke) {
                    Stroke s = (Stroke) it;
                    if (s.recId == playing.id && s.timeMs <= pos && s.timeMs > bestT) { bestT = s.timeMs; bestPage = i; }
                }
        if (bestPage >= 0 && bestPage != lastFollowPage) {
            lastFollowPage = bestPage;
            if (bestPage != canvas.currentPage()) canvas.scrollToPage(bestPage);
        }
    }

    private void updatePlayerUi() {
        if (player == null) return;
        int pos = player.getCurrentPosition(), dur = player.getDuration();
        playerSeek.setProgress(pos);
        playerTime.setText(Ui.time(pos) + " / " + Ui.time(dur));
        playerPlay.setIcon(player.isPlaying() ? "pause" : "play");
        canvas.playbackTick();
    }

    @Override public void onSeek(int recId, int timeMs) {
        Note.Recording r = note.recording(recId);
        if (r == null) return;
        if (playing != r) loadRecording(r);
        if (player == null) return;
        player.seekTo(Math.max(0, timeMs - 1500));
        if (!player.isPlaying()) { player.start(); tickPlayer(); }
        updatePlayerUi();
    }

    // ======================================================================= host canvas

    /** La nota è cambiata in questa apertura: alla chiusura parte il backup su Drive. */
    private boolean changedForBackup;

    private void markDirty() {
        dirty = true;
        thumbDirty = true;
        indexDirty = true;
        changedForBackup = true;
        handler.removeCallbacks(saveRunnable);
        handler.postDelayed(saveRunnable, 2500);
    }

    @Override public void onContentChanged() {
        markDirty();
        if (zoomPad != null && zoomPanel.getVisibility() == View.VISIBLE) zoomPad.invalidate();
    }

    @Override public void onHistoryChanged() { refreshHistory(); }

    private void refreshHistory() {
        bUndo.setEnabledLook(canvas.history.canUndo());
        bRedo.setEnabledLook(canvas.history.canRedo());
    }

    @Override public void onSelectionChanged(boolean has) { positionSelectionBar(); }

    @Override public void onTransformChanged() {
        positionSelectionBar();
        positionTextEdit();
        updateZoomLabel();
    }

    private Boolean lastShownInverted;

    @Override public void onPageChanged(int current, int total) {
        String pt = (current + 1) + " / " + total;
        if (!pt.equals(lastPageText)) { lastPageText = pt; pageIndicator.setText(pt); }
        // la lavagna è infinita: il contatore delle pagine non ha senso
        int vis = note != null && note.whiteboard ? View.GONE : View.VISIBLE;
        if (pageIndicator.getVisibility() != vis) pageIndicator.setVisibility(vis);
        if (optionsOpen && canvas.tool == CanvasView.TOOL_TEXT && current != optionsPage) refreshOptions();
        boolean inv = canvas.shownColor(0xFF000000) != 0xFF000000;
        if (lastShownInverted == null || lastShownInverted != inv) { lastShownInverted = inv; refreshSwatches(); }
        updateZoomLabel();
    }

    private int lastZoom = -1;
    private String lastPageText;

    private void updateZoomLabel() {
        if (zoomLabel == null) return;
        // setText rifà il layout di tutta la finestra: solo quando la percentuale cambia davvero
        int z = canvas.zoomPercent();
        if (z == lastZoom) return;
        lastZoom = z;
        zoomLabel.setText(z + "%");
        zoomLabel.setTextColor(z == 100 ? Ui.MUTED : Ui.INK);
    }

    // ----------------------------------------------------------------- foglio vuoto

    private TextView zoomLabel;
    private LinearLayout pageCol;
    // ======================================================================= preferenze

    private void loadToolPrefs() {
        canvas.penColor = prefs.getInt("penColor", canvas.penColor);
        canvas.textFree = prefs.getBoolean("textFree", false);
        canvas.penWidth = prefs.getFloat("penWidth", canvas.penWidth);
        canvas.penStyle = prefs.getInt("penStyle", canvas.penStyle);
        canvas.hlColor = prefs.getInt("hlColor", canvas.hlColor);
        canvas.hlWidth = prefs.getFloat("hlWidth", canvas.hlWidth);
        canvas.hlStraight = prefs.getBoolean("hlStraight", false);
        canvas.eraserMode = prefs.getInt("eraserMode", canvas.eraserMode);
        canvas.eraserSizeDp = prefs.getFloat("eraserSize", canvas.eraserSizeDp);
        canvas.lassoRect = prefs.getBoolean("lassoRect", false);
        canvas.shapeAuto = prefs.getBoolean("shapeAuto", false);
        canvas.pressureOn = prefs.getBoolean("pressure", true);
        canvas.fingerMode = prefs.getInt("fingerMode", CanvasView.FINGER_AUTO);
        canvas.stylusSeen = prefs.getBoolean("stylusSeen", false);
        canvas.textSizeUnits = prefs.getInt("textSize", 28);
        canvas.textStyle = prefs.getInt("textStyle", 0);
        penSwatches = loadInts("penSw", penSwatches);
        hlSwatches = loadInts("hlSw", hlSwatches);
        penWidths = loadFloats("penWs", penWidths);
        hlWidths = loadFloats("hlWs", hlWidths);
    }

    private void saveToolPrefs() {
        if (canvas == null) return;
        prefs.edit()
                .putInt("penColor", canvas.penColor).putFloat("penWidth", canvas.penWidth).putInt("penStyle", canvas.penStyle)
                .putInt("hlColor", canvas.hlColor).putFloat("hlWidth", canvas.hlWidth).putBoolean("hlStraight", canvas.hlStraight)
                .putInt("eraserMode", canvas.eraserMode).putFloat("eraserSize", canvas.eraserSizeDp)
                .putBoolean("lassoRect", canvas.lassoRect).putBoolean("shapeAuto", canvas.shapeAuto)
                .putBoolean("pressure", canvas.pressureOn).putInt("fingerMode", canvas.fingerMode)
                .putBoolean("stylusSeen", canvas.stylusSeen)
                .putInt("textSize", canvas.textSizeUnits).putInt("textStyle", canvas.textStyle)
                .putString("penSw", ints(penSwatches)).putString("hlSw", ints(hlSwatches))
                .putString("penWs", floats(penWidths)).putString("hlWs", floats(hlWidths))
                .apply();
    }

    private static String ints(int[] a) {
        StringBuilder b = new StringBuilder();
        for (int v : a) { if (b.length() > 0) b.append(','); b.append(v); }
        return b.toString();
    }

    private static String floats(float[] a) {
        StringBuilder b = new StringBuilder();
        for (float v : a) { if (b.length() > 0) b.append(','); b.append(v); }
        return b.toString();
    }

    private int[] loadInts(String k, int[] def) {
        try {
            String[] p = prefs.getString(k, "").split(",");
            if (p.length != def.length) return def;
            int[] r = new int[p.length];
            for (int i = 0; i < p.length; i++) r[i] = Integer.parseInt(p[i]);
            return r;
        } catch (Exception e) { return def; }
    }

    private float[] loadFloats(String k, float[] def) {
        try {
            String[] p = prefs.getString(k, "").split(",");
            if (p.length != def.length) return def;
            float[] r = new float[p.length];
            for (int i = 0; i < p.length; i++) r[i] = Float.parseFloat(p[i]);
            return r;
        } catch (Exception e) { return def; }
    }
}
