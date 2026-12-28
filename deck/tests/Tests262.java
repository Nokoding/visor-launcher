package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 2.62: the phone as mouse and keyboard. Frames, devices, what is held, who may, and the connection itself. */
final class Tests262 {
    private Tests262() {}

    private static final String TOKEN = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    static void run() {
        try {
            wire();
            devices();
            input();
            desk();
            link();
            words();
            guards();
        } catch (Exception e) {
            check(false, "Tests262 " + e);
        }
    }

    private static byte[] hex(String s) {
        byte[] o = new byte[s.length() / 2];
        for (int i = 0; i < o.length; i++) o[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return o;
    }

    private static byte[] key() throws GeneralSecurityException {
        return VmkWire.key(TOKEN, hex("00112233445566778899aabbccddeeff"), hex("a1a2a3a4a5a6a7a8"));
    }

    private static void wire() throws Exception {
        section("2.62 mouse and keyboard: frames (the vectors of the spec)");
        byte[] key = key();
        check(VmkWire.hex(key).equals("3f081644415fea3382183bfc5f85ee645cd4e2e84c5e11d51bcd062780be476e"), "the key");
        VmkWire.Side up = new VmkWire.Side(key, VmkWire.TO_TV), down = new VmkWire.Side(key, VmkWire.TO_PHONE);
        check(VmkWire.hex(up.seal(hex("01000afffd"))).equals("00156e34179f3c71960a301109c3a136a7a8cecf76fbb7"), "phone frame 0");
        check(VmkWire.hex(up.seal(hex("0901"))).equals("0012de51f8c1f07b41fc3a30eda247f42915cd4a"), "phone frame 1");
        check(VmkWire.hex(down.seal(hex("0701020304"))).equals("0015c49285f3b1f6c691c248052b2fd097388fbad838d3"), "TV frame 0");
        check(VmkWire.hex(down.seal(hex("0801"))).equals("0012852d884fb2d37c497096499a560ff6267221"), "TV frame 1");

        String two = "00156e34179f3c71960a301109c3a136a7a8cecf76fbb70012de51f8c1f07b41fc3a30eda247f42915cd4a";
        VmkWire.Side tv = new VmkWire.Side(key, VmkWire.TO_TV);
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(hex(two)));
        check(Arrays.equals(tv.read(in), hex("01000afffd")) && Arrays.equals(tv.read(in), hex("0901")) && tv.read(in) == null, "read back, then the end");
        check(refused(new VmkWire.Side(key, VmkWire.TO_PHONE), two), "the wrong direction does not open");
        check(refused(new VmkWire.Side(key, VmkWire.TO_TV), two.substring(46)), "a frame out of turn does not open");
        check(refused(new VmkWire.Side(key, VmkWire.TO_TV), "0010" + two), "a length of 16 is refused");
        check(refused(new VmkWire.Side(key, VmkWire.TO_TV), "0411"), "a length of 1041 is refused");
        check(new VmkWire.Side(key, 0).seal(new byte[1024]).length == 1042, "1024 bytes of message is the most");
        boolean threw = false;
        try { new VmkWire.Side(key, 0).seal(new byte[1025]); } catch (GeneralSecurityException e) { threw = true; }
        check(threw, "1025 is too much");
    }

    private static boolean refused(VmkWire.Side s, String frames) {
        try {
            s.read(new DataInputStream(new ByteArrayInputStream(hex(frames))));
            return false;
        } catch (GeneralSecurityException | IOException e) {
            return true;
        }
    }

