package dev.paciocs.tratto;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;

/** Archivio delle note: una cartella per nota con meta.json, content.bin, miniatura, audio, immagini, pdf. */
public class NoteStore {
    private static final int MAGIC = 0x54524154; // "TRAT"
    private static final int VERSION = 3;

    /** Cartella (si chiamava "materia"): può stare dentro un'altra cartella. */
    public static class Subject {
        public String id, name;
        public int color;
        /** Cartella che la contiene, "" se è al primo livello. */
        public String parent = "";
        /** Sottocartelle nascoste nella barra laterale. */
        public boolean collapsed;
        /** Divisore delle versioni precedenti (solo per la migrazione). */
        public String group = "";
        /** Ordine manuale nella barra laterale. */
        public int order = 0;
    }

    /** Divisore: raggruppa più materie (es. "Università", "Lavoro"). */
    public static class Group {
        public String id, name;
        public boolean collapsed;
        public int order = 0;
    }

    private final File root;
    private final File subjectsFile, groupsFile;
    private final Context ctx;

    public NoteStore(Context ctx) {
        root = new File(ctx.getFilesDir(), "notes");
        root.mkdirs();
        subjectsFile = new File(ctx.getFilesDir(), "subjects.json");
        groupsFile = new File(ctx.getFilesDir(), "groups.json");
        this.ctx = ctx.getApplicationContext();
    }

    // ---------- materie ----------

