package dev.paciocs.tratto;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Apre una funzione dei plugin (tipo "app"): una mini-app in un solo documento HTML, con CSS e JavaScript dentro.
 *
 * Sandbox:
 * - WebView senza accesso a file e content provider, senza geolocalizzazione, senza finestre nuove e senza navigazione;
 * - nessuna rete: ogni richiesta riceve una risposta vuota 403, i caricamenti di rete sono bloccati e il documento
 *   riceve una Content-Security-Policy rigida (solo script e stili inline, immagini e font da data: o blob:);
 * - l'origine è https://&lt;id&gt;.plugin.tratto.invalid, diversa per ogni plugin: localStorage resta separato;
 * - un solo ponte verso l'app, l'oggetto JavaScript «Tratto», con pochi metodi e ingressi sempre controllati.
 *
 * Extra: "id" del plugin, "dir" cartella della nota (assente se aperta dalla schermata dei plugin).
 * Risultato: "file", "w", "h" per un'immagine salvata nella cartella della nota, oppure "text" per un testo.
 */
public class PluginAppActivity extends Activity {

    /** Limiti del ponte JavaScript. */
    static final int MAX_IMAGE_BYTES = 8 * 1024 * 1024, MAX_IMAGE_SIDE = 4096, MAX_IMAGE_PIXELS = 12_000_000;
    static final int MAX_TEXT = 20_000, MAX_TOAST = 200;
    static final int MAX_KEY = 64, MAX_VALUE = 256 * 1024, MAX_STORAGE = 2 * 1024 * 1024, MAX_KEYS = 200;
    private static final Pattern KEY = Pattern.compile("^[A-Za-z0-9_.-]{1,64}$");

    static final String CSP = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; "
            + "img-src data: blob:; font-src data:; media-src data: blob:; connect-src 'none'; frame-src 'none'; "
            + "worker-src 'none'; manifest-src 'none'; form-action 'none'; base-uri 'none'";

    /** Prima di tutto il resto: toglie le API che potrebbero aggirare la policy (WebRTC non è coperto dalla CSP). */
    private static final String PRELUDE = "<script>(function(){var n=['RTCPeerConnection','webkitRTCPeerConnection',"
            + "'RTCDataChannel','WebTransport','SharedWorker','Worker'];for(var i=0;i<n.length;i++){try{"
            + "Object.defineProperty(window,n[i],{value:undefined,writable:false,configurable:false});}catch(e){}}"
            + "try{Object.defineProperty(Navigator.prototype,'serviceWorker',{get:function(){return undefined;},configurable:false});}catch(e){}"
            + "})();</script>";

    static String origin(String id) { return "https://" + id + ".plugin.tratto.invalid"; }

    static String storageName(String id) { return "pluginapp_" + id; }

    private WebView web;
    private String id;
    private File dir;
    private SharedPreferences store;
    private final AtomicBoolean done = new AtomicBoolean(false);

