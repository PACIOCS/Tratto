package dev.paciocs.tratto;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Dispensa in PDF (A4) da un testo Markdown dell'assistente: titolo, sezioni, elenchi, riquadri
 * «da ricordare», tabelle, numeri di pagina. Impaginata a blocchi: i titoli non restano soli in fondo
 * alla pagina e i paragrafi lunghi continuano nella pagina dopo.
 */
final class StudyPdf {
    private StudyPdf() {}

    private static final int W = 595, H = 842, M = 56, TOP = 56, BOTTOM = 64;
    private static final int INK = 0xFF1B1B1F, MUTED = 0xFF6C6C72, ACCENT = 0xFF1E63C4, SOFT = 0xFFEEF3FC, LINE = 0xFFD9DCE3;
    private static final float BODY = 11f;

    /** Un pezzo di pagina: testo impaginato con il suo stile. */
    private static final class Block {
        StaticLayout layout;
        float indent, spaceBefore, spaceAfter;
        boolean heading, callout, rule;
        String bullet;          // "•" o "1." ecc.
        List<String[]> table;   // righe di una tabella
        float[] tableHeights;
    }

    static void write(String title, String markdown, OutputStream out) throws Exception {
        String md = markdown == null ? "" : markdown.replace("\r", "").trim();
        // il primo titolo «# …» diventa il titolo della dispensa
        if (md.startsWith("# ")) {
            int nl = md.indexOf('\n');
            String t = (nl < 0 ? md.substring(2) : md.substring(2, nl)).trim();
            if (!t.isEmpty()) title = t;
            md = nl < 0 ? "" : md.substring(nl + 1).trim();
        }
        List<Block> blocks = parse(md, W - 2 * M);
        PdfDocument doc = new PdfDocument();
        try {
            int pageNo = 0;
            PdfDocument.Page page = null;
            Canvas c = null;
            float y = 0;
            String date = new SimpleDateFormat("d MMMM yyyy", Locale.ITALIAN).format(new Date());

            // prima pagina: intestazione
            page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pageNo).create());
            c = page.getCanvas();
            y = TOP;
            TextPaint tp = paint(24, INK, true);
            StaticLayout tl = layout(title, tp, W - 2 * M, 1.1f);
            c.save(); c.translate(M, y); tl.draw(c); c.restore();
            y += tl.getHeight() + 8;
            TextPaint sp = paint(10, MUTED, false);
            c.drawText(date, M, y + 10, sp);
            y += 20;
            Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
            bar.setColor(ACCENT);
            c.drawRect(M, y, M + 48, y + 3, bar);
            y += 24;

