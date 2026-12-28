package com.nokoding.deck;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;

/** 2.44: the AirPlay receiver's plain logic: settings and modes, the session, what a sender says, and the wiring. */
final class Tests244 {
    private Tests244() {}

    private static void section(String s) { LogicTests.section(s); }
    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    static void run() throws IOException {
        config();
        session();
        meta();
        math();
        screens();
        wiring();
    }

    private static void config() {
        section("2.44 AirPlay modes and settings");
        check(AirConfig.clampMode(-1) == AirConfig.OFF && AirConfig.clampMode(7) == AirConfig.OFF && AirConfig.clampMode(2) == AirConfig.TOGGLE, "an unknown mode is off");
        check(AirConfig.MODE_NAMES.length == 3 && "OFF".equals(AirConfig.MODE_NAMES[AirConfig.OFF]) && "ALWAYS ON".equals(AirConfig.MODE_NAMES[AirConfig.ALWAYS]), "the mode names");
        check(!AirConfig.shouldRun(AirConfig.OFF, true) && AirConfig.shouldRun(AirConfig.ALWAYS, false), "OFF never runs, ALWAYS ON ignores the tile");
        check(AirConfig.shouldRun(AirConfig.TOGGLE, true) && !AirConfig.shouldRun(AirConfig.TOGGLE, false), "toggle mode follows the tile");
        check(AirConfig.runsAtBoot(AirConfig.ALWAYS) && !AirConfig.runsAtBoot(AirConfig.TOGGLE) && !AirConfig.runsAtBoot(AirConfig.OFF), "only ALWAYS ON starts at boot");
        check("Visor".equals(AirConfig.cleanName(null)) && "Visor".equals(AirConfig.cleanName("  \n ")) && "My TV".equals(AirConfig.cleanName(" My\u0007 TV ")), "names are cleaned");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 60; i++) big.append('\u00e9');
        check(AirConfig.cleanName(big.toString()).getBytes(StandardCharsets.UTF_8).length <= AirConfig.NAME_BYTES, "a long name is cut at whole characters");
        check(AirConfig.nameChoices("Office").length == AirConfig.NAMES.length && AirConfig.nameChoices("Den").length == AirConfig.NAMES.length + 1, "a custom name joins the list");
        check(AirConfig.delayIndex(AirConfig.DELAY_DEFAULT_MS) == AirConfig.delayIndex(12345), "an unknown latency falls back to the default");
        check(AirConfig.width(false) == 1280 && AirConfig.height(false) == 720 && AirConfig.width(true) == 1920, "720p unless 1080p is chosen");
        String id = AirConfig.newId(new byte[]{(byte) 0xff, 1, 2, 3, 4, 5});
        byte[] hw = AirConfig.hwAddress(id);
        check(AirConfig.validId(id) && "ff0102030405".equals(id) && !AirConfig.validId("xyz") && !AirConfig.validId(null), "the receiver id");
        check(hw.length == 6 && (hw[0] & 3) == 2 && hw[5] == 5, "a locally administered unicast address");
    }

    private static void session() {
        section("2.44 AirPlay session");
        AirSession s = new AirSession();
        check(s.screen() == AirSession.IDLE && !s.busy(), "starts idle");
        s.connected();
        s.audioArrived();
        check(s.screen() == AirSession.AUDIO, "sound alone is the card");
        s.mirrorStarted();
        s.audioArrived();
        check(s.screen() == AirSession.MIRROR, "mirror sound stays on the mirror");
        s.videoStarted();
        check(s.screen() == AirSession.VIDEO, "a video takes over");
        s.videoStopped();
        check(s.screen() == AirSession.AUDIO, "and leaves what else is playing");
        s.connected();
        s.disconnected();
        check(s.screen() == AirSession.AUDIO && s.connections() == 1, "one of two connections dropping changes nothing");
        s.disconnected();
        s.disconnected();
        check(s.screen() == AirSession.IDLE && s.connections() == 0, "the last one ends everything");
        s.connected();
        s.mirrorStarted();
        s.mirrorStopped();
        check(!s.busy(), "stopping the mirror goes idle");
        s.videoStarted();
        s.reset();
        check(!s.busy() && s.connections() == 0, "reset");
    }

    private static byte[] tag(String name, byte[] value) {
        ByteBuffer b = ByteBuffer.allocate(8 + value.length);
        b.put(name.getBytes(StandardCharsets.US_ASCII)).putInt(value.length).put(value);
        return b.array();
    }

    private static byte[] utf(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    private static byte[] join(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static void meta() {
        section("2.44 AirPlay metadata");
        byte[] tags = join(join(tag("minm", utf("Song")), tag("asar", utf("Band"))), tag("asal", utf("Record")));
        AirMeta m = AirMeta.parse(tag("mlit", tags));
        check("Song".equals(m.title) && "Band".equals(m.artist) && "Record".equals(m.album) && !m.isEmpty(), "title, artist and album");
        check(AirMeta.parse(null).isEmpty() && AirMeta.parse(new byte[3]).isEmpty(), "nothing in, nothing out");
        byte[] bad = tag("minm", utf("Song"));
        bad[4] = (byte) 0xff;
        check(AirMeta.parse(bad).isEmpty(), "a lying length is refused");
        check(AirMeta.parse(tag("minm", utf("A\nB"))).title.equals("A B"), "control characters become spaces");
        check(AirMeta.seconds(0, 44100 * 90L) == 90 && AirMeta.seconds(0xFFFFFFFFL - 44099, 44100) == 2 && AirMeta.seconds(88200, 0) == 0, "RTP time wraps and never goes back");
        check("3:07".equals(AirMeta.clock(187)) && "1:02:09".equals(AirMeta.clock(3729)) && "0:00".equals(AirMeta.clock(-5)), "the clock");
        byte[] rec = {3, 'a', '=', '1', 4, 'b', 'b', '=', '2', 9, 'x'};
        Map<String, String> t = AirMeta.txt(rec);
        check(t.size() == 2 && "1".equals(t.get("a")) && "2".equals(t.get("bb")), "TXT records, with a short one ignored");
    }

    private static void math() {
        section("2.44 AirPlay sums");
        check(AirMath.alacConfig().length == 36 && AirMath.aacConfig(8).length == 4 && AirMath.aacConfig(4).length == 2, "codec setup bytes");
        check(AirMath.audioLooksRight(8, 0x8c) && AirMath.audioLooksRight(4, 0xff) && AirMath.audioLooksRight(2, 0x20) && !AirMath.audioLooksRight(4, 0x12) && !AirMath.audioLooksRight(8, 0x70), "noise is refused");
        check(AirMath.gain(-144) == 0f && AirMath.gain(0) == 1f && AirMath.gain(5) == 1f && Math.abs(AirMath.gain(-20) - 0.1f) < 0.001f && AirMath.gain(Float.NaN) == 0f, "volume");
        check(Arrays.equals(AirMath.fit(1280, 720, 1920, 1080), new int[]{0, 0, 1920, 1080}), "16:9 fills the screen");
        check(Arrays.equals(AirMath.fit(1080, 1920, 1920, 1080), new int[]{656, 0, 607, 1080}), "a tall phone gets side bars");
        check(Arrays.equals(AirMath.fit(0, 0, 100, 50), new int[]{0, 0, 100, 50}), "no size yet");
        ByteBuffer key = ByteBuffer.wrap(new byte[]{0, 0, 0, 1, 0x67, 1, 2}), other = ByteBuffer.wrap(new byte[]{0, 0, 0, 1, 0x41, 1, 2});
        check(AirMath.isKeyframe(key, 7, false) && !AirMath.isKeyframe(other, 7, false), "H.264 key pictures");
        check(AirMath.isKeyframe(ByteBuffer.wrap(new byte[]{0, 0, 1, 0x40, 1}), 5, true) && !AirMath.isKeyframe(ByteBuffer.wrap(new byte[]{0, 0, 1, 0x02, 1}), 5, true), "H.265 key pictures");
    }

    private static void screens() {
        section("2.44 AirPlay in Setup, the control center and the tutorial");
        check(Arrays.asList(SetupMap.rows("casting")).contains("AIRPLAY"), "the AirPlay row");
        check(Arrays.equals(SetupMap.rows("castadv"), new String[]{"RESOLUTION", "PICTURE TIMING", "H.265", "AUDIO LATENCY", "PICTURE FIT", "OVERSCAN SIZE", "OVERSCAN WIDTH", "OVERSCAN HEIGHT", "RESET OVERSCAN", "LOG"}), "its advanced rows");
        check("system".equals(SetupMap.parent("casting")) && "casting".equals(SetupMap.parent("castadv")) && "casting".equals(SetupMap.screenOf("AIRPLAY")), "Back and deep links");
        CcModel.Tile tile = CcModel.byId("d.airplay");
        check(tile != null && tile.section == CcModel.QUICK && tile.kind == CcModel.TOGGLE && tile.span == 1, "the QUICK tile");
        int all = TutorialModel.count();
        TutorialModel.Lesson lesson = TutorialModel.byId("airplay");
        check(lesson != null && TutorialModel.indexOf("done") == all - 1 && TutorialModel.indexOf("airplay") == all - 2, "the tutorial lesson is next to last");
        String text = lesson == null ? "" : String.join(" ", lesson.lines);
        check(text.contains("Netflix") && text.contains("Apple TV") && text.contains("ALWAYS ON") && text.contains("CONTROL CENTER TOGGLE"), "it says both modes and what cannot be received");
        try {
            TutorialModel.airPlay(false);
            check(TutorialModel.count() == all - 1 && TutorialModel.byId("airplay") == null && "done".equals(TutorialModel.get(all - 2).id) && TutorialModel.get(all - 1) == null, "the public build leaves it out");
        } finally {
            TutorialModel.airPlay(true);
        }
    }

    private static String src(File f) throws IOException { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    private static void wiring() throws IOException {
        section("2.44 AirPlay wiring");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        File deck = new File(dir).getParentFile().getParentFile().getParentFile().getParentFile();
        String mf = src(new File(deck, "AndroidManifest.xml")), build = src(new File(deck, "tools/build.sh"));
        int a = mf.indexOf("VISOR_NET:BEGIN"), b = mf.lastIndexOf("VISOR_NET:END");
        int service = mf.indexOf(".AirPlayService"), activity = mf.indexOf(".MirrorActivity");
        check(a >= 0 && b > a && service >= 0 && activity >= 0, "the service and the screen are declared");
        check(mf.contains("android:process=\":cast\""), "in their own process");
        check(build.contains("AirPlay*.java") && build.contains("MirrorActivity.java") && build.contains("libdeckair.so"), "the public build leaves the classes and the library out");
        check(src(new File(dir, "LinkBootReceiver.java")).contains("AirControl.onStartUp("), "ALWAYS ON starts after boot");
        check(src(new File(dir, "CcHost.java")).contains("AirControl.toggle(") && src(new File(dir, "HomeActivity.java")).contains("AirControl.setMode("), "the tile and Setup drive the service");
    }
}
