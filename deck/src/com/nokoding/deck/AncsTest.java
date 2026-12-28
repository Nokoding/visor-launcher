package com.nokoding.deck;

/**
 * 2.61: how far pairing and the IPHONE ALERTS TEST came, and the words for it. Pure. The steps are in the order they happen, so the
 * first one that is not done says what is wrong with this TV box, or what the user still has to tap.
 */
final class AncsTest {
    static final int PAIR = 0, CONNECT = 1, SERVICE = 2, ALLOW = 3, ALERT = 4, DONE = 5;
    /** 2.64: the step it stopped at, worded as a failure so that none reads as good news. */
    static final String[] FAILED = {"NOT PAIRED WITH THE TV", "NOT CONNECTED OVER BLUETOOTH", "NOT FOUND: APPLE'S ALERT SERVICE",
            "NOT ALLOWED YET: TV MAY NOT READ ALERTS", "NO ALERT ARRIVED YET"};
    /** What can be wrong. NONE means it is waiting or working. */
    static final int NONE = 0, PAIR_NO = 1, CONNECT_NO = 2, SERVICE_NO = 3, ALLOW_NO = 4, LOST = 5, BT_OFF = 6;

    /** How the link is made: Bluetooth LE like a watch, then again, then the classic kind. */
    static final int TRIES = 3;
    static boolean classic(int attempt) { return attempt >= TRIES - 1; }

    private int step, trouble, alerts, drops;
    private boolean media, viaClassic, linked;

    int step() { return step; }
    int trouble() { return trouble; }
    int alerts() { return alerts; }
    boolean done(int s) { return s < step; }
    boolean classicLink() { return linked && viaClassic; }
    /** LE or classic, once a link was open. */
    String linkKind() { return !linked ? "" : viaClassic ? "CLASSIC BLUETOOTH" : "BLUETOOTH LE"; }

    void restart() {
        step = PAIR;
        trouble = NONE;
        alerts = drops = 0;
        media = viaClassic = linked = false;
    }

    /** The step before this one is done. Going back happens only through lost(). */
    void reached(int s) {
        if (s > step) step = s;
        trouble = NONE;
    }

    void connected(boolean classicLink) {
        viaClassic = classicLink;
        linked = true;
        reached(SERVICE);
    }

    void services(boolean hasMedia) {
        media = hasMedia;
        reached(ALLOW);
    }

    void alert() {
        alerts++;
        reached(DONE);
    }

    void fail(int what) { trouble = what; }

    /** The link broke after it had worked. */
    void lost() {
        if (step > CONNECT) drops++;
        if (step > CONNECT) step = CONNECT;
        trouble = LOST;
    }

    /** Whether OK starts it again. LOST tries by itself. */
    boolean stuck() { return trouble == PAIR_NO || trouble == CONNECT_NO || trouble == BT_OFF; }

    /** One line for Setup and the link log. No name, no words from the phone. */
    String summary() {
        if (step == DONE || alerts > 0) {
            return "WORKS OVER " + (viaClassic ? "CLASSIC BLUETOOTH" : "BLUETOOTH LE") + ", " + alerts + (alerts == 1 ? " ALERT" : " ALERTS")
                    + (drops > 0 ? ", LINK BROKE " + drops + (drops == 1 ? " TIME" : " TIMES") : "") + (media ? ", MUSIC INFO TOO" : ", NO MUSIC INFO");
        }
        return FAILED[Math.min(step, ALERT)] + (linked ? ", OVER " + linkKind() : "") + (trouble != NONE ? ", CODE " + trouble : "");
    }

    /** Only things that can be an iPhone or iPad: phones, computers and tablets, or one that says so in its name. */
    static boolean maybePhone(int majorClass, String name) {
        if (name == null || name.trim().isEmpty()) return false;
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return majorClass == 0x100 || majorClass == 0x200 || n.contains("iphone") || n.contains("ipad");
    }
}
