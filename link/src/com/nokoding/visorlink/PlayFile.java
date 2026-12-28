package com.nokoding.visorlink;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 1.13 PLAY ON TV: what a shared video file is called, what type it is, and whether the TV box may fail with its picture.
 * Names come from other apps and are treated as untrusted. Pure Java. Nothing here is logged.
 */
final class PlayFile {
    private PlayFile() {}

    static final int MAX_TITLE = 200, MAX_STEM = 60;
    static final String HLS = "application/x-mpegURL", DASH = "application/dash+xml";

    private static final Pattern VIDEO = Pattern.compile("video/[a-z0-9.+-]{1,60}");
    private static final String[] ENDINGS = {"mp4", "m4v", "mkv", "webm", "mov", "avi", "ts", "m2ts", "3gp", "flv", "wmv", "mpg", "mpeg", "ogv"};

    /** The ending of a name in small letters, "" when there is none. */
    private static String last(String name) {
        String n = name == null ? "" : name;
        int dot = n.lastIndexOf('.');
        return dot < 0 ? "" : n.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static boolean videoEnding(String name) {
        String e = last(name);
        for (String k : ENDINGS) if (k.equals(e)) return true;
        return false;
    }

    /** The type in small letters without its parameters. */
    static String mime(String given) {
        String t = given == null ? "" : given;
        int semi = t.indexOf(';');
        if (semi >= 0) t = t.substring(0, semi);
        return t.trim().toLowerCase(Locale.ROOT);
    }

    /** True when the other app calls it a video, or says nothing useful and the name ends like one. */
    static boolean isVideo(String type, String name) {
        String t = mime(type);
        if (t.startsWith("video/") || t.equals("application/x-matroska") || t.equals("application/mp4")) return true;
        return (t.isEmpty() || t.equals("application/octet-stream")) && videoEnding(name);
    }

    /** The ending the file is served under: the name's own when it is a video one, else the one for the type. */
    static String ending(String name, String type) {
        if (videoEnding(name)) return last(name);
        switch (mime(type)) {
            case "video/x-matroska": case "video/matroska": case "application/x-matroska": return "mkv";
            case "video/webm": return "webm";
            case "video/quicktime": return "mov";
            case "video/3gpp": return "3gp";
            case "video/x-msvideo": case "video/avi": return "avi";
            case "video/mp2t": return "ts";
            case "video/mpeg": return "mpg";
            default: return "mp4";
        }
    }

    /** The type a player is told. */
    static String type(String ending) {
        switch (ending) {
            case "mkv": return "video/x-matroska";
            case "webm": return "video/webm";
            case "mov": return "video/quicktime";
            case "3gp": return "video/3gpp";
            case "avi": return "video/x-msvideo";
            case "ts": case "m2ts": return "video/mp2t";
            case "mpg": case "mpeg": return "video/mpeg";
            case "flv": return "video/x-flv";
            case "wmv": return "video/x-ms-wmv";
            case "ogv": return "video/ogg";
            default: return "video/mp4";
        }
    }

    /** The given type when it names one kind of video, else the one for the ending. */
    static String type(String given, String ending) {
        String t = mime(given);
        return VIDEO.matcher(t).matches() ? t : type(ending);
    }

    /** One plain line for the screen and the TV: no folders, no ending, no control or direction marks. "Video" when empty. */
    static String title(String given) {
        String s = plain(given);
        s = s.substring(Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\')) + 1);
        if (videoEnding(s)) s = s.substring(0, s.lastIndexOf('.'));
        s = s.trim();
        return s.isEmpty() ? "Video" : s;
    }

    /** One line without control or direction marks, at most MAX_TITLE characters. */
    static String plain(String given) {
        String s = given == null ? "" : given;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < MAX_TITLE; ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            int t = Character.getType(c);
            if (Character.isWhitespace(c) || t == Character.LINE_SEPARATOR || t == Character.PARAGRAPH_SEPARATOR || t == Character.CONTROL) {
                if (b.length() > 0 && b.charAt(b.length() - 1) != ' ') b.append(' ');
            } else if (t != Character.FORMAT && t != Character.SURROGATE) {
                b.appendCodePoint(c);
            }
        }
        if (b.length() > MAX_TITLE) b.setLength(MAX_TITLE - 1); // half of a pair never stays
        return b.toString().trim();
    }

    /** The file name in the address: letters, digits, dots, dashes and underscores, then the right ending. */
    static String urlName(String given, String ending) {
        String s = title(given);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < MAX_STEM; i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.';
            if (ok) b.append(c);
            else if (b.length() > 0 && b.charAt(b.length() - 1) != '_') b.append('_');
        }
        while (b.length() > 0 && (b.charAt(0) == '.' || b.charAt(0) == '_')) b.deleteCharAt(0);
        while (b.length() > 0 && (b.charAt(b.length() - 1) == '.' || b.charAt(b.length() - 1) == '_')) b.setLength(b.length() - 1);
        return (b.length() == 0 ? "video" : b.toString()) + "." + ending;
    }

    // ------------------------------------------------------------------ the picture

    /** Android's numbers: MediaFormat.COLOR_TRANSFER_ST2084 and _HLG. */
    static final int TRANSFER_PQ = 6, TRANSFER_HLG = 7;

    /** True when the codec profile (MediaCodecInfo.CodecProfileLevel) is a 10 bit or deeper one. */
    static boolean tenBit(String codec, int profile, int transfer) {
        if (transfer == TRANSFER_PQ || transfer == TRANSFER_HLG) return true;
        switch (codec == null ? "" : codec) {
            case "video/avc": return profile == 0x10 || profile == 0x20 || profile == 0x40 || profile == 0x100000;
            case "video/hevc": return profile == 0x02 || profile == 0x1000 || profile == 0x2000;
            case "video/x-vnd.on2.vp9": return profile == 0x04 || profile == 0x08 || profile >= 0x1000;
            case "video/av01": return profile == 0x02 || profile == 0x1000 || profile == 0x2000;
            default: return false;
        }
    }

    /**
     * One line when the TV box (Full HD) may not play this, "" when nothing is known against it. width and height are the
     * coded picture, 0 when unknown; codec is the video track's type, profile and transfer -1 when the phone did not say.
     */
    static String warning(int width, int height, String codec, int profile, int transfer) {
        if ("video/dolby-vision".equals(codec)) return "DOLBY VISION. THE TV MAY SHOW WRONG COLORS OR NOTHING.";
        if (Math.max(width, height) > 1920 || Math.min(width, height) > 1080) {
            return "THIS IS " + width + " BY " + height + ", ABOVE FULL HD. THE TV MAY NOT PLAY IT.";
        }
        if (tenBit(codec, profile, transfer)) return "THIS IS 10 BIT VIDEO. THE TV MAY NOT PLAY IT.";
        return "";
    }
}
