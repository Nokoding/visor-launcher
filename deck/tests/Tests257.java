package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 2.57 the SPOTIFY name, the Material Symbols and their reader, the knock's timing, the signed out tile's words. */
final class Tests257 {
    private Tests257() {}

    static void run() throws IOException {
        icons();
        reader();
        knock();
        words();
        versions();
        updates();
        guards();
    }

    /** Collects what the reader draws. */
    private static final class Trace implements MsIcon.Sink {
        final List<float[]> ends = new ArrayList<>();
        float minX = 1e9f, maxX = -1e9f, minY = 1e9f, maxY = -1e9f;
        int subpaths, closed;
        boolean open;

        private void see(float x, float y) {
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }

        private void end(float x, float y) {
            see(x, y);
            ends.add(new float[]{x, y});
        }

        @Override public void move(float x, float y) { subpaths++; open = true; end(x, y); }
        @Override public void line(float x, float y) { end(x, y); }
        @Override public void cubic(float a, float b, float c, float d, float x, float y) { see(a, b); see(c, d); end(x, y); }
        @Override public void close() { if (open) closed++; open = false; }
    }

    private static Trace read(String d) {
        Trace t = new Trace();
        MsIcon.read(d, t);
        return t;
    }

    private static boolean at(float[] p, float x, float y) { return Math.abs(p[0] - x) < 0.01f && Math.abs(p[1] - y) < 0.01f; }

    private static void icons() {
        section("2.57 every icon reads, stays in its box and closes");
        float[][] first = {{780, -481}, {360, -360}, {440, -360}, {681, -188}, {320, -258}, {615, -200}, {220, -270}, {680, -270}, {408, -453.92f}, {286.5f, -163.5f}, {140, -200}, {70, -120}, {260, -40}, {700, -80}};
        for (int i = 0; i < MsIcon.PATHS.length; i++) {
            Trace t = read(MsIcon.PATHS[i]);
            check(t.minX >= 0 && t.maxX <= 960 && t.minY >= -960 && t.maxY <= 0, "icon " + i + " stays in its box");
            check(t.subpaths > 0 && t.closed == t.subpaths && !t.open, "icon " + i + " closes every part");
            check(at(t.ends.get(0), first[i][0], first[i][1]), "icon " + i + " starts where the file says");
        }
        check(read(MsIcon.PATHS[MsIcon.PAUSE]).subpaths == 2 && read(MsIcon.PATHS[MsIcon.PLAY]).subpaths == 1, "two bars, one triangle");
        Trace up = read(MsIcon.PATHS[MsIcon.VOLUME_UP]), down = read(MsIcon.PATHS[MsIcon.VOLUME_DOWN]);
        boolean body = false;
        for (float[] p : up.ends) body |= at(p, 280, -360);
        check(body && at(down.ends.get(0), 280 - MsIcon.shift(MsIcon.VOLUME_DOWN), -360), "the speaker body does not shift between levels");
        check(MsIcon.forVolume(-1) == MsIcon.VOLUME_OFF && MsIcon.forVolume(0) == MsIcon.VOLUME_OFF, "0 and unknown are off");
        check(MsIcon.forVolume(1) == MsIcon.VOLUME_DOWN && MsIcon.forVolume(33) == MsIcon.VOLUME_DOWN, "1 to 33 is low");
        check(MsIcon.forVolume(34) == MsIcon.VOLUME_UP && MsIcon.forVolume(100) == MsIcon.VOLUME_UP, "above that is up");
    }

