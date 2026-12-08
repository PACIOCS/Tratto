package dev.paciocs.tratto;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.vision.digitalink.common.RecognitionCandidate;
import com.google.mlkit.vision.digitalink.common.RecognitionResult;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions;
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext;
import com.google.mlkit.vision.digitalink.recognition.WritingArea;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Riconoscimento della scrittura a mano (ML Kit Digital Ink, modello italiano).
 * Tutte le callback arrivano sul thread principale.
 */
public final class Ink {
    private Ink() {}

    public interface Callback { void done(String text, Exception error); }

    /** Lingua del modello/riconoscitore in cache (da Settings.inkLanguage). */
    private static String lang;
    private static final String PREFS = "ink", KEY_READY = "ready";
    private static final String HEADER = "#ink1 ";
    private static final long POINT_MS = 10, STROKE_GAP_MS = 150;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService INDEXER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ink-index");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        return t;
    });

    private static DigitalInkRecognitionModel model;
    private static volatile DigitalInkRecognizer recognizer;
    /** Richieste ensureModel in attesa (solo thread principale). */
    private static ArrayList<Consumer<Boolean>> pending;

    // ---------------------------------------------------------------- disponibilità / modello

    /** true se i Google Play services sono presenti e aggiornati. */
    public static boolean available(Context ctx) {
        try {
            return GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx) == ConnectionResult.SUCCESS;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Allinea la cache alla lingua scelta nelle impostazioni: se è cambiata, scarta modello e
     * riconoscitore (verranno ricreati per la nuova lingua).
     */
    private static synchronized void syncLanguage(Context ctx) {
        String l = Settings.inkLanguage(ctx);
        if (l.equals(lang)) return;
        lang = l;
        model = null;
        // il vecchio riconoscitore non viene chiuso: potrebbe essere ancora in uso dall'indicizzazione
        recognizer = null;
    }

    private static synchronized DigitalInkRecognitionModel model() throws Exception {
        if (model == null) {
            String l = lang != null ? lang : "it";
            DigitalInkRecognitionModelIdentifier id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(l);
            if (id == null) throw new IllegalStateException("Modello di scrittura non disponibile per " + l);
            model = DigitalInkRecognitionModel.builder(id).build();
        }
        return model;
    }

    private static synchronized DigitalInkRecognizer createRecognizer() throws Exception {
        if (recognizer == null) {
            recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model()).build());
        }
        return recognizer;
    }

    private static void markReady(Context ctx) {
        ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_READY, true).apply();
    }

    private static boolean wasReady(Context ctx) {
        SharedPreferences p = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return p.getBoolean(KEY_READY, false);
    }

    /** Assicura che il modello italiano sia scaricato (lo scarica se serve, anche senza Wi-Fi). */
    public static void ensureModel(Context ctx, Consumer<Boolean> ready) {
        final Context app = ctx.getApplicationContext();
        onMain(() -> {
            if (pending == null) syncLanguage(app);
            if (recognizer != null) { ready.accept(true); return; }
            if (pending != null) { pending.add(ready); return; }
            pending = new ArrayList<>();
            pending.add(ready);
            final DigitalInkRecognitionModel m;
            try {
                m = model();
            } catch (Exception e) {
                finishEnsure(app, false);
                return;
            }
            RemoteModelManager mgr = RemoteModelManager.getInstance();
            mgr.isModelDownloaded(m).addOnCompleteListener(t -> {
                if (t.isSuccessful() && Boolean.TRUE.equals(t.getResult())) {
                    finishEnsure(app, true);
                } else {
                    mgr.download(m, new DownloadConditions.Builder().build())
                            .addOnCompleteListener(d -> finishEnsure(app, d.isSuccessful()));
                }
            });
        });
    }

    private static void finishEnsure(Context app, boolean ok) {
        if (ok) {
            try {
                createRecognizer();
                markReady(app);
            } catch (Exception e) {
                ok = false;
            }
        }
        ArrayList<Consumer<Boolean>> list = pending;
        pending = null;
        if (list != null) for (Consumer<Boolean> c : list) c.accept(ok);
    }

    // ---------------------------------------------------------------- riconoscimento di una selezione

    /**
     * Riconosce i tratti (in ordine di lettura, riga per riga). L'evidenziatore viene ignorato.
     * Il testo delle righe è unito con "\n". Scarica il modello se necessario.
     */
    public static void recognize(Context ctx, List<Stroke> strokes, Callback cb) {
        final ArrayList<Pts> pts = copy(strokes);
        if (pts.isEmpty()) { onMain(() -> cb.done("", null)); return; }
        ensureModel(ctx, ok -> {
            DigitalInkRecognizer rec = recognizer;
            if (!ok || rec == null) {
                cb.done(null, new IllegalStateException("Modello di riconoscimento non disponibile"));
                return;
            }
            List<List<Pts>> lines = lines(pts);
            float[] all = bounds(pts);
            float selW = Math.max(1f, all[2] - all[0]), selH = Math.max(1f, all[3] - all[1]);
            StringBuilder out = new StringBuilder();
            recognizeLines(rec, lines, 0, selW, selH, out, cb);
        });
    }

    private static void recognizeLines(DigitalInkRecognizer rec, List<List<Pts>> lines, int i,
                                       float selW, float selH, StringBuilder out, Callback cb) {
        if (i >= lines.size()) { cb.done(out.toString(), null); return; }
        List<Pts> line = lines.get(i);
        float area;
        if (lines.size() == 1) area = selH;
        else { float[] b = bounds(line); area = Math.max(1f, b[3] - b[1]); }
        RecognitionContext rc = context(selW, area, out);
        Task<RecognitionResult> t;
        try {
            t = rec.recognize(build(line), rc);
        } catch (Exception e) {
            cb.done(null, e);
            return;
        }
        t.addOnCompleteListener(r -> {
            if (!r.isSuccessful()) {
                Exception e = r.getException();
                cb.done(null, e != null ? e : new IllegalStateException("Riconoscimento fallito"));
                return;
            }
            String s = best(r.getResult());
            if (!s.isEmpty()) {
                if (out.length() > 0) out.append('\n');
                out.append(s);
            }
            recognizeLines(rec, lines, i + 1, selW, selH, out, cb);
        });
    }

    private static RecognitionContext context(float w, float h, CharSequence before) {
        String pre = before.toString().replace('\n', ' ');
        if (pre.length() > 20) pre = pre.substring(pre.length() - 20);
        return RecognitionContext.builder()
                .setPreContext(pre)
                .setWritingArea(new WritingArea(w, h))
                .build();
    }

    private static String best(RecognitionResult r) {
        if (r == null) return "";
        List<RecognitionCandidate> c = r.getCandidates();
        if (c == null || c.isEmpty() || c.get(0).getText() == null) return "";
        return c.get(0).getText().trim();
    }

    // ---------------------------------------------------------------- indicizzazione di una nota

    /**
     * Riconosce in background tutta la scrittura della nota e la salva in ink.txt (per la ricerca).
     * Va chiamata sul thread che possiede note.pages (copia subito i dati). Non scarica mai il modello:
     * se ensureModel non è mai andato a buon fine non fa nulla.
     */
    public static void indexNote(Context ctx, Note note) {
        if (note == null || note.pages == null || note.dir == null) return;
        final Context app = ctx.getApplicationContext();
        if (!wasReady(app)) return;
        syncLanguage(app);

        // copia dei dati sul thread chiamante
        final ArrayList<ArrayList<Pts>> pageStrokes = new ArrayList<>();
        final ArrayList<ArrayList<String>> pageTexts = new ArrayList<>();
        long h = 0xcbf29ce484222325L;
        h = mix(h, Settings.inkLanguage(app).hashCode()); // cambiando lingua si reindicizza
        for (Page p : note.pages) {
            ArrayList<Stroke> ss = new ArrayList<>();
            ArrayList<String> texts = new ArrayList<>();
            for (Item it : p.items) {
                if (it instanceof Stroke) ss.add((Stroke) it);
                else if (it instanceof TextItem) {
                    String s = ((TextItem) it).text;
                    if (s != null && !s.trim().isEmpty()) texts.add(s.trim());
                }
            }
            ArrayList<Pts> pts = copy(ss);
            h = mix(h, 0x50414745L); // separatore di pagina
            for (Pts s : pts) {
                h = mix(h, s.n);
                for (int i = 0; i < s.n; i++) {
                    h = mix(h, Math.round(s.xs[i] * 4f));
                    h = mix(h, Math.round(s.ys[i] * 4f));
                }
            }
            for (String s : texts) h = mix(h, s.hashCode());
            pageStrokes.add(pts);
            pageTexts.add(texts);
        }
        final String hash = Long.toHexString(h);
        final File out = note.file("ink.txt");

        INDEXER.execute(() -> {
            try {
                if (hash.equals(readHash(out))) return;
                DigitalInkRecognizer rec = recognizer;
                if (rec == null) {
                    Boolean ok = Tasks.await(RemoteModelManager.getInstance().isModelDownloaded(model()), 30, TimeUnit.SECONDS);
                    if (!Boolean.TRUE.equals(ok)) return;
                    rec = createRecognizer();
                }
                StringBuilder sb = new StringBuilder();
                for (int pi = 0; pi < pageStrokes.size(); pi++) {
                    StringBuilder page = new StringBuilder();
                    ArrayList<Pts> pts = pageStrokes.get(pi);
                    if (!pts.isEmpty()) {
                        float[] all = bounds(pts);
                        float w = Math.max(1f, all[2] - all[0]);
                        for (List<Pts> line : lines(pts)) {
                            float[] b = bounds(line);
                            RecognitionResult r = Tasks.await(
                                    rec.recognize(build(line), context(w, Math.max(1f, b[3] - b[1]), page)),
                                    30, TimeUnit.SECONDS);
                            String s = best(r);
                            if (!s.isEmpty()) {
                                if (page.length() > 0) page.append('\n');
                                page.append(s);
                            }
                        }
                    }
                    for (String s : pageTexts.get(pi)) {
                        if (page.length() > 0) page.append('\n');
                        page.append(s);
                    }
                    if (page.length() > 0) {
                        if (sb.length() > 0) sb.append("\n\n");
                        sb.append(page);
                    }
                }
                writeAtomic(out, HEADER + hash + "\n" + sb);
            } catch (Throwable t) {
                // indicizzazione best-effort: si riproverà al prossimo salvataggio
            }
        });
    }

    /** Testo riconosciuto salvato in ink.txt (senza intestazione), oppure "". */
    public static String indexedText(Note note) {
        if (note == null || note.dir == null) return "";
        File f = note.file("ink.txt");
        if (!f.exists()) return "";
        try {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            if (s.startsWith(HEADER)) {
                int nl = s.indexOf('\n');
                s = nl < 0 ? "" : s.substring(nl + 1);
            }
            return s;
        } catch (Exception e) {
            return "";
        }
    }

    private static String readHash(File f) {
        if (!f.exists()) return null;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String l = r.readLine();
            return l != null && l.startsWith(HEADER) ? l.substring(HEADER.length()).trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeAtomic(File f, String text) throws Exception {
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp);
             Writer w = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            w.write(text);
            w.flush();
            fos.getFD().sync();
        }
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static long mix(long h, long v) {
        for (int i = 0; i < 8; i++) {
            h ^= (v >>> (i * 8)) & 0xff;
            h *= 0x100000001b3L;
        }
        return h;
    }

    // ---------------------------------------------------------------- geometria / costruzione Ink

    /** Copia immutabile dei punti di un tratto. */
    private static final class Pts {
        final float[] xs, ys;
        final int n;
        final float l, t, r, b;

        Pts(Stroke s) {
            n = s.n;
            xs = java.util.Arrays.copyOf(s.xs, n);
            ys = java.util.Arrays.copyOf(s.ys, n);
            float l0 = Float.MAX_VALUE, t0 = Float.MAX_VALUE, r0 = -Float.MAX_VALUE, b0 = -Float.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                l0 = Math.min(l0, xs[i]); r0 = Math.max(r0, xs[i]);
                t0 = Math.min(t0, ys[i]); b0 = Math.max(b0, ys[i]);
            }
            l = l0; t = t0; r = r0; b = b0;
        }

        float cy() { return (t + b) / 2f; }
        float h() { return b - t; }
    }

    private static ArrayList<Pts> copy(List<Stroke> strokes) {
        ArrayList<Pts> out = new ArrayList<>();
        if (strokes == null) return out;
        for (Stroke s : strokes) {
            if (s == null || s.n == 0 || s.tool == Stroke.HIGHLIGHTER) continue;
            out.add(new Pts(s));
        }
        return out;
    }

    /** [left, top, right, bottom] */
    private static float[] bounds(List<Pts> pts) {
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (Pts p : pts) {
            b[0] = Math.min(b[0], p.l); b[1] = Math.min(b[1], p.t);
            b[2] = Math.max(b[2], p.r); b[3] = Math.max(b[3], p.b);
        }
        return b;
    }

    private static final class Line {
        final ArrayList<Pts> items = new ArrayList<>();
        float sumCy;

        float cy() { return sumCy / items.size(); }
        void add(Pts p) { items.add(p); sumCy += p.cy(); }
    }

    /**
     * Raggruppa i tratti in righe (cluster sulla y) e le ordina dall'alto in basso,
     * con i tratti di ogni riga da sinistra a destra.
     */
    private static List<List<Pts>> lines(List<Pts> pts) {
        float[] hs = new float[pts.size()];
        for (int i = 0; i < hs.length; i++) hs[i] = pts.get(i).h();
        java.util.Arrays.sort(hs);
        float med = Math.max(hs.length == 0 ? 1f : hs[hs.length / 2], 4f);

        ArrayList<Pts> big = new ArrayList<>(), small = new ArrayList<>();
        for (Pts p : pts) (p.h() >= med * 0.35f ? big : small).add(p);
        if (big.isEmpty()) { big.addAll(small); small.clear(); }
        Collections.sort(big, (a, b) -> Float.compare(a.cy(), b.cy()));

        ArrayList<Line> lines = new ArrayList<>();
        for (Pts p : big) {
            Line best = nearest(lines, p.cy());
            if (best != null && Math.abs(best.cy() - p.cy()) <= med * 0.75f) best.add(p);
            else { Line l = new Line(); l.add(p); lines.add(l); }
        }
        // punti, accenti, trattini: alla riga più vicina
        for (Pts p : small) {
            Line best = nearest(lines, p.cy());
            if (best != null && Math.abs(best.cy() - p.cy()) <= med * 1.5f) best.items.add(p);
            else { Line l = new Line(); l.add(p); lines.add(l); }
        }
        Collections.sort(lines, (a, b) -> Float.compare(a.cy(), b.cy()));
        List<List<Pts>> out = new ArrayList<>();
        for (Line l : lines) {
            Collections.sort(l.items, (a, b) -> Float.compare(a.l, b.l));
            out.add(l.items);
        }
        return out;
    }

    private static Line nearest(List<Line> lines, float cy) {
        Line best = null;
        float bd = Float.MAX_VALUE;
        for (Line l : lines) {
            float d = Math.abs(l.cy() - cy);
            if (d < bd) { bd = d; best = l; }
        }
        return best;
    }

    /** Costruisce l'Ink di ML Kit con tempi sintetici (10 ms per punto, 150 ms tra un tratto e l'altro). */
    private static com.google.mlkit.vision.digitalink.recognition.Ink build(List<Pts> strokes) {
        com.google.mlkit.vision.digitalink.recognition.Ink.Builder ink =
                com.google.mlkit.vision.digitalink.recognition.Ink.builder();
        long t = 0;
        for (Pts s : strokes) {
            com.google.mlkit.vision.digitalink.recognition.Ink.Stroke.Builder sb =
                    com.google.mlkit.vision.digitalink.recognition.Ink.Stroke.builder();
            for (int i = 0; i < s.n; i++) {
                sb.addPoint(com.google.mlkit.vision.digitalink.recognition.Ink.Point.create(s.xs[i], s.ys[i], t));
                t += POINT_MS;
            }
            ink.addStroke(sb.build());
            t += STROKE_GAP_MS;
        }
        return ink.build();
    }

    private static void onMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else MAIN.post(r);
    }
}
