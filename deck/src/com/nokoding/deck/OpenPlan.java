package com.nokoding.deck;

/** 2.43: where OPEN APP goes. The TV when the app is installed there, else the phone the note came from. Pure Java. */
final class OpenPlan {
    static final int ON_TV = 0, ON_PHONE = 1, NOWHERE = 2;
    static final String OPENING = "OPENING ON YOUR PHONE", NOT_ON_TV = "APP NOT ON THE TV", TAP = "TAP THE NOTIFICATION ON YOUR PHONE",
            FAILED = "YOUR PHONE COULD NOT OPEN IT", SILENT = "THE PHONE DID NOT ANSWER";
    /** How long the TV waits for the phone's answer. */
    static final long WAIT_MS = 20_000;

    private OpenPlan() {}

    /** @param phoneOpens the phone sent openV 1 with this note (Visor Link 1.4 or newer) */
    static int choose(boolean installedOnTv, boolean phoneNote, boolean phoneOpens) {
        if (installedOnTv) return ON_TV;
        return phoneNote && phoneOpens ? ON_PHONE : NOWHERE;
    }

    /** 2.43.2: the app can be opened on both sides, so the card asks which one. */
    static boolean ask(boolean installedOnTv, boolean phoneSide) { return installedOnTv && phoneSide; }

    /**
     * 2.43.2: the apps a phone has sent notes from with openV 1, with the device and note id of the latest one, so a TV
     * note of the same app can offer the phone too. In memory only, the oldest goes past MAX.
     */
    static final class Seen {
        static final int MAX = 40;

        private final java.util.LinkedHashMap<String, String[]> map = new java.util.LinkedHashMap<>();

        synchronized void put(String pkg, String deviceId, String key) {
            if (pkg == null || pkg.isEmpty() || deviceId == null || key == null || key.isEmpty()) return;
            map.remove(pkg);
            map.put(pkg, new String[]{deviceId, key});
            if (map.size() > MAX) map.remove(map.keySet().iterator().next());
        }

        /** {device id, note id}, or null when no phone has sent this app. */
        synchronized String[] get(String pkg) { return map.get(pkg); }
    }

    /** What the card says when the phone answered. */
    static String answer(boolean ok, boolean tap) { return !ok ? FAILED : (tap ? TAP : OPENING); }
}
