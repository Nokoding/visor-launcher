package com.nokoding.deck;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * 2.29 LINK KEEP ALIVE: a quiet foreground service whose only job is to keep Deck's process at a higher priority while the phone
 * receiver runs, so Android does not freeze or kill it when the box has been idle for hours. The receiver itself lives in LinkKeep and
 * NoteServer, not here. Started by LinkKeep when PHONE LINK and LINK KEEP ALIVE are both on, stopped when either goes off.
 *
 * The notification is the lowest importance (no sound, no pop up, no status bar icon). On Android TV it only shows in the notification
 * panel, and Deck's own notification listener ignores Deck's own notifications. If Android refuses the start (a foreground service may not
 * start from the background in some states) LinkKeep logs it and the receiver keeps running without the service.
 *
 * Declared only between the VISOR_NET markers of the manifest, so the public build does not have it. Docs: docs/link-keepalive.md.
 */
public final class LinkKeepService extends Service {
    static final int NOTE_ID = 2290;
    static final String CHANNEL = "deck_link";

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            LinkLog.processStart(this, "LINK KEEP SERVICE");
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Phone link", NotificationManager.IMPORTANCE_MIN);
                ch.setDescription("Keeps the phone link running while the TV is idle");
                ch.setShowBadge(false);
                ch.enableVibration(false);
                ch.setSound(null, null);
                nm.createNotificationChannel(ch);
            }
            Notification n = new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.ic_deck)
                    .setContentTitle("Visor phone link")
                    .setContentText("Listening for notes from your phone")
                    .setOngoing(true)
                    .setShowWhen(false)
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .build();
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTE_ID, n);
            LinkKeep.get(this).serviceUp(true);
            LinkLog.get(this).add(LinkLogFmt.K_LOCK, "KEEP ALIVE SERVICE IS UP (FOREGROUND, QUIET NOTIFICATION)");
        } catch (Throwable t) {
            LinkLog.get(this).add(LinkLogFmt.K_LOCK, "KEEP ALIVE SERVICE COULD NOT GO FOREGROUND: " + t.getClass().getSimpleName());
            LinkKeep.get(this).serviceUp(false);
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        LinkKeep.get(this).request(intent == null ? "keep alive service restarted by Android" : "keep alive service started");
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        try {
            LinkKeep.get(this).serviceUp(false);
            LinkLog.get(this).add(LinkLogFmt.K_LOCK, "KEEP ALIVE SERVICE STOPPED");
        } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
