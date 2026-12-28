package com.nokoding.deck;

/**
 * 2.27: the place the ADB LAB gets its bridge from. The default is the stub. AdbBridgeLoader (2.30) calls install() once
 * with the real client in the private build. The three call methods check the arguments first (AdbArgs), and shell also runs the guard (AdbShellGuard, 2.30),
 * so an invalid or refused request is a FAILED result and never reaches the client, and they turn any exception from a client into a FAILED result.
 */
final class AdbBridges {
    private AdbBridges() {}

    private static volatile AdbBridge current = new AdbBridgeStub();

    static AdbBridge get() { return current; }

    /** Plugs a client in. null puts the stub back. */
    static void install(AdbBridge b) { current = b == null ? new AdbBridgeStub() : b; }

    static AdbResult pair(String host, int port, String code) {
        String bad = AdbArgs.checkPair(host, port, code);
        if (bad != null) return AdbResult.failed(bad);
        try { return orNone(get().pair(host, port, code)); } catch (RuntimeException e) { return AdbResult.failed("THE CLIENT THREW " + e.getClass().getSimpleName()); }
    }

    static AdbResult connect(String host, int port) {
        String bad = AdbArgs.checkConnect(host, port);
        if (bad != null) return AdbResult.failed(bad);
        try { return orNone(get().connect(host, port)); } catch (RuntimeException e) { return AdbResult.failed("THE CLIENT THREW " + e.getClass().getSimpleName()); }
    }

    static AdbResult shell(String cmd) {
        String bad = AdbArgs.checkShell(cmd);
        if (bad != null) return AdbResult.failed(bad);
        bad = AdbShellGuard.check(cmd);
        if (bad != null) return AdbResult.failed(bad);
        try { return orNone(get().shell(cmd)); } catch (RuntimeException e) { return AdbResult.failed("THE CLIENT THREW " + e.getClass().getSimpleName()); }
    }

    /**
     * 2.47: joins a Wi Fi network. A name or a password may hold any sign, also the ones the shell box's guard refuses,
     * so this does not go through shell(). The command is built here and nowhere else: a fixed head with each word
     * quoted (WifiPlan.join). It holds the password, so it is not logged, and the output is only read for its outcome.
     */
    static AdbResult wifiJoin(String ssid, String type, String password) {
        String cmd = WifiPlan.join(ssid, type, password);
        if (cmd == null) return AdbResult.failed("THAT NAME OR PASSWORD CANNOT BE USED");
        String bad = AdbArgs.checkShell(cmd);
        if (bad != null) return AdbResult.failed(bad);
        try { return orNone(get().shell(cmd)); } catch (RuntimeException e) { return AdbResult.failed("THE CLIENT THREW " + e.getClass().getSimpleName()); }
    }

    /**
     * 2.59: the night light's colour matrix. A fade is up to 20 calls in one line, longer than the shell box allows, so
     * it does not go through shell(). The line is built by NightColor from numbers it checked, and nowhere else.
     */
    static AdbResult nightColor(String cmd) {
        if (cmd == null || !cmd.startsWith(NightColor.RESET.substring(0, NightColor.RESET.length() - 1))) return AdbResult.failed("NOT A NIGHT LIGHT COMMAND");
        try { return orNone(get().shell(cmd)); } catch (RuntimeException e) { return AdbResult.failed("THE CLIENT THREW " + e.getClass().getSimpleName()); }
    }

    /** 2.30: drops the connection and deletes the client's key and saved connection (TAKE BACK). */
    static AdbResult forget() {
        try { return orNone(get().forget()); } catch (RuntimeException e) { return AdbResult.failed("THE CLIENT THREW " + e.getClass().getSimpleName()); }
    }

    static AdbResult disconnect() {
        try { return orNone(get().disconnect()); } catch (RuntimeException e) { return AdbResult.failed("THE CLIENT THREW " + e.getClass().getSimpleName()); }
    }

    private static AdbResult orNone(AdbResult r) { return r == null ? AdbResult.failed("THE CLIENT GAVE NO ANSWER") : r; }
}
