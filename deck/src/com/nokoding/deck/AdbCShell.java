package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.30: runs one shell line on a connected AdbCConn and returns what it printed together with its exit code. The exit
 * code comes from a marker line the TV prints after the command (the same trick as the phone app). The output is
 * capped, so a command that prints without end cannot fill the memory of a 1.4 GB box. Pure Java apart from the
 * connection.
 */
final class AdbCShell {
    private AdbCShell() {}

    static final String SENTINEL = "__DECKX__";
    static final int MAX_BYTES = 64 * 1024;
    private static final Pattern EXIT = Pattern.compile(SENTINEL + "(\\d+)\\s*$");

    /** What the command printed (CR removed, trimmed), its exit code (-1 when the marker never came) and whether the text was cut. */
    static final class Out {
        final String text;
        final int code;
        final boolean cut;

        Out(String text, int code, boolean cut) {
            this.text = text;
            this.code = code;
            this.cut = cut;
        }
    }

    /** The line sent to the TV: the command, then its exit code on a marked line. */
    static String wrap(String command) {
        return command + "; echo " + SENTINEL + "$?";
    }

    static Out split(String raw, boolean cut) {
        String s = raw == null ? "" : raw.replace("\r", "");
        Matcher m = EXIT.matcher(s);
        if (!m.find()) return new Out(s.trim(), -1, cut);
        int code;
        try { code = Integer.parseInt(m.group(1)); } catch (NumberFormatException e) { code = -1; }
        return new Out(s.substring(0, m.start()).trim(), code, cut);
    }

    /** Runs the command. Throws IOException when the connection breaks or the TV stops answering. */
    static Out run(AdbCConn conn, String command, int idleMs) throws IOException {
        final ByteArrayOutputStream buf = new ByteArrayOutputStream();
        final boolean[] cut = {false};
        conn.shell(wrap(command), new AdbCConn.Sink() {
            @Override public void onData(byte[] b, int off, int len) {
                int room = MAX_BYTES - buf.size();
                if (room <= 0) { cut[0] = true; return; }
                int n = Math.min(room, len);
                buf.write(b, off, n);
                if (n < len) cut[0] = true;
            }
        }, idleMs);
        // a cut text can lose the marker, and then the exit code reads -1 (unknown)
        return split(new String(buf.toByteArray(), StandardCharsets.UTF_8), cut[0]);
    }
}
