package com.monstore.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Chargement simple des icônes avec cache mémoire + disque */
final class IconLoader {
    private static final LruCache<String, Bitmap> MEM = new LruCache<>(60);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private IconLoader() {}

    static void load(final Context ctx, final String url, final ImageView view) {
        load(ctx, url, view, 192);
    }

    static void load(final Context ctx, final String url, final ImageView view, final int maxWidth) {
        view.setTag(url);
        if (url == null || url.isEmpty()) {
            view.setImageResource(ctx.getApplicationInfo().icon);
            return;
        }
        final String key = url + "#" + maxWidth;
        Bitmap b = MEM.get(key);
        if (b != null) {
            view.setImageBitmap(b);
            return;
        }
        view.setImageDrawable(null);
        final Context app = ctx.getApplicationContext();
        POOL.execute(new Runnable() {
            @Override public void run() {
                final Bitmap bmp = fetch(app, url, maxWidth);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        if (bmp != null) MEM.put(key, bmp);
                        if (url.equals(view.getTag())) {
                            if (bmp != null) view.setImageBitmap(bmp);
                            else view.setImageResource(app.getApplicationInfo().icon);
                        }
                    }
                });
            }
        });
    }

    private static Bitmap fetch(Context ctx, String url, int maxWidth) {
        File dir = new File(ctx.getCacheDir(), "icons");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File f = new File(dir, Integer.toHexString(url.hashCode()) + ".img");
        try {
            if (!f.exists() || f.length() == 0) {
                HttpURLConnection con = Net.open(url);
                if (con.getResponseCode() != 200) return null;
                InputStream in = con.getInputStream();
                FileOutputStream out = new FileOutputStream(f);
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.close();
                in.close();
                con.disconnect();
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= maxWidth) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getPath(), o);
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            return null;
        }
    }
}
