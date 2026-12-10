package dev.paciocs.tratto;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Mappa (concettuale, mentale, diagramma di flusso, linea del tempo): blocchi collegati da frecce.
 * Si salva come JSON accanto alla nota (diagram_ID.json) e compare sulla pagina come immagine (diagram_ID_N.png),
 * così le note restano leggibili anche dalle versioni che non conoscono le mappe (e dall'app per iPad).
 * Lo stesso formato JSON è usato dai plugin («diagram-templates») e dalle risposte dell'IA.
 */
public final class Diagram {

    public static final String[] SHAPES = {"rect", "round", "pill", "ellipse", "circle", "diamond", "hexagon", "parallelogram", "cloud", "note"};
    public static final String[] SHAPE_NAMES = {"Rettangolo", "Arrotondato", "Pillola", "Ellisse", "Cerchio", "Rombo", "Esagono",
            "Parallelogramma", "Nuvola", "Foglietto"};
    public static final String[] LAYOUTS = {"tree", "lr", "radial", "flow", "timeline", "free"};
    public static final String[] LAYOUT_NAMES = {"Albero dall'alto", "Albero da sinistra", "Mappa mentale (a raggiera)",
            "Diagramma di flusso", "Linea del tempo", "Libera"};
    public static final String[] EDGE_STYLES = {"arrow", "line", "dashed", "double"};
    public static final String[] EDGE_NAMES = {"Freccia", "Linea", "Tratteggiata", "Doppia freccia"};

    /** Colori per livello (dal centro verso l'esterno): tinte morbide per il fondo, scure per bordo e testo. */
    public static final int[][] LEVEL_COLORS = {
            {0xFF1E63C4, 0xFF1E63C4, 0xFFFFFFFF},
            {0xFFE3EEFD, 0xFF3D7BD6, 0xFF14284B},
            {0xFFE6F5EA, 0xFF3F9B5A, 0xFF173B22},
            {0xFFFFF3DC, 0xFFCC8A1B, 0xFF4A3205},
            {0xFFF6E8FA, 0xFF9A55B5, 0xFF3A1747},
            {0xFFFDE8E6, 0xFFD0574B, 0xFF4D1712},
    };

    public static final class Node {
        public String id;
        public String text = "";
        public String shape = "round";
        public int fill = 0xFFFFFFFF, stroke = 0xFF3D7BD6, textColor = 0xFF1B1B1F;
        public float x, y, w, h;
        public boolean bold;
        /** Posizione già decisa (se false la disposizione automatica la calcola). */
        public boolean placed;

        public RectF rect() { return new RectF(x, y, x + w, y + h); }
        public float cx() { return x + w / 2; }
        public float cy() { return y + h / 2; }

        Node copy() {
            Node n = new Node();
            n.id = id; n.text = text; n.shape = shape; n.fill = fill; n.stroke = stroke; n.textColor = textColor;
            n.x = x; n.y = y; n.w = w; n.h = h; n.bold = bold; n.placed = placed;
            return n;
        }
    }

    public static final class Edge {
        public String from, to, label = "", style = "arrow";
        Edge copy() { Edge e = new Edge(); e.from = from; e.to = to; e.label = label; e.style = style; return e; }
    }

    public String id;
    public final ArrayList<Node> nodes = new ArrayList<>();
    public final ArrayList<Edge> edges = new ArrayList<>();
    public String layout = "tree";
    /** Testo ad alta leggibilità (per DSA): carattere senza grazie più grande e righe più distanziate. */
    public boolean readable = true;
    /** Tutto in maiuscolo (stampato maiuscolo, utile per chi legge meglio così). */
    public boolean upper = false;
    /** Grandezza del testo in unità della mappa. */
    public float textSize = 22;

    // ================================================================ modello

    public Node node(String id) {
        for (Node n : nodes) if (n.id.equals(id)) return n;
        return null;
    }

    public String newId() {
        int i = nodes.size() + 1;
        while (node("n" + i) != null) i++;
        return "n" + i;
    }

    public Node addNode(String text, String shape) {
        Node n = new Node();
        n.id = newId();
        n.text = text == null ? "" : text;
        if (shape != null) n.shape = shape;
        nodes.add(n);
        fit(n);
        return n;
    }

    public Edge connect(String from, String to) {
        for (Edge e : edges) if (e.from.equals(from) && e.to.equals(to)) return e;
        Edge e = new Edge();
        e.from = from; e.to = to;
        edges.add(e);
        return e;
    }

    public void remove(Node n) {
        nodes.remove(n);
        edges.removeIf(e -> e.from.equals(n.id) || e.to.equals(n.id));
    }

    public List<Node> children(Node n) {
        ArrayList<Node> out = new ArrayList<>();
        for (Edge e : edges) if (e.from.equals(n.id)) { Node c = node(e.to); if (c != null) out.add(c); }
        return out;
    }

    public Node parent(Node n) {
        for (Edge e : edges) if (e.to.equals(n.id)) return node(e.from);
        return null;
    }

    /** Radici: nodi senza frecce entranti (se è tutto un ciclo, il primo). */
    public List<Node> roots() {
        HashSet<String> has = new HashSet<>();
        for (Edge e : edges) has.add(e.to);
        ArrayList<Node> out = new ArrayList<>();
        for (Node n : nodes) if (!has.contains(n.id)) out.add(n);
        if (out.isEmpty() && !nodes.isEmpty()) out.add(nodes.get(0));
        return out;
    }

    /** Livello di ogni nodo (distanza dalla radice), per i colori e la lettura. */
    public Map<String, Integer> levels() {
        HashMap<String, Integer> lv = new HashMap<>();
        ArrayDeque<Node> q = new ArrayDeque<>();
        for (Node r : roots()) { lv.put(r.id, 0); q.add(r); }
        while (!q.isEmpty()) {
            Node n = q.poll();
            int l = lv.get(n.id);
            for (Node c : children(n)) if (!lv.containsKey(c.id)) { lv.put(c.id, l + 1); q.add(c); }
        }
        for (Node n : nodes) if (!lv.containsKey(n.id)) lv.put(n.id, 0);
        return lv;
    }

    /** Ordine di lettura: dalla radice, ramo per ramo (come si legge una mappa). */
    public List<Node> readingOrder() {
        ArrayList<Node> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Node r : roots()) visit(r, out, seen);
        for (Node n : nodes) if (seen.add(n.id)) out.add(n);
        return out;
    }

    private void visit(Node n, List<Node> out, HashSet<String> seen) {
        if (!seen.add(n.id)) return;
        out.add(n);
        for (Node c : children(n)) visit(c, out, seen);
    }

    /** Colora i blocchi per livello (centro, rami, sotto-rami…). */
    public void colorByLevel() {
        Map<String, Integer> lv = levels();
        for (Node n : nodes) {
            int[] c = LEVEL_COLORS[Math.min(LEVEL_COLORS.length - 1, lv.get(n.id))];
            n.fill = c[0]; n.stroke = c[1]; n.textColor = c[2];
            n.bold = lv.get(n.id) <= 1;
        }
    }

    public Diagram copy() {
        Diagram d = new Diagram();
        d.id = id; d.layout = layout; d.readable = readable; d.upper = upper; d.textSize = textSize;
        for (Node n : nodes) d.nodes.add(n.copy());
        for (Edge e : edges) d.edges.add(e.copy());
        return d;
    }

    // ================================================================ testo e misure

    private static final TextPaint TP = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private static final Typeface READABLE = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface READABLE_BOLD = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    public String shown(Node n) { return upper ? n.text.toUpperCase(Locale.ITALIAN) : n.text; }

    private TextPaint paintFor(Node n) {
        TP.setTextSize(textSize);
        TP.setTypeface(n.bold ? (readable ? READABLE_BOLD : Typeface.DEFAULT_BOLD) : (readable ? READABLE : Typeface.DEFAULT));
        TP.setLetterSpacing(readable ? 0.04f : 0f);
        TP.setColor(n.textColor);
        return TP;
    }

    private StaticLayout layoutText(Node n, float width) {
        String t = shown(n);
        if (t.isEmpty()) t = " ";
        TextPaint tp = paintFor(n);
        return StaticLayout.Builder.obtain(t, 0, t.length(), tp, Math.max(10, (int) width))
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0, readable ? 1.25f : 1.05f)
                .setIncludePad(false)
                .build();
    }

    /** Spazio in più che le forme non rettangolari richiedono intorno al testo. */
    private static float[] pad(String shape) {
        switch (shape) {
            case "diamond": return new float[]{1.9f, 1.9f};
            case "ellipse": case "cloud": return new float[]{1.42f, 1.5f};
            case "circle": return new float[]{1.42f, 1.42f};
            case "hexagon": return new float[]{1.3f, 1.15f};
            case "parallelogram": return new float[]{1.3f, 1.1f};
            default: return new float[]{1f, 1f};
        }
    }

    /** Dimensiona il blocco sul suo testo (larghezza massima 320). */
    public void fit(Node n) {
        float max = 300;
        float want = 0;
        TextPaint tp = paintFor(n);
        for (String line : shown(n).split("\n")) want = Math.max(want, tp.measureText(line));
        float tw = Math.min(max, Math.max(90, want + 4));
        StaticLayout l = layoutText(n, tw);
        float[] k = pad(n.shape);
        n.w = (tw + 36) * k[0];
        n.h = Math.max(56, (l.getHeight() + 28) * k[1]);
        if (n.shape.equals("circle")) { float s = Math.max(n.w, n.h); n.w = s; n.h = s; }
    }

    public void fitAll() { for (Node n : nodes) fit(n); }

    // ================================================================ disposizione automatica

    private static final float GAP_X = 44, GAP_Y = 90;

    /** Dispone i blocchi secondo layout (i nodi «placed» restano dove sono solo nella disposizione libera). */
    public void autoLayout() {
        fitAll();
        if (nodes.isEmpty()) return;
        switch (layout) {
            case "free": layoutFree(); break;
            case "radial": layoutRadial(); break;
            case "timeline": layoutTimeline(); break;
            case "lr": layoutTree(true); break;
            default: layoutTree(false); break;
        }
        for (Node n : nodes) n.placed = true;
    }

    /** Disposizione libera: solo i blocchi nuovi vengono messi vicino al genitore. */
    private void layoutFree() {
        float y = 0;
        for (Node n : nodes) {
            if (n.placed) continue;
            Node p = parent(n);
            if (p != null && p.placed) {
                int k = children(p).indexOf(n);
                n.x = p.cx() - n.w / 2 + (k - (children(p).size() - 1) / 2f) * (n.w + GAP_X);
                n.y = p.y + p.h + GAP_Y;
            } else { n.x = 0; n.y = y; }
            y = Math.max(y, n.y + n.h + GAP_Y);
            n.placed = true;
        }
    }

    /** Albero (spanning tree in ampiezza): ogni sotto-albero occupa lo spazio dei suoi figli. */
    private void layoutTree(boolean horizontal) {
        HashMap<String, List<Node>> kids = spanning();
        HashMap<String, Float> span = new HashMap<>();
        for (Node r : roots()) measureSpan(r, kids, span, horizontal);
        float off = 0;
        for (Node r : roots()) {
            place(r, kids, span, horizontal, off, 0);
            off += span.get(r.id) + GAP_X * 2;
        }
        // nodi irraggiungibili (non dovrebbero esserci): in fondo
        HashSet<String> done = new HashSet<>(span.keySet());
        for (Node n : nodes) if (!done.contains(n.id)) {
            if (horizontal) { n.x = 0; n.y = off; off += n.h + GAP_X; }
            else { n.x = off; n.y = 0; off += n.w + GAP_X; }
        }
    }

    private HashMap<String, List<Node>> spanning() {
        HashMap<String, List<Node>> kids = new HashMap<>();
        HashSet<String> seen = new HashSet<>();
        ArrayDeque<Node> q = new ArrayDeque<>();
        for (Node r : roots()) { seen.add(r.id); q.add(r); }
        while (!q.isEmpty()) {
            Node n = q.poll();
            ArrayList<Node> ks = new ArrayList<>();
            for (Node c : children(n)) if (seen.add(c.id)) { ks.add(c); q.add(c); }
            kids.put(n.id, ks);
        }
        return kids;
    }

    private float measureSpan(Node n, HashMap<String, List<Node>> kids, HashMap<String, Float> span, boolean hor) {
        float own = hor ? n.h : n.w;
        List<Node> ks = kids.get(n.id);
        float sum = 0;
        if (ks != null) for (int i = 0; i < ks.size(); i++) sum += measureSpan(ks.get(i), kids, span, hor) + (i > 0 ? GAP_X : 0);
        float s = Math.max(own, sum);
        span.put(n.id, s);
        return s;
    }

    private void place(Node n, HashMap<String, List<Node>> kids, HashMap<String, Float> span, boolean hor, float off, float depth) {
        float s = span.get(n.id);
        if (hor) { n.y = off + (s - n.h) / 2; n.x = depth; }
        else { n.x = off + (s - n.w) / 2; n.y = depth; }
        List<Node> ks = kids.get(n.id);
        if (ks == null || ks.isEmpty()) return;
        float sum = 0;
        for (int i = 0; i < ks.size(); i++) sum += span.get(ks.get(i).id) + (i > 0 ? GAP_X : 0);
        float o = off + (s - sum) / 2;
        // i figli partono dopo il blocco più grande dello stesso livello (righe allineate)
        float next = depth + (hor ? maxOwn(n, kids, true) + GAP_Y * 1.3f : maxOwn(n, kids, false) + GAP_Y);
        for (Node c : ks) {
            place(c, kids, span, hor, o, next);
            o += span.get(c.id) + GAP_X;
        }
    }

    /** Larghezza/altezza del nodo (per allineare il livello successivo). */
    private float maxOwn(Node n, HashMap<String, List<Node>> kids, boolean hor) {
        return hor ? n.w : n.h;
    }

    /** Mappa mentale: radice al centro, rami tutt'intorno, spazio proporzionale alle foglie. */
    private void layoutRadial() {
        HashMap<String, List<Node>> kids = spanning();
        List<Node> rs = roots();
        Node root = rs.get(0);
        // più radici: le altre diventano rami di un centro immaginario (la prima)
        HashMap<String, Integer> leaves = new HashMap<>();
        countLeaves(root, kids, leaves);
        root.x = -root.w / 2; root.y = -root.h / 2;
        List<Node> first = new ArrayList<>(kids.get(root.id) == null ? new ArrayList<>() : kids.get(root.id));
        for (int i = 1; i < rs.size(); i++) { first.add(rs.get(i)); countLeaves(rs.get(i), kids, leaves); }
        int total = 0;
        for (Node c : first) total += leaves.get(c.id);
        double a = -Math.PI / 2;
        for (Node c : first) {
            double sweep = 2 * Math.PI * leaves.get(c.id) / Math.max(1, total);
            placeRadial(c, kids, leaves, a, a + sweep, 1);
            a += sweep;
        }
    }

    private int countLeaves(Node n, HashMap<String, List<Node>> kids, HashMap<String, Integer> leaves) {
        List<Node> ks = kids.get(n.id);
        int c = 0;
        if (ks != null) for (Node k : ks) c += countLeaves(k, kids, leaves);
        c = Math.max(1, c);
        leaves.put(n.id, c);
        return c;
    }

    private void placeRadial(Node n, HashMap<String, List<Node>> kids, HashMap<String, Integer> leaves, double a0, double a1, int depth) {
        double a = (a0 + a1) / 2;
        float r = 230 + (depth - 1) * 250;
        // raggio abbastanza grande perché i fratelli non si sovrappongano
        double arc = Math.max(0.0001, a1 - a0);
        r = (float) Math.max(r, (n.w + GAP_X) / arc * 0.9);
        n.x = (float) (Math.cos(a) * r) - n.w / 2;
        n.y = (float) (Math.sin(a) * r * 0.82) - n.h / 2;
        List<Node> ks = kids.get(n.id);
        if (ks == null || ks.isEmpty()) return;
        int tot = 0;
        for (Node k : ks) tot += leaves.get(k.id);
        double s = a0;
        for (Node k : ks) {
            double sw = (a1 - a0) * leaves.get(k.id) / Math.max(1, tot);
            placeRadial(k, kids, leaves, s, s + sw, depth + 1);
            s += sw;
        }
    }

    /** Linea del tempo: in ordine di lettura, alternati sopra e sotto una linea orizzontale. */
    private void layoutTimeline() {
        List<Node> order = readingOrder();
        float x = 0;
        for (int i = 0; i < order.size(); i++) {
            Node n = order.get(i);
            n.x = x;
            n.y = (i % 2 == 0) ? -n.h - 50 : 50;
            x += Math.max(n.w * 0.62f, 150) + GAP_X;
        }
    }

    // ================================================================ disegno

    private static final Paint FILL = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint LINE = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final DashPathEffect DASH = new DashPathEffect(new float[]{10, 8}, 0);

    static {
        FILL.setStyle(Paint.Style.FILL);
        LINE.setStyle(Paint.Style.STROKE);
        LINE.setStrokeCap(Paint.Cap.ROUND);
        LINE.setStrokeJoin(Paint.Join.ROUND);
    }

    public RectF bounds() {
        if (nodes.isEmpty()) return new RectF(0, 0, 400, 300);
        RectF r = null;
        for (Node n : nodes) { if (r == null) r = n.rect(); else r.union(n.rect()); }
        if ("timeline".equals(layout)) r.union(r.left, 0);
        for (Edge e : edges) {
            if (e.label.isEmpty()) continue;
            Node a = node(e.from), b = node(e.to);
            if (a != null && b != null) r.union((a.cx() + b.cx()) / 2, (a.cy() + b.cy()) / 2);
        }
        return r;
    }

    /** Disegna la mappa (coordinate della mappa). highlight = id del nodo evidenziato (lettura, selezione) o null. */
    public synchronized void draw(Canvas c, String selected, String reading) {
        if ("timeline".equals(layout) && !nodes.isEmpty()) {
            RectF b = bounds();
            LINE.setPathEffect(null);
            LINE.setStrokeWidth(5);
            LINE.setColor(0xFF8A8A92);
            c.drawLine(b.left - 20, 0, b.right + 40, 0, LINE);
            Path ar = new Path();
            ar.moveTo(b.right + 40, 0); ar.lineTo(b.right + 20, -12); ar.lineTo(b.right + 20, 12); ar.close();
            FILL.setColor(0xFF8A8A92);
            c.drawPath(ar, FILL);
            for (Node n : nodes) {
                float x = n.cx();
                c.drawCircle(x, 0, 9, FILL);
                LINE.setStrokeWidth(2.5f);
                c.drawLine(x, n.y > 0 ? 9 : -9, x, n.y > 0 ? n.y : n.y + n.h, LINE);
            }
        }
        for (Edge e : edges) drawEdge(c, e);
        for (Node n : nodes) drawNode(c, n, n.id.equals(selected), n.id.equals(reading));
        for (Edge e : edges) drawEdgeLabel(c, e);
    }

    private boolean curved() { return layout.equals("tree") || layout.equals("lr") || layout.equals("flow"); }

    private void drawEdge(Canvas c, Edge e) {
        Node a = node(e.from), b = node(e.to);
        if (a == null || b == null || "timeline".equals(layout)) return;
        LINE.setColor(0xFF6B7280);
        LINE.setStrokeWidth(3f);
        LINE.setPathEffect("dashed".equals(e.style) ? DASH : null);
        float[] p = endpoints(a, b);
        Path path = new Path();
        path.moveTo(p[0], p[1]);
        float tx, ty; // direzione d'arrivo (per la punta)
        if (curved()) {
            if (layout.equals("lr")) {
                float mx = (p[0] + p[2]) / 2;
                path.cubicTo(mx, p[1], mx, p[3], p[2], p[3]);
                tx = p[2] - mx; ty = 0;
            } else {
                float my = (p[1] + p[3]) / 2;
                path.cubicTo(p[0], my, p[2], my, p[2], p[3]);
                tx = 0; ty = p[3] - my;
            }
        } else {
            path.lineTo(p[2], p[3]);
            tx = p[2] - p[0]; ty = p[3] - p[1];
        }
        c.drawPath(path, LINE);
        LINE.setPathEffect(null);
        if (!"line".equals(e.style)) arrow(c, p[2], p[3], tx, ty);
        if ("double".equals(e.style)) arrow(c, p[0], p[1], curved() ? -tx : p[0] - p[2], curved() ? -ty : p[1] - p[3]);
    }

    private void arrow(Canvas c, float x, float y, float dx, float dy) {
        float len = (float) Math.hypot(dx, dy);
        if (len < 0.01f) return;
        dx /= len; dy /= len;
        float s = 16;
        Path ar = new Path();
        ar.moveTo(x, y);
        ar.lineTo(x - dx * s - dy * s * 0.55f, y - dy * s + dx * s * 0.55f);
        ar.lineTo(x - dx * s + dy * s * 0.55f, y - dy * s - dx * s * 0.55f);
        ar.close();
        FILL.setColor(0xFF6B7280);
        c.drawPath(ar, FILL);
    }

    /** Punti d'attacco: sui bordi dei blocchi (lati opposti negli alberi, verso l'altro centro altrimenti). */
    private float[] endpoints(Node a, Node b) {
        if (curved()) {
            if (layout.equals("lr")) {
                boolean right = b.cx() >= a.cx();
                return new float[]{right ? a.x + a.w : a.x, a.cy(), right ? b.x : b.x + b.w, b.cy()};
            }
            boolean down = b.cy() >= a.cy();
            return new float[]{a.cx(), down ? a.y + a.h : a.y, b.cx(), down ? b.y : b.y + b.h};
        }
        float[] p1 = border(a, b.cx(), b.cy()), p2 = border(b, a.cx(), a.cy());
        return new float[]{p1[0], p1[1], p2[0], p2[1]};
    }

    /** Punto del bordo del blocco nella direzione di (tx, ty): ellisse per le forme tonde, rettangolo per le altre. */
    private static float[] border(Node n, float tx, float ty) {
        float cx = n.cx(), cy = n.cy(), dx = tx - cx, dy = ty - cy;
        float hw = n.w / 2 + 2, hh = n.h / 2 + 2;
        if (Math.abs(dx) < 0.001f && Math.abs(dy) < 0.001f) return new float[]{cx, cy};
        float t;
        switch (n.shape) {
            case "ellipse": case "circle": case "cloud":
                t = (float) (1 / Math.sqrt(dx * dx / (hw * hw) + dy * dy / (hh * hh)));
                break;
            case "diamond":
                t = 1 / (Math.abs(dx) / hw + Math.abs(dy) / hh);
                break;
            default:
                t = Math.min(hw / Math.max(0.001f, Math.abs(dx)), hh / Math.max(0.001f, Math.abs(dy)));
        }
        return new float[]{cx + dx * t, cy + dy * t};
    }

    private void drawEdgeLabel(Canvas c, Edge e) {
        if (e.label == null || e.label.isEmpty()) return;
        Node a = node(e.from), b = node(e.to);
        if (a == null || b == null) return;
        float[] p = endpoints(a, b);
        float mx = (p[0] + p[2]) / 2, my = (p[1] + p[3]) / 2;
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(textSize * 0.78f);
        tp.setTypeface(readable ? READABLE : Typeface.DEFAULT);
        tp.setColor(0xFF374151);
        String t = upper ? e.label.toUpperCase(Locale.ITALIAN) : e.label;
        float w = tp.measureText(t);
        float h = tp.getTextSize();
        RectF r = new RectF(mx - w / 2 - 10, my - h / 2 - 6, mx + w / 2 + 10, my + h / 2 + 6);
        FILL.setColor(0xFFF3F4F6);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, FILL);
        c.drawText(t, mx - w / 2, my + h * 0.35f, tp);
    }

    public static Path shapePath(String shape, RectF r) {
        Path p = new Path();
        float w = r.width(), h = r.height(), l = r.left, t = r.top;
        switch (shape) {
            case "rect": p.addRect(r, Path.Direction.CW); break;
            case "pill": p.addRoundRect(r, h / 2, h / 2, Path.Direction.CW); break;
            case "ellipse": case "circle": p.addOval(r, Path.Direction.CW); break;
            case "diamond":
                p.moveTo(r.centerX(), t); p.lineTo(r.right, r.centerY()); p.lineTo(r.centerX(), r.bottom); p.lineTo(l, r.centerY()); p.close();
                break;
            case "hexagon": {
                float k = Math.min(w * 0.18f, h * 0.5f);
                p.moveTo(l + k, t); p.lineTo(r.right - k, t); p.lineTo(r.right, r.centerY());
                p.lineTo(r.right - k, r.bottom); p.lineTo(l + k, r.bottom); p.lineTo(l, r.centerY()); p.close();
                break;
            }
            case "parallelogram": {
                float k = Math.min(w * 0.16f, 40);
                p.moveTo(l + k, t); p.lineTo(r.right, t); p.lineTo(r.right - k, r.bottom); p.lineTo(l, r.bottom); p.close();
                break;
            }
            case "cloud": {
                // nuvola: ovale con bordi a festone
                int bumps = Math.max(8, Math.round((w + h) / 45));
                float cx = r.centerX(), cy = r.centerY(), rx = w / 2 * 0.9f, ry = h / 2 * 0.86f;
                for (int i = 0; i <= bumps; i++) {
                    double a0 = 2 * Math.PI * i / bumps, a1 = 2 * Math.PI * (i + 1) / bumps, am = (a0 + a1) / 2;
                    float x0 = cx + (float) Math.cos(a0) * rx, y0 = cy + (float) Math.sin(a0) * ry;
                    float x1 = cx + (float) Math.cos(a1) * rx, y1 = cy + (float) Math.sin(a1) * ry;
                    float xm = cx + (float) Math.cos(am) * rx * 1.18f, ym = cy + (float) Math.sin(am) * ry * 1.2f;
                    if (i == 0) p.moveTo(x0, y0);
                    if (i < bumps) p.quadTo(xm, ym, x1, y1);
                }
                p.close();
                break;
            }
            case "note": {
                float k = Math.min(22, Math.min(w, h) * 0.3f);
                p.moveTo(l, t); p.lineTo(r.right - k, t); p.lineTo(r.right, t + k); p.lineTo(r.right, r.bottom); p.lineTo(l, r.bottom); p.close();
                break;
            }
            default: {
                float rad = Math.min(18, h / 3);
                p.addRoundRect(r, rad, rad, Path.Direction.CW);
            }
        }
        return p;
    }

    private void drawNode(Canvas c, Node n, boolean selected, boolean reading) {
        RectF r = n.rect();
        Path p = shapePath(n.shape, r);
        if (reading) {
            FILL.setColor(0x55FFC83D);
            RectF g = new RectF(r);
            g.inset(-12, -12);
            c.drawRoundRect(g, 24, 24, FILL);
        }
        FILL.setColor(n.fill);
        c.drawPath(p, FILL);
        LINE.setPathEffect(null);
        LINE.setColor(n.stroke);
        LINE.setStrokeWidth(n.bold ? 3.5f : 2.5f);
        c.drawPath(p, LINE);
        if (n.shape.equals("note")) {
            float k = Math.min(22, Math.min(r.width(), r.height()) * 0.3f);
            Path f = new Path();
            f.moveTo(r.right - k, r.top); f.lineTo(r.right - k, r.top + k); f.lineTo(r.right, r.top + k);
            c.drawPath(f, LINE);
        }
        if (selected) {
            LINE.setColor(0xFF1E63C4);
            LINE.setStrokeWidth(3);
            LINE.setPathEffect(new DashPathEffect(new float[]{8, 6}, 0));
            RectF g = new RectF(r);
            g.inset(-8, -8);
            c.drawRoundRect(g, 12, 12, LINE);
            LINE.setPathEffect(null);
        }
        float[] k = pad(n.shape);
        float tw = Math.max(20, r.width() / k[0] - 36);
        StaticLayout l = layoutText(n, tw);
        c.save();
        c.translate(r.centerX() - tw / 2, r.centerY() - l.getHeight() / 2f);
        l.draw(c);
        c.restore();
    }

    // ================================================================ hit test

    public Node nodeAt(float x, float y) {
        for (int i = nodes.size() - 1; i >= 0; i--) {
            Node n = nodes.get(i);
            RectF r = n.rect();
            r.inset(-6, -6);
            if (r.contains(x, y)) return n;
        }
        return null;
    }

    public Edge edgeAt(float x, float y, float tol) {
        for (Edge e : edges) {
            Node a = node(e.from), b = node(e.to);
            if (a == null || b == null) continue;
            float[] p = endpoints(a, b);
            if (ShapeRecognizer.segDist(x, y, p[0], p[1], p[2], p[3]) <= tol) return e;
        }
        return null;
    }

    // ================================================================ immagine

    /** Immagine della mappa (sfondo bianco, margine), lato lungo al massimo maxSide pixel. */
    public Bitmap render(int maxSide) {
        RectF b = bounds();
        b.inset(-40, -40);
        float s = Math.min(2.5f, maxSide / Math.max(b.width(), b.height()));
        int w = Math.max(1, Math.round(b.width() * s)), h = Math.max(1, Math.round(b.height() * s));
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        c.drawColor(0xFFFFFFFF);
        c.scale(s, s);
        c.translate(-b.left, -b.top);
        draw(c, null, null);
        return bm;
    }

    // ================================================================ file

    public static String jsonName(String id) { return "diagram_" + id + ".json"; }

    /** Id della mappa da un nome d'immagine "diagram_ID_N.png", null se l'immagine non è una mappa. */
    public static String idFromImage(String file) {
        if (file == null || !file.startsWith("diagram_") || !file.endsWith(".png")) return null;
        String core = file.substring(8, file.length() - 4);
        int u = core.lastIndexOf('_');
        return u > 0 ? core.substring(0, u) : null;
    }

    public static Diagram load(File dir, String id) throws Exception {
        Diagram d = fromJson(new JSONObject(NoteStore.readText(new File(dir, jsonName(id)))), true);
        d.id = id;
        return d;
    }

    /** Salva il JSON e una nuova immagine; restituisce {nome immagine, larghezza, altezza}. */
    public Object[] save(File dir) throws Exception {
        dir.mkdirs();
        NoteStore.writeTextAtomic(new File(dir, jsonName(id)), toJson().toString());
        Bitmap bm = render(2400);
        String name = "diagram_" + id + "_" + System.currentTimeMillis() + ".png";
        try (FileOutputStream fo = new FileOutputStream(new File(dir, name))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        Object[] r = {name, bm.getWidth(), bm.getHeight()};
        bm.recycle();
        return r;
    }

    // ================================================================ JSON

    public static String color(int c) { return String.format(Locale.ROOT, "#%08X", c); }

    /** Colore "#RRGGBB" o "#AARRGGBB", def se non valido. */
    public static int parseColor(String s, int def) {
        if (s == null || !s.startsWith("#")) return def;
        try {
            long v = Long.parseLong(s.substring(1), 16);
            if (s.length() == 7) return (int) (0xFF000000L | v);
            if (s.length() == 9) return (int) v;
        } catch (NumberFormatException ignored) { }
        return def;
    }

    public JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("schema", 1);
        o.put("layout", layout);
        o.put("readable", readable);
        o.put("upper", upper);
        o.put("textSize", textSize);
        JSONArray ns = new JSONArray();
        for (Node n : nodes) {
            JSONObject j = new JSONObject();
            j.put("id", n.id); j.put("text", n.text); j.put("shape", n.shape);
            j.put("fill", color(n.fill)); j.put("stroke", color(n.stroke)); j.put("textColor", color(n.textColor));
            j.put("x", n.x); j.put("y", n.y); j.put("w", n.w); j.put("h", n.h);
            if (n.bold) j.put("bold", true);
            ns.put(j);
        }
        o.put("nodes", ns);
        JSONArray es = new JSONArray();
        for (Edge e : edges) {
            JSONObject j = new JSONObject();
            j.put("from", e.from); j.put("to", e.to);
            if (!e.label.isEmpty()) j.put("label", e.label);
            j.put("style", e.style);
            es.put(j);
        }
        o.put("edges", es);
        return o;
    }

    private static boolean known(String[] list, String v) {
        for (String s : list) if (s.equals(v)) return true;
        return false;
    }

    /**
     * Legge una mappa (file salvato, modello di un plugin o risposta dell'IA). Valori strani vengono corretti o
     * scartati: un plugin o una risposta sbagliata non deve mai rompere l'app. positioned = usa x/y se ci sono.
     */
    public static Diagram fromJson(JSONObject o, boolean positioned) {
        Diagram d = new Diagram();
        String lay = o.optString("layout", "tree");
        d.layout = known(LAYOUTS, lay) ? lay : "tree";
        d.readable = o.optBoolean("readable", true);
        d.upper = o.optBoolean("upper", false);
        d.textSize = (float) Math.max(12, Math.min(48, o.optDouble("textSize", 22)));
        JSONArray ns = o.optJSONArray("nodes");
        boolean allPlaced = positioned;
        if (ns != null) for (int i = 0; i < Math.min(ns.length(), 300); i++) {
            JSONObject j = ns.optJSONObject(i);
            if (j == null) continue;
            String id = j.optString("id", "").trim();
            if (id.isEmpty() || id.length() > 40 || d.node(id) != null) continue;
            Node n = new Node();
            n.id = id;
            String t = j.optString("text", "");
            n.text = t.length() > 300 ? t.substring(0, 300) : t;
            String sh = j.optString("shape", "round");
            n.shape = known(SHAPES, sh) ? sh : "round";
            n.fill = parseColor(j.optString("fill", null), n.fill);
            n.stroke = parseColor(j.optString("stroke", null), n.stroke);
            n.textColor = parseColor(j.optString("textColor", null), n.textColor);
            n.bold = j.optBoolean("bold", false);
            if (positioned && j.has("x") && j.has("y")) {
                n.x = clampF(j.optDouble("x", 0), -20000, 20000);
                n.y = clampF(j.optDouble("y", 0), -20000, 20000);
                n.placed = true;
            } else allPlaced = false;
            d.nodes.add(n);
            d.fit(n);
            if (positioned && j.has("w") && j.has("h")) {
                n.w = clampF(j.optDouble("w", n.w), 20, 2000);
                n.h = clampF(j.optDouble("h", n.h), 20, 2000);
            }
        }
        JSONArray es = o.optJSONArray("edges");
        if (es != null) for (int i = 0; i < Math.min(es.length(), 600); i++) {
            JSONObject j = es.optJSONObject(i);
            if (j == null) continue;
            String f = j.optString("from"), t = j.optString("to");
            if (f.equals(t) || d.node(f) == null || d.node(t) == null) continue;
            Edge e = d.connect(f, t);
            String lb = j.optString("label", "");
            e.label = lb.length() > 80 ? lb.substring(0, 80) : lb;
            String st = j.optString("style", "arrow");
            e.style = known(EDGE_STYLES, st) ? st : "arrow";
        }
        if (!allPlaced) d.autoLayout();
        return d;
    }

    private static float clampF(double v, float lo, float hi) {
        if (Double.isNaN(v)) return lo;
        return (float) Math.max(lo, Math.min(hi, v));
    }

    // ================================================================ modelli predefiniti («basi»)

    public static final class Template {
        public final String name, description;
        public final JSONObject json;
        Template(String name, String description, JSONObject json) { this.name = name; this.description = description; this.json = json; }
        public Diagram make() {
            Diagram d = fromJson(json, true);
            // senza colori propri (basi incluse nell'app) si colora per livello; i plugin possono dare i loro
            boolean colored = false;
            JSONArray ns = json.optJSONArray("nodes");
            if (ns != null) for (int i = 0; i < ns.length(); i++) if (ns.optJSONObject(i) != null && ns.optJSONObject(i).has("fill")) colored = true;
            if (!colored) d.colorByLevel();
            boolean placed = true;
            for (Node n : d.nodes) placed &= n.placed;
            if (!placed || !colored) d.autoLayout();
            if (placed && "free".equals(d.layout)) for (Node n : d.nodes) n.placed = true;
            return d;
        }
    }

    /** Mappa da una struttura ad albero scritta come testo: righe "livello|testo" (0 = radice). */
    static JSONObject outline(String layout, String... lines) {
        try {
            JSONObject o = new JSONObject();
            o.put("layout", layout);
            JSONArray ns = new JSONArray(), es = new JSONArray();
            ArrayList<String> stack = new ArrayList<>();
            int i = 0;
            for (String l : lines) {
                int bar = l.indexOf('|');
                int lv = Integer.parseInt(l.substring(0, bar));
                String id = "n" + (++i);
                ns.put(new JSONObject().put("id", id).put("text", l.substring(bar + 1)));
                while (stack.size() > lv) stack.remove(stack.size() - 1);
                if (lv > 0 && !stack.isEmpty()) es.put(new JSONObject().put("from", stack.get(stack.size() - 1)).put("to", id));
                stack.add(id);
            }
            o.put("nodes", ns);
            o.put("edges", es);
            return o;
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    /** Catena di passi collegati in fila (diagramma di flusso, linea del tempo). */
    static JSONObject chain(String layout, String[] shapes, String... texts) {
        try {
            JSONObject o = new JSONObject();
            o.put("layout", layout);
            JSONArray ns = new JSONArray(), es = new JSONArray();
            for (int i = 0; i < texts.length; i++) {
                JSONObject n = new JSONObject().put("id", "n" + (i + 1)).put("text", texts[i]);
                if (shapes != null) n.put("shape", shapes[Math.min(i, shapes.length - 1)]);
                ns.put(n);
                if (i > 0) es.put(new JSONObject().put("from", "n" + i).put("to", "n" + (i + 1)));
            }
            o.put("nodes", ns);
            o.put("edges", es);
            return o;
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    public static List<Template> builtInTemplates() {
        ArrayList<Template> t = new ArrayList<>();
        t.add(new Template("Vuota", "Un solo blocco da cui partire", outline("tree", "0|[Argomento]")));
        t.add(new Template("Mappa concettuale", "Argomento, concetti e dettagli",
                outline("tree", "0|[Argomento]", "1|[Concetto 1]", "2|[Dettaglio]", "2|[Esempio]", "1|[Concetto 2]", "2|[Dettaglio]",
                        "2|[Esempio]", "1|[Concetto 3]", "2|[Dettaglio]")));
        t.add(new Template("Mappa mentale", "Idea al centro e rami tutt'intorno",
                outline("radial", "0|[Idea centrale]", "1|[Ramo 1]", "2|[Idea]", "2|[Idea]", "1|[Ramo 2]", "2|[Idea]", "1|[Ramo 3]",
                        "2|[Idea]", "1|[Ramo 4]", "2|[Idea]", "2|[Idea]")));
        t.add(new Template("Diagramma di flusso", "Inizio, passi, decisione e fine",
                chain("flow", new String[]{"pill", "rect", "diamond", "rect", "pill"}, "Inizio", "[Primo passo]", "[Domanda?]", "[Passo successivo]", "Fine")));
        t.add(new Template("Linea del tempo", "Eventi in ordine",
                chain("timeline", new String[]{"round"}, "[Data] · [Evento]", "[Data] · [Evento]", "[Data] · [Evento]", "[Data] · [Evento]", "[Data] · [Evento]")));
        t.add(new Template("Causa ed effetto", "Cause che portano a un fatto e le sue conseguenze",
                outline("lr", "0|[Fatto]", "1|Cause", "2|[Causa 1]", "2|[Causa 2]", "1|Conseguenze", "2|[Conseguenza 1]", "2|[Conseguenza 2]")));
        t.add(new Template("Confronto", "Somiglianze e differenze tra due cose",
                outline("tree", "0|[A] e [B]", "1|[A]", "2|Caratteristica", "2|Caratteristica", "1|In comune", "2|[Somiglianza]",
                        "1|[B]", "2|Caratteristica", "2|Caratteristica")));
        t.add(new Template("Le 5 W", "Chi, cosa, dove, quando, perché",
                outline("radial", "0|[Fatto]", "1|👤 Chi?", "1|❓ Cosa?", "1|📍 Dove?", "1|📅 Quando?", "1|💡 Perché?")));
        t.add(new Template("Riassunto di un capitolo", "Titolo, parti principali e parole chiave",
                outline("tree", "0|[Titolo del capitolo]", "1|[Parte 1]", "2|🔑 [Parola chiave]", "1|[Parte 2]", "2|🔑 [Parola chiave]",
                        "1|[Parte 3]", "2|🔑 [Parola chiave]", "1|📌 Da ricordare")));
        t.add(new Template("Problema di matematica", "Dati, richiesta, procedimento e risultato",
                chain("flow", new String[]{"note", "round", "rect", "pill"}, "📋 Dati", "❓ Cosa chiede", "✏️ Procedimento", "✅ Risultato")));
        return t;
    }
}
