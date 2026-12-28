package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.65 TV STEPS: the guided setup of Deck's own adb, as the phone shows it. Pure Java: facts in, steps out. A step is
 * done only when the TV says so. docs/specs/tv-steps.md, design rules 16 to 21.
 */
final class TvStepGuide {
    private TvStepGuide() {}

    static final String DONE = "done", TODO = "todo", WORKING = "working", FAILED = "failed";
    static final String[] IDS = {"allow", "developer", "overlay", "wireless", "pair", "connect"};

    /** Where START PAIRING or a reconnect stands. */
    static final int IDLE = 0, OPENING = 1, AT_DIALOG = 2, CODE = 3, CONNECTING = 4, BROKE = 5;

    static final class Facts {
        boolean allowed, developer, overlay, writes, wifi, paired, connected;
        int pairing = IDLE;
        /** The code of the last failure of the step named by failedStep, "" for none. */
        String failedStep = "", failed = "";
    }

    static final class Step {
        final String id;
        String title, say, button, act, state = TODO, code = "", why = "", page, row;

        Step(String id, String title, String say, String button, String page, String row) {
            this.id = id;
            this.act = id;
            this.title = title;
            this.say = say;
            this.button = button;
            this.page = page;
            this.row = row;
        }
    }

    static boolean ready(Facts f) { return f.allowed && f.connected; }

    static String current(List<Step> steps) {
        for (Step s : steps) if (!DONE.equals(s.state)) return s.id;
        return "";
    }

    static List<Step> steps(Facts f) {
        ArrayList<Step> out = new ArrayList<>();
        Step allow = new Step("allow", "ALLOW THIS PHONE", "Press OK on the TV to allow this phone.", "ASK THE TV", "Visor", "OK");
        if (f.allowed) allow.state = DONE;
        out.add(allow);

        Step dev = new Step("developer", "DEVELOPER OPTIONS", "On the TV press OK seven times on the build number.", "OPEN IT ON THE TV", "About", "Android TV OS build");
        if (f.connected || f.developer || f.wifi) dev.state = DONE;
        out.add(dev);

        Step over = new Step("overlay", "VISOR OVERLAY", "Switch Visor on in the TV's Accessibility page.", "OPEN IT ON THE TV", "Accessibility", "Visor");
        if (f.connected || f.overlay || f.paired) over.state = DONE;
        else if (f.writes) { over.say = "Visor can switch its overlay on by itself."; over.button = "SWITCH IT ON"; }
        out.add(over);

        Step wifi = new Step("wireless", "WIRELESS DEBUGGING", "Turn Wireless debugging on at the TV.", "OPEN IT ON THE TV", "Developer options", "Wireless debugging");
        if (f.connected || f.wifi) wifi.state = DONE;
        else if (f.writes) { wifi.say = "Visor can turn Wireless debugging on by itself."; wifi.button = "TURN IT ON"; }
        out.add(wifi);

        Step pair = new Step("pair", "PAIR VISOR", "Visor pairs with its own TV once.", "START ON THE TV", "Wireless debugging", "Pair device with pairing code");
        if (f.connected) pair.state = DONE;
        else if (f.pairing == OPENING) work(pair, "Watch the TV, Visor is opening the page.");
        else if (f.pairing == AT_DIALOG) work(pair, "On the TV press Pair device with pairing code.");
        else if (f.pairing == CODE) work(pair, "If a keypad shows on the TV, type the code there.");
        else if (f.paired) pair.state = DONE;   // a PAIR AGAIN shows as working above
        else if (f.pairing == CONNECTING) work(pair, "Paired. Visor is connecting.");
        out.add(pair);

        Step con = new Step("connect", "CONNECT", "Visor connects to the TV's adb.", "CONNECT", "Wireless debugging", "On");
        if (f.connected) con.state = DONE;
        else if (f.pairing == CONNECTING && f.paired) work(con, "Visor is connecting.");
        out.add(con);

        for (Step s : out) {
            if (DONE.equals(s.state) || !s.id.equals(f.failedStep) || f.failed.isEmpty()) continue;
            s.state = FAILED;
            s.code = f.failed;
            s.why = words(f.failed);
            if ("noadb".equals(f.failed)) { s.act = "pair"; s.button = "PAIR AGAIN"; }
            else if (s.button.isEmpty()) s.button = "TRY AGAIN";
        }
        return out;
    }

    private static void work(Step s, String say) {
        s.state = WORKING;
        s.say = say;
        s.button = "";
    }

    static String words(String code) {
        switch (code) {
            case "nodialog": return "The TV never showed the pairing pop up.";
            case "overlay": return "Visor's overlay service is not running.";
            case "paircode": return "Pairing did not work and the code changes each time.";
            case "noport": return "Visor paired but did not see the connect port.";
            case "noadb": return "Visor could not connect to the TV's adb.";
            case "screen": return "The TV could not open that page.";
            case "wifioff": return "Android did not keep Wireless debugging on.";
            default: return "That did not work.";
        }
    }
}
