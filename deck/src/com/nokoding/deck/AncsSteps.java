package com.nokoding.deck;

/**
 * 2.64: the pairing screen as a setup of one step at a time: which step is open, its one sentence, its button and the
 * check mark for the step before. Pure. Design rules 16 to 21. Private build only.
 */
final class AncsSteps {
    private AncsSteps() {}

    static final int ALLOW_DECK = 0, BT_ON = 1, FORGET = 2, TAP_TV = 3, LIST = 4, PAIR = 5, LINK = 6, SWITCH = 7, ALLOW = 8, ALERT = 9, DONE = 10, KNOWN = 11;

    /** What the screen knows right now. */
    static final class State {
        boolean granted, btOn;
        /** A link is being made to one device. */
        boolean busy;
        /** The TV holds a pairing with an iPhone or iPad that this feature does not know, and the user has not skipped it. */
        boolean oldPairing;
        /** The user said there is no switch, so the pairing is made again. */
        boolean startOver;
        boolean list;
        /** A paired device that has shown alerts before. */
        boolean known;
        int step, trouble, alerts;
        boolean classic;
    }

    /** The first step that is still open. */
    static int screen(State s) {
        if (!s.granted) return ALLOW_DECK;
        if (!s.btOn) return BT_ON;
        if (s.startOver) return FORGET;
        if (!s.busy) {
            if (s.known) return KNOWN;
            if (s.list) return LIST;
            return s.oldPairing ? FORGET : TAP_TV;
        }
        // a classic link cannot stay on in the background, so it is made again the other way
        if (s.classic && s.step >= AncsTest.ALLOW) return FORGET;
        if (s.alerts > 0) return DONE;
        switch (s.step) {
            case AncsTest.PAIR: return PAIR;
            case AncsTest.CONNECT: return LINK;
            case AncsTest.SERVICE: return s.trouble == AncsTest.SERVICE_NO ? SWITCH : LINK;
            case AncsTest.ALLOW: return ALLOW;
            default: return ALERT;
        }
    }

    private static boolean failed(int trouble) { return trouble == AncsTest.PAIR_NO || trouble == AncsTest.CONNECT_NO; }

    /** One sentence. tv is the name the iPhone or iPad shows for this TV, a the arrow of a menu path. */
    static String sentence(int screen, int trouble, String showProblem, String tv, String a) {
        switch (screen) {
            case ALLOW_DECK: return "LET VISOR USE BLUETOOTH ON THIS TV.";
            case BT_ON: return "BLUETOOTH IS OFF ON THIS TV, SO TURN IT ON.";
            case FORGET: return "AN OLD PAIRING IS IN THE WAY: FORGET IT ON THE IPHONE OR IPAD AS DRAWN, THEN HERE IN SETTINGS " + a + " REMOTES & ACCESSORIES.";
            case TAP_TV: return !showProblem.isEmpty() ? showProblem : "ON THE IPHONE OR IPAD, OPEN SETTINGS " + a + " BLUETOOTH AND TAP " + tv + ".";
            case LIST: return "LEAVE BLUETOOTH SETTINGS OPEN ON THE IPHONE OR IPAD AND PICK IT HERE.";
            case PAIR: return trouble == AncsTest.PAIR_NO ? "NOT PAIRED: THE PAIRING DID NOT FINISH." : "CHECK THAT THE NUMBERS MATCH AND TAP PAIR ON BOTH.";
            case LINK:
                if (trouble == AncsTest.CONNECT_NO) return "NOT CONNECTED: KEEP THE IPHONE OR IPAD AWAKE AND NEAR THE TV.";
                if (trouble == AncsTest.LOST) return "THE LINK BROKE AND THE TV IS CONNECTING AGAIN.";
                return "CONNECTING, SO KEEP THE IPHONE OR IPAD AWAKE.";
            case SWITCH: return "NOT FOUND: APPLE'S ALERT SERVICE, SO TAP THE i NEXT TO " + tv + " AND SWITCH ON SHARE SYSTEM NOTIFICATIONS.";
            case ALLOW: return trouble == AncsTest.ALLOW_NO ? "NOT ALLOWED YET: TAP ALLOW, OR SWITCH ON SHARE SYSTEM NOTIFICATIONS BEHIND THE i."
                    : "IF THE IPHONE OR IPAD ASKS, TAP ALLOW.";
            case ALERT: return "NOW GET ANY NOTIFICATION ON THE IPHONE OR IPAD, SUCH AS A MESSAGE OR AN EMAIL TO YOURSELF.";
            case DONE: return "IT WORKS, THE ALERT IS ON THE TV.";
            default: return "THE IPHONE OR IPAD IS SET UP ON THIS TV.";
        }
    }

    /** The one big button, or "" when the next thing to do is on the iPhone or iPad. */
    static String button(int screen, int trouble, String showProblem, boolean alertsOn) {
        switch (screen) {
            case ALLOW_DECK: return "ALLOW";
            case BT_ON: return "TURN BLUETOOTH ON";
            case FORGET: return "OPEN TV SETTINGS";
            case TAP_TV: return showProblem.isEmpty() ? "" : "TRY AGAIN";
            case PAIR:
            case LINK: return failed(trouble) ? "TRY AGAIN" : "";
            case DONE:
            case KNOWN: return alertsOn ? "DONE" : "TURN ALERTS ON";
            default: return "";
        }
    }

    /** The small button for the other way, or "". */
    static String small(int screen, int trouble) {
        switch (screen) {
            case PAIR:
            case LINK: return failed(trouble) ? "FORGET THE OLD PAIRING" : "";
            case FORGET: return "SKIP THIS";
            case TAP_TV: return "PICK FROM A LIST INSTEAD";
            case LIST: return "BACK TO THE EASY WAY";
            case SWITCH: return "NO SWITCH THERE?";
            case KNOWN: return "PAIR AGAIN";
            default: return "";
        }
    }

    /** What the check mark says when the screen moves from one step to a later one, or null. */
    static String check(int from, int to) {
        if (from == to) return null;
        switch (to) {
            case TAP_TV: return from == FORGET ? "OLD PAIRING GONE" : from == BT_ON ? "BLUETOOTH IS ON" : from == ALLOW_DECK ? "VISOR MAY USE BLUETOOTH" : null;
            case PAIR: return "FOUND IT";
            case LINK: return from == PAIR ? "PAIRED" : null;
            case ALLOW: return "ALERT SERVICE FOUND";
            case ALERT: return "TV MAY READ ALERTS";
            case DONE: return "FIRST ALERT ARRIVED";
            default: return null;
        }
    }
}
