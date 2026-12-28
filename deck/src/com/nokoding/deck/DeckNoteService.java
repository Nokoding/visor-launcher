package com.nokoding.deck;

import android.content.ComponentName;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * 2.23: reads the notifications of every app on the TV box. The user grants it once over adb:
 * adb shell cmd notification allow_listener com.nokoding.deck/com.nokoding.deck.DeckNoteService
 * Without that grant Android never binds it and nothing happens. Only the system can bind it
 * (BIND_NOTIFICATION_LISTENER_SERVICE).
 *
 * 2.29: this service no longer owns the LAN receiver for Visor Link. LinkKeep does, so the receiver also starts after a boot or an update
 * without waiting for this service, and a disconnect of the listener no longer takes the receiver down. When the system connects this
 * service it asks LinkKeep to look at PHONE LINK and LINK KEEP ALIVE, and when the system drops it Deck asks Android to bind it again
 * (requestRebind), because a listener that stays unbound reads no TV notifications.
 */
public final class DeckNoteService extends NotificationListenerService {
    /** Set while the system has this service bound. */
    static volatile DeckNoteService live;

    @Override
    public void onCreate() {
        super.onCreate();
        try { LinkLog.processStart(this, "NOTIFICATION LISTENER"); } catch (Throwable ignored) {}
    }

    @Override
    public void onListenerConnected() {
        try {
            live = this;
            NoteHub.get(this).listenerUp = true;
            LinkLog.get(this).add(LinkLogFmt.K_PROC, "NOTIFICATION LISTENER CONNECTED");
            LinkKeep.get(this).request("notification listener connected");
            MusicHub.get(this).start();   // 2.49: what was paused when is known from now on
        } catch (Throwable ignored) {}
    }

    @Override
    public void onListenerDisconnected() {
        try {
            NoteHub.get(this).listenerUp = false;
            if (live == this) live = null;
            LinkLog.get(this).add(LinkLogFmt.K_PROC, "NOTIFICATION LISTENER DISCONNECTED, ASKING ANDROID TO BIND IT AGAIN");
            requestRebind(new ComponentName(this, DeckNoteService.class));
        } catch (Throwable ignored) {}
    }

    @Override
    public void onDestroy() {
        if (live == this) live = null;
        super.onDestroy();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn != null) NoteSource.handle(this, sbn);
        } catch (Throwable ignored) {
            // a bad notification must never take the service down
        }
    }
}
