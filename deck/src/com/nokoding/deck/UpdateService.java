package com.nokoding.deck;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 2.25 self update from GitHub. A plain class, not an Android Service: the work runs on one background thread of Deck's
 * own process, and Deck is the home screen, so the process is there anyway. Docs: docs/updates.md.
 *
 * The flow: check (one request to the GitHub releases API, 8 second timeouts), download the APK to private storage
 * (20 MB cap), compare its SHA-256 with the line in the release notes, look at the file with PackageManager (right package,
 * newer, same signing key), then install it with a PackageInstaller session that asks for USER_ACTION_NOT_REQUIRED. When
 * Android wants a confirmation anyway, the confirm screen is started. UpdateReceiver gets the answer, and also starts the home
 * screen again after the new version replaced this one.
 *
 * It never installs while a game or video is in front. An install starts by itself only when AUTO INSTALL is on and Deck home
 * or the screensaver is showing. Otherwise an UPDATE READY card is posted once Deck home or the screensaver shows, and OK or
 * Cross on it (or INSTALL NOW in Setup) installs.
 *
 * Only a build with the INTERNET permission runs any of this (manifest block VISOR_NET). In a build without it
 * available() is false and every entry point returns at once. The check needs no account and no token.
 */
final class UpdateService {
    static final String P_CHECK = "updCheck", P_BETAS = "updBetas", P_AUTO = "updAuto",
            P_LAST_OK = "updLastOk", P_SIZE = "updSize", P_NOTES = "updNotes", P_LAST_TRY = "updLastTry", P_LATEST = "updLatest", P_MSG = "updMsg", P_FAILED = "updFailed",
            P_READY_VER = "updReadyVer", P_READY_SHA = "updReadySha", P_PREFIX = "updPrefix", P_INSTALL_AT = "updInstallAt";
    static final String ACTION_STATUS = "com.nokoding.deck.UPDATE_STATUS";
    private static final long INSTALL_WATCHDOG_MS = 120_000, RESTART_WINDOW_MS = 20 * 60_000L, IDLE_POLL_MS = 60_000;
    private static final String READY_FILE = "deck-update.apk";

    @android.annotation.SuppressLint("StaticFieldLeak")
    private static UpdateService inst;

    static synchronized UpdateService get(Context c) {
        if (inst == null) inst = new UpdateService(c.getApplicationContext());
        return inst;
    }

