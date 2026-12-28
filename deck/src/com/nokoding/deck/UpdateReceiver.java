package com.nokoding.deck;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 2.25: two jobs for the updater. (1) The PackageInstaller sends its answer to ACTION_STATUS (UpdateService makes that
 * PendingIntent with this class as the explicit target). (2) MY_PACKAGE_REPLACED arrives in the new process after an update:
 * if the updater started that install a moment ago, the home screen is started again.
 *
 * The restart is a backup. Android 10 and newer limit starting an activity from the background, and reports say this broadcast
 * does not always bring an app back. The reliable way is that the stock Google TV launcher is turned OFF, so Deck is the only
 * home app and Android starts it by itself. Docs: docs/updates.md.
 *
 * Declared in the manifest only between the VISOR_NET markers, so the public build does not have it. Not exported: only
 * Deck's own PendingIntent and the system's package broadcast reach it.
 */
public final class UpdateReceiver extends BroadcastReceiver {
    /** 2.58: the installer's answer for Spotify's TV app (private build). Set by whoever started that install. */
    static final String ACTION_SPOTIFY = "com.nokoding.deck.SPOTIFY_INSTALL";
    static volatile java.util.function.Consumer<Intent> spotify;

    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            if (intent == null) return;
            LinkKeep.entry(ctx, "UPDATE RECEIVER");   // 2.29: the LINK LOG notes why this process started
            String a = intent.getAction();
            if (ACTION_SPOTIFY.equals(a)) {
                java.util.function.Consumer<Intent> to = spotify;
                if (to != null) to.accept(intent);
                return;
            }
            UpdateService s = UpdateService.get(ctx);
            if (UpdateService.ACTION_STATUS.equals(a)) {
                s.onInstallStatus(intent);
            } else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
                if (s.afterReplaced()) {
                    Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .setClassName(ctx.getPackageName(), ctx.getPackageName() + ".HomeActivity")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(home);
                }
            }
        } catch (Throwable ignored) {
            // a receiver must never crash the process
        }
    }
}
