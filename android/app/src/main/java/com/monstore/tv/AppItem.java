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
