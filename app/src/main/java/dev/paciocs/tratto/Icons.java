package dev.paciocs.tratto;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * Icone a tratto disegnate in codice su una griglia 24x24, scalata nel box richiesto.
 * Solo primitive Canvas/Path/Paint: nessuna risorsa esterna.
 */
public final class Icons {

    private static final float SW = 1.8f; // spessore tratto in unita' di griglia

    private static final Paint STROKE = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint FILL = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path P = new Path();
    private static final RectF R = new RectF();
    private static final DashPathEffect DASH = new DashPathEffect(new float[]{2.4f, 2.6f}, 0f);

    static {
        STROKE.setStyle(Paint.Style.STROKE);
        STROKE.setStrokeCap(Paint.Cap.ROUND);
        STROKE.setStrokeJoin(Paint.Join.ROUND);
        FILL.setStyle(Paint.Style.FILL_AND_STROKE);
        FILL.setStrokeCap(Paint.Cap.ROUND);
        FILL.setStrokeJoin(Paint.Join.ROUND);
    }

    private Icons() {}

    public static synchronized void draw(Canvas c, String name, RectF box, int color) {
        if (c == null || name == null || box == null || box.width() <= 0 || box.height() <= 0) return;
        STROKE.setColor(color);
        STROKE.setStrokeWidth(SW);
        STROKE.setPathEffect(null);
        FILL.setColor(color);
        FILL.setStrokeWidth(0.6f);

        int save = c.save();
        c.translate(box.left, box.top);
        c.scale(box.width() / 24f, box.height() / 24f);
        try {
            drawGrid(c, name);
        } finally {
            c.restoreToCount(save);
            STROKE.setPathEffect(null);
            STROKE.setStrokeWidth(SW);
        }
    }

    // ------------------------------------------------------------------ icone

