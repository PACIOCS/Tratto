package dev.paciocs.tratto;

import java.util.List;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

/**
 * Modelli di carta: righe, quadretti, quaderni di scuola, lavagna, organizzazione, studio, musica ecc.
 * Tutto è disegnato con primitive Canvas in unità pagina (larghezza 1000 = 210 mm, vedi {@link Page#MM}).
 * Gli id sono salvati nelle note: non vanno mai rinumerati, solo aggiunti in coda.
 */
public final class Templates {
    public static final int BLANK = 0, LINES = 1, NARROW = 2, WIDE = 3, MARGIN = 4, GRID5 = 5, GRID10 = 6,
            DOTS = 7, MILLI = 8, ISO = 9, CORNELL = 10, MUSIC = 11, SCHOOL1 = 12, SCHOOL2 = 13, SCHOOL3 = 14,
            TODO = 15, PLANNER = 16, CALLIGRAPHY = 17, DOTS_BIG = 18, GRID4 = 19,
            LINES7 = 20, COLLEGE = 21, GRID2 = 22, GRID7 = 23, MATH = 24, DOTS3 = 25, ENGINEER = 26, HEX = 27,
            POLAR = 28, AXES = 29, TWO_COL = 30, MUSIC_CLEF = 31, TAB = 32, LETTER = 33, DIARY = 34, MEETING = 35,
            DAY = 36, WEEK_V = 37, MONTH = 38, HABIT = 39, BUDGET = 40, SHOPPING = 41, CHECKLIST = 42,
            STORYBOARD = 43, COMIC = 44, FLASHCARD = 45, BULLET = 46, TIMETABLE = 47, MINDMAP = 48,
            SCHOOL_COLOR = 49, FAIR_COPY = 50, BOARD_GRID = 51, ISO_DOTS = 52, STAFF_TAB = 53, COMIC_STRIP = 54,
            SKETCH = 55;

    /** Tutti i modelli, nell'ordine in cui mostrarli in un elenco piatto. */
    public static final int[] ORDER = {BLANK, LINES, NARROW, WIDE, MARGIN, GRID4, GRID5, GRID10, DOTS, DOTS_BIG,
            MILLI, ISO, CORNELL, SCHOOL1, SCHOOL2, SCHOOL3, MUSIC, CALLIGRAPHY, TODO, PLANNER,
            LINES7, COLLEGE, TWO_COL, LETTER, FAIR_COPY, GRID2, GRID7, MATH, ENGINEER, BOARD_GRID, DOTS3, ISO_DOTS,
            HEX, POLAR, AXES, SCHOOL_COLOR, TIMETABLE, FLASHCARD, MINDMAP, CHECKLIST, SHOPPING, DAY, WEEK_V, MONTH,
            HABIT, BUDGET, MEETING, DIARY, BULLET, MUSIC_CLEF, TAB, STAFF_TAB, STORYBOARD, COMIC, COMIC_STRIP, SKETCH};

    public static String name(int t) {
        if (PluginPapers.is(t)) return PluginPapers.name(t);
        switch (t) {
            case BLANK: return "Bianca";
            case LINES: return "Righe";
            case NARROW: return "Righe strette";
            case WIDE: return "Righe larghe";
            case MARGIN: return "Righe con margine";
            case GRID4: return "Quadretti 4 mm";
            case GRID5: return "Quadretti 5 mm";
            case GRID10: return "Quadretti 1 cm";
            case DOTS: return "Puntini";
            case DOTS_BIG: return "Puntini larghi";
            case MILLI: return "Millimetrata";
            case ISO: return "Isometrica";
            case CORNELL: return "Cornell";
            case SCHOOL1: return "Quaderno di 1ª";
            case SCHOOL2: return "Quaderno di 2ª";
            case SCHOOL3: return "Quaderno di 3ª-5ª";
            case MUSIC: return "Pentagramma";
            case CALLIGRAPHY: return "Calligrafia";
            case TODO: return "Lista cose da fare";
            case PLANNER: return "Planner settimanale";
            case LINES7: return "Righe 7 mm";
            case COLLEGE: return "Righe universitarie";
            case GRID2: return "Quadretti 2 mm";
            case GRID7: return "Quadretti 7 mm";
            case MATH: return "Quadretti con margine";
            case DOTS3: return "Puntini 3 mm";
            case ENGINEER: return "Carta ingegneristica";
            case HEX: return "Esagonale";
            case POLAR: return "Polare";
            case AXES: return "Assi cartesiani";
            case TWO_COL: return "Doppia colonna";
            case MUSIC_CLEF: return "Pentagramma con chiave";
            case TAB: return "Tablatura chitarra";
            case LETTER: return "Carta da lettera";
            case DIARY: return "Diario";
            case MEETING: return "Verbale riunione";
            case DAY: return "Planner giornaliero";
            case WEEK_V: return "Settimana in colonne";
            case MONTH: return "Calendario mensile";
            case HABIT: return "Habit tracker";
            case BUDGET: return "Tabella spese";
            case SHOPPING: return "Lista della spesa";
            case CHECKLIST: return "Checklist";
            case STORYBOARD: return "Storyboard";
            case COMIC: return "Fumetto";
            case FLASHCARD: return "Flashcard";
            case BULLET: return "Bullet journal";
            case TIMETABLE: return "Orario scolastico";
            case MINDMAP: return "Mappa concettuale";
            case SCHOOL_COLOR: return "Righe colorate (1ª)";
            case FAIR_COPY: return "Bella copia";
            case BOARD_GRID: return "Griglia leggera";
            case ISO_DOTS: return "Puntini isometrici";
            case STAFF_TAB: return "Pentagramma e tablatura";
            case COMIC_STRIP: return "Strisce a fumetti";
            case SKETCH: return "Schizzo con didascalia";
        }
        return "?";
    }

    // Colori carta: si aggiungono SOLO in coda, l'ordine esistente non cambia.
    public static final int PAPER_BOARD_GREEN = 0xFF2E4A3B, PAPER_BOARD_BLACK = 0xFF25282C,
            PAPER_BOARD_BORDEAUX = 0xFF3B2B2B, PAPER_BOARD_BLUE = 0xFF1F3A55, PAPER_SLATE = 0xFF3B4146;

    public static final int[] PAPERS = {0xFFFFFFFF, 0xFFFBF7EC, 0xFFFFF6C7, 0xFFEAF3FB, 0xFFFCEEF0, 0xFFEAF6EE,
            0xFFEFEFEF, 0xFFE3D3B5, PAPER_BOARD_GREEN, PAPER_BOARD_BLACK, 0xFF1C2333, PAPER_BOARD_BORDEAUX,
            PAPER_BOARD_BLUE, PAPER_SLATE};
    public static final String[] PAPER_NAMES = {"Bianca", "Avorio", "Gialla", "Azzurra", "Rosa", "Menta",
            "Grigia", "Kraft", "Lavagna verde", "Lavagna nera", "Notte", "Lavagna bordeaux",
            "Lavagna blu", "Ardesia"};

    /**
     * Righe su cui appoggiare il testo da tastiera: {prima riga, passo} in unità pagina, oppure null.
     * Vale per i fogli a righe e per quadretti e puntini. Sulla lavagna il motivo parte da 0.
     */
    public static float[] lineGrid(int t, float pageH, boolean whiteboard) {
        if (PluginPapers.is(t)) return whiteboard ? null : PluginPapers.lines(t);
        float mm = Page.MM;
        float lines = 0, grid = 0;
        switch (t) {
            case LINES: case MARGIN: lines = 8; break;
            case NARROW: lines = 6; break;
            case WIDE: lines = 10; break;
            case LINES7: lines = 7; break;
            case SCHOOL3: lines = 9; break;
            case COLLEGE:
                return whiteboard ? null : new float[]{28 * mm + 7.1f * mm, 7.1f * mm};
            case FAIR_COPY:
                return whiteboard ? null : new float[]{30 * mm, 8 * mm};
            case GRID4: grid = 4; break;
            case GRID5: case DOTS: case MILLI: case ISO_DOTS: grid = 5; break;
            case GRID7: grid = 7; break;
            case GRID10: case DOTS_BIG: case BOARD_GRID: grid = 10; break;
            case GRID2: grid = 6; break;
            case DOTS3: grid = 6; break;
            case ENGINEER: grid = 4; break;
        }
        if (lines > 0) return new float[]{whiteboard ? 0 : 22 * mm, lines * mm};
        if (grid > 0) {
            float step = grid * mm;
            float base = (t == GRID2 ? 2 : t == DOTS3 ? 3 : grid) * mm;
            float top = whiteboard ? 0 : (pageH % base) / 2f;
            return new float[]{top, step};
        }
        return null;
    }

