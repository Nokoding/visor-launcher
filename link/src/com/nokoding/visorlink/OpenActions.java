package com.nokoding.visorlink;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/**
 * 1.4: OPEN APP on the TV. Uses the notification's own tap action while it is there, else the app's launcher entry.
 * Android blocks a background app from opening screens, so this needs "display over other apps". Without it a
 * notification is posted for the user to tap. NOT tried on a phone.
 */
final class OpenActions {
    private static final String CHANNEL = "open";
    private static final int NOTE_ID = 40;

    private OpenActions() {}

    /** @return ReplyRelay.OPENED, OPEN_TAP or OPEN_FAILED */
    static int open(Context c, Object tap, String pkg) {
        Intent launch = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch != null) launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent own = tap instanceof PendingIntent ? (PendingIntent) tap : null;
        if (own == null && launch == null) return ReplyRelay.OPEN_FAILED;
        boolean overlay = Settings.canDrawOverlays(c);
        boolean done = false;
        if (own != null) done = send(c, own);
        if (!done && launch != null) {
            try {
                c.startActivity(launch);
                done = true;
            } catch (RuntimeException ignored) {
                done = false;
            }
        }
        // without the permission Android may drop either call without an error, so the tap notification is the sure way
        if (overlay && done) return ReplyRelay.OPENED;
        PendingIntent show = own != null ? own : PendingIntent.getActivity(c, pkg.hashCode(), launch, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return post(c, show, pkg) ? ReplyRelay.OPEN_TAP : ReplyRelay.OPEN_FAILED;
    }

    @SuppressWarnings("deprecation")
    private static boolean send(Context c, PendingIntent p) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions o = ActivityOptions.makeBasic();
                o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                p.send(c, 0, null, null, null, null, o.toBundle());
            } else {
                p.send();
            }
            return true;
        } catch (PendingIntent.CanceledException | RuntimeException e) {
            return false;
        }
    }

    private static boolean post(Context c, PendingIntent p, String pkg) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || !nm.areNotificationsEnabled()) return false;
        String name = pkg;
        try {
            name = c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            // the package name will do
        }
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Open from TV", NotificationManager.IMPORTANCE_HIGH));
        nm.notify(NOTE_ID, new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_link).setContentTitle("Open " + name)
                .setContentText("Asked for on the TV. Tap to open.").setContentIntent(p).setAutoCancel(true).setTimeoutAfter(60_000L).build());
        return true;
    }

    /** The Android page where display over other apps is allowed for this app. */
    static void askOverlay(Context c) {
        try {
            c.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) {
            // no such page on this phone
        }
    }
}
