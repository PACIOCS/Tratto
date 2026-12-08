package dev.paciocs.tratto;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client minimo dell'API Gemini (REST v1beta, autenticazione con chiave API personale di Google AI Studio).
 * Tutti i metodi di rete sono bloccanti: chiamarli da un thread di lavoro.
 */
public final class Gemini {
    private Gemini() {}

    private static final String BASE = "https://generativelanguage.googleapis.com/v1beta/";
    public static final String KEY_URL = "https://aistudio.google.com/apikey";

    // ---------------------------------------------------------------- preferenze

    public static String apiKey(Context c) { return Secrets.get(c, "gemini_key"); }
    public static void setApiKey(Context c, String k) { Secrets.put(c, "gemini_key", k == null ? "" : k.trim()); }
    public static boolean configured(Context c) { return !apiKey(c).isEmpty(); }

    /** Nome completo del modello ("models/…"), "" se non ancora scelto. */
    public static String model(Context c) {
        android.content.SharedPreferences p = Settings.prefs(c);
        // dalla 0.9.3 si parte in automatico (prima veniva fissato un modello, spesso di una generazione vecchia)
        if (!p.getBoolean("gemini_auto_v2", false)) p.edit().putBoolean("gemini_auto_v2", true).remove("gemini_model").apply();
        return p.getString("gemini_model", "");
    }
    public static void setModel(Context c, String m) { Settings.prefs(c).edit().putString("gemini_model", m).apply(); }

    /** L'utente ha già letto l'avviso su cosa viene inviato a Google. */
    public static boolean privacyAccepted(Context c) { return Settings.prefs(c).getBoolean("gemini_privacy", false); }
    public static void setPrivacyAccepted(Context c) { Settings.prefs(c).edit().putBoolean("gemini_privacy", true).apply(); }

    private static Map<String, String> headers(String key) {
        HashMap<String, String> h = new HashMap<>();
        h.put("x-goog-api-key", key);
        return h;
    }

    // ---------------------------------------------------------------- modelli

    public static final class ModelInfo {
        public final String name, label;
        ModelInfo(String name, String label) { this.name = name; this.label = label; }
    }

