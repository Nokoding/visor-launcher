package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** 2.27 ADB LAB: the keypad state machine, the bridge stub, the argument checks, the log, the intents and the guide. */
final class Tests227C {
    private Tests227C() {}

    static long t = 1000;

    static int key(AdbKeypad k, int code) {
        int a = k.onKey(code, true, 0, t += 10);
        k.onKey(code, false, 0, t += 10);
        return a;
    }

    static void run() {
        section("2.27 AdbKeypad: typing");
        AdbKeypad k = new AdbKeypad();
        check(k.onKey(AdbKeypad.CENTER, true, 0, 0) == AdbKeypad.PASS && !k.visible, "a hidden pad takes nothing");
        k.show(t, null, null);
        check(k.visible && k.focus == 4 && k.field == AdbKeypad.FIELD_CODE && k.code.length() == 0, "show: focus on 5, code field");
        for (int d = 1; d <= 6; d++) key(k, 7 + d);   // number keys 1..6
        check(k.code.toString().equals("123456") && k.field == AdbKeypad.FIELD_PORT, "six digits fill the code, then the pad moves to the port: " + k.code);
        key(k, 7 + 7);
        check(k.code.length() == 6 && k.port.toString().equals("7"), "the seventh digit goes to the port");
        check(key(k, AdbKeypad.NUM0 + 4) == AdbKeypad.TAKEN && k.port.toString().equals("74"), "numpad digits work");
        key(k, AdbKeypad.DEL);
        check(k.port.toString().equals("7"), "DEL erases one digit");
        key(k, AdbKeypad.FWD_DEL); key(k, AdbKeypad.CLEAR); key(k, AdbKeypad.DEL);
        check(k.port.length() == 0 && k.code.toString().equals("123456"), "erasing an empty field does nothing and does not touch the other field");
        for (int i = 0; i < 7; i++) key(k, 7 + 1);
        check(k.port.length() == 5 && k.hint.contains("FULL"), "the port holds 5 digits at most");
        check(!k.canSubmit() == false || k.portOk(), "11111 is a valid port");
        check(k.canSubmit() && k.portValue() == 11111 && k.blockReason().isEmpty(), "code 123456 and port 11111 can be submitted");

        section("2.27 AdbKeypad: moving, pressing, GO");
        k = new AdbKeypad();
        k.show(t, "41423", null);
        check(k.port.toString().equals("41423") && k.field == AdbKeypad.FIELD_CODE && k.portOk(), "a preset port is kept");
        k.show(t, "41423", "482913");
        check(k.canSubmit() && k.field == AdbKeypad.FIELD_CODE, "preset port and code can be submitted at once");
        k.show(t, "abc", "12");
        check(k.port.length() == 0 && k.code.toString().equals("12"), "a bad preset port is ignored, a short code kept");
        k.show(t, null, "482913");
        check(k.field == AdbKeypad.FIELD_PORT, "a full preset code starts on the port field");
        k.show(t, null, null);
        key(k, AdbKeypad.UP);
        check(k.focus == 1, "up from 5 goes to 2");
        key(k, AdbKeypad.UP);
        check(k.focus == 1, "up at the top stays");
        key(k, AdbKeypad.LEFT); key(k, AdbKeypad.LEFT);
        check(k.focus == 0, "left clamps at the first column");
        key(k, AdbKeypad.RIGHT); key(k, AdbKeypad.RIGHT); key(k, AdbKeypad.RIGHT);
        check(k.focus == 2, "right clamps at the last column");
        key(k, AdbKeypad.DOWN); key(k, AdbKeypad.DOWN); key(k, AdbKeypad.DOWN);
        check(k.focus == 11, "three down from the top right is the FIELD key");
        key(k, AdbKeypad.DOWN);
        check(k.focus == AdbKeypad.K_GO && k.row() == 4 && k.col() == 2, "one more down is GO and it remembers the column");
        key(k, AdbKeypad.LEFT);
        check(k.focus == AdbKeypad.K_GO, "left and right do nothing on GO");
        key(k, AdbKeypad.UP);
        check(k.focus == 11, "up from GO goes back to the remembered column");
        key(k, AdbKeypad.CENTER);
        check(k.field == AdbKeypad.FIELD_PORT, "OK on FIELD switches the field");
        key(k, AdbKeypad.ENTER);
        check(k.field == AdbKeypad.FIELD_CODE, "Enter does the same");
        k.show(t, null, null);
        key(k, AdbKeypad.CENTER);
        check(k.code.toString().equals("5"), "OK on the 5 key types a 5");
        key(k, AdbKeypad.LEFT); key(k, AdbKeypad.DOWN); key(k, AdbKeypad.DOWN);   // 4 -> 7 -> DEL
        check(k.focus == AdbKeypad.K_DEL, "focus on DEL");
        key(k, AdbKeypad.BTN_A);
        check(k.code.length() == 0, "A on DEL erases");
        key(k, AdbKeypad.RIGHT);
        key(k, AdbKeypad.CENTER);
        check(k.code.toString().equals("0"), "OK on 0 types a zero");
        key(k, AdbKeypad.DOWN);
        check(k.focus == AdbKeypad.K_GO, "down from 0 is GO");
        check(key(k, AdbKeypad.CENTER) == AdbKeypad.TAKEN && k.hint.contains("CODE NEEDS 6"), "GO with an incomplete code does nothing and says why");
        k.show(t, "41423", "482913");
        k.focus = AdbKeypad.K_GO;
        check(key(k, AdbKeypad.CENTER) == AdbKeypad.SUBMIT, "GO with everything typed submits");
        k.show(t, null, "482913");
        k.focus = AdbKeypad.K_GO;
        key(k, AdbKeypad.CENTER);
        check(k.hint.contains("PORT NEEDS"), "GO without a port says the port is missing: " + k.hint);
        k.show(t, "80", "482913");
        check(!k.portOk(), "a port under 1024 is not accepted");

        section("2.27 AdbKeypad: back, passing keys, ups");
        k.show(t, null, null);
        check(k.onKey(AdbKeypad.BACK, true, 0, t) == AdbKeypad.CANCEL && !k.visible, "Back closes the pad");
        check(k.onKey(AdbKeypad.BACK, false, 0, t) == AdbKeypad.TAKEN, "the up of that Back is still taken");
        check(k.onKey(AdbKeypad.BACK, false, 0, t) == AdbKeypad.PASS, "and only once");
        k.show(t, null, null);
        check(key(k, AdbKeypad.BTN_B) == AdbKeypad.CANCEL, "B closes it too");
        k.show(t, null, null);
        check(key(k, AdbKeypad.ESC) == AdbKeypad.CANCEL, "Escape too");
        k.show(t, null, null);
        int[] pass = {3, 24, 25, 26, 82, 164, 85, 126, 170, 178, 188, 29, 30};   // home, volume, power, menu, mute, play, tv, input, A..
        boolean passes = true;
        for (int c : pass) passes &= !AdbKeypad.takes(c) && k.onKey(c, true, 0, t) == AdbKeypad.PASS && k.onKey(c, false, 0, t) == AdbKeypad.PASS;
        check(passes, "Home, volume, power, menu and the other keys pass, so the pad never traps the remote");
        check(AdbKeypad.takes(AdbKeypad.CENTER) && AdbKeypad.takes(AdbKeypad.UP) && AdbKeypad.takes(7) && AdbKeypad.takes(AdbKeypad.NUM9), "the keys it takes");
        k.onKey(AdbKeypad.CENTER, true, 0, t);
        int before = k.code.length();
        check(k.onKey(AdbKeypad.CENTER, true, 3, t) == AdbKeypad.TAKEN && k.code.length() == before, "a held key does not repeat");
        k.onKey(AdbKeypad.CENTER, false, 0, t);
        k.show(t, null, null);
        k.onKey(AdbKeypad.CENTER, true, 0, t);
        k.hide();
        check(k.onKey(AdbKeypad.CENTER, false, 0, t) == AdbKeypad.TAKEN, "a key taken before the pad closed has its up taken");
        check(k.onKey(AdbKeypad.CENTER, true, 0, t) == AdbKeypad.PASS, "a hidden pad takes no new key");
        k.show(1000, null, null);
        check(!k.expired(1000 + AdbKeypad.IDLE_MS - 1) && k.expired(1000 + AdbKeypad.IDLE_MS + 1), "the pad closes itself after three idle minutes");
        k.onKey(AdbKeypad.RIGHT, true, 0, 1000 + AdbKeypad.IDLE_MS);
        check(!k.expired(1000 + AdbKeypad.IDLE_MS + 5000), "a key press restarts the idle time");
        k.hide();
        check(!k.expired(Long.MAX_VALUE / 2), "a hidden pad never expires");
        k.show(t, null, "12");
        check(k.codeShown().equals("12----") && k.portShown().equals("-----"), "the shown values have dots for what is missing");

        section("2.27 AdbBridge: the stub, the argument checks and the registry");
        AdbBridges.install(null);
        check(!AdbBridges.get().available() && AdbBridges.get().name().contains("STUB"), "the default bridge is the stub");
        AdbResult r = AdbBridges.pair("192.168.1.23", 41423, "482913");
        check(r.needsClient() && !r.isOk() && r.line().equals("NEEDS ADB CLIENT"), "pair on the stub says NEEDS ADB CLIENT");
        check(AdbBridges.connect("192.168.1.23", 37123).needsClient() && AdbBridges.shell("id").needsClient(), "connect and shell too");
        r = AdbBridges.pair("192.168.1.23", 41423, "12345");
        check(!r.needsClient() && r.status == AdbResult.FAILED && r.text.contains("6 DIGITS"), "a bad code is refused before any client: " + r.line());
        check(AdbBridges.pair("nope", 41423, "123456").text.contains("A.B.C.D") && AdbBridges.pair(null, 41423, "123456").text.contains("NO ADDRESS"), "a bad host is refused");
        check(AdbBridges.pair("1.2.3.4", 80, "123456").text.contains("1024"), "a bad port is refused");
        check(AdbBridges.connect("1.2.3.4", 70000).status == AdbResult.FAILED, "connect checks the port");
        check(AdbBridges.shell("").status == AdbResult.FAILED && AdbBridges.shell("a\nb").status == AdbResult.FAILED && AdbBridges.shell(null).status == AdbResult.FAILED, "shell refuses empty and multi line commands");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < AdbArgs.MAX_SHELL + 1; i++) big.append('a');
        check(AdbBridges.shell(big.toString()).status == AdbResult.FAILED && AdbArgs.checkShell("pm list packages") == null, "shell length limit");
        final ArrayList<String> calls = new ArrayList<>();
        AdbBridges.install(new AdbBridge() {
            @Override public boolean available() { return true; }
            @Override public String name() { return "FAKE"; }
            @Override public AdbResult pair(String h, int p, String c) { calls.add("pair " + h + ":" + p + " " + c); return AdbResult.ok("PAIRED"); }
            @Override public AdbResult connect(String h, int p) { calls.add("connect"); throw new IllegalStateException("boom"); }
            @Override public AdbResult shell(String c) { calls.add("shell " + c); return null; }
        });
        r = AdbBridges.pair("192.168.1.23", 41423, "482913");
        check(r.isOk() && r.line().equals("OK: PAIRED") && calls.get(0).equals("pair 192.168.1.23:41423 482913"), "a plugged in client gets valid calls");
        r = AdbBridges.connect("192.168.1.23", 37123);
        check(r.status == AdbResult.FAILED && r.text.contains("IllegalStateException"), "a client that throws gives a FAILED result");
        check(AdbBridges.shell("id").text.contains("NO ANSWER"), "a client that returns null gives a FAILED result");
        calls.clear();
        AdbBridges.pair("bad", 1, "x");
        check(calls.isEmpty(), "an invalid call never reaches the client");
        AdbBridges.install(null);
        check(!AdbBridges.get().available(), "install(null) puts the stub back");
        check(AdbResult.ok("").line().equals("OK") && AdbResult.failed("x").line().equals("FAILED: x") && AdbResult.failed(null).line().equals("FAILED"), "AdbResult lines");

