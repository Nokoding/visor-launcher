package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.28 ADB LAB: START PAIRING (the step chain with a fake clock), the keypad look and corners, the Menu key rules,
 * the channel keys, and guards that keep the Android half in step with the logic.
 */
final class Tests228Adb {
    private Tests228Adb() {}

    /** A fake world for the chain. */
    static final class Fake implements AdbPairFlow.Env {
        boolean running, holds = true, armOk = true, dialog, pad;
        String grantReason;          // null: the write works
        String opened = "DEVELOPER OPTIONS (TV SETTINGS)";
        long startsAfter = -1;       // the service comes up this long after the write (fake ms), -1 never
        long clock;
        long wroteAt = -1;
        int grants, arms, opens;

        @Override public boolean serviceRunning() { return running || (wroteAt >= 0 && startsAfter >= 0 && clock >= wroteAt + startsAfter); }

        @Override public boolean holdsPermission() { return holds; }

        @Override public String grantService() { grants++; if (grantReason == null) wroteAt = clock; return grantReason; }

        @Override public boolean armAutoRead() { arms++; return armOk && serviceRunning(); }

        @Override public String openWireless() { opens++; return opened; }

        @Override public boolean dialogSeen() { return dialog; }

        @Override public boolean keypadShowing() { return pad; }
    }

    /** Runs the flow's tick every POLL_MS up to a time. */
    static void runTo(AdbPairFlow f, Fake e, long to) {
        while (e.clock < to) {
            e.clock += AdbPairFlow.POLL_MS;
            f.tick(e.clock);
        }
    }

    static boolean has(List<String> l, String part) {
        for (String s : l) if (s.contains(part)) return true;
        return false;
    }

    static void run() {
        flow();
        look();
        corners();
        menuKey();
        channelKeys();
        guards();
    }

    // ------------------------------------------------------------------ START PAIRING

