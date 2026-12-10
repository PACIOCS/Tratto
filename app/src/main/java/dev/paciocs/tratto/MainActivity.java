package dev.paciocs.tratto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.Collator;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/** Libreria: elenco delle note, materie, ricerca, importazione PDF e creazione di nuove note. */
public class MainActivity extends Activity {

    // ---------------- costanti ----------------

    public static final int[] SUBJECT_COLORS = {0xFF2F5D8A, 0xFF5B8A6B, 0xFFC0643F, 0xFFC9A03A,
            0xFF7D4E7A, 0xFF5E6B78, 0xFFA8433F, 0xFF2F7F86};
    public static final String[] SUBJECT_COLOR_NAMES = {"Blu inchiostro", "Verde salvia", "Terracotta", "Ocra",
            "Prugna", "Ardesia", "Rosso mattone", "Ottanio"};

    private static final String SEC_ALL = "all", SEC_RECENT = "recent", SEC_AUDIO = "audio", SEC_PDF = "pdf";
    private static final String SUBJ_PREFIX = "s:";
    private static final String[] SORT_NAMES = {"Modificate di recente", "Titolo A–Z", "Create di recente"};
    private static final int REQ_PDF = 41, REQ_SCAN = 42, REQ_BACKUP_EXPORT = 43, REQ_BACKUP_IMPORT = 44;
    private static final long WEEK = 7L * 24 * 60 * 60 * 1000;
    private static final int TRANSPARENT = 0x00000000;
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    // ---------------- stato ----------------

    private NoteStore store;
    private SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbExec = Executors.newFixedThreadPool(2);
    private LruCache<String, Bitmap> thumbCache;
    private final HashSet<String> pendingThumbs = new HashSet<>();

    private ArrayList<Note> allNotes = new ArrayList<>();
    private ArrayList<NoteStore.Subject> subjects = new ArrayList<>();
    private ArrayList<NoteStore.Group> groups = new ArrayList<>();
    private HashMap<String, Long> thumbStamps = new HashMap<>();
    /** Data di ink.txt (testo indicizzato) per nota: rientra nella chiave della cache della ricerca. */
    private HashMap<String, Long> inkStamps = new HashMap<>();
    private final ArrayList<Note> shown = new ArrayList<>();
    private int loadGen = 0;
    private boolean loadedOnce = false;

    // ricerca nel contenuto (scrittura riconosciuta + testo digitato)
    private final ExecutorService indexExec = Executors.newSingleThreadExecutor();
    /** Indice del contenuto per id nota; valido finché {@link ContentIndex#key} coincide con id@modified@ink. Solo thread UI. */
    private final HashMap<String, ContentIndex> contentCache = new HashMap<>();
    private final HashSet<String> pendingContent = new HashSet<>();
    /** Estratti da mostrare sotto il titolo per le note trovate nel contenuto. */
    private final HashMap<String, String> snippets = new HashMap<>();
    private final Runnable refilter = () -> { if (!this.query.isEmpty()) applyFilter(); };

    private String section = SEC_ALL;
    private String query = "";
    private int sortMode = 0;
    private int bottomInset = 0;

    // selezione multipla
    private boolean selecting = false;
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();

    // ---------------- viste ----------------

    private LinearLayout root;
    private LinearLayout sidebarList;
    private ScrollView sidebarScroll;
    private LinearLayout sidebarFooter;
    private TextView sectionTitle, sectionCount;
    private LinearLayout headerRow, selBar;
    private TextView selCount;
    private EditText search;
    private GridView grid;
    private TextView empty;
    private NotesAdapter adapter;
    private boolean narrow;