        section("2.27 AdbLabLog: bounded, counted, newest first");
        AdbLabLog log = new AdbLabLog();
        log.add(5000, "first");
        log.add(5400, "second\nline");
        log.add(7500, "second line");
        log.add(7600, "second line");
        check(log.size() == 2, "a repeated line is counted, not added again");
        List<String> nf = log.newestFirst();
        check(nf.get(0).startsWith("T+0.4") && nf.get(0).contains("second line") && nf.get(0).endsWith("(X3)") && nf.get(1).startsWith("T+0.0  first"), "format and order: " + nf);
        check(log.oldestFirst().get(0).contains("first"), "oldest first for copying");
        log.add(8000, null); log.add(8000, "   ");
        check(log.size() == 2, "null and blank lines are dropped");
        StringBuilder longLine = new StringBuilder();
        for (int i = 0; i < 400; i++) longLine.append('x');
        log.add(9000, longLine.toString());
        check(log.newestFirst().get(0).length() < 270 && log.newestFirst().get(0).endsWith("..."), "a long line is cut");
        for (int i = 0; i < 200; i++) log.add(10000 + i, "line " + i);
        check(log.size() == AdbLabLog.MAX_LINES && log.newestFirst().get(0).contains("line 199"), "the log keeps the last " + AdbLabLog.MAX_LINES);
        log.clear();
        check(log.size() == 0 && log.newestFirst().isEmpty(), "clear");
        log.add(50000, "again");
        check(log.newestFirst().get(0).startsWith("T+0.0"), "the clock restarts after a clear");

