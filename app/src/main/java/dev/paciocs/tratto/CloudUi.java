package dev.paciocs.tratto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.gms.auth.api.identity.AuthorizationResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Finestre per Google Drive (collegamento, opzioni di backup, ripristino) e per la chiave di Gemini. */
public final class CloudUi {
    private CloudUi() {}

    public static final int REQ_DRIVE = 4711;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static int dp(Activity a, float v) { return Ui.dp(a, v); }

    private static void post(Activity a, Runnable r) {
        MAIN.post(() -> { if (!a.isDestroyed()) r.run(); });
    }

    // ================================================================ Drive

    /** Primo passo: chiede l'account e il permesso; il risultato arriva in onActivityResult (REQ_DRIVE) se serve il consenso. */
    public static void connectDrive(Activity a, Runnable after) {
        Drive.authorize(a).addOnSuccessListener(r -> {
            if (r.hasResolution() && r.getPendingIntent() != null) {
                try {
                    a.startIntentSenderForResult(r.getPendingIntent().getIntentSender(), REQ_DRIVE, null, 0, 0, 0);
                } catch (Exception e) {
                    Ui.toast(a, "Impossibile aprire l'accesso a Google: " + e.getMessage());
                }
            } else {
                finishConnect(a, r.getAccessToken(), after);
            }
        }).addOnFailureListener(e -> Ui.toast(a, "Accesso a Google Drive non riuscito: " + describe(e)));
    }

    /** Da chiamare in onActivityResult con requestCode == REQ_DRIVE. */
    public static void onDriveResult(Activity a, int resultCode, Intent data, Runnable after) {
        if (resultCode != Activity.RESULT_OK || data == null) { Ui.toast(a, "Collegamento a Drive annullato"); return; }
        try {
            AuthorizationResult r = Drive.resultFromIntent(a, data);
            finishConnect(a, r.getAccessToken(), after);
        } catch (Exception e) {
            Ui.toast(a, "Accesso a Google Drive non riuscito: " + describe(e));
        }
    }

    private static String describe(Exception e) {
        String m = e.getMessage();
        // codice 10 = DEVELOPER_ERROR: client OAuth non configurato per questo pacchetto/impronta SHA-1
        if (m != null && m.startsWith("10:")) return "l'app non è ancora registrata nel progetto Google Cloud (client OAuth Android con l'impronta SHA-1)";
        return m == null ? e.getClass().getSimpleName() : m;
    }

    private static void finishConnect(Activity a, String token, Runnable after) {
        if (token == null) { Ui.toast(a, "Google non ha concesso l'accesso a Drive"); return; }
        IO.execute(() -> {
            String email;
            try { email = Drive.email(token); } catch (Exception e) { email = "Account Google"; }
            String fe = email.isEmpty() ? "Account Google" : email;
            post(a, () -> {
                boolean first = !DriveBackup.configured(a);
                DriveBackup.onConnected(a, fe);
                Ui.toast(a, "Google Drive collegato: " + fe);
                if (first) driveOptions(a, true, () -> { if (after != null) after.run(); backupNow(a, after); });
                else if (after != null) after.run();
            });
        });
    }

