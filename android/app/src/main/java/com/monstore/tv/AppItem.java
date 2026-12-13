package com.monstore.tv;

/** Une application du catalogue + son état sur cette box */
public class AppItem {
    public enum State { NOT_INSTALLED, UPDATE, INSTALLED, QUEUED, DOWNLOADING, INSTALLING, ERROR }

    public String pkg;
    public String name;
    public String description = "";
    public long versionCode;
    public String versionName = "";
    public long size;
    public String url;
    public String icon = "";
    public boolean isStoreSelf;

    /** Une version téléchargeable de l'application */
    public static class Version {
        public long versionCode;
        public String versionName = "";
        public long size;
        public String url;
        public long updated; // date (secondes)
    }

    /** Versions disponibles, de la plus récente à la plus ancienne (au moins la dernière) */
    public final java.util.List<Version> versions = new java.util.ArrayList<>();

    /** Version choisie pour le prochain téléchargement (null = la plus récente) */
    public Version target;

    public String dlUrl() { return target != null ? target.url : url; }
    public long dlSize() { return target != null ? target.size : size; }
    public long dlVersionCode() { return target != null ? target.versionCode : versionCode; }
    public String dlVersionName() { return target != null ? target.versionName : versionName; }

    /** Nom de la version installée (ex. « 3.2 ») */
    public String versionNameInstalled(StoreManager store) {
        Version v = installedEntry();
        if (v != null) return v.versionName;
        String n = store.getInstalledVersionName(pkg);
        return n != null ? n : String.valueOf(installedVersion);
    }

    /** Version installée sur la box, si elle figure dans la liste */
    public Version installedEntry() {
        for (Version v : versions) if (v.versionCode == installedVersion) return v;
        return null;
    }

    // état local
    public long installedVersion = -1;
    public State state = State.NOT_INSTALLED;
    public int progress;
    public String error;

    public boolean isInstalled() { return installedVersion >= 0; }

    public boolean hasUpdate() { return isInstalled() && versionCode > installedVersion; }

    /** Recalcule l'état quand aucune opération n'est en cours */
    public void refreshIdleState() {
        if (state == State.QUEUED || state == State.DOWNLOADING || state == State.INSTALLING) return;
        if (!isInstalled()) state = State.NOT_INSTALLED;
        else if (hasUpdate()) state = State.UPDATE;
        else state = State.INSTALLED;
    }

    public boolean isBusy() {
        return state == State.QUEUED || state == State.DOWNLOADING || state == State.INSTALLING;
    }
}