    private static void drawGrid(Canvas c, String name) {
        switch (name) {
            case "back":
                line(c, 19, 12, 5, 12);
                poly(c, false, 11, 6, 5, 12, 11, 18);
                break;

            case "undo":
                undo(c);
                break;

            case "redo": {
                int s = c.save();
                c.scale(-1f, 1f, 12f, 12f);
                undo(c);
                c.restoreToCount(s);
                break;
            }

            case "pen":
                poly(c, true, 4, 16, 15, 5, 19, 9, 8, 20, 4, 20);
                line(c, 12.5f, 7.5f, 16.5f, 11.5f);
                break;

            case "highlighter": {
                int s = c.save();
                c.translate(1f, -1.5f);
                c.rotate(40f, 12f, 12f);
                rrect(c, 8.5f, 2.5f, 15.5f, 11.5f, 1.5f);
                poly(c, true, 8.5f, 11.5f, 15.5f, 11.5f, 14.5f, 15f, 9.5f, 15f);
                P.reset();
                P.moveTo(10.2f, 15f);
                P.lineTo(13.8f, 15f);
                P.lineTo(13.8f, 17.6f);
                P.lineTo(10.2f, 19f);
                P.close();
                c.drawPath(P, FILL);
                c.restoreToCount(s);
                line(c, 11.5f, 21f, 20f, 21f);
                break;
            }

            case "eraser": {
                int s = c.save();
                c.translate(1f, -1.5f);
                c.rotate(45f, 12f, 12f);
                rrect(c, 7.5f, 5f, 16.5f, 19f, 2f);
                line(c, 7.5f, 13f, 16.5f, 13f);
                P.reset();
                R.set(7.5f, 13f, 16.5f, 19f);
                P.addRoundRect(R, new float[]{0, 0, 0, 0, 2f, 2f, 2f, 2f}, Path.Direction.CW);
                c.drawPath(P, FILL);
                c.restoreToCount(s);
                line(c, 12.5f, 21f, 20.5f, 21f);
                break;
            }

            case "lasso":
                R.set(3f, 3.5f, 21f, 14.5f);
                c.drawOval(R, STROKE);
                P.reset();
                P.moveTo(7.5f, 13.6f);
                P.cubicTo(5.2f, 15.8f, 9.6f, 17.6f, 7.8f, 21f);
                c.drawPath(P, STROKE);
                break;

            case "text":
                line(c, 5, 5, 19, 5);
                line(c, 5, 5, 5, 7.5f);
                line(c, 19, 5, 19, 7.5f);
                line(c, 12, 5, 12, 19);
                line(c, 9, 19, 15, 19);
                break;

            case "image":
                rrect(c, 3, 4, 21, 20, 2.5f);
                c.drawCircle(8.5f, 9.5f, 1.6f, STROKE);
                poly(c, false, 3.5f, 18f, 9.5f, 12.5f, 13f, 16f, 15.5f, 13.5f, 20.5f, 18.5f);
                break;

            case "shapes":
                poly(c, true, 12, 3, 17, 11, 7, 11);
                rrect(c, 3.5f, 13.5f, 10.5f, 20.5f, 1f);
                c.drawCircle(17f, 17f, 3.6f, STROKE);
                break;

            case "laser": {
                // puntatore laser: corpo cilindrico inclinato con raggio e punto luminoso
                c.save();
                c.rotate(-45f, 12f, 12f);
                rrect(c, 9.5f, 9f, 14.5f, 22f, 2.2f);
                line(c, 12f, 9f, 12f, 4.5f);
                c.restore();
                c.drawCircle(19f, 5f, 1.8f, FILL);
                break;
            }

            case "zoom":
                c.drawCircle(10f, 10f, 6.5f, STROKE);
                line(c, 14.8f, 14.8f, 20.5f, 20.5f);
                rrect(c, 7.4f, 7.4f, 12.6f, 12.6f, 0.6f);
                break;

            case "mic":
                rrect(c, 9, 3, 15, 14, 3);
                P.reset();
                R.set(6f, 5f, 18f, 17f);
                P.arcTo(R, 0f, 180f, true);
                c.drawPath(P, STROKE);
                line(c, 12, 17, 12, 21);
                line(c, 8.5f, 21, 15.5f, 21);
                break;

            case "stop":
                R.set(6f, 6f, 18f, 18f);
                c.drawRoundRect(R, 2f, 2f, FILL);
                break;

            case "play":
                P.reset();
                P.moveTo(8f, 5f);
                P.lineTo(19f, 12f);
                P.lineTo(8f, 19f);
                P.close();
                FILL.setStrokeWidth(SW);
                c.drawPath(P, FILL);
                break;

            case "pause":
                R.set(6.5f, 5f, 10f, 19f);
                c.drawRoundRect(R, 1f, 1f, FILL);
                R.set(14f, 5f, 17.5f, 19f);
                c.drawRoundRect(R, 1f, 1f, FILL);
                break;

            case "plus":
                line(c, 12, 5, 12, 19);
                line(c, 5, 12, 19, 12);
                break;

            case "minus":
                line(c, 5, 12, 19, 12);
                break;

            case "more":
                c.drawCircle(12f, 5.5f, 1.7f, FILL);
                c.drawCircle(12f, 12f, 1.7f, FILL);
                c.drawCircle(12f, 18.5f, 1.7f, FILL);
                break;

            case "share":
                poly(c, false, 8.5f, 9.5f, 6f, 9.5f, 6f, 20.5f, 18f, 20.5f, 18f, 9.5f, 15.5f, 9.5f);
                line(c, 12, 3.5f, 12, 14);
                poly(c, false, 8.5f, 7f, 12f, 3.5f, 15.5f, 7f);
                break;

            case "pages":
                rrect(c, 4, 7, 16, 21, 1.5f);
                poly(c, false, 8f, 7f, 8f, 3f, 20f, 3f, 20f, 17f, 16f, 17f);
                break;

            case "paper":
                rrect(c, 5, 3, 19, 21, 2);
                line(c, 8.5f, 8, 15.5f, 8);
                line(c, 8.5f, 12, 15.5f, 12);
                line(c, 8.5f, 16, 13f, 16);
                break;

            case "close":
                line(c, 6, 6, 18, 18);
                line(c, 18, 6, 6, 18);
                break;

            case "search":
                c.drawCircle(10.5f, 10.5f, 6.5f, STROKE);
                line(c, 15.3f, 15.3f, 20.5f, 20.5f);
                break;

            case "pdf":
                poly(c, true, 6, 3, 14, 3, 19, 8, 19, 21, 6, 21);
                poly(c, false, 14, 3, 14, 8, 19, 8);
                line(c, 12.5f, 11, 12.5f, 18);
                poly(c, false, 9.5f, 15f, 12.5f, 18f, 15.5f, 15f);
                break;

            case "folder":
                poly(c, true, 3, 5.5f, 9, 5.5f, 11, 8, 21, 8, 21, 19, 3, 19);
                break;

            case "trash":
                line(c, 4, 6.5f, 20, 6.5f);
                poly(c, false, 9.5f, 6.5f, 9.5f, 4f, 14.5f, 4f, 14.5f, 6.5f);
                poly(c, false, 6f, 6.5f, 7f, 20.5f, 17f, 20.5f, 18f, 6.5f);
                line(c, 10, 10.5f, 10, 16.5f);
                line(c, 14, 10.5f, 14, 16.5f);
                break;

            case "star":
                star();
                c.drawPath(P, STROKE);
                break;

            case "star_filled":
                star();
                FILL.setStrokeWidth(SW);
                c.drawPath(P, FILL);
                break;

            case "hand":
                hand(c);
                break;

            case "check":
                poly(c, false, 4.5f, 12.5f, 9.5f, 17.5f, 19.5f, 6.5f);
                break;

            case "copy":
                rrect(c, 8, 8, 20, 20, 2);
                poly(c, false, 8, 16, 4, 16, 4, 4, 16, 4, 16, 8);
                break;

            case "duplicate":
                rrect(c, 8, 8, 20, 20, 2);
                poly(c, false, 8, 16, 4, 16, 4, 4, 16, 4, 16, 8);
                line(c, 14, 11.5f, 14, 16.5f);
                line(c, 11.5f, 14, 16.5f, 14);
                break;

            case "cut":
                c.drawCircle(6.5f, 17.5f, 2.8f, STROKE);
                c.drawCircle(17.5f, 17.5f, 2.8f, STROKE);
                line(c, 8.5f, 15.5f, 17f, 4f);
                line(c, 15.5f, 15.5f, 7f, 4f);
                break;

            case "paste":
                rrect(c, 5, 4.5f, 19, 21, 2);
                R.set(8.5f, 2.5f, 15.5f, 6.5f);
                c.drawRoundRect(R, 1.2f, 1.2f, FILL);
                line(c, 8.5f, 11, 15.5f, 11);
                line(c, 8.5f, 15, 13.5f, 15);
                break;

            case "palette":
                P.reset();
                P.moveTo(12f, 3f);
                P.cubicTo(6.5f, 3f, 3f, 7f, 3f, 12f);
                P.cubicTo(3f, 17f, 7f, 21f, 12f, 21f);
                P.cubicTo(13.6f, 21f, 14.2f, 19.8f, 13.6f, 18.6f);
                P.cubicTo(13f, 17.4f, 13.6f, 15.6f, 15.4f, 15.6f);
                P.lineTo(17f, 15.6f);
                P.cubicTo(19.4f, 15.6f, 21f, 13.8f, 21f, 11.5f);
                P.cubicTo(21f, 6.8f, 17f, 3f, 12f, 3f);
                P.close();
                c.drawPath(P, STROKE);
                c.drawCircle(7.5f, 11.5f, 1.3f, FILL);
                c.drawCircle(9.5f, 7.5f, 1.3f, FILL);
                c.drawCircle(14f, 7f, 1.3f, FILL);
                c.drawCircle(17.2f, 10.5f, 1.3f, FILL);
                break;

            case "settings":
                gear();
                c.drawPath(P, STROKE);
                c.drawCircle(12f, 12f, 3f, STROKE);
                break;

            case "chevron_left":
                poly(c, false, 15, 5, 8, 12, 15, 19);
                break;

            case "chevron_right":
                poly(c, false, 9, 5, 16, 12, 9, 19);
                break;

            case "chevron_down":
                poly(c, false, 5, 9, 12, 16, 19, 9);
                break;

            case "arrow_right":
                line(c, 5, 12, 19, 12);
                poly(c, false, 13, 6, 19, 12, 13, 18);
                break;

            case "arrow_return":
                P.reset();
                P.moveTo(19f, 5f);
                P.lineTo(19f, 11f);
                P.quadTo(19f, 15f, 15f, 15f);
                P.lineTo(5f, 15f);
                c.drawPath(P, STROKE);
                poly(c, false, 9, 11, 5, 15, 9, 19);
                break;

            case "strike":
                P.reset();
                P.moveTo(16.5f, 6.5f); P.cubicTo(15, 4.5f, 9, 4, 8, 7.5f); P.cubicTo(7.5f, 9.5f, 10, 10.5f, 12, 11);
                P.moveTo(13.5f, 13.5f); P.cubicTo(17, 15, 16.5f, 19.5f, 12, 19.5f); P.cubicTo(9.5f, 19.5f, 8, 18.5f, 7.5f, 17);
                c.drawPath(P, STROKE);
                line(c, 4, 12.2f, 20, 12.2f);
                break;

            case "checklist":
                c.drawCircle(12, 12, 8.5f, STROKE);
                poly(c, false, 8, 12.3f, 11, 15.2f, 16.3f, 9.3f);
                break;

            case "bullets":
                c.drawCircle(5, 6.5f, 1.3f, FILL); c.drawCircle(5, 12, 1.3f, FILL); c.drawCircle(5, 17.5f, 1.3f, FILL);
                line(c, 9, 6.5f, 20, 6.5f); line(c, 9, 12, 20, 12); line(c, 9, 17.5f, 20, 17.5f);
                break;

            case "numbers":
                line(c, 5, 4.5f, 5, 9);
                poly(c, false, 3.5f, 14, 4.5f, 13, 6, 13.2f, 6.3f, 14.5f, 3.5f, 18, 6.5f, 18);
                line(c, 10, 6.5f, 20, 6.5f); line(c, 10, 12, 20, 12); line(c, 10, 17.5f, 20, 17.5f);
                break;

            case "indent":
                line(c, 4, 5, 20, 5); line(c, 11, 10, 20, 10); line(c, 11, 14, 20, 14); line(c, 4, 19, 20, 19);
                poly(c, false, 4, 9, 7, 12, 4, 15);
                break;

            case "outdent":
                line(c, 4, 5, 20, 5); line(c, 11, 10, 20, 10); line(c, 11, 14, 20, 14); line(c, 4, 19, 20, 19);
                poly(c, false, 7, 9, 4, 12, 7, 15);
                break;

            case "align_left":
                line(c, 4, 6, 20, 6); line(c, 4, 10, 14, 10); line(c, 4, 14, 20, 14); line(c, 4, 18, 14, 18);
                break;

            case "align_center":
                line(c, 4, 6, 20, 6); line(c, 7, 10, 17, 10); line(c, 4, 14, 20, 14); line(c, 7, 18, 17, 18);
                break;

            case "align_right":
                line(c, 4, 6, 20, 6); line(c, 10, 10, 20, 10); line(c, 4, 14, 20, 14); line(c, 10, 18, 20, 18);
                break;

            case "board":
                rrect(c, 3, 4, 21, 16, 1.5f);
                line(c, 8, 16, 6, 21);
                line(c, 16, 16, 18, 21);
                c.drawCircle(8, 8.5f, 1f, FILL); c.drawCircle(12, 8.5f, 1f, FILL); c.drawCircle(16, 8.5f, 1f, FILL);
                c.drawCircle(8, 12, 1f, FILL); c.drawCircle(12, 12, 1f, FILL); c.drawCircle(16, 12, 1f, FILL);
                break;

            case "sheet_lines":
                rrect(c, 5, 3, 19, 21, 1.5f);
                line(c, 8, 8, 16, 8); line(c, 8, 12, 16, 12); line(c, 8, 16, 16, 16);
                break;

            case "sheet_grid":
                rrect(c, 4, 4, 20, 20, 1.5f);
                line(c, 9.3f, 4, 9.3f, 20); line(c, 14.7f, 4, 14.7f, 20);
                line(c, 4, 9.3f, 20, 9.3f); line(c, 4, 14.7f, 20, 14.7f);
                break;

            case "sheet_dots":
                rrect(c, 5, 3, 19, 21, 1.5f);
                for (int yy = 0; yy < 3; yy++) for (int xx = 0; xx < 2; xx++) c.drawCircle(9.5f + xx * 5, 8 + yy * 4.5f, 1f, FILL);
                break;

            case "import":
                poly(c, false, 4, 14, 4, 20, 20, 20, 20, 14);
                line(c, 12, 3, 12, 15);
                poly(c, false, 8, 11, 12, 15, 16, 11);
                break;

            case "scan":
                poly(c, false, 3, 8, 3, 3, 8, 3);
                poly(c, false, 16, 3, 21, 3, 21, 8);
                poly(c, false, 21, 16, 21, 21, 16, 21);
                poly(c, false, 8, 21, 3, 21, 3, 16);
                line(c, 8, 9, 16, 9); line(c, 8, 12, 16, 12); line(c, 8, 15, 13, 15);
                break;

            case "templates":
                rrect(c, 3, 4, 21, 20, 1.5f);
                line(c, 3, 9, 21, 9);
                line(c, 10, 9, 10, 20);
                break;

            case "grid":
                rrect(c, 4, 4, 10.5f, 10.5f, 1.5f);
                rrect(c, 13.5f, 4, 20, 10.5f, 1.5f);
                rrect(c, 4, 13.5f, 10.5f, 20, 1.5f);
                rrect(c, 13.5f, 13.5f, 20, 20, 1.5f);
                break;

            case "list":
                line(c, 9, 6, 20, 6);
                line(c, 9, 12, 20, 12);
                line(c, 9, 18, 20, 18);
                c.drawCircle(4.8f, 6f, 1.2f, FILL);
                c.drawCircle(4.8f, 12f, 1.2f, FILL);
                c.drawCircle(4.8f, 18f, 1.2f, FILL);
                break;

            case "sort":
                line(c, 4, 6, 20, 6);
                line(c, 4, 12, 15, 12);
                line(c, 4, 18, 10, 18);
                break;

            case "bold":
                STROKE.setStrokeWidth(2.3f);
                P.reset();
                P.moveTo(7f, 4f);
                P.lineTo(12.5f, 4f);
                R.set(8.75f, 4f, 16.25f, 11.5f);
                P.arcTo(R, -90f, 180f, false);
                P.lineTo(7f, 11.5f);
                P.moveTo(7f, 11.5f);
                P.lineTo(13.5f, 11.5f);
                R.set(9.25f, 11.5f, 17.75f, 20f);
                P.arcTo(R, -90f, 180f, false);
                P.lineTo(7f, 20f);
                P.lineTo(7f, 4f);
                c.drawPath(P, STROKE);
                STROKE.setStrokeWidth(SW);
                break;

            case "italic":
                line(c, 10, 4, 18, 4);
                line(c, 6, 20, 14, 20);
                line(c, 14, 4, 10, 20);
                break;

            case "underline":
                P.reset();
                P.moveTo(7f, 4f);
                P.lineTo(7f, 11f);
                R.set(7f, 6f, 17f, 16f);
                P.arcTo(R, 180f, -180f, false);
                P.lineTo(17f, 4f);
                c.drawPath(P, STROKE);
                line(c, 5, 20, 19, 20);
                break;

            case "rect_select":
                STROKE.setPathEffect(DASH);
                P.reset();
                R.set(4f, 4f, 20f, 20f);
                P.addRoundRect(R, 1.5f, 1.5f, Path.Direction.CW);
                c.drawPath(P, STROKE);
                STROKE.setPathEffect(null);
                break;

            case "free_select":
                STROKE.setPathEffect(DASH);
                P.reset();
                P.moveTo(12f, 4f);
                P.cubicTo(17f, 3f, 21f, 6.5f, 20f, 11f);
                P.cubicTo(19f, 15.5f, 15f, 15f, 13f, 18f);
                P.cubicTo(11f, 21f, 5f, 20.5f, 4f, 15.5f);
                P.cubicTo(3f, 10.5f, 7f, 5f, 12f, 4f);
                P.close();
                c.drawPath(P, STROKE);
                STROKE.setPathEffect(null);
                break;

            case "color_drop":
                P.reset();
                P.moveTo(12f, 3f);
                P.cubicTo(12f, 3f, 5.5f, 10f, 5.5f, 14.5f);
                P.cubicTo(5.5f, 18.1f, 8.4f, 21f, 12f, 21f);
                P.cubicTo(15.6f, 21f, 18.5f, 18.1f, 18.5f, 14.5f);
                P.cubicTo(18.5f, 10f, 12f, 3f, 12f, 3f);
                P.close();
                c.drawPath(P, STROKE);
                break;

            case "ruler": {
                int s = c.save();
                c.rotate(-45f, 12f, 12f);
                rrect(c, 2.5f, 8.5f, 21.5f, 15.5f, 1.5f);
                for (int i = 0; i < 5; i++) {
                    float x = 6f + i * 3f;
                    line(c, x, 8.5f, x, (i % 2 == 0) ? 12f : 10.8f);
                }
                c.restoreToCount(s);
                break;
            }

            case "record_dot":
                c.drawCircle(12f, 12f, 6.5f, FILL);
                break;

            case "sparkle": {
                // stella a quattro punte con i lati incurvati, più una piccola in alto a destra
                P.reset();
                float cx = 10.5f, cy = 13f, r = 8f, k = 1.6f;
                P.moveTo(cx, cy - r);
                P.quadTo(cx + k, cy - k, cx + r, cy);
                P.quadTo(cx + k, cy + k, cx, cy + r);
                P.quadTo(cx - k, cy + k, cx - r, cy);
                P.quadTo(cx - k, cy - k, cx, cy - r);
                P.close();
                c.drawPath(P, STROKE);
                P.reset();
                float sx = 18.5f, sy = 5f, s = 3f, q = 0.6f;
                P.moveTo(sx, sy - s);
                P.quadTo(sx + q, sy - q, sx + s, sy);
                P.quadTo(sx + q, sy + q, sx, sy + s);
                P.quadTo(sx - q, sy + q, sx - s, sy);
                P.quadTo(sx - q, sy - q, sx, sy - s);
                P.close();
                FILL.setStrokeWidth(1f);
                c.drawPath(P, FILL);
                break;
            }

            case "bring_front":
                rrect(c, 3.5f, 3.5f, 13.5f, 13.5f, 1.5f);
                R.set(10.5f, 10.5f, 20.5f, 20.5f);
                c.drawRoundRect(R, 1.5f, 1.5f, FILL);
                break;

            case "send_back":
                R.set(3.5f, 3.5f, 13.5f, 13.5f);
                c.drawRoundRect(R, 1.5f, 1.5f, FILL);
                rrect(c, 10.5f, 10.5f, 20.5f, 20.5f, 1.5f);
                break;

            case "diagram":
                // mappa: un blocco in alto collegato a due sotto
                rrect(c, 8f, 3f, 16f, 8.5f, 1.5f);
                rrect(c, 2.5f, 15.5f, 10.5f, 21f, 1.5f);
                rrect(c, 13.5f, 15.5f, 21.5f, 21f, 1.5f);
                poly(c, false, 12, 8.5f, 12, 12, 6.5f, 12, 6.5f, 15.5f);
                line(c, 12, 12, 17.5f, 12);
                line(c, 17.5f, 12, 17.5f, 15.5f);
                break;

            case "link":
                // collegamento: due nodi e una freccia
                c.drawCircle(5.5f, 17.5f, 2.8f, STROKE);
                rrect(c, 14f, 3.5f, 21f, 9.5f, 1.5f);
                line(c, 7.6f, 15.4f, 13.2f, 9.8f);
                poly(c, false, 9.6f, 9.6f, 13.4f, 9.6f, 13.4f, 13.4f);
                break;

            case "layout":
                // disposizione automatica: albero ordinato
                rrect(c, 9f, 2.5f, 15f, 7f, 1.2f);
                rrect(c, 2.5f, 17f, 8.5f, 21.5f, 1.2f);
                rrect(c, 9f, 17f, 15f, 21.5f, 1.2f);
                rrect(c, 15.5f, 17f, 21.5f, 21.5f, 1.2f);
                line(c, 12, 7, 12, 17);
                line(c, 5.5f, 12, 18.5f, 12);
                line(c, 5.5f, 12, 5.5f, 17);
                line(c, 18.5f, 12, 18.5f, 17);
                break;

            case "speaker":
                poly(c, true, 3.5f, 9.5f, 7.5f, 9.5f, 12.5f, 5f, 12.5f, 19f, 7.5f, 14.5f, 3.5f, 14.5f);
                P.reset();
                P.moveTo(15.5f, 9f); P.quadTo(17.5f, 12f, 15.5f, 15f);
                c.drawPath(P, STROKE);
                P.reset();
                P.moveTo(18f, 6.5f); P.quadTo(22f, 12f, 18f, 17.5f);
                c.drawPath(P, STROKE);
                break;

            case "puzzle": {
                // plugin: tessera di puzzle
                P.reset();
                P.moveTo(4f, 8f);
                P.lineTo(9f, 8f);
                P.cubicTo(8f, 4.5f, 13f, 4.5f, 12f, 8f);
                P.lineTo(17f, 8f);
                P.lineTo(17f, 12f);
                P.cubicTo(20.5f, 11f, 20.5f, 16f, 17f, 15f);
                P.lineTo(17f, 20f);
                P.lineTo(4f, 20f);
                P.close();
                c.drawPath(P, STROKE);
                break;
            }

            case "blocks":
                // blocchi pronti: forme diverse
                rrect(c, 3f, 3f, 11f, 9f, 2.5f);
                c.drawCircle(17f, 6f, 3.5f, STROKE);
                poly(c, true, 7f, 13f, 11f, 17f, 7f, 21f, 3f, 17f);
                rrect(c, 13f, 14f, 21f, 20f, 0.8f);
                break;

            default:
                break;
        }
    }

