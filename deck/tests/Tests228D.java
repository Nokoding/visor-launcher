package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.28 stage 4, item A: the REMOTE MENU KEY bug. Key trace, PRESS A KEY, conflict with REMAP rules, short press and hold. */
final class Tests228D {
    private Tests228D() {}

    private static RemapTable table(String... lines) {
        java.util.HashMap<String, Object> m = new java.util.HashMap<>();
        for (String l : lines) {
            String[] p = l.split("=", 2);
            m.put(p[0], p[1]);
        }
        return RemapTable.load(m);
    }

    private static String rule(int shortA, int longA) {
        return RemapTable.write(new RemapTable.Rule(shortA, "", longA, "", ""));
    }

    private static long key(int code) { return RemapKey.pack(code, 0, 0, 0); }

    /**
     * One press of a key, as the window or the service sees it, with the REMAP table in front of REMOTE MENU KEY.
     * @return what Deck did: "SETUP" (short press), "CC" (the hold opened the control center), "REMAP:n" (a rule took the key)
     */
    private static String press(int choice, long learned, long k, RemapTable t, long heldMs) {
        RemoteCcKey cc = new RemoteCcKey();
        RemapTable.Rule r = t == null ? null : t.get(k);
        boolean ruleTakes = r != null && r.active() && !RemoteCcKey.ruleYields(choice, learned, k, r);
        if (ruleTakes) {
            RemapGate.Decision d = new RemapGate.Decision();
            RemapGate.decide(d, k, RemapGate.P_DOWN, "com.nokoding.deck", "com.nokoding.deck", t, RemapGate.F_ADVANCED, null, RemapGate.ESC_IDLE);
            if (!d.consume) return "NOT TAKEN";
            RemapGate.decide(d, k, heldMs >= 700 ? RemapGate.P_LONG : RemapGate.P_SHORT, "com.nokoding.deck", "com.nokoding.deck", t, RemapGate.F_ADVANCED, null, RemapGate.ESC_IDLE);
            return "REMAP:" + d.action;
        }
        int a = cc.onKeyEv(choice, learned, k, true, true, true, 0L);
        boolean opened = false;
        if (a == RemoteCcKey.ARM && heldMs >= RemoteCcKey.HOLD_MS) opened = cc.due(RemoteCcKey.HOLD_MS + 10);
        cc.onKeyEv(choice, learned, k, false, true, true, heldMs);
        int act = RemoteMenuFlow.upAction(cc.takeUpFired(), false, false);
        if (opened) return act == RemoteMenuFlow.NOTHING ? "CC" : "CC+" + act;
        return act == RemoteMenuFlow.OPEN_SETUP && a == RemoteCcKey.ARM ? "SETUP" : "NONE";
    }

