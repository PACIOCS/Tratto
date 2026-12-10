package dev.paciocs.tratto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Importazione di file condivisi da altre app (PDF e immagini) in una nota nuova o in coda a una esistente.
 * Il formato della nota non cambia: le pagine PDF restano vettoriali (pdfIndex) quando si può,
 * altrimenti diventano immagini (ImageItem) su pagine bianche, come le pagine scansionate.
 */
final class Importer {
    private Importer() {}

    public static final int SPACE_NONE = 0, SPACE_RIGHT = 1, SPACE_BOTTOM = 2, SPACE_BOTH = 3;
    public static final String[] SPACE_NAMES = {"Nessuno", "A destra", "In basso", "A destra e in basso"};

    /** Larghezza in pixel delle pagine PDF trasformate in immagine (sotto i 2048 del caricamento nell'editor). */
    private static final int RASTER_WIDTH = 1440;

    /** Un file da importare, già copiato nella cache. */
    static final class Source {
        File file;
        String name;
        boolean pdf;
        int pages = 1;
    }

    interface Progress { void step(int done, int total); }

    /** true se il file comincia con "%PDF". */
    static boolean isPdf(File f) {
        byte[] head = new byte[5];
        try (InputStream in = new FileInputStream(f)) {
            int n = in.read(head);
            if (n < 4) return false;
        } catch (IOException e) { return false; }
        // a volte c'è qualche byte prima dell'intestazione: basta che compaia all'inizio
        String s = new String(head, java.nio.charset.StandardCharsets.ISO_8859_1);
        return s.startsWith("%PDF") || s.startsWith("\n%PDF") || s.startsWith("\r%PD");
    }

