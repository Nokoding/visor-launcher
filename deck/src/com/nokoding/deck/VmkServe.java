package com.nokoding.deck;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

/**
 * 2.62 mouse and keyboard, the Android side: POST /control/open, the card (VmkAskActivity), the helper (VmkHelper), one
 * session at a time (VmkLink), the permission of each paired device and the CHECK. Created by name (PointerDoors, kept by
 * proguard-rules.pro). The public build leaves every Vmk file out. The token, the key, keys and text are never logged.
 */
final class VmkServe implements PointerDoor, VmkDesk.Host {
    static final String PREF_ALLOWED = "vmkAllowed", PREF_IME = "vmkImeBefore";
    private static final long CARD_SEEN_MS = 8_000;

    private final SecureRandom rnd = new SecureRandom();
    private final VmkDesk desk = new VmkDesk(this);
    private final Object ime = new Object(), idLock = new Object();
    private final VmkMark mark = new VmkMark();
    private volatile Context app;
    private volatile VmkLink link;
    private volatile int linkId;
    private volatile int cardSeen;
    /** The last ask: what start() needs. */
    private volatile String token = "", askName = "";
    private volatile InetAddress peer;
    private volatile Pending pending;
    /** 2.67: the last ask wants to hear of text fields. */
    private volatile boolean wantFocus;

    /** A session that waits for its 200 to be read and then runs. */
    private static final class Pending {
        final int id;
        final VmkLink link;
        final Helper helper;
        final String name;
        boolean focus;
        Pending(int id, VmkLink link, Helper helper, String name) {
            this.id = id;
            this.link = link;
            this.helper = helper;
            this.name = name;
        }
    }

    VmkServe() {}

    private static long now() { return SystemClock.elapsedRealtime(); }

    private void log(String line) {
        Context c = app;
        if (c != null) LinkLog.get(c).add(LinkLogFmt.K_ADB, "MOUSE AND KEYBOARD: " + line);
    }

    // ------------------------------------------------------------------ the route

    @Override public boolean takes(String path) { return path.startsWith("/control/"); }

    @Override public PackRoutes.Reply take(Context c, String method, String path, String body, InetAddress from,
                                           String deviceId, String deviceName, String deviceToken) {
        app = c.getApplicationContext();
        if (!"/control/open".equals(path)) return new PackRoutes.Reply(404, "{\"error\":\"no such route\"}");
        if (!"POST".equals(method)) return new PackRoutes.Reply(405, "{\"error\":\"wrong method\"}");
        boolean focus;
        try {
            JSONObject j = new JSONObject(body);
            if (j.getInt("v") != 1) return new PackRoutes.Reply(400, "{\"error\":\"unknown version\"}");
            focus = j.optBoolean("focus", false);
        } catch (JSONException e) {
            return new PackRoutes.Reply(400, "{\"error\":\"bad request\"}");
        }
        if (!AdbAutoConnect.paired(app)) return new PackRoutes.Reply(503, "{\"code\":\"noadb\",\"error\":\"set up ADB LAB on the TV first\"}");
        PackRoutes.Reply r;
        synchronized (this) {
            // a second phone must not change what a running request holds
            boolean free = !desk.busy(now());
            if (free) {
                token = deviceToken;
                peer = from;
                askName = deviceName;
                wantFocus = focus;
            }
            r = desk.open(deviceId, deviceName, now());
        }
        Pending p = pending;
        if (r.status == 200 && p != null) {
            pending = null;
            link = p.link;   // before the thread, so a stop from the TV cannot miss it
            linkId = p.id;
            worker("deck-vmk", () -> session(p));
        }
        return r;
    }

    // ------------------------------------------------------------------ the desk's host

    @Override public boolean allowed(String deviceId) { return ids().contains(deviceId); }

    @Override public void grant(String deviceId) {
        synchronized (idLock) {
            Set<String> s = ids();
            s.add(deviceId);
            prefs().edit().putString(PREF_ALLOWED, String.join(",", s)).apply();
        }
        log("ALLOWED ON THE TV");
    }

