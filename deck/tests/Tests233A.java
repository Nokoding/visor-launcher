package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;

/**
 * 2.33 stage 1: Left on the first section of a tab strip wraps to the last one. The 2.28 Samsung style rule (Left on the leftmost
 * column goes back) must never apply while the focus is on a section strip. Pure decisions plus source guards for the wiring.
 */
final class Tests233A {
    private Tests233A() {}

    static void run() throws Exception {
        wrap();
        strip();
        rows();
        guards();
    }

    private static void wrap() {
        section("2.33 TabWrap");
        check(TabWrap.next(0, -1, 5) == 4, "Left on the first section gives the last");
        check(TabWrap.next(4, 1, 5) == 0, "Right on the last section gives the first");
        check(TabWrap.next(2, 1, 5) == 3 && TabWrap.next(2, -1, 5) == 1, "a middle section steps by one");
        check(TabWrap.next(0, -1, 1) == 0 && TabWrap.next(0, 1, 1) == 0, "one section stays");
        check(TabWrap.next(0, -1, 0) == 0, "no sections gives 0");
        check(TabWrap.next(1, -7, 5) == 4 && TabWrap.next(1, 9, 5) == 0, "large steps wrap too");
    }

    /** What a Left or Right key does on the strip for a given input mode and tab count: moved to this tab, or BACK. */
    private static int stripKey(boolean remote, int tab, int n, int dx) {
        // Setup: leftmost is tab 0, atRight is always true, strip focus is PLAIN, a Setup page with a strip is not a sub page
        int a = RemoteSideNav.act(remote, dx, RemoteSideNav.PLAIN, tab == 0, true, false, true);
        if (a != RemoteSideNav.STEP) return -100 - a;
        return TabWrap.next(tab, dx, n);
    }

    private static void strip() {
        section("2.33 strip focus: both keys, both ends, both input modes");
        for (int n = 2; n <= 12; n++) {
            for (int m = 0; m < 2; m++) {
                boolean remote = m == 1;
                String who = (remote ? "remote" : "gamepad") + ", " + n + " tabs";
                check(stripKey(remote, 0, n, -1) == n - 1, who + ": Left on the first tab wraps to the last");
                check(stripKey(remote, n - 1, n, 1) == 0, who + ": Right on the last tab wraps to the first");
                boolean mid = true;
                for (int t = 0; t < n; t++) {
                    mid &= stripKey(remote, t, n, 1) == (t + 1) % n;
                    mid &= stripKey(remote, t, n, -1) == (t + n - 1) % n;
                }
                check(mid, who + ": every tab steps both ways and nothing goes back");
            }
        }
        // the 2.28 to 2.32 bug: the old five argument call, on the first tab, went back instead of wrapping
        check(RemoteSideNav.decide(-1, RemoteSideNav.PLAIN, true, true, false) == RemoteSideNav.BACK, "the old rule alone still says BACK for a plain leftmost focus (rows keep it)");
        check(RemoteSideNav.decide(-1, RemoteSideNav.PLAIN, true, true, false, true) == RemoteSideNav.STEP, "with the strip flag Left on the first tab steps");
        check(RemoteSideNav.decide(1, RemoteSideNav.ENTRY, false, true, false, true) == RemoteSideNav.STEP, "Right on a strip never enters");
        boolean all = true;
        for (int dx = -1; dx <= 1; dx += 2) for (int k = 0; k < 3; k++) for (int b = 0; b < 8; b++) {
            all &= RemoteSideNav.decide(dx, k, (b & 1) != 0, (b & 2) != 0, (b & 4) != 0, true) == RemoteSideNav.STEP;
            all &= RemoteSideNav.act(false, dx, k, (b & 1) != 0, (b & 2) != 0, (b & 4) != 0, true) == RemoteSideNav.STEP;
        }
        check(all, "on a strip every combination steps, remote or gamepad");
    }

    private static void rows() {
        section("2.33 rows and tiles keep the 2.28 rule");
        check(RemoteSideNav.act(true, -1, RemoteSideNav.PLAIN, true, true, false, false) == RemoteSideNav.BACK, "remote, plain row in the first section: Left goes back");
        check(RemoteSideNav.act(true, -1, RemoteSideNav.PLAIN, false, true, false, false) == RemoteSideNav.STEP, "remote, plain row, not the first section: Left steps");
        check(RemoteSideNav.act(true, 1, RemoteSideNav.ENTRY, false, true, false, false) == RemoteSideNav.ENTER, "remote, entry row: Right enters");
        check(RemoteSideNav.act(true, -1, RemoteSideNav.VALUE, true, true, false, false) == RemoteSideNav.STEP, "remote, value row: Left steps the value");
        check(RemoteSideNav.act(true, -1, RemoteSideNav.PLAIN, false, true, true, false) == RemoteSideNav.BACK, "remote, a sub page: Left goes back");
        check(RemoteSideNav.act(false, -1, RemoteSideNav.PLAIN, true, true, true, false) == RemoteSideNav.STEP, "gamepad: never affected");
        check(RemoteSideNav.act(false, 1, RemoteSideNav.ENTRY, true, true, false, false) == RemoteSideNav.STEP, "gamepad: Right never enters");
    }

    private static void guards() throws Exception {
        section("2.33 strip wiring guards");
        File d = new File(System.getProperty("deck.src", "deck/src/com/nokoding/deck"));
        String home = Tests232A.rd(new File(d, "HomeActivity.java"));
        String panel = Tests232A.rd(new File(d, "Panel.java"));
        String qm = Tests232A.rd(new File(d, "QuickMenu.java"));
        check(home.contains("panel.subPage(), panel.onStrip())") && home.contains("quick.subPage(), quick.onStrip())"), "both callers of remoteSide pass the strip flag");
        check(!home.contains("RemoteSideNav.decide("), "HomeActivity only goes through RemoteSideNav.act");
        int cnt = 0;
        for (int at = home.indexOf("remoteSide("); at >= 0; at = home.indexOf("remoteSide(", at + 1)) cnt++;
        check(cnt == 3, "remoteSide has the definition and exactly two callers, so no other strip is gated (" + cnt + ")");
        check(panel.contains("boolean onStrip() { return hasTabs() && focus == -1; }"), "Panel: the strip is focus -1 with tabs");
        check(Tests232A.body(panel, "boolean switchTab(int d)").contains("TabWrap.next(tab, d, tabs.size())"), "Panel.switchTab wraps through TabWrap");
        check(qm.contains("boolean onStrip() { return focus == CcLayout.STRIP && subApp == null && !wifiPage; }"), "QuickMenu: the strip, not the app page or the Wi Fi list");
        check(Tests232A.body(qm, "boolean change(int d)").contains("selectTab(TabWrap.next(tabIndex(), d, tabs.length))"), "QuickMenu.change on the strip wraps");
        check(Tests232A.body(qm, "boolean tab(int d)").contains("TabWrap.next(tabIndex(), d, tabs.length)"), "QuickMenu L1 and R1 wrap");
        // every class that draws a tab strip: only Panel and QuickMenu have a section strip with a focus on it
        String[] names = d.list();
        int strips = 0;
        StringBuilder who = new StringBuilder();
        if (names != null) for (String n : names) {
            if (!n.endsWith(".java")) continue;
            String s = Tests232A.rd(new File(d, n));
            if (s.contains("boolean switchTab(") || s.contains("private boolean selectTab(") || s.contains("boolean selectTab(")) { strips++; who.append(n).append(' '); }
        }
        check(strips == 2, "only Panel and QuickMenu own a section strip (" + who + ")");
    }
}
