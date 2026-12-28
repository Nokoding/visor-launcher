package com.nokoding.visorlink;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JVM tests for the packs classes of Visor Link. Run with link/tools/test.sh. */
public final class PackTests {
    private static int pass;
    private static int fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void section(String s) { System.out.println("[" + s + "]"); }

    public static void main(String[] args) throws Exception {
        PackClient.perWindow = 0; // the tests talk to a local fake, pacing is tested on its own in pacing()
        limits();
        audio();
        pcm();
        images();
        sendPlan();
        state();
        library();
        client();
        pacing();
        callFlag();
        System.out.println(pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    static final String ID1 = "a1b2c3d4e5f6", ID2 = "0123456789ab", ID3 = "deadbeef0001";
    static final String TOKEN = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    private static void limits() throws IOException {
        section("packs: names, slots, caps");
        check(PackLimits.validId(ID1) && !PackLimits.validId("short") && !PackLimits.validId("A1B2C3D4E5F6") && !PackLimits.validId(null) && !PackLimits.validId("../abcdef12"), "ids");
        check(PackLimits.validName("Night Drive") && !PackLimits.validName("") && !PackLimits.validName(" x") && !PackLimits.validName("a/b") && !PackLimits.validName("a..b")
                && !PackLimits.validName("1234567890123456789012345") && PackLimits.validName("123456789012345678901234"), "names");
        check(PackLimits.validPackage("com.netflix.ninja") && !PackLimits.validPackage("a/b") && !PackLimits.validPackage("") && !PackLimits.validPackage(".a") && !PackLimits.validPackage("a..b") && !PackLimits.validPackage("a b"), "package names");
        List<String> snd = PackLimits.soundSlots();
        check(snd.size() == 23 && snd.contains("sound.listen_start") && snd.contains("sound.slider_down") && snd.contains("sound.note") && snd.get(snd.size() - 1).equals("sound.call"), "23 sound slots, note and call among them");
        check(PackLimits.kind("sound.note") == PackLimits.K_SOUND && PackLimits.kind("sound.nope") == PackLimits.K_NONE && PackLimits.kind("icon.com.a") == PackLimits.K_ICON && PackLimits.kind("icon.") == PackLimits.K_NONE
                && PackLimits.kind("theme") == PackLimits.K_THEME && PackLimits.kind("wallpaper.image") == PackLimits.K_WALL && PackLimits.kind("model.xbox") == PackLimits.K_MODEL && PackLimits.kind("model.x") == PackLimits.K_NONE
                && PackLimits.kind("../x") == PackLimits.K_NONE && PackLimits.kind(null) == PackLimits.K_NONE, "slot kinds");
        check("m4a".equals(PackLimits.ext("sound.note", "M4A")) && PackLimits.ext("sound.note", "flac") == null && "jpg".equals(PackLimits.ext("wallpaper.image", "jpeg")) && PackLimits.ext("icon.a", "jpg") == null
                && "json".equals(PackLimits.ext("theme", "json")) && "obj".equals(PackLimits.ext("model.xbox", ".obj")) && PackLimits.ext("theme", null) == null, "extensions");
        check(PackLimits.cap("sound.move") == 1048576 && PackLimits.cap("sound.call") == 2097152 && PackLimits.cap("icon.a") == 524288 && PackLimits.cap("theme") == 8192 && PackLimits.cap("wallpaper.image") == 8388608
                && PackLimits.cap("model.dualsense") == 1572864 && PackLimits.cap("x") == 0, "caps");
        check("wav".equals(PackLimits.extOf("A.B.WAV")) && "".equals(PackLimits.extOf("noext")) && "".equals(PackLimits.extOf("x.")) && "".equals(PackLimits.extOf(null)), "extension of a name");
        check(PackLimits.label("sound.note").contains("NOTIFICATION") && PackLimits.label("sound.call").equals("CALL RINGTONE") && PackLimits.label("sound.wheel_tick").equals("WHEEL TICK") && PackLimits.label("icon.com.a").equals("ICON com.a"), "labels");
        check("1.5 MB".equals(PackLimits.size(1572864)) && "1 KB".equals(PackLimits.size(10)) && "512 KB".equals(PackLimits.size(524288)), "sizes");
        File doc = new File("docs/packs-protocol.md");
        if (!doc.isFile()) doc = new File(System.getProperty("link.root", "."), "../docs/packs-protocol.md");
        if (doc.isFile()) {
            String dc = new String(Files.readAllBytes(doc.toPath()), StandardCharsets.UTF_8);
            boolean all = true;
            for (String s : snd) all &= dc.contains("`" + s + "`");
            check(all, "the protocol doc names every sound slot");
            check(dc.contains("512 KiB") && dc.contains("1920 by 1080") && dc.contains("384 px"), "the doc states the thresholds the phone uses");
        } else {
            System.out.println("  note: docs/packs-protocol.md not found from the test's folder, doc check skipped");
        }
    }

    private static void audio() {
        section("packs: audio plan");
        AudioPlan.Decision d = AudioPlan.decide(false, "wav", 300 * 1024, 2000, 2, 44100);
        check(d.action == AudioPlan.COPY, "a small wav is sent as it is");
        check(AudioPlan.decide(false, "m4a", 512 * 1024, 5000, 2, 44100).action == AudioPlan.COPY, "exactly 512 KiB is sent as it is");
        d = AudioPlan.decide(false, "mp3", 512 * 1024 + 1, 5000, 2, 44100);
        check(d.action == AudioPlan.ENCODE && d.channels == 2 && d.sampleRate == 44100 && d.maxSeconds == 10, "one byte over is re-encoded");
        check(AudioPlan.decide(false, "flac", 1000, 1000, 2, 44100).action == AudioPlan.ENCODE && AudioPlan.decide(false, "aac", 1000, 1000, 2, 44100).action == AudioPlan.ENCODE
                && AudioPlan.decide(false, "", 1000, 1000, 2, 44100).action == AudioPlan.ENCODE, "an audio type the TV does not take is re-encoded even when small");
        check(AudioPlan.decide(false, "wav", 0, 1000, 2, 44100).action == AudioPlan.ENCODE, "an empty size is never a copy");
        d = AudioPlan.decide(false, "wav", 5_000_000, 28_000, 2, 96000);
        check(d.action == AudioPlan.ENCODE && d.sampleRate == 44100 && d.bitrate == PackLimits.BR_MAX_STEREO && d.estimate < PackLimits.CAP_SOUND && d.estimate < PackLimits.SOUND_TARGET, "a long stereo file at 96 kHz: 44.1 kHz, the top stereo bitrate, well under the target: est " + d.estimate);
        d = AudioPlan.decide(false, "wav", 5_000_000, 28_000, 1, 22050);
        check(d.channels == 1 && d.sampleRate == 22050 && d.bitrate == PackLimits.BR_MAX_MONO, "mono keeps its rate and uses the mono bitrate");
        d = AudioPlan.decide(false, "wav", 5_000_000, 28_000, 6, 48000);
        check(d.channels == 2 && d.sampleRate == 44100, "more than two channels become stereo");
        d = AudioPlan.decide(false, "wav", 5_000_000, 0, 2, 0);
        check(d.action == AudioPlan.ENCODE && d.sampleRate == 44100 && d.estimate > 0 && d.estimate < PackLimits.CAP_SOUND, "unknown length and rate still give a plan");
        d = AudioPlan.decide(true, "mp3", 3_000_000, 120_000, 2, 44100);
        check(d.action == AudioPlan.ENCODE && d.maxSeconds == 30 && d.estimate < PackLimits.CAP_CALL && d.estimate < PackLimits.CALL_TARGET, "a ringtone is cut to 30 seconds and fits 2 MiB: " + d.estimate);
        check(AudioPlan.decide(true, "mp3", 1024 * 1024, 40_000, 2, 44100).action == AudioPlan.COPY && AudioPlan.decide(true, "mp3", 1024 * 1024 + 1, 40_000, 2, 44100).action == AudioPlan.ENCODE, "a ringtone is sent as it is up to 1 MiB");
        d = AudioPlan.decide(false, "wav", 5_000_000, 1_000, 2, 44100);
        check(d.estimate < 40_000, "a one second sound is small: " + d.estimate);
    }

    private static void callFlag() throws Exception {
        section("packs: call flag in the note");
        NoteRules.Config cfg = new NoteRules.Config();
        cfg.apps.add("com.android.dialer");
        cfg.apps.add("com.example.chat");
        cfg.skipWhileScreenOn = false;
        cfg.onlyOnWifi = false;
        NoteRules.Env env = new NoteRules.Env();
        env.ownPkg = "com.nokoding.visorlink";
        NoteInput call = new NoteInput("com.android.dialer", "call", "Mum", "Incoming call");
        NoteRules.Decision dc = NoteRules.decide(call, cfg, env);
        check(dc.send && dc.call && dc.persistent, "a call notification is a call and persistent");
        org.json.JSONObject jc = new org.json.JSONObject(Payload.build(call, dc, 1000L));
        check(jc.optBoolean("call") && jc.optBoolean("persistent"), "the body carries call true");
        NoteInput msg = new NoteInput("com.example.chat", "msg", "Chat", "hello");
        NoteRules.Decision dm = NoteRules.decide(msg, cfg, env);
        org.json.JSONObject jm = new org.json.JSONObject(Payload.build(msg, dm, 1000L));
        check(dm.send && !dm.call && !jm.has("call"), "a normal note has no call field");
    }

    private static void pcm() {
        section("packs: pcm convert");
        short[] mono = {100, 200, 300, 400};
        short[] st = PcmConvert.convert(mono, 1, 2, 8000, 8000);
        check(st.length == 8 && st[0] == 100 && st[1] == 100 && st[6] == 400 && st[7] == 400, "mono to stereo copies each sample");
        short[] two = {100, 300, -100, -300};
        short[] m = PcmConvert.convert(two, 2, 1, 8000, 8000);
        check(m.length == 2 && m[0] == 200 && m[1] == -200, "stereo to mono averages the pair");
        short[] six = {10, 20, 30, 40, 50, 60};
        short[] s2 = PcmConvert.convert(six, 6, 2, 8000, 8000);
        check(s2.length == 2 && s2[0] == 10 && s2[1] == 20, "many channels to stereo keeps the first two");
        short[] ramp = new short[1000];
        for (int i = 0; i < ramp.length; i++) ramp[i] = (short) (i * 10);
        short[] half = PcmConvert.convert(ramp, 1, 1, 48000, 24000);
        check(half.length == 500 && half[0] == 0 && half[10] == 200, "48000 to 24000 halves the count and keeps the ramp");
        short[] up = PcmConvert.convert(ramp, 1, 1, 22050, 44100);
        check(up.length == 2000 && up[2] == 10 && up[1] == 5, "22050 to 44100 doubles the count and interpolates");
        check(PcmConvert.convert(null, 1, 1, 8000, 8000).length == 0 && PcmConvert.convert(mono, 0, 1, 8000, 8000).length == 0
                && PcmConvert.convert(mono, 1, 3, 8000, 8000).length == 0 && PcmConvert.convert(mono, 1, 1, 0, 8000).length == 0, "bad arguments give nothing");
        check(PcmConvert.limitSamples(10, 44100, 2) == 882000L, "limit is seconds times rate times channels");
    }

    private static void images() {
        section("packs: image plan");
        check(Arrays.equals(ImagePlan.fitEdge(1024, 512, 384), new int[] {384, 192}) && Arrays.equals(ImagePlan.fitEdge(200, 100, 384), new int[] {200, 100}) && Arrays.equals(ImagePlan.fitEdge(100, 1000, 384), new int[] {38, 384}), "icon edge");
        check(Arrays.equals(ImagePlan.fitEdge(0, 5, 384), new int[] {1, 1}) && Arrays.equals(ImagePlan.fitEdge(10000, 1, 384), new int[] {384, 1}), "degenerate icons stay at least 1 pixel");
        check(Arrays.equals(ImagePlan.fitWallpaper(3840, 2160), new int[] {1920, 1080}) && Arrays.equals(ImagePlan.fitWallpaper(1920, 1080), new int[] {1920, 1080}) && Arrays.equals(ImagePlan.fitWallpaper(1000, 500), new int[] {1000, 500})
                && Arrays.equals(ImagePlan.fitWallpaper(4000, 1000), new int[] {1920, 480}) && Arrays.equals(ImagePlan.fitWallpaper(1000, 4000), new int[] {270, 1080}), "wallpaper fits 1920 by 1080 and never grows");
        check(ImagePlan.iconAsIs("png", 384, 200, 100_000) && !ImagePlan.iconAsIs("png", 385, 200, 100_000) && !ImagePlan.iconAsIs("jpg", 100, 100, 1000) && !ImagePlan.iconAsIs("png", 100, 100, 600_000), "an icon that fits is sent as it is");
        check(ImagePlan.wallpaperAsIs("jpg", 1920, 1080, 2 * 1024 * 1024) && !ImagePlan.wallpaperAsIs("jpg", 1921, 1080, 1000) && !ImagePlan.wallpaperAsIs("png", 100, 100, 2 * 1024 * 1024 + 1) && !ImagePlan.wallpaperAsIs("gif", 10, 10, 10), "a wallpaper that fits is sent as it is");
        check(ImagePlan.sampleSize(4000, 3000, 1920) == 2 && ImagePlan.sampleSize(1000, 1000, 1920) == 1 && ImagePlan.sampleSize(8000, 6000, 1920) == 4, "decoder sample size keeps the long side at the target or more");
        byte[] theme = "{\"format\":1,\"name\":\"T\",\"colors\":{\"accent\":\"#FF2E97\",\"accent2\":\"#a855f7\",\"background\":\"07040d\",\"panel\":\"#120a21\",\"text\":\"#f2e9ff\",\"dim\":\"#9c8db5\"}}".getBytes(StandardCharsets.UTF_8);
        check(ImagePlan.themeProblem(theme) == null && ImagePlan.themeProblem("{}".getBytes(StandardCharsets.UTF_8)) != null && ImagePlan.themeProblem("hello".getBytes(StandardCharsets.UTF_8)) != null
                && ImagePlan.themeProblem(new byte[9000]) != null && ImagePlan.themeProblem(new byte[0]) != null, "theme check");
        // The same test as Deck's ThemeSpec.parse, so the TV does not answer 415 for a theme the phone let through.
        String five = "\"accent\":\"#ff2e97\",\"accent2\":\"#a855f7\",\"background\":\"#07040d\",\"panel\":\"#120a21\",\"text\":\"#f2e9ff\"";
        check(ImagePlan.themeProblem(("{\"format\":1,\"colors\":{" + five + "}}").getBytes(StandardCharsets.UTF_8)) == null, "a theme with the five colors and no name is fine");
        check(ImagePlan.themeProblem("{\"format\":1,\"colors\":{}}".getBytes(StandardCharsets.UTF_8)) != null && ImagePlan.themeProblem("{\"format\":1,\"colors\":{\"accent\":\"red\"}}".getBytes(StandardCharsets.UTF_8)) != null, "missing or bad colors are refused");
        check(ImagePlan.themeProblem(("{\"format\":2,\"colors\":{" + five + "}}").getBytes(StandardCharsets.UTF_8)) != null && ImagePlan.themeProblem(("{\"format\":\"1\",\"colors\":{" + five + "}}").getBytes(StandardCharsets.UTF_8)) != null && ImagePlan.themeProblem(("{\"format\":1.5,\"colors\":{" + five + "}}").getBytes(StandardCharsets.UTF_8)) != null, "only format 1 is read");
        check(ImagePlan.themeProblem(("{\"format\":1,\"colors\":{" + five + ",\"dim\":\"nope\"}}").getBytes(StandardCharsets.UTF_8)) != null && ImagePlan.themeProblem(("{\"format\":1,\"colors\":{" + five + ",\"background2\":\"#12345\"}}").getBytes(StandardCharsets.UTF_8)) != null, "a bad optional color is refused too");
        byte[] obj = "v 0 0 0\nv 1 0 0\nv 0 1 0\nv 0 0 1\nf 1 2 3\n".getBytes(StandardCharsets.UTF_8);
        check(ImagePlan.modelProblem(obj) == null && ImagePlan.modelProblem("v 1 2 3\n".getBytes(StandardCharsets.UTF_8)) != null && ImagePlan.modelProblem(new byte[100]) != null && ImagePlan.modelProblem(new byte[1572865]) != null, "model check");
    }

    private static TvState.Preset tp(String id, boolean fav, long used, long bytes, boolean active) {
        TvState.Preset p = new TvState.Preset();
        p.id = id;
        p.name = id;
        p.favorite = fav;
        p.used = used;
        p.bytes = bytes;
        p.active = active;
        return p;
    }

    private static void sendPlan() {
        section("packs: does it fit, and who could go");
        TvState tv = new TvState();
        tv.budget = 10000;
        tv.free = 4000;
        tv.used = 6000;
        tv.maxPresets = 4;
        tv.presets.add(tp("00000001", false, 100, 1000, false));
        tv.presets.add(tp("00000002", false, 50, 2000, false));
        tv.presets.add(tp("00000003", true, 10, 3000, false));
        List<String> slots = Arrays.asList("sound.note", "theme");
        SendPlan.Plan p = SendPlan.plan(tv, ID1, 3000, slots);
        check(p.ok() && p.need == 3000 && p.evict.isEmpty(), "it fits");
        p = SendPlan.plan(tv, ID1, 5000, slots);
        check(!p.fits && !p.needsPlace && p.need == 5000 && p.evict.equals(Arrays.asList("00000002")) && p.swap.equals(Arrays.asList("00000003")), "needs room: the oldest non favorite that frees enough: " + p.evict);
        p = SendPlan.plan(tv, ID1, 6500, slots);
        check(p.evict.equals(Arrays.asList("00000002", "00000001")), "two when one is not enough");
        p = SendPlan.plan(tv, ID1, 9000, slots);
        check(!p.fits && p.evict.isEmpty() && p.swap.equals(Arrays.asList("00000003")), "non favorites are not enough: the user must pick a favorite");
        tv.presets.add(tp("00000004", false, 200, 0, false));
        p = SendPlan.plan(tv, ID1, 10, slots);
        check(p.fits && p.needsPlace && p.evict.equals(Arrays.asList("00000002")), "a full set of presets needs a place: the oldest non favorite goes");
        tv.presets.get(1).active = true;
        tv.active = "00000002";
        p = SendPlan.plan(tv, ID1, 10, slots);
        check(p.evict.equals(Arrays.asList("00000001")), "the active preset is offered later: " + p.evict);
        TvState.Preset there = tp(ID1, false, 1, 3500, false);
        there.slots.addAll(Arrays.asList("sound.note", "sound.select", "icon.com.a"));
        tv.presets.add(there);
        tv.presets.remove(tv.find("00000004"));
        p = SendPlan.plan(tv, ID1, 7000, slots);
        check(p.fits && !p.needsPlace && p.need == 3500 && p.removeSlots.equals(Arrays.asList("sound.select", "icon.com.a")), "sending a preset the TV already holds counts only the difference, and lists the slots to remove");
        check(!p.evict.contains(ID1), "the preset being sent is never offered");
    }

    private static void state() {
        section("packs: GET /packs answer and error answers");
        String ok = "{\"v\":1,\"budget\":1000,\"used\":300,\"free\":700,\"maxPresets\":6,\"active\":\"" + ID1 + "\",\"caps\":{\"sound\":2000,\"icon\":1000,\"icons\":50},"
                + "\"presets\":[{\"id\":\"" + ID1 + "\",\"name\":\"A\",\"bytes\":300,\"used\":5,\"favorite\":true,\"active\":true,\"slots\":[\"sound.note\",\"theme\"]},{\"id\":\"zz\",\"name\":\"bad\"}]}";
        TvState s = TvState.parse(ok);
        check(s != null && s.budget == 1000 && s.free == 700 && s.maxPresets == 6 && s.active.equals(ID1) && s.presets.size() == 1 && s.presets.get(0).slots.size() == 2 && s.presets.get(0).favorite && s.presets.get(0).used == 5, "a good answer, a bad id skipped");
        check(s.cap("sound.note") == 2000 && s.cap("icon.a") == 1000 && s.cap("sound.call") == PackLimits.CAP_CALL && s.cap("theme") == PackLimits.CAP_THEME && s.maxIcons == 50, "the TV's caps win, the defaults fill the gaps");
        check(TvState.parse("nope") == null && TvState.parse("{}") == null && TvState.parse(null) == null && TvState.parse("{\"presets\":[]}") == null, "bad answers");
        PackReply r = PackReply.parse(507, "{\"error\":\"the TV is full\",\"code\":\"budget\",\"need\":5,\"free\":2,\"budget\":9,\"evict\":[\"" + ID2 + "\"],\"swap\":[\"" + ID1 + "\"]}");
        check(r.status == 507 && r.code.equals("budget") && r.need == 5 && r.free == 2 && r.evict.equals(Arrays.asList(ID2)) && r.swap.equals(Arrays.asList(ID1)) && r.say().equals("THE TV IS FULL") && !r.ok(), "a 507 answer");
        check(PackReply.parse(401, "{}").say().startsWith("UNPAIRED") && PackReply.parse(404, "{\"code\":\"not_found\"}").say().contains("NOT ON THE TV") && PackReply.parse(404, "<html>").say().contains("2.67")
                && PackReply.parse(500, "x").say().equals("TV ERROR 500") && PackReply.none().say().equals("TV NOT FOUND") && PackReply.parse(200, "{}").ok(), "words for statuses");
    }

    private static File tmp() throws IOException { return Files.createTempDirectory("packtest").toFile(); }

    private static File file(File dir, String name, byte[] b) throws IOException {
        File f = new File(dir, name);
        Files.write(f.toPath(), b);
        return f;
    }

    private static void library() throws IOException {
        section("packs: the phone's library");
        File root = tmp();
        File src = tmp();
        PackLibrary lib = new PackLibrary(new File(root, "packs"));
        check(lib.list().isEmpty() && lib.create("../x") == null && lib.create("") == null, "empty, bad names refused");
        PackLibrary.Preset p = lib.create("Night Drive");
        check(p != null && PackLimits.validId(p.id) && lib.get(p.id).name.equals("Night Drive") && lib.list().size() == 1, "a preset is made with a valid id");
        File a = file(src, "x.bin", new byte[3000]);
        check(lib.putSlot(p.id, "sound.note", a, "m4a", "ding.mp3") == null && lib.get(p.id).slots.get("sound.note").bytes == 3000 && lib.file(p.id, "sound.note").getName().equals("sound.note.m4a"), "a file goes into a slot");
        check(lib.putSlot(p.id, "sound.note", file(src, "y.bin", new byte[100]), "wav", "") == null && lib.file(p.id, "sound.note").getName().equals("sound.note.wav") && !new File(new File(root, "packs/" + p.id), "sound.note.m4a").exists() && lib.get(p.id).bytes() == 100, "replacing keeps one file per slot");
        check(lib.putSlot(p.id, "sound.nope", a, "wav", "") != null && lib.putSlot(p.id, "sound.note", a, "flac", "") != null && lib.putSlot("zz", "sound.note", a, "wav", "") != null
                && lib.putSlot(p.id, "sound.move", file(src, "e.bin", new byte[0]), "wav", "") != null && lib.putSlot(p.id, "icon.com.a", file(src, "big.bin", new byte[600 * 1024]), "png", "") != null, "bad slot, extension, id, empty and too big are refused");
        for (int i = 0; i < PackLimits.MAX_ICONS; i++) lib.putSlot(p.id, "icon.p" + i, a.length() > 0 ? file(src, "i.bin", new byte[10]) : a, "png", "");
        check(lib.get(p.id).icons() == 200 && lib.putSlot(p.id, "icon.extra", file(src, "i.bin", new byte[10]), "png", "") != null && lib.putSlot(p.id, "icon.p3", file(src, "i.bin", new byte[11]), "png", "") == null, "200 icons at most, a replacement is fine");
        check(lib.setFavorite(p.id, true) && lib.get(p.id).favorite && lib.rename(p.id, "Day") && lib.get(p.id).name.equals("Day") && !lib.rename(p.id, "a/b") && !lib.setFavorite(ID2, true), "favorite and rename");
        PackLibrary lib2 = new PackLibrary(new File(root, "packs"));
        check(lib2.get(p.id).slots.size() == 201 && lib2.get(p.id).favorite, "a new library object reads the same folder");
        new File(new File(root, "packs/" + p.id), "sound.note.wav").delete();
        check(!lib2.get(p.id).slots.containsKey("sound.note"), "a slot whose file is gone drops out");
        check(lib2.clearSlot(p.id, "icon.p1") && !lib2.clearSlot(p.id, "icon.p1"), "clear a slot once");
        PackLibrary.Preset q = lib.create("Other");
        lib.setFavorite(q.id, false);
        check(lib.list().get(0).id.equals(p.id) && lib.list().size() == 2, "favorites are listed first");
        check(lib.delete(p.id) && lib.get(p.id) == null && !new File(root, "packs/" + p.id).exists() && !lib.delete("../.."), "delete removes the folder, a bad id does nothing");
    }

    // ------------------------------------------------------------------ a fake TV

    static final class FakeTv {
        final HttpServer srv;
        final LinkedHashMap<String, TvPreset> presets = new LinkedHashMap<String, TvPreset>();
        long budget = 1_000_000;
        String active = "";
        final List<String> log = java.util.Collections.synchronizedList(new ArrayList<String>());
        volatile String lastExt = "", lastToken = "";
        volatile boolean failAll401;
        volatile int slowMs;
        volatile int tooMany; // answer this many requests with 429 first

        static final class TvPreset {
            String name = "";
            boolean favorite;
            long used;
            final LinkedHashMap<String, byte[]> slots = new LinkedHashMap<String, byte[]>();
            long bytes() { long t = 0; for (byte[] b : slots.values()) t += b.length; return t; }
        }

        long used() { long t = 0; for (TvPreset p : presets.values()) t += p.bytes(); return t; }

        FakeTv() throws IOException {
            srv = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
            srv.createContext("/packs", new com.sun.net.httpserver.HttpHandler() {
                @Override public void handle(HttpExchange x) throws IOException {
                    try { serve(x); } catch (Exception e) { reply(x, 500, "{\"error\":\"" + e + "\"}"); }
                }
            });
            srv.start();
        }

        int port() { return srv.getAddress().getPort(); }

        void stop() { srv.stop(0); }

        static byte[] all(InputStream in) throws IOException {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }

        static void reply(HttpExchange x, int status, String body) throws IOException {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().add("Content-Type", "application/json");
            x.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);
            if (b.length > 0) { OutputStream o = x.getResponseBody(); o.write(b); o.close(); }
            x.close();
        }

        String state() throws Exception {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("budget", budget);
            o.put("used", used());
            o.put("free", Math.max(0, budget - used()));
            o.put("maxPresets", 3);
            o.put("active", active);
            JSONArray arr = new JSONArray();
            for (Map.Entry<String, TvPreset> e : presets.entrySet()) {
                JSONObject j = new JSONObject();
                j.put("id", e.getKey());
                j.put("name", e.getValue().name);
                j.put("bytes", e.getValue().bytes());
                j.put("used", e.getValue().used);
                j.put("favorite", e.getValue().favorite);
                j.put("active", e.getKey().equals(active));
                j.put("slots", new JSONArray(new ArrayList<String>(e.getValue().slots.keySet())));
                arr.put(j);
            }
            o.put("presets", arr);
            return o.toString();
        }

        void serve(HttpExchange x) throws Exception {
            lastToken = String.valueOf(x.getRequestHeaders().getFirst("X-Visor-Token"));
            if (failAll401 || !TOKEN.equals(lastToken)) { all(x.getRequestBody()); reply(x, 401, "{\"error\":\"unpaired\"}"); return; }
            if (tooMany > 0) { tooMany--; reply(x, 429, "{\"error\":\"too many requests\"}"); return; }
            String m = x.getRequestMethod(), path = x.getRequestURI().getPath();
            String[] seg = path.substring(1).split("/");
            log.add(m + " " + path);
            if (seg.length == 1) { reply(x, 200, state()); return; }
            if (seg.length == 2 && seg[1].equals("deactivate")) { active = ""; reply(x, 200, "{\"ok\":true,\"active\":\"\"}"); return; }
            String id = seg[1];
            if (seg.length == 2 && m.equals("PUT")) {
                JSONObject o = new JSONObject(new String(all(x.getRequestBody()), StandardCharsets.UTF_8));
                TvPreset p = presets.get(id);
                if (p == null && presets.size() >= 3) { reply(x, 507, "{\"error\":\"full\",\"code\":\"count\",\"need\":0,\"free\":0,\"evict\":[],\"swap\":[]}"); return; }
                if (p == null) { p = new TvPreset(); presets.put(id, p); }
                p.name = o.getString("name");
                reply(x, 200, "{\"ok\":true}");
                return;
            }
            if (seg.length == 2 && m.equals("DELETE")) {
                TvPreset p = presets.get(id);
                if (p == null) { reply(x, 404, "{\"code\":\"not_found\"}"); return; }
                if (p.favorite && !"1".equals(x.getRequestHeaders().getFirst("X-Pack-Force"))) { reply(x, 409, "{\"code\":\"favorite\"}"); return; }
                presets.remove(id);
                if (id.equals(active)) active = "";
                reply(x, 200, "{\"ok\":true}");
                return;
            }
            TvPreset p = presets.get(id);
            if (p == null) { all(x.getRequestBody()); reply(x, 404, "{\"code\":\"not_found\"}"); return; }
            if (seg.length == 3 && seg[2].equals("activate")) { all(x.getRequestBody()); active = id; p.used = 99; reply(x, 200, "{\"ok\":true}"); return; }
            if (seg.length == 3 && seg[2].equals("favorite")) {
                JSONObject o = new JSONObject(new String(all(x.getRequestBody()), StandardCharsets.UTF_8));
                p.favorite = o.getBoolean("favorite");
                reply(x, 200, "{\"ok\":true}");
                return;
            }
            String slot = seg[2];
            if (m.equals("DELETE")) { reply(x, p.slots.remove(slot) != null ? 200 : 404, "{\"ok\":true}"); return; }
            lastExt = String.valueOf(x.getRequestHeaders().getFirst("X-Pack-Ext"));
            long len = Long.parseLong(x.getRequestHeaders().getFirst("Content-Length"));
            byte[] old = p.slots.get(slot);
            long free = budget - used() + (old == null ? 0 : old.length);
            if (len > free) {
                all(x.getRequestBody());
                List<String> evict = new ArrayList<String>();
                for (Map.Entry<String, TvPreset> e : presets.entrySet()) if (!e.getValue().favorite && !e.getKey().equals(id)) evict.add(e.getKey());
                reply(x, 507, "{\"error\":\"the TV is full\",\"code\":\"budget\",\"need\":" + len + ",\"free\":" + free + ",\"budget\":" + budget + ",\"evict\":" + new JSONArray(evict) + ",\"swap\":[]}");
                return;
            }
            if (slowMs > 0) Thread.sleep(slowMs);
            byte[] body = all(x.getRequestBody());
            p.slots.put(slot, body);
            reply(x, 200, "{\"ok\":true,\"bytes\":" + body.length + "}");
        }
    }


    private static void pacing() throws Exception {
        section("packs: staying under the TV's 10 requests a second");
        // The real Deck receiver answers the 11th request in a second with 429. The client paces itself and retries a 429, files included.
        PackClient.perWindow = 4;
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < 4; i++) PackClient.pace();
        long first = System.currentTimeMillis() - t0;
        PackClient.pace(); // the 5th start has to wait for the 1st to be 1.1 seconds old
        long fifth = System.currentTimeMillis() - t0;
        check(first < 300 && fifth >= PackClient.WINDOW_MS - 50, "4 starts go at once, the 5th waits for the window (" + first + " ms, " + fifth + " ms)");
        PackClient.perWindow = 0;
        t0 = System.currentTimeMillis();
        for (int i = 0; i < 50; i++) PackClient.pace();
        check(System.currentTimeMillis() - t0 < 200, "pacing off does not wait");
        FakeTv tv = new FakeTv();
        try {
            PackClient c = new PackClient("127.0.0.1", tv.port(), TOKEN);
            check(c.putPreset(ID1, "Night").ok(), "preset for the 429 check");
            byte[] data = new byte[5000];
            new java.util.Random(2).nextBytes(data);
            tv.tooMany = 1;
            PackReply r = c.putFile(ID1, "sound.note", "wav", file(tmp(), "r.bin", data), null);
            check(r.ok() && Arrays.equals(tv.presets.get(ID1).slots.get("sound.note"), data), "a file refused once with 429 is sent again and arrives whole: " + r.status);
            tv.tooMany = 2;
            check(c.state().reply.status == 429, "after one retry a second 429 is reported, not looped");
        } finally {
            tv.stop();
        }
    }

