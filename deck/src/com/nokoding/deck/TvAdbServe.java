package com.nokoding.deck;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 2.53: the Android side of the one tap. It answers the /adb routes (TvAdbRoutes), shows the card (TvAdbAskActivity),
 * opens the pairing window through the helper (TvAdbHelper) and keeps the list of allowed phones. Created by name
 * (PhoneAdbDoors, kept by proguard-rules.pro). The public build leaves every TvAdb file out. Not run on a TV.
 */
final class TvAdbServe implements PhoneAdbDoor, TvAdbRoutes.Host {
    private static final long CARD_SEEN_MS = 8_000;

    private final SecureRandom rnd = new SecureRandom();
    private final TvAdbDesk desk = new TvAdbDesk();
    private final TvAdbRoutes routes = new TvAdbRoutes(desk, this);
    private volatile Context app;
    private volatile String cardSeen = "";

    TvAdbServe() {}

    // ------------------------------------------------------------------ the routes

    @Override public boolean takes(String path) { return path.startsWith("/adb/"); }

    @Override public PackRoutes.Reply take(Context c, NoteHttp.Head head, InputStream body, String deviceId, String deviceName) {
        app = c.getApplicationContext();
        String text = "";
        if ("POST".equals(head.method) && head.contentLength > 0) {
            if (head.contentLength > TvAdbRoutes.BODY_MAX) return new PackRoutes.Reply(413, "{\"error\":\"body too big\"}");
            try {
                byte[] buf = new byte[(int) head.contentLength];
                int n = 0;
                while (n < buf.length) {
                    int r = body.read(buf, n, buf.length - n);
                    if (r < 0) return new PackRoutes.Reply(400, "{\"error\":\"short body\"}");
                    n += r;
                }
                text = new String(buf, StandardCharsets.UTF_8);
            } catch (IOException e) {
                return new PackRoutes.Reply(400, "{\"error\":\"short body\"}");
            }
        }
        return routes.handle(head.method, head.path, text, deviceId, deviceName);
    }

    @Override public long now() { return SystemClock.elapsedRealtime(); }

    @Override public String newId() { return TvAdbWire.hex(rnd, 16); }

    @Override public void log(String line) {
        Context c = app;
        if (c != null) LinkLog.get(c).add(LinkLogFmt.K_ADB, line);
    }

    @Override public boolean allowed(String deviceId) { return book().knows(deviceId); }

