package dev.paciocs.tratto;

import android.app.Activity;
import android.app.AlertDialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;

/**
 * Mappe fatte con l'aiuto dell'IA (Gemini): da un argomento o dagli appunti della nota, con uno stile pensato per
 * DSA e BES (blocchi brevi, parole chiave, pittogrammi, colori per livello). La risposta è una struttura ad albero
 * che l'app dispone da sola: l'IA non decide mai coordinate o colori, così la mappa è sempre ordinata.
 */
final class DiagramAI {
    private DiagramAI() {}

    /** In questa versione l'IA c'è (nella versione libera no). */
    static boolean available() { return true; }

    static final String[] KINDS = {"concept", "mind", "flow", "timeline", "cause"};
    static final String[] KIND_NAMES = {"Mappa concettuale", "Mappa mentale", "Diagramma di flusso", "Linea del tempo", "Causa ed effetto"};
    static final String[] DETAIL_NAMES = {"Essenziale", "Normale", "Dettagliata"};

    static final class Params {
        String topic = "";
        /** Nota da cui prendere il materiale (null = solo argomento). */
        String noteId;
        int pageFrom = -1, pageTo = -1;
        int kind = 0, detail = 1;
        boolean dsa = true;
        /** Istruzioni extra di uno strumento dei plugin (facoltative). */
        String extra;
    }

    interface Done { void ok(Diagram d); void fail(String msg); }

    /** Controlla la chiave e l'avviso su cosa viene inviato, poi esegue. */
    static void ready(Activity a, boolean withNote, Runnable r) {
        if (!OnDevice.usable(a)) { OnDevice.askSetup(a, () -> { if (OnDevice.usable(a)) ready(a, withNote, r); }); return; }
        if (withNote && OnDevice.mayUseCloud(a) && !Gemini.privacyAccepted(a)) {
            new AlertDialog.Builder(a)
                    .setTitle("Cosa viene inviato a Google")
                    .setMessage("Per creare la mappa, Tratto invia all'API Gemini di Google le pagine scelte della nota (come immagini) e le tue richieste.\n\n"
                            + "Con il livello gratuito Google può usare questi dati per migliorare i suoi servizi: evita di inviare informazioni personali o riservate.")
                    .setPositiveButton("Ho capito", (d, w) -> { Gemini.setPrivacyAccepted(a); r.run(); })
                    .setNegativeButton("Annulla", null)
                    .show();
            return;
        }
        r.run();
    }

    private static String kindRules(int kind) {
        switch (kind) {
            case 1: return "Mappa mentale: un'idea centrale e 4–7 rami principali, ognuno con 1–4 idee collegate.";
            case 2: return "Diagramma di flusso: i passi in ordine, dall'inizio alla fine. Usa kind = start per il primo, end per "
                    + "l'ultimo, decision per le domande sì/no (con due figli e le etichette «sì» e «no» nei links), step per le azioni, "
                    + "data per dati in ingresso o in uscita. Ogni passo ha come parent il passo precedente.";
            case 3: return "Linea del tempo: gli eventi in ordine cronologico, ognuno con la data all'inizio del testo "
                    + "(es. «1492 · Colombo arriva in America»). Ogni evento ha come parent l'evento precedente; kind = event.";
            case 4: return "Causa ed effetto: il fatto centrale come radice, poi un blocco «Cause» e un blocco «Conseguenze», "
                    + "ognuno con le sue voci (kind = cause o effect).";
            default: return "Mappa concettuale: il concetto principale come radice, 3–6 concetti collegati e per ognuno "
                    + "dettagli, definizioni o esempi. Nei links puoi aggiungere collegamenti trasversali con un verbo come etichetta "
                    + "(«causa», «è formato da», «serve a»).";
        }
    }

    private static String layoutFor(int kind) {
        switch (kind) {
            case 1: return "radial";
            case 2: return "flow";
            case 3: return "timeline";
            case 4: return "lr";
            default: return "tree";
        }
    }

    private static JSONObject schema() {
        JSONObject node = Gemini.object(Gemini.obj("id", Gemini.str(), "text", Gemini.str(), "parent", Gemini.str(), "kind", Gemini.str()),
                "id", "text", "parent");
        JSONObject link = Gemini.object(Gemini.obj("from", Gemini.str(), "to", Gemini.str(), "label", Gemini.str()), "from", "to");
        return Gemini.object(Gemini.obj("title", Gemini.str(), "nodes", Gemini.list(node), "links", Gemini.list(link)), "title", "nodes");
    }

