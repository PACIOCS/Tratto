package dev.paciocs.tratto;

import android.graphics.Matrix;
import android.graphics.RectF;

public class ImageItem extends Item {
    public float x, y, w, h;
    public String file;

    @Override public int type() { return TYPE_IMAGE; }

    @Override public RectF bounds() { return new RectF(x, y, x + w, y + h); }

    @Override public Item copy() {
        ImageItem i = new ImageItem();
        i.restoreFrom(this);
        return i;
    }

    @Override public void restoreFrom(Item o) {
        ImageItem i = (ImageItem) o;
        x = i.x; y = i.y; w = i.w; h = i.h; file = i.file;
    }

    @Override public void transform(Matrix m, float scale) {
        float[] p = {x, y};
        m.mapPoints(p);
        x = p[0]; y = p[1];
        w *= scale; h *= scale;
    }
}
