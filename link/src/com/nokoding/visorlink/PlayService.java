package com.nokoding.visorlink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * 1.13 PLAY ON TV: keeps Visor Link alive while the TV reads a video from this phone, so the phone can be used or locked.
 * A foreground service with a notification that has STOP, a Wi-Fi lock and a partial wake lock. The server itself is in
 * PlaySession's job, which also ends it (STOP, ten quiet minutes, a new video). NOT tried on a phone.
 */
public final class PlayService extends Service {
    private static final String STOP = "com.nokoding.visorlink.PLAY_STOP", CHANNEL = "play";
    private static final int ID = 7113;
    /** The wake lock is taken for this long and renewed every minute, so it can never be left on. */
    private static final long AWAKE_MS = 3 * 60_000, RENEW_MS = 60_000;

    private static PlayService live;

    private final Handler main = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wake;
    /** A stop with an older number leaves a newer start standing. */
    private int lastStart;
    private WifiManager.WifiLock wifi;
    private final Runnable renew = new Runnable() {
        @Override public void run() {
            if (wake != null) wake.acquire(AWAKE_MS);
            main.postDelayed(this, RENEW_MS);
        }
    };

    /** Called while a screen of ours is in front (Android 12 and later ask for that). False when Android refused. */
    static boolean start(Context c) {
        try {
            c.startForegroundService(new Intent(c, PlayService.class));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Stops the service when nothing needs it any more, else brings the notification up to date. */
    static void refresh() {
        PlayService s = live;
        if (s == null) return; // not up yet: onStartCommand looks for itself
        PlayJob job = PlaySession.APP.active();
        if (job == null || !job.serving()) s.end();
        else s.post(job);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        live = this;
        lastStart = startId;
        PlayJob job = PlaySession.APP.active();
        // a service started as foreground has to say so, even when it ends at once
        post(job);
        if (intent != null && STOP.equals(intent.getAction())) PlaySession.APP.stopVideo(this);
        if (job == null || !job.serving()) end();
        else hold();
        return START_NOT_STICKY;
    }

    private void post(PlayJob job) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Play on TV", NotificationManager.IMPORTANCE_LOW));
        int frozen = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getActivity(this, 1, new Intent(this, PlayActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), frozen);
        PendingIntent stop = PendingIntent.getService(this, 2, new Intent(this, PlayService.class).setAction(STOP), frozen);
        Notification.Builder plain = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_link).setContentTitle("Sending a video to the TV");
        Notification.Builder b = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_link).setContentTitle("Sending a video to the TV")
                .setContentText(job == null ? "" : job.title).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(plain.build())
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_link), "STOP", stop).build());
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(ID, b.build());
        } catch (RuntimeException refused) {
            PlaySession.APP.stop();
        }
    }

    @SuppressWarnings("deprecation") // Android 14 turns the old high performance mode into its low latency one by itself
    private void hold() {
        if (wake != null) return;
        try {
            wake = ((PowerManager) getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "visorlink:play");
            wake.setReferenceCounted(false);
            renew.run();
            wifi = ((WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE))
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "visorlink-play");
            wifi.setReferenceCounted(false);
            wifi.acquire();
        } catch (RuntimeException ignored) {
            // the video still goes out while the phone is awake
        }
    }

    private void let() {
        main.removeCallbacks(renew);
        try {
            if (wake != null && wake.isHeld()) wake.release();
            if (wifi != null && wifi.isHeld()) wifi.release();
        } catch (RuntimeException ignored) {
            // already released
        }
        wake = null;
        wifi = null;
    }

    private void end() {
        live = null;
        let();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf(lastStart);
    }

    @Override
    public void onDestroy() {
        let();
        if (live == this) {
            live = null; // Android took it away: the server goes with it
            PlayJob job = PlaySession.APP.active();
            if (job != null && job.serving()) PlaySession.APP.stop();
        }
        super.onDestroy();
    }
}
