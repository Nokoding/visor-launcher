package com.nokoding.visorlink;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 1.13 PLAY ON TV: a web server for exactly one file. GET and HEAD, one byte range or a suffix range, several connections at
 * once, only for the TV's address, behind a random 128 bit path. There is no listing and no other path. It ends on close()
 * or when nothing asked for data for the idle time. 1.16: or a web video passed on, see Web. Pure Java (the file comes in as Source), it logs nothing.
 */
final class PlayServer implements Closeable {
    /** The file. read may be called from several threads at once, each with its own position. */
    interface Source {
        long size();
        int read(ByteBuffer into, long position) throws IOException;
    }

    /** 1.16 a web video passed on (WebRelay): many names under the one random path, instead of one file. */
    interface Web {
        /** The name the TV asks for first. */
        String entry();

        /** Answers one request. False ends the connection. */
        boolean serve(String name, boolean headOnly, String range, OutputStream out, Meter meter) throws IOException;
    }

    /** Told about bytes that went out, so that the idle end waits. */
    interface Meter {
        void sent(int bytes);
    }

    static final long IDLE_MS = 60 * 60 * 1000;
    static final int AT_ONCE = 8, HEAD_MAX = 8192, BLOCK = 64 * 1024, QUIET_MS = 30_000;

    private static final Pattern RANGE = Pattern.compile("bytes=([0-9]{1,18}-[0-9]{0,18}|-[0-9]{1,18})");

    private final Source source;
    private final Web web;
    private final String type, path;
    private final InetAddress only;
    private final long idleMs;
    private final Runnable idle;
    private final ServerSocket socket;
    /** Oldest first. */
    private final List<Socket> open = new ArrayList<Socket>();
    private volatile long usedAt = System.nanoTime();
    private volatile long sent;
    private volatile boolean closed;

    /** only is the TV: every other address is hung up on. idle runs once, after close, when the server gave up by itself. */
    PlayServer(Source source, String name, String type, InetAddress only, long idleMs, Runnable idle) throws IOException {
        this(source, null, name, type, only, idleMs, idle);
    }

    PlayServer(Web web, InetAddress only, long idleMs, Runnable idle) throws IOException {
        this(null, web, web.entry(), "", only, idleMs, idle);
    }

    private PlayServer(Source source, Web web, String name, String type, InetAddress only, long idleMs, Runnable idle) throws IOException {
        this.source = source;
        this.web = web;
        this.type = type;
        this.only = only;
        this.idleMs = idleMs;
        this.idle = idle;
        byte[] r = new byte[16];
        new SecureRandom().nextBytes(r);
        StringBuilder hex = new StringBuilder();
        for (byte b : r) hex.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        this.path = "/" + hex + "/" + name;
        socket = new ServerSocket();
        socket.bind(new InetSocketAddress(0), AT_ONCE);
        thread(new Runnable() {
            @Override public void run() { accept(); }
        }, "visorlink-play");
        thread(new Runnable() {
            @Override public void run() { watch(); }
        }, "visorlink-play-idle");
    }

    private static void thread(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }

    String path() { return path; }

    int port() { return socket.getLocalPort(); }

    /** The one address that gets answers. */
    InetAddress only() { return only; }

    /** The address to give the TV: local is this phone's address on the connection to it. */
    String url(InetAddress local) {
        String h = local.getHostAddress();
        if (h.indexOf(':') >= 0) {
            int zone = h.indexOf('%');
            h = "[" + (zone < 0 ? h : h.substring(0, zone)) + "]";
        }
        return "http://" + h + ":" + port() + path;
    }

    /** Bytes of the file that went out. */
    long sent() { return sent; }

    boolean closed() { return closed; }

    private void watch() {
        long step = Math.max(10, Math.min(5000, idleMs / 4));
        while (!closed) {
            try {
                Thread.sleep(step);
            } catch (InterruptedException e) {
                return;
            }
            if (!closed && System.nanoTime() - usedAt >= idleMs * 1_000_000L) {
                close();
                if (idle != null) idle.run();
            }
        }
    }

    private void accept() {
        while (!closed) {
            final Socket s;
            try {
                s = socket.accept();
            } catch (IOException e) {
                return;
            }
            if (!s.getInetAddress().equals(only)) {
                shut(s);
                continue;
            }
            synchronized (open) {
                // a player that jumps leaves old connections behind: the oldest one goes
                if (open.size() >= AT_ONCE) shut(open.remove(0));
                if (closed) {
                    shut(s);
                    return;
                }
                open.add(s);
            }
            thread(new Runnable() {
                @Override public void run() {
                    try {
                        serve(s);
                    } catch (IOException | RuntimeException ignored) {
                        // a player hangs up whenever it jumps
                    } finally {
                        shut(s);
                        synchronized (open) { open.remove(s); }
                    }
                }
            }, "visorlink-play-conn");
        }
    }

    private static void shut(Socket s) {
        try { s.close(); } catch (IOException ignored) { /* closed */ }
    }

