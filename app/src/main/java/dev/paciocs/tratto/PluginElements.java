package dev.paciocs.tratto;

import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Elementi dei plugin (tipo "elements"): tabelle, checklist, riquadri, frecce, timbri… descritti in millimetri.
 * Diventano oggetti normali della nota (tratti a spessore costante e caselle di testo): si spostano, si colorano,
 * si cancellano e si esportano come tutto il resto, e non dipendono più dal plugin.
 */
public final class PluginElements {
    private PluginElements() {}

    private static final float MM = Page.MM;
    /** Distanza massima fra due punti di un tratto (unità pagina). */
    private static final float GAP = 4f;

    /** Oggetti pronti in coordinate locali (unità pagina, angolo in alto a sinistra in 0,0) e ingombro w × h. */
    public static final class Built {
        public final ArrayList<Item> items = new ArrayList<>();
        public float w, h;
    }

    /** ink = colore usato quando l'elemento non ne indica uno (il colore della penna in uso). */
    public static Built build(JSONObject e, int ink) {
        Built b = new Built();
        b.w = (float) e.optDouble("w", 50) * MM;
        b.h = (float) e.optDouble("h", 30) * MM;
        JSONArray its = e.optJSONArray("items");
        if (its != null) for (int i = 0; i < its.length(); i++) {
            JSONObject it = its.optJSONObject(i);
            if (it == null) continue;
            try { item(b.items, it, ink); } catch (RuntimeException ignored) { }
        }
        return b;
    }

    private static float mm(JSONObject o, String k, double def) { return (float) o.optDouble(k, def) * MM; }

    private static int color(JSONObject o, String k, int def) {
        return o.has(k) ? Diagram.parseColor(o.optString(k), def) : def;
    }

    private static void item(List<Item> out, JSONObject it, int ink) {
        switch (it.optString("kind")) {
            case "text": out.add(text(it, mm(it, "x", 0), mm(it, "y", 0), mm(it, "w", 50), it.optString("text"), ink)); break;
            case "line": {
                JSONArray a = it.optJSONArray("points");
                float[] p = new float[a.length()];
                for (int i = 0; i < p.length; i++) p[i] = (float) a.optDouble(i) * MM;
                Stroke s = stroke(it, ink);
                polyline(s, p, it.optBoolean("closed", false));
                String arrow = it.optString("arrow", "none");
                if (!arrow.equals("none") && p.length >= 4) {
                    float head = Math.max(3 * MM, s.width * 4);
                    Stroke h1 = stroke(it, ink);
                    arrowHead(h1, p[p.length - 4], p[p.length - 3], p[p.length - 2], p[p.length - 1], head);
                    out.add(s);
                    out.add(h1);
                    if (arrow.equals("both")) {
                        Stroke h2 = stroke(it, ink);
                        arrowHead(h2, p[2], p[3], p[0], p[1], head);
                        out.add(h2);
                    }
                    return;
                }
                out.add(s);
                break;
            }
            case "rect": {
                RectF r = new RectF(mm(it, "x", 0), mm(it, "y", 0), 0, 0);
                r.right = r.left + mm(it, "w", 10);
                r.bottom = r.top + mm(it, "h", 10);
                Path path = new Path();
                float rad = mm(it, "radius", 0);
                if (rad > 0) path.addRoundRect(r, rad, rad, Path.Direction.CW); else path.addRect(r, Path.Direction.CW);
                out.add(fromPath(stroke(it, ink), path));
                break;
            }
            case "ellipse": {
                RectF r = new RectF(mm(it, "x", 0), mm(it, "y", 0), 0, 0);
                r.right = r.left + mm(it, "w", 10);
                r.bottom = r.top + mm(it, "h", 10);
                Path path = new Path();
                path.addOval(r, Path.Direction.CW);
                out.add(fromPath(stroke(it, ink), path));
                break;
            }
            case "table": table(out, it, ink); break;
        }
    }

    private static TextItem text(JSONObject it, float x, float y, float w, String s, int ink) {
        TextItem t = new TextItem();
        t.x = x; t.y = y; t.w = Math.max(10, w);
        t.text = s;
        t.size = mm(it, "size", 4.5);
        t.color = color(it, "color", ink);
        int st = 0;
        if (it.optBoolean("bold", false)) st |= TextItem.BOLD;
        if (it.optBoolean("italic", false)) st |= TextItem.ITALIC;
        if (it.optBoolean("underline", false)) st |= TextItem.UNDERLINE;
        if (it.optBoolean("highlight", false)) st |= TextItem.HIGHLIGHT;
        st |= Math.max(0, Plugins.indexOf(Plugins.ALIGNS, it.optString("align", "left"))) << TextItem.ALIGN_SHIFT;
        st |= Math.max(0, Plugins.indexOf(Plugins.FONTS, it.optString("font", "sans"))) << 8;
        t.style = st;
        return t;
    }