    private final SimpleDateFormat cardDate = new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.ITALIAN);
    private final SimpleDateFormat titleDate = new SimpleDateFormat("d MMM yyyy", Locale.ITALIAN);

    // =====================================================================
    // ciclo di vita
    // =====================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.init(this);
        super.onCreate(savedInstanceState);
        store = new NoteStore(this);
        prefs = getSharedPreferences("library", MODE_PRIVATE);
        sortMode = Math.max(0, Math.min(2, prefs.getInt("sort", 0)));
        section = prefs.getString("section", SEC_ALL);
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        thumbCache = new LruCache<String, Bitmap>(Math.max(4096, maxKb / 8)) {
            @Override protected int sizeOf(String key, Bitmap b) { return Math.max(1, b.getByteCount() / 1024); }
        };
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        buildUi();
        // dopo un aggiornamento: le novità di questa versione
        if (savedInstanceState == null) main.post(() -> { if (!isFinishing()) WhatsNew.maybeShow(this); });
    }

    private int themeAtCreate = -1;

    @Override
    protected void onResume() {
        super.onResume();
        if (themeAtCreate == -1) themeAtCreate = Ui.themePref(this);
        else if (themeAtCreate != Ui.themePref(this)) { recreate(); return; }
        reload();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        selIconsOnly = false; // con la nuova larghezza si riprova con i pulsanti con il testo
        buildUi();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        io.shutdown();
        thumbExec.shutdownNow();
        indexExec.shutdownNow();
    }

    /** Barre di sistema coerenti col tema. */
    private void setupSystemBars() {
        Ui.styleWindow(this);
    }


    // =====================================================================
    // costruzione interfaccia
    // =====================================================================

    private int dp(float v) { return Ui.dp(this, v); }

    private void buildUi() {
        Configuration cfg = getResources().getConfiguration();
        narrow = cfg.screenWidthDp < 600;
        int mainWidthDp = cfg.screenWidthDp - (narrow ? 0 : 241);
        boolean singleRow = mainWidthDp >= 760;

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Ui.BAR);
        root.setFocusableInTouchMode(true);

        // ---- barra laterale ----
        if (!narrow) {
            sidebarScroll = new ScrollView(this);
            sidebarScroll.setBackgroundColor(Ui.BAR);
            sidebarScroll.setVerticalScrollBarEnabled(false);
            sidebarScroll.setClipToPadding(false);
            LinearLayout side = new LinearLayout(this);
            side.setOrientation(LinearLayout.VERTICAL);
            side.setPadding(0, dp(24), 0, dp(24));
            TextView app = Ui.text(this, "Tratto", 20, Ui.INK);
            app.setTypeface(Ui.MEDIUM);
            app.setPadding(dp(24), 0, dp(24), dp(24));
            side.addView(app);
            sidebarList = new LinearLayout(this);
            sidebarList.setOrientation(LinearLayout.VERTICAL);
            side.addView(sidebarList);
            sidebarScroll.addView(side);

            LinearLayout sideCol = new LinearLayout(this);
            sideCol.setOrientation(LinearLayout.VERTICAL);
            sideCol.setBackgroundColor(Ui.BAR);
            sideCol.addView(sidebarScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            View fdiv = new View(this);
            fdiv.setBackgroundColor(Ui.LINE);
            // assistente di studio, sopra il piè di pagina
            LinearLayout ai = navRowBase(false);
            View aic = new View(this);
            aic.setBackground(new IconDrawable("checklist", Ui.MUTED, dp(18)));
            ai.addView(aic, new LinearLayout.LayoutParams(dp(18), dp(18)));
            TextView ait = Ui.text(this, "Assistente di studio", 14, Ui.INK);
            ait.setSingleLine(true);
            LinearLayout.LayoutParams aitl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            aitl.leftMargin = dp(12);
            ai.addView(ait, aitl);
            ai.setOnClickListener(v -> startActivity(new Intent(this, StudyActivity.class)));
            ai.setContentDescription("Assistente di studio");
            LinearLayout.LayoutParams ail = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
            ail.setMargins(dp(12), dp(4), dp(12), dp(4));
            sideCol.addView(ai, ail);
            LinearLayout plug = navRowBase(false);
            View pic = new View(this);
            pic.setBackground(new IconDrawable("puzzle", Ui.MUTED, dp(18)));
            plug.addView(pic, new LinearLayout.LayoutParams(dp(18), dp(18)));
            TextView pit = Ui.text(this, "Plugin", 14, Ui.INK);
            pit.setSingleLine(true);
            LinearLayout.LayoutParams pitl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            pitl.leftMargin = dp(12);
            plug.addView(pit, pitl);
            plug.setOnClickListener(v -> startActivity(new Intent(this, PluginsActivity.class)));
            plug.setContentDescription("Plugin");
            LinearLayout.LayoutParams pll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
            pll.setMargins(dp(12), 0, dp(12), dp(4));
            sideCol.addView(plug, pll);
            sideCol.addView(fdiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

            // piè di pagina: backup e aspetto
            sidebarFooter = new LinearLayout(this);
            sidebarFooter.setOrientation(LinearLayout.HORIZONTAL);
            sidebarFooter.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout backup = navRowBase(false);
            View bic = new View(this);
            bic.setBackground(new IconDrawable("folder", Ui.MUTED, dp(18)));
            backup.addView(bic, new LinearLayout.LayoutParams(dp(18), dp(18)));
            TextView bt = Ui.text(this, "Backup e ripristino", 14, Ui.INK);
            bt.setSingleLine(true);
            bt.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams btl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            btl.leftMargin = dp(12);
            backup.addView(bt, btl);
            backup.setOnClickListener(v -> showBackupDialog());
            backup.setContentDescription("Backup e ripristino");
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, dp(40), 1f);
            bl.leftMargin = dp(12);
            sidebarFooter.addView(backup, bl);
            IconButton settings = new IconButton(this, "settings");
            settings.setIconColor(Ui.MUTED);
            settings.setContentDescription("Impostazioni");
            settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
            LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(dp(40), dp(40));
            stl.leftMargin = dp(4);
            stl.rightMargin = dp(12);
            sidebarFooter.addView(settings, stl);
            sideCol.addView(sidebarFooter, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            root.addView(sideCol, new LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.MATCH_PARENT));
            View div = new View(this);
            div.setBackgroundColor(Ui.LINE);
            root.addView(div, new LinearLayout.LayoutParams(Math.max(1, dp(1)), ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            sidebarScroll = null;
            sidebarList = null;
            sidebarFooter = null;
        }

        // ---- area principale ----
        LinearLayout mainCol = new LinearLayout(this);
        mainCol.setOrientation(LinearLayout.VERTICAL);
        mainCol.setBackgroundColor(Ui.BG);
        root.addView(mainCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        int hp = narrow ? dp(16) : dp(32);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(hp, dp(24), hp, dp(8));
        mainCol.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(row1, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        headerRow = row1;
        selBar = buildSelectionBar();
        header.addView(selBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        // titolo (o menu a tendina su schermi stretti)
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.HORIZONTAL);
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        sectionTitle = Ui.text(this, "", narrow ? 20 : 24, Ui.INK);
        sectionTitle.setTypeface(Ui.MEDIUM);
        sectionTitle.setSingleLine(true);
        sectionTitle.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(sectionTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f));
        if (narrow) {
            View chev = new View(this);
            chev.setBackground(new IconDrawable("chevron_down", Ui.INK, dp(20)));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(20), dp(20));
            clp.leftMargin = dp(4);
            titleBox.addView(chev, clp);
            titleBox.setPadding(dp(8), dp(4), dp(8), dp(4));
            titleBox.setBackground(ripple(Ui.round(TRANSPARENT, dp(10)), dp(10)));
            titleBox.setOnClickListener(this::showSectionDropdown);
            titleBox.setContentDescription("Scegli la sezione");
            sectionCount = null;
        } else {
            sectionCount = Ui.text(this, "", 14, Ui.MUTED);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.leftMargin = dp(12);
            cl.topMargin = dp(4);
            titleBox.addView(sectionCount, cl);
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (narrow) tlp.leftMargin = -dp(8);
        row1.addView(titleBox, tlp);

        // campo di ricerca
        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Cerca nelle note");
        search.setHintTextColor(Ui.MUTED);
        search.setTextColor(Ui.INK);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(10)));
        search.setPadding(dp(12), 0, dp(12), 0);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setCompoundDrawablePadding(dp(8));
        search.setCompoundDrawables(new IconDrawable("search", Ui.MUTED, dp(18)), null, null, null);
        search.setText(query);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                applyFilter();
            }
        });
        search.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard(v);
                return true;
            }
            return false;
        });
        if (singleRow) {
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(280), dp(40));
            slp.leftMargin = dp(16);
            row1.addView(search, slp);
        }

        // selezione multipla
        View selectBtn;
        if (narrow) {
            IconButton b = new IconButton(this, "check");
            b.setContentDescription("Seleziona");
            selectBtn = b;
        } else {
            selectBtn = textButton("Seleziona", null, Ui.INK);
        }
        selectBtn.setOnClickListener(v -> enterSelection(null));
        LinearLayout.LayoutParams sbl = new LinearLayout.LayoutParams(narrow ? dp(40) : ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        sbl.leftMargin = narrow ? dp(4) : dp(8);
        row1.addView(selectBtn, sbl);

        // ordinamento
        IconButton sort = new IconButton(this, "sort");
        sort.setContentDescription("Ordina");
        sort.setOnClickListener(v -> {
            sortMode = (sortMode + 1) % 3;
            prefs.edit().putInt("sort", sortMode).apply();
            Ui.toast(this, "Ordinamento: " + SORT_NAMES[sortMode]);
            applyFilter();
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(dp(40), dp(40));
        sl.leftMargin = narrow ? dp(4) : dp(8);
        row1.addView(sort, sl);
        // su schermi stretti «Aspetto» e «Backup e ripristino» stanno nel menu delle sezioni

        // nuova nota + menu (lavagna, PDF, scansione)
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        al.leftMargin = dp(8);
        row1.addView(newNoteButton(), al);

        if (!singleRow) {
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
            slp.topMargin = dp(12);
            header.addView(search, slp);
        }

        // ---- griglia ----
        FrameLayout body = new FrameLayout(this);
        mainCol.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(narrow ? 156 : 200));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(narrow ? 16 : 20));
        grid.setVerticalSpacing(dp(narrow ? 16 : 20));
        grid.setClipToPadding(false);
        grid.setSelector(new ColorDrawable(TRANSPARENT));
        grid.setDrawSelectorOnTop(false);
        grid.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        adapter = new NotesAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= shown.size()) return;
            if (selecting) toggleSelected(shown.get(pos));
            else openNote(shown.get(pos).id);
        });
        // pressione lunga: trascina la nota su una cartella della barra laterale (il menu è sul pulsante «altro»);
        // su schermi stretti, senza barra laterale, apre il menu
        grid.setOnItemLongClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= shown.size()) return true;
            Note n = shown.get(pos);
            if (narrow) {
                if (selecting) toggleSelected(n);
                else showNoteMenu(v, n);
            } else if (selecting && !selected.contains(n.id)) {
                toggleSelected(n);
            } else {
                startNoteDrag(v, n);
            }
            return true;
        });
        body.addView(grid, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        empty = Ui.text(this, "", 16, Ui.MUTED);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(32), dp(32), dp(32), dp(32));
        empty.setVisibility(View.GONE);
        body.addView(empty, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        applyBottomInset();

        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, ins) -> {
                android.graphics.Insets b = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(b.left, b.top, b.right, 0);
                bottomInset = b.bottom;
                applyBottomInset();
                return WindowInsets.CONSUMED;
            });
        }

        setContentView(root);
        setupSystemBars();
        root.requestFocus();
        refreshSidebar();
        applyFilter();
        updateSelectionUi();
    }

    private void applyBottomInset() {
        if (grid != null) {
            int hp = narrow ? dp(16) : dp(32);
            grid.setPadding(hp, dp(16), hp, dp(32) + bottomInset);
        }
        if (sidebarFooter != null) sidebarFooter.setPadding(0, dp(8), 0, dp(12) + bottomInset);
    }

    private Drawable ripple(Drawable content, float radius) {
        // la maschera serve solo come forma: conta l'alfa, non il colore
        return Ui.ripple(content, Ui.round(0xFF000000, radius));
    }

    private static GradientDrawable corners(int color, float tl, float tr, float br, float bl) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadii(new float[]{tl, tl, tr, tr, br, br, bl, bl});
        return g;
    }

    /** Pulsante principale «Nuova nota» con un chevron accanto che apre le altre opzioni di creazione. */
    private View newNoteButton() {
        float r = dp(10);
        int fg = Ui.ON_ACCENT;
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(LinearLayout.HORIZONTAL);

        TextView t = Ui.text(this, "Nuova nota", 14, fg);
        t.setTypeface(Ui.MEDIUM);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(12), 0, dp(16), 0);
        t.setSingleLine(true);
        t.setCompoundDrawablePadding(dp(8));
        t.setCompoundDrawables(new IconDrawable("plus", fg, dp(18)), null, null, null);
        t.setBackground(Ui.ripple(corners(Ui.ACCENT, r, 0, 0, r), null));
        t.setClickable(true);
        t.setFocusable(true);
        t.setOnClickListener(v -> showNewNoteDialog());
        split.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout more = new FrameLayout(this);
        more.setBackground(Ui.ripple(corners(Ui.ACCENT, 0, r, r, 0), null));
        View chev = new View(this);
        chev.setBackground(new IconDrawable("chevron_down", fg, dp(18)));
        more.addView(chev, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        more.setClickable(true);
        more.setFocusable(true);
        more.setContentDescription("Altre opzioni di creazione");
        more.setOnClickListener(this::showCreateMenu);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT);
        ml.leftMargin = Math.max(1, dp(1));
        split.addView(more, ml);
        return split;
    }

    private void showCreateMenu(View anchor) {
        boolean scan = false;
        try { scan = Ink.available(this); } catch (Throwable e) { e.printStackTrace(); }
        Sheet sh = new Sheet(this).width(280)
                .item("pen", "Nuova nota", this::showNewNoteDialog)
                .item("board", "Nuova lavagna infinita", this::showNewWhiteboardDialog)
                .item("diagram", "Nuova mappa", "Blocchi pronti e basi da cui partire", false, false, () -> createDiagramNote(false));
        if (DiagramAI.available()) sh.item("sparkle", "Nuova mappa con l'IA", "Anche in stile DSA e BES", false, false, () -> createDiagramNote(true));
        sh.divider()
                .item("pdf", "Importa PDF", this::pickPdf);
        if (scan) sh.item("scan", "Scansiona documento", this::startScan);
        sh.show(anchor);
    }

    private void hideKeyboard(View v) {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        v.clearFocus();
    }

    // =====================================================================
    // dati
    // =====================================================================

    private void reload() {
        final int gen = ++loadGen;
        io.execute(() -> {
            final ArrayList<Note> list = store.listNotes();
            final ArrayList<NoteStore.Subject> subs = store.loadSubjects();
            final ArrayList<NoteStore.Group> grps = store.loadGroups();
            final HashMap<String, Long> stamps = new HashMap<>();
            final HashMap<String, Long> inks = new HashMap<>();
            for (Note n : list) {
                File t = n.file("thumb.png");
                stamps.put(n.id, t.exists() ? t.lastModified() : 0L);
                File k = n.file("ink.txt");
                inks.put(n.id, k.exists() ? k.lastModified() : 0L);
            }
            main.post(() -> {
                if (gen != loadGen || isDestroyed()) return;
                allNotes = list;
                subjects = subs;
                groups = grps;
                // via dalla selezione le note che non esistono più
                HashSet<String> ids = new HashSet<>();
                for (Note n : list) ids.add(n.id);
                if (selected.retainAll(ids)) updateSelectionUi();
                thumbStamps = stamps;
                inkStamps = inks;
                loadedOnce = true;
                if (section.startsWith(SUBJ_PREFIX) && subject(subjectIdOf(section)) == null) setSection(SEC_ALL);
                refreshSidebar();
                applyFilter();
            });
        });
    }

    private NoteStore.Subject subject(String id) {
        if (id == null || id.isEmpty()) return null;
        for (NoteStore.Subject s : subjects) if (s.id.equals(id)) return s;
        return null;
    }

    /** La cartella id è folder o sta dentro folder (a qualsiasi profondità). */
    private boolean within(String id, String folder) {
        HashSet<String> seen = new HashSet<>();
        while (id != null && !id.isEmpty() && seen.add(id)) {
            if (id.equals(folder)) return true;
            NoteStore.Subject s = subject(id);
            id = s == null ? null : s.parent;
        }
        return false;
    }

    private ArrayList<NoteStore.Subject> children(String parent) {
        ArrayList<NoteStore.Subject> out = new ArrayList<>();
        for (NoteStore.Subject s : subjects) if (parentOf(s).equals(parent)) out.add(s);
        return out;
    }

    /** Cartella madre esistente ("" se al primo livello o se la madre non c'è più). */
    private String parentOf(NoteStore.Subject s) {
        return s.parent != null && !s.parent.isEmpty() && subject(s.parent) != null && !s.parent.equals(s.id) ? s.parent : "";
    }

    /** Cartelle in ordine di albero, con la profondità (per gli elenchi a scelta). */
    private void tree(String parent, int depth, ArrayList<NoteStore.Subject> out, ArrayList<Integer> depths, String skip) {
        for (NoteStore.Subject s : children(parent)) {
            if (s.id.equals(skip)) continue;
            out.add(s);
            depths.add(depth);
            tree(s.id, depth + 1, out, depths, skip);
        }
    }

    private static String indent(int depth) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < depth; i++) b.append("      ");
        return b.toString();
    }

    private static String subjectIdOf(String sec) {
        return sec.startsWith(SUBJ_PREFIX) ? sec.substring(SUBJ_PREFIX.length()) : "";
    }

    /** Id della materia selezionata, oppure "" se la sezione non è una materia. */
    private String currentSubjectId() { return subjectIdOf(section); }

    /** Nome di una nuova nota secondo il modello delle impostazioni. */
    private String newNoteName() {
        NoteStore.Subject s = subject(currentSubjectId());
        String sid = currentSubjectId();
        int n = 1;
        for (Note x : allNotes) if (sid == null || sid.isEmpty() || sid.equals(x.subject)) n++;
        return Settings.formatNoteName(Settings.noteName(this), s == null ? "" : s.name, new Date(), n);
    }

    private boolean inSection(Note n, String sec, long now) {
        switch (sec) {
            case SEC_ALL: return true;
            case SEC_RECENT: return now - n.modified <= WEEK;
            case SEC_AUDIO: return !n.recordings.isEmpty();
            case SEC_PDF: return n.hasPdf;
            default:
                return sec.startsWith(SUBJ_PREFIX) && within(n.subject, subjectIdOf(sec));
        }
    }

    private int countIn(String sec) {
        long now = System.currentTimeMillis();
        int c = 0;
        for (Note n : allNotes) if (inSection(n, sec, now)) c++;
        return c;
    }

    private String sectionName(String sec) {
        switch (sec) {
            case SEC_ALL: return "Tutte le note";
            case SEC_RECENT: return "Recenti";
            case SEC_AUDIO: return "Con audio";
            case SEC_PDF: return "PDF";
            default:
                NoteStore.Subject s = subject(subjectIdOf(sec));
                return s != null ? s.name : "Tutte le note";
        }
    }

    private void setSection(String sec) {
        section = sec;
        prefs.edit().putString("section", sec).apply();
    }

    private void selectSection(String sec) {
        setSection(sec);
        refreshSidebar();
        applyFilter();
        if (grid != null) grid.setSelection(0);
    }

    private void applyFilter() {
        if (grid == null || adapter == null) return;
        long now = System.currentTimeMillis();
        String q = fold(query);
        shown.clear();
        snippets.clear();
        for (Note n : allNotes) {
            if (!inSection(n, section, now)) continue;
            if (!q.isEmpty()) {
                if (n.title == null || !fold(n.title).contains(q)) {
                    String snip = contentMatch(n, q);
                    if (snip == null) continue;
                    snippets.put(n.id, snip);
                }
            }
            shown.add(n);
        }
        if (sortMode == 1) {
            final Collator col = Collator.getInstance(Locale.ITALIAN);
            col.setStrength(Collator.SECONDARY);
            Collections.sort(shown, (a, b) -> col.compare(a.title == null ? "" : a.title, b.title == null ? "" : b.title));
        } else if (sortMode == 2) {
            Collections.sort(shown, (a, b) -> Long.compare(b.created, a.created));
        } else {
            Collections.sort(shown, (a, b) -> Long.compare(b.modified, a.modified));
        }
        adapter.notifyDataSetChanged();

        sectionTitle.setText(sectionName(section));
        int total = countIn(section);
        if (sectionCount != null) sectionCount.setText(!loadedOnce ? "" : total == 1 ? "1 nota" : total + " note");

        if (!loadedOnce) {
            empty.setVisibility(View.GONE);
        } else if (shown.isEmpty()) {
            if (!q.isEmpty()) empty.setText(pendingContent.isEmpty()
                    ? "Nessuna nota corrisponde a «" + query + "»"
                    : "Ricerca nel contenuto delle note…");
            else if (allNotes.isEmpty() || section.equals(SEC_ALL) || section.startsWith(SUBJ_PREFIX))
                empty.setText("Ancora nessuna nota: tocca «Nuova nota» per iniziare");
            else empty.setText("Nessuna nota in questa sezione");
            empty.setVisibility(View.VISIBLE);
        } else {
            empty.setVisibility(View.GONE);
        }
    }

    // =====================================================================
    // ricerca nel contenuto
    // =====================================================================

    /** Testo di una nota normalizzato per la ricerca, con la mappa verso le posizioni del testo originale. */
    private static final class ContentIndex {
        final String key, raw, folded;
        final int[] map;
        ContentIndex(String key, String raw, String folded, int[] map) {
            this.key = key; this.raw = raw; this.folded = folded; this.map = map;
        }
    }

    /** Minuscole, senza accenti, spazi compattati: «Perché  Così» → «perche cosi». */
    private static String fold(String s) {
        if (s == null || s.isEmpty()) return "";
        String n = MARKS.matcher(Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)).replaceAll("");
        return n.replaceAll("\\s+", " ").trim();
    }

    private static ContentIndex buildIndex(String key, String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        int[] map = new int[raw.length() + 8];
        int n = 0;
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            int len = Character.charCount(cp);
            String f;
            if (Character.isWhitespace(cp)) {
                f = n > 0 && sb.charAt(n - 1) == ' ' ? "" : " ";
            } else if (cp < 128) {
                f = String.valueOf((char) Character.toLowerCase(cp));
            } else {
                f = MARKS.matcher(Normalizer.normalize(raw.substring(i, i + len).toLowerCase(Locale.ROOT),
                        Normalizer.Form.NFD)).replaceAll("");
            }
            for (int k = 0; k < f.length(); k++) {
                if (n >= map.length) map = java.util.Arrays.copyOf(map, map.length * 2 + 8);
                sb.append(f.charAt(k));
                map[n++] = i;
            }
            i += len;
        }
        return new ContentIndex(key, raw, sb.toString(), map);
    }

    /**
     * Cerca {@code q} (già normalizzata) nel contenuto della nota. Restituisce l'estratto da mostrare,
     * oppure null se non corrisponde o se il contenuto non è ancora stato letto (in tal caso ne chiede la lettura).
     */
    private String contentMatch(Note n, String q) {
        Long ink = inkStamps.get(n.id);
        String key = n.id + "@" + n.modified + "@" + (ink == null ? 0L : ink);
        ContentIndex ci = contentCache.get(n.id);
        if (ci == null || !ci.key.equals(key)) {
            requestContent(n, key);
            if (ci == null) return null; // nel frattempo si usa l'indice precedente, se c'è
        }
        if (ci.folded.isEmpty()) return null;
        int idx = ci.folded.indexOf(q);
        if (idx < 0) return null;
        int start = ci.map[idx];
        int end = ci.map[Math.min(ci.folded.length() - 1, idx + q.length() - 1)] + 1;
        return snippet(ci.raw, start, end);
    }

    private static String snippet(String raw, int start, int end) {
        int from = Math.max(0, start - 28);
        if (from > 0) {
            int sp = raw.indexOf(' ', from);
            if (sp >= 0 && sp < start) from = sp + 1;
        }
        int to = Math.min(raw.length(), Math.max(end, start) + 60);
        if (to < raw.length()) {
            int sp = raw.lastIndexOf(' ', to);
            if (sp > end) to = sp;
        }
        String body = raw.substring(from, Math.max(from, to)).replaceAll("\\s+", " ").trim();
        return "«" + (from > 0 ? "…" : "") + body + (to < raw.length() ? "…" : "") + "»";
    }

    private void requestContent(final Note n, final String key) {
        if (pendingContent.contains(key)) return;
        pendingContent.add(key);
        try {
            indexExec.execute(() -> {
                String raw = null;
                try {
                    raw = Ink.indexedText(n);
                } catch (Throwable e) {
                    e.printStackTrace();
                }
                final ContentIndex ci = buildIndex(key, raw == null ? "" : raw);
                main.post(() -> {
                    pendingContent.remove(key);
                    if (isDestroyed()) return;
                    contentCache.put(n.id, ci);
                    main.removeCallbacks(refilter);
                    main.postDelayed(refilter, pendingContent.isEmpty() ? 0 : 200);
                });
            });
        } catch (Exception e) {
            pendingContent.remove(key);
        }
    }

    // =====================================================================
    // barra laterale
    // =====================================================================

    private void refreshSidebar() {
        if (sidebarList == null) return;
        sidebarList.removeAllViews();
        addNav(SEC_ALL, "pages", 0);
        addNav(SEC_RECENT, "list", 0);
        addNav(SEC_AUDIO, "mic", 0);
        addNav(SEC_PDF, "pdf", 0);

        sidebarList.addView(heading("Cartelle"));
        for (NoteStore.Subject s : children("")) addFolderRow(s, 0);

        View sp = new View(this);
        sidebarList.addView(sp, new LinearLayout.LayoutParams(1, dp(8)));
        addAction("plus", "Nuova cartella", v -> newSubject(""));
    }

    private TextView heading(String s) {
        TextView h = Ui.text(this, s, 12, Ui.MUTED);
        h.setTypeface(Ui.MEDIUM);
        h.setPadding(dp(24), dp(24), dp(24), dp(8));
        return h;
    }

    private void addAction(String icon, String label, View.OnClickListener l) {
        LinearLayout add = navRowBase(false);
        View ic = new View(this);
        ic.setBackground(new IconDrawable(icon, Ui.MUTED, dp(18)));
        add.addView(ic, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView t = Ui.text(this, label, 14, Ui.MUTED);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(12);
        add.addView(t, lp);
        add.setOnClickListener(l);
        add.setContentDescription(label);
        sidebarList.addView(add, navParams());
    }

    private LinearLayout.LayoutParams navParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        lp.leftMargin = dp(12);
        lp.rightMargin = dp(12);
        lp.bottomMargin = dp(4);
        return lp;
    }

    private LinearLayout navRowBase(boolean selected) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), 0, dp(12), 0);
        setNavBg(row, selected, false);
        row.setClickable(true);
        row.setFocusable(true);
        return row;
    }

    /** Sfondo di una riga: selezionata = accento tenue; hover = bersaglio di trascinamento evidenziato. */
    private void setNavBg(View row, boolean selected, boolean hover) {
        float r = dp(8);
        Drawable bg = hover ? Ui.outline(Ui.ACCENT_SOFT, Ui.ACCENT, Math.max(1, dp(1)), r)
                : Ui.round(selected ? Ui.ACCENT_SOFT : TRANSPARENT, r);
        row.setBackground(ripple(bg, r));
    }

    private static GradientDrawable dot(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    /** Riga della barra laterale: icona (sezioni fisse) oppure barretta colorata (materie), nome e conteggio. */
    private View addNav(final String sec, String icon, int barColor) {
        boolean sel = sec.equals(section);
        LinearLayout row = navRowBase(sel);
        if (icon != null) {
            View ic = new View(this);
            ic.setBackground(new IconDrawable(icon, sel ? Ui.INK : Ui.MUTED, dp(18)));
            row.addView(ic, new LinearLayout.LayoutParams(dp(18), dp(18)));
        } else {
            // la firma del quaderno: la riga di margine colorata
            FrameLayout box = new FrameLayout(this);
            View bar = new View(this);
            bar.setBackground(Ui.round(barColor, dp(2)));
            box.addView(bar, new FrameLayout.LayoutParams(dp(4), dp(16), Gravity.CENTER));
            row.addView(box, new LinearLayout.LayoutParams(dp(18), dp(18)));
        }
        TextView t = Ui.text(this, sectionName(sec), 14, Ui.INK);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(12);
        row.addView(t, lp);
        int c = countIn(sec);
        if (c > 0) {
            TextView n = Ui.text(this, String.valueOf(c), 12, Ui.MUTED);
            n.setTypeface(Typeface.MONOSPACE);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nl.leftMargin = dp(8);
            row.addView(n, nl);
        }
        row.setOnClickListener(v -> selectSection(sec));
        row.setContentDescription(sectionName(sec));
        if (sec.equals(SEC_ALL)) makeDropTarget(row, "", sel);
        else if (sec.startsWith(SUBJ_PREFIX)) makeDropTarget(row, subjectIdOf(sec), sel);
        sidebarList.addView(row, navParams());
        return row;
    }

    /** Riga di una cartella: freccia (se ha sottocartelle), icona colorata, nome e conteggio; poi le sottocartelle. */
    private void addFolderRow(final NoteStore.Subject s, int depth) {
        final String sec = SUBJ_PREFIX + s.id;
        boolean sel = sec.equals(section);
        LinearLayout row = navRowBase(sel);
        row.setPadding(dp(4) + dp(16) * Math.min(depth, 6), 0, dp(12), 0);
        boolean kids = !children(s.id).isEmpty();
        FrameLayout chevBox = new FrameLayout(this);
        if (kids) {
            View chev = new View(this);
            chev.setBackground(new IconDrawable(s.collapsed ? "chevron_right" : "chevron_down", Ui.MUTED, dp(18)));
            chevBox.addView(chev, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
            chevBox.setContentDescription(s.collapsed ? "Apri «" + s.name + "»" : "Chiudi «" + s.name + "»");
            chevBox.setOnClickListener(v -> {
                s.collapsed = !s.collapsed;
                store.saveSubjects(subjects);
                refreshSidebar();
            });
        }
        row.addView(chevBox, new LinearLayout.LayoutParams(dp(28), dp(40)));
        View ic = new View(this);
        ic.setBackground(new IconDrawable("folder", s.color, dp(18)));
        row.addView(ic, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView t = Ui.text(this, s.name, 14, Ui.INK);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(12);
        row.addView(t, lp);
        int c = countIn(sec);
        if (c > 0) {
            TextView n = Ui.text(this, String.valueOf(c), 12, Ui.MUTED);
            n.setTypeface(Typeface.MONOSPACE);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nl.leftMargin = dp(8);
            row.addView(n, nl);
        }
        row.setOnClickListener(v -> selectSection(sec));
        row.setContentDescription(s.name + ", cartella. Tieni premuto per spostarla o per il menu");
        // tieni premuto: si trascina (dentro un'altra cartella, prima o dopo); senza spostarla si apre il menu
        row.setOnLongClickListener(v -> {
            FolderDrag d = new FolderDrag(s, v);
            ClipData data = ClipData.newPlainText("Tratto", s.name);
            v.startDragAndDrop(data, new View.DragShadowBuilder(v), d, 0);
            return true;
        });
        row.setTag(s);
        makeDropTarget(row, s.id, sel);
        sidebarList.addView(row, navParams());
        if (!s.collapsed) for (NoteStore.Subject k : children(s.id)) addFolderRow(k, depth + 1);
    }

    // ---------------- trascinamento delle note sulle materie ----------------

    /** Stato locale del trascinamento: le note trascinate. */
    private static final class NoteDrag {
        final ArrayList<Note> notes;
        NoteDrag(ArrayList<Note> notes) { this.notes = notes; }
    }

    /** Stato locale del trascinamento di una cartella. */
    private static final class FolderDrag {
        final NoteStore.Subject folder;
        final View source;
        boolean moved, ended;
        FolderDrag(NoteStore.Subject f, View source) { this.folder = f; this.source = source; }
    }

    private static final int DROP_BEFORE = 0, DROP_INSIDE = 1, DROP_AFTER = 2, DROP_ROOT = 3;

    /** Linea di inserimento (sopra o sotto la riga) mentre si trascina una cartella. */
    private Drawable dropLine(boolean top) {
        return new Drawable() {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(Canvas c) {
                p.setColor(Ui.ACCENT);
                android.graphics.Rect b = getBounds();
                float h = dp(3), y = top ? b.top : b.bottom - h;
                c.drawRoundRect(b.left + dp(8), y, b.right - dp(8), y + h, h, h, p);
                c.drawCircle(b.left + dp(8), y + h / 2f, dp(4), p);
            }
            @Override public void setAlpha(int a) { }
            @Override public void setColorFilter(android.graphics.ColorFilter f) { }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private int dropZone(View row, String targetId, float y) {
        if (targetId.isEmpty()) return DROP_ROOT;
        float h = row.getHeight();
        if (y < h * 0.28f) return DROP_BEFORE;
        if (y > h * 0.72f) return DROP_AFTER;
        return DROP_INSIDE;
    }

    /** La cartella può andare lì? Non dentro sé stessa né dentro una sua sottocartella. */
    private boolean canDrop(NoteStore.Subject f, String targetId, int zone) {
        if (zone == DROP_ROOT) return true;
        return !within(targetId, f.id);
    }

    private void showDropFeedback(View v, boolean selected, int zone, boolean ok) {
        v.setForeground(null);
        if (!ok) { setNavBg(v, selected, false); return; }
        if (zone == DROP_INSIDE || zone == DROP_ROOT) setNavBg(v, selected, true);
        else { setNavBg(v, selected, false); v.setForeground(dropLine(zone == DROP_BEFORE)); }
    }

    private void makeDropTarget(final View row, final String subjectId, final boolean selected) {
        row.setOnDragListener((v, ev) -> {
            Object st = ev.getLocalState();
            FolderDrag fd = st instanceof FolderDrag ? (FolderDrag) st : null;
            switch (ev.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    return st instanceof NoteDrag || fd != null;
                case DragEvent.ACTION_DRAG_ENTERED:
                    if (fd == null) setNavBg(v, selected, true);
                    else if (v != fd.source) fd.moved = true;
                    return true;
                case DragEvent.ACTION_DRAG_LOCATION:
                    if (fd != null) {
                        int z = dropZone(v, subjectId, ev.getY());
                        showDropFeedback(v, selected, z, v != fd.source && canDrop(fd.folder, subjectId, z));
                    }
                    return true;
                case DragEvent.ACTION_DRAG_EXITED:
                    if (fd != null && v == fd.source) fd.moved = true;
                    v.setForeground(null);
                    setNavBg(v, selected, false);
                    return true;
                case DragEvent.ACTION_DRAG_ENDED:
                    v.setForeground(null);
                    setNavBg(v, selected, false);
                    if (fd != null && !fd.ended) {
                        fd.ended = true;
                        // tenuta premuta senza spostarla: il menu della cartella
                        if (!fd.moved && !ev.getResult()) main.post(() -> { if (!isDestroyed()) showSubjectMenu(fd.source, fd.folder); });
                    }
                    return true;
                case DragEvent.ACTION_DROP:
                    v.setForeground(null);
                    setNavBg(v, selected, false);
                    if (st instanceof NoteDrag) {
                        final ArrayList<Note> notes = ((NoteDrag) st).notes;
                        // la barra laterale viene ricostruita: meglio farlo dopo la fine del trascinamento
                        main.post(() -> { if (!isDestroyed()) moveNotes(notes, subjectId); });
                        return true;
                    }
                    if (fd != null) {
                        if (v == fd.source) return false;
                        int z = dropZone(v, subjectId, ev.getY());
                        if (!canDrop(fd.folder, subjectId, z)) return false;
                        fd.moved = true;
                        main.post(() -> { if (!isDestroyed()) moveFolder(fd.folder, subjectId, z); });
                        return true;
                    }
                    return false;
                default:
                    return true;
            }
        });
    }

    /** Sposta la cartella: dentro un'altra, prima o dopo un'altra (stessa madre), o al primo livello. */
    private void moveFolder(NoteStore.Subject f, String targetId, int zone) {
        NoteStore.Subject target = subject(targetId);
        subjects.remove(f);
        if (zone == DROP_ROOT || target == null) {
            f.parent = "";
            subjects.add(f);
        } else if (zone == DROP_INSIDE) {
            f.parent = target.id;
            target.collapsed = false;
            subjects.add(f);
            Ui.toast(this, "«" + f.name + "» spostata in «" + target.name + "»");
        } else {
            f.parent = parentOf(target);
            int i = subjects.indexOf(target);
            subjects.add(zone == DROP_BEFORE ? i : i + 1, f);
        }
        store.saveSubjects(subjects);
        refreshSidebar();
        applyFilter();
    }

    private void startNoteDrag(View card, Note n) {
        ArrayList<Note> list;
        if (selecting && selected.contains(n.id)) list = selectedNotes();
        else { list = new ArrayList<>(); list.add(n); }
        ClipData data = ClipData.newPlainText("Tratto", n.title == null ? "" : n.title);
        card.startDragAndDrop(data, new View.DragShadowBuilder(card), new NoteDrag(list), 0);
    }

    /** Sposta le note nella materia indicata ("" = nessuna materia). */
    private void moveNotes(ArrayList<Note> notes, String subjectId) {
        int moved = 0;
        for (Note n : notes) {
            if (subjectId.equals(n.subject)) continue;
            n.subject = subjectId;
            saveMetaAsync(n);
            moved++;
        }
        refreshSidebar();
        applyFilter();
        if (moved == 0) return;
        NoteStore.Subject s = subject(subjectId);
        if (s == null) Ui.toast(this, moved == 1 ? "Nota tolta dalla cartella" : moved + " note tolte dalla cartella");
        else Ui.toast(this, moved == 1 ? "Nota spostata in «" + s.name + "»" : moved + " note spostate in «" + s.name + "»");
    }

    // ---------------- menu delle sezioni (schermi stretti) ----------------

    /** Menu a tendina delle sezioni, usato al posto della barra laterale su schermi stretti. */
    private void showSectionDropdown(View anchor) {
        Sheet sh = new Sheet(this).width(300);
        String[] fixed = {SEC_ALL, SEC_RECENT, SEC_AUDIO, SEC_PDF};
        String[] icons = {"pages", "list", "mic", "pdf"};
        for (int i = 0; i < fixed.length; i++) {
            final String sec = fixed[i];
            sh.item(icons[i], sectionName(sec), null, sec.equals(section), false, () -> selectSection(sec));
        }
        ArrayList<NoteStore.Subject> ordered = new ArrayList<>();
        ArrayList<Integer> depths = new ArrayList<>();
        tree("", 0, ordered, depths, null);
        if (!ordered.isEmpty()) sh.heading("Cartelle");
        for (int i = 0; i < ordered.size(); i++) {
            final NoteStore.Subject s = ordered.get(i);
            final String sec = SUBJ_PREFIX + s.id;
            sh.item("folder", indent(depths.get(i)) + s.name, null, sec.equals(section), false, () -> selectSection(sec));
        }
        sh.divider();
        sh.item("plus", "Nuova cartella", () -> newSubject(""));
        final NoteStore.Subject cur = subject(currentSubjectId());
        if (cur != null) {
            sh.heading("«" + cur.name + "»");
            sh.item("plus", "Nuova sottocartella", () -> newSubject(cur.id));
            sh.item("text", "Rinomina", () -> renameSubject(cur));
            sh.item("palette", "Cambia colore", () -> pickSubjectColor(cur));
            sh.item("folder", "Sposta in…", () -> pickFolderParent(cur));
            sh.danger("trash", "Elimina cartella", () -> deleteSubject(cur));
        }
        sh.divider();
        sh.item("checklist", "Assistente di studio", () -> startActivity(new Intent(this, StudyActivity.class)));
        sh.item("puzzle", "Plugin", () -> startActivity(new Intent(this, PluginsActivity.class)));
        sh.item("import", "Backup e ripristino", this::showBackupDialog);
        sh.item("settings", "Impostazioni", () -> startActivity(new Intent(this, SettingsActivity.class)));
        sh.show(anchor);
    }

    private static CharSequence subjectLabel(NoteStore.Subject s) {
        SpannableString ss = new SpannableString("▎ " + s.name);
        ss.setSpan(new ForegroundColorSpan(s.color), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return ss;
    }

    private static CharSequence danger(String s) {
        SpannableString ss = new SpannableString(s);
        ss.setSpan(new ForegroundColorSpan(Ui.DANGER), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return ss;
    }

    // =====================================================================
    // materie e divisori
    // =====================================================================

    private TextView label(String s) {
        TextView t = Ui.text(this, s, 12, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(0, dp(16), 0, dp(8));
        return t;
    }

    private void newSubject(final String parentId) {
        // colore proposto: il primo non ancora usato
        int color0 = SUBJECT_COLORS[subjects.size() % SUBJECT_COLORS.length];
        for (int c : SUBJECT_COLORS) {
            boolean used = false;
            for (NoteStore.Subject s : subjects) if (s.color == c) { used = true; break; }
            if (!used) { color0 = c; break; }
        }
        final int[] color = {color0};

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText name = new EditText(this);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setSingleLine(true);
        name.setHint("Nome della cartella");
        box.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        box.addView(label("Colore"));
        addColorChooser(box, color);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(subject(parentId) != null ? "Nuova cartella in «" + subject(parentId).name + "»" : "Nuova cartella")
                .setView(sv)
                .setPositiveButton("Crea", (di, w) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) { Ui.toast(this, "Scrivi un nome per la cartella"); return; }
                    NoteStore.Subject s = new NoteStore.Subject();
                    s.id = UUID.randomUUID().toString();
                    s.name = n;
                    s.color = color[0];
                    s.parent = parentId == null ? "" : parentId;
                    NoteStore.Subject par = subject(s.parent);
                    if (par != null) par.collapsed = false;
                    subjects.add(s);
                    store.saveSubjects(subjects);
                    selectSection(SUBJ_PREFIX + s.id);
                })
                .setNegativeButton("Annulla", null)
                .create();
        d.setOnShowListener(x -> name.requestFocus());
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
    }

    private void showSubjectMenu(View anchor, final NoteStore.Subject s) {
        new Sheet(this).width(260)
                .heading(s.name)
                .item("plus", "Nuova sottocartella", () -> newSubject(s.id))
                .item("text", "Rinomina", () -> renameSubject(s))
                .item("palette", "Cambia colore", () -> pickSubjectColor(s))
                .item("folder", "Sposta in…", () -> pickFolderParent(s))
                .divider()
                .danger("trash", "Elimina", () -> deleteSubject(s))
                .show(anchor);
    }

    /** Sposta la cartella dentro un'altra (o al primo livello), scegliendo da un elenco. */
    private void pickFolderParent(final NoteStore.Subject s) {
        ArrayList<NoteStore.Subject> opts = new ArrayList<>();
        ArrayList<Integer> depths = new ArrayList<>();
        tree("", 0, opts, depths, s.id);
        final String[] names = new String[opts.size() + 1];
        final String[] ids = new String[opts.size() + 1];
        names[0] = "Primo livello (nessuna cartella)";
        ids[0] = "";
        int checked = 0;
        String cur = parentOf(s);
        for (int i = 0; i < opts.size(); i++) {
            names[i + 1] = indent(depths.get(i)) + opts.get(i).name;
            ids[i + 1] = opts.get(i).id;
            if (opts.get(i).id.equals(cur)) checked = i + 1;
        }
        new AlertDialog.Builder(this)
                .setTitle("Sposta «" + s.name + "» in")
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    d.dismiss();
                    moveFolder(s, ids[which], ids[which].isEmpty() ? DROP_ROOT : DROP_INSIDE);
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private void renameSubject(final NoteStore.Subject s) {
        Ui.prompt(this, "Rinomina cartella", s.name, "Rinomina", name -> {
            if (name.isEmpty()) return;
            s.name = name;
            store.saveSubjects(subjects);
            refreshSidebar();
            applyFilter();
        });
    }

    /** Tavolozza completa più il colore personalizzato; la scelta sta in color[0]. */
    private ColorGrid addColorChooser(LinearLayout box, final int[] color) {
        ColorGrid grid = new ColorGrid(this, color[0], c -> color[0] = c);
        box.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final int[] out = new int[1];
        LinearLayout custom = ColorGrid.custom(this, color[0], out, () -> { color[0] = out[0]; grid.setSelected(out[0]); });
        custom.setVisibility(View.GONE);
        TextView more = Ui.text(this, "Colore personalizzato…", 14, Ui.ACCENT);
        more.setTypeface(Ui.MEDIUM);
        more.setPadding(0, dp(12), 0, dp(8));
        more.setOnClickListener(v -> {
            boolean open = custom.getVisibility() != View.VISIBLE;
            custom.setVisibility(open ? View.VISIBLE : View.GONE);
            more.setText(open ? "Nascondi colore personalizzato" : "Colore personalizzato…");
        });
        box.addView(more);
        box.addView(custom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return grid;
    }

    private void pickSubjectColor(final NoteStore.Subject s) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        final int[] color = {s.color};
        addColorChooser(box, color);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("Colore di «" + s.name + "»")
                .setView(sv)
                .setPositiveButton("Fatto", (d, w) -> {
                    s.color = color[0];
                    store.saveSubjects(subjects);
                    refreshSidebar();
                    applyFilter();
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private void deleteSubject(final NoteStore.Subject s) {
        final String up = parentOf(s);
        NoteStore.Subject upS = subject(up);
        String where = upS != null ? "nella cartella «" + upS.name + "»" : "fuori dalle cartelle";
        Ui.confirm(this, "Eliminare la cartella?",
                "Le note e le sottocartelle di «" + s.name + "» non verranno eliminate: passeranno " + where + ".", "Elimina", () -> {
                    for (NoteStore.Subject k : subjects) if (s.id.equals(k.parent)) k.parent = up;
                    subjects.remove(s);
                    store.saveSubjects(subjects);
                    final ArrayList<Note> affected = new ArrayList<>();
                    for (Note n : allNotes) if (s.id.equals(n.subject)) { n.subject = up; affected.add(n); }
                    if (section.equals(SUBJ_PREFIX + s.id)) setSection(up.isEmpty() ? SEC_ALL : SUBJ_PREFIX + up);
                    refreshSidebar();
                    applyFilter();
                    io.execute(() -> {
                        for (Note n : affected) {
                            try { store.saveMeta(n); } catch (Exception e) { e.printStackTrace(); }
                        }
                    });
                });
    }

    // =====================================================================
    // note
    // =====================================================================

    private void openNote(String id) {
        startActivity(new Intent(this, EditorActivity.class).putExtra("noteId", id));
    }

    private void showNoteMenu(View anchor, final Note note) {
        new Sheet(this).width(260)
                .heading(note.title == null || note.title.isEmpty() ? "Nota" : note.title)
                .item("text", "Rinomina", () -> renameNote(note))
                .item("folder", "Sposta nella cartella…", () -> moveNote(note))
                .item("duplicate", "Duplica", () -> duplicateNotes(single(note)))
                .item("pdf", "Esporta PDF", () -> exportNotes(single(note)))
                .item("check", "Seleziona", () -> enterSelection(note.id))
                .divider()
                .danger("trash", "Elimina", () -> deleteNotes(single(note)))
                .show(anchor);
    }

    private static ArrayList<Note> single(Note n) {
        ArrayList<Note> l = new ArrayList<>();
        l.add(n);
        return l;
    }

    private void saveMetaAsync(final Note note) {
        io.execute(() -> {
            try { store.saveMeta(note); } catch (Exception e) { e.printStackTrace(); }
        });
    }

    private void renameNote(final Note note) {
        Ui.prompt(this, "Rinomina nota", note.title, "Rinomina", name -> {
            if (name.isEmpty()) return;
            note.title = name;
            applyFilter();
            saveMetaAsync(note);
        });
    }

    private void moveNote(final Note note) { pickSubjectFor(single(note)); }

    /** Scelta della materia per una o più note. */
    private void pickSubjectFor(final ArrayList<Note> notes) {
        if (notes.isEmpty()) return;
        ArrayList<NoteStore.Subject> opts = new ArrayList<>();
        ArrayList<Integer> depths = new ArrayList<>();
        tree("", 0, opts, depths, null);
        final String[] names = new String[opts.size() + 1];
        final String[] ids = new String[opts.size() + 1];
        names[0] = "Nessuna cartella";
        ids[0] = "";
        int checked = -1;
        String common = notes.get(0).subject;
        for (Note n : notes) if (!n.subject.equals(common)) { common = null; break; }
        if ("".equals(common)) checked = 0;
        for (int i = 0; i < opts.size(); i++) {
            NoteStore.Subject s = opts.get(i);
            names[i + 1] = indent(depths.get(i)) + s.name;
            ids[i + 1] = s.id;
            if (s.id.equals(common)) checked = i + 1;
        }
        new AlertDialog.Builder(this)
                .setTitle(notes.size() == 1 ? "Sposta nella cartella" : "Sposta " + notes.size() + " note nella cartella")
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    d.dismiss();
                    moveNotes(notes, ids[which]);
                    exitSelection();
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private void duplicateNotes(final ArrayList<Note> notes) {
        if (notes.isEmpty()) return;
        io.execute(() -> {
            int ok = 0;
            for (Note n : notes) {
                try { store.duplicate(n); ok++; } catch (Exception e) { e.printStackTrace(); }
            }
            final int fOk = ok, total = notes.size();
            main.post(() -> {
                if (isDestroyed()) return;
                if (fOk == 0) Ui.toast(this, total == 1 ? "Impossibile duplicare la nota" : "Impossibile duplicare le note");
                else Ui.toast(this, fOk == 1 ? "Nota duplicata" : fOk + " note duplicate");
                exitSelection();
                reload();
            });
        });
    }

    private void deleteNotes(final ArrayList<Note> notes) {
        if (notes.isEmpty()) return;
        String title = notes.size() == 1 ? "Eliminare la nota?" : "Eliminare " + notes.size() + " note?";
        String msg = notes.size() == 1 ? "«" + notes.get(0).title + "» verrà eliminata definitivamente."
                : "Le note selezionate verranno eliminate definitivamente.";
        Ui.confirm(this, title, msg, "Elimina", () -> {
            allNotes.removeAll(notes);
            for (Note n : notes) selected.remove(n.id);
            exitSelection();
            refreshSidebar();
            applyFilter();
            io.execute(() -> {
                for (Note n : notes) store.delete(n);
                main.post(() -> { if (!isDestroyed()) reload(); });
            });
        });
    }

    private static String safeFileName(String s) {
        String r = s == null ? "" : s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (r.length() > 80) r = r.substring(0, 80).trim();
        if (r.isEmpty() || r.startsWith(".")) r = "Nota" + r;
        return r;
    }

    /** Esporta una o più note in PDF (un file per nota) e le condivide insieme. */
    private void exportNotes(final ArrayList<Note> notes) {
        if (notes.isEmpty()) return;
        Ui.toast(this, "Esportazione…");
        io.execute(() -> {
            final ArrayList<File> files = new ArrayList<>();
            final ArrayList<String> titles = new ArrayList<>();
            int failed = 0;
            File dir = ShareProvider.shareDir(this);
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) {
                if (System.currentTimeMillis() - f.lastModified() > 24L * 60 * 60 * 1000) f.delete();
            }
            HashSet<String> used = new HashSet<>();
            for (Note note : notes) {
                File outFile = null;
                try {
                    Note full = store.load(note.id);
                    String base = safeFileName(full.title), name = base;
                    for (int k = 2; used.contains(name.toLowerCase(Locale.ROOT)); k++) name = base + " (" + k + ")";
                    used.add(name.toLowerCase(Locale.ROOT));
                    outFile = new File(dir, name + ".pdf");
                    try (OutputStream out = new FileOutputStream(outFile)) {
                        PdfTools.exportPdf(this, full, out);
                    }
                    files.add(outFile);
                    titles.add(full.title);
                } catch (Throwable e) {
                    e.printStackTrace();
                    if (outFile != null) outFile.delete();
                    failed++;
                }
            }
            final int fFailed = failed;
            main.post(() -> {
                if (isDestroyed()) return;
                if (files.isEmpty()) { Ui.toast(this, "Esportazione non riuscita"); return; }
                if (fFailed > 0) Ui.toast(this, fFailed == 1 ? "1 nota non è stata esportata" : fFailed + " note non sono state esportate");
                ArrayList<Uri> uris = new ArrayList<>();
                for (File f : files) uris.add(ShareProvider.uriFor(this, f));
                Intent send;
                if (uris.size() == 1) {
                    send = new Intent(Intent.ACTION_SEND);
                    send.putExtra(Intent.EXTRA_STREAM, uris.get(0));
                    send.putExtra(Intent.EXTRA_SUBJECT, titles.get(0));
                } else {
                    send = new Intent(Intent.ACTION_SEND_MULTIPLE);
                    send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                }
                send.setType("application/pdf");
                ClipData clip = ClipData.newRawUri(titles.get(0), uris.get(0));
                for (int i = 1; i < uris.size(); i++) clip.addItem(new ClipData.Item(uris.get(i)));
                send.setClipData(clip);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                exitSelection();
                try {
                    startActivity(Intent.createChooser(send, "Esporta PDF"));
                } catch (Exception e) {
                    Ui.toast(this, "Nessuna app disponibile per condividere il PDF");
                }
            });
        });
    }

    // ---------------- selezione multipla ----------------

    private void enterSelection(String firstId) {
        selecting = true;
        selected.clear();
        if (firstId != null) selected.add(firstId);
        updateSelectionUi();
    }

    private void exitSelection() {
        if (!selecting) return;
        selecting = false;
        selected.clear();
        updateSelectionUi();
    }

    private View selAllBtn;

    /** Seleziona tutte le note mostrate; se sono già tutte selezionate le deseleziona. */
    private void toggleSelectAll() {
        if (allShownSelected()) {
            for (Note n : shown) selected.remove(n.id);
        } else {
            for (Note n : shown) selected.add(n.id);
        }
        updateSelectionUi();
    }

    private boolean allShownSelected() {
        if (shown.isEmpty()) return false;
        for (Note n : shown) if (!selected.contains(n.id)) return false;
        return true;
    }

    private void toggleSelected(Note n) {
        if (!selected.remove(n.id)) selected.add(n.id);
        updateSelectionUi();
    }

    /** Note selezionate ancora presenti, nell'ordine della libreria. */
    private ArrayList<Note> selectedNotes() {
        ArrayList<Note> l = new ArrayList<>();
        for (Note n : allNotes) if (selected.contains(n.id)) l.add(n);
        return l;
    }

    private void updateSelectionUi() {
        if (headerRow != null) headerRow.setVisibility(selecting ? View.GONE : View.VISIBLE);
        if (selBar != null) selBar.setVisibility(selecting ? View.VISIBLE : View.GONE);
        if (selCount != null) {
            int c = selected.size();
            selCount.setText(c == 0 ? "Tocca le note da selezionare" : c == 1 ? "1 selezionata" : c + " selezionate");
            selCount.setTextColor(c == 0 ? Ui.MUTED : Ui.INK);
        }
        if (selAllBtn != null) {
            String l = allShownSelected() ? "Deseleziona tutte" : "Seleziona tutte";
            if (selAllBtn instanceof TextView) ((TextView) selAllBtn).setText(l);
            selAllBtn.setContentDescription(l);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    /** Esegue un'azione sulle note selezionate, avvisando se non ce ne sono. */
    private void withSelection(java.util.function.Consumer<ArrayList<Note>> action) {
        ArrayList<Note> l = selectedNotes();
        if (l.isEmpty()) { Ui.toast(this, "Nessuna nota selezionata"); return; }
        action.accept(l);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (selecting) { exitSelection(); return; }
        super.onBackPressed();
    }

    /** Barra contestuale della selezione: sostituisce la prima riga dell'intestazione. */
    private LinearLayout buildSelectionBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        IconButton close = new IconButton(this, "close");
        close.setContentDescription("Annulla");
        close.setOnClickListener(v -> exitSelection());
        bar.addView(close, new LinearLayout.LayoutParams(dp(40), dp(40)));

        selCount = Ui.text(this, "", narrow ? 16 : 20, Ui.INK);
        selCount.setTypeface(Ui.MEDIUM);
        selCount.setSingleLine(true);
        selCount.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cl.leftMargin = dp(8);
        bar.addView(selCount, cl);

        selAllBtn = selAction("Seleziona tutte", "check", Ui.INK, v -> toggleSelectAll());
        bar.addView(selAllBtn, selActionParams());
        bar.addView(selAction("Sposta nella cartella…", "folder", Ui.INK, v -> withSelection(this::pickSubjectFor)), selActionParams());
        bar.addView(selAction("Duplica", "duplicate", Ui.INK, v -> withSelection(this::duplicateNotes)), selActionParams());
        bar.addView(selAction("Esporta PDF", "share", Ui.INK, v -> withSelection(this::exportNotes)), selActionParams());
        bar.addView(selAction("Elimina", "trash", Ui.DANGER, v -> withSelection(this::deleteNotes)), selActionParams());
        if (!selCompact()) {
            View cancel = textButton("Annulla", null, Ui.INK);
            cancel.setOnClickListener(v -> exitSelection());
            bar.addView(cancel, selActionParams());
        }
        // se i pulsanti con il testo non ci stanno tutti, la barra passa alle sole icone
        bar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (selCompact() || bar.getChildCount() == 0) return;
            View last = bar.getChildAt(bar.getChildCount() - 1);
            if (last.getRight() > bar.getWidth() - bar.getPaddingRight() || selCount.getWidth() < dp(72)) {
                selIconsOnly = true;
                bar.post(this::rebuildSelectionBar);
            }
        });
        return bar;
    }

    private boolean selIconsOnly;

    private boolean selCompact() { return narrow || selIconsOnly; }

    private void rebuildSelectionBar() {
        if (selBar == null || !(selBar.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) selBar.getParent();
        int idx = parent.indexOfChild(selBar);
        ViewGroup.LayoutParams lp = selBar.getLayoutParams();
        parent.removeView(selBar);
        selBar = buildSelectionBar();
        parent.addView(selBar, idx, lp);
        updateSelectionUi();
    }

    private LinearLayout.LayoutParams selActionParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(selCompact() ? dp(40) : ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        lp.leftMargin = selCompact() ? dp(4) : dp(8);
        return lp;
    }

    /** Azione della barra di selezione: pulsante con testo su schermi larghi, solo icona su quelli stretti. */
    private View selAction(String label, String icon, int color, View.OnClickListener l) {
        View v;
        if (selCompact()) {
            IconButton b = new IconButton(this, icon);
            b.setIconColor(color);
            b.setContentDescription(label);
            b.setTooltipText(label);
            v = b;
        } else {
            v = textButton(label, icon, color);
        }
        v.setOnClickListener(l);
        return v;
    }

    /** Pulsante secondario con bordo, testo e icona facoltativa. */
    private TextView textButton(String label, String icon, int color) {
        TextView t = Ui.text(this, label, 14, color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(icon != null ? 12 : 16), 0, dp(16), 0);
        t.setSingleLine(true);
        if (icon != null) {
            t.setCompoundDrawablePadding(dp(8));
            t.setCompoundDrawables(new IconDrawable(icon, color, dp(18)), null, null, null);
        }
        t.setBackground(ripple(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(10)), dp(10)));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    // ---------------- importazione PDF e scansione ----------------

    @SuppressWarnings("deprecation")
    private void pickPdf() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        try {
            startActivityForResult(i, REQ_PDF);
        } catch (Exception e) {
            Ui.toast(this, "Impossibile aprire la selezione dei file");
        }
    }

    private void startScan() {
        try {
            DocScanner.start(this, REQ_SCAN);
        } catch (Throwable e) {
            e.printStackTrace();
            Ui.toast(this, "Scansione non disponibile");
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        switch (requestCode) {
            case REQ_PDF:
                if (data.getData() != null) importPdf(data.getData(), null);
                break;
            case REQ_SCAN: {
                Uri pdf = null;
                try { pdf = DocScanner.pdfFromResult(data); } catch (Throwable e) { e.printStackTrace(); }
                if (pdf == null) Ui.toast(this, "Scansione non riuscita");
                else importPdf(pdf, "Scansione " + titleDate.format(new Date()));
                break;
            }
            case REQ_BACKUP_EXPORT:
                if (data.getData() != null) exportBackup(data.getData());
                break;
            case REQ_BACKUP_IMPORT:
                if (data.getData() != null) confirmRestore(data.getData());
                break;
            default:
                break;
        }
    }

    /** Importa un PDF in una nuova nota (fuori dal thread UI) e la apre. title null = nome del file. */
    private void importPdf(final Uri uri, final String title) {
        final String subj = currentSubjectId();
        Ui.toast(this, "Importazione…");
        io.execute(() -> {
            Note n = null;
            try {
                n = PdfTools.importPdf(this, store, uri, subj);
                if (title != null) {
                    n.title = title;
                    store.saveMeta(n);
                }
            } catch (Throwable e) {
                e.printStackTrace();
            }
            final Note fn = n;
            main.post(() -> {
                if (isDestroyed()) return;
                if (fn == null) { Ui.toast(this, title != null ? "Impossibile importare la scansione" : "Impossibile importare il PDF"); return; }
                reload();
                openNote(fn.id);
            });
        });
    }

    // ---------------- backup e ripristino ----------------

    private void showBackupDialog() {
        final String[] items = {"Esporta backup", "Ripristina backup"};
        new AlertDialog.Builder(this)
                .setTitle("Backup e ripristino")
                .setItems(items, (d, which) -> {
                    if (which == 0) pickBackupDestination();
                    else pickBackupSource();
                })
                .setNegativeButton("Chiudi", null)
                .show();
    }

    @SuppressWarnings("deprecation")
    private void pickBackupDestination() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        i.putExtra(Intent.EXTRA_TITLE, "Tratto backup " + day + ".zip");
        try {
            startActivityForResult(i, REQ_BACKUP_EXPORT);
        } catch (Exception e) {
            Ui.toast(this, "Impossibile aprire la selezione dei file");
        }
    }

    @SuppressWarnings("deprecation")
    private void pickBackupSource() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed",
                "application/x-zip", "application/octet-stream"});
        try {
            startActivityForResult(i, REQ_BACKUP_IMPORT);
        } catch (Exception e) {
            Ui.toast(this, "Impossibile aprire la selezione dei file");
        }
    }

    private void exportBackup(final Uri uri) {
        Ui.toast(this, "Salvataggio del backup…");
        io.execute(() -> {
            boolean ok = false;
            try (OutputStream out = getContentResolver().openOutputStream(uri, "w")) {
                if (out == null) throw new java.io.IOException("Destinazione non disponibile");
                BackupTools.exportAll(this, store, out);
                ok = true;
            } catch (Throwable e) {
                e.printStackTrace();
            }
            final boolean fOk = ok;
            main.post(() -> {
                if (!isDestroyed()) Ui.toast(this, fOk ? "Backup salvato" : "Impossibile salvare il backup");
            });
        });
    }

    private void confirmRestore(final Uri uri) {
        Ui.confirm(this, "Ripristinare il backup?",
                "Le note del backup verranno aggiunte alla libreria. Le note già presenti non verranno modificate: "
                        + "se una nota esiste già, ne verrà creata una copia.",
                "Ripristina", () -> restoreBackup(uri));
    }

    private void restoreBackup(final Uri uri) {
        Ui.toast(this, "Ripristino…");
        io.execute(() -> {
            int count = -1;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("File non leggibile");
                count = BackupTools.importAll(this, store, in);
            } catch (Throwable e) {
                e.printStackTrace();
            }
            final int fCount = count;
            main.post(() -> {
                if (isDestroyed()) return;
                if (fCount < 0) { Ui.toast(this, "Impossibile ripristinare il backup"); return; }
                Ui.toast(this, fCount == 1 ? "Ripristinata 1 nota" : "Ripristinate " + fCount + " note");
                reload();
            });
        });
    }

    // ---------------- aspetto ----------------

    private void showThemeDialog() {
        final int[] values = {Ui.THEME_SYSTEM, Ui.THEME_LIGHT, Ui.THEME_DARK};
        final String[] names = {"Automatico (segue il sistema)", "Chiaro", "Scuro"};
        int cur = Ui.themePref(this);
        int checked = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == cur) checked = i;
        new AlertDialog.Builder(this)
                .setTitle("Aspetto")
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    d.dismiss();
                    if (values[which] == Ui.themePref(this)) return;
                    Ui.setThemePref(this, values[which]);
                    recreate();
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    // ---------------- nuova nota e nuova lavagna ----------------

    /** Contenitore scorrevole per un PaperPicker dentro una finestra di dialogo. */
    private View pickerContainer(PaperPicker picker) {
        ScrollView sv = new ScrollView(this);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(16), dp(4), dp(16), dp(8));
        box.addView(picker, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sv.addView(box);
        return sv;
    }

    private void showNewNoteDialog() {
        int t0 = Settings.defaultTemplate(this);
        int p0 = Settings.defaultPaper(this);
        int s0 = Settings.defaultSize(this);
        if (Settings.quickNew(this)) { createNote(t0, p0, s0); return; }
        final PaperPicker picker = new PaperPicker(this, t0, p0, s0, true);
        new AlertDialog.Builder(this)
                .setTitle("Nuova nota")
                .setView(pickerContainer(picker))
                .setPositiveButton("Crea", (d, w) -> createNote(picker.template(), picker.paper(), picker.sizeIndex()))
                .setNegativeButton("Annulla", null)
                .show();
    }

    private void createNote(int template, int paper, int sizeIndex) {
        if (sizeIndex < 0 || sizeIndex >= Page.SIZES.length) sizeIndex = 0;
        prefs.edit().putInt("new_template", template).putInt("new_paper", paper).putInt("new_size", sizeIndex).apply();
        Note n = store.create(newNoteName(), currentSubjectId());
        n.template = template;
        n.paper = paper;
        n.sizeIndex = sizeIndex;
        n.pages.clear();
        n.pages.add(n.newPage());
        n.pageCount = 1;
        try {
            store.save(n);
        } catch (Exception e) {
            e.printStackTrace();
            Ui.toast(this, "Impossibile creare la nota");
            return;
        }
        openNote(n.id);
    }

    private void showNewWhiteboardDialog() {
        int t0 = prefs.getInt("wb_template", Templates.DOTS_BIG);
        int p0 = prefs.getInt("wb_paper", Templates.PAPERS[0]);
        final PaperPicker picker = new PaperPicker(this, t0, p0, 0, false, true);
        new AlertDialog.Builder(this)
                .setTitle("Nuova lavagna infinita")
                .setView(pickerContainer(picker))
                .setPositiveButton("Crea", (d, w) -> createWhiteboard(picker.template(), picker.paper()))
                .setNegativeButton("Annulla", null)
                .show();
    }

    /** Nuova mappa: una lavagna con dentro la mappa, che si apre subito nell'editor delle mappe. */
    private void createDiagramNote(boolean ai) {
        Note n = store.createWhiteboard("Mappa " + titleDate.format(new Date()), currentSubjectId(), 0, prefs.getInt("wb_paper", 0));
        try {
            store.save(n);
        } catch (Exception e) {
            e.printStackTrace();
            Ui.toast(this, "Impossibile creare la mappa");
            return;
        }
        startActivity(new Intent(this, EditorActivity.class).putExtra("noteId", n.id).putExtra("newDiagram", true).putExtra("diagramAi", ai));
    }

    private void createWhiteboard(int template, int paper) {
        prefs.edit().putInt("wb_template", template).putInt("wb_paper", paper).apply();
        Note n = store.createWhiteboard("Lavagna " + titleDate.format(new Date()), currentSubjectId(), template, paper);
        try {
            store.save(n);
        } catch (Exception e) {
            e.printStackTrace();
            Ui.toast(this, "Impossibile creare la lavagna");
            return;
        }
        openNote(n.id);
    }

    // =====================================================================
    // miniature
    // =====================================================================

    private void requestThumb(final String key, final File f) {
        if (pendingThumbs.contains(key)) return;
        pendingThumbs.add(key);
        try {
            thumbExec.execute(() -> {
                Bitmap b = null;
                try { b = BitmapFactory.decodeFile(f.getAbsolutePath()); } catch (Throwable e) { e.printStackTrace(); }
                final Bitmap fb = b;
                main.post(() -> {
                    pendingThumbs.remove(key);
                    if (fb == null || isDestroyed()) return;
                    thumbCache.put(key, fb);
                    if (grid == null) return;
                    for (int i = 0; i < grid.getChildCount(); i++) {
                        View c = grid.getChildAt(i);
                        if (c instanceof NoteCard) ((NoteCard) c).thumb.onLoaded(key, fb);
                    }
                });
            });
        } catch (Exception e) {
            pendingThumbs.remove(key);
        }
    }

    // =====================================================================
    // adattatore e viste delle schede
    // =====================================================================

    private int subjectColor(String id) {
        if (id == null || id.isEmpty()) return 0;
        for (NoteStore.Subject sub : subjects) if (sub.id.equals(id)) return sub.color;
        return 0;
    }

    private class NotesAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            NoteCard card = convert instanceof NoteCard ? (NoteCard) convert : new NoteCard(MainActivity.this);
            card.bind(shown.get(pos));
            return card;
        }
    }

    private class NoteCard extends LinearLayout {
        final ThumbView thumb;
        final TextView title, date, pages, pdfTag;
        final View mic;
        final IconButton more;
        private Note note;
        private int lookState = -1;

        NoteCard(Context c) {
            super(c);
            setOrientation(VERTICAL);
            float r = dp(12);
            setBackground(Ui.round(Ui.SURFACE, r));
            setSelectedLook(false);
            setClipToOutline(true);

            thumb = new ThumbView(c);
            addView(thumb, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            View div = new View(c);
            div.setBackgroundColor(Ui.LINE);
            addView(div, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

            LinearLayout info = new LinearLayout(c);
            info.setOrientation(VERTICAL);
            info.setPadding(dp(12), dp(8), dp(12), dp(12));
            addView(info, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            title = Ui.text(c, "", 14, Ui.INK);
            title.setTypeface(Ui.MEDIUM);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(title);

            date = Ui.text(c, "", 12, Ui.MUTED);
            date.setSingleLine(true);
            date.setEllipsize(TextUtils.TruncateAt.END);
            date.setPadding(0, dp(4), 0, 0);
            info.addView(date);

            LinearLayout meta = new LinearLayout(c);
            meta.setOrientation(HORIZONTAL);
            meta.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams mp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(24));
            mp.topMargin = dp(4);
            info.addView(meta, mp);

            pages = Ui.text(c, "", 12, Ui.MUTED);
            pages.setSingleLine(true);
            meta.addView(pages, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            mic = new View(c);
            mic.setBackground(new IconDrawable("mic", Ui.MUTED, dp(18)));
            mic.setContentDescription("Con registrazioni");
            LayoutParams mlp = new LayoutParams(dp(18), dp(18));
            mlp.leftMargin = dp(8);
            meta.addView(mic, mlp);

            pdfTag = Ui.text(c, "PDF", 12, Ui.MUTED);
            pdfTag.setTypeface(Typeface.MONOSPACE);
            pdfTag.setGravity(Gravity.CENTER);
            LayoutParams plp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(20));
            plp.leftMargin = dp(8);
            meta.addView(pdfTag, plp);

            // menu della nota (la pressione lunga serve al trascinamento)
            more = new IconButton(c, "more");
            more.setIconColor(Ui.MUTED);
            more.setContentDescription("Altre azioni");
            more.setFocusable(false); // altrimenti la GridView non riceve più i tocchi sulla scheda
            more.setLongClickable(false);
            more.setOnClickListener(v -> { if (note != null) showNoteMenu(v, note); });
            LayoutParams olp = new LayoutParams(dp(32), dp(32));
            olp.leftMargin = dp(4);
            olp.rightMargin = -dp(8);
            meta.addView(more, olp);
        }

        /** Bordo della scheda: sottile normalmente, accento spesso se selezionata. */
        void setSelectedLook(boolean sel) {
            int state = sel ? 1 : 0;
            if (state == lookState) return;
            lookState = state;
            float r = dp(12);
            Drawable border = sel ? Ui.outline(TRANSPARENT, Ui.ACCENT, dp(2), r)
                    : Ui.outline(TRANSPARENT, Ui.LINE, Math.max(1, dp(1)), r);
            setForeground(Ui.ripple(border, Ui.round(0xFF000000, r)));
        }

        void bind(Note n) {
            note = n;
            boolean sel = selecting && selected.contains(n.id);
            setSelectedLook(sel);
            more.setVisibility(selecting ? GONE : VISIBLE);
            thumb.selectMode = selecting;
            thumb.checked = sel;
            setActivated(sel);
            title.setText(n.title);
            // trovata nel contenuto: l'estratto prende il posto della data (stessa altezza, schede allineate)
            String snip = snippets.get(n.id);
            date.setText(snip != null ? snip : cardDate.format(new Date(n.modified)));
            if (n.whiteboard) {
                pages.setText("Lavagna");
            } else {
                int pc = Math.max(1, n.pageCount);
                pages.setText(pc == 1 ? "1 pagina" : pc + " pagine");
            }
            mic.setVisibility(n.recordings.isEmpty() ? GONE : VISIBLE);
            pdfTag.setVisibility(n.hasPdf ? VISIBLE : GONE);
            thumb.margin = subjectColor(n.subject);
            Long st = thumbStamps.get(n.id);
            thumb.bind(n, st == null ? 0L : st);
            setContentDescription(selecting ? n.title + (sel ? ", selezionata" : ", non selezionata") : n.title);
        }
    }

    /** Area della miniatura: mostra thumb.png oppure un segnaposto con carta e modello. */
    private class ThumbView extends View {
        private static final float ASPECT = 1.30f;
        private Note note;
        private String key;
        private Bitmap bitmap;
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint invertPaint = new Paint();
        private final RectF dst = new RectF();
        /** Colore della materia: disegnato come la riga di margine di un quaderno. 0 = nessuna materia. */
        int margin;
        /** Modalità selezione: cerchio di spunta in alto a destra. */
        boolean selectMode, checked;
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF checkBox = new RectF();

        ThumbView(Context c) {
            super(c);
            invertPaint.setColorFilter(CanvasView.invertFilter());
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Math.max(1, dp(1.5f)));
        }

        void bind(Note n, long stamp) {
            note = n;
            if (stamp == 0) {
                key = null;
                bitmap = null;
            } else {
                key = n.id + "@" + stamp;
                bitmap = thumbCache.get(key);
                if (bitmap == null) requestThumb(key, n.file("thumb.png"));
            }
            invalidate();
        }

        void onLoaded(String k, Bitmap b) {
            if (k.equals(key)) { bitmap = b; invalidate(); }
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            setMeasuredDimension(w, Math.round(w * ASPECT));
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0 || note == null) return;
            fill.setColor(Ui.WORKSPACE);
            c.drawRect(0, 0, w, h, fill);
            // in modalità scura le pagine chiare si vedono invertite come nell'editor
            boolean inv = Ui.dark && Settings.darkPages(getContext()) && !Templates.isDark(note.paper);
            boolean hasBmp = bitmap != null && !bitmap.isRecycled();
            // con la miniatura basta il filtro sul disegno della bitmap: niente livello fuori schermo per ogni scheda
            int layer = inv && !hasBmp ? c.saveLayer(0, 0, w, h, invertPaint) : -1;
            if (hasBmp) {
                bmpPaint.setColorFilter(inv ? invertPaint.getColorFilter() : null);
                float s = w / (float) bitmap.getWidth();
                float bh = bitmap.getHeight() * s;
                float top = bh >= h ? 0 : (h - bh) / 2f;
                dst.set(0, top, w, top + bh);
                c.save();
                c.clipRect(0, 0, w, h);
                c.drawBitmap(bitmap, null, dst, bmpPaint);
                c.restore();
            } else if (note.whiteboard) {
                // lavagna: carta su tutta l'area, motivo alla scala di una pagina larga 1000
                float s = w / 1000f;
                fill.setColor(note.paper);
                c.drawRect(0, 0, w, h, fill);
                c.save();
                c.clipRect(0, 0, w, h);
                c.scale(s, s);
                Templates.draw(c, note.template, 1000f, h / s, note.paper);
                c.restore();
            } else {
                int si = note.sizeIndex >= 0 && note.sizeIndex < Page.SIZES.length ? note.sizeIndex : 0;
                float pw = Page.SIZES[si][0], ph = Page.SIZES[si][1];
                float s = w / pw;
                float bh = ph * s;
                float top = bh >= h ? 0 : (h - bh) / 2f;
                c.save();
                c.clipRect(0, 0, w, h);
                c.translate(0, top);
                c.scale(s, s);
                fill.setColor(note.paper);
                c.drawRect(0, 0, pw, ph, fill);
                if (!note.hasPdf) Templates.draw(c, note.template, pw, ph, note.paper);
                c.restore();
            }
            if (layer >= 0) c.restoreToCount(layer);
            if (margin != 0) {
                fill.setColor(margin);
                float x = dp(12);
                c.drawRect(x, 0, x + Math.max(2, dp(2)), h, fill);
            }
            if (selectMode) {
                float rad = dp(12);
                float cx = w - dp(12) - rad, cy = dp(12) + rad;
                if (checked) {
                    fill.setColor(Ui.ACCENT);
                    c.drawCircle(cx, cy, rad, fill);
                    float ic = dp(16);
                    checkBox.set(cx - ic / 2f, cy - ic / 2f, cx + ic / 2f, cy + ic / 2f);
                    Icons.draw(c, "check", checkBox, Ui.ON_ACCENT);
                } else {
                    fill.setColor((Ui.SURFACE & 0x00FFFFFF) | 0xE0000000);
                    c.drawCircle(cx, cy, rad, fill);
                    ring.setColor(Ui.MUTED);
                    c.drawCircle(cx, cy, rad - ring.getStrokeWidth() / 2f, ring);
                }
            }
        }
    }

    /** Drawable che disegna un'icona di {@link Icons}. */
    private static class IconDrawable extends Drawable {
        private final String name;
        private final int color, size;
        private final RectF box = new RectF();

        IconDrawable(String name, int color, int size) {
            this.name = name;
            this.color = color;
            this.size = size;
            setBounds(0, 0, size, size);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            box.set(b);
            Icons.draw(c, name, box, color);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
