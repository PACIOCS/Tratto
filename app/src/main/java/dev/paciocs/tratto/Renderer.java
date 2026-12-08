package dev.paciocs.tratto;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.Random;

/** Disegna pagine ed elementi. Usato da editor, miniature ed esportazione PDF. */
public final class Renderer {

    public interface Images { Bitmap get(String file); }

    /** Filtro per la riproduzione audio: i tratti non ancora "scritti" vengono sbiaditi. */
    public interface Playback { boolean faded(Stroke s); }

    private static final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    /**
     * Pagine scure in modalità scura: la pagina intera passa per il filtro che inverte i colori, e le
     * foto sarebbero in negativo. Allora si disegnano già col filtro opposto, così le due inversioni si
     * annullano e la foto resta com'è. Va impostato (dentro synchronized su Renderer) solo attorno al
     * disegno di una pagina invertita.
     */
    public static boolean invertImages;
    private static final Paint bmpInv = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    static {
        bmpInv.setColorFilter(new android.graphics.ColorMatrixColorFilter(new float[]{
                0.66744f, -1.66279f, -0.16744f, 0, 290.21860f,
                -0.49535f, -0.50000f, -0.16744f, 0, 290.21860f,
                -0.49535f, -1.66279f, 0.99535f, 0, 287.89302f,
                0, 0, 0, 1, 0}));
    }
    private static Bitmap pencilTex, chalkTex, paperTex;

    static {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
    }

