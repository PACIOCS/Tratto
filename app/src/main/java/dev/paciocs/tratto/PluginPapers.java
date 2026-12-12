package dev.paciocs.tratto;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Carte dei plugin (tipo "papers"): modelli di pagina descritti con righe, quadretti, puntini, linee, riquadri e scritte.
 *
 * Una carta ha un numero di modello fisso (bit 30 acceso, il resto viene dall'id del plugin e dal nome della carta),
 * salvato in Page.template come i modelli di Tratto: il formato delle note non cambia. Le carte usate da una nota
 * vengono copiate in «carte.json» nella sua cartella, così la nota si vede uguale anche senza il plugin
 * (su un altro tablet, dopo un ripristino o se il plugin viene tolto).
 */
public final class PluginPapers {
    private PluginPapers() {}

    static final int FLAG = 0x40000000;
    public static final String FILE = "carte.json";

    public static boolean is(int template) { return template >= FLAG; }

    public static final class Spec {
        public int id;
        public String plugin, source, name;
        public JSONObject json;
        /** false se il plugin è spento: la carta si disegna ma non si propone. */
        boolean offered = true;

        static Spec of(String pluginId, String pluginName, JSONObject paper) {
            Spec s = new Spec();
            s.plugin = pluginId;
            s.source = pluginName;
            s.name = paper.optString("name");
            s.json = paper;
            s.id = FLAG | ((pluginId + "/" + s.name).hashCode() & 0x3FFFFFFF);
            return s;
        }
    }

    private static final Map<Integer, Spec> byId = new HashMap<>();
    private static List<Spec> installed = new ArrayList<>();

    static synchronized void setInstalled(List<Spec> specs) {
        installed = specs;
        for (Spec s : specs) byId.put(s.id, s);
    }

    static synchronized Spec get(int id) { return byId.get(id); }

    /** Carte da proporre nella scelta della carta (plugin installati e accesi). */
    public static synchronized List<Spec> offered() {
        ArrayList<Spec> out = new ArrayList<>();
        for (Spec s : installed) if (s.offered) out.add(s);
        return out;
    }

    public static String name(int id) {
        Spec s = get(id);
        return s == null ? "Carta di un plugin" : s.name;
    }

    /** Righe su cui appoggiare il testo: {prima riga, passo} in unità pagina, oppure null. */
    public static float[] lines(int id) {
        Spec s = get(id);
        JSONObject l = s == null ? null : s.json.optJSONObject("lines");
        if (l == null) return null;
        return new float[]{(float) l.optDouble("top", 0) * Page.MM, (float) l.optDouble("step", 8) * Page.MM};
    }

    // ================================================================ nella nota

    /** Legge le carte copiate nella cartella della nota (quelle già note restano come sono). */
    public static void loadFromNote(File dir) {
        File f = new File(dir, FILE);
        if (!f.exists()) return;
        try {
            JSONArray a = new JSONObject(NoteStore.readText(f)).optJSONArray("papers");
            if (a == null) return;
            synchronized (PluginPapers.class) {
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    JSONObject p = o == null ? null : o.optJSONObject("paper");
                    if (p == null || !Plugins.validPaper(p)) continue;
                    Spec s = Spec.of(o.optString("plugin"), o.optString("source"), p);
                    if (s.id != o.optInt("id", -1)) continue;
                    if (!byId.containsKey(s.id)) byId.put(s.id, s);
                }
            }
        } catch (Exception ignored) { }
    }

    /** Contenuto di carte.json per le carte usate dalla nota, oppure null se non ne usa. */
    static String jsonFor(Note n) {
        Set<Integer> ids = new LinkedHashSet<>();
        if (is(n.template)) ids.add(n.template);
        if (n.pages != null) for (Page p : n.pages) if (is(p.template)) ids.add(p.template);
        if (ids.isEmpty()) return null;
        try {
            JSONArray a = new JSONArray();
            for (int id : ids) {
                Spec s = get(id);
                if (s == null) continue;
                a.put(new JSONObject().put("id", s.id).put("plugin", s.plugin).put("source", s.source).put("paper", s.json));
            }
            return a.length() == 0 ? null : new JSONObject().put("papers", a).toString();
        } catch (org.json.JSONException e) { return null; }
    }

    // ================================================================ disegno

    private static final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF tmp = new RectF();
    private static final Typeface REG = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface MED = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final float MM = Page.MM;

    /** Colore: "#RRGGBB" / "#AARRGGBB" oppure un nome che segue la carta (chiaro su carta scura). */
    private static int color(String v, String def, int paper) {
        if (v == null || v.isEmpty()) v = def;
        int tok = Plugins.indexOf(Plugins.PAPER_TOKENS, v);
        return tok >= 0 ? Templates.token(tok, paper) : Diagram.parseColor(v, Templates.token(0, paper));
    }

    /** mm → unità pagina; i valori negativi si misurano dal bordo opposto; sempre dentro la pagina. */
    private static float pos(JSONObject o, String k, float size) {
        float v = (float) o.optDouble(k, 0) * MM;
        if (v < 0) v = size + v;
        return Math.max(0, Math.min(size, v));
    }

    private static void pen(JSONObject o, int paper) {
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.BUTT);
        line.setColor(color(o.optString("color"), "line", paper));
        line.setStrokeWidth((float) o.optDouble("width", 0.25) * MM * Templates.strokeBoost);
        line.setPathEffect(o.optBoolean("dashed", false) ? new DashPathEffect(new float[]{2 * MM, 1.5f * MM}, 0) : null);
    }

    static synchronized void draw(Canvas c, int id, float w, float h, int paper) {
        Spec s = get(id);
        if (s == null) return;
        JSONArray ops = s.json.optJSONArray("ops");
        if (ops == null) return;
        for (int i = 0; i < ops.length(); i++) {
            JSONObject o = ops.optJSONObject(i);
            if (o == null) continue;
            try { op(c, o, w, h, paper); } catch (RuntimeException ignored) { }
        }
        line.setPathEffect(null);
    }

    private static void op(Canvas c, JSONObject o, float w, float h, int paper) {
        String op = o.optString("op");
        switch (op) {
            case "hlines": case "vlines": case "grid": case "dots": {
                float step = Math.max(1, (float) o.optDouble("step", 8)) * MM;
                float l = (float) o.optDouble("left", 0) * MM, r = w - (float) o.optDouble("right", 0) * MM;
                float t = (float) o.optDouble("top", 0) * MM, b = h - (float) o.optDouble("bottom", 0) * MM;
                if (r <= l || b <= t) return;
                // da molto lontano non serve disegnare migliaia di righe
                while ((b - t) / step > 1500 || (r - l) / step > 1500) step *= 2;
                if (op.equals("dots")) {
                    fill.setStyle(Paint.Style.FILL);
                    fill.setColor(color(o.optString("color"), "strong", paper));
                    float rad = (float) o.optDouble("size", 0.3) * MM;
                    for (float y = t; y <= b + 0.01f; y += step)
                        for (float x = l; x <= r + 0.01f; x += step) c.drawCircle(x, y, rad, fill);
                    return;
                }
                pen(o, paper);
                if (!op.equals("vlines")) for (float y = t; y <= b + 0.01f; y += step) c.drawLine(l, y, r, y, line);
                if (!op.equals("hlines")) for (float x = l; x <= r + 0.01f; x += step) c.drawLine(x, t, x, b, line);
                return;
            }
            case "line":
                pen(o, paper);
                c.drawLine(pos(o, "x1", w), pos(o, "y1", h), pos(o, "x2", w), pos(o, "y2", h), line);
                return;
            case "rect": {
                tmp.set(pos(o, "x1", w), pos(o, "y1", h), pos(o, "x2", w), pos(o, "y2", h));
                tmp.sort();
                float rad = (float) o.optDouble("radius", 0) * MM;
                if (o.has("fill")) {
                    fill.setStyle(Paint.Style.FILL);
                    fill.setColor(color(o.optString("fill"), "faint", paper));
                    c.drawRoundRect(tmp, rad, rad, fill);
                }
                if (!o.has("fill") || o.has("color") || o.has("width")) { pen(o, paper); c.drawRoundRect(tmp, rad, rad, line); }
                return;
            }
            case "circle": {
                float cx = pos(o, "cx", w), cy = pos(o, "cy", h), r = (float) o.optDouble("r", 5) * MM;
                if (o.has("fill")) {
                    fill.setStyle(Paint.Style.FILL);
                    fill.setColor(color(o.optString("fill"), "faint", paper));
                    c.drawCircle(cx, cy, r, fill);
                }
                if (!o.has("fill") || o.has("color") || o.has("width")) { pen(o, paper); c.drawCircle(cx, cy, r, line); }
                return;
            }
            case "text": {
                txt.setTextSize((float) o.optDouble("size", 3.2) * MM);
                txt.setTypeface(o.optBoolean("bold", false) ? MED : REG);
                String a = o.optString("align", "left");
                txt.setTextAlign(a.equals("center") ? Paint.Align.CENTER : a.equals("right") ? Paint.Align.RIGHT : Paint.Align.LEFT);
                txt.setColor(color(o.optString("color"), "text", paper));
                c.drawText(o.optString("text"), pos(o, "x", w), pos(o, "y", h), txt);
            }
        }
    }
}
