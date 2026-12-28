package com.nokoding.visorlink;

import java.nio.charset.StandardCharsets;

/**
 * The scrollback of the ADB TERMINAL. Takes raw bytes from the TV's shell (UTF-8, CR LF line ends, sometimes colour
 * codes), keeps readable text, and drops the oldest lines when it grows past a limit. Pure Java. Thread safe.
 */
final class TerminalBuffer {
    static final int DEFAULT_MAX_CHARS = 60000;

    private final int maxChars;
    private final StringBuilder text = new StringBuilder();
    private byte[] pending = new byte[0];
    private int escState; // 0 normal, 1 after ESC, 2 inside a CSI sequence, 3 inside an OSC sequence
    private boolean lastWasCr;

    TerminalBuffer(int maxChars) {
        this.maxChars = Math.max(1000, maxChars);
    }

    /** Output bytes from the TV. A multi byte character split between two calls is joined. */
    synchronized void appendBytes(byte[] b, int off, int len) {
        byte[] all = new byte[pending.length + len];
        System.arraycopy(pending, 0, all, 0, pending.length);
        System.arraycopy(b, off, all, pending.length, len);
        int keep = incompleteTail(all);
        pending = new byte[keep];
        System.arraycopy(all, all.length - keep, pending, 0, keep);
        append(new String(all, 0, all.length - keep, StandardCharsets.UTF_8));
    }

    /** A line of our own (a command echo, a status). Starts on a new line and ends with one. */
    synchronized void appendLine(String s) {
        if (text.length() > 0 && text.charAt(text.length() - 1) != '\n') text.append('\n');
        append(clean(s));
        if (text.length() == 0 || text.charAt(text.length() - 1) != '\n') text.append('\n');
        trim();
    }

    synchronized String text() {
        return text.toString();
    }

    synchronized void clear() {
        text.setLength(0);
        pending = new byte[0];
        escState = 0;
        lastWasCr = false;
    }

    synchronized int length() {
        return text.length();
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace("\r", "").replace('\u0000', ' ');
    }

    /** How many bytes at the end are the start of a character that is not complete yet (0 to 3). */
    static int incompleteTail(byte[] b) {
        int n = b.length;
        for (int back = 1; back <= 3 && back <= n; back++) {
            int x = b[n - back] & 0xff;
            if ((x & 0xc0) == 0x80) continue; // a continuation byte, look further back
            int need = x >= 0xf0 ? 4 : x >= 0xe0 ? 3 : x >= 0xc0 ? 2 : 1;
            return need > back ? back : 0;
        }
        return 0;
    }

    private void append(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (escState == 1) {
                escState = c == '[' ? 2 : c == ']' ? 3 : 0;
                continue;
            }
            if (escState == 2) {
                if (c >= 0x40 && c <= 0x7e) escState = 0; // the final letter of the sequence
                continue;
            }
            if (escState == 3) {
                if (c == '\u0007') escState = 0;
                continue;
            }
            if (c == '\u001b') { escState = 1; continue; }
            if (c == '\r') { lastWasCr = true; continue; }
            if (c == '\n') {
                text.append('\n');
                lastWasCr = false;
                continue;
            }
            if (lastWasCr) {
                // a lone CR: the line is redrawn (progress bars), start a new line instead of overwriting
                if (text.length() > 0 && text.charAt(text.length() - 1) != '\n') text.append('\n');
                lastWasCr = false;
            }
            if (c == '\t' || (c >= 0x20 && c != 0x7f)) text.append(c);
        }
        trim();
    }

    private void trim() {
        if (text.length() <= maxChars) return;
        int cut = text.length() - maxChars;
        int nl = text.indexOf("\n", cut);
        text.delete(0, nl < 0 ? cut : nl + 1);
    }
}
