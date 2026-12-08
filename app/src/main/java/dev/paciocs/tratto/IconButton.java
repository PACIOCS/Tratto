package dev.paciocs.tratto;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;

/** Pulsante quadrato con icona disegnata da {@link Icons}. */
public class IconButton extends View {

    private String icon;
    private int iconColor = Ui.INK;
    private boolean active;
    private int badgeColor;
    private boolean enabledLook = true;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bgRect = new RectF();
    private final RectF iconBox = new RectF();

    private final int defaultSize;
    private final float iconSize;
    private final float radius;
    private final float inset;

    public IconButton(Context ctx, String icon) {
        super(ctx);
        this.icon = icon;
        defaultSize = Ui.dp(ctx, 44);
        iconSize = Ui.dp(ctx, 24);
        radius = Ui.dp(ctx, 10);
        inset = Ui.dp(ctx, 2);

        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(Ui.ACCENT_SOFT);
        badgePaint.setStyle(Paint.Style.FILL);
        badgeRing.setStyle(Paint.Style.STROKE);
        badgeRing.setColor(Ui.SURFACE);
        badgeRing.setStrokeWidth(Ui.dp(ctx, 1.5f));

        setClickable(true);
        setFocusable(true);
        setLongClickable(true);
        setContentDescription(icon);

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(radius);
        setForeground(new RippleDrawable(ColorStateList.valueOf((Ui.dark ? 0x33FFFFFF : 0x22000000)), null, mask));
    }

    public void setIcon(String name) {
        boolean sameDesc = icon != null && getContentDescription() != null
                && icon.contentEquals(getContentDescription());
        icon = name;
        if (sameDesc || getContentDescription() == null) setContentDescription(name);
        invalidate();
    }

    public String getIcon() { return icon; }

    public void setIconColor(int color) {
        iconColor = color;
        invalidate();
    }

    public void setActive(boolean a) {
        if (active == a) return;
        active = a;
        invalidate();
    }

    public boolean isActive() { return active; }

    /** Pallino colorato in basso a destra; 0 per toglierlo. */
    public void setBadgeColor(int colorOrZero) {
        badgeColor = colorOrZero;
        invalidate();
    }

    /** Aspetto disabilitato (35% di opacita'); non cambia la cliccabilita'. */
    public void setEnabledLook(boolean enabled) {
        enabledLook = enabled;
        setAlpha(enabled ? 1f : 0.35f);
    }

    public boolean isEnabledLook() { return enabledLook; }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(defaultSize, widthMeasureSpec),
                resolveSize(defaultSize, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (active) {
            bgRect.set(inset, inset, w - inset, h - inset);
            canvas.drawRoundRect(bgRect, radius, radius, bgPaint);
        }
        float cx = w / 2f, cy = h / 2f;
        float s = Math.min(iconSize, Math.min(w, h) - 2 * inset);
        if (s > 0 && icon != null) {
            iconBox.set(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f);
            Icons.draw(canvas, icon, iconBox, active ? Ui.ACCENT : iconColor);
        }
        if (badgeColor != 0) {
            float r = iconSize * 0.17f;
            float bx = cx + iconSize * 0.36f, by = cy + iconSize * 0.36f;
            badgePaint.setColor(badgeColor);
            canvas.drawCircle(bx, by, r, badgePaint);
            canvas.drawCircle(bx, by, r + badgeRing.getStrokeWidth() / 2f, badgeRing);
        }
    }
}
