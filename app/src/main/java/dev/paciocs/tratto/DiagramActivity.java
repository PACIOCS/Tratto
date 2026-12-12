package dev.paciocs.tratto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Editor delle mappe: blocchi pronti, basi da cui partire, disposizione automatica, lettura ad alta voce e
 * (nella versione completa) l'IA che crea o allarga la mappa. Pensato anche per DSA e BES: testo ad alta leggibilità,
 * maiuscolo, colori per livello, pittogrammi, lettura del blocco evidenziato.
 *
 * Extra: "dir" cartella della nota, "diagramId" (assente = nuova), "noteId"/"page" per l'IA sugli appunti,
 * "oldFile" restituito com'è, "ai" = apri subito la creazione con l'IA.
 * Risultato: "file", "w", "h", "diagramId", "oldFile".
 */
public class DiagramActivity extends Activity implements DiagramView.Host {

    private DiagramView view;
    private File dir;
    private String noteId, oldFile;
    private int page = -1;
    private boolean isNew, dirty;
    private final ArrayDeque<String> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private IconButton bUndo, bRedo, bRead;
    private Flow context;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private TextToSpeech tts;
    private boolean ttsReady, reading;
    private FrameLayout stage;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override protected void onCreate(Bundle b) {
        Ui.init(this);
        super.onCreate(b);
        OnDevice.refresh(this);
        OnDevice.warmup(this);
        Intent in = getIntent();
        dir = new File(in.getStringExtra("dir"));
        noteId = in.getStringExtra("noteId");
        page = in.getIntExtra("page", -1);
        oldFile = in.getStringExtra("oldFile");
        String id = in.getStringExtra("diagramId");
        view = new DiagramView(this, this);
        JSONObject draft = b == null && in.getBooleanExtra("draft", false) ? readDraft(dir) : null;
        if (draft != null) {
            // mappa lasciata a metà (app chiusa o tablet spento): si riparte da dov'era
            try {
                view.diagram = Diagram.fromJson(draft.getJSONObject("diagram"), true);
                view.diagram.id = draft.getString("id");
                isNew = draft.optBoolean("isNew");
                if (draft.has("oldFile")) oldFile = draft.getString("oldFile");
                dirty = true;
            } catch (Exception e) { draft = null; }
        }
        if (draft != null) {
            // già caricata dalla bozza
        } else if (b != null && b.getString("json") != null) {
            try {
                view.diagram = Diagram.fromJson(new JSONObject(b.getString("json")), true);
                view.diagram.id = b.getString("id");
                isNew = b.getBoolean("isNew");
                dirty = b.getBoolean("dirty");
            } catch (Exception e) { view.diagram = Diagram.builtInTemplates().get(1).make(); }
        } else if (id != null) {
            try { view.diagram = Diagram.load(dir, id); }
            catch (Exception e) {
                Ui.toast(this, "Impossibile aprire la mappa");
                finish();
                return;
            }
        } else {
            isNew = true;
            view.diagram = Diagram.builtInTemplates().get(1).make();
            view.diagram.id = UUID.randomUUID().toString().substring(0, 8);
            dirty = true;
        }
        setContentView(buildUi());
        Ui.styleWindow(this);
        // da Android 13 (e sempre da Android 16) il gesto e il tasto indietro passano da qui, non da onBackPressed
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::finishSaving);
        view.fit();
        refresh();
        handler.postDelayed(autosave, AUTOSAVE_MS);
        if (b == null && isNew && draft == null) {
            if (in.getBooleanExtra("ai", false) && DiagramAI.available()) view.post(this::showAi);
            else view.post(() -> showTemplates(true));
        }
    }

    // ---------------- salvataggio automatico (bozza ogni 5 secondi)

    static final String DRAFT = "mappa_in_corso.json";
    private static final long AUTOSAVE_MS = 5000;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private String lastDraft;
    private boolean closed;
    private final Runnable autosave = new Runnable() {
        @Override public void run() {
            writeDraft();
            if (!closed) handler.postDelayed(this, AUTOSAVE_MS);
        }
    };

    /** Bozza della mappa nella cartella della nota, se c'è (letta da qui e dall'editor della nota). */
    static JSONObject readDraft(File dir) {
        File f = new File(dir, DRAFT);
        if (!f.exists()) return null;
        try {
            return new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) { return null; }
    }

    private void writeDraft() {
        if (closed || view == null || view.diagram == null || !dirty) return;
        try {
            JSONObject o = new JSONObject();
            o.put("diagram", view.diagram.toJson());
            o.put("id", view.diagram.id);
            o.put("isNew", isNew);
            if (oldFile != null) o.put("oldFile", oldFile);
            String s = o.toString();
            if (s.equals(lastDraft)) return;
            lastDraft = s;
            final File dst = new File(dir, DRAFT), tmp = new File(dir, DRAFT + ".tmp");
            bg.execute(() -> {
                try {
                    java.nio.file.Files.write(tmp.toPath(), s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    if (!closed) tmp.renameTo(dst); else tmp.delete();
                } catch (Exception ignored) { }
            });
        } catch (Exception ignored) { }
    }

    private void dropDraft() {
        closed = true;
        handler.removeCallbacks(autosave);
        bg.execute(() -> { new File(dir, DRAFT).delete(); new File(dir, DRAFT + ".tmp").delete(); });
    }

    @Override protected void onPause() {
        super.onPause();
        writeDraft();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        try {
            out.putString("json", view.diagram.toJson().toString());
            out.putString("id", view.diagram.id);
            out.putBoolean("isNew", isNew);
            out.putBoolean("dirty", dirty);
        } catch (Exception ignored) { }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(autosave);
        if (tts != null) { tts.stop(); tts.shutdown(); }
        bg.shutdown();
    }

    // ================================================================ interfaccia

    private View buildUi() {
        stage = new FrameLayout(this);
        stage.setBackgroundColor(Ui.BG);
        // barre e strumenti fuori dalla barra di stato e da quella di navigazione
        stage.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.ime() | android.view.WindowInsets.Type.displayCutout());
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        stage.addView(view, new FrameLayout.LayoutParams(-1, -1));

        // in alto: Fatto a sinistra, titolo, annulla/ripeti e altro a destra
        LinearLayout left = pill();
        IconButton back = new IconButton(this, "back");
        back.setContentDescription("Fatto: salva e torna alla nota");
        back.setOnClickListener(v -> finishSaving());
        left.addView(back);
        TextView title = Ui.text(this, "Mappa", 16, Ui.INK);
        title.setTypeface(Ui.MEDIUM);
        title.setPadding(dp(4), 0, dp(12), 0);
        left.addView(title);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(-2, dp(48), Gravity.TOP | Gravity.START);
        ll.setMargins(dp(12), dp(12), 0, 0);
        stage.addView(left, ll);

        LinearLayout right = pill();
        bUndo = new IconButton(this, "undo");
        bUndo.setContentDescription("Annulla");
        bUndo.setOnClickListener(v -> undo());
        bRedo = new IconButton(this, "redo");
        bRedo.setContentDescription("Ripeti");
        bRedo.setOnClickListener(v -> redo());
        IconButton more = new IconButton(this, "more");
        more.setContentDescription("Altre azioni");
        more.setOnClickListener(this::showMore);
        right.addView(bUndo);
        right.addView(bRedo);
        right.addView(more);
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(-2, dp(48), Gravity.TOP | Gravity.END);
        rl.setMargins(0, dp(12), dp(12), 0);
        stage.addView(right, rl);

        // in basso: strumenti della mappa
        LinearLayout dock = pill();
        dock.addView(dockButton("templates", "Basi", v -> showTemplates(false)));
        dock.addView(dockButton("blocks", "Blocchi", this::showBlocks));
        if (DiagramAI.available()) dock.addView(dockButton("sparkle", "IA", v -> showAi()));
        dock.addView(dockButton("layout", "Disponi", this::showLayouts));
        dock.addView(dockButton("text", "Stile", this::showStyle));
        bRead = dockButton("speaker", "Leggi ad alta voce", v -> toggleReading());
        dock.addView(bRead);
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-2, dp(56), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dl.bottomMargin = dp(16);
        stage.addView(dock, dl);

        // sopra il dock: azioni del blocco o del collegamento scelto
        context = new Flow(this);
        context.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(20)));
        context.setElevation(dp(8));
        context.setPadding(dp(4), dp(2), dp(4), dp(2));
        context.setVisibility(View.GONE);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        cl.bottomMargin = dp(84);
        cl.leftMargin = dp(12); cl.rightMargin = dp(12);
        stage.addView(context, cl);
        return stage;
    }

    private LinearLayout pill() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.HORIZONTAL);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(dp(4), 0, dp(4), 0);
        p.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(28)));
        p.setElevation(dp(6));
        return p;
    }

    private IconButton dockButton(String icon, String desc, View.OnClickListener l) {
        IconButton b = new IconButton(this, icon);
        b.setContentDescription(desc);
        b.setTooltipText(desc);
        b.setOnClickListener(l);
        return b;
    }

    private void addAction(String label, Runnable r) {
        TextView t = Ui.text(this, label, 14, Ui.INK);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setBackground(Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(16))));
        t.setOnClickListener(v -> r.run());
        context.addView(t, new ViewGroup.MarginLayoutParams(-2, dp(40)));
    }

    private void refresh() {
        bUndo.setEnabledLook(!undo.isEmpty());
        bRedo.setEnabledLook(!redo.isEmpty());
        bRead.setActive(reading);
        context.removeAllViews();
        Diagram.Node n = view.selectedNode == null ? null : view.diagram.node(view.selectedNode);
        Diagram.Edge e = view.edge();
        if (n != null) {
            addAction("Scrivi", () -> onEditNode(n));
            addAction("+ Sotto", () -> addChild(n));
            addAction("+ Accanto", () -> addSibling(n));
            addAction("Collega", () -> { view.linking = true; view.invalidate(); });
            addAction("Forma", () -> chooseShape(n));
            addAction("Colore", () -> chooseColor(n));
            if (DiagramAI.available()) addAction("Allarga con l'IA", () -> expandAi(n));
            addAction("Leggi", () -> speak(n.text, n.id));
            addAction("Elimina", () -> { change(); view.diagram.remove(n); view.selectedNode = null; changed(); });
        } else if (e != null) {
            addAction("Etichetta", () -> onEditEdge(e));
            addAction("Stile", () -> chooseEdgeStyle(e));
            addAction("Inverti", () -> { change(); String f = e.from; e.from = e.to; e.to = f; view.selectedEdge = e.from + ">" + e.to; changed(); });
            addAction("Elimina", () -> { change(); view.diagram.edges.remove(e); view.selectedEdge = null; changed(); });
        }
        context.setVisibility(context.getChildCount() > 0 ? View.VISIBLE : View.GONE);
    }

    // ================================================================ modifiche e annulla

    /** Da chiamare prima di ogni modifica. */
    private void change() {
        try { undo.push(view.diagram.toJson().toString()); } catch (Exception ignored) { }
        while (undo.size() > 100) undo.removeLast();
        redo.clear();
    }

    private void changed() {
        dirty = true;
        view.invalidate();
        refresh();
    }

    private void restore(String json) {
        String id = view.diagram.id;
        try { view.diagram = Diagram.fromJson(new JSONObject(json), true); } catch (Exception ignored) { }
        view.diagram.id = id;
        if (view.selectedNode != null && view.diagram.node(view.selectedNode) == null) view.selectedNode = null;
        if (view.edge() == null) view.selectedEdge = null;
        changed();
    }

    private void undo() {
        if (undo.isEmpty()) return;
        try { redo.push(view.diagram.toJson().toString()); } catch (Exception ignored) { }
        restore(undo.pop());
    }

    private void redo() {
        if (redo.isEmpty()) return;
        try { undo.push(view.diagram.toJson().toString()); } catch (Exception ignored) { }
        restore(redo.pop());
    }

    @Override public void onSelectionChanged() { refresh(); }
    @Override public void onBeforeChange() { change(); }
    @Override public void onChanged() { changed(); }

    @Override public void onAddAt(float x, float y) {
        change();
        Diagram.Node n = view.diagram.addNode("", "round");
        styleLike(n, null);
        n.x = x - n.w / 2; n.y = y - n.h / 2; n.placed = true;
        view.selectedNode = n.id;
        changed();
        onEditNode(n);
    }

    /** Stile del nuovo blocco: come i fratelli, o un livello sotto il genitore. */
    private void styleLike(Diagram.Node n, Diagram.Node parent) {
        Diagram d = view.diagram;
        int lv = parent == null ? 1 : d.levels().getOrDefault(parent.id, 0) + 1;
        int[] c = Diagram.LEVEL_COLORS[Math.min(Diagram.LEVEL_COLORS.length - 1, lv)];
        n.fill = c[0]; n.stroke = c[1]; n.textColor = c[2];
        n.bold = lv <= 1;
        if (parent != null) for (Diagram.Node s : d.children(parent)) if (s != n) {
            n.fill = s.fill; n.stroke = s.stroke; n.textColor = s.textColor; n.bold = s.bold; n.shape = s.shape;
            break;
        }
    }

    private Diagram.Node addChild(Diagram.Node parent) {
        change();
        Diagram d = view.diagram;
        Diagram.Node n = d.addNode("", "round");
        styleLike(n, parent);
        d.connect(parent.id, n.id);
        placeNear(n, parent);
        view.selectedNode = n.id;
        changed();
        view.reveal(n);
        onEditNode(n);
        return n;
    }

    private void addSibling(Diagram.Node s) {
        Diagram.Node p = view.diagram.parent(s);
        if (p == null) { addChild(s); return; }
        addChild(p);
    }

    /** Posto per un nuovo blocco: nella disposizione automatica si ridispone tutto, in quella libera vicino al genitore. */
    private void placeNear(Diagram.Node n, Diagram.Node parent) {
        Diagram d = view.diagram;
        if ("free".equals(d.layout)) {
            n.placed = false;
            d.autoLayout();
        } else {
            d.autoLayout();
        }
    }

    // ================================================================ testo

    private static final String[] EMOJI = {"📌", "⭐", "💡", "🔑", "⚠️", "❓", "✅", "❌", "➡️", "📅", "👤", "📍", "➕", "➖", "🔢", "📖"};

    @Override public void onEditNode(Diagram.Node n) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setMinLines(2);
        e.setText(n.text);
        e.setSelection(e.getText().length());
        box.addView(e);
        TextView hint = Ui.text(this, "Pittogrammi", 12, Ui.MUTED);
        hint.setPadding(0, dp(8), 0, dp(4));
        box.addView(hint);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        for (String em : EMOJI) {
            TextView t = Ui.text(this, em, 22, Ui.INK);
            t.setPadding(dp(8), dp(4), dp(8), dp(4));
            t.setContentDescription("Inserisci " + em);
            t.setOnClickListener(v -> {
                int st = Math.max(0, e.getSelectionStart());
                e.getText().insert(st, em + " ");
            });
            row.addView(t);
        }
        hs.addView(row);
        box.addView(hs);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Testo del blocco")
                .setView(box)
                .setPositiveButton("Fatto", (di, w) -> {
                    String t = e.getText().toString().trim();
                    if (t.equals(n.text)) return;
                    change();
                    n.text = t;
                    view.diagram.fit(n);
                    if (!"free".equals(view.diagram.layout)) view.diagram.autoLayout();
                    changed();
                })
                .setNegativeButton("Annulla", null)
                .create();
        dlg.setOnShowListener(x -> e.requestFocus());
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
    }

    @Override public void onEditEdge(Diagram.Edge ed) {
        Ui.prompt(this, "Etichetta del collegamento", ed.label, "Fatto", s -> {
            change();
            ed.label = s.length() > 60 ? s.substring(0, 60) : s;
            changed();
        });
    }

    // ================================================================ forme, colori, stili

    private void chooseShape(Diagram.Node n) {
        Sheet s = new Sheet(this).heading("Forma");
        for (int i = 0; i < Diagram.SHAPES.length; i++) {
            final String sh = Diagram.SHAPES[i];
            s.item(null, Diagram.SHAPE_NAMES[i], null, sh.equals(n.shape), false, () -> {
                change();
                n.shape = sh;
                view.diagram.fit(n);
                if (!"free".equals(view.diagram.layout)) view.diagram.autoLayout();
                changed();
            });
        }
        s.show(context);
    }

    private void chooseColor(Diagram.Node n) {
        Sheet s = new Sheet(this).heading("Colore del blocco");
        String[] names = {"Blu pieno", "Azzurro", "Verde", "Giallo", "Viola", "Rosso", "Bianco"};
        int[][] cols = {Diagram.LEVEL_COLORS[0], Diagram.LEVEL_COLORS[1], Diagram.LEVEL_COLORS[2], Diagram.LEVEL_COLORS[3],
                Diagram.LEVEL_COLORS[4], Diagram.LEVEL_COLORS[5], {0xFFFFFFFF, 0xFF6B7280, 0xFF1B1B1F}};
        for (int i = 0; i < names.length; i++) {
            final int[] c = cols[i];
            s.item(null, names[i], null, n.fill == c[0], false, () -> {
                change();
                n.fill = c[0]; n.stroke = c[1]; n.textColor = c[2];
                changed();
            });
        }
        List<Plugins.Palette> ps = Plugins.palettes(this);
        if (!ps.isEmpty()) {
            s.divider().heading("Dai plugin: colore del bordo");
            for (Plugins.Palette p : ps) for (int k = 0; k < Math.min(p.colors.length, 12); k++) {
                final int col = p.colors[k];
                s.item(null, p.name + " · " + (k + 1), null, n.stroke == col, false, () -> {
                    change();
                    n.stroke = col;
                    n.fill = blend(col, 0xFFFFFFFF, 0.86f);
                    n.textColor = 0xFF1B1B1F;
                    changed();
                });
            }
        }
        s.show(context);
    }

    private static int blend(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private void chooseEdgeStyle(Diagram.Edge e) {
        Sheet s = new Sheet(this).heading("Collegamento");
        for (int i = 0; i < Diagram.EDGE_STYLES.length; i++) {
            final String st = Diagram.EDGE_STYLES[i];
            s.item(null, Diagram.EDGE_NAMES[i], null, st.equals(e.style), false, () -> { change(); e.style = st; changed(); });
        }
        s.show(context);
    }

    private void showLayouts(View anchor) {
        Sheet s = new Sheet(this).heading("Disposizione");
        for (int i = 0; i < Diagram.LAYOUTS.length; i++) {
            final String l = Diagram.LAYOUTS[i];
            s.item(null, Diagram.LAYOUT_NAMES[i], null, l.equals(view.diagram.layout), false, () -> {
                change();
                view.diagram.layout = l;
                if (!l.equals("free")) view.diagram.autoLayout();
                changed();
                view.fit();
            });
        }
        s.divider().item("layout", "Riordina ora", () -> {
            change();
            if ("free".equals(view.diagram.layout)) view.diagram.layout = "tree";
            view.diagram.autoLayout();
            changed();
            view.fit();
        });
        s.item("zoom", "Inquadra tutta la mappa", view::fit);
        s.show(anchor);
    }

    private void showStyle(View anchor) {
        Diagram d = view.diagram;
        Sheet s = new Sheet(this).width(320).heading("Testo");
        s.item(null, "Alta leggibilità", "Carattere semplice e righe più distanziate (DSA)", d.readable, false,
                () -> { change(); d.readable = !d.readable; relayout(); });
        s.item(null, "TUTTO MAIUSCOLO", "Stampato maiuscolo in tutti i blocchi", d.upper, false,
                () -> { change(); d.upper = !d.upper; relayout(); });
        s.item("plus", "Testo più grande", () -> { change(); d.textSize = Math.min(40, d.textSize + 3); relayout(); });
        s.item("minus", "Testo più piccolo", () -> { change(); d.textSize = Math.max(14, d.textSize - 3); relayout(); });
        s.divider().heading("Colori");
        s.item("palette", "Colora per livello", "Centro, rami e sotto-rami con colori diversi", false, false,
                () -> { change(); d.colorByLevel(); relayout(); });
        s.show(anchor);
    }

    private void relayout() {
        Diagram d = view.diagram;
        if ("free".equals(d.layout)) d.fitAll(); else d.autoLayout();
        changed();
    }

    // ================================================================ basi e blocchi

    private void showTemplates(boolean atStart) {
        List<Diagram.Template> ts = new ArrayList<>(Diagram.builtInTemplates());
        List<Diagram.Template> pl = Plugins.templates(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(4), dp(8), dp(8));
        AlertDialog[] dlg = new AlertDialog[1];
        java.util.function.Consumer<Diagram.Template> pick = t -> {
            if (dlg[0] != null) dlg[0].dismiss();
            change();
            String id = view.diagram.id;
            view.diagram = t.make();
            view.diagram.id = id;
            view.selectedNode = null; view.selectedEdge = null;
            changed();
            view.fit();
        };
        if (atStart && DiagramAI.available()) {
            box.addView(templateRow("sparkle", "Crea con l'IA", "Da un argomento o dai tuoi appunti, anche in stile DSA",
                    () -> { if (dlg[0] != null) dlg[0].dismiss(); showAi(); }));
        }
        for (Diagram.Template t : ts) box.addView(templateRow("diagram", t.name, t.description, () -> pick.accept(t)));
        if (!pl.isEmpty()) {
            TextView h = Ui.text(this, "Dai plugin", 12, Ui.MUTED);
            h.setTypeface(Ui.MEDIUM);
            h.setPadding(dp(12), dp(12), dp(12), dp(4));
            box.addView(h);
            for (Diagram.Template t : pl) box.addView(templateRow("puzzle", t.name, t.description, () -> pick.accept(t)));
        }
        box.addView(templateRow("puzzle", "Altre basi dai plugin", "Scarica basi fatte dalla comunità",
                () -> { if (dlg[0] != null) dlg[0].dismiss(); startActivity(new Intent(this, PluginsActivity.class)); }));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(this).setTitle(atStart ? "Da cosa vuoi partire?" : "Basi per la mappa")
                .setView(sv).setNegativeButton(atStart ? "Mappa vuota" : "Chiudi", atStart ? (d, w) -> pick.accept(Diagram.builtInTemplates().get(0)) : null)
                .create();
        dlg[0].show();
    }

    private View templateRow(String icon, String title, String sub, Runnable r) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setBackground(Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(12))));
        View ic = new View(this);
        ic.setBackground(Sheet.icon(icon, Ui.ACCENT));
        row.addView(ic, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), 0, 0, 0);
        TextView t = Ui.text(this, title, 16, Ui.INK);
        col.addView(t);
        if (sub != null && !sub.isEmpty()) col.addView(Ui.text(this, sub, 14, Ui.MUTED));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        row.setOnClickListener(v -> r.run());
        return row;
    }

    /** Blocchi pronti inclusi nell'app (pensati per le mappe di scuola, anche per DSA e BES). */
    private static List<Plugins.Block> builtInBlocks() {
        ArrayList<Plugins.Block> b = new ArrayList<>();
        int[][] c = Diagram.LEVEL_COLORS;
        b.add(new Plugins.Block("Argomento", "pill", c[0][0], c[0][1], c[0][2], "[Argomento]", true, ""));
        b.add(new Plugins.Block("Concetto", "round", c[1][0], c[1][1], c[1][2], "[Concetto]", true, ""));
        b.add(new Plugins.Block("Dettaglio", "round", c[2][0], c[2][1], c[2][2], "[Dettaglio]", false, ""));
        b.add(new Plugins.Block("Esempio", "note", c[3][0], c[3][1], c[3][2], "💡 Esempio", false, ""));
        b.add(new Plugins.Block("Definizione", "rect", 0xFFFFFFFF, 0xFF6B7280, 0xFF1B1B1F, "📖 [Definizione]", false, ""));
        b.add(new Plugins.Block("Parola chiave", "pill", c[4][0], c[4][1], c[4][2], "🔑 [Parola]", true, ""));
        b.add(new Plugins.Block("Da ricordare", "note", 0xFFFFF7C2, 0xFFD4A514, 0xFF3D2F00, "📌 Da ricordare", true, ""));
        b.add(new Plugins.Block("Attenzione", "hexagon", c[5][0], c[5][1], c[5][2], "⚠️ Attenzione", true, ""));
        b.add(new Plugins.Block("Data", "round", c[3][0], c[3][1], c[3][2], "📅 [Data]", false, ""));
        b.add(new Plugins.Block("Persona", "ellipse", c[1][0], c[1][1], c[1][2], "👤 [Chi]", false, ""));
        b.add(new Plugins.Block("Luogo", "ellipse", c[2][0], c[2][1], c[2][2], "📍 [Dove]", false, ""));
        b.add(new Plugins.Block("Causa", "parallelogram", c[5][0], c[5][1], c[5][2], "[Causa]", false, ""));
        b.add(new Plugins.Block("Conseguenza", "parallelogram", c[2][0], c[2][1], c[2][2], "[Conseguenza]", false, ""));
        b.add(new Plugins.Block("Domanda", "cloud", 0xFFFFFFFF, 0xFF3D7BD6, 0xFF14284B, "❓ [Domanda]", false, ""));
        b.add(new Plugins.Block("Inizio / fine", "pill", c[2][0], c[2][1], c[2][2], "Inizio", true, ""));
        b.add(new Plugins.Block("Passo", "rect", c[1][0], c[1][1], c[1][2], "[Azione]", false, ""));
        b.add(new Plugins.Block("Decisione", "diamond", c[3][0], c[3][1], c[3][2], "[Sì o no?]", false, ""));
        return b;
    }

    private void showBlocks(View anchor) {
        List<Plugins.Block> all = builtInBlocks();
        List<Plugins.Block> pl = Plugins.blocks(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(4), dp(12), dp(8));
        AlertDialog[] dlg = new AlertDialog[1];
        Diagram.Node sel = view.selectedNode == null ? null : view.diagram.node(view.selectedNode);
        TextView hint = Ui.text(this, sel != null ? "Il blocco si aggiunge sotto quello scelto" : "Il blocco si aggiunge al centro dello schermo", 14, Ui.MUTED);
        hint.setPadding(dp(4), 0, 0, dp(8));
        box.addView(hint);
        box.addView(blockGrid(all, b -> { dlg[0].dismiss(); addBlock(b); }));
        if (!pl.isEmpty()) {
            TextView h = Ui.text(this, "Dai plugin", 12, Ui.MUTED);
            h.setTypeface(Ui.MEDIUM);
            h.setPadding(dp(4), dp(16), 0, dp(4));
            box.addView(h);
            box.addView(blockGrid(pl, b -> { dlg[0].dismiss(); addBlock(b); }));
        }
        TextView more = Ui.text(this, "Altri blocchi dai plugin…", 14, Ui.ACCENT);
        more.setPadding(dp(4), dp(16), 0, dp(4));
        more.setOnClickListener(v -> { dlg[0].dismiss(); startActivity(new Intent(this, PluginsActivity.class)); });
        box.addView(more);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(this).setTitle("Blocchi pronti").setView(sv).setNegativeButton("Chiudi", null).create();
        dlg[0].show();
    }

    private View blockGrid(List<Plugins.Block> bs, java.util.function.Consumer<Plugins.Block> pick) {
        Flow f = new Flow(this);
        for (Plugins.Block b : bs) {
            View v = new View(this) {
                @Override protected void onDraw(Canvas c) {
                    Diagram tmp = new Diagram();
                    tmp.textSize = 18;
                    Diagram.Node n = tmp.addNode(b.text.isEmpty() ? b.name : b.text, b.shape);
                    n.fill = b.fill; n.stroke = b.stroke; n.textColor = b.textColor; n.bold = b.bold;
                    tmp.fit(n);
                    float s = Math.min((getWidth() - dp(8)) / n.w, (getHeight() - dp(8)) / n.h);
                    s = Math.min(s, getResources().getDisplayMetrics().density * 0.8f);
                    c.translate(getWidth() / 2f - n.w * s / 2, getHeight() / 2f - n.h * s / 2);
                    c.scale(s, s);
                    tmp.draw(c, null, null);
                }
            };
            v.setContentDescription(b.name);
            v.setBackground(Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(12))));
            v.setOnClickListener(x -> pick.accept(b));
            f.addView(v, new ViewGroup.MarginLayoutParams(dp(150), dp(72)));
        }
        return f;
    }

    private void addBlock(Plugins.Block b) {
        change();
        Diagram d = view.diagram;
        Diagram.Node sel = view.selectedNode == null ? null : d.node(view.selectedNode);
        Diagram.Node n = d.addNode(b.text, b.shape);
        n.fill = b.fill; n.stroke = b.stroke; n.textColor = b.textColor; n.bold = b.bold;
        d.fit(n);
        if (sel != null) {
            d.connect(sel.id, n.id);
            placeNear(n, sel);
        } else {
            float[] c = view.center();
            n.x = c[0] - n.w / 2; n.y = c[1] - n.h / 2; n.placed = true;
            if (!"free".equals(d.layout)) d.autoLayout();
        }
        view.selectedNode = n.id;
        view.selectedEdge = null;
        changed();
        view.reveal(n);
    }

    // ================================================================ IA

    private void showAi() {
        if (!DiagramAI.available()) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        DiagramAI.Params p = new DiagramAI.Params();
        CheckBox useNote = new CheckBox(this);
        if (noteId != null) {
            useNote.setText(page >= 0 ? "Usa gli appunti di questa pagina" : "Usa gli appunti della nota");
            useNote.setChecked(true);
            box.addView(useNote);
        }
        EditText topic = new EditText(this);
        topic.setHint(noteId != null ? "Su cosa concentrarsi (facoltativo)" : "Argomento, es. «La fotosintesi»");
        topic.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.addView(topic);
        box.addView(label("Tipo"));
        box.addView(chips(DiagramAI.KIND_NAMES, 0, i -> p.kind = i));
        box.addView(label("Quanto dettagliata"));
        box.addView(chips(DiagramAI.DETAIL_NAMES, 1, i -> p.detail = i));
        CheckBox dsa = new CheckBox(this);
        dsa.setText("Stile DSA/BES: parole chiave brevi, pittogrammi, colori per livello");
        dsa.setChecked(true);
        box.addView(dsa);
        List<Plugins.StudyTool> tools = new ArrayList<>();
        for (Plugins.StudyTool t : Plugins.studyTools(this)) if ("diagram".equals(t.output)) tools.add(t);
        final int[] tool = {-1};
        // aperta dalla nota con uno strumento dei plugin già scelto
        String wanted = getIntent().getStringExtra("pluginTool");
        if (wanted != null) for (int i = 0; i < tools.size(); i++) if (tools.get(i).name.equals(wanted)) { tool[0] = i; break; }
        if (!tools.isEmpty()) {
            box.addView(label("Strumento dei plugin (facoltativo)"));
            String[] names = new String[tools.size() + 1];
            names[0] = "Nessuno";
            for (int i = 0; i < tools.size(); i++) names[i + 1] = tools.get(i).name;
            box.addView(chips(names, tool[0] + 1, i -> tool[0] = i - 1));
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("Crea la mappa con l'IA").setView(sv)
                .setPositiveButton("Crea", (d, w) -> {
                    p.topic = topic.getText().toString();
                    p.dsa = dsa.isChecked();
                    if (noteId != null && useNote.isChecked()) {
                        p.noteId = noteId;
                        p.pageFrom = page; p.pageTo = page;
                    }
                    if (p.noteId == null && p.topic.trim().isEmpty()) { Ui.toast(this, "Scrivi un argomento"); return; }
                    if (tool[0] >= 0) p.extra = tools.get(tool[0]).prompt;
                    DiagramAI.ready(this, p.noteId != null, () -> runAi(p));
                })
                .setNegativeButton("Annulla", null).show();
    }

    private TextView label(String s) {
        TextView t = Ui.text(this, s, 12, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(0, dp(12), 0, dp(4));
        return t;
    }

    private View chips(String[] names, int sel, java.util.function.IntConsumer pick) {
        Flow f = new Flow(this);
        TextView[] ts = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = Ui.text(this, names[i], 14, Ui.INK);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(12), 0, dp(12), 0);
            ts[i] = t;
            t.setOnClickListener(v -> {
                pick.accept(idx);
                for (int k = 0; k < ts.length; k++) chipLook(ts[k], k == idx);
            });
            chipLook(t, i == sel);
            ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(-2, dp(36));
            lp.setMargins(0, 0, dp(8), dp(8));
            f.addView(t, lp);
        }
        return f;
    }

    private void chipLook(TextView t, boolean on) {
        t.setTextColor(on ? Ui.ACCENT : Ui.INK);
        t.setTypeface(on ? Ui.MEDIUM : android.graphics.Typeface.DEFAULT);
        t.setBackground(on ? Ui.round(Ui.ACCENT_SOFT, dp(18)) : Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(18)));
    }

    private AlertDialog progress(String msg) {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(24), dp(24), dp(24), dp(16));
        box.addView(new android.widget.ProgressBar(this), new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView t = Ui.text(this, msg, 16, Ui.INK);
        t.setPadding(dp(16), 0, 0, 0);
        box.addView(t);
        AlertDialog d = new AlertDialog.Builder(this).setView(box).setCancelable(false).create();
        d.show();
        return d;
    }

    private void runAi(DiagramAI.Params p) {
        AlertDialog pd = progress("Sto creando la mappa…");
        bg.execute(() -> {
            try {
                Diagram d = DiagramAI.generate(this, p);
                runOnUiThread(() -> {
                    pd.dismiss();
                    if (isFinishing()) return;
                    change();
                    d.id = view.diagram.id;
                    view.diagram = d;
                    view.selectedNode = null; view.selectedEdge = null;
                    changed();
                    view.fit();
                });
            } catch (Throwable e) {
                runOnUiThread(() -> { pd.dismiss(); Ui.toast(this, Net.explain(e)); });
            }
        });
    }

    private void expandAi(Diagram.Node n) {
        DiagramAI.ready(this, false, () -> {
            AlertDialog pd = progress("Cerco cosa aggiungere…");
            final Diagram snap = view.diagram.copy();
            bg.execute(() -> {
                try {
                    List<String> kids = DiagramAI.expand(this, snap, snap.node(n.id), view.diagram.readable);
                    runOnUiThread(() -> {
                        pd.dismiss();
                        if (kids.isEmpty()) { Ui.toast(this, "Nessun blocco da aggiungere"); return; }
                        Diagram.Node target = view.diagram.node(n.id);
                        if (target == null) return;
                        change();
                        for (String k : kids) {
                            Diagram.Node c = view.diagram.addNode(k, "round");
                            styleLike(c, target);
                            view.diagram.connect(target.id, c.id);
                            c.placed = false;
                        }
                        view.diagram.autoLayout();
                        changed();
                        view.fit();
                    });
                } catch (Throwable e) {
                    runOnUiThread(() -> { pd.dismiss(); Ui.toast(this, Net.explain(e)); });
                }
            });
        });
    }

    // ================================================================ lettura ad alta voce

    private void ensureTts(Runnable then) {
        if (tts != null && ttsReady) { then.run(); return; }
        if (tts == null) {
            tts = new TextToSpeech(this, st -> {
                ttsReady = st == TextToSpeech.SUCCESS;
                if (!ttsReady) { runOnUiThread(() -> Ui.toast(this, "La sintesi vocale non è disponibile su questo dispositivo")); return; }
                tts.setLanguage(Locale.ITALIAN);
                tts.setSpeechRate(0.92f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { runOnUiThread(() -> { view.readingNode = id.startsWith("end") ? null : id; view.invalidate(); }); }
                    @Override public void onDone(String id) {
                        if (id.startsWith("end")) runOnUiThread(() -> { reading = false; view.readingNode = null; view.invalidate(); refresh(); });
                    }
                    @Override public void onError(String id) { runOnUiThread(() -> { reading = false; view.readingNode = null; refresh(); }); }
                });
                runOnUiThread(then);
            });
        }
    }

    /** Testo da leggere: senza pittogrammi, che la sintesi vocale leggerebbe col loro nome. */
    private static String spoken(String s) {
        return s.replaceAll("[\\p{So}\\p{Cn}\\uFE0F\\u200D]", " ").replace('[', ' ').replace(']', ' ').trim();
    }

    private void speak(String text, String id) {
        ensureTts(() -> {
            tts.stop();
            reading = true;
            refresh();
            tts.speak(spoken(text), TextToSpeech.QUEUE_FLUSH, null, id);
            tts.speak("", TextToSpeech.QUEUE_ADD, null, "end");
        });
    }

    private void toggleReading() {
        if (reading) {
            if (tts != null) tts.stop();
            reading = false;
            view.readingNode = null;
            view.invalidate();
            refresh();
            return;
        }
        ensureTts(() -> {
            tts.stop();
            reading = true;
            refresh();
            List<Diagram.Node> order = view.diagram.readingOrder();
            // se un blocco è scelto si parte da lì
            int start = 0;
            if (view.selectedNode != null) for (int i = 0; i < order.size(); i++) if (order.get(i).id.equals(view.selectedNode)) start = i;
            boolean first = true;
            for (int i = start; i < order.size(); i++) {
                Diagram.Node n = order.get(i);
                String t = spoken(n.text);
                if (t.isEmpty()) continue;
                tts.speak(t, first ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, n.id);
                tts.playSilentUtterance(350, TextToSpeech.QUEUE_ADD, "gap" + i);
                first = false;
            }
            tts.speak("", TextToSpeech.QUEUE_ADD, null, "end");
        });
    }

    // ================================================================ altro e salvataggio

    private void showMore(View anchor) {
        Sheet s = new Sheet(this);
        s.item("zoom", "Inquadra tutta la mappa", view::fit);
        s.item("puzzle", "Plugin", () -> startActivity(new Intent(this, PluginsActivity.class)));
        s.divider();
        s.danger("trash", "Esci senza salvare", () -> {
            if (!dirty) { finish(); return; }
            Ui.confirm(this, "Esci senza salvare?", "Le modifiche alla mappa andranno perse.", "Esci", () -> { dirty = false; isNew = false; finish(); });
        });
        s.show(anchor);
    }

    @Override public void onBackPressed() { finishSaving(); }

    private void finishSaving() {
        if (!dirty && !isNew) { dropDraft(); finish(); return; }
        if (view.diagram.nodes.isEmpty()) {
            Ui.toast(this, "La mappa è vuota: non la inserisco");
            dropDraft();
            finish();
            return;
        }
        final Diagram d = view.diagram.copy();
        AlertDialog pd = progress("Salvo la mappa…");
        bg.execute(() -> {
            try {
                Object[] r = d.save(dir);
                runOnUiThread(() -> {
                    pd.dismiss();
                    Intent out = new Intent();
                    out.putExtra("file", (String) r[0]);
                    out.putExtra("w", (Integer) r[1]);
                    out.putExtra("h", (Integer) r[2]);
                    out.putExtra("diagramId", d.id);
                    if (oldFile != null) out.putExtra("oldFile", oldFile);
                    setResult(RESULT_OK, out);
                    dropDraft();
                    finish();
                });
            } catch (Throwable e) {
                runOnUiThread(() -> { pd.dismiss(); Ui.toast(this, "Impossibile salvare la mappa: " + e.getMessage()); });
            }
        });
    }
}
