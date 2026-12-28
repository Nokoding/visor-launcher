package com.nokoding.deck;

/**
 * 2.27: the answer of one AdbBridge call. A call is OK, FAILED (the client ran and said no, text says why) or
 * NOT_AVAILABLE (no client is plugged in, nothing was tried). The ADB LAB shows NOT_AVAILABLE as NEEDS ADB CLIENT and
 * never turns it into a success. Pure Java.
 */
final class AdbResult {
    static final int OK = 0, FAILED = 1, NOT_AVAILABLE = 2;
    static final String NEEDS_CLIENT = "NEEDS ADB CLIENT";

    final int status;
    final String text;

    private AdbResult(int status, String text) {
        this.status = status;
        this.text = text == null ? "" : text;
    }

    static AdbResult ok(String text) { return new AdbResult(OK, text); }

    static AdbResult failed(String text) { return new AdbResult(FAILED, text); }

    static AdbResult notAvailable() { return new AdbResult(NOT_AVAILABLE, NEEDS_CLIENT); }

    boolean isOk() { return status == OK; }

    boolean needsClient() { return status == NOT_AVAILABLE; }

    /** The line the LAB shows: the client's text, or NEEDS ADB CLIENT. */
    String line() {
        if (status == NOT_AVAILABLE) return NEEDS_CLIENT;
        return (status == OK ? "OK" : "FAILED") + (text.isEmpty() ? "" : ": " + text);
    }
}