    private static Bitmap noise(int size, int seed, int min, int max, float holes) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8);
        Random r = new Random(seed);
        byte[] px = new byte[size * size];
        for (int i = 0; i < px.length; i++) {
            int a = r.nextFloat() < holes ? 0 : min + r.nextInt(max - min + 1);
            px[i] = (byte) a;
        }
        b.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(px));
        return b;
    }

    private static synchronized Bitmap pencil() {
        if (pencilTex == null) pencilTex = noise(128, 7, 70, 255, 0.18f);
        return pencilTex;
    }

    private static synchronized Bitmap chalk() {
        if (chalkTex == null) chalkTex = noise(96, 13, 150, 255, 0.38f);
        return chalkTex;
    }

    private static synchronized Bitmap paperGrain() {
        if (paperTex == null) paperTex = noise(256, 21, 0, 40, 0.5f);
        return paperTex;
    }

    // ---------------- pagina ----------------

    public static synchronized void drawBackground(Canvas c, Page p, Bitmap pdf) {
        fill.setShader(null);
        fill.setColor(p.paper);
        c.drawRect(0, 0, p.w, p.h, fill);
        if (p.isDark()) {
            // grana da lavagna
            BitmapShader sh = new BitmapShader(paperGrain(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
            fill.setShader(sh);
            fill.setColor(0x16FFFFFF);
            c.drawRect(0, 0, p.w, p.h, fill);
            fill.setShader(null);
        }
        if (p.pdfIndex >= 0) {
            if (pdf != null) {
                c.drawBitmap(pdf, null, new RectF(0, 0, p.w, p.h), bmp);
            }
        } else {
            Templates.draw(c, p.template, p.w, p.h, p.paper);
            if (Templates.isBoard(p.paper)) Templates.drawFrame(c, p.w, p.h, p.paper);
        }
    }

    public static synchronized void drawItems(Canvas c, Page p, Images images, Playback pb) {
        boolean was = darkPaper;
        darkPaper = p.isDark();
        try { drawItemsIn(c, p, images, pb); } finally { darkPaper = was; }
    }

    private static void drawItemsIn(Canvas c, Page p, Images images, Playback pb) {
        // evidenziatore sotto all'inchiostro
        for (Item it : p.items) {
            if (it instanceof Stroke && ((Stroke) it).tool == Stroke.HIGHLIGHTER) {
                Stroke s = (Stroke) it;
                drawStroke(c, s, pb != null && pb.faded(s) ? 0.15f : 1f);
            }
        }
        for (Item it : p.items) {
            if (it instanceof Stroke) {
                Stroke s = (Stroke) it;
                if (s.tool == Stroke.HIGHLIGHTER) continue;
                drawStroke(c, s, pb != null && pb.faded(s) ? 0.15f : 1f);
            } else if (it instanceof TextItem) {
                drawText(c, (TextItem) it);
            } else if (it instanceof ImageItem) {
                drawImage(c, (ImageItem) it, images);
            }
        }
    }

    public static synchronized void drawPage(Canvas c, Page p, Bitmap pdf, Images images, Playback pb) {
        c.save();
        c.clipRect(0, 0, p.w, p.h);
        drawBackground(c, p, pdf);
        drawItems(c, p, images, pb);
        c.restore();
    }

    public static synchronized void drawText(Canvas c, TextItem t) {
        if (t.hidden || t.text.isEmpty()) return;
        c.save();
        c.translate(t.x, t.y);
        android.text.StaticLayout l = t.layout();
        l.getPaint().setColor(ink(t.color));
        if ((t.style & TextItem.HIGHLIGHT) != 0) {
            fill.setShader(null);
            fill.setColor(TextItem.HIGHLIGHT_COLOR);
            float desc = l.getPaint().getFontMetrics().descent;
            for (int i = 0; i < l.getLineCount(); i++) {
                float lr = l.getLineRight(i), ll = l.getLineLeft(i);
                if (lr - ll < 1) continue;
                c.drawRect(ll - 2, l.getLineTop(i), lr + 2, l.getLineBaseline(i) + desc, fill);
            }
        }
        l.draw(c);
        c.restore();
    }

    public static synchronized void drawImage(Canvas c, ImageItem im, Images images) {
        Bitmap b = images == null ? null : images.get(im.file);
        RectF r = im.bounds();
        if (b != null) c.drawBitmap(b, null, r, invertImages ? bmpInv : bmp);
        else {
            fill.setShader(null);
            fill.setColor(0x22000000);
            c.drawRect(r, fill);
        }
    }

    // ---------------- tratti ----------------

    /**
     * Inchiostro adattivo: sulle carte scure i colori scuri (che non si vedrebbero) diventano chiari, mantenendo
     * la tinta: il nero diventa bianco, il blu scuro un blu chiaro. I colori già visibili restano come sono.
     */
    public static boolean darkPaper;

    static int ink(int c) {
        if (!darkPaper) return c;
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        float lum = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f;
        if (lum >= 0.38f) return c;
        float[] hsv = new float[3];
        android.graphics.Color.RGBToHSV(r, g, b, hsv);
        // luminosità ribaltata: più era scuro, più diventa chiaro
        hsv[2] = Math.min(1f, 0.62f + (0.38f - lum) / 0.38f * 0.33f);
        hsv[1] = Math.min(hsv[1], 0.65f);
        return (c & 0xFF000000) | (android.graphics.Color.HSVToColor(hsv) & 0x00FFFFFF);
    }

    private static int withAlpha(int color, float mul) {
        int a = Math.round(Color.alpha(color) * mul);
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    private static int mix(int a, int b, float t) {
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(Color.alpha(a), r, g, bl);
    }

    public static synchronized void drawStroke(Canvas c, Stroke s, float alpha) {
        if (s.n == 0) return;
        if (s.tool == Stroke.HIGHLIGHTER) {
            stroke.setShader(null);
            stroke.setMaskFilter(null);
            stroke.setStrokeCap(Paint.Cap.SQUARE);
            stroke.setStrokeWidth(s.width);
            stroke.setColor(withAlpha(ink(s.color), 0.38f * alpha));
            c.drawPath(s.path(), stroke);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            return;
        }
        boolean uni = s.isUniform();
        Paint p = uni ? stroke : fill;
        p.setShader(null);
        p.setMaskFilter(null);
        if (uni) p.setStrokeWidth(s.width);
        switch (s.style) {
            case Stroke.PENCIL: {
                BitmapShader sh = new BitmapShader(pencil(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
                Matrix m = new Matrix(); m.setScale(0.6f, 0.6f);
                sh.setLocalMatrix(m);
                p.setShader(sh);
                p.setColor(withAlpha(ink(s.color), 0.92f * alpha));
                c.drawPath(s.path(), p);
                break;
            }
            case Stroke.CHALK: {
                BitmapShader sh = new BitmapShader(chalk(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
                Matrix m = new Matrix(); m.setScale(1.3f, 1.3f);
                sh.setLocalMatrix(m);
                p.setShader(sh);
                p.setColor(withAlpha(ink(s.color), 0.95f * alpha));
                c.drawPath(s.path(), p);
                break;
            }
            case Stroke.RAINBOW: {
                int[] cols = {0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF1E88E5, 0xFF8E24AA, 0xFFE53935};
                p.setShader(new LinearGradient(0, 0, 260, 140, cols, null, Shader.TileMode.REPEAT));
                p.setColor(withAlpha(0xFFFFFFFF, alpha));
                c.drawPath(s.path(), p);
                break;
            }
            case Stroke.GALAXY: {
                int[] cols = {0xFF1A0B3D, 0xFF4527A0, 0xFF1565C0, 0xFFAD1457, 0xFF1A0B3D};
                p.setShader(new LinearGradient(0, 0, 320, 220, cols, null, Shader.TileMode.REPEAT));
                p.setColor(withAlpha(0xFFFFFFFF, alpha));
                c.drawPath(s.path(), p);
                p.setShader(null);
                sparkles(c, s, 0xFFFFFFFF, 0xFFB3E5FC, alpha, 3);
                break;
            }
            case Stroke.GLITTER: {
                p.setColor(withAlpha(ink(s.color), alpha));
                c.drawPath(s.path(), p);
                sparkles(c, s, mix(ink(s.color), 0xFFFFFFFF, 0.75f), mix(ink(s.color), 0xFF000000, 0.35f), alpha, 1);
                break;
            }
            case Stroke.NEON: {
                stroke.setStrokeWidth(s.width * 2.2f);
                stroke.setMaskFilter(new BlurMaskFilter(Math.max(1f, s.width * 1.4f), BlurMaskFilter.Blur.NORMAL));
                stroke.setColor(withAlpha(ink(s.color), 0.85f * alpha));
                c.drawPath(s.path(), stroke);
                stroke.setMaskFilter(null);
                stroke.setStrokeWidth(s.width * 0.55f);
                stroke.setColor(withAlpha(mix(ink(s.color), 0xFFFFFFFF, 0.7f), alpha));
                c.drawPath(s.path(), stroke);
                break;
            }
            default:
                p.setColor(withAlpha(ink(s.color), alpha));
                c.drawPath(s.path(), p);
        }
        p.setShader(null);
    }

    /** Puntini luminosi deterministici lungo il tratto (galassia, glitter). */
    private static void sparkles(Canvas c, Stroke s, int light, int dark, float alpha, int every) {
        fill.setShader(null);
        for (int i = 0; i < s.n; i += every) {
            int h = (i * 73856093) ^ (Float.floatToIntBits(s.xs[0]) * 19349663);
            h ^= (h >>> 13);
            float r1 = ((h & 1023) / 1023f) - 0.5f, r2 = (((h >> 10) & 1023) / 1023f) - 0.5f;
            float wHalf = s.widthAt(i) * 0.5f;
            float x = s.xs[i] + r1 * wHalf * 1.6f, y = s.ys[i] + r2 * wHalf * 1.6f;
            float rad = Math.max(0.35f, wHalf * (0.12f + ((h >> 20) & 15) / 60f));
            fill.setColor(withAlpha((h & 0x100000) != 0 ? light : dark, alpha * (0.55f + ((h >> 24) & 7) / 16f)));
            c.drawCircle(x, y, rad, fill);
        }
    }
}
