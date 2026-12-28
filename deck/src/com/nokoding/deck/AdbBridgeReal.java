package com.nokoding.deck;

import android.content.Context;
import android.os.Build;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

import javax.net.ssl.SSLSocket;

/**
 * 2.30: the real AdbBridge. It wraps AdbCClient with the Android parts: the key store in private files, the TLS key
 * export, the TV's own addresses and the saved connection. Only the private build (VISOR_NET=1, INTERNET in the
 * manifest) contains this class. The public build leaves it and every AdbC class out, see tools/build.sh, so it has
 * no adb client and no sockets code for it. AdbBridgeLoader finds this class by name. Not run on a TV.
 */
final class AdbBridgeReal implements AdbBridge {
    private final Context app;
    private final AdbCClient client;

    /** Called by AdbBridgeLoader through reflection. */
    AdbBridgeReal(Context c) {
        app = c.getApplicationContext();
        client = new AdbCClient(new AdbCClient.Env() {
            @Override public AdbCKeys keys() throws GeneralSecurityException, IOException { return AdbCKeyStore.get(app); }

            @Override public byte[] export(SSLSocket s) throws IOException { return AdbCExport.export(s); }

            @Override public String keyName() { return AdbCClient.keyName(Build.MODEL); }

            @Override public List<String> ownAddresses() { return own(app); }

            @Override public boolean tlsAvailable() { return Build.VERSION.SDK_INT >= 29; }

            @Override public void saveConnection(String host, int port) { AdbCKeyStore.saveConnection(app, host, port); }

            @Override public void log(String line) { AdbLabRunner.note(line); }
        });
    }

    /** Every IPv4 address this device has, plus the one Deck already uses for its LAN link. */
    static List<String> own(Context c) {
        ArrayList<String> out = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
            while (e != null && e.hasMoreElements()) {
                NetworkInterface ni = e.nextElement();
                Enumeration<InetAddress> as = ni.getInetAddresses();
                while (as.hasMoreElements()) {
                    InetAddress a = as.nextElement();
                    if (a instanceof Inet4Address) out.add(a.getHostAddress());
                }
            }
        } catch (Throwable ignored) { /* the fallback below still gives the Wi-Fi address */ }
        String wifi = NoteNet.address(c);
        if (!wifi.isEmpty() && !out.contains(wifi)) out.add(wifi);
        return out;
    }

    @Override public boolean available() { return true; }

    @Override public String name() { return "VISOR ADB CLIENT"; }

    @Override public AdbResult pair(String host, int port, String code) {
        if (!AdbCExport.available()) return AdbResult.failed("PAIRING NEEDS ANDROID 12 OR NEWER. THIS TV HAS ANDROID " + Build.VERSION.RELEASE);
        return client.pair(host, port, code);
    }

    @Override public AdbResult connect(String host, int port) { return client.connect(host, port); }

    @Override public AdbResult shell(String cmd) { return client.shell(cmd); }

    @Override public AdbResult disconnect() {
        client.disconnect();
        return AdbResult.ok("DISCONNECTED");
    }

    @Override public boolean connected() { return client.connected(); }

    @Override public String where() { return client.where(); }

    @Override public boolean hasKey() { return AdbCKeyStore.exists(app); }

    @Override public AdbResult forget() {
        client.disconnect();
        boolean had = AdbCKeyStore.forget(app);
        return AdbResult.ok(had ? "KEY AND SAVED CONNECTION DELETED. THE TV NEEDS PAIRING AGAIN" : "THERE WAS NO KEY AND NO SAVED CONNECTION");
    }

    @Override public String savedConnection() { return AdbCKeyStore.savedConnection(app); }
}
