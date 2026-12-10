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
    public static void setApiKey(Context c, String k) {
        Secrets.put(c, "gemini_key", k == null ? "" : k.trim());
        resetBad(c);
    }
    public static boolean configured(Context c) { return !apiKey(c).isEmpty(); }

    /** Nome completo del modello ("models/…"), "" se non ancora scelto. */
    public static String model(Context c) {
        android.content.SharedPreferences p = Settings.prefs(c);
        // dalla 0.9.3 si parte in automatico (prima veniva fissato un modello, spesso di una generazione vecchia)
        // dalla 1.2 di nuovo in automatico: ripiega da solo sui modelli gratuiti se uno scelto non è nel piano
        if (!p.getBoolean("gemini_auto_v3", false)) p.edit().putBoolean("gemini_auto_v3", true).remove("gemini_model").apply();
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
            JSONObject r;
            try { r = Net.json(url, "GET", headers(key), null); }
            catch (Net.HttpError e) { e.gemini = true; throw e; }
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

    /** Problema della chiave o dell'account (non del modello): inutile provare altri modelli. */
    static boolean keyProblem(Net.HttpError e) {
        String b = e.lower();
        return b.contains("api_key_invalid") || b.contains("api key not valid") || b.contains("api key expired")
                || b.contains("user location is not supported") || b.contains("location is not supported")
                || (e.code == 403 && (b.contains("service_disabled") || b.contains("has not been used in project")))
                || e.code == 401;
    }

    /**
     * Il modello non è incluso nel piano della chiave (quota zero, fatturazione richiesta), oppure non esiste più.
     * Viene ricordato e saltato nelle richieste successive.
     */
    static boolean unavailable(Net.HttpError e) {
        if (keyProblem(e)) return false;
        String b = e.lower();
        if (e.code == 404) return true;
        if (e.code == 429 && (b.contains("limit: 0") || b.contains("\"limit\": 0") || b.contains("quota_value\": \"0")
                || b.contains("billing"))) return true;
        if (b.contains("billing") || b.contains("paid tier") || b.contains("upgrade your plan") || b.contains("not available on the free tier")
                || b.contains("free tier is not available")) return true;
        if ("FAILED_PRECONDITION".equals(e.status())) return true;
        if (e.code == 403 && "PERMISSION_DENIED".equals(e.status())) return true;
        return e.code == 400 && (b.contains("not supported") || b.contains("not found") || b.contains("is not available"));
    }

    /** Vale la pena riprovare la stessa richiesta con un altro modello. */
    private static boolean tryAnother(Net.HttpError e) {
        return !keyProblem(e) && (unavailable(e) || e.code == 429 || e.code == 503 || e.code == 500 || e.code == 504 || e.code == 403);
    }

    /** Fra gli errori ricevuti, quello che spiega meglio perché nessun modello ha risposto. */
    private static Net.HttpError worst(List<Net.HttpError> errs) {
        Net.HttpError pick = null;
        int pr = 99;
        for (Net.HttpError e : errs) {
            int r = rank(e);
            if (r < pr) { pr = r; pick = e; }
        }
        return pick;
    }

    private static int rank(Net.HttpError e) {
        if (keyProblem(e)) return 0;
        String b = e.lower();
        if (b.contains("billing") || "FAILED_PRECONDITION".equals(e.status()) || e.code == 403) return 1;
        if (e.code == 429 && !unavailable(e) && (b.contains("perday") || b.contains("per_day") || b.contains("per day"))) return 2;
        if (e.code == 429 && !unavailable(e)) return 3;
        if (e.code == 503 || e.code == 500) return 4;
        if (unavailable(e)) return 5;
        return 6;
    }

    private static List<ModelInfo> cachedModels;
    private static String cachedFor;
    /**
     * Modelli che con questa chiave non sono disponibili (quota zero, fatturazione): ricordati per una settimana
     * anche dopo la chiusura dell'app, così non si riprovano a ogni richiesta.
     */
    private static java.util.Map<String, Long> bad;
    private static final long BAD_MS = 7L * 24 * 3600 * 1000;

    private static String keyTag(String key) { return Integer.toHexString(key.hashCode()); }

    private static synchronized java.util.Map<String, Long> bad(Context c) {
        if (bad != null) return bad;
        bad = new java.util.HashMap<>();
        android.content.SharedPreferences p = Settings.prefs(c);
        if (!keyTag(apiKey(c)).equals(p.getString("gemini_bad_for", ""))) return bad;
        long now = System.currentTimeMillis();
        try {
            JSONObject o = new JSONObject(p.getString("gemini_bad", "{}"));
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                String k = it.next();
                long t = o.optLong(k);
                if (now - t < BAD_MS) bad.put(k, t);
            }
        } catch (Exception ignored) { }
        return bad;
    }

    private static synchronized void markBad(Context c, String m) {
        bad(c).put(m, System.currentTimeMillis());
        Settings.prefs(c).edit().putString("gemini_bad", new JSONObject(bad).toString())
                .putString("gemini_bad_for", keyTag(apiKey(c))).apply();
    }

    private static synchronized boolean isBad(Context c, String m) { return bad(c).containsKey(m); }

    /** Nuova chiave: si dimenticano i modelli esclusi con la precedente. */
    static synchronized void resetBad(Context c) {
        bad = new java.util.HashMap<>();
        cachedModels = null;
        cachedFor = null;
        Settings.prefs(c).edit().remove("gemini_bad").remove("gemini_bad_for").apply();
    }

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
            return cachedModels;
        }
    }

    /** Il migliore di quel tipo nell'ultima generazione disponibile (versione più alta; stabile prima di anteprima). */
    private static String best(Context c, List<ModelInfo> ms, String kind, double minVersion) {
        String pick = null;
        double pv = -1;
        boolean pPreview = true;
        for (ModelInfo m : ms) {
            if (!kind.equals(kind(m.name)) || isBad(c, m.name)) continue;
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
        catch (Net.HttpError e) {
            e.gemini = true;
            if (!auto(c) && !keyProblem(e)) { out.add(model(c)); return out; }
            throw e;
        } catch (IOException e) {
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
            String b = best(c, ms, k, min);
            if (b != null && !out.contains(b)) out.add(b);
        }
        if (out.isEmpty()) {
            // nessun modello dell'ultima generazione disponibile: il più recente che c'è
            for (String k : order) {
                String b = best(c, ms, k, 0);
                if (b != null && !out.contains(b)) out.add(b);
            }
        }
        // ripiego: i Flash e Flash-Lite più recenti di qualsiasi generazione (inclusi nel piano gratuito)
        for (String k : new String[]{"flash", "lite"}) {
            String b = best(c, ms, k, 0);
            if (b != null && !out.contains(b)) out.add(b);
        }
        // poi gli altri Flash stabili, dal più recente
        ArrayList<String> others = new ArrayList<>();
        for (ModelInfo m : ms) {
            String k = kind(m.name), n = m.name.toLowerCase(java.util.Locale.ROOT);
            if ((k.equals("flash") || k.equals("lite")) && !out.contains(m.name) && !n.contains("preview") && !n.contains("exp"))
                others.add(m.name);
        }
        others.sort((x, y) -> Double.compare(version(y), version(x)));
        for (int i = 0; i < Math.min(3, others.size()); i++) out.add(others.get(i));
        boolean allBad = !out.isEmpty();
        for (String m : out) if (!isBad(c, m)) { allBad = false; break; }
        if (allBad) {
            // tutti esclusi: forse il piano è cambiato, si riprova da capo
            synchronized (Gemini.class) { bad(c).clear(); }
            Settings.prefs(c).edit().remove("gemini_bad").apply();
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

    /** Linee guida scritte dall'utente nelle impostazioni: valgono per ogni risposta, su qualsiasi IA. */
    public static String guidelines(Context c) { return Settings.prefs(c).getString("ai_guidelines", ""); }
    public static void setGuidelines(Context c, String s) { Settings.prefs(c).edit().putString("ai_guidelines", s.trim()).apply(); }

    private static void guide(Context c, Request req) {
        String g = guidelines(c);
        if (g.isEmpty() || req.guided) return;
        req.guided = true;
        String add = "Linee guida dell'utente, da seguire in ogni risposta (tranne se chiedono di inventare informazioni o di fare "
                + "qualcosa di dannoso; in caso di conflitto con il formato richiesto, rispetta il formato):\n" + g;
        req.system = req.system == null ? add : req.system + "\n\n" + add;
    }

    public static final class Request {
        boolean guided;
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

    /**
     * Risposta completa (bloccante): prima l'IA sul dispositivo, poi Gemini online (vedi {@link OnDevice}).
     */
    public static String generate(Context c, Request req) throws IOException {
        guide(c, req);
        return OnDevice.run(c, req, req.schema != null, null, null, () -> cloudGenerate(c, req));
    }

    /** Solo Gemini online. Se il modello non è disponibile col piano della chiave ne prova un altro. */
    static String cloudGenerate(Context c, Request req) throws IOException {
        String key = apiKey(c);
        if (key.isEmpty()) throw new IOException("Manca la chiave API di Gemini (Impostazioni › Assistente AI)");
        Net.HttpError first = null;
        ArrayList<Net.HttpError> errs = new ArrayList<>();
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
                    e.gemini = true;
                    // un modello che non accetta la regolazione del ragionamento: si riprova senza
                    if (thinking && e.code == 400 && e.body != null && e.body.toLowerCase(java.util.Locale.ROOT).contains("thinking")) {
                        thinking = false;
                        continue;
                    }
                    if (!tryAnother(e)) throw e;
                    if (unavailable(e)) markBad(c, model);
                    if (first == null) first = e;
                    errs.add(e);
                    break;
                }
            }
        }
        Net.HttpError w = worst(errs);
        if (w == null) throw new IOException("Gemini non ha risposto");
        throw w;
    }

    /** Un modello di riserva ha funzionato: se quello scelto non è proprio disponibile, si passa a questo. */
    private static void adopt(Context c, String model, Net.HttpError firstError) {
        if (auto(c) || model.equals(model(c))) return;
        if (model(c).isEmpty() || (firstError != null && unavailable(firstError))) setModel(c, model);
    }

    /** Risposta JSON (con schema) già interpretata. */
    public static JSONObject generateJson(Context c, Request req) throws IOException {
        return OnDevice.parseJson(generate(c, req));
    }

    public interface StreamListener { void onText(String soFar); }

    /**
     * Risposta in streaming: listener riceve il testo accumulato man mano (dal thread di lavoro).
     * Se cancel diventa vero la connessione viene chiusa e si restituisce il testo ricevuto fin lì.
     */
    public static String stream(Context c, Request req, AtomicBoolean cancel, StreamListener listener) throws IOException {
        guide(c, req);
        return OnDevice.run(c, req, req.schema != null, cancel, listener, () -> cloudStream(c, req, cancel, listener));
    }

    static String cloudStream(Context c, Request req, AtomicBoolean cancel, StreamListener listener) throws IOException {
        String key = apiKey(c);
        if (key.isEmpty()) throw new IOException("Manca la chiave API di Gemini (Impostazioni › Assistente AI)");
        HttpURLConnection con = null;
        Net.HttpError first = null;
        ArrayList<Net.HttpError> errs = new ArrayList<>();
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
                e.gemini = true;
                if (e.code == 400 && e.body != null && e.body.toLowerCase(java.util.Locale.ROOT).contains("thinking") && noThinking.add(model)) {
                    queue.addFirst(model);
                    continue;
                }
                if (!tryAnother(e)) throw e;
                if (unavailable(e)) markBad(c, model);
                if (first == null) first = e;
                errs.add(e);
            }
        }
        if (con == null) {
            Net.HttpError w = worst(errs);
            throw w != null ? w : new IOException("Gemini non ha risposto");
        }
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

    // ---------------------------------------------------------------- errori

    /** Messaggio comprensibile per un errore dell'API Gemini, con il testo di Google tra parentesi. */
    static String explain(Net.HttpError h) {
        String b = h.lower();
        String gm = h.serverMessage();
        String g = gm.isEmpty() ? "" : " (Google: «" + gm + "»)";
        if (b.contains("api_key_invalid") || b.contains("api key not valid") || h.code == 401)
            return "Chiave API non valida: controllala o creane una nuova su Google AI Studio" + g;
        if (b.contains("api key expired")) return "La chiave API è scaduta: creane una nuova su Google AI Studio" + g;
        if (b.contains("location is not supported") || b.contains("not available in your country"))
            return "L'API Gemini non è disponibile nel paese da cui ti colleghi" + g;
        if (b.contains("service_disabled") || b.contains("has not been used in project"))
            return "L'API Gemini non è attiva nel progetto Google della chiave: crea la chiave da Google AI Studio (aistudio.google.com/apikey)" + g;
        if (b.contains("billing") || b.contains("paid tier") || "FAILED_PRECONDITION".equals(h.status()))
            return "Google chiede la fatturazione per questa chiave o questi modelli e nessun modello gratuito ha risposto. "
                    + "Crea una chiave gratuita in Google AI Studio (progetto senza fatturazione) oppure scegli Modello › Automatico" + g;
        if (h.code == 429 && unavailable(h))
            return "Nessun modello Gemini disponibile col piano gratuito di questa chiave (quota zero): scegli Modello › Automatico o un modello «Flash»" + g;
        if (h.code == 429) {
            if (b.contains("perday") || b.contains("per_day") || b.contains("per day"))
                return "Hai finito le richieste gratuite di oggi per Gemini: si azzerano domani" + g;
            return "Troppe richieste in poco tempo (il piano gratuito di Gemini ha un limite al minuto): riprova tra un minuto";
        }
        if (h.code == 403) return "Accesso negato dalla chiave API: controlla le limitazioni della chiave in Google AI Studio" + g;
        if (h.code == 503 || h.code == 500 || h.code == 504)
            return "Il servizio Gemini è momentaneamente sovraccarico o non disponibile: riprova tra poco" + g;
        if (h.code == 404) return "Il modello di Gemini scelto non esiste più: scegli Modello › Automatico" + g;
        return "Errore di Gemini " + h.getMessage();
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
