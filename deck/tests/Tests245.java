package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 2.45: Miracast over Infrastructure. The MICE bytes are the examples in [MS-MICE] section 4. The RTSP exchange and
 * the transport stream are handmade to the Wi-Fi Display and MPEG rules, not recorded from a real computer.
 */
final class Tests245 {
    private Tests245() {}

    private static void section(String s) { LogicTests.section(s); }
    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    static void run() throws Exception {
        mice();
        beacon();
        dns();
        rtsp();
        wfd();
        ts();
        ring();
        config();
        wiring();
    }

    private static byte[] hex(String s) {
        String h = s.replace(" ", "");
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    private static final String NAME16 = "4400 7500 6D00 6D00 7900 3100 2D00 4B00 6100 6200 7900 6C00 6100 6B00 6500";
    private static final String ID16 = "91F4 ABE9 EFF5 464A AEE2 6972 2AED 11B5";

    private static void mice() {
        section("2.45 MICE messages");
        byte[] ready = hex("003D 01 01 00 001E " + NAME16 + " 02 0002 1C44 03 0010 " + ID16);
        check(ready.length == 61 && MiceMessage.length(ready, 61) == 61, "the spec's SOURCE_READY is one whole message");
        check(MiceMessage.length(ready, 3) == 0 && MiceMessage.length(ready, 60) == 0, "a part of one waits");
        MiceMessage m = MiceMessage.parse(ready, 61);
        check(m != null && m.command == MiceMessage.SOURCE_READY && m.rtspPort == 7236 && "Dummy1-Kabylake".equals(m.name) && m.sourceId.length == 16, "name, port and source id");
        byte[] stop = MiceMessage.stop("Dummy1-Kabylake", hex(ID16));
        check(Arrays.equals(stop, hex("0038 01 02 00 001E " + NAME16 + " 03 0010 " + ID16)), "STOP_PROJECTION is the spec's bytes");
        check(MiceMessage.length(hex("0004 02 01"), 4) == -1 && MiceMessage.length(hex("0002 01 01"), 4) == -1 && MiceMessage.length(hex("FFFF 01 01"), 4) == -1, "wrong version or size is refused");
        check(MiceMessage.parse(hex("0008 01 01 02 0009 1C"), 8) == null, "a TLV that runs past the end is refused");
        check(MiceMessage.parse(hex("0004 01 04"), 4).command == MiceMessage.SESSION_REQUEST, "an unsupported command is still named");
    }

    private static void beacon() {
        section("2.45 Windows beacon");
        check(MiceIe.CAPABILITY == 5, "infrastructure supported, version 1, no encryption, no PIN");
        byte[] example = hex("1049 001B 000137 2001 0001 05 2002 000F 44756D6D79312D4B6162796C616B65");
        check(Arrays.equals(MiceIe.vendorExtension("Dummy1-Kabylake", null), example), "the spec's vendor extension example");
        byte[] withIp = MiceIe.elementBody("Visor", "192.168.1.5");
        check(Arrays.equals(Arrays.copyOf(withIp, 4), hex("0050F204")) && new String(withIp, StandardCharsets.US_ASCII).contains("192.168.1.5"), "the WPS element carries the address");
        check("Living-Room".equals(MiceIe.hostName("Living Room")) && "a-b".equals(MiceIe.hostName(" a. -b- ")) && "ab".equals(MiceIe.hostName("a.b")) && "Visor".equals(MiceIe.hostName("...")), "host names have no periods or spaces");
        check("Ben's TV; rm".equals(MiceIe.unhex(MiceIe.hex("Ben's TV; rm"))) && "".equals(MiceIe.unhex("zz")), "the name travels as hex");
        String cmd = MiceIe.command("/data/app/~~ab==/com.nokoding.deck-1_2==/base.apk", 40000, "0123456789abcdef0123456789abcdef", "Living Room; reboot", "192.168.1.5");
        check(cmd != null && !cmd.contains("reboot") && cmd.startsWith("trap '' HUP; CLASSPATH=") && cmd.contains("com.nokoding.deck.MiceBeacon 40000 ") && cmd.endsWith("& echo started"), "the start line");
        check(AdbShellGuard.check(cmd) == null, "the adb guard lets the start line run");
        check(MiceIe.command("/a b/base.apk", 1, "0123456789abcdef", "x", "192.168.1.5") == null
                && MiceIe.command("/a.apk", 1, "XYZ", "x", "192.168.1.5") == null
                && MiceIe.command("/a.apk", 1, "0123456789abcdef", "x", "") == null
                && MiceIe.command("/a.apk", 0, "0123456789abcdef", "x", "192.168.1.5") == null, "bad parts give no command");
    }

    private static void dns() {
        section("2.45 mDNS host answer");
        byte[] ip = {(byte) 192, (byte) 168, 1, 5};
        byte[] q = hex("1234 0000 0001 0000 0000 0000 05 5669736F72 05 6C6F63616C 00 0001 0001");
        byte[] a = MiceDns.answer(q, q.length, "Visor", ip, false);
        check(a != null && a[2] == (byte) 0x84 && a[7] == 1 && a[5] == 0 && Arrays.equals(Arrays.copyOfRange(a, a.length - 4, a.length), ip), "Visor.local is answered with the address");
        byte[] l = MiceDns.answer(q, q.length, "Visor", ip, true);
        check(l != null && l[0] == 0x12 && l[1] == 0x34 && l[5] == 1, "a plain DNS style query gets its id and question back");
        check(MiceDns.answer(q, q.length, "Other", ip, false) == null && MiceDns.answer(a, a.length, "Visor", ip, false) == null, "other names and responses are ignored");
        byte[] loop = hex("0000 0000 0001 0000 0000 0000 C00C 0001 0001");
        check(MiceDns.answer(loop, loop.length, "Visor", ip, false) == null && MiceDns.answer(q, 15, "Visor", ip, false) == null, "a looping or cut name is refused");
    }

    private static void rtsp() {
        section("2.45 RTSP parser");
        MiceRtsp p = new MiceRtsp();
        String two = "OPTIONS * RTSP/1.0\r\nCSeq: 1\r\nRequire: org.wfa.wfd1.0\r\n\r\n"
                + "RTSP/1.0 200 OK\r\nCSeq: 101\r\nContent-Length: 5\r\n\r\nhello";
        byte[] b = two.getBytes(StandardCharsets.UTF_8);
        int got = 0;
        MiceRtsp.Message first = null, second = null;
        for (byte x : b) {
            check0(p.feed(new byte[]{x}, 1));
            MiceRtsp.Message m = p.next();
            if (m == null) continue;
            if (got++ == 0) first = m; else second = m;
        }
        check(got == 2 && first != null && "OPTIONS".equals(first.method) && "*".equals(first.uri) && first.cseq() == 1, "a request, fed a byte at a time");
        check(second != null && second.response && second.status == 200 && "hello".equals(second.body), "a response with a body");
        check(!new MiceRtsp().feed(new byte[MiceRtsp.MAX_BYTES + 1], MiceRtsp.MAX_BYTES + 1), "an endless message is refused");
        String built = MiceRtsp.response(2, "", "a: b\r\n");
        check(built.equals("RTSP/1.0 200 OK\r\nCSeq: 2\r\nContent-Type: text/parameters\r\nContent-Length: 6\r\n\r\na: b\r\n"), "the builder");
    }

    private static void check0(boolean ok) { if (!ok) check(false, "feeding the parser"); }

    private static MiceRtsp.Message msg(String text) {
        MiceRtsp p = new MiceRtsp();
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        p.feed(b, b.length);
        return p.next();
    }

    private static String req(String method, int cseq, String body) {
        return MiceRtsp.request(method, "rtsp://localhost/wfd1.0", cseq, "", body);
    }

    private static void wfd() {
        section("2.45 Wi-Fi Display session, M1 to M16");
        MiceWfd w = new MiceWfd(AirConfig.RES_720P60, 19000, "Visor");
        List<String> out = w.on(msg("OPTIONS * RTSP/1.0\r\nCSeq: 1\r\nRequire: org.wfa.wfd1.0\r\n\r\n"));
        check(out.size() == 2 && out.get(0).contains("CSeq: 1\r\nPublic: org.wfa.wfd1.0") && out.get(1).startsWith("OPTIONS * RTSP/1.0"), "M1 answered and M2 sent");
        check(w.on(msg("RTSP/1.0 200 OK\r\nCSeq: 101\r\nPublic: org.wfa.wfd1.0, SETUP\r\n\r\n")).isEmpty(), "the M2 answer needs nothing");
        out = w.on(msg(req("GET_PARAMETER", 2, "wfd_video_formats\r\nwfd_audio_codecs\r\nwfd_client_rtp_ports\r\nwfd_content_protection\r\nwfd_uibc_capability\r\nmicrosoft_cursor\r\n")));
        String m3 = out.get(0);
        check(m3.contains("wfd_video_formats: 30 00 02 02 00008461 ") && m3.contains(", 01 02 00008461 "), "M3 offers CHP and CBP up to 720p60");
        check(m3.contains("wfd_audio_codecs: LPCM 00000003 00, AAC 00000001 00") && m3.contains("unicast 19000 0 mode=play"), "sound and the port");
        check(m3.contains("wfd_content_protection: none") && m3.contains("wfd_uibc_capability: none") && !m3.contains("microsoft_cursor"), "no HDCP, no input channel, unknown keys left out");
        check(MiceWfd.videoFormats(AirConfig.RES_1080P30).startsWith("38 00 02 04 000194E1 ") && (MiceWfd.CEA_1080 & (1 << 8)) == 0, "1080p30 is offered only with 1080P, never 1080p60");
        out = w.on(msg(req("SET_PARAMETER", 3, "wfd_video_formats: 00 00 02 01 00000020 00000000 00000000 00 0000 0000 00 none none\r\n"
                + "wfd_audio_codecs: AAC 00000001 00\r\nwfd_presentation_URL: rtsp://192.168.1.20/wfd1.0/streamid=0 none\r\n")));
        check(out.size() == 1 && w.width == 1280 && w.height == 720 && w.fps == 30 && w.audio == MiceWfd.AUDIO_AAC, "M4 picks 720p30 and AAC");
        out = w.on(msg(req("SET_PARAMETER", 4, "wfd_trigger_method: SETUP\r\n")));
        check(out.size() == 2 && out.get(1).startsWith("SETUP rtsp://192.168.1.20/wfd1.0/streamid=0 RTSP/1.0\r\nCSeq: 102") && out.get(1).contains("client_port=19000"), "M5 answered, M6 sent");
        out = w.on(msg("RTSP/1.0 200 OK\r\nCSeq: 102\r\nSession: 6B8B4567;timeout=30\r\nTransport: RTP/AVP/UDP;unicast;client_port=19000;server_port=5000\r\n\r\n"));
        check(out.size() == 1 && out.get(0).startsWith("PLAY ") && out.get(0).contains("Session: 6B8B4567\r\n") && w.timeoutSeconds == 30, "M7 with the session");
        check(w.keyPictureRequest() == null, "no key picture request before it plays");
        w.on(msg("RTSP/1.0 200 OK\r\nCSeq: 103\r\n\r\n"));
        check(w.state == MiceWfd.PLAYING, "playing");
        out = w.on(msg(req("GET_PARAMETER", 5, "")));
        check(out.size() == 1 && out.get(0).equals("RTSP/1.0 200 OK\r\nCSeq: 5\r\n\r\n"), "M16 keep alive");
        check(w.keyPictureRequest().contains("wfd_idr_request\r\n"), "M13 asks for a key picture");
        out = w.on(msg(req("SET_PARAMETER", 6, "wfd_trigger_method: TEARDOWN\r\n")));
        check(out.size() == 2 && out.get(1).startsWith("TEARDOWN ") && w.state == MiceWfd.TEARDOWN_SENT, "the computer ends it");
        int seq = MiceRtsp.number(out.get(1).split("CSeq: ")[1].split("\r\n")[0], 0);
        w.on(msg("RTSP/1.0 200 OK\r\nCSeq: " + seq + "\r\n\r\n"));
        check(w.state == MiceWfd.DONE && "the computer stopped".equals(w.why) && w.on(msg(req("GET_PARAMETER", 7, ""))).isEmpty(), "done, and quiet after");
        MiceWfd t = new MiceWfd(AirConfig.RES_1080P30, 19000, "Visor");
        check(t.teardown() == null, "nothing to tear down before there is a session");
        t.on(msg(req("SET_PARAMETER", 1, "wfd_audio_codecs: LPCM 00000001 00\r\nwfd_trigger_method: SETUP\r\n")));
        t.on(msg("RTSP/1.0 200 OK\r\nCSeq: 101\r\nSession: 1\r\n\r\n"));
        check(t.audioRate == 44100 && t.audio == MiceWfd.AUDIO_LPCM, "LPCM at 44.1 kHz");
        check(t.teardown().startsWith("TEARDOWN ") && t.teardown() == null, "Back tears down once");
        MiceWfd no = new MiceWfd(AirConfig.RES_720P60, 19000, "Visor");
        no.on(msg(req("SET_PARAMETER", 1, "wfd_trigger_method: SETUP\r\n")));
        no.on(msg("RTSP/1.0 461 Unsupported Transport\r\nCSeq: 101\r\n\r\n"));
        check(no.state == MiceWfd.DONE && no.why.contains("461"), "a refusal ends it");
    }

    // ------------------------------------------------------------------ a small transport stream writer

    private static byte[] tsPacket(int pid, boolean start, int counter, byte[] payload, int from, int n) {
        byte[] p = new byte[188];
        p[0] = 0x47;
        p[1] = (byte) ((start ? 0x40 : 0) | (pid >> 8));
        p[2] = (byte) pid;
        int pad = 184 - n;
        p[3] = (byte) ((pad > 0 ? 0x30 : 0x10) | (counter & 15));
        if (pad > 0) {
            p[4] = (byte) (pad - 1);
            if (pad > 1) {
                p[5] = 0;
                Arrays.fill(p, 6, 4 + pad, (byte) 0xFF);
            }
        }
        System.arraycopy(payload, from, p, 4 + pad, n);
        return p;
    }

    private static List<byte[]> split(int pid, int[] counter, byte[] pes) {
        List<byte[]> out = new ArrayList<>();
        for (int at = 0; at < pes.length; at += 184) {
            out.add(tsPacket(pid, at == 0, counter[0]++, pes, at, Math.min(184, pes.length - at)));
        }
        return out;
    }

    private static byte[] pes(int streamId, byte[] es, boolean sized, long pts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int length = sized ? es.length + 8 : 0;
        o.write(0); o.write(0); o.write(1); o.write(streamId);
        o.write(length >> 8); o.write(length);
        o.write(0x80); o.write(0x80); o.write(5);
        o.write((int) (0x21 | ((pts >> 29) & 0x0E)));
        o.write((int) (pts >> 22)); o.write((int) (((pts >> 14) & 0xFE) | 1));
        o.write((int) (pts >> 7)); o.write((int) (((pts << 1) & 0xFE) | 1));
        o.write(es, 0, es.length);
        return o.toByteArray();
    }

    private static byte[] rtp(int seq, List<byte[]> packets) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x80); o.write(33); o.write(seq >> 8); o.write(seq);
        for (int i = 0; i < 8; i++) o.write(0);
        for (byte[] p : packets) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    private static byte[] tables(int audioType) {
        byte[] pat = hex("00 00B00D 0001 C1 0000 0001 E100 00000000");
        byte[] pmt = hex("00 02B017 0001 C1 0000 F011 F000 1B F011 F000 " + String.format("%02X", audioType) + " F100 F000 00000000");
        byte[] a = tsPacket(0, true, 0, pat, 0, pat.length), b = tsPacket(0x100, true, 0, pmt, 0, pmt.length);
        byte[] both = Arrays.copyOf(a, 376);
        System.arraycopy(b, 0, both, 188, 188);
        return both;
    }