    private static String styleRules(Params p) {
        int max = p.detail == 0 ? 12 : p.detail == 1 ? 22 : 40;
        StringBuilder s = new StringBuilder();
        s.append("Al massimo ").append(max).append(" blocchi in tutto. ");
        if (p.dsa) {
            s.append("Stile per studenti con DSA o BES: ogni blocco ha al massimo 5 parole (parole chiave, niente frasi lunghe), "
                    + "lessico semplice, niente sigle non spiegate. Metti all'inizio dei blocchi importanti un'emoji come pittogramma "
                    + "che aiuti a ricordare (📌 da ricordare, 📅 date, 👤 persone, 📍 luoghi, 💡 idee, ⚠️ attenzione, 🔑 parole chiave, "
                    + "➕ vantaggi, ➖ svantaggi), senza esagerare: non in tutti i blocchi. Gerarchia chiara: dal generale al particolare. ");
        } else {
            s.append("Ogni blocco ha al massimo 8 parole. ");
        }
        return s.toString();
    }

    /** Crea una mappa nuova (bloccante: da un thread di lavoro). */
    static Diagram generate(Activity a, Params p) throws Exception {
        Gemini.Request r = new Gemini.Request();
        r.system = StudyTools.SYSTEM;
        r.schema = schema();
        Gemini.Turn t = new Gemini.Turn("user");
        int pages = 0;
        if (p.noteId != null) {
            Note n = new NoteStore(a).load(p.noteId);
            int from = p.pageFrom < 0 ? 0 : p.pageFrom;
            int to = p.pageTo < 0 ? n.pages.size() - 1 : p.pageTo;
            NoteContext.Pages pg = NoteContext.render(n, from, to);
            NoteContext.addTo(t, n, pg);
            pages = pg.jpegBase64.size();
        }
        StringBuilder q = new StringBuilder();
        q.append("Crea una ").append(KIND_NAMES[p.kind].toLowerCase(java.util.Locale.ITALIAN));
        if (p.noteId != null) q.append(" del materiale della nota");
        if (!p.topic.trim().isEmpty()) q.append(p.noteId != null ? ", concentrandoti su: " : " su: ").append(p.topic.trim());
        q.append(".\n").append(kindRules(p.kind)).append('\n').append(styleRules(p));
        q.append("\nFormato: nodes è l'elenco dei blocchi, ognuno con un id breve (n1, n2…), il testo e il parent (id del blocco "
                + "da cui parte la freccia, stringa vuota solo per la radice). Una sola radice. links è facoltativo: collegamenti in più "
                + "tra blocchi già presenti, con un'etichetta breve. title è il titolo della mappa (max 5 parole).");
        if (p.noteId != null) q.append(" Usa solo ciò che c'è negli appunti; se qualcosa non si legge, lascialo fuori invece di inventare.");
        if (p.extra != null && !p.extra.isEmpty()) q.append("\n\nIstruzioni aggiuntive dello strumento scelto:\n").append(p.extra);
        t.text(q.toString());
        r.turns.add(t);
        java.util.ArrayList<String> asked = new java.util.ArrayList<>();
        asked.add(q.toString());
        r.effort = Math.max(Gemini.MEDIUM, StudyTools.effortFor(asked, pages));
        JSONObject o = Gemini.generateJson(a, r);
        Diagram d = fromAnswer(o, layoutFor(p.kind));
        if (d.nodes.isEmpty()) throw new java.io.IOException("L'IA non ha restituito una mappa, riprova");
        return d;
    }