    private void serve(Socket s) throws IOException {
        s.setSoTimeout(QUIET_MS);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        ByteBuffer block = null;
        while (!closed) {
            String head = head(in);
            if (head == null) return;
            String[] lines = head.split("\r\n");
            String[] first = lines[0].split(" ");
            if (first.length != 3 || !first[2].startsWith("HTTP/1.")) {
                reply(out, "400 Bad Request", "Content-Length: 0\r\n", false);
                return;
            }
            String range = null, connection = "";
            boolean body = false;
            for (int i = 1; i < lines.length; i++) {
                int colon = lines[i].indexOf(':');
                if (colon < 0) continue;
                String k = lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT), v = lines[i].substring(colon + 1).trim();
                if (k.equals("range")) range = v;
                else if (k.equals("connection")) connection = v.toLowerCase(Locale.ROOT);
                else if ((k.equals("content-length") && !v.equals("0")) || k.equals("transfer-encoding")) body = true;
            }
            boolean keep = !body && (first[2].equals("HTTP/1.1") ? !connection.contains("close") : connection.contains("keep-alive"));
            boolean get = first[0].equals("GET");
            if (!get && !first[0].equals("HEAD")) {
                reply(out, "405 Method Not Allowed", "Allow: GET, HEAD\r\nContent-Length: 0\r\n", false);
                return;
            }
            if (web != null) {
                String root = path.substring(0, path.lastIndexOf('/') + 1);
                if (!first[1].startsWith(root)) {
                    reply(out, "404 Not Found", "Content-Length: 0\r\n", false);
                    return;
                }
                usedAt = System.nanoTime();
                boolean more = web.serve(first[1].substring(root.length()), !get, range, out, new Meter() {
                    @Override public void sent(int bytes) {
                        sent += bytes;
                        usedAt = System.nanoTime();
                    }
                });
                out.flush();
                if (!more || !keep) return;
                continue;
            }
            if (!first[1].equals(path)) {
                reply(out, "404 Not Found", "Content-Length: 0\r\n", false);
                return;
            }
            usedAt = System.nanoTime();
            long size = source.size();
            long[] r = range(range, size);
            if (r == null) {
                reply(out, "416 Range Not Satisfiable", "Content-Range: bytes */" + size + "\r\nContent-Length: 0\r\n", keep);
            } else {
                boolean part = r[2] == 1;
                reply(out, part ? "206 Partial Content" : "200 OK", "Content-Type: " + type + "\r\nAccept-Ranges: bytes\r\n"
                        + (part ? "Content-Range: bytes " + r[0] + "-" + r[1] + "/" + size + "\r\n" : "")
                        + "Content-Length: " + (r[1] - r[0] + 1) + "\r\n", keep);
                if (get) {
                    if (block == null) block = ByteBuffer.allocate(BLOCK);
                    for (long at = r[0]; at <= r[1] && !closed; ) {
                        block.clear();
                        block.limit((int) Math.min(BLOCK, r[1] - at + 1));
                        int n = source.read(block, at);
                        if (n <= 0) return; // the file got shorter: the player sees a cut connection, never wrong bytes
                        out.write(block.array(), 0, n);
                        at += n;
                        sent += n;
                        usedAt = System.nanoTime();
                    }
                }
            }
            out.flush();
            if (!keep) return;
        }
    }

    /** The request up to the blank line, null at the end of the connection or when it is too long. */
    private static String head(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder(256);
        while (b.length() < HEAD_MAX) {
            int c = in.read();
            if (c < 0) return null;
            b.append((char) c);
            int n = b.length();
            if (c == '\n' && n >= 4 && b.charAt(n - 2) == '\r' && b.charAt(n - 3) == '\n' && b.charAt(n - 4) == '\r') return b.substring(0, n - 4);
        }
        return null;
    }

    /** {first, last, 1 when it is a part}. Null when the range is past the end. One that cannot be read is ignored. */
    static long[] range(String header, long size) {
        long[] whole = {0, size - 1, 0};
        if (header == null || !RANGE.matcher(header).matches()) return whole;
        String s = header.substring(6);
        int dash = s.indexOf('-');
        if (dash == 0) {
            long n = Long.parseLong(s.substring(1));
            return n == 0 || size == 0 ? null : new long[] {Math.max(0, size - n), size - 1, 1};
        }
        long from = Long.parseLong(s.substring(0, dash));
        long to = dash + 1 == s.length() ? Long.MAX_VALUE : Long.parseLong(s.substring(dash + 1));
        if (to < from) return whole;
        if (from >= size) return null;
        return new long[] {from, Math.min(to, size - 1), 1};
    }

    static void reply(OutputStream out, String status, String headers, boolean keep) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\n" + headers + "Cache-Control: no-store\r\nConnection: " + (keep ? "keep-alive" : "close")
                + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    @Override public void close() {
        synchronized (open) {
            closed = true;
            for (Socket s : open) shut(s);
            open.clear();
        }
        try { socket.close(); } catch (IOException ignored) { /* closed */ }
    }
}