    /** Opzioni di backup: quando, cosa caricare, con quale rete. first = mostrata subito dopo il collegamento. */
    public static void driveOptions(Activity a, boolean first, Runnable after) {
        final int[] mode = {DriveBackup.mode(a)};
        final boolean[] wifi = {DriveBackup.wifiOnly(a)};
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 12), dp(a, 4), dp(a, 12), dp(a, 8));
        Runnable[] build = new Runnable[1];
        build[0] = () -> {
            box.removeAllViews();
            if (first) {
                TextView t = Ui.text(a, "Nel tuo Drive troverai la cartella «Tratto» con dentro «PDF», le note da aprire ovunque, e «Backup», "
                        + "i file per ripristinarle in Tratto; entrambe divise per materia come nell'app. Scegli come:", 14, Ui.MUTED);
                t.setPadding(dp(a, 12), 0, dp(a, 12), dp(a, 4));
                box.addView(t);
            }
            box.addView(heading(a, "Quando fare il backup"));
            for (int i = 0; i < DriveBackup.MODE_NAMES.length; i++) {
                final int m = i;
                box.addView(choiceRow(a, DriveBackup.MODE_NAMES[i], DriveBackup.MODE_HINTS[i], mode[0] == i, () -> { mode[0] = m; build[0].run(); }));
            }
            box.addView(heading(a, "Rete"));
            box.addView(choiceRow(a, "Qualsiasi connessione", null, !wifi[0], () -> { wifi[0] = false; build[0].run(); }));
            box.addView(choiceRow(a, "Solo con Wi‑Fi", "Non usa i dati mobili", wifi[0], () -> { wifi[0] = true; build[0].run(); }));
        };
        build[0].run();
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        new AlertDialog.Builder(a)
                .setTitle(first ? "Backup su Google Drive" : "Opzioni di backup")
                .setView(sv)
                .setCancelable(!first)
                .setPositiveButton(first ? "Inizia il backup" : "Salva", (d, w) -> {
                    DriveBackup.setWifiOnly(a, wifi[0]);
                    DriveBackup.setMode(a, mode[0]);
                    DriveBackup.setConfigured(a);
                    if (after != null) after.run();
                })
                .show();
    }

    private static TextView heading(Activity a, String s) {
        TextView t = Ui.text(a, s, 12, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(dp(a, 12), dp(a, 14), dp(a, 12), dp(a, 4));
        return t;
    }

    /** Riga di scelta singola: cerchio pieno se attiva. */
    private static View choiceRow(Activity a, String title, String sub, boolean on, Runnable r) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(a, 48));
        row.setPadding(dp(a, 12), dp(a, 6), dp(a, 12), dp(a, 6));
        if (on) row.setBackground(Ui.round(Ui.ACCENT_SOFT, dp(a, 10)));
        View dot = new View(a) {
            final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c) {
                float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(cx, cy) - dp(a, 1);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(dp(a, 2));
                p.setColor(on ? Ui.ACCENT : Ui.MUTED);
                c.drawCircle(cx, cy, R, p);
                if (on) { p.setStyle(android.graphics.Paint.Style.FILL); c.drawCircle(cx, cy, R * 0.5f, p); }
            }
        };
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(a, 20), dp(a, 20));
        dl.rightMargin = dp(a, 14);
        row.addView(dot, dl);
        LinearLayout texts = new LinearLayout(a);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = Ui.text(a, title, 15, on ? Ui.ACCENT : Ui.INK);
        if (on) t.setTypeface(Ui.MEDIUM);
        texts.addView(t);
        if (sub != null) texts.addView(Ui.text(a, sub, 12, Ui.MUTED));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        row.setOnClickListener(v -> r.run());
        row.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    /** Finestra di avanzamento non annullabile; set(msg) aggiorna il testo. */
    private static final class Busy {
        final AlertDialog d;
        final TextView msg;

        Busy(Activity a, String title) {
            msg = Ui.text(a, "", 15, Ui.INK);
            msg.setPadding(dp(a, 24), dp(a, 8), dp(a, 24), dp(a, 8));
            d = new AlertDialog.Builder(a).setTitle(title).setView(msg).setCancelable(false).show();
        }
    }

    public static void backupNow(Activity a, Runnable after) {
        if (!Net.online(a)) { Ui.toast(a, "Nessuna connessione a internet"); return; }
        Busy b = new Busy(a, "Backup su Drive");
        b.msg.setText("Preparazione…");
        IO.execute(() -> {
            try {
                int n = DriveBackup.run(a, m -> post(a, () -> b.msg.setText(m)));
                post(a, () -> {
                    b.d.dismiss();
                    Ui.toast(a, n == 0 ? "Già tutto salvato su Drive" : n == 1 ? "1 nota salvata su Drive" : n + " note salvate su Drive");
                    if (after != null) after.run();
                });
            } catch (Throwable e) {
                post(a, () -> {
                    b.d.dismiss();
                    if (e instanceof DriveBackup.NeedsConsent) connectDrive(a, after);
                    else Ui.toast(a, "Backup non riuscito: " + Net.explain(e));
                    if (after != null) after.run();
                });
            }
        });
    }

    public static void restore(Activity a, Runnable after) {
        if (!Net.online(a)) { Ui.toast(a, "Nessuna connessione a internet"); return; }
        Busy b = new Busy(a, "Ripristino da Drive");
        b.msg.setText("Leggo i backup su Drive…");
        IO.execute(() -> {
            try {
                List<DriveBackup.Backup> list = DriveBackup.listBackups(a);
                post(a, () -> {
                    b.d.dismiss();
                    if (list.isEmpty()) { Ui.toast(a, "Nessun backup di Tratto su questo Drive"); return; }
                    String[] names = new String[list.size()];
                    boolean[] checked = new boolean[list.size()];
                    for (int i = 0; i < names.length; i++) {
                        DriveBackup.Backup x = list.get(i);
                        names[i] = x.name + (x.existsLocally ? "  (già sul tablet: verrà copiata)" : "");
                        checked[i] = !x.existsLocally;
                    }
                    new AlertDialog.Builder(a).setTitle("Note da ripristinare")
                            .setMultiChoiceItems(names, checked, (d, w, c) -> checked[w] = c)
                            .setPositiveButton("Ripristina", (d, w) -> {
                                ArrayList<DriveBackup.Backup> chosen = new ArrayList<>();
                                for (int i = 0; i < checked.length; i++) if (checked[i]) chosen.add(list.get(i));
                                if (!chosen.isEmpty()) doRestore(a, chosen, after);
                            })
                            .setNegativeButton("Annulla", null).show();
                });
            } catch (Throwable e) {
                post(a, () -> {
                    b.d.dismiss();
                    if (e instanceof DriveBackup.NeedsConsent) connectDrive(a, null);
                    else Ui.toast(a, "Impossibile leggere Drive: " + Net.explain(e));
                });
            }
        });
    }

    private static void doRestore(Activity a, List<DriveBackup.Backup> chosen, Runnable after) {
        Busy b = new Busy(a, "Ripristino da Drive");
        IO.execute(() -> {
            try {
                int n = DriveBackup.restore(a, chosen, m -> post(a, () -> b.msg.setText(m)));
                post(a, () -> {
                    b.d.dismiss();
                    Ui.toast(a, n == 1 ? "1 nota ripristinata" : n + " note ripristinate");
                    if (after != null) after.run();
                });
            } catch (Throwable e) {
                post(a, () -> { b.d.dismiss(); Ui.toast(a, "Ripristino non riuscito: " + Net.explain(e)); });
            }
        });
    }

    // ================================================================ Gemini

    public static void askGeminiKey(Activity a, Runnable then) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 24), dp(a, 8), dp(a, 24), 0);
        box.addView(Ui.text(a, "Crea una chiave gratuita su Google AI Studio con il tuo account Google e incollala qui. "
                + "Resta solo su questo dispositivo, cifrata.", 14, Ui.MUTED));
        EditText e = new EditText(a);
        e.setHint("Chiave API");
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(e);
        AlertDialog d = new AlertDialog.Builder(a).setTitle("Chiave API di Gemini").setView(box)
                .setPositiveButton("Salva", null)
                .setNeutralButton("Apri AI Studio", null)
                .setNegativeButton("Annulla", null).create();
        d.setOnShowListener(x -> {
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> openUrl(a, Gemini.KEY_URL));
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String k = e.getText().toString().trim();
                if (k.isEmpty()) return;
                v.setEnabled(false);
                IO.execute(() -> {
                    try {
                        List<Gemini.ModelInfo> ms = Gemini.listModels(k);
                        post(a, () -> {
                            Gemini.setApiKey(a, k);
                            if (!Gemini.auto(a)) {
                                boolean have = false;
                                for (Gemini.ModelInfo m : ms) if (m.name.equals(Gemini.model(a))) have = true;
                                if (!have) Gemini.setModel(a, "");
                            }
                            d.dismiss();
                            Ui.toast(a, "Chiave salvata");
                            if (then != null) then.run();
                        });
                    } catch (Throwable ex) {
                        post(a, () -> { v.setEnabled(true); Ui.toast(a, "Chiave non valida: " + Net.explain(ex)); });
                    }
                });
            });
        });
        d.show();
    }

    public static void chooseModel(Activity a, Runnable after) {
        if (!Gemini.configured(a)) { askGeminiKey(a, after); return; }
        Ui.toast(a, "Carico i modelli…");
        IO.execute(() -> {
            try {
                List<Gemini.ModelInfo> ms = Gemini.listModels(Gemini.apiKey(a));
                post(a, () -> {
                    if (ms.isEmpty()) { Ui.toast(a, "Nessun modello disponibile"); return; }
                    // in automatico l'app sceglie a ogni richiesta; si possono fissare solo i modelli più recenti
                    double newest = 0;
                    for (Gemini.ModelInfo m : ms) newest = Math.max(newest, Gemini.version(m.name));
                    java.util.ArrayList<Gemini.ModelInfo> recent = new java.util.ArrayList<>();
                    for (Gemini.ModelInfo m : ms) if (Gemini.version(m.name) >= Math.floor(newest)) recent.add(m);
                    String[] names = new String[recent.size() + 1];
                    names[0] = "Automatico (consigliato): Flash o Pro in base alla richiesta";
                    int cur = Gemini.auto(a) ? 0 : -1;
                    for (int i = 0; i < recent.size(); i++) {
                        names[i + 1] = recent.get(i).label;
                        if (recent.get(i).name.equals(Gemini.model(a))) cur = i + 1;
                    }
                    new AlertDialog.Builder(a).setTitle("Modello di Gemini")
                            .setSingleChoiceItems(names, cur, (d, w) -> {
                                d.dismiss();
                                Gemini.setModel(a, w == 0 ? "" : recent.get(w - 1).name);
                                if (after != null) after.run();
                            })
                            .setNegativeButton("Annulla", null).show();
                });
            } catch (Throwable e) {
                post(a, () -> Ui.toast(a, Net.explain(e)));
            }
        });
    }

    public static String modelLabel(Activity a) {
        if (Gemini.auto(a)) return "Automatico: l'ultimo Gemini, Flash o Pro in base alla richiesta";
        return Gemini.model(a).replace("models/", "");
    }

    public static void openUrl(Activity a, String url) {
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { Ui.toast(a, "Nessun browser disponibile"); }
    }
}
