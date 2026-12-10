package dev.paciocs.tratto;

import android.content.Context;
import android.content.SharedPreferences;

/** Preferenze dell'app (SharedPreferences "settings"), con i valori predefiniti in un solo posto. */
public final class Settings {
    private Settings() {}

    public static final int CURVE_SOFT = 0, CURVE_NORMAL = 1, CURVE_FIRM = 2;
    public static final int BUTTON_ERASER = 0, BUTTON_HIGHLIGHTER = 1, BUTTON_LASSO = 2, BUTTON_NONE = 3;
    public static final int QUALITY_LOW = 0, QUALITY_MEDIUM = 1, QUALITY_HIGH = 2;
    public static final int SHAPE_HOLD_MIN = 300, SHAPE_HOLD_MAX = 1500;
    /** Lingue offerte per il riconoscimento della scrittura (tag BCP 47). */
    public static final String[] INK_LANGUAGES = {"it", "en", "es", "fr", "de", "pt"};

    public static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    private static boolean b(Context c, String k, boolean def) { return prefs(c).getBoolean(k, def); }
    private static int i(Context c, String k, int def) { return prefs(c).getInt(k, def); }
    private static void put(Context c, String k, boolean v) { prefs(c).edit().putBoolean(k, v).apply(); }
    private static void put(Context c, String k, int v) { prefs(c).edit().putInt(k, v).apply(); }
    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    // ---------------------------------------------------------------- scrittura

    public static boolean palmRejection(Context c) { return b(c, "palmRejection", true); }
    public static void setPalmRejection(Context c, boolean v) { put(c, "palmRejection", v); }

    /** CanvasView.FINGER_AUTO / FINGER_DRAW / FINGER_NAVIGATE. */
    public static int fingerMode(Context c) { return clamp(i(c, "fingerMode", CanvasView.FINGER_AUTO), 0, 2); }
    public static void setFingerMode(Context c, int v) { put(c, "fingerMode", v); }

    public static boolean pressure(Context c) { return b(c, "pressure", true); }
    public static void setPressure(Context c, boolean v) { put(c, "pressure", v); }

    /** 0 morbida, 1 normale, 2 decisa. */
    public static int pressureCurve(Context c) { return clamp(i(c, "pressureCurve", CURVE_NORMAL), 0, 2); }
    public static void setPressureCurve(Context c, int v) { put(c, "pressureCurve", v); }

    /** 0..100. */
    public static int smoothing(Context c) { return clamp(i(c, "smoothing", 30), 0, 100); }
    public static void setSmoothing(Context c, int v) { put(c, "smoothing", clamp(v, 0, 100)); }

    /** 0 gomma, 1 evidenziatore, 2 lazo, 3 nessuna azione. */
    public static int stylusButton(Context c) { return clamp(i(c, "stylusButton", BUTTON_ERASER), 0, 3); }
    public static void setStylusButton(Context c, int v) { put(c, "stylusButton", v); }

    /** Clic del tasto della penna in aria (senza scrivere): come la squeeze della Pencil Pro su iPad. */
    public static final int CLICK_PALETTE = 0, CLICK_ERASER = 1, CLICK_LASSO = 2, CLICK_PREVIOUS = 3, CLICK_NONE = 4;
    public static final String[] CLICK_NAMES = {"Tavolozza rapida", "Gomma", "Lazo", "Strumento precedente", "Nessuna azione"};
    public static int stylusClick(Context c) { return clamp(i(c, "stylusClick", CLICK_PALETTE), 0, 4); }
    public static void setStylusClick(Context c, int v) { put(c, "stylusClick", v); }

    /** Dopo un tratto fatto con lo strumento gomma, torna allo strumento precedente. */
    public static boolean eraserReturns(Context c) { return b(c, "eraserReturns", false); }
    public static void setEraserReturns(Context c, boolean v) { put(c, "eraserReturns", v); }

    public static boolean shapeAuto(Context c) { return b(c, "shapeAuto", false); }
    public static void setShapeAuto(Context c, boolean v) { put(c, "shapeAuto", v); }

