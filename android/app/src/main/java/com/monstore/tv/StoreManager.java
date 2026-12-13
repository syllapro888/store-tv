package com.monstore.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cœur du Store : catalogue, état des applications, file d'attente
 * téléchargement → installation (une application à la fois).
 */
public class StoreManager {
    public interface Listener {
        void onStoreChanged();
        void onStoreMessage(String msg);
    }

    private static StoreManager instance;

    public static synchronized StoreManager get(Context ctx) {
        if (instance == null) instance = new StoreManager(ctx.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final CopyOnWriteArraySet<Listener> listeners = new CopyOnWriteArraySet<>();

    public String storeName = "";
    public final List<AppItem> items = new ArrayList<>();
    public AppItem selfUpdate; // non nul si une nouvelle version du Store existe
    public boolean loading;
    public String loadError;
    public boolean offline;
    public Catalog catalog; // dernier catalogue (annonces, blocage, contacts)
    private long lastRefresh;

    /** Rafraîchit si le dernier chargement date de plus de 2 minutes */
    public void refreshIfOld() {
        if (System.currentTimeMillis() - lastRefresh > 2 * 60 * 1000) refresh();
    }

    private final ArrayDeque<AppItem> queue = new ArrayDeque<>();
    private AppItem current;
    private final Runnable installTimeout = new Runnable() {
        @Override public void run() {
            if (current != null && current.state == AppItem.State.INSTALLING) {
                finishCurrent(false, null);
            }
        }
    };

    private StoreManager(Context ctx) {
        this.ctx = ctx;
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addDataScheme("package");
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                refreshInstalled();
                notifyChanged();
            }
        }, f);
        cleanOldFiles();
    }

    public void addListener(Listener l) { listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    private void notifyChanged() {
        for (Listener l : listeners) l.onStoreChanged();
    }

    private void message(String m) {
        for (Listener l : listeners) l.onStoreMessage(m);
    }

    // ------------------------------------------------------------------ catalogue

    public void refresh() {
        if (loading) return;
        loading = true;
        lastRefresh = System.currentTimeMillis();
        loadError = null;
        notifyChanged();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final Catalog c = Catalog.fetch(ctx);
                    main.post(new Runnable() { @Override public void run() { applyCatalog(c); } });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            loading = false;
                            loadError = "Impossible de joindre le serveur.\nVérifiez la connexion Internet de la box.";
                            notifyChanged();
                        }
                    });
                }
            }
        }).start();
    }

    private void applyCatalog(Catalog c) {
        loading = false;
        offline = c.offline;
        storeName = c.name;
        catalog = c;
        // garder les états des applications en cours de traitement
        List<AppItem> fresh = new ArrayList<>();
        for (AppItem n : c.apps) {
            AppItem old = find(n.pkg);
            if (old != null && old.isBusy()) fresh.add(old);
            else fresh.add(n);
        }
        items.clear();
        items.addAll(fresh);
        if (c.store != null && c.store.versionCode > getInstalledVersion(ctx.getPackageName())) {
            if (selfUpdate == null || !selfUpdate.isBusy()) selfUpdate = c.store;
        } else if (selfUpdate != null && !selfUpdate.isBusy()) {
            selfUpdate = null;
        }
        refreshInstalled();
        notifyChanged();
    }

    public AppItem find(String pkg) {
        for (AppItem a : items) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    public void refreshInstalled() {
        for (AppItem a : items) {
            a.installedVersion = getInstalledVersion(a.pkg);
            a.refreshIdleState();
        }
        if (selfUpdate != null) {
            selfUpdate.installedVersion = getInstalledVersion(ctx.getPackageName());
            if (!selfUpdate.isBusy() && selfUpdate.versionCode <= selfUpdate.installedVersion) selfUpdate = null;
        }
    }

    public int updatesCount() {
        int n = 0;
        for (AppItem a : items) if (a.state == AppItem.State.UPDATE) n++;
        return n;
    }

    public long getInstalledVersion(String pkg) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
            if (Build.VERSION.SDK_INT >= 28) return pi.getLongVersionCode();
            //noinspection deprecation
            return pi.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    public String getInstalledVersionName(String pkg) {
        try {
            return ctx.getPackageManager().getPackageInfo(pkg, 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ file d'attente

    public void enqueue(AppItem a) {
        enqueue(a, null);
    }

    /** Télécharge et installe une version précise (null = la plus récente) */
    public void enqueue(AppItem a, AppItem.Version version) {
        if (a.isBusy()) return;
        a.target = version;
        a.state = AppItem.State.QUEUED;
        a.progress = 0;
        a.error = null;
        queue.add(a);
        notifyChanged();
        pump();
    }

    public void updateAll() {
        for (AppItem a : items) if (a.state == AppItem.State.UPDATE) enqueue(a);
    }

    public boolean isWorking() {
        return current != null || !queue.isEmpty();
    }

    private void pump() {
        if (current != null || queue.isEmpty()) return;
        current = queue.poll();
        final AppItem a = current;
        a.state = AppItem.State.DOWNLOADING;
        notifyChanged();
        io.execute(new Runnable() {
            @Override public void run() {
                try {
                    final File apk = download(a);
                    main.post(new Runnable() {
                        @Override public void run() {
                            a.state = AppItem.State.INSTALLING;
                            notifyChanged();
                            main.removeCallbacks(installTimeout);
                            main.postDelayed(installTimeout, 15 * 60 * 1000);
                        }
                    });
                    try {
                        Installer.install(ctx, apk, a.pkg);
                    } catch (Exception e) {
                        // Certaines box refusent PackageInstaller : on ouvre l'installeur classique
                        main.post(new Runnable() {
                            @Override public void run() {
                                try {
                                    Installer.installWithIntent(ctx, apk);
                                } catch (Exception e2) {
                                    message("Installation impossible : " + e2.getMessage());
                                }
                                finishCurrent(false, null);
                            }
                        });
                    }
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            finishCurrent(false, "Échec du téléchargement : " + (e.getMessage() == null ? e.toString() : e.getMessage()));
                        }
                    });
                }
            }
        });
    }

    /** Appelé par InstallReceiver (thread principal) */
    void onInstallResult(String pkg, boolean ok, String msg) {
        if (current != null && current.pkg.equals(pkg)) {
            if (ok) deleteApk(current);
            finishCurrent(ok, ok ? null : msg);
        } else {
            refreshInstalled();
            notifyChanged();
        }
    }

    private void finishCurrent(boolean ok, String error) {
        main.removeCallbacks(installTimeout);
        AppItem a = current;
        current = null;
        if (a != null) {
            a.target = null;
            a.state = AppItem.State.NOT_INSTALLED; // sera recalculé
            a.installedVersion = getInstalledVersion(a.pkg);
            a.refreshIdleState();
            if (error != null) {
                a.state = AppItem.State.ERROR;
                a.error = error;
                message(a.name + " : " + error);
            } else if (ok) {
                message(a.name + " installée ✔");
            }
        }
        notifyChanged();
        pump();
    }

    // ------------------------------------------------------------------ téléchargement

    private File apkDir() {
        File base = ctx.getExternalCacheDir();
        if (base == null) base = ctx.getCacheDir();
        File d = new File(base, "apk");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    File apkFile(String pkg) {
        return new File(apkDir(), pkg.replaceAll("[^A-Za-z0-9._]", "_") + ".apk");
    }

    /** Fichier APK propre à chaque version (évite de réutiliser une autre version) */
    File apkFile(AppItem a) {
        return apkFile(a.pkg + "_v" + a.dlVersionCode());
    }

    private void deleteApk(AppItem a) {
        //noinspection ResultOfMethodCallIgnored
        apkFile(a).delete();
    }

    private void cleanOldFiles() {
        File[] files = apkDir().listFiles();
        if (files == null) return;
        long limit = System.currentTimeMillis() - 2L * 24 * 3600 * 1000;
        for (File f : files) if (f.lastModified() < limit) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    private File download(final AppItem a) throws IOException {
        final String url = a.dlUrl();
        final long size = a.dlSize();
        File out = apkFile(a);
        File part = new File(out.getPath() + ".part");
        if (out.exists() && size > 0 && out.length() == size && out.lastModified() > System.currentTimeMillis() - 3600 * 1000) {
            return out; // déjà téléchargé récemment
        }
        //noinspection ResultOfMethodCallIgnored
        out.delete();
        long have = part.exists() ? part.length() : 0;
        if (size > 0 && have >= size) { //noinspection ResultOfMethodCallIgnored
            part.delete(); have = 0; }

        int attempts = 0;
        while (true) {
            try {
                HttpURLConnection con = Net.open(url, have > 0 ? "bytes=" + have + "-" : null);
                int code = con.getResponseCode();
                boolean append = code == 206 && have > 0;
                if (code != 200 && code != 206) throw new IOException("erreur serveur " + code);
                if (!append) have = 0;
                long total = size > 0 ? size : (have + Math.max(0, con.getContentLength()));
                InputStream in = con.getInputStream();
                FileOutputStream fos = new FileOutputStream(part, append);
                byte[] buf = new byte[65536];
                int n;
                int lastPct = -1;
                long done = have;
                while ((n = in.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                    done += n;
                    have = done;
                    final int pct = total > 0 ? (int) (done * 100 / total) : 0;
                    if (pct != lastPct) {
                        lastPct = pct;
                        main.post(new Runnable() { @Override public void run() { a.progress = pct; notifyChanged(); } });
                    }
                }
                fos.getFD().sync();
                fos.close();
                in.close();
                con.disconnect();
                break;
            } catch (IOException e) {
                // reprise automatique en cas de coupure réseau
                if (++attempts >= 5) throw e;
                have = part.exists() ? part.length() : 0;
                try { Thread.sleep(3000L * attempts); } catch (InterruptedException ie) { throw e; }
            }
        }
        if (size > 0 && part.length() != size) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new IOException("fichier incomplet, réessayez");
        }
        if (!part.renameTo(out)) throw new IOException("impossible d'enregistrer le fichier");
        return out;
    }

    // ------------------------------------------------------------------ installation

    public boolean canInstall() {
        if (Build.VERSION.SDK_INT >= 26) return ctx.getPackageManager().canRequestPackageInstalls();
        return true;
    }
}