    static void run() {
        section("2.28 key trace");
        KeyTrace.clear();
        check(KeyTrace.count() == 0 && KeyTrace.report(10).contains("NO KEYS YET"), "an empty trace says so");
        KeyTrace.note(1000L, 82, 139, "Remote", 7, true, "SERVICE", "SAW IT");
        KeyTrace.note(1000L, 82, 139, "Remote", 7, true, "WINDOW", "OPENED SETUP");
        KeyTrace.note(1100L, 82, 139, "Remote", 7, false, "WINDOW", "RELEASED");
        String rep = KeyTrace.report(10);
        check(KeyTrace.count() == 2, "notes of one event share one entry (down and up are two entries)");
        check(rep.contains("KEY 82") && rep.contains("SCAN 139") && rep.contains("REMOTE") && rep.contains("SERVICE: SAW IT | WINDOW: OPENED SETUP"), "an entry shows the key code, scan code, device and who took it");
        check(rep.indexOf("UP   KEY 82") < rep.indexOf("DOWN KEY 82"), "newest first");
        for (int i = 0; i < 100; i++) KeyTrace.note(2000L + i, 20, 0, "", 0, true, "WINDOW", "X");
        check(KeyTrace.count() == KeyTrace.MAX && KeyTrace.report(5).split("\n").length == 6, "the trace keeps the last " + KeyTrace.MAX + " keys and report(n) limits the lines");
        for (int i = 0; i < 20; i++) KeyTrace.note(5000L, 21, 0, "", 0, true, "W", "n" + i);
        check(KeyTrace.report(3).length() < 1000, "one entry holds at most " + KeyTrace.MAX_NOTES + " notes");
        KeyTrace.clear();

        section("2.28 REMOTE MENU KEY: PRESS A KEY");
        long learned = key(345), scan = RemapKey.pack(0, 233, 0x957, 5);
        check(RemoteCcKey.clamp(RemoteCcKey.LEARNED) == RemoteCcKey.LEARNED && RemoteCcKey.NAMES.length == RemoteCcKey.COUNT && RemoteCcKey.NAMES[RemoteCcKey.LEARNED].equals("PRESS A KEY"), "the choice exists and is named PRESS A KEY");
        check(RemoteCcKey.matchesKey(RemoteCcKey.LEARNED, learned, learned) && !RemoteCcKey.matchesKey(RemoteCcKey.LEARNED, learned, key(82)) && !RemoteCcKey.matchesKey(RemoteCcKey.LEARNED, 0L, learned), "the learned key matches itself only, and nothing when none is learned");
        check(RemoteCcKey.matchesKey(RemoteCcKey.LEARNED, scan, scan) && !RemoteCcKey.matchesKey(RemoteCcKey.LEARNED, scan, RemapKey.pack(0, 233, 0x957, 6)), "a scan code key needs the same device ids");
        check(RemoteCcKey.matchesKey(RemoteCcKey.MENU, 0L, key(82)) && !RemoteCcKey.matchesKey(RemoteCcKey.MENU, 0L, learned) && !RemoteCcKey.matchesKey(RemoteCcKey.OFF, 0L, key(82)), "the fixed choices match their key codes");
        check(RemoteCcKey.keysOf(RemoteCcKey.LEARNED, learned)[0] == learned && RemoteCcKey.keysOf(RemoteCcKey.LEARNED, 0L).length == 0 && RemoteCcKey.keysOf(RemoteCcKey.ASSIST, 0L).length == 2, "keysOf lists the keys of a choice");
        check(RemoteMenuFlow.learnVerdict(learned).isEmpty() && RemoteMenuFlow.learnVerdict(scan).isEmpty() && RemoteMenuFlow.learnVerdict(key(82)).isEmpty(), "unusual keys, scan codes and Menu can be learned");
        check(!RemoteMenuFlow.learnVerdict(key(19)).isEmpty() && !RemoteMenuFlow.learnVerdict(key(23)).isEmpty() && !RemoteMenuFlow.learnVerdict(key(96)).isEmpty() && !RemoteMenuFlow.learnVerdict(key(3)).isEmpty() && !RemoteMenuFlow.learnVerdict(key(24)).isEmpty() && !RemoteMenuFlow.learnVerdict(0L).isEmpty(), "arrows, OK, pad buttons, Home, volume and nothing cannot be learned");
        check(new ExpandKey().hasPsKey(RemoteCcKey.LEARNED, learned) && !new ExpandKey().hasPsKey(RemoteCcKey.LEARNED, 0L) && new ExpandKey().label(0, RemoteCcKey.LEARNED, learned).length() > 0, "a learned key is the PS menu key of the toast, with a label");

        section("2.28 REMOTE MENU KEY: a REMAP rule on the same key");
        RemapTable none = table();
        RemapTable takes = table(RemapTable.prefKey(key(82)) + "=" + rule(RemapAction.HOME, RemapAction.DEFAULT));
        RemapTable shortPs = table(RemapTable.prefKey(key(82)) + "=" + rule(RemapAction.DECK_PS, RemapAction.DEFAULT));
        RemapTable longPs = table(RemapTable.prefKey(key(82)) + "=" + rule(RemapAction.DEFAULT, RemapAction.DECK_PS));
        RemapTable other = table(RemapTable.prefKey(key(176)) + "=" + rule(RemapAction.HOME, RemapAction.DEFAULT));
        check(RemoteCcKey.conflict(RemoteCcKey.MENU, 0L, none) == null && RemoteCcKey.conflict(RemoteCcKey.MENU, 0L, null) == null && RemoteCcKey.conflict(RemoteCcKey.MENU, 0L, other) == null, "no rule on the key: no conflict");
        check(RemoteCcKey.conflict(RemoteCcKey.MENU, 0L, takes) != null && RemoteCcKey.conflict(RemoteCcKey.OFF, 0L, takes) == null, "a rule that takes Menu is a conflict while Menu is the chosen key");
        check(RemoteCcKey.conflict(RemoteCcKey.MENU, 0L, shortPs) == null && RemoteCcKey.yields(shortPs.get(key(82))), "a short press only DECK_PS rule gives way, so it is no conflict");
        check(RemoteCcKey.conflict(RemoteCcKey.MENU, 0L, longPs) != null && !RemoteCcKey.yields(longPs.get(key(82))), "a long press rule does not give way");
        RemapTable learnedTakes = table(RemapTable.prefKey(learned) + "=" + rule(RemapAction.BACK, RemapAction.DEFAULT));
        check(RemoteCcKey.conflict(RemoteCcKey.LEARNED, learned, learnedTakes) != null && RemoteCcKey.conflict(RemoteCcKey.LEARNED, key(345 + 1), learnedTakes) == null, "the learned key is checked, not Menu");
        check(RemoteCcKey.check(RemoteCcKey.MENU, 0L, takes).contains("A REMAP RULE TAKES THIS KEY") && RemoteCcKey.check(RemoteCcKey.MENU, 0L, none).contains("NO REMAP RULE") && RemoteCcKey.check(RemoteCcKey.OFF, 0L, takes).contains("OFF")
                && RemoteCcKey.check(RemoteCcKey.LEARNED, 0L, none).contains("NO KEY LEARNED") && RemoteCcKey.check(RemoteCcKey.LEARNED, learned, none).contains("NO REMAP RULE"), "REMOTE KEY CHECK says what is going on");
        check(RemoteCcKey.conflictText(takes.get(key(82))).length() < 100 && RemoteCcKey.conflictText(null).isEmpty(), "the warning text is short");

        section("2.28 REMOTE MENU KEY: short press opens Setup, hold opens the control center");
        check(press(RemoteCcKey.MENU, 0L, key(82), none, 80).equals("SETUP"), "Menu, no rule, short press: Setup opens");
        check(press(RemoteCcKey.MENU, 0L, key(82), none, 900).equals("CC"), "Menu, no rule, held 900 ms: the control center opens and the release does not also open Setup");
        check(press(RemoteCcKey.MENU, 0L, key(82), none, 699).equals("SETUP") && press(RemoteCcKey.MENU, 0L, key(82), none, 700).equals("CC"), "the hold line is HOLD_MS");
        check(press(RemoteCcKey.MENU, 0L, key(82), shortPs, 80).equals("SETUP") && press(RemoteCcKey.MENU, 0L, key(82), shortPs, 900).equals("CC"), "a short press only DECK_PS rule on Menu does not steal the key from REMOTE MENU KEY");
        check(press(RemoteCcKey.MENU, 0L, key(82), takes, 80).startsWith("REMAP") && press(RemoteCcKey.MENU, 0L, key(82), takes, 900).startsWith("REMAP"), "a rule with its own action still wins (and the check row warns)");
        check(press(RemoteCcKey.OFF, 0L, key(82), none, 900).equals("NONE") && press(RemoteCcKey.MENU, 0L, key(4), none, 900).equals("NONE"), "OFF and other keys do nothing here");
        check(press(RemoteCcKey.LEARNED, learned, learned, none, 80).equals("SETUP") && press(RemoteCcKey.LEARNED, learned, learned, none, 900).equals("CC") && press(RemoteCcKey.LEARNED, learned, key(82), none, 900).equals("NONE"), "a learned key works the same, and Menu then does not");
        check(press(RemoteCcKey.LEARNED, scan, scan, none, 80).equals("SETUP") && press(RemoteCcKey.LEARNED, scan, scan, none, 900).equals("CC"), "a learned scan code key works the same");

        section("2.28 remote menu key release flow");
        check(RemoteMenuFlow.upAction(true, false, false) == RemoteMenuFlow.NOTHING && RemoteMenuFlow.upAction(true, true, true) == RemoteMenuFlow.NOTHING, "the release of a hold does nothing more");
        check(RemoteMenuFlow.upAction(false, false, false) == RemoteMenuFlow.OPEN_SETUP && RemoteMenuFlow.upAction(false, false, true) == RemoteMenuFlow.CLOSE_SETUP && RemoteMenuFlow.upAction(false, true, false) == RemoteMenuFlow.QUICK_TO_SETUP, "short press: open Setup, close Setup, or move from the control center to Setup");
    }
}
