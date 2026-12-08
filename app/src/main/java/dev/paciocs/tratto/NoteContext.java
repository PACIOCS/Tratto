package dev.paciocs.tratto;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Prepara una nota per Gemini: ogni pagina diventa un'immagine JPEG (così si legge anche la scrittura a mano
 * e lo sfondo PDF), e il testo scritto da tastiera viene aggiunto come testo.
 */
public final class NoteContext {
    private NoteContext() {}

    /** Pagine inviate al massimo in una richiesta (oltre, le immagini diventano troppo pesanti). */
    public static final int MAX_PAGES = 40;
    private static final int WIDTH = 1100;

    public static final class Pages {
        public final List<String> jpegBase64 = new ArrayList<>();
        public String typedText = "";
        public int from, to;
        public boolean truncated;
    }

    /** Pagine from..to (comprese, da 0). Da chiamare fuori dal thread principale. */
    public static Pages render(Note note, int from, int to) {
        Pages out = new Pages();
        if (note.pages == null || note.pages.isEmpty()) return out;
        from = Math.max(0, Math.min(from, note.pages.size() - 1));
        to = Math.max(from, Math.min(to, note.pages.size() - 1));
        if (to - from + 1 > MAX_PAGES) { to = from + MAX_PAGES - 1; out.truncated = true; }
        out.from = from;
        out.to = to;
        PdfRenderer pdf = note.hasPdf ? PdfTools.openSource(note) : null;
        StringBuilder typed = new StringBuilder();
        try {
            for (int i = from; i <= to; i++) {
                Page p = note.pages.get(i);
                Bitmap b = note.whiteboard ? renderWhiteboard(note, p) : renderPage(note, p, pdf);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 78, bos);
                b.recycle();
                out.jpegBase64.add(Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP));
                StringBuilder pt = new StringBuilder();
                for (Item it : p.items) if (it instanceof TextItem) {
                    String s = ((TextItem) it).text.trim();
                    if (!s.isEmpty()) pt.append(s).append('\n');
                }
                if (pt.length() > 0) typed.append("[Pagina ").append(i + 1).append("]\n").append(pt);
            }
        } finally {
            if (pdf != null) try { pdf.close(); } catch (Exception ignored) { }
        }
        out.typedText = typed.toString();
        return out;
    }

    private static Bitmap renderPage(Note note, Page p, PdfRenderer pdf) {
        int w = WIDTH, h = Math.max(1, Math.round(w * p.h / p.w));
        if (h > w * 3) h = w * 3; // pagine lunghe: basta la parte alta in buona risoluzione
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(w / p.w, w / p.w);
        Bitmap bg = (p.pdfIndex >= 0 && pdf != null) ? PdfTools.renderPdfPage(pdf, p.pdfIndex, w) : null;
        synchronized (p) { Renderer.drawPage(c, p, bg, f -> PdfTools.loadImage(note.file(f), 1200), null); }
        if (bg != null) bg.recycle();
        return b;
    }

    /** Lavagna: solo la zona scritta. */
    private static Bitmap renderWhiteboard(Note note, Page p) {
        RectF area = null;
        for (Item it : p.items) { if (area == null) area = new RectF(it.bounds()); else area.union(it.bounds()); }
        if (area == null) area = new RectF(p.w / 2 - 500, p.h / 2 - 700, p.w / 2 + 500, p.h / 2 + 700);
        area.inset(-60, -60);
        float sc = Math.min(1.6f, 1600f / Math.max(area.width(), area.height()));
        Bitmap b = Bitmap.createBitmap(Math.max(1, (int) (area.width() * sc)), Math.max(1, (int) (area.height() * sc)), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(sc, sc);
        c.translate(-area.left, -area.top);
        Paint bgp = new Paint();
        bgp.setColor(p.paper);
        c.drawRect(area, bgp);
        Templates.drawRegion(c, p.template, p.paper, area);
        synchronized (p) { Renderer.drawItems(c, p, f -> PdfTools.loadImage(note.file(f), 1200), null); }
        return b;
    }

    /** Aggiunge le pagine al turno: prima una riga che le descrive, poi le immagini, poi il testo digitato. */
    public static void addTo(Gemini.Turn t, Note note, Pages pages) {
        String range = pages.from == pages.to ? "la pagina " + (pages.from + 1) : "le pagine da " + (pages.from + 1) + " a " + (pages.to + 1);
        t.text("Materiale di studio: nota «" + note.title + "», " + range + " (immagini qui sotto, una per pagina, "
                + "con scrittura a mano, disegni ed eventuale PDF di sfondo).");
        for (String jpg : pages.jpegBase64) t.inline("image/jpeg", jpg);
        if (!pages.typedText.isEmpty()) t.text("Testo scritto da tastiera nelle stesse pagine:\n" + pages.typedText);
    }
}