    private static final class Got implements MiceTs.Sink {
        final List<byte[]> video = new ArrayList<>(), audio = new ArrayList<>();
        long pts;
        int lost;
        boolean pcm;

        @Override public void video(byte[] d, int n, long ptsUs) { video.add(Arrays.copyOf(d, n)); pts = ptsUs; }
        @Override public void audio(boolean isPcm, byte[] d, int off, int n) { audio.add(Arrays.copyOfRange(d, off, off + n)); pcm = isPcm; }
        @Override public void lost() { lost++; }
    }

    private static void send(MiceTs ts, int seq, List<byte[]> packets) {
        byte[] b = rtp(seq, packets);
        ts.rtp(b, b.length);
    }

    private static byte[] picture(int size, int fill) {
        byte[] es = new byte[size];
        Arrays.fill(es, (byte) fill);
        System.arraycopy(hex("00000001 09F0 00000001 6742 00000001 65"), 0, es, 0, 17);
        return es;
    }

    private static void ts() {
        section("2.45 RTP and transport stream");
        Got g = new Got();
        MiceTs ts = new MiceTs(g);
        byte[] t = tables(0x0f);
        ts.rtp(rtp(1, Arrays.asList(t)), 12 + t.length);
        int[] vc = {0}, ac = {0};
        byte[] one = picture(900, 7), two = picture(100, 8);
        List<byte[]> v = split(0x1011, vc, pes(0xE0, one, false, 90000));
        send(ts, 2, v.subList(0, 3));
        send(ts, 3, v.subList(3, v.size()));
        check(g.video.isEmpty(), "a picture of unknown length waits for the next one");
        send(ts, 4, split(0x1011, vc, pes(0xE0, two, false, 93000)));
        check(g.video.size() == 1 && Arrays.equals(g.video.get(0), one) && g.pts == 1_000_000, "the first picture comes out whole with its time");
        check(AirMath.isKeyframe(ByteBuffer.wrap(g.video.get(0)), 900, false), "it is seen as a key picture");
        byte[] adts = hex("FFF1 4C80 015F FC AABBCC");
        byte[] twoFrames = Arrays.copyOf(adts, 20);
        System.arraycopy(adts, 0, twoFrames, 10, 10);
        send(ts, 5, split(0x1100, ac, pes(0xC0, twoFrames, true, 90000)));
        check(g.audio.size() == 2 && g.audio.get(0).length == 10 && !g.pcm, "two ADTS frames in one packet come out apart");
        check(g.lost == 0, "nothing lost so far");
        byte[] three = picture(600, 9);
        List<byte[]> v3 = split(0x1011, vc, pes(0xE0, three, false, 96000));
        send(ts, 6, v3.subList(0, 2));
        check(g.video.size() == 2 && Arrays.equals(g.video.get(1), two), "the second picture");
        send(ts, 9, v3.subList(3, v3.size()));
        check(g.lost >= 1, "a gap in the RTP numbers is noticed");
        send(ts, 7, v3.subList(2, 3));
        send(ts, 10, split(0x1011, vc, pes(0xE0, two, false, 99000)));
        check(g.video.size() == 2, "the broken picture is dropped and a late packet ignored");
        send(ts, 11, split(0x1011, vc, pes(0xE0, one, false, 102000)));
        check(g.video.size() == 3 && Arrays.equals(g.video.get(2), two), "and the next whole one plays");
        Got p = new Got();
        MiceTs lpcm = new MiceTs(p);
        byte[] tp = tables(0x83);
        lpcm.rtp(rtp(1, Arrays.asList(tp)), 12 + tp.length);
        send(lpcm, 2, split(0x1100, new int[]{0}, pes(0xBD, hex("A0060009 0102 0304"), true, 1)));
        check(p.pcm && p.audio.size() == 1 && Arrays.equals(p.audio.get(0), hex("0201 0403")), "LPCM loses its header and turns little endian");
        byte[] junk = new byte[400];
        Arrays.fill(junk, (byte) 0xFF);
        junk[0] = (byte) 0x80;
        new MiceTs(p).rtp(junk, junk.length);
        new MiceTs(p).rtp(new byte[5], 5);
        check(true, "junk does no harm");
    }