    static void flow() {
        section("2.28 START PAIRING: the service is already on");
        Fake e = new Fake();
        e.running = true;
        AdbPairFlow f = new AdbPairFlow(e);
        check(f.phase() == AdbPairFlow.IDLE && !f.active() && f.lines().size() == 4, "before the start: idle, four step lines");
        e.clock = 1000;
        f.start(e.clock);
        check(e.grants == 0 && e.arms == 1 && e.opens == 1, "no grant needed, AUTO READ armed once, Wireless debugging opened once");
        check(f.stepState(AdbPairFlow.SERVICE) == AdbPairFlow.DONE && f.stepState(AdbPairFlow.AUTO) == AdbPairFlow.DONE && f.stepState(AdbPairFlow.OPEN) == AdbPairFlow.DONE, "steps 1 to 3 are done at once");
        check(f.stepState(AdbPairFlow.PAIR) == AdbPairFlow.WORKING && f.phase() == AdbPairFlow.WAIT_DIALOG && f.active(), "step 4 waits for the user");
        List<String> said = f.drain();
        check(said.size() == 1 && said.get(0).contains("PRESS PAIR DEVICE WITH PAIRING CODE") && said.get(0).startsWith("VISOR IS READY"), "one message: ready, press Pair device with pairing code: " + said);
        check(f.drain().isEmpty(), "a message is said once");
        check(f.lines().get(0).startsWith("1 OVERLAY SERVICE: DONE") && f.lines().get(3).startsWith("4 PRESS PAIR DEVICE WITH PAIRING CODE: WORKING"), "the lines are numbered and say the state: " + f.lines());
        runTo(f, e, 1000 + 15000);
        check(f.drain().isEmpty() && f.phase() == AdbPairFlow.WAIT_DIALOG, "15 seconds in: still waiting, no reminder yet");
        runTo(f, e, 1000 + 21000);
        said = f.drain();
        check(said.size() == 1 && said.get(0).startsWith("STILL WAITING"), "a reminder after 20 seconds");
        e.dialog = true;
        e.pad = true;
        runTo(f, e, e.clock + 500);
        check(f.phase() == AdbPairFlow.FINISHED && !f.active() && f.stepState(AdbPairFlow.PAIR) == AdbPairFlow.DONE, "the dialog was seen: finished");
        check(f.stepText(AdbPairFlow.PAIR).contains("KEYPAD IS UP") && has(f.drain(), "TYPE THE CODE"), "the keypad is up and the user is told to type the code");

        section("2.28 START PAIRING: dialog seen but the keypad is not up");
        e = new Fake();
        e.running = true;
        f = new AdbPairFlow(e);
        f.start(0);
        f.drain();
        e.dialog = true;
        runTo(f, e, 500);
        check(f.phase() == AdbPairFlow.FINISHED && f.stepText(AdbPairFlow.PAIR).contains("PRESS MENU") && has(f.drain(), "PRESS MENU"), "no keypad yet: the user is told to press Menu");

        section("2.28 START PAIRING: the service is off and Visor writes it");
        e = new Fake();
        e.startsAfter = 2000;
        f = new AdbPairFlow(e);
        e.clock = 5000;
        f.start(e.clock);
        check(e.grants == 1 && f.phase() == AdbPairFlow.WAIT_SERVICE && f.stepState(AdbPairFlow.SERVICE) == AdbPairFlow.WORKING && e.arms == 0, "the write ran once and the chain waits for the service");
        check(f.stepState(AdbPairFlow.AUTO) == AdbPairFlow.PENDING, "AUTO READ waits its turn");
        runTo(f, e, 5000 + 1500);
        check(f.phase() == AdbPairFlow.WAIT_SERVICE && e.arms == 0, "1.5 seconds in: not up yet");
        runTo(f, e, 5000 + 2500);
        check(e.arms == 1 && e.opens == 1 && f.phase() == AdbPairFlow.WAIT_DIALOG && f.stepText(AdbPairFlow.SERVICE).contains("RUNNING"), "the service came up: the chain went on");
        check(e.grants == 1, "the write ran only once");

        section("2.28 START PAIRING: the service is listed but never starts");
        e = new Fake();
        e.startsAfter = -1;
        f = new AdbPairFlow(e);
        e.clock = 0;
        f.start(0);
        runTo(f, e, AdbPairFlow.SERVICE_WAIT_MS - 500);
        check(f.phase() == AdbPairFlow.WAIT_SERVICE, "still waiting just before the limit");
        runTo(f, e, AdbPairFlow.SERVICE_WAIT_MS + 500);
        check(f.phase() == AdbPairFlow.STOPPED && !f.active() && f.stepState(AdbPairFlow.SERVICE) == AdbPairFlow.FAILED, "after 6 seconds the chain stops at step 1");
        check(f.stepText(AdbPairFlow.SERVICE).contains(SelfGrant.RESTRICTED_LINE), "it shows the restricted settings adb line");
        check(e.arms == 0 && e.opens == 0, "nothing else was started");
        check(f.stepState(AdbPairFlow.AUTO) == AdbPairFlow.SKIPPED && f.stepState(AdbPairFlow.PAIR) == AdbPairFlow.SKIPPED, "later steps say skipped");
        check(has(f.drain(), "STOPPED AT STEP 1"), "the user is told where it stopped");

        section("2.28 START PAIRING: Visor lacks the secure settings permission");
        e = new Fake();
        e.holds = false;
        f = new AdbPairFlow(e);
        f.start(0);
        check(f.phase() == AdbPairFlow.STOPPED && e.grants == 0 && e.arms == 0 && e.opens == 0, "no write, nothing started");
        check(f.stepText(AdbPairFlow.SERVICE).contains("adb shell pm grant com.nokoding.deck android.permission.WRITE_SECURE_SETTINGS"), "it shows the single pm grant line");
        check(has(f.drain(), "STOPPED AT STEP 1") && !f.active(), "a clear message, and the chain is over");
        runTo(f, e, 10000);
        check(e.arms == 0 && f.drain().isEmpty(), "ticking a stopped chain does nothing");

        section("2.28 START PAIRING: Android refuses the write");
        e = new Fake();
        e.grantReason = "OVERLAY SERVICE: ANDROID REFUSED THE WRITE (SECURITY EXCEPTION).";
        f = new AdbPairFlow(e);
        f.start(0);
        check(f.phase() == AdbPairFlow.STOPPED && f.stepText(AdbPairFlow.SERVICE).contains("REFUSED") && e.arms == 0, "the reason is shown and the chain stops");

        section("2.28 START PAIRING: AUTO READ cannot start, nothing opens");
        e = new Fake();
        e.running = true;
        e.armOk = false;
        f = new AdbPairFlow(e);
        f.start(0);
        check(f.phase() == AdbPairFlow.STOPPED && f.stepState(AdbPairFlow.AUTO) == AdbPairFlow.FAILED && e.opens == 0, "AUTO READ failed: Settings is not opened");
        e = new Fake();
        e.running = true;
        e.opened = null;
        f = new AdbPairFlow(e);
        f.start(0);
        check(f.stepState(AdbPairFlow.OPEN) == AdbPairFlow.MANUAL && f.stepText(AdbPairFlow.OPEN).contains("SETTINGS → SYSTEM → DEVELOPER OPTIONS → WIRELESS DEBUGGING"), "nothing opened: the path is shown, the step is by hand");
        check(f.phase() == AdbPairFlow.WAIT_DIALOG && f.active(), "the chain still waits for the dialog, the user can go there by hand");
        check(has(f.drain(), "NOTHING OPENED"), "the user is told nothing opened");
        e.dialog = true;
        runTo(f, e, 500);
        check(f.phase() == AdbPairFlow.FINISHED, "and the dialog is still picked up");

        section("2.28 START PAIRING: no dialog in three minutes, restart, cancel");
        e = new Fake();
        e.running = true;
        f = new AdbPairFlow(e);
        f.start(0);
        f.drain();
        runTo(f, e, AdbPairFlow.DIALOG_WAIT_MS - 1000);
        check(f.phase() == AdbPairFlow.WAIT_DIALOG, "just before 3 minutes: still waiting");
        int reminders = 0;
        runTo(f, e, AdbPairFlow.DIALOG_WAIT_MS + 1000);
        List<String> all = f.drain();
        for (String s : all) if (s.startsWith("STILL WAITING")) reminders++;
        check(f.phase() == AdbPairFlow.TIMED_OUT && !f.active() && reminders == 8, "after 3 minutes it gives up with 8 reminders before (" + reminders + ")");
        check(has(all, "PRESS MENU FOR THE KEYPAD") && f.stepState(AdbPairFlow.PAIR) == AdbPairFlow.FAILED, "it points at the Menu key");
        int ch = f.changes();
        f.start(e.clock);
        check(f.phase() == AdbPairFlow.WAIT_DIALOG && f.changes() > ch && e.arms == 2, "start again begins over");
        f.cancel();
        check(f.phase() == AdbPairFlow.STOPPED && !f.active() && f.stepState(AdbPairFlow.PAIR) == AdbPairFlow.FAILED, "cancel stops it");
        f.cancel();
        check(f.phase() == AdbPairFlow.STOPPED, "cancel twice is harmless");

        section("2.28 START PAIRING: the grant line is the one the docs use");
        check(SelfGrant.GRANT_LINE.equals("adb shell pm grant com.nokoding.deck android.permission.WRITE_SECURE_SETTINGS"), "pm grant line");
        check(AdbPairFlow.STEP_NAMES.length == AdbPairFlow.STEPS && AdbPairFlow.STATE_NAMES.length == 6 && AdbPairFlow.PHASE_NAMES.length == 6, "name tables match the counts");
    }