    private final Context app;
    private final SharedPreferences prefs;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "deck-update");
        t.setDaemon(true);
        return t;
    });
    private final UpdateNet net;

    private volatile int phase = UpdateText.IDLE, pct;
    private volatile String msg = "", latest = "";
    private volatile boolean failed, homeFront;
    private String cardFor = "";

    private UpdateService(Context c) {
        app = c;
        prefs = c.getSharedPreferences("deck", Context.MODE_PRIVATE);
        prefs.edit().remove("updToken").remove("updChannel").apply();   // keys of older test builds, not used any more
        net = new UpdateNet(UpdateNet.GITHUB, "Deck-Updater/" + installedName());
        msg = prefs.getString(P_MSG, "");
        latest = prefs.getString(P_LATEST, "");
        failed = prefs.getBoolean(P_FAILED, false);
        try {
            File dir = dir();
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) if (f.getName().endsWith(".part")) f.delete();
            String rv = prefs.getString(P_READY_VER, "");
            if (!rv.isEmpty()) {
                if (readyFile().isFile() && UpdateModel.compareVersions(rv, installedName()) > 0) { phase = UpdateText.READY; latest = rv; }
                else deleteReady();
            }
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ what the Setup screen reads

    /** False in the public build: it has no INTERNET permission, so the updater is off. */
    boolean available() {
        try { return app.checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED; } catch (Throwable t) { return false; }
    }

    /** True when Android lets Deck install apps (the REQUEST_INSTALL_PACKAGES appop). */
    boolean mayInstall() {
        try { return app.getPackageManager().canRequestPackageInstalls(); } catch (Throwable t) { return false; }
    }

    int phase() { return phase; }

    int percent() { return pct; }

    boolean failed() { return failed; }

    String latest() { return latest; }

    String message() { return msg; }

    String statusText() {
        return UpdateText.status(available(), phase, pct, installedName(), latest, msg, prefs.getLong(P_LAST_OK, 0), prefs.getLong(P_LAST_TRY, 0),
                System.currentTimeMillis(), prefs.getLong(P_SIZE, 0), prefs.getString(P_NOTES, ""));
    }

    String summary() { return UpdateText.summary(available(), phase, latest, failed); }

    String installedName() {
        try { return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName; } catch (Throwable t) { return ""; }
    }

    long installedCode() {
        try { return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).getLongVersionCode(); } catch (Throwable t) { return 0; }
    }

    int checkMode() {
        return UpdateModel.checkMode(UpdateModel.checkIndex(prefs.getInt(P_CHECK, UpdateModel.CHECK_DAILY)));
    }

    boolean betas() { return prefs.getBoolean(P_BETAS, false); }

    boolean autoInstall() { return prefs.getBoolean(P_AUTO, false); }

    void setCheckMode(int m) {
        prefs.edit().putInt(P_CHECK, m).apply();
        h.post(this::idleTick);
    }

    void setBetas(boolean on) { prefs.edit().putBoolean(P_BETAS, on).apply(); }

    void setAutoInstall(boolean on) { prefs.edit().putBoolean(P_AUTO, on).apply(); }


    /** Deck home came to the front (true) or left it (false). Starts a due check and handles a ready update. */
    void onHome(boolean front) {
        homeFront = front;
        if (!front || !available()) return;
        idleTick();
    }

    /** True while Deck home or the screensaver is showing, which is when an install may start by itself. */
    boolean idle() {
        NoteHub n = NoteHub.peek();
        return homeFront || (n != null && n.dreamUp);
    }

    private void idleTick() {
        h.removeCallbacks(idlePoll);
        if (!available()) return;
        long now = System.currentTimeMillis();
        // 2.36: a note that waited for do not disturb to end
        ping(latest, !latest.isEmpty() && UpdateModel.compareVersions(latest, installedName()) > 0);
        if (phase == UpdateText.IDLE && UpdateModel.due(checkMode(), prefs.getLong(P_LAST_OK, 0), prefs.getLong(P_LAST_TRY, 0), now)) startCheck();
        if (phase == UpdateText.IDLE && checkMode() == UpdateModel.CHECK_HOURLY) h.postDelayed(idlePoll, UpdateModel.HOURLY_POLL_MS);
        if (phase == UpdateText.READY) {
            if (idle()) {
                if (autoInstall()) startInstall(false);
                else postCard();
            }
            h.postDelayed(idlePoll, IDLE_POLL_MS);
        }
    }

    private final Runnable idlePoll = this::idleTick;

    /** CHECK NOW. */
    void checkNow() {
        if (available()) startCheck();
    }

    /** INSTALL NOW in Setup, or OK on the UPDATE READY card. The user chose it, so it does not wait for an idle screen. */
    void installNow() {
        if (available()) startInstall(true);
    }

    /** 2.36: one note per version saying a newer Deck is out. Main thread only, so two checks cannot post it twice. */
    private void ping(String v, boolean newer) {
        try {
            NoteHub hub = NoteHub.get(app);
            if (!UpdatePing.due(newer, v, prefs.getString(UpdatePing.PREF_SAID, ""), hub.enabled(), hub.dndOn())) return;
            prefs.edit().putString(UpdatePing.PREF_SAID, v).apply();
            hub.submit(UpdatePing.note(app.getPackageName(), v, installedName(), System.currentTimeMillis()), UpdatePing.lab(v, installedName()));
        } catch (Throwable ignored) {}
    }

    private void postCard() {
        String v = latest;
        if (v.isEmpty() || v.equals(cardFor)) return;
        cardFor = v;
        try { NoteHub.get(app).submit(UpdateNote.card(app.getPackageName(), v, installedName(), System.currentTimeMillis()), UpdateNote.lab(v)); } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ state

    private void save(String m, boolean fail) {
        msg = m;
        failed = fail;
        prefs.edit().putString(P_MSG, m).putString(P_LATEST, latest).putBoolean(P_FAILED, fail).apply();
    }

    private synchronized void setPhase(int p, String m, boolean fail) {
        phase = p;
        pct = 0;
        save(m, fail);
    }

    private void end(String m, boolean fail) {
        setPhase(UpdateText.IDLE, m, fail);
        h.post(this::idleTick);
    }

    /** Back to READY after an install problem that the user can fix and retry. */
    private void backToReady(String m) {
        setPhase(UpdateText.READY, m, true);
        h.post(() -> h.postDelayed(idlePoll, IDLE_POLL_MS));
    }

    private File dir() { return new File(app.getFilesDir(), "update"); }

    private File readyFile() { return new File(dir(), READY_FILE); }

    private void deleteReady() {
        try { readyFile().delete(); } catch (Throwable ignored) {}
        prefs.edit().remove(P_READY_VER).remove(P_READY_SHA).apply();
    }

    // ------------------------------------------------------------------ check and download

    private void startCheck() {
        synchronized (this) {
            if (UpdateText.busy(phase)) return;
            phase = UpdateText.CHECKING;
            pct = 0;
        }
        worker.execute(() -> {
            try { runCheck(); } catch (Throwable t) { end(UpdateText.BAD_ANSWER, true); }
        });
    }

    @android.annotation.SuppressLint("UsableSpace")   // the app's own files dir, a plain free space test is what is wanted
    private void runCheck() {
        long now = System.currentTimeMillis();
        prefs.edit().putLong(P_LAST_TRY, now).apply();
        UpdateNet.Result r = net.getText(UpdateModel.releasesUrl(UpdateModel.REPO), "", UpdateNet.MAX_JSON);
        if (!r.ok) { end(r.error, true); return; }
        String t = r.body.trim();
        if (!t.startsWith("[") && !t.startsWith("{")) { end(UpdateText.BAD_ANSWER, true); return; }
        List<UpdateModel.Release> rels = UpdateModel.parse(t);
        String[] pre = UpdateModel.prefixes(prefs.getString(P_PREFIX, ""));
        UpdateModel.Pick pk = UpdateModel.newest(rels, betas(), pre);
        prefs.edit().putLong(P_LAST_OK, now).apply();
        if (pk == null) {
            latest = "";
            end(UpdateModel.onlyBetasHidden(rels, pre) ? UpdateText.ONLY_BETAS : UpdateText.NO_APK, true);
            return;
        }
        latest = pk.version;
        prefs.edit().putLong(P_SIZE, pk.asset.size).putString(P_NOTES, UpdateText.news(pk.release.notes)).apply();
        if (!UpdateModel.isNewer(pk, installedName(), installedCode())) {
            deleteReady();
            end(UpdateText.UP_TO_DATE, false);
            return;
        }
        final String found = pk.version;
        h.post(() -> ping(found, true));
        if (pk.sha256.isEmpty()) {
            String sums = UpdateModel.sumsUrl(pk.release);
            if (!sums.isEmpty()) {
                UpdateNet.Result s = net.getText(sums, "", 16 * 1024);
                if (s.ok) pk.sha256 = UpdateModel.sha256(s.body, pk.asset.name, false);
            }
        }
        if (pk.sha256.isEmpty()) { end(UpdateText.NO_SHA, true); return; }
        if (pk.asset.size > UpdateModel.MAX_APK_BYTES) { end(UpdateText.TOO_BIG, true); return; }
        File dest = readyFile();
        if (dest.isFile() && pk.version.equals(prefs.getString(P_READY_VER, "")) && pk.sha256.equals(prefs.getString(P_READY_SHA, ""))
                && pk.sha256.equals(UpdateNet.sha256(dest))) {
            setPhase(UpdateText.READY, "", false);
            h.post(this::idleTick);
            return;
        }
        deleteReady();
        long need = (pk.asset.size > 0 ? pk.asset.size : 8L * 1024 * 1024) * 2 + 8L * 1024 * 1024;
        File d = dir();
        if (!d.isDirectory()) d.mkdirs();
        if (d.getUsableSpace() < need) { end(UpdateText.NO_SPACE, true); return; }
        setPhase(UpdateText.DOWNLOADING, "", false);
        String url = pk.asset.downloadUrl.isEmpty() ? pk.asset.apiUrl : pk.asset.downloadUrl;
        UpdateNet.Result dl = net.download(url, "", dest, UpdateModel.MAX_APK_BYTES, pk.asset.size, (done, total) -> pct = total > 0 ? (int) (done * 100 / total) : 0);
        if (!dl.ok) { try { dest.delete(); } catch (Throwable ignored) {} end(dl.error, true); return; }
        if (!NoteLink.constantTimeEquals(dl.sha256, pk.sha256)) { try { dest.delete(); } catch (Throwable ignored) {} end(UpdateText.SHA_BAD, true); return; }
        String why = inspect(dest);
        if (why != null) { try { dest.delete(); } catch (Throwable ignored) {} end(why, true); return; }
        prefs.edit().putString(P_READY_VER, pk.version).putString(P_READY_SHA, pk.sha256).apply();
        setPhase(UpdateText.READY, "", false);
        h.post(this::idleTick);
    }

    /**
     * Looks at the downloaded file with PackageManager before Android does: right package, a higher version code, the same
     * signing certificate as the installed Deck. Returns a sentence when something is wrong, null when it is fine or when
     * the box cannot read the archive (Android then decides at install time).
     */
    private String inspect(File f) {
        try {
            PackageManager pm = app.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
            if (pi == null) return UpdateText.NOT_DECK;
            if (!app.getPackageName().equals(pi.packageName)) return UpdateText.NOT_DECK;
            if (pi.getLongVersionCode() <= installedCode()) return UpdateText.NOT_NEWER;
            PackageInfo mine = pm.getPackageInfo(app.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            if (pi.signingInfo != null && mine.signingInfo != null) {
                Signature[] a = pi.signingInfo.getApkContentsSigners(), b = mine.signingInfo.getApkContentsSigners();
                if (a != null && b != null && a.length > 0 && b.length > 0 && !sameSigners(a, b)) return UpdateText.WRONG_KEY;
            }
        } catch (Throwable ignored) {
            // cannot read it here: Android checks again at install time
        }
        return null;
    }

    private static boolean sameSigners(Signature[] a, Signature[] b) {
        if (a.length != b.length) return false;
        for (Signature x : a) {
            boolean hit = false;
            for (Signature y : b) if (x.equals(y)) hit = true;
            if (!hit) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ install

    private void startInstall(boolean owner) {
        synchronized (this) {
            if (phase != UpdateText.READY) return;
            if (!owner && !idle()) return;   // never while a game or video is in front
            phase = UpdateText.INSTALLING;
            pct = 0;
            save("STARTING THE INSTALL.", false);
        }
        worker.execute(() -> {
            try { runInstall(); } catch (Throwable t) { backToReady("COULD NOT START THE INSTALL."); }
        });
    }

    private void runInstall() throws Exception {
        File f = readyFile();
        if (!f.isFile() || !NoteLink.constantTimeEquals(UpdateNet.sha256(f), prefs.getString(P_READY_SHA, ""))) {
            deleteReady();
            end(UpdateText.SHA_BAD, true);
            return;
        }
        keepApkNow();
        exportSettings();
        if (installWithRollback(f)) return;
        PackageManager pm = app.getPackageManager();
        if (!pm.canRequestPackageInstalls()) { backToReady(UpdateText.NEED_INSTALL_APPOP); return; }
        PackageInstaller pi = pm.getPackageInstaller();
        try {
            for (PackageInstaller.SessionInfo si : pi.getMySessions()) { if (!app.getPackageName().equals(si.getAppPackageName())) continue; try { pi.abandonSession(si.getSessionId()); } catch (Throwable ignored) {} }
        } catch (Throwable ignored) {}
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(app.getPackageName());
        sp.setSize(f.length());
        if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        try {
            commit(app, pi, sp, java.util.Collections.singletonList(f), ACTION_STATUS, () -> {
                prefs.edit().putLong(P_INSTALL_AT, System.currentTimeMillis()).apply();
                save("WAITING FOR ANDROID.", false);
                h.postDelayed(watchdog, INSTALL_WATCHDOG_MS);
            });
        } catch (Throwable t) {
            h.removeCallbacks(watchdog);
            prefs.edit().remove(P_INSTALL_AT).apply();
            backToReady("COULD NOT START THE INSTALL.");
        }
    }

    /**
     * One installer session: the APKs are copied in and committed, the answer goes to UpdateReceiver as action. ready runs
     * just before the commit. The session is abandoned when anything fails.
     */
    private static void commit(Context app, PackageInstaller pi, PackageInstaller.SessionParams sp, java.util.List<File> apks,
                               String action, Runnable ready) throws java.io.IOException {
        int id = pi.createSession(sp);
        PackageInstaller.Session s = pi.openSession(id);
        try {
            for (int k = 0; k < apks.size(); k++) {
                File f = apks.get(k);
                try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite(k == 0 ? READY_FILE : "split" + k + ".apk", 0, f.length())) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    s.fsync(out);
                }
            }
            Intent i = new Intent(action).setClass(app, UpdateReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent pend = PendingIntent.getBroadcast(app, id, i, flags);
            if (ready != null) ready.run();
            s.commit(pend.getIntentSender());
        } catch (Throwable t) {
            try { s.abandon(); } catch (Throwable ignored) {}
            throw t;
        } finally {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    /** 2.58: another app's APKs (base first) through the same session code, with Android's own confirm screen. */
    static void commitApks(Context app, String pkg, java.util.List<File> apks, String action) throws java.io.IOException {
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(pkg);
        long size = 0;
        for (File f : apks) size += f.length();
        sp.setSize(size);
        commit(app, app.getPackageManager().getPackageInstaller(), sp, apks, action, null);
    }

    /**
     * 2.40: when Deck's own adb client can connect, the update goes in with pm install --enable-rollback, so ROLL BACK
     * works afterwards. Deck is closed by Android in the middle of the command. True means nothing else is to be done here,
     * false means Android refused it and the normal installer takes over.
     */
    private boolean installWithRollback(File apk) {
        try {
            if (!AdbAutoConnect.ensure(app)) return false;
            File dir = keepDir();
            if (dir == null) return false;
            File in = new File(dir, "incoming.apk");
            copy(apk, in);
            if (!NoteLink.constantTimeEquals(UpdateNet.sha256(in), prefs.getString(P_READY_SHA, ""))) return false;
            prefs.edit().putLong(P_INSTALL_AT, System.currentTimeMillis()).apply();
            save("INSTALLING WITH ROLLBACK ON.", false);
            h.postDelayed(watchdog, INSTALL_WATCHDOG_MS);
            AdbResult r = AdbBridges.shell(RollbackPlan.installCommand(in.getAbsolutePath(), in.length()));
            if (r.text.contains("Failure") || r.text.startsWith("EXIT") || r.text.contains("Error:")) {
                h.removeCallbacks(watchdog);
                return false;
            }
            return true;   // done, or the connection went down with the old Deck: the watchdog covers a silent failure
        } catch (Throwable t) {
            h.removeCallbacks(watchdog);
            return false;
        }
    }

    // ------------------------------------------------------------------ 2.40 the kept APK, ROLL BACK and the settings file

    /** files/update in shared storage, so a phone can pull the old APK with adb. Null when storage is not there. */
    private File keepDir() {
        File base = app.getExternalFilesDir(null);
        if (base == null) return null;
        File d = new File(base, "update");
        return d.isDirectory() || d.mkdirs() ? d : null;
    }

    private static void copy(File from, File to) throws java.io.IOException {
        File part = new File(to.getPath() + ".part");
        try (InputStream in = new FileInputStream(from); OutputStream out = new java.io.FileOutputStream(part)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        if (to.exists() && !to.delete()) throw new java.io.IOException("cannot replace");
        if (!part.renameTo(to)) throw new java.io.IOException("cannot rename");
    }

    /** Keeps a copy of the installed APK and one older one. Safe to call at every start. */
    void keepApk() { worker.execute(this::keepApkNow); }

    private synchronized void keepApkNow() {
        try {
            File d = keepDir();
            if (d == null) return;
            long code = installedCode();
            File mine = new File(d, KeepApks.name(installedName(), code));
            File src = new File(app.getApplicationInfo().sourceDir);
            if (!mine.isFile() || mine.length() != src.length()) copy(src, mine);
            for (String n : KeepApks.delete(d.list(), code)) new File(d, n).delete();
        } catch (Throwable ignored) {}
    }

    /** The kept older APK's file name, or an empty string. */
    String previousFile() {
        File d = keepDir();
        return d == null ? "" : KeepApks.previous(d.list(), installedCode());
    }

    String previousText() {
        String f = previousFile();
        return f.isEmpty() ? "NONE KEPT YET" : KeepApks.version(f) + " KEPT";
    }

    /** Writes files/backup/deck-settings.json, without tokens or pairing. */
    boolean exportSettings() {
        try {
            File f = settingsFile();
            if (f == null) return false;
            try (OutputStream out = new java.io.FileOutputStream(f)) {
                out.write(SettingsBackup.write(prefs.getAll()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private File settingsFile() {
        File base = app.getExternalFilesDir(null);
        if (base == null) return null;
        File d = new File(base, "backup");
        return d.isDirectory() || d.mkdirs() ? new File(d, "deck-settings.json") : null;
    }

    /** Reads the settings file back. Returns how many settings came in, or -1 when there is no good file. */
    @SuppressWarnings("unchecked")
    int importSettings() {
        try {
            File f = settingsFile();
            if (f == null || !f.isFile() || f.length() > SettingsBackup.MAX_BYTES) return -1;
            byte[] b = new byte[(int) f.length()];
            try (java.io.DataInputStream in = new java.io.DataInputStream(new FileInputStream(f))) { in.readFully(b); }
            java.util.Map<String, Object> m = SettingsBackup.read(new String(b, java.nio.charset.StandardCharsets.UTF_8));
            if (m == null) return -1;
            SharedPreferences.Editor e = prefs.edit();
            for (java.util.Map.Entry<String, Object> x : m.entrySet()) {
                Object v = x.getValue();
                String k = x.getKey();
                if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) e.putInt(k, (Integer) v);
                else if (v instanceof Long) e.putLong(k, (Long) v);
                else if (v instanceof Float) e.putFloat(k, (Float) v);
                else if (v instanceof String) e.putString(k, (String) v);
                else if (v instanceof java.util.Set) e.putStringSet(k, (java.util.Set<String>) v);
            }
            // the process may end right after, so the write must be on disk
            //noinspection ApplySharedPref
            e.commit();
            return m.size();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** What ROLL BACK reports, on the main thread. */
    interface Rollback { void done(int result, String words); }

    /** Asks Android to put the previous Deck back (pm rollback-app over Deck's own adb). The caller has confirmed twice. */
    void rollBack(Rollback cb) {
        worker.execute(() -> {
            int res = RollbackPlan.NO_ADB;
            String text = "";
            try {
                exportSettings();
                if (AdbAutoConnect.ensure(app)) {
                    boolean auto = autoInstall();
                    // the old Deck must not put the new one straight back, and it starts the home screen when Android is done
                    // the process may end right after, so the write must be on disk
                    //noinspection ApplySharedPref
                    prefs.edit().putBoolean(P_AUTO, false).putLong(P_INSTALL_AT, System.currentTimeMillis()).commit();
                    AdbResult r = AdbBridges.shell(RollbackPlan.CMD);
                    text = r.text;
                    res = RollbackPlan.result(r.isOk(), r.text);
                    // the process may end right after, so the write must be on disk
                    //noinspection ApplySharedPref
                    if (res != RollbackPlan.DONE) prefs.edit().putBoolean(P_AUTO, auto).remove(P_INSTALL_AT).commit();
                }
            } catch (Throwable t) {
                res = RollbackPlan.FAILED;
                text = t.getClass().getSimpleName();
            }
            final int out = res;
            final String words = RollbackPlan.why(res, text);
            h.post(() -> cb.done(out, words));
        });
    }

    private final Runnable watchdog = () -> { if (phase == UpdateText.INSTALLING) backToReady(UpdateText.NO_ANSWER); };

    /** The answer of the PackageInstaller, from UpdateReceiver on the main thread. */
    void onInstallStatus(Intent in) {
        if (in == null) return;
        int st = in.getIntExtra(PackageInstaller.EXTRA_STATUS, UpdateText.ST_FAILURE);
        String am = in.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        h.removeCallbacks(watchdog);
        if (st == UpdateText.ST_PENDING) {
            Intent confirm = confirmIntent(in);
            boolean started = false;
            if (confirm != null) {
                try {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    app.startActivity(confirm);
                    started = true;
                } catch (Throwable ignored) {}
            }
            if (started) {
                setPhase(UpdateText.INSTALLING, "ANDROID ASKED FOR A CONFIRMATION. ANSWER IT ON THE SCREEN.", false);
                h.postDelayed(watchdog, INSTALL_WATCHDOG_MS);
            } else {
                backToReady(UpdateText.installStatus(st, null) + " OPEN SETUP → SYSTEM → UPDATES → INSTALL NOW.");
            }
            return;
        }
        if (st == UpdateText.ST_SUCCESS) { setPhase(UpdateText.IDLE, UpdateText.installStatus(st, am), false); return; }
        String why = UpdateText.installStatus(st, am);
        boolean dead = st == UpdateText.ST_INCOMPATIBLE || st == UpdateText.ST_INVALID || st == UpdateText.ST_CONFLICT
                || (am != null && (am.contains("VERSION_DOWNGRADE") || am.contains("UPDATE_INCOMPATIBLE")));
        if (dead) { deleteReady(); end(why, true); } else backToReady(why);
    }

    @SuppressWarnings("deprecation")
    static Intent confirmIntent(Intent in) {
        try {
            if (Build.VERSION.SDK_INT >= 33) return in.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
            return in.getParcelableExtra(Intent.EXTRA_INTENT);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Deck was replaced (MY_PACKAGE_REPLACED, in the new process). Returns true when it was this updater's own install a
     * moment ago, so the home screen should be started again. An install by adb does not pull Deck over a game.
     */
    boolean afterReplaced() {
        long at = prefs.getLong(P_INSTALL_AT, 0), now = System.currentTimeMillis();
        boolean ours = at > 0 && at <= now && now - at < RESTART_WINDOW_MS;
        deleteReady();
        prefs.edit().remove(P_INSTALL_AT).apply();
        if (phase == UpdateText.READY || phase == UpdateText.INSTALLING) phase = UpdateText.IDLE;
        latest = installedName();
        if (ours) save("UPDATED TO " + installedName() + ".", false);
        return ours;
    }
}
