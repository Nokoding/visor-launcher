package com.nokoding.deck;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * 2.63 PLAY TEST: the TV plays the phone's part. One file, on 127.0.0.1 only, GET and HEAD with byte ranges, behind a
 * random path, the same rules the phone's little server has (docs/specs/play-on-tv.md). It counts what a player read, for
 * the test line. Pure Java.
 */
final class PtvClipServer implements Closeable {
    private static final int BLOCK = 4096, AT_ONCE = 8;

    private final byte[] file;
    private final ServerSocket socket;
    private final String path;
    private final boolean[] read;
    private int asked, open;

    PtvClipServer(byte[] file) throws IOException {
        this.file = file;
        this.read = new boolean[(file.length + BLOCK - 1) / BLOCK];
        byte[] r = new byte[12];
        new SecureRandom().nextBytes(r);
        this.path = "/" + VmkWire.hex(r) + "/deck-test.mp4";
        this.socket = new ServerSocket(0, AT_ONCE, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(this::accept, "deck-play-test");
        t.setDaemon(true);
        t.start();
    }

    String url() { return "http://127.0.0.1:" + socket.getLocalPort() + path; }

    synchronized int asked() { return asked; }

    synchronized int percent() {
        int n = 0;
        for (boolean b : read) if (b) n++;
        return read.length == 0 ? 0 : n * 100 / read.length;
    }

    static String line(String player, boolean opened, int asked, int percent) {
        if (!opened) return player + ": ANDROID DID NOT OPEN IT";
        if (asked == 0) return player + ": OPENED, BUT IT NEVER ASKED FOR THE CLIP";
        if (percent == 0) return player + ": ASKED FOR THE CLIP BUT READ NONE OF IT";
        return player + (percent >= 100 ? ": READ THE WHOLE CLIP" : ": READ " + percent + "% OF THE CLIP") + ". DID YOU SEE A PICTURE?";
    }

    private void accept() {
        while (!socket.isClosed()) {
            try {
                Socket s = socket.accept();
                synchronized (this) {
                    if (open >= AT_ONCE) {
                        s.close();
                        continue;
                    }
                    open++;
                }
                Thread t = new Thread(() -> {
                    try (Socket x = s) {
                        serve(x);
                    } catch (IOException ignored) {
                        // a player hangs up whenever it jumps
                    } finally {
                        synchronized (this) { open--; }
                    }
                }, "deck-play-clip");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                return;
            }
        }
    }

    private void serve(Socket s) throws IOException {
        s.setSoTimeout(10_000);
        InputStream in = s.getInputStream();
        StringBuilder head = new StringBuilder();
        while (head.indexOf("\r\n\r\n") < 0) {
            int c = in.read();
            if (c < 0 || head.length() > 4096) return;
            head.append((char) c);
        }
        String[] lines = head.toString().split("\r\n");
        String[] first = lines[0].split(" ");
        OutputStream out = s.getOutputStream();
        if (first.length != 3 || !(first[0].equals("GET") || first[0].equals("HEAD")) || !first[1].equals(path)) {
            send(out, "404 Not Found", "Content-Length: 0\r\n");
            return;
        }
        synchronized (this) { asked++; }
        String range = null;
        for (String l : lines) if (l.regionMatches(true, 0, "Range:", 0, 6)) range = l.substring(6).trim();
        long[] r = range(range, file.length);
        if (r == null) {
            send(out, "416 Range Not Satisfiable", "Content-Range: bytes */" + file.length + "\r\nContent-Length: 0\r\n");
            return;
        }
        int from = (int) r[0], to = (int) r[1];
        boolean part = r[2] == 1;
        send(out, part ? "206 Partial Content" : "200 OK", "Content-Type: video/mp4\r\nAccept-Ranges: bytes\r\n"
                + (part ? "Content-Range: bytes " + from + "-" + to + "/" + file.length + "\r\n" : "")
                + "Content-Length: " + (to - from + 1) + "\r\n");
        if (first[0].equals("HEAD")) return;
        for (int i = from; i <= to; i += 16384) {
            int n = Math.min(16384, to - i + 1);
            out.write(file, i, n);
            synchronized (this) {
                for (int b = i / BLOCK; b <= (i + n - 1) / BLOCK; b++) read[b] = true;
            }
        }
        out.flush();
    }

    /** {first, last, 1 when it is a part}. Null when the range is past the end. An unreadable one is ignored. */
    static long[] range(String header, long length) {
        long[] whole = {0, length - 1, 0};
        if (header == null || !header.matches("bytes=([0-9]{1,15}-[0-9]{0,15}|-[0-9]{1,15})")) return whole;
        String s = header.substring(6);
        int dash = s.indexOf('-');
        if (dash == 0) {
            long n = Long.parseLong(s.substring(1));
            return n == 0 ? null : new long[]{Math.max(0, length - n), length - 1, 1};
        }
        long from = Long.parseLong(s.substring(0, dash));
        long to = dash + 1 == s.length() ? length - 1 : Math.min(length - 1, Long.parseLong(s.substring(dash + 1)));
        if (from >= length) return null;
        return to < from ? whole : new long[]{from, to, 1};
    }

    private static void send(OutputStream out, String status, String headers) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\n" + headers + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
    }

    @Override public void close() {
        try { socket.close(); } catch (IOException ignored) {}
    }
}