    // ------------------------------------------------------------------ the look

    static void look() {
        section("2.28 AdbKeypadLook: see through");
        check(AdbKeypadLook.PANEL_ALPHA >= 0.55f && AdbKeypadLook.PANEL_ALPHA <= 0.65f, "panel alpha 55 to 65 percent");
        check(AdbKeypadLook.KEY_ALPHA >= 0.55f && AdbKeypadLook.KEY_ALPHA <= 0.65f, "key alpha 55 to 65 percent");
        check(AdbKeypadLook.FIELD_ALPHA >= 0.55f && AdbKeypadLook.FIELD_ALPHA <= 0.65f, "field alpha 55 to 65 percent");
        check(AdbKeypadLook.FOCUS_KEY_ALPHA >= AdbKeypadLook.KEY_ALPHA + 0.2f && AdbKeypadLook.FOCUS_KEY_ALPHA <= 1f, "the focused key is clearly brighter");
        check(AdbKeypadLook.TEXT_ALPHA == 1f, "the text is never faded");
        check(AdbKeypadLook.WIDTH < 520 && AdbKeypadLook.HEIGHT < 800, "smaller than 2.27 (520 by 800)");
        check(AdbKeypadLook.WIDTH * AdbKeypadLook.HEIGHT <= 520 * 800 * 6 / 10, "at most 60 percent of the old area");
        check(AdbKeypadLook.WIDTH >= 340 && AdbKeypadLook.HEIGHT >= 520, "still big enough to read the keys and the code");
        check(AdbKeypadLook.EDGE_ALPHA > AdbKeypadLook.PANEL_ALPHA && AdbKeypadLook.EDGE_DIM_ALPHA < 1f, "the edge is a little stronger than the fill");
    }

