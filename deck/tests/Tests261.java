package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** 2.61: Apple's alert bytes, cut up the way a phone sends them, and the steps of the IPHONE ALERTS TEST. */
final class Tests261 {
    private Tests261() {}

    static void run() {
        wire();
        steps();
        guards();
    }

    private static void attr(ByteArrayOutputStream o, int id, String v) {
        byte[] b = v.getBytes(StandardCharsets.UTF_8);
        o.write(id);
        o.write(b.length & 255);
        o.write(b.length >> 8);
        o.write(b, 0, b.length);
    }

    private static byte[] note(int uid, String app, String title, String text) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0);
        for (int i = 0; i < 4; i++) o.write(uid >> (8 * i));
        attr(o, 0, app);
        attr(o, 1, title);
        attr(o, 3, text);
        return o.toByteArray();
    }

    private static void wire() {
        section("2.61 iPhone alerts: Apple's bytes");
        AncsWire.Event e = AncsWire.event(new byte[]{0, 0x1C, 4, 1, (byte) 0xF0, 2, 0, (byte) 0x80});
        check(e != null && e.kind == AncsWire.ADDED && e.category == 4 && e.existing() && e.uid == 0x800002F0, "an event, its flags and a number above 2 billion");
        check(AncsWire.event(new byte[7]) == null && AncsWire.event(null) == null && AncsWire.event(new byte[]{9, 0, 0, 0, 0, 0, 0, 0}) == null, "anything else is no event");
        check(Arrays.equals(AncsWire.ask(0x800002F0), new byte[]{0, (byte) 0xF0, 2, 0, (byte) 0x80, 0, 1, 64, 0, 3, 0, 1}), "the question: app, 64 of the title, 256 of the text");
        check(Arrays.equals(AncsWire.askName("a.b"), new byte[]{1, 'a', '.', 'b', 0, 0}), "the question for an app's name");

        String text = "Gl\u00fcckwunsch \ud83c\udf89 bis sp\u00e4ter";
        byte[] all = note(7, "com.hammerandchisel.discord", "Mia", text);
        boolean every = true;
        for (int size = 1; size <= all.length; size++) {
            AncsWire.Joiner j = new AncsWire.Joiner();
            AncsWire.Answer a = null;
            for (int at = 0; at < all.length; at += size) {
                every &= a == null;   // not before the last part
                a = j.add(Arrays.copyOfRange(all, at, Math.min(all.length, at + size)));
            }
            every &= a != null && !a.name && a.uid == 7 && a.app.equals("com.hammerandchisel.discord") && a.title.equals("Mia") && a.message.equals(text);
        }
        check(every, "put together from parts of any size, also cut inside a letter");

        AncsWire.Joiner j = new AncsWire.Joiner();
        AncsWire.Answer a = j.add(note(1, "x", "", ""));
        check(a != null && a.title.isEmpty() && a.message.isEmpty(), "an alert without words");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(1);
        o.write('x');
        o.write(0);
        check(j.add(o.toByteArray()) == null, "half a name");
        o.reset();
        attr(o, 0, "Discord");
        a = j.add(o.toByteArray());
        check(a != null && a.name && a.app.equals("x") && a.title.equals("Discord"), "the name of an app");
        check(j.add(new byte[]{9, 9}) == null && j.add(note(2, "y", "t", "m")) != null, "rubbish is thrown away and the next answer reads");
        boolean safe = true;
        for (int i = 0; i < 300; i++) safe &= j.add(new byte[]{0, 1, 0, 0, 0, 0, (byte) 0xFF, (byte) 0xFF, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12}) == null;
        check(safe, "an answer that never ends does not grow for ever");
    }

    private static void steps() {
        section("2.61 iPhone alerts: the steps");
        AncsTest t = new AncsTest();
        check(t.step() == AncsTest.PAIR && t.summary().equals("NOT PAIRED WITH THE TV"), "starts with pairing");
        t.fail(AncsTest.PAIR_NO);
        check(t.stuck() && t.summary().endsWith("CODE 1"), "pairing failed: OK tries again");
        t.restart();
        t.reached(AncsTest.CONNECT);
        check(!t.stuck() && t.done(AncsTest.PAIR) && !t.done(AncsTest.CONNECT), "paired");
        check(!AncsTest.classic(0) && !AncsTest.classic(1) && AncsTest.classic(2), "twice like a watch, then the classic kind");
        t.connected(false);
        t.fail(AncsTest.SERVICE_NO);
        check(!t.stuck() && t.summary().equals("NOT FOUND: APPLE'S ALERT SERVICE, OVER BLUETOOTH LE, CODE 3"), "no service: reads as a failure and says the link");
        t.services(true);
        t.fail(AncsTest.ALLOW_NO);
        check(t.trouble() == AncsTest.ALLOW_NO && !t.stuck(), "not allowed yet");
        t.reached(AncsTest.ALERT);
        check(t.trouble() == AncsTest.NONE, "waits for an alert");
        t.alert();
        check(t.step() == AncsTest.DONE && t.done(AncsTest.ALERT) && t.summary().equals("WORKS OVER BLUETOOTH LE, 1 ALERT, MUSIC INFO TOO"), "works: " + t.summary());
        t.lost();
        check(t.step() == AncsTest.CONNECT && !t.stuck(), "a broken link comes back by itself");
        t.connected(true);
        t.services(false);
        t.alert();
        check(t.summary().equals("WORKS OVER CLASSIC BLUETOOTH, 2 ALERTS, LINK BROKE 1 TIME, NO MUSIC INFO"), t.summary());
        t.restart();
        check(t.alerts() == 0 && t.step() == AncsTest.PAIR, "from the start");
        check(AncsTest.maybePhone(0x200, "Phone") && AncsTest.maybePhone(0x100, "Tab") && AncsTest.maybePhone(0, "Sam's iPad"), "phones, tablets and anything called iPad");
        check(!AncsTest.maybePhone(0x500, "Wireless Controller") && !AncsTest.maybePhone(0x400, "Speaker") && !AncsTest.maybePhone(0x200, " ") && !AncsTest.maybePhone(0x200, null), "no controllers, no speakers, nothing without a name");
    }

    private static void guards() {
        section("2.61 iPhone alerts: what stays private");
        String mf = Tests247Notes.source("../../../../AndroidManifest.xml"), build = Tests247Notes.source("../../../../tools/build.sh");
        String link = Tests247Notes.source("AncsLink.java"), screen = Tests247Notes.source("AncsTestActivity.java");
        if (mf == null || build == null || link == null || screen == null) return;
        String pub = mf.replaceAll("(?s)<!-- VISOR_NET:BEGIN.*?VISOR_NET:END", "");
        check(mf.contains("BLUETOOTH_ADVERTISE") && !pub.contains("BLUETOOTH") && !pub.contains("AncsTestActivity") && build.contains("! -name 'Ancs*.java'"), "not in the public build");
        check(!link.contains("Log.") && !link.contains("SharedPreferences") && !link.contains("LinkLog"), "the link writes nothing down");
        check(screen.indexOf("LinkLog.get") == screen.lastIndexOf("LinkLog.get") && screen.contains("+ s);") && screen.contains("String s = link.test.summary()"), "only the summary is logged");
        check(link.contains("cancelDiscovery") && link.contains("stopAdvertising") && link.contains("server.close()") && link.contains("unregisterReceiver"), "everything is given back");
        check(Arrays.asList(SetupMap.rows(SetupMap.PHONE_TESTS)).contains("IPHONE ALERTS TEST"), "the Setup row");
    }
}
