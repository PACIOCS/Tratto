package dev.paciocs.tratto;

import java.util.ArrayList;

/** Trasforma un tratto a mano libera in una forma pulita: linea, poligono, rettangolo, ellisse/cerchio, freccia. */
public final class ShapeRecognizer {

    /** Restituisce i punti della forma riconosciuta (x0,y0,x1,y1,...) o null. */
    public static float[] recognize(Stroke s) { return recognize(s, false); }

    /**
     * hold = la penna è stata tenuta ferma: l'utente chiede esplicitamente una forma,
     * quindi la linea viene accettata anche se il tratto è un po' incurvato.
     */
    public static float[] recognize(Stroke s, boolean hold) {
        s = withoutHoldTail(s);
        int n = s.n;
        if (n < 4) return null;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        float len = 0;
        for (int i = 0; i < n; i++) {
            minX = Math.min(minX, s.xs[i]); maxX = Math.max(maxX, s.xs[i]);
            minY = Math.min(minY, s.ys[i]); maxY = Math.max(maxY, s.ys[i]);
            if (i > 0) len += dist(s.xs[i - 1], s.ys[i - 1], s.xs[i], s.ys[i]);
        }
        float diag = dist(minX, minY, maxX, maxY);
        if (diag < 12) return null;
        float endGap = dist(s.xs[0], s.ys[0], s.xs[n - 1], s.ys[n - 1]);
        // lunghezza "pulita": senza il tremolio della mano (soprattutto quello mentre la penna
        // resta ferma alla fine), che allunga il tratto e lo farebbe sembrare curvo
        float cleanLen = polyLen(dp(pointsOf(s), diag * 0.02f));

        // --- linea: tratto quasi dritto (anche se tremolante o incurvato dal polso).
        // La retta è quella che passa meglio tra tutti i punti (asse principale), non la corda
        // tra primo e ultimo punto: così le linee lunghe, che a mano vengono un po' ad arco,
        // e gli uncini all'inizio/fine del tratto non fanno fallire il riconoscimento.
        if (endGap > 0.7f * cleanLen) {
            float[] fit = fitLine(s);
            float span = dist(fit[0], fit[1], fit[2], fit[3]);
            float meanTol = hold ? 0.05f : 0.04f, maxTol = hold ? 0.14f : 0.12f;
            if (span > 0 && fit[4] < span * meanTol && fit[5] < Math.max(6f, span * maxTol)
                    && !isCorner(s, diag) && !isWave(s, span)) {
                float[] l = {fit[0], fit[1], fit[2], fit[3]};
                snapAngle(l);
                return l;
            }
        }

        boolean closed = endGap < 0.3f * diag || (endGap < 0.45f * diag && len > 2.4f * diag);
        if (closed) {
            float cx = (minX + maxX) / 2, cy = (minY + maxY) / 2, rx = (maxX - minX) / 2, ry = (maxY - minY) / 2;
            if (rx < 3 || ry < 3) return null;
            float rMean = (rx + ry) / 2f;

            // errore medio rispetto all'ellisse inscritta nel riquadro
            float ellErr = 0;
            for (int i = 0; i < n; i++) {
                float dx = (s.xs[i] - cx) / rx, dy = (s.ys[i] - cy) / ry;
                ellErr += Math.abs((float) Math.sqrt(dx * dx + dy * dy) - 1f) * Math.min(rx, ry);
            }
            ellErr /= n * rMean;

            // rettangolo orientato secondo l'asse principale del tratto
            float[] rect = orientedRect(s);
            float rectErr = polyErr(s, rect) / rMean;

            // triangolo dai tre vertici principali
            ArrayList<float[]> poly = closedPolygon(s, diag * 0.09f);
            float triErr = Float.MAX_VALUE;
            float[] tri = null;
            if (poly.size() >= 3) {
                ArrayList<float[]> three = bestTriangle(s);
                tri = flatten(three, true);
                triErr = polyErr(s, tri) / rMean;
            }

            float best = Math.min(ellErr, Math.min(rectErr, triErr));
            if (best > 0.2f) return null; // scarabocchio: lascia il tratto com'è
            if (best == ellErr) {
                if (Math.abs(rx - ry) / Math.max(rx, ry) < 0.18f) { float r = (rx + ry) / 2; rx = r; ry = r; }
                return ellipse(cx, cy, rx, ry);
            }
            if (best == rectErr) return rect;
            return tri;
        }

        // --- aperto: polilinea semplice o freccia
        ArrayList<float[]> pts = new ArrayList<>();
        for (int i = 0; i < n; i++) pts.add(new float[]{s.xs[i], s.ys[i]});
        ArrayList<float[]> simp = dp(pts, diag * 0.07f);
        if (simp.size() == 3) {
            // angolo / "V": solo se è davvero uno spigolo (due bracci dritti), non una curva
            if (isCorner(s, diag)) return flatten(simp, false);
            // curva morbida senza spigolo: meglio lasciarla com'è che farne una V storta
            return null;
        }
        if (simp.size() >= 4 && simp.size() <= 5) {
            float[] arrow = arrow(simp);
            if (arrow != null) return arrow;
            return flatten(simp, false);
        }
        return null;
    }