    /** 300..1500 ms. */
    public static int shapeHoldMs(Context c) { return clamp(i(c, "shapeHoldMs", 600), SHAPE_HOLD_MIN, SHAPE_HOLD_MAX); }
    public static void setShapeHoldMs(Context c, int v) { put(c, "shapeHoldMs", clamp(v, SHAPE_HOLD_MIN, SHAPE_HOLD_MAX)); }

    public static boolean gestureUndo(Context c) { return b(c, "gestureUndo", true); }
    public static void setGestureUndo(Context c, boolean v) { put(c, "gestureUndo", v); }

    public static boolean haptics(Context c) { return b(c, "haptics", true); }
    public static void setHaptics(Context c, boolean v) { put(c, "haptics", v); }

    /** In modalità scura le pagine chiare vengono mostrate con i colori invertiti. */
    private static Boolean darkPagesCache;
    /** Letta a ogni disegno delle miniature: tenuta in memoria. */
    public static boolean darkPages(Context c) {
        Boolean v = darkPagesCache;
        if (v == null) darkPagesCache = v = b(c, "darkPages", true);
        return v;
    }
    public static void setDarkPages(Context c, boolean v) { darkPagesCache = v; put(c, "darkPages", v); }

    /** Barra di stato (ora, batteria) visibile; la barra dei tasti invece è sempre nascosta. */
    public static boolean statusBar(Context c) { return b(c, "statusBar", true); }
    public static void setStatusBar(Context c, boolean v) { put(c, "statusBar", v); }

    public static boolean hoverCursor(Context c) { return b(c, "hoverCursor", true); }
    public static void setHoverCursor(Context c, boolean v) { put(c, "hoverCursor", v); }

    // ---------------------------------------------------------------- pagine

    public static boolean autoAddPages(Context c) { return b(c, "autoAddPages", true); }
    public static void setAutoAddPages(Context c, boolean v) { put(c, "autoAddPages", v); }

    /** Modello, carta e formato con cui si aprono le nuove note. */
    public static int defaultTemplate(Context c) { return i(c, "defaultTemplate", Templates.LINES); }
    public static int defaultPaper(Context c) { return i(c, "defaultPaper", 0xFFFFFFFF); }
    public static int defaultSize(Context c) { return clamp(i(c, "defaultSize", 0), 0, Page.SIZES.length - 1); }
    public static void setDefaultPaper(Context c, int template, int paper, int size) {
        prefs(c).edit().putInt("defaultTemplate", template).putInt("defaultPaper", paper).putInt("defaultSize", size).apply();
    }
    /** Apertura rapida: la nuova nota si apre subito con il modello predefinito, senza la scelta. Spenta di base. */
    public static boolean quickNew(Context c) { return b(c, "quickNew", false); }
    public static void setQuickNew(Context c, boolean v) { put(c, "quickNew", v); }

    /** Inchiostro immediato: il tratto in corso si disegna direttamente sullo schermo. Acceso di base. */
    public static boolean lowLatency(Context c) { return b(c, "lowLatency", true); }
    public static void setLowLatency(Context c, boolean v) { put(c, "lowLatency", v); }

    // ---------------------------------------------------------------- nome delle nuove note
    public static boolean showNoteTitle(Context c) { return b(c, "showNoteTitle", true); }
    public static void setShowNoteTitle(Context c, boolean v) { put(c, "showNoteTitle", v); }

    public static final String NOTE_NAME_DEFAULT = "Nota {data}";
    public static String noteName(Context c) {
        String s = prefs(c).getString("noteName", NOTE_NAME_DEFAULT);
        return s == null || s.trim().isEmpty() ? NOTE_NAME_DEFAULT : s;
    }
    public static void setNoteName(Context c, String v) { prefs(c).edit().putString("noteName", v == null ? "" : v.trim()).apply(); }

