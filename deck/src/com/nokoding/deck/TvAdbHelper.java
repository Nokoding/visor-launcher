package com.nokoding.deck;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * 2.53: opens one Android pairing window with a password Deck chose, and forgets paired keys. NOT part of the app's
 * process: Deck's own adb client starts it with app_process as the shell user, which holds MANAGE_DEBUGGING. It talks to
 * android.debug.IAdbManager ("adb") by name. The password arrives on the loopback socket, never as an argument. The
 * window closes when Deck says so, when the socket closes and after LIFE_MS. It logs nothing. Read from Android 14's
 * source, not run on a TV.
 */
@android.annotation.SuppressLint({ "PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi" })
public final class TvAdbHelper {
    private static final long LIFE_MS = 100_000;

    private final Object adb;

    private TvAdbHelper(Object adb) { this.adb = adb; }

    /** Arguments: port, token. */
    public static void main(String[] args) {
        if (args.length < 2) return;
        try (Socket s = new Socket(InetAddress.getByName("127.0.0.1"), Integer.parseInt(args[0]))) {
            PrintStream out = new PrintStream(s.getOutputStream(), true, "UTF-8");
            out.println(args[1]);
            s.setSoTimeout(10_000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String line = in.readLine();
            if (line == null) return;
            try {
                Object binder = service("adb");
                Object adb = Class.forName("android.debug.IAdbManager$Stub").getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
                TvAdbHelper h = new TvAdbHelper(adb);
                String[] p = line.split(" ");
                if (p.length == 4 && "PAIR".equals(p[0])) h.pair(p[1], p[2], p[3], s, in, out);
                else if (p.length == 2 && "UNPAIR".equals(p[0])) h.unpair(p[1], out);
            } catch (Throwable t) {
                Throwable why = t.getCause() != null ? t.getCause() : t;
                out.println("FAIL " + why.getClass().getSimpleName());
            }
        } catch (Exception ignored) {
            // Deck is gone: there is nobody to tell
        }
        System.exit(0);
    }

    /** Android can answer null the first time it is asked for a service, so ask for a few seconds before giving up. */
    private static Object service(String name) throws Exception {
        Method get = Class.forName("android.os.ServiceManager").getMethod("getService", String.class);
        for (int i = 0; i < 30; i++) {
            Object binder = get.invoke(null, name);
            if (binder != null) return binder;
            Thread.sleep(100);
        }
        throw new IllegalStateException("no adb service");
    }

    private Object call(String method) throws Exception {
        return Class.forName("android.debug.IAdbManager").getMethod(method).invoke(adb);
    }

    private void pair(String service, String password, String fingerprint, Socket s, BufferedReader in, PrintStream out) throws Exception {
        int port = Math.max(0, (Integer) call("getAdbWirelessPort"));   // 0: Deck knows the port another way, or says so
        call("disablePairing");   // a pairing that was already open would be replaced without being closed
        boolean known = listed(fingerprint);
        Method enable = Class.forName("android.debug.IAdbManager").getMethod("enablePairingByQrCode", String.class, String.class);
        try {
            enable.invoke(adb, service, password);
            out.println("OPEN " + port + " " + (known ? "1" : "0"));
            boolean told = false;
            long end = System.currentTimeMillis() + LIFE_MS;
            s.setSoTimeout(500);
            while (System.currentTimeMillis() < end) {
                try {
                    String line = in.readLine();
                    if (line == null || "CLOSE".equals(line)) break;
                } catch (SocketTimeoutException tick) {
                    if (!known && !told && listed(fingerprint)) {
                        told = true;
                        out.println("PAIRED");
                    }
                }
            }
        } finally {
            call("disablePairing");
        }
    }

    /** Android's list of paired keys: each entry's device.guid is the fingerprint (AdbDebuggingManager). */
    private boolean listed(String fingerprint) throws Exception {
        Object[] all = (Object[]) call("getPairedDevices");
        if (all == null) return false;
        for (Object o : all) {
            Object device = o.getClass().getField("device").get(o);
            if (device != null && fingerprint.equals(device.getClass().getField("guid").get(device))) return true;
        }
        return false;
    }

    private void unpair(String fingerprint, PrintStream out) throws Exception {
        if (!listed(fingerprint)) {
            out.println("NOTPAIRED");
            return;
        }
        Class.forName("android.debug.IAdbManager").getMethod("unpairDevice", String.class).invoke(adb, fingerprint);
        for (int i = 0; i < 20; i++) {
            if (!listed(fingerprint)) {
                out.println("UNPAIRED");
                return;
            }
            Thread.sleep(100);
        }
        out.println("FAIL stilllisted");
    }
}
