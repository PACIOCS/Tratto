package dev.paciocs.tratto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.RenderNode;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.widget.OverScroller;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tela dell'editor: pagine impilate in verticale, zoom e scorrimento, input da penna con pressione,
 * palm rejection, gomma, lazo, testo, laser, forme. Coordinate "documento": larghezza pagina 1000.
 */
public class CanvasView extends View {

    public static final int TOOL_PEN = 0, TOOL_HIGHLIGHTER = 1, TOOL_ERASER = 2, TOOL_LASSO = 3,
            TOOL_TEXT = 4, TOOL_LASER = 5;
    public static final int ERASE_PARTIAL = 0, ERASE_STROKE = 1, ERASE_HIGHLIGHTER = 2;
    public static final int FINGER_AUTO = 0, FINGER_DRAW = 1, FINGER_NAVIGATE = 2;

    public interface Host {
        void onContentChanged();
        void onHistoryChanged();
        void onSelectionChanged(boolean has);
        void onTransformChanged();
        void onPageChanged(int current, int total);
        void onEditText(int pageIdx, TextItem item, boolean isNew);
        void onSeek(int recId, int timeMs);
        /** Registrazione in corso: id, altrimenti -1. */
        int recordingId();
        int recordingTimeMs();
        void onZoomBoxMoved();
        /** Un tratto di gomma è finito (per "torna alla penna dopo aver cancellato"). */
        void onEraserDone();
        /** Tocco sul nome della nota, sopra la prima pagina. */
        default void onTitleTap() { }
        /** Clic del tasto della penna senza scrivere (in aria): x, y in coordinate della tela. */
        default void onStylusButtonClick(float x, float y) { }
    }

    // ------------------------------------------------------------ stato documento
    private Note note;
    private Host host;
    private PdfRenderer pdf;
    public final History history = new History();

    private static final float GAP = 28f;
    private float[] pageTop = new float[0], pageLeft = new float[0];
    private float totalH = 0, totalW = Page.WIDTH;

    // ------------------------------------------------------------ trasformazione
    private float scale = 1f, tx = 0, ty = 0, fitScale = 1f;
    private boolean laidOut = false;
    private final OverScroller scroller;
    private VelocityTracker velocity;

    // ------------------------------------------------------------ impostazioni strumenti
    public int tool = TOOL_PEN;
    public int penColor = 0xFF1B1B1F, penStyle = Stroke.BALLPOINT;
    public float penWidth = 3.2f;
    public int hlColor = 0xFFFFD54F;
    public float hlWidth = 22f;
    public boolean hlStraight = false;
    public int eraserMode = ERASE_PARTIAL;
    public float eraserSizeDp = 18f;
    public boolean lassoRect = false;
    public boolean shapeAuto = false;
    public boolean pressureOn = true;
    public int fingerMode = FINGER_AUTO;
    public boolean stylusSeen = false;
    public int laserColor = 0xFFFF3B30;
    public int textSizeUnits = 28, textStyle = 0;

    // impostazioni (vedi Settings)
    public boolean palmRejection = true, gestureUndo = true, haptics = true, hoverCursor = true, autoAddPages = true;
    public int pressureCurve = 1, smoothing = 30, stylusButtonAction = 0, shapeHoldMs = 600;
    public boolean eraserReturns = false;
    private float smX, smY;

    /** Modalità scura delle pagine: inverte la luminosità mantenendo le tinte. */
    public boolean invertPages = false;
    public final Paint invertPaint = new Paint();
    { invertPaint.setColorFilter(invertFilter()); }

    /** Filtro della modalità scura delle pagine (usato anche dalle miniature della libreria). */
    public static android.graphics.ColorMatrixColorFilter invertFilter() {
        android.graphics.ColorMatrix inv = new android.graphics.ColorMatrix(new float[]{
                -1, 0, 0, 0, 255, 0, -1, 0, 0, 255, 0, 0, -1, 0, 255, 0, 0, 0, 1, 0});
        android.graphics.ColorMatrix hue = new android.graphics.ColorMatrix(new float[]{
                -0.574f, 1.43f, 0.144f, 0, 0, 0.426f, 0.43f, 0.144f, 0, 0, 0.426f, 1.43f, -0.856f, 0, 0, 0, 0, 0, 1, 0});
        android.graphics.ColorMatrix soft = new android.graphics.ColorMatrix(new float[]{
                0.86f, 0, 0, 0, 30, 0, 0.86f, 0, 0, 30, 0, 0, 0.86f, 0, 32, 0, 0, 0, 1, 0});
        inv.postConcat(hue);
        inv.postConcat(soft);
        return new android.graphics.ColorMatrixColorFilter(inv);
    }

    public boolean inverted(Page p) { return invertPages && !p.isDark(); }

    /** Righe del foglio su cui allineare il testo, oppure null. */
    public float[] textGrid(Page p) {
        return p.pdfIndex < 0 ? Templates.lineGrid(p.template, p.h, note != null && note.whiteboard) : null;
    }

    public void panBy(float dx, float dy) { tx += dx; ty += dy; transformChanged(); }

    /** Tocco sul quadratino di una lista di controllo: lo spunta o lo toglie. */
    private boolean toggleCheckbox(Page p, TextItem t, float px, float py) {
        android.text.StaticLayout l = t.layout();
        int line = l.getLineForVertical((int) (py - t.y));
        int start = l.getLineStart(line);
        String s = t.text;
        int i = start;
        while (i < s.length() && s.charAt(i) == ' ') i++;
        if (i >= s.length() || (s.charAt(i) != '\u2610' && s.charAt(i) != '\u2611')) return false;
        float cx = t.x + l.getPrimaryHorizontal(i);
        if (px < cx - t.size * 0.4f || px > cx + t.size * 1.3f) return false;
        TextItem before = (TextItem) t.copy();
        char nc = s.charAt(i) == '\u2610' ? '\u2611' : '\u2610';
        t.text = s.substring(0, i) + nc + s.substring(i + 1);
        ArrayList<Item> its = new ArrayList<>(); its.add(t);
        ArrayList<Item> bl = new ArrayList<>(); bl.add(before);
        ArrayList<Item> al = new ArrayList<>(); al.add(t.copy());
        history.push(new History.Modify(p, its, bl, al));
        p.touch();
        changed();
        if (haptics) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        invalidate();
        return true;
    }

    /** Colore come appare davvero sulla pagina corrente (invertito in modalità scura). */
    public int shownColor(int c) {
        if (note == null || note.pages.isEmpty()) return c;
        Page p = note.pages.get(Math.min(currentPage(), note.pages.size() - 1));
        if (p.isDark()) {
            synchronized (Renderer.class) {
                boolean was = Renderer.darkPaper;
                Renderer.darkPaper = true;
                try { return Renderer.ink(c); } finally { Renderer.darkPaper = was; }
            }
        }
        return inverted(p) ? (invertColor(c) & 0x00FFFFFF) | (c & 0xFF000000) : c;
    }

    /** Colore invertito come lo produce invertPaint (per lo sfondo della lavagna). */
    public static int invertColor(int c) {
        float r = 255 - ((c >> 16) & 255), g = 255 - ((c >> 8) & 255), b = 255 - (c & 255);
        float r2 = -0.574f * r + 1.43f * g + 0.144f * b, g2 = 0.426f * r + 0.43f * g + 0.144f * b, b2 = 0.426f * r + 1.43f * g - 0.856f * b;
        int R = (int) Math.max(0, Math.min(255, r2 * 0.86f + 30)), G = (int) Math.max(0, Math.min(255, g2 * 0.86f + 30)), B = (int) Math.max(0, Math.min(255, b2 * 0.86f + 32));
        return 0xFF000000 | (R << 16) | (G << 8) | B;
    }

    public void applySettings(Context c) {
        invertPages = Ui.dark && Settings.darkPages(c);
        palmRejection = Settings.palmRejection(c);
        fingerMode = Settings.fingerMode(c);
        pressureOn = Settings.pressure(c);
        pressureCurve = Settings.pressureCurve(c);
        smoothing = Settings.smoothing(c);
        showTitle = Settings.showNoteTitle(c);
        stylusButtonAction = Settings.stylusButton(c);
        eraserReturns = Settings.eraserReturns(c);
        shapeAuto = Settings.shapeAuto(c);
        shapeHoldMs = Settings.shapeHoldMs(c);
        gestureUndo = Settings.gestureUndo(c);
        haptics = Settings.haptics(c);
        hoverCursor = Settings.hoverCursor(c);
        autoAddPages = Settings.autoAddPages(c);
        invalidate();
    }

    // ------------------------------------------------------------ input
    private static final int S_NONE = 0, S_DRAW = 1, S_NAV = 2, S_SEL = 3, S_IGNORE = 4, S_TAP = 5, S_RULER = 6;
    private int state = S_NONE;
    private int drawPointerId = -1;
    private boolean drawIsStylus;
    private float downX, downY;
    private long downTime;

    // tratto in corso (input astratto in coordinate pagina)
    private int inkPage = -1;
    private int inkTool;
    private Stroke live;
    private float lastPX, lastPY, smoothP = 0.5f;
    private float unitsPerPx = 1f;
    private boolean shapeLocked = false;
    private float[] shapePts;          // forma riconosciuta (punti chiave)
    private float shapeLockX, shapeLockY;
    private RectF shapeBounds;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float holdAnchorX, holdAnchorY;
    private final Runnable holdRunnable = this::onHold;
    private ArrayList<Item> eraseSnapshot;
    private boolean inkFromToolbar = true;
    private float lastEraseX, lastEraseY;
    private boolean erasedSomething;
    private final ArrayList<PointF> lassoPts = new ArrayList<>();
    private float lassoX0, lassoY0;

    // navigazione
    private float navLastX, navLastY, pinchStartDist, pinchStartScale, pinchDocX, pinchDocY;
    private int maxPointers;
    private long multiDownTime;
    private boolean multiMoved;

    // selezione
    private final ArrayList<Item> selection = new ArrayList<>();
    private int selPage = -1;
    private static final int SEL_MOVE = 0, SEL_SCALE = 1, SEL_ROTATE = 2;
    private int selMode;
    private ArrayList<Item> selBefore;
    private RectF selStartBounds;
    private float selDownPX, selDownPY;
    private static ArrayList<Item> clipboard = new ArrayList<>();

    // laser
    private static class LaserStroke { final ArrayList<float[]> pts = new ArrayList<>(); long last; }
    private final ArrayList<LaserStroke> laser = new ArrayList<>();
    private long laserLast;

    // palm rejection
    private long lastStylusTime;
    /** Vista al momento del tocco: se la penna arriva mentre il palmo sta già scorrendo, si torna qui. */
    private float downTx, downTy, downScale;

    // tratto in corso: i pezzi già chiusi non si ricalcolano a ogni movimento (con tratti lunghi
    // ricostruire tutto il contorno faceva restare indietro l'inchiostro rispetto alla penna)
    private static final int LIVE_CHUNK = 40;
    private final ArrayList<Stroke> liveChunks = new ArrayList<>();
    private Stroke liveChunksOf;
    private int liveChunkEnd;
    // punta vera della penna (la levigatura tiene il tratto un po' indietro) e punti previsti
    private boolean tailOn;
    private float tailX, tailY;
    private final float[] predX = new float[24], predY = new float[24];
    private int predN;
    private android.view.MotionPredictor predictor;
    private final Paint pTail = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Spazio in alto coperto dagli strumenti fluttuanti: la prima pagina parte sotto. */
    public float topInset = 0;

    /** Altezza dei pannelli in alto (cambia con lo schermo): se la nota è in cima, resta in cima. */
    public void setTopInset(float v) {
        if (Math.abs(v - topInset) < 1) return;
        boolean atTop = laidOut && note != null && !note.whiteboard && !horizontalLayout()
                && ty >= 20 * density + topInset + titleSpace() - 1;
        topInset = v;
        if (atTop) ty = 20 * density + topInset + titleSpace();
        clamp();
        invalidate();
    }

    // righello (in coordinate schermo)
    public boolean rulerOn = false;
    private float rulerX, rulerY, rulerAngle;
    private int rulerSnap = 0;
    private float rStartX, rStartY, rStartAngle, rFingerAngle, rMidX, rMidY;
    private boolean rulerRotating;
    private final Paint pRuler = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pRulerText = new Paint(Paint.ANTI_ALIAS_FLAG);

    public void setRuler(boolean on) {
        rulerOn = on;
        if (on && rulerX == 0 && rulerY == 0) { rulerX = getWidth() / 2f; rulerY = getHeight() / 2f; rulerAngle = 0; }
        invalidate();
    }

    private float rulerHalf() { return 42 * density; }

    /** Distanza con segno dal centro del righello lungo la sua normale. */
    private float rulerNormal(float x, float y) {
        double a = Math.toRadians(rulerAngle);
        return (float) (-(x - rulerX) * Math.sin(a) + (y - rulerY) * Math.cos(a));
    }

    private boolean onRuler(float x, float y) { return rulerOn && Math.abs(rulerNormal(x, y)) <= rulerHalf(); }

    /** Proietta un punto sul bordo del righello (lato rulerSnap). */
    private float[] snapToRuler(float x, float y) {
        double a = Math.toRadians(rulerAngle);
        float dx = (float) Math.cos(a), dy = (float) Math.sin(a), nx = -dy, ny = dx;
        float t = (x - rulerX) * dx + (y - rulerY) * dy;
        float off = rulerSnap * (rulerHalf() + 1.5f * density);
        return new float[]{rulerX + dx * t + nx * off, rulerY + dy * t + ny * off};
    }

