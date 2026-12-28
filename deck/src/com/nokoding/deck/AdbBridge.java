package com.nokoding.deck;

/**
 * 2.27: the one seam between Deck's ADB LAB and an ADB client.
 *
 * The public build of Deck carries no ADB client. The private build (2.30) carries one, AdbBridgeReal, a port of the
 * phone app's own client (AdbC classes: SPAKE2 pairing, TLS, the shell). AdbBridgeLoader installs it when the build has
 * INTERNET. Everywhere else AdbBridgeStub answers every call with NOT_AVAILABLE, and the LAB shows NEEDS ADB CLIENT
 * instead of faking a result.
 *
 * Every method blocks. Call them from a worker thread, never from the main thread. None may throw: a client reports a
 * problem as AdbResult.failed(text).
 */
interface AdbBridge {
    /** True when a real client is behind this bridge. */
    boolean available();

    /** A short name for the LAB, for example "STUB" or the client's name. */
    String name();

    /** Pairs with the Wireless debugging pairing service. host is an IPv4 address, port the pairing port, code six digits. */
    AdbResult pair(String host, int port, String code);

    /** Connects to the TV's adb over Wi-Fi. port is the connect port from the Wireless debugging page. */
    AdbResult connect(String host, int port);

    /** Runs one shell command on the connected device and returns its output as the result text. */
    AdbResult shell(String cmd);

    // 2.30: what a real client adds. The defaults are what the stub answers, so an older bridge keeps compiling.

    /** Drops the connection, if there is one. */
    default AdbResult disconnect() { return AdbResult.notAvailable(); }

    /** True while a connection to the TV's adb is open. */
    default boolean connected() { return false; }

    /** The host:port of the open connection, or an empty string. */
    default String where() { return ""; }

    /** True when the client holds a key. */
    default boolean hasKey() { return false; }

    /** Deletes the client's key and the saved connection. The TV needs pairing again after that. */
    default AdbResult forget() { return AdbResult.notAvailable(); }

    /** The last connection that worked as host:port, or an empty string. */
    default String savedConnection() { return ""; }
}
