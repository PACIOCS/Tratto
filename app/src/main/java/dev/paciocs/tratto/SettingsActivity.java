package dev.paciocs.tratto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

/** Schermata delle impostazioni, costruita in codice. */
public class SettingsActivity extends Activity {

    private static final String[] THEMES = {"Automatico", "Chiaro", "Scuro"};
    private static final String[] FINGER = {"Automatico", "Disegna", "Scorri e zooma"};
    private static final String[] CURVES = {"Morbida", "Normale", "Decisa"};
    private static final String[] BUTTON = {"Gomma", "Evidenziatore", "Lazo", "Nessuna azione"};
    private static final String[] QUALITY = {"Bassa · 64 kbps", "Media · 128 kbps", "Alta · 192 kbps"};
    private static final String[] LANG_NAMES = {"Italiano", "English", "Español", "Français", "Deutsch", "Português"};

    private static final String MODEL_HINT = "Serve per cercare nella scrittura e convertirla in testo";

    private LinearLayout content;
    private LinearLayout card;
    private int bottomInset;
    private boolean downloading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.init(this);
        // finestra sopra la libreria (tema trasparente), con i colori del tema scelto
        setTheme(Ui.dark ? R.style.Tratto_Dark_Panel : R.style.Tratto_Light_Panel);
        super.onCreate(savedInstanceState);
        savedState = savedInstanceState;
        setContentView(buildUi());
        Ui.styleWindow(this);
    }

    // =====================================================================
    // struttura

    // categorie a sinistra (come nelle impostazioni di sistema dei tablet), opzioni della scelta a destra
    private static final String[][] CATEGORIES = {
            {"Aspetto", "palette", "Tema, pagine scure, schermo intero"},
            {"Penna e scrittura", "pen", "Penna, tasto, forme, gesti, riconoscimento"},
            {"Pagine e audio", "pages", "Fogli, nomi delle note, registrazioni"},
            {"Assistente AI", "sparkle", "IA sul dispositivo e Gemini"},
            {"Backup", "folder", "Google Drive"},
            {"Plugin", "puzzle", "Tavolozze, blocchi, basi, strumenti"},
            {"Informazioni", "settings", "Novità, versione, crediti"},
    };
    private static final java.util.Map<String, String> SECTION_CATEGORY = new java.util.HashMap<>();
    static {
        String[][] m = {
                {"Novità", "Informazioni"}, {"Informazioni", "Informazioni"}, {"Crediti", "Informazioni"},
                {"Aspetto", "Aspetto"},
                {"Penna e scrittura", "Penna e scrittura"}, {"Forme", "Penna e scrittura"}, {"Gesti", "Penna e scrittura"},
                {"Riconoscimento della scrittura", "Penna e scrittura"},
                {"Pagine", "Pagine e audio"}, {"Registrazioni audio", "Pagine e audio"},
                {"Google Drive", "Backup"},
                {"Assistente AI", "Assistente AI"}, {"Gemini online (seconda opzione)", "Assistente AI"},
                {"Plugin", "Plugin"},
        };
        for (String[] r : m) SECTION_CATEGORY.put(r[0], r[1]);
    }

    private final java.util.LinkedHashMap<String, LinearLayout> pages = new java.util.LinkedHashMap<>();
    private String current;
    private boolean twoPane, showingList;
    private LinearLayout nav, pageHost;
    private View listPane, detailPane;
    private ScrollView scroll;
    private TextView title;

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (current != null) out.putString("category", current);
        out.putBoolean("list", showingList);
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        boolean two = c.screenWidthDp >= 720;
        if (two != twoPane) { setContentView(buildUi()); Ui.styleWindow(this); }
    }

    private View buildUi() {
        twoPane = getResources().getConfiguration().screenWidthDp >= 720;
        if (current == null) {
            current = getIntent().getStringExtra("category");
            Bundle saved = savedState;
            if (saved != null) { current = saved.getString("category", current); showingList = saved.getBoolean("list", !twoPane); }
            else showingList = !twoPane && current == null;
            if (current == null) current = CATEGORIES[0][0];
        }
        if (twoPane) showingList = false;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BAR);
        boolean floating = twoPane;

        // barra superiore
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), 0, dp(16), 0);
        bar.setBackgroundColor(Ui.BAR);
        IconButton back = new IconButton(this, "back");
        back.setContentDescription("Indietro");
        back.setOnClickListener(v -> goBack());
        bar.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        title = Ui.text(this, "Impostazioni", 20, Ui.INK);
        title.setTypeface(Ui.MEDIUM);
        title.setSingleLine(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(8);
        bar.addView(title, tlp);
        // chiudi, in alto a destra come nelle finestre
        IconButton close = new IconButton(this, "close");
        close.setContentDescription("Chiudi le impostazioni");
        close.setOnClickListener(v -> finish());
        bar.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
        if (floating) back.setVisibility(View.GONE);
        backButton = back;
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        root.addView(hairline(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // elenco delle categorie, con la versione in fondo
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setBackgroundColor(Ui.BAR);
        ScrollView ls = new ScrollView(this);
        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(dp(12), dp(12), dp(12), dp(12));
        ls.addView(nav);
        list.addView(ls, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        TextView ver = Ui.text(this, "Versione " + versionName(), 12, Ui.MUTED);
        ver.setPadding(dp(24), dp(8), dp(24), dp(16));
        list.addView(ver);
        listPane = list;
        body.addView(list, twoPane ? new LinearLayout.LayoutParams(dp(320), ViewGroup.LayoutParams.MATCH_PARENT)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (twoPane) {
            View div = new View(this);
            div.setBackgroundColor(Ui.LINE);
            body.addView(div, new LinearLayout.LayoutParams(Math.max(1, dp(1)), ViewGroup.LayoutParams.MATCH_PARENT));
        }

        // opzioni della categoria scelta, larghe al massimo 720dp e centrate
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        FrameLayout frame = new FrameLayout(this);
        final int maxW = dp(720);
        pageHost = new LinearLayout(this) {
            @Override
            protected void onMeasure(int w, int h) {
                if (MeasureSpec.getSize(w) > maxW) w = MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.EXACTLY);
                super.onMeasure(w, h);
            }
        };
        pageHost.setOrientation(LinearLayout.VERTICAL);
        frame.addView(pageHost, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        scroll.addView(frame, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        detailPane = scroll;
        body.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        buildPages();

        if (Build.VERSION.SDK_INT >= 33 && !backRegistered) {
            backRegistered = true;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }

        // sullo schermo intero oscurato: la finestra al centro (sui telefoni occupa tutto)
        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(floating ? 0x99000000 : Ui.BAR);
        outer.setOnClickListener(v -> { if (floating) finish(); });
        root.setClickable(true);
        if (floating) {
            root.setBackground(Ui.round(Ui.BAR, dp(24)));
            root.setClipToOutline(true);
            root.setElevation(dp(24));
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int w = Math.min(dm.widthPixels - dp(96), dp(1100)), h = Math.min(dm.heightPixels - dp(96), dp(820));
            outer.addView(root, new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
        } else {
            outer.addView(root, new FrameLayout.LayoutParams(-1, -1));
        }
        outer.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets b = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(b.left, b.top, b.right, floating ? b.bottom : 0);
            bottomInset = floating ? 0 : b.bottom;
            scroll.setPadding(0, 0, 0, bottomInset);
            return WindowInsets.CONSUMED;
        });
        return outer;
    }

    private Bundle savedState;
    private View backButton;
    private boolean backRegistered;
    private boolean resumedOnce;

    @Override protected void onResume() {
        super.onResume();
        // tornando da Plugin o dall'assistente i valori (plugin installati, modello scaricato) possono essere cambiati
        if (resumedOnce) rebuild();
        resumedOnce = true;
    }

    private void goBack() {
        if (!twoPane && !showingList) { showingList = true; showCurrent(); return; }
        finish();
    }

    /** Costruisce tutte le pagine (una per categoria) e mostra quella scelta. */
    private void buildPages() {
        pages.clear();
        content = null;
        buildSections();
        buildNav();
        showCurrent();
    }

    private void buildNav() {
        nav.removeAllViews();
        for (String[] cat : CATEGORIES) {
            if (!pages.containsKey(cat[0])) continue;
            boolean sel = twoPane && cat[0].equals(current);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(12), dp(12), dp(12));
            row.setBackground(sel ? Ui.round(Ui.ACCENT_SOFT, dp(12)) : Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(12))));
            View ic = new View(this);
            ic.setBackground(Sheet.icon(cat[1], sel ? Ui.ACCENT : Ui.MUTED));
            row.addView(ic, new LinearLayout.LayoutParams(dp(20), dp(20)));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(16), 0, 0, 0);
            TextView t = Ui.text(this, cat[0], 16, sel ? Ui.ACCENT : Ui.INK);
            t.setTypeface(Ui.MEDIUM);
            col.addView(t);
            if (!twoPane) col.addView(Ui.text(this, cat[2], 14, Ui.MUTED));
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (!twoPane) {
                View ch = new View(this);
                ch.setBackground(Sheet.icon("chevron_right", Ui.MUTED));
                row.addView(ch, new LinearLayout.LayoutParams(dp(18), dp(18)));
            }
            row.setContentDescription(cat[0]);
            row.setOnClickListener(v -> { current = cat[0]; showingList = false; scroll.scrollTo(0, 0); buildNav(); showCurrent(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            nav.addView(row, lp);
        }
    }

    private void showCurrent() {
        if (!pages.containsKey(current)) current = pages.keySet().iterator().next();
        pageHost.removeAllViews();
        pageHost.addView(pages.get(current), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (twoPane) {
            listPane.setVisibility(View.VISIBLE);
            detailPane.setVisibility(View.VISIBLE);
            title.setText("Impostazioni");
        } else {
            listPane.setVisibility(showingList ? View.VISIBLE : View.GONE);
            detailPane.setVisibility(showingList ? View.GONE : View.VISIBLE);
            title.setText(showingList ? "Impostazioni" : current);
            backButton.setVisibility(showingList ? View.GONE : View.VISIBLE);
        }
    }

    private void buildSections() {
        final Context c = this;

        // per primo: rivedere le note di ogni versione (la finestra all'avvio compare una volta sola)
        section("Novità");
        Row news = new Row("Note della patch", "Cosa è cambiato in ogni versione di Tratto");
        news.setValue(versionName());
        news.setOnClickListener(v -> WhatsNew.showAll(this));
        addRow(news);

        section("Aspetto");
        choice("Tema", null, THEMES, () -> Ui.themePref(c), v -> {
            if (v == Ui.themePref(c)) return;
            Ui.setThemePref(c, v);
            recreate();
        });
        toggle("Pagine scure in modalità scura", "Inverte i colori di fogli e inchiostro, mantenendo le tinte",
                Settings.darkPages(c), v -> Settings.setDarkPages(c, v));
        toggle("Barra di stato", "Ora, batteria e notifiche in alto. Spenta, l'app usa tutto lo schermo (scorri dal bordo per vederla un attimo)",
                Settings.statusBar(c), v -> { Settings.setStatusBar(c, v); Ui.styleWindow(this); });

        section("Penna e scrittura");
        toggle("Inchiostro immediato", "Il tratto compare subito sotto la punta. Spegnilo solo se sul tuo dispositivo vedi tratti strani mentre scrivi",
                Settings.lowLatency(c), v -> Settings.setLowLatency(c, v));
        toggle("Rifiuto del palmo", "Ignora la mano appoggiata mentre usi la penna",
                Settings.palmRejection(c), v -> Settings.setPalmRejection(c, v));
        choice("Uso del dito", null, FINGER, () -> Settings.fingerMode(c), v -> Settings.setFingerMode(c, v));
        Row curve = new Row("Risposta alla pressione", null);
        toggle("Sensibilità alla pressione", "Lo spessore del tratto segue la forza sulla penna",
                Settings.pressure(c), v -> { Settings.setPressure(c, v); curve.setAvailable(v); });
        attachChoice(curve, CURVES, () -> Settings.pressureCurve(c), v -> Settings.setPressureCurve(c, v));
        curve.setAvailable(Settings.pressure(c));
        number("Stabilizzazione del tratto", "Rende più morbide le linee incerte", 0, 100, 1,
                () -> Settings.smoothing(c), v -> Settings.setSmoothing(c, v),
                v -> v == 0 ? "Nessuna" : v + "%");
        choice("Tasto della penna mentre scrivi", "Tieni premuto il tasto e scrivi", BUTTON, () -> Settings.stylusButton(c), v -> Settings.setStylusButton(c, v));
        choice("Clic del tasto della penna", "Premi il tasto con la punta sollevata, vicino allo schermo", Settings.CLICK_NAMES,
                () -> Settings.stylusClick(c), v -> Settings.setStylusClick(c, v));
        Row penTest = new Row("Prova il tasto della penna", "Mostra cosa riceve Tratto dalla tua penna");
        penTest.setChevron();
        penTest.setOnClickListener(v -> PenTest.show(this));
        addRow(penTest);
        toggle("Torna alla penna dopo aver cancellato", "Dopo un tratto con la gomma riprende lo strumento precedente",
                Settings.eraserReturns(c), v -> Settings.setEraserReturns(c, v));
        toggle("Vibrazione", "Un leggero riscontro su gesti e azioni",
                Settings.haptics(c), v -> Settings.setHaptics(c, v));

        section("Forme");
        toggle("Riconoscimento automatico", "Tieni ferma la penna alla fine del tratto per ottenere una forma pulita",
                Settings.shapeAuto(c), v -> Settings.setShapeAuto(c, v));
        number("Tempo di attesa", "Quanto tenere ferma la penna prima che la forma venga riconosciuta",
                Settings.SHAPE_HOLD_MIN, Settings.SHAPE_HOLD_MAX, 50,
                () -> Settings.shapeHoldMs(c), v -> Settings.setShapeHoldMs(c, v), v -> v + " ms");

        section("Gesti");
        toggle("Due dita per annullare, tre per ripetere", "Basta un tocco veloce sullo schermo",
                Settings.gestureUndo(c), v -> Settings.setGestureUndo(c, v));

        section("Pagine");
        toggle("Nome della nota in cima", "Mostra il nome sopra la prima pagina; toccandolo si rinomina la nota",
                Settings.showNoteTitle(c), v -> Settings.setShowNoteTitle(c, v));
        Row naming = new Row("Nome delle nuove note", null);
        naming.summary.setText(Settings.formatNoteName(Settings.noteName(c), "Matematica", new java.util.Date()));
        naming.summary.setVisibility(View.VISIBLE);
        naming.setChevron();
        naming.setOnClickListener(v -> editNoteName(naming));
        addRow(naming);
        Row model = new Row("Modello predefinito", "Il foglio proposto per le nuove note");
        model.setValue(Templates.name(Settings.defaultTemplate(c)));
        model.setChevron();
        model.setOnClickListener(v -> {
            PaperPicker picker = new PaperPicker(this, Settings.defaultTemplate(c), Settings.defaultPaper(c), Settings.defaultSize(c), true);
            ScrollView sv = new ScrollView(this);
            sv.addView(picker);
            new AlertDialog.Builder(this)
                    .setTitle("Modello predefinito")
                    .setView(sv)
                    .setPositiveButton("Usa questo", (d, w) -> {
                        Settings.setDefaultPaper(c, picker.template(), picker.paper(), picker.sizeIndex());
                        model.setValue(Templates.name(picker.template()));
                    })
                    .setNegativeButton("Annulla", null)
                    .show();
        });
        addRow(model);
        toggle("Apertura rapida", "Le nuove note si aprono subito con il modello predefinito, senza scegliere",
                Settings.quickNew(c), v -> Settings.setQuickNew(c, v));
        toggle("Aggiungi pagine automaticamente", "Una nuova pagina quando scrivi in fondo all'ultima",
                Settings.autoAddPages(c), v -> Settings.setAutoAddPages(c, v));
        toggle("Scorrimento orizzontale per le nuove note", "Pagine affiancate invece che una sotto l'altra",
                Settings.defaultHorizontal(c), v -> Settings.setDefaultHorizontal(c, v));

        section("Registrazioni audio");
        choice("Qualità", "Una qualità più alta occupa più spazio", QUALITY,
                () -> Settings.audioQuality(c), v -> Settings.setAudioQuality(c, v));
        toggle("Schermo sempre acceso durante la registrazione", null,
                Settings.keepScreenOn(c), v -> Settings.setKeepScreenOn(c, v));
        toggle("Segui l'inchiostro durante la riproduzione", "Mostra la pagina che si sta riascoltando",
                Settings.playbackFollow(c), v -> Settings.setPlaybackFollow(c, v));

        if (Ink.available(this)) {
            section("Riconoscimento della scrittura");
            Row download = new Row("Scarica il modello di lingua", MODEL_HINT);
            choice("Lingua", null, LANG_NAMES, () -> langIndex(Settings.inkLanguage(c)), v -> {
                if (Settings.INK_LANGUAGES[v].equals(Settings.inkLanguage(c))) return;
                Settings.setInkLanguage(c, Settings.INK_LANGUAGES[v]);
                if (!downloading) download.setSummary(MODEL_HINT);
            });
            toggle("Indicizza la scrittura per la ricerca", "Trova le note anche da quello che hai scritto a mano",
                    Settings.indexing(c), v -> Settings.setIndexing(c, v));
            addRow(download);
            download.setOnClickListener(v -> {
                if (downloading) return;
                downloading = true;
                download.setSummary("Scaricamento…");
                Ink.ensureModel(this, ok -> {
                    downloading = false;
                    if (isDestroyed()) return;
                    download.setSummary(ok ? "Pronto" : "Non riuscito, riprova");
                });
            });
        }

        buildCloudSections();

        section("Plugin");
        int nPlug = Plugins.installed(c).size();
        Row plug = new Row("Gestisci i plugin", "Tavolozze, blocchi e basi per le mappe, strumenti di studio dalla raccolta su GitHub");
        plug.setValue(nPlug == 0 ? "Nessuno" : nPlug == 1 ? "1 installato" : nPlug + " installati");
        plug.setChevron();
        plug.setOnClickListener(v -> startActivity(new android.content.Intent(this, PluginsActivity.class)));
        addRow(plug);

        section("Informazioni");
        Row version = new Row("Versione", null);
        version.setValue(versionName());
        version.setClickable(false);
        version.setForeground(null);
        addRow(version);


        section("Crediti");
        Row author = new Row("Ideata e sviluppata da", "App gratuita e open source");
        author.setValue("PACIOCS");
        author.setClickable(false);
        author.setForeground(null);
        addRow(author);
        link("Sito dell'autore", "paciocs.dev", "https://paciocs.dev");
        link("Codice sorgente", "github.com/PACIOCS/Tratto", "https://github.com/PACIOCS/Tratto");
        link("Segnala un problema o chiedi una funzione", "Apri una segnalazione su GitHub", "https://github.com/PACIOCS/Tratto/issues");
        Row license = new Row("Licenza", "Puoi usarla, modificarla e condividerla liberamente");
        license.setValue("MIT");
        license.setClickable(false);
        license.setForeground(null);
        addRow(license);
        TextView footer = Ui.text(this, "Tratto · appunti a mano · fatto da PACIOCS", 12, Ui.FAINT);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(20);
        content.addView(footer, flp);
    }

    // =====================================================================
    // Google Drive e assistente AI

    private void rebuild() {
        if (isDestroyed()) return;
        int y = scroll.getScrollY();
        buildPages();
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == CloudUi.REQ_DRIVE) CloudUi.onDriveResult(this, resultCode, data, this::rebuild);
    }

    private void buildCloudSections() {
        final Context c = this;
        section("Google Drive");
        if (!DriveBackup.connected(c)) {
            Row r = new Row("Collega Google Drive", "Backup delle note nella cartella «Tratto» del tuo Drive. Tratto vede solo i file che crea lui.");
            r.setChevron();
            r.setOnClickListener(v -> CloudUi.connectDrive(this, this::rebuild));
            addRow(r);
        } else {
            Row acc = new Row("Account", null);
            acc.setValue(DriveBackup.email(c));
            acc.setClickable(false);
            acc.setForeground(null);
            addRow(acc);
            String opts = DriveBackup.MODE_NAMES[DriveBackup.mode(c)]
                    + (DriveBackup.wifiOnly(c) ? " · solo Wi‑Fi" : "");
            Row o = new Row("Opzioni di backup", opts);
            o.setChevron();
            o.setOnClickListener(v -> CloudUi.driveOptions(this, false, this::rebuild));
            addRow(o);
            long last = DriveBackup.lastRun(c);
            String err = DriveBackup.lastError(c);
            String sum = !err.isEmpty() ? "Ultimo tentativo non riuscito: " + err
                    : last == 0 ? "Nessun backup ancora" : "Ultimo backup: " + new java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.ITALY).format(new java.util.Date(last));
            Row now = new Row("Esegui il backup ora", sum);
            now.setChevron();
            now.setOnClickListener(v -> CloudUi.backupNow(this, this::rebuild));
            addRow(now);
            Row res = new Row("Ripristina da Drive", "Scegli quali note riportare sul tablet");
            res.setChevron();
            res.setOnClickListener(v -> CloudUi.restore(this, this::rebuild));
            addRow(res);
            Row off = new Row("Scollega Google Drive", "I backup già fatti restano sul tuo Drive");
            off.title.setTextColor(Ui.DANGER);
            off.setOnClickListener(v -> Ui.confirm(this, "Scollegare Google Drive?",
                    "Il backup automatico si ferma; i file già caricati restano nella cartella «Tratto» del Drive.\n\n"
                            + "Per togliere del tutto il permesso: Account Google › Sicurezza › Connessioni con app e servizi di terze parti.",
                    "Scollega", () -> { DriveBackup.disconnect(c); rebuild(); }));
            addRow(off);
        }

        section("Assistente AI");
        OnDevice.refresh(c, this::rebuild);
        choice("Dove gira l'IA", "Come sull'iPad: prima l'IA del tablet, gratis e senza rete; Gemini online solo se serve",
                OnDevice.MODE_NAMES, () -> OnDevice.mode(c), m -> { OnDevice.setMode(c, m); rebuild(); });
        Row nanoRow = new Row("Gemini Nano", "L'IA integrata in Android, sui dispositivi che ce l'hanno");
        nanoRow.setValue(OnDevice.nanoLabel());
        nanoRow.setOnClickListener(v -> {
            if (OnDevice.nanoLabel().equals("Da scaricare")) OnDevice.downloadNano(this, this::rebuild);
            else Ui.toast(this, "Gemini Nano: " + OnDevice.nanoLabel().toLowerCase(java.util.Locale.ITALIAN));
        });
        addRow(nanoRow);
        OnDevice.Model lm = OnDevice.localModel(c);
        Row local = new Row("Modello sul dispositivo", "Si scarica una volta e funziona senza rete: niente esce dal tablet");
        local.setValue(lm != null ? lm.name : OnDevice.progress(c) != null ? "In download" : "Nessuno");
        local.setChevron();
        local.setOnClickListener(v -> OnDevice.chooseModel(this, this::rebuild));
        addRow(local);

        String gl = Gemini.guidelines(c);
        Row guide = new Row("Linee guida per l'IA", gl.isEmpty()
                ? "Come vuoi che ti risponda: livello di scuola, stile, lingua, esigenze DSA…" : gl);
        if (gl.isEmpty()) guide.setValue("Nessuna");
        guide.setChevron();
        guide.setOnClickListener(v -> editGuidelines());
        addRow(guide);

        toggle("Cerca su internet", "Senza nota, l'assistente cerca prima su Wikipedia e risponde in base a quello che trova, "
                + "con le fonti in fondo. A Wikipedia arriva solo la ricerca.", WebSources.enabled(c), v -> WebSources.setEnabled(c, v));

        section("Gemini online (seconda opzione)");
        Row key = new Row("Chiave API", "Gratuita da Google AI Studio, con il tuo account Google");
        key.setValue(Gemini.configured(c) ? "Impostata" : "Non impostata");
        key.setChevron();
        key.setOnClickListener(v -> CloudUi.askGeminiKey(this, this::rebuild));
        addRow(key);
        Row model = new Row("Modello", "Quelli «flash» sono veloci e hanno più uso gratuito");
        model.setValue(CloudUi.modelLabel(this));
        model.setChevron();
        model.setOnClickListener(v -> CloudUi.chooseModel(this, this::rebuild));
        addRow(model);
        Row open = new Row("Apri l'assistente di studio", "Storico delle chat e flashcard");
        open.setChevron();
        open.setOnClickListener(v -> startActivity(new android.content.Intent(this, StudyActivity.class)));
        addRow(open);
        Row clear = new Row("Elimina lo storico delle chat", "Le flashcard restano");
        clear.title.setTextColor(Ui.DANGER);
        clear.setOnClickListener(v -> Ui.confirm(this, "Eliminare tutte le chat?", "Lo storico delle conversazioni con l'assistente verrà cancellato.",
                "Elimina", () -> {
                    StudyStore st = new StudyStore(c);
                    for (StudyStore.Chat ch : st.listChats()) st.deleteChat(ch.id);
                    Ui.toast(this, "Storico eliminato");
                }));
        addRow(clear);
        Row priv = new Row("Cosa viene inviato", "Con l'IA sul dispositivo non esce nulla. Solo quando risponde Gemini online, le pagine scelte "
                + "della nota (come immagini) e i tuoi messaggi vanno all'API Gemini di Google: con il livello gratuito Google può usarli per migliorare i suoi servizi.");
        priv.setClickable(false);
        priv.setForeground(null);
        addRow(priv);
    }

    // =====================================================================
    // sezioni e righe

    /** Modello del nome delle nuove note, con anteprima e segnaposti da toccare. */
    private void editNoteName(Row row) {
        final Context c = this;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        android.widget.EditText e = new android.widget.EditText(this);
        e.setSingleLine(true);
        e.setText(Settings.noteName(c));
        e.setSelection(e.getText().length());
        box.addView(e);
        TextView preview = Ui.text(this, "", 14, Ui.MUTED);
        preview.setPadding(dp(4), dp(8), dp(4), dp(12));
        box.addView(preview);
        Runnable upd = () -> preview.setText("Esempio: " + Settings.formatNoteName(e.getText().toString(), "Matematica", new java.util.Date()));
        upd.run();
        e.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void afterTextChanged(android.text.Editable s) { upd.run(); }
        });
        // segnaposti: toccandoli si inseriscono dove sta il cursore
        android.widget.GridLayout chips = new android.widget.GridLayout(this);
        chips.setColumnCount(getResources().getConfiguration().screenWidthDp >= 600 ? 2 : 1);
        TextView hint = Ui.text(this, "Tocca per inserire. Valgono anche i nomi inglesi, come {date} e {time}.", 12, Ui.MUTED);
        hint.setPadding(dp(4), 0, dp(4), dp(8));
        box.addView(hint);
        for (String[] t : Settings.NAME_TAGS) {
            TextView chip = Ui.text(this, t[0] + "  " + t[2], 14, Ui.INK);
            chip.setPadding(dp(12), dp(8), dp(12), dp(8));
            chip.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(8)));
            chip.setOnClickListener(v -> {
                int st = Math.max(0, e.getSelectionStart()), en = Math.max(0, e.getSelectionEnd());
                e.getText().replace(Math.min(st, en), Math.max(st, en), t[0]);
            });
            android.widget.GridLayout.LayoutParams gl = new android.widget.GridLayout.LayoutParams();
            gl.setMargins(0, 0, dp(8), dp(8));
            chips.addView(chip, gl);
        }
        box.addView(chips);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("Nome delle nuove note")
                .setView(sv)
                .setPositiveButton("Salva", (d, w) -> {
                    Settings.setNoteName(c, e.getText().toString());
                    row.summary.setText(Settings.formatNoteName(Settings.noteName(c), "Matematica", new java.util.Date()));
                })
                .setNeutralButton("Predefinito", (d, w) -> {
                    Settings.setNoteName(c, Settings.NOTE_NAME_DEFAULT);
                    row.summary.setText(Settings.formatNoteName(Settings.NOTE_NAME_DEFAULT, "Matematica", new java.util.Date()));
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    /** Linee guida che l'IA segue sempre (sul tablet e online). */
    private void editGuidelines() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        TextView hint = Ui.text(this, "Valgono per chat, mappe, flashcard e quiz, con qualsiasi IA.", 14, Ui.MUTED);
        hint.setPadding(0, 0, 0, dp(8));
        box.addView(hint);
        android.widget.EditText e = new android.widget.EditText(this);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setMinLines(4);
        e.setMaxLines(10);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setHint("Es.: Sono in terza media. Spiegami le cose in modo semplice, con esempi. Ho la dislessia: frasi brevi, "
                + "parole chiave in grassetto. Nelle mappe al massimo 4 parole per blocco.");
        e.setText(Gemini.guidelines(this));
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1500)});
        box.addView(e, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle("Linee guida per l'IA").setView(box)
                .setPositiveButton("Salva", (d, w) -> { Gemini.setGuidelines(this, e.getText().toString()); rebuild(); })
                .setNeutralButton("Cancella", (d, w) -> { Gemini.setGuidelines(this, ""); rebuild(); })
                .setNegativeButton("Annulla", null).show();
    }

    private void section(String label) {
        String cat = SECTION_CATEGORY.get(label);
        if (cat == null) cat = "Informazioni";
        content = pages.get(cat);
        if (content == null) {
            content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(dp(16), dp(8), dp(16), dp(32));
            pages.put(cat, content);
        }
        TextView t = Ui.text(this, label, 14, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = content.getChildCount() == 0 ? dp(16) : dp(24);
        lp.bottomMargin = dp(8);
        content.addView(t, lp);

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, 1, dp(12)));
        card.setClipToOutline(true);
        content.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void addRow(Row r) {
        if (card.getChildCount() > 0) {
            View d = hairline();
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.leftMargin = dp(16);
            card.addView(d, lp);
        }
        card.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void toggle(String title, String summary, boolean value, Consumer<Boolean> onChange) {
        Row r = new Row(title, summary);
        Switch s = new Switch(this);
        s.setChecked(value);
        s.setClickable(false);
        s.setFocusable(false);
        s.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{Ui.ACCENT, Ui.dark ? Ui.MUTED : Ui.SURFACE}));
        s.setTrackTintList(new ColorStateList(states, new int[]{Ui.ACCENT, Ui.FAINT}));
        r.setControl(s);
        r.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            @SuppressWarnings("deprecation") // setChecked(int) esiste solo da API 36
            public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setCheckable(true);
                info.setChecked(s.isChecked());
                info.setClassName(Switch.class.getName());
            }
        });
        r.setOnClickListener(v -> {
            s.setChecked(!s.isChecked());
            onChange.accept(s.isChecked());
        });
        addRow(r);
    }

    /** Riga che apre un indirizzo nel browser. */
    private void link(String title, String summary, String url) {
        Row r = new Row(title, summary);
        r.setChevron();
        r.setOnClickListener(v -> {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)));
            } catch (Exception e) {
                Ui.toast(this, "Nessun browser per aprire il link");
            }
        });
        addRow(r);
    }

    private void choice(String title, String summary, String[] items, IntSupplier get, IntConsumer set) {
        Row r = new Row(title, summary);
        attachChoice(r, items, get, set);
    }

    private void attachChoice(Row r, String[] items, IntSupplier get, IntConsumer set) {
        r.setValue(items[get.getAsInt()]);
        r.setChevron();
        r.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(r.title.getText())
                .setSingleChoiceItems(items, get.getAsInt(), (d, which) -> {
                    d.dismiss();
                    set.accept(which);
                    r.setValue(items[get.getAsInt()]);
                })
                .setNegativeButton("Annulla", null)
                .show());
        addRow(r);
    }

    private void number(String title, String summary, int min, int max, int step,
                        IntSupplier get, IntConsumer set, IntFunction<String> format) {
        Row r = new Row(title, summary);
        r.setValue(format.apply(get.getAsInt()));
        r.setChevron();
        r.setOnClickListener(v -> {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(24), dp(8), dp(24), 0);
            TextView value = Ui.text(this, format.apply(get.getAsInt()), 24, Ui.INK);
            value.setTypeface(Ui.MEDIUM);
            value.setGravity(Gravity.CENTER_HORIZONTAL);
            box.addView(value, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            SeekBar bar = new SeekBar(this);
            bar.setMax((max - min) / step);
            bar.setProgress((get.getAsInt() - min) / step);
            bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
            bar.setThumbTintList(ColorStateList.valueOf(Ui.ACCENT));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = dp(12);
            box.addView(bar, blp);
            LinearLayout ends = new LinearLayout(this);
            TextView lo = Ui.text(this, format.apply(min), 12, Ui.MUTED);
            TextView hi = Ui.text(this, format.apply(max), 12, Ui.MUTED);
            hi.setGravity(Gravity.END);
            ends.addView(lo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            ends.addView(hi, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            ends.setPadding(dp(16), dp(4), dp(16), 0);
            box.addView(ends);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean user) { value.setText(format.apply(min + p * step)); }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            new AlertDialog.Builder(this)
                    .setTitle(title)
                    .setView(box)
                    .setPositiveButton("Fatto", (d, w) -> {
                        set.accept(min + bar.getProgress() * step);
                        r.setValue(format.apply(get.getAsInt()));
                    })
                    .setNegativeButton("Annulla", null)
                    .show();
        });
        addRow(r);
    }

    /** Riga: titolo, descrizione facoltativa e controllo a destra. */
    private final class Row extends LinearLayout {
        final TextView title;
        final TextView summary;
        private TextView value;
        private final LinearLayout right;

        Row(String t, String s) {
            super(SettingsActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(56));
            setPadding(dp(16), dp(12), dp(12), dp(12));
            setClickable(true);
            setFocusable(true);
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(0xFFFFFFFF);
            setForeground(Ui.ripple(null, mask));

            LinearLayout texts = new LinearLayout(getContext());
            texts.setOrientation(VERTICAL);
            title = Ui.text(getContext(), t, 16, Ui.INK);
            texts.addView(title);
            summary = Ui.text(getContext(), s == null ? "" : s, 14, Ui.MUTED);
            summary.setPadding(0, dp(2), 0, 0);
            summary.setVisibility(s == null ? GONE : VISIBLE);
            texts.addView(summary);
            addView(texts, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            right = new LinearLayout(getContext());
            right.setOrientation(HORIZONTAL);
            right.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = dp(16);
            addView(right, rlp);
        }

        void setSummary(String s) {
            summary.setText(s);
            summary.setVisibility(s == null ? GONE : VISIBLE);
        }

        void setValue(String s) {
            if (value == null) {
                value = Ui.text(getContext(), "", 14, Ui.MUTED);
                value.setSingleLine(true);
                value.setEllipsize(TextUtils.TruncateAt.END);
                value.setMaxWidth(dp(200));
                right.addView(value, 0);
            }
            value.setText(s);
        }

        void setChevron() {
            View chev = new Glyph(getContext(), "chevron_right", Ui.MUTED);
            LayoutParams lp = new LayoutParams(dp(20), dp(20));
            lp.leftMargin = dp(4);
            right.addView(chev, lp);
        }

        void setControl(View v) {
            right.addView(v);
        }

        /** Disattiva (e attenua) la riga quando dipende da un'altra impostazione spenta. */
        void setAvailable(boolean on) {
            setEnabled(on);
            setClickable(on);
            setAlpha(on ? 1f : 0.4f);
        }
    }

    /** Piccola icona disegnata da {@link Icons}. */
    private static final class Glyph extends View {
        private final String name;
        private final int color;
        private final RectF box = new RectF();

        Glyph(Context c, String name, int color) {
            super(c);
            this.name = name;
            this.color = color;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            box.set(0, 0, getWidth(), getHeight());
            Icons.draw(canvas, name, box, color);
        }
    }

    // =====================================================================
    // varie

    private View hairline() {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        return v;
    }

    private static int langIndex(String tag) {
        for (int i = 0; i < Settings.INK_LANGUAGES.length; i++) if (Settings.INK_LANGUAGES[i].equals(tag)) return i;
        return 0;
    }

    @SuppressWarnings("deprecation")
    private String versionName() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v == null ? "" : v;
        } catch (Exception e) {
            return "";
        }
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
