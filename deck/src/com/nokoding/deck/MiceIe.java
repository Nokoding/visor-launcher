package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * What makes Windows list the TV under Win+K: the WSC vendor extension of [MS-MICE] section 2.2.8, which a sink
 * must send in its Wi-Fi Direct probe responses. An app cannot set it (OVERRIDE_WIFI_CONFIG), adb's shell user can,
 * so Deck starts MiceBeacon through its own adb client. This class builds the bytes and that command line.
 * No Android imports.
 */
final class MiceIe {
    private MiceIe() {
    }

    /** MiracastOverInfrastructureSupport with protocol version 1. No stream encryption and no PIN. */
    static final int CAPABILITY = 0x05;

    /** A host name for the beacon: ASCII letters, digits and dashes, no periods (the spec forbids them). */
    static String hostName(String receiver) {
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < receiver.length() && o.length() < 32; i++) {
            char c = receiver.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) o.append(c);
            else if ((c == ' ' || c == '-' || c == '_') && o.length() > 0 && o.charAt(o.length() - 1) != '-') o.append('-');
        }
        while (o.length() > 0 && o.charAt(o.length() - 1) == '-') o.setLength(o.length() - 1);
        return o.length() == 0 ? "Visor" : o.toString();
    }

    /** The attribute 0x1049: Microsoft's OUI, then Capability, Host Name and (when known) IP Address. */
    static byte[] vendorExtension(String host, String ip) {
        ByteArrayOutputStream in = new ByteArrayOutputStream();
        in.write(0x00);
        in.write(0x01);
        in.write(0x37);
        attribute(in, 0x2001, new byte[] { CAPABILITY });
        attribute(in, 0x2002, host.getBytes(StandardCharsets.US_ASCII));
        if (ip != null && !ip.isEmpty()) attribute(in, 0x2005, ip.getBytes(StandardCharsets.US_ASCII));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        attribute(out, 0x1049, in.toByteArray());
        return out.toByteArray();
    }

    /** The body of the vendor specific element (ID 221): the WPS OUI and type, then the attribute. */
    static byte[] elementBody(String host, String ip) {
        byte[] a = vendorExtension(host, ip);
        byte[] o = new byte[4 + a.length];
        o[1] = 0x50;
        o[2] = (byte) 0xF2;
        o[3] = 0x04;
        System.arraycopy(a, 0, o, 4, a.length);
        return o;
    }

    private static void attribute(ByteArrayOutputStream o, int id, byte[] value) {
        o.write(id >> 8);
        o.write(id);
        o.write(value.length >> 8);
        o.write(value.length);
        o.write(value, 0, value.length);
    }

    /**
     * The one line that starts the helper as the shell user and leaves it running when the adb connection closes.
     * Every argument is a number, hex or an address, so nothing in it needs quoting. Null when one is not.
     */
    static String command(String apk, int port, String token, String name, String ip) {
        if (apk == null || !apk.matches("[A-Za-z0-9_./~=+-]+") || port <= 0 || port > 65535) return null;
        if (token == null || !token.matches("[0-9a-f]{8,64}") || ip == null || !ip.matches("[0-9.]{7,15}")) return null;
        return "trap '' HUP; CLASSPATH=" + apk + " app_process /system/bin com.nokoding.deck.MiceBeacon " + port + " "
                + token + " " + hex(name) + " " + ip + " </dev/null >/dev/null 2>&1 & echo started";
    }

    static String hex(String s) {
        StringBuilder o = new StringBuilder("x");
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) o.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        return o.toString();
    }

    static String unhex(String h) {
        if (h == null || h.isEmpty() || h.charAt(0) != 'x' || h.length() % 2 == 0) return "";
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) ((Character.digit(h.charAt(1 + 2 * i), 16) << 4) | Character.digit(h.charAt(2 + 2 * i), 16));
        }
        return new String(b, StandardCharsets.UTF_8);
    }
}
