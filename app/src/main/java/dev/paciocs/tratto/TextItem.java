package dev.paciocs.tratto;

import android.graphics.Matrix;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.util.ArrayList;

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

    // ------------------------------------------------------------ formattazione di una parte del testo
    /** Tipi di pezzo: i bit di stile (BOLD…HIGHLIGHT) più colore e grandezza. */
    public static final int RUN_COLOR = 32, RUN_SIZE = 64;

    /** Formattazione di un pezzo di testo [start, end): kind = un bit di stile, RUN_COLOR o RUN_SIZE. */
    public static final class Run {
        public int start, end, kind;
        /** Colore ARGB per RUN_COLOR, Float.floatToIntBits(fattore) per RUN_SIZE. */
        public int value;
        public Run(int start, int end, int kind, int value) { this.start = start; this.end = end; this.kind = kind; this.value = value; }
        public boolean same(Run o) { return start == o.start && end == o.end && kind == o.kind && value == o.value; }
    }

    /** Pezzi formattati a parte (in più rispetto allo stile di tutta la casella). */
    public ArrayList<Run> runs = new ArrayList<>();
    private int runsVersion, layoutRunsVersion = -1;

    public void setRuns(java.util.List<Run> r) {
        runs = new ArrayList<>();
        for (Run x : r) runs.add(new Run(x.start, x.end, x.kind, x.value));
        runsVersion++;
    }

    public boolean sameRuns(TextItem o) {
        if (runs.size() != o.runs.size()) return false;
        for (int i = 0; i < runs.size(); i++) if (!runs.get(i).same(o.runs.get(i))) return false;
        return true;
    }

    /**
     * Span che disegna un pezzo formattato. Una sola classe per tutti i tipi, così si riconosce
     * tra gli span che la tastiera aggiunge da sola (sottolineature di composizione ecc.).
     * shown: colore da mostrare nell'editor; -1 = colore adattivo del Renderer (sulle carte scure).
     */
    public static final class RunSpan extends android.text.style.MetricAffectingSpan {
        public final int kind, value, shown;
        public RunSpan(int kind, int value, int shown) { this.kind = kind; this.value = value; this.shown = shown; }
        public float factor() { return Float.intBitsToFloat(value); }

        @Override public void updateMeasureState(TextPaint tp) { measure(tp); }

        @Override public void updateDrawState(TextPaint tp) {
            measure(tp);
            switch (kind) {
                case UNDERLINE: tp.setUnderlineText(true); break;
                case STRIKE: tp.setStrikeThruText(true); break;
                case HIGHLIGHT: tp.bgColor = HIGHLIGHT_COLOR; break;
                case RUN_COLOR: tp.setColor(shown == -1 ? Renderer.ink(value) : shown); break;
            }
        }

        private void measure(TextPaint tp) {
            if (kind == BOLD || kind == ITALIC) {
                android.graphics.Typeface old = tp.getTypeface();
                int want = (old == null ? 0 : old.getStyle()) | (kind == BOLD ? android.graphics.Typeface.BOLD : android.graphics.Typeface.ITALIC);
                android.graphics.Typeface tf = old == null ? android.graphics.Typeface.defaultFromStyle(want) : android.graphics.Typeface.create(old, want);
                int fake = want & ~tf.getStyle();
                if ((fake & android.graphics.Typeface.BOLD) != 0) tp.setFakeBoldText(true);
                if ((fake & android.graphics.Typeface.ITALIC) != 0) tp.setTextSkewX(-0.25f);
                tp.setTypeface(tf);
            } else if (kind == RUN_SIZE) {
                float f = factor();
                if (f > 0.05f && f < 20f) tp.setTextSize(tp.getTextSize() * f);
            }
        }
    }

    /** Testo con i pezzi formattati; shownColor converte i colori per l'editor (null = adattivo). */
    public CharSequence styledText(java.util.function.IntUnaryOperator shownColor) {
        if (runs.isEmpty()) return text;
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(text);
        int len = text.length();
        for (Run r : runs) {
            int a = Math.max(0, Math.min(len, r.start)), b = Math.max(0, Math.min(len, r.end));
            if (b <= a) continue;
            int shown = r.kind == RUN_COLOR && shownColor != null ? shownColor.applyAsInt(r.value) : -1;
            sb.setSpan(new RunSpan(r.kind, r.value, shown), a, b, android.text.Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
        }
        return sb;
    }

    /** Legge i pezzi formattati da un testo con RunSpan (quello dell'editor). */
    public static ArrayList<Run> runsOf(android.text.Spanned s) {
        ArrayList<Run> out = new ArrayList<>();
        RunSpan[] sp = s.getSpans(0, s.length(), RunSpan.class);
        for (RunSpan r : sp) {
            int a = s.getSpanStart(r), b = s.getSpanEnd(r);
            if (b > a) out.add(new Run(a, b, r.kind, r.value));
        }
        java.util.Collections.sort(out, (x, y) -> x.start != y.start ? Integer.compare(x.start, y.start) : Integer.compare(x.kind, y.kind));
        return out;
    }
    /** Se > 0 il testo segue le righe del foglio con questo passo (unità pagina). */
    public float lineStep = 0;
    private float layoutStep = -1;

    private StaticLayout layout;
    private float layoutSize, layoutW;
    private String layoutText;
    private int layoutColor;

    @Override public int type() { return TYPE_TEXT; }

    public StaticLayout layout() {
        if (layout == null || layoutSize != size || layoutW != w || !text.equals(layoutText) || layoutColor != color || layoutStyle != style || layoutStep != lineStep
                || layoutRunsVersion != runsVersion) {
            TextPaint tp = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
            tp.setTextSize(size);
            tp.setColor(color);
            tp.setTypeface(typeface(style));
            tp.setUnderlineText((style & UNDERLINE) != 0);
            tp.setStrikeThruText((style & STRIKE) != 0);
            layoutStyle = style;
            CharSequence cs = styledText(null);
            StaticLayout.Builder b = StaticLayout.Builder.obtain(cs, 0, cs.length(), tp, Math.max(10, (int) w))
                    .setAlignment(align() == 1 ? Layout.Alignment.ALIGN_CENTER : align() == 2 ? Layout.Alignment.ALIGN_OPPOSITE : Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(lineStep <= 0);
            if (lineStep > 0) b.setLineSpacing(lineExtra(tp), 1f);
            layout = b.build();
            layoutStep = lineStep;
            layoutRunsVersion = runsVersion;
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
        setRuns(t.runs);
    }

    @Override public void transform(Matrix m, float scale) {
        float[] p = {x, y};
        m.mapPoints(p);
        x = p[0]; y = p[1];
        w *= scale; size *= scale;
        if (Math.abs(scale - 1f) > 1e-3) lineStep = 0;
    }
}
