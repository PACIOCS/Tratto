package dev.paciocs.tratto;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import com.google.mlkit.genai.common.DownloadCallback;
import com.google.mlkit.genai.common.FeatureStatus;
import com.google.mlkit.genai.common.GenAiException;
import com.google.mlkit.genai.prompt.Content;
import com.google.mlkit.genai.prompt.GenerateContentRequest;
import com.google.mlkit.genai.prompt.GenerateContentResponse;
import com.google.mlkit.genai.prompt.Generation;
import com.google.mlkit.genai.prompt.SystemInstruction;
import com.google.mlkit.genai.prompt.java.GenerativeModelFutures;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dove gira l'IA, come sull'iPad (Apple Intelligence prima, Gemini poi):
 *  1. Gemini Nano, l'IA di sistema di Android (AICore), se il dispositivo ce l'ha;
 *  2. altrimenti un modello aperto scaricato una volta sul tablet (Gemma 4 o Qwen3, con LiteRT-LM);
 *  3. Gemini online con la chiave dell'utente, come seconda opzione: se il dispositivo non ce la fa o non c'è.
 * Le prime due non mandano nulla fuori dal dispositivo e sono gratis.
 */
final class OnDevice {
    private OnDevice() {}

    // ---------------------------------------------------------------- scelta

    static final int AUTO = 0, DEVICE_ONLY = 1, CLOUD_ONLY = 2;
    static final String[] MODE_NAMES = {"Automatica: prima sul dispositivo, poi Gemini online", "Solo sul dispositivo", "Solo Gemini online"};

    static int mode(Context c) { return Settings.prefs(c).getInt("ai_mode", AUTO); }
    static void setMode(Context c, int m) { Settings.prefs(c).edit().putInt("ai_mode", m).apply(); }

    /** Modelli scaricabili: file su Hugging Face (licenza Apache 2.0, senza account), dimensione e impronta per il controllo. */
    static final class Model {
        final String id, name, description, url, file, sha256;
        final long size;
        final boolean vision;
        final int maxTokens;
        Model(String id, String name, String description, String repo, String file, long size, String sha256, boolean vision, int maxTokens) {
            this.id = id; this.name = name; this.description = description; this.file = file; this.size = size;
            this.sha256 = sha256; this.vision = vision; this.maxTokens = maxTokens;
            this.url = "https://huggingface.co/" + repo + "/resolve/main/" + file;
        }
    }

    static final Model[] MODELS = {
            new Model("gemma4-e2b", "Gemma 4 E2B", "2,6 GB · legge anche le pagine scritte a mano · consigliato",
                    "litert-community/gemma-4-E2B-it-litert-lm", "gemma-4-E2B-it.litertlm", 2588147712L,
                    "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c", true, 6144),
            new Model("qwen3-0.6b", "Qwen3 0.6B", "0,6 GB · solo testo · più leggero e veloce",
                    "litert-community/Qwen3-0.6B", "Qwen3-0.6B.litertlm", 613722264L,
                    "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108", false, 4096),
    };

    static Model model(String id) {
        for (Model m : MODELS) if (m.id.equals(id)) return m;
        return null;
    }

    private static SharedPreferences prefs(Context c) { return Settings.prefs(c); }

    static File modelsDir(Context c) {
        File d = c.getExternalFilesDir("models");
        if (d == null) d = new File(c.getFilesDir(), "models");
        d.mkdirs();
        return d;
    }

    static File fileOf(Context c, Model m) { return new File(modelsDir(c), m.file); }

    /** Modello scaricato e controllato, pronto all'uso (null se nessuno). */
    static Model localModel(Context c) {
        Model m = model(prefs(c).getString("local_model", ""));
        if (m == null || !LocalLlm.supported()) return null;
        File f = fileOf(c, m);
        return f.exists() && f.length() == m.size && prefs(c).getBoolean("local_ok_" + m.id, false) ? m : null;
    }

    // ---------------------------------------------------------------- Gemini Nano