        section("2.27 AdbIntents and AdbGuide");
        List<AdbIntents.Candidate> cs = AdbIntents.wirelessDebugging();
        check(cs.size() >= 4 && cs.get(cs.size() - 1).action.equals("android.settings.SETTINGS"), "the last resort is plain Settings");
        HashSet<String> ids = new HashSet<>();
        boolean good = true;
        for (AdbIntents.Candidate c : cs) {
            good &= ids.add(c.id) && c.action != null && c.action.indexOf('.') > 0 && c.label.equals(c.label.toUpperCase(java.util.Locale.ROOT)) && c.extras.length % 2 == 0;
            good &= c.hasComponent() == (c.pkg != null && c.cls != null) && (c.pkg == null) == (c.cls == null);
            good &= !AdbIntents.describe(c).isEmpty();
        }
        check(good, "ids are unique, actions look like actions, extras come in pairs, component is both or none");
        check(cs.get(1).action.equals("android.settings.APPLICATION_DEVELOPMENT_SETTINGS") && cs.get(1).pkg.equals("com.android.tv.settings"), "the TV Developer options screen is tried early");
        check(AdbIntents.PATH.contains("WIRELESS DEBUGGING") && AdbIntents.ENABLE_DEV_STEPS.contains("SEVEN TIMES"), "the path texts");
        List<String> g = AdbGuide.steps("192.168.1.50", 41423, 37123);
        check(g.size() == 9 && g.get(3).equals("4. THEN RUN: adb pair 192.168.1.50:41423") && g.get(6).equals("7. RUN: adb connect 192.168.1.50:37123"), "guided steps use the known address and ports");
        g = AdbGuide.steps("", -1, 80);
        check(g.get(3).contains("TVIP:PAIRPORT") && g.get(6).contains("TVIP:PORT") && g.get(7).contains("setup-all.sh TVIP:PORT"), "placeholders when nothing is known");
        g = AdbGuide.steps("evil; rm -rf", 41423, 37123);
        check(g.get(3).contains("TVIP:41423"), "a bad address is not put into a command");
        boolean plain = true;
        for (String s : g) plain &= s.indexOf('\u2014') < 0 && s.indexOf('\u2013') < 0 && s.indexOf(';') < 0 && s.indexOf(" - ") < 0;
        plain &= AdbGuide.PORT_NOTE.indexOf(';') < 0;
        check(plain, "the guide has no dashes or semicolons");

