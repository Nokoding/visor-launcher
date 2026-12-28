package com.nokoding.visorlink;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.13 PLAY ON TV: what another app's share asks for, treated as untrusted. A video has to be a content address: a file
 * address could point at Visor Link's own private files. A text has to hold an http or https link, the first one wins.
 * Nothing on a page is read or scraped. Pure Java. No title and no address is ever logged.
 */
final class PlayLink {
    private PlayLink() {}

    static final int URL_MAX = 2000, TEXT_MAX = 20000;
    /** A link straight to a video, a page whose TV app opens it, a site with copy protection, or not known yet. */
    static final int DIRECT = 0, SITE = 1, PROTECTED = 2, UNKNOWN = 3;

    private static final Pattern LINK = Pattern.compile("(?i)\\bhttps?://[^\\s<>\"\\\\\\p{Cc}\\p{Cf}\\p{Z}]+");
    private static final String[] PROTECTED_HOSTS = {"netflix.com", "disneyplus.com", "primevideo.com", "hulu.com", "max.com", "hbomax.com",
            "paramountplus.com", "peacocktv.com", "tv.apple.com"};

    /** The one video of a share: a content address that is not one of our own. Null when there is none. */
    static String video(List<String> streams, String self) {
        if (streams == null || streams.size() != 1) return null;
        String u = streams.get(0);
        if (u == null || u.length() > URL_MAX || !u.regionMatches(true, 0, "content://", 0, 10)) return null;
        int end = 10;
        while (end < u.length() && "/?#".indexOf(u.charAt(end)) < 0) end++;
        String at = u.substring(10, end);
        // "10@authority" names another user of the phone, "%" could hide our own name
        if (at.isEmpty() || at.indexOf('%') >= 0 || at.substring(at.indexOf('@') + 1).toLowerCase(Locale.ROOT).startsWith(self)) return null;
        return u;
    }

    /** The first http or https link in a text, without the punctuation around it. Null when there is none or it is too long. */
    static String first(String text) {
        if (text == null) return null;
        Matcher m = LINK.matcher(text.length() > TEXT_MAX ? text.substring(0, TEXT_MAX) : text);
        while (m.find()) {
            String u = trim(m.group());
            if (u.length() <= URL_MAX && host(u) != null) return u;
        }
        return null;
    }

    private static String trim(String u) {
        while (!u.isEmpty()) {
            char c = u.charAt(u.length() - 1);
            if (".,;:!?'".indexOf(c) >= 0 || c == '\u2019' || c == '\u201d' || (c == ')' && count(u, ')') > count(u, '('))
                    || (c == ']' && count(u, ']') > count(u, '[')) || (c == '}' && count(u, '}') > count(u, '{'))) {
                u = u.substring(0, u.length() - 1);
            } else break;
        }
        return u;
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++;
        return n;
    }

    /** The host in small letters, or null when the address has none or carries a user name. */
    static String host(String url) {
        int from = url.indexOf("://") + 3, end = from;
        while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) end++;
        String at = url.substring(from, end).toLowerCase(Locale.ROOT);
        if (at.indexOf('@') >= 0) return null;
        if (at.startsWith("[")) return at.indexOf(']') > 1 ? at.substring(1, at.indexOf(']')) : null;
        int colon = at.indexOf(':');
        String h = colon < 0 ? at : at.substring(0, colon);
        while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        return h.isEmpty() ? null : h;
    }

    /** The path, without query and fragment. */
    private static String path(String url) {
        int from = url.indexOf("://") + 3, start = from;
        while (start < url.length() && "/?#".indexOf(url.charAt(start)) < 0) start++;
        int end = start;
        while (end < url.length() && url.charAt(end) != '?' && url.charAt(end) != '#') end++;
        return url.substring(start, end);
    }

    /** The video type the ending of the path names, or "". */
    static String pathType(String url) {
        String p = path(url).toLowerCase(Locale.ROOT);
        String e = p.substring(p.lastIndexOf('.') + 1);
        if (e.equals("m3u8")) return PlayFile.HLS;
        if (e.equals("mpd")) return PlayFile.DASH;
        return PlayFile.videoEnding(p) ? PlayFile.type(e) : "";
    }

    static int kind(String url) {
        String h = host(url);
        if (h == null) return UNKNOWN;
        // the same hosts the TV knows (Deck's PtvWire.site)
        String bare = h.startsWith("www.") ? h.substring(4) : h.startsWith("m.") ? h.substring(2) : h;
        if (bare.equals("youtube.com") || bare.equals("youtu.be") || bare.equals("music.youtube.com") || bare.equals("youtube-nocookie.com")
                || bare.equals("twitch.tv") || bare.equals("clips.twitch.tv")) return SITE;
        for (String p : PROTECTED_HOSTS) if (bare.equals(p) || bare.endsWith("." + p)) return PROTECTED;
        return pathType(url).isEmpty() ? UNKNOWN : DIRECT;
    }

    /** The type to send for what a server said it is, or null when that is not a video. */
    static String served(String contentType, String url) {
        String t = PlayFile.mime(contentType);
        if (t.equals("application/x-mpegurl") || t.equals("application/vnd.apple.mpegurl") || t.equals("audio/mpegurl") || t.equals("audio/x-mpegurl")) return PlayFile.HLS;
        if (t.equals("application/dash+xml")) return PlayFile.DASH;
        if (t.startsWith("video/") || t.equals("application/x-matroska") || t.equals("application/mp4")) return PlayFile.type(t, PlayFile.ending("", t));
        if (t.equals("application/octet-stream") && !pathType(url).isEmpty()) return pathType(url);
        return null;
    }

    /** A name for a direct link: the last part of its path, decoded. "" when there is none. */
    static String nameOf(String url) {
        String p = path(url);
        while (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        String last = p.substring(p.lastIndexOf('/') + 1);
        if (last.isEmpty()) return "";
        try {
            String d = new URI("x:/" + last).getPath();
            last = d == null ? last : d.substring(1);
        } catch (URISyntaxException ignored) {
            // shown as it is
        }
        return PlayFile.title(last);
    }
}