    // --------------------------------------------------------------- helper

    private static void line(Canvas c, float x1, float y1, float x2, float y2) {
        c.drawLine(x1, y1, x2, y2, STROKE);
    }

    private static void poly(Canvas c, boolean close, float... pts) {
        P.reset();
        P.moveTo(pts[0], pts[1]);
        for (int i = 2; i + 1 < pts.length; i += 2) P.lineTo(pts[i], pts[i + 1]);
        if (close) P.close();
        c.drawPath(P, STROKE);
    }

    private static void rrect(Canvas c, float l, float t, float r, float b, float rad) {
        R.set(l, t, r, b);
        c.drawRoundRect(R, rad, rad, STROKE);
    }

    private static void undo(Canvas c) {
        poly(c, false, 9, 4, 4, 9, 9, 14);
        P.reset();
        P.moveTo(4f, 9f);
        P.lineTo(14.5f, 9f);
        P.cubicTo(17.6f, 9f, 20f, 11.4f, 20f, 14.5f);
        P.cubicTo(20f, 17.6f, 17.6f, 20f, 14.5f, 20f);
        P.lineTo(11f, 20f);
        c.drawPath(P, STROKE);
    }

    /** Stella a 5 punte in P. */
    private static void star() {
        P.reset();
        float cx = 12f, cy = 12.8f, ro = 9.5f, ri = 4.3f;
        for (int i = 0; i < 10; i++) {
            double a = Math.toRadians(-90 + i * 36);
            float r = (i % 2 == 0) ? ro : ri;
            float x = cx + (float) Math.cos(a) * r;
            float y = cy + (float) Math.sin(a) * r;
            if (i == 0) P.moveTo(x, y); else P.lineTo(x, y);
        }
        P.close();
    }

