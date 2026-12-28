package com.nokoding.deck;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * 2.26: a sanity check that a file starts like the type it says it is. Pure Java. It is not a security scan: it
 * catches a wrong file picked by mistake before it takes room on the TV. The TV's own loaders still decide whether
 * they can use the file.
 */
final class PackSniff {
    private PackSniff() {}

    static final int HEAD = 16;

    private static boolean at(byte[] b, int off, String s) {
        if (b.length < off + s.length()) return false;
        for (int i = 0; i < s.length(); i++) if (b[off + i] != (byte) s.charAt(i)) return false;
        return true;
    }

    /** True when the first bytes (up to HEAD of them, fewer for a tiny file) fit the extension. Json and obj are judged on text elsewhere (see text()). */
    static boolean head(String ext, byte[] b, int n) {
        if (ext == null || b == null || n <= 0) return false;
        byte[] h = n == b.length ? b : java.util.Arrays.copyOf(b, n);
        switch (ext) {
            case "png": return h.length >= 8 && (h[0] & 255) == 0x89 && at(h, 1, "PNG") && h[4] == 0x0D && h[5] == 0x0A;
            case "jpg": return h.length >= 3 && (h[0] & 255) == 0xFF && (h[1] & 255) == 0xD8 && (h[2] & 255) == 0xFF;
            case "webp": return at(h, 0, "RIFF") && at(h, 8, "WEBP");
            case "wav": return at(h, 0, "RIFF") && at(h, 8, "WAVE");
            case "ogg": return at(h, 0, "OggS");
            case "mp3": return at(h, 0, "ID3") || (h.length >= 2 && (h[0] & 255) == 0xFF && (h[1] & 0xE0) == 0xE0);
            case "m4a": return at(h, 4, "ftyp");
            case "json": case "obj": return true;   // see text()
            default: return false;
        }
    }

    /** The text types, checked after the whole file is on disk: json must be a JSON object that ThemeSpec reads, obj must look like OBJ. */
    static boolean text(String ext, byte[] all, int n) {
        if (all == null || n <= 0) return false;
        for (int i = 0; i < Math.min(n, 4096); i++) if (all[i] == 0) return false;
        String s = new String(all, 0, n, StandardCharsets.UTF_8);
        if (ext.equals("json")) {
            String t = s.trim();
            if (!t.startsWith("{")) return false;
            try { new JSONObject(t); } catch (Exception e) { return false; }
            return ThemeSpec.parse(s) != null;
        }
        if (ext.equals("obj")) {
            int v = 0, f = 0, pos = 0;
            while (pos < s.length()) {
                int e = s.indexOf('\n', pos);
                if (e < 0) e = s.length();
                if (s.startsWith("v ", pos)) v++;
                else if (s.startsWith("f ", pos)) f++;
                pos = e + 1;
            }
            return v >= 4 && f >= 1;
        }
        return false;
    }

    static boolean isText(String ext) { return "json".equals(ext) || "obj".equals(ext); }
}
