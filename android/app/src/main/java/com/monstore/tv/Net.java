package com.monstore.tv;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

final class Net {
    private Net() {}

    /** Ouvre une connexion en suivant aussi les redirections http <-> https */
    static HttpURLConnection open(String url) throws IOException {
        return open(url, null);
    }

    static HttpURLConnection open(String url, String range) throws IOException {
        for (int i = 0; i < 6; i++) {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(20000);
            con.setReadTimeout(30000);
            con.setInstanceFollowRedirects(false);
            con.setRequestProperty("User-Agent", "SyllaProStore");
            if (range != null) con.setRequestProperty("Range", range);
            int code = con.getResponseCode();
            if (code >= 300 && code < 400 && con.getHeaderField("Location") != null) {
                url = new URL(new URL(url), con.getHeaderField("Location")).toString();
                con.disconnect();
                continue;
            }
            return con;
        }
        throw new IOException("Trop de redirections");
    }
}
