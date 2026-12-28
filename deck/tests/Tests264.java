package com.nokoding.deck;

import java.util.Arrays;
import java.util.List;

/** 2.64: when the iPhone link reconnects, which alerts become notes, duplicates, the MORE hint and the menus. */
final class Tests264 {
    private Tests264() {}

    private static void check(boolean ok, String what) { LogicTests.check(ok, what); }

    private static void section(String s) { LogicTests.section(s); }

    static void run() {
        reconnect();
        alerts();
        twins();
        whoMayConnect();
        more();
        setup();
        menus();
        guards();
    }

    private static void reconnect() {
        section("2.64 iPhone alerts: when the link runs and comes back");
        check(AncsPlan.plan(false, 34, false, true, true, true, true) == AncsPlan.OFF, "off by default");
        check(AncsPlan.plan(true, 30, false, true, true, true, true) == AncsPlan.NEEDS_ANDROID, "Android 12 and newer");
        check(AncsPlan.plan(true, 34, true, true, true, true, true) == AncsPlan.HELD, "the test and the background link never run together");
        check(AncsPlan.plan(true, 34, false, false, true, true, true) == AncsPlan.NO_PERMISSION, "no permission, no link");
        check(AncsPlan.plan(true, 34, false, true, false, true, true) == AncsPlan.BT_OFF, "Bluetooth off");
        check(AncsPlan.plan(true, 34, false, true, true, false, true) == AncsPlan.NO_LE, "no Bluetooth LE");
        check(AncsPlan.plan(true, 34, false, true, true, true, false) == AncsPlan.NOT_PAIRED, "nothing paired");
        check(AncsPlan.plan(true, 34, false, true, true, true, true) == AncsPlan.RUN, "runs");
        check(AncsPlan.fastAdvertise(0) && AncsPlan.fastAdvertise(59_999) && !AncsPlan.fastAdvertise(60_000), "low power after the first minute");
        check(AncsPlan.retryMs(0) == 2_000 && AncsPlan.retryMs(1) == 5_000 && AncsPlan.retryMs(99) == 60_000 && AncsPlan.retryMs(-1) == 2_000, "backs off to a minute");
        check(AncsPlan.askAgainMs(0) == 6_000 && AncsPlan.askAgainMs(50) == 300_000, "a switch that stays off is asked rarely");
        int fails = 0;
        for (int i = 0; i < 20; i++) fails = AncsPlan.failsAfter(fails, 1_000);
        check(AncsPlan.retryMs(fails) == 60_000 && AncsPlan.failsAfter(fails, AncsPlan.STABLE_MS) == 0, "a link that held starts short again");
        List<String> saved = AncsPlan.parse("AA:BB:CC:00:11:22, 11:22:33:44:55:66");
        check(saved.size() == 2 && AncsPlan.parse("").isEmpty() && AncsPlan.parse(null).isEmpty(), "the saved addresses");
        check(AncsPlan.mayConnect(saved, "aa:bb:cc:00:11:22", true), "the paired device");
        check(!AncsPlan.mayConnect(saved, "AA:BB:CC:00:11:22", false) && !AncsPlan.mayConnect(saved, "99:99:99:99:99:99", true)
                && !AncsPlan.mayConnect(saved, null, true) && !AncsPlan.mayConnect(AncsPlan.parse(""), "AA:BB:CC:00:11:22", true), "never a controller, a remote or a stranger");
        check(AncsPlan.status(false, AncsPlan.RUN, false).equals("OFF") && AncsPlan.status(true, AncsPlan.RUN, true).equals("ON, CONNECTED")
                && AncsPlan.status(true, AncsPlan.RUN, false).equals("ON, WAITING") && AncsPlan.status(false, AncsPlan.NOT_PAIRED, false).equals("OFF, NOT PAIRED")
                && AncsPlan.status(true, AncsPlan.BT_OFF, false).equals("ON, BLUETOOTH IS OFF"), "the row says why");
    }

