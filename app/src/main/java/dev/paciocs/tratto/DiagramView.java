package dev.paciocs.tratto;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * Tela della mappa: sposta e ingrandisce con le dita, tocca un blocco per sceglierlo, trascinalo per spostarlo,
 * tocco doppio per scriverci, tieni premuto un blocco e trascina su un altro per collegarli.
 * Funziona uguale con la penna e col dito.
 */
final class DiagramView extends View {

    interface Host {
        void onSelectionChanged();
        void onEditNode(Diagram.Node n);
        void onEditEdge(Diagram.Edge e);
        /** Tocco doppio sul vuoto: nuovo blocco lì (coordinate della mappa). */
        void onAddAt(float x, float y);
        /** Prima di una modifica fatta col dito (per annulla). */
        void onBeforeChange();
        void onChanged();
    }

    Diagram diagram = new Diagram();
    String selectedNode, selectedEdge, readingNode;
    /** Modalità «collega»: il prossimo blocco toccato viene collegato a quello scelto. */
    boolean linking;

    private final Host host;
    private float tx, ty, scale = 1f;
    private final float d;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ScaleGestureDetector scaler;
    private final GestureDetector gestures;

    private static final int NONE = 0, PAN = 1, DRAG = 2, LINK = 3;
    private int mode = NONE;
    private float lastX, lastY, linkX, linkY;
    private Diagram.Node dragNode;
    private boolean moved, changeNotified;

