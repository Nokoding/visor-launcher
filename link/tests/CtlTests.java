package com.nokoding.visorlink;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 1.12: mouse and keyboard (frames against the vectors of the contract) and the app icons. */
public final class CtlTests {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void section(String s) { System.out.println("[" + s + "]"); }

    private static final String TOKEN = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    public static void main(String[] args) throws Exception {
        wire();
        keys();
        typed();
        pointer();
        turns();
        autoKeyboard();
        focus();
        gestures();
        outbox();
        ask();
        icons();
        System.out.println(pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    private static void autoKeyboard() {
        section("1.17 the keyboard that opens by itself");
        AutoKeyboard a = new AutoKeyboard();
        check(a.focus(true, AutoKeyboard.ADDRESS, false) == AutoKeyboard.OPEN && a.kind() == AutoKeyboard.ADDRESS, "a field opens it, with its kind");
        check(a.focus(true, AutoKeyboard.PASSWORD, true) == AutoKeyboard.RELAYOUT && a.kind() == AutoKeyboard.PASSWORD, "another kind of field: another layout");
        check(a.focus(true, AutoKeyboard.PASSWORD, true) == AutoKeyboard.NOTHING, "the same again: nothing");
        check(a.focus(false, 0, true) == AutoKeyboard.CLOSE, "the field is gone: closed");
        check(a.focus(true, AutoKeyboard.TEXT, false) == AutoKeyboard.OPEN, "the next field opens it again");
        a.closedByHand();
        check(a.focus(true, AutoKeyboard.NUMBER, false) == AutoKeyboard.NOTHING && a.apply(false) == AutoKeyboard.NOTHING, "closed by hand: stays closed, also for another kind");
        check(a.focus(false, 0, false) == AutoKeyboard.NOTHING, "nothing to close");
        check(a.focus(true, AutoKeyboard.SEARCH, false) == AutoKeyboard.OPEN, "after the field was gone it opens again");
        a.focus(false, 0, true);
        a.openedByHand();
        check(a.focus(true, AutoKeyboard.NUMBER, true) == AutoKeyboard.NOTHING, "a keyboard the person opened keeps its layout");
        check(a.focus(false, 0, true) == AutoKeyboard.NOTHING, "and stays when the field goes");
        check(a.focus(true, AutoKeyboard.TEXT, false) == AutoKeyboard.OPEN, "opened by the TV");
        a.closedByHand();
        a.openedByHand();
        check(a.focus(false, 0, true) == AutoKeyboard.NOTHING, "closed and opened again by hand: theirs");
        a.enabled = false;
        check(a.focus(true, AutoKeyboard.TEXT, false) == AutoKeyboard.NOTHING, "switched off: nothing opens");
        a.enabled = true;
        check(a.apply(false) == AutoKeyboard.OPEN, "switched on with a field waiting: it opens");
        a.reset();
        check(a.apply(false) == AutoKeyboard.NOTHING && a.kind() == 0, "a new connection starts empty");
        check(a.focus(true, 99, false) == AutoKeyboard.OPEN && a.kind() == AutoKeyboard.UNKNOWN, "an unknown kind is a plain keyboard");
    }

    private static void focus() throws Exception {
        section("1.17 FOCUS");
        check(CtlAsk.BODY.equals("{\"v\":1,\"focus\":true}"), "the phone asks for FOCUS");
        String ok = "{\"port\":1234,\"session\":\"a1a2a3a4a5a6a7a8\",\"salt\":\"00112233445566778899aabbccddeeff\"";
        check(CtlAsk.read(200, ok + ",\"focus\":true}").focus, "the TV says it will send it");
        check(!CtlAsk.read(200, ok + "}").focus, "an older Visor does not");
        final byte[] session = un("a1a2a3a4a5a6a7a8"), salt = un("00112233445566778899aabbccddeeff");
        final byte[] key = CtlWire.key(TOKEN, salt, session);
        CtlWire.Side vector = new CtlWire.Side(key, CtlWire.TO_PHONE);
        vector.seal(un("0701020304"));
        vector.seal(un("0801"));
        check(hex(vector.seal(un("0a0105"))).equals("0013f1ac20ecdf097775c7c614686da4066ad62a50"), "the contract's frame");
        final java.net.ServerSocket ss = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
        Thread tv = new Thread(new Runnable() {
            @Override public void run() {
                try (java.net.Socket s = ss.accept()) {
                    new java.io.DataInputStream(s.getInputStream()).readFully(new byte[8]);
                    CtlWire.Side out = new CtlWire.Side(key, CtlWire.TO_PHONE);
                    s.getOutputStream().write(out.seal(un("0a0103")));
                    s.getOutputStream().write(out.seal(un("0700000001")));
                    s.getOutputStream().write(out.seal(un("0a0000")));
                    s.getOutputStream().write(out.seal(un("0a01")));
                    s.getOutputStream().write(out.seal(un("0801")));
                    while (s.getInputStream().read() >= 0) { /* until the phone closes */ }
                } catch (Exception e) {
                    // the phone left
                }
            }
        });
        tv.setDaemon(true);
        tv.start();
        final StringBuilder got = new StringBuilder();
        final java.util.concurrent.CountDownLatch end = new java.util.concurrent.CountDownLatch(1);
        CtlClient c = new CtlClient("127.0.0.1", ss.getLocalPort(), TOKEN, session, salt, new CtlClient.Listener() {
            @Override public void ready() { got.append("ready "); }
            @Override public void focus(boolean on, int kind) { got.append(on).append(kind).append(' '); }
            @Override public void ended(int reason) { got.append("end").append(reason); end.countDown(); }
        });
        c.start();
        check(end.await(5, java.util.concurrent.TimeUnit.SECONDS), "the connection ends");
        check(got.toString().equals("true3 ready false0 end1"), "focus arrives, a short one is ignored: " + got);
        ss.close();
    }

    /**
     * 1.17 the device held the same way in the hand, with the picture turned four ways, on a phone (built portrait) and a
     * tablet (built landscape): pointing left or up must always move the pointer left or up.
     */
    private static void turns() {
        section("1.17 the gyro pointer in all four ways up");
        // the screen's right and top in device axes for Surface.ROTATION_0 to 270, from Android's own definition
        float[][] right = {{1, 0}, {0, -1}, {-1, 0}, {0, 1}};
        float[][] top = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};
        for (String built : new String[] {"portrait", "landscape"}) {
            for (int r = 0; r < 4; r++) {
                boolean wide = built.equals("landscape") ? r % 2 == 0 : r % 2 == 1;
                String name = built + " device turned " + r * 90 + (wide ? ", picture wide" : ", picture tall");
                // lying flat, screen up, top of the picture pointing north (at the TV)
                float[] flat = new float[9];
                // columns are the device's x, y, z in the world (east, north, up)
                flat[0] = right[r][0];
                flat[3] = top[r][0];
                flat[1] = right[r][1];
                flat[4] = top[r][1];
                flat[8] = 1;
                float[] screen = ScreenAxes.matrix(flat, r);
                check(Math.abs(screen[0] - 1) < 1e-6 && Math.abs(screen[4] - 1) < 1e-6 && Math.abs(screen[1]) < 1e-6 && Math.abs(screen[3]) < 1e-6,
                        name + ": the screen's axes are east and north");
                // tip the top up by a bit (around east), then turn to the left (around up)
                double a = 0.02;
                double[] up = Pointer.turned(ScreenAxes.matrix(flat, r), ScreenAxes.matrix(product(turnX(a), flat), r));
                check(Math.abs(up[0]) < 1e-4 && Math.abs(up[1] - a) < 1e-4, name + ": tipping up is pitch only");
                double[] left = Pointer.turned(ScreenAxes.matrix(flat, r), ScreenAxes.matrix(product(turnZ(a), flat), r));
                check(Math.abs(left[0] - a) < 1e-4 && Math.abs(left[1]) < 1e-4, name + ": turning left is yaw only");
                // a plain gyroscope: the same two turns, given in device axes
                float[] tip = ScreenAxes.rates(new float[] {right[r][0], right[r][1], 0}, r);
                check(tip[0] == 1 && tip[1] == 0 && tip[2] == 0, name + ": the gyroscope's pitch is the picture's side axis");
                float[] swing = ScreenAxes.rates(new float[] {0, 0, 1}, r);
                check(swing[0] == 0 && swing[1] == 0 && swing[2] == 1, name + ": the gyroscope's yaw stays");
                double[] move = Pointer.gyro(left[0], up[1], 0.01, 5);
                check(move[0] < 0 && move[1] < 0, name + ": the pointer goes left and up");
            }
        }
    }

    private static float[] turnX(double a) {
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        return new float[] {1, 0, 0, 0, c, -s, 0, s, c};
    }

    private static float[] turnZ(double a) {
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        return new float[] {c, -s, 0, s, c, 0, 0, 0, 1};
    }

    private static float[] product(float[] a, float[] b) {
        float[] o = new float[9];
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) o[r * 3 + c] = a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c];
        return o;
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 255));
        return s.toString();
    }

    private static byte[] un(String s) { return CtlWire.unhex(s, s.length() / 2); }

    private static String all(List<byte[]> l) {
        StringBuilder s = new StringBuilder();
        for (byte[] b : l) s.append(hex(b)).append(' ');
        return s.toString().trim();
    }

    private static boolean refused(byte[] key, int direction, String frames) {
        try {
            new CtlWire.Side(key, direction).read(new DataInputStream(new ByteArrayInputStream(un(frames))));
            return false;
        } catch (GeneralSecurityException | java.io.IOException e) {
            return true;
        }
    }

    private static void wire() throws Exception {
        section("1.12 frames (the vectors of the contract)");
        byte[] salt = un("00112233445566778899aabbccddeeff"), session = un("a1a2a3a4a5a6a7a8");
        byte[] key = CtlWire.key(TOKEN, salt, session);
        check(hex(key).equals("3f081644415fea3382183bfc5f85ee645cd4e2e84c5e11d51bcd062780be476e"), "the key");
        CtlWire.Side up = new CtlWire.Side(key, CtlWire.TO_TV), down = new CtlWire.Side(key, CtlWire.TO_PHONE);
        check(hex(up.seal(CtlMsg.move(10, -3))).equals("00156e34179f3c71960a301109c3a136a7a8cecf76fbb7"), "phone frame 0, MOVE");
        check(hex(up.seal(CtlMsg.keyboard(true))).equals("0012de51f8c1f07b41fc3a30eda247f42915cd4a"), "phone frame 1, KEYBOARD");
        check(hex(down.seal(un("0701020304"))).equals("0015c49285f3b1f6c691c248052b2fd097388fbad838d3"), "TV frame 0");
        check(hex(down.seal(un("0801"))).equals("0012852d884fb2d37c497096499a560ff6267221"), "TV frame 1");
        CtlWire.Side tv = new CtlWire.Side(key, CtlWire.TO_PHONE);
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(un(
                "0015c49285f3b1f6c691c248052b2fd097388fbad838d30012852d884fb2d37c497096499a560ff6267221")));
        check(hex(tv.read(in)).equals("0701020304") && hex(tv.read(in)).equals("0801") && tv.read(in) == null, "the TV's frames read back, then the end");
        check(refused(key, CtlWire.TO_TV, "0012852d884fb2d37c497096499a560ff6267221"), "a frame of the other direction does not open");
        check(refused(key, CtlWire.TO_PHONE, "0012852d884fb2d37c497096499a560ff6267221"), "a frame out of turn does not open");
        check(refused(key, CtlWire.TO_PHONE, "0010"), "a length of 16 is refused");
        check(refused(key, CtlWire.TO_PHONE, "0411"), "a length of 1041 is refused");
        check(CtlWire.unhex("zz", 1) == null && CtlWire.unhex("00", 2) == null && CtlWire.unhex(null, 1) == null, "bad hex");
        check(hex(CtlMsg.button(1, true)).equals("020101") && hex(CtlMsg.scroll(120, -120)).equals("030078ff88"), "BUTTON and SCROLL");
        check(hex(CtlMsg.media(CtlMsg.BACK, true)).equals("06022401") && hex(CtlMsg.key(CtlMsg.ENTER, false)).equals("04002800"), "MEDIA and KEY");
        check(hex(CtlMsg.ping(258)).equals("0700000102") && hex(CtlMsg.bye(0)).equals("0800"), "PING and BYE");
    }

    private static List<byte[]> typed(String s, boolean canPaste) {
        ArrayList<byte[]> out = new ArrayList<>();
        CtlKeys.type(s, canPaste, out);
        return out;
    }

    private static void keys() {
        section("1.12 characters to keys, US layout");
        check(CtlKeys.usage('a') == 0x04 && CtlKeys.usage('z') == 0x1D && CtlKeys.usage('A') == (CtlKeys.SHIFT | 0x04), "letters");
        check(CtlKeys.usage('1') == 0x1E && CtlKeys.usage('0') == 0x27 && CtlKeys.usage('!') == (CtlKeys.SHIFT | 0x1E) && CtlKeys.usage(')') == (CtlKeys.SHIFT | 0x27), "digits");
        String plain = "-=[]\\;'`,./", shifted = "_+{}|:\"~<>?";
        int[] u = {0x2D, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38};
        boolean ok = true;
        for (int i = 0; i < u.length; i++) ok &= CtlKeys.usage(plain.charAt(i)) == u[i] && CtlKeys.usage(shifted.charAt(i)) == (CtlKeys.SHIFT | u[i]);
        check(ok, "punctuation");
        int printable = 0;
        for (char c = 32; c < 127; c++) if (CtlKeys.usage(c) >= 0) printable++;
        check(printable == 95, "every printable ASCII character has a key");
        check(all(typed("a", true)).equals("04000401 04000400"), "a: down and up");
        check(all(typed("A", true)).equals("0400e101 04000401 04000400 0400e100"), "A: shift around it");
        check(all(typed("\r\n", true)).equals("04002801 04002800"), "a line end is Enter");
        check(all(typed("é", true)).equals("05c3a9"), "no key: TEXT");
        check(all(typed("aéüb", true)).equals("04000401 04000400 05c3a9c3bc 04000501 04000500"), "a run of other characters is one TEXT, in order");
        ArrayList<byte[]> out = new ArrayList<>();
        check(CtlKeys.type("é€a😀", false, out) == 3 && all(out).equals("04000401 04000400"), "without paste they are left out and counted");
        check(typed("\u0007", true).isEmpty() && typed("\uD800", true).isEmpty() && typed("", true).isEmpty(), "control characters and half pairs are not sent");
        String longText = new String(new char[CtlKeys.PASTE_FROM + 1]).replace('\0', 'a');
        check(typed(longText, true).size() == 1 && typed(longText, false).size() == longText.length() * 2, "a long piece is a paste");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 700; i++) big.append("é😀");
        List<byte[]> parts = typed(big.toString(), true);
        StringBuilder back = new StringBuilder();
        boolean sizes = true;
        for (byte[] p : parts) {
            sizes &= p[0] == CtlMsg.TEXT && p.length >= 2 && p.length <= 1001;
            String s = new String(p, 1, p.length - 1, StandardCharsets.UTF_8);
            sizes &= s.indexOf('\uFFFD') < 0;
            back.append(s);
        }
        check(sizes && parts.size() > 1 && back.toString().equals(big.toString()), "TEXT is cut at 1000 bytes, never inside a character");
    }

    private static boolean edit(TypedText.Edit e, int back, String type) { return e.back == back && e.type.equals(type); }

    private static void typed() {
        section("1.12 the phone keyboard: composing, delete, corrections");
        TypedText t = new TypedText();
        check(edit(t.compose("h"), 0, "h") && edit(t.compose("he"), 0, "e") && edit(t.compose("hel"), 0, "l"), "composing adds letters");
        check(edit(t.commit("hello "), 0, "lo "), "commit finishes the word");
        check(edit(t.compose("wrld"), 0, "wrld") && edit(t.commit("world"), 3, "orld"), "a correction backspaces to where it differs");
        check(edit(t.commit("!"), 0, "!") && edit(t.delete(1, 0, false), 1, ""), "delete one");
        t.region(6, 11);
        check(edit(t.compose("there"), 5, "there"), "an earlier word opened again");
        t.finish();
        t.region(0, 5);
        check(edit(t.commit("Hello"), 11, "Hello there"), "a change in front retypes what follows");
        t.clear();
        check(edit(t.delete(1, 0, false), 1, "") && edit(t.delete(3, 0, true), 3, ""), "delete with nothing typed still reaches the TV");
        t.commit("a😀");
        check(t.delete(2, 0, false).back == 1 && t.before(5).equals("a"), "an emoji is one backspace");
        t.clear();
        t.commit("x😀");
        check(t.delete(1, 0, true).back == 1 && t.length() == 1, "counted in code points");
        t.clear();
        t.compose("😀");
        check(edit(t.compose("😁"), 1, "😁"), "a surrogate pair is never split");
        check(t.compose("😁").type.isEmpty(), "the same text again sends nothing");
        TypedText.Edit f = t.delete(0, 2, false);
        check(f.back == 0 && f.forward == 2, "forward delete");
        t.clear();
        for (int i = 0; i < 100; i++) t.commit("abcde ");
        check(t.length() == TypedText.KEEP && t.before(6).equals("abcde "), "only the last characters are kept");
        check(all(CtlKeys.edit(new TypedText.Edit(1, 0, "a"), true)).equals("04002a01 04002a00 04000401 04000400"), "backspace then the letter");
    }

    private static boolean near(double a, double b) { return Math.abs(a - b) < 1e-4; }

    private static float[] yaw(double a) {   // turned about the world's up
        return new float[] {(float) Math.cos(a), (float) -Math.sin(a), 0, (float) Math.sin(a), (float) Math.cos(a), 0, 0, 0, 1};
    }

    private static float[] pitch(double a) {   // the top tipped up, about the phone's side axis
        return new float[] {1, 0, 0, 0, (float) Math.cos(a), (float) -Math.sin(a), 0, (float) Math.sin(a), (float) Math.cos(a)};
    }

    private static float[] times(float[] a, float[] b) {
        float[] o = new float[9];
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) o[r * 3 + c] = a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c];
        return o;
    }

    private static void pointer() {
        section("1.12 pointer speed, rest, gyro");
        check(Pointer.gain(5, 0) > Pointer.gain(1, 0) && Pointer.gain(10, 0) > Pointer.gain(5, 0), "speed settings");
        check(Pointer.gain(5, 2) > Pointer.gain(5, 0.1) && near(Pointer.gain(5, 50), Pointer.gain(5, 0.1) * 3), "faster fingers go further, at most three times");
        check(Pointer.speed(0) == 1 && Pointer.speed(99) == 10, "speed stays in range");
        Pointer.Rest r = new Pointer.Rest();
        int x = 0, y = 0;
        for (int i = 0; i < 100; i++) {
            int[] n = r.add(0.25, -0.125);
            x += n[0];
            y += n[1];
        }
        check(x == 25 && y == -12, "the rest of a count is kept");
        r.clear();
        check(r.add(0.9, 0)[0] == 0, "cleared");
        double[] a = Pointer.turned(yaw(0), yaw(-0.02));
        check(near(a[0], -Math.sin(0.02)) && near(a[1], 0), "turning right is negative yaw");
        check(Pointer.gyro(a[0], a[1], 0.01, 5)[0] > 0 && near(Pointer.gyro(a[0], a[1], 0.01, 5)[1], 0), "and moves right");
        a = Pointer.turned(pitch(0), pitch(0.02));
        check(near(a[1], Math.sin(0.02)) && near(a[0], 0), "tipping the top up is positive pitch");
        check(Pointer.gyro(a[0], a[1], 0.01, 5)[1] < 0, "and moves up");
        float[] roll = {(float) Math.cos(0.6), 0, (float) Math.sin(0.6), 0, 1, 0, (float) -Math.sin(0.6), 0, (float) Math.cos(0.6)};
        a = Pointer.turned(roll, times(yaw(-0.02), roll));
        check(near(a[0], -Math.sin(0.02)) && Math.abs(a[1]) < 1e-3, "a rolled phone still turns right");
        float[] edge = {0, 0, 1, 0, 1, 0, -1, 0, 0};
        a = Pointer.turned(edge, times(pitch(0.02), edge));
        check(near(a[1], Math.sin(0.02)), "on its edge the pitch still works");
        check(Pointer.gyro(0.0002, 0, 0.01, 10)[0] == 0, "a resting hand does not move it");
        check(Pointer.gyro(1, 0, 0, 5)[0] == 0 && Pointer.gyro(1, 0, 1, 5)[0] == 0, "no time or too long a gap: nothing");
        check(Math.abs(Pointer.gyro(-0.02, 0, 0.01, 10)[0]) > Math.abs(Pointer.gyro(-0.02, 0, 0.01, 1)[0]), "gyro speed");
    }

    private static final class Seen implements TrackGestures.Out {
        final StringBuilder s = new StringBuilder();
        float mx, my, sx, sy;
        int ticks;
        @Override public void move(float x, float y, long dt) { mx += x; my += y; }
        @Override public void scroll(float x, float y) { sx += x; sy += y; }
        @Override public void button(int b, boolean down) { s.append(b == 1 ? 'L' : 'R').append(down ? '+' : '-'); }
        @Override public void tick() { ticks++; }
    }

    private static void gestures() {
        section("1.12 trackpad gestures");
        Seen o = new Seen();
        TrackGestures g = new TrackGestures(o);
        g.down(0, 100, 100);
        g.motion(20, 103, 100);
        g.up(100);
        check(o.s.toString().equals("L+L-") && o.mx == 0 && o.ticks == 1, "a tap with a little wobble is a click");
        g.down(1000, 100, 100);
        g.motion(1010, 110, 100);
        g.motion(1020, 130, 95);
        g.up(1030);
        check(near(o.mx, 30) && near(o.my, -5) && o.s.toString().equals("L+L-"), "one finger moves, nothing is lost, no click");
        g.down(2000, 50, 50);
        g.up(2400);
        check(o.s.toString().equals("L+L-"), "a long rest is not a click");
        o = new Seen();
        g = new TrackGestures(o);
        g.down(0, 100, 100);
        g.fingers(10, 2, 130, 100);
        g.motion(20, 130, 120);
        g.motion(30, 130, 140);
        g.fingers(40, 1, 100, 140);
        g.motion(50, 160, 160);
        g.up(60);
        check(near(o.sy, 40) && near(o.sx, 0) && o.mx == 0 && o.s.length() == 0, "two fingers scroll, the one left over moves nothing");
        o = new Seen();
        g = new TrackGestures(o);
        g.down(0, 100, 100);
        g.fingers(20, 2, 130, 100);
        g.fingers(100, 1, 100, 100);
        g.up(120);
        check(o.s.toString().equals("R+R-"), "two finger tap is a right click");
        o = new Seen();
        g = new TrackGestures(o);
        g.down(0, 100, 100);
        g.up(80);
        g.down(200, 104, 100);
        g.motion(600, 160, 100);
        g.up(900);
        check(o.s.toString().equals("L+L-L+L-") && near(o.mx, 56) && o.ticks == 2, "tap, then hold and move: a drag");
        o = new Seen();
        g = new TrackGestures(o);
        g.down(0, 100, 100);
        g.up(80);
        g.down(200, 100, 100);
        g.up(260);
        g.down(360, 100, 100);
        g.up(420);
        check(o.s.toString().equals("L+L-L+L-L+L-"), "quick taps are clicks, down and up each");
        o = new Seen();
        g = new TrackGestures(o);
        g.down(0, 100, 100);
        g.up(80);
        g.down(600, 100, 100);
        g.motion(700, 160, 100);
        g.up(800);
        check(o.s.toString().equals("L+L-"), "a later touch does not drag");
        o = new Seen();
        g = new TrackGestures(o);
        g.down(0, 100, 100);
        g.up(80);
        g.down(150, 100, 100);
        g.cancel();
        check(o.s.toString().equals("L+L-L+L-"), "a cancelled touch lets go");
        o = new Seen();
        g = new TrackGestures(o);
        g.down(0, 100, 100);
        g.up(80);
        g.down(150, 100, 100);
        g.fingers(170, 2, 130, 100);
        g.motion(200, 130, 150);
        g.up(400);
        check(o.s.toString().equals("L+L-L+L-") && near(o.sy, 50), "a second finger ends the drag and scrolls");
    }

    private static final long MS = 1_000_000L;

    private static void outbox() {
        section("1.12 what is sent: collected, 90 a second, let go at the end");
        CtlOutbox o = new CtlOutbox();
        o.move(3, 1);
        o.move(4, -2);
        check(hex(o.next(1000 * MS)).equals("010007ffff") && o.next(1000 * MS) == null, "moves are added up");
        o.move(1, 0);
        check(o.next(1005 * MS) == null && o.waitNs(1005 * MS, 100 * MS) > 0, "the next one waits");
        check(o.next(1012 * MS) != null, "until a ninetieth of a second is over");
        int sent = 0;
        o = new CtlOutbox();
        for (int ms = 0; ms < 1000; ms++) {
            o.move(1, 1);
            if (o.next(ms * MS) != null) sent++;
        }
        check(sent <= 90 && sent >= 75, "at most 90 moves a second, was " + sent);
        o = new CtlOutbox();
        o.move(5, 5);
        check(o.next(0) != null, "first");
        o.move(2, 0);
        o.add(CtlMsg.button(1, true));
        check(hex(o.next(MS)).equals("0100020000") && hex(o.next(MS)).equals("020101"), "a click comes after the movement before it");
        o = new CtlOutbox();
        o.move(40000, -40000);
        check(hex(o.next(0)).equals("017fff8001") && hex(o.next(20 * MS)).equals("011c41e3bf"), "too much for one message goes in two");
        o = new CtlOutbox();
        o.scroll(30, 0);
        o.scroll(30, -10);
        check(hex(o.next(0)).equals("03003cfff6"), "scrolling is added up too");
        o = new CtlOutbox();
        o.add(CtlMsg.keyboard(true));
        o.add(CtlMsg.button(1, true));
        o.add(CtlMsg.button(2, true));
        o.add(CtlMsg.button(2, false));
        o.add(CtlMsg.key(CtlMsg.ARROW_UP, true));
        o.add(CtlMsg.media(CtlMsg.VOLUME_UP, true));
        while (o.next(0) != null) { /* sent */ }
        o.move(9, 9);
        o.releaseAll();
        ArrayList<byte[]> l = new ArrayList<>();
        for (byte[] m = o.next(0); m != null; m = o.next(0)) l.add(m);
        check(all(l).equals("020100 04005200 0600e900 0900"), "everything held is let go: " + all(l));
    }

    private static void ask() {
        section("1.12 asking the TV");
        final String ok = "{\"port\":4000,\"session\":\"a1a2a3a4a5a6a7a8\",\"salt\":\"00112233445566778899aabbccddeeff\",\"mouse\":true,\"keyboard\":false,\"text\":true}";
        CtlAsk.Answer a = CtlAsk.read(200, ok);
        check(a.what == CtlAsk.OK && a.port == 4000 && a.session.length == 8 && a.salt.length == 16 && a.mouse && !a.keyboard && a.text, "the 200 answer");
        check(CtlAsk.read(200, "{}").what == CtlAsk.ERROR && CtlAsk.read(200, ok.replace("a1a2", "zz")).what == CtlAsk.ERROR, "a bad answer");
        check(CtlAsk.read(202, "{\"state\":\"asking\"}").what == CtlAsk.WAIT, "asking");
        check(CtlAsk.read(403, "{\"code\":\"refused\",\"error\":\"the TV said no\"}").what == CtlAsk.REFUSED, "refused");
        check(CtlAsk.read(403, "{\"code\":\"refused\",\"error\":\"the TV could not show its card, open Visor on the TV\"}").help.contains("OPEN VISOR"), "no card");
        check(CtlAsk.read(409, "{\"code\":\"busy\"}").what == CtlAsk.BUSY, "busy");
        check(CtlAsk.read(503, "{\"code\":\"noadb\"}").what == CtlAsk.NO_ADB && CtlAsk.read(503, "{\"code\":\"nohid\"}").what == CtlAsk.NOT_ALLOWED, "noadb and nohid");
        check(CtlAsk.read(404, "").what == CtlAsk.OLD && CtlAsk.read(404, "").help.contains("2.67"), "an older Visor");
        check(CtlAsk.read(401, "").what == CtlAsk.UNPAIRED && CtlAsk.read(-1, "").what == CtlAsk.NOT_FOUND && CtlAsk.read(500, "").what == CtlAsk.ERROR, "others");
        boolean plain = true;
        for (int s : new int[] {202, 401, 403, 404, 409, 500, 503, -1}) {
            CtlAsk.Answer w = CtlAsk.read(s, "");
            plain &= !w.title.isEmpty() && !w.help.isEmpty() && !(w.title + w.help).contains("\u2014") && !(w.title + w.help).contains("-");
        }
        for (int r = -1; r <= 3; r++) plain &= !CtlClient.words(r)[0].isEmpty() && !CtlClient.words(r)[1].contains("-");
        check(plain, "plain words, no dashes");

        check(run(new int[] {202, 202, 200}, 100, ok) == CtlAsk.OK && asks == 3 && shown == 2, "asks again until 200");
        check(run(new int[] {202}, 100, ok) == CtlAsk.NO_ANSWER && asks == CtlAsk.MOST_ASKS, "at most 60 times");
        check(run(new int[] {202, 403}, 100, ok) == CtlAsk.REFUSED && asks == 2, "stops at a no");
        check(run(new int[] {-1}, 100, ok) == CtlAsk.NOT_FOUND && asks == 1, "no TV: told at once");
        check(run(new int[] {202, -1, 202, 200}, 100, ok) == CtlAsk.OK, "one lost request does not end it");
        check(run(new int[] {202, -1}, 100, ok) == CtlAsk.NOT_FOUND && asks == 4, "three lost ones do");
        check(run(new int[] {202}, 2, ok) == CtlAsk.CANCELLED && asks == 3, "leaving the screen stops it");
    }

    private static int asks, shown;

    private static int run(final int[] codes, final int waits, final String ok) {
        asks = shown = 0;
        final int[] left = {waits};
        return CtlAsk.run(new CtlAsk.Ask() {
            @Override public Http.Reply post() {
                int code = codes[Math.min(asks++, codes.length - 1)];
                return new Http.Reply(code, code == 200 ? ok : "");
            }
        }, new CtlAsk.Waiter() {
            @Override public boolean second() { return left[0]-- > 0; }
            @Override public void asking() { shown++; }
        }).what;
    }

    private static void icons() throws Exception {
        section("1.12 app icons");
        check(IconSet.ALIASES.length == 5 && IconSet.NAMES.length == 5 && IconSet.clamp(-1) == 0 && IconSet.clamp(5) == 0, "five");
        for (int w = 0; w < 5; w++) {
            int[][] p = IconSet.plan(w);
            boolean[] on = {true, false, false, false, false};
            boolean never = true;
            for (int[] s : p) {
                on[s[0]] = s[1] == 1;
                never &= on[0] | on[1] | on[2] | on[3] | on[4];
            }
            int n = 0;
            for (boolean b : on) if (b) n++;
            check(never && n == 1 && on[w], "switching to " + w + " ends with one, and there is never none");
        }
        String m = new String(Files.readAllBytes(new File(System.getProperty("link.root"), "AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        String[] blocks = m.split("<activity-alias");
        check(blocks.length == 6, "five aliases");
        int enabled = 0;
        boolean shape = true;
        for (int i = 1; i < blocks.length; i++) {
            String b = blocks[i].substring(0, blocks[i].indexOf("</activity-alias>"));
            shape &= b.contains("android:name=\"." + IconSet.ALIASES[i - 1] + "\"") && b.contains("android.intent.category.LAUNCHER")
                    && b.contains("android:targetActivity=\".ShellActivity\"");
            if (b.contains("android:enabled=\"true\"")) enabled++;
        }
        check(shape && enabled == 1 && blocks[1].contains("android:enabled=\"true\""), "exactly the first one is on after an install or update");
        String activity = m.substring(m.indexOf("<activity\n"), m.indexOf("</activity>"));
        check(activity.contains("android:name=\".ShellActivity\"") && !activity.contains("category.LAUNCHER") && activity.contains("visorlink-spotify")
                && activity.contains("android.intent.action.SEND") && activity.contains("android:host=\"pair\""),
                "links and the share sheet stay on the activity, which has no launcher entry of its own");
        check(!m.contains("android.permission.VIBRATE") && !m.contains("HIGH_SAMPLING"), "no new permission for haptics or the gyro");
    }
}
