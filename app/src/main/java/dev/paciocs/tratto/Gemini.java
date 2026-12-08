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
    public static String model(Context c) { return Settings.prefs(c).getString("gemini_model", ""); }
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

    /** Punteggio per scegliere il modello predefinito: versione più alta, "flash" (veloce e con molto uso gratuito), stabile. */
    private static double score(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        double s = 0;
        Matcher m = VER.matcher(n);
        if (m.find()) try { s += Double.parseDouble(m.group(1)) * 10; } catch (NumberFormatException ignored) { }
        if (n.contains("flash")) s += 5;
        if (n.contains("lite")) s -= 3;
        if (n.contains("preview") || n.contains("exp")) s -= 2;
        if (n.contains("latest")) s -= 1;
        return s;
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

        JSONObject body() throws org.json.JSONException {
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
            if (temperature >= 0) gc.put("temperature", temperature);
            if (gc.length() > 0) b.put("generationConfig", gc);
            return b;
        }
    }

    private static String modelOrFail(Context c) throws IOException {
        String m = model(c);
        if (m.isEmpty()) {
            List<ModelInfo> l = listModels(apiKey(c));
            if (l.isEmpty()) throw new IOException("Nessun modello Gemini disponibile per questa chiave");
            m = l.get(0).name;
            setModel(c, m);
        }
        return m;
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

    /** Risposta completa (bloccante). */
    public static String generate(Context c, Request req) throws IOException {
        String key = apiKey(c);
        if (key.isEmpty()) throw new IOException("Manca la chiave API di Gemini (Impostazioni › Assistente AI)");
        String model = modelOrFail(c);
        try {
            JSONObject r = Net.json(BASE + model + ":generateContent", "POST", headers(key), req.body());
            return textOf(r);
        } catch (org.json.JSONException e) {
            throw new IOException(e);
        }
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
        String model = modelOrFail(c);
        byte[] body;
        try { body = req.body().toString().getBytes(StandardCharsets.UTF_8); }
        catch (org.json.JSONException e) { throw new IOException(e); }
        HttpURLConnection con = Net.open(BASE + model + ":streamGenerateContent?alt=sse", "POST", headers(key));
        con.setDoOutput(true);
        con.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        con.setFixedLengthStreamingMode(body.length);
        try (OutputStream os = con.getOutputStream()) { os.write(body); }
        int code = con.getResponseCode();
        if (code < 200 || code >= 300) { Net.readText(con); return ""; } // lancia HttpError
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
