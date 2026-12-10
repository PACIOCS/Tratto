package dev.paciocs.tratto;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;

/**
 * Archivio dell'assistente di studio, in files/study:
 * chats/&lt;id&gt;.json (storico di tutte le conversazioni) e decks/&lt;id&gt;.json (mazzi di flashcard con il ripasso).
 */
public final class StudyStore {
    private final File chatsDir, decksDir;

    public StudyStore(Context c) {
        File root = new File(c.getApplicationContext().getFilesDir(), "study");
        chatsDir = new File(root, "chats");
        decksDir = new File(root, "decks");
        chatsDir.mkdirs();
        decksDir.mkdirs();
    }

    // ================================================================ chat

    public static final String KIND_TEXT = "text", KIND_FLASHCARDS = "flashcards", KIND_QUIZ = "quiz", KIND_MAP = "map";

    public static final class Message {
        public String role = "user";     // "user" o "model"
        public String text = "";         // testo mostrato
        public String prompt;            // testo davvero inviato (per gli strumenti), null = text
        public String kind = KIND_TEXT;
        public String data;              // JSON dello strumento (id mazzo, quiz, mappa)
        public long time = System.currentTimeMillis();
        public boolean error;

        public String sent() { return prompt != null ? prompt : text; }
    }

    public static final class Chat {
        public String id;
        public String title = "Nuova chat";
        public String noteId = "", noteTitle = "";
        /** "page" = pagine scelte della nota, "note" = tutta la nota, "none" = nessuna nota. */
        public String scope = "none";
        public int pageFrom = 0, pageTo = 0;
        public long created, updated;
        public final ArrayList<Message> messages = new ArrayList<>();

        public boolean hasNote() { return !noteId.isEmpty() && !"none".equals(scope); }
    }

    public Chat newChat() {
        Chat c = new Chat();
        c.id = UUID.randomUUID().toString();
        c.created = c.updated = System.currentTimeMillis();
        return c;
    }

