package dev.paciocs.tratto;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Riga che va a capo da sola: i figli stanno uno accanto all'altro e, se lo spazio non basta,
 * continuano sulla riga sotto (centrata). Così su ogni schermo si vede tutto senza scorrere.
 * Larghezza a contenuto: quella della riga più lunga, al massimo lo spazio disponibile.
 */
public class Flow extends ViewGroup {
    private int rowGap;

    public Flow(Context c) { super(c); }

    public void setRowGap(int px) { rowGap = px; requestLayout(); }

    @Override protected void onMeasure(int ws, int hs) {
        int mode = MeasureSpec.getMode(ws);
        int avail = mode == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(ws) - getPaddingLeft() - getPaddingRight();
        int lineW = 0, lineH = 0, maxW = 0, totalH = 0, lines = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            measureChild(v, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), hs);
            int w = v.getMeasuredWidth() + margins(v, true), h = v.getMeasuredHeight() + margins(v, false);
            if (lineW > 0 && lineW + w > avail) {
                maxW = Math.max(maxW, lineW);
                totalH += lineH + rowGap;
                lineW = 0; lineH = 0;
                lines++;
            }
            lineW += w;
            lineH = Math.max(lineH, h);
        }
        maxW = Math.max(maxW, lineW);
        totalH += lineH;
        int w = maxW + getPaddingLeft() + getPaddingRight();
        int h = totalH + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(w, ws), resolveSize(h, hs));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int avail = r - l - getPaddingLeft() - getPaddingRight();
        int y = getPaddingTop();
        int i = 0, n = getChildCount();
        while (i < n) {
            // una riga alla volta: quanti figli ci stanno, poi centrati
            int lineW = 0, lineH = 0, j = i;
            for (; j < n; j++) {
                View v = getChildAt(j);
                if (v.getVisibility() == GONE) continue;
                int w = v.getMeasuredWidth() + margins(v, true);
                if (lineW > 0 && lineW + w > avail) break;
                lineW += w;
                lineH = Math.max(lineH, v.getMeasuredHeight() + margins(v, false));
            }
            int x = getPaddingLeft() + Math.max(0, (avail - lineW) / 2);
            for (int k = i; k < j; k++) {
                View v = getChildAt(k);
                if (v.getVisibility() == GONE) continue;
                MarginLayoutParams m = mlp(v);
                int cx = x + (m == null ? 0 : m.leftMargin);
                int cy = y + (lineH - v.getMeasuredHeight()) / 2;
                v.layout(cx, cy, cx + v.getMeasuredWidth(), cy + v.getMeasuredHeight());
                x += v.getMeasuredWidth() + margins(v, true);
            }
            y += lineH + rowGap;
            if (j == i) j++; // un figlio più largo di tutto: da solo sulla riga
            i = j;
        }
    }

    private static MarginLayoutParams mlp(View v) {
        return v.getLayoutParams() instanceof MarginLayoutParams ? (MarginLayoutParams) v.getLayoutParams() : null;
    }

    private static int margins(View v, boolean horizontal) {
        MarginLayoutParams m = mlp(v);
        if (m == null) return 0;
        return horizontal ? m.leftMargin + m.rightMargin : m.topMargin + m.bottomMargin;
    }

    @Override protected LayoutParams generateDefaultLayoutParams() { return new MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); }
    @Override public LayoutParams generateLayoutParams(android.util.AttributeSet a) { return new MarginLayoutParams(getContext(), a); }
    @Override protected LayoutParams generateLayoutParams(LayoutParams p) { return p instanceof MarginLayoutParams ? new MarginLayoutParams((MarginLayoutParams) p) : new MarginLayoutParams(p); }
    @Override protected boolean checkLayoutParams(LayoutParams p) { return p instanceof MarginLayoutParams; }
}
