package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** 2.49: the music screen. The rules, the numbers of the look and some guards over the sources. Nothing here ran on a TV. */
final class Tests249 {
    private Tests249() {}

    static void run() {
        music();
        pick();
        inSaver();
        over();
        keys();
        bars();
        look();
        guards();
    }

    private static void music() {
        section("2.49 what counts as music");
        check(MusicPick.isMusic("com.spotify.tv.android", -1, 0) && MusicPick.isMusic("com.google.android.youtube.tvmusic", 2, 0), "known music apps, whatever Android files them under");
        check(MusicPick.isMusic("a.b", MusicPick.CATEGORY_AUDIO, 0) && MusicPick.isMusic("a.b", -1, MusicPick.CONTENT_MUSIC), "the audio category, or a playback marked as music");
        check(!MusicPick.isMusic("a.b", -1, 0) && !MusicPick.isMusic(null, MusicPick.CATEGORY_AUDIO, 0), "an app Visor does not know says nothing");
        check(!MusicPick.isMusic("com.google.android.youtube.tv", MusicPick.CATEGORY_AUDIO, MusicPick.CONTENT_MUSIC) && !MusicPick.isMusic("com.netflix.ninja", -1, MusicPick.CONTENT_MUSIC), "a video app never counts");
        check(!MusicPick.isMusic("a.b", MusicPick.CATEGORY_AUDIO, MusicPick.CONTENT_MOVIE) && MusicPick.videoApp("a.b", MusicPick.CATEGORY_VIDEO) && !MusicPick.videoApp("com.spotify.tv.android", MusicPick.CATEGORY_VIDEO), "a film does not either");
        check(MusicPick.playingState(3) && MusicPick.playingState(6) && !MusicPick.playingState(0) && !MusicPick.playingState(1) && !MusicPick.playingState(2) && !MusicPick.playingState(7), "stopped, paused and error are not playing");
    }

    private static void pick() {
        section("2.49 which source is shown");
        MusicPick p = new MusicPick();
        check(p.pick(1000) == null, "nothing heard");
        p.update("a", MusicPick.SRC_SESSION, true, 1000, 0);
        p.update("b", MusicPick.SRC_AIRPLAY, true, 2000, 0);
        check(p.pick(3000).id.equals("a"), "music in a TV app comes before AirPlay (2.54)");
        p.update("a", MusicPick.SRC_SESSION, true, 4000, 0);
        p.update("c", MusicPick.SRC_SESSION, true, 4000, 0);
        check(p.pick(4000).id.equals("c"), "between two apps the one that started last wins");
        p.update("a", MusicPick.SRC_SESSION, true, 4500, 0);
        check(p.pick(4500).id.equals("c"), "still playing is not starting");
        p.drop("c");
        p.update("b", MusicPick.SRC_AIRPLAY, false, 5000, 0);
        check(p.pick(5000).id.equals("a"), "a pause hands over to the one that plays");
        p.gone("a", 6000);
        check(p.pick(6000).id.equals("a") && !p.pick(6000).playing, "with none playing, the one that stopped last");
        check(p.pick(6000 + MusicPick.KEEP_MS - 1) != null && p.pick(6000 + MusicPick.KEEP_MS) == null, "it goes after five minutes");
        p.prune(6000 + MusicPick.KEEP_MS);
        check(p.size() == 1, "a source that is gone and old is forgotten");
        MusicPick q = new MusicPick();
        q.update("old", MusicPick.SRC_SESSION, false, 1000000, 0);
        check(q.pick(1000000) == null, "first seen paused at an unknown time is not shown");
        q.update("new", MusicPick.SRC_SESSION, false, 1000000, 990000);
        check(q.pick(1000000).id.equals("new"), "paused a moment ago is shown");
    }