    @Override public void start(TvAdbDesk.Request r) {
        worker("deck-adb-ask", () -> {
            if (Build.VERSION.SDK_INT < 29) { fail(r, "nocheck"); return; }
            // no card unless the pairing could really be opened afterwards
            int port = connectPort();
            if (port == TvAdbWire.PORT_UNKNOWN) { fail(r, "noport"); return; }
            if (port < 0) { fail(r, "noadb"); return; }
            if (port == 0) { fail(r, "wifioff"); return; }
            if (!desk.asking(r.id, now())) return;
            cardSeen = "";
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    Context from = PsService.live != null ? PsService.live : app;
                    from.startActivity(new Intent(app, TvAdbAskActivity.class).putExtra(TvAdbAskActivity.EXTRA_ID, r.id)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
                } catch (Throwable t) {
                    fail(r, "nocard");
                }
            });
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (!r.id.equals(cardSeen) && r.state == TvAdbDesk.ASKING) fail(r, "nocard");
            }, CARD_SEEN_MS);
        });
    }

    @Override public void done(TvAdbDesk.Request r, boolean ok) {
        if (ok) paired(r);
        else fail(r, "pairfail");
    }

    @Override public int connectPort() {
        if (!ensureAdb()) return -1;
        AdbResult r = AdbBridges.shell(TvAdbWire.PORT_CALL);
        int p = r.isOk() ? TvAdbWire.parcelPort(r.text) : 0;
        if (p == 0) p = TvAdbWire.ownPort(AdbBridges.get().where());
        if (p == 0) p = find("_adb-tls-connect._tcp", null, 5_000);
        if (p > 0) return p;
        r = AdbBridges.shell(TvAdbWire.WIFI_CALL);
        return r.isOk() ? TvAdbWire.noPort(r.text) : -1;
    }

    @Override public void openLab() {
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                HomeActivity.wantAdbLab = true;
                Context from = PsService.live != null ? PsService.live : app;
                from.startActivity(new Intent(app, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            } catch (Throwable ignored) {
                log(TvAdbText.log("COULD NOT OPEN ADB LAB", ""));
            }
        });
    }

    // ------------------------------------------------------------------ the card (main thread)

    /** {question name, check code, milliseconds left}, or null when this request no longer asks. */
    String[] card(String id) {
        TvAdbDesk.Request r = desk.current(now());
        if (r == null || !r.id.equals(id) || r.state != TvAdbDesk.ASKING) return null;
        return new String[]{r.name, r.key.code, String.valueOf(Math.max(0, r.until - now()))};
    }

    /** The card has the focus. */
    void shown(String id) {
        if (id.equals(cardSeen)) return;
        cardSeen = id;
        log(TvAdbText.log("CARD SHOWN", ""));
    }

    /** OK on the card. Nothing but TvAdbAskActivity calls this. */
    void allow(String id) {
        TvAdbDesk.Request now = desk.current(now());
        if (now == null || !now.id.equals(id)) return;
        boolean stillPaired = false;
        for (PairBook.Device d : NoteHub.get(app).devices()) if (d.id.equals(now.deviceId)) stillPaired = true;
        if (!stillPaired) { fail(now, "unpaired"); return; }
        final TvAdbDesk.Request r = desk.allow(id, now());
        if (r == null) return;
        log(TvAdbText.log("ALLOWED ON THE TV", r.name));
        worker("deck-adb-pair", () -> open(r));
    }

    void refuse(String id) {
        if (desk.refuse(id, now())) log(TvAdbText.log("REFUSED ON THE TV", ""));
    }

    void cardGone(String id) {
        if (desk.cardGone(id, now())) log(TvAdbText.log("CARD CLOSED WITHOUT AN ANSWER", ""));
    }

    // ------------------------------------------------------------------ pairing

    private void fail(TvAdbDesk.Request r, String why) {
        if (desk.fail(r.id, why, now())) log(TvAdbText.log("FAILED", why));
    }

    private void paired(TvAdbDesk.Request r) {
        if (!desk.paired(r.id, now())) return;
        synchronized (this) {
            TvAdbBook b = book();
            b.remember(r.deviceId, r.key.fingerprint, r.key.code, r.name);
            prefs().edit().putString(TvAdbBook.PREF, b.save()).apply();
        }
        log(TvAdbText.log("PAIRED", r.name));
    }

    private void open(TvAdbDesk.Request r) {
        String service = TvAdbWire.serviceName(rnd), password = TvAdbWire.password(rnd);
        try (Helper h = helper()) {
            h.out.println(TvAdbWire.pairLine(service, password, r.key.fingerprint));
            String said = h.in.readLine();
            if (said == null || !said.startsWith("OPEN ")) {
                log(TvAdbText.log("HELPER SAID", said == null ? "NOTHING" : TvAdbText.name(said)));
                fail(r, "helper");
                return;
            }
            int connect = TvAdbWire.openPort(said);
            if (connect == 0) connect = connectPort();   // the helper opened the window but Android gave it no port
            if (connect <= 0) { fail(r, connect == 0 ? "wifioff" : "noport"); return; }
            int pair = find("_adb-tls-pairing._tcp", service, 8_000);   // 0: the phone looks for the name itself
            String secret = Base64.getEncoder().encodeToString(r.key.encrypt(password.getBytes(StandardCharsets.US_ASCII)));
            if (!desk.ready(r.id, pair, connect, service, secret, now())) return;
            log(TvAdbText.log("PAIRING WINDOW OPEN", ""));
            h.socket.setSoTimeout(500);
            boolean helperGone = false;
            while (true) {
                TvAdbDesk.Request cur = desk.current(now());
                if (cur != r || cur.state != TvAdbDesk.READY) break;
                if (helperGone) { fail(r, "helper"); break; }
                try {
                    String line = h.in.readLine();
                    if (line == null) helperGone = true;
                    else if ("PAIRED".equals(line)) paired(r);
                } catch (SocketTimeoutException tick) {
                    // look at the request again
                }
            }
            h.out.println("CLOSE");
            log(TvAdbText.log("PAIRING WINDOW CLOSED", ""));
        } catch (Exception e) {
            log(TvAdbText.log("HELPER FAILED", e.getClass().getSimpleName()));
            fail(r, "helper");
        }
    }

    /** The helper's socket, once it has shown the token. Closing it closes the pairing window. */
    private static final class Helper implements Closeable {
        final Socket socket;
        final BufferedReader in;
        final PrintStream out;

        Helper(Socket socket, BufferedReader in, PrintStream out) {
            this.socket = socket;
            this.in = in;
            this.out = out;
        }

        @Override public void close() throws IOException { socket.close(); }
    }

    private Helper helper() throws IOException {
        try (ServerSocket ss = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            String token = TvAdbWire.hex(rnd, 16);
            String command = TvAdbWire.command(app.getApplicationInfo().sourceDir, ss.getLocalPort(), token);
            if (command == null) throw new IOException("no command");
            if (!AdbBridges.shell(command).isOk()) throw new IOException("adb refused");
            long end = now() + 8_000;
            while (now() < end) {
                ss.setSoTimeout((int) Math.max(1, end - now()));
                Socket s = ss.accept();
                s.setSoTimeout(3_000);
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                String said = in.readLine();
                if (said != null && MessageDigest.isEqual(said.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
                    s.setSoTimeout(10_000);
                    return new Helper(s, in, new PrintStream(s.getOutputStream(), true, "UTF-8"));
                }
                s.close();   // someone else on this TV: not our helper
            }
        }
        throw new IOException("the helper did not call");
    }

    // ------------------------------------------------------------------ Deck's own adb

    /** A connection of Deck's own, also after Wireless debugging picked a new port. */
    private boolean ensureAdb() {
        if (AdbAutoConnect.retry(app)) return true;
        if (!AdbAutoConnect.paired(app)) return false;
        int port = find("_adb-tls-connect._tcp", null, 5_000);
        if (port == 0) return false;
        String host = NoteNet.address(app);
        return !host.isEmpty() && AdbBridges.connect(host, port).isOk();
    }

    /** The port this TV itself announces for a service, or 0. wanted null takes any name. */
    @SuppressWarnings("deprecation")
    private int find(String type, String wanted, long ms) {
        final NsdManager nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        if (nsd == null) return 0;
        final LinkedBlockingQueue<NsdServiceInfo> found = new LinkedBlockingQueue<>();
        NsdManager.DiscoveryListener l = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String t, int e) { }
            @Override public void onStopDiscoveryFailed(String t, int e) { }
            @Override public void onDiscoveryStarted(String t) { }
            @Override public void onDiscoveryStopped(String t) { }
            @Override public void onServiceLost(NsdServiceInfo i) { }
            @Override public void onServiceFound(NsdServiceInfo i) {
                if (wanted == null || TvAdbWire.sameService(i.getServiceName(), wanted)) found.offer(i);
            }
        };
        try {
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l);
        } catch (RuntimeException e) {
            return 0;
        }
        try {
            List<String> own = ownAddresses(app);
            long end = now() + ms;
            while (now() < end) {
                NsdServiceInfo i = found.poll(end - now(), TimeUnit.MILLISECONDS);
                if (i == null) break;
                final LinkedBlockingQueue<NsdServiceInfo> resolved = new LinkedBlockingQueue<>();
                nsd.resolveService(i, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo s, int e) { resolved.offer(new NsdServiceInfo()); }
                    @Override public void onServiceResolved(NsdServiceInfo s) { resolved.offer(s); }
                });
                NsdServiceInfo s = resolved.poll(2_000, TimeUnit.MILLISECONDS);
                if (s != null && s.getHost() != null && own.contains(s.getHost().getHostAddress())) return s.getPort();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException ignored) {
            // no port found
        } finally {
            try { nsd.stopServiceDiscovery(l); } catch (RuntimeException ignored) {}
        }
        return 0;
    }

    // ------------------------------------------------------------------ the allowed phones

    private SharedPreferences prefs() { return app.getSharedPreferences("deck", Context.MODE_PRIVATE); }

    private synchronized TvAdbBook book() { return TvAdbBook.load(prefs().getString(TvAdbBook.PREF, "")); }

    @Override public ArrayList<String[]> phones(Context c) {
        app = c.getApplicationContext();
        ArrayList<String[]> out = new ArrayList<>();
        for (TvAdbBook.Phone p : book().phones) out.add(new String[]{p.fingerprint, p.name, p.code});
        return out;
    }

    @Override public void forget(Context c, String fingerprint, java.util.function.Consumer<String> said) {
        app = c.getApplicationContext();
        synchronized (this) {
            TvAdbBook b = book();
            b.remove(fingerprint);
            prefs().edit().putString(TvAdbBook.PREF, b.save()).apply();
        }
        desk.forget(fingerprint, now());
        log(TvAdbText.log("FORGOT A PHONE", ""));
        worker("deck-adb-forget", () -> {
            String answer = null;
            if (ensureAdb()) {
                try (Helper h = helper()) {
                    h.out.println(TvAdbWire.unpairLine(fingerprint));
                    answer = h.in.readLine();
                } catch (Exception e) {
                    log(TvAdbText.log("HELPER FAILED", e.getClass().getSimpleName()));
                }
            }
            final String line = "UNPAIRED".equals(answer) ? "Forgotten and unpaired in Android"
                    : "NOTPAIRED".equals(answer) ? "Forgotten. Android no longer had it"
                    : "Forgotten in Visor only. Remove it under Wireless debugging too";
            log(TvAdbText.log("UNPAIR", "UNPAIRED".equals(answer) ? "DONE" : "NOTPAIRED".equals(answer) ? "NOTHING TO DO" : "NOT DONE"));
            new Handler(Looper.getMainLooper()).post(() -> said.accept(line));
        });
    }

    private static void worker(String name, Runnable r) {
        Thread t = new Thread(() -> {
            try { r.run(); } catch (Throwable ignored) { /* a failed try never hurts the launcher */ }
        }, name);
        t.setDaemon(true);
        t.start();
    }

    /** Every IPv4 address this device has, so the search only accepts Deck's own wireless debugging. */
    private static List<String> ownAddresses(Context c) {
        ArrayList<String> out = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
            while (e != null && e.hasMoreElements()) {
                Enumeration<InetAddress> as = e.nextElement().getInetAddresses();
                while (as.hasMoreElements()) {
                    InetAddress a = as.nextElement();
                    if (a instanceof Inet4Address) out.add(a.getHostAddress());
                }
            }
        } catch (Throwable ignored) { /* the Wi-Fi address below still works */ }
        String wifi = NoteNet.address(c);
        if (!wifi.isEmpty() && !out.contains(wifi)) out.add(wifi);
        return out;
    }
}
