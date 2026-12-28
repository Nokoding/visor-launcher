package com.nokoding.visorlink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** 1.9: what happens when the TV asks for a Spotify sign in. Nothing here signs anything in. NOT tried on a phone. */
final class SpotNotice {
    private static final String CHANNEL = "spotify";
    private static final int ID = 41;

    private SpotNotice() {}

    /** From any thread: with Visor Link on screen it opens SPOTIFY, else a notification waits for a tap. */
    static void asked(Context context) {
        final Context app = context.getApplicationContext();
        SpotAsk.APP.arrived(SystemClock.elapsedRealtime());
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                MainActivity front = MainActivity.front();
                if (front != null) front.followAsk();
                else post(app);
            }
        });
    }

    private static void post(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || !nm.areNotificationsEnabled()) {
            LinkLog.add(c, "SPOTIFY: THE TV ASKED FOR A SIGN IN, NOTIFICATIONS ARE OFF");
            return;
        }
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Spotify sign in", NotificationManager.IMPORTANCE_HIGH));
        Intent open = new Intent(c, ShellActivity.class).putExtra(Updater.EXTRA_OPEN, "spotify").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        nm.notify(ID, new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_link).setContentTitle("Sign in to Spotify on your TV")
                .setContentText("Tap to continue.").setAutoCancel(true).setTimeoutAfter(SpotAsk.KEEP_MS)
                .setContentIntent(PendingIntent.getActivity(c, ID, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).build());
    }

    static void clear(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(ID);
    }
}