    DiagramView(Context c, Host host) {
        super(c);
        this.host = host;
        d = c.getResources().getDisplayMetrics().density;
        scaler = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector g) {
                float ns = Math.max(0.15f, Math.min(4f, scale * g.getScaleFactor()));
                float f = ns / scale;
                tx = g.getFocusX() - (g.getFocusX() - tx) * f;
                ty = g.getFocusY() - (g.getFocusY() - ty) * f;
                scale = ns;
                invalidate();
                return true;
            }
        });
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                tap(mx(e.getX()), my(e.getY()), false);
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                tap(mx(e.getX()), my(e.getY()), true);
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                Diagram.Node n = diagram.nodeAt(mx(e.getX()), my(e.getY()));
                if (n == null || scaler.isInProgress()) return;
                selectedNode = n.id;
                selectedEdge = null;
                mode = LINK;
                linkX = mx(e.getX()); linkY = my(e.getY());
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                host.onSelectionChanged();
                invalidate();
            }
        });
        gestures.setIsLongpressEnabled(true);
        setFocusable(true);
    }

    float mx(float sx) { return (sx - tx) / scale; }
    float my(float sy) { return (sy - ty) / scale; }

    /** Centro dello schermo in coordinate della mappa. */
    float[] center() { return new float[]{mx(getWidth() / 2f), my(getHeight() / 2f)}; }

    /** Inquadra tutta la mappa. */
    void fit() {
        if (getWidth() == 0) { post(this::fit); return; }
        RectF b = diagram.bounds();
        b.inset(-60, -60);
        float s = Math.min(getWidth() / b.width(), getHeight() / b.height());
        scale = Math.max(0.15f, Math.min(1.6f, s));
        tx = getWidth() / 2f - b.centerX() * scale;
        ty = getHeight() / 2f - b.centerY() * scale;
        invalidate();
    }

    /** Porta il blocco in vista se è fuori dallo schermo. */
    void reveal(Diagram.Node n) {
        if (n == null || getWidth() == 0) return;
        float sx = n.cx() * scale + tx, sy = n.cy() * scale + ty;
        float m = 80 * d;
        if (sx < m || sx > getWidth() - m || sy < m || sy > getHeight() - m) {
            tx = getWidth() / 2f - n.cx() * scale;
            ty = getHeight() / 2f - n.cy() * scale;
            invalidate();
        }
    }

    private void tap(float x, float y, boolean dbl) {
        Diagram.Node n = diagram.nodeAt(x, y);
        if (linking) {
            linking = false;
            Diagram.Node from = selectedNode == null ? null : diagram.node(selectedNode);
            if (n != null && from != null && n != from) {
                host.onBeforeChange();
                diagram.connect(from.id, n.id);
                host.onChanged();
            }
            host.onSelectionChanged();
            invalidate();
            return;
        }
        if (n != null) {
            boolean again = n.id.equals(selectedNode);
            selectedNode = n.id;
            selectedEdge = null;
            host.onSelectionChanged();
            invalidate();
            if (dbl || again) host.onEditNode(n);
            return;
        }
        Diagram.Edge e = diagram.edgeAt(x, y, 14 / scale + 6);
        if (e != null) {
            boolean again = e == edge();
            selectedEdge = e.from + ">" + e.to;
            selectedNode = null;
            host.onSelectionChanged();
            invalidate();
            if (dbl || again) host.onEditEdge(e);
            return;
        }
        boolean had = selectedNode != null || selectedEdge != null;
        selectedNode = null;
        selectedEdge = null;
        if (had) host.onSelectionChanged();
        invalidate();
        if (dbl) host.onAddAt(x, y);
    }

    Diagram.Edge edge() {
        if (selectedEdge == null) return null;
        for (Diagram.Edge e : diagram.edges) if ((e.from + ">" + e.to).equals(selectedEdge)) return e;
        return null;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        scaler.onTouchEvent(e);
        gestures.onTouchEvent(e);
        int a = e.getActionMasked();
        float x = e.getX(), y = e.getY();
        switch (a) {
            case MotionEvent.ACTION_DOWN: {
                lastX = x; lastY = y;
                moved = false;
                changeNotified = false;
                Diagram.Node n = diagram.nodeAt(mx(x), my(y));
                if (n != null && !linking) { dragNode = n; mode = DRAG; }
                else { dragNode = null; mode = PAN; }
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                if (mode == DRAG && moved) host.onChanged();
                mode = PAN;
                dragNode = null;
                lastX = focusX(e); lastY = focusY(e);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (e.getPointerCount() > 1) {
                    float fx = focusX(e), fy = focusY(e);
                    tx += fx - lastX; ty += fy - lastY;
                    lastX = fx; lastY = fy;
                    invalidate();
                    return true;
                }
                float dx = x - lastX, dy = y - lastY;
                if (!moved && Math.hypot(dx, dy) < 8 * d && mode != LINK) return true;
                moved = true;
                if (mode == LINK) {
                    linkX = mx(x); linkY = my(y);
                } else if (mode == DRAG && dragNode != null) {
                    if (!changeNotified) { host.onBeforeChange(); changeNotified = true; }
                    dragNode.x += dx / scale;
                    dragNode.y += dy / scale;
                    if (!dragNode.id.equals(selectedNode)) { selectedNode = dragNode.id; selectedEdge = null; host.onSelectionChanged(); }
                } else if (mode == PAN) {
                    tx += dx; ty += dy;
                }
                lastX = x; lastY = y;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                int up = e.getActionIndex();
                int keep = up == 0 ? 1 : 0;
                lastX = e.getX(keep); lastY = e.getY(keep);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (mode == LINK) {
                    Diagram.Node from = diagram.node(selectedNode);
                    Diagram.Node to = diagram.nodeAt(mx(x), my(y));
                    if (from != null && to != null && to != from && a == MotionEvent.ACTION_UP) {
                        host.onBeforeChange();
                        diagram.connect(from.id, to.id);
                        host.onChanged();
                    }
                } else if (mode == DRAG && moved) {
                    host.onChanged();
                }
                mode = NONE;
                dragNode = null;
                invalidate();
                return true;
            }
        }
        return true;
    }

    private static float focusX(MotionEvent e) { float s = 0; for (int i = 0; i < e.getPointerCount(); i++) s += e.getX(i); return s / e.getPointerCount(); }
    private static float focusY(MotionEvent e) { float s = 0; for (int i = 0; i < e.getPointerCount(); i++) s += e.getY(i); return s / e.getPointerCount(); }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(Ui.dark ? 0xFF1E1F23 : 0xFFF4F5F7);
        // puntini di riferimento, come un foglio da disegno
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.dark ? 0xFF34363C : 0xFFDADCE1);
        float step = 40 * scale;
        while (step < 14 * d) step *= 2;
        float ox = ((tx % step) + step) % step, oy = ((ty % step) + step) % step;
        float r = Math.max(1f, 1.2f * d);
        for (float yy = oy; yy < getHeight(); yy += step)
            for (float xx = ox; xx < getWidth(); xx += step) c.drawCircle(xx, yy, r, p);

        c.save();
        c.translate(tx, ty);
        c.scale(scale, scale);
        Diagram.Edge se = edge();
        if (se != null) {
            Diagram.Node a = diagram.node(se.from), b = diagram.node(se.to);
            if (a != null && b != null) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(14);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(0x401E63C4);
                c.drawLine(a.cx(), a.cy(), b.cx(), b.cy(), p);
            }
        }
        diagram.draw(c, selectedNode, readingNode);
        if (mode == LINK && selectedNode != null) {
            Diagram.Node a = diagram.node(selectedNode);
            if (a != null) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(4 / Math.max(0.3f, scale) * 1.2f);
                p.setColor(0xFF1E63C4);
                p.setPathEffect(new android.graphics.DashPathEffect(new float[]{12, 10}, 0));
                c.drawLine(a.cx(), a.cy(), linkX, linkY, p);
                p.setPathEffect(null);
                Diagram.Node to = diagram.nodeAt(linkX, linkY);
                if (to != null && to != a) {
                    RectF g = to.rect();
                    g.inset(-10, -10);
                    c.drawRoundRect(g, 14, 14, p);
                }
            }
        }
        c.restore();
        if (linking) {
            String s = "Tocca il blocco da collegare";
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(14 * d * getResources().getConfiguration().fontScale);
            float w = p.measureText(s) + 32 * d, h = 40 * d;
            RectF rr = new RectF((getWidth() - w) / 2, getHeight() - h - 96 * d, (getWidth() + w) / 2, getHeight() - 96 * d);
            p.setColor(Ui.ACCENT);
            c.drawRoundRect(rr, h / 2, h / 2, p);
            p.setColor(Ui.ON_ACCENT);
            c.drawText(s, rr.left + 16 * d, rr.centerY() + 5 * d, p);
        }
    }
}
