package dev.paciocs.tratto;

import android.graphics.Matrix;
import android.graphics.RectF;

/** Elemento di una pagina: tratto, testo o immagine. Coordinate in unità pagina (larghezza 1000). */
public abstract class Item {
    public static final int TYPE_STROKE = 1, TYPE_TEXT = 2, TYPE_IMAGE = 3;

    public abstract int type();
    public abstract RectF bounds();
    public abstract Item copy();
    public abstract void restoreFrom(Item other);
    public abstract void transform(Matrix m, float scale);
}