    public void save(Chat c) {
        c.updated = System.currentTimeMillis();
        try {
            JSONObject o = new JSONObject();
            o.put("id", c.id).put("title", c.title).put("noteId", c.noteId).put("noteTitle", c.noteTitle)
                    .put("scope", c.scope).put("pageFrom", c.pageFrom).put("pageTo", c.pageTo)
                    .put("created", c.created).put("updated", c.updated);
            JSONArray ms = new JSONArray();
            for (Message m : c.messages) {
                JSONObject j = new JSONObject();
                j.put("role", m.role).put("text", m.text).put("kind", m.kind).put("time", m.time);
                if (m.prompt != null) j.put("prompt", m.prompt);
                if (m.data != null) j.put("data", m.data);
                if (m.error) j.put("error", true);
                ms.put(j);
            }
            o.put("messages", ms);
            NoteStore.writeTextAtomic(new File(chatsDir, c.id + ".json"), o.toString());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public Chat loadChat(String id) {
        try {
            JSONObject o = new JSONObject(NoteStore.readText(new File(chatsDir, id + ".json")));
            Chat c = new Chat();
            c.id = o.getString("id");
            c.title = o.optString("title", "Chat");
            c.noteId = o.optString("noteId", "");
            c.noteTitle = o.optString("noteTitle", "");
            c.scope = o.optString("scope", "none");
            c.pageFrom = o.optInt("pageFrom", 0);
            c.pageTo = o.optInt("pageTo", 0);
            c.created = o.optLong("created");
            c.updated = o.optLong("updated");
            JSONArray ms = o.optJSONArray("messages");
            if (ms != null) for (int i = 0; i < ms.length(); i++) {
                JSONObject j = ms.getJSONObject(i);
                Message m = new Message();
                m.role = j.optString("role", "user");
                m.text = j.optString("text", "");
                m.prompt = j.has("prompt") ? j.optString("prompt") : null;
                m.kind = j.optString("kind", KIND_TEXT);
                m.data = j.has("data") ? j.optString("data") : null;
                m.time = j.optLong("time");
                m.error = j.optBoolean("error", false);
                // risposta rimasta a metà (assistente chiuso mentre rispondeva): si segna come interrotta
                if ("model".equals(m.role) && m.text.isEmpty() && m.data == null && !m.error) { m.text = "(interrotto)"; m.error = true; }
                c.messages.add(m);
            }
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    /** Tutte le chat, dalla più recente (solo intestazioni e messaggi: sono file piccoli). */
    public ArrayList<Chat> listChats() {
        ArrayList<Chat> l = new ArrayList<>();
        File[] fs = chatsDir.listFiles((d, n) -> n.endsWith(".json"));
        if (fs != null) for (File f : fs) {
            Chat c = loadChat(f.getName().substring(0, f.getName().length() - 5));
            if (c != null) l.add(c);
        }
        Collections.sort(l, (a, b) -> Long.compare(b.updated, a.updated));
        return l;
    }

    public void deleteChat(String id) { new File(chatsDir, id + ".json").delete(); }

    // ================================================================ flashcard

    /** Intervalli del ripasso (giorni) per scatola 0..5, sistema di Leitner. */
    public static final int[] BOX_DAYS = {0, 1, 3, 7, 14, 30};

    public static final class Card {
        public String front = "", back = "";
        public int box = 0;
        public long due = 0;
    }

    public static final class Deck {
        public String id, title = "Flashcard", noteId = "", chatId = "";
        public long created;
        public final ArrayList<Card> cards = new ArrayList<>();

        public int dueCount() {
            long now = System.currentTimeMillis();
            int n = 0;
            for (Card c : cards) if (c.due <= now) n++;
            return n;
        }

        public int learned() {
            int n = 0;
            for (Card c : cards) if (c.box >= 3) n++;
            return n;
        }
    }

    public Deck newDeck() {
        Deck d = new Deck();
        d.id = UUID.randomUUID().toString();
        d.created = System.currentTimeMillis();
        return d;
    }

    public void save(Deck d) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", d.id).put("title", d.title).put("noteId", d.noteId).put("chatId", d.chatId).put("created", d.created);
            JSONArray cs = new JSONArray();
            for (Card c : d.cards) cs.put(new JSONObject().put("front", c.front).put("back", c.back).put("box", c.box).put("due", c.due));
            o.put("cards", cs);
            NoteStore.writeTextAtomic(new File(decksDir, d.id + ".json"), o.toString());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public Deck loadDeck(String id) {
        try {
            JSONObject o = new JSONObject(NoteStore.readText(new File(decksDir, id + ".json")));
            Deck d = new Deck();
            d.id = o.getString("id");
            d.title = o.optString("title", "Flashcard");
            d.noteId = o.optString("noteId", "");
            d.chatId = o.optString("chatId", "");
            d.created = o.optLong("created");
            JSONArray cs = o.optJSONArray("cards");
            if (cs != null) for (int i = 0; i < cs.length(); i++) {
                JSONObject j = cs.getJSONObject(i);
                Card c = new Card();
                c.front = j.optString("front");
                c.back = j.optString("back");
                c.box = j.optInt("box", 0);
                c.due = j.optLong("due", 0);
                d.cards.add(c);
            }
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    public ArrayList<Deck> listDecks() {
        ArrayList<Deck> l = new ArrayList<>();
        File[] fs = decksDir.listFiles((dd, n) -> n.endsWith(".json"));
        if (fs != null) for (File f : fs) {
            Deck d = loadDeck(f.getName().substring(0, f.getName().length() - 5));
            if (d != null) l.add(d);
        }
        Collections.sort(l, (a, b) -> Long.compare(b.created, a.created));
        return l;
    }

    public void deleteDeck(String id) { new File(decksDir, id + ".json").delete(); }

    /** Esito del ripasso di una carta: 0 non la sapevo, 1 incerto, 2 la sapevo. */
    public static void grade(Card c, int result) {
        if (result == 0) c.box = 0;
        else if (result == 2) c.box = Math.min(BOX_DAYS.length - 1, c.box + 1);
        // incerto: resta nella stessa scatola
        long day = 24L * 3600 * 1000;
        long wait = result == 0 ? 10 * 60 * 1000L : BOX_DAYS[c.box] * day;
        if (result == 1 && wait == 0) wait = 60 * 60 * 1000L;
        c.due = System.currentTimeMillis() + wait;
    }
}