    public static boolean isDark(int c) {
        int lum = (int) (0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255));
        return lum < 110;
    }

    /** Vero per i colori "lavagna" (con cornice di legno). */
    public static boolean isBoard(int paper) {
        return paper == PAPER_BOARD_GREEN || paper == PAPER_BOARD_BLACK || paper == PAPER_BOARD_BORDEAUX
                || paper == PAPER_BOARD_BLUE || paper == PAPER_SLATE;
    }

    // ------------------------------------------------------------------ categorie e preset

    public static final String[] CATEGORIES = {"Base", "Righe", "Quadretti e puntini", "Scuola", "Lavagna",
            "Organizzazione", "Studio", "Musica", "Creatività"};
    /** Indice della categoria "Lavagna" (preset con carta lavagna). */
    public static final int CAT_BOARD = 4;
    /** Categoria in più, dopo quelle fisse: le carte dei plugin installati. */
    public static final int CAT_PLUGIN = CATEGORIES.length;

    public static int categoryCount() { return CATEGORIES.length + 1; }

    public static String categoryName(int i) { return i == CAT_PLUGIN ? "Dai plugin" : CATEGORIES[i]; }

    private static Preset[] pluginPresets() {
        List<PluginPapers.Spec> l = PluginPapers.offered();
        Preset[] r = new Preset[l.size()];
        for (int i = 0; i < r.length; i++) r[i] = new Preset(l.get(i).name, l.get(i).id, -1);
        return r;
    }

    private static final int[][] CAT_IDS = {
            {BLANK, LINES, MARGIN, GRID5, GRID10, DOTS, CORNELL, TODO},
            {LINES, NARROW, LINES7, WIDE, MARGIN, COLLEGE, TWO_COL, LETTER, FAIR_COPY, CALLIGRAPHY},
            {GRID2, GRID4, GRID5, GRID7, GRID10, MATH, MILLI, ENGINEER, BOARD_GRID, DOTS3, DOTS, DOTS_BIG,
                    ISO, ISO_DOTS, HEX, POLAR, AXES},
            {SCHOOL1, SCHOOL_COLOR, SCHOOL2, SCHOOL3, GRID10, MATH, FAIR_COPY, TIMETABLE},
            null, // Lavagna: vedi BOARD_PRESETS
            {TODO, CHECKLIST, SHOPPING, DAY, PLANNER, WEEK_V, MONTH, HABIT, BUDGET, MEETING, DIARY, BULLET},
            {CORNELL, FLASHCARD, MINDMAP, TWO_COL, COLLEGE, AXES, TIMETABLE},
            {MUSIC, MUSIC_CLEF, TAB, STAFF_TAB},
            {BLANK, STORYBOARD, COMIC, COMIC_STRIP, SKETCH, CALLIGRAPHY, BULLET, DOTS_BIG, ISO_DOTS, HEX},
    };

    /** Un modello già pronto: modello + colore carta (-1 = mantieni il colore scelto). */
    public static final class Preset {
        public final String name;
        public final int template, paper;

        public Preset(String name, int template, int paper) {
            this.name = name; this.template = template; this.paper = paper;
        }
    }

    private static final Preset[] BOARD_PRESETS = {
            new Preset("Lavagna verde", BLANK, PAPER_BOARD_GREEN),
            new Preset("Lavagna nera", BLANK, PAPER_BOARD_BLACK),
            new Preset("Lavagna blu", BLANK, PAPER_BOARD_BLUE),
            new Preset("Lavagna bordeaux", BLANK, PAPER_BOARD_BORDEAUX),
            new Preset("Ardesia", BLANK, PAPER_SLATE),
            new Preset("Lavagna da insegnante", BOARD_GRID, PAPER_BOARD_GREEN),
            new Preset("Lavagna a quadretti", GRID10, PAPER_BOARD_GREEN),
            new Preset("Lavagna a righe", WIDE, PAPER_BOARD_BLACK),
            new Preset("Lavagna con pentagramma", MUSIC_CLEF, PAPER_BOARD_GREEN),
            new Preset("Lavagna con assi", AXES, PAPER_BOARD_BLACK),
            new Preset("Lavagna a puntini", DOTS_BIG, PAPER_BOARD_BLUE),
            new Preset("Lavagna di 1ª", SCHOOL1, PAPER_BOARD_GREEN),
            new Preset("Lavagna esagonale", HEX, PAPER_SLATE),
    };

    /** Id dei modelli di una categoria (per "Lavagna" quelli dei preset, anche ripetuti). */
    public static int[] inCategory(int categoryIndex) {
        if (categoryIndex == CAT_PLUGIN) {
            Preset[] ps = pluginPresets();
            int[] r = new int[ps.length];
            for (int i = 0; i < r.length; i++) r[i] = ps[i].template;
            return r;
        }
        if (categoryIndex < 0 || categoryIndex >= CATEGORIES.length) return new int[0];
        if (categoryIndex == CAT_BOARD) {
            int[] r = new int[BOARD_PRESETS.length];
            for (int i = 0; i < r.length; i++) r[i] = BOARD_PRESETS[i].template;
            return r;
        }
        return CAT_IDS[categoryIndex].clone();
    }

    /** Preset di una categoria: per le categorie normali paper = -1 (mantieni la carta scelta). */
    public static Preset[] presets(int categoryIndex) {
        if (categoryIndex == CAT_PLUGIN) return pluginPresets();
        if (categoryIndex < 0 || categoryIndex >= CATEGORIES.length) return new Preset[0];
        if (categoryIndex == CAT_BOARD) return BOARD_PRESETS.clone();
        int[] ids = CAT_IDS[categoryIndex];
        Preset[] r = new Preset[ids.length];
        for (int i = 0; i < ids.length; i++) r[i] = new Preset(name(ids[i]), ids[i], -1);
        return r;
    }

    /** Categoria iniziale per un modello: le lavagne vanno in "Lavagna", poi la prima che lo contiene. */
    public static int categoryOf(int template, int paper) {
        if (PluginPapers.is(template)) return CAT_PLUGIN;
        if (isBoard(paper)) for (Preset p : BOARD_PRESETS) if (p.template == template) return CAT_BOARD;
        for (int i = 0; i < CATEGORIES.length; i++) {
            if (i == CAT_BOARD) continue;
            for (int id : CAT_IDS[i]) if (id == template) return i;
        }
        return 0;
    }

    // ------------------------------------------------------------------ disegno

    private static final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint pts = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF tmp = new RectF();
    private static final Typeface REG = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface MED = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final float MM = Page.MM;
    private static final int LEFT = 0, CENTER = 1, RIGHT = 2;

    // colori correnti (validi dentro un metodo synchronized)
    private static boolean cDark;
    private static int cLine, cStrong, cFaint, cRed, cText, cTitle, cTint, cPaper;

    /** Colori che seguono la carta, per le carte dei plugin: 0 righe, 1 forti, 2 leggere, 3 rosso, 4 testo, 5 titoli. */
    static synchronized int token(int i, int paper) {
        setColors(paper);
        switch (i) {
            case 1: return cStrong;
            case 2: return cFaint;
            case 3: return cRed;
            case 4: return cText;
            case 5: return cTitle;
            default: return cLine;
        }
    }

    private static void setColors(int paper) {
        cDark = isDark(paper);
        cPaper = paper;
        cLine = cDark ? 0x5CFFFFFF : 0xFFB9C9DB;
        cStrong = cDark ? 0x8CFFFFFF : 0xFF8FA8C4;
        cFaint = cDark ? 0x26FFFFFF : 0x66B9C9DB;
        cRed = cDark ? 0xCCFF9A9A : 0xFFE58C8C;
        cText = cDark ? 0x99FFFFFF : 0xFF8592A3;
        cTitle = cDark ? 0xCCFFFFFF : 0xFF5E7089;
        cTint = cDark ? 0x12FFFFFF : 0x1F8FA8C4;
    }

    public static synchronized void draw(Canvas c, int t, float w, float h, int paper) {
        if (PluginPapers.is(t)) { PluginPapers.draw(c, t, w, h, paper); return; }
        setColors(paper);
        boolean dark = isDark(paper);
        int lc = dark ? 0x5CFFFFFF : 0xFFB9C9DB;
        int lcStrong = dark ? 0x8CFFFFFF : 0xFF8FA8C4;
        int lcFaint = dark ? 0x26FFFFFF : 0x66B9C9DB;
        int red = dark ? 0xCCFF9A9A : 0xFFE58C8C;
        float mm = Page.MM;
        pen(lc, 1.1f);
        float top = 22 * mm;
        switch (t) {
            case BLANK: break;
            case LINES: hLines(c, w, h, top, 8 * mm, 0); break;
            case NARROW: hLines(c, w, h, top, 6 * mm, 0); break;
            case WIDE: hLines(c, w, h, top, 10 * mm, 0); break;
            case MARGIN:
                hLines(c, w, h, top, 8 * mm, 0);
                line.setColor(red);
                c.drawLine(25 * mm, 0, 25 * mm, h, line);
                break;
            case GRID4: grid(c, w, h, 4 * mm); break;
            case GRID5: grid(c, w, h, 5 * mm); break;
            case GRID10: grid(c, w, h, 10 * mm); break;
            case DOTS: dots(c, w, h, 5 * mm, dark); break;
            case DOTS_BIG: dots(c, w, h, 10 * mm, dark); break;
            case MILLI: {
                line.setColor(dark ? 0x1EFFFFFF : 0x44E58C5A); line.setStrokeWidth(sw(0.5f)); gridRaw(c, w, h, mm);
                line.setColor(dark ? 0x40FFFFFF : 0x88E58C5A); line.setStrokeWidth(sw(0.8f)); gridRaw(c, w, h, 5 * mm);
                line.setColor(dark ? 0x70FFFFFF : 0xCCE58C5A); line.setStrokeWidth(sw(1.2f)); gridRaw(c, w, h, 10 * mm);
                break;
            }
            case ISO: iso(c, w, h, 6 * mm); break;
            case CORNELL: {
                float head = 30 * mm, foot = h - 55 * mm, cue = 60 * mm;
                hLinesRange(c, 0, w, head, foot, 8 * mm);
                line.setColor(lcStrong); line.setStrokeWidth(sw(1.6f));
                c.drawLine(0, head, w, head, line);
                c.drawLine(cue, head, cue, foot, line);
                c.drawLine(0, foot, w, foot, line);
                line.setColor(lc); line.setStrokeWidth(sw(1.1f));
                hLinesRange(c, 0, w, foot + 8 * mm, h - 4 * mm, 8 * mm);
                break;
            }
            case SCHOOL1: school1(c, w, h, lc, lcStrong); break;
            case SCHOOL2: school2(c, w, h, lc, lcFaint); break;
            case SCHOOL3: {
                hLines(c, w, h, top, 9 * mm, 0);
                line.setColor(red);
                c.drawLine(22 * mm, 0, 22 * mm, h, line);
                c.drawLine(w - 12 * mm, 0, w - 12 * mm, h, line);
                break;
            }
            case MUSIC: music(c, w, h, lcStrong); break;
            case CALLIGRAPHY: calligraphy(c, w, h, lc, lcFaint); break;
            case TODO: todo(c, w, h, lc, lcStrong); break;
            case PLANNER: planner(c, w, h, lc, lcStrong, dark); break;
            default: drawMore(c, t, w, h); break;
        }
        pen(lc, 1.1f);
    }

    // ================================================================== modelli originali

    private static void hLines(Canvas c, float w, float h, float top, float step, float left) {
        for (float y = top; y < h - 6; y += step) c.drawLine(left, y, w, y, line);
    }

    private static void hLinesRange(Canvas c, float x0, float x1, float y0, float y1, float step) {
        for (float y = y0 + step; y < y1 - 2; y += step) c.drawLine(x0, y, x1, y, line);
    }

    private static void grid(Canvas c, float w, float h, float step) {
        line.setStrokeWidth(sw(0.9f));
        gridRaw(c, w, h, step);
        line.setStrokeWidth(sw(1.1f));
    }

    private static void gridRaw(Canvas c, float w, float h, float step) {
        float ox = (w % step) / 2f;
        for (float x = ox; x <= w; x += step) c.drawLine(x, 0, x, h, line);
        float oy = (h % step) / 2f;
        for (float y = oy; y <= h; y += step) c.drawLine(0, y, w, y, line);
    }

    private static void dots(Canvas c, float w, float h, float step, boolean dark) {
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(dark ? 0x80FFFFFF : 0xFF9DB0C6);
        float ox = (w % step) / 2f, oy = (h % step) / 2f;
        for (float y = oy; y <= h; y += step)
            for (float x = ox; x <= w; x += step) c.drawCircle(x, y, 1.6f, fill);
    }

    private static void iso(Canvas c, float w, float h, float step) {
        line.setStrokeWidth(sw(0.8f));
        float dy = step;                       // distanza tra righe parallele
        float tan = (float) Math.tan(Math.toRadians(30));
        // verticali
        float dx = step / (float) Math.cos(Math.toRadians(30));
        for (float x = 0; x <= w; x += dx) c.drawLine(x, 0, x, h, line);
        // diagonali a +30° e -30°
        float span = w * tan;
        float stepY = dy / (float) Math.cos(Math.toRadians(30)) * 1f;
        for (float y = -span; y <= h + span; y += stepY) {
            c.drawLine(0, y, w, y + span, line);
            c.drawLine(0, y, w, y - span, line);
        }
        line.setStrokeWidth(sw(1.1f));
    }

    /** Quaderno di prima: fasce con riga centrale evidenziata per lettere minuscole. */
    private static void school1(Canvas c, float w, float h, int lc, int strong) {
        float mm = Page.MM;
        float y = 20 * mm;
        float zone = 4.5f * mm, gap = 5 * mm;
        Paint band = fill;
        band.setStyle(Paint.Style.FILL);
        band.setColor((lc & 0x00FFFFFF) | 0x22000000);
        while (y + 3 * zone < h - 10) {
            c.drawRect(0, y + zone, w, y + 2 * zone, band);
            line.setColor(lc);
            c.drawLine(0, y, w, y, line);
            c.drawLine(0, y + 3 * zone, w, y + 3 * zone, line);
            line.setColor(strong);
            c.drawLine(0, y + zone, w, y + zone, line);
            c.drawLine(0, y + 2 * zone, w, y + 2 * zone, line);
            y += 3 * zone + gap;
        }
    }

    /** Quaderno di seconda: coppie di righe ravvicinate con interlinea più ampia. */
    private static void school2(Canvas c, float w, float h, int lc, int faint) {
        float mm = Page.MM;
        float y = 22 * mm;
        while (y + 4 * mm < h - 10) {
            line.setColor(faint);
            c.drawLine(0, y, w, y, line);
            line.setColor(lc);
            c.drawLine(0, y + 4 * mm, w, y + 4 * mm, line);
            c.drawLine(0, y + 8 * mm, w, y + 8 * mm, line);
            y += 13 * mm;
        }
        line.setColor(0xFFE58C8C);
        c.drawLine(18 * mm, 0, 18 * mm, h, line);
    }

    private static void music(Canvas c, float w, float h, int lc) {
        float mm = Page.MM;
        line.setColor(lc);
        line.setStrokeWidth(sw(1.0f));
        float staff = 2.2f * mm, y = 25 * mm, x0 = 12 * mm, x1 = w - 12 * mm;
        while (y + 4 * staff < h - 15 * mm) {
            for (int i = 0; i < 5; i++) c.drawLine(x0, y + i * staff, x1, y + i * staff, line);
            c.drawLine(x0, y, x0, y + 4 * staff, line);
            c.drawLine(x1, y, x1, y + 4 * staff, line);
            y += 4 * staff + 13 * mm;
        }
        line.setStrokeWidth(sw(1.1f));
    }

    private static void calligraphy(Canvas c, float w, float h, int lc, int faint) {
        float mm = Page.MM;
        float y = 20 * mm, xh = 5 * mm;
        while (y + 4 * xh < h - 10) {
            line.setColor(faint);
            c.drawLine(0, y, w, y, line);
            c.drawLine(0, y + 3 * xh, w, y + 3 * xh, line);
            line.setColor(lc);
            c.drawLine(0, y + xh, w, y + xh, line);
            c.drawLine(0, y + 2 * xh, w, y + 2 * xh, line);
            // guide oblique a 55°
            line.setColor(faint);
            float dx = (3 * xh) / (float) Math.tan(Math.toRadians(55));
            for (float x = -dx; x < w; x += 9 * mm) c.drawLine(x, y + 3 * xh, x + dx, y, line);
            y += 4 * xh + 3 * mm;
        }
    }

    private static void todo(Canvas c, float w, float h, int lc, int strong) {
        float mm = Page.MM;
        float step = 10 * mm, top = 30 * mm;
        line.setColor(strong);
        line.setStrokeWidth(sw(1.6f));
        c.drawLine(12 * mm, top - 2 * mm, w - 12 * mm, top - 2 * mm, line);
        line.setStrokeWidth(sw(1.1f));
        for (float y = top + step; y < h - 10 * mm; y += step) {
            line.setColor(lc);
            c.drawLine(24 * mm, y, w - 12 * mm, y, line);
            line.setColor(strong);
            c.drawRoundRect(new RectF(13 * mm, y - 6.5f * mm, 19 * mm, y - 0.5f * mm), 1.2f * mm, 1.2f * mm, line);
        }
    }

    private static void planner(Canvas c, float w, float h, int lc, int strong, boolean dark) {
        float mm = Page.MM;
        String[] days = {"Lunedì", "Martedì", "Mercoledì", "Giovedì", "Venerdì", "Sabato", "Domenica", "Note"};
        float top = 25 * mm, m = 10 * mm;
        float colW = (w - 2 * m) / 2f, rowH = (h - top - m) / 4f;
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(strong);
        tp.setTextSize(4.2f * mm);
        tp.setFakeBoldText(true);
        for (int i = 0; i < 8; i++) {
            float x = m + (i % 2) * colW, y = top + (i / 2) * rowH;
            line.setColor(strong);
            c.drawRoundRect(new RectF(x + 1.5f * mm, y + 1.5f * mm, x + colW - 1.5f * mm, y + rowH - 1.5f * mm), 2 * mm, 2 * mm, line);
            c.drawText(days[i], x + 5 * mm, y + 8 * mm, tp);
            line.setColor(lc);
            for (float ly = y + 17 * mm; ly < y + rowH - 4 * mm; ly += 8 * mm)
                c.drawLine(x + 5 * mm, ly, x + colW - 5 * mm, ly, line);
        }
    }

    // ================================================================== helper comuni

    /** Moltiplicatore degli spessori, alzato durante l'esportazione perché le righe non spariscano nel PDF. */
    public static float strokeBoost = 1f;
    private static float sw(float w) { return w * strokeBoost; }

    private static void pen(int color, float width) {
        line.setStyle(Paint.Style.STROKE);
        line.setColor(color);
        line.setStrokeWidth(sw(width));
        line.setPathEffect(null);
        line.setStrokeCap(Paint.Cap.BUTT);
        line.setStrokeJoin(Paint.Join.MITER);
    }

    private static void dashed(int color, float width, float on, float off) {
        pen(color, width);
        line.setPathEffect(new DashPathEffect(new float[]{on, off}, 0));
    }

    private static void ln(Canvas c, float x0, float y0, float x1, float y1) {
        c.drawLine(x0, y0, x1, y1, line);
    }

    private static void rect(Canvas c, float l, float t, float r, float b, float rad) {
        tmp.set(l, t, r, b);
        if (rad > 0) c.drawRoundRect(tmp, rad, rad, line); else c.drawRect(tmp, line);
    }

    private static void tint(Canvas c, float l, float t, float r, float b, int color, float rad) {
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(color);
        tmp.set(l, t, r, b);
        if (rad > 0) c.drawRoundRect(tmp, rad, rad, fill); else c.drawRect(tmp, fill);
    }

    /** Testo in unità pagina (size in unità). Restituisce la larghezza. */
    private static float text(Canvas c, String s, float x, float y, float size, int align, boolean medium, int color) {
        txt.setTextSize(size);
        txt.setTypeface(medium ? MED : REG);
        txt.setTextAlign(align == CENTER ? Paint.Align.CENTER : align == RIGHT ? Paint.Align.RIGHT : Paint.Align.LEFT);
        txt.setColor(color);
        c.drawText(s, x, y, txt);
        return txt.measureText(s);
    }

    private static float label(Canvas c, String s, float x, float y) {
        return text(c, s, x, y, 3.2f * MM, LEFT, false, cText);
    }

    /** Etichetta seguita da una riga da compilare fino a x1. */
    private static void field(Canvas c, String s, float x, float y, float x1) {
        float tw = label(c, s, x, y);
        pen(cLine, 1.0f);
        ln(c, x + tw + 2 * MM, y + 0.8f * MM, x1, y + 0.8f * MM);
    }

    private static void title(Canvas c, String s, float x, float y) {
        text(c, s, x, y, 5.5f * MM, LEFT, true, cTitle);
    }

    /** Intestazione di sezione con riga forte sotto; restituisce la y della riga. */
    private static float section(Canvas c, String s, float x0, float x1, float y) {
        text(c, s, x0, y, 3.6f * MM, LEFT, true, cTitle);
        pen(cStrong, 1.3f);
        ln(c, x0, y + 2 * MM, x1, y + 2 * MM);
        return y + 2 * MM;
    }

    /** Righe ogni step da y0 (esclusa) fino a y1. */
    private static void rows(Canvas c, float x0, float x1, float y0, float y1, float step) {
        for (float y = y0 + step; y <= y1 + 0.5f; y += step) ln(c, x0, y, x1, y);
    }

    private static void checkbox(Canvas c, float x, float yBase, float size) {
        pen(cStrong, 1.1f);
        rect(c, x, yBase - size, x + size, yBase, size * 0.22f);
    }

    /** Iniziali dei giorni in cerchietti (da cerchiare a mano), allineate a destra su xRight. */
    private static void dayCircles(Canvas c, float xRight, float y) {
        String[] d = {"L", "M", "M", "G", "V", "S", "D"};
        float r = 2.9f * MM, step = 7.2f * MM;
        float x = xRight - r - 6 * step;
        for (int i = 0; i < 7; i++) {
            float cx = x + i * step;
            pen(cLine, 1.0f);
            c.drawCircle(cx, y - 1.1f * MM, r, line);
            text(c, d[i], cx, y, 2.8f * MM, CENTER, true, cText);
        }
    }

    /** Linee di griglia con passo step passanti per (ox, oy), solo nel rettangolo. skip>0 salta ogni skip-esima. */
    private static void gridLines(Canvas c, float l, float t, float r, float b, float step, float ox, float oy, int skip) {
        long k0 = (long) Math.ceil((l - ox) / step), k1 = (long) Math.floor((r - ox) / step);
        for (long k = k0; k <= k1; k++) {
            if (skip > 0 && k % skip == 0) continue;
            float x = ox + k * step;
            c.drawLine(x, t, x, b, line);
        }
        k0 = (long) Math.ceil((t - oy) / step); k1 = (long) Math.floor((b - oy) / step);
        for (long k = k0; k <= k1; k++) {
            if (skip > 0 && k % skip == 0) continue;
            float y = oy + k * step;
            c.drawLine(l, y, r, y, line);
        }
    }

    private static void hLinesIn(Canvas c, float l, float t, float r, float b, float step, float oy) {
        long k0 = (long) Math.ceil((t - oy) / step), k1 = (long) Math.floor((b - oy) / step);
        for (long k = k0; k <= k1; k++) {
            float y = oy + k * step;
            c.drawLine(l, y, r, y, line);
        }
    }

    // buffer condiviso per drawPoints / drawLines (accesso solo da metodi synchronized)
    private static float[] buf = new float[4096];
    private static int bn;

    private static void put2(float a, float b) {
        if (bn + 2 > buf.length) buf = java.util.Arrays.copyOf(buf, buf.length * 2);
        buf[bn++] = a; buf[bn++] = b;
    }

    private static void seg(float x0, float y0, float x1, float y1) { put2(x0, y0); put2(x1, y1); }

    private static void flushLines(Canvas c) {
        if (bn >= 4) c.drawLines(buf, 0, bn - bn % 4, line);
        bn = 0;
    }

    private static void flushPoints(Canvas c, int color, float diameter) {
        pts.setStyle(Paint.Style.STROKE);
        pts.setStrokeCap(Paint.Cap.ROUND);
        pts.setStrokeWidth(sw(diameter));
        pts.setColor(color);
        if (bn >= 2) c.drawPoints(buf, 0, bn, pts);
        bn = 0;
    }

    private static int dotColor() { return cDark ? 0x80FFFFFF : 0xFF9DB0C6; }

    private static void dotsIn(Canvas c, float l, float t, float r, float b, float step, float ox, float oy, float radius, int color) {
        long i0 = (long) Math.ceil((l - ox) / step), i1 = (long) Math.floor((r - ox) / step);
        long j0 = (long) Math.ceil((t - oy) / step), j1 = (long) Math.floor((b - oy) / step);
        for (long j = j0; j <= j1; j++) {
            float y = oy + j * step;
            for (long i = i0; i <= i1; i++) put2(ox + i * step, y);
            if (bn > 60000) flushPoints(c, color, radius * 2);
        }
        flushPoints(c, color, radius * 2);
    }

    private static void isoDotsIn(Canvas c, float l, float t, float r, float b, float step, float ox, float oy, float radius) {
        float rowH = step * 0.8660254f;
        long j0 = (long) Math.ceil((t - oy) / rowH), j1 = (long) Math.floor((b - oy) / rowH);
        for (long j = j0; j <= j1; j++) {
            float y = oy + j * rowH;
            float off = ox + ((j & 1) != 0 ? step / 2f : 0);
            long i0 = (long) Math.ceil((l - off) / step), i1 = (long) Math.floor((r - off) / step);
            for (long i = i0; i <= i1; i++) put2(off + i * step, y);
            if (bn > 60000) flushPoints(c, dotColor(), radius * 2);
        }
        flushPoints(c, dotColor(), radius * 2);
    }

    /** Esagoni con vertice in alto, lato s; ogni spigolo è disegnato una sola volta. */
    private static void hexIn(Canvas c, float l, float t, float r, float b, float s, float ox, float oy) {
        float hw = s * 1.7320508f, rowH = 1.5f * s, cs = s * 0.8660254f, half = s / 2f;
        c.save();
        c.clipRect(l, t, r, b);
        long j0 = (long) Math.floor((t - oy) / rowH) - 1, j1 = (long) Math.ceil((b - oy) / rowH) + 1;
        for (long j = j0; j <= j1; j++) {
            float cy = oy + j * rowH;
            float off = ox + ((j & 1) != 0 ? hw / 2f : 0);
            long i0 = (long) Math.floor((l - off) / hw) - 1, i1 = (long) Math.ceil((r - off) / hw) + 1;
            for (long i = i0; i <= i1; i++) {
                float cx = off + i * hw;
                seg(cx - cs, cy + half, cx - cs, cy - half);   // lato sinistro
                seg(cx - cs, cy - half, cx, cy - s);            // in alto a sinistra
                seg(cx, cy - s, cx + cs, cy - half);            // in alto a destra
            }
            if (bn > 60000) flushLines(c);
        }
        flushLines(c);
        c.restore();
    }

    /** Griglia isometrica infinita (verticali + diagonali a ±30°) nel rettangolo. */
    private static void isoIn(Canvas c, float l, float t, float r, float b, float step) {
        float tan = 0.57735026f;
        float dx = step / 0.8660254f, sy = step / 0.8660254f;
        c.save();
        c.clipRect(l, t, r, b);
        long i0 = (long) Math.ceil(l / dx), i1 = (long) Math.floor(r / dx);
        for (long i = i0; i <= i1; i++) seg(i * dx, t, i * dx, b);
        long k0 = (long) Math.floor((t - r * tan) / sy), k1 = (long) Math.ceil((b - l * tan) / sy);
        for (long k = k0; k <= k1; k++) seg(l, k * sy + l * tan, r, k * sy + r * tan);
        k0 = (long) Math.floor((t + l * tan) / sy); k1 = (long) Math.ceil((b + r * tan) / sy);
        for (long k = k0; k <= k1; k++) seg(l, k * sy - l * tan, r, k * sy - r * tan);
        flushLines(c);
        c.restore();
    }

    // ================================================================== nuovi modelli

    private static void drawMore(Canvas c, int t, float w, float h) {
        switch (t) {
            case LINES7: pen(cLine, 1.1f); hLines(c, w, h, 22 * MM, 7 * MM, 0); break;
            case COLLEGE: college(c, w, h); break;
            case GRID2: {
                float big = 10 * MM, ox = (w % big) / 2f, oy = (h % big) / 2f;
                pen(cFaint, 0.6f); gridLines(c, 0, 0, w, h, 2 * MM, ox, oy, 5);
                pen(cLine, 0.9f); gridLines(c, 0, 0, w, h, big, ox, oy, 0);
                break;
            }
            case GRID7: pen(cLine, 0.9f); gridRaw(c, w, h, 7 * MM); break;
            case MATH: math(c, w, h); break;
            case DOTS3: {
                float s = 3 * MM;
                dotsIn(c, 0, 0, w, h, s, (w % s) / 2f, (h % s) / 2f, 1.15f, dotColor());
                break;
            }
            case ENGINEER: engineer(c, w, h); break;
            case HEX: pen(cLine, 0.9f); hexIn(c, 0, 0, w, h, 5 * MM, w / 2f, h / 2f); break;
            case POLAR: polar(c, w, h); break;
            case AXES: axes(c, w, h); break;
            case TWO_COL: twoCol(c, w, h); break;
            case MUSIC_CLEF: musicClef(c, w, h); break;
            case TAB: tab(c, w, h); break;
            case LETTER: letter(c, w, h); break;
            case DIARY: diary(c, w, h); break;
            case MEETING: meeting(c, w, h); break;
            case DAY: day(c, w, h); break;
            case WEEK_V: weekV(c, w, h); break;
            case MONTH: month(c, w, h); break;
            case HABIT: habit(c, w, h); break;
            case BUDGET: budget(c, w, h); break;
            case SHOPPING: shopping(c, w, h); break;
            case CHECKLIST: checklist(c, w, h); break;
            case STORYBOARD: storyboard(c, w, h); break;
            case COMIC: comic(c, w, h); break;
            case COMIC_STRIP: comicStrip(c, w, h); break;
            case FLASHCARD: flashcard(c, w, h); break;
            case BULLET: bullet(c, w, h); break;
            case TIMETABLE: timetable(c, w, h); break;
            case MINDMAP: mindmap(c, w, h); break;
            case SCHOOL_COLOR: schoolColor(c, w, h); break;
            case FAIR_COPY: fairCopy(c, w, h); break;
            case BOARD_GRID: {
                float big = 50 * MM, ox = (w % big) / 2f, oy = (h % big) / 2f;
                pen(cFaint, 0.8f); gridLines(c, 0, 0, w, h, 10 * MM, ox, oy, 5);
                pen(cLine, 1.0f); gridLines(c, 0, 0, w, h, big, ox, oy, 0);
                break;
            }
            case ISO_DOTS: {
                float s = 5 * MM;
                isoDotsIn(c, 0, 0, w, h, s, (w % s) / 2f, 6 * MM, 1.5f);
                break;
            }
            case STAFF_TAB: staffTab(c, w, h); break;
            case SKETCH: sketch(c, w, h); break;
        }
    }

    private static void college(Canvas c, float w, float h) {
        float head = 28 * MM, mx = 30 * MM, step = 7.1f * MM;
        field(c, "Argomento", mx + 3 * MM, 19 * MM, w - 62 * MM);
        field(c, "Data", w - 56 * MM, 19 * MM, w - 10 * MM);
        pen(cLine, 1.1f);
        for (float y = head + step; y < h - 8 * MM; y += step) ln(c, 0, y, w, y);
        pen(cStrong, 1.5f);
        ln(c, 0, head, w, head);
        pen(cRed, 1.1f);
        ln(c, mx, 0, mx, h);
    }

    private static void math(Canvas c, float w, float h) {
        float s = 5 * MM, l = 20 * MM, t = 15 * MM;
        float r = l + (float) Math.floor((w - 10 * MM - l) / s) * s;
        float b = t + (float) Math.floor((h - 12 * MM - t) / s) * s;
        pen(cLine, 0.9f);
        gridLines(c, l, t, r, b, s, l, t, 0);
        pen(cStrong, 1.4f);
        rect(c, l, t, r, b, 0);
        pen(cRed, 1.4f);
        ln(c, l, 0, l, h);
    }

    private static void engineer(Canvas c, float w, float h) {
        float m = 8 * MM, top = 22 * MM, cell = 4 * MM;
        field(c, "Progetto", m, 15 * MM, w * 0.55f);
        field(c, "Data", w * 0.58f, 15 * MM, w * 0.82f);
        field(c, "Pag.", w * 0.85f, 15 * MM, w - m);
        int nx = (int) Math.floor((w - 2 * m) / cell), ny = (int) Math.floor((h - top - 8 * MM) / cell);
        float l = (w - nx * cell) / 2f, r = l + nx * cell, b = top + ny * cell;
        int fine = cDark ? 0x2EFFFFFF : 0x7090C4A0, heavy = cDark ? 0x70FFFFFF : 0xFF86B896;
        pen(fine, 0.6f); gridLines(c, l, top, r, b, cell, l, top, 5);
        pen(heavy, 1.0f); gridLines(c, l, top, r, b, cell * 5, l, top, 0);
        pen(heavy, 1.5f); rect(c, l, top, r, b, 0);
    }

    private static void polar(Canvas c, float w, float h) {
        float cx = w / 2f, cy = h / 2f, R = Math.min(w, h) / 2f - 12 * MM;
        for (int i = 1; i * 5 * MM <= R + 0.5f; i++) {
            pen(i % 5 == 0 ? cLine : cFaint, i % 5 == 0 ? 1.1f : 0.8f);
            c.drawCircle(cx, cy, i * 5 * MM, line);
        }
        for (int a = 0; a < 360; a += 15) {
            double rad = Math.toRadians(a);
            float co = (float) Math.cos(rad), si = (float) Math.sin(rad);
            pen(a % 45 == 0 ? cLine : cFaint, a % 45 == 0 ? 1.0f : 0.8f);
            ln(c, cx + co * 5 * MM, cy - si * 5 * MM, cx + co * R, cy - si * R);
            if (a % 30 == 0) {
                float lr = R + 4.5f * MM;
                text(c, a + "°", cx + co * lr, cy - si * lr + 1.1f * MM, 2.8f * MM, CENTER, false, cText);
            }
        }
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(cStrong);
        c.drawCircle(cx, cy, 1.2f * MM, fill);
    }

    private static void axes(Canvas c, float w, float h) {
        float s = 5 * MM, e = 7 * MM;
        // origine al centro, su una linea della griglia
        float cx = Math.round(w / 2f / s) * s, cy = Math.round(h / 2f / s) * s;
        pen(cFaint, 0.8f); gridLines(c, 0, 0, w, h, s, cx, cy, 2);
        pen(cLine, 0.9f); gridLines(c, 0, 0, w, h, 2 * s, cx, cy, 0);
        pen(cStrong, 1.8f);
        ln(c, e, cy, w - e, cy);
        ln(c, cx, h - e, cx, e);
        float a = 2.6f * MM;
        ln(c, w - e, cy, w - e - a, cy - a * 0.6f); ln(c, w - e, cy, w - e - a, cy + a * 0.6f);
        ln(c, cx, e, cx - a * 0.6f, e + a); ln(c, cx, e, cx + a * 0.6f, e + a);
        float ts = 2.5f * MM;
        for (int i = 1; i < 100; i++) {
            float d = i * 2 * s;
            boolean any = false;
            pen(cStrong, 1.2f);
            if (cx + d < w - e - 5 * MM) { any = true; ln(c, cx + d, cy - 1.2f * MM, cx + d, cy + 1.2f * MM);
                text(c, Integer.toString(i), cx + d, cy + 5 * MM, ts, CENTER, false, cText); }
            if (cx - d > e + 3 * MM) { any = true; ln(c, cx - d, cy - 1.2f * MM, cx - d, cy + 1.2f * MM);
                text(c, "−" + i, cx - d, cy + 5 * MM, ts, CENTER, false, cText); }
            if (cy - d > e + 5 * MM) { any = true; ln(c, cx - 1.2f * MM, cy - d, cx + 1.2f * MM, cy - d);
                text(c, Integer.toString(i), cx - 2 * MM, cy - d + 0.9f * MM, ts, RIGHT, false, cText); }
            if (cy + d < h - e - 3 * MM) { any = true; ln(c, cx - 1.2f * MM, cy + d, cx + 1.2f * MM, cy + d);
                text(c, "−" + i, cx - 2 * MM, cy + d + 0.9f * MM, ts, RIGHT, false, cText); }
            if (!any) break;
        }
        text(c, "x", w - e - 1 * MM, cy - 3 * MM, 3.6f * MM, RIGHT, true, cTitle);
        text(c, "y", cx + 3 * MM, e + 3 * MM, 3.6f * MM, LEFT, true, cTitle);
        text(c, "O", cx - 2 * MM, cy + 5 * MM, ts, RIGHT, false, cText);
    }

    private static void twoCol(Canvas c, float w, float h) {
        float m = 10 * MM, top = 24 * MM, g = 8 * MM, colW = (w - 2 * m - g) / 2f, step = 8 * MM;
        field(c, "Titolo", m, 16 * MM, w * 0.62f);
        field(c, "Data", w * 0.66f, 16 * MM, w - m);
        pen(cStrong, 1.4f);
        ln(c, m, top, w - m, top);
        pen(cLine, 1.1f);
        rows(c, m, m + colW, top, h - 10 * MM, step);
        rows(c, w - m - colW, w - m, top, h - 10 * MM, step);
        pen(cStrong, 1.0f);
        ln(c, w / 2f, top + 4 * MM, w / 2f, h - 12 * MM);
    }

    /** Chiave di violino stilizzata; sp = distanza tra le righe, (x, y) = riga più alta del pentagramma. */
    private static void clef(Canvas c, float x, float y, float sp) {
        Path p = new Path();
        p.moveTo(x + 0.1f * sp, y + 3.05f * sp);
        p.cubicTo(x - 0.45f * sp, y + 2.95f * sp, x - 0.35f * sp, y + 2.15f * sp, x + 0.25f * sp, y + 2.1f * sp);
        p.cubicTo(x + 1.05f * sp, y + 2.05f * sp, x + 1.25f * sp, y + 3.55f * sp, x + 0.3f * sp, y + 3.75f * sp);
        p.cubicTo(x - 0.75f * sp, y + 3.95f * sp, x - 1.15f * sp, y + 2.6f * sp, x - 0.45f * sp, y + 1.75f * sp);
        p.cubicTo(x + 0.15f * sp, y + 1.05f * sp, x + 0.85f * sp, y + 0.35f * sp, x + 0.7f * sp, y - 0.75f * sp);
        p.cubicTo(x + 0.6f * sp, y - 1.55f * sp, x + 0.05f * sp, y - 1.5f * sp, x, y - 0.6f * sp);
        p.lineTo(x + 0.55f * sp, y + 4.7f * sp);
        p.cubicTo(x + 0.6f * sp, y + 5.35f * sp, x - 0.15f * sp, y + 5.55f * sp, x - 0.35f * sp, y + 5.0f * sp);
        pen(cStrong, 0.17f * sp);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(p, line);
        pen(cStrong, 1.0f);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(cStrong);
        c.drawCircle(x - 0.22f * sp, y + 4.95f * sp, 0.3f * sp, fill);
    }

    private static void staff(Canvas c, float x0, float x1, float y, float sp, int lines) {
        for (int i = 0; i < lines; i++) ln(c, x0, y + i * sp, x1, y + i * sp);
        ln(c, x0, y, x0, y + (lines - 1) * sp);
        ln(c, x1, y, x1, y + (lines - 1) * sp);
    }

    private static void musicClef(Canvas c, float w, float h) {
        float sp = 2.2f * MM, y = 28 * MM, x0 = 12 * MM, x1 = w - 12 * MM, gap = 15 * MM;
        float start = x0 + 14 * MM, mw = (x1 - start) / 4f;
        while (y + 5.6f * sp < h - 12 * MM) {
            pen(cStrong, 1.0f);
            staff(c, x0, x1, y, sp, 5);
            for (int i = 1; i < 4; i++) ln(c, start + i * mw, y, start + i * mw, y + 4 * sp);
            clef(c, x0 + 5.5f * MM, y, sp);
            y += 4 * sp + gap;
        }
    }

    private static void tabLabel(Canvas c, float x, float y, float sp) {
        float ts = Math.min(sp * 1.45f, 3.6f * MM);
        String[] l = {"T", "A", "B"};
        for (int i = 0; i < 3; i++)
            text(c, l[i], x, y + (0.5f + 1.65f * i) * sp + ts * 0.38f, ts, CENTER, true, cText);
    }

    private static void tab(Canvas c, float w, float h) {
        float sp = 2.8f * MM, y = 26 * MM, x0 = 12 * MM, x1 = w - 12 * MM, gap = 13 * MM;
        float start = x0 + 9 * MM, mw = (x1 - start) / 4f;
        while (y + 5 * sp < h - 12 * MM) {
            pen(cStrong, 1.0f);
            staff(c, x0, x1, y, sp, 6);
            pen(cLine, 1.0f);
            for (int i = 1; i < 4; i++) ln(c, start + i * mw, y, start + i * mw, y + 5 * sp);
            tabLabel(c, x0 + 4.5f * MM, y, sp);
            y += 5 * sp + gap;
        }
    }

    private static void staffTab(Canvas c, float w, float h) {
        float sp = 2.2f * MM, tsp = 2.6f * MM, x0 = 12 * MM, x1 = w - 12 * MM, y = 28 * MM;
        float sysH = 4 * sp + 5 * MM + 5 * tsp;
        while (y + sysH < h - 10 * MM) {
            float ty = y + 4 * sp + 5 * MM;
            pen(cStrong, 1.0f);
            staff(c, x0, x1, y, sp, 5);
            staff(c, x0, x1, ty, tsp, 6);
            pen(cStrong, 1.6f);
            ln(c, x0, y, x0, ty + 5 * tsp);
            clef(c, x0 + 5.5f * MM, y, sp);
            tabLabel(c, x0 + 5 * MM, ty, tsp);
            float start = x0 + 14 * MM, mw = (x1 - start) / 3f;
            pen(cLine, 1.0f);
            for (int i = 1; i < 3; i++) ln(c, start + i * mw, y, start + i * mw, ty + 5 * tsp);
            y += sysH + 14 * MM;
        }
    }

    private static void letter(Canvas c, float w, float h) {
        float m = 25 * MM;
        pen(cLine, 0.8f);
        ln(c, m, 14 * MM, w - m, 14 * MM);
        ln(c, m, 15.2f * MM, w - m, 15.2f * MM);
        text(c, "Luogo e data", w - m, 26 * MM, 2.8f * MM, RIGHT, false, cText);
        pen(cLine, 1.0f);
        ln(c, w - m - 62 * MM, 33 * MM, w - m, 33 * MM);
        pen(cDark ? 0x40FFFFFF : 0xB3B9C9DB, 1.0f);
        float bottom = h - 34 * MM;
        for (float y = 50 * MM; y <= bottom; y += 9 * MM) ln(c, m, y, w - m, y);
        pen(cLine, 1.0f);
        ln(c, w - m - 62 * MM, h - 16 * MM, w - m, h - 16 * MM);
        text(c, "Firma", w - m, h - 11 * MM, 2.8f * MM, RIGHT, false, cText);
    }

    private static void diary(Canvas c, float w, float h) {
        float m = 10 * MM, top = 38 * MM;
        pen(cStrong, 1.2f);
        rect(c, m, 8 * MM, w - m, top - 3 * MM, 3 * MM);
        field(c, "Data", m + 5 * MM, 18 * MM, m + 70 * MM);
        dayCircles(c, w - m - 5 * MM, 18 * MM);
        float tw = label(c, "Umore", m + 5 * MM, 29 * MM);
        pen(cLine, 1.0f);
        for (int i = 0; i < 5; i++) c.drawCircle(m + 5 * MM + tw + 5 * MM + i * 7 * MM, 28 * MM, 2.4f * MM, line);
        field(c, "Meteo", w * 0.5f, 29 * MM, w - m - 5 * MM);
        pen(cLine, 1.1f);
        rows(c, m, w - m, top, h - 10 * MM, 8 * MM);
    }

    private static void meeting(Canvas c, float w, float h) {
        float m = 12 * MM, r = w - m, step = 8 * MM;
        boolean compact = h < w * 1.2f;
        title(c, "Verbale riunione", m, 20 * MM);
        field(c, "Data", m, 31 * MM, m + 55 * MM);
        field(c, "Ora", m + 62 * MM, 31 * MM, m + 98 * MM);
        field(c, "Luogo", m + 105 * MM, 31 * MM, r);
        float y = section(c, "Partecipanti", m, r, 43 * MM);
        pen(cLine, 1.0f);
        int part = compact ? 1 : 2;
        rows(c, m, r, y, y + part * step, step);
        y = section(c, "Ordine del giorno", m, r, y + part * step + 9 * MM);
        int odg = compact ? 2 : 4;
        for (int i = 1; i <= odg; i++) {
            float ly = y + i * step;
            text(c, i + ".", m + 1 * MM, ly - 1.5f * MM, 3 * MM, LEFT, false, cText);
            pen(cLine, 1.0f);
            ln(c, m + 7 * MM, ly, r, ly);
        }
        int act = compact ? 3 : 6;
        float ty = h - 12 * MM - (act + 1) * step;
        float ny = section(c, "Note", m, r, y + odg * step + 9 * MM);
        pen(cLine, 1.0f);
        rows(c, m, r, ny, ty - 14 * MM, step);
        section(c, "Azioni", m, r, ty - 4 * MM);
        float cChk = r - 10 * MM, cDue = cChk - 25 * MM, cWho = cDue - 35 * MM, tb = ty + (act + 1) * step;
        tint(c, m, ty, r, ty + step, cTint, 0);
        float hy = ty + step - 2.5f * MM;
        text(c, "Azione", m + 2 * MM, hy, 3 * MM, LEFT, true, cText);
        text(c, "Chi", cWho + 2 * MM, hy, 3 * MM, LEFT, true, cText);
        text(c, "Entro", cDue + 2 * MM, hy, 3 * MM, LEFT, true, cText);
        text(c, "✓", (cChk + r) / 2f, hy, 3 * MM, CENTER, true, cText);
        pen(cLine, 1.0f);
        for (int i = 1; i <= act; i++) ln(c, m, ty + i * step, r, ty + i * step);
        ln(c, cWho, ty, cWho, tb);
        ln(c, cDue, ty, cDue, tb);
        ln(c, cChk, ty, cChk, tb);
        pen(cStrong, 1.2f);
        rect(c, m, ty, r, tb, 0);
        for (int i = 1; i <= act; i++) checkbox(c, (cChk + r) / 2f - 2 * MM, ty + (i + 1) * step - 2 * MM, 4 * MM);
    }

    private static void day(Canvas c, float w, float h) {
        float m = 10 * MM, top = 28 * MM, bottom = h - 10 * MM;
        field(c, "Data", m, 18 * MM, m + 70 * MM);
        dayCircles(c, w - m, 18 * MM);
        float split = m + (w - 2 * m) * 0.6f, tcol = m + 13 * MM;
        int n = 16;
        float rowH = (bottom - top) / n;
        for (int i = 0; i <= n; i++) {
            float y = top + i * rowH;
            boolean edge = i == 0 || i == n;
            pen(edge ? cStrong : cLine, edge ? 1.3f : 1.0f);
            ln(c, m, y, split, y);
            if (i < n) {
                text(c, (7 + i) + ":00", m + 1 * MM, y + Math.min(4 * MM, rowH * 0.6f),
                        Math.min(3 * MM, rowH * 0.45f), LEFT, false, cText);
                dashed(cFaint, 0.9f, 1.5f * MM, 1.5f * MM);
                ln(c, tcol, y + rowH / 2f, split, y + rowH / 2f);
            }
        }
        pen(cLine, 1.0f);
        ln(c, tcol, top, tcol, bottom);
        float x0 = split + 7 * MM, x1 = w - m, step = 8 * MM;
        float y = section(c, "Priorità", x0, x1, top + 4 * MM);
        for (int i = 1; i <= 3; i++) {
            float ly = y + i * step;
            checkbox(c, x0, ly - 1.5f * MM, 4 * MM);
            pen(cLine, 1.0f);
            ln(c, x0 + 6 * MM, ly, x1, ly);
        }
        float notesH = Math.max(3 * step, (bottom - top) * 0.3f);
        float todoEnd = bottom - notesH - 10 * MM;
        y = section(c, "Da fare", x0, x1, y + 3 * step + 10 * MM);
        for (float ly = y + step; ly <= todoEnd; ly += step) {
            checkbox(c, x0, ly - 1.5f * MM, 4 * MM);
            pen(cLine, 1.0f);
            ln(c, x0 + 6 * MM, ly, x1, ly);
        }
        y = section(c, "Note", x0, x1, Math.max(todoEnd + 10 * MM, y + step + 10 * MM));
        pen(cLine, 1.0f);
        rows(c, x0, x1, y, bottom, step);
    }

    private static void weekV(Canvas c, float w, float h) {
        String[] d = {"Lun", "Mar", "Mer", "Gio", "Ven", "Sab", "Dom"};
        float m = 8 * MM, top = 26 * MM, headH = 9 * MM;
        boolean notes = h > w * 1.2f;
        float bottom = notes ? h - 48 * MM : h - 10 * MM;
        field(c, "Settimana", m, 17 * MM, w * 0.55f);
        field(c, "Mese", w * 0.6f, 17 * MM, w - m);
        float colW = (w - 2 * m) / 7f;
        tint(c, m, top, w - m, top + headH, cTint, 0);
        for (int i = 0; i < 7; i++) {
            float x = m + i * colW;
            if (i >= 5) tint(c, x, top + headH, x + colW, bottom, cDark ? 0x0AFFFFFF : 0x0F8FA8C4, 0);
            text(c, d[i], x + colW / 2f, top + headH - 2.8f * MM, 3.2f * MM, CENTER, true, cTitle);
            pen(cLine, 0.9f);
            for (float y = top + headH + 7 * MM; y < bottom - 2 * MM; y += 7 * MM)
                ln(c, x + 1.8f * MM, y, x + colW - 1.8f * MM, y);
            if (i > 0) { pen(cLine, 1.1f); ln(c, x, top, x, bottom); }
        }
        pen(cStrong, 1.3f);
        ln(c, m, top + headH, w - m, top + headH);
        rect(c, m, top, w - m, bottom, 0);
        if (notes) {
            float y = section(c, "Note", m, w - m, bottom + 10 * MM);
            pen(cLine, 1.0f);
            rows(c, m, w - m, y, h - 10 * MM, 8 * MM);
        }
    }

    private static void month(Canvas c, float w, float h) {
        String[] d = {"L", "M", "M", "G", "V", "S", "D"};
        float m = 10 * MM, top = 26 * MM, headH = 8 * MM;
        boolean notes = h > w * 1.2f;
        float bottom = notes ? h - 50 * MM : h - 10 * MM;
        field(c, "Mese", m, 18 * MM, w * 0.6f);
        field(c, "Anno", w * 0.65f, 18 * MM, w - m);
        float cw = (w - 2 * m) / 7f, ch = (bottom - top - headH) / 6f;
        tint(c, m, top, w - m, top + headH, cTint, 0);
        tint(c, m + 5 * cw, top + headH, w - m, bottom, cDark ? 0x0AFFFFFF : 0x0F8FA8C4, 0);
        for (int i = 0; i < 7; i++)
            text(c, d[i], m + (i + 0.5f) * cw, top + headH - 2.4f * MM, 3.4f * MM, CENTER, true, cTitle);
        pen(cLine, 1.0f);
        for (int i = 1; i < 7; i++) ln(c, m + i * cw, top, m + i * cw, bottom);
        for (int j = 1; j < 6; j++) ln(c, m, top + headH + j * ch, w - m, top + headH + j * ch);
        // angolino per il numero del giorno
        pen(cFaint, 0.9f);
        for (int j = 0; j < 6; j++)
            for (int i = 0; i < 7; i++) {
                float x = m + i * cw, y = top + headH + j * ch;
                rect(c, x + 1.5f * MM, y + 1.5f * MM, x + 8 * MM, y + 7 * MM, 1.2f * MM);
            }
        pen(cStrong, 1.3f);
        ln(c, m, top + headH, w - m, top + headH);
        rect(c, m, top, w - m, bottom, 0);
        if (notes) {
            float y = section(c, "Note", m, w - m, bottom + 10 * MM);
            pen(cLine, 1.0f);
            rows(c, m, w - m, y, h - 10 * MM, 8 * MM);
        }
    }

    private static void habit(Canvas c, float w, float h) {
        float m = 8 * MM, top = 24 * MM, nameW = 42 * MM, headH = 7 * MM, rowH = 8 * MM;
        field(c, "Mese", m, 16 * MM, w * 0.5f);
        field(c, "Obiettivo", w * 0.54f, 16 * MM, w - m);
        float x0 = m + nameW, colW = (w - m - x0) / 31f;
        int n = (int) Math.floor((h - 10 * MM - top - headH) / rowH);
        float bottom = top + headH + n * rowH;
        tint(c, m, top, w - m, top + headH, cTint, 0);
        text(c, "Abitudine", m + 2 * MM, top + headH - 2.2f * MM, 3 * MM, LEFT, true, cTitle);
        float ns = Math.min(colW * 0.55f, 2.4f * MM);
        for (int i = 0; i < 31; i++)
            text(c, Integer.toString(i + 1), x0 + (i + 0.5f) * colW, top + headH - 2.3f * MM, ns, CENTER, false, cText);
        pen(cFaint, 0.9f);
        for (int i = 1; i < 31; i++) ln(c, x0 + i * colW, top, x0 + i * colW, bottom);
        pen(cLine, 1.0f);
        for (int i = 7; i < 31; i += 7) ln(c, x0 + i * colW, top, x0 + i * colW, bottom);
        for (int j = 1; j < n; j++) ln(c, m, top + headH + j * rowH, w - m, top + headH + j * rowH);
        pen(cStrong, 1.3f);
        ln(c, m, top + headH, w - m, top + headH);
        ln(c, x0, top, x0, bottom);
        rect(c, m, top, w - m, bottom, 0);
    }

    private static void budget(Canvas c, float w, float h) {
        float m = 10 * MM, top = 32 * MM, headH = 9 * MM, rowH = 8 * MM;
        title(c, "Entrate e uscite", m, 18 * MM);
        field(c, "Mese", m, 27 * MM, w * 0.5f);
        field(c, "Saldo iniziale", w * 0.54f, 27 * MM, w - m);
        float r = w - m, cOut = r - 28 * MM, cIn = cOut - 28 * MM, cDesc = m + 22 * MM;
        int n = (int) Math.floor((h - 12 * MM - top - headH) / rowH) - 1;
        float bodyEnd = top + headH + n * rowH, bottom = bodyEnd + rowH;
        tint(c, m, top, r, top + headH, cTint, 0);
        float ty = top + headH - 2.8f * MM, ts = 3.2f * MM;
        text(c, "Data", m + 2 * MM, ty, ts, LEFT, true, cTitle);
        text(c, "Descrizione", cDesc + 2 * MM, ty, ts, LEFT, true, cTitle);
        text(c, "Entrate", cIn + 2 * MM, ty, ts, LEFT, true, cTitle);
        text(c, "Uscite", cOut + 2 * MM, ty, ts, LEFT, true, cTitle);
        pen(cLine, 1.0f);
        for (int j = 1; j < n; j++) ln(c, m, top + headH + j * rowH, r, top + headH + j * rowH);
        ln(c, cDesc, top, cDesc, bodyEnd);
        ln(c, cIn, top, cIn, bottom);
        ln(c, cOut, top, cOut, bottom);
        tint(c, cIn, bodyEnd, r, bottom, cTint, 0);
        text(c, "Totale", cIn - 3 * MM, bottom - 2.6f * MM, ts, RIGHT, true, cTitle);
        pen(cStrong, 1.3f);
        ln(c, m, top + headH, r, top + headH);
        ln(c, m, bodyEnd, r, bodyEnd);
        rect(c, m, top, r, bottom, 0);
    }

    private static void shopping(Canvas c, float w, float h) {
        float m = 12 * MM, g = 10 * MM, colW = (w - 2 * m - g) / 2f, step = 9 * MM, top = 30 * MM;
        title(c, "Lista della spesa", m, 20 * MM);
        pen(cStrong, 1.4f);
        ln(c, m, top - 3 * MM, w - m, top - 3 * MM);
        for (int k = 0; k < 2; k++) {
            float x = m + k * (colW + g);
            for (float y = top + step; y < h - 10 * MM; y += step) {
                checkbox(c, x, y - 1.2f * MM, 4.2f * MM);
                pen(cLine, 1.0f);
                ln(c, x + 7 * MM, y, x + colW, y);
            }
        }
    }

    private static void checklist(Canvas c, float w, float h) {
        float m = 12 * MM, step = 10 * MM, top = 28 * MM;
        field(c, "Titolo", m, 18 * MM, w * 0.65f);
        field(c, "Data", w * 0.69f, 18 * MM, w - m);
        pen(cStrong, 1.4f);
        ln(c, m, top, w - m, top);
        int i = 1;
        for (float y = top + step; y < h - 10 * MM; y += step, i++) {
            text(c, Integer.toString(i), m + 5 * MM, y - 2 * MM, 2.8f * MM, RIGHT, false, cText);
            pen(cStrong, 1.1f);
            c.drawCircle(m + 10.5f * MM, y - 3.4f * MM, 2.4f * MM, line);
            pen(cLine, 1.0f);
            ln(c, m + 16 * MM, y, w - m, y);
        }
    }

    private static void storyboard(Canvas c, float w, float h) {
        float m = 10 * MM, g = 7 * MM, top = 26 * MM;
        field(c, "Progetto", m, 17 * MM, w * 0.66f);
        field(c, "Pag.", w * 0.7f, 17 * MM, w - m);
        boolean land = w > h;
        int cols = land ? 3 : 2, rws = land ? 2 : 3;
        float cellW = (w - 2 * m - (cols - 1) * g) / cols, cellH = (h - top - 8 * MM - (rws - 1) * g) / rws;
        float lineStep = 6.5f * MM, below = 2 * lineStep + 2 * MM;
        float fh = Math.min(cellW * 9f / 16f, cellH - 5 * MM - below), fw = fh * 16f / 9f;
        int k = 1;
        for (int j = 0; j < rws; j++)
            for (int i = 0; i < cols; i++, k++) {
                float x = m + i * (cellW + g) + (cellW - fw) / 2f, y = top + j * (cellH + g);
                text(c, "Scena " + k, x, y + 3.4f * MM, 2.8f * MM, LEFT, true, cText);
                pen(cStrong, 1.4f);
                rect(c, x, y + 5 * MM, x + fw, y + 5 * MM + fh, 1.5f * MM);
                pen(cLine, 1.0f);
                float ly = y + 5 * MM + fh;
                for (int l = 1; l <= 2; l++) ln(c, x, ly + l * lineStep, x + fw, ly + l * lineStep);
            }
    }

    /** Vignetta a quadrilatero (per i tagli obliqui). */
    private static void panel(Canvas c, float x0t, float x1t, float x0b, float x1b, float t, float b) {
        Path p = new Path();
        p.moveTo(x0t, t); p.lineTo(x1t, t); p.lineTo(x1b, b); p.lineTo(x0b, b); p.close();
        c.drawPath(p, line);
    }

    private static void comic(Canvas c, float w, float h) {
        float m = 10 * MM, g = 4 * MM, ww = w - 2 * m;
        boolean land = w > h;
        float[] rh = land ? new float[]{1f, 1.1f} : new float[]{1f, 1.25f, 0.9f, 1.05f};
        float sum = 0;
        for (float v : rh) sum += v;
        float avail = h - 2 * m - (rh.length - 1) * g, y = m;
        pen(cStrong, 2.2f);
        for (int r = 0; r < rh.length; r++) {
            float b = y + avail * rh[r] / sum;
            int kind = land ? (r == 0 ? 3 : 4) : r;
            switch (kind) {
                case 0: { // due vignette separate da un taglio obliquo
                    float sx = m + ww * 0.58f, d = 6 * MM;
                    panel(c, m, sx + d - g / 2f, m, sx - d - g / 2f, y, b);
                    panel(c, sx + d + g / 2f, m + ww, sx - d + g / 2f, m + ww, y, b);
                    break;
                }
                case 1: rect(c, m, y, m + ww, b, 0); break; // vignetta panoramica
                case 2: { // tre vignette
                    float pw = (ww - 2 * g) / 3f;
                    for (int i = 0; i < 3; i++) rect(c, m + i * (pw + g), y, m + i * (pw + g) + pw, b, 0);
                    break;
                }
                case 3: { // stretta + larga
                    float sx = m + ww * 0.38f;
                    rect(c, m, y, sx - g / 2f, b, 0);
                    rect(c, sx + g / 2f, y, m + ww, b, 0);
                    break;
                }
                case 4: { // larga + due sovrapposte
                    float sx = m + ww * 0.6f, mid = (y + b) / 2f;
                    rect(c, m, y, sx - g / 2f, b, 0);
                    rect(c, sx + g / 2f, y, m + ww, mid - g / 2f, 0);
                    rect(c, sx + g / 2f, mid + g / 2f, m + ww, b, 0);
                    break;
                }
            }
            y = b + g;
        }
    }

    private static void comicStrip(Canvas c, float w, float h) {
        float m = 10 * MM, g = 4 * MM, top = 24 * MM;
        field(c, "Titolo", m, 16 * MM, w * 0.66f);
        field(c, "Autore", w * 0.7f, 16 * MM, w - m);
        int strips = w > h ? 3 : 4;
        float sg = 9 * MM, sh = (h - top - m - (strips - 1) * sg) / strips, pw = (w - 2 * m - 2 * g) / 3f;
        pen(cStrong, 2.0f);
        for (int s = 0; s < strips; s++) {
            float y = top + s * (sh + sg);
            for (int i = 0; i < 3; i++) rect(c, m + i * (pw + g), y, m + i * (pw + g) + pw, y + sh, 0);
        }
    }

    private static void flashcard(Canvas c, float w, float h) {
        float m = 12 * MM, gap = 14 * MM, cardH = (h - 2 * m - gap) / 2f;
        for (int i = 0; i < 2; i++) {
            float y = m + i * (cardH + gap);
            pen(cStrong, 1.4f);
            rect(c, m, y, w - m, y + cardH, 4 * MM);
            dashed(cLine, 1.1f, 2.5f * MM, 1.8f * MM);
            ln(c, w / 2f, y + 4 * MM, w / 2f, y + cardH - 4 * MM);
            text(c, "Domanda", m + 6 * MM, y + 9 * MM, 3.2f * MM, LEFT, true, cText);
            text(c, "Risposta", w / 2f + 6 * MM, y + 9 * MM, 3.2f * MM, LEFT, true, cText);
            text(c, "piega", w / 2f, y + cardH - 1.4f * MM, 2.4f * MM, CENTER, false, cText);
        }
        dashed(cFaint, 1.0f, 2 * MM, 2 * MM);
        float cy = m + cardH + gap / 2f;
        ln(c, 4 * MM, cy, w - 4 * MM, cy);
        line.setPathEffect(null);
    }

    private static void bullet(Canvas c, float w, float h) {
        float s = 5 * MM, ox = (w % s) / 2f, oy = (h % s) / 2f;
        dotsIn(c, 0, 0, w, h, s, ox, oy, 1.4f, dotColor());
        // legenda in alto a destra, allineata ai puntini
        float bw = 10 * s, bh = 7 * s;
        float r = ox + (float) Math.floor((w - ox - 2 * s) / s) * s, l = r - bw, t = oy + 2 * s, b = t + bh;
        tint(c, l, t, r, b, cPaper, 2 * MM);
        pen(cLine, 1.1f);
        rect(c, l, t, r, b, 2 * MM);
        text(c, "Legenda", l + 3 * MM, t + 5.5f * MM, 3 * MM, LEFT, true, cTitle);
        String[] names = {"Compito", "Evento", "Nota", "Fatto", "Rimandato"};
        float ts = 2.6f * MM, sx = l + 4.5f * MM;
        for (int i = 0; i < 5; i++) {
            float y = t + 10.5f * MM + i * 4.6f * MM, cy = y - 0.9f * MM;
            pen(cTitle, 1.3f);
            line.setStrokeCap(Paint.Cap.ROUND);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(cTitle);
            switch (i) {
                case 0: c.drawCircle(sx, cy, 0.8f * MM, fill); break;
                case 1: c.drawCircle(sx, cy, 1.2f * MM, line); break;
                case 2: ln(c, sx - 1.3f * MM, cy, sx + 1.3f * MM, cy); break;
                case 3: ln(c, sx - 1.1f * MM, cy - 1.1f * MM, sx + 1.1f * MM, cy + 1.1f * MM);
                        ln(c, sx - 1.1f * MM, cy + 1.1f * MM, sx + 1.1f * MM, cy - 1.1f * MM); break;
                case 4: ln(c, sx - 0.9f * MM, cy - 1.2f * MM, sx + 0.9f * MM, cy);
                        ln(c, sx + 0.9f * MM, cy, sx - 0.9f * MM, cy + 1.2f * MM); break;
            }
            text(c, names[i], sx + 4 * MM, y, ts, LEFT, false, cText);
        }
    }

    private static void timetable(Canvas c, float w, float h) {
        String[] d = {"Lun", "Mar", "Mer", "Gio", "Ven", "Sab"};
        float m = 10 * MM, top = 30 * MM, headH = 10 * MM, hourW = 16 * MM;
        title(c, "Orario scolastico", m, 20 * MM);
        field(c, "Classe", w * 0.62f, 20 * MM, w - m);
        float avail = h - top - headH - 12 * MM;
        boolean notes = avail > 6 * 18 * MM + 40 * MM;
        float rowH = notes ? Math.min(26 * MM, (avail - 40 * MM) / 6f) : avail / 6f;
        float bottom = top + headH + 6 * rowH, colW = (w - 2 * m - hourW) / 6f;
        tint(c, m, top, w - m, top + headH, cTint, 0);
        tint(c, m, top + headH, m + hourW, bottom, cTint, 0);
        for (int i = 0; i < 6; i++)
            text(c, d[i], m + hourW + (i + 0.5f) * colW, top + headH - 3.2f * MM, 3.4f * MM, CENTER, true, cTitle);
        for (int j = 0; j < 6; j++)
            text(c, (j + 1) + "ª", m + hourW / 2f, top + headH + j * rowH + rowH / 2f + 1.3f * MM, 3.6f * MM, CENTER, true, cTitle);
        pen(cLine, 1.0f);
        for (int i = 1; i < 6; i++) ln(c, m + hourW + i * colW, top, m + hourW + i * colW, bottom);
        for (int j = 1; j < 6; j++) ln(c, m, top + headH + j * rowH, w - m, top + headH + j * rowH);
        pen(cStrong, 1.4f);
        ln(c, m, top + headH, w - m, top + headH);
        ln(c, m + hourW, top, m + hourW, bottom);
        rect(c, m, top, w - m, bottom, 2 * MM);
        if (notes) {
            float y = section(c, "Compiti e note", m, w - m, bottom + 12 * MM);
            pen(cLine, 1.0f);
            rows(c, m, w - m, y, h - 10 * MM, 8 * MM);
        }
    }

    private static void mindmap(Canvas c, float w, float h) {
        float s = 10 * MM;
        dotsIn(c, 0, 0, w, h, s, (w % s) / 2f, (h % s) / 2f, 1.3f, cDark ? 0x4DFFFFFF : 0xB39DB0C6);
        float cx = w / 2f, cy = h / 2f, rx = 34 * MM, ry = 19 * MM;
        tmp.set(cx - rx, cy - ry, cx + rx, cy + ry);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(cPaper);
        c.drawOval(tmp, fill);
        dashed(cLine, 1.3f, 3 * MM, 2 * MM);
        c.drawOval(tmp, line);
        text(c, "Tema centrale", cx, cy + 1.2f * MM, 3.4f * MM, CENTER, false, cText);
        // accenni di rami
        dashed(cFaint, 1.2f, 2 * MM, 2 * MM);
        for (int a = 30; a < 360; a += 60) {
            double rad = Math.toRadians(a);
            float co = (float) Math.cos(rad), si = (float) Math.sin(rad);
            ln(c, cx + co * (rx + 3 * MM), cy - si * (ry + 3 * MM), cx + co * (rx + 22 * MM), cy - si * (ry + 22 * MM));
        }
        line.setPathEffect(null);
    }

    private static void schoolColor(Canvas c, float w, float h) {
        float y = 20 * MM, zone = 5 * MM, gap = 5 * MM;
        int sky = cDark ? 0x1F7FBFFF : 0x335AA9E6, grass = cDark ? 0x1F8BE0A0 : 0x3357B36A;
        while (y + 3 * zone < h - 10) {
            tint(c, 0, y, w, y + zone, sky, 0);
            tint(c, 0, y + 2 * zone, w, y + 3 * zone, grass, 0);
            pen(cLine, 1.0f);
            ln(c, 0, y, w, y);
            ln(c, 0, y + 3 * zone, w, y + 3 * zone);
            pen(cStrong, 1.2f);
            ln(c, 0, y + zone, w, y + zone);
            ln(c, 0, y + 2 * zone, w, y + 2 * zone);
            y += 3 * zone + gap;
        }
        pen(cRed, 1.1f);
        ln(c, 15 * MM, 0, 15 * MM, h);
    }

    private static void fairCopy(Canvas c, float w, float h) {
        float ml = 25 * MM, mr = w - 12 * MM, head = 22 * MM;
        field(c, "Nome", ml + 4 * MM, 14 * MM, w * 0.62f);
        field(c, "Data", w * 0.66f, 14 * MM, mr - 2 * MM);
        pen(cLine, 1.1f);
        for (float y = head + 8 * MM; y < h - 8 * MM; y += 8 * MM) ln(c, 0, y, w, y);
        pen(cRed, 1.1f);
        ln(c, 0, head, w, head);
        ln(c, 0, head + 1.4f * MM, w, head + 1.4f * MM);
        ln(c, ml, 0, ml, h);
        ln(c, ml + 1.4f * MM, 0, ml + 1.4f * MM, h);
        ln(c, mr, 0, mr, h);
    }

    private static void sketch(Canvas c, float w, float h) {
        float m = 12 * MM, step = 8 * MM;
        float fb = h - m - 4 * step - 16 * MM;
        pen(cStrong, 1.5f);
        rect(c, m, m, w - m, fb, 2 * MM);
        field(c, "Titolo", m, fb + 10 * MM, w * 0.66f);
        field(c, "Data", w * 0.7f, fb + 10 * MM, w - m);
        pen(cLine, 1.0f);
        rows(c, m, w - m, fb + 12 * MM, h - m, step);
    }

    // ================================================================== cornice lavagna

    /** Cornice di legno (~5 mm) per le carte lavagna; non fa nulla per le altre carte. Da chiamare dopo draw(). */
    public static synchronized void drawFrame(Canvas c, float w, float h, int paper) {
        if (!isBoard(paper)) return;
        float f = 5 * MM;
        Path p = new Path();
        p.setFillType(Path.FillType.EVEN_ODD);
        p.addRect(0, 0, w, h, Path.Direction.CW);
        p.addRect(f, f, w - f, h - f, Path.Direction.CW);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        // ombra della cornice sulla lavagna (luce dall'alto a sinistra)
        fill.setColor(0x38000000);
        c.drawRect(f, f, w - f, f + 1.6f * MM, fill);
        c.drawRect(f, f, f + 1.2f * MM, h - f, fill);
        fill.setColor(0xFF7A5131);
        c.drawPath(p, fill);
        // venature: linee sottili lungo i lati, un po' più chiare / più scure
        c.save();
        c.clipPath(p);
        float[] off = {0.9f, 1.7f, 2.4f, 3.3f, 4.1f};
        int[] col = {0x24FFE2B8, 0x1C000000, 0x18FFE2B8, 0x22000000, 0x14FFE2B8};
        for (int i = 0; i < off.length; i++) {
            pen(col[i], 0.6f + (i % 2) * 0.3f);
            float o = off[i] * MM;
            ln(c, 0, o, w, o); ln(c, 0, h - o, w, h - o);
            ln(c, o, 0, o, h); ln(c, w - o, 0, w - o, h);
        }
        c.restore();
        // giunzioni a 45° negli angoli
        pen(0x55000000, 0.9f);
        ln(c, 0, 0, f, f); ln(c, w, 0, w - f, f); ln(c, 0, h, f, h - f); ln(c, w, h, w - f, h - f);
        // bordo esterno scuro, smusso interno chiaro, filo scuro sulla lavagna
        pen(0xFF4B3019, 1.4f);
        rect(c, 0.7f, 0.7f, w - 0.7f, h - 0.7f, 0);
        pen(0xFFB98A57, 1.2f);
        rect(c, f - 0.7f, f - 0.7f, w - f + 0.7f, h - f + 0.7f, 0);
        pen(0xFF5A3A20, 0.8f);
        rect(c, f, f, w - f, h - f, 0);
        pen(cLine, 1.1f);
    }

    // ================================================================== lavagna infinita

    // ------------------------------------------------------------------ zone per il testo

    /**
     * Zona di un modello in cui scrivere (es. nel Cornell titolo, parole chiave, appunti, riassunto).
     * Se step > 0 il testo si appoggia alle righe lineTop + k·step (k ≥ 1) dentro la zona.
     */
    public static final class Zone {
        public final String name;
        public final RectF r;
        public final float lineTop, step;

        Zone(String name, float l, float t, float rr, float b, float lineTop, float step) {
            this.name = name; this.r = new RectF(l, t, rr, b); this.lineTop = lineTop; this.step = step;
        }
    }

    /** Zone di testo del modello per una pagina w×h; lista vuota se il modello non ne ha. */
    public static java.util.List<Zone> zones(int t, float w, float h) {
        java.util.ArrayList<Zone> z = new java.util.ArrayList<>();
        float mm = MM;
        switch (t) {
            case CORNELL: {
                float head = 30 * mm, foot = h - 55 * mm, cue = 60 * mm;
                z.add(new Zone("Titolo", 0, 0, w, head, head - 10 * mm, 10 * mm));
                z.add(new Zone("Parole chiave", 0, head, cue, foot, head, 8 * mm));
                z.add(new Zone("Appunti", cue, head, w, foot, head, 8 * mm));
                z.add(new Zone("Riassunto", 0, foot, w, h, foot + 8 * mm, 8 * mm));
                break;
            }
            case TWO_COL: {
                float m = 10 * mm, top = 24 * mm, g = 8 * mm, colW = (w - 2 * m - g) / 2f;
                z.add(new Zone("Titolo", m + 14 * mm, 6 * mm, w * 0.62f, 20 * mm, 16.8f * mm - 10 * mm, 10 * mm));
                z.add(new Zone("Data", w * 0.66f + 11 * mm, 6 * mm, w - m, 20 * mm, 16.8f * mm - 10 * mm, 10 * mm));
                z.add(new Zone("Colonna sinistra", m, top, m + colW, h - 10 * mm, top, 8 * mm));
                z.add(new Zone("Colonna destra", w - m - colW, top, w - m, h - 10 * mm, top, 8 * mm));
                break;
            }
            case SKETCH: {
                float m = 12 * mm, step = 8 * mm, fb = h - m - 4 * step - 16 * mm;
                z.add(new Zone("Disegno", m, m, w - m, fb, 0, 0));
                z.add(new Zone("Titolo", m + 14 * mm, fb, w * 0.66f, fb + 12 * mm, fb + 10.8f * mm - 10 * mm, 10 * mm));
                z.add(new Zone("Didascalia", m, fb + 12 * mm, w - m, h - m, fb + 12 * mm, step));
                break;
            }
            case DIARY: {
                float m = 10 * mm;
                z.add(new Zone("Data", m + 16 * mm, 10 * mm, m + 70 * mm, 21 * mm, 18.8f * mm - 10 * mm, 10 * mm));
                z.add(new Zone("Pagina di diario", m, 38 * mm, w - m, h - 10 * mm, 38 * mm, 8 * mm));
                break;
            }
            case LETTER: {
                float m = 25 * mm;
                z.add(new Zone("Luogo e data", w - m - 62 * mm, 24 * mm, w - m, 35 * mm, 33 * mm - 9 * mm, 9 * mm));
                z.add(new Zone("Testo", m, 41 * mm, w - m, h - 34 * mm, 41 * mm, 9 * mm));
                z.add(new Zone("Firma", w - m - 62 * mm, h - 28 * mm, w - m, h - 14 * mm, h - 16 * mm - 9 * mm, 9 * mm));
                break;
            }
            case FLASHCARD: {
                float m = 12 * mm, gap = 14 * mm, cardH = (h - 2 * m - gap) / 2f;
                for (int i = 0; i < 2; i++) {
                    float y = m + i * (cardH + gap);
                    String n = i == 0 ? " 1" : " 2";
                    z.add(new Zone("Domanda" + n, m + 4 * mm, y + 13 * mm, w / 2f - 4 * mm, y + cardH - 6 * mm, 0, 0));
                    z.add(new Zone("Risposta" + n, w / 2f + 4 * mm, y + 13 * mm, w - m - 4 * mm, y + cardH - 6 * mm, 0, 0));
                }
                break;
            }
        }
        return z;
    }

    /** Zona che contiene il punto (x, y), oppure null. */
    public static Zone zoneAt(int t, float w, float h, float x, float y) {
        for (Zone z : zones(t, w, h)) if (z.r.contains(x, y)) return z;
        return null;
    }

    /** Vero se il modello è un motivo ripetibile all'infinito (adatto a drawRegion). */
    public static boolean isTileable(int t) {
        switch (t) {
            case BLANK: case LINES: case NARROW: case WIDE: case LINES7:
            case GRID2: case GRID4: case GRID5: case GRID7: case GRID10: case MILLI: case ENGINEER: case BOARD_GRID:
            case DOTS: case DOTS3: case DOTS_BIG: case ISO: case ISO_DOTS: case HEX:
                return true;
        }
        return false;
    }

    /** Passo raddoppiato finché le ripetizioni visibili superano max (livello di dettaglio da lontano). */
    /** Passo minimo in unità pagina (alzato in esportazione, quando la lavagna viene rimpicciolita). */
    public static float minStep = 0;

    private static float lod(float span, float step, int max) {
        while (span / step > max || step < minStep) step *= 2;
        return step;
    }

    /**
     * Disegna solo la parte del motivo infinito che interseca region (unità pagina, motivo ancorato in 0,0).
     * Non riempie lo sfondo (il colore carta lo disegna il chiamante). Per modelli non ripetibili non disegna nulla.
     * Da molto lontano i dettagli fini vengono omessi o diradati per restare veloce.
     */
    public static synchronized void drawRegion(Canvas c, int t, int paper, RectF region) {
        if (region == null || region.isEmpty() || !isTileable(t) || t == BLANK) return;
        setColors(paper);
        float l = region.left, tp = region.top, r = region.right, b = region.bottom;
        float span = Math.max(r - l, b - tp);
        switch (t) {
            case LINES: case NARROW: case WIDE: case LINES7: {
                float s = (t == LINES ? 8 : t == NARROW ? 6 : t == WIDE ? 10 : 7) * MM;
                pen(cLine, 1.1f);
                hLinesIn(c, l, tp, r, b, lod(b - tp, s, 600), 0);
                break;
            }
            case GRID4: case GRID5: case GRID7: case GRID10: {
                float s = (t == GRID4 ? 4 : t == GRID5 ? 5 : t == GRID7 ? 7 : 10) * MM;
                pen(cLine, 0.9f);
                gridLines(c, l, tp, r, b, lod(span, s, 500), 0, 0, 0);
                break;
            }
            case GRID2: {
                if (span / (2 * MM) <= 500) { pen(cFaint, 0.6f); gridLines(c, l, tp, r, b, 2 * MM, 0, 0, 5); }
                pen(cLine, 0.9f); gridLines(c, l, tp, r, b, lod(span, 10 * MM, 500), 0, 0, 0);
                break;
            }
            case MILLI: {
                if (span / MM <= 500) {
                    pen(cDark ? 0x1EFFFFFF : 0x44E58C5A, 0.5f); gridLines(c, l, tp, r, b, MM, 0, 0, 5);
                }
                if (span / (5 * MM) <= 500) {
                    pen(cDark ? 0x40FFFFFF : 0x88E58C5A, 0.8f); gridLines(c, l, tp, r, b, 5 * MM, 0, 0, 2);
                }
                pen(cDark ? 0x70FFFFFF : 0xCCE58C5A, 1.2f); gridLines(c, l, tp, r, b, lod(span, 10 * MM, 500), 0, 0, 0);
                break;
            }
            case ENGINEER: {
                int fine = cDark ? 0x2EFFFFFF : 0x7090C4A0, heavy = cDark ? 0x70FFFFFF : 0xFF86B896;
                if (span / (4 * MM) <= 500) { pen(fine, 0.6f); gridLines(c, l, tp, r, b, 4 * MM, 0, 0, 5); }
                pen(heavy, 1.0f); gridLines(c, l, tp, r, b, lod(span, 20 * MM, 500), 0, 0, 0);
                break;
            }
            case BOARD_GRID: {
                if (span / (10 * MM) <= 500) { pen(cFaint, 0.8f); gridLines(c, l, tp, r, b, 10 * MM, 0, 0, 5); }
                pen(cLine, 1.0f); gridLines(c, l, tp, r, b, lod(span, 50 * MM, 500), 0, 0, 0);
                break;
            }
            case DOTS: case DOTS3: case DOTS_BIG: {
                float s = (t == DOTS ? 5 : t == DOTS3 ? 3 : 10) * MM;
                dotsIn(c, l, tp, r, b, lod(span, s, 400), 0, 0, t == DOTS3 ? 1.15f : 1.6f, dotColor());
                break;
            }
            case ISO_DOTS:
                isoDotsIn(c, l, tp, r, b, lod(span, 5 * MM, 400), 0, 0, 1.5f);
                break;
            case ISO:
                pen(cLine, 0.8f);
                isoIn(c, l, tp, r, b, lod(span, 6 * MM, 300));
                break;
            case HEX:
                pen(cLine, 0.9f);
                hexIn(c, l, tp, r, b, lod(span, 5 * MM, 250), 0, 0);
                break;
        }
        pen(cLine, 1.1f);
    }
}