    private static void inSaver() {
        section("2.49 in the screensaver");
        check(MusicGate.inSaver(true, true, false, false, false), "music takes the clock's place");
        check(!MusicGate.inSaver(false, true, false, false, false) && !MusicGate.inSaver(true, false, false, false, false), "off, or no music");
        check(!MusicGate.inSaver(true, true, true, false, false) && !MusicGate.inSaver(true, true, false, true, false) && !MusicGate.inSaver(true, true, false, false, true), "a note scene, a code card and a cast picture come first");
    }

    private static MusicGate.Over idle() {
        MusicGate.Over o = new MusicGate.Over();
        o.enabled = o.screenOn = o.playing = true;
        o.idleMs = 2 * 60000L;
        return o;
    }

    private static void over() {
        section("2.49 MUSIC SCREEN AFTER over another app");
        check(MusicGate.afterMs(MusicGate.AFTER_DEFAULT) == 2 * 60000L && MusicGate.afterMs(0) == 0 && MusicGate.afterMs(99) == 2 * 60000L && MusicGate.AFTER_NAMES.length == MusicGate.AFTER_MIN.length, "off, 1, 2, 5, 10 minutes, default 2");
        check(MusicGate.open(idle()), "music playing and nobody there");
        MusicGate.Over o = idle(); o.idleMs--; check(!MusicGate.open(o), "not before the time");
        o = idle(); o.after = 0; check(!MusicGate.open(o), "off");
        o = idle(); o.video = true; check(!MusicGate.open(o) && MusicGate.blocked(o), "never over a video");
        o = idle(); o.game = true; check(!MusicGate.open(o) && MusicGate.blocked(o), "never over a game");
        o = idle(); o.prompt = true; check(!MusicGate.open(o) && MusicGate.blocked(o), "never over a menu or a prompt");
        o = idle(); o.noteScene = true; check(!MusicGate.open(o) && MusicGate.blocked(o), "a note scene comes first");
        o = idle(); o.codeCard = true; check(!MusicGate.open(o) && MusicGate.blocked(o), "a code card comes first");
        o = idle(); o.castPicture = true; check(!MusicGate.open(o) && MusicGate.blocked(o), "a cast picture comes first");
        o = idle(); o.dreaming = true; check(!MusicGate.open(o), "not under a screensaver");
        o = idle(); o.screenOn = false; check(!MusicGate.open(o), "not with the screen off");
        o = idle(); o.enabled = false; check(!MusicGate.open(o), "not when the music screen is off");
        o = idle(); o.frontUnknown = true; check(!MusicGate.open(o) && !MusicGate.blocked(o), "an unknown app is not covered");
        o = idle(); o.playing = false; check(!MusicGate.open(o) && !MusicGate.blocked(o), "paused music does not open it, and does not close it");
        o = idle(); o.noteCards = true; check(!MusicGate.open(o) && !MusicGate.blocked(o), "a note card delays it, and may show over it");
    }

    private static void keys() {
        section("2.49 keys on the music screen");
        check(MusicGate.key(23, false) == MusicGate.ACT_TOGGLE && MusicGate.key(96, false) == MusicGate.ACT_TOGGLE && MusicGate.key(85, false) == MusicGate.ACT_TOGGLE, "OK, A and play pause");
        check(MusicGate.key(21, false) == MusicGate.ACT_PREV && MusicGate.key(22, false) == MusicGate.ACT_NEXT, "left and right");
        check(MusicGate.key(19, false) == MusicGate.ACT_VOL_UP && MusicGate.key(20, false) == MusicGate.ACT_VOL_DOWN && MusicGate.key(24, false) == MusicGate.ACT_VOLUME_KEY, "up, down and the volume keys");
        check(MusicGate.key(4, false) == MusicGate.ACT_LEAVE && MusicGate.key(97, false) == MusicGate.ACT_LEAVE && MusicGate.key(8, false) == MusicGate.ACT_LEAVE, "Back, B and any other key leave");
        check(MusicGate.key(3, false) == MusicGate.ACT_LEAVE_PASS && MusicGate.key(110, false) == MusicGate.ACT_LEAVE_PASS && MusicGate.key(23, true) == MusicGate.ACT_LEAVE_PASS, "Home, the PS button and the menu key leave and still work");
        check(MusicGate.stays(MusicGate.ACT_TOGGLE) && MusicGate.stays(MusicGate.ACT_VOLUME_KEY) && !MusicGate.stays(MusicGate.ACT_LEAVE) && !MusicGate.stays(MusicGate.ACT_LEAVE_PASS), "which keys keep the screen");
        check(MusicGate.hat(-1, 0) == MusicGate.ACT_PREV && MusicGate.hat(1, 0) == MusicGate.ACT_NEXT && MusicGate.hat(0, -1) == MusicGate.ACT_VOL_UP && MusicGate.hat(0, 0) == 0, "a pad's D-pad");
    }

