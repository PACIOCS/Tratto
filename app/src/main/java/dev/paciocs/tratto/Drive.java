package dev.paciocs.tratto;

import android.content.Context;
import android.content.Intent;

import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Google Drive con il solo permesso drive.file: Tratto vede e modifica soltanto i file che ha creato lui
 * (la cartella "Tratto" e i backup dentro), non il resto del Drive.
 */
public final class Drive {
    private Drive() {}

    public static final String SCOPE = "https://www.googleapis.com/auth/drive.file";
    private static final String API = "https://www.googleapis.com/drive/v3/";
    private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/";
    public static final String FOLDER = "Tratto";
    private static final String FOLDER_MIME = "application/vnd.google-apps.folder";

    public static AuthorizationRequest request() {
        return AuthorizationRequest.builder()
                .setRequestedScopes(Collections.singletonList(new Scope(SCOPE)))
                .build();
    }

    /** Avvia l'autorizzazione (può mostrare la scelta dell'account e il consenso). */
    public static Task<AuthorizationResult> authorize(Context c) {
        return Identity.getAuthorizationClient(c).authorize(request());
    }

    public static AuthorizationResult resultFromIntent(Context c, Intent data) throws Exception {
        return Identity.getAuthorizationClient(c).getAuthorizationResultFromIntent(data);
    }

    /** Token valido senza mostrare nulla (per il backup in background). Null se serve di nuovo il consenso. */
    public static String silentToken(Context c) throws Exception {
        AuthorizationResult r = Tasks.await(authorize(c.getApplicationContext()), 30, TimeUnit.SECONDS);
        if (r.hasResolution()) return null;
        return r.getAccessToken();
    }

    private static Map<String, String> auth(String token) {
        HashMap<String, String> h = new HashMap<>();
        h.put("Authorization", "Bearer " + token);
        return h;
    }

    public static String email(String token) throws IOException {
        JSONObject r = Net.json(API + "about?fields=user(emailAddress)", "GET", auth(token), null);
        JSONObject u = r.optJSONObject("user");
        return u == null ? "" : u.optString("emailAddress", "");
    }

    // ---------------------------------------------------------------- cartelle

    private static String q(String s) { return s.replace("\\", "\\\\").replace("'", "\\'"); }

    /** Cartella con quel nome dentro parent ("root" = il Drive), creata se manca. */
    public static String folder(String token, String name, String parent) throws IOException {
        String query = "name='" + q(name) + "' and mimeType='" + FOLDER_MIME + "' and trashed=false and '" + q(parent) + "' in parents";
        JSONObject r = Net.json(API + "files?spaces=drive&fields=files(id)&q=" + Net.enc(query), "GET", auth(token), null);
        JSONArray fs = r.optJSONArray("files");
        if (fs != null && fs.length() > 0) return fs.optJSONObject(0).optString("id");
        JSONObject meta = Gemini.obj("name", name, "mimeType", FOLDER_MIME, "parents", Gemini.arr(parent));
        return Net.json(API + "files?fields=id", "POST", auth(token), meta).optString("id");
    }

    // ---------------------------------------------------------------- file

    public static final class RemoteFile {
        public String id, name;
        public long size;
        public String modifiedTime;
        public JSONObject props = new JSONObject();
    }

    /** File (non cartelle) dentro la cartella, con le loro appProperties. */
    public static List<RemoteFile> list(String token, String folderId) throws IOException {
        return query(token, "'" + q(folderId) + "' in parents and trashed=false and mimeType!='" + FOLDER_MIME + "'");
    }

    /** Tutti i file creati da Tratto con quell'appProperty "kind", in qualsiasi cartella. */
    public static List<RemoteFile> listByKind(String token, String kind) throws IOException {
        return query(token, "appProperties has { key='kind' and value='" + q(kind) + "' } and trashed=false");
    }

    /** Cartella padre del file ("" se non si sa). */
    public static String parent(String token, String id) throws IOException {
        JSONArray ps = Net.json(API + "files/" + id + "?fields=parents", "GET", auth(token), null).optJSONArray("parents");
        return ps != null && ps.length() > 0 ? ps.optString(0) : "";
    }

