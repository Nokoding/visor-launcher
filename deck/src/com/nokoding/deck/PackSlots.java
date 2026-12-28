package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Locale;

/**
 * 2.26 packs over Visor Link: the rules for ids, names, slots and file types. Pure Java, no Android types.
 * Nothing a phone sends is ever used as a path: every file name is made here from a checked id, a slot from the
 * fixed list and an extension from the slot's list. docs/packs-protocol.md has the same tables.
 */
final class PackSlots {
    private PackSlots() {}

    static final int K_NONE = -1, K_SOUND = 0, K_ICON = 1, K_THEME = 2, K_WALL = 3, K_MODEL = 4;
    static final String PREFIX = "vl-";
    static final int MAX_NAME = 24, MAX_ICONS = 200, MAX_PATH = 260;
    static final long CAP_SOUND = 1024L * 1024, CAP_CALL = 2L * 1024 * 1024, CAP_ICON = 512L * 1024,
            CAP_THEME = 8L * 1024, CAP_WALL = 8L * 1024 * 1024, CAP_MODEL = 1536L * 1024;

    static final String CALL = "call", NOTE = "note";
    static final String[] SOUND_EXTS = {"wav", "ogg", "mp3", "m4a"};
    static final String[] ICON_EXTS = {"png", "webp"};
    static final String[] WALL_EXTS = {"png", "jpg", "webp"};
    static final String MODEL_DUALSENSE = "model.dualsense", MODEL_XBOX = "model.xbox";

    // ------------------------------------------------------------------ ids and names

    /** 2.66: the id of a pack from a zip: s, i or w and 12 hex digits. */
    static boolean validZipId(String s) {
        return s != null && s.length() == 13 && "siw".indexOf(s.charAt(0)) >= 0 && validId(s.substring(1));
    }

    static boolean validId(String s) {
        if (s == null || s.length() < 8 || s.length() > 16) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }

    /** Letters, digits, space, dot, dash, underscore. 1 to 24 characters, starts with a letter or digit, no "..". */
    static boolean validName(String s) {
        if (s == null || s.isEmpty() || s.length() > MAX_NAME) return false;
        char f = s.charAt(0);
        if (!((f >= 'a' && f <= 'z') || (f >= 'A' && f <= 'Z') || (f >= '0' && f <= '9'))) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == ' ' || c == '.' || c == '-' || c == '_';
            if (!ok) return false;
        }
        return !s.contains("..");
    }

    // ------------------------------------------------------------------ slots

    /** The sound slots, in order: every Deck event, then CALL. The event names come from SoundMap, the loader. */
    static String[] soundSlots() {
        ArrayList<String> out = new ArrayList<>();
        for (String e : SoundMap.EVENTS) out.add("sound." + e);
        out.add("sound." + CALL);
        return out.toArray(new String[0]);
    }

    /** The kind of a slot name, or K_NONE for anything that is not on the list. */
    static int kind(String slot) {
        if (slot == null || slot.length() > 220) return K_NONE;
        if (slot.startsWith("sound.")) {
            String e = slot.substring(6);
            if (e.equals(CALL)) return K_SOUND;
            return SoundMap.index(e) >= 0 ? K_SOUND : K_NONE;
        }
        if (slot.startsWith("icon.")) return IconPacks.validPackage(slot.substring(5)) ? K_ICON : K_NONE;
        if (slot.equals("theme")) return K_THEME;
        if (slot.equals("wallpaper.image")) return K_WALL;
        if (slot.equals(MODEL_DUALSENSE) || slot.equals(MODEL_XBOX)) return K_MODEL;
        return K_NONE;
    }

    static boolean validSlot(String slot) { return kind(slot) != K_NONE; }

    static String[] exts(String slot) {
        switch (kind(slot)) {
            case K_SOUND: return SOUND_EXTS;
            case K_ICON: return ICON_EXTS;
            case K_THEME: return new String[]{"json"};
            case K_WALL: return WALL_EXTS;
            case K_MODEL: return new String[]{"obj"};
            default: return new String[0];
        }
    }

    /** The extension the TV will use, lower case, or null when it is not allowed for this slot. A null or empty header is allowed only for theme and model slots. */
    static String ext(String slot, String header) {
        int k = kind(slot);
        if (k == K_NONE) return null;
        String[] ok = exts(slot);
        if (header == null || header.isEmpty()) return (k == K_THEME || k == K_MODEL) ? ok[0] : null;
        String h = header.toLowerCase(Locale.ROOT);
        if (h.startsWith(".")) h = h.substring(1);
        if (h.equals("jpeg")) h = "jpg";
        for (String e : ok) if (e.equals(h)) return e;
        return null;
    }

    static long cap(String slot) {
        switch (kind(slot)) {
            case K_SOUND: return slot.equals("sound." + CALL) ? CAP_CALL : CAP_SOUND;
            case K_ICON: return CAP_ICON;
            case K_THEME: return CAP_THEME;
            case K_WALL: return CAP_WALL;
            case K_MODEL: return CAP_MODEL;
            default: return 0;
        }
    }

    /** The file name inside the loader's folder, from a checked slot and a checked extension. Null if either is not allowed. */
    static String fileName(String slot, String ext) {
        int k = kind(slot);
        if (k == K_NONE || ext == null) return null;
        boolean ok = false;
        for (String e : exts(slot)) if (e.equals(ext)) ok = true;
        if (!ok) return null;
        switch (k) {
            case K_SOUND: return slot.substring(6) + "." + ext;
            case K_ICON: return slot.substring(5) + "." + ext;
            case K_THEME: return "theme.json";
            case K_WALL: return "wallpaper." + ext;
            default: return slot.equals(MODEL_DUALSENSE) ? "dualsense.obj" : "xbox-one.obj";
        }
    }

    /** The folder name used in soundpacks, icons and wallpapers for a preset. */
    static String folder(String id) { return PREFIX + id; }

    static boolean isPresetFolder(String name) {
        return name != null && name.startsWith(PREFIX) && validId(name.substring(PREFIX.length()));
    }

    // ------------------------------------------------------------------ request paths

    /** One parsed /packs path. kind is the route shape, id and slot are checked. */
    static final class Path {
        static final int LIST = 0, PRESET = 1, SLOT = 2, ACTION = 3, DEACTIVATE = 4, BAD = 5, ZIP = 6;
        int shape = BAD;
        String id = "", slot = "", action = "";
    }

    /**
     * /packs, /packs/ID, /packs/ID/SLOT, /packs/ID/activate, /packs/ID/favorite, /packs/deactivate. Anything else is BAD,
     * including empty segments, dots that climb, percent signs, backslashes, control characters and long paths.
     */
    static Path parsePath(String p) {
        Path r = new Path();
        if (p == null || p.length() > MAX_PATH || !p.startsWith("/packs")) return r;
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c <= 32 || c >= 127 || c == '%' || c == '\\' || c == '?' || c == '#') return r;
        }
        if (p.equals("/packs")) { r.shape = Path.LIST; return r; }
        if (!p.startsWith("/packs/")) return r;
        String[] seg = p.substring(7).split("/", -1);
        if (seg.length == 1 && seg[0].equals("deactivate")) { r.shape = Path.DEACTIVATE; return r; }
        // 2.66: /packs/zips/ID, /packs/zips/ID/activate, /packs/zips/ID/deactivate. "zips" is never a preset id.
        if (seg[0].equals("zips")) {
            if (seg.length < 2 || seg.length > 3 || !validZipId(seg[1])) return r;
            if (seg.length == 3 && !seg[2].equals("activate") && !seg[2].equals("deactivate")) return r;
            r.id = seg[1];
            r.action = seg.length == 3 ? seg[2] : "";
            r.shape = Path.ZIP;
            return r;
        }
        if (seg.length < 1 || seg.length > 2 || !validId(seg[0])) return r;
        r.id = seg[0];
        if (seg.length == 1) { r.shape = Path.PRESET; return r; }
        if (seg[1].equals("activate") || seg[1].equals("favorite")) { r.shape = Path.ACTION; r.action = seg[1]; return r; }
        if (!validSlot(seg[1])) return r;
        r.slot = seg[1];
        r.shape = Path.SLOT;
        return r;
    }

    static boolean isPacksPath(String p) {
        return p != null && (p.equals("/packs") || p.startsWith("/packs/"));
    }
}