    private static void client() throws Exception {
        section("packs: client and sender against a fake TV");
        FakeTv tv = new FakeTv();
        try {
            PackClient c = new PackClient("127.0.0.1", tv.port(), TOKEN);
            PackClient.StateResult st = c.state();
            check(st.reply.ok() && st.tv != null && st.tv.budget == 1_000_000 && st.tv.presets.isEmpty() && TOKEN.equals(tv.lastToken), "GET /packs with the token header");
            check(new PackClient("127.0.0.1", tv.port(), "0".repeat(64)).state().reply.status == 401 && new PackClient("127.0.0.1", tv.port(), "bad").state().reply.status == -1, "a wrong token is 401, a malformed one never leaves the phone");
            check(!new PackClient("127.0.0.1", 1, TOKEN).state().reply.answered(), "no TV there: not answered");
            check(c.putPreset(ID1, "Night").ok() && tv.presets.get(ID1).name.equals("Night"), "PUT /packs/ID");
            File dir = tmp();
            byte[] data = new byte[200_000];
            new java.util.Random(1).nextBytes(data);
            File f = file(dir, "a.bin", data);
            final List<Long> seen = new ArrayList<Long>();
            PackReply r = c.putFile(ID1, "sound.note", "m4a", f, new PackClient.Progress() {
                @Override public boolean onBytes(long sent, long total) { seen.add(sent); return total == 200_000; }
            });
            check(r.ok() && r.bytes == 200_000 && Arrays.equals(tv.presets.get(ID1).slots.get("sound.note"), data) && tv.lastExt.equals("m4a"), "a file arrives byte for byte with X-Pack-Ext");
            boolean up = true;
            for (int i = 1; i < seen.size(); i++) up &= seen.get(i) >= seen.get(i - 1);
            check(seen.get(0) == 0 && seen.get(seen.size() - 1) == 200_000 && up && seen.size() > 5, "progress starts at 0, rises and ends at the file size (" + seen.size() + " steps)");
            r = c.putFile(ID1, "sound.move", "wav", file(dir, "b.bin", new byte[10]), new PackClient.Progress() {
                @Override public boolean onBytes(long sent, long total) { return false; }
            });
            check(!r.answered() && tv.presets.get(ID1).slots.size() == 1, "cancelling from the progress callback stops the send");
            tv.budget = 250000;
            r = c.putFile(ID1, "sound.move", "wav", file(dir, "c.bin", new byte[100_000]), null);
            check(r.status == 507 && r.code.equals("budget") && r.need == 100_000 && r.free == 50000, "a 507 answer is read even though the TV did not read the body: " + r.status);
            tv.budget = 1_000_000;
            check(c.favorite(ID1, true).ok() && tv.presets.get(ID1).favorite, "favorite");
            check(c.deletePreset(ID1, false).status == 409 && c.deletePreset(ID1, true).ok() && tv.presets.isEmpty(), "a favorite needs the force header");
            check(c.deletePreset(ID1, false).status == 404, "deleting a missing preset is 404");
            c.putPreset(ID1, "Night");
            check(c.activate(ID1).ok() && tv.active.equals(ID1) && c.deactivate().ok() && tv.active.isEmpty(), "activate and deactivate");
            check(c.putPreset(ID1, "Night").ok() && c.deleteSlot(ID1, "sound.note").status == 404 && c.putFile(ID1, "sound.note", "wav", f, null).ok() && c.deleteSlot(ID1, "sound.note").ok(), "delete a slot");
            check(tv.log.contains("PUT /packs/" + ID1) && tv.log.contains("GET /packs"), "the paths on the wire");
            tv.presets.clear();

            section("packs: sending a whole preset");
            File root = tmp();
            PackLibrary lib = new PackLibrary(new File(root, "lib"));
            PackLibrary.Preset p = lib.create("Night Drive");
            check(lib.putSlot(p.id, "sound.note", file(dir, "n.bin", new byte[30000]), "m4a", "") == null && lib.putSlot(p.id, "sound.call", file(dir, "k.bin", new byte[40000]), "mp3", "") == null
                    && lib.putSlot(p.id, "theme", file(dir, "t.bin", new byte[500]), "json", "") == null && lib.putSlot(p.id, "icon.com.a", file(dir, "i.bin", new byte[2000]), "png", "") == null, "a preset with four files");
            final List<String> slotsSeen = new ArrayList<String>();
            final long[] lastDone = {0};
            PackSender.Result res = PackSender.send(c, lib, p.id, new PackSender.Listener() {
                @Override public boolean onProgress(String slot, int i, int n, long done, long total) {
                    if (!slotsSeen.contains(slot)) slotsSeen.add(slot);
                    lastDone[0] = done;
                    return true;
                }
            });
            check(res.ok && res.sent == 72500 && tv.presets.get(p.id).name.equals("Night Drive") && tv.presets.get(p.id).slots.size() == 4 && lastDone[0] == 72500, "all four files arrive: " + res.message);
            check(slotsSeen.get(slotsSeen.size() - 1).equals("icon.com.a"), "icons go last");
            check(tv.lastExt.equals("png") && res.message.startsWith("SENT NIGHT DRIVE"), "extensions come from the library");
            // send again after dropping a slot and activating
            lib.clearSlot(p.id, "theme");
            tv.active = p.id;
            tv.log.clear();
            res = PackSender.send(c, lib, p.id, null);
            check(res.ok && tv.presets.get(p.id).slots.size() == 3 && tv.log.contains("DELETE /packs/" + p.id + "/theme") && tv.log.contains("POST /packs/" + p.id + "/activate"), "a second send removes the slot the phone dropped and activates again, since the preset is the active one");
            // full TV
            tv.presets.clear();
            tv.active = "";
            tv.budget = 100000;
            FakeTv.TvPreset old1 = new FakeTv.TvPreset();
            old1.name = "Old";
            old1.slots.put("sound.note", new byte[40000]);
            old1.used = 1;
            tv.presets.put(ID2, old1);
            FakeTv.TvPreset fav = new FakeTv.TvPreset();
            fav.name = "Fav";
            fav.favorite = true;
            fav.slots.put("sound.note", new byte[20000]);
            tv.presets.put(ID3, fav);
            res = PackSender.send(c, lib, p.id, null);
            check(!res.ok && res.needRoom && res.plan.evict.equals(Arrays.asList(ID2)) && res.plan.swap.equals(Arrays.asList(ID3)) && res.plan.need == 72000 && !tv.presets.containsKey(p.id), "a full TV stops before sending anything and says who could go");
            check(PackSender.freeUp(c, res.tv, res.plan.evict) == null && !tv.presets.containsKey(ID2) && tv.presets.containsKey(ID3), "the user agrees, the old preset goes");
            tv.budget = 100000;
            res = PackSender.send(c, lib, p.id, null);
            check(res.ok, "and then it fits: " + res.message);
            // a favorite swap needs the force header
            check(PackSender.freeUp(c, c.state().tv, Arrays.asList(ID3)) == null && !tv.presets.containsKey(ID3), "a favorite is removed with the force header");
            // the TV says full in the middle of a send
            tv.presets.clear();
            tv.budget = 80000;
            FakeTv.TvPreset big = new FakeTv.TvPreset();
            big.name = "Big";
            big.slots.put("sound.note", new byte[1000]);
            tv.presets.put(ID2, big);
            PackSender.Result mid = PackSender.send(c, lib, p.id, null);
            check(mid.ok, "room for it, no stop: " + mid.message);
            // too big for the TV's caps
            PackLibrary.Preset q = lib.create("Huge");
            lib.putSlot(q.id, "icon.com.b", file(dir, "h.bin", new byte[1000]), "png", "");
            TvState caps = c.state().tv;
            check(caps.cap("icon.x") == PackLimits.CAP_ICON, "caps default");
            check(PackSender.send(c, lib, "0123456789ff", null).message.equals("NO SUCH PRESET") && PackSender.send(c, lib, lib.create("Empty").id, null).message.contains("NO FILES"), "no preset, no files");
            tv.failAll401 = true;
            check(PackSender.send(c, lib, p.id, null).message.startsWith("UNPAIRED"), "a TV that says 401 stops the send with the unpaired words");
            tv.failAll401 = false;
            // a TV that is gone
            tv.stop();
            check(!PackSender.send(c, lib, p.id, null).ok, "a TV that is gone");
        } finally {
            tv.stop();
        }
    }
}
