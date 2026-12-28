package com.nokoding.deck;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 2.58 PLAY ON THIS TV, the Android side of SpotTv: one for the whole process, so it goes on while Spotify or a store
 * covers the menu. Fixed package names and one fixed shell command only. Not run on a TV.
 */
final class SpotTvHost implements SpotTv.Host {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The application context only, so nothing leaks. */
    @android.annotation.SuppressLint("StaticFieldLeak")
    private static SpotTvHost one;

    static synchronized SpotTvHost get(Context c) {
        if (one == null) one = new SpotTvHost(c.getApplicationContext());
        return one;
    }

    private final Context app;
    final SpotTv machine = new SpotTv(this);
    private BroadcastReceiver added;
    private String front;
    private boolean deckHome, sound;
    private AtomicBoolean cancel = new AtomicBoolean();

    private SpotTvHost(Context c) {
        app = c;
        // a download a killed process left behind
        new Thread(() -> wipe(dir()), "deck-spot-clean").start();
    }

    @Override public long now() { return SystemClock.elapsedRealtime(); }

    @Override public void later(Runnable r, long ms) { MAIN.postDelayed(r, Math.max(1, ms)); }

    @Override public int app() {
        try {
            ApplicationInfo i = app.getPackageManager().getApplicationInfo(SpotTv.PKG, 0);
            return i.enabled ? SpotTv.ON : SpotTv.OFF;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return SpotTv.MISSING;
        }
    }

    @Override public void turnOn(SpotTv.Answer a) {
        new Thread(() -> {
            int result = SpotTv.NO_LINK;
            try {
                AdbAutoConnect.ensure(app);
                if (AdbBridges.get().connected()) result = AdbBridges.shell(SpotTv.ENABLE).isOk() ? SpotTv.TURNED : SpotTv.REFUSED;
            } catch (Throwable ignored) {
                // no link
            }
            final int r = result;
            MAIN.post(() -> a.said(r));
        }, "deck-spot-enable").start();
    }

    private boolean start(Intent i) {
        try {
            Context from = PsService.live != null ? PsService.live : app;
            from.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException refused) {
            return false;
        }
    }