    private static void reader() {
        section("2.57 the path reader");
        Trace t = read("M0-13 8.5-21.5l.5.5H10v5z");
        check(t.ends.size() == 5 && at(t.ends.get(1), 8.5f, -21.5f) && at(t.ends.get(2), 9f, -21f) && at(t.ends.get(3), 10, -21) && at(t.ends.get(4), 10, -16), "compact numbers");
        Trace q = read("M0 0Q30 30 60 0T120 0z l1 1");
        check(at(q.ends.get(1), 60, 0) && at(q.ends.get(2), 120, 0) && q.minY == -20 && q.maxY == 20, "quadratics become cubics, T mirrors");
        check(at(q.ends.get(3), 1, 1), "after Z a relative step starts from the subpath's start");
        Trace c = read("m10 10c1 1 2 2 3 3C20 20 30 30 40 40q0 0 1 1t1 1h-2V0Z");
        check(at(c.ends.get(1), 13, 13) && at(c.ends.get(2), 40, 40) && at(c.ends.get(4), 42, 42) && at(c.ends.get(6), 40, 0), "both cases");
        for (String bad : new String[]{"M0 0A1 1 0 0 1 2 2", "5 5", "M0 0z3 3", "M0"}) {
            boolean threw = false;
            try {
                read(bad);
            } catch (RuntimeException e) {
                threw = true;
            }
            check(threw, "refused: " + bad);
        }
    }

    private static void knock() throws IOException {
        section("2.57 knock timing, stop on answer, give up");
        InetAddress lan = InetAddress.getByAddress(new byte[]{(byte) 192, (byte) 168, 1, 7});
        InetAddress far = InetAddress.getByAddress(new byte[]{8, 8, 8, 8});
        check(!NoteLink.privateAddress(InetAddress.getLoopbackAddress().getAddress()), "the real rule refuses 127.0.0.1");
        Knock k = new Knock(NoteLink::privateAddress);
        k.seen("far", far);
        check(!k.known("far"), "a public address is never kept");
        k.seen("a", lan);
        k.press(true, "a", "Pixel", 0);
        check(k.state(0) == Knock.CHECK && k.phone().equals("Pixel") && k.due(0).size() == 1, "OK knocks at once");
        check(k.due(1499).isEmpty() && k.nextIn(1499) == 1 && k.due(1500).size() == 1, "and again every 1.5 s");
        int sent = 2;
        for (long t = 1600; t < 130_000; t += 100) sent += k.due(t).size();
        check(sent == 40 && k.nextIn(130_000) == -1, "for 60 s at most: " + sent);
        check(k.state(9999) == Knock.CHECK && k.state(10_000) == Knock.NO_ANSWER && k.state(119_999) == Knock.NO_ANSWER && k.state(120_000) == Knock.IDLE, "the words over time, the ask expires after 2 minutes");
        check(!k.take("a", true, 120_000), "an expired ask is not handed out");

        k.press(true, "a", "Pixel", 200_000);
        k.due(200_000);
        check(!k.take("b", true, 200_100), "another phone does not get it");
        check(!k.take("a", false, 200_200) && k.nextIn(200_200) == -1 && k.state(200_200) == Knock.CHECK, "an old phone asking stops the knock and takes nothing");
        check(k.take("a", true, 200_300) && k.state(200_300) == Knock.FINISH, "the phone asks: it gets it");
        check(!k.take("a", true, 200_400), "once");
        k.press(true, "a", "Pixel", 201_000);
        check(k.state(201_000) == Knock.CHECK && k.due(201_000).size() == 1 && k.take("a", true, 201_100), "OK again starts over");
        k.clear();
        check(k.state(201_200) == Knock.IDLE && k.nextIn(201_200) == -1, "signed in: forgotten");
        k.press(true, null, "", 0);
        check(k.state(5) == Knock.PAIR_FIRST && k.nextIn(5) == -1, "no phone");
        k.press(false, "a", "Pixel", 0);
        check(k.state(5) == Knock.LINK_OFF && k.nextIn(5) == -1 && !k.take("a", true, 6), "link off: nothing is sent or handed out");

        Knock r = new Knock(NoteLink::privateAddress);
        r.seen("a", lan);
        r.waits("a", 0);
        check(r.due(0).isEmpty() && r.due(1999).isEmpty() && r.due(2000).size() == 1, "a waiting reply knocks only if the phone has not asked for 2 s");
        int n = 1;
        for (long t = 2100; t < 40_000; t += 100) n += r.due(t).size();
        check(n == 6 && r.nextIn(40_000) == -1, "10 s at most for one item: " + n);
        r.waits("a", 50_000);
        r.take("a", true, 50_500);
        check(r.due(52_000).isEmpty(), "a poll in time: no knock");
        r.waits("never-seen", 60_000);
        check(r.due(62_000).isEmpty(), "no address, nothing sent");
    }