    /** Ultimo stato noto di Gemini Nano: FeatureStatus, o -1 se non ancora controllato. */
    private static volatile int nano = -1;
    private static GenerativeModelFutures nanoClient;

    private static synchronized GenerativeModelFutures nanoClient() {
        if (nanoClient == null) nanoClient = GenerativeModelFutures.from(Generation.INSTANCE.getClient());
        return nanoClient;
    }

    /** Controlla Gemini Nano (bloccante, da thread di lavoro). */
    static int checkNano() {
        try {
            nano = nanoClient().checkStatus().get(8, TimeUnit.SECONDS);
        } catch (Throwable t) {
            nano = FeatureStatus.UNAVAILABLE;
        }
        return nano;
    }

    /** Aggiorna in sottofondo lo stato di Gemini Nano (da chiamare all'apertura delle schermate con l'IA). */
    static void refresh(Context c) { refresh(c, null); }

    /** Come sopra; after (sul thread principale) solo se lo stato era ancora sconosciuto. */
    static void refresh(Context c, Runnable after) {
        if (nano != -1) return;
        Context app = c.getApplicationContext();
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        new Thread(() -> {
            finishPending(app);
            checkNano();
            if (after != null) main.post(after);
        }, "ondevice-check").start();
    }

    static boolean nanoReady() { return nano == FeatureStatus.AVAILABLE; }

    static String nanoLabel() {
        switch (nano) {
            case FeatureStatus.AVAILABLE: return "Pronto";
            case FeatureStatus.DOWNLOADABLE: return "Da scaricare";
            case FeatureStatus.DOWNLOADING: return "In download";
            case -1: return "Controllo…";
            default: return "Non c'è su questo dispositivo";
        }
    }

    /** Fa scaricare Gemini Nano al sistema (se il dispositivo lo supporta). */
    static void downloadNano(Activity a, Runnable after) {
        Ui.toast(a, "Android scarica Gemini Nano: può volerci qualche minuto");
        nano = FeatureStatus.DOWNLOADING;
        try {
            nanoClient().download(new DownloadCallback() {
                @Override public void onDownloadCompleted() { nano = FeatureStatus.AVAILABLE; a.runOnUiThread(() -> { Ui.toast(a, "Gemini Nano è pronto"); if (after != null) after.run(); }); }
                @Override public void onDownloadFailed(GenAiException e) { nano = -1; a.runOnUiThread(() -> Ui.toast(a, "Download di Gemini Nano non riuscito")); }
            });
        } catch (Throwable t) {
            nano = -1;
            Ui.toast(a, "Gemini Nano non è disponibile");
        }
    }

    // ---------------------------------------------------------------- cosa si può usare

    static boolean deviceReady(Context c) { return nanoReady() || localModel(c) != null; }

    /** C'è almeno un'IA con cui rispondere, secondo la scelta fatta nelle impostazioni. */
    static boolean usable(Context c) {
        int m = mode(c);
        return (m != CLOUD_ONLY && deviceReady(c)) || (m != DEVICE_ONLY && Gemini.configured(c));
    }

    /** Qualcosa potrebbe andare a Google (serve l'avviso sui dati). */
    static boolean mayUseCloud(Context c) { return mode(c) != DEVICE_ONLY && Gemini.configured(c); }

    /** Nome breve di chi risponderà, per i testi dell'interfaccia. */
    static String who(Context c) {
        int m = mode(c);
        if (m != CLOUD_ONLY && nanoReady()) return "Gemini Nano (sul dispositivo)";
        Model lm = m != CLOUD_ONLY ? localModel(c) : null;
        if (lm != null) return lm.name + " (sul dispositivo)";
        return "Gemini online";
    }

