package dev.paciocs.tratto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Scelta di modello, colore carta e (facoltativo) formato pagina, con anteprime per categoria.
 * Non scorre da sola in verticale: chi la mette in una finestra la avvolge in uno ScrollView.
 */
public class PaperPicker extends LinearLayout {
    private int template, paper, sizeIndex, category;
    private Runnable onChange;
    /** Lavagna infinita: solo i modelli che si ripetono all'infinito (gli altri non si possono applicare). */
    private final boolean tileableOnly;

    private final LinearLayout catRow, swatchRow, sizeRow;
    private final CardGrid grid;
    /** Anteprime già disegnate, per chiave modello/carta/formato/dimensione. */
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    public PaperPicker(Context c, int template, int paper, int sizeIndex, boolean showSizes) {
        this(c, template, paper, sizeIndex, showSizes, false);
    }

    public PaperPicker(Context c, int template, int paper, int sizeIndex, boolean showSizes, boolean tileableOnly) {
        super(c);
        this.tileableOnly = tileableOnly;
        if (tileableOnly && !Templates.isTileable(template)) template = Templates.BLANK;
        this.template = template;
        this.paper = paper;
        this.sizeIndex = Math.max(0, Math.min(Page.SIZES.length - 1, sizeIndex));
        this.category = Templates.categoryOf(template, paper);
        if (presetsOf(category).length == 0) category = 0;
        setOrientation(VERTICAL);
        int pad = dp(20);
        setPadding(pad, dp(8), pad, dp(8));

        catRow = row();
        addView(hscroll(catRow), new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        grid = new CardGrid(c);
        LayoutParams gl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        gl.topMargin = dp(16);
        addView(grid, gl);

        addView(header("Carta"));
        swatchRow = row();
        addView(hscroll(swatchRow), new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        if (showSizes) {
            addView(header("Formato"));
            sizeRow = row();
            addView(hscroll(sizeRow), new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        } else {
            sizeRow = null;
        }

        buildCategories();
        buildCards();
        buildSwatches();
        buildSizes();
    }

    public int template() { return template; }
    public int paper() { return paper; }
    public int sizeIndex() { return sizeIndex; }
    public void setOnChange(Runnable r) { onChange = r; }

    private void changed() { if (onChange != null) onChange.run(); }

    // ------------------------------------------------------------------ costruzione

    private int dp(float v) { return Ui.dp(getContext(), v); }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(getContext());
        l.setOrientation(HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private HorizontalScrollView hscroll(View content) {
        HorizontalScrollView s = new HorizontalScrollView(getContext());
        s.setHorizontalScrollBarEnabled(false);
        s.setOverScrollMode(OVER_SCROLL_NEVER);
        s.setClipToPadding(false);
        s.addView(content);
        return s;
    }

    private TextView header(String s) {
        TextView t = Ui.text(getContext(), s, 13, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(20);
        lp.bottomMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView chip(String s, boolean on) {
        TextView t = Ui.text(getContext(), s, 14, on ? Ui.ACCENT : Ui.INK);
        t.setTypeface(on ? Ui.MEDIUM : android.graphics.Typeface.DEFAULT);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        t.setSingleLine(true);
        t.setBackground(on ? Ui.round(Ui.ACCENT_SOFT, dp(18)) : Ui.outline(0x00000000, Ui.LINE, dp(1), dp(18)));
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private void buildCategories() {
        catRow.removeAllViews();
        for (int i = 0; i < Templates.CATEGORIES.length; i++) {
            final int idx = i;
            if (presetsOf(i).length == 0) continue;
            TextView t = chip(Templates.CATEGORIES[i], i == category);
            t.setOnClickListener(v -> {
                if (category == idx) return;
                category = idx;
                buildCategories();
                buildCards();
            });
            catRow.addView(t);
        }
    }

    private void buildCards() {
        grid.removeAllViews();
        for (Templates.Preset p : presetsOf(category)) grid.addView(new Card(getContext(), p));
    }

    /** Preset di una categoria, filtrati per la lavagna infinita se serve. */
    private Templates.Preset[] presetsOf(int cat) {
        Templates.Preset[] all = Templates.presets(cat);
        if (!tileableOnly) return all;
        java.util.ArrayList<Templates.Preset> l = new java.util.ArrayList<>();
        for (Templates.Preset p : all) if (Templates.isTileable(p.template)) l.add(p);
        return l.toArray(new Templates.Preset[0]);
    }

    private void refreshCards() {
        for (int i = 0; i < grid.getChildCount(); i++) ((Card) grid.getChildAt(i)).refresh();
    }

    private void buildSwatches() {
        swatchRow.removeAllViews();
        for (int i = 0; i < Templates.PAPERS.length; i++) {
            final int color = Templates.PAPERS[i];
            boolean on = color == paper;
            LinearLayout item = new LinearLayout(getContext());
            item.setOrientation(VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.addView(new Swatch(getContext(), color, on), new LayoutParams(dp(40), dp(40)));
            TextView n = Ui.text(getContext(), Templates.PAPER_NAMES[i], 11, on ? Ui.ACCENT : Ui.MUTED);
            n.setGravity(Gravity.CENTER);
            n.setMaxLines(2);
            n.setEllipsize(TextUtils.TruncateAt.END);
            LayoutParams nl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            nl.topMargin = dp(4);
            item.addView(n, nl);
            item.setContentDescription("Carta " + Templates.PAPER_NAMES[i]);
            item.setOnClickListener(v -> {
                if (paper == color) return;
                paper = color;
                buildSwatches();
                refreshCards();
                changed();
            });
            LayoutParams lp = new LayoutParams(dp(64), LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(4);
            swatchRow.addView(item, lp);
        }
    }

    private void buildSizes() {
        if (sizeRow == null) return;
        sizeRow.removeAllViews();
        for (int i = 0; i < Page.SIZE_NAMES.length; i++) {
            final int idx = i;
            TextView t = chip(Page.SIZE_NAMES[i], i == sizeIndex);
            t.setOnClickListener(v -> {
                if (sizeIndex == idx) return;
                sizeIndex = idx;
                buildSizes();
                for (int k = 0; k < grid.getChildCount(); k++) ((Card) grid.getChildAt(k)).preview.requestLayout();
                refreshCards();
                changed();
            });
            sizeRow.addView(t);
        }
    }

    private void pick(Templates.Preset p) {
        boolean paperChanged = p.paper != -1 && p.paper != paper;
        if (p.template == template && !paperChanged) return;
        template = p.template;
        if (paperChanged) {
            paper = p.paper;
            buildSwatches();
        }
        refreshCards();
        changed();
    }

    private boolean chosen(Templates.Preset p) {
        return p.template == template && (p.paper == -1 || p.paper == paper);
    }

    // ------------------------------------------------------------------ viste interne

    /** Griglia che sceglie il numero di colonne in base alla larghezza disponibile. */
    private final class CardGrid extends ViewGroup {
        private final int minCard = dp(104), gapX = dp(12), gapY = dp(16);
        private int cols = 3, cardW;

        CardGrid(Context c) { super(c); }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            if (MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED || w <= 0) w = dp(560);
            cols = Math.max(2, Math.min(8, (w + gapX) / (minCard + gapX)));
            cardW = (w - (cols - 1) * gapX) / cols;
            int cw = MeasureSpec.makeMeasureSpec(cardW, MeasureSpec.EXACTLY);
            int ch = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            int total = 0, rowH = 0, n = getChildCount();
            for (int i = 0; i < n; i++) {
                View v = getChildAt(i);
                v.measure(cw, ch);
                rowH = Math.max(rowH, v.getMeasuredHeight());
                if (i % cols == cols - 1 || i == n - 1) {
                    if (i >= cols) total += gapY;
                    total += rowH;
                    rowH = 0;
                }
            }
            setMeasuredDimension(w, total);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int y = 0, rowH = 0, n = getChildCount();
            for (int i = 0; i < n; i++) {
                View v = getChildAt(i);
                int col = i % cols;
                int x = col * (cardW + gapX);
                v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
                rowH = Math.max(rowH, v.getMeasuredHeight());
                if (col == cols - 1) { y += rowH + gapY; rowH = 0; }
            }
        }
    }

    /** Scheda: anteprima della pagina + nome. */
    private final class Card extends LinearLayout {
        final Templates.Preset preset;
        final Preview preview;
        final TextView name;

        Card(Context c, Templates.Preset p) {
            super(c);
            preset = p;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            preview = new Preview(c, p);
            addView(preview, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            name = Ui.text(c, p.name, 12, Ui.MUTED);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LayoutParams nl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            nl.topMargin = dp(6);
            addView(name, nl);
            setContentDescription(p.name);
            setOnClickListener(v -> pick(preset));
            refresh();
        }

        void refresh() {
            boolean on = chosen(preset);
            name.setTextColor(on ? Ui.ACCENT : Ui.MUTED);
            name.setTypeface(on ? Ui.MEDIUM : android.graphics.Typeface.DEFAULT);
            setSelected(on);
            preview.invalidate();
        }
    }

    /** Pagina in miniatura, disegnata una volta in una bitmap (al primo onDraw) e tenuta in cache. */
    private final class Preview extends View {
        final Templates.Preset preset;
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Preview(Context c, Templates.Preset p) {
            super(c);
            preset = p;
            border.setStyle(Paint.Style.STROKE);
        }

        private float[] pageSize() { return Page.SIZES[sizeIndex]; }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            if (MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED) w = dp(104);
            float[] s = pageSize();
            float aspect = Math.min(s[1] / s[0], 1.5f); // le pagine lunghe mostrano solo la parte alta
            setMeasuredDimension(w, Math.round(w * aspect));
        }

        private int paperColor() { return preset.paper != -1 ? preset.paper : paper; }

        private Bitmap bitmap(int bw, int bh) {
            int pc = paperColor();
            String key = preset.template + "/" + pc + "/" + sizeIndex + "/" + bw + "x" + bh;
            Bitmap b = cache.get(key);
            if (b != null) return b;
            float[] s = pageSize();
            float scale = bw / s[0];
            b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(pc);
            c.scale(scale, scale);
            // la pagina lunga viene tagliata: il bordo inferiore della cornice non si vede
            Templates.draw(c, preset.template, s[0], s[1], pc);
            Templates.drawFrame(c, s[0], s[1], pc);
            cache.put(key, b);
            return b;
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            boolean on = chosen(preset);
            float sw = on ? dp(2) : Math.max(1, dp(1));
            float rad = dp(6);
            Bitmap b = bitmap(w, h);
            bmpPaint.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            r.set(0, 0, w, h);
            canvas.drawRoundRect(r, rad, rad, bmpPaint);
            border.setStrokeWidth(sw);
            border.setColor(on ? Ui.ACCENT : Ui.LINE);
            r.inset(sw / 2f, sw / 2f);
            canvas.drawRoundRect(r, rad - sw / 2f, rad - sw / 2f, border);
        }
    }

    /** Pallino del colore carta; le lavagne hanno un filo marrone che richiama la cornice. */
    private final class Swatch extends View {
        private final int color;
        private final boolean on;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Swatch(Context c, int color, boolean on) {
            super(c);
            this.color = color;
            this.on = on;
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(cx, cy);
            float inner = on ? R - dp(5) : R - dp(3);
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            c.drawCircle(cx, cy, inner, p);
            p.setStyle(Paint.Style.STROKE);
            if (Templates.isBoard(color)) {
                p.setStrokeWidth(dp(2.5f));
                p.setColor(0xFF7A5131);
                c.drawCircle(cx, cy, inner - dp(1.25f), p);
            } else {
                p.setStrokeWidth(dp(1));
                p.setColor(Ui.LINE);
                c.drawCircle(cx, cy, inner, p);
            }
            if (on) {
                p.setStrokeWidth(dp(2));
                p.setColor(Ui.ACCENT);
                c.drawCircle(cx, cy, R - dp(1), p);
            }
        }
    }
}
