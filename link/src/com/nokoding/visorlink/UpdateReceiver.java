package com.nokoding.visorlink;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.service.notification.NotificationListenerService;

/** 1.3: the installer's answer, and the restart of the listener after an update replaced the app. Not exported. */
public class UpdateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (intent == null) return;
        if (Updater.ACTION_INSTALL.equals(intent.getAction())) {
            Updater.installAnswer(c, intent);
        } else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            try {
                NotificationListenerService.requestRebind(new ComponentName(c, LinkService.class));
            } catch (RuntimeException ignored) {
                // no notification access yet
            }
            Updater.schedule(c);
            Updater.keep(c);
        }
    }
}