    private void drawRuler(Canvas c) {
        if (!rulerOn) return;
        float half = rulerHalf(), L = (float) Math.hypot(getWidth(), getHeight());
        c.save();
        c.translate(rulerX, rulerY);
        c.rotate(rulerAngle);
        pRuler.setStyle(Paint.Style.FILL);
        pRuler.setColor(Ui.dark ? 0xE62A2B30 : 0xE6F6F5F1);
        c.drawRect(-L, -half, L, half, pRuler);
        pRuler.setStyle(Paint.Style.STROKE);
        pRuler.setStrokeWidth(1.2f * density);
        pRuler.setColor(Ui.dark ? 0x66FFFFFF : 0x55000000);
        c.drawLine(-L, -half, L, -half, pRuler);
        c.drawLine(-L, half, L, half, pRuler);
        // tacche in millimetri della pagina
        float pxMm = Page.MM * scale;
        int every = pxMm >= 5 * density ? 1 : pxMm * 5 >= 5 * density ? 5 : 10;
        pRulerText.setColor(Ui.dark ? 0xCCFFFFFF : 0xCC000000);
        pRulerText.setTextSize(10 * density);
        pRulerText.setTextAlign(Paint.Align.CENTER);
        int maxMm = (int) (L / pxMm) + 1;
        for (int mm = -maxMm; mm <= maxMm; mm += every) {
            float x = mm * pxMm;
            float len = mm % 10 == 0 ? 14 * density : mm % 5 == 0 ? 9 * density : 5 * density;
            c.drawLine(x, -half, x, -half + len, pRuler);
            c.drawLine(x, half, x, half - len, pRuler);
            if (mm % 10 == 0 && pxMm * 10 > 22 * density) c.drawText(String.valueOf(Math.abs(mm / 10)), x, -half + 26 * density, pRulerText);
        }
        // angolo al centro
        String deg = Math.round(((rulerAngle % 360) + 360) % 360) + "°";
        pRulerText.setTextSize(13 * density);
        pRuler.setStyle(Paint.Style.FILL);
        pRuler.setColor(Ui.ACCENT);
        float tw = pRulerText.measureText(deg) + 16 * density;
        c.drawRoundRect(new RectF(-tw / 2, 4 * density, tw / 2, 26 * density), 11 * density, 11 * density, pRuler);
        pRulerText.setColor(Ui.dark ? 0xFF0E0E10 : 0xFFFFFFFF);
        c.drawText(deg, 0, 20 * density, pRulerText);
        c.restore();
    }

    // hover
    private boolean hovering;
    private float hoverX, hoverY;

    // riproduzione audio
    private Renderer.Playback playback;
    public boolean playbackMode = false;

    // finestra zoom
    public boolean zoomBoxOn = false;
    public int zoomPage = 0;
    public final RectF zoomBox = new RectF(60, 120, 360, 220);

    // ------------------------------------------------------------ cache
    private static class PageCache {
        RenderNode node;
        int version = -1, faded = -1;
        Bitmap pdfUsed;
        boolean playbackOn, inverted;
    }

    /** Disegna con le foto corrette per la pagina invertita (vedi Renderer.invertImages). */
    private void withImages(boolean inv, Runnable draw) {
        synchronized (Renderer.class) {
            Renderer.invertImages = inv;
            try { draw.run(); } finally { Renderer.invertImages = false; }
        }
    }

    private final WeakHashMap<Page, PageCache> caches = new WeakHashMap<>();
    private final LruCache<Integer, Bitmap> pdfCache = new LruCache<Integer, Bitmap>(96 * 1024 * 1024) {
        @Override protected int sizeOf(Integer k, Bitmap b) { return b.getByteCount(); }
    };
    private final LruCache<String, Bitmap> imgCache = new LruCache<String, Bitmap>(96 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private final HashSet<String> pending = new HashSet<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    public final Renderer.Images images = file -> {
        Bitmap b = imgCache.get(file);
        if (b != null) return b;
        if (note != null && pending.add("img:" + file)) {
            final File f = note.file(file);
            worker.execute(() -> {
                Bitmap bm = PdfTools.loadImage(f, 2048);
                post(() -> {
                    pending.remove("img:" + file);
                    if (bm != null) imgCache.put(file, bm);
                    touchAllPages();
                });
            });
        }
        return null;
    };

    // ------------------------------------------------------------ paint
    private final Paint pShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSelFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pHandle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pLasso = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pCursor = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pLaser = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pLaserCore = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pZoom = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    public CanvasView(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        scroller = new OverScroller(c);
        setFocusable(true);
        pShadow.setColor(Ui.dark ? 0x66000000 : 0x1F000000);
        pShadow.setMaskFilter(new BlurMaskFilter(6 * density, BlurMaskFilter.Blur.NORMAL));
        pSel.setStyle(Paint.Style.STROKE);
        pSel.setColor(Ui.ACCENT);
        pSel.setStrokeWidth(1.5f * density);
        pSel.setPathEffect(new DashPathEffect(new float[]{6 * density, 4 * density}, 0));
        pSelFill.setColor((Ui.ACCENT & 0x00FFFFFF) | 0x14000000);
        pHandle.setColor(Ui.ACCENT);
        pLasso.setStyle(Paint.Style.STROKE);
        pLasso.setColor(Ui.ACCENT);
        pLasso.setStrokeWidth(1.6f * density);
        pLasso.setPathEffect(new DashPathEffect(new float[]{5 * density, 4 * density}, 0));
        pCursor.setStyle(Paint.Style.STROKE);
        pCursor.setStrokeWidth(1.2f * density);
        pLaser.setStyle(Paint.Style.STROKE);
        pLaser.setStrokeCap(Paint.Cap.ROUND);
        pLaser.setStrokeJoin(Paint.Join.ROUND);
        pLaserCore.setStyle(Paint.Style.STROKE);
        pLaserCore.setStrokeCap(Paint.Cap.ROUND);
        pLaserCore.setStrokeJoin(Paint.Join.ROUND);
        pZoom.setStyle(Paint.Style.STROKE);
        pZoom.setStrokeWidth(2 * density);
        pZoom.setColor((Ui.ACCENT & 0x00FFFFFF) | 0xCC000000);
    }

    public void setHost(Host h) { host = h; }

    public void setNote(Note n, PdfRenderer renderer) {
        note = n;
        pdf = renderer;
        layoutPages();
        invalidate();
    }

    public Note getNote() { return note; }

    public void release() {
        worker.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        if (front != null) { try { front.release(true); } catch (RuntimeException ignored) { } front = null; }
    }

    // ================================================================ inchiostro immediato (front buffer)
    //
    // Con il disegno normale ogni fotogramma passa per due o tre buffer prima di arrivare allo schermo:
    // l'inchiostro resta indietro di 30-50 ms. Il tratto in corso viene quindi disegnato anche
    // direttamente nel buffer già sullo schermo (una SurfaceView sopra la tela), pezzo per pezzo
    // appena arrivano i punti della penna. A penna alzata, quando la tela mostra il tratto, lo strato
    // si nasconde. La tela continua a disegnare il tratto, così se lo strato non c'è non cambia nulla.

    private static final class FrontSeg {
        Stroke s;
        final Matrix m = new Matrix();
        final RectF clip = new RectF();
        final ArrayList<RectF> holes = new ArrayList<>();
        boolean dark, invert, clear;
    }

    private androidx.graphics.lowlatency.CanvasFrontBufferedRenderer<FrontSeg> front;
    private Stroke frontOf;
    private int frontDrawn;
    private boolean frontClean = true, frontOn;
    /** Zone coperte dai pannelli dell'editor: l'inchiostro immediato non ci va sopra. */
    public final ArrayList<View> frontHoles = new ArrayList<>();
    private final Paint frontInvert = new Paint();
    private final Runnable frontHide = this::frontHideNow;

    /** Collega lo strato a bassa latenza (dall'editor). Se il dispositivo non lo regge si resta come prima. */
    public void attachFrontBuffer(android.view.SurfaceView sv) {
        frontInvert.setColorFilter(invertFilter());
        try {
            front = new androidx.graphics.lowlatency.CanvasFrontBufferedRenderer<>(sv,
                    new androidx.graphics.lowlatency.CanvasFrontBufferedRenderer.Callback<FrontSeg>() {
                @Override public void onDrawFrontBufferedLayer(Canvas c, int bw, int bh, FrontSeg f) { drawFront(c, f); }
                @Override public void onDrawMultiBufferedLayer(Canvas c, int bw, int bh, java.util.Collection<? extends FrontSeg> params) {
                    c.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR);
                }
            });
        } catch (Throwable t) {
            front = null;
        }
    }

    /** Thread di disegno dello strato: solo il pezzo nuovo del tratto. */
    /** Lo strato ha disegnato davvero almeno una volta (da allora la tela può lasciargli il tratto in corso). */
    private volatile boolean frontWorks;