    /** Linea dritta tra il primo e l'ultimo punto (evidenziatore "linea retta"). */
    public static float[] straight(Stroke s) {
        float[] l = {s.xs[0], s.ys[0], s.xs[s.n - 1], s.ys[s.n - 1]};
        snapAngle(l);
        return l;
    }

    /** Applica i punti della forma al tratto, ricampionando. */
    public static void apply(Stroke s, float[] pts) {
        float p = 0;
        for (int i = 0; i < s.n; i++) p += s.ps[i];
        p = s.n > 0 ? p / s.n : 0.5f;
        s.clearPoints();
        for (int i = 0; i + 1 < pts.length; i += 2) s.add(pts[i], pts[i + 1], p);
        s.uniform = true;
        s.densify(4f);
    }

    // ------------------------------------------------------------------

    /**
     * Retta di regressione (asse principale) dei punti del tratto.
     * Restituisce {x0, y0, x1, y1, scartoMedio, scartoMassimo}: gli estremi sono le proiezioni
     * più lontane sulla retta, con (x0,y0) dalla parte in cui il tratto è cominciato.
     */
    private static float[] fitLine(Stroke s) {
        int n = s.n;
        double mx = 0, my = 0;
        for (int i = 0; i < n; i++) { mx += s.xs[i]; my += s.ys[i]; }
        mx /= n; my /= n;
        double sxx = 0, syy = 0, sxy = 0;
        for (int i = 0; i < n; i++) {
            double dx = s.xs[i] - mx, dy = s.ys[i] - my;
            sxx += dx * dx; syy += dy * dy; sxy += dx * dy;
        }
        double ang = 0.5 * Math.atan2(2 * sxy, sxx - syy);
        double ux = Math.cos(ang), uy = Math.sin(ang);
        double tMin = Double.MAX_VALUE, tMax = -Double.MAX_VALUE, sum = 0, max = 0;
        for (int i = 0; i < n; i++) {
            double dx = s.xs[i] - mx, dy = s.ys[i] - my;
            double t = dx * ux + dy * uy;
            double d = Math.abs(-dx * uy + dy * ux);
            tMin = Math.min(tMin, t); tMax = Math.max(tMax, t);
            sum += d; max = Math.max(max, d);
        }
        double t0 = (s.xs[0] - mx) * ux + (s.ys[0] - my) * uy;
        double t1 = (s.xs[n - 1] - mx) * ux + (s.ys[n - 1] - my) * uy;
        double a = tMin, b = tMax;
        if (t0 > t1) { a = tMax; b = tMin; }
        return new float[]{(float) (mx + ux * a), (float) (my + uy * a),
                (float) (mx + ux * b), (float) (my + uy * b), (float) (sum / n), (float) max};
    }

