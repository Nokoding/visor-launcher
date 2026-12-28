package com.nokoding.deck;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.67: cancel and stop of play on TV, the apps for site links, and the TV's text focus. */
final class Tests267 {
    private Tests267() {}

    static void run() throws Exception {
        cancel();
        sites();
        stop();
        focus();
        section("2.67 iPhone alerts: Visor Link's own test alert");
        check(AncsPlan.ownApp("com.nokoding.visorlink.AB12CD34EF") && AncsPlan.ownApp("com.nokoding.visorlink") && !AncsPlan.ownApp("com.apple.MobileSMS")
                && !AncsPlan.ownApp(null), "with or without a team id");
    }

    private static PtvWire.Item video() { return Tests263.item("video/mp4", ""); }

    private static String state(PtvDesk d, String device, Tests263.Tv tv, long now) throws Exception {
        return Tests263.json(d.status(device, tv.all, now)).getJSONObject("last").getString("state");
    }

    private static void cancel() throws Exception {
        section("2.67 play on TV: the phone takes its request back");
        Tests263.Tv tv = new Tests263.Tv(PtvList.VLC, PtvList.NOVA);
        PtvDesk d = new PtvDesk(tv);
        d.submit("a", "A", video(), 0);
        check(d.withdraw("b", 10).json.contains("none") && d.card(1, 10) != null, "another phone closes nothing");
        PackRoutes.Reply r = d.withdraw("a", 20);
        check(r.status == 200 && Tests263.json(r.json).getString("state").equals("cancelled") && Tests263.json(r.json).getInt("id") == 1
                && d.card(1, 20) == null && state(d, "a", tv, 21).equals("cancelled"), "its own card closes at once");
        check(d.withdraw("a", 30).json.contains("none"), "nothing left");
        tv.blocker = "game";
        d.submit("a", "A", video(), 100);
        d.withdraw("a", 110);
        check(d.card(2, 110) == null && !tv.log.contains("open"), "the game card too");
        r = d.submit("a", "A", video(), 200, 300);
        check(d.withdraw("a", 400) != null && d.submit("a", "A", video(), 350, 500).status == 409, "a POST taken back while it was read does nothing");
        check(d.submit("a", "A", video(), 600, 600).status == 409, "a later one is a new request");

        tv = new Tests263.Tv(PtvList.VLC, PtvList.NOVA);
        d = new PtvDesk(tv);
        d.submit("a", "A", video(), 0);
        check(d.card(1, PtvDesk.GONE_MS + 5_000) != null, "a phone that never asks keeps the full time");
        d.status("a", tv.all, 21_000);
        d.status("b", tv.all, 30_000);
        check(d.card(1, 21_000 + PtvDesk.GONE_MS - 1) != null && d.card(1, 21_000 + PtvDesk.GONE_MS) == null
                && state(d, "a", tv, 40_000).equals("cancelled"), "one that asked and stopped is gone");

        tv = new Tests263.Tv(PtvList.VLC, PtvList.NOVA);
        d = new PtvDesk(tv);
        d.submit("a", "A", video(), 0);
        tv.chosen = PtvList.VLC;
        check(d.submit("a", "A", video(), 10).status == 200 && d.card(1, 10) == null, "a newer request closes the old card");

        tv = new Tests263.Tv();
        d = new PtvDesk(tv);
        d.submit("a", "A", video(), 0);
        check(d.storeUp(1, 10) && d.withdraw("b", 20).json.contains("none") && d.storeUp(1, 30), "the store hint is that phone's");
        check(Tests263.json(d.withdraw("a", 40).json).getInt("id") == 0 && !d.storeUp(1, 40), "and it can take it back");
        d.submit("a", "A", video(), 100);
        d.status("a", tv.all, 200);
        check(!d.storeUp(2, 200 + PtvDesk.GONE_MS), "a gone phone takes its hint along");
        check(d.status("a", tv.all, 300).contains("\"can\":[\"cancel\",\"stop\"]"), "the TV says what it can");
    }

    private static PtvList.Found found(String pkg) { return new PtvList.Found(pkg, pkg + ".Main", pkg, true); }

    private static void sites() throws Exception {
        section("2.67 play on TV: the apps for a YouTube link");
        PtvWire.Site s = PtvWire.site(PtvWire.url("https://youtu.be/dQw4w9WgXcQ"), 0);
        List<PtvList.App> l = PtvList.site(Arrays.asList(found("org.smarttube.stable"), found("web.browser"), found("z.other"), found(PtvList.MX),
                found("com.google.android.youtube.tv"), found("org.smarttube.stable")), new HashSet<>(Arrays.asList("web.browser")),
                "com.nokoding.deck", s.packages, s.names);
        StringBuilder names = new StringBuilder();
        for (PtvList.App a : l) names.append(a.name).append('|');
        check(names.toString().equals("YouTube|SmartTube|z.other|"), "known first, no browser, no video player: " + names);
        check(Arrays.asList(s.packages).containsAll(Arrays.asList("org.smarttube.stable", "org.smarttube.beta", "app.smarttube.fdroid"))
                && s.packages.length == s.names.length, "SmartTube by its ids");

        Tests263.Tv tv = new Tests263.Tv(PtvList.VLC);
        tv.smart = true;
        PtvDesk d = new PtvDesk(tv);
        PtvWire.Item yt = Tests263.item("", "");
        yt.site = s;
        PackRoutes.Reply r = d.submit("a", "A", yt, 0);
        check(r.status == 202 && d.card(1, 0).list.size() == 2, "two apps: asked");
        d.pick(1, "st", new Object(), 10);
        check(tv.siteChosen.equals("st") && tv.chosen.isEmpty() && tv.log.contains("open:st"), "remembered apart from the player");
        check(Tests263.json(d.submit("a", "A", yt, 20).json).getString("player").equals("SmartTube"), "then it just opens");
        tv.siteChosen = PtvDesk.ASK_EVERY;
        d.submit("a", "A", yt, 30);
        d.pick(3, "yt", new Object(), 40);
        check(tv.siteChosen.equals(PtvDesk.ASK_EVERY), "ask every time stays");
    }