    /** Ingranaggio a 8 denti in P. */
    private static void gear() {
        P.reset();
        float cx = 12f, cy = 12f, ro = 9.5f, ri = 7.2f;
        boolean first = true;
        for (int i = 0; i < 8; i++) {
            float a = i * 45f;
            float[] ang = {a - 17f, a - 9f, a + 9f, a + 17f};
            float[] rad = {ri, ro, ro, ri};
            for (int k = 0; k < 4; k++) {
                double t = Math.toRadians(ang[k]);
                float x = cx + (float) Math.cos(t) * rad[k];
                float y = cy + (float) Math.sin(t) * rad[k];
                if (first) { P.moveTo(x, y); first = false; } else P.lineTo(x, y);
            }
        }
        P.close();
    }

    /** Mano con l'indice alzato ("disegna col dito"). */
    private static void hand(Canvas c) {
        P.reset();
        P.moveTo(9f, 15.3f);
        P.lineTo(9f, 4.5f);
        R.set(9f, 3f, 12f, 6f);
        P.arcTo(R, 180f, 180f, false);          // punta dell'indice
        P.lineTo(12f, 11f);
        R.set(12f, 9.5f, 15f, 12.5f);
        P.arcTo(R, 180f, 180f, false);          // nocca medio
        R.set(15f, 10.5f, 18f, 13.5f);
        P.arcTo(R, 180f, 180f, false);          // nocca anulare
        P.lineTo(18f, 16f);
        P.cubicTo(18f, 19.5f, 15.5f, 21f, 13f, 21f);
        P.lineTo(12f, 21f);
        P.cubicTo(9.5f, 21f, 8f, 20f, 6.5f, 18f);
        P.lineTo(4.4f, 15f);                    // pollice
        P.cubicTo(3.9f, 14.2f, 4.2f, 13.1f, 5.1f, 12.8f);
        P.cubicTo(5.9f, 12.5f, 6.8f, 12.8f, 7.4f, 13.5f);
        P.close();
        c.drawPath(P, STROKE);
    }
}