    /**
     * Vero spigolo (una "V" voluta) e non una linea incurvata: due bracci dritti
     * che cambiano direzione di almeno 35°.
     */
    private static boolean isCorner(Stroke s, float diag) {
        ArrayList<float[]> pts = new ArrayList<>();
        for (int i = 0; i < s.n; i++) pts.add(new float[]{s.xs[i], s.ys[i]});
        ArrayList<float[]> simp = dp(pts, diag * 0.07f);
        if (simp.size() != 3) return false;
        float[] a = simp.get(0), b = simp.get(1), c = simp.get(2);
        double turn = Math.abs(Math.atan2(c[1] - b[1], c[0] - b[0]) - Math.atan2(b[1] - a[1], b[0] - a[0]));
        if (turn > Math.PI) turn = 2 * Math.PI - turn;
        if (Math.toDegrees(turn) < 35) return false;
        // bracci dritti: lo scarto medio di ogni braccio è piccolo rispetto alla sua lunghezza
        int k = 0;
        while (k < s.n && (s.xs[k] != b[0] || s.ys[k] != b[1])) k++;
        // una V vera ha due bracci veri: un uncino all'inizio o alla fine non conta
        float ab = dist(a, b), bc = dist(b, c);
        if (Math.min(ab, bc) < 0.2f * (ab + bc)) return false;
        return armStraight(s, 0, k, a, b) && armStraight(s, k, s.n - 1, b, c);
    }

    /**
     * Onda (curva a S): il tratto va sia da una parte sia dall'altra della corda in modo deciso.
     * Una linea fatta a mano o sta da una parte sola (arco del polso) o trema attorno alla corda.
     */
    private static boolean isWave(Stroke s, float span) {
        int n = s.n;
        // corda senza il primo e l'ultimo 8% (uncini)
        int i0 = n / 12, i1 = n - 1 - n / 12;
        float ax = s.xs[i0], ay = s.ys[i0], bx = s.xs[i1], by = s.ys[i1];
        float l = dist(ax, ay, bx, by);
        if (l < 1e-3f) return false;
        float pos = 0, neg = 0;
        for (int i = i0; i <= i1; i++) {
            float d = ((bx - ax) * (s.ys[i] - ay) - (by - ay) * (s.xs[i] - ax)) / l;
            pos = Math.max(pos, d); neg = Math.max(neg, -d);
        }
        return Math.min(pos, neg) > Math.max(4f, span * 0.04f);
    }

    private static boolean armStraight(Stroke s, int from, int to, float[] a, float[] b) {
        float l = dist(a, b);
        if (l < 1e-3f || to <= from) return true;
        float sum = 0;
        for (int i = from; i <= to; i++) sum += segDist(s.xs[i], s.ys[i], a[0], a[1], b[0], b[1]);
        return sum / (to - from + 1) < l * 0.04f;
    }

    private static float[] arrow(ArrayList<float[]> p) {
        // linea lunga + due alette corte alla fine: A-B (asta), B-C, C-D o simili
        int m = p.size();
        float shaft = dist(p.get(0), p.get(1));
        float rest = 0;
        for (int i = 1; i < m - 1; i++) rest += dist(p.get(i), p.get(i + 1));
        if (shaft < rest * 1.2f) return null;
        float[] a = p.get(0), b = p.get(1);
        double ang = Math.atan2(b[1] - a[1], b[0] - a[0]);
        float head = Math.max(10, shaft * 0.18f);
        float[] l = {a[0], a[1], b[0], b[1]};
        snapAngle(l);
        b = new float[]{l[2], l[3]};
        ang = Math.atan2(b[1] - l[1], b[0] - l[0]);
        double a1 = ang + Math.PI * 0.82, a2 = ang - Math.PI * 0.82;
        return new float[]{l[0], l[1], b[0], b[1],
                b[0] + (float) Math.cos(a1) * head, b[1] + (float) Math.sin(a1) * head,
                b[0], b[1],
                b[0] + (float) Math.cos(a2) * head, b[1] + (float) Math.sin(a2) * head};
    }