    /** La cartella contiene qualcosa (file o sottocartelle non cestinati)? */
    public static boolean hasChildren(String token, String folderId) throws IOException {
        String query = "'" + q(folderId) + "' in parents and trashed=false";
        JSONArray fs = Net.json(API + "files?spaces=drive&pageSize=1&fields=files(id)&q=" + Net.enc(query), "GET", auth(token), null)
                .optJSONArray("files");
        return fs != null && fs.length() > 0;
    }

    private static List<RemoteFile> query(String token, String query) throws IOException {
        ArrayList<RemoteFile> out = new ArrayList<>();
        String page = "";
        do {
            String url = API + "files?spaces=drive&pageSize=1000&fields=nextPageToken,files(id,name,size,modifiedTime,appProperties)&q="
                    + Net.enc(query) + (page.isEmpty() ? "" : "&pageToken=" + Net.enc(page));
            JSONObject r = Net.json(url, "GET", auth(token), null);
            JSONArray fs = r.optJSONArray("files");
            if (fs != null) for (int i = 0; i < fs.length(); i++) {
                JSONObject f = fs.optJSONObject(i);
                RemoteFile rf = new RemoteFile();
                rf.id = f.optString("id");
                rf.name = f.optString("name");
                rf.size = f.optLong("size");
                rf.modifiedTime = f.optString("modifiedTime");
                JSONObject p = f.optJSONObject("appProperties");
                if (p != null) rf.props = p;
                out.add(rf);
            }
            page = r.optString("nextPageToken", "");
        } while (!page.isEmpty());
        return out;
    }

    /**
     * Carica un file nuovo (existingId null) o ne sostituisce il contenuto. Restituisce l'id.
     * Il corpo multipart viene inviato a flusso, senza caricare il file in memoria.
     */
    public static String upload(String token, String parentId, String existingId, String name, String mime,
                                JSONObject appProps, File content) throws IOException {
        String boundary = "tratto" + System.nanoTime();
        JSONObject meta = Gemini.obj("name", name, "mimeType", mime);
        try {
            if (appProps != null) meta.put("appProperties", appProps);
            if (existingId == null) meta.put("parents", Gemini.arr(parentId));
        } catch (org.json.JSONException e) { throw new IOException(e); }
        byte[] head = ("--" + boundary + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" + meta
                + "\r\n--" + boundary + "\r\nContent-Type: " + mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        String url = existingId == null ? UPLOAD + "files?uploadType=multipart&fields=id"
                : UPLOAD + "files/" + existingId + "?uploadType=multipart&fields=id";
        HttpURLConnection c = Net.open(url, existingId == null ? "POST" : "PATCH", auth(token));
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "multipart/related; boundary=" + boundary);
        c.setFixedLengthStreamingMode(head.length + content.length() + tail.length);
        try (OutputStream os = c.getOutputStream(); InputStream in = new FileInputStream(content)) {
            os.write(head);
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            os.write(tail);
        }
        try {
            return new JSONObject(Net.readText(c)).optString("id");
        } catch (org.json.JSONException e) {
            throw new IOException("Risposta non valida da Drive");
        }
    }

    public static void download(String token, String id, File out) throws IOException {
        HttpURLConnection c = Net.open(API + "files/" + id + "?alt=media", "GET", auth(token));
        int code = c.getResponseCode();
        if (code < 200 || code >= 300) { Net.readText(c); return; }
        try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
        } finally {
            c.disconnect();
        }
    }

    /** Sposta un file da una cartella all'altra (senza ricaricarne il contenuto). */
    public static void move(String token, String id, String toParent, String fromParent) throws IOException {
        Net.json(API + "files/" + id + "?fields=id&addParents=" + Net.enc(toParent) + "&removeParents=" + Net.enc(fromParent),
                "PATCH", auth(token), new JSONObject());
    }

    public static void delete(String token, String id) throws IOException {
        Net.request(API + "files/" + id, "DELETE", auth(token), null, null);
    }
}
