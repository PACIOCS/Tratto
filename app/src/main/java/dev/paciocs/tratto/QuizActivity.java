package dev.paciocs.tratto;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Quiz di verifica: una domanda alla volta, correzione immediata (le risposte aperte le corregge Gemini), punteggio finale. */
public class QuizActivity extends Activity {
    private StudyStore study;
    private StudyStore.Chat chat;
    private StudyStore.Message msg;
    private JSONObject quiz;
    private JSONArray questions;
    private int pos;
    private float points;
    private final JSONArray results = new JSONArray();
    private boolean answered;

    private LinearLayout content;
    private TextView progress;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle b) {
        Ui.init(this);
        super.onCreate(b);
        study = new StudyStore(this);
        chat = study.loadChat(getIntent().getStringExtra("chatId"));
        int idx = getIntent().getIntExtra("index", -1);
        if (chat == null || idx < 0 || idx >= chat.messages.size()) { finish(); return; }
        msg = chat.messages.get(idx);
        try {
            quiz = new JSONObject(msg.data);
            questions = quiz.getJSONArray("questions");
        } catch (Exception e) { finish(); return; }
        setContentView(buildUi());
        Ui.styleWindow(this);
        showQuestion();
    }

    @Override protected void onDestroy() { super.onDestroy(); io.shutdownNow(); }

    private int dp(float v) { return Ui.dp(this, v); }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return WindowInsets.CONSUMED;
        });
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(4), dp(16), dp(4));
        bar.setMinimumHeight(dp(56));
        IconButton back = new IconButton(this, "back");
        back.setContentDescription("Indietro");
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = Ui.text(this, quiz.optString("title", "Quiz"), 17, Ui.INK);
        title.setTypeface(Ui.MEDIUM);
        title.setSingleLine(true);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
        tl.leftMargin = dp(8);
        bar.addView(title, tl);
        progress = Ui.text(this, "", 14, Ui.MUTED);
        bar.addView(progress);
        root.addView(bar);
        ScrollView sv = new ScrollView(this);
        content = new LinearLayout(this) {
            @Override protected void onMeasure(int w, int h) {
                int max = dp(720);
                if (MeasureSpec.getSize(w) > max) w = MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY);
                super.onMeasure(w, h);
            }
        };
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(16), dp(24), dp(32));
        android.widget.FrameLayout center = new android.widget.FrameLayout(this);
        center.addView(content, new android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        sv.addView(center);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    private void showQuestion() {
        content.removeAllViews();
        answered = false;
        JSONObject q = questions.optJSONObject(pos);
        progress.setText("Domanda " + (pos + 1) + " di " + questions.length());
        TextView qt = Ui.text(this, q.optString("question"), 21, Ui.INK);
        qt.setTypeface(Ui.MEDIUM);
        qt.setLineSpacing(0, 1.2f);
        qt.setPadding(0, dp(8), 0, dp(20));
        content.addView(qt);
        String type = q.optString("type", "multipla");
        JSONArray opts = q.optJSONArray("options");
        if (!"aperta".equals(type) && opts != null && opts.length() > 0) {
            int correct = q.optInt("correct", -1);
            TextView[] views = new TextView[opts.length()];
            for (int i = 0; i < opts.length(); i++) {
                final int k = i;
                TextView o = option(opts.optString(i));
                views[i] = o;
                o.setOnClickListener(v -> {
                    if (answered) return;
                    answered = true;
                    boolean ok = k == correct;
                    for (int j = 0; j < views.length; j++) {
                        if (j == correct) mark(views[j], Ui.ACCENT);
                        else if (j == k) mark(views[j], Ui.DANGER);
                    }
                    record(ok, ok ? 10 : 0, null);
                    feedback(ok, null, q);
                });
                content.addView(o);
            }
        } else {
            EditText e = new EditText(this);
            e.setHint("Scrivi la tua risposta");
            e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            e.setTextColor(Ui.INK);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setPadding(dp(16), dp(12), dp(16), dp(12));
            e.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(12)));
            content.addView(e, new LinearLayout.LayoutParams(-1, -2));
            TextView check = button("Correggi", true, null);
            check.setOnClickListener(v -> {
                String given = e.getText().toString().trim();
                if (given.isEmpty() || answered) return;
                answered = true;
                check.setText("Correzione…");
                check.setEnabled(false);
                io.execute(() -> {
                    try {
                        JSONObject g = Gemini.generateJson(this, StudyTools.gradeRequest(q.optString("question"), q.optString("answer"), given));
                        main.post(() -> {
                            if (isDestroyed()) return;
                            int sc = Math.max(0, Math.min(10, g.optInt("score")));
                            boolean ok = g.optBoolean("correct", sc >= 6);
                            check.setVisibility(View.GONE);
                            record(ok, sc, given);
                            feedback(ok, "Voto " + sc + "/10 · " + g.optString("feedback"), q);
                        });
                    } catch (Throwable ex) {
                        main.post(() -> {
                            if (isDestroyed()) return;
                            answered = false;
                            check.setEnabled(true);
                            check.setText("Correggi");
                            Ui.toast(this, Net.explain(ex));
                        });
                    }
                });
            });
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, dp(48));
            cl.topMargin = dp(16);
            content.addView(check, cl);
        }
    }

    private TextView option(String s) {
        TextView t = Ui.text(this, s, 17, Ui.INK);
        t.setPadding(dp(18), dp(14), dp(18), dp(14));
        t.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(12)));
        t.setForeground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Ui.dark ? 0x33FFFFFF : 0x1F000000), null, Ui.round(0xFFFFFFFF, dp(12))));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        t.setLayoutParams(lp);
        return t;
    }

    private void mark(TextView t, int color) {
        t.setBackground(Ui.outline(Ui.SURFACE, color, dp(2), dp(12)));
        t.setTextColor(color);
        t.setTypeface(Ui.MEDIUM);
    }

    private void record(boolean ok, int score, String given) {
        points += score / 10f;
        try {
            JSONObject r = new JSONObject().put("ok", ok).put("score", score);
            if (given != null) r.put("given", given);
            results.put(r);
        } catch (Exception ignored) { }
    }

    private void feedback(boolean ok, String extra, JSONObject q) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.setBackground(Ui.round(ok ? Ui.ACCENT_SOFT : (Ui.dark ? 0x33FF6B6B : 0x14D9534F), dp(12)));
        TextView h = Ui.text(this, ok ? "Giusto" : "Non proprio", 17, ok ? Ui.ACCENT : Ui.DANGER);
        h.setTypeface(Ui.MEDIUM);
        box.addView(h);
        if (extra != null) box.addView(pad(Ui.text(this, extra, 15, Ui.INK)));
        box.addView(pad(Ui.text(this, "Risposta: " + q.optString("answer"), 15, Ui.INK)));
        String ex = q.optString("explanation", "");
        if (!ex.isEmpty()) box.addView(pad(Ui.text(this, ex, 14, Ui.MUTED)));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.topMargin = dp(16);
        content.addView(box, bl);
        boolean last = pos == questions.length() - 1;
        TextView next = button(last ? "Vedi il risultato" : "Prossima domanda", true, () -> {
            pos++;
            if (pos < questions.length()) showQuestion(); else showResult();
        });
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, dp(48));
        nl.topMargin = dp(20);
        content.addView(next, nl);
    }

    private TextView pad(TextView t) { t.setPadding(0, dp(6), 0, 0); return t; }

    private void showResult() {
        content.removeAllViews();
        progress.setText("");
        int n = questions.length();
        int score = Math.round(points);
        try {
            quiz.put("score", score);
            quiz.put("results", results);
            quiz.put("done", System.currentTimeMillis());
        } catch (Exception ignored) { }
        msg.data = quiz.toString();
        study.save(chat);
        TextView big = Ui.text(this, score + " / " + n, 44, Ui.INK);
        big.setTypeface(Ui.MEDIUM);
        big.setGravity(Gravity.CENTER);
        big.setPadding(0, dp(32), 0, dp(8));
        content.addView(big, new LinearLayout.LayoutParams(-1, -2));
        float pct = n == 0 ? 0 : points / n;
        String verdict = pct >= 0.9f ? "Ottimo, sei pronto." : pct >= 0.7f ? "Bene: ripassa le domande sbagliate."
                : pct >= 0.5f ? "Ci sei quasi: rivedi gli argomenti delle risposte sbagliate." : "Conviene ripassare la nota e rifare il quiz.";
        TextView v = Ui.text(this, verdict, 16, Ui.MUTED);
        v.setGravity(Gravity.CENTER);
        content.addView(v, new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < n; i++) {
            JSONObject r = results.optJSONObject(i);
            boolean ok = r != null && r.optBoolean("ok");
            TextView row = Ui.text(this, (i + 1) + ". " + questions.optJSONObject(i).optString("question"), 14, ok ? Ui.INK : Ui.DANGER);
            android.graphics.drawable.Drawable d = Sheet.icon(ok ? "check" : "close", ok ? Ui.ACCENT : Ui.DANGER);
            d.setBounds(0, 0, dp(16), dp(16));
            row.setCompoundDrawablesRelative(d, null, null, null);
            row.setCompoundDrawablePadding(dp(10));
            row.setPadding(0, dp(i == 0 ? 24 : 8), 0, 0);
            content.addView(row);
        }
        LinearLayout btns = new LinearLayout(this);
        btns.setGravity(Gravity.CENTER);
        btns.setPadding(0, dp(28), 0, 0);
        btns.addView(button("Rifai", false, () -> {
            pos = 0; points = 0;
            while (results.length() > 0) results.remove(0);
            showQuestion();
        }));
        btns.addView(button("Torna alla chat", true, this::finish));
        content.addView(btns, new LinearLayout.LayoutParams(-1, -2));
    }

    private TextView button(String label, boolean primary, Runnable r) {
        TextView t = Ui.text(this, label, 15, primary ? 0xFFFFFFFF : Ui.INK);
        t.setTypeface(Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(20), 0, dp(20), 0);
        t.setBackground(primary ? Ui.round(Ui.ACCENT, dp(12)) : Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(12)));
        if (r != null) t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(48));
        lp.setMargins(dp(6), 0, dp(6), 0);
        t.setLayoutParams(lp);
        return t;
    }
}