    private void drawFront(Canvas c, FrontSeg f) {
        frontWorks = true;
        if (f.clear) c.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR);
        if (f.s == null) return;
        c.save();
        for (RectF h : f.holes) c.clipOutRect(h);
        c.concat(f.m);
        c.clipRect(f.clip);
        int layer = -1;
        if (f.invert) {
            RectF b = new RectF();
            f.s.path().computeBounds(b, false);
            float w = f.s.width * 2 + 4;
            b.inset(-w, -w);
            layer = c.saveLayer(b, frontInvert);
        }
        synchronized (Renderer.class) {
            boolean was = Renderer.darkPaper;
            Renderer.darkPaper = f.dark;
            try { Renderer.drawStroke(c, f.s, 1f); } finally { Renderer.darkPaper = was; }
        }
        if (layer >= 0) c.restoreToCount(layer);
        c.restore();
    }

    /** Solo tratti a tinta unita: le texture e i colori che cambiano lungo il tratto non si possono dividere in pezzi. */
    private static boolean frontStyle(Stroke s) {
        if (s.tool != Stroke.PEN || (s.color >>> 24) != 0xFF) return false;
        return s.style == Stroke.BALLPOINT || s.style == Stroke.FOUNTAIN || s.style == Stroke.BRUSH || s.style == Stroke.MARKER;
    }

    /** Dopo ogni gruppo di punti della penna: manda allo strato il pezzo nuovo. */
    private void frontPush() {
        Stroke s = live;
        if (front == null || s == null || !drawIsStylus || shapeLocked || rulerSnap != 0 || inkPage < 0
                || inkPage >= note.pages.size() || !frontStyle(s)) return;
        if (frontOf != s) { frontOf = s; frontDrawn = 0; }
        if (s.n <= frontDrawn) return;
        int from = Math.max(0, frontDrawn - 1);
        FrontSeg f = new FrontSeg();
        f.s = subStroke(s, from, s.n - 1);
        Page p = note.pages.get(inkPage);
        f.m.setScale(scale, scale);
        f.m.postTranslate(tx + pageLeft[inkPage] * scale, ty + pageTop[inkPage] * scale);
        f.clip.set(0, 0, p.w, p.h);
        f.dark = p.isDark();
        f.invert = inverted(p);
        f.clear = frontClean;
        int[] me = new int[2], it = new int[2];
        getLocationInWindow(me);
        for (View v : frontHoles) {
            if (v == null || v.getVisibility() != View.VISIBLE || !v.isAttachedToWindow()) continue;
            v.getLocationInWindow(it);
            float l = it[0] - me[0], t = it[1] - me[1];
            f.holes.add(new RectF(l, t, l + v.getWidth(), t + v.getHeight()));
        }
        frontDrawn = s.n;
        frontClean = false;
        frontOn = true;
        handler.removeCallbacks(frontHide);
        try { front.renderFrontBufferedLayer(f); } catch (RuntimeException e) { front = null; }
    }

    /** A penna alzata: si nasconde lo strato appena la tela ha mostrato il tratto. */
    private void frontScheduleHide() {
        if (!frontOn) return;
        handler.removeCallbacks(frontHide);
        handler.postDelayed(frontHide, 120);
    }

    /** Subito (la vista si sposta, il tratto diventa una forma, si annulla): lo strato non deve restare indietro. */
    private void frontHideNow() {
        handler.removeCallbacks(frontHide);
        frontOf = null;
        if (front == null || !frontOn) return;
        frontOn = false;
        frontClean = true;
        try { front.cancel(); } catch (RuntimeException e) { front = null; }
    }

    // ================================================================ layout pagine

    /** Pagine una sotto l'altra attaccate (si scrive di continuo dall'una all'altra); la lavagna non ne ha. */
    private float vGap() { return note != null && note.whiteboard ? GAP : 0; }

    private final Paint pPageJoin = new Paint();

    /** Linea blu più spessa dove una pagina finisce e comincia la successiva. */
    private void drawPageJoins(Canvas canvas) {
        if (note.whiteboard || horizontalLayout()) return;
        int W = getWidth(), H = getHeight();
        pPageJoin.setColor(Ui.ACCENT);
        float th = Math.max(2f, 2.5f * density);
        for (int i = 1; i < note.pages.size(); i++) {
            float y = ty + pageTop[i] * scale;
            if (y < -th || y > H + th) continue;
            Page p = note.pages.get(i), q = note.pages.get(i - 1);
            float l = tx + Math.min(pageLeft[i], pageLeft[i - 1]) * scale;
            float r = tx + Math.max(pageLeft[i] + p.w, pageLeft[i - 1] + q.w) * scale;
            canvas.drawRect(Math.max(0, l), y - th / 2f, Math.min(W, r), y + th / 2f, pPageJoin);
        }
    }

    public void layoutPages() {
        if (note == null) return;
        int n = note.pages.size();
        pageTop = new float[n];
        pageLeft = new float[n];
        if (note.horizontal && !note.whiteboard) {
            float x = 0, maxH = 0;
            for (int i = 0; i < n; i++) {
                pageLeft[i] = x;
                x += note.pages.get(i).w + GAP;
                maxH = Math.max(maxH, note.pages.get(i).h);
            }
            totalW = Math.max(0, x - GAP);
            totalH = maxH;
        } else {
            float y = 0, maxW = 0;
            for (int i = 0; i < n; i++) {
                pageTop[i] = y;
                y += note.pages.get(i).h + vGap();
                maxW = Math.max(maxW, note.pages.get(i).w);
            }
            totalH = Math.max(0, y - vGap());
            totalW = maxW;
        }
        clamp();
        notifyPage();
    }

    public float pageTop(int i) { return pageTop[i]; }

    public int pageCount() { return note == null ? 0 : note.pages.size(); }

    private boolean horizontalLayout() { return note != null && note.horizontal && !note.whiteboard; }

    /** Pagina sotto un punto in coordinate documento (la più vicina se nel vuoto). */
    private int pageAt(float dx, float dy) {
        if (!horizontalLayout()) return pageAtDocY(dy);
        int best = 0;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < pageLeft.length; i++) {
            Page p = note.pages.get(i);
            if (dx >= pageLeft[i] && dx <= pageLeft[i] + p.w) return i;
            float d = Math.min(Math.abs(dx - pageLeft[i]), Math.abs(dx - pageLeft[i] - p.w));
            if (d < bestD) { bestD = d; best = i; }
        }
        return best;
    }

    private int pageAtDocY(float dy) {
        int best = 0;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < pageTop.length; i++) {
            Page p = note.pages.get(i);
            if (dy >= pageTop[i] && dy <= pageTop[i] + p.h) return i;
            float d = Math.min(Math.abs(dy - pageTop[i]), Math.abs(dy - pageTop[i] - p.h));
            if (d < bestD) { bestD = d; best = i; }
        }
        return best;
    }

    public int currentPage() {
        if (note == null || getHeight() == 0) return 0;
        float cx = (getWidth() * 0.5f - tx) / scale, cy = (getHeight() * 0.4f - ty) / scale;
        return pageAt(cx, cy);
    }

    private int lastNotifiedPage = -1, lastNotifiedTotal = -1;

    private void notifyPage() {
        if (host == null || note == null) return;
        int c = currentPage(), t = note.pages.size();
        if (c != lastNotifiedPage || t != lastNotifiedTotal) {
            lastNotifiedPage = c; lastNotifiedTotal = t;
            host.onPageChanged(c, t);
        }
    }

    // ================================================================ trasformazioni

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        float margin = 20 * density;
        float newFit = (w - 2 * margin) / Page.WIDTH;
        if (horizontalLayout() && note.pages.size() > 0)
            newFit = Math.min(newFit, (h - 2 * margin) / note.pages.get(0).h);
        if (!laidOut) {
            fitScale = newFit;
            scale = fitScale;
            tx = margin;
            ty = margin + topInset + titleSpace();
            if (note != null && note.whiteboard) {
                // lavagna: parti dal centro
                Page p = note.pages.get(0);
                tx = w / 2f - p.w / 2f * scale;
                ty = h / 2f - p.h / 2f * scale;
            }
            laidOut = true;
            applyInitialView(w, h);
            if (note != null && note.whiteboard) handler.postDelayed(growCheck, 50);
        } else {
            float rel = scale / fitScale;
            fitScale = newFit;
            scale = fitScale * rel;
        }
        clamp();
    }

    // ---------------------------------------------------------------- vista all'apertura

    /** Vista salvata alla chiusura ({centroX, centroY, zoom relativo}), da applicare alla prima misura. */
    private float[] pendingView;

    /** Imposta la vista da ripristinare quando la nota si apre (prima che la tela sia misurata). */
    public void setInitialView(float[] v) { pendingView = v; }

    /** Vista attuale: centro dello schermo in coordinate documento e zoom rispetto al 100%. */
    public float[] viewState() {
        if (!laidOut || getWidth() == 0 || scale <= 0) return null;
        return new float[]{docX(getWidth() / 2f), docY(getHeight() / 2f), scale / fitScale};
    }

    private void applyInitialView(int w, int h) {
        float[] v = pendingView;
        pendingView = null;
        if (note == null || note.pages.isEmpty()) return;
        if (v != null && v.length >= 3 && !Float.isNaN(v[0] + v[1] + v[2])) {
            float minRel = note.whiteboard ? 0.08f : 0.35f;
            scale = fitScale * Math.max(minRel, Math.min(6f, v[2]));
            tx = w / 2f - v[0] * scale;
            ty = h / 2f - v[1] * scale;
            clamp();
        }
        // la lavagna è enorme: se lì non c'è niente di scritto, inquadra gli appunti
        if (note.whiteboard) {
            RectF content = contentBounds();
            RectF vis = new RectF(docX(0), docY(0), docX(w), docY(h));
            if (content != null && (v == null || !RectF.intersects(content, vis))) fitRect(content, w, h);
        }
    }

    /** Riquadro (coordinate documento) di tutto ciò che è scritto nella nota; null se è vuota. */
    private RectF contentBounds() {
        RectF all = null;
        for (int i = 0; i < note.pages.size(); i++) {
            for (Item it : note.pages.get(i).items) {
                RectF b = it.bounds();
                if (b == null) continue;
                b = new RectF(b);
                b.offset(pageLeft[i], pageTop[i]);
                if (all == null) all = b; else all.union(b);
            }
        }
        return all;
    }

    private void fitRect(RectF r, int w, int h) {
        float bw = Math.max(r.width(), 50), bh = Math.max(r.height(), 50);
        float s = Math.min(w * 0.85f / bw, h * 0.85f / bh);
        float minS = note.whiteboard ? fitScale * 0.08f : fitScale * 0.35f;
        scale = Math.max(minS, Math.min(fitScale, s));
        tx = w / 2f - r.centerX() * scale;
        ty = h / 2f - r.centerY() * scale;
        clamp();
    }

    /** Porta la vista su tutti gli appunti scritti (lavagna). */
    public void showAllContent() {
        if (note == null || getWidth() == 0) return;
        RectF content = contentBounds();
        if (content == null) { centerWhiteboard(); return; }
        fitRect(content, getWidth(), getHeight());
        transformChanged();
    }

    public float getScale() { return scale; }

    private boolean zoomLocked;

    /** Zoom rispetto alla pagina a tutta larghezza (100%). */
    public int zoomPercent() { return Math.round(scale / fitScale * 100f); }

    public PointF pageToScreen(int page, float x, float y) {
        return new PointF(tx + (pageLeft[page] + x) * scale, ty + (pageTop[page] + y) * scale);
    }

    public float pageLeft(int i) { return pageLeft[i]; }

    private float docX(float sx) { return (sx - tx) / scale; }

    private float docY(float sy) { return (sy - ty) / scale; }

    private void clamp() {
        if (getWidth() == 0 || note == null) return;
        float W = getWidth(), H = getHeight();
        float m = 20 * density;
        float cw = totalW * scale, ch = totalH * scale;
        if (note.whiteboard) {
            // lavagna: si può andare fino ai bordi, tenendo sempre un po' di tela visibile
            tx = Math.max(W * 0.5f - cw, Math.min(W * 0.5f, tx));
            ty = Math.max(H * 0.5f - ch, Math.min(H * 0.5f, ty));
            return;
        }
        if (horizontalLayout()) {
            if (ch + 2 * m <= H) ty = (H - ch) / 2f;
            else ty = Math.max(H - ch - m, Math.min(m, ty));
            float minTx = Math.min(m, W - cw - W * 0.35f);
            tx = Math.max(minTx, Math.min(m, tx));
            return;
        }
        if (cw + 2 * m <= W) tx = (W - cw) / 2f;
        else tx = Math.max(W - cw - m, Math.min(m, tx));
        float top = m + topInset + titleSpace();
        float minTy = Math.min(top, H - ch - H * 0.35f);
        ty = Math.max(minTy, Math.min(top, ty));
    }

    // ---------------------------------------------------------------- lavagna senza bordi
    private static final float WB_CHUNK = 3000f; // multiplo di molti passi di griglia (630 mm)
    private final Runnable growCheck = this::growWhiteboard;

    /** Allarga la lavagna in ogni direzione quando la vista si avvicina a un bordo. */
    private void growWhiteboard() {
        if (note == null || !note.whiteboard || note.pages.isEmpty() || getWidth() == 0) return;
        if (state != S_NONE || !scroller.isFinished() || !selection.isEmpty()) return;
        Page p = note.pages.get(0);
        float W = getWidth(), H = getHeight();
        float vl = -tx / scale, vt = -ty / scale, vr = (W - tx) / scale, vb = (H - ty) / scale;
        float mx = Math.min(20000, Math.max(2500, 2.5f * (vr - vl))), my = Math.min(20000, Math.max(2500, 2.5f * (vb - vt)));
        float dx = 0, dy = 0;
        if (vl < mx) dx = (float) Math.ceil((mx - vl) / WB_CHUNK) * WB_CHUNK;
        if (vt < my) dy = (float) Math.ceil((my - vt) / WB_CHUNK) * WB_CHUNK;
        boolean grew = false;
        if (dx > 0 || dy > 0) {
            Matrix m = new Matrix();
            m.setTranslate(dx, dy);
            java.util.Set<Item> all = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            all.addAll(p.items);
            history.collectItems(p, all);
            for (Item it : all) it.transform(m, 1f);
            zoomBox.offset(dx, dy);
            for (LaserStroke ls : laser) for (float[] pt : ls.pts) { pt[0] += dx; pt[1] += dy; }
            p.w += dx; p.h += dy;
            tx -= dx * scale; ty -= dy * scale;
            vr += dx; vb += dy;
            grew = true;
        }
        while (vr > p.w - mx) { p.w += WB_CHUNK; grew = true; }
        while (vb > p.h - my) { p.h += WB_CHUNK; grew = true; }
        if (grew) {
            p.touch();
            layoutPages();
            invalidate();
            if (host != null) { host.onContentChanged(); host.onTransformChanged(); }
        }
    }

    private void transformChanged() {
        frontHideNow();
        if (note != null && note.whiteboard) { handler.removeCallbacks(growCheck); handler.postDelayed(growCheck, 120); }
        clamp();
        invalidate();
        notifyPage();
        if (host != null) host.onTransformChanged();
    }

    public void scrollToPage(int i) {
        if (i < 0 || i >= pageTop.length) return;
        if (horizontalLayout()) tx = 20 * density - pageLeft[i] * scale;
        else ty = 20 * density + topInset + (i == 0 ? titleSpace() : 0) - pageTop[i] * scale;
        transformChanged();
    }

    /** Dopo aver trasformato la nota in lavagna: ricentra la vista. */
    public void centerWhiteboard() {
        layoutPages();
        scale = fitScale;
        if (note.whiteboard && !note.pages.isEmpty()) {
            Page p = note.pages.get(0);
            tx = getWidth() / 2f - p.w / 2f * scale;
            ty = getHeight() / 2f - p.h / 2f * scale;
        }
        touchAllPages();
        transformChanged();
    }

    public void zoomReset() {
        scale = fitScale;
        transformChanged();
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            tx = scroller.getCurrX();
            ty = scroller.getCurrY();
            transformChanged();
            postInvalidateOnAnimation();
        }
    }

    // ================================================================ disegno

    @Override protected void onDraw(Canvas canvas) {
        if (note == null) { canvas.drawColor(Ui.WORKSPACE); return; }
        if (note.whiteboard && !note.pages.isEmpty()) {
            Page p0 = note.pages.get(0);
            canvas.drawColor(inverted(p0) ? invertColor(p0.paper) : p0.paper);
        } else canvas.drawColor(Ui.WORKSPACE);
        int W = getWidth(), H = getHeight();
        boolean hw = canvas.isHardwareAccelerated();
        for (int i = 0; i < note.pages.size(); i++) {
            Page p = note.pages.get(i);
            float top = ty + pageTop[i] * scale, bottom = top + p.h * scale;
            float left = tx + pageLeft[i] * scale, right = left + p.w * scale;
            if (bottom < -50 || top > H + 50 || right < -50 || left > W + 50) continue;
            canvas.save();
            canvas.translate(left, top);
            canvas.scale(scale, scale);
            if (note.whiteboard) {
                // lavagna infinita: sfondo disegnato solo nella zona visibile, poi gli elementi
                RectF vis = new RectF(-left / scale, -top / scale, (W - left) / scale, (H - top) / scale);
                int wl = inverted(p) ? canvas.saveLayer(vis, invertPaint) : -1;
                drawWhiteboardBackground(canvas, p, vis);
                if (hw) canvas.drawRenderNode(nodeFor(p));
                else withImages(wl >= 0, () -> Renderer.drawItems(canvas, p, images, playbackOn() ? playback : null));
                if (live != null && inkPage == i) drawLive(canvas);
                if (zoomBoxOn && zoomPage == i) {
                    pZoom.setStrokeWidth(2 * density / scale);
                    canvas.drawRect(zoomBox, pZoom);
                }
                if (wl >= 0) canvas.restoreToCount(wl);
                canvas.restore();
                continue;
            }
            float sh = 2.5f / scale;
            canvas.drawRect(0, sh, p.w, p.h + sh, pShadow);
            int layer = -1;
            if (inverted(p)) {
                // livello solo sulla parte visibile della pagina: molto meno memoria quando si ingrandisce
                float vl = Math.max(0, -left / scale), vt = Math.max(0, -top / scale);
                float vr = Math.min(p.w, (W - left) / scale), vb = Math.min(p.h, (H - top) / scale);
                layer = canvas.saveLayer(vl, vt, vr, vb, invertPaint);
            }
            if (hw) {
                RenderNode node = nodeFor(p);
                canvas.drawRenderNode(node);
            } else {
                boolean inv = layer >= 0;
                withImages(inv, () -> Renderer.drawPage(canvas, p, pdfFor(p), images, playbackOn() ? playback : null));
            }
            if (live != null && inkPage == i) {
                canvas.save();
                canvas.clipRect(0, 0, p.w, p.h);
                drawLive(canvas);
                canvas.restore();
            }
            if (zoomBoxOn && zoomPage == i) {
                pZoom.setStrokeWidth(2 * density / scale);
                canvas.drawRect(zoomBox, pZoom);
            }
            if (layer >= 0) canvas.restoreToCount(layer);
            canvas.restore();
        }
        drawPageJoins(canvas);
        drawTitle(canvas);
        drawOverlay(canvas);
    }

    // ---------------------------------------------------------------- nome della nota in cima
    private final android.text.TextPaint pTitle = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    private boolean titleTap;

    /** Spazio sopra la prima pagina per il nome (solo note a pagine una sotto l'altra). */
    /** Nome della nota sopra la prima pagina (si può nascondere dalle impostazioni). */
    public boolean showTitle = true;

    private float titleSpace() {
        return !showTitle || note == null || note.whiteboard || horizontalLayout() || note.pages.isEmpty() ? 0 : 52 * density;
    }

    private RectF titleRect() {
        if (titleSpace() == 0) return null;
        float top = ty + pageTop[0] * scale;
        float l = tx + pageLeft[0] * scale, r = l + note.pages.get(0).w * scale;
        return new RectF(l, top - titleSpace(), r, top);
    }

    private void drawTitle(Canvas c) {
        RectF r = titleRect();
        if (r == null || r.bottom < 0 || r.top > getHeight()) return;
        String t = note.title == null || note.title.trim().isEmpty() ? "Senza titolo" : note.title.trim();
        pTitle.setTypeface(Ui.MEDIUM);
        pTitle.setTextSize(20 * getResources().getConfiguration().fontScale * density);
        pTitle.setColor(Ui.INK);
        float max = Math.max(40 * density, Math.min(r.width(), getWidth() - r.left - 16 * density));
        CharSequence shown = android.text.TextUtils.ellipsize(t, pTitle, max, android.text.TextUtils.TruncateAt.END);
        c.drawText(shown, 0, shown.length(), Math.max(16 * density, r.left), r.bottom - 16 * density, pTitle);
    }


    private final android.graphics.Paint pBoard = new android.graphics.Paint();

    private static boolean chunkable(Stroke s) {
        return s.tool == Stroke.PEN && (s.color >>> 24) == 0xFF
                && s.style != Stroke.NEON && s.style != Stroke.GLITTER && s.style != Stroke.GALAXY;
    }

    private static Stroke subStroke(Stroke s, int from, int to) {
        Stroke k = s.copyProps();
        for (int i = from; i <= to; i++) k.add(s.xs[i], s.ys[i], s.ps[i]);
        return k;
    }

    /** Tratto in corso: pezzi chiusi in cache + coda, poi il prolungamento fino alla punta della penna. */
    private void drawLive(Canvas c) {
        Stroke s = live;
        if (s == null || s.n == 0) return;
        // il tratto in corso è già sullo schermo grazie allo strato immediato: niente doppio lavoro
        if (frontWorks && frontOn && frontOf == s && front != null) return;
        synchronized (Renderer.class) {
            boolean was = Renderer.darkPaper;
            Renderer.darkPaper = inkPage >= 0 && inkPage < note.pages.size() && note.pages.get(inkPage).isDark();
            try { drawLiveIn(c, s); } finally { Renderer.darkPaper = was; }
        }
    }

    private void drawLiveIn(Canvas c, Stroke s) {
        if (liveChunksOf != s || shapeLocked || !chunkable(s)) { liveChunks.clear(); liveChunkEnd = 0; liveChunksOf = s; }
        if (shapeLocked || !chunkable(s)) {
            Renderer.drawStroke(c, s, 1f);
        } else {
            while (s.n - liveChunkEnd > LIVE_CHUNK + 4) {
                int from = Math.max(0, liveChunkEnd - 2), to = liveChunkEnd + LIVE_CHUNK;
                liveChunks.add(subStroke(s, from, to));
                liveChunkEnd = to;
            }
            for (Stroke k : liveChunks) Renderer.drawStroke(c, k, 1f);
            Renderer.drawStroke(c, liveChunkEnd == 0 ? s : subStroke(s, Math.max(0, liveChunkEnd - 2), s.n - 1), 1f);
        }
        // dall'ultimo punto alla punta vera e ai punti previsti: l'inchiostro sta sotto la penna
        if (s.tool != Stroke.PEN || shapeLocked || (!tailOn && predN == 0)) return;
        pTail.setStyle(Paint.Style.STROKE);
        pTail.setStrokeCap(Paint.Cap.ROUND);
        pTail.setStrokeJoin(Paint.Join.ROUND);
        pTail.setColor(Renderer.ink(s.color));
        pTail.setStrokeWidth(Math.max(0.5f, s.isUniform() ? s.width : s.widthAt(s.n - 1)));
        Path path = new Path();
        path.moveTo(s.xs[s.n - 1], s.ys[s.n - 1]);
        if (tailOn) path.lineTo(tailX, tailY);
        for (int i = 0; i < predN; i++) path.lineTo(predX[i], predY[i]);
        c.drawPath(path, pTail);
    }

    private void clearTail() { tailOn = false; predN = 0; }

    /** Aggiorna punta e previsione (coordinate della pagina del tratto). */
    private void updateTail(MotionEvent e, int idx) {
        clearTail();
        if (live == null || inkPage < 0 || rulerSnap != 0 || shapeLocked || live.tool != Stroke.PEN) return;
        if (frontOn && frontOf == live) return;
        float ox = pageLeft[inkPage], oy = pageTop[inkPage];
        tailX = docX(e.getX(idx)) - ox; tailY = docY(e.getY(idx)) - oy;
        tailOn = true;
        if (predictor == null || !drawIsStylus) return;
        try {
            predictor.record(e);
            if (!predictor.isPredictionAvailable(e.getDeviceId(), e.getSource())) return;
            MotionEvent pe = predictor.predict(SystemClock.uptimeNanos() + 8_000_000L);
            if (pe == null) return;
            int pi = pe.findPointerIndex(drawPointerId);
            if (pi < 0) pi = 0;
            float maxD = 28 * density, sx0 = e.getX(idx), sy0 = e.getY(idx);
            for (int h = 0; h <= pe.getHistorySize() && predN < predX.length; h++) {
                float sx = h < pe.getHistorySize() ? pe.getHistoricalX(pi, h) : pe.getX(pi);
                float sy = h < pe.getHistorySize() ? pe.getHistoricalY(pi, h) : pe.getY(pi);
                if (Math.hypot(sx - sx0, sy - sy0) > maxD) break;
                predX[predN] = docX(sx) - ox; predY[predN] = docY(sy) - oy;
                predN++;
            }
            pe.recycle();
        } catch (RuntimeException ignored) { }
    }

    private void drawWhiteboardBackground(Canvas c, Page p, RectF vis) {
        RectF r = new RectF(vis);
        if (!r.intersect(0, 0, p.w, p.h)) return;
        pBoard.setColor(p.paper);
        c.drawRect(r, pBoard);
        Templates.drawRegion(c, p.template, p.paper, r);
    }

    private boolean playbackOn() { return playback != null && playbackMode; }

    private RenderNode nodeFor(Page p) {
        PageCache c = caches.get(p);
        if (c == null) {
            c = new PageCache();
            c.node = new RenderNode("page");
            caches.put(p, c);
        }
        Bitmap pdfBmp = pdfFor(p);
        boolean pbOn = playbackOn();
        int faded = pbOn ? countFaded(p) : -1;
        // hasDisplayList: Android libera il contenuto delle RenderNode che escono dallo schermo,
        // e senza ridisegnarle le pagine tornavano vuote (nere in modalità scura) finché non ci si scriveva
        if (c.version != p.version || c.pdfUsed != pdfBmp || c.playbackOn != pbOn || c.faded != faded || c.inverted != inverted(p) || !c.node.hasDisplayList()) {
            c.node.setPosition(0, 0, (int) Math.ceil(p.w), (int) Math.ceil(p.h));
            RecordingCanvas rc = c.node.beginRecording();
            final Bitmap pdfB = pdfBmp;
            withImages(inverted(p), () -> {
                if (note.whiteboard) Renderer.drawItems(rc, p, images, pbOn ? playback : null);
                else Renderer.drawPage(rc, p, pdfB, images, pbOn ? playback : null);
            });
            c.node.endRecording();
            c.inverted = inverted(p);
            c.version = p.version;
            c.pdfUsed = pdfBmp;
            c.playbackOn = pbOn;
            c.faded = faded;
        }
        return c.node;
    }

    private int countFaded(Page p) {
        int k = 0;
        for (Item it : p.items) if (it instanceof Stroke && playback.faded((Stroke) it)) k++;
        return k;
    }

    /** Disegna una pagina (per la finestra di zoom). */
    public void drawPageContent(Canvas canvas, int i) {
        Page p = note.pages.get(i);
        if (note.whiteboard) {
            Rect cb = canvas.getClipBounds();
            drawWhiteboardBackground(canvas, p, new RectF(cb));
            if (canvas.isHardwareAccelerated()) canvas.drawRenderNode(nodeFor(p));
            else withImages(inverted(p), () -> Renderer.drawItems(canvas, p, images, null));
            if (live != null && inkPage == i) drawLive(canvas);
            return;
        }
        if (canvas.isHardwareAccelerated()) canvas.drawRenderNode(nodeFor(p));
        else withImages(inverted(p), () -> Renderer.drawPage(canvas, p, pdfFor(p), images, null));
        if (live != null && inkPage == i) drawLive(canvas);
    }

    private Bitmap pdfFor(Page p) {
        if (p.pdfIndex < 0 || pdf == null) return null;
        int needW = (int) Math.min(2600, Math.max(600, p.w * scale * 1.1f));
        int bucket = needW <= 900 ? 900 : needW <= 1500 ? 1500 : needW <= 2100 ? 2100 : 2600;
        Bitmap have = pdfCache.get(p.pdfIndex);
        if ((have == null || have.getWidth() < bucket) && pdf != null) {
            final int idx = p.pdfIndex;
            final String key = "pdf:" + idx + ":" + bucket;
            if (pending.add(key)) {
                final PdfRenderer r = pdf;
                worker.execute(() -> {
                    Bitmap b = null;
                    try { b = PdfTools.renderPdfPage(r, idx, bucket); } catch (Throwable t) { t.printStackTrace(); }
                    final Bitmap fb = b;
                    post(() -> {
                        pending.remove(key);
                        if (fb != null) {
                            Bitmap old = pdfCache.get(idx);
                            if (old == null || old.getWidth() < fb.getWidth()) pdfCache.put(idx, fb);
                            invalidate();
                        }
                    });
                });
            }
        }
        return have;
    }

    public void touchAllPages() {
        if (note == null) return;
        for (Page p : note.pages) p.touch();
        invalidate();
    }

    private void drawOverlay(Canvas canvas) {
        // lazo in corso
        if (state == S_DRAW && inkTool == TOOL_LASSO && !lassoPts.isEmpty() && inkPage >= 0) {
            Path path = new Path();
            if (lassoRect) {
                PointF a = pageToScreen(inkPage, lassoX0, lassoY0);
                PointF b = pageToScreen(inkPage, lassoPts.get(lassoPts.size() - 1).x, lassoPts.get(lassoPts.size() - 1).y);
                path.addRect(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.max(a.x, b.x), Math.max(a.y, b.y), Path.Direction.CW);
            } else {
                for (int i = 0; i < lassoPts.size(); i++) {
                    PointF s = pageToScreen(inkPage, lassoPts.get(i).x, lassoPts.get(i).y);
                    if (i == 0) path.moveTo(s.x, s.y); else path.lineTo(s.x, s.y);
                }
            }
            canvas.drawPath(path, pLasso);
        }
        // selezione
        if (!selection.isEmpty()) {
            RectF r = selectionScreenRect();
            canvas.drawRect(r, pSelFill);
            canvas.drawRect(r, pSel);
            float hr = 7 * density;
            canvas.drawCircle(r.right, r.bottom, hr, pHandle);
            if (canRotate()) {
                canvas.drawLine(r.centerX(), r.top, r.centerX(), r.top - 22 * density, pSel);
                canvas.drawCircle(r.centerX(), r.top - 22 * density, hr, pHandle);
            }
        }
        // laser: ogni tratto svanisce per conto suo
        if (!laser.isEmpty()) {
            long now = SystemClock.uptimeMillis();
            int base = laserColor & 0x00FFFFFF;
            for (int k = laser.size() - 1; k >= 0; k--) {
                LaserStroke ls = laser.get(k);
                boolean active = state == S_DRAW && inkTool == TOOL_LASER && k == laser.size() - 1;
                float fade = active ? 1f : Math.max(0f, 1f - Math.max(0, now - ls.last - 500) / 450f);
                if (fade <= 0 || ls.pts.isEmpty()) { laser.remove(k); continue; }
                Path path = new Path();
                for (int i = 0; i < ls.pts.size(); i++) {
                    float[] l = ls.pts.get(i);
                    float sx = tx + l[0] * scale, sy = ty + l[1] * scale;
                    if (i == 0) path.moveTo(sx, sy); else path.lineTo(sx, sy);
                }
                int a = (int) (fade * 255);
                pLaser.setColor(base | ((a * 40 / 255) << 24));
                pLaser.setStrokeWidth(16 * density);
                canvas.drawPath(path, pLaser);
                pLaser.setColor(base | ((a * 90 / 255) << 24));
                pLaser.setStrokeWidth(9 * density);
                canvas.drawPath(path, pLaser);
                pLaser.setColor(base | (a << 24));
                pLaser.setStrokeWidth(5 * density);
                canvas.drawPath(path, pLaser);
                pLaserCore.setColor(0x00FFF6F2 | ((a * 230 / 255) << 24));
                pLaserCore.setStrokeWidth(2 * density);
                canvas.drawPath(path, pLaserCore);
                if (active) {
                    float[] last = ls.pts.get(ls.pts.size() - 1);
                    pLaserCore.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(tx + last[0] * scale, ty + last[1] * scale, 3.5f * density, pLaserCore);
                    pLaserCore.setStyle(Paint.Style.STROKE);
                }
            }
            if (!laser.isEmpty()) postInvalidateOnAnimation();
        }
        drawRuler(canvas);
    }

    // ================================================================ input touch

    private boolean fingerCanDraw() {
        if (fingerMode == FINGER_DRAW) return true;
        if (fingerMode == FINGER_NAVIGATE) return false;
        return !stylusSeen;
    }

    private static boolean isStylus(MotionEvent e, int idx) {
        int t = e.getToolType(idx);
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER;
    }

    // -------- tasto della penna premuto e rilasciato senza scrivere (clic in aria)

    private static final int STYLUS_BUTTONS = MotionEvent.BUTTON_STYLUS_PRIMARY | MotionEvent.BUTTON_STYLUS_SECONDARY
            | MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_TERTIARY;
    private boolean btnDown, btnUsed, lastToolStylus;
    private long btnDownAt;
    public float lastPenX = -1, lastPenY = -1;

    private void stylusButtons(MotionEvent e, boolean touching) {
        if (!isStylus(e, 0)) return;
        int bs = e.getButtonState() & STYLUS_BUTTONS;
        long t = e.getEventTime();
        if (bs != 0 && !btnDown) { btnDown = true; btnDownAt = t; btnUsed = touching; }
        else if (bs != 0 && touching) btnUsed = true;
        else if (bs == 0 && btnDown) {
            btnDown = false;
            if (!btnUsed && t - btnDownAt < 1500 && host != null) host.onStylusButtonClick(e.getX(), e.getY());
        }
    }

    @Override public boolean onGenericMotionEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if ((a == MotionEvent.ACTION_BUTTON_PRESS || a == MotionEvent.ACTION_BUTTON_RELEASE) && isStylus(e, 0)) {
            lastPenX = e.getX(); lastPenY = e.getY();
            stylusButtons(e, false);
            return true;
        }
        return super.onGenericMotionEvent(e);
    }

    // penne che, col tasto premuto, passano per un attimo a «gommino» mentre sono in aria
    private boolean hoverEraser;
    private long hoverEraserAt;

    @Override public boolean onHoverEvent(MotionEvent e) {
        if (isStylus(e, 0)) {
            lastPenX = e.getX(); lastPenY = e.getY();
            stylusButtons(e, false);
            int ha = e.getActionMasked();
            boolean er = e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER;
            if (ha == MotionEvent.ACTION_HOVER_EXIT || ha == MotionEvent.ACTION_HOVER_ENTER) hoverEraser = false;
            else if (er && !hoverEraser && lastToolStylus) { hoverEraser = true; hoverEraserAt = e.getEventTime(); }
            else if (!er && hoverEraser) {
                hoverEraser = false;
                if (e.getEventTime() - hoverEraserAt < 1500 && host != null) host.onStylusButtonClick(e.getX(), e.getY());
            }
            if (ha == MotionEvent.ACTION_HOVER_ENTER) lastToolStylus = !er;
            else if (!er) lastToolStylus = true;
            // la penna vicina serve solo al palm rejection: niente cursore e niente ridisegni,
            // così il sistema non lavora mentre la punta si avvicina per scrivere
            stylusSeen = true;
            lastStylusTime = e.getEventTime();
            return true;
        }
        return super.onHoverEvent(e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (note == null) return false;
        int action = e.getActionMasked();
        // tasto premuto mentre la punta tocca: serve per scrivere (gomma/evidenziatore/lazo), non è un clic
        if (isStylus(e, 0) && (e.getButtonState() & STYLUS_BUTTONS) != 0) {
            if (!btnDown) { btnDown = true; btnDownAt = e.getEventTime(); }
            btnUsed = true;
        }
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                scroller.forceFinished(true);
                hovering = false;
                boolean stylus = isStylus(e, 0);
                if (stylus) {
                    stylusSeen = true;
                    requestUnbufferedDispatch(e);
                    startPrediction(e);
                }
                downTx = tx; downTy = ty; downScale = scale;
                drawIsStylus = stylus;
                if (!stylus && isPalm(e)) { state = S_IGNORE; return true; }
                if (!stylus && onRuler(e.getX(), e.getY())) {
                    state = S_RULER;
                    rulerRotating = false;
                    rStartX = rulerX - e.getX(); rStartY = rulerY - e.getY();
                    return true;
                }
                downX = e.getX(); downY = e.getY(); downTime = e.getEventTime();
                maxPointers = 1;
                multiMoved = false;
                drawPointerId = e.getPointerId(0);
                drawIsStylus = stylus;
                RectF tr = titleRect();
                titleTap = tr != null && tr.contains(e.getX(), e.getY());
                if (titleTap) { state = S_TAP; return true; }
                if (stylus || fingerCanDraw()) {
                    if (playbackMode) { state = S_TAP; return true; }
                    startPointerInput(e, stylus);
                } else {
                    startNav(e);
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                int pIdx = e.getActionIndex();
                boolean penBusy = drawIsStylus && (state == S_DRAW || state == S_SEL || state == S_TAP);
                if (isStylus(e, pIdx) && !penBusy && state != S_RULER) {
                    // la penna arriva mentre un dito o il palmo è già giù (anche dopo un tratto finito
                    // col palmo sempre appoggiato): la penna ha la precedenza e scrive subito
                    if (state == S_DRAW) cancelInk();
                    if (state == S_SEL) cancelSelectionDrag();
                    if (state == S_NAV && maxPointers == 1) {
                        scroller.forceFinished(true);
                        tx = downTx; ty = downTy; scale = downScale;
                        transformChanged();
                    }
                    stylusSeen = true;
                    requestUnbufferedDispatch(e);
                    startPrediction(e);
                    downX = e.getX(pIdx); downY = e.getY(pIdx); downTime = e.getEventTime();
                    drawPointerId = e.getPointerId(pIdx);
                    drawIsStylus = true;
                    if (playbackMode) { state = S_TAP; return true; }
                    startPointerInput(e, pIdx, true);
                    return true;
                }
                if (state == S_IGNORE) return true;
                if (state == S_RULER && e.getPointerCount() == 2 && !isStylus(e, e.getActionIndex())) {
                    rulerRotating = true;
                    rStartAngle = rulerAngle;
                    rFingerAngle = (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
                    rMidX = (e.getX(0) + e.getX(1)) / 2f; rMidY = (e.getY(0) + e.getY(1)) / 2f;
                    rStartX = rulerX; rStartY = rulerY;
                    return true;
                }
                if (state == S_RULER) return true;
                int idx = e.getActionIndex();
                maxPointers = Math.max(maxPointers, e.getPointerCount());
                if ((state == S_DRAW || state == S_SEL || state == S_TAP) && drawIsStylus) return true; // palmo
                if (isStylus(e, idx)) return true;
                if (state == S_DRAW || state == S_SEL || state == S_TAP) {
                    // il secondo dito trasforma il disegno col dito in navigazione
                    cancelInk();
                    cancelSelectionDrag();
                }
                if (e.getPointerCount() == 2) multiDownTime = e.getEventTime();
                startNav(e);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (state == S_RULER) {
                    if (rulerRotating && e.getPointerCount() >= 2) {
                        float fa = (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
                        float ang = rStartAngle + (fa - rFingerAngle);
                        float snapped = Math.round(ang / 45f) * 45f;
                        if (Math.abs(snapped - ang) < 3) ang = snapped;
                        rulerAngle = ang;
                        float mx = (e.getX(0) + e.getX(1)) / 2f, my = (e.getY(0) + e.getY(1)) / 2f;
                        rulerX = rStartX + (mx - rMidX); rulerY = rStartY + (my - rMidY);
                    } else if (!rulerRotating) {
                        rulerX = e.getX() + rStartX; rulerY = e.getY() + rStartY;
                    }
                    invalidate();
                    return true;
                }
                if (drawIsStylus && (state == S_DRAW || state == S_SEL)) lastStylusTime = e.getEventTime();
                if (state == S_DRAW || state == S_SEL) {
                    int idx = e.findPointerIndex(drawPointerId);
                    if (idx < 0) return true;
                    if (state == S_SEL) { moveSelection(e.getX(idx), e.getY(idx)); return true; }
                    float upx = unitsPerPx;
                    for (int h = 0; h < e.getHistorySize(); h++) {
                        inputMoveScreen(e.getHistoricalX(idx, h), e.getHistoricalY(idx, h), pressure(e.getHistoricalPressure(idx, h)));
                    }
                    inputMoveScreen(e.getX(idx), e.getY(idx), pressure(e.getPressure(idx)));
                    unitsPerPx = upx;
                    frontPush();
                    updateTail(e, idx);
                    if (!frontLive()) invalidate();
                } else if (state == S_NAV) {
                    moveNav(e);
                } else if (state == S_TAP) {
                    if (Math.hypot(e.getX() - downX, e.getY() - downY) > 12 * density && !drawIsStylus) startNav(e);
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                if ((state == S_DRAW || state == S_SEL || state == S_TAP) && e.getPointerId(e.getActionIndex()) == drawPointerId) {
                    // la penna si alza mentre il palmo resta appoggiato: il tratto finisce qui
                    lastStylusTime = e.getEventTime();
                    clearTail();
                    if (state == S_DRAW) { finishPointerInput(e); frontScheduleHide(); }
                    else if (state == S_SEL) endSelectionDrag();
                    else onTap(e.getX(e.getActionIndex()), e.getY(e.getActionIndex()));
                    state = S_IGNORE;
                    invalidate();
                    return true;
                }
                if (state == S_NAV) {
                    // ricalcola il riferimento con i puntatori rimasti
                    int up = e.getActionIndex();
                    restartNav(e, up);
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (note != null && note.whiteboard) { handler.removeCallbacks(growCheck); handler.postDelayed(growCheck, 150); }
                if (state == S_RULER) { state = S_NONE; return true; }
                if (drawIsStylus) lastStylusTime = e.getEventTime();
                boolean canceled = (e.getFlags() & MotionEvent.FLAG_CANCELED) != 0;
                clearTail();
                if (state == S_DRAW) {
                    if (canceled) cancelInk(); else finishPointerInput(e);
                    frontScheduleHide();
                } else if (state == S_SEL) {
                    endSelectionDrag();
                } else if (state == S_TAP) {
                    onTap(e.getX(), e.getY());
                } else if (state == S_NAV) {
                    endNav(e);
                }
                state = S_NONE;
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                clearTail();
                frontHideNow();
                if (state == S_DRAW) cancelInk();
                if (state == S_SEL) endSelectionDrag();
                state = S_NONE;
                invalidate();
                return true;
            }
        }
        return true;
    }

    /**
     * Palm rejection: con la penna in uso, un dito che appoggia mentre la penna è sospesa sullo schermo,
     * subito dopo averla alzata, oppure con una superficie di contatto grande (il palmo) viene ignorato.
     */
    private boolean isPalm(MotionEvent e) {
        if (!palmRejection) return false;
        float major = e.getTouchMajor(0);
        if (major > 0 && major > 34 * density) return true;
        if (!stylusSeen || fingerMode == FINGER_DRAW) return false;
        // niente più attese: il dito scorre subito anche con la penna vicina; se poi la penna tocca
        // mentre il palmo sta scorrendo, la vista torna dov'era (vedi ACTION_POINTER_DOWN)
        return e.getEventTime() - lastStylusTime < 80;
    }

    private float pressure(float raw) {
        if (!pressureOn || !drawIsStylus) return 0.5f;
        float p = Math.max(0.02f, Math.min(1f, raw));
        if (pressureCurve == 0) p = (float) Math.pow(p, 0.6);
        else if (pressureCurve == 2) p = (float) Math.pow(p, 1.6);
        smoothP = smoothP * 0.55f + p * 0.45f;
        return smoothP;
    }

    // -------- input dal dispositivo puntatore (schermo -> pagina)

    private void startPrediction(MotionEvent e) {
        if (android.os.Build.VERSION.SDK_INT < 34) return;
        try {
            if (predictor == null) predictor = new android.view.MotionPredictor(getContext());
            predictor.record(e);
        } catch (RuntimeException ignored) { }
    }

    private void startPointerInput(MotionEvent e, boolean stylus) { startPointerInput(e, 0, stylus); }

    private void startPointerInput(MotionEvent e, int pi, boolean stylus) {
        float x = e.getX(pi), y = e.getY(pi);
        boolean backEnd = e.getToolType(pi) == MotionEvent.TOOL_TYPE_ERASER;
        boolean button = (e.getButtonState() & (MotionEvent.BUTTON_STYLUS_PRIMARY | MotionEvent.BUTTON_SECONDARY)) != 0;
        int buttonTool = -1;
        if (backEnd) buttonTool = TOOL_ERASER;
        else if (button) {
            switch (stylusButtonAction) {
                case 0: buttonTool = TOOL_ERASER; break;
                case 1: buttonTool = TOOL_HIGHLIGHTER; break;
                case 2: buttonTool = TOOL_LASSO; break;
            }
        }
        // selezione: maniglie / trascinamento
        if (!selection.isEmpty()) {
            int mode = selectionHit(x, y);
            if (mode >= 0) { startSelectionDrag(mode, x, y); state = S_SEL; return; }
            clearSelection();
        }
        int t = buttonTool >= 0 ? buttonTool : tool;
        inkFromToolbar = buttonTool < 0;
        rulerSnap = 0;
        if (rulerOn && (t == TOOL_PEN || t == TOOL_HIGHLIGHTER)) {
            float nd = rulerNormal(x, y), half = rulerHalf();
            if (Math.abs(Math.abs(nd) - half) < 30 * density) {
                rulerSnap = nd < 0 ? -1 : 1;
                float[] sp = snapToRuler(x, y);
                x = sp[0]; y = sp[1];
            }
        }
        if (t == TOOL_TEXT) { state = S_TAP; return; }
        float dy = docY(y), dx = docX(x);
        smoothP = stylus ? Math.max(0.05f, e.getPressure(pi)) : 0.5f;
        int pg = pageAt(dx, dy);
        inkBegin(pg, dx - pageLeft[pg], dy - pageTop[pg], pressure(e.getPressure(pi)), t, 1f / scale);
        state = S_DRAW;
        frontPush();
        invalidate();
    }

    private void inputMoveScreen(float sx, float sy, float p) {
        if (rulerSnap != 0) {
            float[] sp = snapToRuler(sx, sy);
            sx = sp[0]; sy = sp[1];
            handler.removeCallbacks(holdRunnable);
        }
        if (inkPage >= 0 && note != null && !note.whiteboard && !horizontalLayout() && rulerSnap == 0 && !shapeLocked
                && (inkTool == TOOL_PEN || inkTool == TOOL_HIGHLIGHTER || inkTool == TOOL_ERASER)) {
            float dy = docY(sy);
            int np = pageAtDocY(dy);
            if (np != inkPage && dy >= pageTop[np] && dy <= pageTop[np] + note.pages.get(np).h) {
                crossPage(np, docX(sx), dy, p);
                return;
            }
        }
        inkMove(docX(sx) - pageLeft[inkPage], docY(sy) - pageTop[inkPage], p);
    }

    /** Il tratto supera il bordo: si chiude sul bordo di questa pagina e continua sulla successiva. */
    private boolean crossing;

    private void crossPage(int np, float dx, float dy, float p) {
        int op = inkPage, t = inkTool;
        float upx = unitsPerPx;
        boolean down = np > op;
        Page o = note.pages.get(op);
        if (live != null && live.n > 0) {
            // punto sul bordo, sulla retta tra l'ultimo punto e quello nuovo
            float lx = live.xs[live.n - 1], ly = live.ys[live.n - 1];
            float ny = dy - pageTop[op], nxo = dx - pageLeft[op];
            float edge = down ? o.h : 0;
            float k = Math.abs(ny - ly) < 1e-3f ? 1f : Math.max(0f, Math.min(1f, (edge - ly) / (ny - ly)));
            live.add(lx + (nxo - lx) * k, edge, p);
        }
        crossing = true;
        try { inkEnd(); } finally { crossing = false; }
        Page n = note.pages.get(np);
        inkBegin(np, dx - pageLeft[np], down ? 0 : n.h, p, t, upx);
        inkMove(dx - pageLeft[np], dy - pageTop[np], p);
    }

    private void finishPointerInput(MotionEvent e) {
        int pi = Math.max(0, e.findPointerIndex(drawPointerId));
        float ux = e.getX(pi), uy = e.getY(pi);
        boolean tap = e.getEventTime() - downTime < 250 && Math.hypot(ux - downX, uy - downY) < 8 * density;
        if (tap && inkTool == TOOL_LASSO) {
            cancelInk();
            selectAt(ux, uy);
            return;
        }
        inkEnd();
    }

    private void onTap(float x, float y) {
        if (titleTap) {
            titleTap = false;
            if (!playbackMode && host != null) host.onTitleTap();
            return;
        }
        float dy = docY(y);
        int pi = pageAt(docX(x), dy);
        float px = docX(x) - pageLeft[pi], py = dy - pageTop[pi];
        if (playbackMode) {
            Stroke s = strokeAt(pi, px, py, 14 * density / scale);
            if (s != null && s.recId >= 0 && host != null) host.onSeek(s.recId, s.timeMs);
            return;
        }
        if (tool == TOOL_TEXT) {
            Page p = note.pages.get(pi);
            for (int i = p.items.size() - 1; i >= 0; i--) {
                Item it = p.items.get(i);
                if (it instanceof TextItem && it.bounds().contains(px, py)) {
                    if (toggleCheckbox(p, (TextItem) it, px, py)) return;
                    if (host != null) host.onEditText(pi, (TextItem) it, false);
                    return;
                }
            }
            TextItem t = newTextItem();
            Templates.Zone z = textFree ? null : zoneOf(p, px, py);
            if (z != null) {
                placeInZone(t, z, py);
            } else {
                t.x = Math.max(10, Math.min(px, p.w - 120));
                t.y = Math.max(5, py - t.size * 0.7f);
                t.w = Math.max(150, Math.min(560, p.w - t.x - 20));
                float[] lg = textGrid(p);
                if (lg != null) t.snapToLines(lg[0], lg[1]);
            }
            ensureNextPage(pi);
            if (host != null) host.onEditText(pi, t, true);
        }
    }

    // ---------------- zone di testo dei modelli

    /** Testo libero: il tocco col testo ignora le zone del modello. */
    public boolean textFree = false;

    private TextItem newTextItem() {
        TextItem t = new TextItem();
        t.size = textSizeUnits;
        t.style = textStyle;
        t.color = penColor;
        return t;
    }

    /** Zone di testo della pagina (vuota per PDF e lavagna). */
    public java.util.List<Templates.Zone> zones(Page p) {
        if (note == null || note.whiteboard || p.pdfIndex >= 0) return new ArrayList<>();
        return Templates.zones(p.template, p.w, p.h);
    }

    private Templates.Zone zoneOf(Page p, float x, float y) {
        for (Templates.Zone z : zones(p)) if (z.r.contains(x, y)) return z;
        return null;
    }

    /** Mette la casella nella zona: larga quanto la zona e appoggiata alla riga più vicina a y. */
    private void placeInZone(TextItem t, Templates.Zone z, float y) {
        float pad = 2 * Page.MM;
        t.x = z.r.left + pad;
        t.w = Math.max(60, z.r.width() - 2 * pad);
        if (z.step > 0) {
            t.lineStep = z.step * TextItem.linesFor(t.size, z.step);
            int kMax = Math.max(1, (int) Math.floor((z.r.bottom - z.lineTop) / z.step + 1e-3f));
            int k = Math.round((y + t.size * 0.3f - z.lineTop) / z.step);
            k = Math.max(1, Math.min(kMax, k));
            float lineY = z.lineTop + k * z.step;
            t.y = lineY - z.step * 0.12f - t.firstBaseline();
        } else {
            t.y = Math.max(z.r.top + pad, Math.min(y - t.size * 0.7f, z.r.bottom - t.size * 1.3f));
        }
    }

    /** Scrive nella zona indicata della pagina corrente, sotto al testo che c'è già. */
    public void insertTextInZone(Templates.Zone z) {
        if (note == null || note.pages.isEmpty()) return;
        int pi = Math.min(currentPage(), note.pages.size() - 1);
        Page p = note.pages.get(pi);
        float y = z.r.top;
        for (Item it : p.items) {
            RectF b = it.bounds();
            if (RectF.intersects(b, z.r) && b.bottom > y && b.bottom < z.r.bottom) y = b.bottom;
        }
        TextItem t = newTextItem();
        placeInZone(t, z, y + (z.step > 0 ? z.step * 0.6f : 2 * Page.MM) + t.size * 0.7f);
        if (y == z.r.top && z.step > 0) placeInZone(t, z, z.lineTop + z.step);
        ensureNextPage(pi);
        if (host != null) host.onEditText(pi, t, true);
    }

    private Stroke strokeAt(int pi, float x, float y, float tol) {
        Page p = note.pages.get(pi);
        for (int i = p.items.size() - 1; i >= 0; i--) {
            Item it = p.items.get(i);
            if (!(it instanceof Stroke)) continue;
            Stroke s = (Stroke) it;
            RectF b = s.bounds();
            if (x < b.left - tol || x > b.right + tol || y < b.top - tol || y > b.bottom + tol) continue;
            for (int k = 0; k < s.n; k++)
                if (Math.hypot(s.xs[k] - x, s.ys[k] - y) < tol + s.width / 2) return s;
        }
        return null;
    }

    // ================================================================ input astratto (anche dalla finestra zoom)

    public void inkBegin(int page, float x, float y, float p, int t, float unitsPerPixel) {
        inkPage = page;
        inkTool = t;
        unitsPerPx = unitsPerPixel;
        shapeLocked = false;
        Page pg = note.pages.get(page);
        if (t != TOOL_LASSO) ensureNextPage(page);
        switch (t) {
            case TOOL_PEN:
            case TOOL_HIGHLIGHTER: {
                live = new Stroke();
                live.tool = t == TOOL_PEN ? Stroke.PEN : Stroke.HIGHLIGHTER;
                live.color = t == TOOL_PEN ? penColor : hlColor;
                live.width = t == TOOL_PEN ? penWidth : hlWidth;
                live.style = t == TOOL_PEN ? penStyle : Stroke.MARKER;
                if (host != null && host.recordingId() >= 0) {
                    live.recId = host.recordingId();
                    live.timeMs = host.recordingTimeMs();
                }
                live.add(x, y, p);
                lastPX = x; lastPY = y;
                smX = x; smY = y;
                holdAnchorX = x; holdAnchorY = y;
                handler.removeCallbacks(holdRunnable);
                handler.postDelayed(holdRunnable, shapeHoldMs);
                break;
            }
            case TOOL_ERASER: {
                eraseSnapshot = new ArrayList<>(pg.items);
                erasedSomething = false;
                lastEraseX = x; lastEraseY = y;
                eraseAt(pg, x, y);
                break;
            }
            case TOOL_LASSO: {
                lassoPts.clear();
                lassoX0 = x; lassoY0 = y;
                lassoPts.add(new PointF(x, y));
                break;
            }
            case TOOL_LASER: {
                laser.add(new LaserStroke());
                addLaser(page, x, y);
                break;
            }
        }
        invalidate();
    }

    public void inkMove(float x, float y, float p) {
        if (inkPage < 0) return;
        Page pg = note.pages.get(inkPage);
        switch (inkTool) {
            case TOOL_PEN:
            case TOOL_HIGHLIGHTER: {
                if (live == null) return;
                if (shapeLocked) { adjustShape(x, y); return; }
                float d = (float) Math.hypot(x - lastPX, y - lastPY);
                if (d < 0.7f * unitsPerPx) return;
                if (inkTool == TOOL_PEN && smoothing > 0) {
                    float a = 1f - Math.min(0.85f, smoothing / 100f * 0.85f);
                    smX += (x - smX) * a;
                    smY += (y - smY) * a;
                    x = smX; y = smY;
                    if (Math.hypot(x - lastPX, y - lastPY) < 0.5f * unitsPerPx) return;
                }
                if (inkTool == TOOL_HIGHLIGHTER && hlStraight) {
                    float[] l = {live.xs[0], live.ys[0], x, y};
                    float p0 = live.ps[0];
                    live.clearPoints();
                    live.add(l[0], l[1], p0);
                    live.add(l[2], l[3], p0);
                } else {
                    live.add(x, y, p);
                }
                lastPX = x; lastPY = y;
                if (Math.hypot(x - holdAnchorX, y - holdAnchorY) > 5 * unitsPerPx * density) {
                    holdAnchorX = x; holdAnchorY = y;
                    handler.removeCallbacks(holdRunnable);
                    handler.postDelayed(holdRunnable, shapeHoldMs);
                }
                break;
            }
            case TOOL_ERASER: {
                float r = eraserSizeDp * density * unitsPerPx;
                float d = (float) Math.hypot(x - lastEraseX, y - lastEraseY);
                int steps = Math.max(1, (int) Math.ceil(d / (r * 0.5f)));
                for (int k = 1; k <= steps; k++) {
                    float t = k / (float) steps;
                    eraseAt(pg, lastEraseX + (x - lastEraseX) * t, lastEraseY + (y - lastEraseY) * t);
                }
                lastEraseX = x; lastEraseY = y;
                break;
            }
            case TOOL_LASSO:
                lassoPts.add(new PointF(x, y));
                break;
            case TOOL_LASER:
                addLaser(inkPage, x, y);
                break;
        }
        if (!frontLive()) invalidate();
    }

    /**
     * Il tratto in corso è disegnato direttamente sullo schermo dallo strato immediato: ridisegnare la tela a ogni
     * movimento non aggiunge nulla (drawLive esce subito) e ruba tempo alla GPU. Alla fine del tratto si ridisegna.
     */
    private boolean frontLive() {
        return live != null && front != null && frontWorks && frontOn && frontOf == live
                && (inkTool == TOOL_PEN || (inkTool == TOOL_HIGHLIGHTER && !hlStraight));
    }

    public void inkEnd() {
        handler.removeCallbacks(holdRunnable);
        if (inkPage < 0) return;
        Page pg = note.pages.get(inkPage);
        switch (inkTool) {
            case TOOL_PEN:
            case TOOL_HIGHLIGHTER: {
                if (live == null) break;
                Stroke s = live;
                live = null;
                if (!shapeLocked && !crossing && inkTool == TOOL_PEN && shapeAuto && s.n > 4) {
                    float[] shape = ShapeRecognizer.recognize(s);
                    if (shape != null) ShapeRecognizer.apply(s, shape);
                }
                if (!s.uniform) s.densify(Math.max(1.5f, s.width * 0.6f));
                ArrayList<Item> before = new ArrayList<>(pg.items);
                pg.items.add(s);
                pg.touch();
                history.push(new History.PageItems(pg, before, pg.items));
                autoAppendPage(inkPage);
                changed();
                break;
            }
            case TOOL_ERASER: {
                if (erasedSomething) {
                    history.push(new History.PageItems(pg, eraseSnapshot, pg.items));
                    changed();
                }
                eraseSnapshot = null;
                if (!crossing && eraserReturns && inkFromToolbar && tool == TOOL_ERASER && host != null) host.onEraserDone();
                break;
            }
            case TOOL_LASSO:
                finishLasso(inkPage);
                break;
            case TOOL_LASER:
                laserLast = SystemClock.uptimeMillis();
                break;
        }
        inkPage = -1;
        invalidate();
    }

    public void inkCancel() { cancelInk(); }

    private void cancelInk() {
        handler.removeCallbacks(holdRunnable);
        frontHideNow();
        if (inkPage >= 0 && inkTool == TOOL_ERASER && eraseSnapshot != null && erasedSomething) {
            Page pg = note.pages.get(inkPage);
            pg.items = new ArrayList<>(eraseSnapshot);
            pg.touch();
        }
        eraseSnapshot = null;
        live = null;
        lassoPts.clear();
        inkPage = -1;
        state = S_NONE;
        invalidate();
    }

    /** Penna ferma: trasforma il tratto in forma (o in linea retta per l'evidenziatore). */
    private void onHold() {
        if (live == null || shapeLocked || live.n < 4) return;
        float[] shape = live.tool == Stroke.HIGHLIGHTER ? ShapeRecognizer.straight(live) : ShapeRecognizer.recognize(live, true);
        if (shape == null) return;
        ShapeRecognizer.apply(live, shape);
        shapeLocked = true;
        frontHideNow();
        shapePts = shape;
        shapeLockX = lastPX;
        shapeLockY = lastPY;
        shapeBounds = boundsOf(shape);
        if (haptics) performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
        invalidate();
    }

    private static RectF boundsOf(float[] pts) {
        RectF r = new RectF(pts[0], pts[1], pts[0], pts[1]);
        for (int i = 0; i + 1 < pts.length; i += 2) r.union(pts[i], pts[i + 1]);
        return r;
    }

    /** Dopo lo scatto in forma, continuando a trascinare la penna si ridimensiona la forma. */
    private void adjustShape(float x, float y) {
        if (shapePts == null) return;
        float[] out;
        if (shapePts.length == 4) {
            // linea: l'estremo finale segue la penna
            out = new float[]{shapePts[0], shapePts[1], x, y};
            float[] l = out;
            double ang = Math.toDegrees(Math.atan2(l[3] - l[1], l[2] - l[0]));
            double snapped = Math.round(ang / 45.0) * 45.0;
            if (Math.abs(snapped - ang) < 6) {
                double len = Math.hypot(l[2] - l[0], l[3] - l[1]), r = Math.toRadians(snapped);
                l[2] = l[0] + (float) (Math.cos(r) * len);
                l[3] = l[1] + (float) (Math.sin(r) * len);
            }
        } else {
            // forma chiusa: il lato più vicino al punto di blocco segue la penna, l'altro resta fermo
            RectF b = shapeBounds;
            float dx = x - shapeLockX, dy = y - shapeLockY;
            boolean right = shapeLockX >= b.centerX(), bottom = shapeLockY >= b.centerY();
            RectF nb = new RectF(b);
            if (right) nb.right += dx; else nb.left += dx;
            if (bottom) nb.bottom += dy; else nb.top += dy;
            if (nb.width() < 4 || nb.height() < 4) return;
            Matrix m = new Matrix();
            m.setRectToRect(b, nb, Matrix.ScaleToFit.FILL);
            out = shapePts.clone();
            m.mapPoints(out);
        }
        float p = live.n > 0 ? live.ps[0] : 0.5f;
        live.clearPoints();
        for (int i = 0; i + 1 < out.length; i += 2) live.add(out[i], out[i + 1], p);
        live.densify(4f);
        lastPX = x; lastPY = y;
        invalidate();
    }

    private void autoAppendPage(int pi) {
        if (note.whiteboard) {
            Page p = note.pages.get(pi);
            RectF b = null;
            for (int k = Math.max(0, p.items.size() - 1); k < p.items.size(); k++) b = p.items.get(k).bounds();
            if (b == null) return;
            boolean grew = false;
            if (b.right > p.w - 800) { p.w += 3000; grew = true; }
            if (b.bottom > p.h - 800) { p.h += 3000; grew = true; }
            if (grew) { p.touch(); layoutPages(); }
            return;
        }
        ensureNextPage(pi);
    }

    /** Appena si tocca l'ultima pagina (per scrivere, disegnare o mettere testo) ne aggiunge subito una uguale sotto. */
    private void ensureNextPage(int pi) {
        if (note == null || note.whiteboard || note.hasPdf || !autoAddPages) return;
        if (pi != note.pages.size() - 1) return;
        note.pages.add(note.pages.get(pi).blankLike());
        layoutPages();
        if (host != null) host.onContentChanged();
    }

    private void addLaser(int page, float x, float y) {
        if (laser.isEmpty()) laser.add(new LaserStroke());
        LaserStroke ls = laser.get(laser.size() - 1);
        ls.pts.add(new float[]{pageLeft[page] + x, pageTop[page] + y});
        if (ls.pts.size() > 600) ls.pts.remove(0);
        laserLast = ls.last = SystemClock.uptimeMillis();
        postInvalidateOnAnimation();
    }

    // ---------------- gomma

    private void eraseAt(Page pg, float x, float y) {
        float r = eraserSizeDp * density * unitsPerPx;
        boolean changedHere = false;
        for (int i = pg.items.size() - 1; i >= 0; i--) {
            Item it = pg.items.get(i);
            if (!(it instanceof Stroke)) continue;
            Stroke s = (Stroke) it;
            if (eraserMode == ERASE_HIGHLIGHTER && s.tool != Stroke.HIGHLIGHTER) continue;
            RectF b = s.bounds();
            if (x < b.left - r || x > b.right + r || y < b.top - r || y > b.bottom + r) continue;
            float hw = s.tool == Stroke.HIGHLIGHTER ? s.width / 2 : s.maxWidth() / 2;
            float rr = r + hw * 0.6f;
            boolean hit = false;
            for (int k = 0; k < s.n && !hit; k++) hit = Math.hypot(s.xs[k] - x, s.ys[k] - y) <= rr;
            if (!hit && s.n > 1) {
                for (int k = 1; k < s.n && !hit; k++)
                    hit = ShapeRecognizer.segDist(x, y, s.xs[k - 1], s.ys[k - 1], s.xs[k], s.ys[k]) <= rr;
            }
            if (!hit) continue;
            if (eraserMode == ERASE_PARTIAL) {
                // taglio preciso: prima si infittiscono i punti (passo pari a una frazione della gomma), così si toglie
                // solo il pezzo sotto la gomma anche su linee con pochi punti (forme, tratti veloci)
                Stroke src = (Stroke) s.copy();
                src.densify(Math.max(0.3f, rr / 4));
                ArrayList<Stroke> parts = new ArrayList<>();
                Stroke cur = null;
                for (int k = 0; k < src.n; k++) {
                    boolean inside = Math.hypot(src.xs[k] - x, src.ys[k] - y) <= rr;
                    if (inside) { cur = null; continue; }
                    if (cur == null) { cur = s.copyProps(); parts.add(cur); }
                    cur.add(src.xs[k], src.ys[k], src.ps[k]);
                }
                pg.items.remove(i);
                int ins = i;
                for (Stroke part : parts) {
                    if (part.n >= 2 || (part.n == 1 && s.n == 1)) pg.items.add(ins++, part);
                }
            } else {
                pg.items.remove(i);
            }
            changedHere = true;
        }
        if (changedHere) {
            erasedSomething = true;
            pg.touch();
        }
    }

    // ================================================================ lazo e selezione

    private void finishLasso(int pi) {
        Page pg = note.pages.get(pi);
        ArrayList<Item> found = new ArrayList<>();
        if (lassoRect) {
            PointF last = lassoPts.get(lassoPts.size() - 1);
            RectF r = new RectF(Math.min(lassoX0, last.x), Math.min(lassoY0, last.y), Math.max(lassoX0, last.x), Math.max(lassoY0, last.y));
            for (Item it : pg.items) {
                if (it instanceof Stroke) {
                    Stroke s = (Stroke) it;
                    int in = 0;
                    for (int k = 0; k < s.n; k++) if (r.contains(s.xs[k], s.ys[k])) in++;
                    if (in > s.n * 0.5f) found.add(it);
                } else {
                    RectF b = it.bounds();
                    if (r.contains(b.centerX(), b.centerY())) found.add(it);
                }
            }
        } else if (lassoPts.size() > 2) {
            Path path = new Path();
            path.moveTo(lassoPts.get(0).x, lassoPts.get(0).y);
            for (PointF p : lassoPts) path.lineTo(p.x, p.y);
            path.close();
            RectF pb = new RectF();
            path.computeBounds(pb, true);
            Region clip = new Region((int) pb.left - 2, (int) pb.top - 2, (int) pb.right + 2, (int) pb.bottom + 2);
            Region reg = new Region();
            reg.setPath(path, clip);
            for (Item it : pg.items) {
                if (it instanceof Stroke) {
                    Stroke s = (Stroke) it;
                    int in = 0;
                    for (int k = 0; k < s.n; k++) if (reg.contains((int) s.xs[k], (int) s.ys[k])) in++;
                    if (in > s.n * 0.5f) found.add(it);
                } else {
                    RectF b = it.bounds();
                    if (reg.contains((int) b.centerX(), (int) b.centerY())) found.add(it);
                }
            }
        }
        lassoPts.clear();
        setSelection(pi, found);
    }

    private void selectAt(float sx, float sy) {
        float dy = docY(sy);
        int pi = pageAt(docX(sx), dy);
        float x = docX(sx) - pageLeft[pi], y = dy - pageTop[pi];
        Page pg = note.pages.get(pi);
        for (int i = pg.items.size() - 1; i >= 0; i--) {
            Item it = pg.items.get(i);
            if (!(it instanceof Stroke) && it.bounds().contains(x, y)) {
                ArrayList<Item> l = new ArrayList<>();
                l.add(it);
                setSelection(pi, l);
                return;
            }
        }
        Stroke s = strokeAt(pi, x, y, 10 * density / scale);
        if (s != null) {
            ArrayList<Item> l = new ArrayList<>();
            l.add(s);
            setSelection(pi, l);
        }
    }

    private void setSelection(int pi, List<Item> items) {
        selection.clear();
        selection.addAll(items);
        selPage = items.isEmpty() ? -1 : pi;
        invalidate();
        if (host != null) host.onSelectionChanged(!selection.isEmpty());
    }

    public void selectAllOnPage() {
        int pi = currentPage();
        setSelection(pi, note.pages.get(pi).items);
    }

    public boolean hasSelection() { return !selection.isEmpty(); }

    public ArrayList<Stroke> selectedStrokes() {
        ArrayList<Stroke> l = new ArrayList<>();
        for (Item it : selection) if (it instanceof Stroke) l.add((Stroke) it);
        return l;
    }

    /** Sostituisce la selezione con una casella di testo (conversione della scrittura). */
    public void replaceSelectionWithText(String text) {
        if (selection.isEmpty() || text == null || text.trim().isEmpty()) return;
        Page pg = note.pages.get(selPage);
        RectF b = selectionBounds();
        int lines = Math.max(1, text.split("\n").length);
        TextItem t = new TextItem();
        t.text = text.trim();
        t.x = b.left;
        t.y = b.top;
        t.w = Math.max(200, Math.min(pg.w - b.left - 10, b.width() * 1.15f));
        t.size = Math.max(14, Math.min(90, b.height() / lines * 0.62f));
        t.color = penColor;
        for (Item it : selection) if (it instanceof Stroke) { t.color = ((Stroke) it).color; break; }
        t.style = textStyle;
        ArrayList<Item> before = new ArrayList<>(pg.items);
        int idx = pg.items.indexOf(selection.get(0));
        pg.items.removeAll(selection);
        pg.items.add(Math.max(0, Math.min(idx, pg.items.size())), t);
        pg.touch();
        history.push(new History.PageItems(pg, before, pg.items));
        ArrayList<Item> sel = new ArrayList<>();
        sel.add(t);
        setSelection(selPage, sel);
        changed();
    }

    /** Ricalcola la vista (dopo un cambio di scorrimento orizzontale/verticale). */
    public void resetView() {
        laidOut = false;
        layoutPages();
        onSizeChanged(getWidth(), getHeight(), getWidth(), getHeight());
        transformChanged();
    }

    public void clearSelection() {
        if (selection.isEmpty()) return;
        selection.clear();
        selPage = -1;
        invalidate();
        if (host != null) host.onSelectionChanged(false);
    }

    private RectF selectionBounds() {
        RectF r = null;
        for (Item it : selection) {
            RectF b = it.bounds();
            if (r == null) r = new RectF(b); else r.union(b);
        }
        return r == null ? new RectF() : r;
    }

    public RectF selectionScreenRect() {
        RectF b = selectionBounds();
        if (selPage < 0) return new RectF();
        PointF a = pageToScreen(selPage, b.left, b.top), c = pageToScreen(selPage, b.right, b.bottom);
        RectF r = new RectF(a.x, a.y, c.x, c.y);
        r.inset(-6 * density, -6 * density);
        return r;
    }

    private boolean canRotate() {
        for (Item it : selection) if (!(it instanceof Stroke)) return false;
        return true;
    }

    private int selectionHit(float x, float y) {
        RectF r = selectionScreenRect();
        float tol = 22 * density;
        if (Math.hypot(x - r.right, y - r.bottom) < tol) return SEL_SCALE;
        if (canRotate() && Math.hypot(x - r.centerX(), y - (r.top - 22 * density)) < tol) return SEL_ROTATE;
        RectF big = new RectF(r);
        big.inset(-8 * density, -8 * density);
        if (big.contains(x, y)) return SEL_MOVE;
        return -1;
    }

    private void startSelectionDrag(int mode, float x, float y) {
        selMode = mode;
        selBefore = new ArrayList<>();
        for (Item it : selection) selBefore.add(it.copy());
        selStartBounds = selectionBounds();
        selDownPX = docX(x) - pageLeft[selPage];
        selDownPY = docY(y) - pageTop[selPage];
    }

    private void moveSelection(float sx, float sy) {
        float px = docX(sx) - pageLeft[selPage], py = docY(sy) - pageTop[selPage];
        Matrix m = new Matrix();
        float sc = 1f;
        RectF b = selStartBounds;
        if (selMode == SEL_MOVE) {
            m.setTranslate(px - selDownPX, py - selDownPY);
        } else if (selMode == SEL_SCALE && selection.size() == 1 && selection.get(0) instanceof TextItem) {
            TextItem t = (TextItem) selection.get(0);
            t.restoreFrom(selBefore.get(0));
            t.w = Math.max(60, px - t.x);
            note.pages.get(selPage).touch();
            invalidate();
            if (host != null) host.onSelectionChanged(true);
            return;
        } else if (selMode == SEL_SCALE) {
            float w0 = Math.max(1, b.width()), h0 = Math.max(1, b.height());
            float fx = (px - b.left) / w0, fy = (py - b.top) / h0;
            sc = Math.max(0.1f, Math.min(10f, Math.max(fx, fy)));
            m.setScale(sc, sc, b.left, b.top);
        } else {
            double a0 = Math.atan2(selDownPY - b.centerY(), selDownPX - b.centerX());
            double a1 = Math.atan2(py - b.centerY(), px - b.centerX());
            float deg = (float) Math.toDegrees(a1 - a0);
            float snapped = Math.round(deg / 45f) * 45f;
            if (Math.abs(snapped - deg) < 4) deg = snapped;
            m.setRotate(deg, b.centerX(), b.centerY());
        }
        for (int i = 0; i < selection.size(); i++) {
            Item it = selection.get(i);
            it.restoreFrom(selBefore.get(i));
            it.transform(m, sc);
        }
        note.pages.get(selPage).touch();
        invalidate();
        if (host != null) host.onSelectionChanged(true);
    }

    private void endSelectionDrag() {
        if (selBefore == null) return;
        // il testo allineato alle righe torna sulla riga più vicina
        Page sp = note.pages.get(selPage);
        float[] lg = textGrid(sp);
        for (Item it : selection)
            if (it instanceof TextItem && ((TextItem) it).lineStep > 0 && lg != null) ((TextItem) it).snapToLines(lg[0], lg[1]);
        sp.touch();
        ArrayList<Item> after = new ArrayList<>();
        for (Item it : selection) after.add(it.copy());
        history.push(new History.Modify(note.pages.get(selPage), selection, selBefore, after));
        selBefore = null;
        changed();
        if (host != null) host.onSelectionChanged(true);
    }

    private void cancelSelectionDrag() {
        if (state != S_SEL || selBefore == null) return;
        for (int i = 0; i < selection.size(); i++) selection.get(i).restoreFrom(selBefore.get(i));
        note.pages.get(selPage).touch();
        selBefore = null;
    }

    public void deleteSelection() {
        if (selection.isEmpty()) return;
        Page pg = note.pages.get(selPage);
        ArrayList<Item> before = new ArrayList<>(pg.items);
        pg.items.removeAll(selection);
        pg.touch();
        history.push(new History.PageItems(pg, before, pg.items));
        clearSelection();
        changed();
    }

    public void copySelection() {
        clipboard = new ArrayList<>();
        for (Item it : selection) clipboard.add(it.copy());
    }

    public void cutSelection() { copySelection(); deleteSelection(); }

    public static boolean hasClipboard() { return !clipboard.isEmpty(); }

    public void duplicateSelection() {
        if (selection.isEmpty()) return;
        Page pg = note.pages.get(selPage);
        ArrayList<Item> before = new ArrayList<>(pg.items);
        ArrayList<Item> copies = new ArrayList<>();
        Matrix m = new Matrix();
        m.setTranslate(24, 24);
        for (Item it : selection) { Item c = it.copy(); c.transform(m, 1f); copies.add(c); }
        pg.items.addAll(copies);
        pg.touch();
        history.push(new History.PageItems(pg, before, pg.items));
        setSelection(selPage, copies);
        changed();
    }

    public void paste() {
        if (clipboard.isEmpty()) return;
        int pi = currentPage();
        Page pg = note.pages.get(pi);
        RectF b = null;
        for (Item it : clipboard) { if (b == null) b = new RectF(it.bounds()); else b.union(it.bounds()); }
        // centra nella parte visibile della pagina
        float cy = (getHeight() / 2f - ty) / scale - pageTop[pi];
        float cx = (getWidth() / 2f - tx) / scale - pageLeft[pi];
        cy = Math.max(b.height() / 2, Math.min(pg.h - b.height() / 2, cy));
        cx = Math.max(b.width() / 2, Math.min(pg.w - b.width() / 2, cx));
        Matrix m = new Matrix();
        m.setTranslate(cx - b.centerX(), cy - b.centerY());
        ArrayList<Item> before = new ArrayList<>(pg.items);
        ArrayList<Item> copies = new ArrayList<>();
        for (Item it : clipboard) { Item c = it.copy(); c.transform(m, 1f); copies.add(c); }
        pg.items.addAll(copies);
        pg.touch();
        history.push(new History.PageItems(pg, before, pg.items));
        setSelection(pi, copies);
        changed();
    }

    public void recolorSelection(int color) {
        if (selection.isEmpty()) return;
        ArrayList<Item> before = new ArrayList<>(), after = new ArrayList<>();
        for (Item it : selection) {
            before.add(it.copy());
            if (it instanceof Stroke) { ((Stroke) it).color = color; ((Stroke) it).invalidate(); }
            else if (it instanceof TextItem) ((TextItem) it).color = color;
            after.add(it.copy());
        }
        Page pg = note.pages.get(selPage);
        pg.touch();
        history.push(new History.Modify(pg, selection, before, after));
        changed();
    }

    public void restyleSelection(int style) {
        if (selection.isEmpty()) return;
        ArrayList<Item> before = new ArrayList<>(), after = new ArrayList<>();
        for (Item it : selection) {
            before.add(it.copy());
            if (it instanceof Stroke && ((Stroke) it).tool == Stroke.PEN) { ((Stroke) it).style = style; ((Stroke) it).invalidate(); }
            after.add(it.copy());
        }
        Page pg = note.pages.get(selPage);
        pg.touch();
        history.push(new History.Modify(pg, selection, before, after));
        changed();
    }

    /** Sposta la selezione in primo piano o sullo sfondo. */
    public void arrangeSelection(boolean front) {
        if (selection.isEmpty()) return;
        Page pg = note.pages.get(selPage);
        ArrayList<Item> before = new ArrayList<>(pg.items);
        pg.items.removeAll(selection);
        if (front) pg.items.addAll(selection); else pg.items.addAll(0, selection);
        pg.touch();
        history.push(new History.PageItems(pg, before, pg.items));
        changed();
    }

    // ================================================================ testo e immagini

    /** Chiamato dall'editor alla fine della modifica di una casella di testo. */
    public void finishText(int pi, TextItem item, boolean isNew, TextItem before) {
        Page pg = note.pages.get(pi);
        item.hidden = false;
        boolean empty = item.text.trim().isEmpty();
        if (isNew) {
            if (!empty) {
                ArrayList<Item> b = new ArrayList<>(pg.items);
                pg.items.add(item);
                history.push(new History.PageItems(pg, b, pg.items));
                changed();
            }
        } else {
            if (empty) {
                ArrayList<Item> b = new ArrayList<>(pg.items);
                item.restoreFrom(before);
                pg.items.remove(item);
                history.push(new History.PageItems(pg, b, pg.items));
                changed();
            } else if (!item.text.equals(before.text) || item.style != before.style || item.size != before.size || item.color != before.color
                    || item.w != before.w || item.x != before.x || item.y != before.y || item.lineStep != before.lineStep
                    || !item.sameRuns(before)) {
                ArrayList<Item> its = new ArrayList<>();
                its.add(item);
                ArrayList<Item> bl = new ArrayList<>();
                bl.add(before);
                ArrayList<Item> al = new ArrayList<>();
                al.add(item.copy());
                history.push(new History.Modify(pg, its, bl, al));
                changed();
            }
        }
        pg.touch();
        invalidate();
    }

    /** Inserisce un testo già pronto (per esempio da una funzione dei plugin) come casella di testo, al centro della vista. */
    public void insertPlainText(String text) {
        if (note == null || note.pages.isEmpty() || text == null || text.trim().isEmpty()) return;
        int pi = currentPage();
        Page pg = note.pages.get(pi);
        TextItem t = newTextItem();
        t.text = text;
        float cy = (getHeight() / 2f - ty) / scale - pageTop[pi];
        float cx = (getWidth() / 2f - tx) / scale - pageLeft[pi];
        t.w = Math.max(200, pg.w * 0.7f);
        t.x = note.whiteboard ? cx - t.w / 2 : (pg.w - t.w) / 2;
        float h = t.bounds().height();
        t.y = note.whiteboard ? cy - h / 2 : Math.max(10, Math.min(pg.h - h - 10, cy - h / 2));
        ArrayList<Item> before = new ArrayList<>(pg.items);
        pg.items.add(t);
        pg.touch();
        history.push(new History.PageItems(pg, before, pg.items));
        ArrayList<Item> sel = new ArrayList<>();
        sel.add(t);
        setSelection(pi, sel);
        changed();
    }

    /**
     * Inserisce oggetti già pronti (per esempio un elemento dei plugin) al centro della vista, rimpiccioliti se non
     * ci stanno, e li lascia selezionati per spostarli. items: coordinate locali con l'angolo in alto a sinistra in 0,0.
     */
    public void insertItems(List<Item> items, float bw, float bh) {
        if (note == null || note.pages.isEmpty() || items.isEmpty()) return;
        int pi = currentPage();
        Page pg = note.pages.get(pi);
        float viewW = getWidth() / scale, viewH = getHeight() / scale;
        float maxW = note.whiteboard ? viewW * 0.8f : pg.w * 0.92f;
        float maxH = note.whiteboard ? viewH * 0.8f : Math.min(pg.h * 0.92f, viewH * 0.9f);
        float k = Math.min(1f, Math.min(maxW / Math.max(1f, bw), maxH / Math.max(1f, bh)));
        float w = bw * k, h = bh * k;
        float cy = (getHeight() / 2f - ty) / scale - pageTop[pi];
        float cx = (getWidth() / 2f - tx) / scale - pageLeft[pi];
        float left = note.whiteboard ? cx - w / 2 : Math.max(0, Math.min(pg.w - w, cx - w / 2));
        float top = note.whiteboard ? cy - h / 2 : Math.max(0, Math.min(pg.h - h, cy - h / 2));
        Matrix m = new Matrix();
        m.postScale(k, k);
        m.postTranslate(left, top);
        for (Item it : items) it.transform(m, k);
        ArrayList<Item> before = new ArrayList<>(pg.items);
        pg.items.addAll(items);
        pg.touch();
        history.push(new History.PageItems(pg, before, pg.items));
        setSelection(pi, new ArrayList<>(items));
        changed();
    }

    public void insertImage(String file, int bw, int bh) {
        int pi = currentPage();
        Page pg = note.pages.get(pi);
        ImageItem im = new ImageItem();
        im.file = file;
        float w = pg.w * 0.6f, h = w * bh / Math.max(1f, bw);
        if (h > pg.h * 0.6f) { h = pg.h * 0.6f; w = h * bw / Math.max(1f, bh); }
        float cy = (getHeight() / 2f - ty) / scale - pageTop[pi];
        float cx = (getWidth() / 2f - tx) / scale - pageLeft[pi];
        im.w = w; im.h = h;
        im.x = note.whiteboard ? cx - w / 2 : (pg.w - w) / 2;
        im.y = Math.max(10, Math.min(pg.h - h - 10, cy - h / 2));
        ArrayList<Item> before = new ArrayList<>(pg.items);
        pg.items.add(im);
        pg.touch();
        history.push(new History.PageItems(pg, before, pg.items));
        ArrayList<Item> sel = new ArrayList<>();
        sel.add(im);
        setSelection(pi, sel);
        changed();
    }

    /** La mappa scelta, se la selezione è proprio una sola mappa (immagine «diagram_…»). */
    public ImageItem selectedDiagram() {
        if (selection.size() != 1 || !(selection.get(0) instanceof ImageItem)) return null;
        ImageItem im = (ImageItem) selection.get(0);
        return Diagram.idFromImage(im.file) != null ? im : null;
    }

    /** Sostituisce l'immagine di una mappa dopo le modifiche: stessa posizione e larghezza, altezza dalle nuove proporzioni. */
    public void replaceDiagram(String oldFile, String file, int bw, int bh) {
        for (int pi = 0; pi < note.pages.size(); pi++) {
            Page pg = note.pages.get(pi);
            for (Item it : pg.items) {
                if (!(it instanceof ImageItem) || !oldFile.equals(((ImageItem) it).file)) continue;
                ImageItem im = (ImageItem) it;
                ArrayList<Item> items = new ArrayList<>();
                items.add(im);
                ArrayList<Item> before = new ArrayList<>();
                before.add(im.copy());
                float w = im.w, h = w * bh / Math.max(1f, bw);
                if (!note.whiteboard && h > pg.h - 20) { h = pg.h - 20; w = h * bw / Math.max(1f, bh); }
                im.file = file; im.w = w; im.h = h;
                if (!note.whiteboard) im.y = Math.max(10, Math.min(pg.h - h - 10, im.y));
                ArrayList<Item> after = new ArrayList<>();
                after.add(im.copy());
                pg.touch();
                history.push(new History.Modify(pg, items, before, after));
                setSelection(pi, items);
                changed();
                return;
            }
        }
        insertImage(file, bw, bh);
    }

    // ================================================================ pagine

    public void pagesChanged() {
        layoutPages();
        clearSelection();
        invalidate();
        changed();
    }

    private void pushPages(List<Page> before) {
        history.push(new History.Pages(note.pages, before, note.pages, this::pagesChanged));
        pagesChanged();
    }

    public void addPageAfter(int i, Page p) {
        ArrayList<Page> before = new ArrayList<>(note.pages);
        note.pages.add(i + 1, p);
        pushPages(before);
        scrollToPage(i + 1);
    }

    public void deletePage(int i) {
        if (note.pages.size() <= 1) return;
        ArrayList<Page> before = new ArrayList<>(note.pages);
        note.pages.remove(i);
        pushPages(before);
    }

    public void duplicatePage(int i) {
        ArrayList<Page> before = new ArrayList<>(note.pages);
        note.pages.add(i + 1, note.pages.get(i).deepCopy());
        pushPages(before);
    }

    public void movePage(int from, int to) {
        if (to < 0 || to >= note.pages.size() || from == to) return;
        ArrayList<Page> before = new ArrayList<>(note.pages);
        Page p = note.pages.remove(from);
        note.pages.add(to, p);
        pushPages(before);
    }

    public void clearPage(int i) {
        Page pg = note.pages.get(i);
        if (pg.items.isEmpty()) return;
        ArrayList<Item> before = new ArrayList<>(pg.items);
        pg.items.clear();
        pg.touch();
        history.push(new History.PageItems(pg, before, pg.items));
        changed();
    }

    // ================================================================ annulla/ripeti

    public void undo() {
        clearSelection();
        if (history.undo()) { invalidate(); changed(); }
    }

    public void redo() {
        clearSelection();
        if (history.redo()) { invalidate(); changed(); }
    }

    private void changed() {
        if (host != null) { host.onContentChanged(); host.onHistoryChanged(); }
        invalidate();
    }

    // ================================================================ riproduzione

    public void setPlayback(Renderer.Playback pb) {
        playback = pb;
        invalidate();
    }

    public void playbackTick() { invalidate(); }

    // ================================================================ navigazione

    private void startNav(MotionEvent e) {
        state = S_NAV;
        if (velocity == null) velocity = VelocityTracker.obtain(); else velocity.clear();
        velocity.addMovement(e);
        setNavReference(e, -1);
    }

    private void restartNav(MotionEvent e, int excluded) { setNavReference(e, excluded); }

    private void setNavReference(MotionEvent e, int excluded) {
        float sx = 0, sy = 0;
        int cnt = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (i == excluded || isStylus(e, i)) continue;
            sx += e.getX(i); sy += e.getY(i); cnt++;
        }
        if (cnt == 0) return;
        navLastX = sx / cnt; navLastY = sy / cnt;
        pinchStartDist = 0;
        if (cnt >= 2) {
            int a = -1, b = -1;
            for (int i = 0; i < e.getPointerCount(); i++) {
                if (i == excluded || isStylus(e, i)) continue;
                if (a < 0) a = i; else if (b < 0) b = i;
            }
            pinchStartDist = (float) Math.hypot(e.getX(a) - e.getX(b), e.getY(a) - e.getY(b));
            pinchStartScale = scale;
            pinchDocX = docX(navLastX);
            pinchDocY = docY(navLastY);
        }
    }

    private void moveNav(MotionEvent e) {
        if (velocity != null) velocity.addMovement(e);
        float sx = 0, sy = 0;
        int cnt = 0, a = -1, b = -1;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (isStylus(e, i)) continue;
            sx += e.getX(i); sy += e.getY(i); cnt++;
            if (a < 0) a = i; else if (b < 0) b = i;
        }
        if (cnt == 0) return;
        float cx = sx / cnt, cy = sy / cnt;
        if (Math.hypot(cx - navLastX, cy - navLastY) > 10 * density) multiMoved = true;
        if (cnt >= 2 && pinchStartDist > 10) {
            float d = (float) Math.hypot(e.getX(a) - e.getX(b), e.getY(a) - e.getY(b));
            if (Math.abs(d - pinchStartDist) > 12 * density) multiMoved = true;
            float ns = pinchStartScale * d / pinchStartDist;
            float minS = note.whiteboard ? fitScale * 0.08f : fitScale * 0.35f;
            ns = Math.max(minS, Math.min(fitScale * 6f, ns));
            // fermo: a pagina intera lo zoom si blocca, serve un gesto più deciso per uscire
            float rel = ns / fitScale;
            boolean inDetent = Math.abs(rel - 1f) < 0.1f;
            if (inDetent) {
                ns = fitScale;
                if (!zoomLocked && haptics) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            }
            zoomLocked = inDetent;
            scale = ns;
            tx = cx - pinchDocX * scale;
            ty = cy - pinchDocY * scale;
        } else {
            tx += cx - navLastX;
            ty += cy - navLastY;
            navLastX = cx; navLastY = cy;
        }
        transformChanged();
    }

    private void endNav(MotionEvent e) {
        if (zoomBoxOn && maxPointers == 1 && !multiMoved && e.getEventTime() - downTime < 300) {
            // tocco singolo col dito: sposta lì la finestra di zoom
            float dy = docY(e.getY());
            int pi = pageAt(docX(e.getX()), dy);
            float px = docX(e.getX()) - pageLeft[pi], py = dy - pageTop[pi];
            float w = zoomBox.width(), h = zoomBox.height();
            Page p = note.pages.get(pi);
            float left = Math.max(0, Math.min(p.w - w, px - w * 0.1f));
            float top = Math.max(0, Math.min(p.h - h, py - h / 2));
            zoomPage = pi;
            zoomBox.set(left, top, left + w, top + h);
            invalidate();
            if (host != null) host.onZoomBoxMoved();
            return;
        }
        long dt = e.getEventTime() - multiDownTime;
        if (gestureUndo && maxPointers >= 2 && !multiMoved && dt < 350) {
            // tocco con due dita = annulla, tre dita = ripeti
            if (maxPointers >= 3) redo(); else undo();
            return;
        }
        if (maxPointers == 1 && velocity != null) {
            velocity.computeCurrentVelocity(1000);
            float vx = velocity.getXVelocity(), vy = velocity.getYVelocity();
            if (Math.hypot(vx, vy) > 300) {
                int W = getWidth(), H = getHeight();
                float cw = totalW * scale, ch = totalH * scale;
                int minX = (int) Math.min(tx, W - cw - W * 0.35f), maxX = (int) Math.max(tx, 20 * density);
                int minY = (int) (H - ch - H * 0.35f), maxY = (int) (20 * density + topInset);
                if (note.whiteboard) { minX = (int) (W * 0.5f - cw); maxX = (int) (W * 0.5f); minY = (int) (H * 0.5f - ch); maxY = (int) (H * 0.5f); }
                scroller.fling((int) tx, (int) ty, (int) vx, (int) vy, minX, maxX, Math.min(minY, maxY), maxY);
                postInvalidateOnAnimation();
            }
        }
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (velocity != null) { velocity.recycle(); velocity = null; }
    }

    public Rect visibleRect() { return new Rect(0, 0, getWidth(), getHeight()); }
}
