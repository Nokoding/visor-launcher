package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 2.47: the pure rules of the Bluetooth tile: what kind a device is, one list out of the sources, and what the tile says. */
final class BtPlan {
    private BtPlan() {}

    static final int OTHER = 0, HEADPHONES = 1, SPEAKER = 2, GAMEPAD = 3, REMOTE = 4, KEYBOARD = 5;
    static final int MAX_ICONS = 4;
    static final String NONE = "NOTHING CONNECTED", ASK = "HOLD OK FOR NAMES";

    static final class Dev {
        final String name;
        final int kind;

        Dev(String name, int kind) {
            this.name = name == null ? "" : name;
            this.kind = kind;
        }
    }

    /**
     * A kind from the Bluetooth class of a paired device. major is BluetoothClass.Device.Major, device the whole device
     * class. The name decides when the class does not.
     */
    static int ofClass(int major, int device, String name) {
        int named = ofName(name);
        if (major == 0x0400) return named == SPEAKER || device == 0x0414 || device == 0x0428 ? SPEAKER : HEADPHONES;   // audio and video
        if (major == 0x0500) {   // peripheral
            int low = device & 0x3C;
            if (low == 0x04 || low == 0x08) return GAMEPAD;
            if (low == 0x0C) return REMOTE;
            if (named != OTHER) return named;
            return (device & 0x40) != 0 ? KEYBOARD : OTHER;
        }
        return named;
    }

    static int ofName(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (has(n, "controller", "gamepad", "dualsense", "dualshock", "joy-con", "joystick", "8bitdo")) return GAMEPAD;
        if (has(n, "remote")) return REMOTE;
        if (has(n, "keyboard")) return KEYBOARD;
        if (has(n, "speaker", "soundbar", "sound bar", "boombox")) return SPEAKER;
        if (has(n, "headphone", "headset", "earbud", "buds", "airpods", "earphone")) return HEADPHONES;
        return OTHER;
    }

    private static boolean has(String s, String... parts) {
        for (String p : parts) if (s.contains(p)) return true;
        return false;
    }

    /** A kind for an input device: a gamepad by its source, then by name, a keyboard with letters, else a remote. */
    static int ofInput(boolean gamepad, boolean letters, String name) {
        if (gamepad) return GAMEPAD;
        int named = ofName(name);
        if (named != OTHER) return named;
        return letters ? KEYBOARD : REMOTE;
    }

    /**
     * Adds the devices of more that are not in out yet, by name. One controller often shows up as several input devices
     * ("Wireless Controller", "Wireless Controller Touchpad"), so a name that only extends a listed one is the same device.
     */
    static void merge(List<Dev> out, List<Dev> more) {
        for (Dev d : more) {
            boolean have = false;
            for (Dev o : out) {
                String a = o.name.toLowerCase(Locale.ROOT), b = d.name.toLowerCase(Locale.ROOT);
                if (a.equals(b) || b.startsWith(a + " ") || a.startsWith(b + " ")) { have = true; break; }
            }
            if (!have) out.add(d);
        }
    }

    /** The words on the tile: the one device's name, nothing when icons stand there, or why there is no name. */
    static String text(List<Dev> devices, boolean mayAsk) {
        if (devices.size() == 1) return devices.get(0).name.isEmpty() ? "1 DEVICE" : devices.get(0).name;
        if (devices.size() > 1) return "";
        return mayAsk ? ASK : NONE;
    }

    /** The icons for two or more devices, at most MAX_ICONS of them, else null. */
    static int[] icons(List<Dev> devices) {
        if (devices.size() < 2) return null;
        int[] out = new int[Math.min(MAX_ICONS, devices.size())];
        for (int i = 0; i < out.length; i++) out[i] = devices.get(i).kind;
        return out;
    }

    static List<Dev> list() { return new ArrayList<>(); }
}
