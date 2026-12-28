package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** 2.54: phone music, the TV side. Nothing here ran on a TV. */
final class Tests254 {
    private Tests254() {}

    static void run() throws IOException {
        wire();
        which();
        stale();
        gone();
        two();
        cover();
        keys();
        guards();
    }

    static String body(long session, long seq, boolean playing, int song, String title, long pos) {
        return "{\"v\":1,\"s\":" + session + ",\"n\":" + seq + ",\"on\":true,\"song\":" + song + ",\"playing\":" + playing
                + ",\"art\":true,\"title\":\"" + title + "\",\"artist\":\"a\",\"album\":\"b\",\"dur\":200000,\"pos\":" + pos + ",\"speed\":1}";
    }

    private static PhoneMusicWire.State state(long session, long seq, boolean playing) {
        return PhoneMusicWire.parse(body(session, seq, playing, 1, "t", 1000));
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(s);
        return b.toString();
    }

    private static void wire() {
        section("2.54 what the phone sends is untrusted");
        PhoneMusicWire.State s = PhoneMusicWire.parse(body(5, 1, true, 3, "Song", 999999999));
        check(s != null && s.song == 3 && s.playing && s.title.equals("Song") && s.posMs == 200000, "a report, the position held inside the length");
        check(PhoneMusicWire.parse(null) == null && PhoneMusicWire.parse("") == null && PhoneMusicWire.parse("[1]") == null && PhoneMusicWire.parse("{\"v\":1") == null, "broken input");
        check(PhoneMusicWire.parse(body(5, 1, true, 3, repeat("x", PhoneMusicWire.BODY_MAX), 0)) == null, "over the size limit");
        check(PhoneMusicWire.parse(repeat("[", PhoneMusicWire.BODY_MAX)) == null, "deeply nested");
        check(PhoneMusicWire.parse("{\"v\":2,\"s\":1,\"n\":1,\"on\":true}") == null && PhoneMusicWire.parse("{\"v\":1,\"s\":1,\"n\":1,\"on\":\"yes\"}") == null, "wrong version or type");
        check(PhoneMusicWire.parse("{\"v\":1,\"s\":1,\"n\":1,\"on\":true,\"song\":-1,\"playing\":true}") == null, "a bad song number");
        s = PhoneMusicWire.parse(body(5, 1, true, 3, repeat("y", 900), -40));
        check(s != null && s.title.length() == PhoneMusicWire.TEXT_MAX && s.posMs == 0, "long text is cut, a negative position is 0");
        s = PhoneMusicWire.parse(body(5, 1, true, 3, "a\\u0000b\\n\\u202ec", 0));
        check(s != null && s.title.equals("a b  c"), "control characters and direction marks go");
        s = PhoneMusicWire.parse("{\"v\":1,\"s\":1,\"n\":1,\"on\":true,\"song\":1,\"playing\":true,\"title\":7,\"speed\":1e99,\"dur\":1e30}");
        check(s != null && s.title.isEmpty() && s.speed == 1f && s.durMs == PhoneMusicWire.TIME_MAX, "wrong types and wild numbers");
        check(PhoneMusicWire.picture(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0}) && !PhoneMusicWire.picture("<svg></svg>".getBytes(StandardCharsets.UTF_8)) && !PhoneMusicWire.picture(null), "only JPEG and PNG");
    }

    private static void which() {
        section("2.54 which source is shown");
        MusicPick p = new MusicPick();
        p.update("phone", MusicPick.SRC_PHONE, true, 9000, 0);
        p.update("air", MusicPick.SRC_AIRPLAY, true, 1000, 0);
        check(p.pick(9000).id.equals("air"), "AirPlay comes before the phone, however late the phone started");
        p.update("tv", MusicPick.SRC_SESSION, true, 500, 0);
        check(p.pick(9000).id.equals("tv"), "music on the TV comes first");
        p.update("tv", MusicPick.SRC_SESSION, false, 9500, 0);
        p.update("air", MusicPick.SRC_AIRPLAY, false, 9600, 0);
        check(p.pick(9700).id.equals("phone"), "a playing phone comes before anything paused");
        check(!p.pick(9700, true).id.equals("phone"), "a cast keeps the phone away");
        p.drop("phone");
        check(p.get("phone") == null && p.pick(9700).id.equals("air"), "switched off leaves at once");
    }

    private static void stale() {
        section("2.54 stale and out of order");
        PhoneMusicBook b = new PhoneMusicBook();
        check(b.update("a", "Pixel", state(100, 5, true), 1000), "the first report");
        check(!b.update("a", "Pixel", state(100, 4, false), 1100) && !b.update("a", "Pixel", state(100, 5, false), 1100) && b.get("a").playing, "an older or repeated number is dropped");
        check(!b.update("a", "Pixel", state(99, 50, false), 1200) && b.get("a").playing, "a report of an earlier start of the app is dropped");
        check(b.update("a", "Pixel", state(101, 1, false), 1300) && !b.get("a").playing, "a new start begins again");
        check(b.update("a", "Pixel", state(50, 1, true), 1300 + PhoneMusicBook.LOST_MS), "after a quiet time an earlier clock is believed");
    }

    private static void gone() {
        section("2.54 a phone that disappears");
        PhoneMusicBook b = new PhoneMusicBook();
        b.update("a", "Pixel", state(1, 1, true), 1000);
        check(!b.expire(1000 + PhoneMusicBook.LOST_MS) && b.get("a").playing, "still there");
        b.seen("a", 20000);
        check(!b.expire(1000 + PhoneMusicBook.LOST_MS + 1), "a key request counts as being there");
        check(b.expire(20001 + PhoneMusicBook.LOST_MS) && !b.get("a").playing, "silent: it stops playing");
        check(b.get("a").posMs == 1000 + 19000, "and stands where it was last heard from");
        check(b.winner(20001 + PhoneMusicBook.LOST_MS) != null, "it stays like a pause");
        b.expire(20000 + 2 * (PhoneMusicBook.LOST_MS + MusicPick.KEEP_MS));
        check(b.size() == 0 && b.winner(10_000_000) == null, "and then goes");
        b.update("a", "Pixel", state(1, 2, true), 1000);
        b.update("a", "Pixel", PhoneMusicWire.parse("{\"v\":1,\"s\":1,\"n\":3,\"on\":false,\"drop\":true}"), 2000);
        check(b.size() == 0, "switched off on the phone: gone at once");
        b.update("a", "Pixel", state(2, 1, true), 3000);
        b.update("a", "Pixel", PhoneMusicWire.parse("{\"v\":1,\"s\":2,\"n\":2,\"on\":false}"), 4000);
        check(b.winner(4000) != null && !b.winner(4000).playing, "a player that closed stays like a pause");
    }

    private static void two() {
        section("2.54 two phones");
        PhoneMusicBook b = new PhoneMusicBook();
        b.update("a", "A", state(1, 1, true), 1000);
        b.update("b", "B", state(1, 1, true), 2000);
        check(b.winner(2000).id.equals("b"), "the one that started last");
        b.update("a", "A", state(1, 2, true), 3000);
        check(b.winner(3000).id.equals("b"), "a report is not a start");
        b.update("b", "B", state(1, 2, false), 4000);
        check(b.winner(4000).id.equals("a"), "a pause hands over");
        b.remove("a");
        check(b.winner(4000).id.equals("b") && b.size() == 1, "one taken out, the other stays");
        for (int i = 0; i < 10; i++) b.update("p" + i, "x", state(1, 1, true), 5000 + i);
        check(b.size() <= PhoneMusicBook.MAX_PHONES, "never more than a few");
    }

    private static void cover() {
        section("2.54 one cover");
        PhoneMusicBook b = new PhoneMusicBook();
        byte[] one = {1}, two = {2};
        b.update("a", "A", state(1, 1, true), 1000);
        check(b.wantsCover("a", 1000), "asked for once");
        check(!b.cover("a", 1, 99, one, 1000) && !b.cover("a", 2, 1, one, 1000), "a cover of another song or start is left");
        check(b.cover("a", 1, 1, one, 1000) && !b.wantsCover("a", 1000) && b.coverOf(b.get("a")) == one, "kept and not asked again");
        b.update("b", "B", state(1, 1, true), 2000);
        check(b.wantsCover("b", 2000) && !b.wantsCover("a", 2000) && !b.cover("a", 1, 1, one, 2000), "only the shown phone is asked and believed");
        check(b.cover("b", 1, 1, two, 2000) && b.coverOf(b.get("a")) == null, "there is one cover, never two");
        b.update("b", "B", state(1, 2, false), 3000);
        check(b.wantsCover("a", 3000), "the other one is shown again and sends it again");
        b.badCover("a", 1);
        check(!b.wantsCover("a", 3000), "a picture that cannot be used is not asked for again");
        check(PhoneMusicBook.stamp(b.get("a")) != 0, "a stamp");
    }

    private static void keys() {
        section("2.54 keys");
        check(MusicGate.forPhone(MusicGate.ACT_VOLUME_KEY, 24) == MusicGate.ACT_VOL_UP && MusicGate.forPhone(MusicGate.ACT_VOLUME_KEY, 25) == MusicGate.ACT_VOL_DOWN, "the volume keys turn the phone");
        check(MusicGate.forPhone(MusicGate.ACT_VOLUME_KEY, 164) == MusicGate.ACT_VOLUME_KEY, "mute stays the TV's");
        check(MusicGate.forPhone(MusicGate.key(89, false), 89) == MusicGate.ACT_BACK && MusicGate.forPhone(MusicGate.key(90, false), 90) == MusicGate.ACT_FWD, "rewind and fast forward seek");
        check(MusicGate.forPhone(MusicGate.key(21, false), 21) == MusicGate.ACT_PREV && MusicGate.stays(MusicGate.ACT_BACK) && MusicGate.stays(MusicGate.ACT_FWD), "Left is still previous");
        check(MusicGate.key(24, false) == MusicGate.ACT_VOLUME_KEY && MusicGate.key(89, false) == MusicGate.ACT_PREV, "with music on the TV the keys are as before");
        PhoneMusicBook b = new PhoneMusicBook();
        b.update("a", "A", state(1, 1, true), 1000);
        b.press("a", PhoneMusicBook.KEY_TOGGLE, 0, 1000);
        for (int i = 0; i < 4; i++) b.press("a", PhoneMusicBook.KEY_VOLUME, 1, 1000);
        check(b.takeKeys("a", 1100).equals("[{\"a\":\"toggle\",\"v\":0},{\"a\":\"volume\",\"v\":4}]"), "volume steps add up");
        check(b.takeKeys("a", 1100).equals("[]"), "each handed out once");
        b.press("a", PhoneMusicBook.KEY_NEXT, 0, 2000);
        check(!b.hasKeys("a", 2001 + PhoneMusicBook.KEY_TTL_MS), "an old key is dropped");
        for (int i = 0; i < 50; i++) b.press("a", PhoneMusicBook.KEY_NEXT, 0, 9000);
        check(b.takeKeys("a", 9000).split("next", -1).length - 1 == PhoneMusicBook.MAX_KEYS, "never more than a few wait");
        b.press("nobody", PhoneMusicBook.KEY_NEXT, 0, 9000);
        check(!b.hasKeys("nobody", 9000), "no such phone");
    }

    private static String read(File f) throws IOException { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    private static void guards() throws IOException {
        section("2.54 guards over the sources");
        File src = new File(System.getProperty("deck.src", ""));
        if (!src.isDirectory()) return;
        String build = read(new File(src, "../../../../tools/build.sh"));
        check(build.contains("! -name 'PhoneMusic*.java'"), "the public build leaves phone music out");
        boolean leak = false;
        for (File f : src.listFiles()) {
            String n = f.getName();
            if (n.startsWith("PhoneMusic")) continue;
            if (read(f).contains("\"/music")) leak = true;
        }
        check(!leak, "no music route is named outside the files the public build leaves out");
        for (String n : new String[]{"PhoneMusicCore", "PhoneMusicServe", "PhoneMusicBook", "PhoneMusicWire"}) {
            String t = read(new File(src, n + ".java"));
            check(!t.contains("LinkLog") && !t.contains("Log.") && !t.contains("FileOutputStream"), n + " writes no log and no file");
        }
        check(NoteHttp.route("POST", "/note").route == NoteHttp.R_NOTE && NoteHttp.route("GET", "/replies").route == NoteHttp.R_REPLIES, "what an old Visor Link asks is as before");
        check(NoteHttp.route("POST", "/music").status == 404, "without the door the receiver has no such route");
    }
}