    // ------------------------------------------------------------------ the corners

    static void corners() {
        section("2.28 AdbKeypadLook: corners");
        int w = 400, h = 590, m = 28;
        int[] sizes = {1920, 1080, 1280, 720, 3840, 2160};
        boolean inside = true;
        for (int i = 0; i < sizes.length; i += 2) {
            for (int c = 0; c < 4; c++) {
                int sw = sizes[i], sh = sizes[i + 1];
                int pw = w * sw / 1920, ph = h * sw / 1920, pm = m * sw / 1920;
                int[] r = AdbKeypadLook.rect(c, sw, sh, pw, ph, pm);
                inside &= r[0] >= 0 && r[1] >= 0 && r[2] <= sw && r[3] <= sh && r[2] - r[0] == pw && r[3] - r[1] == ph;
            }
        }
        check(inside, "every corner is on screen at 720p, 1080p and 4K, with the pad's own size");
        int[] bl = AdbKeypadLook.place(AdbKeypadLook.BOTTOM_LEFT, 1920, 1080, w, h, m);
        int[] br = AdbKeypadLook.place(AdbKeypadLook.BOTTOM_RIGHT, 1920, 1080, w, h, m);
        int[] tl = AdbKeypadLook.place(AdbKeypadLook.TOP_LEFT, 1920, 1080, w, h, m);
        int[] tr = AdbKeypadLook.place(AdbKeypadLook.TOP_RIGHT, 1920, 1080, w, h, m);
        check(bl[0] == 28 && bl[1] == 1080 - 590 - 28, "bottom left");
        check(br[0] == 1920 - 400 - 28 && br[1] == bl[1], "bottom right");
        check(tl[0] == 28 && tl[1] == 28, "top left");
        check(tr[0] == br[0] && tr[1] == 28, "top right");
        check(AdbKeypadLook.DEFAULT_CORNER == AdbKeypadLook.BOTTOM_LEFT, "the default is a bottom corner");
        int[] tiny = AdbKeypadLook.place(AdbKeypadLook.BOTTOM_RIGHT, 300, 300, 400, 590, 28);
        check(tiny[0] == 0 && tiny[1] == 0, "a pad bigger than the screen is pinned to 0, never negative");

        section("2.28 AdbKeypadLook: moving between corners");
        int c = AdbKeypadLook.DEFAULT_CORNER;
        boolean[] seen = new boolean[4];
        for (int i = 0; i < 4; i++) { seen[c] = true; c = AdbKeypadLook.next(c); }
        check(seen[0] && seen[1] && seen[2] && seen[3] && c == AdbKeypadLook.DEFAULT_CORNER, "next visits all four corners and comes back");
        check(AdbKeypadLook.previous(AdbKeypadLook.next(2)) == 2 && AdbKeypadLook.previous(0) == 3, "previous undoes next and wraps");
        check(AdbKeypadLook.norm(-1) == 3 && AdbKeypadLook.norm(9) == 1, "norm wraps any number");
        check(AdbKeypadLook.name(0).equals("BOTTOM LEFT") && AdbKeypadLook.name(1).equals("BOTTOM RIGHT") && AdbKeypadLook.name(2).equals("TOP RIGHT") && AdbKeypadLook.name(3).equals("TOP LEFT") && AdbKeypadLook.name(7).equals("TOP LEFT"), "names");
        // neighbours: each press moves to a corner that shares an edge with the last one
        boolean adjacent = true;
        c = 0;
        for (int i = 0; i < 4; i++) {
            int n = AdbKeypadLook.next(c);
            int[] a = AdbKeypadLook.place(c, 1920, 1080, w, h, m), b = AdbKeypadLook.place(n, 1920, 1080, w, h, m);
            adjacent &= (a[0] == b[0]) != (a[1] == b[1]);
            c = n;
        }
        check(adjacent, "each press moves along one edge, never across the diagonal");

        section("2.28 AdbKeypadLook: the corner that covers the port and code least");
        // the user's 2.27 problem: the dialog text sits on the right half, near the middle
        int[] code = {1100, 400, 1500, 480}, port = {1100, 520, 1700, 600};
        ArrayList<int[]> avoid = new ArrayList<>();
        avoid.add(code);
        avoid.add(port);
        int best = AdbKeypadLook.best(1920, 1080, w, h, m, avoid, AdbKeypadLook.BOTTOM_RIGHT);
        check(best != AdbKeypadLook.BOTTOM_RIGHT || AdbKeypadLook.cost(best, 1920, 1080, w, h, m, avoid) == 0, "the right edge pick (2.27) is avoided when it overlaps");
        check(AdbKeypadLook.cost(AdbKeypadLook.BOTTOM_RIGHT, 1920, 1080, w, h, m, avoid) > 0, "bottom right does cover the text in this layout");
        check((best == AdbKeypadLook.BOTTOM_LEFT || best == AdbKeypadLook.TOP_LEFT) && AdbKeypadLook.cost(best, 1920, 1080, w, h, m, avoid) == 0, "a free left corner wins (" + AdbKeypadLook.name(best) + ")");
        check(best == AdbKeypadLook.TOP_LEFT, "from bottom right the cycle order is top right (covered), top left (free), so top left");
        check(AdbKeypadLook.best(1920, 1080, w, h, m, avoid, AdbKeypadLook.BOTTOM_LEFT) == AdbKeypadLook.BOTTOM_LEFT, "a free preferred corner stays put");
        check(AdbKeypadLook.best(1920, 1080, w, h, m, null, AdbKeypadLook.TOP_RIGHT) == AdbKeypadLook.TOP_RIGHT, "nothing to avoid: the preferred corner");
        check(AdbKeypadLook.best(1920, 1080, w, h, m, new ArrayList<int[]>(), 2) == 2, "empty list: the preferred corner");
        // text under bottom left and bottom right, free at the top: goes to the top
        ArrayList<int[]> low = new ArrayList<>();
        low.add(new int[]{100, 700, 500, 780});
        low.add(new int[]{1400, 700, 1800, 780});
        best = AdbKeypadLook.best(1920, 1080, w, h, m, low, AdbKeypadLook.BOTTOM_LEFT);
        check(best == AdbKeypadLook.TOP_RIGHT || best == AdbKeypadLook.TOP_LEFT, "text at the bottom: a top corner (" + AdbKeypadLook.name(best) + ")");
        check(best == AdbKeypadLook.TOP_RIGHT, "ties after the preferred corner go in cycle order: next of bottom left is bottom right, then top right");
        // everything covered: the least covered one
        ArrayList<int[]> all = new ArrayList<>();
        all.add(new int[]{0, 0, 1920, 1080});
        check(AdbKeypadLook.best(1920, 1080, w, h, m, all, AdbKeypadLook.TOP_LEFT) == AdbKeypadLook.TOP_LEFT, "the whole screen is text: equal cost keeps the preferred corner");
        ArrayList<int[]> partial = new ArrayList<>();
        partial.add(new int[]{0, 600, 1000, 1080});    // under bottom left, big
        partial.add(new int[]{1500, 600, 1920, 700});  // a sliver of bottom right
        partial.add(new int[]{0, 0, 600, 300});        // top left
        partial.add(new int[]{1400, 0, 1920, 300});    // top right
        best = AdbKeypadLook.best(1920, 1080, w, h, m, partial, AdbKeypadLook.BOTTOM_LEFT);
        check(best == AdbKeypadLook.BOTTOM_RIGHT, "when every corner overlaps, the least overlap wins (" + AdbKeypadLook.name(best) + ")");
        // it does not jump for nothing: a current corner at cost 0 is kept even if others are also 0
        check(AdbKeypadLook.best(1920, 1080, w, h, m, avoid, AdbKeypadLook.TOP_LEFT) == AdbKeypadLook.TOP_LEFT, "the current corner is kept when it is free");

        section("2.28 AdbKeypadLook: overlap and bad input");
        check(AdbKeypadLook.overlap(new int[]{0, 0, 10, 10}, new int[]{5, 5, 20, 20}) == 25, "overlap area");
        check(AdbKeypadLook.overlap(new int[]{0, 0, 10, 10}, new int[]{10, 0, 20, 10}) == 0, "touching edges do not overlap");
        check(AdbKeypadLook.overlap(null, new int[]{0, 0, 1, 1}) == 0 && AdbKeypadLook.overlap(new int[]{1, 2}, new int[]{0, 0, 1, 1}) == 0, "null and short rects count as 0");
        check(AdbKeypadLook.overlap(new int[]{5, 5, 1, 1}, new int[]{0, 0, 10, 10}) == 0, "an upside down rect counts as 0");
        check(AdbKeypadLook.overlap(new int[]{Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE}, new int[]{0, 0, 10, 10}) == 100, "huge numbers do not overflow");

        section("2.28 AdbKeypadLook: which texts to keep clear");
        check(AdbKeypadLook.wanted("482913") && AdbKeypadLook.wanted("482 913") && AdbKeypadLook.wanted("482-913"), "a six digit code");
        check(AdbKeypadLook.wanted("192.168.1.23:41423") && AdbKeypadLook.wanted("IP address & Port: 192.168.1.23:41423"), "an address with a port");
        check(AdbKeypadLook.wanted("Wi-Fi pairing code") && AdbKeypadLook.wanted("Pairing code") && AdbKeypadLook.wanted("IP address & Port"), "the labels");
        check(AdbKeypadLook.wanted("٤٨٢٩١٣"), "Arabic-Indic digits are read like the parser reads them");
        check(!AdbKeypadLook.wanted("Developer options") && !AdbKeypadLook.wanted("Cancel") && !AdbKeypadLook.wanted("") && !AdbKeypadLook.wanted(null), "other texts are not");
        check(!AdbKeypadLook.wanted("1234567") && !AdbKeypadLook.wanted("12345"), "five and seven digits are not a code");
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 100; i++) longText.append("port ");
        check(!AdbKeypadLook.wanted(longText.toString()), "a long paragraph is not");
    }

    // ------------------------------------------------------------------ the Menu key

    static void menuKey() {
        section("2.28 AdbMenuKey: show, move, hide");
        AdbMenuKey k = new AdbMenuKey();
        check(!k.holding(), "not holding at the start");
        check(k.down(0, false) == AdbMenuKey.SHOW && k.holding(), "Menu on a hidden pad shows it at once, and the key is taken");
        check(k.down(1, true) == AdbMenuKey.NONE && k.down(2, true) == AdbMenuKey.NONE, "holding it right after showing does not hide it again");
        check(k.up() == AdbMenuKey.NONE && !k.holding(), "the up of the show press does nothing and is taken");
        check(k.down(0, true) == AdbMenuKey.NONE && k.holding(), "Menu on a shown pad waits for the up");
        check(k.up() == AdbMenuKey.CYCLE && !k.holding(), "a short press moves the pad");
        check(k.down(0, true) == AdbMenuKey.NONE, "a second press");
        check(k.down(1, true) == AdbMenuKey.HIDE, "a long press (the first repeat) hides it");
        check(k.down(2, true) == AdbMenuKey.NONE && k.down(9, true) == AdbMenuKey.NONE, "the hide happens once");
        check(k.up() == AdbMenuKey.NONE && !k.holding(), "and the up after a long press does not move anything");
        check(k.down(3, true) == AdbMenuKey.NONE && !k.holding(), "a repeat with no first press is not ours");
        check(k.up() == AdbMenuKey.NONE, "a stray up does nothing");
        k.down(0, true);
        k.reset();
        check(!k.holding() && k.up() == AdbMenuKey.NONE, "reset lets go");
        // the pad closed by Back between a down and its up
        k.down(0, true);
        check(k.down(1, false) == AdbMenuKey.NONE, "pad hidden by Back during the press: no hide");
        check(k.up() == AdbMenuKey.CYCLE, "the up still follows the rule it started with (the runner ignores a move with no pad)");
    }

    static void channelKeys() {
        section("2.28 AdbKeypad: the channel keys move the pad");
        AdbKeypad k = new AdbKeypad();
        long t = 5000;
        check(k.onKey(AdbKeypad.CH_UP, true, 0, t) == AdbKeypad.PASS && k.onKey(AdbKeypad.CH_UP, false, 0, t) == AdbKeypad.PASS, "a hidden pad leaves the channel keys alone");
        k.show(t, null, null);
        check(AdbKeypad.takes(AdbKeypad.CH_UP) && AdbKeypad.takes(AdbKeypad.CH_DOWN) && AdbKeypad.isCorner(166) && AdbKeypad.isCorner(167), "it takes channel up and down");
        check(k.onKey(AdbKeypad.CH_UP, true, 0, t += 10) == AdbKeypad.CORNER_NEXT, "channel up: next corner");
        check(k.onKey(AdbKeypad.CH_UP, true, 1, t += 10) == AdbKeypad.TAKEN, "a repeat is taken and does nothing");
        check(k.onKey(AdbKeypad.CH_UP, false, 0, t += 10) == AdbKeypad.TAKEN, "its up is taken");
        check(k.onKey(AdbKeypad.CH_DOWN, true, 0, t += 10) == AdbKeypad.CORNER_PREV && k.onKey(AdbKeypad.CH_DOWN, false, 0, t += 10) == AdbKeypad.TAKEN, "channel down: previous corner");
        check(k.visible && k.code.length() == 0 && k.focus == 4, "moving the pad changes nothing else");
        check(k.onKey(82, true, 0, t) == AdbKeypad.PASS && !AdbKeypad.takes(82), "Menu is not taken by the keypad (AdbMenuKey handles it)");
        k.hide();
        k.onKey(AdbKeypad.CH_UP, true, 0, t += 10);
        check(k.onKey(AdbKeypad.CH_UP, false, 0, t += 10) == AdbKeypad.PASS, "nothing is owed after a pad that never took the key");
        // the pad closes between a taken down and its up
        k.show(t, null, null);
        k.onKey(AdbKeypad.CH_UP, true, 0, t += 10);
        k.hide();
        check(k.onKey(AdbKeypad.CH_UP, false, 0, t += 10) == AdbKeypad.TAKEN, "the up of a taken down is taken even after the pad closed");
    }

    // ------------------------------------------------------------------ guards on the Android half

    static String read(String dir, String rel) throws Exception {
        File f = new File(dir, rel);
        check(f.isFile(), rel + " exists");
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    static void guards() {
        section("2.28 guards: the Android half follows the logic");
        String dir = System.getProperty("deck.src");
        if (dir == null) { check(false, "the test knows the source folder"); return; }
        try {
            String view = read(dir, "AdbKeypadView.java");
            check(view.contains("AdbKeypadLook.PANEL_ALPHA") && view.contains("AdbKeypadLook.KEY_ALPHA") && view.contains("AdbKeypadLook.FOCUS_KEY_ALPHA") && view.contains("AdbKeypadLook.FIELD_ALPHA"), "the view draws with the tested alpha constants");
            check(!view.contains("0.97f") && !view.contains("Ui.px(520)") && !view.contains("Ui.px(800)"), "the view has no leftover solid fill or old size");
            check(view.contains("pad.codeShown()") && view.contains("pad.portShown()"), "the view shows the code and the port");
            check(!view.contains("setAlpha"), "no view alpha, so the text stays opaque");

            String run = read(dir, "AdbLabRunner.java");
            check(run.contains("FLAG_NOT_FOCUSABLE") && run.contains("FLAG_NOT_TOUCHABLE"), "the keypad window is still not focusable and not touchable");
            check(run.contains("TYPE_ACCESSIBILITY_OVERLAY"), "still an accessibility overlay window");
            check(!run.contains("Gravity.END | Gravity.CENTER_VERTICAL"), "no more right edge, centred placement");
            check(run.contains("AdbKeypadLook.best(") && run.contains("AdbKeypadLook.place(") && run.contains("AdbMenuKey") && run.contains("CORNER_NEXT") && run.contains("CORNER_PREV"), "the runner uses the corner and Menu logic");
            check(run.contains("AdbKeypadLook.wanted("), "the runner records the bounds of the port and code texts");
            check(run.contains("static boolean pairingSeen()"), "START PAIRING can ask if the dialog was seen");

            String pr = read(dir, "AdbPairRunner.java");
            check(pr.contains("SelfGrantRunner.grant(") && pr.contains("AdbLabRunner.arm(c, true, true)") && pr.contains("AdbLabRunner.openWirelessDebugging(") && pr.contains("pairingSeen()"), "the runner wires the four steps to the real calls");
            check(pr.contains("flow.tick(") && pr.contains("flow.start("), "the runner drives the flow");

            String home = read(dir, "HomeActivity.java");
            int lab = home.indexOf("private void openAdbLab(");
            int testTab = home.indexOf("p.tab(\"TEST\");", lab);
            int startRow = home.indexOf("new Panel.Row(\"START PAIRING\")", testTab);
            int grantRow = home.indexOf("new Panel.Row(\"GRANT MYSELF\")", testTab);
            int clientRow = home.indexOf("new Panel.Row(\"ADB CLIENT\")", testTab);
            int logTab = home.indexOf("p.tab(\"LOG\");", testTab);
            check(lab > 0 && testTab > lab && startRow > testTab && startRow < clientRow && startRow < logTab, "START PAIRING is the first row of the TEST tab");
            check(grantRow > startRow && grantRow < clientRow, "GRANT MYSELF is a row inside ADB LAB, right below START PAIRING and its steps");
            check(home.indexOf("p.selectLabel(tab, row);", lab) > 0, "ADB LAB opens on the tab strip, or on the row it was left on");
            int sysLab = home.indexOf("new Panel.Row(\"ADB LAB\")");
            check(sysLab > 0 && java.util.Arrays.asList(SetupMap.rows(SetupMap.SYSTEM)).contains("ADB LAB")
                    && home.indexOf("new Panel.Row(\"GRANT MYSELF\")") == home.lastIndexOf("new Panel.Row(\"GRANT MYSELF\")"), "2.36: ADB LAB is in Setup, SYSTEM and GRANT MYSELF lives only inside it");
            check(home.substring(sysLab, sysLab + 200).contains("openAdbHome(null)"), "2.47: the ADB LAB row opens the short screen");

            for (String l : new String[]{"START PAIRING", "PAIRING STEPS", "KEYPAD CORNER", "GRANT MYSELF", "ADB LAB"}) {
                String s = RowHelp.of("adblab", l);
                check(s != null && s.length() >= 12 && s.length() <= 150 && s.indexOf('.') == s.length() - 1, "a help sentence for " + l);
            }
            check(RowHelp.of("adblab", "PAIRING STEP 2") != null, "the step rows get the screen's line");

            // plain words, no em dash or en dash in anything new
            String[] files = {"AdbKeypadLook.java", "AdbMenuKey.java", "AdbPairFlow.java", "AdbPairRunner.java", "AdbKeypadView.java", "AdbLabRunner.java"};
            boolean noDash = true;
            for (String fn : files) { String s = read(dir, fn); noDash &= s.indexOf('\u2014') < 0 && s.indexOf('\u2013') < 0; }
            check(noDash, "no em dash or en dash in the new sources");

            String doc = read(dir, "../../../../../docs/adb-on-tv.md");
            check(doc.contains("START PAIRING") && doc.contains("AdbPairFlow") && doc.contains("AdbKeypadLook") && doc.contains("AdbMenuKey"), "docs/adb-on-tv.md describes START PAIRING and the keypad corners");
            check(doc.indexOf('\u2014') < 0 && doc.indexOf('\u2013') < 0, "docs/adb-on-tv.md has no em dash");
            String readme = read(dir, "../../../../../README.md");
            check(readme.contains("START PAIRING"), "the README lists START PAIRING");
            
        } catch (Exception e) {
            check(false, "guards read the sources: " + e);
        }
    }
}