    /** Walks a report descriptor: the input bits of each report id, and whether a letter key (page 7, 4 to 29) is declared. */
    private static int[] walk(byte[] d) {
        int page = 0, size = 0, count = 0, id = 0, min = -1, letters = 0, depth = 0;
        int[] bits = new int[3];
        List<Integer> usages = new ArrayList<>();
        for (int i = 0; i < d.length; ) {
            int head = d[i] & 255, n = head & 3;
            if (n == 3) n = 4;
            int v = 0;
            for (int k = 0; k < n; k++) v |= (d[i + 1 + k] & 255) << (8 * k);
            i += 1 + n;
            switch (head & 0xFC) {
                case 0x04: page = v; break;
                case 0x74: size = v; break;
                case 0x94: count = v; break;
                case 0x84: id = v; break;
                case 0x08: usages.add(v); break;
                case 0x18: min = v; break;
                case 0x28: if (page == 7 && min <= 29 && v >= 4) letters = 1; break;
                case 0x80:
                    bits[id] += size * count;
                    if (page == 7) for (int u : usages) if (u >= 4 && u <= 29) letters = 1;
                    usages.clear();
                    break;
                case 0xA0: depth++; usages.clear(); break;
                case 0xC0: depth--; break;
                default: break;
            }
        }
        return new int[]{bits[0], bits[1], bits[2], letters, depth};
    }

    private static void devices() {
        section("2.62 mouse and keyboard: the devices");
        int[] mouse = walk(VmkHid.MOUSE_DESCRIPTOR), kb = walk(VmkHid.KEYBOARD_DESCRIPTOR), media = walk(VmkHid.MEDIA_DESCRIPTOR);
        check(mouse[0] == 8 * VmkHid.mouse(0, 0, 0, 0, 0).length && mouse[4] == 0, "the mouse report is as long as its descriptor says");
        check(kb[0] == 8 * VmkHid.keyboard(0, new int[0], 0).length && kb[4] == 0, "the keyboard report too");
        check(media[1] == 8 && media[2] == 8 && media[4] == 0, "media: one byte in report 1 and one in report 2");
        check(kb[3] == 1 && mouse[3] == 0 && media[3] == 0, "only the keyboard declares letter keys");
        check(Arrays.equals(VmkHid.mouse(1, 300, -2, -1, 1), hex("012c01feffff01")), "buttons, x and y, wheels");
        check(Arrays.equals(VmkHid.mouse(0, -32768, 0, 0, 0), hex("00018000000000")), "-32768 becomes -32767");
        check(Arrays.equals(VmkHid.keyboard(2, new int[]{4, 5, 6, 7, 8, 9, 10}, 7), hex("0200040506070809")), "six keys at most");

        byte[] c = VmkHid.create(VmkHid.MOUSE);
        check(VmkHid.EVENT_SIZE == 4380, "sizeof(struct uhid_event)");
        check(c.length == 4 + 276 + VmkHid.MOUSE_DESCRIPTOR.length && c[0] == 11 && c[1] == 0, "UHID_CREATE2 and its length");
        check(new String(c, 4, 19, StandardCharsets.US_ASCII).equals("Visor virtual mouse") && c[23] == 0, "the name, at byte 4");
        int at = 4 + 256;
        check((c[at] & 255) == VmkHid.MOUSE_DESCRIPTOR.length && c[at + 1] == 0 && c[at + 2] == 3 && c[at + 3] == 0, "rd_size and bus");
        check(c[at + 4] == 0x09 && c[at + 5] == 0x12 && c[at + 8] == 1, "vendor and product");
        check(Arrays.equals(Arrays.copyOfRange(c, 4 + 276, c.length), VmkHid.MOUSE_DESCRIPTOR), "the descriptor at byte 280");
        check(Arrays.equals(VmkHid.input(new byte[]{5, 6}), hex("0c00000002000506")), "UHID_INPUT2");
        check(Arrays.equals(VmkHid.destroy(), hex("01000000")), "UHID_DESTROY");

        boolean none = true;
        for (String name : VmkHid.NAMES) {
            none &= !TvAdbKeyRule.trusted(true, 5, false, true, name);
            none &= !TvAdbKeyRule.trusted(true, 5, false, true, name + " Consumer Control");
        }
        check(none, "the cards on the TV refuse every one of Visor's own devices, so a phone cannot say yes");
    }

    private static String run(VmkInput in, String message) {
        StringBuilder o = new StringBuilder();
        for (byte[] c : in.apply(hex(message))) o.append(VmkWire.hex(c)).append(' ');
        return o.toString().trim();
    }

    private static String report(int device, byte[] data) { return VmkWire.hex(VmkInput.report(device, data)); }