    static int pdfPageCount(File f) {
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(pfd)) {
            return r.getPageCount();
        } catch (Exception e) { return 0; }
    }

    /** Dimensioni dell'immagine già girata secondo l'EXIF, come la mostra PdfTools.loadImage. null se non è un'immagine. */
    static int[] imageSize(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int w = o.outWidth, h = o.outHeight;
        try {
            int or = new ExifInterface(f.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (or == ExifInterface.ORIENTATION_ROTATE_90 || or == ExifInterface.ORIENTATION_ROTATE_270
                    || or == ExifInterface.ORIENTATION_TRANSPOSE || or == ExifInterface.ORIENTATION_TRANSVERSE) {
                int t = w; w = h; h = t;
            }
        } catch (Exception ignored) {}
        return new int[]{w, h};
    }

    /** Pagina bianca con il contenuto (proporzioni cw:ch) in alto a sinistra e lo spazio per scrivere richiesto. */
    private static Page spacedPage(float cw, float ch, int space, ImageItem[] out) {
        boolean right = space == SPACE_RIGHT || space == SPACE_BOTH;
        boolean bottom = space == SPACE_BOTTOM || space == SPACE_BOTH;
        // la pagina resta larga come le altre (Page.WIDTH): con lo spazio a destra il contenuto occupa i due terzi
        float w = right ? Page.WIDTH * 2f / 3f : Page.WIDTH;
        float h = w * ch / Math.max(1f, cw);
        Page p = new Page();
        p.template = Templates.BLANK;
        p.paper = 0xFFFFFFFF;
        p.w = Page.WIDTH;
        p.h = h + (bottom ? Math.max(h * 0.5f, 400f) : 0f);
        ImageItem im = new ImageItem();
        im.x = 0; im.y = 0; im.w = w; im.h = h;
        out[0] = im;
        return p;
    }

    private static int countPages(List<Source> sources) {
        int n = 0;
        for (Source s : sources) n += s.pdf ? Math.max(1, s.pages) : 1;
        return n;
    }

    /** Con un solo PDF, senza spazio aggiunto, si tiene il PDF vettoriale come sfondo delle pagine. */
    private static boolean vector(List<Source> sources, int space, Note target) {
        if (sources.size() != 1 || !sources.get(0).pdf || space != SPACE_NONE) return false;
        return target == null || (!target.hasPdf && !target.file("source.pdf").exists());
    }

    /** Pagine vettoriali: il PDF diventa source.pdf della nota e ogni pagina lo usa come sfondo. */
    private static ArrayList<Page> vectorPages(Note note, File pdf, Progress pr) throws IOException {
        File src = note.file("source.pdf");
        try (InputStream in = new FileInputStream(pdf)) { NoteStore.copyStream(in, src); }
        ArrayList<Page> pages = new ArrayList<>();
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(pfd)) {
            int count = r.getPageCount();
            if (count <= 0) throw new IOException("Il PDF non contiene pagine");
            for (int i = 0; i < count; i++) {
                int pw, ph;
                try (PdfRenderer.Page p = r.openPage(i)) { pw = p.getWidth(); ph = p.getHeight(); }
                Page pg = new Page();
                pg.w = Page.WIDTH;
                pg.h = pw > 0 ? Page.WIDTH * ph / (float) pw : 1414f;
                pg.pdfIndex = i;
                pg.template = Templates.BLANK;
                pg.paper = 0xFFFFFFFF;
                pages.add(pg);
                if (pr != null) pr.step(i + 1, count);
            }
        }
        return pages;
    }

    /** Pagine con immagini: ogni immagine e ogni pagina PDF (trasformata in immagine) su una pagina sua. */
    private static ArrayList<Page> imagePages(Note note, List<Source> sources, int space, Progress pr, List<String> created) throws IOException {
        ArrayList<Page> pages = new ArrayList<>();
        int total = countPages(sources), done = 0;
        ImageItem[] im = new ImageItem[1];
        for (Source s : sources) {
            if (s.pdf) {
                try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(s.file, ParcelFileDescriptor.MODE_READ_ONLY);
                     PdfRenderer r = new PdfRenderer(pfd)) {
                    int count = r.getPageCount();
                    for (int i = 0; i < count; i++) {
                        Bitmap b = PdfTools.renderPdfPage(r, i, RASTER_WIDTH);
                        if (b == null) continue;
                        String name = "pdf_" + UUID.randomUUID() + ".jpg";
                        if (created != null) created.add(name);
                        try (FileOutputStream out = new FileOutputStream(note.file(name))) {
                            b.compress(Bitmap.CompressFormat.JPEG, 90, out);
                        }
                        Page p = spacedPage(b.getWidth(), b.getHeight(), space, im);
                        b.recycle();
                        im[0].file = name;
                        p.items.add(im[0]);
                        pages.add(p);
                        if (pr != null) pr.step(++done, total);
                    }
                }
            } else {
                int[] size = imageSize(s.file);
                if (size == null) { if (pr != null) pr.step(++done, total); continue; }
                String name = "img_" + UUID.randomUUID() + ".jpg";
                if (created != null) created.add(name);
                try (InputStream in = new FileInputStream(s.file)) { NoteStore.copyStream(in, note.file(name)); }
                Page p = spacedPage(size[0], size[1], space, im);
                im[0].file = name;
                p.items.add(im[0]);
                pages.add(p);
                if (pr != null) pr.step(++done, total);
            }
        }
        if (pages.isEmpty()) throw new IOException("Nessuna pagina da importare");
        return pages;
    }

    /** Nuova nota con i file importati. */
    static Note toNewNote(Context ctx, NoteStore store, List<Source> sources, String title, String subjectId,
                          int space, Progress pr) throws Exception {
        if (title == null || title.trim().isEmpty()) title = "Senza titolo";
        Note note = store.create(title.trim(), subjectId);
        try {
            boolean vec = vector(sources, space, null);
            note.pages = vec ? vectorPages(note, sources.get(0).file, pr) : imagePages(note, sources, space, pr, null);
            note.pageCount = note.pages.size();
            note.hasPdf = vec;
            note.template = Templates.BLANK;
            note.paper = 0xFFFFFFFF;
            store.save(note);
            thumbnail(note);
            return note;
        } catch (Exception e) {
            store.delete(note);
            throw e;
        }
    }

    /** Aggiunge in fondo alla nota le pagine dei file importati. */
    static Note appendTo(Context ctx, NoteStore store, String noteId, List<Source> sources, int space, Progress pr) throws Exception {
        Note note = store.load(noteId);
        if (note.whiteboard) throw new IOException("Le lavagne non hanno pagine");
        boolean vec = vector(sources, space, note);
        ArrayList<String> added = new ArrayList<>();
        try {
            ArrayList<Page> pages;
            if (vec) {
                // la nota non aveva un PDF: diventa la sua sorgente, le pagine già scritte restano com'erano
                added.add("source.pdf");
                pages = vectorPages(note, sources.get(0).file, pr);
            } else {
                pages = imagePages(note, sources, space, pr, added);
            }
            boolean wasEmpty = note.pages.isEmpty();
            note.pages.addAll(pages);
            note.pageCount = note.pages.size();
            if (vec) note.hasPdf = true;
            note.modified = System.currentTimeMillis();
            store.save(note);
            if (wasEmpty) thumbnail(note);
            return note;
        } catch (Exception e) {
            // niente file orfani nella cartella della nota
            for (String f : added) note.file(f).delete();
            throw e;
        }
    }

    private static void thumbnail(Note note) {
        try {
            Bitmap t = PdfTools.renderThumbnail(note);
            if (t != null) { PdfTools.saveThumbnail(note, t); t.recycle(); }
        } catch (Throwable e) { e.printStackTrace(); }
    }
}
