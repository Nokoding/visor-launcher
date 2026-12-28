package com.nokoding.deck;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 2.63 PLAY ON TV: what the phone may send (docs/specs/play-on-tv.md). Pure Java, the name lookup comes in from outside.
 * Nothing here writes a title or an address anywhere.
 */
final class PtvWire {
    private PtvWire() {}

    static final int BODY_MAX = 8192, URL_MAX = 2000, TITLE_MAX = 200, POS_MAX = 24 * 60 * 60 * 1000;
    static final String HLS = "application/x-mpegURL", DASH = "application/dash+xml";

    /** An address taken apart. rest is the path, query and fragment, as sent. */
    static final class Url {
        final String text, scheme, host, rest;

        Url(String text, String scheme, String host, String rest) {
            this.text = text;
            this.scheme = scheme;
            this.host = host;
            this.rest = rest;
        }

        String path() {
            int end = 0;
            while (end < rest.length() && rest.charAt(end) != '?' && rest.charAt(end) != '#') end++;
            return rest.substring(0, end);
        }

        /** The value of one query part, or "". */
        String query(String name) {
            int q = rest.indexOf('?'), hash = rest.indexOf('#');
            if (q < 0 || (hash >= 0 && hash < q)) return "";
            for (String part : rest.substring(q + 1, hash < 0 ? rest.length() : hash).split("&")) {
                if (part.startsWith(name + "=")) return part.substring(name.length() + 1);
            }
            return "";
        }
    }

    /** A link of a site the TV may have an app for. */
    static final class Site {
        final String name, url;
        /** The apps Deck knows for it and what the chooser calls them, in order. */
        final String[] packages, names;

        Site(String name, String url, String[] packages, String[] names) {
            this.name = name;
            this.url = url;
            this.packages = packages;
            this.names = names;
        }
    }

    /**
     * 2.67: SmartTube's ids are from its smarttubetv/build.gradle (stable, beta, F-Droid, plain) and the older releases.
     */
    static final String[] YOUTUBE_APPS = {"com.google.android.youtube.tv", "org.smarttube.stable", "org.smarttube.beta",
            "app.smarttube.fdroid", "app.smarttube", "com.teamsmart.videomanager.tv", "com.liskovsoft.smarttubetv.beta"};
    private static final String[] YOUTUBE_NAMES = {"YouTube", "SmartTube", "SmartTube Beta", "SmartTube (F-Droid)", "SmartTube",
            "SmartTube (old)", "SmartTube Beta (old)"};
    private static final String[] TWITCH_APPS = {"tv.twitch.android.app"}, TWITCH_NAMES = {"Twitch"};

    /** One thing to play. site is null for a video address. */
    static final class Item {
        String url = "", title = "", type = "", player = "";
        int pos;
        Site site;
    }

    interface Names { InetAddress[] all(String host) throws UnknownHostException; }

    private static final Pattern HOST = Pattern.compile("[a-z0-9_-]+(\\.[a-z0-9_-]+)*\\.?");
    private static final Pattern IPV6 = Pattern.compile("[0-9a-f:.]+");
    private static final Pattern QUAD = Pattern.compile("(0|[1-9][0-9]{0,2})(\\.(0|[1-9][0-9]{0,2})){3}");
    /** What a name lookup would read as a number in some other way than four plain parts. */
    private static final Pattern NUMBERISH = Pattern.compile("([0-9]+|0x[0-9a-f]*)(\\.([0-9]+|0x[0-9a-f]*))*\\.?");
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{6,20}");
    private static final Pattern VIDEO = Pattern.compile("video/[a-z0-9.+*-]{1,60}");

