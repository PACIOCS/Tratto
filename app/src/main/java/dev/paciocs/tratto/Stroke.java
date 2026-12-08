package dev.paciocs.tratto;

import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.RectF;

public class Stroke extends Item {
    public static final int PEN = 0, HIGHLIGHTER = 1;

    public static final int BALLPOINT = 0, FOUNTAIN = 1, BRUSH = 2, MARKER = 3, PENCIL = 4, CHALK = 5,
            RAINBOW = 6, GALAXY = 7, GLITTER = 8, NEON = 9;
    public static final String[] STYLE_NAMES = {"Biro", "Stilografica", "Pennello", "Pennarello", "Matita", "Gesso",
            "Arcobaleno", "Galassia", "Glitter", "Neon"};

    public int style = BALLPOINT;

    public int tool = PEN;
    public int color = 0xFF1B1B1F;
    public float width = 3f;
    /** true = spessore costante (forme, evidenziatore). */
    public boolean uniform = false;
    public int recId = -1;
    public int timeMs = 0;

    public float[] xs = new float[64], ys = new float[64], ps = new float[64];
    public int n = 0;

    private Path cachedPath;
    private RectF cachedBounds;

    @Override public int type() { return TYPE_STROKE; }

    public void add(float x, float y, float p) {
        if (n == xs.length) {
            int c = n * 2;
            xs = java.util.Arrays.copyOf(xs, c);
            ys = java.util.Arrays.copyOf(ys, c);
            ps = java.util.Arrays.copyOf(ps, c);
        }
        xs[n] = x; ys[n] = y; ps[n] = p; n++;
        invalidate();
    }

    public void clearPoints() { n = 0; invalidate(); }

    public void invalidate() { cachedPath = null; cachedBounds = null; }

    public boolean isUniform() {
        return uniform || tool == HIGHLIGHTER || style == MARKER || style == NEON;
    }

    public float widthAt(int i) {
        if (isUniform()) return width;
        float p = ps[i];
        switch (style) {
            case FOUNTAIN: {
                int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
                double th = Math.atan2(ys[b] - ys[a], xs[b] - xs[a]);
                float f = 0.28f + 0.95f * (float) Math.abs(Math.sin(th - Math.PI / 4));
                return width * (0.45f + 0.7f * p) * f * 1.2f;
            }
            case BRUSH: {
                float taper = Math.min(1f, Math.min(i + 1, n - i) / 6f);
                return width * (0.08f + 1.7f * (float) Math.pow(p, 1.3)) * (0.35f + 0.65f * taper);
            }
            case PENCIL: return width * (0.5f + 0.7f * p);
            case CHALK: return width * (0.75f + 0.45f * p);
            case BALLPOINT: return width * (0.55f + 0.6f * p);
            default: return width * (0.5f + 0.7f * p);
        }
    }

    /** Ricampiona in modo che la distanza tra punti consecutivi non superi maxGap. */
    public void densify(float maxGap) {
        if (n < 2) return;
        Stroke s = new Stroke();
        s.add(xs[0], ys[0], ps[0]);
        for (int i = 1; i < n; i++) {
            float dx = xs[i] - xs[i - 1], dy = ys[i] - ys[i - 1];
            float d = (float) Math.hypot(dx, dy);
            int steps = (int) Math.ceil(d / maxGap);
            for (int k = 1; k < steps; k++) {
                float t = k / (float) steps;
                s.add(xs[i - 1] + dx * t, ys[i - 1] + dy * t, ps[i - 1] + (ps[i] - ps[i - 1]) * t);
            }
            s.add(xs[i], ys[i], ps[i]);
        }
        xs = s.xs; ys = s.ys; ps = s.ps; n = s.n;
        invalidate();
    }

    public Path path() {
        if (cachedPath == null) cachedPath = isUniform() ? centerPath() : outlinePath();
        return cachedPath;
    }

    /** Percorso centrale (da disegnare con Paint STROKE). */
    private Path centerPath() {
        Path p = new Path();
        if (n == 0) return p;
        p.moveTo(xs[0], ys[0]);
        if (n == 1) { p.lineTo(xs[0] + 0.01f, ys[0]); return p; }
        if (uniform && tool == PEN) {
            for (int i = 1; i < n; i++) p.lineTo(xs[i], ys[i]);
            return p;
        }
        for (int i = 1; i < n - 1; i++) {
            float mx = (xs[i] + xs[i + 1]) / 2f, my = (ys[i] + ys[i + 1]) / 2f;
            p.quadTo(xs[i], ys[i], mx, my);
        }
        p.lineTo(xs[n - 1], ys[n - 1]);
        return p;
    }

