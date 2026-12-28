package com.nokoding.visorlink;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 1.16 the browser's relay must never be a way into the home network: a page or a playlist may name any address, the router's
 * too. Only public addresses are followed. Pure Java, it logs nothing.
 */
final class NetGuard {
    private NetGuard() {}

    /** What the relay asks before it connects. The tests use their own. */
    interface Rule {
        boolean name(String host);
        boolean address(InetAddress a);
    }

    private static final Pattern DOTTED = Pattern.compile("[0-9]{1,3}(\\.[0-9]{1,3}){3}");
    /** Looks like a number written another way (0x7f.1, 2130706433, 127.1): some resolvers take these as addresses. */
    private static final Pattern NUMBERISH = Pattern.compile("(0x[0-9a-f]*|[0-9]+)(\\.(0x[0-9a-f]*|[0-9]+))*");
    private static final String[] HOME_NAMES = {"localhost", "local", "lan", "home", "internal", "intranet", "home.arpa", "localdomain", "fritz.box"};

    /** The real rule: public addresses only, and nothing on a network this phone is on. */
    static final Rule PUBLIC = new Rule() {
        @Override public boolean name(String host) { return publicName(host); }

        @Override public boolean address(InetAddress a) { return publicAddress(a) && !sameNet(a, own()); }
    };

    /** False for names that only mean something at home, and for numbers written in unusual ways. */
    static boolean publicName(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        if (h.isEmpty() || h.indexOf('%') >= 0 || h.indexOf('@') >= 0) return false;
        if (h.indexOf(':') >= 0) { // a literal IPv6 address
            try {
                return publicAddress(InetAddress.getByName(h.startsWith("[") ? h.substring(1, h.length() - 1) : h));
            } catch (UnknownHostException e) {
                return false;
            }
        }
        if (NUMBERISH.matcher(h).matches()) {
            if (!DOTTED.matcher(h).matches()) return false;
            byte[] b = new byte[4];
            String[] p = h.split("\\.");
            for (int i = 0; i < 4; i++) {
                int n = Integer.parseInt(p[i]);
                if (n > 255 || (p[i].length() > 1 && p[i].charAt(0) == '0')) return false; // a leading zero can mean octal
                b[i] = (byte) n;
            }
            try {
                return publicAddress(InetAddress.getByAddress(b));
            } catch (UnknownHostException e) {
                return false;
            }
        }
        if (h.indexOf('.') < 0) return false; // "router", "nas": one word names are home names
        for (String s : HOME_NAMES) if (h.equals(s) || h.endsWith("." + s)) return false;
        return true;
    }

    static boolean publicAddress(InetAddress a) {
        if (a == null || a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()
                || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address) return publicV4(b[0] & 255, b[1] & 255, b[2] & 255);
        if (a instanceof Inet6Address) {
            if ((b[0] & 0xfe) == 0xfc) return false; // unique local
            if ((b[0] & 0xff) == 0xfe) return false; // link and site local
            boolean zeros = true;
            for (int i = 0; i < 10; i++) zeros &= b[i] == 0;
            if (zeros) return false; // ::, ::1, IPv4 compatible and mapped
            // NAT64 (64:ff9b::/96) and 6to4 (2002::/16) carry an IPv4 address that has to be public too
            if (b[0] == 0 && b[1] == 0x64 && (b[2] & 255) == 0xff && (b[3] & 255) == 0x9b) {
                return b[4] == 0 && b[5] == 0 && publicV4(b[12] & 255, b[13] & 255, b[14] & 255);
            }
            if (b[0] == 0x20 && b[1] == 0x02) return publicV4(b[2] & 255, b[3] & 255, b[4] & 255);
            return true;
        }
        return false;
    }

    private static boolean publicV4(int a, int b, int c) {
        if (a == 0 || a == 10 || a == 127 || a >= 224) return false;
        if (a == 100 && b >= 64 && b < 128) return false; // carrier NAT, also Tailscale
        if (a == 169 && b == 254) return false;
        if (a == 172 && b >= 16 && b < 32) return false;
        if (a == 192 && (b == 168 || (b == 0 && c == 0))) return false;
        return true;
    }

    /** True when a sits in the subnet of one of these: a home network that hands out public addresses. */
    static boolean sameNet(InetAddress a, List<InterfaceAddress> own) {
        byte[] x = a.getAddress();
        for (InterfaceAddress i : own) {
            byte[] y = i.getAddress().getAddress();
            int bits = i.getNetworkPrefixLength();
            if (y.length != x.length || bits < (x.length == 4 ? 8 : 48) || bits > x.length * 8) continue;
            boolean same = true;
            for (int k = 0; k < bits && same; k++) same = ((x[k / 8] ^ y[k / 8]) & (0x80 >> (k % 8))) == 0;
            if (same) return true;
        }
        return false;
    }

    private static List<InterfaceAddress> own() {
        List<InterfaceAddress> all = new ArrayList<InterfaceAddress>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (n.isUp() && !n.isLoopback()) all.addAll(n.getInterfaceAddresses());
            }
        } catch (SocketException | RuntimeException ignored) {
            // the fixed ranges still hold
        }
        return all;
    }
}
