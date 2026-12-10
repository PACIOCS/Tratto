package dev.paciocs.tratto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Assistente di studio con Gemini: chat sulla nota (con lo storico di tutte le chat), riassunti, spiegazioni,
 * schemi, mappe concettuali, flashcard con ripasso, quiz e interrogazioni.
 */
public class StudyActivity extends Activity {
    private NoteStore store;
    private StudyStore study;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private Note note;                       // nota del contesto (con le pagine), null se nessuna
    private StudyStore.Chat chat;
    private NoteContext.Pages ctxPages;      // pagine già trasformate in immagini per questa chat
    private String ctxKey = "";
    private final AtomicBoolean cancel = new AtomicBoolean();
    private boolean busy;

    private LinearLayout messages;
    private ScrollView scroll;
    private EditText input;
    private IconButton sendBtn;
    private TextView ctxChip, titleView;
    private LinearLayout sidePanel;
    private boolean wide;
    private boolean showDecks;
    private TextView streamingView;

    private final SimpleDateFormat dateFmt = new SimpleDateFormat("d MMM, HH:mm", Locale.ITALY);

    @Override protected void onCreate(Bundle b) {
        Ui.init(this);
        super.onCreate(b);
        OnDevice.refresh(this);
        OnDevice.warmup(this);
        store = new NoteStore(this);
        study = new StudyStore(this);
        wide = getResources().getConfiguration().screenWidthDp >= 840;
        showDecks = getIntent().getBooleanExtra("decks", false);

        String chatId = getIntent().getStringExtra("chatId");
        StudyStore.Chat c = chatId != null ? study.loadChat(chatId) : null;
        if (c == null) {
            c = study.newChat();
            String noteId = getIntent().getStringExtra("noteId");
            if (noteId != null) {
                c.noteId = noteId;
                c.scope = "page";
                c.pageFrom = c.pageTo = Math.max(0, getIntent().getIntExtra("page", 0));
            }
        }
        chat = c;
        setContentView(buildUi());
        Ui.styleWindow(this);
        loadNoteFor(chat, null);
        renderMessages();
        refreshSide();
    }

    @Override protected void onResume() {
        super.onResume();
        if (messages != null) { renderMessages(); refreshSide(); }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        cancel.set(true);
        // chiuso mentre rispondeva: si tiene quello che era arrivato e la chat resta in ordine
        if (busy && chat != null) {
            for (StudyStore.Message m : chat.messages)
                if ("model".equals(m.role) && m.text.isEmpty() && m.data == null && !m.error) {
                    m.text = lastStream.isEmpty() ? "(interrotto)" : lastStream + "\n\n(interrotto)";
                    if (lastStream.isEmpty()) m.error = true;
                }
            try { study.save(chat); } catch (Throwable ignored) { }
        }
        // niente interruzione brusca del thread: la richiesta si ferma da sola col flag cancel
        io.shutdown();
    }

    private volatile String lastStream = "";

    private int dp(float v) { return Ui.dp(this, v); }

