package dev.paciocs.tratto;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Plugin: quelli installati (da attivare, disattivare, aggiornare, togliere) e quelli disponibili nella raccolta
 * su GitHub, approvati dopo il controllo automatico. Si possono anche provare plugin da un file (per chi li crea).
 */
public class PluginsActivity extends Activity {

    private static final int REQ_FILE = 31;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private LinearLayout list;
    private List<Plugins.Info> index;
    private String indexError;
    private boolean loading = true;
    private int filter = -1;
    private String query = "";
    private Flow chipsRow;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override protected void onCreate(Bundle b) {
        Ui.init(this);
        super.onCreate(b);
        setContentView(buildUi());
        Ui.styleWindow(this);
        render();
        load();
    }

    @Override protected void onDestroy() { super.onDestroy(); bg.shutdown(); }

    private void load() {
        loading = true;
        indexError = null;
        render();
        bg.execute(() -> {
            List<Plugins.Info> r = null;
            String err = null;
            try { r = Plugins.fetchIndex(); }
            catch (Exception e) { err = Net.explain(e); }
            final List<Plugins.Info> res = r;
            final String er = err;
            runOnUiThread(() -> { index = res; indexError = er; loading = false; render(); });
        });
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        // niente sotto la barra di stato e quella di navigazione
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.ime() | android.view.WindowInsets.Type.displayCutout());
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return android.view.WindowInsets.CONSUMED;
        });

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(8), dp(8), dp(8));
        IconButton back = new IconButton(this, "back");
        back.setContentDescription("Indietro");
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = Ui.text(this, "Plugin", 20, Ui.INK);
        title.setTypeface(Ui.MEDIUM);
        title.setPadding(dp(8), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        IconButton more = new IconButton(this, "more");
        more.setContentDescription("Altre azioni");
        more.setOnClickListener(v -> new Sheet(this)
                .item("import", "Prova un plugin da file", () -> {
                    Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.setType("*/*");
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(Intent.createChooser(i, "Scegli un plugin.json"), REQ_FILE);
                })
                .item("share", "Crea un plugin (su GitHub)", () -> open(Plugins.REPO_URL + "/blob/main/CONTRIBUTING.md"))
                .item("search", "Apri la raccolta su GitHub", () -> open(Plugins.REPO_URL))
                .item("undo", "Aggiorna l'elenco", this::load)
                .show(v));
        bar.addView(more);
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int side = dp(16);
        col.setPadding(side, 0, side, dp(32));

        TextView intro = Ui.text(this, "Tavolozze, blocchi e basi per le mappe, strumenti per l'assistente di studio e funzioni "
                + "(piccole app da usare nelle note): fatti dalla comunità. Ogni plugin viene controllato da un bot su GitHub prima "
                + "di arrivare qui, e Tratto lo ricontrolla prima di installarlo. Le funzioni girano isolate: niente internet, "
                + "niente accesso ai tuoi file.", 14, Ui.MUTED);
        intro.setPadding(dp(4), 0, dp(4), dp(12));
        col.addView(intro);

        EditText search = new EditText(this);
        search.setHint("Cerca nei plugin");
        search.setSingleLine(true);
        search.setTextSize(16);
        search.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(12)));
        search.setPadding(dp(12), dp(10), dp(12), dp(10));
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable e) { query = e.toString().trim().toLowerCase(Locale.ITALIAN); render(); }
        });
        col.addView(search, new LinearLayout.LayoutParams(-1, -2));

        chipsRow = new Flow(this);
        chipsRow.setPadding(0, dp(12), 0, dp(4));
        col.addView(chipsRow);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { Ui.toast(this, "Nessun browser per aprire il link"); }
    }

    private void renderChips() {
        chipsRow.removeAllViews();
        for (int i = -1; i < Plugins.TYPES.length; i++) {
            final int idx = i;
            boolean on = filter == i;
            TextView t = Ui.text(this, i < 0 ? "Tutti" : Plugins.TYPE_NAMES[i], 14, on ? Ui.ACCENT : Ui.INK);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(12), 0, dp(12), 0);
            if (on) t.setTypeface(Ui.MEDIUM);
            t.setBackground(on ? Ui.round(Ui.ACCENT_SOFT, dp(18)) : Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(18)));
            t.setOnClickListener(v -> { filter = idx; render(); });
            ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(-2, dp(36));
            lp.setMargins(0, 0, dp(8), dp(8));
            chipsRow.addView(t, lp);
        }
    }

    private boolean matches(Plugins.Info i) {
        if (filter >= 0 && !Plugins.TYPES[filter].equals(i.type)) return false;
        if (query.isEmpty()) return true;
        String s = (i.name + " " + i.description + " " + i.author + " " + String.join(" ", i.tags)).toLowerCase(Locale.ITALIAN);
        return s.contains(query);
    }

    private void render() {
        renderChips();
        list.removeAllViews();
        List<Plugins.Info> inst = Plugins.installed(this);
        ArrayList<Plugins.Info> shownInst = new ArrayList<>();
        for (Plugins.Info i : inst) if (matches(i)) shownInst.add(i);
        if (!shownInst.isEmpty()) {
            list.addView(heading("Installati"));
            for (Plugins.Info i : shownInst) list.addView(card(i, find(i.id), true));
        }
        list.addView(heading("Disponibili"));
        if (loading) { list.addView(note("Carico l'elenco da GitHub…")); return; }
        if (index == null) {
            list.addView(note("Impossibile caricare l'elenco: " + (indexError == null ? "errore sconosciuto" : indexError)));
            TextView retry = Ui.text(this, "Riprova", 16, Ui.ACCENT);
            retry.setPadding(dp(4), dp(8), 0, dp(8));
            retry.setOnClickListener(v -> load());
            list.addView(retry);
            return;
        }
        int n = 0;
        for (Plugins.Info i : index) {
            if (Plugins.installedInfo(this, i.id) != null || !matches(i)) continue;
            list.addView(card(i, i, false));
            n++;
        }
        if (n == 0) list.addView(note(query.isEmpty() && filter < 0 ? "Hai già installato tutti i plugin disponibili" : "Nessun plugin trovato"));
    }

    private Plugins.Info find(String id) {
        if (index != null) for (Plugins.Info i : index) if (i.id.equals(id)) return i;
        return null;
    }

    private TextView heading(String s) {
        TextView t = Ui.text(this, s, 12, Ui.MUTED);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(dp(4), dp(16), 0, dp(8));
        return t;
    }

    private TextView note(String s) {
        TextView t = Ui.text(this, s, 14, Ui.MUTED);
        t.setPadding(dp(4), dp(8), dp(4), dp(8));
        return t;
    }

    /** Scheda di un plugin. local = installato; remote = la sua voce nell'indice (null se non c'è più). */
    private View card(Plugins.Info local, Plugins.Info remote, boolean installed) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        c.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(16)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        c.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        View ic = new View(this);
        ic.setBackground(Sheet.icon(iconFor(local.type), Ui.ACCENT));
        top.addView(ic, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout tcol = new LinearLayout(this);
        tcol.setOrientation(LinearLayout.VERTICAL);
        tcol.setPadding(dp(12), 0, dp(8), 0);
        TextView name = Ui.text(this, local.name, 16, Ui.INK);
        name.setTypeface(Ui.MEDIUM);
        tcol.addView(name);
        tcol.addView(Ui.text(this, Plugins.typeName(local.type) + " · di " + local.author + " · " + local.version, 12, Ui.MUTED));
        top.addView(tcol, new LinearLayout.LayoutParams(0, -2, 1f));
        if (installed) {
            Switch sw = new Switch(this);
            sw.setChecked(local.enabled);
            sw.setContentDescription(local.enabled ? "Attivo" : "Disattivato");
            sw.setOnCheckedChangeListener((v, on) -> { Plugins.setEnabled(this, local.id, on); render(); });
            top.addView(sw);
        }
        c.addView(top);
        TextView desc = Ui.text(this, local.description, 14, Ui.INK);
        desc.setPadding(0, dp(8), 0, dp(4));
        c.addView(desc);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        if (installed) {
            if (remote != null && Plugins.compareVersions(remote.version, local.version) > 0)
                actions.addView(button("Aggiorna a " + remote.version, true, () -> install(remote)));
            actions.addView(button("Rimuovi", false, () -> Ui.confirm(this, "Rimuovere «" + local.name + "»?",
                    removeNote(local.type), "Rimuovi", () -> { Plugins.uninstall(this, local.id); render(); })));
        } else {
            boolean tooNew = local.minApp > Plugins.versionCode(this);
            if (tooNew) {
                TextView t = Ui.text(this, "Serve una versione più nuova di Tratto", 14, Ui.MUTED);
                actions.addView(t);
            } else actions.addView(button("Installa", true, () -> install(local)));
        }
        c.addView(actions);
        return c;
    }

    /** Cosa resta togliendo il plugin: quello che ha messo nelle note è fatto di oggetti normali e rimane. */
    private static String removeNote(String type) {
        switch (type) {
            case Plugins.ELEMENTS: return "Gli elementi già inseriti nelle note restano: sono tratti e testi normali.";
            case Plugins.PAPERS: return "Le pagine che usano le sue carte restano uguali: ogni nota ne tiene una copia.";
            case Plugins.PENS: return "Quello che hai scritto con le sue penne resta com'è.";
            case Plugins.STUDY: return "Quello che i suoi strumenti hanno già scritto nelle note resta.";
            default: return "Le mappe già fatte con i suoi blocchi restano come sono.";
        }
    }

    private static String iconFor(String type) {
        switch (type) {
            case Plugins.PALETTE: return "palette";
            case Plugins.BLOCKS: return "blocks";
            case Plugins.TEMPLATES: return "diagram";
            case Plugins.ELEMENTS: return "shapes";
            case Plugins.PAPERS: return "templates";
            case Plugins.PENS: return "pen";
            default: return "sparkle";
        }
    }

    private TextView button(String label, boolean primary, Runnable r) {
        TextView t = Ui.text(this, label, 14, primary ? Ui.ON_ACCENT : Ui.INK);
        t.setTypeface(Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), 0, dp(16), 0);
        t.setBackground(primary ? Ui.round(Ui.ACCENT, dp(18)) : Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(18)));
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
        lp.leftMargin = dp(8);
        lp.topMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private void install(Plugins.Info i) {
        Ui.toast(this, "Installo «" + i.name + "»…");
        bg.execute(() -> {
            try {
                Plugins.install(this, i);
                runOnUiThread(() -> { Ui.toast(this, "«" + i.name + "» installato"); render(); });
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(this, e.getMessage() == null ? "Installazione non riuscita" : e.getMessage()));
            }
        });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_FILE || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        bg.execute(() -> {
            try (java.io.InputStream in = getContentResolver().openInputStream(u)) {
                byte[] b = Net.readAll(in);
                if (b.length > Plugins.MAX_BYTES) throw new Exception("Plugin troppo grande (massimo 64 KB)");
                String err = Plugins.installLocal(this, b);
                runOnUiThread(() -> {
                    if (err != null) Ui.toast(this, "Plugin non valido: " + err);
                    else { Ui.toast(this, "Plugin installato per prova"); render(); }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(this, e.getMessage() == null ? "File non leggibile" : e.getMessage()));
            }
        });
    }
}
