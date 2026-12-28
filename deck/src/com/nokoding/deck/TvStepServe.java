package com.nokoding.deck;

import android.accessibilityservice.AccessibilityService;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 2.65 TV STEPS, the Android side: answers the /steps routes and runs the steps. Created by name (StepDoor). The public
 * build leaves every TvStep file out. A phone sends only an id of TvStep's list, so every command here is Deck's own.
 * Not run on a TV. Contract: docs/specs/tv-steps.md.
 */
final class TvStepServe extends StepDoor implements TvStepRoutes.Host {
    private static final long CARD_SEEN_MS = 8_000;
    private static final int LOG_LINES = 1500;
    private static final String DIR = "tvsteps";

    private final SecureRandom rnd = new SecureRandom();
    private final Handler main = new Handler(Looper.getMainLooper());
    final TvStepDesk desk = new TvStepDesk();
    private final TvStepRoutes routes = new TvStepRoutes(desk, this);
    private volatile Context app;
    private volatile String cardSeen = "";

    /** How a step ended. */
    private static final class Result {
        final boolean ok;
        final String code, text;
        final List<String> lines;

        Result(boolean ok, String code, String text, List<String> lines) {
            this.ok = ok;
            this.code = code;
            this.text = text;
            this.lines = lines;
        }
    }

    private static Result done(String text) { return new Result(true, "", text, null); }

    private static Result done(String text, List<String> lines) { return new Result(true, "", text, lines); }

    private static Result fail(String code, String text) { return new Result(false, code, text, null); }

    TvStepServe() {}

    @Override boolean takes(String path) { return path.equals("/steps") || path.startsWith("/steps/"); }

    @Override String logPath(String path) {
        return path.startsWith("/steps/run/") || path.startsWith("/steps/allow/") ? path.substring(0, path.indexOf('/', 7) + 1) + "*" : path;
    }

    @Override StepAnswer take(Context c, String method, String path, String deviceId, String deviceName) {
        app = c.getApplicationContext();
        return routes.handle(method, path, deviceId, deviceName);
    }

    // ------------------------------------------------------------------ what the routes ask

    @Override public long now() { return SystemClock.elapsedRealtime(); }

    @Override public String newId() { return TvAdbWire.hex(rnd, 8); }