    private int dp(float v) { return Ui.dp(this, v); }

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle b) {
        Ui.init(this);
        super.onCreate(b);
        Intent in = getIntent();
        id = in.getStringExtra("id");
        Plugins.Info info = id == null ? null : Plugins.installedInfo(this, id);
        if (info == null || !Plugins.APP.equals(info.type) || !info.enabled) {
            Ui.toast(this, "Funzione non disponibile");
            finish();
            return;
        }
        String d = in.getStringExtra("dir");
        if (d != null) dir = new File(d);
        store = getSharedPreferences(storageName(id), Context.MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.ime() | android.view.WindowInsets.Type.displayCutout());
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return android.view.WindowInsets.CONSUMED;
        });

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.BAR);
        bar.setPadding(dp(8), dp(4), dp(8), dp(4));
        IconButton back = new IconButton(this, "back");
        back.setContentDescription("Indietro");
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = Ui.text(this, Plugins.appTitle(info), 18, Ui.INK);
        title.setTypeface(Ui.MEDIUM);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(dp(8), 0, dp(8), 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView by = Ui.text(this, "di " + info.author, 12, Ui.MUTED);
        by.setSingleLine(true);
        bar.addView(by);
        root.addView(bar);

        web = new WebView(this);
        web.setBackgroundColor(Ui.BG);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);           // localStorage, separato per origine (una per plugin)
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        //noinspection deprecation
        s.setAllowFileAccessFromFileURLs(false);
        //noinspection deprecation
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setGeolocationEnabled(false);
        //noinspection deprecation
        s.setSaveFormData(false);
        s.setBlockNetworkLoads(true);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setSupportZoom(false);
        web.setWebViewClient(new Sandbox(origin(id) + "/"));
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest r) { r.deny(); }
            @Override public void onGeolocationPermissionsShowPrompt(String o, android.webkit.GeolocationPermissions.Callback cb) { cb.invoke(o, false, false); }
            @Override public boolean onShowFileChooser(WebView w, ValueCallback<android.net.Uri[]> cb, FileChooserParams p) { return false; }
            @Override public boolean onCreateWindow(WebView w, boolean dialog, boolean user, android.os.Message m) { return false; }
        });
        web.addJavascriptInterface(new Bridge(), "Tratto");
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        Ui.styleWindow(this);
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::finish);

        web.loadDataWithBaseURL(origin(id) + "/", wrap(Plugins.appHtml(info)), "text/html", "utf-8", null);
    }

    /** Mette la policy e il preambolo all'inizio del documento (dopo il doctype, così resta in modalità standard). */
    static String wrap(String html) {
        String head = "<meta http-equiv=\"Content-Security-Policy\" content=\"" + CSP + "\">" + PRELUDE;
        int i = 0;
        while (i < html.length() && (Character.isWhitespace(html.charAt(i)) || html.charAt(i) == '﻿')) i++;
        int at = 0;
        if (html.regionMatches(true, i, "<!doctype", 0, 9)) {
            int gt = html.indexOf('>', i);
            if (gt > 0) at = gt + 1;
        }
        return html.substring(0, at) + head + html.substring(at);
    }

    @Override public void onBackPressed() { finish(); }

    @Override protected void onPause() { super.onPause(); if (web != null) web.onPause(); }

    @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }

    @Override protected void onDestroy() {
        if (web != null) {
            web.removeJavascriptInterface("Tratto");
            web.stopLoading();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    /** Nessuna rete e nessuna navigazione. */
    private final class Sandbox extends WebViewClient {
        private final String base;
        Sandbox(String base) { this.base = base; }

        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            if (base.equals(r.getUrl().toString())) return null;
            Map<String, String> h = new HashMap<>();
            h.put("Cache-Control", "no-store");
            return new WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", h, new ByteArrayInputStream(new byte[0]));
        }

        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }

        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            // il motore della pagina si è chiuso: si chiude la funzione, non tutta l'app
            if (web == v) {
                ((android.view.ViewGroup) v.getParent()).removeView(v);
                v.destroy();
                web = null;
            }
            Ui.toast(PluginAppActivity.this, "La funzione si è interrotta");
            finish();
            return true;
        }
    }

    // ================================================================ ponte verso l'app

    private void finishWith(Intent out) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            setResult(RESULT_OK, out);
            finish();
        });
    }

    private void toastOnUi(String s) {
        runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) Ui.toast(this, s); });
    }

    private static String color(int c) { return String.format(Locale.ROOT, "#%06X", c & 0xFFFFFF); }

    /**
     * L'oggetto «Tratto» visibile dal JavaScript della funzione. I metodi arrivano su un thread del motore della pagina:
     * niente accesso diretto all'interfaccia, ogni ingresso viene controllato.
     */
    final class Bridge {

        /** Inserisce nella nota un'immagine PNG ("data:image/png;base64,…") e chiude la funzione. true se accettata. */
        @JavascriptInterface public boolean insertImage(String dataUrl, int widthPx, int heightPx) {
            if (dir == null) { toastOnUi("Per inserire nella nota apri la funzione da una nota (menu Inserisci)"); return false; }
            final String prefix = "data:image/png;base64,";
            if (dataUrl == null || !dataUrl.startsWith(prefix) || dataUrl.length() > prefix.length() + (MAX_IMAGE_BYTES / 3 + 1) * 4) return false;
            if (widthPx < 1 || heightPx < 1 || widthPx > MAX_IMAGE_SIDE || heightPx > MAX_IMAGE_SIDE) return false;
            if (done.get()) return false;
            byte[] png;
            try { png = android.util.Base64.decode(dataUrl.substring(prefix.length()), android.util.Base64.DEFAULT); }
            catch (IllegalArgumentException e) { return false; }
            if (png.length < 8 || png.length > MAX_IMAGE_BYTES) return false;
            byte[] sig = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
            for (int i = 0; i < 8; i++) if (png[i] != sig[i]) return false;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(png, 0, png.length, o);
            int w = o.outWidth, h = o.outHeight;
            if (w < 1 || h < 1 || w > MAX_IMAGE_SIDE || h > MAX_IMAGE_SIDE || (long) w * h > MAX_IMAGE_PIXELS) return false;
            if (!done.compareAndSet(false, true)) return false;
            String name = "plugin_" + id + "_" + UUID.randomUUID().toString().substring(0, 8) + ".png";
            try {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                try (FileOutputStream fo = new FileOutputStream(new File(dir, name))) { fo.write(png); }
            } catch (Exception e) {
                done.set(false);
                toastOnUi("Impossibile salvare l'immagine");
                return false;
            }
            Intent out = new Intent();
            out.putExtra("file", name);
            out.putExtra("w", w);
            out.putExtra("h", h);
            finishWith(out);
            return true;
        }

        /** Inserisce nella nota un testo (casella di testo) e chiude la funzione. true se accettato. */
        @JavascriptInterface public boolean insertText(String text) {
            if (dir == null) { toastOnUi("Per inserire nella nota apri la funzione da una nota (menu Inserisci)"); return false; }
            if (text == null) return false;
            StringBuilder sb = new StringBuilder(Math.min(text.length(), MAX_TEXT));
            for (int i = 0; i < text.length() && sb.length() < MAX_TEXT; i++) {
                char c = text.charAt(i);
                if (c == '\r') continue;
                if (c == '\t') { sb.append("    "); continue; }
                if ((c < 0x20 && c != '\n') || (c >= 0x7F && c <= 0x9F) || (c >= 0x202A && c <= 0x202E) || (c >= 0x2066 && c <= 0x2069)) continue;
                sb.append(c);
            }
            String s = sb.toString();
            if (s.trim().isEmpty() || text.length() > MAX_TEXT * 2) return false;
            if (!done.compareAndSet(false, true)) return false;
            Intent out = new Intent();
            out.putExtra("text", s);
            finishWith(out);
            return true;
        }

        @JavascriptInterface public void toast(String text) {
            if (text == null || text.trim().isEmpty()) return;
            String s = text.length() > MAX_TOAST ? text.substring(0, MAX_TOAST) + "…" : text;
            toastOnUi(s.replaceAll("[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069]", " "));
        }

        /** {"mode":"dark"|"light","accent":"#RRGGBB",…} con i colori dell'interfaccia di Tratto. */
        @JavascriptInterface public String getTheme() {
            try {
                JSONObject o = new JSONObject();
                o.put("mode", Ui.dark ? "dark" : "light");
                o.put("accent", color(Ui.ACCENT));
                o.put("onAccent", color(Ui.ON_ACCENT));
                o.put("accentSoft", color(Ui.ACCENT_SOFT));
                o.put("background", color(Ui.BG));
                o.put("surface", color(Ui.SURFACE));
                o.put("text", color(Ui.INK));
                o.put("muted", color(Ui.MUTED));
                o.put("line", color(Ui.LINE));
                o.put("danger", color(Ui.DANGER));
                return o.toString();
            } catch (Exception e) { return "{\"mode\":\"light\",\"accent\":\"#1E63C4\"}"; }
        }

        /** Valore salvato dalla funzione, o null. */
        @JavascriptInterface public String storageGet(String key) {
            if (key == null || !KEY.matcher(key).matches()) return null;
            synchronized (PluginAppActivity.this) { return store.getString(key, null); }
        }

        /** Salva un valore (null o "" lo cancella). Chiavi: 1-64 tra lettere, cifre, _ . -; valori fino a 256 KB, 2 MB in tutto. */
        @JavascriptInterface public boolean storageSet(String key, String value) {
            if (key == null || !KEY.matcher(key).matches()) return false;
            synchronized (PluginAppActivity.this) {
                if (value == null || value.isEmpty()) { store.edit().remove(key).apply(); return true; }
                if (value.length() > MAX_VALUE) return false;
                Map<String, ?> all = store.getAll();
                long total = 0;
                for (Map.Entry<String, ?> e : all.entrySet()) {
                    if (e.getKey().equals(key)) continue;
                    total += e.getKey().length() + (e.getValue() instanceof String ? ((String) e.getValue()).length() : 0);
                }
                if (!all.containsKey(key) && all.size() >= MAX_KEYS) return false;
                if (total + key.length() + value.length() > MAX_STORAGE) return false;
                store.edit().putString(key, value).apply();
                return true;
            }
        }

        @JavascriptInterface public void close() {
            runOnUiThread(() -> { if (!isFinishing()) finish(); });
        }
    }
}
