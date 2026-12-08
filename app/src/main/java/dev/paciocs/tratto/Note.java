package dev.paciocs.tratto;

import java.io.File;
import java.util.ArrayList;

public class Note {
    public static class Recording {
        public int id;
        public String file;
        public long durationMs;
        public long created;
    }

    public String id;
    public String title = "Senza titolo";
    public String subject = "";
    public long created, modified;
    /** Modello, carta e formato per le nuove pagine. */
    public int template = Templates.LINES;
    public int paper = 0xFFFFFFFF;
    public int sizeIndex = 0;
    public boolean hasPdf = false;
    /** Lavagna infinita: una sola pagina enorme che si allarga mentre scrivi. */
    public boolean whiteboard = false;
    /** Scorrimento delle pagine: false = verticale, true = orizzontale. */
    public boolean horizontal = false;
    public static final float WB_SIZE = 6000f;
    public int pageCount = 0;
    public int nextRecId = 1;
    public ArrayList<Recording> recordings = new ArrayList<>();

    /** Caricate solo nell'editor. */
    public ArrayList<Page> pages;

    public File dir;

    public File file(String name) { return new File(dir, name); }

    public Recording recording(int id) {
        for (Recording r : recordings) if (r.id == id) return r;
        return null;
    }

    public Page newPage() {
        Page p = new Page();
        if (whiteboard) {
            p.w = WB_SIZE; p.h = WB_SIZE; p.template = template; p.paper = paper;
            return p;
        }
        p.w = Page.SIZES[sizeIndex][0]; p.h = Page.SIZES[sizeIndex][1];
        p.template = template; p.paper = paper;
        return p;
    }
}
