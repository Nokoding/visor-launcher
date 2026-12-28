package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.27 ADB LAB: the intents that open the Wireless debugging page, in the order to try them. Pure data. The lab (on
 * Android) turns each into a real Intent, skips one that no app answers, starts the first that works, and logs which.
 *
 * Why a list: Google TV's Settings is not the phone Settings app. The Developer options screen has a stable action
 * (APPLICATION_DEVELOPMENT_SETTINGS), which AOSP's TvSettings answers with its DevelopmentActivity. The Wireless
 * debugging page itself has no public action that was found, so the lab opens Developer options and the user
 * moves down to Wireless debugging. The phone Settings fragment is listed first for boxes that use it. None of
 * these was verified on the onn box: that is what the lab is for.
 */
final class AdbIntents {
    private AdbIntents() {}

    static final class Candidate {
        final String id;
        final String label;
        final String action;
        final String pkg;
        final String cls;
        /** Pairs of extra key and value, all strings. */
        final String[] extras;

        Candidate(String id, String label, String action, String pkg, String cls, String... extras) {
            this.id = id;
            this.label = label;
            this.action = action;
            this.pkg = pkg;
            this.cls = cls;
            this.extras = extras;
        }

        boolean hasComponent() { return pkg != null && cls != null; }
    }

    static final String ACTION_DEV = "android.settings.APPLICATION_DEVELOPMENT_SETTINGS";
    static final String ACTION_DEV_OLD = "com.android.settings.APPLICATION_DEVELOPMENT_SETTINGS";
    static final String ACTION_SETTINGS = "android.settings.SETTINGS";
    static final String ACTION_ABOUT = "android.settings.DEVICE_INFO_SETTINGS";
    static final String ACTION_VIEW = "android.intent.action.VIEW";

    /** Wireless debugging first (phone style), then Developer options, then plain Settings. */
    static List<Candidate> wirelessDebugging() {
        ArrayList<Candidate> c = new ArrayList<>();
        c.add(new Candidate("PHONE_WD_PAGE", "WIRELESS DEBUGGING PAGE (PHONE SETTINGS)", ACTION_VIEW, "com.android.settings", "com.android.settings.SubSettings",
                ":settings:show_fragment", "com.android.settings.development.WirelessDebuggingFragment"));
        c.add(new Candidate("TV_DEVELOPER", "DEVELOPER OPTIONS (TV SETTINGS)", ACTION_DEV, "com.android.tv.settings", "com.android.tv.settings.system.development.DevelopmentActivity"));
        c.add(new Candidate("DEVELOPER", "DEVELOPER OPTIONS", ACTION_DEV, null, null));
        c.add(new Candidate("DEVELOPER_OLD", "DEVELOPER OPTIONS (OLD ACTION)", ACTION_DEV_OLD, null, null));
        c.add(new Candidate("SETTINGS", "SETTINGS", ACTION_SETTINGS, null, null));
        return c;
    }

    /** Where to go for the one the user must tap if Developer options is missing. */
    static final String ENABLE_DEV_STEPS = "IF DEVELOPER OPTIONS IS MISSING: SETTINGS → SYSTEM → ABOUT, PRESS OK SEVEN TIMES ON THE BUILD NUMBER (ANDROID TV OS BUILD).";

    /** The path to the pairing dialog on Google TV, as the user's guide describes it. */
    static final String PATH = "SETTINGS → SYSTEM → DEVELOPER OPTIONS → WIRELESS DEBUGGING, THEN PAIR DEVICE WITH PAIRING CODE.";

    /**
     * The lab reads text only from a Settings app, never from another app that happens to be on screen. Matches
     * com.android.settings, com.android.tv.settings, com.google.android.tvsettings and the makers' variants.
     */
    static boolean isSettingsPackage(String pkg) {
        if (pkg == null) return false;
        String p = pkg.toLowerCase(java.util.Locale.ROOT);
        if (p.startsWith("com.nokoding.")) return false;
        return p.equals("com.android.settings") || p.endsWith(".settings") || p.contains(".settings.") || p.endsWith("tvsettings") || p.contains("tvsettings.");
    }

    static String describe(Candidate c) {
        StringBuilder b = new StringBuilder(c.label).append(": ").append(c.action);
        if (c.hasComponent()) b.append(" AT ").append(c.pkg).append("/").append(c.cls);
        return b.toString();
    }
}
