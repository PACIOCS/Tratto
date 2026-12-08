package dev.paciocs.tratto;

import java.util.ArrayList;

public class Page {
    public static final float WIDTH = 1000f;
    /** 1 mm in unità pagina (A4 = 210 mm = 1000 unità). */
    public static final float MM = WIDTH / 210f;

    public static final float[][] SIZES = {
            {1000f, 1414f}, // A4 verticale
            {1000f, 707f},  // A4 orizzontale
            {1000f, 1294f}, // Letter
            {1000f, 1000f}, // Quadrata
            {1000f, 2828f}, // Lunga (doppia A4)
    };
    public static final String[] SIZE_NAMES = {"A4 verticale", "A4 orizzontale", "Letter", "Quadrata", "Lunga (2×A4)"};

    public float w = WIDTH, h = 1414f;
    public int template = Templates.LINES;
    public int paper = 0xFFFFFFFF;
    /** Indice della pagina del PDF sorgente usata come sfondo, -1 se nessuna. */
    public int pdfIndex = -1;
    public ArrayList<Item> items = new ArrayList<>();
    /** Incrementato ad ogni modifica, per sapere quando ridisegnare la cache. */
    public int version = 0;

    public void touch() { version++; }

    public boolean isDark() { return Templates.isDark(paper); }

    public Page blankLike() {
        Page p = new Page();
        p.w = w; p.h = h; p.template = template; p.paper = paper;
        return p;
    }

    public Page deepCopy() {
        Page p = blankLike();
        p.pdfIndex = pdfIndex;
        for (Item it : items) p.items.add(it.copy());
        return p;
    }
}
