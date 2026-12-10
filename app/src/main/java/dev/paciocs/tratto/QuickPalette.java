package dev.paciocs.tratto;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import java.util.ArrayList;

/**
 * Tavolozza radiale vicino alla punta della penna (clic del tasto della penna, come la squeeze della Pencil Pro su
 * iPad): strumenti in alto, colori in basso, spessori al centro. Un tocco sceglie e chiude; toccando fuori si chiude.
 */
final class QuickPalette extends View {

    interface Host {
        int tool();
        void pickTool(int t);
        int[] colors();
        int currentColor();
        void pickColor(int c);
        /** Spessori dello strumento attuale (penna/evidenziatore), null se non ha spessori. */
        float[] widths();
        float currentWidth();
        void pickWidth(float w);
        /** Colore come appare sullo schermo (modalità scura). */
        int uiColor(int c);
    }

    private static final String[] TOOL_ICONS = {"pen", "highlighter", "eraser", "lasso", "text", "laser"};
    private static final String[] TOOL_NAMES = {"Penna", "Evidenziatore", "Gomma", "Lazo", "Testo", "Puntatore laser"};
    private static final int[] TOOLS = {CanvasView.TOOL_PEN, CanvasView.TOOL_HIGHLIGHTER, CanvasView.TOOL_ERASER,
            CanvasView.TOOL_LASSO, CanvasView.TOOL_TEXT, CanvasView.TOOL_LASER};

    private final Host host;
    private final float d;
    private final float radius, ring, hit;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();

    private static final class Target {
        final float x, y, r; final Runnable action;
        Target(float x, float y, float r, Runnable action) { this.x = x; this.y = y; this.r = r; this.action = action; }
    }
    private final ArrayList<Target> targets = new ArrayList<>();
    private FrameLayout scrim;
    private Runnable onClose;

    private QuickPalette(Context c, Host host) {
        super(c);
        this.host = host;
        d = c.getResources().getDisplayMetrics().density;
        radius = 118 * d;
        ring = 84 * d;
        hit = 24 * d;
        setElevation(12 * d);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setOval(0, 0, v.getWidth(), v.getHeight()); }
        });
        setContentDescription("Tavolozza rapida");
    }

    /** Apre la tavolozza centrata su (x, y) (coordinate di parent), tenendola dentro lo schermo. */
    static QuickPalette show(FrameLayout parent, float x, float y, Host host, Runnable onClose) {
        QuickPalette q = new QuickPalette(parent.getContext(), host);
        q.onClose = onClose;
        FrameLayout scrim = new FrameLayout(parent.getContext());
        scrim.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) q.close();
            return true;
        });
        int size = Math.round(2 * q.radius);
        scrim.addView(q, new FrameLayout.LayoutParams(size, size));
        parent.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        q.scrim = scrim;
        float m = 8 * q.d;
        float cx = Math.max(q.radius + m, Math.min(parent.getWidth() - q.radius - m, x));
        float cy = Math.max(q.radius + m, Math.min(parent.getHeight() - q.radius - m, y));
        q.setTranslationX(cx - q.radius);
        q.setTranslationY(cy - q.radius);
        q.setScaleX(0.6f); q.setScaleY(0.6f); q.setAlpha(0f);
        q.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start();
        return q;
    }

    boolean isOpen() { return scrim != null; }

    void close() {
        if (scrim == null) return;
        final FrameLayout s = scrim;
        scrim = null;
        animate().scaleX(0.7f).scaleY(0.7f).alpha(0f).setDuration(100)
                .withEndAction(() -> { if (s.getParent() instanceof ViewGroup) ((ViewGroup) s.getParent()).removeView(s); }).start();
        if (onClose != null) onClose.run();
    }

    @Override protected void onDraw(Canvas c) {
        targets.clear();
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.SURFACE);
        c.drawCircle(cx, cy, radius, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, d));
        p.setColor(Ui.LINE);
        c.drawCircle(cx, cy, radius - p.getStrokeWidth() / 2, p);

        // strumenti sull'arco in alto (da sinistra a destra)
        int tool = host.tool();
        for (int i = 0; i < TOOLS.length; i++) {
            double a = Math.toRadians(-165 + i * 30);
            float x = cx + (float) (ring * Math.cos(a)), y = cy + (float) (ring * Math.sin(a));
            boolean on = TOOLS[i] == tool;
            if (on) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Ui.ACCENT_SOFT);
                c.drawCircle(x, y, 22 * d, p);
            }
            float s = 24 * d;
            rf.set(x - s / 2, y - s / 2, x + s / 2, y + s / 2);
            Icons.draw(c, TOOL_ICONS[i], rf, on ? Ui.ACCENT : Ui.INK);
            if (TOOLS[i] == CanvasView.TOOL_PEN || TOOLS[i] == CanvasView.TOOL_HIGHLIGHTER) {
                // pallino col colore attuale dello strumento
                int col = TOOLS[i] == tool ? host.currentColor() : -1;
                if (col != -1) {
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(host.uiColor(col));
                    c.drawCircle(x + 9 * d, y + 9 * d, 4 * d, p);
                }
            }
            final int t = TOOLS[i];
            targets.add(new Target(x, y, hit, () -> host.pickTool(t)));
        }

        // colori sull'arco in basso
        int[] cols = host.colors();
        int cur = host.currentColor();
        int n = cols == null ? 0 : Math.min(6, cols.length);
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(165 - i * 30);
            float x = cx + (float) (ring * Math.cos(a)), y = cy + (float) (ring * Math.sin(a));
            boolean on = cols[i] == cur;
            if (on) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2 * d);
                p.setColor(Ui.ACCENT);
                c.drawCircle(x, y, 17 * d, p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(host.uiColor(cols[i]));
            c.drawCircle(x, y, 12 * d, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1, d));
            p.setColor(Ui.LINE);
            c.drawCircle(x, y, 12 * d, p);
            final int col = cols[i];
            targets.add(new Target(x, y, hit, () -> host.pickColor(col)));
        }

        // spessori al centro
        float[] ws = host.widths();
        if (ws != null && ws.length > 0) {
            float cw = host.currentWidth();
            float step = 32 * d, x0 = cx - step * (ws.length - 1) / 2f;
            for (int i = 0; i < ws.length; i++) {
                float x = x0 + i * step;
                boolean on = ws[i] == cw;
                if (on) {
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(Ui.ACCENT_SOFT);
                    rf.set(x - 14 * d, cy - 14 * d, x + 14 * d, cy + 14 * d);
                    c.drawRoundRect(rf, 8 * d, 8 * d, p);
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor(on ? Ui.ACCENT : Ui.INK);
                c.drawCircle(x, cy, (2.5f + i * 2.5f) * d, p);
                final float w = ws[i];
                targets.add(new Target(x, cy, 15 * d, () -> host.pickWidth(w)));
            }
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float x = e.getX(), y = e.getY();
        Target best = null;
        float bd = Float.MAX_VALUE;
        for (Target t : targets) {
            float dd = (float) Math.hypot(t.x - x, t.y - y);
            if (dd <= t.r && dd < bd) { bd = dd; best = t; }
        }
        if (best != null) {
            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            best.action.run();
            close();
        } else if (Math.hypot(x - getWidth() / 2f, y - getHeight() / 2f) > radius) {
            close();
        }
        return true;
    }

    static String toolName(int t) {
        for (int i = 0; i < TOOLS.length; i++) if (TOOLS[i] == t) return TOOL_NAMES[i];
        return "";
    }
}