    /** http or https, short, no spaces, control or direction characters, no user name in it. Null when it is not that. */
    static Url url(String s) {
        if (s == null || s.isEmpty() || s.length() > URL_MAX) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c <= ' ' || Character.isISOControl(c) || Character.getType(c) == Character.FORMAT || Character.isWhitespace(c) || c == '\\') return null;
        }
        String scheme = s.regionMatches(true, 0, "http://", 0, 7) ? "http" : s.regionMatches(true, 0, "https://", 0, 8) ? "https" : null;
        if (scheme == null) return null;
        int from = scheme.length() + 3, end = from;
        while (end < s.length() && "/?#".indexOf(s.charAt(end)) < 0) end++;
        String at = s.substring(from, end).toLowerCase(Locale.ROOT), host, port = "";
        if (at.indexOf('@') >= 0 || at.indexOf('%') >= 0) return null;
        if (at.startsWith("[")) {
            int close = at.indexOf(']');
            if (close < 0) return null;
            host = at.substring(1, close);
            String after = at.substring(close + 1);
            if (!after.isEmpty() && !after.startsWith(":")) return null;
            port = after.isEmpty() ? "" : after.substring(1);
            if (host.indexOf(':') < 0 || !IPV6.matcher(host).matches()) return null;
        } else {
            int colon = at.indexOf(':');
            host = colon < 0 ? at : at.substring(0, colon);
            port = colon < 0 ? "" : at.substring(colon + 1);
            if (!HOST.matcher(host).matches()) return null;
            if (NUMBERISH.matcher(host).matches() && !quad(host)) return null;
        }
        if (!port.isEmpty() && (!port.matches("[0-9]{1,5}") || Integer.parseInt(port) < 1 || Integer.parseInt(port) > 65535)) return null;
        // the scheme and host in small letters, the rest as sent
        return new Url(scheme + "://" + at + s.substring(end), scheme, host, s.substring(end));
    }

    private static boolean quad(String host) {
        if (!QUAD.matcher(host).matches()) return false;
        for (String p : host.split("\\.")) if (Integer.parseInt(p) > 255) return false;
        return true;
    }

    /**
     * True when the TV may be told to open this. Never the TV itself. An http address inside the home network has to be
     * the phone that asks, so a phone cannot point a player at another device.
     */
    static boolean reachable(Url u, InetAddress peer, Names names) {
        InetAddress[] all;
        try {
            all = names.all(u.host);
        } catch (UnknownHostException e) {
            return false;
        }
        if (all == null || all.length == 0) return false;
        for (InetAddress a : all) {
            byte[] b = a.getAddress();
            if (a.isLoopbackAddress() || a.isAnyLocalAddress() || a.isMulticastAddress() || (b.length == 4 && b[0] == 0)) return false;
            boolean home = NoteLink.privateAddress(b) || a.isLinkLocalAddress() || a.isSiteLocalAddress();
            if (home && u.scheme.equals("http") && !a.equals(peer)) return false;
        }
        return true;
    }

    /** The type to hand a player, or null when the given one is not a video. Empty means guess from the file name. */
    static String type(String given, Url u) {
        String t = given == null ? "" : given;
        int semi = t.indexOf(';');
        if (semi >= 0) t = t.substring(0, semi);
        t = t.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty() || t.equals("application/octet-stream")) {
            String p = u.path().toLowerCase(Locale.ROOT);
            String ext = p.substring(p.lastIndexOf('.') + 1);
            switch (ext) {
                case "mp4": case "m4v": return "video/mp4";
                case "mkv": return "video/x-matroska";
                case "webm": return "video/webm";
                case "mov": return "video/quicktime";
                case "avi": return "video/x-msvideo";
                case "ts": return "video/mp2t";
                case "m3u8": return HLS;
                case "mpd": return DASH;
                default: return "video/*";
            }
        }
        switch (t) {
            case "application/x-mpegurl": case "application/vnd.apple.mpegurl": case "audio/mpegurl": case "audio/x-mpegurl": return HLS;
            case "application/dash+xml": return DASH;
            case "application/x-matroska": return "video/x-matroska";
            case "application/mp4": return "video/mp4";
            default: return VIDEO.matcher(t).matches() ? t : null;
        }
    }

    /** One plain line, at most TITLE_MAX characters. */
    static String title(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]", " ").replaceAll("\\s+", " ").trim();
        if (s.length() > TITLE_MAX) {
            int cut = Character.isHighSurrogate(s.charAt(TITLE_MAX - 1)) ? TITLE_MAX - 1 : TITLE_MAX;
            s = s.substring(0, cut).trim();
        }
        return s;
    }

    /**
     * YouTube and Twitch pages, rewritten to the plain form their TV apps know. Only the address is rewritten, no page is
     * read. Null for any other host.
     */
    static Site site(Url u, int posMs) {
        String h = u.host.endsWith(".") ? u.host.substring(0, u.host.length() - 1) : u.host;
        if (h.startsWith("www.")) h = h.substring(4);
        else if (h.startsWith("m.")) h = h.substring(2);
        if (h.equals("youtube.com") || h.equals("youtu.be") || h.equals("music.youtube.com") || h.equals("youtube-nocookie.com")) {
            String path = u.path(), id = "";
            String[] parts = path.split("/");
            if (h.equals("youtu.be")) id = parts.length > 1 ? parts[1] : "";
            else if (parts.length > 2 && (parts[1].equals("shorts") || parts[1].equals("live") || parts[1].equals("embed"))) id = parts[2];
            else if (path.equals("/watch")) id = u.query("v");
            String url;
            if (ID.matcher(id).matches()) {
                url = "https://www.youtube.com/watch?v=" + id;
                String list = u.query("list");
                if (list.matches("[A-Za-z0-9_-]{2,64}")) url += "&list=" + list;
                String t = u.query("t").isEmpty() ? u.query("start") : u.query("t");
                if (!t.matches("[0-9hms]{1,10}")) t = posMs >= 1000 ? String.valueOf(posMs / 1000) : "";
                if (!t.isEmpty()) url += "&t=" + t;
            } else {
                url = "https://www.youtube.com" + u.rest;
            }
            return new Site("YOUTUBE", url, YOUTUBE_APPS, YOUTUBE_NAMES);
        }
        if (h.equals("twitch.tv")) return new Site("TWITCH", "https://www.twitch.tv" + u.rest, TWITCH_APPS, TWITCH_NAMES);
        if (h.equals("clips.twitch.tv")) return new Site("TWITCH", "https://clips.twitch.tv" + u.rest, TWITCH_APPS, TWITCH_NAMES);
        return null;
    }

    /** Reads a POST /play body into out. Returns null, or the error word for a 400. Slow: it may look up a name. */
    static String read(String body, InetAddress peer, Names names, Item out) {
        try {
            JSONObject j = new JSONObject(body);
            if (!(j.opt("v") instanceof Integer) || j.getInt("v") != 1) return "version";
            Object url = j.opt("url"), title = j.opt("title"), type = j.opt("type"), player = j.opt("player"), pos = j.opt("pos");
            if (!(url instanceof String)) return "url";
            if ((title != null && !(title instanceof String)) || (type != null && !(type instanceof String))
                    || (player != null && !(player instanceof String)) || (pos != null && !(pos instanceof Integer))) return "request";
            Url u = url((String) url);
            if (u == null) return "url";
            out.title = title(title == null ? "" : (String) title);
            out.player = player == null ? "" : (String) player;
            if (!out.player.isEmpty() && !KillCmd.validPackage(out.player)) return "player";
            out.pos = pos == null ? 0 : Math.max(0, Math.min(POS_MAX, (Integer) pos));
            out.site = site(u, out.pos);
            if (out.site != null) {
                out.url = out.site.url;
                return null;
            }
            out.url = u.text;
            out.type = type(type == null ? "" : (String) type, u);
            if (out.type == null) return "type";
            return reachable(u, peer, names) ? null : "host";
        } catch (JSONException e) {
            return "request";
        }
    }
}