        section("2.27 AdbLabState, Settings package check, idle pad");
        check(AdbLabState.classify(false, false, 0, 0, false, false) == AdbLabState.IDLE, "state: idle");
        check(AdbLabState.classify(true, false, 0, 0, false, false) == AdbLabState.WATCHING, "state: watching, nothing seen");
        check(AdbLabState.classify(true, false, 2, 0, false, false) == AdbLabState.NO_TREE, "state: app windows with no tree");
        check(AdbLabState.classify(true, true, 0, 0, false, false) == AdbLabState.NO_TEXT, "state: a settings tree with no text");
        check(AdbLabState.classify(true, true, 0, 9, false, false) == AdbLabState.NO_INFO, "state: text but no dialog");
        check(AdbLabState.classify(true, true, 0, 9, true, false) == AdbLabState.PARTIAL, "state: dialog without port or code");
        check(AdbLabState.classify(false, true, 0, 9, true, true) == AdbLabState.READ_OK, "state: read ok, even after the watcher stopped");
        check(AdbLabState.classify(false, false, 1, 0, false, false) == AdbLabState.NO_TREE, "state: a blocked tree is remembered after the watcher stopped");
        boolean words = true;
        for (int i = 0; i < AdbLabState.TEXT.length; i++) words &= AdbLabState.text(i).equals(AdbLabState.TEXT[i]) && AdbLabState.TEXT[i].indexOf(';') < 0;
        check(words && AdbLabState.text(-1).equals(AdbLabState.TEXT[0]) && AdbLabState.text(99).equals(AdbLabState.TEXT[0]), "state texts");
        check(AdbIntents.isSettingsPackage("com.android.settings") && AdbIntents.isSettingsPackage("com.android.tv.settings") && AdbIntents.isSettingsPackage("com.google.android.tvsettings")
                && AdbIntents.isSettingsPackage("com.android.tv.settings") && AdbIntents.isSettingsPackage("com.samsung.android.settings.x"), "Settings packages are read");
        check(!AdbIntents.isSettingsPackage("com.netflix.ninja") && !AdbIntents.isSettingsPackage("com.nokoding.deck") && !AdbIntents.isSettingsPackage(null) && !AdbIntents.isSettingsPackage("com.example.mysettingsapp") && !AdbIntents.isSettingsPackage("com.nokoding.settings"), "no other app is read, and never Visor");
        AdbKeypad ik = new AdbKeypad();
        check(ik.idle(), "a new pad is idle");
        ik.show(1, null, null);
        check(!ik.idle(), "a shown pad is not idle");
        ik.onKey(AdbKeypad.CENTER, true, 0, 2);
        ik.hide();
        check(!ik.idle(), "a hidden pad that owes a key up is not idle");
        ik.onKey(AdbKeypad.CENTER, false, 0, 3);
        check(ik.idle(), "after the key up it is idle again");
    }
}
