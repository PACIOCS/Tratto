package dev.paciocs.tratto;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Backup automatico delle note nella cartella "Tratto" di Google Drive.
 * In «Tratto» c'è il PDF leggibile di ogni nota; in «Tratto/Backup» il file "&lt;titolo&gt;.tratto" (zip nel formato
 * del backup, ripristinabile), con l'id della nota nelle appProperties. Si caricano solo le note cambiate.
 * Le note eliminate dal tablet restano su Drive (è un backup, non una sincronizzazione).
 */
public final class DriveBackup {
    private DriveBackup() {}

    private static final int JOB_SOON = 7101, JOB_DAILY = 7102;

    // ---------------------------------------------------------------- preferenze

    private static SharedPreferences p(Context c) { return Settings.prefs(c); }
    private static SharedPreferences state(Context c) {
        return c.getApplicationContext().getSharedPreferences("drive_state", Context.MODE_PRIVATE);
    }

    public static boolean connected(Context c) { return !email(c).isEmpty(); }
    public static String email(Context c) { return p(c).getString("drive_email", ""); }
    /** Quando fare il backup. */
    public static final int MODE_ON_CHANGE = 0, MODE_DAILY = 1, MODE_MANUAL = 2;
    public static final String[] MODE_NAMES = {"Dopo ogni modifica", "Una volta al giorno", "Solo a mano"};
    public static final String[] MODE_HINTS = {
            "Pochi secondi dopo che chiudi una nota modificata", "Un controllo al giorno, quando c'è rete", "Solo quando premi «Esegui il backup ora»"};
    public static int mode(Context c) { return Math.max(0, Math.min(2, p(c).getInt("drive_mode", MODE_ON_CHANGE))); }
    public static void setMode(Context c, int m) { p(c).edit().putInt("drive_mode", m).apply(); schedule(c, false); }
    public static boolean auto(Context c) { return mode(c) != MODE_MANUAL; }
    /** L'utente ha già scelto le opzioni di backup (finestra mostrata al primo collegamento). */
    public static boolean configured(Context c) { return p(c).getBoolean("drive_configured", false); }
    public static void setConfigured(Context c) { p(c).edit().putBoolean("drive_configured", true).apply(); }
    public static boolean wifiOnly(Context c) { return p(c).getBoolean("drive_wifi", false); }
    public static void setWifiOnly(Context c, boolean v) { p(c).edit().putBoolean("drive_wifi", v).apply(); schedule(c, false); }
    public static long lastRun(Context c) { return p(c).getLong("drive_last", 0); }
    public static String lastError(Context c) { return p(c).getString("drive_error", ""); }

    public static void onConnected(Context c, String email) {
        p(c).edit().putString("drive_email", email).remove("drive_error").apply();
        state(c).edit().clear().apply();
        schedule(c, true);
    }

