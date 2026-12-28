package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Packs (docs/packs-protocol.md): the slot names, the file types and the size numbers the phone uses. Pure Java.
 * The numbers are guesses made without real numbers from the TV. Change them here, in one place.
 */
final class PackLimits {
    private PackLimits() {}

    static final int K_NONE = -1, K_SOUND = 0, K_ICON = 1, K_THEME = 2, K_WALL = 3, K_MODEL = 4;

    // what the TV takes (the same as Deck's PackSlots)
    static final long CAP_SOUND = 1024L * 1024, CAP_CALL = 2L * 1024 * 1024, CAP_ICON = 512L * 1024, CAP_THEME = 8L * 1024,
            CAP_WALL = 8L * 1024 * 1024, CAP_MODEL = 1536L * 1024;
    static final int MAX_ICONS = 200, MAX_NAME = 24;

    // what the phone does before it sends
    static final long SOUND_AS_IS = 512L * 1024, SOUND_TARGET = 384L * 1024;
    static final long CALL_AS_IS = 1024L * 1024, CALL_TARGET = 1536L * 1024;
    static final int EVENT_MAX_SECONDS = 10, CALL_MAX_SECONDS = 30;
    static final int BR_MIN_STEREO = 48000, BR_MAX_STEREO = 128000, BR_MIN_MONO = 32000, BR_MAX_MONO = 96000;
    static final int MAX_SAMPLE_RATE = 44100;
    static final int ICON_EDGE = 384, ICON_EDGE_SMALL = 256;
    static final int WALL_W = 1920, WALL_H = 1080, JPEG_QUALITY = 88;
    static final long WALL_AS_IS = 2L * 1024 * 1024;

    static final String[] SOUND_EVENTS = {"move", "wheel_tick", "select", "back", "menu_open", "menu_close", "lock_on", "launch", "error",
            "mode_gamepad", "mode_remote", "toggle", "pack_loaded", "test_complete", "type_tick", "flyout_open", "flyout_close", "note",
            "listen_start", "listen_stop", "slider_up", "slider_down"};
    static final String CALL = "call";
    static final String[] SOUND_EXTS = {"wav", "ogg", "mp3", "m4a"};
    static final String[] ICON_EXTS = {"png", "webp"};
    static final String[] WALL_EXTS = {"png", "jpg", "webp"};

    static boolean validId(String s) {
        if (s == null || s.length() < 8 || s.length() > 16) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }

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

    /** An Android package name as the TV accepts it for an icon slot. */
    static boolean validPackage(String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.length() > 200) return false;
        for (int i = 0; i < pkg.length(); i++) {
            char c = pkg.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '_';
            if (!ok) return false;
        }
        return !pkg.startsWith(".") && !pkg.contains("..");
    }

    /** Every sound slot: the events, then CALL. */
    static List<String> soundSlots() {
        ArrayList<String> out = new ArrayList<String>();
        for (String e : SOUND_EVENTS) out.add("sound." + e);
        out.add("sound." + CALL);
        return out;
    }

    static int kind(String slot) {
        if (slot == null || slot.length() > 220) return K_NONE;
        if (slot.startsWith("sound.")) {
            String e = slot.substring(6);
            return e.equals(CALL) || Arrays.asList(SOUND_EVENTS).contains(e) ? K_SOUND : K_NONE;
        }
        if (slot.startsWith("icon.")) return validPackage(slot.substring(5)) ? K_ICON : K_NONE;
        if (slot.equals("theme")) return K_THEME;
        if (slot.equals("wallpaper.image")) return K_WALL;
        if (slot.equals("model.dualsense") || slot.equals("model.xbox")) return K_MODEL;
        return K_NONE;
    }

    static boolean isCall(String slot) { return ("sound." + CALL).equals(slot); }

    static String[] exts(String slot) {
        switch (kind(slot)) {
            case K_SOUND: return SOUND_EXTS;
            case K_ICON: return ICON_EXTS;
            case K_THEME: return new String[] {"json"};
            case K_WALL: return WALL_EXTS;
            case K_MODEL: return new String[] {"obj"};
            default: return new String[0];
        }
    }

    /** The extension the TV accepts for this slot, lower case ("jpeg" becomes "jpg"), or null. */
    static String ext(String slot, String raw) {
        if (raw == null) return null;
        String h = raw.toLowerCase(Locale.ROOT);
        if (h.startsWith(".")) h = h.substring(1);
        if (h.equals("jpeg")) h = "jpg";
        for (String e : exts(slot)) if (e.equals(h)) return e;
        return null;
    }

    /** The lower case extension of a file name, or "". */
    static String extOf(String name) {
        if (name == null) return "";
        int d = name.lastIndexOf('.');
        return d < 0 || d == name.length() - 1 ? "" : name.substring(d + 1).toLowerCase(Locale.ROOT);
    }

    static long cap(String slot) {
        switch (kind(slot)) {
            case K_SOUND: return isCall(slot) ? CAP_CALL : CAP_SOUND;
            case K_ICON: return CAP_ICON;
            case K_THEME: return CAP_THEME;
            case K_WALL: return CAP_WALL;
            case K_MODEL: return CAP_MODEL;
            default: return 0;
        }
    }

    /** A short name for the screen: NOTE, CALL, WHEEL TICK, ICON com.x, THEME, WALLPAPER, DUALSENSE MODEL. */
    static String label(String slot) {
        switch (kind(slot)) {
            case K_SOUND: return isCall(slot) ? "CALL RINGTONE" : slot.substring(6).replace('_', ' ').toUpperCase(Locale.ROOT) + (slot.equals("sound.note") ? " (NOTIFICATION)" : "");
            case K_ICON: return "ICON " + slot.substring(5);
            case K_THEME: return "THEME";
            case K_WALL: return "WALLPAPER";
            case K_MODEL: return slot.equals("model.xbox") ? "XBOX ONE MODEL" : "DUALSENSE MODEL";
            default: return slot == null ? "" : slot;
        }
    }

    /** "12.4 MB" or "230 KB". */
    static String size(long bytes) {
        if (bytes >= 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0);
        return Math.max(1, (bytes + 512) / 1024) + " KB";
    }
}