    @Override public String version() {
        try {
            return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    @Override public TvStep.Env env(String deviceId) {
        TvStep.Env e = new TvStep.Env();
        e.writes = SelfGrantRunner.holds(app);
        e.shoots = Build.VERSION.SDK_INT >= 30 && PsService.live != null;
        e.sdk = Build.VERSION.SDK_INT;
        e.allowed = book().knows(deviceId);
        AdbLabRunner.ensureBridge(app);
        AdbBridge b = AdbBridges.get();
        if (b.connected()) e.adb = TvStep.READY;
        else if (AdbAutoConnect.paired(app)) e.adb = wifiOn() || e.writes ? TvStep.SLEEPING : TvStep.WIFI_OFF;
        return e;
    }

    @Override public String kept(String stepId) {
        switch (stepId) {
            case "test.mouse": return prefs().getString("vmkCheck", "NOT RUN YET");
            case "test.play": return prefs().getString("playTest", "NOT RUN YET");
            case "test.iphone": return prefs().getString("ancsTest", "NOT RUN YET");
            default: return "";
        }
    }

    @Override public void start(TvStep step, TvStepDesk.Run run) {
        log("STARTED " + step.id);
        Thread t = new Thread(() -> {
            Result r;
            try {
                r = execute(step, run);
            } catch (Throwable x) {
                r = fail("error", "Visor could not finish it (" + x.getClass().getSimpleName() + ")");
            }
            desk.end(run, r.ok, r.code, r.text, r.lines, now());
            log((r.ok ? "DONE " : "FAILED " + r.code + " ") + step.id);
        }, "deck-step");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ the guided setup

    private static final long SELF_GAP_MS = 10_000;
    private volatile String failedStep = "", failedCode = "";
    private volatile long selfAt = -SELF_GAP_MS;
    private final AtomicBoolean guiding = new AtomicBoolean();

    @Override public TvStepGuide.Facts facts(String deviceId) {
        TvStepGuide.Facts f = new TvStepGuide.Facts();
        AdbLabRunner.ensureBridge(app);
        f.allowed = book().knows(deviceId);
        f.developer = Settings.Global.getInt(app.getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1;
        f.overlay = PsService.live != null;
        f.writes = SelfGrantRunner.holds(app);
        f.wifi = wifiOn();
        f.paired = AdbAutoConnect.paired(app);
        f.connected = AdbBridges.get().connected();
        f.failedStep = failedStep;
        f.failed = failedCode;
        pairing(f);
        if (f.allowed && !f.connected && f.paired && (f.wifi || f.writes) && !"connect".equals(f.failedStep) && now() - selfAt >= SELF_GAP_MS) {
            selfAt = now();
            guide("connect");   // nothing for the user to press: Deck reconnects by itself
        }
        if (guiding.get() && f.paired && !f.connected) f.pairing = TvStepGuide.CONNECTING;
        return f;
    }

    /** START PAIRING's state, read on the main thread where it lives. */
    private void pairing(TvStepGuide.Facts f) {
        CountDownLatch l = new CountDownLatch(1);
        main.post(() -> {
            int flow = AdbPairRunner.flow.phase(), tail = AdbPairRunner.tail.phase();
            if (flow == AdbPairFlow.WAIT_SERVICE) f.pairing = TvStepGuide.OPENING;
            else if (flow == AdbPairFlow.WAIT_DIALOG) f.pairing = TvStepGuide.AT_DIALOG;
            else if (tail == AdbPairTail.WAIT_PAIR) f.pairing = TvStepGuide.CODE;
            else if (tail == AdbPairTail.WAIT_CONNECT) f.pairing = TvStepGuide.CONNECTING;
            String code = "";
            if (flow == AdbPairFlow.STOPPED) code = "overlay";
            else if (flow == AdbPairFlow.TIMED_OUT) code = "nodialog";
            else if (tail == AdbPairTail.STOPPED) code = AdbPairRunner.tail.stepState(AdbPairTail.PAIR) == AdbPairTail.DONE ? "noadb" : "paircode";
            else if (tail == AdbPairTail.TIMED_OUT) code = AdbPairRunner.tail.stepState(AdbPairTail.PAIR) == AdbPairTail.DONE ? "noport" : "paircode";
            if (!code.isEmpty() && f.failed.isEmpty()) {
                f.failedStep = "noadb".equals(code) || "noport".equals(code) ? "connect" : "pair";
                f.failed = code;
            }
            l.countDown();
        });
        try {
            if (!l.await(3, TimeUnit.SECONDS)) f.pairing = TvStepGuide.IDLE;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override public void guide(String id) {
        if (!guiding.compareAndSet(false, true)) return;
        failedStep = "";
        failedCode = "";
        Thread t = new Thread(() -> {
            try {
                Result r = null;
                switch (id) {
                    case "developer":
                        r = opened(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "");
                        break;
                    case "overlay":
                        r = SelfGrantRunner.holds(app) ? grant(false, true)
                                : opened(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "");
                        break;
                    case "wireless":
                        if (!SelfGrantRunner.holds(app)) {
                            r = wireless();
                        } else {
                            Settings.Global.putInt(app.getContentResolver(), "adb_wifi_enabled", 1);
                            SystemClock.sleep(3000);
                            if (!wifiOn()) r = fail("wifioff", "");
                        }
                        break;
                    case "pair":
                        startPairing();
                        break;
                    default:
                        r = needAdb();
                }
                if (r != null && !r.ok) {
                    failedStep = id;
                    failedCode = "screen".equals(r.code) || "wifioff".equals(r.code) ? r.code : "overlay".equals(id) ? "overlay" : "noadb";
                }
            } catch (Throwable x) {
                failedStep = id;
                failedCode = "error";
            } finally {
                guiding.set(false);
            }
        }, "deck-step-guide");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ the steps

    private Result execute(TvStep step, TvStepDesk.Run run) throws Exception {
        TvStep.Env env = env(run.device);
        if (step.shell(env)) {
            Result bad = needAdb();
            if (bad != null) return bad;
        }
        switch (step.id) {
            case "test.mouse": return mouseCheck();
            case "test.play": return playTest();
            case "test.iphone": return iphoneTest(false);
            case "test.iphone.broadcast": return iphoneTest(true);
            case "setup.all": return setup(AdbSetupList.ITEMS, true);
            case "setup.listener": return env.writes ? grant(true, false) : setup(new AdbSetupList.Item[]{step.item()}, false);
            case "setup.overlay": return overlay(env.writes);
            case "adb.pair": return startPairing();
            case "adb.connect": return done("Visor's adb is connected");
            case "open.adblab":
                HomeActivity.wantAdbLab = true;
                return opened(new Intent(app, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), "ADB LAB is open on the TV");
            case "open.remotes": return remotes();
            case "open.wireless": return wireless();
            case "deck.restart":
                return opened(new Intent(app, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK), "Visor's screen was started again");
            case "tv.picture": return pictureStep(run);
            case "tv.report": return report(run);
            default:
                AdbSetupList.Item item = step.item();
                return item == null ? fail("error", "Visor does not know that step") : setup(new AdbSetupList.Item[]{item}, false);
        }
    }

    private Result mouseCheck() throws InterruptedException {
        PointerDoor pointer = PointerDoors.get();
        if (pointer == null) return fail("error", "This build has no mouse and keyboard");
        String line = await(90, said -> pointer.check(app, l -> {
            prefs().edit().putString("vmkCheck", l).apply();
            said.accept(l);
        }));
        return line == null ? fail("timeout", "The check did not answer") : done(line);
    }

    private Result playTest() throws InterruptedException {
        PlayDoor play = PlayDoors.get();
        if (play == null) return fail("error", "This build has no play on TV");
        String line = await(150, said -> play.test(app, l -> {
            prefs().edit().putString("playTest", l).apply();
            said.accept(l);
        }));
        return done(line != null ? line : "No player answered yet. Look at the TV. If nothing is there, press Home and try again");
    }

    private Result iphoneTest(boolean broadcast) throws InterruptedException {
        if (!BtHost.declared(app)) return fail("android", "This TV cannot run the test");
        Intent i = new Intent().setClassName(app, "com.nokoding.deck.AncsTestActivity").putExtra("reduce", prefs().getBoolean("reduce", false))
                .putExtra("feature", broadcast).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        return opened(i, broadcast ? "The setup is open on the TV. On the iPhone or iPad open Settings → Bluetooth" : "The test is open on the TV. Follow it there");
    }

    private Result setup(AdbSetupList.Item[] items, boolean all) throws IOException {
        if (AdbSetupRunner.run.running()) return fail("error", "Setup is already running on the TV");
        AdbSetupRun run = new AdbSetupRun(items);
        run.run(cmd -> AdbSetupRun.fromResult(shell(cmd)), false, null);
        List<String> lines = new ArrayList<>();
        boolean mismatch = false, failed = false;
        for (int i = 0; i < run.size(); i++) {
            int s = run.state(i);
            mismatch |= s == AdbSetupRun.MISMATCH;
            failed |= s == AdbSetupRun.FAILED || s == AdbSetupRun.SKIPPED;
            String note = run.note(i);
            lines.add(run.title(i) + ": " + AdbSetupRun.STATE_NAMES[s] + (note.isEmpty() ? "" : ". " + note));
        }
        if (all && run.phase() == AdbSetupRun.FINISHED && SelfGrantRunner.holds(app)) {
            SelfGrant.Report r = SelfGrantRunner.grant(app, true, true);
            lines.add(r.summary);
        }
        String text = run.size() == 1 ? AdbSetupRun.STATE_NAMES[run.state(0)] : run.summary();
        if (failed) return new Result(false, "adb", text, lines);
        if (mismatch) return new Result(false, "check", text, lines);
        return done(text, lines);
    }

    private Result grant(boolean listener, boolean service) {
        SelfGrant.Report r = SelfGrantRunner.grant(app, listener, service);
        boolean set = (!listener || SelfGrantRunner.listenerListed(app)) && (!service || SelfGrantRunner.serviceListed(app));
        return set ? done(r.summary, r.lines) : new Result(false, "check", r.summary, r.lines);
    }

    private Result overlay(boolean writes) throws IOException {
        if (!writes) {
            Result first = setup(new AdbSetupList.Item[]{AdbSetupList.ITEMS[0]}, false);
            if (!first.ok) return first;
        }
        Result r = grant(false, true);
        if (!r.ok) return r;
        for (int i = 0; i < 24 && PsService.live == null; i++) SystemClock.sleep(250);
        return PsService.live != null ? done("The overlay service is on", r.lines)
                : new Result(false, "check", "Switched on but not running. Run RESTRICTED SETTINGS, then this again", r.lines);
    }

    private Result startPairing() throws InterruptedException {
        CountDownLatch l = new CountDownLatch(1);
        main.post(() -> {
            AdbPairRunner.start(app);
            l.countDown();
        });
        l.await(5, TimeUnit.SECONDS);
        SystemClock.sleep(2500);
        List<String> lines = new ArrayList<>();
        AtomicReference<List<String>> got = new AtomicReference<>();
        CountDownLatch read = new CountDownLatch(1);
        main.post(() -> {
            got.set(new ArrayList<>(AdbPairRunner.lines()));
            read.countDown();
        });
        read.await(5, TimeUnit.SECONDS);
        if (got.get() != null) lines.addAll(got.get());
        return done("Look at the TV. In Wireless debugging press Pair device with pairing code", lines);
    }

    private Result remotes() throws InterruptedException {
        Result r = opened(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "Remotes and Accessories is open on the TV");
        return r.ok ? r : opened(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "Settings is open. Choose Remotes and Accessories");
    }

    private Result wireless() throws InterruptedException {
        AtomicReference<String> opened = new AtomicReference<>();
        CountDownLatch l = new CountDownLatch(1);
        main.post(() -> {
            opened.set(AdbLabRunner.openWirelessDebugging(from()));
            l.countDown();
        });
        l.await(8, TimeUnit.SECONDS);
        return opened.get() == null ? fail("screen", "The TV could not open it. Open Settings → System → Developer options")
                : done("Open on the TV. Go to Wireless debugging", behind());
    }

    // ------------------------------------------------------------------ opening screens

    /** The overlay service may open screens while another app is in front. Without it Android may block that. */
    private Context from() {
        Context s = PsService.live;
        return s != null ? s : app;
    }

    private List<String> behind() {
        return PsService.live != null ? null : Collections.singletonList("If nothing opened, press Home on the TV and try again");
    }

    private Result opened(Intent i, String text) throws InterruptedException {
        AtomicReference<Boolean> ok = new AtomicReference<>(false);
        CountDownLatch l = new CountDownLatch(1);
        main.post(() -> {
            try {
                from().startActivity(i);
                ok.set(true);
            } catch (Throwable ignored) {
                // said below
            }
            l.countDown();
        });
        l.await(8, TimeUnit.SECONDS);
        return ok.get() ? done(text, behind()) : fail("screen", "The TV could not open it");
    }

    private static String await(int seconds, Consumer<Consumer<String>> start) throws InterruptedException {
        CountDownLatch l = new CountDownLatch(1);
        AtomicReference<String> got = new AtomicReference<>();
        start.accept(line -> {
            got.set(line);
            l.countDown();
        });
        return l.await(seconds, TimeUnit.SECONDS) ? got.get() : null;
    }

    // ------------------------------------------------------------------ Deck's own adb

    private boolean wifiOn() {
        try {
            return Settings.Global.getInt(app.getContentResolver(), "adb_wifi_enabled", 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    /** null when Deck's adb is connected, else why not. Reconnects, and switches Wireless debugging on when it may. */
    private Result needAdb() {
        AdbLabRunner.ensureBridge(app);
        if (AdbBridges.get().connected() || AdbAutoConnect.retry(app)) return null;
        if (!AdbAutoConnect.paired(app)) return fail("adbunpaired", TvStep.words("adbunpaired"));
        if (!wifiOn()) {
            if (!SelfGrantRunner.holds(app)) return fail("wifioff", TvStep.words("wifioff"));
            try {
                Settings.Global.putInt(app.getContentResolver(), "adb_wifi_enabled", 1);
            } catch (RuntimeException e) {
                return fail("wifioff", TvStep.words("wifioff"));
            }
            SystemClock.sleep(4000);
            if (!wifiOn()) return fail("wifioff", "Android did not keep Wireless debugging on. Turn it on at the TV and allow this network");
            if (AdbAutoConnect.retry(app)) return null;
        }
        // the port changes when Wireless debugging restarts: the one tap code knows how to find it again
        PhoneAdbDoor door = PhoneAdbDoors.get();
        if (door instanceof TvAdbServe) {
            door.phones(app);
            ((TvAdbServe) door).connectPort();
        }
        return AdbBridges.get().connected() ? null : fail("noadb", "Visor could not reconnect its adb. Open ADB LAB on the TV and press CONNECT");
    }

    /** One of Deck's own lines. A dropped connection is opened again once. */
    private AdbResult shell(String cmd) {
        AdbResult r = AdbBridges.shell(cmd);
        if (!r.isOk() && !AdbBridges.get().connected() && needAdb() == null) r = AdbBridges.shell(cmd);
        return r;
    }

    // ------------------------------------------------------------------ the picture

    private File fresh(String name) throws IOException {
        File dir = new File(app.getCacheDir(), DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no room");
        return new File(dir, name);
    }

    private static String stamp() { return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()); }

    /** A PNG of the screen in out, by the overlay service when it can, else by screencap. */
    private boolean picture(File out) throws Exception {
        if (Build.VERSION.SDK_INT >= 30 && PsService.live != null && shoot(PsService.live, out)) return true;
        if (needAdb() != null) return false;
        File dir = app.getExternalFilesDir(null);
        if (dir == null) return false;
        File shot = new File(dir, "tvstep-shot.png");
        try {
            if (!shell("screencap -p " + shot.getAbsolutePath()).isOk() || shot.length() == 0) return false;
            try (InputStream in = new FileInputStream(shot); OutputStream o = new FileOutputStream(out)) {
                copy(in, o);
            }
            return true;
        } finally {
            if (!shot.delete()) shot.deleteOnExit();
        }
    }

    private boolean shoot(AccessibilityService svc, File out) throws InterruptedException {
        if (Build.VERSION.SDK_INT < 30) return false;
        AtomicReference<Bitmap> got = new AtomicReference<>();
        CountDownLatch l = new CountDownLatch(1);
        try {
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, main::post, new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onSuccess(AccessibilityService.ScreenshotResult shot) {
                    try (HardwareBuffer b = shot.getHardwareBuffer()) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(b, shot.getColorSpace());
                        if (hw != null) got.set(hw.copy(Bitmap.Config.ARGB_8888, false));
                    } catch (Throwable ignored) {
                        // screencap is tried next
                    }
                    l.countDown();
                }

                @Override public void onFailure(int code) { l.countDown(); }
            });
        } catch (Throwable t) {
            return false;
        }
        if (!l.await(6, TimeUnit.SECONDS)) return false;
        Bitmap b = got.get();
        if (b == null) return false;
        try (OutputStream o = new FileOutputStream(out)) {
            return b.compress(Bitmap.CompressFormat.PNG, 100, o);
        } catch (IOException e) {
            return false;
        } finally {
            b.recycle();
        }
    }

    private Result pictureStep(TvStepDesk.Run run) throws Exception {
        String name = "deck-tv-" + stamp() + ".png";
        File out = fresh(name);
        if (!picture(out)) return fail("picture", "The TV could not take a picture. Run OVERLAY SERVICE, then try again");
        desk.file(run, out, "image/png", name);
        return done("Picture taken");
    }

    // ------------------------------------------------------------------ the report

    private Result report(TvStepDesk.Run run) throws Exception {
        List<String> has = new ArrayList<>(), missing = new ArrayList<>();
        String name = "deck-report-" + stamp() + ".zip";
        File out = fresh(name), png = fresh("report-picture.png");
        List<String> names = names();
        boolean adb = needAdb() == null;
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(out))) {
            StringBuilder log = new StringBuilder();
            for (String line : LinkLog.get(app).lines(LOG_LINES)) log.append(line).append('\n');
            put(zip, "linklog.txt", TvStepScrub.clean(log.toString(), names));
            has.add("linklog.txt: the LINK LOG, newest first");
            if (adb) {
                text(zip, "logcat.txt", "logcat -d -t 4000 | grep -i -e deck -e nokoding -e bluetooth -e bt_ -e gatt | tail -n 300", names, has, missing);
                text(zip, "bluetooth.txt", "dumpsys bluetooth_manager | head -n 500", names, has, missing);
            } else {
                missing.add("logcat.txt and bluetooth.txt: Visor's adb is not connected");
            }
            if (picture(png)) {
                zip.putNextEntry(new ZipEntry("picture.png"));
                try (InputStream in = new FileInputStream(png)) {
                    copy(in, zip);
                }
                zip.closeEntry();
                has.add("picture.png: what was on the screen");
            } else {
                missing.add("picture.png: the TV could not take one");
            }
            StringBuilder r = new StringBuilder("VISOR TV REPORT\n");
            r.append("Made: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm Z", Locale.ROOT).format(new Date())).append('\n');
            r.append("Visor: ").append(version()).append('\n');
            r.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
            r.append("Model: ").append(Build.MODEL).append('\n');
            r.append("Overlay service: ").append(PsService.live != null ? "running" : "not running").append('\n');
            r.append("Visor's adb: ").append(adb ? "connected" : "not connected").append('\n');
            r.append("\nLast test results\n");
            for (String id : new String[]{"test.mouse", "test.play", "test.iphone"}) r.append(TvStep.find(id).title).append(": ").append(TvStepScrub.clean(kept(id), names)).append('\n');
            r.append("\nIn this zip\n");
            for (String s : has) r.append(s).append('\n');
            if (!missing.isEmpty()) {
                r.append("\nMissing\n");
                for (String s : missing) r.append(s).append('\n');
            }
            r.append("\nAddresses, device names, tokens, codes, passwords and note text were taken out of the text files.\n");
            r.append("The picture is not changed.\n");
            put(zip, "report.txt", r.toString());
        } finally {
            if (png.isFile() && !png.delete()) png.deleteOnExit();
        }
        desk.file(run, out, "application/zip", name);
        List<String> lines = new ArrayList<>(has);
        lines.addAll(missing);
        return done("Report made", lines);
    }

    private void text(ZipOutputStream zip, String name, String cmd, List<String> names, List<String> has, List<String> missing) throws IOException {
        AdbResult r = shell(cmd);
        if (!r.isOk()) {
            missing.add(name + ": the command failed");
            return;
        }
        put(zip, name, TvStepScrub.clean(r.text, names));
        has.add(name);
    }

    private static void put(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
    }

    /** Every name Deck knows that must not leave the TV in a report. */
    private List<String> names() {
        List<String> out = new ArrayList<>();
        try {
            for (PairBook.Device d : NoteHub.get(app).devices()) out.add(d.name);
            for (TvAdbBook.Phone p : book().phones) out.add(p.name);
            out.add(Settings.Global.getString(app.getContentResolver(), Settings.Global.DEVICE_NAME));
            BluetoothManager m = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter a = m == null ? null : m.getAdapter();
            if (a != null && (Build.VERSION.SDK_INT < 31 || app.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)) {
                out.add(a.getName());
                for (BluetoothDevice d : a.getBondedDevices()) out.add(d.getName());
            }
        } catch (Throwable ignored) {
            // the patterns of TvStepScrub still apply
        }
        return out;
    }

    // ------------------------------------------------------------------ allowing a phone

    private SharedPreferences prefs() { return app.getSharedPreferences("deck", Context.MODE_PRIVATE); }

    private TvAdbBook book() { return TvAdbBook.load(prefs().getString(TvAdbBook.PREF, "")); }

    @Override public boolean cardBusy() { return NoteHub.get(app).asking; }

    @Override public void card(TvStepDesk.Ask a) {
        cardSeen = "";
        main.post(() -> {
            try {
                from().startActivity(new Intent(app, TvStepAskActivity.class).putExtra(TvStepAskActivity.EXTRA_ID, a.id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } catch (Throwable t) {
                desk.lost(a.id, "nocard", now());
            }
        });
        main.postDelayed(() -> {
            if (!a.id.equals(cardSeen)) desk.lost(a.id, "nocard", now());
        }, CARD_SEEN_MS);
        log("ASKED TO ALLOW A PHONE");
    }

    void shown(String id) { cardSeen = id; }

    /** OK on the card. Nothing but TvStepAskActivity calls this. */
    void permit(String id) {
        TvStepDesk.Ask a = desk.current(now());
        if (a == null || !a.id.equals(id)) return;
        boolean paired = false;
        for (PairBook.Device d : NoteHub.get(app).devices()) if (d.id.equals(a.device)) paired = true;
        if (!paired) {
            desk.lost(id, "nocard", now());
            return;
        }
        if (desk.answer(id, true, now()) == null) return;
        TvAdbBook b = book();
        // no adb key yet: an entry of its own, which a later ADB TERMINAL pairing replaces
        b.remember(a.device, "steps-" + a.device, a.code, a.name);
        prefs().edit().putString(TvAdbBook.PREF, b.save()).apply();
        log("A PHONE WAS ALLOWED ON THE TV");
    }

    void refuse(String id) {
        if (desk.answer(id, false, now()) != null) log("REFUSED ON THE TV");
    }

    private void log(String line) {
        Context c = app;
        if (c != null) LinkLog.get(c).add(LinkLogFmt.K_ADB, "TV STEP " + line);
    }
}
