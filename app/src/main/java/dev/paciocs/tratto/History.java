package dev.paciocs.tratto;

import java.util.ArrayList;
import java.util.List;

/** Annulla / ripeti. */
public class History {
    public interface Action { void undo(); void redo(); }

    private final ArrayList<Action> undo = new ArrayList<>(), redo = new ArrayList<>();
    private static final int MAX = 300;

    public void push(Action a) {
        undo.add(a);
        if (undo.size() > MAX) undo.remove(0);
        redo.clear();
    }

    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    public boolean undo() {
        if (undo.isEmpty()) return false;
        Action a = undo.remove(undo.size() - 1);
        a.undo();
        redo.add(a);
        return true;
    }

    public boolean redo() {
        if (redo.isEmpty()) return false;
        Action a = redo.remove(redo.size() - 1);
        a.redo();
        undo.add(a);
        return true;
    }

    /** Tutti gli elementi (anche le copie salvate) che la cronologia tiene per una pagina, ognuno una volta sola. */
    public void collectItems(Page p, java.util.Set<Item> out) {
        for (Action a : undo) collect(a, p, out);
        for (Action a : redo) collect(a, p, out);
    }

    private static void collect(Action a, Page p, java.util.Set<Item> out) {
        if (a instanceof PageItems && ((PageItems) a).page == p) {
            out.addAll(((PageItems) a).before); out.addAll(((PageItems) a).after);
        } else if (a instanceof Modify && ((Modify) a).page == p) {
            Modify m = (Modify) a;
            out.addAll(m.items); out.addAll(m.before); out.addAll(m.after);
        } else if (a instanceof Group) {
            for (Action b : ((Group) a).list) collect(b, p, out);
        }
    }

    /** Sostituisce la lista degli elementi di una pagina. */
    public static class PageItems implements Action {
        final Page page;
        final ArrayList<Item> before, after;
        public PageItems(Page p, List<Item> before, List<Item> after) {
            page = p; this.before = new ArrayList<>(before); this.after = new ArrayList<>(after);
        }
        public void undo() { page.items = new ArrayList<>(before); page.touch(); }
        public void redo() { page.items = new ArrayList<>(after); page.touch(); }
    }

    /** Modifica sul posto (sposta, ridimensiona, colore, testo). */
    public static class Modify implements Action {
        final Page page;
        final List<Item> items, before, after;
        public Modify(Page p, List<Item> items, List<Item> before, List<Item> after) {
            page = p; this.items = new ArrayList<>(items); this.before = before; this.after = after;
        }
        public void undo() { for (int i = 0; i < items.size(); i++) items.get(i).restoreFrom(before.get(i)); page.touch(); }
        public void redo() { for (int i = 0; i < items.size(); i++) items.get(i).restoreFrom(after.get(i)); page.touch(); }
    }

    /** Aggiunta / rimozione / spostamento di pagine. */
    public static class Pages implements Action {
        final ArrayList<Page> target, before, after;
        final Runnable onChange;
        public Pages(ArrayList<Page> target, List<Page> before, List<Page> after, Runnable onChange) {
            this.target = target; this.before = new ArrayList<>(before); this.after = new ArrayList<>(after); this.onChange = onChange;
        }
        public void undo() { target.clear(); target.addAll(before); onChange.run(); }
        public void redo() { target.clear(); target.addAll(after); onChange.run(); }
    }

    public static class Group implements Action {
        final ArrayList<Action> list = new ArrayList<>();
        public void add(Action a) { list.add(a); }
        public boolean isEmpty() { return list.isEmpty(); }
        public void undo() { for (int i = list.size() - 1; i >= 0; i--) list.get(i).undo(); }
        public void redo() { for (Action a : list) a.redo(); }
    }
}
