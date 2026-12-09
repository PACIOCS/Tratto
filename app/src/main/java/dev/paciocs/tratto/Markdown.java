package dev.paciocs.tratto;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.BulletSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;

/**
 * Markdown essenziale delle risposte di Gemini → testo formattato:
 * titoli (#), **grassetto**, *corsivo*, `codice`, elenchi puntati e numerati, citazioni, righe orizzontali.
 */
public final class Markdown {
    private Markdown() {}

    public static CharSequence render(String md, int ink, int muted, int codeBg, float density) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        if (md == null) return out;
        String[] lines = md.replace("\r", "").split("\n", -1);
        boolean inCode = false;
        int indentPx = Math.round(16 * density);
        for (int li = 0; li < lines.length; li++) {
            String line = lines[li];
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) { inCode = !inCode; continue; }
            int start = out.length();
            if (inCode) {
                out.append(line);
                out.setSpan(new TypefaceSpan("monospace"), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(codeBg), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.append('\n');
                continue;
            }
            if (trimmed.matches("^(-{3,}|\\*{3,}|_{3,})$")) {
                out.append("———");
                out.setSpan(new ForegroundColorSpan(muted), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.append('\n');
                continue;
            }
            int h = 0;
            while (h < trimmed.length() && h < 6 && trimmed.charAt(h) == '#') h++;
            if (h > 0 && h < trimmed.length() && trimmed.charAt(h) == ' ') {
                if (out.length() > 0 && !endsWithBlank(out)) out.append('\n');
                start = out.length();
                inline(out, trimmed.substring(h + 1).trim(), codeBg);
                float size = h == 1 ? 1.25f : h == 2 ? 1.125f : 1f;
                if (size != 1f) out.setSpan(new RelativeSizeSpan(size), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                // Titoli a peso 500: la gerarchia la fanno dimensione e peso medio, non il grassetto.
                out.setSpan(new TypefaceSpan(Ui.MEDIUM), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.append('\n');
                continue;
            }
            int lead = line.length() - line.replaceAll("^\\s+", "").length();
            int level = Math.min(3, lead / 2);
            if (trimmed.matches("^[-*+] .*")) {
                inline(out, trimmed.substring(2), codeBg);
                out.setSpan(new LeadingMarginSpan.Standard(indentPx * level), start, out.length(), Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
                out.setSpan(new BulletSpan(Math.round(8 * density), ink), start, out.length(), Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
                out.append('\n');
                continue;
            }
            java.util.regex.Matcher num = java.util.regex.Pattern.compile("^(\\d+)[.)] (.*)").matcher(trimmed);
            if (num.matches()) {
                out.append(num.group(1)).append(". ");
                inline(out, num.group(2), codeBg);
                out.setSpan(new LeadingMarginSpan.Standard(indentPx * level + Math.round(4 * density), indentPx * (level + 1)),
                        start, out.length(), Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
                out.append('\n');
                continue;
            }
            if (trimmed.startsWith("> ")) {
                inline(out, trimmed.substring(2), codeBg);
                out.setSpan(new ForegroundColorSpan(muted), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new LeadingMarginSpan.Standard(indentPx), start, out.length(), Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
                out.append('\n');
                continue;
            }
            inline(out, line, codeBg);
            if (li < lines.length - 1) out.append('\n');
        }
        while (out.length() > 0 && out.charAt(out.length() - 1) == '\n') out.delete(out.length() - 1, out.length());
        return out;
    }

    private static boolean endsWithBlank(SpannableStringBuilder b) {
        int n = b.length();
        return n >= 2 && b.charAt(n - 1) == '\n' && b.charAt(n - 2) == '\n';
    }

    /** Grassetto, corsivo e codice dentro una riga. */
    private static void inline(SpannableStringBuilder out, String s, int codeBg) {
        int i = 0;
        while (i < s.length()) {
            if (s.startsWith("**", i) || s.startsWith("__", i)) {
                String mark = s.substring(i, i + 2);
                int end = s.indexOf(mark, i + 2);
                if (end > i + 2) {
                    int st = out.length();
                    inline(out, s.substring(i + 2, end), codeBg);
                    out.setSpan(new StyleSpan(Typeface.BOLD), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 2;
                    continue;
                }
            }
            char ch = s.charAt(i);
            if (ch == '`') {
                int end = s.indexOf('`', i + 1);
                if (end > i + 1) {
                    int st = out.length();
                    out.append(s, i + 1, end);
                    out.setSpan(new TypefaceSpan("monospace"), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new BackgroundColorSpan(codeBg), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 1;
                    continue;
                }
            }
            if ((ch == '*' || ch == '_') && i + 1 < s.length() && s.charAt(i + 1) != ' ') {
                int end = s.indexOf(ch, i + 1);
                boolean wordish = ch == '*' || i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1));
                if (end > i + 1 && wordish && s.charAt(end - 1) != ' ') {
                    int st = out.length();
                    out.append(s, i + 1, end);
                    out.setSpan(new StyleSpan(Typeface.ITALIC), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 1;
                    continue;
                }
            }
            out.append(ch);
            i++;
        }
    }

    /** Testo semplice senza simboli markdown (per salvarlo in una nota o in un PDF). */
    public static String plain(String md) {
        return render(md, 0, 0, 0, 1f).toString();
    }
}
