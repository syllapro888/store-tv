package com.monstore.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Reçoit le résultat d'une installation PackageInstaller */
public class InstallReceiver extends BroadcastReceiver {
    static final String EXTRA_PKG = "com.monstore.tv.PKG";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String pkg = intent.getStringExtra(EXTRA_PKG);
        if (pkg == null) pkg = "";

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Android demande la confirmation de l'utilisateur : on affiche l'écran système
            //noinspection deprecation
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    ctx.startActivity(confirm);
                    return;
                } catch (Exception ignored) {
                }
            }
            StoreManager.get(ctx).onInstallResult(pkg, false, "confirmation impossible");
            return;
        }

        boolean ok = status == PackageInstaller.STATUS_SUCCESS;
        String msg = null;
        if (!ok) {
            switch (status) {
                case PackageInstaller.STATUS_FAILURE_ABORTED:
                    msg = "installation annulée";
                    break;
                case PackageInstaller.STATUS_FAILURE_STORAGE:
                    msg = "espace de stockage insuffisant";
                    break;
                case PackageInstaller.STATUS_FAILURE_CONFLICT:
                    msg = "conflit avec la version installée (signature différente : désinstallez l'ancienne d'abord)";
                    break;
                case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                    msg = "application incompatible avec cette box";
                    break;
                case PackageInstaller.STATUS_FAILURE_INVALID:
                    msg = "fichier APK invalide";
                    break;
                case PackageInstaller.STATUS_FAILURE_BLOCKED:
                    msg = "installation bloquée par la box";
                    break;
                default:
                    String m = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    msg = m != null ? m : "échec de l'installation";
            }
        }
        StoreManager.get(ctx).onInstallResult(pkg, ok, msg);
    }
}
