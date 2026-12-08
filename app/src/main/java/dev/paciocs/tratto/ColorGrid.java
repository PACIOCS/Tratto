package dev.paciocs.tratto;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.function.IntConsumer;

/**
 * Tavolozza completa a griglia (10 colonne): una fila con i colori di Tratto, poi rossi e rosa,
 * arancioni e gialli, verdi, azzurri e blu, indaco e viola, viola e grigi, marroni e neutri.
 * Le caselle si allargano o si stringono con lo spazio disponibile.
 */
public class ColorGrid extends View {

    public static final int[] COLORS = {
            // i toni di Tratto
            0xFF2F5D8A, 0xFF5B8A6B, 0xFFC0643F, 0xFFC9A03A, 0xFF7D4E7A, 0xFF5E6B78, 0xFFA8433F, 0xFF2F7F86, 0xFF8A6F5B, 0xFF3D3D45,
            0xFFA0124D, 0xFFC2185B, 0xFFE81E63, 0xFFEF5B8E, 0xFFF48FB1, 0xFFB71C1C, 0xFFD32F2F, 0xFFE8452C, 0xFFE57373, 0xFFEF9A9A,
            0xFFE65100, 0xFFEF6C00, 0xFFFB8C00, 0xFFFFA94D, 0xFFFFCC80, 0xFFF59E1B, 0xFFF9BE24, 0xFFFDE047, 0xFFFFEB6E, 0xFFFFF59D,
            0xFF1B5E20, 0xFF2E7D32, 0xFF43A047, 0xFF81C784, 0xFFA5D6A7, 0xFF004D40, 0xFF00695C, 0xFF00897B, 0xFF4DB6AC, 0xFF80CBC4,
            0xFF006978, 0xFF0097A7, 0xFF00BCD4, 0xFF4DD0E1, 0xFF80DEEA, 0xFF0D47A1, 0xFF1565C0, 0xFF1E88E5, 0xFF2196F3, 0xFF64B5F6,
            0xFF1A237E, 0xFF283593, 0xFF3949AB, 0xFF7986CB, 0xFF9FA8DA, 0xFF311B92, 0xFF4527A0, 0xFF5E35B1, 0xFF9575CD, 0xFFB39DDB,
            0xFF6A1B9A, 0xFF7B1FA2, 0xFF8E24AA, 0xFFBA68C8, 0xFFCE93D8, 0xFF263238, 0xFF37474F, 0xFF546E7A, 0xFF90A4AE, 0xFFB0BEC5,
            0xFF3E2723, 0xFF4E342E, 0xFF6D4C41, 0xFFA1887F, 0xFFBCAAA4, 0xFF111111, 0xFF424242, 0xFF9E9E9E, 0xFFE0E0E0, 0xFFFFFFFF,
    };

    private static final int COLS = 10;
    private final int[] colors;
    private int selected;
    private final IntConsumer onPick;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public ColorGrid(Context c, int selected, IntConsumer onPick) { this(c, COLORS, selected, onPick); }

    public ColorGrid(Context c, int[] colors, int selected, IntConsumer onPick) {
        super(c);
        this.colors = colors;
        this.selected = selected;
        this.onPick = onPick;
        d = c.getResources().getDisplayMetrics().density;
        setContentDescription("Tavolozza dei colori");
    }

    public void setSelected(int color) { selected = color; invalidate(); }

    private int rows() { return (colors.length + COLS - 1) / COLS; }

    @Override protected void onMeasure(int ws, int hs) {
        int mode = MeasureSpec.getMode(ws);
        int want = (int) (COLS * 34 * d);
        int w = mode == MeasureSpec.EXACTLY ? MeasureSpec.getSize(ws)
                : mode == MeasureSpec.AT_MOST ? Math.min(want, MeasureSpec.getSize(ws)) : want;
        float cell = w / (float) COLS;
        setMeasuredDimension(w, (int) Math.ceil(cell * rows()));
    }

    @Override protected void onDraw(Canvas c) {
        float cell = getWidth() / (float) COLS;
        float r = Math.min(cell * 0.42f, 18 * d);
        for (int i = 0; i < colors.length; i++) {
            float cx = (i % COLS + 0.5f) * cell, cy = (i / COLS + 0.5f) * cell;
            int col = colors[i];
            p.setStyle(Paint.Style.FILL);
            p.setColor(col);
            c.drawCircle(cx, cy, r, p);
            // contorno per i colori che si confondono con lo sfondo della finestra
            if (Math.abs(lum(col) - lum(Ui.SURFACE)) < 0.12) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1, d));
                p.setColor(Ui.LINE);
                c.drawCircle(cx, cy, r, p);
            }
            if ((col & 0xFFFFFF) == (selected & 0xFFFFFF)) {
                // segno di spunta, chiaro sui colori scuri e scuro su quelli chiari
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setStrokeWidth(2.4f * d);
                p.setColor(lum(col) > 0.6 ? 0xFF111111 : 0xFFFFFFFF);
                float k = r * 0.42f;
                android.graphics.Path ck = new android.graphics.Path();
                ck.moveTo(cx - k, cy);
                ck.lineTo(cx - k * 0.25f, cy + k * 0.7f);
                ck.lineTo(cx + k, cy - k * 0.6f);
                c.drawPath(ck, p);
            }
        }
    }

    private static double lum(int c) {
        return (0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c)) / 255.0;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float cell = getWidth() / (float) COLS;
        int col = (int) (e.getX() / cell), row = (int) (e.getY() / cell);
        int i = row * COLS + col;
        if (col < 0 || col >= COLS || i < 0 || i >= colors.length) return true;
        selected = colors[i];
        invalidate();
        playSoundEffect(android.view.SoundEffectConstants.CLICK);
        if (onPick != null) onPick.accept(colors[i]);
        return true;
    }

    /** Colore personalizzato: tonalità, saturazione e luminosità, con anteprima. Il valore sta in out[0]. */
    public static LinearLayout custom(Context c, int initial, int[] out, Runnable onChange) {
        float dn = c.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        final float[] hsv = new float[3];
        Color.colorToHSV(initial, hsv);
        out[0] = initial;
        View preview = new View(c);
        preview.setBackground(Ui.round(initial, (int) (8 * dn)));
        Runnable upd = () -> {
            out[0] = Color.HSVToColor(hsv);
            preview.setBackground(Ui.round(out[0], (int) (8 * dn)));
            if (onChange != null) onChange.run();
        };
        String[] names = {"Tonalità", "Saturazione", "Luminosità"};
        int[] max = {360, 100, 100};
        int[] val = {(int) hsv[0], (int) (hsv[1] * 100), (int) (hsv[2] * 100)};
        for (int k = 0; k < 3; k++) {
            final int kk = k;
            TextView t = Ui.text(c, names[k], 12, Ui.MUTED);
            box.addView(t);
            SeekBar s = new SeekBar(c);
            s.setMax(max[k]);
            s.setProgress(val[k]);
            s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar b, int v, boolean user) {
                    if (!user) return;
                    if (kk == 0) hsv[0] = v; else if (kk == 1) hsv[1] = v / 100f; else hsv[2] = v / 100f;
                    upd.run();
                }
                @Override public void onStartTrackingTouch(SeekBar b) { }
                @Override public void onStopTrackingTouch(SeekBar b) { }
            });
            box.addView(s, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, (int) (28 * dn));
        pl.topMargin = (int) (8 * dn);
        box.addView(preview, pl);
        return box;
    }
}
