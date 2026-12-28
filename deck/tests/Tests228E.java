package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.file.Files;

/** 2.28 stage 4, item B: Samsung style Left and Right in remote mode. */
final class Tests228E {
    private Tests228E() {}

    static void run() {
        int S = RemoteSideNav.STEP, E = RemoteSideNav.ENTER, B = RemoteSideNav.BACK;
        int V = RemoteSideNav.VALUE, N = RemoteSideNav.ENTRY, P = RemoteSideNav.PLAIN;
        section("2.28 remote side navigation");
        check(RemoteSideNav.decide(1, N, true, true, false) == E && RemoteSideNav.decide(1, N, false, true, true) == E, "Right on a row that opens a deeper page enters it, like OK");
        check(RemoteSideNav.decide(1, V, true, true, false) == S && RemoteSideNav.decide(-1, V, true, true, true) == S && RemoteSideNav.decide(-1, V, false, false, false) == S, "a value row or slider keeps stepping with both keys, even on a sub page");
        check(RemoteSideNav.decide(1, P, true, true, false) == S && RemoteSideNav.decide(1, P, true, true, true) == S, "Right on a plain row is the old Right");
        check(RemoteSideNav.decide(-1, P, true, true, false) == B && RemoteSideNav.decide(-1, N, true, true, false) == B, "Left at the leftmost column goes back");
        check(RemoteSideNav.decide(-1, P, false, true, false) == S && RemoteSideNav.decide(-1, N, false, true, false) == S, "Left in a column that has one to its left moves there");
        check(RemoteSideNav.decide(-1, P, false, true, true) == B && RemoteSideNav.decide(-1, N, false, false, true) == B, "Left on a sub page goes back from any column");
        check(RemoteSideNav.decide(1, N, true, false, false) == S, "Right on a tile with a neighbour moves to it first");
        check(RemoteSideNav.decide(0, N, true, true, true) == S, "no direction, no action");
        boolean all = true;
        for (int k = 0; k < 3; k++) for (int l = 0; l < 2; l++) for (int r = 0; r < 2; r++) for (int sp = 0; sp < 2; sp++) {
            int a = RemoteSideNav.decide(1, k, l == 1, r == 1, sp == 1);
            int b = RemoteSideNav.decide(-1, k, l == 1, r == 1, sp == 1);
            if (a == B || b == E) all = false;
        }
        check(all, "Right never goes back and Left never enters");

        section("2.28 remote side navigation: wiring guards");
        String dir = System.getProperty("deck.src");
        try {
            String h = new String(Files.readAllBytes(new File(dir, "HomeActivity.java").toPath()), "UTF-8");
            String p = new String(Files.readAllBytes(new File(dir, "Panel.java").toPath()), "UTF-8");
            String q = new String(Files.readAllBytes(new File(dir, "QuickMenu.java").toPath()), "UTF-8");
            int at = h.indexOf("private boolean remoteSide(");
            String body = at < 0 ? "" : h.substring(at, h.indexOf("\n    }\n", at));
            check(body.contains("RemoteSideNav.act(RemoteUi.live(),"), "only while the last input is a remote");
            check(body.contains("if (keyHeld) return true;") && body.contains("click()") && body.contains("back()"), "a held key does not repeat it, Right acts like OK and Left like Back");
            check(h.contains("remoteSide(dx, panel.sideKind(), panel.leftmost(), true, panel.subPage(), panel.onStrip())") && h.contains("remoteSide(dx, quick.sideKind(), quick.atLeft(), quick.atRight(), quick.subPage(), quick.onStrip())"), "Setup and the control center ask first");
            check(p.contains("r.sub && r.onOk != null ? RemoteSideNav.ENTRY") && q.contains("it.kind == K_APP && it.focusable"), "only a sub row or an app tile is entered");
        } catch (Exception e) {
            check(false, "source guard: " + e);
        }
    }
}
