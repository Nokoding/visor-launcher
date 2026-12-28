package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.16 an HLS playlist: what is in it, and the same playlist with every address replaced by one of the relay's. A playlist
 * comes from a stranger, so a line that carries an address this class does not know is left out, never passed through: the TV
 * gets no address but the relay's. Protected playlists (FairPlay, Widevine and the like) are refused. Pure Java.
 */
final class Hls {
    private Hls() {}

    /** What an address in a playlist points at. */
    static final int PLAYLIST = 0, SEGMENT = 1, KEY = 2, MAP = 3, SUBTITLES = 4;

    static final int TEXT_MAX = 4 * 1024 * 1024, LINES_MAX = 100_000;

    /** Gives the line that stands for an address: the relay's own short name. */
    interface Names {
        String of(String absolute, int kind);
    }

    static final class Locked extends Exception {
        private static final long serialVersionUID = 1;
    }

    static final class Bad extends Exception {
        private static final long serialVersionUID = 1;

        Bad(String why) { super(why); }
    }

    static final class Info {
        boolean master, live;
        /** Seconds of a media playlist. */
        double seconds;
        /** The playlists a master names, the best picture first. */
        final List<String> children = new ArrayList<String>();
        int height;
        /** The first segment and key of a media playlist. */
        String segment = "", key = "";
        boolean subtitlesOnly;
    }

    private static final Pattern ATTR = Pattern.compile("([A-Z0-9-]+)=(\"[^\"]*\"|[^,\"]*)");
    private static final Pattern VAR = Pattern.compile("\\{\\$([A-Za-z0-9_-]+)\\}");

    static boolean is(String text) {
        return text != null && strip(text).startsWith("#EXTM3U");
    }

    private static String strip(String t) {
        int i = 0;
        while (i < t.length() && (t.charAt(i) == '\uFEFF' || Character.isWhitespace(t.charAt(i)))) i++;
        return t.substring(i);
    }

    static Info read(String text, String base) throws Locked, Bad {
        Info info = new Info();
        walk(text, base, null, info);
        return info;
    }

    static String rewrite(String text, String base, Names names) throws Locked, Bad {
        return walk(text, base, names, new Info());
    }

    private static Map<String, String> attributes(String s) {
        Map<String, String> m = new HashMap<String, String>();
        Matcher a = ATTR.matcher(s);
        while (a.find()) {
            String v = a.group(2);
            if (v.startsWith("\"")) v = v.substring(1, v.length() - 1);
            m.put(a.group(1), v);
        }
        return m;
    }

