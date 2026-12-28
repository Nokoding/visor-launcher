package com.nokoding.visorlink;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * 1.16 passes one web video on to the TV, behind PlayServer (which checks the TV's address and the random path). The TV can
 * only ask for the names this class handed out: the video itself, and what its playlists name. Nothing else can be fetched
 * through it. Segments are streamed through one small block, so a slow TV slows the download and nothing piles up. Playlists
 * are fetched again every time, so live streams work. Pure Java, it logs nothing.
 */
final class WebRelay implements PlayServer.Web {
    /** The link stopped working: the site took it back. */
    interface Listener {
        void expired();
    }

    static final int NAMES_MAX = 30_000, BLOCK = 64 * 1024;

    private static final class Item {
        final String url;
        final int kind;

        Item(String url, int kind) {
            this.url = url;
            this.kind = kind;
        }
    }

    private final Upstream up;
    private final Upstream.As as;
    private final boolean hls;
    private final String entry;
    volatile Listener listener;
    private int next;
    private int refused;
    private final LinkedHashMap<String, Item> byName = new LinkedHashMap<String, Item>(64, 0.75f, true) {
        private static final long serialVersionUID = 1;

        @Override protected boolean removeEldestEntry(Map.Entry<String, Item> eldest) {
            if (size() <= NAMES_MAX) return false;
            byItem.remove(eldest.getValue().kind + " " + eldest.getValue().url);
            return true;
        }
    };
    private final Map<String, String> byItem = new HashMap<String, String>();

    /** url is the video: a playlist when hls, else one file. */
    WebRelay(Upstream up, Upstream.As as, String url, boolean hls) {
        this.up = up;
        this.as = as;
        this.hls = hls;
        this.entry = name(url, hls ? Hls.PLAYLIST : -1);
    }

    @Override public String entry() { return entry; }

    boolean hls() { return hls; }

    private synchronized String name(String url, int kind) {
        String key = kind + " " + url, have = byItem.get(key);
        if (have != null) {
            byName.get(have); // still in use: not the first to go
            return have;
        }
        String n = Integer.toString(next++, 36) + "." + ending(url, kind);
        byName.put(n, new Item(url, kind));
        byItem.put(key, n);
        return n;
    }

    private synchronized Item item(String name) { return byName.get(name); }

    /** The ending a player expects for this kind, whatever the site calls its files. */
    static String ending(String url, int kind) {
        if (kind == Hls.PLAYLIST) return "m3u8";
        String p = url;
        int q = p.indexOf('?');
        if (q >= 0) p = p.substring(0, q);
        String e = p.substring(p.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (kind == Hls.KEY) return "key";
        if (kind == Hls.SUBTITLES) return "vtt";
        if (kind == Hls.MAP) return "mp4";
        if (kind == Hls.SEGMENT) return e.matches("ts|m4s|mp4|m4a|m4v|aac|ac3|ec3|mp3") ? e : "ts";
        return e.matches("mp4|m4v|webm|mkv|mov") ? e : "mp4";
    }

    @Override public boolean serve(String name, boolean headOnly, String range, OutputStream out, PlayServer.Meter meter) throws IOException {
        Item it = item(name);
        if (it == null) {
            PlayServer.reply(out, "404 Not Found", "Content-Length: 0\r\n", false);
            return false;
        }
        boolean list = it.kind == Hls.PLAYLIST;
        String sendRange = list || range == null || !range.matches("bytes=([0-9]{1,18}-[0-9]{0,18}|-[0-9]{1,18})") ? null : range;
        Upstream.Reply r;
        try {
            r = up.get(it.url, sendRange, as);
        } catch (Upstream.Blocked e) {
            PlayServer.reply(out, "403 Forbidden", "Content-Length: 0\r\n", false);
            return false;
        } catch (IOException e) {
            PlayServer.reply(out, "502 Bad Gateway", "Content-Length: 0\r\n", false);
            return false;
        }
        try {
            if (r.status == 416 && sendRange != null) {
                PlayServer.reply(out, "416 Range Not Satisfiable", "Content-Range: " + safe(r.header("content-range")) + "\r\nContent-Length: 0\r\n", true);
                return true;
            }
            if (r.status != 200 && r.status != 206) {
                if (r.status == 401 || r.status == 403 || r.status == 410 || (r.status == 404 && name.equals(entry))) gone(name);
                PlayServer.reply(out, (r.status >= 400 && r.status < 600 ? r.status : 502) + " Upstream", "Content-Length: 0\r\n", false);
                return false;
            }
            synchronized (this) { refused = 0; }
            return list ? playlist(r, headOnly, out, meter) : bytes(r, it, headOnly, out, meter);
        } finally {
            r.close();
        }
    }

    /** The video itself refused, or several pieces in a row: the link has run out. */
    private void gone(String name) {
        boolean now;
        synchronized (this) { now = ++refused >= 3 || name.equals(entry); }
        Listener l = listener;
        if (now && l != null) l.expired();
    }

    private boolean playlist(Upstream.Reply r, boolean headOnly, OutputStream out, PlayServer.Meter meter) throws IOException {
        InputStream in = r.header("content-encoding").toLowerCase(Locale.ROOT).contains("gzip") ? new GZIPInputStream(r.body) : r.body;
        String text = text(in, Hls.TEXT_MAX);
        byte[] made;
        try {
            made = Hls.rewrite(text, r.url, new Hls.Names() {
                @Override public String of(String absolute, int kind) { return name(absolute, kind); }
            }).getBytes(StandardCharsets.UTF_8);
        } catch (Hls.Locked | Hls.Bad e) {
            // a page instead of a playlist is what an expired link often gives. A live list that is empty for a moment is not
            if (!Hls.is(text)) gone(entry);
            PlayServer.reply(out, "502 Bad Gateway", "Content-Length: 0\r\n", false);
            return false;
        }
        PlayServer.reply(out, "200 OK", "Content-Type: " + PlayFile.HLS + "\r\nContent-Length: " + made.length + "\r\n", true);
        if (!headOnly) {
            out.write(made);
            meter.sent(made.length);
        }
        return true;
    }

    private boolean bytes(Upstream.Reply r, Item it, boolean headOnly, OutputStream out, PlayServer.Meter meter) throws IOException {
        String type = PlayFile.mime(r.header("content-type"));
        if (it.kind == -1) {
            if (!type.startsWith("video/")) type = PlayFile.type(ending(it.url, -1));
        } else if (it.kind == Hls.KEY) type = "application/octet-stream";
        else if (it.kind == Hls.SUBTITLES) type = "text/vtt";
        else if (!type.startsWith("video/") && !type.startsWith("audio/")) type = it.url.contains(".m4s") || it.kind == Hls.MAP ? "video/mp4" : "video/mp2t";
        StringBuilder h = new StringBuilder("Content-Type: ").append(safe(type)).append("\r\n");
        boolean part = r.status == 206;
        if (part || r.header("accept-ranges").equalsIgnoreCase("bytes")) h.append("Accept-Ranges: bytes\r\n");
        if (part) h.append("Content-Range: ").append(safe(r.header("content-range"))).append("\r\n");
        boolean keep = r.length >= 0;
        if (keep) h.append("Content-Length: ").append(r.length).append("\r\n");
        // no length: the end of the connection is the end of the file
        PlayServer.reply(out, part ? "206 Partial Content" : "200 OK", h.toString(), keep);
        if (headOnly) return keep;
        byte[] block = new byte[BLOCK];
        for (int n = r.body.read(block); n >= 0; n = r.body.read(block)) {
            out.write(block, 0, n); // blocks while the TV is not reading: nothing piles up
            meter.sent(n);
        }
        out.flush();
        return keep;
    }

    private static String safe(String s) {
        return s.replaceAll("[\\r\\n]", "");
    }

    static String text(InputStream in, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(8192);
        byte[] block = new byte[8192];
        for (int n = in.read(block); n >= 0; n = in.read(block)) {
            if (b.size() + n > max) throw new IOException("too big");
            b.write(block, 0, n);
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
}
