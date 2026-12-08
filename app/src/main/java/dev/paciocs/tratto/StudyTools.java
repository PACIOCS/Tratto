package dev.paciocs.tratto;

import android.content.Context;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;

/** Strumenti di studio: richieste a Gemini (testi e schemi JSON) e conversione dei risultati in note e PDF. */
public final class StudyTools {
    private StudyTools() {}

    public static final String SYSTEM =
            "Sei l'assistente di studio di Tratto, un'app di appunti a mano per tablet. "
            + "Rispondi in italiano, a meno che lo studente non scriva in un'altra lingua. "
            + "Quando ti viene dato del materiale (pagine di una nota, anche scritte a mano), basati su quello: "
            + "se qualcosa non c'è dillo chiaramente, e se aggiungi conoscenze tue distinguile dal materiale. "
            + "Se la scrittura a mano non si legge, dillo invece di inventare. "
            + "Usa Markdown semplice: titoli con #, elenchi, **grassetto**. Non usare LaTeX: scrivi le formule in testo "
            + "con simboli Unicode (x², √, π, ≤, →, Δ). Sii chiaro, preciso e didattico.\n\n"
            + "Affidabilità, prima di tutto: non inventare mai fatti, definizioni, date, numeri, nomi, citazioni o fonti. "
            + "Se non sei sicuro di qualcosa dillo esplicitamente («non ne sono sicuro», «da verificare sul libro») invece di "
            + "tirare a indovinare. Nei calcoli e nelle dimostrazioni procedi per passaggi e ricontrolla il risultato prima di "
            + "darlo. Se negli appunti c'è un errore, segnalalo con garbo e spiega la versione corretta. Non dire che hai fatto "
            + "cose che non puoi fare (cercare online, aprire file, ricordare altre conversazioni). Se la domanda è ambigua "
            + "chiedi un chiarimento breve.";

    /** Strumenti che correggono o valutano: servono il modello più forte e il ragionamento al massimo. */
    private static final java.util.Set<String> HIGH_TOOLS = new java.util.HashSet<>(java.util.Arrays.asList("exam", "check", "oral"));

    private static final String[] HARD_WORDS = {
            "dimostra", "dimostrazione", "teorema", "calcola", "risolvi", "esercizi", "esercizio", "derivat", "integral",
            "equazion", "disequazion", "limite", "matrice", "probabilit", "formula", "problema", "perché", "perche",
            "confronta", "analizza", "valuta", "correggi", "spiega", "differenza", "codice", "algoritmo", "programma",
            "fisica", "chimica", "reazione", "bilancia", "traduci", "versione", "grammatica", "commenta", "tema", "saggio"};

    /**
     * Quanto è impegnativa la richiesta (per scegliere modello e ragionamento in automatico): le correzioni e
     * le interrogazioni sono sempre al massimo, le domande brevi e semplici vanno col modello veloce.
     */
    public static int effortFor(java.util.List<String> userTexts, int pages) {
        String last = userTexts.isEmpty() ? "" : userTexts.get(userTexts.size() - 1);
        for (String t : userTexts)
            for (Tool tool : TEXT_TOOLS) if (tool.prompt.equals(t) && HIGH_TOOLS.contains(tool.id)) return Gemini.HIGH;
        for (Tool tool : TEXT_TOOLS) if (tool.prompt.equals(last)) return pages > 12 ? Gemini.HIGH : Gemini.MEDIUM;
        String l = last.toLowerCase(java.util.Locale.ROOT);
        int score = 0;
        for (String w : HARD_WORDS) if (l.contains(w)) { score += 2; break; }
        if (l.matches("(?s).*[0-9]+\\s*[-+*/^=<>²√∫].*")) score += 2;
        if (last.length() > 300) score++;
        if (pages >= 4) score++;
        if (userTexts.size() > 6) score++;
        if (score >= 2) return Gemini.HIGH;
        if (score == 0 && last.length() < 60 && pages == 0) return Gemini.LOW;
        return Gemini.MEDIUM;
    }

    // ---------------------------------------------------------------- strumenti a testo

    public static final class Tool {
        public final String id, label, icon, prompt;
        Tool(String id, String label, String icon, String prompt) { this.id = id; this.label = label; this.icon = icon; this.prompt = prompt; }
    }