            for (int bi = 0; bi < blocks.size(); bi++) {
                Block b = blocks.get(bi);
                float need = b.spaceBefore + firstChunk(b);
                // un titolo porta con sé almeno l'inizio del blocco che segue
                if (b.heading && bi + 1 < blocks.size()) need += blocks.get(bi + 1).spaceBefore + firstChunk(blocks.get(bi + 1));
                if (y + need > H - BOTTOM && y > TOP + 1) {
                    footer(c, title, pageNo);
                    doc.finishPage(page);
                    page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pageNo).create());
                    c = page.getCanvas();
                    y = TOP;
                } else if (y > TOP + 1) {
                    y += b.spaceBefore;
                }
                if (b.rule) {
                    Paint p = new Paint(); p.setColor(LINE);
                    c.drawRect(M, y, W - M, y + 1, p);
                    y += 1 + b.spaceAfter;
                    continue;
                }
                if (b.table != null) {
                    // tabella: riga per riga, con la riga di intestazione ripetuta se va a capo pagina
                    float x0 = M + b.indent;
                    int cols = b.table.get(0).length;
                    float cw = (W - M - x0) / cols;
                    for (int r = 0; r < b.table.size(); r++) {
                        float rh = b.tableHeights[r];
                        if (y + rh > H - BOTTOM) {
                            footer(c, title, pageNo);
                            doc.finishPage(page);
                            page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pageNo).create());
                            c = page.getCanvas();
                            y = TOP;
                        }
                        Paint fill = new Paint(); fill.setColor(r == 0 ? SOFT : 0xFFFFFFFF);
                        c.drawRect(x0, y, W - M, y + rh, fill);
                        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG); stroke.setStyle(Paint.Style.STROKE); stroke.setColor(LINE); stroke.setStrokeWidth(0.8f);
                        for (int k = 0; k < cols; k++) {
                            c.drawRect(x0 + k * cw, y, x0 + (k + 1) * cw, y + rh, stroke);
                            String cell = k < b.table.get(r).length ? b.table.get(r)[k] : "";
                            StaticLayout cl = layout(inline(cell), paint(10, INK, r == 0), (int) cw - 12, 1.25f);
                            c.save(); c.translate(x0 + k * cw + 6, y + 5); cl.draw(c); c.restore();
                        }
                        y += rh;
                    }
                    y += b.spaceAfter;
                    continue;
                }
                // testo: le righe che non ci stanno passano alla pagina dopo
                StaticLayout l = b.layout;
                int line = 0;
                while (line < l.getLineCount()) {
                    float room = H - BOTTOM - y - (b.callout ? 20 : 0);
                    int last = line;
                    int top = l.getLineTop(line);
                    while (last < l.getLineCount() && l.getLineBottom(last) - top <= room) last++;
                    if (last == line) {
                        footer(c, title, pageNo);
                        doc.finishPage(page);
                        page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pageNo).create());
                        c = page.getCanvas();
                        y = TOP;
                        continue;
                    }
                    float h = l.getLineBottom(last - 1) - top;
                    float x = M + b.indent;
                    if (b.callout) {
                        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG); f.setColor(SOFT);
                        c.drawRoundRect(new RectF(x, y, W - M, y + h + 20), 8, 8, f);
                        Paint s = new Paint(); s.setColor(ACCENT);
                        c.drawRect(x, y, x + 3, y + h + 20, s);
                        x += 14;
                        y += 10;
                    }
                    if (b.bullet != null && line == 0) {
                        TextPaint bp = paint(BODY, ACCENT, true);
                        c.drawText(b.bullet, x - 14 - (b.bullet.length() > 1 ? 6 : 0), y + l.getLineBaseline(0) - top, bp);
                    }
                    c.save();
                    c.translate(x, y - top);
                    c.clipRect(0, top, W, l.getLineBottom(last - 1));
                    l.draw(c);
                    c.restore();
                    y += h + (b.callout ? 10 : 0);
                    line = last;
                    if (line < l.getLineCount()) {
                        footer(c, title, pageNo);
                        doc.finishPage(page);
                        page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, ++pageNo).create());
                        c = page.getCanvas();
                        y = TOP;
                    }
                }
                y += b.spaceAfter;
            }
            footer(c, title, pageNo);
            doc.finishPage(page);
            doc.writeTo(out);
        } finally {
            doc.close();
        }
    }

    private static float firstChunk(Block b) {
        if (b.rule) return 1;
        if (b.table != null) return b.tableHeights[0] + (b.tableHeights.length > 1 ? b.tableHeights[1] : 0);
        StaticLayout l = b.layout;
        int n = Math.min(l.getLineCount(), b.heading ? l.getLineCount() : 2);
        return l.getLineBottom(n - 1) + (b.callout ? 20 : 0);
    }

    private static void footer(Canvas c, String title, int n) {
        TextPaint p = paint(8.5f, MUTED, false);
        String t = title.length() > 70 ? title.substring(0, 69) + "…" : title;
        c.drawText(t, M, H - 32, p);
        String num = String.valueOf(n);
        c.drawText(num, W - M - p.measureText(num), H - 32, p);
        Paint l = new Paint(); l.setColor(LINE);
        c.drawRect(M, H - 46, W - M, H - 45.5f, l);
    }

    // ---------------------------------------------------------------- Markdown → blocchi

    private static List<Block> parse(String md, int width) {
        List<Block> out = new ArrayList<>();
        String[] lines = md.split("\n", -1);
        StringBuilder para = new StringBuilder();
        int i = 0;
        while (i <= lines.length) {
            String raw = i < lines.length ? lines[i] : "";
            String t = raw.trim();
            boolean special = i == lines.length || t.isEmpty() || t.startsWith("#") || t.startsWith(">") || t.startsWith("|")
                    || t.matches("^([-*•+]|\\d+[.)])\\s+.*") || t.matches("^(-{3,}|\\*{3,}|_{3,})$") || t.startsWith("```");
            if (special && para.length() > 0) {
                out.add(text(inline(para.toString().trim()), BODY, INK, false, 0, 4, 6, width));
                para.setLength(0);
            }
            if (i == lines.length) break;
            if (t.isEmpty() || t.startsWith("```")) { i++; continue; }
            if (t.matches("^(-{3,}|\\*{3,}|_{3,})$")) {
                Block b = new Block(); b.rule = true; b.spaceBefore = 8; b.spaceAfter = 10; out.add(b);
                i++; continue;
            }
            if (t.startsWith("#")) {
                int lvl = 0;
                while (lvl < t.length() && t.charAt(lvl) == '#') lvl++;
                String h = t.substring(lvl).trim();
                Block b = lvl <= 2
                        ? text(inline(h), 16, ACCENT, true, 0, 18, 6, width)
                        : text(inline(h), 12.5f, INK, true, 0, 12, 4, width);
                b.heading = true;
                out.add(b);
                i++; continue;
            }
            if (t.startsWith(">")) {
                StringBuilder q = new StringBuilder();
                while (i < lines.length && lines[i].trim().startsWith(">")) {
                    q.append(lines[i].trim().replaceFirst("^>\\s?", "")).append('\n');
                    i++;
                }
                Block b = text(inline(q.toString().trim()), BODY, INK, false, 0, 8, 10, width - 28);
                b.callout = true;
                out.add(b);
                continue;
            }
            if (t.startsWith("|")) {
                List<String[]> rows = new ArrayList<>();
                while (i < lines.length && lines[i].trim().startsWith("|")) {
                    String r = lines[i].trim();
                    i++;
                    if (r.matches("^\\|?\\s*:?-{2,}.*")) continue;   // riga di separazione
                    r = r.replaceAll("^\\|", "").replaceAll("\\|$", "");
                    String[] cells = r.split("\\|", -1);
                    for (int k = 0; k < cells.length; k++) cells[k] = cells[k].trim();
                    rows.add(cells);
                }
                if (!rows.isEmpty()) {
                    int cols = 0;
                    for (String[] r : rows) cols = Math.max(cols, r.length);
                    Block b = new Block();
                    b.table = new ArrayList<>();
                    for (String[] r : rows) {
                        String[] full = new String[cols];
                        for (int k = 0; k < cols; k++) full[k] = k < r.length ? r[k] : "";
                        b.table.add(full);
                    }
                    float cw = (float) width / cols;
                    b.tableHeights = new float[b.table.size()];
                    for (int r = 0; r < b.table.size(); r++) {
                        float hmax = 0;
                        for (int k = 0; k < cols; k++)
                            hmax = Math.max(hmax, layout(inline(b.table.get(r)[k]), paint(10, INK, r == 0), (int) cw - 12, 1.25f).getHeight());
                        b.tableHeights[r] = hmax + 10;
                    }
                    b.spaceBefore = 8; b.spaceAfter = 10;
                    out.add(b);
                }
                continue;
            }
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\s*)([-*•+]|\\d+[.)])\\s+(.*)$").matcher(raw);
            if (m.matches()) {
                int depth = Math.min(3, m.group(1).replace("\t", "    ").length() / 2);
                String mark = m.group(2).matches("\\d+[.)]") ? m.group(2).replace(")", ".") : (depth == 0 ? "•" : "–");
                Block b = text(inline(m.group(3).trim()), BODY, INK, false, 18 + depth * 16, 2, 2, width - 18 - depth * 16);
                b.bullet = mark;
                out.add(b);
                i++; continue;
            }
            para.append(t).append(' ');
            i++;
        }
        return out;
    }

    private static Block text(CharSequence s, float size, int color, boolean bold, float indent, float before, float after, int width) {
        Block b = new Block();
        b.layout = layout(s, paint(size, color, bold), width, bold ? 1.15f : 1.35f);
        b.indent = indent;
        b.spaceBefore = before;
        b.spaceAfter = after;
        return b;
    }

    /** Grassetto, corsivo e codice dentro una riga (con il motore Markdown dell'app). */
    private static CharSequence inline(String s) {
        CharSequence r = Markdown.render(s, INK, MUTED, 0xFFEFEFF2, 1f);
        SpannableStringBuilder b = new SpannableStringBuilder(r);
        while (b.length() > 0 && b.charAt(b.length() - 1) == '\n') b.delete(b.length() - 1, b.length());
        return b;
    }

    private static TextPaint paint(float size, int color, boolean bold) {
        TextPaint p = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
        p.setTextSize(size);
        p.setColor(color);
        p.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return p;
    }

    private static StaticLayout layout(CharSequence s, TextPaint p, int width, float spacing) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), p, Math.max(10, width))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0, spacing)
                .setIncludePad(false)
                .build();
    }
}