    private static void bars() {
        section("2.49 bars and blur");
        float[] a = new float[40], b = new float[40];
        MusicWave.calm(a, 40, 3.0);
        MusicWave.calm(b, 40, 3.4);
        boolean in = true, moved = false;
        for (int i = 0; i < 40; i++) {
            in &= a[i] >= 0 && a[i] <= 1;
            moved |= Math.abs(a[i] - b[i]) > 0.02f;
        }
        check(in && moved, "CALM bars stay in range and move");
        byte[] f = new byte[1024];
        check(!MusicWave.fft(f, a, 40), "silence is silence");
        for (int i = 2; i < f.length; i++) f[i] = 40;
        check(MusicWave.fft(f, a, 40) && a[20] > 0 && a[20] <= 1, "sound gives bars");
        check(!MusicWave.fft(new byte[2], a, 40), "too little data is not sound");
        float[] shown = new float[1], target = {1f};
        MusicWave.ease(shown, target, 1, 0.01f);
        float rose = shown[0];
        target[0] = 0;
        MusicWave.ease(shown, target, 1, 0.01f);
        check(rose > 0 && rose <= 1 && shown[0] < rose && shown[0] > 0 && !MusicWave.flat(shown, 1), "they rise and then fall slowly");
        MusicWave.Silence s = new MusicWave.Silence();
        check(!s.calm(false, true, 0) && !s.calm(false, true, 1999) && s.calm(false, true, 2000), "two quiet seconds under music: CALM");
        check(!s.calm(true, true, 2100) && s.heardOnce() && !s.calm(false, false, 9000), "sound brings REAL back, and a pause is not a fault");

        int[] px = new int[25];
        for (int i = 0; i < 25; i++) px[i] = 0xFF000000;
        px[12] = 0xFFFFFFFF;
        MusicBlur.blur(px, 5, 5, 1, 2);
        check((px[12] & 255) < 255 && (px[11] & 255) > 0 && (px[0] >>> 24) == 255, "the blur spreads light and stays opaque");
        int[] flat = {0xFF204060, 0xFF204060, 0xFF204060, 0xFF204060};
        MusicBlur.blur(flat, 2, 2, 7, 3);
        check(flat[0] == 0xFF204060 && flat[3] == 0xFF204060, "one colour stays that colour, also with a radius wider than the picture");
    }

