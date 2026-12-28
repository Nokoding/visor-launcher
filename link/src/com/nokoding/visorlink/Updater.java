package com.nokoding.visorlink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 1.3 self update, check the public releases on GitHub, notify, download,
 * check the SHA-256, the package, the version and the signer, then hand the file to Android's package installer. The installed
 * APK and one older one are kept. The rules are in ReleasePick, KeepApks and UpdateNet (JVM tests). NOT tried on a phone.
 */
final class Updater {
    static final String ACTION_INSTALL = "com.nokoding.visorlink.INSTALL_STATUS";
    static final String EXTRA_OPEN = "open";
    private static final String CHANNEL = "updates";
    private static final int NOTE_ID = 7, JOB_ID = 41;

    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler UI = new Handler(Looper.getMainLooper());

    /** What the UPDATES screen shows. Written on the worker, read on the main thread. */
    static volatile String status = "";
    static volatile boolean busy, failed;
    static Runnable listener;
    /** 1.9: for the one big button. UpdateLines' states, the download's percent, and Android's confirm screen. */
    static volatile int phase = UpdateLines.IDLE, percent;
    private static volatile Intent confirmAgain;

    private Updater() {}

    private static void say(String s, boolean isBusy, boolean isFailed) {
        status = s;
        busy = isBusy;
        failed = isFailed;
        UI.post(new Runnable() {
            @Override public void run() {
                if (listener != null) listener.run();
            }
        });
    }

    private static void step(int to, String says, boolean isBusy, boolean isFailed) {
        phase = to;
        say(says, isBusy, isFailed);
    }

    static UpdateLines lines(Context c) {
        SharedPreferences sp = Prefs.of(c);
        return new UpdateLines(installedName(c), available(c), sp.getInt(Prefs.K_UP_BEHIND, 1), phase, percent,
                sp.getLong(Prefs.K_UP_OK, 0), sp.getLong(Prefs.K_UP_TRY, 0), System.currentTimeMillis());
    }

    /** The INSTALL button while Android waits for a yes: show its screen again. */
    static void confirm(Context c) {
        Intent i = confirmAgain;
        if (i == null) return;
        try {
            c.startActivity(i);
        } catch (RuntimeException ignored) {
            // the notification is the other way in
        }
    }

    // ------------------------------------------------------------------ installed