    private static Stroke stroke(JSONObject it, int ink) {
        Stroke s = new Stroke();
        boolean hl = it.optBoolean("highlighter", false);
        s.tool = hl ? Stroke.HIGHLIGHTER : Stroke.PEN;
        s.style = Stroke.BALLPOINT;
        s.uniform = true;
        s.color = color(it, "color", hl ? 0xFFFFD54F : ink);
        s.width = Math.max(0.3f, mm(it, "width", hl ? 5 : 0.5));
        return s;
    }

    /** Spezzata con i punti abbastanza fitti (come i tratti scritti a mano). */
    private static void polyline(Stroke s, float[] p, boolean closed) {
        int n = p.length / 2;
        s.add(p[0], p[1], 0.5f);
        for (int i = 1; i <= n - (closed ? 0 : 1); i++) {
            int k = i % n;
            segment(s, p[(i - 1) * 2], p[(i - 1) * 2 + 1], p[k * 2], p[k * 2 + 1]);
        }
    }

    private static void segment(Stroke s, float x0, float y0, float x1, float y1) {
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(x1 - x0, y1 - y0) / GAP));
        for (int i = 1; i <= steps; i++) s.add(x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps, 0.5f);
    }

    /** Punta di freccia in (x1, y1), nella direzione da (x0, y0): un solo tratto ali-punta-ala. */
    private static void arrowHead(Stroke s, float x0, float y0, float x1, float y1, float len) {
        double a = Math.atan2(y1 - y0, x1 - x0), w = Math.toRadians(28);
        float ax = x1 - len * (float) Math.cos(a - w), ay = y1 - len * (float) Math.sin(a - w);
        float bx = x1 - len * (float) Math.cos(a + w), by = y1 - len * (float) Math.sin(a + w);
        s.add(ax, ay, 0.5f);
        segment(s, ax, ay, x1, y1);
        segment(s, x1, y1, bx, by);
    }

    private static Stroke fromPath(Stroke s, Path path) {
        PathMeasure pm = new PathMeasure(path, false);
        float[] pos = new float[2];
        do {
            float len = pm.getLength();
            if (len <= 0) continue;
            int steps = Math.max(8, (int) Math.ceil(len / GAP));
            for (int i = 0; i <= steps; i++) { pm.getPosTan(len * i / steps, pos, null); s.add(pos[0], pos[1], 0.5f); }
        } while (pm.nextContour());
        return s;
    }

    /** Tabella: una linea per ogni bordo (si cancellano e si spostano una per una) e una casella di testo per cella piena. */
    private static void table(List<Item> out, JSONObject it, int ink) {
        float x = mm(it, "x", 0), y = mm(it, "y", 0);
        JSONArray cs = it.optJSONArray("cols"), rs = it.optJSONArray("rows");
        float[] cx = new float[cs.length() + 1], ry = new float[rs.length() + 1];
        cx[0] = x; ry[0] = y;
        for (int i = 0; i < cs.length(); i++) cx[i + 1] = cx[i] + (float) cs.optDouble(i) * MM;
        for (int i = 0; i < rs.length(); i++) ry[i + 1] = ry[i] + (float) rs.optDouble(i) * MM;
        JSONObject lineOpts = new JSONObject();
        try {
            if (it.has("color")) lineOpts.put("color", it.optString("color"));
            if (it.has("width")) lineOpts.put("width", it.optDouble("width"));
        } catch (org.json.JSONException ignored) { }
        for (float yy : ry) { Stroke s = stroke(lineOpts, ink); polyline(s, new float[]{cx[0], yy, cx[cx.length - 1], yy}, false); out.add(s); }
        for (float xx : cx) { Stroke s = stroke(lineOpts, ink); polyline(s, new float[]{xx, ry[0], xx, ry[ry.length - 1]}, false); out.add(s); }
        JSONArray cells = it.optJSONArray("cells");
        if (cells == null) return;
        boolean header = it.optBoolean("header", false);
        for (int r = 0; r < Math.min(cells.length(), rs.length()); r++) {
            JSONArray row = cells.optJSONArray(r);
            if (row == null) continue;
            float rowH = ry[r + 1] - ry[r];
            for (int k = 0; k < Math.min(row.length(), cs.length()); k++) {
                String s = row.optString(k, "");
                if (s.trim().isEmpty()) continue;
                JSONObject o = new JSONObject();
                try {
                    o.put("size", it.has("size") ? it.optDouble("size") : Math.min(4.5, rowH / MM * 0.5));
                    if (it.has("color")) o.put("color", it.optString("color"));
                    o.put("bold", header && r == 0);
                } catch (org.json.JSONException ignored) { }
                float pad = 1.5f * MM;
                TextItem t = text(o, cx[k] + pad, ry[r], cx[k + 1] - cx[k] - 2 * pad, s, ink);
                // centrata in altezza nella riga (se ci sta)
                float th = t.bounds().height();
                t.y = ry[r] + Math.max(0, (rowH - th) / 2f);
                out.add(t);
            }
        }
    }
}