    // ================================================================ interfaccia

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return WindowInsets.CONSUMED;
        });

        // barra superiore
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(4), dp(8), dp(4));
        bar.setMinimumHeight(dp(56));
        bar.setBackgroundColor(Ui.BAR);
        IconButton back = new IconButton(this, "back");
        back.setContentDescription("Indietro");
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        titleView = Ui.text(this, "", 16, Ui.INK);
        titleView.setTypeface(Ui.MEDIUM);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
        tl.leftMargin = dp(8);
        bar.addView(titleView, tl);
        ctxChip = Ui.text(this, "", 14, Ui.INK);
        ctxChip.setSingleLine(true);
        ctxChip.setEllipsize(TextUtils.TruncateAt.END);
        ctxChip.setMaxWidth(dp(wide ? 360 : 180));
        ctxChip.setGravity(Gravity.CENTER_VERTICAL);
        ctxChip.setPadding(dp(12), 0, dp(12), 0);
        ctxChip.setCompoundDrawablePadding(dp(8));
        ctxChip.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(18)));
        ctxChip.setOnClickListener(this::pickContext);
        bar.addView(ctxChip, new LinearLayout.LayoutParams(-2, dp(36)));
        if (!wide) {
            IconButton hist = new IconButton(this, "list");
            hist.setContentDescription("Storico e flashcard");
            hist.setOnClickListener(v -> showSideDialog());
            LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(44), dp(44));
            hl.leftMargin = dp(4);
            bar.addView(hist, hl);
        }
        IconButton nw = new IconButton(this, "plus");
        nw.setContentDescription("Nuova chat");
        nw.setOnClickListener(v -> newChat());
        bar.addView(nw, new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(bar);
        root.addView(hairline(-1, 1));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        if (wide) {
            sidePanel = new LinearLayout(this);
            sidePanel.setOrientation(LinearLayout.VERTICAL);
            sidePanel.setBackgroundColor(Ui.BAR);
            body.addView(sidePanel, new LinearLayout.LayoutParams(dp(300), -1));
            body.addView(hairline(1, -1));
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        body.addView(col, new LinearLayout.LayoutParams(0, -1, 1f));

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        FrameLayout center = new FrameLayout(this);
        messages = new LinearLayout(this) {
            @Override protected void onMeasure(int w, int h) {
                int max = dp(800);
                if (MeasureSpec.getSize(w) > max) w = MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY);
                super.onMeasure(w, h);
            }
        };
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(dp(20), dp(16), dp(20), dp(16));
        // colonna di lettura comoda anche sui tablet grandi
        center.addView(messages, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        scroll.addView(center, new ScrollView.LayoutParams(-1, -2));
        col.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        // strumenti
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout tools = new LinearLayout(this);
        tools.setPadding(dp(16), dp(8), dp(16), dp(4));
        for (StudyTools.Tool t : StudyTools.TEXT_TOOLS) {
            if (t.id.equals("exam") || t.id.equals("check")) continue; // dopo flashcard e quiz
            tools.addView(toolChip(t.icon, t.label, () -> runTextTool(t)));
            if (t.id.equals("outline")) {
                tools.addView(toolChip("grid", "Mappa concettuale", this::runMap));
                tools.addView(toolChip("copy", "Flashcard", this::askFlashcards));
                tools.addView(toolChip("checklist", "Quiz", this::askQuiz));
            }
        }
        for (StudyTools.Tool t : StudyTools.TEXT_TOOLS)
            if (t.id.equals("exam") || t.id.equals("check")) tools.addView(toolChip(t.icon, t.label, () -> runTextTool(t)));
        hs.addView(tools);
        col.addView(hs);

        // campo di scrittura
        LinearLayout inRow = new LinearLayout(this);
        inRow.setOrientation(LinearLayout.HORIZONTAL);
        inRow.setGravity(Gravity.BOTTOM);
        inRow.setPadding(dp(16), dp(4), dp(12), dp(12));
        input = new EditText(this);
        input.setHint("Chiedi qualcosa sui tuoi appunti…");
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        input.setTextColor(Ui.INK);
        input.setHintTextColor(Ui.FAINT);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMaxLines(6);
        input.setPadding(dp(16), dp(12), dp(16), dp(12));
        input.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(22)));
        inRow.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        sendBtn = new IconButton(this, "arrow_right");
        sendBtn.setContentDescription("Invia");
        sendBtn.setOnClickListener(v -> {
            if (busy) { cancel.set(true); return; }
            String s = input.getText().toString().trim();
            if (s.isEmpty()) return;
            input.setText("");
            sendChat(s, null, null);
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(dp(44), dp(44));
        sl.leftMargin = dp(8);
        inRow.addView(sendBtn, sl);
        col.addView(inRow);
        updateHeader();
        return root;
    }

    private View hairline(int w, int h) {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(w == 1 ? Math.max(1, dp(1)) : w, h == 1 ? Math.max(1, dp(1)) : h));
        return v;
    }

    private TextView toolChip(String icon, String label, Runnable r) {
        TextView t = Ui.text(this, label, 14, Ui.INK);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(12), 0, dp(16), 0);
        t.setCompoundDrawablePadding(dp(8));
        android.graphics.drawable.Drawable d = Sheet.icon(icon, Ui.MUTED);
        d.setBounds(0, 0, dp(16), dp(16));
        t.setCompoundDrawablesRelative(d, null, null, null);
        t.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(18)));
        t.setForeground(Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(18))));
        t.setOnClickListener(v -> { if (!busy) r.run(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private void updateHeader() {
        titleView.setText(chat.messages.isEmpty() ? "Assistente di studio" : chat.title);
        String label;
        if (!chat.hasNote()) label = "Nessuna nota";
        else {
            String nt = note != null ? note.title : chat.noteTitle.isEmpty() ? "Nota" : chat.noteTitle;
            if ("note".equals(chat.scope)) label = "Tutta la nota · " + nt;
            else if (chat.pageFrom == chat.pageTo) label = "Pagina " + (chat.pageFrom + 1) + " · " + nt;
            else label = "Pagine " + (chat.pageFrom + 1) + "–" + (chat.pageTo + 1) + " · " + nt;
        }
        ctxChip.setText(label);
        android.graphics.drawable.Drawable d = Sheet.icon(chat.hasNote() ? "pages" : "text", Ui.MUTED);
        d.setBounds(0, 0, dp(16), dp(16));
        ctxChip.setCompoundDrawablesRelative(d, null, null, null);
        sendBtn.setIcon(busy ? "stop" : "arrow_right");
        sendBtn.setContentDescription(busy ? "Ferma" : "Invia");
    }

    // ================================================================ messaggi

    private void renderMessages() {
        messages.removeAllViews();
        streamingView = null;
        if (chat.messages.isEmpty()) { messages.addView(emptyState()); updateHeader(); return; }
        for (int i = 0; i < chat.messages.size(); i++) messages.addView(messageView(i));
        updateHeader();
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private View emptyState() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setPadding(0, dp(48), 0, dp(24));
        View ic = new View(this);
        ic.setBackground(Sheet.icon("pages", Ui.MUTED));
        l.addView(ic, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView t = Ui.text(this, "Cosa vuoi studiare?", 20, Ui.INK);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(0, dp(16), 0, dp(8));
        l.addView(t);
        String sub = chat.hasNote()
                ? "Usa gli strumenti qui sotto o fai una domanda: l'assistente legge le pagine scelte, anche la scrittura a mano"
                : "Fai una domanda, oppure scegli una nota in alto per lavorare sui tuoi appunti";
        TextView s = Ui.text(this, sub, 14, Ui.MUTED);
        s.setGravity(Gravity.CENTER);
        s.setMaxWidth(dp(440));
        l.addView(s);
        if (!OnDevice.usable(this)) {
            TextView k = Ui.text(this, "Configura l'assistente", 14, Ui.ACCENT);
            k.setTypeface(Ui.MEDIUM);
            k.setPadding(dp(16), dp(20), dp(16), dp(8));
            k.setOnClickListener(v -> OnDevice.askSetup(this, this::recreate));
            l.addView(k);
        }
        return l;
    }

    private View messageView(int index) {
        StudyStore.Message m = chat.messages.get(index);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-1, -2);
        wl.bottomMargin = dp(16);
        wrap.setLayoutParams(wl);
        if ("user".equals(m.role)) {
            wrap.setGravity(Gravity.END);
            TextView t = Ui.text(this, m.text, 16, Ui.INK);
            t.setTextIsSelectable(true);
            t.setPadding(dp(16), dp(12), dp(16), dp(12));
            t.setBackground(Ui.round(Ui.ACCENT_SOFT, dp(16)));
            t.setMaxWidth(dp(560));
            wrap.addView(t, new LinearLayout.LayoutParams(-2, -2));
            return wrap;
        }
        if (m.error) {
            TextView t = Ui.text(this, m.text, 14, Ui.DANGER);
            wrap.addView(t);
            if (index == chat.messages.size() - 1) {
                LinearLayout acts = actionRow();
                acts.addView(action("redo", "Riprova", () -> retryLast()));
                wrap.addView(acts);
            }
            return wrap;
        }
        switch (m.kind) {
            case StudyStore.KIND_FLASHCARDS: wrap.addView(deckCard(m)); return wrap;
            case StudyStore.KIND_QUIZ: wrap.addView(quizCard(index, m)); return wrap;
        }
        TextView t = Ui.text(this, "", 16, Ui.INK);
        t.setLineSpacing(0, 1.25f);
        t.setTextIsSelectable(true);
        if (m.text.isEmpty()) { t.setText("Sto pensando…"); t.setTextColor(Ui.MUTED); streamingView = t; }
        else t.setText(Markdown.render(m.text, Ui.INK, Ui.MUTED, Ui.dark ? 0x22FFFFFF : 0x11000000, getResources().getDisplayMetrics().density));
        wrap.addView(t);
        if (!m.text.isEmpty() && !(busy && index == chat.messages.size() - 1)) {
            LinearLayout acts = actionRow();
            acts.addView(action("copy", "Copia", () -> copy(m.text)));
            acts.addView(action("pages", "Salva come nota", () -> saveAsNote(m.text)));
            acts.addView(action("pdf", "PDF", () -> sharePdf(m.text)));
            if (StudyStore.KIND_MAP.equals(m.kind) && m.data != null)
                acts.addView(action("grid", "Crea lavagna con la mappa", () -> mapToBoard(m.data)));
            wrap.addView(acts);
        }
        return wrap;
    }

    private LinearLayout actionRow() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setPadding(0, dp(8), 0, 0);
        return l;
    }

    private TextView action(String icon, String label, Runnable r) {
        TextView t = Ui.text(this, label, 12, Ui.MUTED);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(8), 0, dp(12), 0);
        t.setCompoundDrawablePadding(dp(4));
        android.graphics.drawable.Drawable d = Sheet.icon(icon, Ui.MUTED);
        d.setBounds(0, 0, dp(16), dp(16));
        t.setCompoundDrawablesRelative(d, null, null, null);
        t.setBackground(Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(8))));
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(32));
        lp.rightMargin = dp(4);
        t.setLayoutParams(lp);
        return t;
    }

    /** Scheda di un mazzo di flashcard nella chat. */
    private View deckCard(StudyStore.Message m) {
        StudyStore.Deck d = m.data == null ? null : study.loadDeck(m.data);
        LinearLayout c = card();
        if (d == null) { c.addView(Ui.text(this, "Mazzo eliminato", 14, Ui.MUTED)); return c; }
        c.addView(cardTitle("copy", d.title));
        c.addView(Ui.text(this, d.cards.size() + " flashcard · " + d.dueCount() + " da ripassare · " + d.learned() + " imparate", 14, Ui.MUTED));
        LinearLayout acts = actionRow();
        acts.addView(primary("Ripassa", () -> openDeck(d.id)));
        acts.addView(action("pages", "Crea nota", () -> deckToNote(d.id)));
        c.addView(acts);
        return c;
    }

    /** Scheda di un quiz nella chat, con il risultato se già fatto. */
    private View quizCard(int index, StudyStore.Message m) {
        LinearLayout c = card();
        JSONObject q;
        try { q = new JSONObject(m.data); } catch (Exception e) { c.addView(Ui.text(this, "Quiz non leggibile", 14, Ui.MUTED)); return c; }
        JSONArray qs = q.optJSONArray("questions");
        int n = qs == null ? 0 : qs.length();
        c.addView(cardTitle("checklist", q.optString("title", "Quiz")));
        String info = n + " domande";
        if (q.has("score")) info += " · ultimo risultato " + q.optInt("score") + "/" + n;
        c.addView(Ui.text(this, info, 14, Ui.MUTED));
        LinearLayout acts = actionRow();
        acts.addView(primary(q.has("score") ? "Rifai il quiz" : "Inizia il quiz", () ->
                startActivity(new Intent(this, QuizActivity.class).putExtra("chatId", chat.id).putExtra("index", index))));
        c.addView(acts);
        return c;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        c.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(12)));
        c.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    private TextView cardTitle(String icon, String s) {
        TextView t = Ui.text(this, s, 16, Ui.INK);
        t.setTypeface(Ui.MEDIUM);
        t.setCompoundDrawablePadding(dp(8));
        android.graphics.drawable.Drawable d = Sheet.icon(icon, Ui.MUTED);
        d.setBounds(0, 0, dp(20), dp(20));
        t.setCompoundDrawablesRelative(d, null, null, null);
        t.setPadding(0, 0, 0, dp(4));
        return t;
    }

    private TextView primary(String label, Runnable r) {
        TextView t = Ui.text(this, label, 14, Ui.ON_ACCENT);
        t.setTypeface(Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), 0, dp(16), 0);
        t.setBackground(Ui.round(Ui.ACCENT, dp(10)));
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    // ================================================================ invio

    /** Controlla chiave e avviso privacy, poi esegue. */
    private void ready(Runnable r) {
        if (!OnDevice.usable(this)) { OnDevice.askSetup(this, () -> { if (OnDevice.usable(this)) ready(r); }); return; }
        if (chat.hasNote() && OnDevice.mayUseCloud(this) && !Gemini.privacyAccepted(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("Cosa viene inviato a Google")
                    .setMessage("Per rispondere, Tratto invia all'API Gemini di Google le pagine scelte della nota (come immagini) e i tuoi messaggi.\n\n"
                            + "Con il livello gratuito Google può usare questi dati per migliorare i suoi servizi: evita di inviare informazioni personali o riservate.")
                    .setPositiveButton("Ho capito", (d, w) -> { Gemini.setPrivacyAccepted(this); r.run(); })
                    .setNegativeButton("Annulla", null)
                    .show();
            return;
        }
        r.run();
    }

    /** Messaggio di chat (o strumento a testo). prompt = testo davvero inviato, null = uguale a visible. */
    private void sendChat(String visible, String prompt, String toolTitle) {
        final boolean wantsDoc = prompt == null && StudyTools.asksForDocument(visible);
        // senza nota si cerca su internet: con un argomento scelto si cerca quello, altrimenti la domanda
        final String webQuery = chat.hasNote() ? null : (prompt != null && topic != null ? topic : visible);
        ready(() -> {
            StudyStore.Message u = new StudyStore.Message();
            u.role = "user";
            u.text = visible;
            u.prompt = wantsDoc ? visible + StudyTools.DOCUMENT : prompt;
            if (chat.messages.isEmpty()) chat.title = toolTitle != null ? toolTitle : shorten(visible, 48);
            chat.messages.add(u);
            StudyStore.Message a = new StudyStore.Message();
            a.role = "model";
            chat.messages.add(a);
            study.save(chat);
            setBusy(true);
            renderMessages();
            cancel.set(false);
            lastStream = "";
            io.execute(() -> {
                try {
                    NoteContext.Pages pages = contextPages();
                    Gemini.Request req = new Gemini.Request();
                    req.system = pages == null ? StudyTools.SYSTEM + "\n\n" + StudyTools.FREE : StudyTools.SYSTEM;
                    boolean first = true;
                    for (StudyStore.Message m : chat.messages) {
                        if (m == a || m.error) continue;
                        if ("model".equals(m.role) && m.text.isEmpty()) continue;
                        if (req.turns.isEmpty() && !"user".equals(m.role)) continue;
                        Gemini.Turn t = new Gemini.Turn(m.role);
                        if (first && "user".equals(m.role) && pages != null) NoteContext.addTo(t, note, pages);
                        if ("user".equals(m.role)) first = false;
                        t.text("user".equals(m.role) ? m.sent() : m.text);
                        req.turns.add(t);
                    }
                    java.util.ArrayList<String> asked = new java.util.ArrayList<>();
                    for (StudyStore.Message m : chat.messages) if ("user".equals(m.role) && !m.error) asked.add(m.sent());
                    req.effort = StudyTools.effortFor(asked, pages == null ? 0 : pages.jpegBase64.size());
                    WebSources.Result web = null;
                    if (pages == null && webQuery != null && !req.turns.isEmpty()) {
                        main.post(() -> showStreaming("Cerco su internet…"));
                        web = WebSources.search(this, webQuery);
                        // domanda di seguito («e suo figlio?»): si riprova con il tema della chat
                        if (web == null && chat.title != null && !chat.title.equals(webQuery))
                            web = WebSources.search(this, chat.title + " " + webQuery);
                        if (web != null) req.turns.get(req.turns.size() - 1).text(web.forPrompt());
                    }
                    final WebSources.Result found = web;
                    final long[] last = {0};
                    String full = Gemini.stream(this, req, cancel, soFar -> {
                        long now = System.currentTimeMillis();
                        if (now - last[0] < 80) return;
                        last[0] = now;
                        lastStream = soFar;
                        main.post(() -> showStreaming(soFar));
                    });
                    String withSources = found != null && !full.isEmpty() && !cancel.get() ? full + found.footer() : full;
                    main.post(() -> {
                        a.text = withSources.isEmpty() ? (cancel.get() ? "(interrotto)" : "Nessuna risposta") : withSources;
                        finish(a);
                        // «fammi una nota su…»: la dispensa diventa subito una nota in PDF
                        if (wantsDoc && !full.isEmpty() && !cancel.get()) saveAsNote(withSources);
                    });
                } catch (Throwable e) {
                    main.post(() -> fail(a, e));
                }
            });
        });
    }

    private void showStreaming(String text) {
        if (streamingView == null) return;
        streamingView.setTextColor(Ui.INK);
        streamingView.setText(Markdown.render(text, Ui.INK, Ui.MUTED, Ui.dark ? 0x22FFFFFF : 0x11000000, getResources().getDisplayMetrics().density));
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void finish(StudyStore.Message a) {
        if (isDestroyed()) return;
        study.save(chat);
        setBusy(false);
        renderMessages();
        refreshSide();
    }

    private void fail(StudyStore.Message a, Throwable e) {
        if (isDestroyed()) return;
        a.error = true;
        a.text = "Errore: " + Net.explain(e);
        finish(a);
    }

    private void retryLast() {
        if (busy || chat.messages.size() < 2) return;
        StudyStore.Message err = chat.messages.remove(chat.messages.size() - 1);
        StudyStore.Message u = chat.messages.remove(chat.messages.size() - 1);
        if (!"user".equals(u.role)) { chat.messages.add(u); chat.messages.add(err); return; }
        String tool = u.prompt;
        if (StudyStore.KIND_FLASHCARDS.equals(u.kind)) askFlashcards();
        else if (StudyStore.KIND_QUIZ.equals(u.kind)) askQuiz();
        else if (StudyStore.KIND_MAP.equals(u.kind)) runMap();
        else sendChat(u.text, tool, null);
    }

    private void setBusy(boolean b) {
        busy = b;
        updateHeader();
    }

    /** Pagine della nota pronte per l'invio (rifatte solo se cambia l'intervallo). Su thread di lavoro. */
    private NoteContext.Pages contextPages() throws Exception {
        if (!chat.hasNote()) return null;
        if (note == null || !note.id.equals(chat.noteId)) note = store.load(chat.noteId);
        int from = "note".equals(chat.scope) ? 0 : chat.pageFrom;
        int to = "note".equals(chat.scope) ? note.pages.size() - 1 : chat.pageTo;
        String key = note.id + ":" + from + ":" + to + ":" + note.modified;
        if (ctxPages == null || !key.equals(ctxKey)) {
            ctxPages = NoteContext.render(note, from, to);
            ctxKey = key;
            if (ctxPages.truncated) main.post(() -> Ui.toast(this, "Nota lunga: invio le prime " + NoteContext.MAX_PAGES + " pagine"));
        }
        return ctxPages;
    }

    private boolean needNote() {
        if (chat.hasNote()) return true;
        Ui.toast(this, "Scegli prima la nota su cui lavorare");
        pickContext(ctxChip);
        return false;
    }

    /** Argomento scelto per lavorare senza nota (strumenti su un tema invece che sugli appunti). */
    private String topic;

    /** Senza nota: chiede l'argomento, poi esegue. Con la nota esegue subito. */
    private void withSubject(String what, Runnable r) {
        if (chat.hasNote()) { topic = null; r.run(); return; }
        android.widget.EditText e = new android.widget.EditText(this);
        e.setSingleLine(false);
        e.setMaxLines(4);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setHint("Es.: la Rivoluzione francese, le equazioni di secondo grado…");
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(e, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle(what + ": su quale argomento?")
                .setMessage("Non hai scelto una nota: scrivi l'argomento e l'IA lavora con le sue conoscenze.")
                .setView(box)
                .setPositiveButton("Vai", (d, w) -> {
                    String s = e.getText().toString().trim();
                    if (s.isEmpty()) { Ui.toast(this, "Scrivi un argomento"); return; }
                    topic = s;
                    r.run();
                })
                .setNeutralButton("Scegli una nota", (d, w) -> pickNote())
                .setNegativeButton("Annulla", null).show();
    }

    /** Il prompt dello strumento, adattato quando si lavora su un argomento invece che sugli appunti. */
    private String forTopic(String prompt) {
        if (chat.hasNote() || topic == null) return prompt;
        return "Non ci sono appunti allegati: lavora sull'argomento «" + topic + "» usando le tue conoscenze, "
                + "al livello adatto a uno studente, senza inventare: se non sei sicuro di qualcosa dillo. "
                + "Dove le istruzioni parlano di «nota», «appunti» o «materiale», intendi questo argomento.\n\n" + prompt;
    }

    private String subjectTitle() { return chat.hasNote() ? noteTitle() : topic; }

    private void runTextTool(StudyTools.Tool t) {
        if (t.id.equals("check") && !needNote()) return;   // correggere gli appunti richiede gli appunti
        withSubject(t.label, () -> sendChat(t.label + (chat.hasNote() ? "" : ": " + topic), forTopic(t.prompt),
                t.label + " · " + subjectTitle()));
    }

    private String noteTitle() { return note != null ? note.title : chat.noteTitle; }

    // ---------------- strumenti con risposta strutturata

    private interface JsonDone { void accept(JSONObject o, StudyStore.Message a) throws Exception; }

    private void runStructured(String visible, String kind, Gemini.Request req, String prompt0, JsonDone done) {
        String prompt = forTopic(prompt0);
        if (!chat.hasNote() && topic != null) visible = visible + ": " + topic;
        final String vis = visible;
        ready(() -> {
            String visible2 = vis;
            StudyStore.Message u = new StudyStore.Message();
            u.role = "user";
            u.text = visible2;
            u.kind = kind;
            u.prompt = prompt;
            if (chat.messages.isEmpty()) chat.title = chat.hasNote() ? visible2 + " · " + noteTitle() : visible2;
            chat.messages.add(u);
            StudyStore.Message a = new StudyStore.Message();
            a.role = "model";
            a.kind = kind;
            chat.messages.add(a);
            study.save(chat);
            setBusy(true);
            renderMessages();
            io.execute(() -> {
                try {
                    NoteContext.Pages pages = contextPages();
                    Gemini.Turn t = new Gemini.Turn("user");
                    if (pages != null) NoteContext.addTo(t, note, pages);
                    if (pages == null && topic != null) {
                        WebSources.Result web = WebSources.search(this, topic);
                        if (web != null) t.text(web.forPrompt());
                    }
                    JSONObject o;
                    if (StudyStore.KIND_MAP.equals(kind) && OnDevice.deviceFirst(this, pages == null ? 0 : pages.jpegBase64.size())) {
                        // sul tablet la mappa si chiede come elenco rientrato (il JSON lungo i modelli piccoli lo sbagliano)
                        Gemini.Request lr = new Gemini.Request();
                        lr.system = req.system;
                        lr.effort = req.effort;
                        t.text(forTopic(StudyTools.MAP_OUTLINE_PROMPT));
                        lr.turns.add(t);
                        o = StudyTools.outlineToMap(Gemini.generate(this, lr));
                        if (o.getJSONArray("branches").length() == 0) throw new java.io.IOException("L'IA non ha restituito una mappa, riprova");
                    } else {
                        t.text(prompt);
                        req.turns.add(t);
                        o = Gemini.generateJson(this, req);
                    }
                    main.post(() -> {
                        try { done.accept(o, a); finish(a); }
                        catch (Exception e) { fail(a, e); }
                    });
                } catch (Throwable e) {
                    main.post(() -> fail(a, e));
                }
            });
        });
    }

    private void askFlashcards() {
        withSubject("Flashcard", this::askFlashcards2);
    }

    private void askFlashcards2() {
        String[] counts = {"10 flashcard", "20 flashcard", "30 flashcard"};
        int[] n = {10, 20, 30};
        new AlertDialog.Builder(this).setTitle("Quante flashcard?")
                .setItems(counts, (d, w) -> runStructured("Flashcard (" + n[w] + ")", StudyStore.KIND_FLASHCARDS,
                        StudyTools.flashcardRequest(n[w]), StudyTools.flashcardPrompt(n[w]), (o, a) -> {
                            StudyStore.Deck deck = StudyTools.parseDeck(study, o);
                            if (deck.cards.isEmpty()) throw new Exception("Nessuna flashcard ricevuta, riprova");
                            deck.noteId = chat.noteId;
                            deck.chatId = chat.id;
                            study.save(deck);
                            a.data = deck.id;
                            a.text = "Mazzo «" + deck.title + "»: " + deck.cards.size() + " flashcard";
                        }))
                .show();
    }

    private void askQuiz() {
        withSubject("Quiz", this::askQuiz2);
    }

    private void askQuiz2() {
        String[] counts = {"5 domande", "10 domande", "15 domande"};
        int[] n = {5, 10, 15};
        new AlertDialog.Builder(this).setTitle("Quante domande?")
                .setItems(counts, (d, w) -> runStructured("Quiz (" + n[w] + " domande)", StudyStore.KIND_QUIZ,
                        StudyTools.quizRequest(), StudyTools.quizPrompt(n[w]), (o, a) -> {
                            JSONArray qs = o.optJSONArray("questions");
                            if (qs == null || qs.length() == 0) throw new Exception("Nessuna domanda ricevuta, riprova");
                            a.data = o.toString();
                            a.text = "Quiz «" + o.optString("title", "Quiz") + "»: " + qs.length() + " domande";
                        }))
                .show();
    }

    private void runMap() {
        withSubject("Mappa concettuale", this::runMap2);
    }

    private void runMap2() {
        runStructured("Mappa concettuale", StudyStore.KIND_MAP, StudyTools.mapRequest(), StudyTools.MAP_PROMPT, (o, a) -> {
            a.data = o.toString();
            a.text = StudyTools.mapToMarkdown(o);
        });
    }

    // ================================================================ contesto

    private void loadNoteFor(StudyStore.Chat c, Runnable then) {
        if (c.noteId.isEmpty()) { note = null; updateHeader(); if (then != null) then.run(); return; }
        io.execute(() -> {
            Note n = null;
            try { n = store.load(c.noteId); } catch (Exception ignored) { }
            final Note fn = n;
            main.post(() -> {
                if (isDestroyed()) return;
                note = fn;
                if (fn == null) { c.scope = "none"; }
                else {
                    c.noteTitle = fn.title;
                    c.pageFrom = Math.min(c.pageFrom, fn.pages.size() - 1);
                    c.pageTo = Math.max(c.pageFrom, Math.min(c.pageTo, fn.pages.size() - 1));
                }
                updateHeader();
                if (then != null) then.run();
            });
        });
    }

    private void pickContext(View anchor) {
        if (busy) return;
        Sheet s = new Sheet(this).width(320).heading("Su cosa lavorare");
        if (note != null && !chat.noteId.isEmpty()) {
            int pc = note.pages.size();
            boolean pageOn = chat.hasNote() && !"note".equals(chat.scope);
            s.item("pages", "Pagine scelte", pageOn ? "Ora: " + (chat.pageFrom + 1) + (chat.pageTo != chat.pageFrom ? "–" + (chat.pageTo + 1) : "") : null,
                    pageOn, false, this::pickRange);
            s.item("list", "Tutta la nota", pc + (pc == 1 ? " pagina" : " pagine"), "note".equals(chat.scope), false,
                    () -> setScope("note", 0, pc - 1));
        }
        s.item("search", "Scegli un'altra nota…", null, false, false, this::pickNote);
        s.item("text", "Nessuna nota (domande libere)", null, !chat.hasNote(), false, () -> setScope("none", 0, 0));
        s.show(anchor);
    }

    private void setScope(String scope, int from, int to) {
        chat.scope = scope;
        chat.pageFrom = from;
        chat.pageTo = to;
        ctxPages = null;
        if (!chat.messages.isEmpty()) study.save(chat);
        updateHeader();
        if (chat.messages.isEmpty()) renderMessages();
    }

    private void pickRange() {
        if (note == null) return;
        int pc = note.pages.size();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        EditText from = numberField(chat.pageFrom + 1), to = numberField(chat.pageTo + 1);
        box.addView(Ui.text(this, "Da", 16, Ui.INK));
        box.addView(from, new LinearLayout.LayoutParams(dp(72), -2));
        box.addView(Ui.text(this, "a", 16, Ui.INK));
        box.addView(to, new LinearLayout.LayoutParams(dp(72), -2));
        box.addView(Ui.text(this, "di " + pc, 16, Ui.MUTED));
        new AlertDialog.Builder(this).setTitle("Pagine da usare").setView(box)
                .setPositiveButton("Usa", (d, w) -> {
                    int f = parse(from, 1) - 1, t = parse(to, f + 1) - 1;
                    f = Math.max(0, Math.min(pc - 1, f));
                    t = Math.max(f, Math.min(pc - 1, t));
                    setScope("page", f, t);
                })
                .setNegativeButton("Annulla", null).show();
    }

    private EditText numberField(int v) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(v));
        e.setGravity(Gravity.CENTER);
        e.setSelectAllOnFocus(true);
        return e;
    }

    private static int parse(EditText e, int def) {
        try { return Integer.parseInt(e.getText().toString().trim()); } catch (Exception x) { return def; }
    }

    private void pickNote() {
        io.execute(() -> {
            ArrayList<Note> all = store.listNotes();
            ArrayList<NoteStore.Subject> subs = store.loadSubjects();
            main.post(() -> {
                if (all.isEmpty()) { Ui.toast(this, "Non ci sono note"); return; }
                showNotePicker(all, subs, "");
            });
        });
    }

    /** Scelta della nota cartella per cartella, come nella libreria: sottocartelle in cima, poi le note più recenti. */
    private void showNotePicker(ArrayList<Note> all, ArrayList<NoteStore.Subject> subs, String folder) {
        java.util.HashSet<String> known = new java.util.HashSet<>();
        for (NoteStore.Subject x : subs) known.add(x.id);
        NoteStore.Subject cur = null;
        for (NoteStore.Subject x : subs) if (x.id.equals(folder)) cur = x;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(4), dp(8), dp(8));
        AlertDialog[] dlg = new AlertDialog[1];
        if (cur != null) {
            NoteStore.Subject parent = null;
            for (NoteStore.Subject x : subs) if (x.id.equals(cur.parent)) parent = x;
            String up = parent == null ? "Tutte le cartelle" : parent.name;
            String upId = parent == null ? "" : parent.id;
            box.addView(pickerRow("chevron_left", Ui.ACCENT, up, null, () -> { dlg[0].dismiss(); showNotePicker(all, subs, upId); }));
        }
        ArrayList<NoteStore.Subject> kids = new ArrayList<>();
        for (NoteStore.Subject x : subs) {
            String par = x.parent == null || !known.contains(x.parent) ? "" : x.parent;
            if (par.equals(folder)) kids.add(x);
        }
        kids.sort((p1, p2) -> p1.order != p2.order ? Integer.compare(p1.order, p2.order) : p1.name.compareToIgnoreCase(p2.name));
        for (NoteStore.Subject k : kids) {
            int n = countNotes(all, subs, k.id);
            box.addView(pickerRow("folder", k.color != 0 ? k.color : Ui.MUTED, k.name, n == 1 ? "1 nota" : n + " note",
                    () -> { dlg[0].dismiss(); showNotePicker(all, subs, k.id); }));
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
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ITALIAN);
        for (Note n : here) {
            boolean sel = n.id.equals(chat.noteId);
            box.addView(pickerRow(n.whiteboard ? "board" : "pen", sel ? Ui.ACCENT : Ui.MUTED,
                    (n.title == null || n.title.isEmpty() ? "Senza titolo" : n.title) + (sel ? " · in uso" : ""),
                    df.format(new java.util.Date(n.modified)), () -> { dlg[0].dismiss(); useNote(n); }));
        }
        if (kids.isEmpty() && here.isEmpty()) {
            TextView e = Ui.text(this, "Questa cartella è vuota", 14, Ui.MUTED);
            e.setPadding(dp(12), dp(12), dp(12), dp(12));
            box.addView(e);
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(this).setTitle(cur == null ? "Scegli la nota" : cur.name).setView(sv)
                .setNegativeButton("Annulla", null).create();
        dlg[0].show();
    }

    private int countNotes(ArrayList<Note> all, ArrayList<NoteStore.Subject> subs, String folder) {
        int n = 0;
        for (Note x : all) if (folder.equals(x.subject)) n++;
        for (NoteStore.Subject s : subs) if (folder.equals(s.parent) && !s.id.equals(folder)) n += countNotes(all, subs, s.id);
        return n;
    }

    private View pickerRow(String icon, int iconColor, String title, String sub, Runnable r) {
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
        TextView t = Ui.text(this, title, 16, Ui.INK);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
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

    private void useNote(Note picked) {
        StudyStore.Chat target = chat;
        if (!chat.messages.isEmpty() && !picked.id.equals(chat.noteId)) {
            // un'altra nota: nuova chat, lo storico della precedente resta
            target = study.newChat();
            chat = target;
            ctxPages = null;
            renderMessages();
        }
        target.noteId = picked.id;
        target.scope = "note";
        target.pageFrom = 0;
        target.pageTo = Integer.MAX_VALUE / 2;
        ctxPages = null;
        StudyStore.Chat t2 = target;
        loadNoteFor(target, () -> { if (note != null) t2.pageTo = note.pages.size() - 1; updateHeader(); renderMessages(); });
    }

    // ================================================================ chiave API

    private void askKey(Runnable then) {
        CloudUi.askGeminiKey(this, () -> { renderMessages(); if (then != null) then.run(); });
    }

    // ================================================================ azioni sui risultati

    private void copy(String text) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        cm.setPrimaryClip(ClipData.newPlainText("Tratto", Markdown.plain(text)));
        Ui.toast(this, "Copiato");
    }

    private String resultTitle() {
        String t = chat.title == null || chat.title.isEmpty() ? "Appunti" : chat.title;
        return shorten(t, 60);
    }

    private void saveAsNote(String text) {
        io.execute(() -> {
            try {
                Note n = StudyTools.textToPdfNote(this, store, resultTitle(), text);
                main.post(() -> offerOpen(n, "Nota creata"));
            } catch (Exception e) {
                main.post(() -> Ui.toast(this, "Impossibile creare la nota: " + Net.explain(e)));
            }
        });
    }

    private void offerOpen(Note n, String msg) {
        if (isDestroyed()) return;
        new AlertDialog.Builder(this).setTitle(msg).setMessage("«" + n.title + "» è nella libreria")
                .setPositiveButton("Apri", (d, w) -> startActivity(new Intent(this, EditorActivity.class).putExtra("noteId", n.id)))
                .setNegativeButton("Chiudi", null).show();
    }

    private void sharePdf(String text) {
        io.execute(() -> {
            try {
                File out = new File(ShareProvider.shareDir(this), safeName(resultTitle()) + ".pdf");
                try (OutputStream os = new FileOutputStream(out)) {
                    StudyTools.textToPdf(resultTitle(), text, os, getResources().getDisplayMetrics().density);
                }
                main.post(() -> {
                    Intent s = new Intent(Intent.ACTION_SEND);
                    s.setType("application/pdf");
                    s.putExtra(Intent.EXTRA_STREAM, ShareProvider.uriFor(this, out));
                    s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(s, "Salva o condividi il PDF"));
                });
            } catch (Exception e) {
                main.post(() -> Ui.toast(this, "PDF non riuscito: " + Net.explain(e)));
            }
        });
    }

    private void mapToBoard(String json) {
        io.execute(() -> {
            try {
                Note n = StudyTools.mapToWhiteboard(this, store, new JSONObject(json));
                main.post(() -> offerOpen(n, "Lavagna creata"));
            } catch (Exception e) {
                main.post(() -> Ui.toast(this, "Impossibile creare la lavagna: " + Net.explain(e)));
            }
        });
    }

    private void deckToNote(String deckId) {
        io.execute(() -> {
            try {
                StudyStore.Deck d = study.loadDeck(deckId);
                if (d == null) return;
                Note n = StudyTools.deckToNote(this, store, d);
                main.post(() -> offerOpen(n, "Nota di flashcard creata"));
            } catch (Exception e) {
                main.post(() -> Ui.toast(this, "Impossibile creare la nota: " + Net.explain(e)));
            }
        });
    }

    private void openDeck(String id) {
        startActivity(new Intent(this, FlashcardActivity.class).putExtra("deckId", id));
    }

    private static String safeName(String s) { return s.replaceAll("[\\\\/:*?\"<>|]", "_").trim(); }

    private static String shorten(String s, int max) {
        s = s.replace('\n', ' ').trim();
        return s.length() <= max ? s : s.substring(0, max - 1).trim() + "…";
    }

    // ================================================================ storico e flashcard

    private void newChat() {
        if (busy) return;
        StudyStore.Chat c = study.newChat();
        c.noteId = chat.noteId;
        c.noteTitle = chat.noteTitle;
        c.scope = chat.scope;
        c.pageFrom = chat.pageFrom;
        c.pageTo = chat.pageTo;
        chat = c;
        renderMessages();
        refreshSide();
    }

    private void openChat(StudyStore.Chat c) {
        if (busy) return;
        StudyStore.Chat full = study.loadChat(c.id);
        if (full == null) return;
        chat = full;
        ctxPages = null;
        if (note == null || !note.id.equals(full.noteId)) { note = null; loadNoteFor(full, null); }
        renderMessages();
        refreshSide();
    }

    private void refreshSide() {
        if (sidePanel == null) return;
        sidePanel.removeAllViews();
        sidePanel.addView(buildSide(null), new LinearLayout.LayoutParams(-1, -1));
    }

    private void showSideDialog() {
        AlertDialog[] dlg = new AlertDialog[1];
        View v = buildSide(() -> { if (dlg[0] != null) dlg[0].dismiss(); });
        v.setLayoutParams(new ViewGroup.LayoutParams(-1, dp(520)));
        dlg[0] = new AlertDialog.Builder(this).setView(v).create();
        dlg[0].show();
    }

    /** Pannello con le due schede Chat / Flashcard. onPick chiude il pannello a comparsa (schermi stretti). */
    private View buildSide(Runnable onPick) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(12), dp(12), dp(12), dp(8));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(8), 0, dp(8), dp(12));
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            tabs.removeAllViews();
            tabs.addView(tab("Chat", !showDecks, () -> { showDecks = false; fill[0].run(); }));
            tabs.addView(tab("Flashcard", showDecks, () -> { showDecks = true; fill[0].run(); }));
            list.removeAllViews();
            if (showDecks) fillDecks(list, onPick, fill[0]);
            else fillChats(list, onPick, fill[0]);
        };
        fill[0].run();
        l.addView(tabs);
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        l.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return l;
    }

    private TextView tab(String label, boolean on, Runnable r) {
        TextView t = Ui.text(this, label, 14, on ? Ui.ACCENT : Ui.MUTED);
        t.setTypeface(on ? Ui.MEDIUM : android.graphics.Typeface.DEFAULT);
        t.setGravity(Gravity.CENTER);
        t.setBackground(on ? Ui.round(Ui.ACCENT_SOFT, dp(10)) : null);
        t.setOnClickListener(v -> r.run());
        t.setLayoutParams(new LinearLayout.LayoutParams(0, dp(36), 1f));
        return t;
    }

    private void fillChats(LinearLayout list, Runnable onPick, Runnable refill) {
        ArrayList<StudyStore.Chat> chats = study.listChats();
        if (chats.isEmpty()) { list.addView(sideEmpty("Le conversazioni compaiono qui, con tutto lo storico")); return; }
        for (StudyStore.Chat c : chats) {
            String sub = (c.noteTitle.isEmpty() ? "Domande libere" : c.noteTitle) + " · " + dateFmt.format(new Date(c.updated));
            View row = sideRow(kindIcon(c), c.title, sub, c.id.equals(chat.id));
            row.setOnClickListener(v -> { openChat(c); if (onPick != null) onPick.run(); });
            row.setOnLongClickListener(v -> {
                new Sheet(this).width(240)
                        .item("text", "Rinomina", () -> Ui.prompt(this, "Rinomina chat", c.title, "Rinomina", s -> {
                            if (s.isEmpty()) return;
                            StudyStore.Chat f = study.loadChat(c.id);
                            if (f == null) return;
                            f.title = s;
                            study.save(f);
                            if (f.id.equals(chat.id)) chat.title = s;
                            updateHeader();
                            refill.run();
                        }))
                        .danger("trash", "Elimina", () -> {
                            study.deleteChat(c.id);
                            if (c.id.equals(chat.id)) newChat();
                            refill.run();
                        })
                        .show(v);
                return true;
            });
            list.addView(row);
        }
    }

    private static String kindIcon(StudyStore.Chat c) {
        for (StudyStore.Message m : c.messages) {
            if (StudyStore.KIND_FLASHCARDS.equals(m.kind)) return "copy";
            if (StudyStore.KIND_QUIZ.equals(m.kind)) return "checklist";
            if (StudyStore.KIND_MAP.equals(m.kind)) return "grid";
        }
        return "text";
    }

    private void fillDecks(LinearLayout list, Runnable onPick, Runnable refill) {
        ArrayList<StudyStore.Deck> decks = study.listDecks();
        if (decks.isEmpty()) { list.addView(sideEmpty("Crea un mazzo con lo strumento Flashcard: lo ripassi qui con la ripetizione dilazionata")); return; }
        for (StudyStore.Deck d : decks) {
            int due = d.dueCount();
            String sub = d.cards.size() + " carte · " + (due > 0 ? due + " da ripassare" : "tutto ripassato");
            View row = sideRow("copy", d.title, sub, false);
            row.setOnClickListener(v -> { openDeck(d.id); if (onPick != null) onPick.run(); });
            row.setOnLongClickListener(v -> {
                new Sheet(this).width(240)
                        .item("pages", "Crea nota", () -> deckToNote(d.id))
                        .danger("trash", "Elimina", () -> { study.deleteDeck(d.id); refill.run(); renderMessages(); })
                        .show(v);
                return true;
            });
            list.addView(row);
        }
    }

    private View sideRow(String icon, String title, String sub, boolean on) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(12), dp(8), dp(12), dp(8));
        r.setMinimumHeight(dp(52));
        if (on) r.setBackground(Ui.round(Ui.ACCENT_SOFT, dp(10)));
        r.setForeground(Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(10))));
        View ic = new View(this);
        ic.setBackground(Sheet.icon(icon, on ? Ui.ACCENT : Ui.MUTED));
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(20), dp(20));
        il.rightMargin = dp(12);
        r.addView(ic, il);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = Ui.text(this, title, 14, on ? Ui.ACCENT : Ui.INK);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(t);
        TextView s = Ui.text(this, sub, 12, Ui.MUTED);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(s);
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        r.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    private View sideEmpty(String s) {
        TextView t = Ui.text(this, s, 14, Ui.MUTED);
        t.setPadding(dp(12), dp(16), dp(12), dp(16));
        return t;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (busy) { cancel.set(true); return; }
        super.onBackPressed();
    }
}