    public static final Tool[] TEXT_TOOLS = {
            new Tool("summary", "Riassunto", "list",
                    "Fai un riassunto completo e ben organizzato del materiale: un titolo per ogni argomento, elenchi puntati con i concetti chiave, "
                    + "definizioni e formule importanti in grassetto. Chiudi con una sezione «In breve» di 3-5 righe."),
            new Tool("explain", "Spiegamelo semplice", "text",
                    "Spiegami il materiale come a uno studente che lo vede per la prima volta: parti dall'idea generale, "
                    + "usa esempi concreti e analogie, poi entra nei dettagli. Chiudi con 3 domande veloci per verificare se ho capito."),
            new Tool("outline", "Schema e glossario", "bullets",
                    "Crea uno schema gerarchico del materiale (argomenti, sottoargomenti, punti) e poi un glossario dei termini da sapere "
                    + "con una definizione breve per ciascuno. Aggiungi formule, date e nomi importanti se ci sono."),
            new Tool("exam", "Domande d'esame", "checklist",
                    "Elenca le 8-12 domande più probabili a un esame o un'interrogazione su questo materiale, dalla più importante. "
                    + "Per ognuna scrivi una risposta modello sintetica ma completa."),
            new Tool("check", "Controlla i miei appunti", "check",
                    "Controlla i miei appunti: segnala errori, imprecisioni e parti poco chiare, indicando la pagina, e dimmi quali concetti "
                    + "importanti mancano per avere una preparazione completa sull'argomento."),
            new Tool("oral", "Interrogami", "mic",
                    "Fammi un'interrogazione orale sul materiale. Fai UNA domanda alla volta e aspetta la mia risposta. Dopo ogni risposta: "
                    + "correggila, spiega cosa mancava, dai un voto da 1 a 10 e poi fai la domanda successiva. Dopo 5 domande fai un bilancio "
                    + "con il voto finale e cosa ripassare. Inizia ora con la prima domanda."),
    };

    // ---------------------------------------------------------------- flashcard

    public static Gemini.Request flashcardRequest(int count) {
        Gemini.Request r = new Gemini.Request();
        r.system = SYSTEM;
        r.schema = Gemini.object(Gemini.obj(
                "title", Gemini.str(),
                "cards", Gemini.list(Gemini.object(Gemini.obj("front", Gemini.str(), "back", Gemini.str()), "front", "back"))),
                "title", "cards");
        r.temperature = 0.4f;
        return r;
    }

    public static String flashcardPrompt(int count) {
        return "Crea " + count + " flashcard per studiare il materiale. Fronte: una domanda precisa o un termine; retro: la risposta "
                + "corretta e breve (al massimo 2-3 frasi o una formula). Copri tutti gli argomenti importanti, senza doppioni. "
                + "Dai al mazzo un titolo breve (max 5 parole).";
    }

