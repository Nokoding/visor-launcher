package com.nokoding.deck;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.List;

/**
 * 2.47: the connected Wi Fi's name and the list of networks. Android hides the name from an app without the location
 * permission, and Deck asks for none, so both come from `cmd wifi` over Deck's own ADB. Without ADB the tile says
 * CONNECTED. Nothing here is saved, and a password only passes through join().
 */
final class WifiHost {
    private WifiHost() {}

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long STALE_MS = 20_000, SCAN_WAIT_MS = 3500, CHECK_MS = 8000, ASK_MS = 15_000;
    static final String NOT_CONNECTED = "NOT CONNECTED", CONNECTED = "CONNECTED";
    static final String ADB_GONE = "ADB IS GONE. ON THE TV TURN ON WIRELESS DEBUGGING, THEN ADB LAB, CONNECT.";

    private static String netNow = "";
    private static long netAt;
    private static String name, nameNet = "";
    private static long nameAt;
    private static volatile boolean reading, scanning, joining;
    /** The last list, or null before the first scan has answered. */
    private static List<WifiPlan.Net> rows;

    /** The Wi Fi network Android is on, as a key that changes when it changes. Empty when there is none. */
    static String network(Context c) {
        // the tile asks on every frame it draws, Android is asked once a second
        long now = SystemClock.elapsedRealtime();
        if (netAt == 0 || now - netAt >= 1000) {
            netNow = read(c);
            netAt = now;
        }
        return netNow;
    }

    @SuppressWarnings("deprecation")
    private static String read(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return n.toString();
            }
        } catch (Throwable ignored) {}
        return "";
    }

    /** The name, CONNECTED when it cannot be read, or NOT CONNECTED. Never blocks: call refresh to fetch the name. */
    static String label(Context c) {
        String net = network(c);
        if (net.isEmpty()) return NOT_CONNECTED;
        return name != null && net.equals(nameNet) ? name : CONNECTED;
    }

    /** Reads the name over ADB in the background when it is missing or old. then runs on the main thread if it changed. */
    static void refresh(Context c, Runnable then) {
        final Context app = c.getApplicationContext();
        final String net = network(app);
        long now = SystemClock.elapsedRealtime();
        if (net.isEmpty() || reading || (net.equals(nameNet) && now - nameAt < STALE_MS)) return;
        reading = true;
        Closer.worker("deck-wifi-name", () -> {
            String got = null;
            try {
                if (AdbAutoConnect.ensure(app)) {
                    AdbResult r = AdbBridges.shell(WifiPlan.STATUS);
                    if (r.isOk()) got = WifiPlan.connected(r.text);
                }
            } catch (Throwable ignored) {}
            final String value = got;
            MAIN.post(() -> {
                reading = false;
                boolean changed = !net.equals(nameNet) || (value == null ? name != null : !value.equals(name));
                name = value;
                nameNet = net;
                nameAt = SystemClock.elapsedRealtime();
                if (changed && then != null) then.run();
            });
        });
    }

    /** True when the list can be shown here: ADB is connected or can reconnect. */
    static boolean canList(Context c) {
        try {
            AdbLabRunner.ensureBridge(c);
            return AdbBridges.get().connected() || AdbAutoConnect.paired(c);
        } catch (Throwable t) {
            return false;
        }
    }

    static List<WifiPlan.Net> rows() { return rows; }

    static boolean scanning() { return scanning; }

    /** Scans and reads the list in the background. then runs on the main thread, problem is null when it worked. */
    static void scan(Context c, java.util.function.Consumer<String> then) {
        if (scanning) return;
        scanning = true;
        final Context app = c.getApplicationContext();
        Closer.worker("deck-wifi-scan", () -> {
            String problem = null;
            List<WifiPlan.Net> got = null;
            try {
                if (!AdbAutoConnect.ensure(app)) problem = "ADB DID NOT RECONNECT";
                else {
                    AdbBridges.shell(WifiPlan.SCAN);
                    SystemClock.sleep(SCAN_WAIT_MS);
                    AdbResult results = AdbBridges.shell(WifiPlan.RESULTS);
                    AdbResult saved = AdbBridges.shell(WifiPlan.SAVED);
                    AdbResult status = AdbBridges.shell(WifiPlan.STATUS);
                    if (!results.isOk()) problem = "THE TV DID NOT GIVE THE LIST";
                    else got = WifiPlan.rows(WifiPlan.scan(results.text), WifiPlan.saved(saved.text), WifiPlan.connected(status.text));
                }
            } catch (Throwable t) {
                problem = "THE SCAN FAILED";
            }
            final String why = problem;
            final List<WifiPlan.Net> list = got;
            MAIN.post(() -> {
                scanning = false;
                if (list != null) rows = list;
                then.accept(why);
            });
        });
    }

    /**
     * Joins a network in the background and looks again a few seconds later. say gets short lines on the main thread;
     * page runs when this Android does not let ADB join networks. The password is used once and kept nowhere.
     */
    static void join(Context c, String ssid, String type, String password, java.util.function.Consumer<String> say, Runnable page) {
        if (joining) { say.accept("STILL SWITCHING"); return; }
        joining = true;
        final Context app = c.getApplicationContext();
        Closer.worker("deck-wifi-join", () -> {
            try {
                if (!AdbAutoConnect.ensure(app)) { MAIN.post(() -> { say.accept("ADB DID NOT RECONNECT"); page.run(); }); return; }
                AdbResult r = AdbBridges.wifiJoin(ssid, type, password);
                int what = WifiPlan.outcome(r.isOk(), r.text);
                if (what == WifiPlan.REFUSED) {
                    MAIN.post(() -> { say.accept("THIS ANDROID DOES NOT LET ADB JOIN NETWORKS. PICK IT HERE."); page.run(); });
                    return;
                }
                if (what == WifiPlan.FAILED) { MAIN.post(() -> say.accept("THE TV DID NOT JOIN IT")); return; }
                SystemClock.sleep(CHECK_MS);
                if (!AdbAutoConnect.ensure(app)) { MAIN.post(() -> say.accept(ADB_GONE)); return; }
                AdbResult status = AdbBridges.shell(WifiPlan.STATUS);
                if (!status.isOk()) { MAIN.post(() -> say.accept(ADB_GONE)); return; }
                String now = WifiPlan.connected(status.text);
                MAIN.post(() -> say.accept(ssid.equals(now) ? "CONNECTED TO " + ssid : "NOT CONNECTED TO " + ssid + ", CHECK THE PASSWORD"));
            } catch (Throwable t) {
                MAIN.post(() -> say.accept("SWITCH FAILED"));
            } finally {
                joining = false;
                nameAt = 0;
            }
        });
    }

    // ---- the password question: asked by the control center, answered on Deck's own screen (a menu has no keyboard)

    private static String askSsid, askType;
    private static long askAt;

    static void ask(String ssid, String type) {
        askSsid = ssid;
        askType = type;
        askAt = SystemClock.elapsedRealtime();
    }

    /** {name, type} of a fresh question, once; else null. */
    static String[] takeAsk() {
        String s = askSsid, t = askType;
        askSsid = askType = null;
        return s == null || SystemClock.elapsedRealtime() - askAt > ASK_MS ? null : new String[]{s, t};
    }
}
