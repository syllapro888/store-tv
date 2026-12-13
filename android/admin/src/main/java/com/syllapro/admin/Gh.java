package com.syllapro.admin;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/** Petit client de l'API GitHub pour le dépôt du store */
final class Gh {
    static final String REPO = "syllapro888/store-tv";
    static final String API = "https://api.github.com/repos/" + REPO;
    static final String SITE = "https://syllapro888.github.io/store-tv/";

    interface Progress { void on(long done, long total); }

    static final class Resp {
        int code;
        String body;
        JSONObject json() throws Exception { return new JSONObject(body); }
        JSONArray array() throws Exception { return new JSONArray(body); }
    }

    static final class FileData {
        String sha;
        byte[] bytes;
        String text() { return new String(bytes, java.nio.charset.Charset.forName("UTF-8")); }
    }

    private final String token;

    Gh(String token) { this.token = token; }

    private HttpURLConnection open(String method, String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        c.setRequestProperty("User-Agent", "SyllaProAdmin");
        return c;
    }

    private static String read(HttpURLConnection c) throws IOException {
        InputStream in;
        try { in = c.getInputStream(); } catch (IOException e) { in = c.getErrorStream(); }
        if (in == null) return "";
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toString("UTF-8");
    }

    Resp call(String method, String pathOrUrl, String jsonBody) throws IOException {
        String url = pathOrUrl.startsWith("http") ? pathOrUrl : API + pathOrUrl;
        HttpURLConnection c = open(method, url);
        if (jsonBody != null) {
            byte[] data = jsonBody.getBytes("UTF-8");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setFixedLengthStreamingMode(data.length);
            OutputStream o = c.getOutputStream();
            o.write(data);
            o.close();
        }
        Resp r = new Resp();
        r.code = c.getResponseCode();
        r.body = read(c);
        c.disconnect();
        return r;
    }

    Resp ok(Resp r) throws IOException {
        if (r.code == 401) throw new IOException("Clé GitHub invalide ou expirée");
        if (r.code >= 300) {
            String m = r.body;
            try { m = new JSONObject(r.body).optString("message", r.body); } catch (Exception ignored) { }
            throw new IOException("GitHub (" + r.code + ") : " + m);
        }
        return r;
    }

    /** Vérifie que la clé peut écrire dans le dépôt */
    boolean canWrite() throws Exception {
        Resp r = call("GET", "", null);
        if (r.code != 200) return false;
        JSONObject p = r.json().optJSONObject("permissions");
        return p != null && p.optBoolean("push");
    }

    // ------------------------------------------------------------- fichiers du dépôt

    FileData getFile(String path) throws Exception {
        Resp r = call("GET", "/contents/" + path + "?ref=main&t=" + System.currentTimeMillis(), null);
        if (r.code == 404) return null;
        ok(r);
        JSONObject o = r.json();
        FileData f = new FileData();
        f.sha = o.optString("sha");
        String content = o.optString("content", "");
        if (content.isEmpty() && o.has("download_url")) {
            // fichier trop gros pour l'API (> 1 Mo) : on ne gère que les petits fichiers ici
            f.bytes = new byte[0];
        } else {
            f.bytes = Base64.decode(content, Base64.DEFAULT);
        }
        return f;
    }

    /** Crée ou remplace un fichier ; renvoie le nouveau sha */
    String putFile(String path, byte[] data, String sha, String message) throws Exception {
        JSONObject b = new JSONObject();
        b.put("message", message);
        b.put("content", Base64.encodeToString(data, Base64.NO_WRAP));
        b.put("branch", "main");
        if (sha != null && !sha.isEmpty()) b.put("sha", sha);
        Resp r = call("PUT", "/contents/" + path, b.toString());
        if (r.code == 409 || r.code == 422) {
            // le fichier a changé entre-temps : on reprend le sha actuel et on réessaie une fois
            FileData cur = getFile(path);
            if (cur != null) {
                b.put("sha", cur.sha);
                r = call("PUT", "/contents/" + path, b.toString());
            }
        }
        ok(r);
        return r.json().getJSONObject("content").optString("sha");
    }

    /** Liste un dossier du dépôt (nom, sha, path…) ; tableau vide s'il n'existe pas */
    JSONArray listDir(String path) throws Exception {
        Resp r = call("GET", "/contents/" + path + "?ref=main&t=" + System.currentTimeMillis(), null);
        if (r.code == 404) return new JSONArray();
        return ok(r).array();
    }

    void deleteFile(String path, String sha, String message) throws Exception {
        JSONObject b = new JSONObject();
        b.put("message", message);
        b.put("sha", sha);
        b.put("branch", "main");
        ok(call("DELETE", "/contents/" + path, b.toString()));
    }

    // ------------------------------------------------------------- releases / APK

    JSONObject appsRelease() throws Exception {
        Resp r = call("GET", "/releases/tags/apps", null);
        if (r.code == 404) {
            JSONObject b = new JSONObject();
            b.put("tag_name", "apps");
            b.put("name", "Applications");
            b.put("body", "APK des applications du store.");
            return ok(call("POST", "/releases", b.toString())).json();
        }
        return ok(r).json();
    }

    void uploadAsset(JSONObject release, String name, InputStream in, long size, Progress p) throws Exception {
        String url = release.getString("upload_url").replaceAll("\\{.*\\}$", "") + "?name=" + URLEncoder.encode(name, "UTF-8");
        HttpURLConnection c = open("POST", url);
        c.setDoOutput(true);
        c.setReadTimeout(300000);
        c.setRequestProperty("Content-Type", "application/vnd.android.package-archive");
        c.setFixedLengthStreamingMode(size);
        OutputStream o = c.getOutputStream();
        byte[] buf = new byte[65536];
        long done = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            o.write(buf, 0, n);
            done += n;
            if (p != null) p.on(done, size);
        }
        o.close();
        in.close();
        Resp r = new Resp();
        r.code = c.getResponseCode();
        r.body = read(c);
        c.disconnect();
        ok(r);
    }

    void deleteAsset(long id) throws Exception {
        ok(call("DELETE", "/releases/assets/" + id, null));
    }

    void publish() throws Exception {
        ok(call("POST", "/actions/workflows/publier.yml/dispatches", "{\"ref\":\"main\"}"));
    }

    /** Texte décrivant la dernière publication */
    String lastRun() {
        try {
            Resp r = call("GET", "/actions/workflows/publier.yml/runs?per_page=10", null);
            JSONArray runs = r.json().getJSONArray("workflow_runs");
            for (int i = 0; i < runs.length(); i++) {
                JSONObject run = runs.getJSONObject(i);
                if ("release".equals(run.optString("event"))) continue; // relances techniques, sans importance
                if (!"completed".equals(run.optString("status"))) return "⏳ Publication en cours…";
                if ("success".equals(run.optString("conclusion"))) return "✅ À jour sur les box et le site";
                if ("cancelled".equals(run.optString("conclusion"))) continue;
                return "❌ Dernière publication échouée";
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    static String publicGet(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        String s = read(c);
        int code = c.getResponseCode();
        c.disconnect();
        if (code != 200) throw new IOException("Site : erreur " + code);
        return s;
    }
}