    private static void input() {
        section("2.62 mouse and keyboard: messages, what is held, scroll rests");
        VmkInput in = new VmkInput();
        check(run(in, "01000afffd").equals(report(0, VmkHid.mouse(0, 10, -3, 0, 0))), "MOVE");
        check(run(in, "020101").equals(report(0, VmkHid.mouse(1, 0, 0, 0, 0))), "left down");
        check(run(in, "0100010000").equals(report(0, VmkHid.mouse(1, 1, 0, 0, 0))), "a move keeps the button");
        check(run(in, "020301").equals(report(0, VmkHid.mouse(5, 0, 0, 0, 0))), "middle is bit 2");
        check(run(in, "020401").isEmpty() && run(in, "020001").isEmpty() && run(in, "020102").isEmpty() && run(in, "0201").isEmpty(), "bad buttons");
        check(run(in, "03003c0000").isEmpty(), "half a notch waits");
        check(run(in, "03003c0000").equals(report(0, VmkHid.mouse(5, 0, 0, 1, 0))), "the rest makes a notch");
        check(run(in, "03ff88ff88").equals(report(0, VmkHid.mouse(5, 0, 0, -1, -1))), "down and left");
        check(in.apply(hex("037fff0000")).size() == 3, "a huge scroll is several reports of 127 at most");

        check(run(in, "04000401").isEmpty() && run(in, "0541").isEmpty(), "letters and text are dropped before KEYBOARD 1");
        check(run(in, "04005201").equals(report(2, VmkHid.pad(32))), "up works without the keyboard");
        check(run(in, "04005200").equals(report(2, VmkHid.pad(0))), "and comes up");
        check(run(in, "04002801").equals(report(2, VmkHid.pad(1))), "Enter goes down before the keyboard");
        check(run(in, "0901").equals(VmkWire.hex(VmkInput.command(VmkInput.CMD_OPEN, new byte[0]))), "KEYBOARD 1");
        check(run(in, "0901").isEmpty() && run(in, "0902").isEmpty() && run(in, "09").isEmpty(), "twice or wrong is nothing");
        check(run(in, "04002800").equals(report(2, VmkHid.pad(0))), "Enter comes up where it went down");
        check(run(in, "0400e101").equals(report(1, VmkHid.keyboard(2, new int[0], 0))), "shift");
        check(run(in, "04000401").equals(report(1, VmkHid.keyboard(2, new int[]{4}, 1))), "shift and a");
        check(run(in, "04000501").equals(report(1, VmkHid.keyboard(2, new int[]{4, 5}, 2))), "and b");
        check(run(in, "04000400").equals(report(1, VmkHid.keyboard(2, new int[]{5}, 1))), "a comes up, b stays");
        check(run(in, "04005201").equals(report(1, VmkHid.keyboard(2, new int[]{5, 0x52}, 2))), "with the keyboard, up is a keyboard key");
        check(run(in, "04000301").isEmpty() && run(in, "0400de01").isEmpty() && run(in, "04ff0401").isEmpty() && run(in, "04000402").isEmpty(), "usages out of range");
        check(run(in, "05c3bc").equals(VmkWire.hex(VmkInput.command(VmkInput.CMD_TEXT, hex("c3bc")))), "TEXT");
        check(run(in, "05").isEmpty() && run(in, "05c328").isEmpty(), "empty or broken UTF-8 is dropped");
        byte[] big = new byte[1002];
        Arrays.fill(big, (byte) 'a');
        big[0] = 5;
        check(in.apply(big).isEmpty() && in.apply(Arrays.copyOf(big, 1001)).size() == 1, "1000 bytes of text at most");
        check(run(in, "0600cd01").equals(report(2, VmkHid.media(4))), "play");
        check(run(in, "06022301").equals(report(2, VmkHid.media(5))), "and home");
        check(run(in, "06003001").isEmpty(), "power and the rest are not allowed media keys");
        check(run(in, "63").isEmpty() && in.apply(new byte[0]).isEmpty(), "an unknown type is ignored");

        ArrayList<byte[]> all = in.releaseAll();
        String s = "";
        for (byte[] c : all) s += VmkWire.hex(c) + " ";
        String want = report(0, VmkHid.mouse(0, 0, 0, 0, 0)) + " " + report(2, VmkHid.media(0)) + " "
                + report(1, VmkHid.keyboard(0, new int[0], 0)) + " " + VmkWire.hex(VmkInput.command(VmkInput.CMD_CLOSE, new byte[0])) + " "
                + VmkWire.hex(VmkInput.command(VmkInput.CMD_QUIT, new byte[0])) + " ";
        check(s.equals(want), "at the end everything is let go and the keyboard unplugged");
        check(in.releaseAll().size() == 1 && !in.keyboardOpen(), "and only once");
    }

