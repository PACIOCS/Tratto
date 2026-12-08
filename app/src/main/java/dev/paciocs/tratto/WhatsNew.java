package dev.paciocs.tratto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * «Novità»: alla prima apertura dopo un aggiornamento mostra il changelog delle versioni nuove
 * (preso dal CHANGELOG.md incluso nell'app). Si può riaprire dalle impostazioni.
 */
public final class WhatsNew {
    private WhatsNew() {}

    private static SharedPreferences prefs(Activity a) { return a.getSharedPreferences("app", Activity.MODE_PRIVATE); }

    /** Da chiamare all'avvio della libreria. */
    public static void maybeShow(Activity a) {
        try {
            PackageInfo pi = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            long code = pi.getLongVersionCode();
            String name = pi.versionName == null ? "" : pi.versionName;
            SharedPreferences p = prefs(a);
            long seen = p.getLong("seenVersionCode", -1);
            String seenName = p.getString("seenVersionName", "");
            if (seen == code) return;
            p.edit().putLong("seenVersionCode", code).putString("seenVersionName", name).apply();
            boolean major = name.matches("[0-9]+[.]0");
            boolean fresh = seen < 0 && pi.firstInstallTime == pi.lastUpdateTime;
            // prima installazione: solo il benvenuto delle versioni principali (1.0, 2.0…)
            if (fresh && !major) return;
            String md = sections(a, name, fresh ? null : seenName);
            if (md.isEmpty()) return;
            show(a, major ? "Benvenuto in Tratto " + name + "!" : "Novità di Tratto " + name, md, null);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Dalle impostazioni: l'elenco di tutte le versioni, dall'ultima (quella installata) alla 0.1.
     * Toccandone una si leggono le sue note; «Tutte le versioni» le mostra di seguito.
     */
    public static void showAll(Activity a) {
        ArrayList<String> versions = versions(a);
        if (versions.isEmpty()) { Ui.toast(a, "Note della patch non disponibili"); return; }
        String installed = "";
        try { installed = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; } catch (Exception ignored) { }
        String[] items = new String[versions.size() + 1];
        items[0] = "Tutte le versioni";
        for (int i = 0; i < versions.size(); i++) {
            String v = versions.get(i);
            // le ultime tre versioni sono attuali, quelle prima sono obsolete
            String tag = v.equals(installed) ? "  ·  installata" : i >= 3 ? "  ·  obsoleta" : "";
            items[i + 1] = "Tratto " + v + tag;
        }
        new AlertDialog.Builder(a)
                .setTitle("Note della patch")
                .setItems(items, (d, w) -> {
                    if (w == 0) show(a, "Tutte le versioni", sections(a, null, null), () -> showAll(a));
                    else {
                        String v = versions.get(w - 1);
                        show(a, "Tratto " + v + (w - 1 >= 3 ? " (obsoleta)" : ""), sections(a, v, null), () -> showAll(a));
                    }
                })
                .setNegativeButton("Chiudi", null)
                .show();
    }

    /** Le versioni del changelog, dalla più recente. */
    private static ArrayList<String> versions(Activity a) {
        ArrayList<String> out = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(a.getAssets().open("CHANGELOG.md"), StandardCharsets.UTF_8))) {
            String l;
            while ((l = br.readLine()) != null) if (l.startsWith("## ")) out.add(l.substring(3).trim());
        } catch (Exception ignored) { }
        return out;
    }

    /**
     * Sezioni "## versione": tutte (from null), oppure dalla versione attuale fino a quella già vista (esclusa).
     * Se la versione vista non è nel changelog si mostra solo quella attuale.
     */
    private static String sections(Activity a, String from, String until) {
        ArrayList<String> versions = new ArrayList<>();
        ArrayList<StringBuilder> bodies = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(a.getAssets().open("CHANGELOG.md"), StandardCharsets.UTF_8))) {
            String l;
            while ((l = br.readLine()) != null) {
                if (l.startsWith("## ")) { versions.add(l.substring(3).trim()); bodies.add(new StringBuilder()); continue; }
                if (bodies.isEmpty()) continue;
                // i sottotitoli "#### Modifiche" diventano titoletti
                if (l.startsWith("#### ")) l = "### " + l.substring(5);
                bodies.get(bodies.size() - 1).append(l).append('\n');
            }
        } catch (Exception e) {
            return "";
        }
        int start = 0, end = versions.size();
        if (from != null) {
            start = versions.indexOf(from);
            if (start < 0) return ""; // nessuna sezione per questa versione: niente finestra
            int stop = until == null || until.isEmpty() ? -1 : versions.indexOf(until);
            end = stop > start ? stop : start + 1;
        }
        StringBuilder out = new StringBuilder();
        boolean single = end - start == 1 && from != null;
        for (int i = start; i < end; i++) {
            if (!single) out.append("# ").append(versions.get(i)).append(i >= 3 ? " · obsoleta" : "").append('\n');
            out.append(bodies.get(i).toString().trim()).append("\n\n");
        }
        return out.toString().trim();
    }

    private static void show(Activity a, String title, String md, Runnable back) {
        float d = a.getResources().getDisplayMetrics().density;
        TextView t = new TextView(a);
        t.setText(Markdown.render(md, Ui.INK, Ui.MUTED, Ui.dark ? 0xFF2A2A2F : 0xFFF0F0F3, d));
        t.setTextSize(15);
        t.setLineSpacing(0, 1.15f);
        t.setTextColor(Ui.INK);
        int pad = (int) (24 * d);
        t.setPadding(pad, (int) (8 * d), pad, (int) (8 * d));
        ScrollView sv = new ScrollView(a);
        sv.addView(t);
        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton(back == null ? "Ho capito" : "Chiudi", null);
        if (back != null) b.setNegativeButton("Altre versioni", (dlg, which) -> back.run());
        b.show();
    }
}