    @Override public boolean open() {
        PsService s = PsService.live;
        front = s == null ? null : s.frontPackage();
        deckHome = HomeActivity.front != null;
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        sound = am != null && am.isMusicActive();
        Intent i = StoreFinder.launch(app, SpotTv.PKG);
        return i != null && start(i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
    }

    @Override public void devices(SpotTv.Listed l) { SpotTile.core(app).listOnce(l); }

    @Override public void move(String id, SpotTv.Moved m) { SpotTile.core(app).moveOnce(id, m); }

    @Override public boolean playing() { return SpotTile.core(app).playing(); }

    @Override public String[] boxNames() {
        String set = null;
        try {
            set = Settings.Global.getString(app.getContentResolver(), Settings.Global.DEVICE_NAME);
        } catch (RuntimeException ignored) {
            // the model is left
        }
        return new String[]{set == null ? "" : set, Build.MODEL};
    }

    @Override public void goBack() {
        PsService s = PsService.live;
        if (s == null) {
            say("PRESS HOME TO GO BACK TO VISOR");
            return;
        }
        // only while Spotify is still what is on screen: never pull away from something opened since
        if (!SpotTv.PKG.equals(s.frontPackage())) return;
        String self = app.getPackageName(), to = SpotTv.backTo(front, deckHome, sound, self);
        if (to.isEmpty()) return;
        Intent i = to.equals(self) ? null : StoreFinder.launch(app, to);
        if (i == null) i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setClassName(self, self + ".HomeActivity");
        else i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        start(i);
    }

    @Override public void stores(SpotTv.Found f) {
        new Thread(() -> {
            final List<StoreList.Store> found = StoreFinder.find(app, SpotTv.PKG);
            MAIN.post(() -> f.stores(found));
        }, "deck-spot-stores").start();
    }

    @Override public boolean openStore(StoreList.Store s) {
        Intent i = s.cls.isEmpty() ? StoreFinder.launch(app, s.pkg) : StoreFinder.market(SpotTv.PKG).setClassName(s.pkg, s.cls);
        return i != null && start(i);
    }

    @Override public boolean mayInstall() {
        try {
            return app.getPackageManager().canRequestPackageInstalls();
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override public boolean openAllow() {
        Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.getPackageName()));
        return app.getPackageManager().resolveActivity(i, 0) != null && start(i);
    }

    @Override public void remove() { start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + SpotTv.PKG))); }

    @Override public void watchInstall(boolean on) {
        if (on == (added != null)) return;
        try {
            if (!on) {
                app.unregisterReceiver(added);
                added = null;
                return;
            }
            added = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    Uri u = i.getData();
                    if (u != null && SpotTv.PKG.equals(u.getSchemeSpecificPart())) machine.arrived();
                }
            };
            IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
            f.addDataScheme("package");
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(added, f, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(added, f);
        } catch (RuntimeException e) {
            added = null;
        }
    }

    // ------------------------------------------------------------------ INSTALL IT FOR ME

    private File dir() { return new File(app.getCacheDir(), "spotget"); }

    private static void wipe(File d) {
        File[] f = d.listFiles();
        if (f != null) for (File x : f) { if (x.isDirectory()) wipe(x); else x.delete(); }
        d.delete();
    }

    private static SpotGet.Info info(PackageInfo p) {
        if (p == null || p.signingInfo == null) return null;
        Signature[] s = p.signingInfo.getApkContentsSigners();
        List<byte[]> certs = new ArrayList<>();
        if (s != null) for (Signature x : s) certs.add(x.toByteArray());
        return new SpotGet.Info(p.packageName, p.versionName, certs, p.signingInfo.hasMultipleSigners());
    }

    @Override public void cancelInstall() { cancel.set(true); }

    @Override public void install(SpotTv.Install w) {
        cancel = new AtomicBoolean();
        final AtomicBoolean stop = cancel;
        new Thread(() -> {
            // a folder of its own, so a cancelled download can never touch the next one
            final File d = new File(dir(), String.valueOf(System.nanoTime()));
            SpotGet.Result r = null;
            int why;
            try {
                d.mkdirs();
                SpotGet.Box box = new SpotGet.Box(Build.SUPPORTED_ABIS, app.getResources().getDisplayMetrics().densityDpi,
                        Locale.getDefault().getLanguage());
                r = SpotGet.run(SpotGet.SOURCES, SpotGet.HTTPS,
                        f -> info(app.getPackageManager().getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNING_CERTIFICATES)),
                        box, d, () -> new StatFs(d.getPath()).getAvailableBytes(), new SpotGet.Progress() {
                            private long told;

                            @Override public void at(long got, long total) {
                                if (now() - told < 400) return;
                                told = now();
                                int pct = total > 0 ? (int) (got * 100 / total) : -1;
                                MAIN.post(() -> w.downloading(pct, (int) (got >> 20)));
                            }

                            @Override public void another() { MAIN.post(w::another); }

                            @Override public void checking() { MAIN.post(w::checking); }
                        }, stop, SpotGet.MIN, SpotGet.MAX, SpotGet.CERT);
                why = r.why;
                if (why == SpotGet.OK && !stop.get()) {
                    final SpotGet.Result got = r;
                    UpdateReceiver.spotify = in -> status(in, w, got);
                    MAIN.post(w::installing);
                    UpdateService.commitApks(app, SpotTv.PKG, got.apks, UpdateReceiver.ACTION_SPOTIFY);
                    return;
                }
                if (stop.get()) why = SpotGet.CANCELLED;
            } catch (Throwable t) {
                why = SpotGet.INSTALL_FAILED;
            } finally {
                // the installer has its own copy by now
                wipe(d);
            }
            log(r, why);
            final int end = why;
            MAIN.post(() -> w.done(end));
        }, "deck-spot-get").start();
    }

    /** The installer's answer, on the main thread. */
    private void status(Intent in, SpotTv.Install w, SpotGet.Result got) {
        int st = in.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent ask = UpdateService.confirmIntent(in);
            if (ask == null || !start(ask)) w.done(SpotGet.INSTALL_FAILED);
            return;
        }
        int why = st == PackageInstaller.STATUS_SUCCESS ? SpotGet.OK
                : st == PackageInstaller.STATUS_FAILURE_ABORTED ? SpotGet.ABORTED
                : st == PackageInstaller.STATUS_FAILURE_STORAGE ? SpotGet.NO_SPACE : SpotGet.INSTALL_FAILED;
        if (why == SpotGet.OK) {
            SpotGet.Info installed = null;
            try {
                installed = info(app.getPackageManager().getPackageInfo(SpotTv.PKG, PackageManager.GET_SIGNING_CERTIFICATES));
            } catch (PackageManager.NameNotFoundException ignored) {
                // then it is not there
            }
            if (!SpotGet.spotify(installed)) why = SpotGet.WRONG_INSTALLED;
        }
        UpdateReceiver.spotify = null;
        log(got, why);
        w.done(why);
    }

    /** Source, version, size, result. Nothing else. */
    private void log(SpotGet.Result r, int why) {
        String source = r == null || r.source.isEmpty() ? "NO SOURCE" : r.source;
        String version = r == null || r.version.isEmpty() ? "UNKNOWN" : r.version;
        long mb = r == null ? 0 : r.size >> 20;
        LinkLog.get(app).add(LinkLogFmt.K_NOTE, "SPOTIFY INSTALL: " + source + ", VERSION " + version + ", " + mb + " MB, "
                + (why == SpotGet.OK ? "INSTALLED" : why == SpotGet.CANCELLED ? "CANCELLED" : SpotGet.words(why)));
    }

    @Override public void say(String words) {
        try {
            Toast.makeText(app, words, Toast.LENGTH_LONG).show();
        } catch (RuntimeException ignored) {
            // the tile still says it
        }
    }

    @Override public void changed() { SpotTile.changedElsewhere(); }
}
