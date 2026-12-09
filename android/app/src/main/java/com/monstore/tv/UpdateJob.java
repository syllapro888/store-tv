package com.monstore.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

/** Vérifie en arrière-plan s'il y a des mises à jour et affiche une notification */
public class UpdateJob extends JobService {
    private static final int JOB_ID = 4201;
    private static final int NOTIF_ID = 4202;
    private static final String CHANNEL = "updates";

    static void schedule(Context ctx) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == JOB_ID) return;
        JobInfo info = new JobInfo.Builder(JOB_ID, new ComponentName(ctx, UpdateJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(Config.CHECK_INTERVAL_HOURS * 3600L * 1000L)
                .setPersisted(true)
                .build();
        try { js.schedule(info); } catch (Exception ignored) { }
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(new Runnable() {
            @Override public void run() {
                try { check(getApplicationContext()); } catch (Exception ignored) { }
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return true; }

    private static long installed(PackageManager pm, String pkg) {
        try {
            PackageInfo pi = pm.getPackageInfo(pkg, 0);
            if (Build.VERSION.SDK_INT >= 28) return pi.getLongVersionCode();
            //noinspection deprecation
            return pi.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    static void check(Context ctx) throws Exception {
        Catalog c = Catalog.fetch(ctx);
        if (c.offline) return;
        PackageManager pm = ctx.getPackageManager();
        StringBuilder names = new StringBuilder();
        int count = 0;
        if (c.store != null && c.store.versionCode > installed(pm, ctx.getPackageName())) {
            count++;
            names.append(c.name.isEmpty() ? "Store" : c.name);
        }
        for (AppItem a : c.apps) {
            long v = installed(pm, a.pkg);
            if (v >= 0 && a.versionCode > v) {
                count++;
                if (names.length() > 0) names.append(", ");
                names.append(a.name);
            }
        }
        SharedPreferences p = ctx.getSharedPreferences("store", Context.MODE_PRIVATE);
        String key = names.toString();
        if (count == 0 || key.equals(p.getString("lastNotified", ""))) return;
        p.edit().putString("lastNotified", key).apply();
        notify(ctx, count, key);
    }

    private static void notify(Context ctx, int count, String names) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Mises à jour", NotificationManager.IMPORTANCE_DEFAULT));
            b = new Notification.Builder(ctx, CHANNEL);
        } else {
            //noinspection deprecation
            b = new Notification.Builder(ctx);
        }
        Intent open = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        b.setSmallIcon(ctx.getApplicationInfo().icon)
                .setContentTitle(count == 1 ? "1 mise à jour disponible" : count + " mises à jour disponibles")
                .setContentText(names)
                .setContentIntent(PendingIntent.getActivity(ctx, 0, open, flags))
                .setAutoCancel(true);
        try { nm.notify(NOTIF_ID, b.build()); } catch (SecurityException ignored) { }
    }
}
