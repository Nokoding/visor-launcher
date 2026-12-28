package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 2.64: the decisions of IPHONE AND IPAD ALERTS, pure: may the link run, how fast to advertise, how long to wait after a
 * failure, who may connect, which alerts become notes and what they look like. Private build only.
 */
final class AncsPlan {
    private AncsPlan() {}

    static final int OFF = 0, NEEDS_ANDROID = 1, HELD = 2, NO_PERMISSION = 3, BT_OFF = 4, NO_LE = 5, NOT_PAIRED = 6, RUN = 7;
    /** The TV advertises often for this long after the link is lost, then in low power. */
    static final long FAST_MS = 60_000;
    /** A link that held this long was a good one, so the next wait starts short again. */
    static final long STABLE_MS = 60_000;
    /** How long one direct connect may take. */
    static final long DIRECT_MS = 15_000;
    private static final long[] RETRY = {2_000, 5_000, 15_000, 30_000, 60_000};
    private static final long[] ASK = {6_000, 30_000, 120_000, 300_000};
    static final int CATEGORY_CALL = 1, CATEGORY_SOCIAL = 4;

    /** held: the pairing screen or the test is open and owns Bluetooth. paired: the saved device is still bonded. */
    static int plan(boolean on, int sdk, boolean held, boolean permission, boolean btOn, boolean le, boolean paired) {
        if (!on) return OFF;
        if (sdk < 31) return NEEDS_ANDROID;
        if (held) return HELD;
        return blocker(permission, btOn, le, paired);
    }

    /** What stands in the way of the link, or RUN. */
    static int blocker(boolean permission, boolean btOn, boolean le, boolean paired) {
        if (!permission) return NO_PERMISSION;
        if (!btOn) return BT_OFF;
        if (!le) return NO_LE;
        return paired ? RUN : NOT_PAIRED;
    }

    /** The few words of the Setup row. */
    static String status(boolean on, int blocker, boolean connected) {
        String why;
        switch (blocker) {
            case NEEDS_ANDROID: why = "NEEDS ANDROID 12"; break;
            case NO_PERMISSION: why = "ALLOW NEARBY DEVICES"; break;
            case BT_OFF: why = "BLUETOOTH IS OFF"; break;
            case NO_LE: why = "NO BLUETOOTH LE"; break;
            case NOT_PAIRED: why = "NOT PAIRED"; break;
            default: return !on ? "OFF" : connected ? "ON, CONNECTED" : "ON, WAITING";
        }
        return (on ? "ON, " : "OFF, ") + why;
    }

    static boolean fastAdvertise(long waitingMs) { return waitingMs < FAST_MS; }

    static long retryMs(int fails) { return RETRY[Math.max(0, Math.min(fails, RETRY.length - 1))]; }

    /** For a switch on the iPhone that is still off: asked often at first, then rarely. */
    static long askAgainMs(int tries) { return ASK[Math.max(0, Math.min(tries, ASK.length - 1))]; }

    static int failsAfter(int fails, long upMs) { return upMs >= STABLE_MS ? 0 : Math.min(fails + 1, RETRY.length); }

    /** Only the device paired through this feature. A controller or the remote on the same server is never it. */
    static boolean mayConnect(List<String> saved, String address, boolean bonded) {
        if (!bonded || address == null) return false;
        for (String s : saved) if (s.equalsIgnoreCase(address)) return true;
        return false;
    }

    static List<String> parse(String saved) {
        List<String> out = new ArrayList<>();
        if (saved != null) for (String s : saved.split(",")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    /** iOS sends its old alerts again on every connect. The background link leaves them out. */
    static boolean wanted(int flags, boolean background) { return !background || (flags & AncsWire.EXISTING) == 0; }

    static boolean silent(int flags) { return (flags & AncsWire.SILENT) != 0; }

    /** 2.67: Visor Link on the iPhone or iPad. A signer may put a team id after it. */
    static boolean ownApp(String appId) { return appId != null && appId.startsWith("com.nokoding.visorlink"); }

    /** An app's id on the iPhone as a package name for the per app rules. It can never be a real app of the TV. */
    static String pkg(String appId) {
        StringBuilder b = new StringBuilder("ios.");
        String a = appId == null || appId.isEmpty() ? "unknown" : appId;
        for (int i = 0; i < a.length() && b.length() < 190; i++) {
            char c = a.charAt(i);
            b.append((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' ? c : '_');
        }
        return b.toString();
    }

    /** The note for one alert. */
    static NoteModel.Note note(String key, String appId, String app, String title, String message, int category, int flags, long wall) {
        NoteModel.Note n = new NoteModel.Note(NoteModel.SRC_IOS, key);
        n.pkg = pkg(appId);
        String label = NoteModel.clean(app == null || app.isEmpty() ? appId : app, NoteJson.MAX_APP);
        n.app = label.isEmpty() ? "IPHONE" : label;
        String who = NoteModel.clean(title, NoteJson.MAX_TITLE);
        String words = NoteModel.clean(message, NoteModel.MAX_TEXT);
        n.sender = who.isEmpty() ? n.app : who;
        n.conv = NoteModel.clean(who, NoteJson.MAX_CONV);
        n.text = !words.isEmpty() ? words : !who.isEmpty() ? who : "NEW NOTIFICATION";
        n.whenMs = wall;
        n.call = category == CATEGORY_CALL;
        n.persistent = n.call;
        n.dm = category == CATEGORY_SOCIAL;
        n.mention = DiscordGuess.mention(who, "", words);
        n.silent = silent(flags);
        return n;
    }

    /**
     * While the TV shows itself: may a device that is already paired be the iPhone or iPad? Its name can be anything and
     * over LE it often has no class, so the question is the other way round: a remote, a controller, a keyboard or a
     * speaker is out, everything else is in.
     */
    static boolean mayBePhone(int majorClass, boolean inputService, String name, List<String> inputNames) {
        if (majorClass == 0x500 || majorClass == 0x400 || inputService) return false;
        String n = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        for (String i : inputNames) {
            String in = i == null ? "" : i.trim().toLowerCase(Locale.ROOT);
            if (!n.isEmpty() && !in.isEmpty() && (in.startsWith(n) || n.startsWith(in))) return false;
        }
        return true;
    }

    /** A pairing from before, probably the classic kind, that is not the one this feature uses. */
    static boolean oldPairing(String name, String address, List<String> saved) {
        if (name == null || mayConnect(saved, address, true)) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("iphone") || n.contains("ipad");
    }
}