    private static void alerts() {
        section("2.64 iPhone alerts: which alerts become notes");
        check(!AncsPlan.wanted(AncsWire.EXISTING, true) && !AncsPlan.wanted(AncsWire.EXISTING | AncsWire.SILENT, true), "no old alerts on a reconnect");
        check(AncsPlan.wanted(0, true) && AncsPlan.wanted(AncsWire.SILENT, true) && AncsPlan.wanted(AncsWire.EXISTING, false), "new ones, and the test sees all");
        NoteModel.Note n = AncsPlan.note("1:7", "com.hammerandchisel.discord", "Discord", "Sam", "hello", AncsPlan.CATEGORY_SOCIAL, 0, 5);
        check(n.id.equals("ios:1:7") && n.source == NoteModel.SRC_IOS && n.pkg.equals("ios.com.hammerandchisel.discord"), "its own ids and package");
        check(n.app.equals("Discord") && n.sender.equals("Sam") && n.text.equals("hello") && n.dm && !n.silent && !n.call && !n.canReply, "the words");
        check(NoteRules.plainPkg(AncsPlan.pkg("com.some-company.app+x")) && NoteRules.plainPkg(AncsPlan.pkg("")) && AncsPlan.pkg(null).equals("ios.unknown"), "per app rules can hold every id");
        NoteModel.Note call = AncsPlan.note("1:8", "com.apple.mobilephone", "", "Mum", "", AncsPlan.CATEGORY_CALL, AncsWire.SILENT, 5);
        check(call.call && call.persistent && call.silent && call.text.equals("Mum") && call.app.equals("com.apple.mobilephone"), "a call stays, silent is kept");
        check(AncsPlan.note("1:9", "a", "A", "", "", 0, 0, 5).text.equals("NEW NOTIFICATION"), "hidden previews still show a note");
        NoteModel.Store store = new NoteModel.Store();
        store.post(call, 0, true, 0);
        check(store.find("ios:1:8").silent && store.remove("ios:1:8") && store.list.isEmpty(), "a removed alert clears its note");
    }

    private static void twins() {
        section("2.64 the same alert from two places");
        int tv = NoteModel.SRC_TV, ph = NoteModel.SRC_PHONE, ios = NoteModel.SRC_IOS;
        NoteTwin t = new NoteTwin();
        check(!t.drop(tv, "Discord", "Sam", "hi", 0) && t.drop(ios, "discord ", "Sam (#x)", "Hi", 1_000), "same app and words from the TV, then the iPad");
        check(!t.drop(ios, "Discord", "Sam", "the next message", 1_500), "another message from the same app is kept");
        check(NoteTwin.alike("sam: hello", "hello") && NoteTwin.alike("a long message that was cut", "a long message that\u2026") && !NoteTwin.alike("ok then", "ok"), "cut or with the sender in front");
        check(!t.drop(tv, "Discord", "Sam", "again", 2_000), "the same source is never dropped");
        t = new NoteTwin();
        check(!t.drop(ios, "Messages", "Sam", "hi there", 0) && t.drop(ph, "SMS", "sam", "Hi there", 14_000), "same title and text, other app name");
        check(!t.drop(ph, "SMS", "Sam", "hi there", 30_000), "not after 15 seconds");
        t = new NoteTwin();
        check(!t.drop(tv, "Discord", "a", "b", 0) && !t.drop(ph, "Discord", "a", "b", 10), "without an iPhone nothing changes");
        t = new NoteTwin();
        check(!t.drop(ph, "Mail", "a", "one", 0) && !t.drop(ios, "Clock", "b", "two", 10) && !t.drop(ios, "", "", "", 20) && !t.drop(tv, "", "", "", 30), "different ones both show");
        t = new NoteTwin();
        for (int i = 0; i < 100; i++) t.drop(ios, "a" + i, "t", "x" + i, i);
        check(!t.drop(tv, "a0", "t", "x0", 101) && t.drop(tv, "a99", "t", "x99", 102), "only a short memory");
    }

