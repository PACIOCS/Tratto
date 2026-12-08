package dev.paciocs.tratto;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Riga (o colonna) che va a capo da sola: i figli stanno uno dopo l'altro e, se lo spazio non basta,
 * continuano sulla riga sotto (o sulla colonna accanto), centrati. Così su ogni schermo si vede tutto
 * senza scorrere. Le misure sono a contenuto: la riga più lunga, al massimo lo spazio disponibile.
 */
public class Flow extends ViewGroup {
    private int rowGap;
    private boolean vertical;

    public Flow(Context c) { super(c); }

    public void setRowGap(int px) { rowGap = px; requestLayout(); }

    /** In colonna (dock ai lati) invece che in riga. */
    public void setVertical(boolean v) {
        if (vertical == v) return;
        vertical = v;
        requestLayout();
    }

    public boolean isVertical() { return vertical; }

    // asse principale = quello lungo cui si mettono i figli; asse trasversale = quello in cui si va a capo
    private int main(View v) { return vertical ? v.getMeasuredHeight() + margins(v, false) : v.getMeasuredWidth() + margins(v, true); }
    private int cross(View v) { return vertical ? v.getMeasuredWidth() + margins(v, true) : v.getMeasuredHeight() + margins(v, false); }

    @Override protected void onMeasure(int ws, int hs) {
        int mainSpec = vertical ? hs : ws;
        int padMain = vertical ? getPaddingTop() + getPaddingBottom() : getPaddingLeft() + getPaddingRight();
        int padCross = vertical ? getPaddingLeft() + getPaddingRight() : getPaddingTop() + getPaddingBottom();
        int avail = MeasureSpec.getMode(mainSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(mainSpec) - padMain;
        int unspec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        int lineMain = 0, lineCross = 0, maxMain = 0, totalCross = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            if (vertical) measureChild(v, ws, unspec); else measureChild(v, unspec, hs);
            int m = main(v), c = cross(v);
            if (lineMain > 0 && lineMain + m > avail) {
                maxMain = Math.max(maxMain, lineMain);
                totalCross += lineCross + rowGap;
                lineMain = 0; lineCross = 0;
            }
            lineMain += m;
            lineCross = Math.max(lineCross, c);
        }
        maxMain = Math.max(maxMain, lineMain);
        totalCross += lineCross;
        int w = vertical ? totalCross + padCross : maxMain + padMain;
        int h = vertical ? maxMain + padMain : totalCross + padCross;
        setMeasuredDimension(resolveSize(w, ws), resolveSize(h, hs));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int avail = vertical ? b - t - getPaddingTop() - getPaddingBottom() : r - l - getPaddingLeft() - getPaddingRight();
        int startMain = vertical ? getPaddingTop() : getPaddingLeft();
        int pos = vertical ? getPaddingLeft() : getPaddingTop();
        int i = 0, n = getChildCount();
        while (i < n) {
            // una riga alla volta: quanti figli ci stanno, poi centrati
            int lineMain = 0, lineCross = 0, j = i;
            for (; j < n; j++) {
                View v = getChildAt(j);
                if (v.getVisibility() == GONE) continue;
                int m = main(v);
                if (lineMain > 0 && lineMain + m > avail) break;
                lineMain += m;
                lineCross = Math.max(lineCross, cross(v));
            }
            int at = startMain + Math.max(0, (avail - lineMain) / 2);
            for (int k = i; k < j; k++) {
                View v = getChildAt(k);
                if (v.getVisibility() == GONE) continue;
                MarginLayoutParams mp = mlp(v);
                int vw = v.getMeasuredWidth(), vh = v.getMeasuredHeight();
                if (vertical) {
                    int cy = at + (mp == null ? 0 : mp.topMargin);
                    int cx = pos + (lineCross - vw) / 2;
                    v.layout(cx, cy, cx + vw, cy + vh);
                } else {
                    int cx = at + (mp == null ? 0 : mp.leftMargin);
                    int cy = pos + (lineCross - vh) / 2;
                    v.layout(cx, cy, cx + vw, cy + vh);
                }
                at += main(v);
            }
            pos += lineCross + rowGap;
            if (j == i) j++; // un figlio più grande di tutto: da solo sulla riga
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