    private static SpotCore.View signedOut(boolean revoked) {
        SpotCore.View v = new SpotCore.View();
        v.revoked = revoked;
        return v;
    }

    private static void words() {
        section("2.57 every text of the signed out tile");
        SpotCore.View out = signedOut(false);
        SpotFace f = SpotFace.of(out, 0);
        check(SpotFace.NAME.equals("SPOTIFY") && f.title.equals("NOT SIGNED IN") && f.artist.equals("PRESS OK TO SIGN IN ON YOUR PHONE") && !f.controls, "not signed in");
        f = SpotFace.of(signedOut(true), 0);
        check(f.title.equals("SPOTIFY SIGNED THIS TV OUT") && f.artist.equals("PRESS OK TO SIGN IN ON YOUR PHONE") && f.line.startsWith("SIGNED OUT BY SPOTIFY"), "signed out by Spotify");
        f = SpotFace.of(out, 0, Knock.CHECK, "Pixel");
        check(f.title.equals("CHECK YOUR PHONE") && f.artist.equals("Pixel"), "check your phone, by name");
        check(SpotFace.of(out, 0, Knock.FINISH, "Pixel").title.equals("FINISH ON YOUR PHONE"), "finish");
        f = SpotFace.of(out, 0, Knock.NO_ANSWER, "Pixel");
        check(f.artist.equals("OPEN VISOR LINK ON YOUR PHONE AND TAP SPOTIFY") && f.line.equals(f.artist), "no answer");
        f = SpotFace.of(out, 0, Knock.PAIR_FIRST, "");
        check(f.line.equals("PAIR YOUR PHONE FIRST. SETUP → SYSTEM → PHONE LINK"), "pair first");
        f = SpotFace.of(out, 0, Knock.LINK_OFF, "");
        check(f.line.startsWith("PHONE LINK IS OFF. TURN IT ON"), "link off");
    }

    private static void versions() throws IOException {
        section("2.57 an old Visor Link is named, with what it needs");
        InetAddress lan = InetAddress.getByAddress(new byte[]{10, 0, 0, 2});
        Knock k = new Knock(NoteLink::privateAddress);
        k.seen("a", lan);
        check(k.state(0, "a") == Knock.IDLE, "not heard from: not called old");
        k.version("a", null);
        check(k.state(0, "a") == Knock.OLD_LINK && k.versionOf("a").isEmpty(), "no header means older than 1.9");
        for (String bad : new String[]{"1.9x", "1234567890123", "", "1.9\n"}) {
            k.version("a", bad);
            check(k.versionOf("a").isEmpty(), "refused header");
        }
        k.version("a", "1.5.1");
        k.press(true, "a", "Pixel", 0);
        check(k.state(5, "a") == Knock.OLD_LINK && k.due(0).size() == 1, "old: says so, still knocks");
        k.version("a", "1.9");
        check(k.state(100, "a") == Knock.CHECK && k.take("a", true, 200) && k.state(300, "a") == Knock.FINISH, "updated: the ask goes through");
        SpotFace f = SpotFace.of(signedOut(false), 0, Knock.OLD_LINK, "Pixel", "1.5.1");
        check(f.title.equals("UPDATE VISOR LINK ON YOUR PHONE") && f.artist.equals("IT HAS 1.5.1, IT NEEDS 1.9"), "both versions");
        check(SpotFace.of(signedOut(false), 0, Knock.OLD_LINK, "", "").artist.equals("IT HAS AN OLDER ONE, IT NEEDS 1.9"), "none sent");
        check(VoiceReply.updateLink("1.2").equals("VISOR LINK NEEDS 1.3, YOU HAVE 1.2") && VoiceReply.updateLink("1.9").equals(VoiceReply.UPDATE_LINK), "reply line");
    }