    private static PackageInfo mine(Context c, int flags) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), flags);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    static String installedName(Context c) {
        String v = mine(c, 0).versionName;
        return v == null ? "?" : v;
    }

    static long installedCode(Context c) {
        return mine(c, 0).getLongVersionCode();
    }

    /** The version found by the last check when it is newer than this one, else "". */
    static String available(Context c) {
        SharedPreferences sp = Prefs.of(c);
        ReleasePick.Pick p = new ReleasePick.Pick();
        p.version = sp.getString(Prefs.K_UP_VERSION, "");
        return !p.version.isEmpty() && ReleasePick.isNewer(p, installedName(c)) ? p.version : "";
    }

    // ------------------------------------------------------------------ schedule

    /** A periodic job while AUTO CHECK is on. ReleasePick.due keeps it to one check a day, or one an hour. */
    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        if (!Prefs.autoCheck(Prefs.of(c))) {
            js.cancel(JOB_ID);
            return;
        }
        boolean hourly = Prefs.checkHourly(Prefs.of(c));
        long every = (hourly ? 1 : 6) * ReleasePick.HOUR_MS;
        JobInfo old = js.getPendingJob(JOB_ID);
        if (old != null && old.getIntervalMillis() == every) return;
        js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdateJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(every, hourly ? every / 4 : every)
                .build());
    }

    /** Runs the automatic check when it is due. done may be null. */
    static void autoCheck(Context c, final Runnable done) {
        final Context app = c.getApplicationContext();
        WORK.execute(new Runnable() {
            @Override public void run() {
                SharedPreferences sp = Prefs.of(app);
                if (ReleasePick.due(Prefs.autoCheck(sp), Prefs.checkHourly(sp), sp.getLong(Prefs.K_UP_OK, 0), sp.getLong(Prefs.K_UP_TRY, 0), System.currentTimeMillis())) {
                    check(app);
                    if (phase == UpdateLines.IDLE) say(status, false, failed);
                }
                if (done != null) UI.post(done);
            }
        });
    }

    static void checkNow(Context c) {
        if (busy) return;
        final Context app = c.getApplicationContext();
        step(UpdateLines.CHECKING, "CHECKING...", true, false);
        WORK.execute(new Runnable() {
            @Override public void run() {
                check(app);
                step(UpdateLines.IDLE, status, false, failed);
            }
        });
    }

    // ------------------------------------------------------------------ check

    /** On the worker. Returns the newest release when it can be installed over this one, else null. */
    private static ReleasePick.Pick check(Context c) {
        SharedPreferences sp = Prefs.of(c);
        sp.edit().putLong(Prefs.K_UP_TRY, System.currentTimeMillis()).apply();
        try {
            say("CHECKING...", true, false);
            UpdateNet net = new UpdateNet(UpdateNet.GITHUB, "Visor-Link-Updater");
            ReleasePick.Pick best = null;
            HashSet<String> skipped = new HashSet<String>();
            for (int page = 1; page <= ReleasePick.MAX_PAGES; page++) {
                UpdateNet.Result r = net.getText(ReleasePick.pageUrl(page), ReleasePick.MAX_JSON);
                int n = r.ok ? ReleasePick.count(r.body) : -1;
                if (n < 0) {
                    String why = r.ok ? UpdateNet.BAD_ANSWER : r.error;
                    LinkLog.add(c, "UPDATE CHECK FAILED: " + why);
                    say(why, false, true);
                    return null;
                }
                best = ReleasePick.newest(r.body, best);
                ReleasePick.newerThan(r.body, installedName(c), skipped);
                if (n < ReleasePick.PER_PAGE) break;
            }
            sp.edit().putLong(Prefs.K_UP_OK, System.currentTimeMillis()).apply();
            if (!ReleasePick.isNewer(best, installedName(c))) {
                sp.edit().remove(Prefs.K_UP_VERSION).apply();
                LinkLog.add(c, "UPDATE CHECK: UP TO DATE");
                say("UP TO DATE", false, false);
                return null;
            }
            if (best.sha256.isEmpty() && !best.sumsUrl.isEmpty()) {
                UpdateNet.Result sums = net.getFile(best.sumsUrl, ReleasePick.MAX_SUMS);
                if (sums.ok) best.sha256 = ReleasePick.sha256(sums.body, ReleasePick.assetName(best.version));
            }
            sp.edit().putString(Prefs.K_UP_VERSION, best.version).putLong(Prefs.K_UP_SIZE, best.size)
                    .putString(Prefs.K_UP_DATE, best.published).putString(Prefs.K_UP_NOTES, best.notes).putInt(Prefs.K_UP_BEHIND, skipped.size()).apply();
            LinkLog.add(c, "UPDATE CHECK: " + best.version + " IS OUT");
            say("", false, false);
            if (!best.version.equals(sp.getString(Prefs.K_UP_TOLD, ""))) {
                Intent open = new Intent(c, ShellActivity.class).putExtra(EXTRA_OPEN, "updates").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (notify(c, "Visor Link update", UpdateLines.notice(installedName(c), best.version), open)) {
                    sp.edit().putString(Prefs.K_UP_TOLD, best.version).apply();
                }
            }
            return best;
        } catch (RuntimeException e) {
            say("THE CHECK FAILED.", false, true);
            return null;
        }
    }

    /** False when Android does not let this app post notifications. */
    private static boolean notify(Context c, String title, String text, Intent open) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || !nm.areNotificationsEnabled()) return false;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        nm.notify(NOTE_ID, new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_link).setContentTitle(title)
                .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(pi).setAutoCancel(true).build());
        return true;
    }

    // ------------------------------------------------------------------ download and install

    private static File dir(Context c) {
        File d = c.getExternalFilesDir("update");
        return d != null ? d : new File(c.getFilesDir(), "update");
    }

    static boolean canInstall(Context c) {
        return c.getPackageManager().canRequestPackageInstalls();
    }

    static void downloadAndInstall(Context c) {
        if (busy) return;
        final Context app = c.getApplicationContext();
        percent = 0;
        step(UpdateLines.CHECKING, "CHECKING...", true, false);
        WORK.execute(new Runnable() {
            @Override public void run() {
                ReleasePick.Pick p = check(app);
                if (p == null) {
                    step(UpdateLines.IDLE, status, false, failed);
                    return;
                }
                File apk = new File(app.getCacheDir(), "visor-link-update.apk");
                try {
                    String why = download(app, p, apk);
                    if (why == null) {
                        keepInstalled(app);
                        step(UpdateLines.INSTALLING, "INSTALLING. ANDROID MAY ASK YOU TO CONFIRM.", true, false);
                        install(app, apk);
                    } else {
                        LinkLog.add(app, "UPDATE FAILED: " + why);
                        step(UpdateLines.IDLE, why, false, true);
                    }
                } catch (IOException | RuntimeException e) {
                    LinkLog.add(app, "UPDATE FAILED: COULD NOT INSTALL");
                    step(UpdateLines.IDLE, "COULD NOT START THE INSTALL.", false, true);
                } finally {
                    if (apk.exists() && !apk.delete()) apk.deleteOnExit();
                }
            }
        });
    }

    /** Null when the file is downloaded and passed every check. */
    private static String download(Context c, ReleasePick.Pick p, File apk) {
        if (p.sha256.isEmpty()) return "NO CHECKSUM WAS FOUND FOR THIS FILE. NOT INSTALLED.";
        step(UpdateLines.DOWNLOADING, "", true, false);
        UpdateNet.Result r = new UpdateNet(UpdateNet.GITHUB, "Visor-Link-Updater")
                .download(p.url, apk, ReleasePick.MAX_APK_BYTES, p.size, new UpdateNet.Progress() {
                    @Override public void on(long done, long total) {
                        int now = total > 0 ? (int) (done * 100 / total) : 0;
                        if (now != percent) {
                            percent = now;
                            say("", true, false);
                        }
                    }
                });
        if (!r.ok) return r.error;
        if (!r.sha256.equals(p.sha256)) return UpdateNet.SHA_BAD;
        PackageInfo got = c.getPackageManager().getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (got == null) return null; // Android decides at install time
        if (!c.getPackageName().equals(got.packageName)) return "THE FILE IS NOT VISOR LINK.";
        if (got.getLongVersionCode() <= installedCode(c)) return "THE FILE IS NOT NEWER THAN THIS VERSION.";
        PackageInfo me = mine(c, PackageManager.GET_SIGNING_CERTIFICATES);
        if (got.signingInfo != null && me.signingInfo != null) {
            Signature[] a = got.signingInfo.getApkContentsSigners(), b = me.signingInfo.getApkContentsSigners();
            if (a != null && b != null && !new HashSet<Signature>(Arrays.asList(a)).equals(new HashSet<Signature>(Arrays.asList(b)))) {
                return "THE FILE IS NOT SIGNED WITH THE SAME KEY. NOT INSTALLED.";
            }
        }
        return null;
    }

    private static void install(Context c, File apk) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, apk.length())) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            }
            // Mutable: the installer adds the status to this intent. The target is named, so nothing else can catch it.
            Intent back = new Intent(c, UpdateReceiver.class).setAction(ACTION_INSTALL);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(c, id, back, flags).getIntentSender());
        }
    }

    /** The installer's answer, from UpdateReceiver. */
    @SuppressWarnings("deprecation")
    static void installAnswer(Context c, Intent in) {
        int st = in.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = in.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm == null) return;
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            notify(c, "CONFIRM THE UPDATE", "TAP TO INSTALL VISOR LINK", confirm); // in case the screen may not open from here
            try {
                c.startActivity(confirm);
            } catch (RuntimeException ignored) {
                // the notification is the other way in
            }
            confirmAgain = confirm;
            step(UpdateLines.CONFIRM, "CONFIRM THE UPDATE ON THE ANDROID SCREEN.", false, false);
        } else if (st == PackageInstaller.STATUS_SUCCESS) {
            step(UpdateLines.IDLE, "INSTALLED", false, false);
        } else {
            LinkLog.add(c, "UPDATE FAILED: INSTALLER STATUS " + st);
            step(UpdateLines.IDLE, st == PackageInstaller.STATUS_FAILURE_ABORTED ? "THE INSTALL WAS CANCELLED."
                    : st == PackageInstaller.STATUS_FAILURE_STORAGE ? "NOT ENOUGH SPACE TO INSTALL."
                    : "ANDROID REFUSED THE INSTALL (" + st + ").", false, true);
        }
    }

    // ------------------------------------------------------------------ kept APKs

    /** Copies the installed APK next to at most one older one. */
    static void keep(Context c) {
        final Context app = c.getApplicationContext();
        WORK.execute(new Runnable() {
            @Override public void run() { keepInstalled(app); }
        });
    }

    private static void keepInstalled(Context c) {
        try {
            File d = dir(c);
            if (!d.isDirectory() && !d.mkdirs()) return;
            long code = installedCode(c);
            File target = new File(d, KeepApks.name(installedName(c), code));
            File source = new File(c.getApplicationInfo().sourceDir);
            if (!target.exists() || target.length() != source.length()) {
                File part = new File(target.getPath() + ".part");
                Files.copy(source.toPath(), part.toPath(), StandardCopyOption.REPLACE_EXISTING);
                Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            for (String old : KeepApks.delete(d.list(), code)) Files.deleteIfExists(new File(d, old).toPath());
        } catch (IOException | RuntimeException ignored) {
            // keeping a copy never blocks anything
        }
    }

    /** The version of the kept older APK, or "". */
    static String previous(Context c) {
        return KeepApks.version(KeepApks.previous(dir(c).list(), installedCode(c)));
    }

    /**
     * Copies the kept older APK to the phone's Downloads folder, so it survives an uninstall (Android will not install an older
     * version over a newer one). Android 10 and newer. Returns the line to show.
     */
    static String savePrevious(Context c) {
        String file = KeepApks.previous(dir(c).list(), installedCode(c));
        if (file.isEmpty()) return "NO OLDER APK IS KEPT YET.";
        if (Build.VERSION.SDK_INT < 29) return "THIS NEEDS ANDROID 10 OR NEWER.";
        Uri uri = null;
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, file);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) return "COULD NOT SAVE THE FILE.";
            try (OutputStream out = c.getContentResolver().openOutputStream(uri)) {
                if (out == null) return "COULD NOT SAVE THE FILE.";
                Files.copy(new File(dir(c), file).toPath(), out);
            }
            return "SAVED TO DOWNLOADS: " + file;
        } catch (IOException | RuntimeException e) {
            if (uri != null) c.getContentResolver().delete(uri, null, null);
            return "COULD NOT SAVE THE FILE.";
        }
    }
}
