package dev.paciocs.tratto;

import android.graphics.Matrix;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

public class TextItem extends Item {
    public float x, y, w = 500, size = 28;
    public int color = 0xFF1B1B1F;
    public String text = "";
    public static final int BOLD = 1, ITALIC = 2, UNDERLINE = 4, STRIKE = 8, HIGHLIGHT = 16;
    /** Allineamento nei bit 12-13: 0 sinistra, 1 centro, 2 destra. */
    public static final int ALIGN_SHIFT = 12, ALIGN_MASK = 3 << 12, FONT_MASK = 0xF00;
    public static final int HIGHLIGHT_COLOR = 0x66FFD54A;
    public int align() { return (style >> ALIGN_SHIFT) & 3; }
    public static final String[] FONT_NAMES = {"Sans", "Serif", "Mono", "Corsivo", "Condensato"};
    /** bit 0-2: grassetto/corsivo/sottolineato, bit 8-11: font. */
    public int style = 0;
    private int layoutStyle = -1;

    public int font() { return (style >> 8) & 15; }

    public static android.graphics.Typeface typeface(int style) {
        android.graphics.Typeface base;
        switch ((style >> 8) & 15) {
            case 1: base = android.graphics.Typeface.SERIF; break;
            case 2: base = android.graphics.Typeface.MONOSPACE; break;
            case 3: base = android.graphics.Typeface.create("cursive", android.graphics.Typeface.NORMAL); break;
            case 4: base = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL); break;
            default: base = android.graphics.Typeface.SANS_SERIF;
        }
        int ts = ((style & BOLD) != 0 ? android.graphics.Typeface.BOLD : 0) | ((style & ITALIC) != 0 ? android.graphics.Typeface.ITALIC : 0);
        return android.graphics.Typeface.create(base, ts);
    }
    public boolean hidden = false;
    /** Se > 0 il testo segue le righe del foglio con questo passo (unità pagina). */
    public float lineStep = 0;
    private float layoutStep = -1;

    private StaticLayout layout;
    private float layoutSize, layoutW;
    private String layoutText;
    private int layoutColor;

    @Override public int type() { return TYPE_TEXT; }

    public StaticLayout layout() {
        if (layout == null || layoutSize != size || layoutW != w || !text.equals(layoutText) || layoutColor != color || layoutStyle != style || layoutStep != lineStep) {
            TextPaint tp = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
            tp.setTextSize(size);
            tp.setColor(color);
            tp.setTypeface(typeface(style));
            tp.setUnderlineText((style & UNDERLINE) != 0);
            tp.setStrikeThruText((style & STRIKE) != 0);
            layoutStyle = style;
            StaticLayout.Builder b = StaticLayout.Builder.obtain(text, 0, text.length(), tp, Math.max(10, (int) w))
                    .setAlignment(align() == 1 ? Layout.Alignment.ALIGN_CENTER : align() == 2 ? Layout.Alignment.ALIGN_OPPOSITE : Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(lineStep <= 0);
            if (lineStep > 0) b.setLineSpacing(lineExtra(tp), 1f);
            layout = b.build();
            layoutStep = lineStep;
            layoutSize = size; layoutW = w; layoutText = text; layoutColor = color;
        }
        return layout;
    }

    /** Spazio aggiuntivo tra le righe perché l'interlinea coincida con le righe del foglio. */
    public float lineExtra(android.graphics.Paint p) {
        android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
        return lineStep - (fm.descent - fm.ascent);
    }

    /** Distanza tra il bordo superiore della casella e la prima linea di base. */
    public float firstBaseline() {
        TextPaint tp = new TextPaint();
        tp.setTextSize(size);
        tp.setTypeface(typeface(style));
        return -tp.getFontMetrics().ascent;
    }

    /** Quante righe del foglio servono per una riga di testo di questa grandezza. */
    public static int linesFor(float size, float step) { return Math.max(1, (int) Math.ceil(size / (step * 0.78f))); }

    /** Porta la casella sulla riga più vicina del foglio, con l'interlinea pari alle righe. */
    public void snapToLines(float top, float step) {
        lineStep = step * linesFor(size, step);
        float base = y + firstBaseline();
        float k = Math.max(0, Math.round((base - top) / step));
        float lineY = top + k * step;
        y = lineY - step * 0.12f - firstBaseline();
    }

    @Override public RectF bounds() {
        return new RectF(x, y, x + w, y + Math.max(size * 1.2f, layout().getHeight()));
    }

    @Override public Item copy() {
        TextItem t = new TextItem();
        t.restoreFrom(this);
        return t;
    }

    @Override public void restoreFrom(Item o) {
        TextItem t = (TextItem) o;
        x = t.x; y = t.y; w = t.w; size = t.size; color = t.color; text = t.text; style = t.style; lineStep = t.lineStep;
    }

    @Override public void transform(Matrix m, float scale) {
        float[] p = {x, y};
        m.mapPoints(p);
        x = p[0]; y = p[1];
        w *= scale; size *= scale;
        if (Math.abs(scale - 1f) > 1e-3) lineStep = 0;
    }
}