    private static void ring() throws InterruptedException {
        section("2.45 picture ring and one cast at a time");
        MiceRing r = new MiceRing(100, 4);
        ByteBuffer into = ByteBuffer.allocate(100);
        long[] pts = new long[1];
        boolean ok = true;
        for (int i = 1; i <= 20; i++) {
            byte[] f = new byte[37];
            Arrays.fill(f, (byte) i);
            ok &= r.put(f, f.length, i);
            ok &= r.take(into, pts, 0) == 37 && pts[0] == i && into.get(0) == i && into.get(36) == i;
        }
        check(ok, "pictures come out as they went in, across the wrap");
        r.put(new byte[60], 60, 1);
        check(!r.put(new byte[60], 60, 2) && r.size() == 0, "no room empties the queue and says so");
        for (int i = 0; i < 4; i++) r.put(new byte[1], 1, i);
        check(!r.put(new byte[1], 1, 5), "so does too many pictures");
        check(r.take(into, pts, 1) == 0, "nothing queued");
        r.close();
        check(r.take(into, pts, 1000) == -1, "closed");
        CastTurn turn = new CastTurn();
        Object air = new Object(), mira = new Object();
        check(turn.claim(air) && turn.claim(air) && !turn.claim(mira), "one receiver has the screen");
        turn.release(mira);
        check(turn.holder() == air, "only the holder can give it back");
        turn.release(air);
        check(turn.claim(mira), "then the other can take it");
    }