    private static final class Host implements VmkDesk.Host {
        final ArrayList<String> said = new ArrayList<>();
        final java.util.HashSet<String> may = new java.util.HashSet<>();
        int id;
        @Override public boolean allowed(String d) { return may.contains(d); }
        @Override public void grant(String d) { may.add(d); }
        @Override public void card(int i, String name) { id = i; said.add("card " + name); }
        @Override public void start(int i) { id = i; said.add("start"); }
        @Override public void end(int i, int reason) { said.add("end " + reason); }
    }

    private static void desk() {
        section("2.62 mouse and keyboard: who may, one at a time");
        Host h = new Host();
        VmkDesk d = new VmkDesk(h);
        check(d.open("aa", "A", 0).status == 202 && h.said.equals(Arrays.asList("card A")), "a new phone gets the card");
        check(d.open("aa", "A", 1000).status == 202 && h.said.size() == 1, "asking again shows no second card");
        check(d.open("bb", "B", 1500).status == 409, "another phone is busy");
        check(d.refuse(h.id, 2000) && !d.permit(h.id, 2001), "Back");
        PackRoutes.Reply r = d.open("aa", "A", 3000);
        check(r.status == 403 && r.json.contains("\"code\":\"refused\""), "refused");
        check(d.open("aa", "A", 31_999).status == 403 && h.said.size() == 1, "quiet for 30 seconds");
        check(d.open("aa", "A", 32_000).status == 202 && h.said.size() == 2, "then a card again");
        check(d.cardUp(h.id, 37_000) && !d.cardUp(h.id, 38_000), "a phone that stops asking takes its card with it");
        d.open("aa", "A", 40_000);
        for (long t = 41_000; t < 110_000; t += 1000) d.open("aa", "A", t);
        check(!d.cardUp(h.id, 110_000) && !d.permit(h.id, 110_000), "no answer for 70 seconds ends it");

        d.open("aa", "A", 200_000);
        check(d.permit(h.id, 201_000) && h.may.contains("aa") && d.controller(201_000) == null, "OK remembers, nothing runs yet");
        h.said.clear();
        check(d.open("aa", "A", 202_000).status == 202 && h.said.equals(Arrays.asList("start")), "the next ask starts the helper");
        check(d.open("aa", "A", 203_000).status == 202 && h.said.size() == 1, "once");
        check(d.open("bb", "B", 203_000).status == 409, "busy while it starts");
        check(d.ready(h.id, "{\"port\":1}", 204_000), "ready");
        r = d.open("aa", "A", 205_000);
        check(r.status == 200 && r.json.equals("{\"port\":1}") && "A".equals(d.controller(205_000)), "the session, and who has it");
        check(d.open("bb", "B", 206_000).status == 409, "busy");
        check(d.open("aa", "A", 207_000).status == 202 && h.said.contains("end " + VmkLink.BYE_TAKEN), "the same phone again replaces its own");
        d.ready(h.id, "x", 207_500);
        d.open("aa", "A", 208_000);
        d.ended(h.id - 1);
        check(d.controller(208_000) != null, "the old session ending changes nothing");
        h.said.clear();
        d.stop("bb");
        check(h.said.isEmpty(), "taking another phone's permission away stops nothing");
        d.stop("aa");
        check(h.said.equals(Arrays.asList("end " + VmkLink.BYE_STOPPED)) && d.controller(209_000) == null, "stopped on the TV");

        d.open("aa", "A", 300_000);
        d.failed(h.id, "nohid", 301_000);
        r = d.open("aa", "A", 302_000);
        check(r.status == 503 && r.json.contains("nohid"), "no /dev/uhid is said honestly");
        check(d.open("aa", "A", 303_000).status == 202, "and it tries again next time");
        d.failed(h.id, "noadb", 304_000);
        check(d.open("aa", "A", 305_000).json.contains("noadb"), "noadb");
        d.open("aa", "A", 400_000);
        h.said.clear();
        d.ready(h.id, "x", 401_000);
        check(!d.busy(401_000 + VmkDesk.READY_MS) && h.said.equals(Arrays.asList("end 0")), "a session nobody reads is dropped");
        d.open("cc", "C", 500_000);
        d.noCard(h.id, 508_000);
        check(d.open("cc", "C", 509_000).status == 403, "a card that could not be shown");
    }

