package dev.paciocs.tratto;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;

/** Importazione/esportazione PDF, caricamento immagini e miniature. */
public final class PdfTools {
    private PdfTools() {}

    public static final int THUMB_WIDTH = 360;

    // ---------------- importazione ----------------

    public static Note importPdf(Context ctx, NoteStore store, Uri uri, String subjectId) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        String title = displayName(cr, uri);
        if (title == null || title.trim().isEmpty()) title = "PDF importato";
        if (title.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) title = title.substring(0, title.length() - 4);
        if (title.trim().isEmpty()) title = "PDF importato";

        Note note = store.create(title, subjectId);
        try {
            File src = note.file("source.pdf");
            try (InputStream in = cr.openInputStream(uri)) {
                if (in == null) throw new IOException("Impossibile leggere il file");
                NoteStore.copyStream(in, src);
            }
            ArrayList<Page> pages = new ArrayList<>();
            try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY);
                 PdfRenderer r = new PdfRenderer(pfd)) {
                int count = r.getPageCount();
                if (count <= 0) throw new IOException("Il PDF non contiene pagine");
                for (int i = 0; i < count; i++) {
                    int pw, ph;
                    synchronized (r) {
                        try (PdfRenderer.Page p = r.openPage(i)) {
                            pw = p.getWidth(); ph = p.getHeight();
                        }
                    }
                    Page pg = new Page();
                    pg.w = Page.WIDTH;
                    pg.h = pw > 0 ? Page.WIDTH * ph / (float) pw : 1414f;
                    pg.pdfIndex = i;
                    pg.template = Templates.BLANK;
                    pg.paper = 0xFFFFFFFF;
                    pages.add(pg);
                }
            }
            note.pages = pages;
            note.pageCount = pages.size();
            note.hasPdf = true;
            note.template = Templates.BLANK;
            note.paper = 0xFFFFFFFF;
            store.save(note);
            try {
                Bitmap t = renderThumbnail(note);
                if (t != null) { saveThumbnail(note, t); t.recycle(); }
            } catch (Throwable e) { e.printStackTrace(); }
            return note;
        } catch (Exception e) {
            store.delete(note);
            throw e;
        }
    }

    private static String displayName(ContentResolver cr, Uri uri) {
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (Exception ignored) {}
        String last = uri.getLastPathSegment();
        return last;
    }

    // ---------------- rendering ----------------

    public static Bitmap renderPdfPage(PdfRenderer r, int index, int widthPx) {
        synchronized (r) {
            if (index < 0 || index >= r.getPageCount()) return null;
            try (PdfRenderer.Page p = r.openPage(index)) {
                int w = Math.max(1, widthPx);
                int h = Math.max(1, Math.round(w * p.getHeight() / (float) Math.max(1, p.getWidth())));
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.WHITE);
                Matrix m = new Matrix();
                m.setScale(w / (float) p.getWidth(), h / (float) p.getHeight());
                p.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return b;
            }
        }
    }

    /** Apre il PDF sorgente della nota, o null se assente. Chiudere con closeQuietly. */
    public static PdfRenderer openSource(Note note) {
        File f = note.file("source.pdf");
        if (!f.exists()) return null;
        ParcelFileDescriptor pfd = null;
        try {
            pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
            return new PdfRenderer(pfd);
        } catch (Exception e) {
            e.printStackTrace();
            if (pfd != null) try { pfd.close(); } catch (IOException ignored) {}
            return null;
        }
    }

    // ---------------- esportazione ----------------

    public static void exportPdf(Context ctx, Note note, OutputStream out) throws Exception {
        PdfDocument doc = new PdfDocument();
        PdfRenderer src = null;
        final HashMap<String, Bitmap> cache = new HashMap<>();
        try {
            if (note.hasPdf) src = openSource(note);
            final File dir = note.dir;
            Renderer.Images images = file -> {
                if (file == null) return null;
                if (cache.containsKey(file)) return cache.get(file);
                Bitmap b = loadImage(new File(dir, file), 2048);
                cache.put(file, b);
                return b;
            };
            int n = 1;
            for (Page page : note.pages) {
                // lavagna: si esporta solo la zona scritta
                android.graphics.RectF area = new android.graphics.RectF(0, 0, page.w, page.h);
                if (note.whiteboard) {
                    android.graphics.RectF r = null;
                    for (Item it : page.items) { if (r == null) r = new android.graphics.RectF(it.bounds()); else r.union(it.bounds()); }
                    if (r == null) r = new android.graphics.RectF(page.w / 2 - 500, page.h / 2 - 700, page.w / 2 + 500, page.h / 2 + 700);
                    r.inset(-80, -80);
                    area = r;
                }
                // la zona scritta della lavagna diventa larga come un A4 (al massimo 1,5 volte la scala del quaderno)
                float base = 595f / area.width();
                if (note.whiteboard) base = Math.min(base, 595f / Page.WIDTH * 1.5f);
                float big = Math.max(area.width(), area.height()) * base;
                if (big > 14000) base *= 14000 / big;
                int pw = Math.max(1, Math.round(area.width() * base));
                int ph = Math.max(1, Math.round(area.height() * base));
                // righe del modello spesse almeno 1 pt e mai più fitte di 4 pt
                Templates.strokeBoost = Math.max(1f, 1f / (1.1f * base));
                Templates.minStep = 4f / base;
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(pw, ph, n++).create();
                PdfDocument.Page p = doc.startPage(info);
                Bitmap bg = null;
                try {
                    if (page.pdfIndex >= 0 && src != null) bg = renderPdfPage(src, page.pdfIndex, 1190);
                    Canvas c = p.getCanvas();
                    c.scale(base, base);
                    c.translate(-area.left, -area.top);
                    if (note.whiteboard) {
                        android.graphics.Paint bgp = new android.graphics.Paint();
                        bgp.setColor(page.paper);
                        c.drawRect(area, bgp);
                        Templates.drawRegion(c, page.template, page.paper, area);
                        Renderer.drawItems(c, page, images, null);
                    } else Renderer.drawPage(c, page, bg, images, null);
                } finally {
                    Templates.strokeBoost = 1f;
                    Templates.minStep = 0;
                    doc.finishPage(p);
                    if (bg != null) bg.recycle();
                    for (Bitmap b : cache.values()) if (b != null) b.recycle();
                    cache.clear();
                }
            }
            doc.writeTo(out);
            out.flush();
        } finally {
            doc.close();
            if (src != null) try { src.close(); } catch (Exception ignored) {}
            for (Bitmap b : cache.values()) if (b != null) b.recycle();
        }
    }

    // ---------------- immagini ----------------

    public static Bitmap loadImage(File f, int maxDim) {
        if (f == null || !f.exists()) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            int longest = Math.max(o.outWidth, o.outHeight);
            while (longest / sample > maxDim) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
            if (b == null) return null;
            // ridimensiona se ancora troppo grande
            int lb = Math.max(b.getWidth(), b.getHeight());
            Matrix m = new Matrix();
            boolean transform = false;
            if (lb > maxDim) {
                float s = maxDim / (float) lb;
                m.postScale(s, s);
                transform = true;
            }
            int rot = 0;
            boolean flip = false;
            try {
                ExifInterface ex = new ExifInterface(f.getAbsolutePath());
                int or = ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                switch (or) {
                    case ExifInterface.ORIENTATION_ROTATE_90: rot = 90; break;
                    case ExifInterface.ORIENTATION_ROTATE_180: rot = 180; break;
                    case ExifInterface.ORIENTATION_ROTATE_270: rot = 270; break;
                    case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: flip = true; break;
                    case ExifInterface.ORIENTATION_FLIP_VERTICAL: flip = true; rot = 180; break;
                    case ExifInterface.ORIENTATION_TRANSPOSE: flip = true; rot = 90; break;
                    case ExifInterface.ORIENTATION_TRANSVERSE: flip = true; rot = 270; break;
                    default: break;
                }
            } catch (Exception ignored) {}
            if (flip) { m.postScale(-1, 1); transform = true; }
            if (rot != 0) { m.postRotate(rot); transform = true; }
            if (!transform) return b;
            Bitmap t = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (t != b) b.recycle();
            return t;
        } catch (OutOfMemoryError | Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    // ---------------- miniature ----------------

    /** Lavagna: la miniatura inquadra solo la zona scritta, non tutta la tela. */
    private static Bitmap whiteboardThumbnail(Note note, Page page, int w) {
        int h = Math.round(w * 1.3f);
        android.graphics.RectF r = null;
        for (Item it : page.items) { if (r == null) r = new android.graphics.RectF(it.bounds()); else r.union(it.bounds()); }
        if (r == null) r = new android.graphics.RectF(page.w / 2 - 500, page.h / 2 - 650, page.w / 2 + 500, page.h / 2 + 650);
        r.inset(-120, -120);
        float s = Math.min(w / r.width(), h / r.height());
        float cx = r.centerX(), cy = r.centerY();
        android.graphics.RectF view = new android.graphics.RectF(cx - w / 2f / s, cy - h / 2f / s, cx + w / 2f / s, cy + h / 2f / s);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.scale(s, s);
        c.translate(-view.left, -view.top);
        android.graphics.Paint bgp = new android.graphics.Paint();
        bgp.setColor(page.paper);
        c.drawRect(view, bgp);
        Templates.drawRegion(c, page.template, page.paper, view);
        final HashMap<String, Bitmap> cache = new HashMap<>();
        final File dir = note.dir;
        Renderer.Images images = file -> {
            if (file == null) return null;
            if (cache.containsKey(file)) return cache.get(file);
            Bitmap b = loadImage(new File(dir, file), 512);
            cache.put(file, b);
            return b;
        };
        Renderer.drawItems(c, page, images, null);
        return out;
    }

    public static Bitmap renderThumbnail(Note note) {
        if (note.pages == null || note.pages.isEmpty()) return null;
        Page page = note.pages.get(0);
        int w = THUMB_WIDTH;
        if (note.whiteboard) return whiteboardThumbnail(note, page, w);
        int h = Math.max(1, Math.round(w * page.h / page.w));
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Bitmap bg = null;
        final HashMap<String, Bitmap> cache = new HashMap<>();
        PdfRenderer r = null;
        try {
            if (page.pdfIndex >= 0) {
                r = openSource(note);
                if (r != null) bg = renderPdfPage(r, page.pdfIndex, w * 2);
            }
            final File dir = note.dir;
            Renderer.Images images = file -> {
                if (file == null) return null;
                if (cache.containsKey(file)) return cache.get(file);
                Bitmap b = loadImage(new File(dir, file), 512);
                cache.put(file, b);
                return b;
            };
            float s = w / page.w;
            c.scale(s, s);
            Renderer.drawPage(c, page, bg, images, null);
        } finally {
            if (bg != null) bg.recycle();
            for (Bitmap b : cache.values()) if (b != null) b.recycle();
            if (r != null) try { r.close(); } catch (Exception ignored) {}
        }
        return out;
    }

    public static void saveThumbnail(Note note, Bitmap b) {
        if (b == null || note.dir == null) return;
        File dst = note.file("thumb.png");
        File tmp = note.file("thumb.png.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (IOException e) {
            e.printStackTrace();
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(dst)) {
            dst.delete();
            if (!tmp.renameTo(dst)) tmp.delete();
        }
    }
}
