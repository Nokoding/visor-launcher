package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.27 ADB LAB, GUIDED TEXT: the last fallback. Plain numbered steps and the exact adb lines to run from any other
 * device on the same Wi-Fi (a phone with Termux, a computer). Pure Java. The TV's address is filled in when Deck knows
 * it, otherwise the placeholder TVIP is kept.
 */
final class AdbGuide {
    private AdbGuide() {}

    static final String PLACEHOLDER_IP = "TVIP";

    /** Steps, each one a single sentence of plain words. */
    static List<String> steps(String tvIp, int pairPort, int connectPort) {
        String ip = AdbDialogParse.validHost(tvIp) ? tvIp : PLACEHOLDER_IP;
        String pp = AdbDialogParse.validPort(pairPort) ? String.valueOf(pairPort) : "PAIRPORT";
        String cp = AdbDialogParse.validPort(connectPort) ? String.valueOf(connectPort) : "PORT";
        ArrayList<String> s = new ArrayList<>();
        s.add("1. ON THE TV OPEN " + AdbIntents.PATH);
        s.add("2. LEAVE THE PAIRING POP UP OPEN. THE CODE DIES WHEN IT CLOSES.");
        s.add("3. ON YOUR PHONE IN TERMUX RUN: pkg install -y android-tools");
        s.add("4. THEN RUN: adb pair " + ip + ":" + pp);
        s.add("5. TYPE THE SIX DIGIT CODE FROM THE TV WHEN IT ASKS FOR IT.");
        s.add("6. CLOSE THE POP UP. READ THE PORT AT THE TOP OF THE WIRELESS DEBUGGING SCREEN.");
        s.add("7. RUN: adb connect " + ip + ":" + cp);
        s.add("8. THEN RUN THE SETUP IN ONE GO: bash deck/tools/setup-all.sh " + ip + ":" + cp);
        s.add(AdbIntents.ENABLE_DEV_STEPS);
        return s;
    }

    /** The ports change after a reboot, so the steps say so once. */
    static final String PORT_NOTE = "THE PORTS CHANGE AFTER EVERY REBOOT OF THE TV. THE PAIRING PORT CHANGES EVERY TIME THE POP UP OPENS.";
}