    @Override public void card(int id, String name) {
        log("ASKED");
        Handler main = new Handler(Looper.getMainLooper());
        main.post(() -> {
            try {
                Context from = PsService.live != null ? PsService.live : app;
                from.startActivity(new Intent(app, VmkAskActivity.class).putExtra(VmkAskActivity.EXTRA_ID, id)
                        .putExtra(VmkAskActivity.EXTRA_NAME, name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } catch (Throwable t) {
                desk.noCard(id, now());
            }
        });
        main.postDelayed(() -> {
            if (cardSeen != id) desk.noCard(id, now());
        }, CARD_SEEN_MS);
    }

    @Override public void start(int id) {
        final String t = token, name = askName;
        final InetAddress from = peer;
        worker("deck-vmk-start", () -> {
            Helper h = null;
            try {
                if (!ensureAdb()) { desk.failed(id, "noadb", now()); return; }
                h = helper(imeBefore());
                String said = h.line();
                if (said == null || !said.startsWith("READY ")) {
                    log("HELPER SAID " + (said != null && said.matches("NO (OPEN|MAKE) [A-Z0-9]{2,16}") ? said : "NOTHING"));
                    desk.failed(id, "nohid", now());
                    return;
                }
                byte[] session = new byte[8], salt = new byte[16];
                rnd.nextBytes(session);
                rnd.nextBytes(salt);
                VmkLink l = new VmkLink(from, session, VmkWire.key(t, salt, session));
                Pending waits = new Pending(id, l, h, name);
                // only a phone that asked, and only when the overlay service can see
                waits.focus = wantFocus && PsService.live != null;
                pending = waits;
                String json = "{\"port\":" + l.port() + ",\"session\":\"" + VmkWire.hex(session) + "\",\"salt\":\"" + VmkWire.hex(salt)
                        + "\",\"mouse\":true,\"keyboard\":true,\"text\":" + said.equals("READY 1") + ",\"focus\":" + waits.focus + "}";
                if (desk.ready(id, json, now())) {
                    h = null;   // the session owns it now
                    // a phone that never reads its answer: this ends the waiting session
                    new Handler(Looper.getMainLooper()).postDelayed(() -> desk.busy(now()), VmkDesk.READY_MS + 500);
                } else {
                    pending = null;
                    l.close();
                }
            } catch (IOException | GeneralSecurityException e) {
                log("COULD NOT START: " + e.getClass().getSimpleName());
                desk.failed(id, "nohid", now());
            } finally {
                if (h != null) h.quit();
            }
        });
    }

    /** The helper of the session that waits or runs. */
    private void session(Pending p) {
        Helper h = p.helper;
        worker("deck-vmk-helper", () -> {
            try {
                h.noLimit();
                while (h.line() != null) { /* what it says is only for the CHECK */ }
            } catch (IOException ignored) {
                // closed
            }
            if (!h.closing) p.link.stop(VmkLink.BYE_HELPER);
        });
        log("WAITING FOR THE PHONE");
        boolean[] marked = {false};
        Handler main = new Handler(Looper.getMainLooper());
        VmkWatch watch = p.focus ? new VmkWatch(p.link) : null;
        if (watch != null) p.link.joined = () -> main.post(watch::start);
        boolean connected = p.link.run(command -> {
            if (watch != null && (command[0] == VmkInput.CMD_OPEN || command[0] == VmkInput.CMD_CLOSE)) main.post(watch::keyboard);
            if (!marked[0]) {
                marked[0] = true;
                mark.show(app, p.name);
            }
            h.send(command);
        }, VmkLink.WINDOW_MS, VmkLink.SILENCE_MS);
        log(connected ? "ENDED AFTER " + p.link.messages + " MESSAGES" : "THE PHONE DID NOT CONNECT");
        h.quit();
        mark.hide();
        if (watch != null) main.post(watch::stop);
        desk.ended(p.id);
        if (linkId == p.id) link = null;
        if (!desk.busy(now())) restoreIme();
    }

    @Override public void end(int id, int reason) {
        Pending p = pending;
        if (p != null && p.id == id) {
            pending = null;
            p.link.close();
            worker("deck-vmk-drop", p.helper::quit);
            return;
        }
        VmkLink l = link;
        // the BYE goes over the network, so not on the caller's thread (it may be the main one)
        if (l != null && linkId == id) worker("deck-vmk-end", () -> l.stop(reason));
    }

    // ------------------------------------------------------------------ the card (main thread)

    /** Milliseconds left, or -1 when this request no longer asks. */
    long cardLeft(int id) { return desk.cardUp(id, now()) ? desk.cardLeft(now()) : -1; }

    void shown(int id) { cardSeen = id; }

    /** OK on the card. Nothing but VmkAskActivity calls this. */
    void yes(int id) { desk.permit(id, now()); }

    void no(int id) {
        if (desk.refuse(id, now())) log("REFUSED ON THE TV");
    }

    // ------------------------------------------------------------------ what Deck's screens use

    @Override public boolean allowed(Context c, String deviceId) {
        app = c.getApplicationContext();
        return allowed(deviceId);
    }

    @Override public String controller() { return desk.controller(now()); }

    @Override public void forget(Context c, String deviceId) {
        app = c.getApplicationContext();
        synchronized (idLock) {
            Set<String> s = ids();
            if (deviceId == null) s.clear();
            else s.remove(deviceId);
            prefs().edit().putString(PREF_ALLOWED, String.join(",", s)).apply();
        }
        desk.stop(deviceId);
    }

    @Override public void stop() { desk.stop(null); }

    @Override public void recover(Context c) {
        app = c.getApplicationContext();
        if (prefs().getString(PREF_IME, null) == null) return;
        worker("deck-vmk-recover", () -> {
            if (!desk.busy(now()) && ensureAdb()) restoreIme();
        });
    }

    // ------------------------------------------------------------------ the on-screen keyboard setting

    /** The value to put back later, saved before anything changes it. A value left from a crash wins over the current one. */
    private String imeBefore() {
        synchronized (ime) {
            String kept = prefs().getString(PREF_IME, null);
            if (kept != null) return kept;
            AdbResult r = AdbBridges.shell("settings get secure " + VmkHelper.IME);
            String v = r.isOk() && r.text != null ? r.text.trim() : "";
            if (!v.matches("null|[0-9]{1,2}")) return "skip";
            prefs().edit().putString(PREF_IME, v).commit();
            return v;
        }
    }

    private void restoreIme() {
        synchronized (ime) {
            String v = prefs().getString(PREF_IME, null);
            if (v == null) return;
            if (!v.matches("null|[0-9]{1,2}") || AdbBridges.shell("null".equals(v)
                    ? "settings delete secure " + VmkHelper.IME : "settings put secure " + VmkHelper.IME + " " + v).isOk()) {
                prefs().edit().remove(PREF_IME).apply();
            }
        }
    }

    // ------------------------------------------------------------------ the CHECK

    @Override public void check(Context c, java.util.function.Consumer<String> said) {
        app = c.getApplicationContext();
        worker("deck-vmk-check", () -> {
            final String line;
            if (desk.busy(now())) {
                line = "A PHONE IS IN CONTROL. END THAT FIRST.";
            } else {
                line = VmkCheck.line(runCheck());
                restoreIme();
                log("CHECK " + line);
            }
            new Handler(Looper.getMainLooper()).post(() -> said.accept(line));
        });
    }

    private VmkCheck.Found runCheck() {
        VmkCheck.Found f = new VmkCheck.Found();
        if (!ensureAdb()) return f;
        f.adb = true;
        Helper h = null;
        try {
            h = helper(imeBefore());
            String said = h.line();
            if (said == null) return f;
            f.helper = true;
            if (said.startsWith("NO ")) {
                String[] p = said.split(" ");
                f.uhid = p.length == 3 && "MAKE".equals(p[1]);
                f.detail = p.length == 3 ? p[2] : "";
                return f;
            }
            f.uhid = f.made = true;
            f.clipboard = said.equals("READY 1");
            f.seen = waitFor(() -> listed(VmkHid.NAMES[VmkHid.MOUSE]) && listed(VmkHid.NAMES[VmkHid.MEDIA]));
            f.plainNotKeyboard = !alphabetic(VmkHid.NAMES[VmkHid.MOUSE]) && !alphabetic(VmkHid.NAMES[VmkHid.MEDIA]);
            h.send(VmkInput.command(VmkInput.CMD_OPEN, new byte[0]));
            String kb = h.line();
            f.setting = kb != null && kb.endsWith(" 1");
            f.keyboardSeen = waitFor(() -> listed(VmkHid.NAMES[VmkHid.KEYBOARD]));
            f.keyboardCounted = f.keyboardSeen && waitFor(() -> alphabetic(VmkHid.NAMES[VmkHid.KEYBOARD])
                    && app.getResources().getConfiguration().keyboard == Configuration.KEYBOARD_QWERTY);
            h.send(VmkInput.command(VmkInput.CMD_CLOSE, new byte[0]));
            String gone = h.line();
            f.setting &= gone != null && gone.endsWith(" 1");
            f.keyboardGone = f.keyboardSeen && waitFor(() -> !listed(VmkHid.NAMES[VmkHid.KEYBOARD]));
        } catch (IOException e) {
            log("CHECK STOPPED: " + e.getClass().getSimpleName());
        } finally {
            if (h != null) h.quit();
        }
        return f;
    }

    private interface Test { boolean ok(); }

    private static boolean waitFor(Test t) {
        long end = now() + 3_000;
        while (now() < end) {
            if (t.ok()) return true;
            SystemClock.sleep(150);
        }
        return t.ok();
    }

    /** True when an input device whose name starts so is there. A device with two parts gets a word added to its name. */
    private static boolean listed(String name) {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && d.getName().startsWith(name)) return true;
        }
        return false;
    }

