package com.monstore.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.List;

/** Téléchargement et lecture du catalogue JSON du serveur */
public class Catalog {
    public String name = "";
    public AppItem store; // nouvelle version du Store lui-même (peut être null)
    public final List<AppItem> apps = new ArrayList<>();

    // Annonces gérées depuis SYLLAPRO ADMIN
    public boolean blocked;
    public String blockTitle = "", blockMessage = "";
    public String banner = "";
    public boolean annActive, annAlways;
    public String annId = "", annTitle = "", annText = "", annImage = "", annButton = "", annLink = "";
    public final List<String[]> contacts = new ArrayList<>(); // {numéro affiché, numéro WhatsApp}

    public static Catalog parse(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        Catalog c = new Catalog();
        c.name = o.optString("name", "");
        JSONObject s = o.optJSONObject("store");
        if (s != null) {
            c.store = item(s);
            c.store.name = c.name;
            c.store.isStoreSelf = true;
        }
        JSONObject an = o.optJSONObject("annonces");
        if (an != null) {
            JSONObject b = an.optJSONObject("blocage");
            if (b != null && b.optBoolean("actif")) {
                c.blocked = true;
                c.blockTitle = b.optString("titre", "");
                c.blockMessage = b.optString("message", "");
            }
            JSONObject ba = an.optJSONObject("bandeau");
            if (ba != null && ba.optBoolean("actif")) c.banner = ba.optString("texte", "").trim();
            JSONObject a = an.optJSONObject("annonce");
            if (a != null && a.optBoolean("actif")) {
                c.annActive = true;
                c.annAlways = a.optBoolean("toujours");
                c.annId = a.optString("id", "");
                c.annTitle = a.optString("titre", "");
                c.annText = a.optString("texte", "");
                c.annImage = a.optString("image", "");
                c.annButton = a.optString("bouton", "");
                c.annLink = a.optString("lien", "");
            }
        }
        JSONArray ct = o.optJSONArray("contacts");
        if (ct != null) {
            for (int i = 0; i < ct.length(); i++) {
                JSONObject x = ct.optJSONObject(i);
                if (x != null && !x.optString("numero").isEmpty())
                    c.contacts.add(new String[]{x.optString("numero"), x.optString("whatsapp", "")});
            }
        }
        JSONArray arr = o.optJSONArray("apps");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) c.apps.add(item(arr.getJSONObject(i)));
        }
        return c;
    }

    private static AppItem item(JSONObject a) {
        AppItem it = new AppItem();
        it.pkg = a.optString("package");
        it.name = a.optString("name", it.pkg);
        it.description = a.optString("description", "");
        it.versionCode = a.optLong("versionCode");
        it.versionName = a.optString("versionName", "");
        it.size = a.optLong("size");
        it.url = a.optString("url");
        it.icon = a.optString("icon", "");
        JSONArray vs = a.optJSONArray("versions");
        if (vs != null) {
            for (int i = 0; i < vs.length(); i++) {
                JSONObject x = vs.optJSONObject(i);
                if (x == null || x.optString("url").isEmpty()) continue;
                AppItem.Version v = new AppItem.Version();
                v.versionCode = x.optLong("versionCode");
                v.versionName = x.optString("versionName", String.valueOf(v.versionCode));
                v.size = x.optLong("size");
                v.url = x.optString("url");
                v.updated = x.optLong("updated");
                it.versions.add(v);
            }
        }
        if (it.versions.isEmpty() && !it.url.isEmpty()) {
            // ancien catalogue : seulement la dernière version
            AppItem.Version v = new AppItem.Version();
            v.versionCode = it.versionCode;
            v.versionName = it.versionName;
            v.size = it.size;
            v.url = it.url;
            it.versions.add(v);
        }
        return it;
    }

    /** Télécharge le catalogue ; en cas d'échec réseau, renvoie la dernière copie connue. */
    public static Catalog fetch(Context ctx) throws Exception {
        SharedPreferences p = ctx.getSharedPreferences("store", Context.MODE_PRIVATE);
        try {
            String json = httpGet(Config.CATALOG_URL + "?t=" + System.currentTimeMillis());
            Catalog c = parse(json);
            p.edit().putString("catalog", json).apply();
            return c;
        } catch (Exception e) {
            String cached = p.getString("catalog", null);
            if (cached != null) {
                Catalog c = parse(cached);
                c.offline = true;
                return c;
            }
            throw e;
        }
    }

    public boolean offline;

    static String httpGet(String url) throws IOException {
        HttpURLConnection con = Net.open(url);
        try {
            int code = con.getResponseCode();
            if (code != 200) throw new IOException("Serveur : erreur " + code);
            InputStream in = con.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return bos.toString("UTF-8");
        } finally {
            con.disconnect();
        }
    }
}