    public ArrayList<Subject> loadSubjects() {
        ArrayList<Subject> list = new ArrayList<>();
        try {
            if (!subjectsFile.exists()) return list;
            JSONArray a = new JSONArray(readText(subjectsFile));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Subject s = new Subject();
                s.id = o.getString("id");
                s.name = o.getString("name");
                s.color = o.optInt("color", 0xFF3A6EA5);
                s.group = o.optString("group", "");
                s.parent = o.optString("parent", "");
                s.collapsed = o.optBoolean("collapsed", false);
                s.order = o.optInt("order", i);
                list.add(s);
            }
        } catch (Exception e) { e.printStackTrace(); }
        Collections.sort(list, (a, b) -> Integer.compare(a.order, b.order));
        return migrateGroups(list);
    }

    /** I divisori delle versioni precedenti diventano cartelle, con dentro le loro materie. */
    private ArrayList<Subject> migrateGroups(ArrayList<Subject> list) {
        if (!groupsFile.exists()) return list;
        ArrayList<Group> gs = loadGroups();
        ArrayList<Subject> out = new ArrayList<>();
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (Group g : gs) ids.add(g.id);
        for (Subject s : list) if (s.group == null || !ids.contains(s.group)) out.add(s);
        for (Group g : gs) {
            Subject f = new Subject();
            f.id = g.id;
            f.name = g.name;
            f.color = 0xFF8A8A92;
            f.collapsed = g.collapsed;
            out.add(f);
            for (Subject s : list) if (g.id.equals(s.group)) { s.parent = g.id; out.add(s); }
        }
        for (Subject s : out) s.group = "";
        saveSubjects(out);
        //noinspection ResultOfMethodCallIgnored
        groupsFile.renameTo(new File(groupsFile.getParentFile(), "groups.migrated.json"));
        return out;
    }

    public ArrayList<Group> loadGroups() {
        ArrayList<Group> list = new ArrayList<>();
        try {
            if (!groupsFile.exists()) return list;
            JSONArray a = new JSONArray(readText(groupsFile));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Group g = new Group();
                g.id = o.getString("id");
                g.name = o.getString("name");
                g.collapsed = o.optBoolean("collapsed", false);
                g.order = o.optInt("order", i);
                list.add(g);
            }
        } catch (Exception e) { e.printStackTrace(); }
        Collections.sort(list, (a, b) -> Integer.compare(a.order, b.order));
        return list;
    }

    public void saveGroups(ArrayList<Group> list) {
        try {
            JSONArray a = new JSONArray();
            for (int i = 0; i < list.size(); i++) {
                Group g = list.get(i);
                JSONObject o = new JSONObject();
                o.put("id", g.id); o.put("name", g.name); o.put("collapsed", g.collapsed); o.put("order", i);
                a.put(o);
            }
            writeTextAtomic(groupsFile, a.toString());
        } catch (Exception e) { e.printStackTrace(); }
    }

    public void saveSubjects(ArrayList<Subject> list) {
        try {
            JSONArray a = new JSONArray();
            for (Subject s : list) {
                JSONObject o = new JSONObject();
                o.put("id", s.id); o.put("name", s.name); o.put("color", s.color);
                o.put("parent", s.parent == null ? "" : s.parent); o.put("collapsed", s.collapsed);
                o.put("order", list.indexOf(s));
                a.put(o);
            }
            writeTextAtomic(subjectsFile, a.toString());
        } catch (Exception e) { e.printStackTrace(); }
    }

    // ---------- note ----------

    public Note create(String title, String subject) {
        Note n = new Note();
        n.id = UUID.randomUUID().toString();
        n.dir = new File(root, n.id);
        n.dir.mkdirs();
        n.title = title;
        n.subject = subject == null ? "" : subject;
        n.created = n.modified = System.currentTimeMillis();
        n.pages = new ArrayList<>();
        n.horizontal = Settings.defaultHorizontal(ctx);
        n.pages.add(n.newPage());
        n.pageCount = 1;
        return n;
    }

    /** Nuova lavagna infinita. */
    public Note createWhiteboard(String title, String subject, int template, int paper) {
        Note n = create(title, subject);
        n.whiteboard = true;
        n.template = template;
        n.paper = paper;
        n.pages.clear();
        n.pages.add(n.newPage());
        return n;
    }

    public File root() { return root; }

    public ArrayList<Note> listNotes() {
        ArrayList<Note> list = new ArrayList<>();
        File[] dirs = root.listFiles();
        if (dirs == null) return list;
        for (File d : dirs) {
            if (!d.isDirectory()) continue;
            try {
                Note n = loadMeta(d);
                if (n != null) list.add(n);
            } catch (Exception e) { e.printStackTrace(); }
        }
        Collections.sort(list, (a, b) -> Long.compare(b.modified, a.modified));
        return list;
    }

    public Note loadMeta(File d) throws Exception {
        File m = new File(d, "meta.json");
        if (!m.exists()) return null;
        JSONObject o = new JSONObject(readText(m));
        Note n = new Note();
        n.dir = d;
        PluginPapers.loadFromNote(d);
        n.id = o.getString("id");
        n.title = o.optString("title", "Senza titolo");
        n.subject = o.optString("subject", "");
        n.created = o.optLong("created");
        n.modified = o.optLong("modified");
        n.template = o.optInt("template", Templates.LINES);
        n.sizeIndex = o.optInt("size", 0);
        n.paper = o.optInt("paper", 0xFFFFFFFF);
        n.hasPdf = o.optBoolean("pdf", false);
        n.whiteboard = o.optBoolean("whiteboard", false);
        n.horizontal = o.optBoolean("horizontal", false);
        n.pageCount = o.optInt("pages", 1);
        n.nextRecId = o.optInt("nextRecId", 1);
        JSONArray recs = o.optJSONArray("recordings");
        if (recs != null) for (int i = 0; i < recs.length(); i++) {
            JSONObject r = recs.getJSONObject(i);
            Note.Recording rec = new Note.Recording();
            rec.id = r.getInt("id");
            rec.file = r.getString("file");
            rec.durationMs = r.optLong("duration");
            rec.created = r.optLong("created");
            n.recordings.add(rec);
        }
        return n;
    }

    public Note load(String id) throws Exception {
        File d = new File(root, id);
        Note n = loadMeta(d);
        if (n == null) throw new IOException("Nota non trovata");
        n.pages = new ArrayList<>();
        File c = new File(d, "content.bin");
        if (c.exists()) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(c), 1 << 16))) {
                if (in.readInt() != MAGIC) throw new IOException("Formato non valido");
                int version = in.readInt();
                int pc = in.readInt();
                for (int p = 0; p < pc; p++) {
                    Page pg = new Page();
                    pg.w = in.readFloat(); pg.h = in.readFloat(); pg.pdfIndex = in.readInt();
                    pg.template = in.readInt(); pg.paper = in.readInt();
                    int ic = in.readInt();
                    for (int i = 0; i < ic; i++) {
                        int t = in.readByte();
                        if (t == Item.TYPE_STROKE) {
                            Stroke s = new Stroke();
                            s.tool = in.readByte(); s.style = in.readByte(); s.color = in.readInt(); s.width = in.readFloat();
                            s.uniform = in.readBoolean(); s.recId = in.readInt(); s.timeMs = in.readInt();
                            int np = in.readInt();
                            s.xs = new float[Math.max(np, 4)]; s.ys = new float[Math.max(np, 4)]; s.ps = new float[Math.max(np, 4)];
                            // punti letti in blocco (stesso formato big-endian di readFloat, molto più veloce)
                            byte[] buf = new byte[np * 12];
                            in.readFully(buf);
                            java.nio.FloatBuffer fb = java.nio.ByteBuffer.wrap(buf).asFloatBuffer();
                            for (int k = 0; k < np; k++) { s.xs[k] = fb.get(); s.ys[k] = fb.get(); s.ps[k] = fb.get(); }
                            s.n = np;
                            pg.items.add(s);
                        } else if (t == Item.TYPE_TEXT) {
                            TextItem ti = new TextItem();
                            ti.x = in.readFloat(); ti.y = in.readFloat(); ti.w = in.readFloat(); ti.size = in.readFloat();
                            ti.color = in.readInt(); ti.style = in.readInt(); ti.text = in.readUTF();
                            if (version >= 2) ti.lineStep = in.readFloat();
                            if (version >= 3) {
                                int rc = in.readInt();
                                ArrayList<TextItem.Run> rs = new ArrayList<>();
                                for (int k = 0; k < rc; k++) rs.add(new TextItem.Run(in.readInt(), in.readInt(), in.readInt(), in.readInt()));
                                ti.setRuns(rs);
                            }
                            pg.items.add(ti);
                        } else if (t == Item.TYPE_IMAGE) {
                            ImageItem im = new ImageItem();
                            im.x = in.readFloat(); im.y = in.readFloat(); im.w = in.readFloat(); im.h = in.readFloat();
                            im.file = in.readUTF();
                            pg.items.add(im);
                        } else throw new IOException("Elemento sconosciuto " + t);
                    }
                    n.pages.add(pg);
                }
            }
        }
        if (n.pages.isEmpty()) n.pages.add(n.newPage());
        return n;
    }

    /** Fotografia della nota pronta da scrivere: si prepara sul thread dell'interfaccia, si scrive altrove. */
    public static final class Snapshot { File dir; byte[] content; String meta; String papers; }

    public Snapshot snapshot(Note n) throws IOException {
        Snapshot s = new Snapshot();
        s.dir = n.dir;
        if (n.pages != null) {
            n.pageCount = n.pages.size();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(1 << 16);
            writeContent(n, new DataOutputStream(bos));
            s.content = bos.toByteArray();
            s.papers = PluginPapers.jsonFor(n);
        }
        s.meta = metaJson(n);
        return s;
    }

    public void write(Snapshot s) throws IOException {
        s.dir.mkdirs();
        if (s.content != null) {
            File tmp = new File(s.dir, "content.bin.tmp");
            try (FileOutputStream fo = new FileOutputStream(tmp)) { fo.write(s.content); fo.getFD().sync(); }
            File c = new File(s.dir, "content.bin");
            if (!tmp.renameTo(c)) { c.delete(); if (!tmp.renameTo(c)) throw new IOException("Salvataggio fallito"); }
        }
        writeTextAtomic(new File(s.dir, "meta.json"), s.meta);
        // carte dei plugin usate dalla nota (così si vede uguale anche senza il plugin)
        if (s.papers != null) writeTextAtomic(new File(s.dir, PluginPapers.FILE), s.papers);
    }

    public void save(Note n) throws IOException { write(snapshot(n)); }

    private void writeContent(Note n, DataOutputStream out) throws IOException {
            {
                out.writeInt(MAGIC);
                out.writeInt(VERSION);
                out.writeInt(n.pages.size());
                for (Page pg : n.pages) {
                    out.writeFloat(pg.w); out.writeFloat(pg.h); out.writeInt(pg.pdfIndex);
                    out.writeInt(pg.template); out.writeInt(pg.paper);
                    out.writeInt(pg.items.size());
                    for (Item it : pg.items) {
                        out.writeByte(it.type());
                        if (it instanceof Stroke) {
                            Stroke s = (Stroke) it;
                            out.writeByte(s.tool); out.writeByte(s.style); out.writeInt(s.color); out.writeFloat(s.width);
                            out.writeBoolean(s.uniform); out.writeInt(s.recId); out.writeInt(s.timeMs);
                            out.writeInt(s.n);
                            // punti scritti in blocco (stesso formato big-endian di writeFloat)
                            java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocate(s.n * 12);
                            java.nio.FloatBuffer fb = bb.asFloatBuffer();
                            for (int k = 0; k < s.n; k++) { fb.put(s.xs[k]); fb.put(s.ys[k]); fb.put(s.ps[k]); }
                            out.write(bb.array(), 0, s.n * 12);
                        } else if (it instanceof TextItem) {
                            TextItem t = (TextItem) it;
                            out.writeFloat(t.x); out.writeFloat(t.y); out.writeFloat(t.w); out.writeFloat(t.size);
                            out.writeInt(t.color); out.writeInt(t.style); out.writeUTF(t.text);
                            out.writeFloat(t.lineStep);
                            out.writeInt(t.runs.size());
                            for (TextItem.Run r : t.runs) { out.writeInt(r.start); out.writeInt(r.end); out.writeInt(r.kind); out.writeInt(r.value); }
                        } else if (it instanceof ImageItem) {
                            ImageItem im = (ImageItem) it;
                            out.writeFloat(im.x); out.writeFloat(im.y); out.writeFloat(im.w); out.writeFloat(im.h);
                            out.writeUTF(im.file);
                        }
                    }
                }
            }
            out.flush();
    }

    public void saveMeta(Note n) throws IOException {
        writeTextAtomic(new File(n.dir, "meta.json"), metaJson(n));
    }

    private String metaJson(Note n) throws IOException {
        try {
            JSONObject o = new JSONObject();
            o.put("id", n.id); o.put("title", n.title); o.put("subject", n.subject);
            o.put("created", n.created); o.put("modified", n.modified);
            o.put("template", n.template); o.put("size", n.sizeIndex); o.put("paper", n.paper); o.put("pdf", n.hasPdf); o.put("whiteboard", n.whiteboard); o.put("horizontal", n.horizontal);
            o.put("pages", n.pageCount); o.put("nextRecId", n.nextRecId);
            JSONArray recs = new JSONArray();
            for (Note.Recording r : n.recordings) {
                JSONObject ro = new JSONObject();
                ro.put("id", r.id); ro.put("file", r.file); ro.put("duration", r.durationMs); ro.put("created", r.created);
                recs.put(ro);
            }
            o.put("recordings", recs);
            return o.toString();
        } catch (org.json.JSONException e) { throw new IOException(e); }
    }

    public void delete(Note n) { deleteRec(n.dir); }

    public Note duplicate(Note src) throws Exception {
        String id = UUID.randomUUID().toString();
        File d = new File(root, id);
        copyDir(src.dir, d);
        Note n = loadMeta(d);
        n.id = id;
        n.title = src.title + " (copia)";
        n.created = n.modified = System.currentTimeMillis();
        saveMeta(n);
        return n;
    }

    // ---------- utilità file ----------

    public static String readText(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            return new String(readAll(in), StandardCharsets.UTF_8);
        }
    }

    public static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[1 << 15];
        int r;
        while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
        return bo.toByteArray();
    }

    public static void writeTextAtomic(File f, String s) throws IOException {
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) { out.write(s.getBytes(StandardCharsets.UTF_8)); }
        if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw new IOException("Scrittura fallita"); }
    }

    public static void copyStream(InputStream in, File dst) throws IOException {
        try (OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
    }

    static void copyDir(File src, File dst) throws IOException {
        dst.mkdirs();
        File[] fs = src.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            File t = new File(dst, f.getName());
            if (f.isDirectory()) copyDir(f, t);
            else try (InputStream in = new FileInputStream(f)) { copyStream(in, t); }
        }
    }

    static void deleteRec(File f) {
        File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) deleteRec(c);
        f.delete();
    }
}
