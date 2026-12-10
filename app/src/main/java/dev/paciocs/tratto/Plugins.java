package dev.paciocs.tratto;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Plugin della comunità, dalla repo GitHub PACIOCS/Tratto-Plugins (come le liste di server dei client di Minecraft):
 * chiunque propone un plugin con una pull request, un bot lo controlla, e dopo l'approvazione finisce nell'indice.
 *
 * I plugin sono DATI (JSON): tavolozze di colori, blocchi per le mappe, basi di mappe, strumenti di studio.
 * Niente immagini o link. Unica eccezione al "niente codice": le funzioni (tipo "app"), una mini-app in un solo
 * documento HTML che gira in PluginAppActivity, in una WebView senza rete e senza accesso ai file. L'app scarica l'indice, controlla l'impronta SHA-256 e la dimensione di ogni file
 * e lo ri-valida con le stesse regole del bot prima di installarlo: un file alterato o non valido viene rifiutato.
 */
public final class Plugins {
    private Plugins() {}

    public static final String REPO_URL = "https://github.com/PACIOCS/Tratto-Plugins";
    private static final String RAW = "https://raw.githubusercontent.com/PACIOCS/Tratto-Plugins/main/";
    public static final int MAX_BYTES = 64 * 1024;
    /** Le funzioni (tipo "app") possono pesare di più: contengono un'intera mini-app. */
    public static final int MAX_APP_BYTES = 512 * 1024;

    public static final String PALETTE = "palette", BLOCKS = "blocks", TEMPLATES = "diagram-templates", STUDY = "study-tools", APP = "app";
    public static final String[] TYPES = {PALETTE, BLOCKS, TEMPLATES, STUDY, APP};
    public static final String[] TYPE_NAMES = {"Tavolozze", "Blocchi per mappe", "Basi di mappe", "Strumenti di studio", "Funzioni"};

    public static String typeName(String t) {
        for (int i = 0; i < TYPES.length; i++) if (TYPES[i].equals(t)) return TYPE_NAMES[i];
        return t;
    }

    /** Voce dell'indice (o plugin installato). */
    public static final class Info {
        public String id, name, author, github, description, version, type, path, sha256;
        public int minApp, size;
        public final ArrayList<String> tags = new ArrayList<>();
        /** Solo per gli installati. */
        public boolean enabled = true;
        public JSONObject content;

        static Info of(JSONObject o) {
            Info i = new Info();
            i.id = o.optString("id"); i.name = o.optString("name"); i.author = o.optString("author");
            i.github = o.optString("github"); i.description = o.optString("description"); i.version = o.optString("version");
            i.type = o.optString("type"); i.path = o.optString("path"); i.sha256 = o.optString("sha256");
            i.minApp = o.optInt("minApp", 0); i.size = o.optInt("size", 0);
            JSONArray t = o.optJSONArray("tags");
            if (t != null) for (int k = 0; k < t.length(); k++) i.tags.add(t.optString(k));
            return i;
        }
    }

    // ================================================================ rete