    private static void link() throws Exception {
        section("2.62 mouse and keyboard: the connection, on this computer");
        byte[] key = key(), session = hex("a1a2a3a4a5a6a7a8");
        InetAddress me = InetAddress.getByName("127.0.0.1");

        List<String> got = new ArrayList<>();
        VmkLink link = new VmkLink(me, session, key);
        boolean[] connected = {false};
        Thread t = new Thread(() -> connected[0] = link.run(c -> { synchronized (got) { got.add(VmkWire.hex(c)); } }, 5000, 5000));
        t.start();
        try (Socket wrong = new Socket(me, link.port())) {
            wrong.getOutputStream().write(new byte[8]);
            check(wrong.getInputStream().read() < 0, "a wrong session is closed");
        }
        try (Socket s = new Socket(me, link.port())) {
            s.setSoTimeout(5000);
            VmkWire.Side up = new VmkWire.Side(key, VmkWire.TO_TV), down = new VmkWire.Side(key, VmkWire.TO_PHONE);
            s.getOutputStream().write(session);
            up.write(s.getOutputStream(), hex("020101"));
            up.write(s.getOutputStream(), hex("0701020304"));
            DataInputStream in = new DataInputStream(s.getInputStream());
            check(Arrays.equals(down.read(in), hex("0701020304")), "PING comes back");
            boolean again = false;
            try (Socket two = new Socket(me, link.port())) { again = two.isConnected(); } catch (IOException expected) { /* closed */ }
            check(!again, "a session works once");
            link.stop(VmkLink.BYE_STOPPED);
            check(Arrays.equals(down.read(in), hex("0801")) && down.read(in) == null, "BYE, then closed");
        }
        t.join(5000);
        String keep = VmkWire.hex(VmkInput.command(VmkInput.CMD_KEEP, new byte[0])), quit = VmkWire.hex(VmkInput.command(VmkInput.CMD_QUIT, new byte[0]));
        check(connected[0] && got.equals(Arrays.asList(keep, report(0, VmkHid.mouse(1, 0, 0, 0, 0)), keep,
                report(0, VmkHid.mouse(0, 0, 0, 0, 0)), quit)), "the button held at the end is let go: " + got);

        got.clear();
        VmkLink quiet = new VmkLink(me, session, key);
        Thread q = new Thread(() -> quiet.run(c -> { synchronized (got) { got.add(VmkWire.hex(c)); } }, 5000, 300));
        q.start();
        try (Socket s = new Socket(me, quiet.port())) {
            s.setSoTimeout(5000);
            VmkWire.Side up = new VmkWire.Side(key, VmkWire.TO_TV);
            s.getOutputStream().write(session);
            up.write(s.getOutputStream(), hex("0901"));
            check(s.getInputStream().read() < 0, "silence ends it");
        }
        q.join(5000);
        check(got.contains(VmkWire.hex(VmkInput.command(VmkInput.CMD_CLOSE, new byte[0]))) && got.get(got.size() - 1).equals(quit), "and unplugs the keyboard");

        got.clear();
        VmkLink bad = new VmkLink(me, session, key);
        Thread b = new Thread(() -> bad.run(c -> got.add(VmkWire.hex(c)), 5000, 5000));
        b.start();
        try (Socket s = new Socket(me, bad.port())) {
            s.setSoTimeout(5000);
            s.getOutputStream().write(session);
            s.getOutputStream().write(new VmkWire.Side(key, VmkWire.TO_PHONE).seal(hex("020101")));
            check(s.getInputStream().read() < 0, "a frame that does not open ends it");
        }
        b.join(5000);
        check(got.equals(Arrays.asList(keep, quit)), "and does nothing");

        VmkLink other = new VmkLink(InetAddress.getByName("192.0.2.7"), session, key);
        boolean[] in = {true};
        Thread o = new Thread(() -> in[0] = other.run(c -> { }, 600, 600));
        o.start();
        try (Socket s = new Socket(me, other.port())) {
            s.setSoTimeout(5000);
            check(s.getInputStream().read() < 0, "another address is closed");
        }
        o.join(5000);
        check(!in[0], "and nobody connecting in time ends the session");
    }

