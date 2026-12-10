package dev.paciocs.tratto;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Piccole richieste HTTP con HttpURLConnection (niente librerie esterne). Da usare fuori dal thread principale. */
public final class Net {
    private Net() {}

    /** Errore HTTP con il codice e il messaggio restituito dal server. */
    public static final class HttpError extends IOException {
        public final int code;
        public final String body;
        /** Errore dell'API Gemini (per i messaggi dedicati in explain). */
        public boolean gemini;

        HttpError(int code, String body) {
            super(describe(code, body));
            this.code = code;
            this.body = body;
        }

        private static String describe(int code, String body) {
            String msg = null;
            try {
                JSONObject e = new JSONObject(body).optJSONObject("error");
                if (e != null) msg = e.optString("message", null);
            } catch (Exception ignored) { }
            return "HTTP " + code + (msg != null && !msg.isEmpty() ? ": " + msg : "");
        }

        private JSONObject error() {
            try { return new JSONObject(body).optJSONObject("error"); } catch (Exception e) { return null; }
        }

        /** Messaggio del server così com'è (es. "API key not valid…"), "" se manca. */
        public String serverMessage() {
            JSONObject e = error();
            return e == null ? "" : e.optString("message", "").trim();
        }

        /** Stato di Google (RESOURCE_EXHAUSTED, PERMISSION_DENIED, FAILED_PRECONDITION…), "" se manca. */
        public String status() {
            JSONObject e = error();
            return e == null ? "" : e.optString("status", "");
        }

        public String lower() { return body == null ? "" : body.toLowerCase(java.util.Locale.ROOT); }
    }

    public static HttpURLConnection open(String url, String method, Map<String, String> headers) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20_000);
        c.setReadTimeout(180_000);
        // HttpURLConnection non conosce PATCH: le API Google accettano l'override
        if ("PATCH".equals(method)) {
            c.setRequestMethod("POST");
            c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
        } else {
            c.setRequestMethod(method);
        }
        if (headers != null) for (Map.Entry<String, String> h : headers.entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
        return c;
    }

    /** Legge la risposta come testo; lancia HttpError se il codice non è 2xx. */
    public static String readText(HttpURLConnection c) throws IOException {
        int code = c.getResponseCode();
        InputStream in = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
        String body = in == null ? "" : new String(readAll(in), StandardCharsets.UTF_8);
        c.disconnect();
        if (code < 200 || code >= 300) throw new HttpError(code, body);
        return body;
    }

    public static String request(String url, String method, Map<String, String> headers, String contentType, byte[] body) throws IOException {
        HttpURLConnection c = open(url, method, headers);
        if (body != null) {
            c.setDoOutput(true);
            if (contentType != null) c.setRequestProperty("Content-Type", contentType);
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream os = c.getOutputStream()) { os.write(body); }
        }
        return readText(c);
    }

    public static JSONObject json(String url, String method, Map<String, String> headers, JSONObject body) throws IOException {
        String s = request(url, method, headers, "application/json; charset=utf-8",
                body == null ? null : body.toString().getBytes(StandardCharsets.UTF_8));
        try {
            return s.isEmpty() ? new JSONObject() : new JSONObject(s);
        } catch (org.json.JSONException e) {
            throw new IOException("Risposta non valida dal server");
        }
    }

    public static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[1 << 15];
        int r;
        while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
        in.close();
        return bos.toByteArray();
    }

    public static String enc(String s) {
        try { return java.net.URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    public static boolean online(Context ctx) {
        ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
        if (cm == null) return false;
        NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    /** Messaggio d'errore comprensibile per l'utente. */
    public static String explain(Throwable t) {
        if (t instanceof java.net.UnknownHostException || t instanceof java.net.ConnectException)
            return "Nessuna connessione a internet";
        if (t instanceof java.net.SocketTimeoutException) return "Il server non ha risposto in tempo";
        if (t instanceof HttpError) {
            HttpError h = (HttpError) t;
            if (h.gemini) return Gemini.explain(h);
            if (h.code == 403) return "Accesso negato: " + h.getMessage();
            return h.getMessage();
        }
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.getClass().getSimpleName() : m;
    }
}