    /** Elenco dei plugin approvati (bloccante: da un thread di lavoro). */
    public static List<Info> fetchIndex() throws IOException {
        String s = get(RAW + "index.json", 2 * 1024 * 1024);
        ArrayList<Info> out = new ArrayList<>();
        try {
            JSONObject o = new JSONObject(s);
            if (o.optInt("schema", 0) != 1) throw new IOException("Indice dei plugin di una versione più nuova: aggiorna Tratto");
            JSONArray a = o.optJSONArray("plugins");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject p = a.optJSONObject(i);
                if (p == null) continue;
                Info in = Info.of(p);
                if (!ID.matcher(in.id).matches() || !in.path.equals("plugins/" + in.id + "/plugin.json")) continue;
                if (!known(in.type)) continue;
                out.add(in);
            }
        } catch (org.json.JSONException e) {
            throw new IOException("Indice dei plugin non valido");
        }
        return out;
    }

    private static String get(String url, int max) throws IOException {
        HttpURLConnection c = Net.open(url, "GET", null);
        c.setReadTimeout(30_000);
        c.setUseCaches(false);
        int code = c.getResponseCode();
        if (code == 404) throw new IOException("Non trovato su GitHub");
        if (code < 200 || code >= 300) throw new IOException("GitHub ha risposto con l'errore " + code);
        byte[] b;
        try (java.io.InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) {
                bos.write(buf, 0, r);
                if (bos.size() > max) throw new IOException("File troppo grande");
            }
            b = bos.toByteArray();
        } finally { c.disconnect(); }
        return new String(b, StandardCharsets.UTF_8);
    }

    /** Scarica, verifica e installa (bloccante). */
    public static void install(Context c, Info info) throws IOException {
        if (info.minApp > versionCode(c)) throw new IOException("Serve una versione più nuova di Tratto");
        String url = RAW + info.path;
        HttpURLConnection k = Net.open(url, "GET", null);
        k.setUseCaches(false);
        byte[] b;
        try {
            int code = k.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("Download non riuscito (" + code + ")");
            try (java.io.InputStream in = k.getInputStream()) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0) {
                    bos.write(buf, 0, r);
                    if (bos.size() > MAX_APP_BYTES) throw new IOException("Plugin troppo grande");
                }
                b = bos.toByteArray();
            }
        } finally { k.disconnect(); }
        if (info.size > 0 && b.length != info.size) throw new IOException("Il file non corrisponde all'indice: non installato");
        if (!info.sha256.isEmpty() && !info.sha256.equalsIgnoreCase(sha256(b)))
            throw new IOException("L'impronta del file non corrisponde a quella approvata: non installato");
        String text = new String(b, StandardCharsets.UTF_8);
        JSONObject o;
        try { o = new JSONObject(text); } catch (org.json.JSONException e) { throw new IOException("Plugin non leggibile"); }
        String err = sizeError(b.length, o);
        if (err == null) err = validate(o, info.id);
        if (err != null) throw new IOException("Plugin non valido: " + err);
        File f = file(c, info.id);
        f.getParentFile().mkdirs();
        NoteStore.writeTextAtomic(f, text);
        prefs(c).edit().putBoolean("on_" + info.id, true).apply();
        cache = null;
    }

    /** Plugin da un file scelto dall'utente (per provarlo prima di proporlo): stesse regole. null se installato. */
    public static String installLocal(Context c, byte[] b) {
        if (b.length > MAX_APP_BYTES) return "troppo grande";
        String text = new String(b, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) return "il file inizia con un BOM";
        JSONObject o;
        try { o = new JSONObject(text); } catch (org.json.JSONException e) { return "non è un JSON valido"; }
        String err = sizeError(b.length, o);
        if (err == null) err = validate(o, null);
        if (err != null) return err;
        String id = o.optString("id");
        File f = file(c, id);
        f.getParentFile().mkdirs();
        try { NoteStore.writeTextAtomic(f, text); } catch (IOException e) { return "impossibile salvarlo"; }
        prefs(c).edit().putBoolean("on_" + id, true).apply();
        cache = null;
        return null;
    }

    /** 64 KiB per tutti i tipi, 512 KiB per le funzioni (stessa regola del bot). null se va bene. */
    private static String sizeError(int bytes, JSONObject o) {
        if (bytes > MAX_APP_BYTES) return "troppo grande (massimo 512 KB)";
        if (!APP.equals(o.optString("type")) && bytes > MAX_BYTES) return "troppo grande (massimo 64 KB)";
        return null;
    }

    public static void uninstall(Context c, String id) {
        //noinspection ResultOfMethodCallIgnored
        file(c, id).delete();
        prefs(c).edit().remove("on_" + id).apply();
        cache = null;
        // i dati salvati da una funzione se ne vanno con lei
        if (ID.matcher(id).matches()) {
            c.getApplicationContext().deleteSharedPreferences(PluginAppActivity.storageName(id));
            try { android.webkit.WebStorage.getInstance().deleteOrigin(PluginAppActivity.origin(id)); } catch (Throwable ignored) { }
        }
    }

    public static void setEnabled(Context c, String id, boolean on) {
        prefs(c).edit().putBoolean("on_" + id, on).apply();
        cache = null;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("plugins", Context.MODE_PRIVATE);
    }

    private static File file(Context c, String id) {
        return new File(new File(c.getFilesDir(), "plugins"), id + ".json");
    }

    public static int versionCode(Context c) {
        try {
            return (int) c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode();
        } catch (Exception e) { return 0; }
    }

    static String sha256(byte[] b) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : h) sb.append(String.format(Locale.ROOT, "%02x", x));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    // ================================================================ installati

    private static List<Info> cache;

    /** Plugin installati (letti dal disco e ri-validati; quelli rovinati vengono ignorati). */
    public static synchronized List<Info> installed(Context c) {
        if (cache != null) return cache;
        ArrayList<Info> out = new ArrayList<>();
        File[] fs = new File(c.getFilesDir(), "plugins").listFiles();
        if (fs != null) for (File f : fs) {
            if (!f.getName().endsWith(".json")) continue;
            String id = f.getName().substring(0, f.getName().length() - 5);
            try {
                JSONObject o = new JSONObject(NoteStore.readText(f));
                if (validate(o, id) != null) continue;
                Info i = Info.of(o);
                i.content = o.optJSONObject("content");
                i.enabled = prefs(c).getBoolean("on_" + id, true);
                out.add(i);
            } catch (Exception ignored) { }
        }
        out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        cache = out;
        return out;
    }

    public static Info installedInfo(Context c, String id) {
        for (Info i : installed(c)) if (i.id.equals(id)) return i;
        return null;
    }

    private static List<Info> enabled(Context c, String type) {
        ArrayList<Info> out = new ArrayList<>();
        for (Info i : installed(c)) if (i.enabled && type.equals(i.type)) out.add(i);
        return out;
    }

    /** Confronto di versioni "1.2.3". */
    public static int compareVersions(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < 3; i++) {
            int p = i < x.length ? parseInt(x[i]) : 0, q = i < y.length ? parseInt(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int parseInt(String s) { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 0; } }

    // ================================================================ contenuti per l'app

    public static final class Palette {
        public final String name, source; public final int[] colors;
        Palette(String name, String source, int[] colors) { this.name = name; this.source = source; this.colors = colors; }
    }

    public static List<Palette> palettes(Context c) {
        ArrayList<Palette> out = new ArrayList<>();
        for (Info i : enabled(c, PALETTE)) {
            JSONArray ps = i.content.optJSONArray("palettes");
            if (ps != null) for (int k = 0; k < ps.length(); k++) {
                JSONObject p = ps.optJSONObject(k);
                JSONArray cs = p.optJSONArray("colors");
                int[] cols = new int[cs.length()];
                for (int j = 0; j < cols.length; j++) cols[j] = Diagram.parseColor(cs.optString(j), 0xFF000000);
                out.add(new Palette(p.optString("name"), i.name, cols));
            }
        }
        return out;
    }

    /** Blocco pronto per le mappe. */
    public static final class Block {
        public final String name, shape, text, source;
        public final int fill, stroke, textColor;
        public final boolean bold;
        public Block(String name, String shape, int fill, int stroke, int textColor, String text, boolean bold, String source) {
            this.name = name; this.shape = shape; this.fill = fill; this.stroke = stroke; this.textColor = textColor;
            this.text = text; this.bold = bold; this.source = source;
        }
    }

    public static List<Block> blocks(Context c) {
        ArrayList<Block> out = new ArrayList<>();
        for (Info i : enabled(c, BLOCKS)) {
            JSONArray bs = i.content.optJSONArray("blocks");
            if (bs != null) for (int k = 0; k < bs.length(); k++) {
                JSONObject b = bs.optJSONObject(k);
                out.add(new Block(b.optString("name"), b.optString("shape", "round"),
                        Diagram.parseColor(b.optString("fill"), 0xFFFFFFFF), Diagram.parseColor(b.optString("stroke"), 0xFF3D7BD6),
                        Diagram.parseColor(b.optString("textColor"), 0xFF1B1B1F), b.optString("text", ""), b.optBoolean("bold", false), i.name));
            }
        }
        return out;
    }

    public static List<Diagram.Template> templates(Context c) {
        ArrayList<Diagram.Template> out = new ArrayList<>();
        for (Info i : enabled(c, TEMPLATES)) {
            JSONArray ts = i.content.optJSONArray("templates");
            if (ts != null) for (int k = 0; k < ts.length(); k++) {
                JSONObject t = ts.optJSONObject(k);
                JSONObject dj = t.optJSONObject("diagram");
                try { dj = new JSONObject(dj.toString()).put("layout", t.optString("layout", "tree")); } catch (Exception ignored) { }
                out.add(new Diagram.Template(t.optString("name"), t.optString("description") + " · " + i.name, dj));
            }
        }
        return out;
    }

    /** Funzioni attive (tipo "app"): si aprono dal menu Inserisci della nota. */
    public static List<Info> apps(Context c) { return enabled(c, APP); }

    private static JSONObject app(Info i) {
        JSONObject a = i.content == null ? null : i.content.optJSONObject("app");
        return a == null ? new JSONObject() : a;
    }

    public static String appTitle(Info i) { return app(i).optString("title", i.name); }
    public static String appDescription(Info i) { return app(i).optString("description", ""); }
    public static String appIcon(Info i) { return app(i).optString("icon", "puzzle"); }
    public static String appHtml(Info i) { return app(i).optString("html", ""); }

    public static final class StudyTool {
        public final String name, description, prompt, output, source;
        StudyTool(String name, String description, String prompt, String output, String source) {
            this.name = name; this.description = description; this.prompt = prompt; this.output = output; this.source = source;
        }
    }

    public static List<StudyTool> studyTools(Context c) {
        ArrayList<StudyTool> out = new ArrayList<>();
        for (Info i : enabled(c, STUDY)) {
            JSONArray ts = i.content.optJSONArray("tools");
            if (ts != null) for (int k = 0; k < ts.length(); k++) {
                JSONObject t = ts.optJSONObject(k);
                out.add(new StudyTool(t.optString("name"), t.optString("description"), t.optString("prompt"), t.optString("output", "text"), i.name));
            }
        }
        return out;
    }

    // ================================================================ validazione (stesse regole del bot)

    private static final Pattern ID = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");
    private static final Pattern NODE_ID = Pattern.compile("^[A-Za-z0-9_-]{1,20}$");
    private static final Pattern VERSION = Pattern.compile("^\\d+\\.\\d+\\.\\d+$");
    private static final Pattern TAG = Pattern.compile("^[a-z0-9-]{1,20}$");
    private static final Pattern COLOR = Pattern.compile("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$");
    /** http(s):// e www. sempre; ftp:, data:, javascript:, file: solo se attaccati a qualcosa («Data: 12 maggio» va bene). */
    private static final Pattern URL = Pattern.compile("(?i)(https?://|www\\.|\\b(?:ftp|data|javascript|file):(?=\\S))");
    private static final Pattern HTML = Pattern.compile("<[A-Za-z/]");
    /** Frasi vietate nei prompt degli strumenti di studio (tentativi di aggirare le regole o di farsi dare dati). */
    private static final String[] BANNED = {"ignora le istruzioni", "ignora tutte", "ignore previous", "ignore all", "system prompt",
            "chiave api", "api key", "password", "token", "dati personali", "personal data", "indirizzo email", "email address",
            "numero di telefono", "invia a", "send to", "jailbreak"};
    private static final Pattern DAN = Pattern.compile("\\bDAN\\b");
    /** Icone che una funzione può usare (come APP_ICONS nel validatore). */
    private static final String[] APP_ICONS = {"diagram", "sparkle", "puzzle", "blocks", "shapes", "grid", "list", "checklist",
            "numbers", "text", "pen", "ruler", "board", "templates", "play", "palette", "layout", "star"};
    /**
     * Controllo statico del documento delle funzioni: le stesse espressioni di HTML_BLOCKLIST nel validatore.
     * Non è la protezione vera (quella è la sandbox di PluginAppActivity), ferma solo i tentativi evidenti.
     */
    private static final String[][] HTML_BANNED = {
            {"\\bfetch\\s*\\(", "fetch("},
            {"XMLHttpRequest", "XMLHttpRequest"},
            {"WebSocket", "WebSocket"},
            {"EventSource", "EventSource"},
            {"sendBeacon", "navigator.sendBeacon"},
            {"\\bimport\\s*\\(", "import("},
            {"importScripts", "importScripts"},
            {"serviceWorker", "serviceWorker"},
            {"RTCPeerConnection", "RTCPeerConnection"},
            {"<\\s*script\\b[^>]*\\bsrc\\s*=", "<script src"},
            {"<\\s*link\\b", "<link"},
            {"<\\s*i?frame\\b", "<iframe"},
            {"<\\s*object\\b", "<object"},
            {"<\\s*embed\\b", "<embed"},
            {"<\\s*base\\b", "<base"},
            {"http-equiv\\s*=\\s*[\"']?\\s*refresh", "meta refresh"},
            {"\\bhttps?:", "http:// o https://"},
            {"\\bwindow\\s*\\.\\s*open\\b", "window.open"},
            {"\\bdocument\\s*\\.\\s*cookie\\b", "document.cookie"},
            {"\\beval\\s*\\(", "eval("},
            {"\\bnew\\s+Function\\b", "new Function"},
            {"\\bset(?:Timeout|Interval)\\s*\\(\\s*[\"'`]", "setTimeout/setInterval con un testo"},
            {"\\bsrcdoc\\b", "srcdoc"},
    };
    private static Pattern[] htmlBanned;

    private static synchronized Pattern[] htmlBanned() {
        if (htmlBanned == null) {
            htmlBanned = new Pattern[HTML_BANNED.length];
            for (int i = 0; i < HTML_BANNED.length; i++) htmlBanned[i] = Pattern.compile(HTML_BANNED[i][0], Pattern.CASE_INSENSITIVE);
        }
        return htmlBanned;
    }

    static boolean known(String type) {
        for (String t : TYPES) if (t.equals(type)) return true;
        return false;
    }

    private static final class Bad extends Exception { Bad(String m) { super(m); } }

    /** null se il plugin è valido, altrimenti il primo errore trovato. */
    public static String validate(JSONObject o, String expectedId) {
        try {
            keys(o, "", "schema", "id", "name", "author", "github", "description", "version", "type", "minApp", "tags", "content");
            if (o.optInt("schema", 0) != 1 || !(o.opt("schema") instanceof Integer)) throw new Bad("schema deve essere 1");
            String id = str(o, "id", 3, 40, false);
            if (!ID.matcher(id).matches()) throw new Bad("id non valido");
            if (expectedId != null && !id.equals(expectedId)) throw new Bad("id diverso dal nome del file");
            str(o, "name", 1, 40, false);
            str(o, "author", 1, 40, false);
            str(o, "github", 1, 40, false);
            str(o, "description", 1, 300, false);
            if (!VERSION.matcher(str(o, "version", 5, 20, false)).matches()) throw new Bad("version non valida");
            if (o.has("minApp") && !(o.opt("minApp") instanceof Integer)) throw new Bad("minApp deve essere un intero");
            if (o.has("tags")) {
                JSONArray t = arr(o, "tags", 0, 5);
                for (int i = 0; i < t.length(); i++) if (!(t.opt(i) instanceof String) || !TAG.matcher(t.optString(i)).matches()) throw new Bad("tag non valido");
            }
            String type = str(o, "type", 1, 30, false);
            JSONObject c = o.optJSONObject("content");
            if (c == null) throw new Bad("manca content");
            switch (type) {
                case PALETTE: {
                    keys(c, "content", "palettes");
                    JSONArray ps = arr(c, "palettes", 1, 10);
                    for (int i = 0; i < ps.length(); i++) {
                        JSONObject p = obj(ps, i);
                        keys(p, "palette", "name", "colors");
                        str(p, "name", 1, 40, false);
                        JSONArray cs = arr(p, "colors", 1, 40);
                        for (int k = 0; k < cs.length(); k++) color(cs.opt(k));
                    }
                    break;
                }
                case BLOCKS: {
                    keys(c, "content", "blocks");
                    JSONArray bs = arr(c, "blocks", 1, 60);
                    for (int i = 0; i < bs.length(); i++) {
                        JSONObject b = obj(bs, i);
                        keys(b, "block", "name", "shape", "fill", "stroke", "textColor", "text", "bold");
                        str(b, "name", 1, 40, false);
                        shape(b.opt("shape"));
                        color(b.opt("fill")); color(b.opt("stroke")); color(b.opt("textColor"));
                        str(b, "text", 0, 80, false);
                        if (b.has("bold") && !(b.opt("bold") instanceof Boolean)) throw new Bad("bold deve essere vero/falso");
                    }
                    break;
                }
                case TEMPLATES: {
                    keys(c, "content", "templates");
                    JSONArray ts = arr(c, "templates", 1, 20);
                    for (int i = 0; i < ts.length(); i++) {
                        JSONObject t = obj(ts, i);
                        keys(t, "template", "name", "description", "layout", "diagram");
                        str(t, "name", 1, 40, false);
                        str(t, "description", 0, 200, false);
                        String lay = str(t, "layout", 1, 20, false);
                        boolean ok = false;
                        for (String l : new String[]{"tree", "radial", "flow", "timeline", "free"}) ok |= l.equals(lay);
                        if (!ok) throw new Bad("layout non valido");
                        diagram(t.optJSONObject("diagram"));
                    }
                    break;
                }
                case STUDY: {
                    keys(c, "content", "tools");
                    JSONArray ts = arr(c, "tools", 1, 20);
                    for (int i = 0; i < ts.length(); i++) {
                        JSONObject t = obj(ts, i);
                        keys(t, "tool", "name", "description", "prompt", "output");
                        str(t, "name", 1, 40, false);
                        str(t, "description", 0, 200, false);
                        String p = str(t, "prompt", 20, 2000, true);
                        String low = p.toLowerCase(Locale.ROOT);
                        for (String w : BANNED) if (low.contains(w)) throw new Bad("il prompt contiene «" + w + "»");
                        if (DAN.matcher(p).find()) throw new Bad("il prompt contiene «DAN»");
                        String out = str(t, "output", 1, 10, false);
                        if (!out.equals("text") && !out.equals("diagram")) throw new Bad("output non valido");
                    }
                    break;
                }
                case APP: {
                    keys(c, "content", "app");
                    JSONObject a = c.optJSONObject("app");
                    if (a == null) throw new Bad("manca «app»");
                    keys(a, "app", "title", "description", "icon", "html");
                    str(a, "title", 1, 40, false);
                    if (a.has("description")) str(a, "description", 0, 200, false);
                    String icon = str(a, "icon", 1, 20, false);
                    boolean ok = false;
                    for (String ic : APP_ICONS) ok |= ic.equals(icon);
                    if (!ok) throw new Bad("icona non valida");
                    html(a.opt("html"));
                    break;
                }
                default: throw new Bad("tipo sconosciuto");
            }
            return null;
        } catch (Bad b) {
            return b.getMessage();
        }
    }

    private static void diagram(JSONObject d) throws Bad {
        if (d == null) throw new Bad("manca diagram");
        keys(d, "diagram", "nodes", "edges");
        JSONArray ns = arr(d, "nodes", 1, 200);
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < ns.length(); i++) {
            JSONObject n = obj(ns, i);
            keys(n, "node", "id", "text", "shape", "fill", "stroke", "textColor", "x", "y", "w", "h", "bold");
            String id = str(n, "id", 1, 20, false);
            if (!NODE_ID.matcher(id).matches() || !ids.add(id)) throw new Bad("id di nodo non valido o ripetuto");
            str(n, "text", 0, 200, true);
            if (n.has("shape")) shape(n.opt("shape"));
            for (String k : new String[]{"fill", "stroke", "textColor"}) if (n.has(k)) color(n.opt(k));
            for (String k : new String[]{"x", "y"}) if (n.has(k)) num(n.opt(k), -20000, 20000);
            for (String k : new String[]{"w", "h"}) if (n.has(k)) num(n.opt(k), 20, 2000);
            if (n.has("bold") && !(n.opt("bold") instanceof Boolean)) throw new Bad("bold deve essere vero/falso");
        }
        if (d.has("edges")) {
            JSONArray es = arr(d, "edges", 0, 400);
            for (int i = 0; i < es.length(); i++) {
                JSONObject e = obj(es, i);
                keys(e, "edge", "from", "to", "label", "style");
                String f = str(e, "from", 1, 20, false), t = str(e, "to", 1, 20, false);
                if (!ids.contains(f) || !ids.contains(t) || f.equals(t)) throw new Bad("collegamento non valido");
                if (e.has("label")) str(e, "label", 0, 60, false);
                if (e.has("style")) {
                    String s = str(e, "style", 1, 10, false);
                    if (!s.equals("arrow") && !s.equals("line") && !s.equals("dashed") && !s.equals("double")) throw new Bad("stile del collegamento non valido");
                }
            }
        }
    }

    private static void keys(JSONObject o, String where, String... allowed) throws Bad {
        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
            String k = it.next();
            boolean ok = false;
            for (String a : allowed) if (a.equals(k)) { ok = true; break; }
            if (!ok) throw new Bad("campo sconosciuto «" + k + "»" + (where.isEmpty() ? "" : " in " + where));
        }
    }

    private static String str(JSONObject o, String k, int min, int max, boolean newlines) throws Bad {
        Object v = o.opt(k);
        if (!(v instanceof String)) throw new Bad("manca «" + k + "»");
        String s = (String) v;
        int len = s.codePointCount(0, s.length());
        if (len < min || len > max) throw new Bad("«" + k + "» deve avere da " + min + " a " + max + " caratteri");
        if (min > 0 && s.trim().isEmpty()) throw new Bad("«" + k + "» è vuoto");
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            boolean bad = (ch < 0x20 && !(newlines && ch == '\n')) || (ch >= 0x7F && ch <= 0x9F)
                    || (ch >= 0x202A && ch <= 0x202E) || (ch >= 0x2066 && ch <= 0x2069);
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= s.length() || !Character.isLowSurrogate(s.charAt(i + 1))) bad = true; else i++;
            } else if (Character.isLowSurrogate(ch)) bad = true;
            if (bad) throw new Bad("caratteri non ammessi in «" + k + "»");
        }
        if (URL.matcher(s).find()) throw new Bad("niente link in «" + k + "»");
        if (HTML.matcher(s).find()) throw new Bad("niente HTML in «" + k + "»");
        return s;
    }

    /** Il documento HTML di una funzione: niente caratteri di controllo (tranne tab e a capo), al massimo 512 KiB, niente rete. */
    private static void html(Object v) throws Bad {
        if (!(v instanceof String)) throw new Bad("manca «html»");
        String s = (String) v;
        if (s.trim().isEmpty()) throw new Bad("«html» è vuoto");
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            boolean bad = (ch < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') || (ch >= 0x7F && ch <= 0x9F)
                    || (ch >= 0x202A && ch <= 0x202E) || (ch >= 0x2066 && ch <= 0x2069);
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= s.length() || !Character.isLowSurrogate(s.charAt(i + 1))) bad = true; else i++;
            } else if (Character.isLowSurrogate(ch)) bad = true;
            if (bad) throw new Bad("caratteri non ammessi in «html»");
        }
        if (s.getBytes(StandardCharsets.UTF_8).length > MAX_APP_BYTES) throw new Bad("«html» troppo grande (massimo 512 KB)");
        Pattern[] ps = htmlBanned();
        for (int i = 0; i < ps.length; i++)
            if (ps[i].matcher(s).find()) throw new Bad("la funzione contiene «" + HTML_BANNED[i][1] + "», che non è ammesso");
    }

    private static JSONArray arr(JSONObject o, String k, int min, int max) throws Bad {
        JSONArray a = o.optJSONArray(k);
        if (a == null) throw new Bad("manca «" + k + "»");
        if (a.length() < min || a.length() > max) throw new Bad("«" + k + "» deve avere da " + min + " a " + max + " elementi");
        return a;
    }

    private static JSONObject obj(JSONArray a, int i) throws Bad {
        JSONObject o = a.optJSONObject(i);
        if (o == null) throw new Bad("elemento non valido");
        return o;
    }

    private static void color(Object v) throws Bad {
        if (!(v instanceof String) || !COLOR.matcher((String) v).matches()) throw new Bad("colore non valido");
    }

    private static void shape(Object v) throws Bad {
        if (v instanceof String) for (String s : Diagram.SHAPES) if (s.equals(v)) return;
        throw new Bad("forma non valida");
    }

    private static void num(Object v, double lo, double hi) throws Bad {
        if (!(v instanceof Number)) throw new Bad("numero non valido");
        double d = ((Number) v).doubleValue();
        if (Double.isNaN(d) || d < lo || d > hi) throw new Bad("numero fuori dai limiti");
    }
}
