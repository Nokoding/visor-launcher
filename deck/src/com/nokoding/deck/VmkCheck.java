package com.nokoding.deck;

import java.util.ArrayList;

/** 2.62 MOUSE AND KEYBOARD CHECK: the one line the user can report. Pure Java. */
final class VmkCheck {
    private VmkCheck() {}

    /** What the check found. A field stays false when it never got that far. */
    static final class Found {
        boolean adb, helper, uhid, made, seen, plainNotKeyboard, keyboardSeen, keyboardCounted, keyboardGone, setting, clipboard;
        /** The errno name when /dev/uhid said no, for example EACCES. */
        String detail = "";
    }

    static String codes(Found f) {
        if (!f.adb) return "VM1";
        if (!f.helper) return "VM2";
        if (!f.uhid) return "VM3" + (f.detail.matches("[A-Z0-9]{2,16}") ? " " + f.detail : "");
        if (!f.made) return "VM4";
        ArrayList<String> c = new ArrayList<>();
        if (!f.seen) c.add("VM5");
        if (!f.keyboardSeen) c.add("VM6");
        else {
            if (!f.keyboardCounted) c.add("VM7");
            if (!f.keyboardGone) c.add("VM8");
        }
        if (!f.setting) c.add("VM9");
        if (!f.plainNotKeyboard) c.add("VM10");
        if (!f.clipboard) c.add("VM11");
        return c.isEmpty() ? "VM0" : String.join(" ", c);
    }

    static String line(Found f) {
        String codes = codes(f);
        String words;
        if (!f.adb) words = "ADB LAB IS NOT CONNECTED.";
        else if (!f.helper) words = "THE HELPER DID NOT START.";
        else if (!f.uhid) words = "THE TV REFUSED /dev/uhid.";
        else if (!f.made) words = "/dev/uhid OPENED BUT NO DEVICE COULD BE MADE.";
        else words = "/dev/uhid OPENED. MOUSE AND MEDIA " + (f.seen ? "SEEN" : "NOT SEEN") + " BY ANDROID. KEYBOARD "
                + (!f.keyboardSeen ? "NOT SEEN." : f.keyboardGone && f.keyboardCounted ? "CAME AND WENT." : f.keyboardGone ? "CAME AND WENT BUT DID NOT COUNT AS ONE." : "CAME BUT DID NOT GO.");
        return "CODE " + codes + ". " + words;
    }
}