    /** Modelli di testo che la chiave può usare (con generateContent), già ordinati: i consigliati prima. */
    public static List<ModelInfo> listModels(String key) throws IOException {
        ArrayList<ModelInfo> out = new ArrayList<>();
        String token = "";
        do {
            String url = BASE + "models?pageSize=200" + (token.isEmpty() ? "" : "&pageToken=" + Net.enc(token));
            JSONObject r = Net.json(url, "GET", headers(key), null);
            JSONArray a = r.optJSONArray("models");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject m = a.optJSONObject(i);
                if (m == null) continue;
                String name = m.optString("name");
                JSONArray methods = m.optJSONArray("supportedGenerationMethods");
                if (methods == null || !methods.toString().contains("\"generateContent\"")) continue;
                String low = name.toLowerCase(java.util.Locale.ROOT);
                if (!low.contains("gemini")) continue;
                if (low.contains("embed") || low.contains("image") || low.contains("tts") || low.contains("audio")
                        || low.contains("live") || low.contains("robotics") || low.contains("computer-use")) continue;
                out.add(new ModelInfo(name, m.optString("displayName", name.replace("models/", ""))));
            }
            token = r.optString("nextPageToken", "");
        } while (!token.isEmpty());
        out.sort((x, y) -> Double.compare(score(y.name), score(x.name)));
        return out;
    }

    private static final Pattern VER = Pattern.compile("gemini-(\\d+(?:\\.\\d+)?)");

    /**
     * Punteggio per scegliere il modello predefinito: prima i "flash" stabili (veloci e inclusi nel piano gratuito),
     * poi i più recenti. I "pro" e le anteprime spesso nel piano gratuito non hanno quota: in fondo.
     */
    private static double score(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        double s = 0;
        Matcher m = VER.matcher(n);
        if (m.find()) try { s += Double.parseDouble(m.group(1)) * 10; } catch (NumberFormatException ignored) { }
        if (n.contains("flash")) s += 100;
        if (n.contains("lite")) s -= 15;
        if (n.contains("pro")) s -= 40;
        if (n.contains("preview") || n.contains("exp")) s -= 25;
        if (n.contains("latest")) s -= 5;
        if (n.contains("gemma") || n.contains("thinking") || n.contains("learnlm")) s -= 60;
        return s;
    }

    /** Il modello non è incluso nel piano della chiave (quota zero), oppure non esiste più. */
    static boolean unavailable(Net.HttpError e) {
        String b = e.body == null ? "" : e.body.toLowerCase(java.util.Locale.ROOT);
        if (e.code == 404) return true;
        if (e.code == 429 && (b.contains("limit: 0") || b.contains("\"limit\": 0") || b.contains("quota_value\": \"0"))) return true;
        return e.code == 400 && (b.contains("not supported") || b.contains("not found") || b.contains("is not available"));
    }

    /** Vale la pena riprovare la stessa richiesta con un altro modello. */
    private static boolean tryAnother(Net.HttpError e) {
        return unavailable(e) || e.code == 429 || e.code == 503 || e.code == 500;
    }

    private static List<ModelInfo> cachedModels;
    private static String cachedFor;
    /** Modelli che con questa chiave non sono disponibili (quota zero): saltati per un giorno. */
    private static final java.util.Set<String> bad = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private static long badSince;

    /** Impegno richiesto: deciso dall'app in base alla complessità della richiesta. */
    public static final int LOW = 0, MEDIUM = 1, HIGH = 2;

    /** Modalità automatica: l'app sceglie modello e ragionamento a ogni richiesta. */
    public static boolean auto(Context c) { String m = model(c); return m.isEmpty() || m.equals("auto"); }

    static double version(String name) {
        Matcher m = VER.matcher(name.toLowerCase(java.util.Locale.ROOT));
        if (!m.find()) return 0;
        try { return Double.parseDouble(m.group(1)); } catch (NumberFormatException e) { return 0; }
    }

    private static String kind(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        if (n.contains("flash-lite") || n.contains("flash_lite")) return "lite";
        if (n.contains("flash")) return "flash";
        if (n.contains("pro")) return "pro";
        return "";
    }

    private static List<ModelInfo> models(String key) throws IOException {
        synchronized (Gemini.class) {
            if (cachedModels == null || !key.equals(cachedFor)) { cachedModels = listModels(key); cachedFor = key; }
            if (System.currentTimeMillis() - badSince > 24L * 3600 * 1000) { bad.clear(); badSince = System.currentTimeMillis(); }
            return cachedModels;
        }
    }

    /** Il migliore di quel tipo nell'ultima generazione disponibile (versione più alta; stabile prima di anteprima). */
    private static String best(List<ModelInfo> ms, String kind, double minVersion) {
        String pick = null;
        double pv = -1;
        boolean pPreview = true;
        for (ModelInfo m : ms) {
            if (!kind.equals(kind(m.name)) || bad.contains(m.name)) continue;
            String n = m.name.toLowerCase(java.util.Locale.ROOT);
            if (n.contains("gemma") || n.contains("thinking") || n.contains("learnlm") || n.contains("tts")) continue;
            double v = version(m.name);
            if (v < minVersion) continue;
            boolean preview = n.contains("preview") || n.contains("exp");
            boolean better = pick == null || v > pv || (v == pv && pPreview && !preview)
                    || (v == pv && preview == pPreview && n.length() < pick.length());
            if (better) { pick = m.name; pv = v; pPreview = preview; }
        }
        return pick;
    }

    /**
     * Modelli da provare, in ordine. In automatico: solo l'ultima generazione di Gemini, il "pro" per le richieste
     * impegnative, il "flash" per le normali e il "flash-lite" per le semplici, poi gli altri della stessa generazione.
     */
    private static List<String> candidates(Context c, String key, int effort) throws IOException {
        ArrayList<String> out = new ArrayList<>();
        List<ModelInfo> ms;
        try { ms = models(key); }
        catch (IOException e) {
            if (!auto(c)) { out.add(model(c)); return out; }
            throw e;
        }
        if (!auto(c)) out.add(model(c));
        double newest = 0;
        for (ModelInfo m : ms) if (!kind(m.name).isEmpty()) newest = Math.max(newest, version(m.name));
        // l'ultima generazione: la versione più alta e le sue sottoversioni (es. 3 e 3.1)
        double min = Math.floor(newest);
        String[] order = effort == HIGH ? new String[]{"pro", "flash", "lite"}
                : effort == LOW ? new String[]{"lite", "flash", "pro"} : new String[]{"flash", "pro", "lite"};
        for (String k : order) {
            String b = best(ms, k, min);
            if (b != null && !out.contains(b)) out.add(b);
        }
        if (out.isEmpty()) {
            // nessun modello dell'ultima generazione disponibile: il più recente che c'è
            for (String k : order) {
                String b = best(ms, k, 0);
                if (b != null && !out.contains(b)) out.add(b);
            }
        }
        if (out.isEmpty()) throw new IOException("Nessun modello Gemini disponibile per questa chiave");
        return out;
    }

    /** Nome leggibile del modello che si userebbe ora (per le impostazioni). */
    public static String describeAuto(Context c) {
        List<ModelInfo> ms = cachedModels;
        if (ms == null) return "Automatico: sceglie l'ultimo Gemini adatto alla richiesta";
        double newest = 0;
        for (ModelInfo m : ms) if (!kind(m.name).isEmpty()) newest = Math.max(newest, version(m.name));
        String v = newest == Math.floor(newest) ? String.valueOf((int) newest) : String.valueOf(newest);
        return "Automatico: Gemini " + v + " Flash o Pro in base alla richiesta";
    }

    // ---------------------------------------------------------------- richieste

    /** Un turno della conversazione: ruolo "user" o "model" e le sue parti (testo, immagini). */
    public static final class Turn {
        public final String role;
        public final JSONArray parts = new JSONArray();

        public Turn(String role) { this.role = role; }

        public Turn text(String t) {
            try { parts.put(new JSONObject().put("text", t)); } catch (Exception ignored) { }
            return this;
        }

        public Turn inline(String mime, String base64) {
            try {
                parts.put(new JSONObject().put("inline_data", new JSONObject().put("mime_type", mime).put("data", base64)));
            } catch (Exception ignored) { }
            return this;
        }

        JSONObject json() throws org.json.JSONException {
            return new JSONObject().put("role", role).put("parts", parts);
        }
    }

    public static final class Request {
        public String system;
        public final List<Turn> turns = new ArrayList<>();
        /** Se non null la risposta è JSON conforme a questo schema (sottoinsieme OpenAPI). */
        public JSONObject schema;
        public float temperature = -1;
        /** Impegno (LOW, MEDIUM, HIGH): sceglie il modello in automatico e quanto ragionare. */
        public int effort = MEDIUM;

        JSONObject body() throws org.json.JSONException { return body("", true); }

        /**
         * Corpo per quel modello. Dalla generazione 3 si regola il ragionamento ("thinkingLevel") e si lascia la
         * temperatura predefinita: abbassarla peggiora le risposte (ripetizioni, errori) di questi modelli.
         */
        JSONObject body(String model, boolean thinking) throws org.json.JSONException {
            JSONObject b = new JSONObject();
            if (system != null) b.put("systemInstruction", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", system))));
            JSONArray cs = new JSONArray();
            for (Turn t : turns) cs.put(t.json());
            b.put("contents", cs);
            JSONObject gc = new JSONObject();
            if (schema != null) {
                gc.put("responseMimeType", "application/json");
                gc.put("responseSchema", schema);
            }
            boolean g3 = version(model) >= 3;
            if (temperature >= 0 && !g3) gc.put("temperature", temperature);
            if (thinking && g3) gc.put("thinkingConfig", new JSONObject().put("thinkingLevel", effort == LOW ? "low" : "high"));
            else if (thinking && version(model) >= 2.5 && effort == HIGH) gc.put("thinkingConfig", new JSONObject().put("thinkingBudget", -1));
            if (gc.length() > 0) b.put("generationConfig", gc);
            return b;
        }
    }

    /** Testo della risposta (le parti di "ragionamento" vengono saltate). */
    private static String textOf(JSONObject r) throws IOException {
        JSONArray cands = r.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) {
            JSONObject fb = r.optJSONObject("promptFeedback");
            if (fb != null && fb.has("blockReason")) throw new IOException("Richiesta bloccata dai filtri di sicurezza di Gemini");
            return "";
        }
        JSONObject cand = cands.optJSONObject(0);
        StringBuilder sb = new StringBuilder();
        JSONObject content = cand.optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts != null) for (int i = 0; i < parts.length(); i++) {
            JSONObject p = parts.optJSONObject(i);
            if (p == null || p.optBoolean("thought", false)) continue;
            sb.append(p.optString("text", ""));
        }
        return sb.toString();
    }

    /** Risposta completa (bloccante). Se il modello non è disponibile col piano della chiave ne prova un altro. */
    public static String generate(Context c, Request req) throws IOException {
        String key = apiKey(c);
        if (key.isEmpty()) throw new IOException("Manca la chiave API di Gemini (Impostazioni › Assistente AI)");
        Net.HttpError first = null;
        for (String model : candidates(c, key, req.effort)) {
            boolean thinking = true;
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    JSONObject r = Net.json(BASE + model + ":generateContent", "POST", headers(key), req.body(model, thinking));
                    adopt(c, model, first);
                    return textOf(r);
                } catch (org.json.JSONException e) {
                    throw new IOException(e);
                } catch (Net.HttpError e) {
                    // un modello che non accetta la regolazione del ragionamento: si riprova senza
                    if (thinking && e.code == 400 && e.body != null && e.body.toLowerCase(java.util.Locale.ROOT).contains("thinking")) {
                        thinking = false;
                        continue;
                    }
                    if (!tryAnother(e)) throw e;
                    if (unavailable(e)) bad.add(model);
                    if (first == null) first = e;
                    break;
                }
            }
        }
        if (first == null) throw new IOException("Gemini non ha risposto");
        throw first;
    }

    /** Un modello di riserva ha funzionato: se quello scelto non è proprio disponibile, si passa a questo. */
    private static void adopt(Context c, String model, Net.HttpError firstError) {
        if (auto(c) || model.equals(model(c))) return;
        if (model(c).isEmpty() || (firstError != null && unavailable(firstError))) setModel(c, model);
    }

    /** Risposta JSON (con schema) già interpretata. */
    public static JSONObject generateJson(Context c, Request req) throws IOException {
        String s = generate(c, req).trim();
        if (s.startsWith("```")) s = s.replaceAll("^```(?:json)?\\s*", "").replaceAll("```\\s*$", "");
        try {
            return new JSONObject(s);
        } catch (org.json.JSONException e) {
            throw new IOException("Gemini ha risposto in un formato inatteso, riprova");
        }
    }

    public interface StreamListener { void onText(String soFar); }

    /**
     * Risposta in streaming: listener riceve il testo accumulato man mano (dal thread di lavoro).
     * Se cancel diventa vero la connessione viene chiusa e si restituisce il testo ricevuto fin lì.
     */
    public static String stream(Context c, Request req, AtomicBoolean cancel, StreamListener listener) throws IOException {
        String key = apiKey(c);
        if (key.isEmpty()) throw new IOException("Manca la chiave API di Gemini (Impostazioni › Assistente AI)");
        HttpURLConnection con = null;
        Net.HttpError first = null;
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>(candidates(c, key, req.effort));
        java.util.HashSet<String> noThinking = new java.util.HashSet<>();
        while (!queue.isEmpty()) {
            String model = queue.poll();
            byte[] body;
            try { body = req.body(model, !noThinking.contains(model)).toString().getBytes(StandardCharsets.UTF_8); }
            catch (org.json.JSONException e) { throw new IOException(e); }
            HttpURLConnection k = Net.open(BASE + model + ":streamGenerateContent?alt=sse", "POST", headers(key));
            k.setDoOutput(true);
            k.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            k.setFixedLengthStreamingMode(body.length);
            try (OutputStream os = k.getOutputStream()) { os.write(body); }
            int code = k.getResponseCode();
            if (code >= 200 && code < 300) { con = k; adopt(c, model, first); break; }
            try { Net.readText(k); } // lancia HttpError
            catch (Net.HttpError e) {
                if (e.code == 400 && e.body != null && e.body.toLowerCase(java.util.Locale.ROOT).contains("thinking") && noThinking.add(model)) {
                    queue.addFirst(model);
                    continue;
                }
                if (!tryAnother(e)) throw e;
                if (unavailable(e)) bad.add(model);
                if (first == null) first = e;
            }
        }
        if (con == null) throw first != null ? first : new IOException("Gemini non ha risposto");
        StringBuilder all = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(con.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (cancel != null && cancel.get()) break;
                if (!line.startsWith("data:")) continue;
                String js = line.substring(5).trim();
                if (js.isEmpty()) continue;
                try {
                    String t = textOf(new JSONObject(js));
                    if (!t.isEmpty()) {
                        all.append(t);
                        if (listener != null) listener.onText(all.toString());
                    }
                } catch (org.json.JSONException ignored) { }
            }
        } finally {
            con.disconnect();
        }
        return all.toString();
    }

    // ---------------------------------------------------------------- schemi JSON

    public static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Exception ignored) { }
        return o;
    }

    public static JSONArray arr(Object... v) {
        JSONArray a = new JSONArray();
        for (Object o : v) a.put(o);
        return a;
    }

    public static JSONObject str() { return obj("type", "STRING"); }
    public static JSONObject integer() { return obj("type", "INTEGER"); }
    public static JSONObject list(JSONObject items) { return obj("type", "ARRAY", "items", items); }
    public static JSONObject object(JSONObject props, String... required) {
        return obj("type", "OBJECT", "properties", props, "required", arr((Object[]) required));
    }
}