    private static void config() {
        section("2.45 casting settings and Setup");
        check(AirConfig.tileShown(AirConfig.TOGGLE, AirConfig.OFF) && AirConfig.tileShown(AirConfig.ALWAYS, AirConfig.TOGGLE) && !AirConfig.tileShown(AirConfig.ALWAYS, AirConfig.ALWAYS), "the CAST tile follows either toggle");
        Map<String, Object> old = new HashMap<>();
        old.put("airName", "Office");
        old.put("airOn", true);
        Map<String, Object> m = AirConfig.migration(old);
        check(m.size() == 2 && "Office".equals(m.get(AirConfig.P_NAME)) && Boolean.TRUE.equals(m.get(AirConfig.P_ON)), "2.44's name and switch move over");
        old.put(AirConfig.P_NAME, "TV");
        check(!AirConfig.migration(old).containsKey(AirConfig.P_NAME) && AirConfig.migration(new HashMap<String, Object>()).isEmpty(), "a new value is never overwritten");
        check(AirConfig.validGuid("{0F8FAD5B-D9CB-469F-A165-70867728950E}") && !AirConfig.validGuid("0F8FAD5B") && !AirConfig.validGuid(null), "the container id");
        String s = AirConfig.statusLine("OFF", "READY AS Visor", "ON", "192.168.1.5");
        check(s.equals("AIRPLAY OFF, MIRACAST READY AS Visor, WIN+K CAN SEE IT, IP 192.168.1.5"), "STATUS shows the address and the beacon");
        check(Arrays.equals(SetupMap.rows("casting"), new String[]{"AIRPLAY", "MIRACAST (WINDOWS)", "RECEIVER NAME", "TYPE A NAME", "REQUIRE CODE", "STATUS", "CAST CHECK", "ADVANCED"}), "the CASTING screen");
        check(Arrays.asList(SetupMap.rows("system")).contains("CASTING") && "system".equals(SetupMap.parent("casting")) && "casting".equals(SetupMap.parent("castadv")), "where it sits");
        check("CAST".equals(CcModel.byId("d.airplay").label), "the tile is CAST");
    }