    public static StudyStore.Deck parseDeck(StudyStore store, JSONObject o) {
        StudyStore.Deck d = store.newDeck();
        d.title = o.optString("title", "Flashcard");
        JSONArray a = o.optJSONArray("cards");
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject c = a.optJSONObject(i);
            if (c == null) continue;
            StudyStore.Card k = new StudyStore.Card();
            k.front = c.optString("front").trim();
            k.back = c.optString("back").trim();
            if (!k.front.isEmpty()) d.cards.add(k);
        }
        return d;
    }

    // ---------------------------------------------------------------- quiz

    public static Gemini.Request quizRequest() {
        Gemini.Request r = new Gemini.Request();
        r.system = SYSTEM;
        JSONObject q = Gemini.object(Gemini.obj(
                "type", Gemini.obj("type", "STRING", "enum", Gemini.arr("multipla", "vero_falso", "aperta")),
                "question", Gemini.str(),
                "options", Gemini.list(Gemini.str()),
                "correct", Gemini.integer(),
                "answer", Gemini.str(),
                "explanation", Gemini.str()), "type", "question", "answer", "explanation");
        r.schema = Gemini.object(Gemini.obj("title", Gemini.str(), "questions", Gemini.list(q)), "title", "questions");
        r.temperature = 0.5f;
        return r;
    }

    public static String quizPrompt(int count) {
        return "Crea un quiz di verifica di " + count + " domande sul materiale. Mescola i tipi: circa metà «multipla» (4 opzioni in "
                + "options, indice della giusta da 0 in correct), qualche «vero_falso» (options = [\"Vero\", \"Falso\"], correct 0 o 1) "
                + "e 2-3 «aperta» (options vuoto, correct -1). In answer metti sempre la risposta corretta in parole, in explanation "
                + "una spiegazione breve. Difficoltà crescente. Titolo breve.";
    }

    /** Correzione di una risposta aperta: {score 0-10, correct, feedback}. */
    public static Gemini.Request gradeRequest(String question, String expected, String given) {
        Gemini.Request r = new Gemini.Request();
        r.system = SYSTEM;
        r.schema = Gemini.object(Gemini.obj("score", Gemini.integer(), "correct", Gemini.obj("type", "BOOLEAN"), "feedback", Gemini.str()),
                "score", "correct", "feedback");
        r.temperature = 0.2f;
        r.effort = Gemini.HIGH;
        r.turns.add(new Gemini.Turn("user").text("Correggi la risposta di uno studente.\nDomanda: " + question
                + "\nRisposta attesa: " + expected + "\nRisposta dello studente: " + given
                + "\nDai un punteggio da 0 a 10, correct = true se il punteggio è almeno 6, e un commento breve e incoraggiante "
                + "che spieghi cosa manca o cosa è sbagliato."));
        return r;
    }

    // ---------------------------------------------------------------- mappa concettuale

    public static Gemini.Request mapRequest() {
        Gemini.Request r = new Gemini.Request();
        r.system = SYSTEM;
        JSONObject item = Gemini.object(Gemini.obj("label", Gemini.str(), "details", Gemini.list(Gemini.str())), "label");
        JSONObject branch = Gemini.object(Gemini.obj("label", Gemini.str(), "items", Gemini.list(item)), "label", "items");
        r.schema = Gemini.object(Gemini.obj("center", Gemini.str(), "branches", Gemini.list(branch)), "center", "branches");
        r.temperature = 0.3f;
        return r;
    }

    public static final String MAP_PROMPT = "Crea una mappa concettuale del materiale: un concetto centrale (center, max 4 parole), "
            + "da 3 a 7 rami principali (branches) e per ogni ramo da 2 a 5 concetti (items) con al massimo 2 dettagli brevi ciascuno. "
            + "Etichette brevi, massimo 5 parole.";

    /** La mappa come testo Markdown (per la chat). */
    public static String mapToMarkdown(JSONObject m) {
        StringBuilder sb = new StringBuilder("# ").append(m.optString("center")).append('\n');
        JSONArray bs = m.optJSONArray("branches");
        if (bs != null) for (int i = 0; i < bs.length(); i++) {
            JSONObject b = bs.optJSONObject(i);
            if (b == null) continue;
            sb.append("\n## ").append(b.optString("label")).append('\n');
            JSONArray its = b.optJSONArray("items");
            if (its != null) for (int k = 0; k < its.length(); k++) {
                JSONObject it = its.optJSONObject(k);
                if (it == null) continue;
                sb.append("- **").append(it.optString("label")).append("**");
                JSONArray ds = it.optJSONArray("details");
                if (ds != null && ds.length() > 0) {
                    sb.append(": ");
                    for (int d = 0; d < ds.length(); d++) sb.append(d > 0 ? "; " : "").append(ds.optString(d));
                }
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    // ================================================================ esportazioni

    private static final float MARGIN = 18 * Page.MM;

    /** Nuova nota a righe con il testo (senza simboli markdown), divisa sulle pagine necessarie. */
    public static Note textToNote(Context ctx, NoteStore store, String title, String markdown) throws Exception {
        Note n = store.create(title, "");
        n.template = Templates.LINES;
        n.paper = 0xFFFFFFFF;
        n.sizeIndex = 0;
        n.pages.clear();
        float[] grid = Templates.lineGrid(Templates.LINES, Page.SIZES[0][1], false);
        float top = grid[0], step = grid[1];
        String text = Markdown.plain(markdown);
        TextItem proto = new TextItem();
        proto.size = 24;
        proto.w = Page.WIDTH - 2 * MARGIN;
        proto.lineStep = step * TextItem.linesFor(proto.size, step);
        TextPaint tp = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
        tp.setTextSize(proto.size);
        tp.setTypeface(TextItem.typeface(0));
        StaticLayout all = StaticLayout.Builder.obtain(text, 0, text.length(), tp, (int) proto.w)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
        float pageH = Page.SIZES[0][1];
        int linesPerPage = Math.max(1, (int) ((pageH - top - 14 * Page.MM) / proto.lineStep));
        int line = 0, total = all.getLineCount();
        do {
            Page p = n.newPage();
            int last = Math.min(total, line + linesPerPage);
            int s = all.getLineStart(line), e = last > 0 ? all.getLineEnd(last - 1) : 0;
            String chunk = text.substring(s, e).replaceAll("\\s+$", "");
            if (!chunk.isEmpty()) {
                TextItem t = (TextItem) proto.copy();
                t.text = chunk;
                t.x = MARGIN;
                t.y = top + step - step * 0.12f - t.firstBaseline();
                p.items.add(t);
            }
            n.pages.add(p);
            line = last;
        } while (line < total);
        n.pageCount = n.pages.size();
        store.save(n);
        return n;
    }

    /** PDF A4 con il testo formattato. */
    public static void textToPdf(String title, String markdown, OutputStream out, float density) throws Exception {
        PdfDocument doc = new PdfDocument();
        try {
            int W = 595, H = 842, M = 50;
            TextPaint tp = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
            tp.setTextSize(11);
            tp.setColor(0xFF1B1B1F);
            CharSequence body = Markdown.render("# " + title + "\n\n" + markdown, 0xFF1B1B1F, 0xFF6C6C72, 0xFFEFEFF2, 1f);
            StaticLayout l = StaticLayout.Builder.obtain(body, 0, body.length(), tp, W - 2 * M)
                    .setLineSpacing(2f, 1.15f).build();
            int line = 0, n = 1;
            while (line < l.getLineCount()) {
                PdfDocument.Page p = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, n++).create());
                int topY = l.getLineTop(line);
                int last = line;
                while (last < l.getLineCount() && l.getLineBottom(last) - topY <= H - 2 * M) last++;
                if (last == line) last = line + 1;
                android.graphics.Canvas c = p.getCanvas();
                c.save();
                c.translate(M, M - topY);
                c.clipRect(0, topY, W - 2 * M, l.getLineBottom(last - 1));
                l.draw(c);
                c.restore();
                doc.finishPage(p);
                line = last;
            }
            doc.writeTo(out);
        } finally {
            doc.close();
        }
    }

    /** Mazzo → nota con il modello Flashcard (due carte per pagina, domanda e risposta nelle loro zone). */
    public static Note deckToNote(Context ctx, NoteStore store, StudyStore.Deck d) throws Exception {
        Note n = store.create(d.title, "");
        n.template = Templates.FLASHCARD;
        n.sizeIndex = 0;
        n.pages.clear();
        Page p = null;
        java.util.List<Templates.Zone> zs = Templates.zones(Templates.FLASHCARD, Page.SIZES[0][0], Page.SIZES[0][1]);
        for (int i = 0; i < d.cards.size(); i++) {
            if (i % 2 == 0) { p = n.newPage(); n.pages.add(p); }
            StudyStore.Card c = d.cards.get(i);
            int base = (i % 2) * 2;
            p.items.add(zoneText(zs.get(base), c.front, true));
            p.items.add(zoneText(zs.get(base + 1), c.back, false));
        }
        if (n.pages.isEmpty()) n.pages.add(n.newPage());
        n.pageCount = n.pages.size();
        store.save(n);
        return n;
    }

    private static TextItem zoneText(Templates.Zone z, String s, boolean bold) {
        TextItem t = new TextItem();
        t.size = 24;
        t.style = bold ? TextItem.BOLD : 0;
        t.x = z.r.left + 2 * Page.MM;
        t.y = z.r.top + 2 * Page.MM;
        t.w = z.r.width() - 4 * Page.MM;
        t.text = s;
        return t;
    }

    /** Mappa concettuale → lavagna infinita con riquadri, collegamenti e testo. */
    public static Note mapToWhiteboard(Context ctx, NoteStore store, JSONObject m) throws Exception {
        Note n = store.createWhiteboard("Mappa · " + m.optString("center", "concetti"), "", Templates.DOTS_BIG, 0xFFFFFFFF);
        Page p = n.pages.get(0);
        float cx = p.w / 2f, cy = p.h / 2f;
        int accent = 0xFF1E63C4, ink = 0xFF1B1B1F, line = 0xFF8FA8C4;
        android.graphics.RectF center = box(p, cx, cy, m.optString("center"), 40, 360, accent, true);
        JSONArray bs = m.optJSONArray("branches");
        int nb = bs == null ? 0 : bs.length();
        int[] colors = {0xFFD9534F, 0xFF2E8B57, 0xFFE08E0B, 0xFF7B4FB8, 0xFF1F8FA6, 0xFFB8467A, 0xFF5B7083};
        for (int i = 0; i < nb; i++) {
            JSONObject b = bs.optJSONObject(i);
            if (b == null) continue;
            double ang = -Math.PI / 2 + i * 2 * Math.PI / nb;
            float bx = cx + (float) Math.cos(ang) * 900, by = cy + (float) Math.sin(ang) * 640;
            int col = colors[i % colors.length];
            p.items.add(0, connector(center.centerX(), center.centerY(), bx, by, line, 3.5f));
            android.graphics.RectF br = box(p, bx, by, b.optString("label"), 30, 300, col, true);
            JSONArray its = b.optJSONArray("items");
            int ni = its == null ? 0 : its.length();
            for (int k = 0; k < ni; k++) {
                JSONObject it = its.optJSONObject(k);
                if (it == null) continue;
                double spread = Math.min(Math.PI * 0.9, 0.5 * (ni - 1));
                double a2 = ang + (ni == 1 ? 0 : -spread / 2 + k * spread / (ni - 1));
                float ix = bx + (float) Math.cos(a2) * 560, iy = by + (float) Math.sin(a2) * 400;
                StringBuilder label = new StringBuilder(it.optString("label"));
                JSONArray ds = it.optJSONArray("details");
                if (ds != null) for (int d = 0; d < ds.length(); d++) label.append("\n").append(ds.optString(d));
                p.items.add(0, connector(br.centerX(), br.centerY(), ix, iy, line, 2.5f));
                box(p, ix, iy, label.toString(), 22, 300, ink, false);
            }
        }
        store.save(n);
        return n;
    }

    /** Riquadro arrotondato con testo centrato; restituisce il rettangolo. */
    private static android.graphics.RectF box(Page p, float cx, float cy, String text, float size, float w, int color, boolean bold) {
        TextItem t = new TextItem();
        t.text = text;
        t.size = size;
        t.w = w;
        t.color = color;
        t.style = (bold ? TextItem.BOLD : 0) | (1 << TextItem.ALIGN_SHIFT);
        float h = t.layout().getHeight();
        t.x = cx - w / 2f;
        t.y = cy - h / 2f;
        android.graphics.RectF r = new android.graphics.RectF(t.x - 24, t.y - 18, t.x + w + 24, t.y + h + 18);
        p.items.add(roundRect(r, 22, color, bold ? 3.5f : 2.5f));
        p.items.add(t);
        return r;
    }

    private static Stroke roundRect(android.graphics.RectF r, float rad, int color, float width) {
        Stroke s = new Stroke();
        s.color = color;
        s.width = width;
        s.uniform = true;
        android.graphics.Path path = new android.graphics.Path();
        path.addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW);
        android.graphics.PathMeasure pm = new android.graphics.PathMeasure(path, false);
        float len = pm.getLength();
        float[] pos = new float[2];
        for (float d = 0; d <= len; d += 6) { pm.getPosTan(d, pos, null); s.add(pos[0], pos[1], 0.5f); }
        pm.getPosTan(0, pos, null);
        s.add(pos[0], pos[1], 0.5f);
        return s;
    }

    private static Stroke connector(float x0, float y0, float x1, float y1, int color, float width) {
        Stroke s = new Stroke();
        s.color = color;
        s.width = width;
        s.uniform = true;
        int steps = Math.max(2, (int) (Math.hypot(x1 - x0, y1 - y0) / 8));
        for (int i = 0; i <= steps; i++) s.add(x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps, 0.5f);
        return s;
    }
}