    /** Risposta dell'IA → mappa (scarta id ripetuti, genitori inesistenti e cicli). */
    static Diagram fromAnswer(JSONObject o, String layout) {
        Diagram d = new Diagram();
        d.layout = layout;
        JSONArray ns = o.optJSONArray("nodes");
        HashMap<String, String> parents = new HashMap<>();
        HashMap<String, String> kinds = new HashMap<>();
        if (ns != null) for (int i = 0; i < Math.min(ns.length(), 80); i++) {
            JSONObject j = ns.optJSONObject(i);
            if (j == null) continue;
            String id = j.optString("id", "").trim();
            String text = j.optString("text", "").trim();
            if (id.isEmpty() || text.isEmpty() || d.node(id) != null) continue;
            Diagram.Node n = new Diagram.Node();
            n.id = id.length() > 20 ? id.substring(0, 20) : id;
            n.text = text.length() > 160 ? text.substring(0, 160) : text;
            d.nodes.add(n);
            parents.put(n.id, j.optString("parent", "").trim());
            kinds.put(n.id, j.optString("kind", "").trim());
        }
        for (Diagram.Node n : d.nodes) {
            String par = parents.get(n.id);
            if (par == null || par.isEmpty() || par.equals(n.id) || d.node(par) == null) continue;
            // niente cicli: si risale dal genitore e se si torna qui il collegamento si scarta
            String up = par;
            boolean loop = false;
            for (int k = 0; k < 100 && up != null && !up.isEmpty(); k++) {
                if (up.equals(n.id)) { loop = true; break; }
                up = parents.get(up);
            }
            if (!loop) d.connect(par, n.id);
        }
        JSONArray ls = o.optJSONArray("links");
        if (ls != null) for (int i = 0; i < Math.min(ls.length(), 40); i++) {
            JSONObject j = ls.optJSONObject(i);
            if (j == null) continue;
            String f = j.optString("from"), to = j.optString("to");
            if (f.equals(to) || d.node(f) == null || d.node(to) == null) continue;
            boolean existed = false;
            for (Diagram.Edge e : d.edges) if (e.from.equals(f) && e.to.equals(to)) { existed = true; e.label = trim(j.optString("label", ""), 40); }
            if (existed) continue;
            Diagram.Edge e = d.connect(f, to);
            e.label = trim(j.optString("label", ""), 40);
            e.style = "dashed";
        }
        for (Diagram.Node n : d.nodes) {
            switch (kinds.get(n.id) == null ? "" : kinds.get(n.id)) {
                case "start": case "end": n.shape = "pill"; break;
                case "decision": n.shape = "diamond"; break;
                case "data": n.shape = "parallelogram"; break;
                case "step": n.shape = "rect"; break;
                default: n.shape = "round";
            }
        }
        d.colorByLevel();
        if (layout.equals("flow") || layout.equals("timeline")) {
            // nei flussi i colori per livello sarebbero tutti diversi: un solo colore, le forme dicono il tipo
            for (Diagram.Node n : d.nodes) { n.fill = 0xFFE3EEFD; n.stroke = 0xFF3D7BD6; n.textColor = 0xFF14284B; n.bold = false; }
        }
        d.autoLayout();
        return d;
    }

    private static String trim(String s, int max) { s = s.trim(); return s.length() > max ? s.substring(0, max) : s; }

    /** Nuovi blocchi figli per il blocco scelto (bloccante). */
    static java.util.List<String> expand(Activity a, Diagram d, Diagram.Node n, boolean dsa) throws Exception {
        Gemini.Request r = new Gemini.Request();
        r.system = StudyTools.SYSTEM;
        r.schema = Gemini.object(Gemini.obj("children", Gemini.list(Gemini.str())), "children");
        StringBuilder outline = new StringBuilder();
        java.util.Map<String, Integer> lv = d.levels();
        for (Diagram.Node x : d.readingOrder()) {
            for (int i = 0; i < lv.get(x.id); i++) outline.append("  ");
            outline.append("- ").append(x.text.replace('\n', ' ')).append('\n');
        }
        String q = "Questa è una mappa:\n" + outline + "\nProponi da 3 a 5 nuovi blocchi da collegare sotto «" + n.text.replace('\n', ' ')
                + "»: sotto-concetti, dettagli o esempi che mancano, senza ripetere quelli già presenti. "
                + (dsa ? "Al massimo 5 parole per blocco, parole chiave semplici, un'emoji iniziale solo se aiuta a ricordare." : "Al massimo 8 parole per blocco.")
                + " Se non sei sicuro di un'informazione, non metterla.";
        r.turns.add(new Gemini.Turn("user").text(q));
        r.effort = Gemini.MEDIUM;
        JSONObject o = Gemini.generateJson(a, r);
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        JSONArray cs = o.optJSONArray("children");
        if (cs != null) for (int i = 0; i < Math.min(6, cs.length()); i++) {
            String s = cs.optString(i, "").trim();
            if (!s.isEmpty()) out.add(trim(s, 120));
        }
        return out;
    }
}
