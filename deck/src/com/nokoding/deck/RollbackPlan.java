package com.nokoding.deck;

/**
 * 2.40: the words and the decisions of ROLL BACK. Pure Java.
 *
 * What Android 14 allows (read in the android14-release source, not run on the TV):
 * - pm install -r -d does NOT downgrade Deck. On a user build only the system or root may downgrade an app that is not
 *   debuggable.
 * - pm rollback-app does, when the last update was installed with pm install --enable-rollback. The adb shell is allowed
 *   to do both. Android keeps the old version for 14 days. Deck's manifest asks for the settings to stay.
 * - Otherwise the only way is to uninstall and install the old APK, which clears Deck's data.
 */
final class RollbackPlan {
    private RollbackPlan() {}

    static final String PKG = "com.nokoding.deck";
    static final String CMD = "pm rollback-app " + PKG;
    // a command typed on a phone, not a path this app opens
    //noinspection SdCardPath
    static final String FILES = "/sdcard/Android/data/" + PKG + "/files";

    static final int DONE = 0, NO_ADB = 1, NO_ROLLBACK = 2, FAILED = 3;

    /** What the answer of pm rollback-app means. A lost connection after the command ran is FAILED, never DONE. */
    static int result(boolean ok, String text) {
        String t = text == null ? "" : text;
        if (t.contains("No available rollbacks")) return NO_ROLLBACK;
        return ok && !t.contains("Failure") && !t.contains("Error") && !t.contains("Exception") ? DONE : FAILED;
    }

    static String why(int result, String text) {
        switch (result) {
            case DONE: return "ANDROID IS ROLLING VISOR BACK. VISOR CLOSES AND COMES BACK BY ITSELF.";
            case NO_ADB: return "VISOR HAS NO ADB CONNECTION, SO IT CANNOT ASK ANDROID TO ROLL BACK.";
            case NO_ROLLBACK: return "ANDROID HOLDS NO ROLLBACK FOR VISOR. THE LAST UPDATE WAS NOT INSTALLED WITH ROLLBACK ON, OR IT IS OLDER THAN 14 DAYS.";
            default: return "THE ROLL BACK DID NOT FINISH. " + (text == null ? "" : clip(text));
        }
    }

    private static String clip(String s) { return s.length() > 160 ? s.substring(0, 160) : s; }

    /**
     * The commands for a phone (Termux) or a computer, in order. They work after adb connect TV_IP:PORT. prevFile is the kept
     * APK name, or empty when there is none yet.
     */
    static String manual(String prevFile) {
        boolean have = prevFile != null && !prevFile.isEmpty();
        String apk = have ? "deck-files/update/" + prevFile : "deck-vOLD.apk";
        return "IN TERMUX, AFTER adb connect TV_IP:PORT\n"
                + "TRY FIRST (WORKS ONLY AFTER AN UPDATE WITH ROLLBACK ON)\n"
                + "adb shell " + CMD + "\n\n"
                + "IF THAT SAYS NO, REINSTALL BY HAND\n"
                + "1. adb pull " + FILES + " deck-files\n"
                + (have ? "" : "   NO OLD APK IS KEPT YET. DOWNLOAD deck-vOLD.apk FROM THE GITHUB RELEASE\n")
                + "2. adb shell pm enable com.google.android.apps.tv.launcherx\n"
                + "3. adb uninstall " + PKG + "\n"
                + "4. adb install " + apk + "\n"
                + "5. OPEN VISOR ONCE, THEN adb push deck-files/. " + FILES + "/\n"
                + "6. 2.40 AND NEWER ONLY: adb shell am start -n " + PKG + "/.HomeActivity --es deck_cmd import_settings\n\n"
                + "THE UNINSTALL CLEARS SETTINGS, PERMISSIONS AND PHONE PAIRING. 2.39 AND OLDER CANNOT READ THE SAVED SETTINGS.";
    }

    /** The install over Deck's own adb, with the rollback switched on. The path must be a plain one, no quotes. */
    static String installCommand(String path, long size) {
        return "cat '" + path + "' | pm install -r --enable-rollback -S " + size;
    }
}