    private static void whoMayConnect() {
        section("2.64 a paired device that connects while the TV shows itself");
        List<String> inputs = Arrays.asList("Onn-Remote", "BT 3.0 Keyboard", "Wireless Controller Touchpad");
        check(AncsPlan.mayBePhone(0, false, "AAA-Someone_HFJJ", inputs) && AncsPlan.mayBePhone(0x1F00, false, null, inputs), "an iPad with any name, or none");
        check(!AncsPlan.mayBePhone(0, false, "Onn-Remote", inputs) && !AncsPlan.mayBePhone(0x1F00, true, "Remote", inputs), "never the TV's remote");
        check(!AncsPlan.mayBePhone(0x500, false, "x", inputs) && !AncsPlan.mayBePhone(0x400, false, "Speaker", inputs) && !AncsPlan.mayBePhone(0, false, "Wireless Controller", inputs), "nor a controller or a speaker");
        check(AncsSteps.small(AncsSteps.LINK, AncsTest.CONNECT_NO).contains("FORGET") && AncsSteps.small(AncsSteps.LINK, 0).isEmpty(), "a link that will not open offers to forget");
    }

    private static void more() {
        section("2.64 the MORE hint of a list");
        check(!PanelMore.above(0) && PanelMore.above(1), "something above once scrolled");
        check(!PanelMore.below(0, 8, 8) && !PanelMore.below(0, 3, 8), "a list that fits says nothing");
        check(PanelMore.below(0, 9, 8) && !PanelMore.below(1, 9, 8) && PanelMore.below(4, 13, 8) && !PanelMore.below(5, 13, 8), "until the last row shows");
    }

    private static AncsSteps.State state(int step) {
        AncsSteps.State s = new AncsSteps.State();
        s.granted = s.btOn = true;
        s.busy = step >= 0;
        s.step = Math.max(0, step);
        return s;
    }

    private static void setup() {
        section("2.64 the setup, one step at a time");
        AncsSteps.State s = state(-1);
        check(AncsSteps.screen(s) == AncsSteps.TAP_TV, "the way that works comes first");
        check(AncsSteps.button(AncsSteps.TAP_TV, 0, "", false).isEmpty() && AncsSteps.small(AncsSteps.TAP_TV, 0).contains("LIST"), "nothing to press on the TV, the list is the small way");
        s.oldPairing = true;
        check(AncsSteps.screen(s) == AncsSteps.FORGET, "forgetting shows only when there is an old pairing");
        s.granted = false;
        check(AncsSteps.screen(s) == AncsSteps.ALLOW_DECK, "permission first");
        s.granted = true;
        s.btOn = false;
        check(AncsSteps.screen(s) == AncsSteps.BT_ON && !AncsSteps.button(AncsSteps.BT_ON, 0, "", false).isEmpty(), "then Bluetooth, with a button");
        s = state(-1);
        s.known = true;
        check(AncsSteps.screen(s) == AncsSteps.KNOWN && AncsSteps.button(AncsSteps.KNOWN, 0, "", false).equals("TURN ALERTS ON"), "done steps are skipped");
        check(AncsSteps.screen(state(AncsTest.PAIR)) == AncsSteps.PAIR && AncsSteps.screen(state(AncsTest.CONNECT)) == AncsSteps.LINK
                && AncsSteps.screen(state(AncsTest.SERVICE)) == AncsSteps.LINK && AncsSteps.screen(state(AncsTest.ALLOW)) == AncsSteps.ALLOW
                && AncsSteps.screen(state(AncsTest.ALERT)) == AncsSteps.ALERT, "each step has its own screen");
        s = state(AncsTest.SERVICE);
        s.trouble = AncsTest.SERVICE_NO;
        check(AncsSteps.screen(s) == AncsSteps.SWITCH && AncsSteps.sentence(AncsSteps.SWITCH, s.trouble, "", "TV", ">").startsWith("NOT FOUND: APPLE'S ALERT SERVICE"), "a failed step reads as one");
        s.startOver = true;
        check(AncsSteps.screen(s) == AncsSteps.FORGET, "no switch there: start over");
        s = state(AncsTest.DONE);
        s.alerts = 1;
        check(AncsSteps.screen(s) == AncsSteps.DONE, "ends with a real alert");
        s.classic = true;
        check(AncsSteps.screen(s) == AncsSteps.FORGET, "a classic link is made again");
        check("PAIRED".equals(AncsSteps.check(AncsSteps.PAIR, AncsSteps.LINK)) && "FIRST ALERT ARRIVED".equals(AncsSteps.check(AncsSteps.ALERT, AncsSteps.DONE))
                && AncsSteps.check(AncsSteps.LINK, AncsSteps.SWITCH) == null && AncsSteps.check(AncsSteps.ALERT, AncsSteps.LINK) == null, "a check mark only for progress");
        boolean plain = true;
        for (int screen = 0; screen <= AncsSteps.KNOWN; screen++) {
            for (int trouble = 0; trouble <= AncsTest.BT_OFF; trouble++) {
                String t = AncsSteps.sentence(screen, trouble, "", "VISOR", ">");
                plain &= !t.isEmpty() && t.length() <= 160 && t.indexOf('.') == t.length() - 1 && !t.contains(" - ") && !t.contains("\u2014");
            }
        }
        check(plain, "one short sentence on every screen");
    }

