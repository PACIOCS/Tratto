package dev.paciocs.tratto;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Backup e ripristino dell'intera libreria in un file zip:
 * manifest.json, subjects.json, groups.json e notes/&lt;id&gt;/** (i file *.tmp sono esclusi).
 */
public final class BackupTools {
    private BackupTools() {}

    public static final String APP = "Tratto";
    public static final int VERSION = 1;
    private static final String MANIFEST = "manifest.json";
    private static final String SUBJECTS = "subjects.json";
    private static final String GROUPS = "groups.json";
    private static final String NOTES = "notes/";

    // ---------------- esportazione ----------------

    /** Scrive il backup su {@code out}. Lo stream non viene chiuso. */
    static void exportAll(Context ctx, NoteStore store, OutputStream out) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(out);
        try {
            JSONObject m = new JSONObject();
            m.put("app", APP);
            m.put("version", VERSION);
            m.put("created", System.currentTimeMillis());
            putBytes(zip, MANIFEST, m.toString().getBytes(StandardCharsets.UTF_8));
        } catch (org.json.JSONException e) {
            throw new IOException(e);
        }
        File subjects = new File(ctx.getFilesDir(), SUBJECTS);
        if (subjects.isFile()) putFile(zip, SUBJECTS, subjects);
        File groups = new File(ctx.getFilesDir(), GROUPS);
        if (groups.isFile()) putFile(zip, GROUPS, groups);
        File root = store.root();
        File[] dirs = root.listFiles();
        if (dirs != null) for (File d : dirs) {
            if (d.isDirectory() && new File(d, "meta.json").isFile()) addDir(zip, NOTES + d.getName() + "/", d);
        }
        zip.finish();
        zip.flush();
    }

    /** Backup di una sola nota (stesso formato di {@link #exportAll}, ripristinabile con importAll). */
    static void exportNote(Context ctx, File noteDir, OutputStream out) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(out);
        try {
            JSONObject m = new JSONObject();
            m.put("app", APP);
            m.put("version", VERSION);
            m.put("created", System.currentTimeMillis());
            putBytes(zip, MANIFEST, m.toString().getBytes(StandardCharsets.UTF_8));
        } catch (org.json.JSONException e) {
            throw new IOException(e);
        }
        File subjects = new File(ctx.getFilesDir(), SUBJECTS);
        if (subjects.isFile()) putFile(zip, SUBJECTS, subjects);
        File groups = new File(ctx.getFilesDir(), GROUPS);
        if (groups.isFile()) putFile(zip, GROUPS, groups);
        addDir(zip, NOTES + noteDir.getName() + "/", noteDir);
        zip.finish();
        zip.flush();
    }

    private static void addDir(ZipOutputStream zip, String prefix, File dir) throws IOException {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String name = f.getName();
            if (f.isDirectory()) addDir(zip, prefix + name + "/", f);
            else if (f.isFile() && !name.endsWith(".tmp")) putFile(zip, prefix + name, f);
        }
    }

    private static void putFile(ZipOutputStream zip, String name, File f) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setTime(f.lastModified());
        zip.putNextEntry(e);
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) zip.write(buf, 0, r);
        }
        zip.closeEntry();
    }

    private static void putBytes(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    // ---------------- ripristino ----------------

    /**
     * Importa un backup. Le note il cui id esiste già vengono importate come copie con un nuovo id;
     * le materie vengono unite per id. Restituisce il numero di note importate. Lo stream non viene chiuso.
     */
    static int importAll(Context ctx, NoteStore store, InputStream in) throws IOException {
        File staging = new File(ctx.getFilesDir(), "restore-" + UUID.randomUUID());
        if (!staging.mkdirs()) throw new IOException("Impossibile preparare il ripristino");
        try {
            String stagingPath = staging.getCanonicalPath() + File.separator;
            boolean manifestOk = false;
            ZipInputStream zip = new ZipInputStream(in);
            ZipEntry e;
            byte[] buf = new byte[1 << 16];
            while ((e = zip.getNextEntry()) != null) {
                String name = e.getName();
                checkName(name);
                if (e.isDirectory()) { zip.closeEntry(); continue; }
                if (name.equals(MANIFEST)) {
                    manifestOk = checkManifest(NoteStore.readAll(zip));
                } else if (name.equals(SUBJECTS) || name.equals(GROUPS) || (name.startsWith(NOTES) && !name.endsWith(".tmp"))) {
                    File dst = new File(staging, name);
                    if (!dst.getCanonicalPath().startsWith(stagingPath)) throw new IOException("Voce non valida nel backup: " + name);
                    File parent = dst.getParentFile();
                    if (parent != null) parent.mkdirs();
                    try (OutputStream out = new FileOutputStream(dst)) {
                        int r;
                        while ((r = zip.read(buf)) > 0) out.write(buf, 0, r);
                    }
                }
                zip.closeEntry();
            }
            if (!manifestOk) throw new IOException("Il file non è un backup di Tratto");

            // note
            int count = 0;
            File root = store.root();
            root.mkdirs();
            File[] dirs = new File(staging, "notes").listFiles();
            if (dirs != null) for (File d : dirs) {
                File meta = new File(d, "meta.json");
                if (!d.isDirectory() || !meta.isFile()) continue;
                String id = d.getName();
                JSONObject o;
                try {
                    o = new JSONObject(NoteStore.readText(meta));
                } catch (Exception ex) {
                    continue; // meta.json illeggibile: nota scartata
                }
                if (!safeId(id) || new File(root, id).exists()) id = UUID.randomUUID().toString();
                if (!id.equals(o.optString("id"))) {
                    try { o.put("id", id); } catch (org.json.JSONException ex) { throw new IOException(ex); }
                    NoteStore.writeTextAtomic(meta, o.toString());
                }
                File target = new File(root, id);
                if (!d.renameTo(target)) {
                    NoteStore.copyDir(d, target);
                }
                count++;
            }

            // divisori e materie
            File grp = new File(staging, GROUPS);
            if (grp.isFile()) mergeGroups(store, grp);
            File subj = new File(staging, SUBJECTS);
            if (subj.isFile()) mergeSubjects(store, subj);
            return count;
        } finally {
            NoteStore.deleteRec(staging);
        }
    }

    /** Rifiuta percorsi assoluti e qualsiasi risalita di cartella. */
    private static void checkName(String name) throws IOException {
        if (name == null || name.isEmpty() || name.contains("..") || name.startsWith("/") || name.startsWith("\\")
                || name.contains("\\") || name.contains(":") || name.indexOf('\0') >= 0) {
            throw new IOException("Voce non valida nel backup: " + name);
        }
    }

    private static boolean safeId(String id) {
        return !id.isEmpty() && id.length() <= 64 && id.matches("[A-Za-z0-9_-]+");
    }

    private static boolean checkManifest(byte[] data) {
        try {
            JSONObject m = new JSONObject(new String(data, StandardCharsets.UTF_8));
            return APP.equals(m.optString("app")) && m.optInt("version", 0) >= 1;
        } catch (Exception e) {
            return false;
        }
    }

    private static void mergeGroups(NoteStore store, File f) {
        try {
            ArrayList<NoteStore.Group> list = store.loadGroups();
            HashSet<String> ids = new HashSet<>();
            for (NoteStore.Group g : list) ids.add(g.id);
            JSONArray a = new JSONArray(NoteStore.readText(f));
            boolean changed = false;
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "");
                if (id.isEmpty() || ids.contains(id)) continue;
                NoteStore.Group g = new NoteStore.Group();
                g.id = id;
                g.name = o.optString("name", "Divisore");
                g.collapsed = o.optBoolean("collapsed", false);
                list.add(g);
                ids.add(id);
                changed = true;
            }
            if (changed) store.saveGroups(list);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static void mergeSubjects(NoteStore store, File f) {
        try {
            ArrayList<NoteStore.Subject> list = store.loadSubjects();
            HashSet<String> ids = new HashSet<>();
            for (NoteStore.Subject s : list) ids.add(s.id);
            JSONArray a = new JSONArray(NoteStore.readText(f));
            boolean changed = false;
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "");
                if (id.isEmpty() || ids.contains(id)) continue;
                NoteStore.Subject s = new NoteStore.Subject();
                s.id = id;
                s.name = o.optString("name", "Materia");
                s.color = o.optInt("color", 0xFF3A6EA5);
                s.group = o.optString("group", "");
                list.add(s);
                ids.add(id);
                changed = true;
            }
            if (changed) store.saveSubjects(list);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