    private static void words() {
        section("2.62 mouse and keyboard: the CHECK line");
        VmkCheck.Found f = new VmkCheck.Found();
        check(VmkCheck.line(f).startsWith("CODE VM1."), "no adb");
        f.adb = true;
        check(VmkCheck.codes(f).equals("VM2"), "no helper");
        f.helper = true;
        f.detail = "EACCES";
        check(VmkCheck.line(f).equals("CODE VM3 EACCES. THE TV REFUSED /dev/uhid."), "refused, with why");
        f.uhid = true;
        check(VmkCheck.codes(f).equals("VM4"), "no device made");
        f.made = f.seen = f.keyboardSeen = f.keyboardCounted = f.keyboardGone = f.setting = f.plainNotKeyboard = f.clipboard = true;
        check(VmkCheck.line(f).equals("CODE VM0. /dev/uhid OPENED. MOUSE AND MEDIA SEEN BY ANDROID. KEYBOARD CAME AND WENT."), "all good");
        f.seen = f.keyboardSeen = false;
        check(VmkCheck.codes(f).equals("VM5 VM6"), "several at once");
    }

    private static void guards() throws IOException {
        section("2.62 mouse and keyboard: what stays private");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        File deck = new File(dir, "../../../..");
        check(read(new File(deck, "tools/build.sh")).contains("! -name 'Vmk*.java'"), "the public build leaves it out");
        String mf = read(new File(deck, "AndroidManifest.xml"));
        int at = mf.indexOf("android:name=\".VmkAskActivity\"");
        check(at > 0 && mf.substring(at, mf.indexOf("/>", at)).contains("android:exported=\"false\"")
                && !Guards27.publicManifest(mf).contains("Vmk"), "the card is not exported and not in the public manifest");
        String card = read(new File(dir, "VmkAskActivity.java"));
        check(!card.contains("OnClickListener") && !card.contains("setClickable") && card.contains("TvAdbKeyRule.trusted("), "the card has nothing to tap");
        int allows = 0;
        boolean named = true, quiet = true;
        for (File f : new File(dir).listFiles()) {
            String s = read(f), n = f.getName();
            if (s.contains("serve.yes(id)")) allows += n.equals("VmkAskActivity.java") ? 1 : 100;
            for (String line : s.split("\n")) {
                String code = line.trim();
                if (code.startsWith("*") || code.startsWith("/")) continue;
                if (!n.startsWith("Vmk") && !n.startsWith("Ptv") && code.matches(".*(?<![\"\\w.])Vmk[A-Za-z]*\\b.*")) named = false;
                if (n.startsWith("Vmk") && (code.contains("log(") || code.contains("Log.")) && code.matches(".*\\b(token|secret|key|text|session|salt)\\b.*")
                        && !code.contains("private void log(")) quiet = false;
            }
        }
        check(allows == 1, "only the card can allow");
        check(named, "no file of the public build names a Vmk class in code");
        check(quiet, "no token, key or text is logged");
        check(Arrays.asList(SetupMap.rows(SetupMap.PHONE_TESTS)).contains("MOUSE AND KEYBOARD CHECK"), "the Setup row");
        check(NoteHttp.response(202, "{}").startsWith("HTTP/1.1 202 Accepted"), "202 has its words");
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }
}
