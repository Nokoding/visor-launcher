package com.nokoding.deck;

/**
 * 2.27: checks the arguments of an AdbBridge call before any client sees them, so a client never gets a garbage host,
 * a port out of range or a code that is not six digits. Each method returns null when the input is fine, otherwise a
 * short reason in capitals. Pure Java.
 */
final class AdbArgs {
    private AdbArgs() {}

    static final int MAX_SHELL = 2048;

    static String checkHost(String host) {
        if (host == null || host.isEmpty()) return "NO ADDRESS";
        if (!AdbDialogParse.validHost(host)) return "THE ADDRESS IS NOT A.B.C.D: " + clip(host);
        return null;
    }

    static String checkPort(int port) {
        if (!AdbDialogParse.validPort(port)) return "THE PORT MUST BE 1024 TO 65535: " + port;
        return null;
    }

    static String checkCode(String code) {
        if (code == null || !code.matches("\\d{6}")) return "THE CODE MUST BE EXACTLY 6 DIGITS";
        return null;
    }

    static String checkPair(String host, int port, String code) {
        String e = checkHost(host);
        if (e == null) e = checkPort(port);
        if (e == null) e = checkCode(code);
        return e;
    }

    static String checkConnect(String host, int port) {
        String e = checkHost(host);
        return e != null ? e : checkPort(port);
    }

    static String checkShell(String cmd) {
        if (cmd == null || cmd.trim().isEmpty()) return "NO COMMAND";
        if (cmd.length() > MAX_SHELL) return "THE COMMAND IS LONGER THAN " + MAX_SHELL + " CHARACTERS";
        for (int i = 0; i < cmd.length(); i++) {
            char c = cmd.charAt(i);
            if (c == 0 || c == '\r' || c == '\n') return "THE COMMAND MUST BE ONE LINE";
        }
        return null;
    }

    private static String clip(String s) { return s.length() > 24 ? s.substring(0, 24) : s; }
}
