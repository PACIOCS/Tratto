package dev.paciocs.tratto;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

/** Menu a comparsa con righe a icona, titoli di sezione e spunta: lo stesso stile in tutta l'app. */
public final class Sheet {
    private final Activity a;
    private final LinearLayout box;
    private PopupWindow pw;
    private int width = 300;

    public Sheet(Activity a) {
        this.a = a;
        box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(8), dp(8), dp(8));
    }

    private int dp(float v) { return Ui.dp(a, v); }

    public Sheet width(int dpWidth) { width = dpWidth; return this; }

    public Sheet heading(String s) {
        TextView t = Ui.text(a, s, 12, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(dp(12), dp(box.getChildCount() == 0 ? 4 : 12), dp(12), dp(4));
        box.addView(t);
        return this;
    }

    public Sheet divider() {
        View v = new View(a);
        v.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
        lp.setMargins(dp(12), dp(8), dp(12), dp(8));
        box.addView(v, lp);
        return this;
    }

    public Sheet item(String icon, String title, Runnable r) { return item(icon, title, null, false, false, r); }

    public Sheet danger(String icon, String title, Runnable r) { return item(icon, title, null, false, true, r); }

    public Sheet item(String icon, String title, String sub, boolean on, boolean danger, Runnable r) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(44));
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        // raggio delle righe = raggio del pannello (16) meno il suo margine interno (8)
        if (on) row.setBackground(Ui.round(Ui.ACCENT_SOFT, dp(8)));
        row.setForeground(Ui.ripple(null, Ui.round(0xFFFFFFFF, dp(8))));
        int col = danger ? Ui.DANGER : on ? Ui.ACCENT : Ui.INK;
        if (icon != null) {
            View ic = new View(a);
            ic.setBackground(icon(icon, danger ? Ui.DANGER : on ? Ui.ACCENT : Ui.MUTED));
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(18), dp(18));
            il.rightMargin = dp(12);
            row.addView(ic, il);
        }
        LinearLayout texts = new LinearLayout(a);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = Ui.text(a, title, 14, col);
        texts.addView(t);
        if (sub != null) texts.addView(Ui.text(a, sub, 12, Ui.MUTED));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        if (on) {
            View ck = new View(a);
            ck.setBackground(icon("check", Ui.ACCENT));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(18), dp(18));
            cl.leftMargin = dp(8);
            row.addView(ck, cl);
        }
        row.setOnClickListener(v -> { dismiss(); if (r != null) r.run(); });
        box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    public Sheet custom(View v) { box.addView(v); return this; }

    public void dismiss() { if (pw != null) pw.dismiss(); }

    public PopupWindow show(View anchor) {
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        sv.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(16)));
        sv.setClipToOutline(true);
        sv.setVerticalScrollBarEnabled(false);
        // misura vera del menu: si apre sotto l'ancora se c'è posto, altrimenti sopra (le barre in fondo allo
        // schermo, come la dock delle mappe), e se non ci sta del tutto scorre invece di schiacciarsi
        View decor = a.getWindow().getDecorView();
        int w = Math.min(dp(width), decor.getWidth() - dp(16));
        sv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int[] loc = new int[2];
        anchor.getLocationInWindow(loc);
        int gap = dp(8), margin = dp(16);
        int below = decor.getHeight() - (loc[1] + anchor.getHeight()) - gap - margin;
        int above = loc[1] - gap - margin;
        boolean down = sv.getMeasuredHeight() <= below || below >= above;
        int h = Math.min(sv.getMeasuredHeight(), Math.max(dp(120), down ? below : above));
        pw = new PopupWindow(sv, w, h, true);
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(8));
        pw.setBackgroundDrawable(new ColorDrawable(0));
        // allineato al bordo dell'ancora più vicino al centro dello schermo
        boolean right = loc[0] + anchor.getWidth() / 2 > decor.getWidth() / 2;
        int x = right ? loc[0] + anchor.getWidth() - w : loc[0];
        x = Math.max(dp(8), Math.min(decor.getWidth() - w - dp(8), x));
        int y = down ? loc[1] + anchor.getHeight() + gap : loc[1] - gap - h;
        pw.showAtLocation(decor, Gravity.TOP | Gravity.START, x, y);
        return pw;
    }

    /** Icona di {@link Icons} come Drawable. */
    public static Drawable icon(String name, int color) {
        return new Drawable() {
            @Override public void draw(Canvas c) { Icons.draw(c, name, new RectF(getBounds()), color); }
            @Override public void setAlpha(int x) { }
            @Override public void setColorFilter(ColorFilter f) { }
            @SuppressWarnings("deprecation")
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }
}
