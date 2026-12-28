package com.nokoding.deck;

/**
 * 2.30: the preset commands of the ADB LAB shell box. A remote has no keyboard, so the box offers a short list to pick
 * from. Every line is a read, none changes the TV, and every one passes AdbShellGuard (a test checks that). Pure Java.
 */
final class AdbShellPresets {
    private AdbShellPresets() {}

    static final String PKG = "com.nokoding.deck";

    static final String[] NAMES = {
        "WHO AM I", "TV MODEL", "ANDROID VERSION", "IS VISOR INSTALLED", "ACCESSIBILITY LIST", "NOTIFICATION LISTENERS",
        "USAGE ACCESS APPOP", "WIRELESS DEBUGGING FLAG", "FREE MEMORY"};

    static final String[] COMMANDS = {
        "id", "getprop ro.product.model", "getprop ro.build.version.release", "pm path " + PKG, "settings get secure enabled_accessibility_services",
        "settings get secure enabled_notification_listeners", "appops get " + PKG + " GET_USAGE_STATS", "settings get global adb_wifi_enabled", "grep MemAvailable /proc/meminfo"};

    static int size() { return NAMES.length; }

    static String command(int i) { return i >= 0 && i < COMMANDS.length ? COMMANDS[i] : COMMANDS[0]; }
}