    private static void look() {
        section("2.49 the look");
        check(MusicLook.STYLE_NAMES.length == 2 && MusicLook.STYLE_NAMES[MusicLook.clampStyle(9)].equals("NEON") && MusicLook.BARS_NAMES[MusicLook.clampBars(-1)].equals("REAL") && MusicLook.clampBars(2) == MusicLook.BARS_OFF, "NEON and REAL are the defaults");
        check(MusicLook.shade(100, 0.9f) >= MusicLook.shade(20, 0.9f) && MusicLook.shade(30, 0.9f) * 0 == 0 && (1 - MusicLook.shade(10, 0.9f)) * 0.9f <= MusicLook.BG_MAX_LUMA + 0.001f, "a white cover's background is still dark");
        check(MusicLook.shade(0, 0f) == MusicLook.BG_MIN_SHADE && MusicLook.shade(200, 1f) == MusicLook.BG_MAX_SHADE, "the shade has a floor and a ceiling");
        check(MusicLook.scroll(1000, 500, 0.07f) == 0 && MusicLook.scroll(MusicLook.SCROLL_WAIT_MS + 1000, 500, 0.07f) > 0 && MusicLook.scroll(MusicLook.SCROLL_WAIT_MS + 1000, 500, 0.07f) <= 500, "a long title waits, then scrolls");
        check(MusicLook.glitchAt(0) >= MusicLook.GLITCH_EVERY_MS && MusicLook.glitchAt(1) > MusicLook.glitchAt(0) + MusicLook.GLITCH_MS, "the glitch is rare");
        int dark = MusicLook.readable(0xFF100040), black = MusicLook.readable(0xFF000000);
        check(MusicLook.luma(dark) >= MusicLook.ACCENT_MIN_LUMA && MusicLook.luma(black) >= MusicLook.ACCENT_MIN_LUMA && (dark & 255) > ((dark >> 8) & 255), "a dark accent is lifted and keeps its hue");
        int[] out = new int[2];
        int[] grey = {0xFF808080, 0xFFFFFFFF, 0xFF000000, 0xFF202020};
        MusicLook.accents(grey, 0xFFFF2E88, 0xFF22D3EE, out);
        check(out[0] == MusicLook.readable(0xFFFF2E88) && out[1] == MusicLook.readable(0xFF22D3EE), "a grey cover takes the theme's colours");
        int[] two = {0xFFE02020, 0xFFE02020, 0xFFE02020, 0xFF2040E0, 0xFF2040E0};
        MusicLook.accents(two, 0, 0, out);
        check(((out[0] >> 16) & 255) > (out[0] & 255) && (out[1] & 255) > ((out[1] >> 16) & 255), "a red and blue cover gives red and blue");
    }

    private static String read(String dir, String name) throws IOException {
        return new String(Files.readAllBytes(new File(dir, name).toPath()), StandardCharsets.UTF_8);
    }

    private static void guards() {
        section("2.49 guards");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            boolean quiet = true;
            for (String n : new String[]{"MusicHub.java", "MusicView.java", "MusicScreen.java", "MusicBars.java", "MusicPainter.java", "DreamRoot.java", "AirPlayService.java"}) {
                for (String line : read(dir, n).split("\n")) {
                    if (!line.matches(".*(Log\\.[deivw]\\(|LinkLog|\\.say\\().*")) continue;
                    quiet &= !line.matches("(?i).*\\+\\s*[\\w.]*(title|artist|album|song)\\b.*");
                }
            }
            check(quiet, "no song title, artist or album goes into a log");
            String all = read(dir, "MusicHub.java") + read(dir, "MusicView.java") + read(dir, "MusicScreen.java") + read(dir, "MusicPainter.java");
            check(!all.contains("java.net.") && !all.toLowerCase().contains("api.spotify"), "no web call");
            String mf = read(dir, "../../../../AndroidManifest.xml");
            int a = mf.indexOf("MODIFY_AUDIO_SETTINGS\" />"), begin = mf.lastIndexOf("VISOR_NET:BEGIN", a), end = mf.indexOf("VISOR_NET:END", a);
            check(a > 0 && begin >= 0 && end > a && mf.lastIndexOf("VISOR_NET:END", a) < begin, "MODIFY_AUDIO_SETTINGS is inside the private block");
            String dream = read(dir, "DeckDream.java");
            check(dream.indexOf("r.musicKey(e)") > 0 && dream.indexOf("r.musicKey(e)") < dream.indexOf("wakeKey"), "the screensaver asks the music screen before a key wakes it");
            String ps = read(dir, "PsService.java");
            check(ps.contains("music.start()") && ps.contains("music.destroy()") && ps.contains("ms.swallow(e)"), "the PS menu service runs the music screen over apps");
        } catch (IOException e) {
            check(false, "sources not readable: " + e);
        }
    }
}
