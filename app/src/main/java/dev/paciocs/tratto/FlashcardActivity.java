package dev.paciocs.tratto;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;

/** Ripasso di un mazzo di flashcard: tocca la carta per girarla, poi di' quanto la sapevi (ripetizione dilazionata). */
public class FlashcardActivity extends Activity {
    private StudyStore study;
    private StudyStore.Deck deck;
    private final ArrayList<StudyStore.Card> queue = new ArrayList<>();
    private int pos, known, unsure, wrong;
    private boolean flipped;

    private TextView progress, side, cardText, hint;
    private FrameLayout cardView;
    private LinearLayout grades, content;

    @Override protected void onCreate(Bundle b) {
        Ui.init(this);
        super.onCreate(b);
        study = new StudyStore(this);
        deck = study.loadDeck(getIntent().getStringExtra("deckId"));
        if (deck == null) { finish(); return; }
        setContentView(buildUi());
        Ui.styleWindow(this);
        start(false);
    }

    private int dp(float v) { return Ui.dp(this, v); }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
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
        TextView title = Ui.text(this, deck.title, 17, Ui.INK);
        title.setTypeface(Ui.MEDIUM);
        title.setSingleLine(true);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
        tl.leftMargin = dp(8);
        bar.addView(title, tl);
        progress = Ui.text(this, "", 14, Ui.MUTED);
        bar.addView(progress);
        root.addView(bar);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(24), dp(16), dp(24), dp(24));
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    /** Coda: le carte da ripassare ora; con all = tutte, mescolate. */
    private void start(boolean all) {
        queue.clear();
        long now = System.currentTimeMillis();
        for (StudyStore.Card c : deck.cards) if (all || c.due <= now) queue.add(c);
        Collections.shuffle(queue);
        pos = known = unsure = wrong = 0;
        if (queue.isEmpty()) showDone(true);
        else showCard();
    }

    private void showCard() {
        content.removeAllViews();
        flipped = false;
        StudyStore.Card c = queue.get(pos);
        progress.setText((pos + 1) + " / " + queue.size());

        cardView = new FrameLayout(this);
        cardView.setBackground(Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(20)));
        cardView.setElevation(dp(2));
        cardView.setCameraDistance(8000 * getResources().getDisplayMetrics().density);
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER);
        inner.setPadding(dp(28), dp(24), dp(28), dp(24));
        side = Ui.text(this, "DOMANDA", 12, Ui.MUTED);
        side.setTypeface(Ui.MEDIUM);
        side.setLetterSpacing(0.08f);
        inner.addView(side);
        cardText = Ui.text(this, c.front, 24, Ui.INK);
        cardText.setGravity(Gravity.CENTER);
        cardText.setLineSpacing(0, 1.2f);
        cardText.setPadding(0, dp(16), 0, 0);
        inner.addView(cardText);
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(inner);
        cardView.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        cardView.setOnClickListener(v -> flip());
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(Math.min(dp(640), getResources().getDisplayMetrics().widthPixels - dp(48)), 0, 1f);
        content.addView(cardView, cl);

        hint = Ui.text(this, "Tocca la carta per vedere la risposta", 14, Ui.MUTED);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(16), 0, 0);
        content.addView(hint, new LinearLayout.LayoutParams(-1, dp(72)));

        grades = new LinearLayout(this);
        grades.setGravity(Gravity.CENTER);
        grades.addView(grade("Non la sapevo", Ui.DANGER, 0));
        grades.addView(grade("Quasi", Ui.MUTED, 1));
        grades.addView(grade("La sapevo", Ui.ACCENT, 2));
        grades.setVisibility(View.GONE);
        content.addView(grades, new LinearLayout.LayoutParams(-1, dp(72)));
    }

    private TextView grade(String label, int color, int result) {
        TextView t = Ui.text(this, label, 15, color);
        t.setTypeface(Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.outline(Ui.SURFACE, color, dp(1.5f), dp(12)));
        t.setOnClickListener(v -> answer(result));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        lp.setMargins(dp(6), dp(12), dp(6), 0);
        t.setLayoutParams(lp);
        t.setMaxWidth(dp(200));
        return t;
    }

    private void flip() {
        StudyStore.Card c = queue.get(pos);
        ObjectAnimator a = ObjectAnimator.ofFloat(cardView, "rotationY", 0f, 90f);
        a.setDuration(130);
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator x) {
                flipped = !flipped;
                side.setText(flipped ? "RISPOSTA" : "DOMANDA");
                cardText.setText(flipped ? c.back : c.front);
                cardText.setTextSize(flipped ? 20 : 24);
                cardView.setRotationY(-90f);
                ObjectAnimator.ofFloat(cardView, "rotationY", -90f, 0f).setDuration(130).start();
                grades.setVisibility(flipped ? View.VISIBLE : View.GONE);
                hint.setVisibility(flipped ? View.GONE : View.VISIBLE);
            }
        });
        a.start();
    }

    private void answer(int result) {
        StudyStore.Card c = queue.get(pos);
        StudyStore.grade(c, result);
        if (result == 2) known++; else if (result == 1) unsure++; else wrong++;
        study.save(deck);
        pos++;
        if (pos < queue.size()) showCard();
        else showDone(false);
    }

    private void showDone(boolean nothingDue) {
        content.removeAllViews();
        progress.setText("");
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        View ic = new View(this);
        ic.setBackground(Sheet.icon("check", Ui.ACCENT));
        l.addView(ic, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView t = Ui.text(this, nothingDue ? "Niente da ripassare adesso" : "Ripasso finito", 22, Ui.INK);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(0, dp(16), 0, dp(8));
        l.addView(t);
        String sub = nothingDue
                ? "Le carte tornano quando è il momento giusto per ripassarle. Puoi comunque ripassarle tutte ora."
                : "La sapevi: " + known + " · Quasi: " + unsure + " · Da rivedere: " + wrong
                + "\nImparate in tutto: " + deck.learned() + " su " + deck.cards.size();
        TextView s = Ui.text(this, sub, 15, Ui.MUTED);
        s.setGravity(Gravity.CENTER);
        s.setMaxWidth(dp(420));
        l.addView(s);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, dp(24), 0, 0);
        if (!nothingDue && deck.dueCount() > 0) row.addView(button("Ripassa gli errori", true, () -> start(false)));
        row.addView(button("Ripassa tutte", nothingDue || deck.dueCount() == 0, () -> start(true)));
        row.addView(button("Chiudi", false, this::finish));
        l.addView(row);
        content.addView(l, new LinearLayout.LayoutParams(-1, -1));
    }

    private TextView button(String label, boolean primary, Runnable r) {
        TextView t = Ui.text(this, label, 15, primary ? 0xFFFFFFFF : Ui.INK);
        t.setTypeface(Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(20), 0, dp(20), 0);
        t.setBackground(primary ? Ui.round(Ui.ACCENT, dp(12)) : Ui.outline(Ui.SURFACE, Ui.LINE, Math.max(1, dp(1)), dp(12)));
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(44));
        lp.setMargins(dp(6), 0, dp(6), 0);
        t.setLayoutParams(lp);
        return t;
    }
}