    /** Rettangolo perfetto orientato secondo l'asse principale; se quasi dritto lo raddrizza. */
    private static float[] orientedRect(Stroke s) {
        int n = s.n;
        float mx = 0, my = 0;
        for (int i = 0; i < n; i++) { mx += s.xs[i]; my += s.ys[i]; }
        mx /= n; my /= n;
        // orientamento: media degli angoli dei segmenti ridotta modulo 90°
        double sx = 0, sy = 0;
        for (int i = 1; i < n; i++) {
            double dx = s.xs[i] - s.xs[i - 1], dy = s.ys[i] - s.ys[i - 1];
            double l = Math.hypot(dx, dy);
            if (l < 1e-3) continue;
            double a = Math.atan2(dy, dx) * 4; // periodo 90°
            sx += Math.cos(a) * l; sy += Math.sin(a) * l;
        }
        double ang = Math.atan2(sy, sx) / 4;
        if (Math.abs(Math.toDegrees(ang)) < 9) ang = 0; // quasi dritto: raddrizza
        double c = Math.cos(-ang), sn = Math.sin(-ang);
        float minU = Float.MAX_VALUE, maxU = -Float.MAX_VALUE, minV = Float.MAX_VALUE, maxV = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            float dx = s.xs[i] - mx, dy = s.ys[i] - my;
            float u = (float) (dx * c - dy * sn), v = (float) (dx * sn + dy * c);
            minU = Math.min(minU, u); maxU = Math.max(maxU, u); minV = Math.min(minV, v); maxV = Math.max(maxV, v);
        }
        float[][] corners = {{minU, minV}, {maxU, minV}, {maxU, maxV}, {minU, maxV}, {minU, minV}};
        float[] out = new float[10];
        double c2 = Math.cos(ang), s2 = Math.sin(ang);
        for (int k = 0; k < 5; k++) {
            float u = corners[k][0], v = corners[k][1];
            out[k * 2] = mx + (float) (u * c2 - v * s2);
            out[k * 2 + 1] = my + (float) (u * s2 + v * c2);
        }
        return out;
    }

    /** Triangolo: i tre punti del tratto che massimizzano l'area. */
    private static ArrayList<float[]> bestTriangle(Stroke s) {
        int n = s.n;
        int step = Math.max(1, n / 60);
        float best = -1;
        int ba = 0, bb = 0, bc = 0;
        for (int a = 0; a < n; a += step)
            for (int b = a + step; b < n; b += step)
                for (int c = b + step; c < n; c += step) {
                    float area = Math.abs((s.xs[b] - s.xs[a]) * (s.ys[c] - s.ys[a]) - (s.xs[c] - s.xs[a]) * (s.ys[b] - s.ys[a]));
                    if (area > best) { best = area; ba = a; bb = b; bc = c; }
                }
        ArrayList<float[]> out = new ArrayList<>();
        out.add(new float[]{s.xs[ba], s.ys[ba]});
        out.add(new float[]{s.xs[bb], s.ys[bb]});
        out.add(new float[]{s.xs[bc], s.ys[bc]});
        return out;
    }

    /** Distanza media dei punti del tratto dal contorno del poligono chiuso pts. */
    private static float polyErr(Stroke s, float[] pts) {
        float sum = 0;
        int m = pts.length / 2;
        for (int i = 0; i < s.n; i++) {
            float best = Float.MAX_VALUE;
            for (int k = 0; k + 1 < m; k++)
                best = Math.min(best, segDist(s.xs[i], s.ys[i], pts[k * 2], pts[k * 2 + 1], pts[k * 2 + 2], pts[k * 2 + 3]));
            sum += best;
        }
        return sum / Math.max(1, s.n);
    }

    private static float[] ellipse(float cx, float cy, float rx, float ry) {
        int seg = 72;
        float[] out = new float[(seg + 1) * 2];
        for (int i = 0; i <= seg; i++) {
            double a = Math.PI * 2 * i / seg - Math.PI / 2;
            out[i * 2] = cx + (float) Math.cos(a) * rx;
            out[i * 2 + 1] = cy + (float) Math.sin(a) * ry;
        }
        return out;
    }

    private static ArrayList<float[]> closedPolygon(Stroke s, float eps) {
        int n = s.n;
        float cx = 0, cy = 0;
        for (int i = 0; i < n; i++) { cx += s.xs[i]; cy += s.ys[i]; }
        cx /= n; cy /= n;
        int far = 0;
        float best = -1;
        for (int i = 0; i < n; i++) {
            float d = dist(cx, cy, s.xs[i], s.ys[i]);
            if (d > best) { best = d; far = i; }
        }
        ArrayList<float[]> pts = new ArrayList<>();
        for (int k = 0; k < n; k++) { int i = (far + k) % n; pts.add(new float[]{s.xs[i], s.ys[i]}); }
        pts.add(new float[]{s.xs[far], s.ys[far]});
        ArrayList<float[]> simp = dp(pts, eps);
        simp.remove(simp.size() - 1); // chiusura duplicata
        // unisci vertici troppo vicini
        ArrayList<float[]> out = new ArrayList<>();
        for (float[] p : simp) {
            if (out.isEmpty() || dist(out.get(out.size() - 1), p) > eps * 1.5f) out.add(p);
        }
        if (out.size() > 2 && dist(out.get(0), out.get(out.size() - 1)) < eps * 1.5f) out.remove(out.size() - 1);
        return out;
    }

    private static boolean isRectLike(ArrayList<float[]> q) {
        for (int i = 0; i < 4; i++) {
            float[] a = q.get((i + 3) % 4), b = q.get(i), c = q.get((i + 1) % 4);
            double v1x = a[0] - b[0], v1y = a[1] - b[1], v2x = c[0] - b[0], v2y = c[1] - b[1];
            double cos = (v1x * v2x + v1y * v2y) / (Math.hypot(v1x, v1y) * Math.hypot(v2x, v2y) + 1e-6);
            if (Math.abs(cos) > 0.3) return false; // ~ ±17°
        }
        return true;
    }

    private static boolean axisAligned(ArrayList<float[]> q) {
        for (int i = 0; i < 4; i++) {
            float[] a = q.get(i), b = q.get((i + 1) % 4);
            double ang = Math.toDegrees(Math.atan2(b[1] - a[1], b[0] - a[0]));
            double m = Math.abs(ang % 90);
            if (Math.min(m, 90 - m) > 12) return false;
        }
        return true;
    }

    private static void snapAngle(float[] l) {
        double ang = Math.toDegrees(Math.atan2(l[3] - l[1], l[2] - l[0]));
        double len = Math.hypot(l[2] - l[0], l[3] - l[1]);
        double snapped = Math.round(ang / 45.0) * 45.0;
        boolean axis = Math.round(snapped) % 90 == 0;
        if (Math.abs(snapped - ang) < (axis ? 8 : 5)) {
            double r = Math.toRadians(snapped);
            l[2] = l[0] + (float) (Math.cos(r) * len);
            l[3] = l[1] + (float) (Math.sin(r) * len);
        }
    }

    private static float[] flatten(ArrayList<float[]> pts, boolean close) {
        int m = pts.size() + (close ? 1 : 0);
        float[] out = new float[m * 2];
        for (int i = 0; i < pts.size(); i++) { out[i * 2] = pts.get(i)[0]; out[i * 2 + 1] = pts.get(i)[1]; }
        if (close) { out[(m - 1) * 2] = pts.get(0)[0]; out[(m - 1) * 2 + 1] = pts.get(0)[1]; }
        return out;
    }

    private static ArrayList<float[]> dp(ArrayList<float[]> pts, float eps) {
        int n = pts.size();
        boolean[] keep = new boolean[n];
        keep[0] = keep[n - 1] = true;
        dpRec(pts, 0, n - 1, eps, keep);
        ArrayList<float[]> out = new ArrayList<>();
        for (int i = 0; i < n; i++) if (keep[i]) out.add(pts.get(i));
        return out;
    }

    private static void dpRec(ArrayList<float[]> pts, int a, int b, float eps, boolean[] keep) {
        if (b <= a + 1) return;
        float best = -1;
        int idx = -1;
        float[] pa = pts.get(a), pb = pts.get(b);
        for (int i = a + 1; i < b; i++) {
            float d = segDist(pts.get(i)[0], pts.get(i)[1], pa[0], pa[1], pb[0], pb[1]);
            if (d > best) { best = d; idx = i; }
        }
        if (best > eps) {
            keep[idx] = true;
            dpRec(pts, a, idx, eps, keep);
            dpRec(pts, idx, b, eps, keep);
        }
    }

    /**
     * Copia del tratto senza il gruppetto di punti finali registrati mentre la penna restava ferma
     * (tremolio della mano): allungherebbero il tratto e sporcherebbero il riconoscimento.
     */
    private static Stroke withoutHoldTail(Stroke s) {
        int n = s.n;
        if (n < 6) return s;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            minX = Math.min(minX, s.xs[i]); maxX = Math.max(maxX, s.xs[i]);
            minY = Math.min(minY, s.ys[i]); maxY = Math.max(maxY, s.ys[i]);
        }
        float r = Math.max(4f, dist(minX, minY, maxX, maxY) * 0.05f);
        // riferimento: media degli ultimi punti (l'ultimo da solo trema)
        float lx = 0, ly = 0;
        for (int i = n - 5; i < n; i++) { lx += s.xs[i]; ly += s.ys[i]; }
        lx /= 5; ly /= 5;
        // k = primo punto da cui in poi il tratto resta tutto vicino alla fine
        // (un punto isolato più lontano è solo tremolio: ci si ferma a tre punti di fila fuori)
        int k = 0, out = 0;
        for (int i = n - 1; i >= 0; i--) {
            if (dist(s.xs[i], s.ys[i], lx, ly) >= r) { if (++out == 3) { k = i + 3; break; } }
            else out = 0;
        }
        if (k >= n - 2 || k < 3) return s;
        // il punto finale è la media del gruppetto, non l'ultimo tremolio
        float cx = 0, cy = 0;
        for (int i = k; i < n; i++) { cx += s.xs[i]; cy += s.ys[i]; }
        cx /= (n - k); cy /= (n - k);
        Stroke t = new Stroke();
        for (int i = 0; i < k; i++) t.add(s.xs[i], s.ys[i], s.ps[i]);
        t.add(cx, cy, s.ps[n - 1]);
        return t;
    }

    private static ArrayList<float[]> pointsOf(Stroke s) {
        ArrayList<float[]> pts = new ArrayList<>();
        for (int i = 0; i < s.n; i++) pts.add(new float[]{s.xs[i], s.ys[i]});
        return pts;
    }

    private static float polyLen(ArrayList<float[]> p) {
        float l = 0;
        for (int i = 1; i < p.size(); i++) l += dist(p.get(i - 1), p.get(i));
        return l;
    }

    static float dist(float ax, float ay, float bx, float by) { return (float) Math.hypot(bx - ax, by - ay); }

    static float dist(float[] a, float[] b) { return dist(a[0], a[1], b[0], b[1]); }

    static float segDist(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay;
        float l2 = dx * dx + dy * dy;
        if (l2 < 1e-6f) return dist(px, py, ax, ay);
        float t = Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / l2));
        return dist(px, py, ax + t * dx, ay + t * dy);
    }
}