    private static void updates() {
        section("2.57 installed and new are never mixed up");
        long now = 100_000_000L, ok = now - 3 * 3_600_000L;
        String s = UpdateText.status(true, UpdateText.IDLE, 0, "2.57", "2.57", UpdateText.UP_TO_DATE, ok, ok, now, 0, "");
        check(s.equals("INSTALLED: VISOR 2.57.  VISOR IS UP TO DATE.   LAST CHECK 3 H AGO."), "up to date: " + s);
        s = UpdateText.status(true, UpdateText.READY, 0, "2.57", "2.60", "", ok, ok, now, 3_600_000, "NEW: A");
        check(s.startsWith("INSTALLED: VISOR 2.57.  NEW: VISOR 2.60, 3.6 MB. NEW: A") && s.contains("READY TO INSTALL") && !s.contains("UP TO DATE"), "newer: " + s);
        s = UpdateText.status(true, UpdateText.DOWNLOADING, 42, "2.57", "2.58", "", ok, ok, now, 0, "");
        check(s.contains("DOWNLOADING 42%") && s.indexOf("INSTALLED") < s.indexOf("2.58"), "downloading");
        s = UpdateText.status(true, UpdateText.IDLE, 0, "2.57", "", "", 0, 0, now, 0, "");
        check(s.contains("NOT CHECKED YET") && !s.contains("UP TO DATE"), "never checked");
        s = UpdateText.status(true, UpdateText.IDLE, 0, "2.57", "", "NO INTERNET.", ok, ok + 5, now, 0, "");
        check(s.contains("LAST CHECK FAILED") && !s.contains("UP TO DATE"), "check failed: " + s);
        check(UpdateText.status(true, UpdateText.IDLE, 0, "2.57", "2.56", "", ok, ok, now, 0, "").contains("UP TO DATE"), "installed newer than the newest release");
        check(UpdatePing.text("2.58", "2.57").equals("VISOR 2.58 IS OUT. YOU HAVE 2.57. OK OPENS UPDATES"), "the note names both");
        check(UpdateNote.card("p", "2.58", "2.57", 0).text.equals("VISOR 2.58 IS READY TO INSTALL. YOU HAVE 2.57. OK INSTALLS IT."), "the card too");
        check(UpdateText.news("Visor 2.58. 3 bytes.\n\nNew:\n- **One**\n\nSHA-256: x").equals("NEW: ONE"), "what is new");
    }

    private static final Pattern STRING = Pattern.compile("\"(?:[^\"\\\\\n]|\\\\.)*\"");

    private static void guards() throws IOException {
        section("2.57 guards");
        File src = new File(System.getProperty("deck.src"));
        boolean named = false, sockets = false;
        for (File f : src.listFiles()) {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            Matcher m = STRING.matcher(s);
            while (m.find()) named |= m.group().toUpperCase(java.util.Locale.ROOT).contains("PC SPOTIFY");
            // only Knock* (left out of the public build) may hold the knock's socket or name its classes
            if (!f.getName().startsWith("Knock") && !f.getName().startsWith("Spot")) {
                sockets |= Pattern.compile("\\bKnockServe\\.|\\bnew KnockServe|\\bKnock\\.[a-zA-Z]").matcher(s).find();
            }
        }
        check(!named, "no PC SPOTIFY in any text of Visor");
        check(!sockets, "the public build's classes never name the knock's classes");
        String build = new String(Files.readAllBytes(new File(src, "../../../../tools/build.sh").toPath()), StandardCharsets.UTF_8);
        check(build.contains("! -name 'Knock*.java'"), "VISOR_NET=0 leaves the knock out");
    }
}