    /** Contorno chiuso a spessore variabile (sensibile alla pressione). */
    private Path outlinePath() {
        Path path = new Path();
        path.setFillType(Path.FillType.WINDING);
        if (n == 0) return path;
        if (n == 1) {
            path.addCircle(xs[0], ys[0], widthAt(0) / 2f, Path.Direction.CW);
            return path;
        }
        float[] lx = new float[n], ly = new float[n], rx = new float[n], ry = new float[n];
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
            float tx = xs[b] - xs[a], ty = ys[b] - ys[a];
            float len = (float) Math.hypot(tx, ty);
            if (len < 1e-4f) { tx = 1; ty = 0; len = 1; }
            float nx = -ty / len, ny = tx / len;
            float hw = widthAt(i) / 2f;
            lx[i] = xs[i] + nx * hw; ly[i] = ys[i] + ny * hw;
            rx[i] = xs[i] - nx * hw; ry[i] = ys[i] - ny * hw;
        }
        path.moveTo(lx[0], ly[0]);
        for (int i = 1; i < n - 1; i++) {
            path.quadTo(lx[i], ly[i], (lx[i] + lx[i + 1]) / 2f, (ly[i] + ly[i + 1]) / 2f);
        }
        path.lineTo(lx[n - 1], ly[n - 1]);
        // cappuccio finale (semicerchio)
        addCap(path, xs[n - 1], ys[n - 1], lx[n - 1], ly[n - 1], rx[n - 1], ry[n - 1]);
        for (int i = n - 2; i > 0; i--) {
            path.quadTo(rx[i], ry[i], (rx[i] + rx[i - 1]) / 2f, (ry[i] + ry[i - 1]) / 2f);
        }
        path.lineTo(rx[0], ry[0]);
        addCap(path, xs[0], ys[0], rx[0], ry[0], lx[0], ly[0]);
        path.close();
        return path;
    }

    private static void addCap(Path p, float cx, float cy, float fx, float fy, float tx, float ty) {
        float r = (float) Math.hypot(fx - cx, fy - cy);
        if (r < 0.05f) { p.lineTo(tx, ty); return; }
        double a0 = Math.atan2(fy - cy, fx - cx);
        // la normale sinistra è la tangente ruotata di +90°: girando di -180° si passa per la punta
        double sweep = -Math.PI;
        int steps = 6;
        for (int k = 1; k <= steps; k++) {
            double a = a0 + sweep * k / steps;
            p.lineTo(cx + (float) (Math.cos(a) * r), cy + (float) (Math.sin(a) * r));
        }
    }

    public float maxWidth() {
        float m = 0;
        for (int i = 0; i < n; i++) m = Math.max(m, widthAt(i));
        return m;
    }

    @Override public RectF bounds() {
        if (cachedBounds == null) {
            RectF r = new RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE);
            for (int i = 0; i < n; i++) {
                r.left = Math.min(r.left, xs[i]); r.right = Math.max(r.right, xs[i]);
                r.top = Math.min(r.top, ys[i]); r.bottom = Math.max(r.bottom, ys[i]);
            }
            float h = maxWidth() / 2f + 1;
            r.inset(-h, -h);
            cachedBounds = r;
        }
        return cachedBounds;
    }

    public Stroke copyProps() {
        Stroke s = new Stroke();
        s.tool = tool; s.style = style; s.color = color; s.width = width; s.uniform = uniform;
        s.recId = recId; s.timeMs = timeMs;
        return s;
    }

    @Override public Item copy() {
        Stroke s = copyProps();
        s.xs = java.util.Arrays.copyOf(xs, Math.max(n, 4));
        s.ys = java.util.Arrays.copyOf(ys, Math.max(n, 4));
        s.ps = java.util.Arrays.copyOf(ps, Math.max(n, 4));
        s.n = n;
        return s;
    }

    @Override public void restoreFrom(Item o) {
        Stroke s = (Stroke) o;
        tool = s.tool; style = s.style; color = s.color; width = s.width; uniform = s.uniform;
        recId = s.recId; timeMs = s.timeMs;
        xs = java.util.Arrays.copyOf(s.xs, s.xs.length);
        ys = java.util.Arrays.copyOf(s.ys, s.ys.length);
        ps = java.util.Arrays.copyOf(s.ps, s.ps.length);
        n = s.n;
        invalidate();
    }

    @Override public void transform(Matrix m, float scale) {
        float[] pt = new float[2];
        for (int i = 0; i < n; i++) {
            pt[0] = xs[i]; pt[1] = ys[i];
            m.mapPoints(pt);
            xs[i] = pt[0]; ys[i] = pt[1];
        }
        width *= scale;
        invalidate();
    }
}
