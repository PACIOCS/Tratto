package dev.paciocs.tratto;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ricerca su internet per l'assistente: le voci di Wikipedia in italiano (gratis, senza chiave).
 * Il testo trovato si dà all'IA come fonte, così il modello sul tablet non deve «ricordare» i fatti
 * (dove sbaglia spesso) ma solo spiegarli. Si invia a Wikipedia solo la ricerca, nient'altro.
 */
final class WebSources {
    private WebSources() {}

    static final class Result {
        final List<String[]> sources = new ArrayList<>();   // {titolo, url}
        String text = "";
        boolean empty() { return sources.isEmpty(); }

        /** Il blocco da dare all'IA insieme alla domanda. */
        String forPrompt() {
            return "\n\n[Fonti trovate su internet per questa domanda. Basati su queste per i fatti (date, nomi, numeri): "
                    + "se non contengono la risposta dillo, non inventare. Non elencare le fonti alla fine, le aggiunge l'app.]\n" + text;
        }

        /** Le fonti in fondo alla risposta. */
        String footer() {
            StringBuilder b = new StringBuilder("\n\n---\n**Fonti:** ");
            for (int i = 0; i < sources.size(); i++)
                b.append(i > 0 ? " · " : "").append(sources.get(i)[0]).append(" (Wikipedia)");
            return b.toString();
        }
    }

    static boolean enabled(Context c) { return Settings.prefs(c).getBoolean("web_search", true); }
    static void setEnabled(Context c, boolean v) { Settings.prefs(c).edit().putBoolean("web_search", v).apply(); }

    private static final HashSet<String> STOP = new HashSet<>(Arrays.asList(
            "chi", "è", "e", "era", "erano", "sono", "fu", "cosa", "cos", "che", "come", "perché", "perche", "quando", "dove",
            "quale", "quali", "quanto", "quanti", "spiegami", "spiega", "dimmi", "parlami", "raccontami", "descrivi", "fammi",
            "fai", "crea", "creami", "prepara", "preparami", "scrivi", "scrivimi", "genera", "una", "un", "uno", "il", "lo",
            "la", "i", "gli", "le", "l", "di", "del", "della", "dello", "dei", "degli", "delle", "da", "dal", "dalla", "in",
            "nel", "nella", "su", "sul", "sulla", "sui", "per", "con", "a", "al", "alla", "ai", "mi", "me", "ti", "ci",
            "nota", "note", "appunti", "dispensa", "pdf", "scheda", "riassunto", "mappa", "semplice", "breve", "bene",
            "puoi", "potresti", "vorrei", "voglio", "sapere", "ciao", "grazie", "per favore", "favore", "the", "of"));

    /** Parole utili della domanda (senza «chi è», «spiegami», articoli…). */
    static String query(String s) {
        String t = s.toLowerCase(Locale.ITALIAN).replaceAll("[^\\p{L}\\p{N}' ]", " ").replace("'", " ");
        StringBuilder b = new StringBuilder();
        for (String w : t.split("\\s+")) if (!w.isEmpty() && !STOP.contains(w)) b.append(b.length() > 0 ? " " : "").append(w);
        String q = b.toString().trim();
        if (q.length() > 120) q = q.substring(0, 120);
        return q.isEmpty() ? s.trim() : q;
    }

    /** Cerca e legge le prime voci (bloccante, da un thread di lavoro). null se spenta, offline o niente trovato. */
    static Result search(Context c, String question) {
        if (!enabled(c) || question == null || question.trim().isEmpty() || !Net.online(c)) return null;
        try {
            Result r = new Result();
            String q = query(question);
            JSONObject s = get("https://it.wikipedia.org/w/api.php?action=query&list=search&format=json&utf8=1&srlimit=3&srsearch=" + Net.enc(q));
            JSONArray hits = s.optJSONObject("query") == null ? null : s.getJSONObject("query").optJSONArray("search");
            if (hits == null || hits.length() == 0) return null;
            StringBuilder text = new StringBuilder();
            int budget = 6000;
            for (int i = 0; i < Math.min(2, hits.length()) && budget > 400; i++) {
                String title = hits.getJSONObject(i).optString("title");
                if (title.isEmpty()) continue;
                JSONObject e = get("https://it.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&exsectionformat=plain"
                        + "&redirects=1&format=json&utf8=1&titles=" + Net.enc(title));
                JSONObject pages = e.getJSONObject("query").getJSONObject("pages");
                java.util.Iterator<String> it = pages.keys();
                if (!it.hasNext()) continue;
                JSONObject p = pages.getJSONObject(it.next());
                String ex = p.optString("extract", "").trim();
                if (ex.length() < 80) continue;
                int max = i == 0 ? Math.min(budget, 4500) : Math.min(budget, 1500);
                if (ex.length() > max) {
                    int cut = ex.lastIndexOf(". ", max);
                    ex = ex.substring(0, cut > max / 2 ? cut + 1 : max) + " […]";
                }
                budget -= ex.length();
                String t = p.optString("title", title);
                r.sources.add(new String[]{t, "https://it.wikipedia.org/wiki/" + Net.enc(t.replace(' ', '_'))});
                text.append("\nFonte ").append(r.sources.size()).append(" – ").append(t).append(" (Wikipedia):\n").append(ex).append('\n');
            }
            r.text = text.toString();
            return r.empty() ? null : r;
        } catch (Throwable e) {
            return null;   // senza rete o con Wikipedia irraggiungibile si risponde comunque
        }
    }

    private static JSONObject get(String url) throws Exception {
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", "Tratto/1.7 (app Android di appunti; ricerca per l'assistente di studio)");
        h.put("Accept", "application/json");
        java.net.HttpURLConnection con = Net.open(url, "GET", h);
        con.setReadTimeout(15_000);
        con.setConnectTimeout(10_000);
        return new JSONObject(Net.readText(con));
    }
}
