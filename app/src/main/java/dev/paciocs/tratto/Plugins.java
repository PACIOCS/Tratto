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
 * I plugin sono solo DATI (JSON), niente codice, immagini o link: tavolozze, blocchi e basi per le mappe, strumenti di
 * studio, elementi da inserire nella nota (diventano tratti e caselle di testo normali), carte per le pagine e penne.
 * Tutto quello che un plugin mette in una nota è fatto di oggetti normali della nota: si modifica, si esporta e resta
 * anche se il plugin viene tolto. L'app scarica l'indice, controlla l'impronta SHA-256 e la dimensione di ogni file
 * e lo ri-valida con le stesse regole del bot prima di installarlo: un file alterato o non valido viene rifiutato.
 */
public final class Plugins {
    private Plugins() {}

    public static final String REPO_URL = "https://github.com/PACIOCS/Tratto-Plugins";
    private static final String RAW = "https://raw.githubusercontent.com/PACIOCS/Tratto-Plugins/main/";
    public static final int MAX_BYTES = 64 * 1024;

    public static final String PALETTE = "palette", BLOCKS = "blocks", TEMPLATES = "diagram-templates", STUDY = "study-tools",
            ELEMENTS = "elements", PAPERS = "papers", PENS = "pens";
    public static final String[] TYPES = {ELEMENTS, PAPERS, PENS, STUDY, PALETTE, BLOCKS, TEMPLATES};
    public static final String[] TYPE_NAMES = {"Elementi", "Carte", "Penne", "Strumenti di studio", "Tavolozze", "Blocchi per mappe", "Basi di mappe"};
    /** Tipo tolto nella 1.8 (mini-app HTML): i plugin rimasti installati vengono cancellati. */
    private static final String OLD_APP = "app";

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
                    if (bos.size() > MAX_BYTES) throw new IOException("Plugin troppo grande");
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
        String err = validate(o, info.id);
        if (err != null) throw new IOException("Plugin non valido: " + err);
        File f = file(c, info.id);
        f.getParentFile().mkdirs();
        NoteStore.writeTextAtomic(f, text);
        prefs(c).edit().putBoolean("on_" + info.id, true).apply();
        cache = null;
        installed(c);
    }

    /** Plugin da un file scelto dall'utente (per provarlo prima di proporlo): stesse regole. null se installato. */
    public static String installLocal(Context c, byte[] b) {
        if (b.length > MAX_BYTES) return "troppo grande (massimo 64 KB)";
        String text = new String(b, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) return "il file inizia con un BOM";
        JSONObject o;
        try { o = new JSONObject(text); } catch (org.json.JSONException e) { return "non è un JSON valido"; }
        String err = validate(o, null);
        if (err != null) return err;
        String id = o.optString("id");
        File f = file(c, id);
        f.getParentFile().mkdirs();
        try { NoteStore.writeTextAtomic(f, text); } catch (IOException e) { return "impossibile salvarlo"; }
        prefs(c).edit().putBoolean("on_" + id, true).apply();
        cache = null;
        installed(c);
        return null;
    }

    public static void uninstall(Context c, String id) {
        //noinspection ResultOfMethodCallIgnored
        file(c, id).delete();
        prefs(c).edit().remove("on_" + id).apply();
        cache = null;
        installed(c);
    }

    public static void setEnabled(Context c, String id, boolean on) {
        prefs(c).edit().putBoolean("on_" + id, on).apply();
        cache = null;
        installed(c);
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
                if (OLD_APP.equals(o.optString("type"))) {
                    // le vecchie funzioni HTML non esistono più: via il file e i dati che avevano salvato
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                    prefs(c).edit().remove("on_" + id).apply();
                    c.getApplicationContext().deleteSharedPreferences("pluginapp_" + id);
                    continue;
                }
                if (validate(o, id) != null) continue;
                Info i = Info.of(o);
                i.content = o.optJSONObject("content");
                i.enabled = prefs(c).getBoolean("on_" + id, true);
                out.add(i);
            } catch (Exception ignored) { }
        }
        out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        cache = out;
        PluginPapers.setInstalled(paperSpecs(out));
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

    /** Elemento da inserire nella nota: oggetti normali (tratti e caselle di testo), vedi PluginElements. */
    public static final class Element {
        public final String name, description, source;
        public final JSONObject json;
        Element(String name, String description, String source, JSONObject json) {
            this.name = name; this.description = description; this.source = source; this.json = json;
        }
    }

    public static List<Element> elements(Context c) {
        ArrayList<Element> out = new ArrayList<>();
        for (Info i : enabled(c, ELEMENTS)) {
            JSONArray es = i.content.optJSONArray("elements");
            if (es != null) for (int k = 0; k < es.length(); k++) {
                JSONObject e = es.optJSONObject(k);
                out.add(new Element(e.optString("name"), e.optString("description", ""), i.name, e));
            }
        }
        return out;
    }

    /** Penna pronta: strumento, tipo di tratto, colore e spessore (stessa scala del cursore dell'app). */
    public static final class Pen {
        public final String name, source;
        public final boolean highlighter;
        public final int style, color;
        public final float width;
        Pen(String name, boolean highlighter, int style, int color, float width, String source) {
            this.name = name; this.highlighter = highlighter; this.style = style; this.color = color; this.width = width; this.source = source;
        }
    }

    public static List<Pen> pens(Context c) {
        ArrayList<Pen> out = new ArrayList<>();
        for (Info i : enabled(c, PENS)) {
            JSONArray ps = i.content.optJSONArray("pens");
            if (ps != null) for (int k = 0; k < ps.length(); k++) {
                JSONObject p = ps.optJSONObject(k);
                boolean hl = "highlighter".equals(p.optString("tool"));
                int st = Math.max(0, indexOf(PEN_STYLES, p.optString("style", "ballpoint")));
                float w = (float) p.optDouble("width", hl ? 22 : 3.2);
                w = hl ? Math.max(2, Math.min(60, w)) : Math.max(0.5f, Math.min(30, w));
                out.add(new Pen(p.optString("name"), hl, st, Diagram.parseColor(p.optString("color"), 0xFF1B1B1F), w, i.name));
            }
        }
        return out;
    }

    /** Carte di tutti i plugin installati (quelle dei plugin spenti non si propongono, ma le pagine che le usano restano disegnate). */
    private static List<PluginPapers.Spec> paperSpecs(List<Info> all) {
        ArrayList<PluginPapers.Spec> out = new ArrayList<>();
        for (Info i : all) {
            if (!PAPERS.equals(i.type)) continue;
            JSONArray ps = i.content.optJSONArray("papers");
            if (ps != null) for (int k = 0; k < ps.length(); k++) {
                PluginPapers.Spec sp = PluginPapers.Spec.of(i.id, i.name, ps.optJSONObject(k));
                sp.offered = i.enabled;
                out.add(sp);
            }
        }
        return out;
    }

    /** Ri-valida una carta letta da una nota (carte.json): stesse regole dei plugin. */
    static boolean validPaper(JSONObject p) {
        try { paper(p); return true; } catch (Bad b) { return false; } catch (RuntimeException e) { return false; }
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
                case ELEMENTS: {
                    keys(c, "content", "elements");
                    JSONArray es = arr(c, "elements", 1, 30);
                    for (int i = 0; i < es.length(); i++) {
                        JSONObject e = obj(es, i);
                        keys(e, "element", "name", "description", "w", "h", "items");
                        str(e, "name", 1, 40, false);
                        if (e.has("description")) str(e, "description", 0, 200, false);
                        num(need(e, "w"), 5, 400); num(need(e, "h"), 5, 400);
                        JSONArray its = arr(e, "items", 1, 200);
                        for (int k = 0; k < its.length(); k++) elementItem(obj(its, k));
                    }
                    break;
                }
                case PAPERS: {
                    keys(c, "content", "papers");
                    JSONArray ps = arr(c, "papers", 1, 20);
                    for (int i = 0; i < ps.length(); i++) paper(obj(ps, i));
                    break;
                }
                case PENS: {
                    keys(c, "content", "pens");
                    JSONArray ps = arr(c, "pens", 1, 30);
                    for (int i = 0; i < ps.length(); i++) {
                        JSONObject p = obj(ps, i);
                        keys(p, "pen", "name", "tool", "style", "color", "width");
                        str(p, "name", 1, 40, false);
                        String tool = oneOf(need(p, "tool"), PEN_TOOLS, "tool");
                        if (p.has("style")) {
                            oneOf(p.opt("style"), PEN_STYLES, "style");
                            if (!tool.equals("pen")) throw new Bad("«style» vale solo per tool \"pen\"");
                        }
                        color(need(p, "color"));
                        if (p.has("width")) num(p.opt("width"), 0.5, 60);
                    }
                    break;
                }
                default: throw new Bad("tipo sconosciuto");
            }
            return null;
        } catch (Bad b) {
            return b.getMessage();
        }
    }

    // ---------------------------------------------------------------- elementi, carte e penne

    static final String[] ITEM_KINDS = {"text", "line", "rect", "ellipse", "table"};
    static final String[] ALIGNS = {"left", "center", "right"};
    static final String[] FONTS = {"sans", "serif", "mono", "cursive", "condensed"};
    static final String[] ARROWS = {"none", "end", "both"};
    static final String[] PAPER_OPS = {"hlines", "vlines", "grid", "dots", "line", "rect", "circle", "text"};
    /** Colori delle carte che seguono la carta (chiari su carta scura): come le righe dei modelli di Tratto. */
    static final String[] PAPER_TOKENS = {"line", "strong", "faint", "red", "text", "title"};
    static final String[] PEN_TOOLS = {"pen", "highlighter"};
    /** Nello stesso ordine di Stroke.STYLE_NAMES. */
    static final String[] PEN_STYLES = {"ballpoint", "fountain", "brush", "marker", "pencil", "chalk", "rainbow", "galaxy", "glitter", "neon"};

    static int indexOf(String[] a, String v) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(v)) return i;
        return -1;
    }

    private static Object need(JSONObject o, String k) throws Bad {
        if (!o.has(k)) throw new Bad("manca «" + k + "»");
        return o.opt(k);
    }

    private static String oneOf(Object v, String[] allowed, String k) throws Bad {
        if (v instanceof String && indexOf(allowed, (String) v) >= 0) return (String) v;
        throw new Bad("valore di «" + k + "» non ammesso");
    }

    private static void bool(JSONObject o, String k) throws Bad {
        if (o.has(k) && !(o.opt(k) instanceof Boolean)) throw new Bad("«" + k + "» deve essere vero/falso");
    }

    /** Un oggetto di un elemento. Misure in millimetri, rispetto all'angolo in alto a sinistra dell'elemento. */
    private static void elementItem(JSONObject it) throws Bad {
        String kind = oneOf(need(it, "kind"), ITEM_KINDS, "kind");
        switch (kind) {
            case "text":
                keys(it, "item", "kind", "x", "y", "w", "text", "size", "color", "bold", "italic", "underline", "highlight", "align", "font");
                num(need(it, "x"), -500, 500); num(need(it, "y"), -500, 500); num(need(it, "w"), 5, 400);
                str(it, "text", 1, 500, true);
                if (it.has("size")) num(it.opt("size"), 1, 40);
                if (it.has("color")) color(it.opt("color"));
                for (String b : new String[]{"bold", "italic", "underline", "highlight"}) bool(it, b);
                if (it.has("align")) oneOf(it.opt("align"), ALIGNS, "align");
                if (it.has("font")) oneOf(it.opt("font"), FONTS, "font");
                break;
            case "line": {
                keys(it, "item", "kind", "points", "color", "width", "arrow", "highlighter", "closed");
                JSONArray ps = arr(it, "points", 4, 400);
                if (ps.length() % 2 != 0) throw new Bad("«points» deve avere un numero pari di valori (x, y, x, y…)");
                for (int i = 0; i < ps.length(); i++) num(ps.opt(i), -500, 500);
                strokeOpts(it);
                if (it.has("arrow")) oneOf(it.opt("arrow"), ARROWS, "arrow");
                bool(it, "closed");
                break;
            }
            case "rect":
            case "ellipse":
                if (kind.equals("rect")) keys(it, "item", "kind", "x", "y", "w", "h", "radius", "color", "width", "highlighter");
                else keys(it, "item", "kind", "x", "y", "w", "h", "color", "width", "highlighter");
                num(need(it, "x"), -500, 500); num(need(it, "y"), -500, 500);
                num(need(it, "w"), 0.5, 400); num(need(it, "h"), 0.5, 400);
                if (it.has("radius")) num(it.opt("radius"), 0, 200);
                strokeOpts(it);
                break;
            default: { // table
                keys(it, "item", "kind", "x", "y", "cols", "rows", "cells", "size", "color", "width", "header");
                num(need(it, "x"), -500, 500); num(need(it, "y"), -500, 500);
                JSONArray cs = arr(it, "cols", 1, 20), rs = arr(it, "rows", 1, 60);
                for (int i = 0; i < cs.length(); i++) num(cs.opt(i), 2, 400);
                for (int i = 0; i < rs.length(); i++) num(rs.opt(i), 2, 400);
                if (it.has("cells")) {
                    JSONArray rows = arr(it, "cells", 0, rs.length());
                    for (int r = 0; r < rows.length(); r++) {
                        if (!(rows.opt(r) instanceof JSONArray)) throw new Bad("«cells» deve essere un elenco di righe");
                        JSONArray row = rows.optJSONArray(r);
                        if (row.length() > cs.length()) throw new Bad("una riga di «cells» ha più celle che colonne");
                        for (int k = 0; k < row.length(); k++) {
                            if (!(row.opt(k) instanceof String)) throw new Bad("le celle devono essere testi");
                            JSONObject tmp = new JSONObject();
                            try { tmp.put("cell", row.opt(k)); } catch (org.json.JSONException e) { throw new Bad("cella non valida"); }
                            str(tmp, "cell", 0, 200, true);
                        }
                    }
                }
                if (it.has("size")) num(it.opt("size"), 1, 40);
                if (it.has("color")) color(it.opt("color"));
                if (it.has("width")) num(it.opt("width"), 0.05, 20);
                bool(it, "header");
            }
        }
    }

    private static void strokeOpts(JSONObject it) throws Bad {
        if (it.has("color")) color(it.opt("color"));
        if (it.has("width")) num(it.opt("width"), 0.05, 20);
        bool(it, "highlighter");
    }

    /** Colore di una carta: "#RRGGBB", "#AARRGGBB" o un nome che segue la carta (PAPER_TOKENS). */
    private static void paperColor(Object v) throws Bad {
        if (v instanceof String && indexOf(PAPER_TOKENS, (String) v) >= 0) return;
        color(v);
    }

    /** Una carta: disegni in millimetri; un valore negativo si misura dal bordo destro o inferiore. */
    private static void paper(JSONObject p) throws Bad {
        keys(p, "paper", "name", "description", "lines", "ops");
        str(p, "name", 1, 40, false);
        if (p.has("description")) str(p, "description", 0, 200, false);
        if (p.has("lines")) {
            if (!(p.opt("lines") instanceof JSONObject)) throw new Bad("«lines» deve essere un oggetto");
            JSONObject l = p.optJSONObject("lines");
            keys(l, "lines", "top", "step");
            num(need(l, "top"), 0, 300); num(need(l, "step"), 3, 50);
        }
        JSONArray ops = arr(p, "ops", 1, 200);
        for (int i = 0; i < ops.length(); i++) {
            JSONObject o = obj(ops, i);
            String op = oneOf(need(o, "op"), PAPER_OPS, "op");
            switch (op) {
                case "hlines": case "vlines": case "grid": case "dots":
                    if (op.equals("dots")) keys(o, "op", "op", "step", "top", "bottom", "left", "right", "color", "size");
                    else keys(o, "op", "op", "step", "top", "bottom", "left", "right", "color", "width", "dashed");
                    num(need(o, "step"), 1, 100);
                    for (String k : new String[]{"top", "bottom", "left", "right"}) if (o.has(k)) num(o.opt(k), 0, 300);
                    if (o.has("size")) num(o.opt("size"), 0.1, 3);
                    break;
                case "line":
                    keys(o, "op", "op", "x1", "y1", "x2", "y2", "color", "width", "dashed");
                    for (String k : new String[]{"x1", "y1", "x2", "y2"}) num(need(o, k), -300, 300);
                    break;
                case "rect":
                    keys(o, "op", "op", "x1", "y1", "x2", "y2", "radius", "fill", "color", "width", "dashed");
                    for (String k : new String[]{"x1", "y1", "x2", "y2"}) num(need(o, k), -300, 300);
                    if (o.has("radius")) num(o.opt("radius"), 0, 100);
                    if (o.has("fill")) paperColor(o.opt("fill"));
                    break;
                case "circle":
                    keys(o, "op", "op", "cx", "cy", "r", "fill", "color", "width", "dashed");
                    num(need(o, "cx"), -300, 300); num(need(o, "cy"), -300, 300); num(need(o, "r"), 0.5, 300);
                    if (o.has("fill")) paperColor(o.opt("fill"));
                    break;
                default: // text
                    keys(o, "op", "op", "x", "y", "text", "size", "align", "bold", "color");
                    num(need(o, "x"), -300, 300); num(need(o, "y"), -300, 300);
                    str(o, "text", 1, 80, false);
                    if (o.has("size")) num(o.opt("size"), 1, 20);
                    if (o.has("align")) oneOf(o.opt("align"), ALIGNS, "align");
                    bool(o, "bold");
            }
            if (o.has("color")) paperColor(o.opt("color"));
            if (o.has("width")) num(o.opt("width"), 0.05, 3);
            bool(o, "dashed");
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
