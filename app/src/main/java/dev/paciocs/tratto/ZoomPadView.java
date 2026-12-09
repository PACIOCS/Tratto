package dev.paciocs.tratto;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Finestra di zoom: mostra ingrandita la zona {@link CanvasView#zoomBox} e permette di scriverci.
 * Quando si scrive oltre la linea guida, il riquadro avanza da solo.
 */
public class ZoomPadView extends View {
    private final CanvasView cv;
    private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private int pointerId = -1;
    private boolean active;
    public boolean autoAdvance = true;
    private float lastX;

    public ZoomPadView(Context c, CanvasView cv) {
        super(c);
        this.cv = cv;
        density = getResources().getDisplayMetrics().density;
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(1.5f * density);
        guide.setColor(0x662F5D8A);
        guide.setPathEffect(new DashPathEffect(new float[]{6 * density, 5 * density}, 0));
        setBackgroundColor(Ui.WORKSPACE);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        fitAspect();
    }

    public void fitAspect() {
        if (getWidth() == 0) return;
        RectF b = cv.zoomBox;
        b.bottom = b.top + b.width() * getHeight() / (float) getWidth();
        clampBox();
    }

    public void setZoomWidth(float units) {
        RectF b = cv.zoomBox;
        float cx = b.left;
        b.right = cx + Math.max(120, Math.min(800, units));
        fitAspect();
        invalidate();
        cv.invalidate();
    }

    private Page page() { return cv.getNote().pages.get(Math.min(cv.zoomPage, cv.pageCount() - 1)); }

    private void clampBox() {
        Page p = page();
        RectF b = cv.zoomBox;
        float w = b.width(), h = b.height();
        if (b.left < 0) b.offsetTo(0, b.top);
        if (b.right > p.w) b.offsetTo(p.w - w, b.top);
        if (b.top < 0) b.offsetTo(b.left, 0);
        if (b.bottom > p.h) b.offsetTo(b.left, Math.max(0, p.h - h));
    }

    /** Avanza verso destra; a fine riga va a capo. */
    public void advance() {
        RectF b = cv.zoomBox;
        Page p = page();
        float step = b.width() * 0.62f;
        if (b.right + 1 >= p.w - 2) newLine();
        else { b.offset(Math.min(step, p.w - b.right), 0); }
        clampBox();
        changed();
    }

    public void newLine() {
        RectF b = cv.zoomBox;
        Page p = page();
        float margin = 30;
        float w = b.width(), h = b.height();
        float ny = b.top + h * 0.9f;
        if (ny + h > p.h) {
            if (cv.zoomPage < cv.pageCount() - 1) {
                cv.zoomPage++;
                ny = 60;
                cv.scrollToPage(cv.zoomPage);
            } else ny = p.h - h;
        }
        b.set(margin, ny, margin + w, ny + h);
        clampBox();
        changed();
    }

    public void back() {
        RectF b = cv.zoomBox;
        b.offset(-b.width() * 0.62f, 0);
        clampBox();
        changed();
    }

    public void moveVertical(float dir) {
        RectF b = cv.zoomBox;
        b.offset(0, dir * b.height() * 0.5f);
        clampBox();
        changed();
    }

    private void changed() {
        invalidate();
        cv.invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        if (cv.getNote() == null) return;
        RectF b = cv.zoomBox;
        float s = getWidth() / b.width();
        c.save();
        c.scale(s, s);
        c.translate(-b.left, -b.top);
        Page p = page();
        c.clipRect(0, 0, p.w, p.h);
        int layer = cv.inverted(p) ? c.saveLayer(b, cv.invertPaint) : -1;
        cv.drawPageContent(c, Math.min(cv.zoomPage, cv.pageCount() - 1));
        if (layer >= 0) c.restoreToCount(layer);
        c.restore();
        if (autoAdvance) {
            float gx = getWidth() * 0.8f;
            c.drawLine(gx, 0, gx, getHeight(), guide);
        }
    }

    private float px(float x) { return cv.zoomBox.left + x * cv.zoomBox.width() / getWidth(); }

    private float py(float y) { return cv.zoomBox.top + y * cv.zoomBox.height() / getHeight(); }

    private int toolFor(MotionEvent e) {
        boolean eraser = e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
                || (e.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0;
        if (eraser) return CanvasView.TOOL_ERASER;
        int t = cv.tool;
        if (t == CanvasView.TOOL_PEN || t == CanvasView.TOOL_HIGHLIGHTER || t == CanvasView.TOOL_ERASER) return t;
        return CanvasView.TOOL_PEN;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (cv.getNote() == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                boolean stylus = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS || e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER;
                if (stylus) { cv.stylusSeen = true; requestUnbufferedDispatch(e); }
                boolean fingerOk = cv.fingerMode == CanvasView.FINGER_DRAW || (cv.fingerMode == CanvasView.FINGER_AUTO && !cv.stylusSeen);
                if (!stylus && !fingerOk) { active = false; return true; }
                pointerId = e.getPointerId(0);
                active = true;
                float p = stylus && cv.pressureOn ? e.getPressure() : 0.5f;
                cv.inkBegin(Math.min(cv.zoomPage, cv.pageCount() - 1), px(e.getX()), py(e.getY()), p, toolFor(e), cv.zoomBox.width() / getWidth());
                lastX = e.getX();
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!active) return true;
                int i = e.findPointerIndex(pointerId);
                if (i < 0) return true;
                boolean stylus = e.getToolType(i) == MotionEvent.TOOL_TYPE_STYLUS;
                for (int h = 0; h < e.getHistorySize(); h++) {
                    float p = stylus && cv.pressureOn ? e.getHistoricalPressure(i, h) : 0.5f;
                    cv.inkMove(px(e.getHistoricalX(i, h)), py(e.getHistoricalY(i, h)), p);
                }
                cv.inkMove(px(e.getX(i)), py(e.getY(i)), stylus && cv.pressureOn ? e.getPressure(i) : 0.5f);
                lastX = e.getX(i);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                return true;
            case MotionEvent.ACTION_UP: {
                if (!active) return true;
                active = false;
                if ((e.getFlags() & MotionEvent.FLAG_CANCELED) != 0) cv.inkCancel(); else cv.inkEnd();
                if (autoAdvance && lastX > getWidth() * 0.8f) advance();
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                if (active) cv.inkCancel();
                active = false;
                invalidate();
                return true;
        }
        return true;
    }
}
