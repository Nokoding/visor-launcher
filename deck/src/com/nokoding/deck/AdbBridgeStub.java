package com.nokoding.deck;

/** 2.27: the bridge Deck ships with. It has no client, so every call says NEEDS ADB CLIENT. Nothing is tried. */
final class AdbBridgeStub implements AdbBridge {
    @Override public boolean available() { return false; }

    @Override public String name() { return "NONE (STUB)"; }

    @Override public AdbResult pair(String host, int port, String code) { return AdbResult.notAvailable(); }

    @Override public AdbResult connect(String host, int port) { return AdbResult.notAvailable(); }

    @Override public AdbResult shell(String cmd) { return AdbResult.notAvailable(); }
}