    private static boolean alphabetic(String name) {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && d.getName().startsWith(name) && d.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ the helper

    /** The helper's socket, once it has shown the token. Closing it ends the helper and its devices. */
    private static final class Helper implements Closeable {
        private final Socket socket;
        private final BufferedReader in;
        private final OutputStream out;
        volatile boolean closing;

        Helper(Socket socket, BufferedReader in) throws IOException {
            this.socket = socket;
            this.in = in;
            this.out = socket.getOutputStream();
        }

        synchronized void send(byte[] command) throws IOException { out.write(command); }

        String line() throws IOException { return in.readLine(); }

        /** While a session runs the helper has nothing to say for as long as it likes. */
        void noLimit() throws IOException { socket.setSoTimeout(0); }

        /** Asks it to end, then waits a moment for it to restore things before the socket goes. */
        void quit() {
            closing = true;
            try {
                send(VmkInput.command(VmkInput.CMD_QUIT, new byte[0]));
                socket.shutdownOutput();
                Thread.sleep(1_500);
            } catch (IOException ignored) {
                // it is gone already
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            close();
        }

        @Override public void close() {
            closing = true;
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private Helper helper(String imeBefore) throws IOException {
        try (ServerSocket ss = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            String secret = TvAdbWire.hex(rnd, 16);
            String apk = app.getApplicationInfo().sourceDir;
            if (!apk.matches("[A-Za-z0-9_./~=+-]+")) throw new IOException("no command");
            String command = "trap '' HUP; CLASSPATH=" + apk + " app_process /system/bin com.nokoding.deck.VmkHelper " + ss.getLocalPort()
                    + " " + secret + " " + imeBefore + " </dev/null >/dev/null 2>&1 & echo started";
            if (!AdbBridges.shell(command).isOk()) throw new IOException("adb refused");
            long end = now() + 8_000;
            while (now() < end) {
                ss.setSoTimeout((int) Math.max(1, end - now()));
                Socket s = ss.accept();
                s.setSoTimeout(3_000);
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                String said = in.readLine();
                if (said != null && MessageDigest.isEqual(said.getBytes(StandardCharsets.UTF_8), secret.getBytes(StandardCharsets.UTF_8))) {
                    s.setTcpNoDelay(true);
                    s.setSoTimeout(12_000);   // a stuck helper cannot hang a start or a check
                    return new Helper(s, in);
                }
                s.close();   // someone else on this TV: not our helper
            }
        }
        throw new IOException("the helper did not call");
    }

    // ------------------------------------------------------------------ small things

    /** A connection of Deck's own, also after Wireless debugging picked a new port. */
    private boolean ensureAdb() { return AdbAutoConnect.retry(app); }

    private SharedPreferences prefs() { return app.getSharedPreferences("deck", Context.MODE_PRIVATE); }

    private Set<String> ids() {
        HashSet<String> out = new HashSet<>();
        for (String s : prefs().getString(PREF_ALLOWED, "").split(",")) if (!s.isEmpty()) out.add(s);
        return out;
    }

    private static void worker(String name, Runnable r) {
        Thread t = new Thread(() -> {
            try { r.run(); } catch (Throwable ignored) { /* a failed try never hurts the launcher */ }
        }, name);
        t.setDaemon(true);
        t.start();
    }
}
