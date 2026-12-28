package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.28 stage 2: the expand key follows the PS menu key (pure key decisions). */
final class Tests228B {
    private Tests228B() {}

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

    static void run() {
        int MENU = 82, OK = 23, ASSIST = 219;
        section("2.28 expand key: default follows the remote menu key");
        ExpandKey k = new ExpandKey();
        check(ExpandKey.PS_MENU == 0 && ExpandKey.validPref(0) && ExpandKey.validPref(23) && ExpandKey.validPref(82) && !ExpandKey.validPref(4) && !ExpandKey.validPref(-3) && ExpandKey.clampPref(4) == 0, "the saved value 0 is PS MENU KEY, bad values fall back to it");
        check(k.kind(MENU, 0, RemoteCcKey.MENU) == ExpandKey.HOLD, "HOLD MENU: Menu is a HOLD key");
        check(k.kind(OK, 0, RemoteCcKey.MENU) == ExpandKey.NONE && k.kind(66, 0, RemoteCcKey.MENU) == ExpandKey.NONE && k.kind(160, 0, RemoteCcKey.MENU) == ExpandKey.NONE, "OK no longer expands a toast by default");
        check(k.kind(ASSIST, 0, RemoteCcKey.ASSIST) == ExpandKey.HOLD && k.kind(231, 0, RemoteCcKey.ASSIST) == ExpandKey.HOLD && k.kind(MENU, 0, RemoteCcKey.ASSIST) == ExpandKey.NONE, "HOLD ASSISTANT follows the chosen key only");
        check(k.kind(176, 0, RemoteCcKey.SETTINGS) == ExpandKey.HOLD && k.kind(165, 0, RemoteCcKey.INFO) == ExpandKey.HOLD, "settings and info keys too");
        check(k.kind(19, 0, RemoteCcKey.MENU) == ExpandKey.NONE && k.kind(4, 0, RemoteCcKey.MENU) == ExpandKey.NONE && k.kind(24, 0, RemoteCcKey.MENU) == ExpandKey.NONE, "no other key expands");
        check(k.primary(0, RemoteCcKey.MENU) == MENU && k.label(0, RemoteCcKey.MENU).equals("MENU") && k.label(0, RemoteCcKey.ASSIST).length() > 0, "the glyph shows the menu key");

        section("2.28 expand key: no PS menu key on this remote");
        check(k.kind(OK, 0, RemoteCcKey.OFF) == ExpandKey.PRESS && k.kind(66, 0, RemoteCcKey.OFF) == ExpandKey.PRESS && k.kind(MENU, 0, RemoteCcKey.OFF) == ExpandKey.NONE, "REMOTE MENU KEY OFF and no REMAP key: OK expands so a toast is never stuck");
        check(k.primary(0, RemoteCcKey.OFF) == OK && k.label(0, RemoteCcKey.OFF).equals("OK"), "and the glyph says OK");

        section("2.28 expand key: the EXPAND KEY override");
        check(k.kind(OK, OK, RemoteCcKey.MENU) == ExpandKey.PRESS && k.kind(66, OK, RemoteCcKey.MENU) == ExpandKey.PRESS && k.kind(160, OK, RemoteCcKey.MENU) == ExpandKey.PRESS, "OK chosen: OK expands (with its Enter aliases)");
        check(k.kind(MENU, OK, RemoteCcKey.MENU) == ExpandKey.NONE, "OK chosen: the menu key no longer expands");
        check(k.kind(MENU, MENU, RemoteCcKey.MENU) == ExpandKey.PRESS && k.kind(OK, MENU, RemoteCcKey.MENU) == ExpandKey.NONE, "another fixed key acts on its press");
        check(k.primary(OK, RemoteCcKey.MENU) == OK && k.label(MENU, RemoteCcKey.OFF).equals("MENU"), "the glyph shows the override");
        check(ExpandKey.prefText(0).equals("PS MENU KEY") && ExpandKey.prefText(23).equals("OK") && ExpandKey.prefText(82).equals("MENU") && ExpandKey.prefText(4).equals("PS MENU KEY"), "the row text");

        section("2.28 expand key: keys from REMAP rules");
        RemapTable t = table(
                RemapTable.prefKey(RemapKey.pack(176, 0, 0, 0)) + "=" + rule(RemapAction.DECK_PS, RemapAction.DEFAULT),
                RemapTable.prefKey(RemapKey.pack(165, 0, 0, 0)) + "=" + rule(RemapAction.HOME, RemapAction.DECK_PS),
                RemapTable.prefKey(RemapKey.pack(166, 0, 0, 0)) + "=" + rule(RemapAction.VOL_UP, RemapAction.DEFAULT),
                RemapTable.prefKey(RemapKey.pack(0, 77, 0x957, 5)) + "=" + rule(RemapAction.DECK_PS, RemapAction.DEFAULT));
        k.scan(t);
        check(k.nPress == 1 && k.press[0] == 176 && k.nHold == 1 && k.hold[0] == 165, "scan: a short press binding is PRESS, a long press only binding is HOLD, scan code keys and other rules are left out");
        check(k.kind(176, 0, RemoteCcKey.OFF) == ExpandKey.PRESS && k.kind(165, 0, RemoteCcKey.OFF) == ExpandKey.HOLD && k.kind(166, 0, RemoteCcKey.OFF) == ExpandKey.NONE, "the bound keys expand, other keys do not");
        check(k.kind(OK, 0, RemoteCcKey.OFF) == ExpandKey.NONE, "a REMAP key counts as a PS menu key, so OK stays out");
        check(k.kind(MENU, 0, RemoteCcKey.MENU) == ExpandKey.HOLD && k.kind(176, 0, RemoteCcKey.MENU) == ExpandKey.PRESS, "the remote menu key and the REMAP keys both work");
        check(k.primary(0, RemoteCcKey.OFF) == 176 && k.label(0, RemoteCcKey.OFF).length() > 0 && k.primary(0, RemoteCcKey.MENU) == MENU, "the glyph prefers the remote menu key, then a REMAP key");
        k.scan(RemapTable.EMPTY);
        check(k.nPress == 0 && k.nHold == 0 && k.hasPsKey(RemoteCcKey.MENU) && !k.hasPsKey(RemoteCcKey.OFF), "an empty table clears the list");
        k.scan(null);
        check(k.nPress == 0, "a null table is safe");

        section("2.28 expand key: short press expands, hold opens the control center");
        check(ExpandKey.releaseAction(false, 120, true, false, false) == NoteGate.FLY_OPEN, "a short press opens the flyout");
        check(ExpandKey.releaseAction(true, 900, true, false, false) == NoteGate.PASS, "after the hold opened the control center nothing opens");
        check(ExpandKey.releaseAction(false, RemoteCcKey.HOLD_MS, true, false, false) == NoteGate.PASS && ExpandKey.releaseAction(false, RemoteCcKey.HOLD_MS - 6, true, false, false) == NoteGate.FLY_OPEN, "a press as long as the hold time is a hold");
        check(ExpandKey.releaseAction(false, 100, false, false, false) == NoteGate.PASS && ExpandKey.releaseAction(false, 100, true, true, false) == NoteGate.PASS && ExpandKey.releaseAction(false, 100, true, false, true) == NoteGate.PASS, "no toast, an open card or an open flyout: nothing");

        section("2.28 expand key: the gate");
        NoteGate g = new NoteGate();
        g.holdKey = MENU;
        check(g.onKey(MENU, true, 0, false, true, false, true, true) == NoteGate.HOLD_TAKE, "a collapsed toast takes the first press of the hold key");
        check(g.onKey(MENU, true, 1, false, true, false, true, true) == NoteGate.SWALLOW && g.onKey(MENU, true, 2, false, true, false, true, true) == NoteGate.SWALLOW, "its repeats are swallowed");
        check(g.onKey(MENU, false, 0, false, true, false, true, true) == NoteGate.SWALLOW && !g.eaten(MENU), "its release is swallowed once");
        check(g.onKey(MENU, true, 0, false, false, false, true, true) == NoteGate.PASS || g.holdKey == MENU, "without a toast the hold key is not taken");
        g.reset();
        check(g.onKey(MENU, true, 0, false, false, false, true, true) == NoteGate.PASS, "no toast: the key goes to the app");
        check(g.onKey(MENU, true, 0, false, true, true, true, true) != NoteGate.HOLD_TAKE, "an expanded card does not take it as a hold key");
        g.holdKey = -1;
        g.expandKey = 82;
        check(g.onKey(MENU, true, 0, false, true, false, true, true) == NoteGate.FLY_OPEN, "a PRESS key still acts at once");
        g.reset();
        g.holdKey = MENU;
        check(g.onKey(MENU, true, 0, true, true, false, true, true) != NoteGate.HOLD_TAKE, "a pad event is never a hold key");
        g.reset();
        g.expandKey = -1;
        g.holdKey = -1;
        check(g.onKey(OK, true, 0, false, true, false, true, true) == NoteGate.PASS, "OK on a collapsed toast passes to the app now");
        check(NoteGate.decide(NoteGate.MODE, true, true, false, false, true, -1) == NoteGate.FLY_OPEN, "the PS button opens the flyout for a pad");
        check(NoteGate.NAMES.length == NoteGate.FLY_A + 1 && NoteGate.NAMES[NoteGate.HOLD_TAKE].equals("HOLD_TAKE"), "the new action has a name for NOTIFICATION LAB");
        g.reset();
        check(NoteGate.decide(OK, false, true, true, true, true, -1) == NoteGate.OPEN && NoteGate.decide(66, false, true, true, true, true, -1) == NoteGate.OPEN, "an expanded card: OK still opens the app");
        check(NoteGate.decide(OK, false, true, false, true, true, -1, false, true) == NoteGate.OPEN, "the flyout: OK still opens the app");
    }
}
