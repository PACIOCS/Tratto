package dev.paciocs.tratto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Costanti grafiche e piccoli helper per costruire l'interfaccia in codice. */
public final class Ui {
    // Colori dell'interfaccia: impostati da init() in base al tema (chiaro / scuro).
    public static int BG, SURFACE, BAR, WORKSPACE, INK, MUTED, FAINT, ACCENT, ACCENT_SOFT, LINE, DANGER, RECORD;
    /** Testo e icone sopra l'accento: bianco sul blu scuro, inchiostro scuro sul blu chiaro del tema scuro. */
    public static int ON_ACCENT;
    /** Unico colore per il riscontro al tocco (ripple). */
    public static int RIPPLE;
    /** Superficie scura dei menu contestuali (selezione, formattazione testo). */
    public static int CONTEXT_BAR;
    public static boolean dark;

    public static final int THEME_SYSTEM = 0, THEME_LIGHT = 1, THEME_DARK = 2;

    static { setPalette(false); }

    private static void setPalette(boolean d) {
        dark = d;
        if (!d) {
            BG = 0xFFF2F2F4; SURFACE = 0xFFFFFFFF; BAR = 0xFFFFFFFF; WORKSPACE = 0xFFEBEBEE;
            INK = 0xFF1C1C1F; MUTED = 0xFF6C6C72; FAINT = 0xFF9A9AA0;
            ACCENT = 0xFF1E63C4; ACCENT_SOFT = 0xFFE4EDF9; LINE = 0xFFE2E2E6;
            DANGER = 0xFFC0392B; RECORD = DANGER; CONTEXT_BAR = 0xFF22262B;
            ON_ACCENT = 0xFFFFFFFF; RIPPLE = 0x1F000000;
        } else {
            BG = 0xFF121214; SURFACE = 0xFF1C1C1F; BAR = 0xFF1C1C1F; WORKSPACE = 0xFF0C0C0E;
            INK = 0xFFECECEF; MUTED = 0xFFA2A2AA; FAINT = 0xFF6E6E76;
            ACCENT = 0xFF79A8F2; ACCENT_SOFT = 0xFF1F2C40; LINE = 0xFF2E2E33;
            DANGER = 0xFFE5736A; RECORD = DANGER; CONTEXT_BAR = 0xFF2C2C31;
            ON_ACCENT = 0xFF0E1A2E; RIPPLE = 0x29FFFFFF;
        }
    }

    public static int themePref(Context c) {
        return c.getSharedPreferences("app", Context.MODE_PRIVATE).getInt("theme", THEME_SYSTEM);
    }

    public static void setThemePref(Context c, int t) {
        c.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putInt("theme", t).apply();
    }

    /**
     * Da chiamare in onCreate PRIMA di super.onCreate(): sceglie la palette e il tema di sistema
     * (finestre di dialogo, menu, campi di testo) in base alla preferenza o alla modalità scura del sistema.
     */
    public static void init(Activity a) {
        int pref = themePref(a);
        boolean sysDark = (a.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        boolean d = pref == THEME_DARK || (pref == THEME_SYSTEM && sysDark);
        setPalette(d);
        a.setTheme(d ? R.style.Tratto_Dark : R.style.Tratto_Light);
        // le carte dei plugin devono essere note prima di disegnare qualsiasi pagina
        Plugins.installed(a);
    }

    /** Colori di barra di stato e navigazione coerenti col tema. Da chiamare dopo setContentView. */
    public static void styleWindow(Activity a) {
        android.view.Window w = a.getWindow();
        w.setStatusBarColor(BAR);
        w.setNavigationBarColor(BAR);
        if (android.os.Build.VERSION.SDK_INT < 30) {
            int flags = a.getWindow().getDecorView().getSystemUiVisibility();
            int light = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            flags = dark ? flags & ~light : flags | light;
            flags |= android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            if (!Settings.statusBar(a)) flags |= android.view.View.SYSTEM_UI_FLAG_FULLSCREEN;
            else flags &= ~android.view.View.SYSTEM_UI_FLAG_FULLSCREEN;
            a.getWindow().getDecorView().setSystemUiVisibility(flags);
            return;
        }
        android.view.WindowInsetsController c = w.getInsetsController();
        if (c != null) {
            int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            c.setSystemBarsAppearance(dark ? 0 : mask, mask);
            // la barra dei tasti (indietro, home, app recenti) resta nascosta: compare scorrendo dal bordo e poi sparisce
            int hidden = android.view.WindowInsets.Type.navigationBars();
            if (!Settings.statusBar(a)) hidden |= android.view.WindowInsets.Type.statusBars();
            else c.show(android.view.WindowInsets.Type.statusBars());
            c.hide(hidden);
            c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    public interface TextCallback { void onText(String s); }

    /** Peso 500 per l'enfasi: la gerarchia la fanno dimensione e colore, non il grassetto. */
    public static final android.graphics.Typeface MEDIUM =
            android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL);

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    /** Ripple col colore unico dell'app; mask null = senza bordo. */
    public static android.graphics.drawable.RippleDrawable ripple(android.graphics.drawable.Drawable content, android.graphics.drawable.Drawable mask) {
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(RIPPLE), content, mask);
    }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    public static GradientDrawable outline(int fill, int stroke, float strokePx, float radiusPx) {
        GradientDrawable g = round(fill, radiusPx);
        g.setStroke(Math.max(1, Math.round(strokePx)), stroke);
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    public static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_SHORT).show(); }

    /** Finestra con un campo di testo. */
    public static void prompt(Activity a, String title, String initial, String okLabel, TextCallback cb) {
        EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setSingleLine(true);
        e.setText(initial == null ? "" : initial);
        e.setSelectAllOnFocus(true);
        FrameLayout box = new FrameLayout(a);
        int p = dp(a, 20);
        box.setPadding(p, dp(a, 8), p, 0);
        box.addView(e);
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(title)
                .setView(box)
                .setPositiveButton(okLabel, (di, w) -> cb.onText(e.getText().toString().trim()))
                .setNegativeButton("Annulla", null)
                .create();
        d.setOnShowListener(x -> { e.requestFocus(); });
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
    }

    public static void confirm(Activity a, String title, String msg, String okLabel, Runnable ok) {
        new AlertDialog.Builder(a).setTitle(title).setMessage(msg)
                .setPositiveButton(okLabel, (d, w) -> ok.run())
                .setNegativeButton("Annulla", null).show();
    }

    public static String time(long ms) {
        long s = ms / 1000;
        return String.format(java.util.Locale.ITALY, "%d:%02d", s / 60, s % 60);
    }

    public static final int CENTER = Gravity.CENTER;
}