    private static String walk(String text, String base, Names names, Info info) throws Locked, Bad {
        if (text == null || text.length() > TEXT_MAX) throw new Bad("too big");
        if (!is(text)) throw new Bad("not a playlist");
        String[] lines = strip(text).split("\r\n|\n|\r");
        if (lines.length > LINES_MAX) throw new Bad("too long");
        StringBuilder out = new StringBuilder(text.length() + 256);
        Map<String, String> vars = new HashMap<String, String>();
        boolean variant = false, ended = false, vod = false, media = false, otherSegments = false, vtt = false;
        int bestHeight = -1;
        long bandwidth = 0, bestBandwidth = -1;
        int height = 0;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (!vars.isEmpty() && line.indexOf("{$") >= 0) line = fill(line, vars);
            if (line.charAt(0) != '#') {
                String abs = Upstream.resolve(base, line);
                if (abs == null) throw new Bad("address");
                if (variant) {
                    info.master = true;
                    if (height > bestHeight || (height == bestHeight && bandwidth > bestBandwidth)) {
                        bestHeight = height;
                        bestBandwidth = bandwidth;
                        info.height = height;
                        info.children.add(0, abs);
                    } else info.children.add(abs);
                    add(out, names, abs, PLAYLIST);
                } else {
                    media = true;
                    String low = abs.toLowerCase(Locale.ROOT);
                    int q = low.indexOf('?');
                    boolean sub = (q < 0 ? low : low.substring(0, q)).endsWith(".vtt") || (q < 0 ? low : low.substring(0, q)).endsWith(".webvtt");
                    vtt |= sub;
                    otherSegments |= !sub;
                    if (info.segment.isEmpty()) info.segment = abs;
                    add(out, names, abs, sub ? SUBTITLES : SEGMENT);
                }
                variant = false;
                continue;
            }
            if (!line.startsWith("#EXT")) continue; // a comment
            int colon = line.indexOf(':');
            String tag = colon < 0 ? line : line.substring(0, colon), rest = colon < 0 ? "" : line.substring(colon + 1);
            if (tag.equals("#EXT-X-DEFINE")) {
                Map<String, String> a = attributes(rest);
                if (a.get("NAME") == null || a.get("VALUE") == null || vars.size() > 100) throw new Bad("variables");
                vars.put(a.get("NAME"), a.get("VALUE"));
                continue;
            }
            if (tag.equals("#EXT-X-STREAM-INF")) {
                variant = true;
                Map<String, String> a = attributes(rest);
                height = number(a.get("RESOLUTION") == null ? "" : a.get("RESOLUTION").substring(a.get("RESOLUTION").indexOf('x') + 1));
                bandwidth = number(a.get("BANDWIDTH"));
            } else if (tag.equals("#EXTINF")) {
                media = true;
                int comma = rest.indexOf(',');
                try {
                    double s = Double.parseDouble((comma < 0 ? rest : rest.substring(0, comma)).trim());
                    if (s > 0 && s < 100_000) info.seconds += s;
                } catch (NumberFormatException ignored) {
                    // the player may still take it
                }
            } else if (tag.equals("#EXT-X-ENDLIST")) {
                ended = true;
            } else if (tag.equals("#EXT-X-PLAYLIST-TYPE")) {
                vod = rest.trim().equals("VOD");
            } else if (tag.equals("#EXT-X-PART") || tag.equals("#EXT-X-PART-INF") || tag.equals("#EXT-X-PRELOAD-HINT")
                    || tag.equals("#EXT-X-SERVER-CONTROL") || tag.equals("#EXT-X-RENDITION-REPORT") || tag.equals("#EXT-X-SKIP")) {
                continue; // low latency extras: without them the player takes whole segments
            }
            int kind = -1;
            if (tag.equals("#EXT-X-KEY") || tag.equals("#EXT-X-SESSION-KEY")) {
                Map<String, String> a = attributes(rest);
                String method = a.get("METHOD") == null ? "" : a.get("METHOD").toUpperCase(Locale.ROOT);
                if (!method.equals("NONE")) {
                    String format = a.get("KEYFORMAT"), uri = a.get("URI");
                    if ((format != null && !format.equals("identity")) || !method.equals("AES-128")
                            || (uri != null && uri.toLowerCase(Locale.ROOT).startsWith("skd:"))) throw new Locked();
                }
                kind = KEY;
            } else if (tag.equals("#EXT-X-MAP")) {
                kind = MAP;
            } else if (tag.equals("#EXT-X-MEDIA") || tag.equals("#EXT-X-I-FRAME-STREAM-INF")) {
                kind = PLAYLIST;
                info.master = true;
            }
            if (rest.indexOf("URI=") < 0 && rest.indexOf("-URL=") < 0 && rest.indexOf("://") < 0) {
                add(out, line);
                continue;
            }
            String uri = attributes(rest).get("URI");
            // an address in a tag this class does not know goes nowhere
            if (kind < 0 || uri == null) continue;
            if (kind == KEY && uri.startsWith("data:")) {
                add(out, line);
                continue;
            }
            String abs = Upstream.resolve(base, uri);
            if (abs == null) throw new Bad("address");
            if (tag.equals("#EXT-X-MEDIA")) info.children.add(abs);
            if (kind == KEY && info.key.isEmpty()) info.key = abs;
            if (names != null) {
                // only the quoted URI changes, every other attribute stays as it was
                Matcher m = ATTR.matcher(rest);
                StringBuilder b = new StringBuilder(tag);
                char join = ':';
                while (m.find()) {
                    String key = m.group(1), value = m.group(2);
                    if (key.equals("URI")) value = '"' + names.of(abs, kind) + '"';
                    // any other attribute with an address in it is left out
                    else if (key.endsWith("URI") || key.endsWith("URL") || value.contains("://")) continue;
                    b.append(join).append(key).append('=').append(value);
                    join = ',';
                }
                add(out, b.toString());
            }
        }
        info.live = media && !info.master && !ended && !vod;
        info.subtitlesOnly = vtt && !otherSegments;
        if (!info.master && !media) throw new Bad("empty");
        return out.toString();
    }

    private static void add(StringBuilder out, String line) {
        out.append(line).append('\n');
    }

    private static void add(StringBuilder out, Names names, String abs, int kind) {
        if (names != null) add(out, names.of(abs, kind));
    }

    private static String fill(String line, Map<String, String> vars) throws Bad {
        Matcher m = VAR.matcher(line);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            String v = vars.get(m.group(1));
            if (v == null) throw new Bad("variables");
            m.appendReplacement(b, Matcher.quoteReplacement(v));
            if (b.length() > 20_000) throw new Bad("variables");
        }
        m.appendTail(b);
        return b.toString();
    }

    private static int number(String s) {
        try {
            return s == null ? 0 : (int) Math.min(Integer.MAX_VALUE, Long.parseLong(s.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
