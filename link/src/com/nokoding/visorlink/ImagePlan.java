package com.nokoding.visorlink;

/** Packs: how big an image should be when it goes to the TV. Pure Java. The bitmap work is in ImagePrep (Android only). */
final class ImagePlan {
    private ImagePlan() {}

    /** Scales (w, h) down so the long side is at most edge. Never scales up. Always at least 1 by 1. */
    static int[] fitEdge(int w, int h, int edge) {
        if (w <= 0 || h <= 0) return new int[] {1, 1};
        int longSide = Math.max(w, h);
        if (longSide <= edge) return new int[] {w, h};
        double s = (double) edge / longSide;
        return new int[] {Math.max(1, (int) Math.round(w * s)), Math.max(1, (int) Math.round(h * s))};
    }

    /** Scales down to fit inside 1920 by 1080. Never scales up. */
    static int[] fitWallpaper(int w, int h) {
        if (w <= 0 || h <= 0) return new int[] {1, 1};
        double s = Math.min(1.0, Math.min((double) PackLimits.WALL_W / w, (double) PackLimits.WALL_H / h));
        if (s >= 1.0) return new int[] {w, h};
        return new int[] {Math.max(1, (int) Math.round(w * s)), Math.max(1, (int) Math.round(h * s))};
    }

    static boolean iconAsIs(String ext, int w, int h, long bytes) {
        return ("png".equals(ext) || "webp".equals(ext)) && Math.max(w, h) <= PackLimits.ICON_EDGE && bytes > 0 && bytes <= PackLimits.CAP_ICON;
    }

    static boolean wallpaperAsIs(String ext, int w, int h, long bytes) {
        boolean okExt = "png".equals(ext) || "jpg".equals(ext) || "webp".equals(ext);
        return okExt && w <= PackLimits.WALL_W && h <= PackLimits.WALL_H && bytes > 0 && bytes <= PackLimits.WALL_AS_IS;
    }

    /** The decoder sample size (a power of two) that keeps an image at least target pixels on its long side. */
    static int sampleSize(int w, int h, int target) {
        int s = 1;
        int longSide = Math.max(w, h);
        while (longSide / (s * 2) >= target) s *= 2;
        return s;
    }

    /**
     * A theme file: a JSON object, at most 8 KB, the same test Deck's ThemeSpec.parse makes (found by the interop run, the
     * phone used to check only that format and colors were there): format is the number 1, colors holds accent, accent2,
     * background, panel and text as six digit hex (a leading # is fine), and background2 and dim too when present.
     * Returns null when fine, else the reason.
     */
    static String themeProblem(byte[] b) {
        if (b == null || b.length == 0) return "THE FILE IS EMPTY";
        if (b.length > PackLimits.CAP_THEME) return "A THEME FILE IS AT MOST 8 KB";
        try {
            org.json.JSONObject o = new org.json.JSONObject(new String(b, java.nio.charset.StandardCharsets.UTF_8).trim());
            if (!o.has("format") || !(o.opt("colors") instanceof org.json.JSONObject)) return "NOT A VISOR THEME FILE (NEEDS format AND colors)";
            Object f = o.opt("format");
            if (!(f instanceof Number) || ((Number) f).intValue() != 1 || ((Number) f).doubleValue() != 1) return "THIS THEME FORMAT IS NOT ONE THE TV READS (format 1)";
            org.json.JSONObject c = (org.json.JSONObject) o.opt("colors");
            String[] need = {"accent", "accent2", "background", "panel", "text"};
            for (String k : need) if (!hex6(c.opt(k))) return "COLOR " + k + " MUST BE SIX HEX DIGITS LIKE #FF2E97";
            String[] maybe = {"background2", "dim"};
            for (String k : maybe) if (c.has(k) && !hex6(c.opt(k))) return "COLOR " + k + " MUST BE SIX HEX DIGITS LIKE #FF2E97";
            return null;
        } catch (org.json.JSONException e) {
            return "NOT A JSON FILE";
        }
    }

    private static boolean hex6(Object o) {
        if (!(o instanceof String)) return false;
        String s = (String) o;
        String h = s.startsWith("#") ? s.substring(1) : s;
        if (h.length() != 6) return false;
        for (int i = 0; i < 6; i++) if (Character.digit(h.charAt(i), 16) < 0) return false;
        return true;
    }

    /** A model file: at most 1.5 MB of OBJ text with some v and f lines. Null when fine. */
    static String modelProblem(byte[] b) {
        if (b == null || b.length == 0) return "THE FILE IS EMPTY";
        if (b.length > PackLimits.CAP_MODEL) return "OVER 1.5 MB. REDUCE THE MODEL FIRST (VISOR TAKES UP TO 24000 TRIANGLES)";
        int v = 0, f = 0;
        for (int i = 0; i < Math.min(b.length, 4096); i++) if (b[i] == 0) return "NOT AN OBJ TEXT FILE";
        String s = new String(b, java.nio.charset.StandardCharsets.UTF_8);
        for (String line : s.split("\n")) {
            if (line.startsWith("v ")) v++;
            else if (line.startsWith("f ")) f++;
        }
        return v >= 4 && f >= 1 ? null : "NOT AN OBJ MODEL (NEEDS v AND f LINES)";
    }
}