    private static String src(File f) throws IOException { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    private static void wiring() throws IOException {
        section("2.45 casting wiring");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        File deck = new File(dir).getParentFile().getParentFile().getParentFile().getParentFile();
        String mf = src(new File(deck, "AndroidManifest.xml")), build = src(new File(deck, "tools/build.sh"));
        String pub = mf.substring(0, mf.indexOf("VISOR_NET:BEGIN")) + mf.substring(mf.lastIndexOf("VISOR_NET:END"));
        int a = mf.indexOf("VISOR_NET:BEGIN"), b = mf.lastIndexOf("VISOR_NET:END");
        int service = mf.indexOf(".MiceService"), starter = mf.indexOf(".MiceBeaconStarter");
        check(service > a && service < b && starter > a && starter < b, "Miracast is only in the private manifest");
        check(!mf.contains(":airplay\"") && mf.contains("android:process=\":cast\"") && !pub.contains("Mice"), "both receivers use the cast process");
        check(!mf.contains("RECORD_AUDIO\" />") || mf.indexOf("RECORD_AUDIO\" />") > a, "no microphone outside the private block");
        check(build.contains("'Mice*.java'") && build.contains("'MirrorSource.java'") && build.contains("'CastTurn.java'"), "the public build leaves the classes out");
        check(src(new File(deck, "proguard-rules.pro")).contains("com.nokoding.deck.MiceBeacon { public static void main"), "the helper's main survives shrinking");
        check(src(new File(dir, "HomeActivity.java")).contains("AirControl.setMiraMode("), "Setup drives Miracast");
    }
}