    public static void disconnect(Context c) {
        p(c).edit().remove("drive_email").remove("drive_folder").remove("drive_pdf_folder").remove("drive_backup_folder").remove("drive_error").apply();
        state(c).edit().clear().apply();
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js != null) { js.cancel(JOB_SOON); js.cancel(JOB_DAILY); }
    }

    // ---------------------------------------------------------------- pianificazione

    /** Backup a breve (dopo aver chiuso una nota) e il controllo giornaliero di sicurezza. */
    public static void schedule(Context c, boolean soon) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        if (!connected(c) || !auto(c)) { js.cancel(JOB_SOON); js.cancel(JOB_DAILY); return; }
        int net = wifiOnly(c) ? JobInfo.NETWORK_TYPE_UNMETERED : JobInfo.NETWORK_TYPE_ANY;
        ComponentName cn = new ComponentName(c, Job.class);
        if (soon && mode(c) == MODE_ON_CHANGE) {
            js.schedule(new JobInfo.Builder(JOB_SOON, cn)
                    .setRequiredNetworkType(net)
                    .setMinimumLatency(20_000)
                    .setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .build());
        }
        js.schedule(new JobInfo.Builder(JOB_DAILY, cn)
                .setRequiredNetworkType(net)
                .setPeriodic(24L * 3600 * 1000)
                .setPersisted(true)
                .build());
    }

    public static class Job extends JobService {
        private Thread worker;

        @Override public boolean onStartJob(JobParameters params) {
            worker = new Thread(() -> {
                boolean retry = false;
                try { run(getApplicationContext(), null); }
                catch (Throwable t) { retry = !(t instanceof NeedsConsent); }
                jobFinished(params, retry && params.getJobId() == JOB_SOON);
            }, "drive-backup");
            worker.start();
            return true;
        }

        @Override public boolean onStopJob(JobParameters params) {
            if (worker != null) worker.interrupt();
            return true;
        }
    }

    /** Il permesso per Drive va ridato aprendo le impostazioni. */
    public static final class NeedsConsent extends IOException {
        NeedsConsent() { super("Serve di nuovo il permesso per Google Drive: aprilo da Impostazioni › Google Drive"); }
    }

    public interface Progress { void on(String msg); }

    // ---------------------------------------------------------------- backup

    private static final Object LOCK = new Object();

    /** Carica le note nuove o modificate. Restituisce quante ne ha caricate. Bloccante. */
    public static int run(Context c, Progress progress) throws Exception {
        synchronized (LOCK) {
            if (!connected(c)) return 0;
            try {
                int n = runLocked(c, progress);
                p(c).edit().putLong("drive_last", System.currentTimeMillis()).remove("drive_error").apply();
                return n;
            } catch (Exception e) {
                p(c).edit().putString("drive_error", Net.explain(e)).apply();
                throw e;
            }
        }
    }

    private static String token(Context c) throws Exception {
        String t = Drive.silentToken(c);
        if (t == null) throw new NeedsConsent();
        return t;
    }

    private static String folderId(Context c, String token) throws IOException {
        String id = p(c).getString("drive_folder", "");
        if (id.isEmpty()) {
            id = Drive.folder(token, Drive.FOLDER, "root");
            p(c).edit().putString("drive_folder", id).apply();
        }
        return id;
    }

    /** «Tratto/Backup»: i file .tratto per il ripristino, fuori dalla vista. */
    private static String backupFolderId(Context c, String token, String parent) throws IOException {
        String id = p(c).getString("drive_backup_folder", "");
        if (id.isEmpty()) {
            id = Drive.folder(token, "Backup", parent);
            p(c).edit().putString("drive_backup_folder", id).apply();
        }
        return id;
    }

    /**
     * Disposizione della 0.7 (.tratto in «Tratto», PDF facoltativi in «Tratto/PDF») → quella attuale
     * (PDF in «Tratto», .tratto in «Tratto/Backup»): sposta i file già caricati, senza ricaricarli.
     */
    private static void migrateLayout(Context c, String token, String folder, String backup) throws IOException {
        if (p(c).getInt("drive_layout", 1) >= 2) return;
        for (Drive.RemoteFile f : Drive.list(token, folder))
            if ("note".equals(f.props.optString("kind"))) Drive.move(token, f.id, backup, folder);
        String oldPdf = p(c).getString("drive_pdf_folder", "");
        if (!oldPdf.isEmpty()) {
            try {
                for (Drive.RemoteFile f : Drive.list(token, oldPdf)) Drive.move(token, f.id, folder, oldPdf);
                Drive.delete(token, oldPdf);
            } catch (Net.HttpError e) {
                if (e.code != 404) throw e;
            }
        }
        p(c).edit().putInt("drive_layout", 2).remove("drive_pdf_folder").apply();
    }

    private static int runLocked(Context c, Progress progress) throws Exception {
        String token = token(c);
        NoteStore store = new NoteStore(c);
        ArrayList<Note> notes = store.listNotes();
        SharedPreferences st = state(c);
        String folder;
        try {
            folder = folderId(c, token);
            // la cartella potrebbe essere stata cestinata: se non risponde la si ricrea
            Drive.list(token, folder);
        } catch (Net.HttpError e) {
            if (e.code != 404) throw e;
            p(c).edit().remove("drive_folder").remove("drive_backup_folder").remove("drive_pdf_folder").putInt("drive_layout", 2).apply();
            st.edit().clear().apply();
            folder = folderId(c, token);
        }
        String backup;
        try {
            backup = backupFolderId(c, token, folder);
            Drive.list(token, backup);
        } catch (Net.HttpError e) {
            if (e.code != 404) throw e;
            p(c).edit().remove("drive_backup_folder").apply();
            backup = backupFolderId(c, token, folder);
        }
        if (progress != null) progress.on("Preparo la cartella su Drive…");
        migrateLayout(c, token, folder, backup);
        int done = 0;
        File tmp = new File(c.getCacheDir(), "drive-up");
        tmp.mkdirs();
        for (int i = 0; i < notes.size(); i++) {
            if (Thread.currentThread().isInterrupted()) break;
            Note n = notes.get(i);
            String[] s = st.getString(n.id, "").split("\\|", -1);
            String fileId = s.length > 0 && !s[0].isEmpty() ? s[0] : null;
            long upMod = s.length > 1 && !s[1].isEmpty() ? Long.parseLong(s[1]) : -1;
            String pdfId = s.length > 2 && !s[2].isEmpty() ? s[2] : null;
            if (upMod == n.modified && pdfId != null) continue;
            if (progress != null) progress.on("Carico «" + n.title + "» (" + (i + 1) + "/" + notes.size() + ")");
            String name = safe(n.title);
            // PDF leggibile, in vista nella cartella «Tratto»
            File pf = new File(tmp, n.id + ".pdf");
            try (OutputStream os = new FileOutputStream(pf)) {
                Note full = store.load(n.id);
                PdfTools.exportPdf(c, full, os);
            }
            JSONObject pp = Gemini.obj("noteId", n.id, "kind", "pdf");
            pdfId = uploadOrCreate(token, folder, pdfId, name + ".pdf", "application/pdf", pp, pf);
            pf.delete();
            // backup completo per il ripristino, in «Tratto/Backup»
            JSONObject props = Gemini.obj("noteId", n.id, "modified", String.valueOf(n.modified), "kind", "note");
            File zip = new File(tmp, n.id + ".tratto");
            try (OutputStream os = new FileOutputStream(zip)) { BackupTools.exportNote(c, n.dir, os); }
            fileId = uploadOrCreate(token, backup, fileId, name + ".tratto", "application/zip", props, zip);
            zip.delete();
            st.edit().putString(n.id, fileId + "|" + n.modified + "|" + pdfId).apply();
            done++;
        }
        return done;
    }

    /** Aggiorna il file esistente; se nel frattempo è stato eliminato da Drive ne crea uno nuovo. */
    private static String uploadOrCreate(String token, String folder, String id, String name, String mime, JSONObject props, File f) throws IOException {
        if (id != null) {
            try { return Drive.upload(token, folder, id, name, mime, props, f); }
            catch (Net.HttpError e) { if (e.code != 404) throw e; }
        }
        return Drive.upload(token, folder, null, name, mime, props, f);
    }

    private static String safe(String s) {
        s = s == null ? "" : s.replaceAll("[\\\\/:*?\"<>|\\n\\r]", "_").trim();
        return s.isEmpty() ? "Nota" : s;
    }

    // ---------------------------------------------------------------- ripristino

    public static final class Backup {
        public String fileId, name, noteId;
        public long size;
        public boolean existsLocally;
    }

    /** I backup delle note presenti nella cartella Tratto. */
    public static List<Backup> listBackups(Context c) throws Exception {
        String token = token(c);
        HashSet<String> local = new HashSet<>();
        for (Note n : new NoteStore(c).listNotes()) local.add(n.id);
        ArrayList<Backup> out = new ArrayList<>();
        String folder = folderId(c, token);
        ArrayList<Drive.RemoteFile> files = new ArrayList<>(Drive.list(token, folder));
        try { files.addAll(Drive.list(token, backupFolderId(c, token, folder))); }
        catch (Net.HttpError e) { if (e.code != 404) throw e; }
        HashSet<String> seen = new HashSet<>();
        for (Drive.RemoteFile f : files) {
            if (!"note".equals(f.props.optString("kind")) || !seen.add(f.id)) continue;
            Backup b = new Backup();
            b.fileId = f.id;
            b.name = f.name.endsWith(".tratto") ? f.name.substring(0, f.name.length() - 7) : f.name;
            b.noteId = f.props.optString("noteId");
            b.size = f.size;
            b.existsLocally = local.contains(b.noteId);
            out.add(b);
        }
        out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    /** Scarica e importa i backup scelti. Le note già presenti vengono importate come copie. */
    public static int restore(Context c, List<Backup> chosen, Progress progress) throws Exception {
        String token = token(c);
        NoteStore store = new NoteStore(c);
        File tmp = new File(c.getCacheDir(), "drive-down");
        tmp.mkdirs();
        int n = 0;
        for (Backup b : chosen) {
            if (progress != null) progress.on("Ripristino «" + b.name + "»");
            File f = new File(tmp, b.fileId + ".tratto");
            Drive.download(token, b.fileId, f);
            try (FileInputStream in = new FileInputStream(f)) { n += BackupTools.importAll(c, store, in); }
            f.delete();
            if (!b.existsLocally) {
                // la nota ripristinata ha lo stesso id: è già allineata con il file su Drive
                try {
                    Note rn = store.loadMeta(new File(store.root(), b.noteId));
                    if (rn != null) state(c).edit().putString(rn.id, b.fileId + "|" + rn.modified + "|").apply();
                } catch (Exception ignored) { }
            }
        }
        return n;
    }
}
