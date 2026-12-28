package com.nokoding.deck;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.51: plain Miracast over Wi-Fi Direct. Windows may join the TV that way even when it could use the home network. The
 * helper (MiceBeacon) sees the group and sends the receiver one line, GROUP address port name, and the receiver then
 * connects to the computer. From there on the session is the same as over the network. Pure Java.
 */
final class MiceDirect {
    static final String WORD = "GROUP ";
    /** Where a Miracast computer waits for the TV, unless its signal says something else. */
    static final int PORT = 7236;
    /** The computer is not always ready the moment the group is up. */
    static final long TRY_MS = 25_000, WAIT_MS = 1_000;

    private static final Pattern IP = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})");

    final String ip, name;
    final int port;

    private MiceDirect(String ip, int port, String name) {
        this.ip = ip;
        this.port = port;
        this.name = name;
    }

    static String line(String ip, int port, String name) {
        return WORD + ip + " " + (port > 0 && port < 65536 ? port : PORT) + " " + MiceIe.hex(name == null ? "" : name);
    }

    /** Null when the line is not a good one. Only a home style address counts: a group never has another kind. */
    static MiceDirect parse(String line) {
        if (line == null || !line.startsWith(WORD)) return null;
        String[] p = line.substring(WORD.length()).split(" ");
        if (p.length != 3 || !home(p[0]) || !p[1].matches("\\d{1,5}")) return null;
        int port = Integer.parseInt(p[1]);
        if (port < 1 || port > 65535) return null;
        StringBuilder n = new StringBuilder();
        String raw = MiceIe.unhex(p[2]);
        for (int i = 0; i < raw.length() && n.length() < 32; i++) if (raw.charAt(i) >= ' ' && raw.charAt(i) != 127) n.append(raw.charAt(i));
        return new MiceDirect(p[0], port, n.toString().trim());
    }

    static boolean home(String ip) {
        Matcher m = IP.matcher(ip);
        if (!m.matches()) return false;
        int[] b = new int[4];
        for (int i = 0; i < 4; i++) if ((b[i] = Integer.parseInt(m.group(i + 1))) > 255) return false;
        return b[0] == 10 || b[0] == 192 && b[1] == 168 || b[0] == 172 && b[1] >= 16 && b[1] < 32;
    }

    /** The first usable address in what "ip neigh" prints, or null. */
    static String neighbour(String out) {
        for (String l : out.split("\n")) {
            String first = l.trim().split("\\s+")[0];
            if (home(first) && l.contains("lladdr") && !l.contains("FAILED")) return first;
        }
        return null;
    }
}