    /** Segnaposti del nome: italiano, inglese, esempio (per l'elenco nelle impostazioni). */
    public static final String[][] NAME_TAGS = {
            {"{data}", "{date}", "8 dic 2026"},
            {"{ora}", "{time}", "14:32"},
            {"{ora-sec}", "{time-sec}", "14:32:05"},
            {"{giorno}", "{day}", "lunedì"},
            {"{gg}", "{dd}", "08"},
            {"{mese}", "{month}", "dicembre"},
            {"{mm}", "{mm}", "12"},
            {"{anno}", "{year}", "2026"},
            {"{aa}", "{yy}", "26"},
            {"{data-breve}", "{short-date}", "08/12/2026"},
            {"{iso}", "{iso}", "2026-12-08"},
            {"{settimana}", "{week}", "49"},
            {"{cartella}", "{folder}", "la cartella aperta"},
            {"{n}", "{n}", "numero della nota nella cartella"},
    };

    public static String formatNoteName(String tpl, String folder, java.util.Date when) { return formatNoteName(tpl, folder, when, 1); }

    /** Nome di una nuova nota dal modello (vedi NAME_TAGS); n è il numero della nota nella cartella. */
    public static String formatNoteName(String tpl, String folder, java.util.Date when, int n) {
        java.util.Locale it = java.util.Locale.ITALIAN;
        String dir = folder == null ? "" : folder;
        String[] fmt = {"d MMM yyyy", "HH:mm", "HH:mm:ss", "EEEE", "dd", "MMMM", "MM", "yyyy", "yy", "dd/MM/yyyy", "yyyy-MM-dd", "w"};
        String s = tpl;
        String[][] map = new String[NAME_TAGS.length * 2][];
        for (int i = 0; i < NAME_TAGS.length; i++) {
            String v = i < fmt.length ? new java.text.SimpleDateFormat(fmt[i], it).format(when) : i == fmt.length ? dir : String.valueOf(n);
            map[2 * i] = new String[]{NAME_TAGS[i][0].substring(1, NAME_TAGS[i][0].length() - 1), v};
            map[2 * i + 1] = new String[]{NAME_TAGS[i][1].substring(1, NAME_TAGS[i][1].length() - 1), v};
        }
        for (String[] m : map) s = s.replaceAll("(?i)\\{" + m[0] + "\\}", java.util.regex.Matcher.quoteReplacement(m[1]));
        // senza cartella non restano trattini o spazi doppi
        s = s.replaceAll("\\s+", " ").replaceAll("^[\\s\\-–·,]+|[\\s\\-–·,]+$", "").trim();
        return s.isEmpty() ? "Senza titolo" : s;
    }

    public static boolean defaultHorizontal(Context c) { return b(c, "defaultHorizontal", false); }
    public static void setDefaultHorizontal(Context c, boolean v) { put(c, "defaultHorizontal", v); }

    // ---------------------------------------------------------------- audio

    /** 0 = 64 kbps, 1 = 128 kbps, 2 = 192 kbps. */
    public static int audioQuality(Context c) { return clamp(i(c, "audioQuality", QUALITY_MEDIUM), 0, 2); }
    public static void setAudioQuality(Context c, int v) { put(c, "audioQuality", v); }

    /** Bitrate in bit/s corrispondente a {@link #audioQuality}. */
    public static int audioBitrate(Context c) {
        switch (audioQuality(c)) {
            case QUALITY_LOW: return 64_000;
            case QUALITY_HIGH: return 192_000;
            default: return 128_000;
        }
    }

    public static boolean keepScreenOn(Context c) { return b(c, "keepScreenOn", true); }
    public static void setKeepScreenOn(Context c, boolean v) { put(c, "keepScreenOn", v); }

    /** Durante la riproduzione scorre alla pagina che si sta riascoltando. */
    public static boolean playbackFollow(Context c) { return b(c, "playbackFollow", true); }
    public static void setPlaybackFollow(Context c, boolean v) { put(c, "playbackFollow", v); }

    // ---------------------------------------------------------------- riconoscimento

    public static String inkLanguage(Context c) {
        String s = prefs(c).getString("inkLanguage", "it");
        for (String l : INK_LANGUAGES) if (l.equals(s)) return l;
        return "it";
    }
    public static void setInkLanguage(Context c, String v) { prefs(c).edit().putString("inkLanguage", v).apply(); }

    public static boolean indexing(Context c) { return b(c, "indexing", true); }
    public static void setIndexing(Context c, boolean v) { put(c, "indexing", v); }
}