    /** Nessuna IA pronta: si propone di scaricare un modello sul tablet o di impostare Gemini. */
    static void askSetup(Activity a, Runnable after) {
        ArrayList<String> items = new ArrayList<>();
        ArrayList<Runnable> acts = new ArrayList<>();
        int m = mode(a);
        if (m != CLOUD_ONLY) {
            if (nano == FeatureStatus.DOWNLOADABLE) { items.add("Prepara Gemini Nano (IA di Android, gratis e senza rete)"); acts.add(() -> downloadNano(a, after)); }
            items.add("Scarica un modello sul tablet (gratis, funziona senza rete)");
            acts.add(() -> chooseModel(a, after));
        }
        if (m != DEVICE_ONLY) { items.add("Usa Gemini online con la tua chiave"); acts.add(() -> CloudUi.askGeminiKey(a, after)); }
        new AlertDialog.Builder(a)
                .setTitle("Configura l'assistente")
                .setItems(items.toArray(new String[0]), (d, w) -> acts.get(w).run())
                .setNegativeButton("Annulla", null)
                .show();
    }

    // ---------------------------------------------------------------- download del modello

    static long downloadId(Context c) { return prefs(c).getLong("local_dl", -1); }

    /** Avanzamento del download in corso: {scaricati, totale, stato DownloadManager} o null. */
    static long[] progress(Context c) {
        long id = downloadId(c);
        if (id < 0) return null;
        DownloadManager dm = (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
        try (Cursor cu = dm.query(new DownloadManager.Query().setFilterById(id))) {
            if (cu == null || !cu.moveToFirst()) return null;
            return new long[]{
                    cu.getLong(cu.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                    cu.getLong(cu.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
                    cu.getInt(cu.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))};
        } catch (Throwable t) {
            return null;
        }
    }

    static void startDownload(Context c, Model m) {
        cancelDownload(c);
        File f = fileOf(c, m);
        f.delete();
        DownloadManager dm = (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(m.url))
                .setTitle("Tratto: " + m.name)
                .setDescription("Modello di IA da usare senza rete")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationUri(Uri.fromFile(f))
                .setAllowedOverMetered(!prefs(c).getBoolean("local_wifi", true))
                .setAllowedOverRoaming(false);
        long id = dm.enqueue(r);
        prefs(c).edit().putLong("local_dl", id).putString("local_dl_model", m.id).putString("local_model", m.id)
                .putBoolean("local_ok_" + m.id, false).apply();
    }

    static void cancelDownload(Context c) {
        long id = downloadId(c);
        if (id >= 0) {
            try { ((DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE)).remove(id); } catch (Throwable ignored) { }
        }
        prefs(c).edit().remove("local_dl").apply();
    }

    static void deleteModel(Context c, Model m) {
        LocalLlm.release();
        if (m.id.equals(prefs(c).getString("local_dl_model", ""))) cancelDownload(c);
        fileOf(c, m).delete();
        SharedPreferences.Editor e = prefs(c).edit().putBoolean("local_ok_" + m.id, false);
        if (m.id.equals(prefs(c).getString("local_model", ""))) e.remove("local_model");
        e.apply();
    }

    /** Download finito: controlla dimensione e impronta (bloccante, qualche secondo). null se va bene. */
    static String verify(Context c, Model m) {
        File f = fileOf(c, m);
        if (!f.exists() || f.length() != m.size) return "il file scaricato non è completo";
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 20];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            if (!sb.toString().equals(m.sha256)) { f.delete(); return "il file scaricato non corrisponde all'originale"; }
        } catch (Exception e) {
            return "impossibile leggere il file";
        }
        prefs(c).edit().putBoolean("local_ok_" + m.id, true).putString("local_model", m.id).remove("local_dl").apply();
        return null;
    }