    /** A TV for STOP: one player with a session or without. */
    private static final class Box implements PtvStop.Tv {
        int session = PtvStop.PLAYING;
        String front = "player", did = "";
        boolean obeys = true, pauseObeys, adb = true, sound;

        @Override public int session(String pkg) { return session; }
        @Override public void tell(String pkg, boolean stop) {
            did += stop ? "stop " : "pause ";
            if (stop ? obeys : pauseObeys) session = PtvStop.QUIET;
        }
        @Override public String front() { return front; }
        @Override public boolean home() { did += "home "; front = "deck"; return true; }
        @Override public boolean sound() { return sound; }
        @Override public boolean forceStop(String pkg) {
            if (!adb) return false;
            did += "kill:" + pkg + " ";
            return true;
        }
        @Override public void sleep(long ms) {}
    }

    private static boolean is(PtvStop.Result r, String state, String how) { return r.state.equals(state) && r.how.equals(how); }

    private static void stop() {
        section("2.67 play on TV: STOP");
        Box b = new Box();
        check(is(PtvStop.run("player", b), "stopped", "left") && b.did.equals("stop home "), "the player's stop, then out of it, no kill: " + b.did);
        b = new Box();
        b.front = "other";
        b.session = PtvStop.QUIET;
        check(is(PtvStop.run("player", b), "nothing", "") && b.did.isEmpty(), "another app is in front and it is quiet: nothing is touched");
        b = new Box();
        b.front = "game";
        check(is(PtvStop.run("player", b), "stopped", "session") && b.did.equals("stop "), "playing behind a game: told to stop, the game stays");
        b = new Box();
        b.obeys = false;
        b.pauseObeys = true;
        check(is(PtvStop.run("player", b), "stopped", "left") && b.did.equals("stop pause home "), "pause when stop is ignored");
        b = new Box();
        b.obeys = false;
        check(is(PtvStop.run("player", b), "stopped", "closed") && b.did.endsWith("home kill:player "), "ignores both: closed");
        b = new Box();
        b.session = PtvStop.NONE;
        check(is(PtvStop.run("player", b), "stopped", "closed"), "no session to ask: closed");
        b = new Box();
        b.session = PtvStop.UNKNOWN;
        b.adb = false;
        check(is(PtvStop.run("player", b), "stopped", "left"), "no sessions, no adb: left and silent");
        b = new Box();
        b.obeys = false;
        b.adb = false;
        check(is(PtvStop.run("player", b), "still", ""), "cannot be stopped: says so");
        b = new Box();
        b.session = PtvStop.NONE;
        b.front = "deck";
        check(is(PtvStop.run("player", b), "nothing", ""), "closed already");
    }

    private static void focus() {
        section("2.67 mouse and keyboard: a text field on the TV");
        final StringBuilder said = new StringBuilder();
        final boolean[] still = {false};
        VmkFocus f = new VmkFocus(new VmkFocus.Out() {
            @Override public void focus(boolean on, int kind) { said.append(on ? "on" + kind : "off").append(' '); }
            @Override public void later(long ms) {}
            @Override public boolean still() { return still[0]; }
        });
        f.otherFocused(0);
        f.window(0);
        check(said.length() == 0, "nothing was focused, nothing to say");
        f.fieldFocused("app", VmkFocus.SEARCH);
        f.fieldFocused("app", VmkFocus.SEARCH);
        check(said.toString().equals("on4 "), "told once");
        f.otherFocused(100);
        f.due(100 + VmkFocus.LOST_MS - 1);
        check(said.toString().equals("on4 "), "lost waits");
        f.fieldFocused("app", VmkFocus.SEARCH);
        f.due(5_000);
        check(said.toString().equals("on4 "), "back in time: nothing");
        still[0] = true;
        f.window(6_000);
        f.due(10_000);
        check(said.toString().equals("on4 "), "the field still has the focus");
        still[0] = false;
        f.keyboard(20_000);
        f.window(20_100);
        f.due(20_100 + VmkFocus.LOST_MS);
        check(said.toString().equals("on4 "), "not right after the phone's keyboard came");
        f.due(20_000 + VmkFocus.KEYBOARD_MS);
        check(said.toString().equals("on4 off "), "then lost");
        check(VmkFocus.field("android.widget.EditText") && !VmkFocus.field("android.widget.Button") && !VmkFocus.field(null), "field classes");
        check(VmkFocus.kind(1, false, null) == VmkFocus.TEXT && VmkFocus.kind(2, false, null) == VmkFocus.NUMBER
                && VmkFocus.kind(0x11, false, null) == VmkFocus.WEB && VmkFocus.kind(0x81, false, null) == VmkFocus.PASSWORD
                && VmkFocus.kind(0x12, false, null) == VmkFocus.PASSWORD && VmkFocus.kind(1, true, null) == VmkFocus.PASSWORD
                && VmkFocus.kind(1, false, "Search movies") == VmkFocus.SEARCH && VmkFocus.kind(0, false, null) == VmkFocus.UNKNOWN, "kinds");
    }
}