    private static void menus() {
        section("2.64 the menus");
        List<String> phone = Arrays.asList(SetupMap.rows(SetupMap.PHONE));
        check(phone.contains("IPHONE AND IPAD ALERTS") && phone.contains("DIAGNOSTICS") && phone.size() <= 8, "both show without scrolling");
        check(Arrays.equals(SetupMap.rows(SetupMap.PHONE_TESTS), new String[]{"MOUSE AND KEYBOARD CHECK", "PLAY TEST", "IPHONE ALERTS TEST"}), "the three tests");
        check(SetupMap.parent(SetupMap.PHONE_TESTS).equals(SetupMap.PHONE) && SetupMap.opener(SetupMap.PHONE_TESTS).equals("DIAGNOSTICS")
                && SetupMap.parent(SetupMap.IOS).equals(SetupMap.PHONE) && SetupMap.opener(SetupMap.IOS).equals("IPHONE AND IPAD ALERTS"), "Back goes to Phone link");
    }

    private static void guards() {
        section("2.64 what stays private and unwritten");
        String build = Tests247Notes.source("../../../../tools/build.sh"), keep = Tests247Notes.source("AncsKeep.java"), link = Tests247Notes.source("AncsLink.java");
        String lk = Tests247Notes.source("LinkKeep.java"), hub = Tests247Notes.source("NoteHub.java"), pro = Tests247Notes.source("../../../../proguard-rules.pro");
        if (build == null || keep == null || link == null || lk == null || hub == null || pro == null) return;
        check(!lk.contains("Ancs") && !hub.contains("Ancs"), "shared code never names the private classes");
        check(pro.contains("-keep class com.nokoding.deck.AncsKeep") && lk.contains("IosDoors.get()"), "found by name from the keep alive");
        check(!keep.contains("Log.d") && !keep.contains(".getName()") && !link.contains("LinkLog"), "no names in the log");
        int at = keep.indexOf(".submit(n,");
        check(at > 0 && !keep.substring(at, keep.indexOf('\n', at)).contains(".text") && !keep.substring(at, keep.indexOf('\n', at)).contains("sender"), "no words in the lab");
        check(!link.contains("WakeLock") && !keep.contains("WakeLock") && !keep.contains("startDiscovery"), "no wake lock, no searching");
        check(!link.substring(link.indexOf("void keep(List<String>"), link.indexOf("// ---- pair, connect")).contains("createBond"), "the background link pairs with nothing");
    }
}