    /** Scelta del modello da scaricare, con avanzamento del download e controllo finale. */
    static void chooseModel(Activity a, Runnable after) {
        if (!LocalLlm.supported()) {
            Ui.toast(a, "Questo dispositivo non può far girare i modelli (serve un processore a 64 bit ARM)");
            return;
        }
        android.widget.LinearLayout box = new android.widget.LinearLayout(a);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int p = Ui.dp(a, 20);
        box.setPadding(p, Ui.dp(a, 4), p, 0);
        AlertDialog[] dlg = new AlertDialog[1];
        android.widget.TextView status = Ui.text(a, "", 14, Ui.MUTED);
        android.widget.ProgressBar bar = new android.widget.ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setVisibility(android.view.View.GONE);
        for (Model m : MODELS) {
            boolean have = fileOf(a, m).exists() && prefs(a).getBoolean("local_ok_" + m.id, false);
            boolean cur = m.id.equals(prefs(a).getString("local_model", ""));
            android.widget.LinearLayout row = new android.widget.LinearLayout(a);
            row.setOrientation(android.widget.LinearLayout.VERTICAL);
            row.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
            row.setBackground(cur ? Ui.round(Ui.ACCENT_SOFT, Ui.dp(a, 12)) : Ui.ripple(null, Ui.round(0xFFFFFFFF, Ui.dp(a, 12))));
            android.widget.TextView t = Ui.text(a, m.name + (have ? (cur ? " · in uso" : " · scaricato") : ""), 16, cur ? Ui.ACCENT : Ui.INK);
            t.setTypeface(Ui.MEDIUM);
            row.addView(t);
            row.addView(Ui.text(a, m.description, 14, Ui.MUTED));
            row.setOnClickListener(v -> {
                if (have) {
                    prefs(a).edit().putString("local_model", m.id).apply();
                    LocalLlm.release();
                    dlg[0].dismiss();
                    if (after != null) after.run();
                    return;
                }
                long free = modelsDir(a).getUsableSpace();
                if (free < m.size + 300_000_000L) { Ui.toast(a, "Spazio libero insufficiente: servono " + gb(m.size + 300_000_000L)); return; }
                startDownload(a, m);
                status.setText("Download di " + m.name + " avviato: puoi chiudere questa finestra, continua da solo");
            });
            row.setOnLongClickListener(v -> {
                if (!fileOf(a, m).exists()) return false;
                Ui.confirm(a, "Eliminare " + m.name + "?", "Libera " + gb(m.size) + ". Potrai riscaricarlo quando vuoi.", "Elimina",
                        () -> { deleteModel(a, m); dlg[0].dismiss(); if (after != null) after.run(); });
                return true;
            });
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = Ui.dp(a, 8);
            box.addView(row, lp);
        }
        android.widget.CheckBox wifi = new android.widget.CheckBox(a);
        wifi.setText("Scarica solo con il Wi‑Fi");
        wifi.setChecked(prefs(a).getBoolean("local_wifi", true));
        wifi.setOnCheckedChangeListener((v, on) -> prefs(a).edit().putBoolean("local_wifi", on).apply());
        box.addView(wifi);
        box.addView(bar, new android.widget.LinearLayout.LayoutParams(-1, -2));
        status.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 8));
        box.addView(status);
        box.addView(Ui.text(a, "Tieni premuto un modello per eliminarlo. I modelli sono di Google (Gemma) e Alibaba (Qwen), con licenza Apache 2.0.", 12, Ui.MUTED));

        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        AtomicBoolean checking = new AtomicBoolean(false);
        Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            if (dlg[0] == null || !dlg[0].isShowing()) return;
            long[] pr = progress(a);
            Model dm = model(prefs(a).getString("local_dl_model", ""));
            if (pr != null && dm != null) {
                bar.setVisibility(android.view.View.VISIBLE);
                long total = pr[1] > 0 ? pr[1] : dm.size;
                bar.setProgress((int) (pr[0] * 1000 / Math.max(1, total)));
                if (pr[2] == DownloadManager.STATUS_SUCCESSFUL) {
                    if (checking.compareAndSet(false, true)) {
                        status.setText("Controllo il file scaricato…");
                        new Thread(() -> {
                            String err = verify(a, dm);
                            a.runOnUiThread(() -> {
                                checking.set(false);
                                if (err == null) {
                                    Ui.toast(a, dm.name + " è pronto: l'assistente ora funziona anche senza rete");
                                    dlg[0].dismiss();
                                    if (after != null) after.run();
                                } else {
                                    status.setText("Download non riuscito: " + err);
                                    prefs(a).edit().remove("local_dl").apply();
                                }
                            });
                        }).start();
                    }
                } else if (pr[2] == DownloadManager.STATUS_FAILED) {
                    status.setText("Download non riuscito: controlla la connessione e riprova");
                    prefs(a).edit().remove("local_dl").apply();
                } else {
                    String w = pr[2] == DownloadManager.STATUS_PAUSED ? " · in pausa (aspetta il Wi‑Fi o la rete)" : "";
                    status.setText(dm.name + ": " + gb(pr[0]) + " di " + gb(total) + w);
                }
            }
            h.postDelayed(tick[0], 700);
        };
        dlg[0] = new AlertDialog.Builder(a)
                .setTitle("Modello sul dispositivo")
                .setView(box)
                .setNegativeButton("Chiudi", (d, w) -> { if (after != null) after.run(); })
                .create();
        dlg[0].show();
        h.post(tick[0]);
    }

    static String gb(long b) {
        if (b >= 1_000_000_000L) return String.format(java.util.Locale.ITALIAN, "%.1f GB", b / 1e9);
        return String.format(java.util.Locale.ITALIAN, "%d MB", b / 1_000_000L);
    }

    /** Se c'era un download finito mentre l'app era chiusa, lo controlla (da thread di lavoro). */
    static void finishPending(Context c) {
        long[] pr = progress(c);
        Model m = model(prefs(c).getString("local_dl_model", ""));
        if (pr != null && m != null && pr[2] == DownloadManager.STATUS_SUCCESSFUL && !prefs(c).getBoolean("local_ok_" + m.id, false)) verify(c, m);
    }

    // ---------------------------------------------------------------- esecuzione

    private static final ScheduledExecutorService idle = Executors.newSingleThreadScheduledExecutor();
    private static ScheduledFuture<?> idleRelease;

    /** Il modello resta in memoria per le domande successive e si libera dopo un po' di inattività. */
    static synchronized void scheduleRelease() {
        if (idleRelease != null) idleRelease.cancel(false);
        idleRelease = idle.schedule(LocalLlm::release, 3, TimeUnit.MINUTES);
    }

    private static final class Flat {
        String system;
        final List<String[]> history = new ArrayList<>();
        String prompt = "";
        final List<byte[]> images = new ArrayList<>();
        boolean json;
    }

    /** Pagine rimpicciolite per il modello sul tablet (legge a 768 px): meno lavoro, risposta più rapida. */
    private static List<byte[]> small(List<byte[]> in, int max) {
        ArrayList<byte[]> out = new ArrayList<>();
        for (byte[] b : in) {
            if (out.size() >= max) break;
            try {
                Bitmap bm = BitmapFactory.decodeByteArray(b, 0, b.length);
                if (bm == null) continue;
                float s = Math.min(1f, 768f / Math.max(bm.getWidth(), bm.getHeight()));
                if (s < 1f) bm = Bitmap.createScaledBitmap(bm, Math.round(bm.getWidth() * s), Math.round(bm.getHeight() * s), true);
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                bm.compress(Bitmap.CompressFormat.JPEG, 85, bos);
                out.add(bos.toByteArray());
            } catch (Throwable ignored) { }
        }
        return out;
    }

    /** Carica in anticipo il modello scaricato (da chiamare all'apertura delle schermate con l'IA). */
    static void warmup(Context c) {
        if (mode(c) == CLOUD_ONLY || nanoReady()) return;
        Model m = localModel(c);
        if (m == null) return;
        Context app = c.getApplicationContext();
        new Thread(() -> {
            File cache = new File(app.getCacheDir(), "litertlm");
            cache.mkdirs();
            LocalLlm.warmup(fileOf(app, m).getAbsolutePath(), cache.getAbsolutePath(), m.vision, m.maxTokens);
            scheduleRelease();
        }, "llm-warmup").start();
    }

    /** La richiesta di Gemini in forma semplice: storia testuale, ultima domanda, immagini (da tutti i turni). */
    private static Flat flatten(Gemini.Request r) {
        Flat f = new Flat();
        f.system = r.system;
        f.json = r.schema != null;
        for (int i = 0; i < r.turns.size(); i++) {
            Gemini.Turn t = r.turns.get(i);
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < t.parts.length(); k++) {
                JSONObject p = t.parts.optJSONObject(k);
                if (p == null) continue;
                if (p.has("text")) { if (sb.length() > 0) sb.append('\n'); sb.append(p.optString("text")); }
                JSONObject in = p.optJSONObject("inline_data");
                if (in != null && in.optString("mime_type").startsWith("image/")) {
                    try { f.images.add(Base64.decode(in.optString("data"), Base64.DEFAULT)); } catch (Exception ignored) { }
                }
            }
            if (i == r.turns.size() - 1 && t.role.equals("user")) f.prompt = sb.toString();
            else f.history.add(new String[]{t.role.equals("model") ? "model" : "user", sb.toString()});
        }
        if (r.schema != null) {
            f.prompt += "\n\nRispondi SOLO con un oggetto JSON valido, senza testo prima o dopo e senza ```. "
                    + "Deve rispettare questo schema (tipi in stile OpenAPI):\n" + r.schema.toString();
        }
        return f;
    }

    private static String runLocal(Context c, Model m, Flat f, AtomicBoolean cancel, Gemini.StreamListener l) throws IOException {
        File cache = new File(c.getCacheDir(), "litertlm");
        cache.mkdirs();
        String prompt = f.prompt;
        if (m.id.startsWith("qwen")) prompt += " /no_think";
        if (!m.vision && !f.images.isEmpty())
            prompt += "\n\n(Le pagine della nota non sono leggibili da questo modello: rispondi con quello che sai e dillo se servono gli appunti.)";
        try {
            boolean cloud = mode(c) != DEVICE_ONLY && Gemini.configured(c);
            // con Gemini come riserva si aspetta meno; da soli si lascia al tablet più tempo
            long first = cloud ? 45_000 : 120_000, total = cloud ? 150_000 : 400_000;
            return LocalLlm.generate(fileOf(c, m).getAbsolutePath(), cache.getAbsolutePath(), m.vision, m.maxTokens,
                    f.system, f.history, prompt, small(f.images, 4), cancel, l == null ? null : l::onText,
                    first, total, f.json ? 2048 : 1536);
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException("Il modello sul dispositivo non è riuscito a rispondere", t);
        } finally {
            scheduleRelease();
        }
    }

    private static String runNano(Flat f, AtomicBoolean cancel, Gemini.StreamListener l) throws IOException {
        // Gemini Nano non tiene una conversazione: la storia va nel testo
        StringBuilder q = new StringBuilder();
        if (!f.history.isEmpty()) {
            q.append("Conversazione finora:\n");
            for (String[] h : f.history) q.append(h[0].equals("model") ? "Assistente: " : "Utente: ").append(h[1]).append("\n\n");
            q.append("Nuovo messaggio dell'utente:\n");
        }
        q.append(f.prompt);
        Content.Builder cb = new Content.Builder();
        if (!f.images.isEmpty()) {
            Bitmap b = BitmapFactory.decodeByteArray(f.images.get(0), 0, f.images.get(0).length);
            if (b != null) cb.image(b);
        }
        cb.text(q.toString());
        GenerateContentRequest.Builder rb = new GenerateContentRequest.Builder(cb.build());
        if (f.system != null) rb.setSystemInstruction(new SystemInstruction(f.system));
        try {
            StringBuilder all = new StringBuilder();
            GenerateContentResponse r = l == null
                    ? nanoClient().generateContent(rb.build()).get(120, TimeUnit.SECONDS)
                    : nanoClient().generateContent(rb.build(), t -> {
                        if (cancel != null && cancel.get()) return;
                        all.append(t);
                        l.onText(all.toString());
                    }).get(120, TimeUnit.SECONDS);
            if (r.getCandidates().isEmpty()) throw new IOException("Gemini Nano non ha risposto");
            String s = r.getCandidates().get(0).getText();
            return s == null || s.isEmpty() ? all.toString() : s;
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException("Gemini Nano non è riuscito a rispondere", t);
        }
    }

    /** JSON dalla risposta di un modello piccolo: si prende l'oggetto anche se c'è testo intorno. */
    static JSONObject parseJson(String s) throws IOException {
        s = s.trim();
        if (s.startsWith("```")) s = s.replaceAll("^```(?:json)?\\s*", "").replaceAll("```\\s*$", "");
        int a = s.indexOf('{'), b = s.lastIndexOf('}');
        if (a < 0 || b <= a) throw new IOException("Risposta in un formato inatteso, riprova");
        try { return new JSONObject(s.substring(a, b + 1)); }
        catch (org.json.JSONException e) { throw new IOException("Risposta in un formato inatteso, riprova"); }
    }

    interface Cloud { String run() throws IOException; }

    /** Vero se a rispondere per primo sarà un modello sul tablet (Nano o scaricato), non Gemini online. */
    static boolean deviceFirst(Context c, int pages) {
        int m = mode(c);
        if (m == CLOUD_ONLY) return false;
        if (nano == -1) checkNano();
        boolean nanoOk = nanoReady();
        boolean local = localModel(c) != null;
        if (!nanoOk && !local) return false;
        boolean cloudOk = m != DEVICE_ONLY && Gemini.configured(c);
        return !(cloudOk && pages > (nanoOk ? 1 : 4));
    }

    /**
     * Risponde con la prima IA disponibile nell'ordine scelto; se una non ce la fa si passa alla successiva.
     * Con json il testo deve essere un oggetto JSON valido (altrimenti conta come errore e si prova la prossima).
     */
    static String run(Context c, Gemini.Request r, boolean json, AtomicBoolean cancel, Gemini.StreamListener l, Cloud cloud) throws IOException {
        int m = mode(c);
        if (nano == -1 && m != CLOUD_ONLY) checkNano();
        boolean cloudOk = m != DEVICE_ONLY && Gemini.configured(c);
        Model lm = m != CLOUD_ONLY ? localModel(c) : null;
        boolean nanoOk = m != CLOUD_ONLY && nanoReady();
        Flat f = (nanoOk || lm != null) ? flatten(r) : null;
        // tante pagine da leggere: il modello sul tablet ne vede poche, Gemini online le legge tutte
        boolean heavy = f != null && f.images.size() > (nanoOk ? 1 : 4);
        ArrayList<Integer> order = new ArrayList<>();
        if (heavy && cloudOk) order.add(2);
        if (nanoOk) order.add(0);
        if (lm != null) order.add(1);
        if (cloudOk && !order.contains(2)) order.add(2);
        if (order.isEmpty()) {
            if (m == DEVICE_ONLY) throw new IOException("Nessuna IA sul dispositivo: scarica un modello in Impostazioni › Assistente AI");
            throw new IOException("Configura l'assistente: scarica un modello sul tablet o imposta la chiave di Gemini (Impostazioni › Assistente AI)");
        }
        IOException last = null;
        for (int p : order) {
            if (cancel != null && cancel.get()) break;
            try {
                String s;
                if (p == 2) return cloud.run();
                s = p == 0 ? runNano(f, cancel, l) : runLocal(c, lm, f, cancel, l);
                if (json) parseJson(s);
                if (s.trim().isEmpty()) throw new IOException("Risposta vuota");
                return s;
            } catch (IOException e) {
                last = e;
                // un errore di Gemini online (chiave, quota…) si mostra com'è
                if (p == 2) throw e;
            }
        }
        if (last != null) throw last;
        return "";
    }
}
