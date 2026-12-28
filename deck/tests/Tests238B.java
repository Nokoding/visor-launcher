package com.nokoding.deck;

import java.io.File;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.38: the DISCORD card layout, the new rows, the sounds, the manifest and source guards. Nothing here ran on a TV. */
final class Tests238B {
    private Tests238B() {}

    static void run() throws Exception {
        layout();
        rows();
        guards();
    }

    private static void layout() {
        section("2.38 DISCORD card layout");
        float[] out = new float[20];
        check(DiscordLayout.toastCards(1080, 1f, false, 3, out) == 3 && out[0] == DiscordLayout.MARGIN && out[1] == DiscordLayout.MARGIN
                && out[5] == DiscordLayout.MARGIN + DiscordLayout.CARD_H + DiscordLayout.GAP, "top left, newest at the top, the rest below");
        DiscordLayout.toastCards(1080, 1f, true, 2, out);
        check(out[1] == 1080 - DiscordLayout.MARGIN - DiscordLayout.CARD_H && out[5] < out[1], "bottom left stacks upward");
        check(DiscordLayout.toastCards(1080, 1f, false, 9, out) == 5, "no more than the array holds");
        DiscordLayout.toastCards(720, 2f / 3f, false, 5, out);
        check(out[4 * 4 + 1] + out[4 * 4 + 3] <= 720, "five cards fit a 720p screen");
        check(DiscordLayout.sceneCards(1920, 1080, 1f, 5, out) == 4 || DiscordLayout.sceneCards(1920, 1080, 1f, 5, out) == 5, "the scene keeps them on screen");
        int n = DiscordLayout.sceneCards(1920, 1080, 1f, 5, out);
        check(out[0] >= 960 && out[(n - 1) * 4 + 1] + out[(n - 1) * 4 + 3] <= 1080, "in the right half");
        check(DiscordLayout.slide(0f, 40, 680) == -720f && DiscordLayout.slide(1f, 40, 680) == 0f && DiscordLayout.slide(2f, 40, 680) == 0f, "slides in from off the left edge");
        check(DiscordLayout.subLine("srv", "conv", "me").equals("srv") && DiscordLayout.subLine("", "#general", "me").equals("#general")
                && DiscordLayout.subLine("", "me", "me").isEmpty() && DiscordLayout.subLine(null, null, "me").isEmpty(), "the server or channel line");
        float[] p = new float[3];
        DiscordLayout.avatar(40, 40, DiscordLayout.CARD_H, 1f, p);
        check(p[0] - p[2] == 60 && p[0] + p[2] < DiscordLayout.textLeft(40, 1f), "the avatar sits left of the text");
        DiscordLayout.badge(40, 40, DiscordLayout.CARD_W, 1f, p);
        check(p[0] + p[2] <= 40 + DiscordLayout.CARD_W && p[1] >= 40 && DiscordLayout.nameRight(40, DiscordLayout.CARD_W, 1f) < p[0], "the badge is in the corner and the name stops before it");
        for (boolean sub : new boolean[]{true, false}) {
            check(DiscordLayout.textBase(sub, 1) + 8 <= DiscordLayout.CARD_H && DiscordLayout.textBase(sub, 0) > (sub ? DiscordLayout.subBase() : DiscordLayout.nameBase(false)), "two message lines fit, sub " + sub);
        }
        check(DiscordLayout.textWidth(DiscordLayout.CARD_W, 1f) > 500 && DiscordLayout.TEXT_SIZE >= 28, "readable from a couch");
    }

    private static void rows() {
        section("2.38 rows and sounds");
        for (String row : new String[]{"NOTE STYLE", "VOICE REPLY", "REPLY KEY", "MUTE GOOGLE BEEP", "REPLY LANGUAGE", "SEND WITHOUT REVIEW", "MICROPHONE ACCESS", "REPLY TEST NOTE"}) {
            String screen = SetupMap.screenOf(row);
            check(screen != null && RowHelp.of("settings", row) != null, "row and help: " + row);
        }
        check(SetupMap.NOTES.equals(SetupMap.screenOf("NOTE STYLE")) && SetupMap.NOTES_ADV.equals(SetupMap.screenOf("REPLY KEY")), "style on the normal screen, the reply key under ADVANCED");
        check(SoundMap.index("listen_start") == SoundMap.LISTEN_START && SoundMap.index("listen_stop") == SoundMap.LISTEN_STOP, "two new sound ids");
        check(Synth.pcm(SoundMap.LISTEN_START).length > 1000 && Synth.pcm(SoundMap.LISTEN_STOP).length > 1000, "with built in tones");
        SoundMap m = SoundMap.resolve("p", new String[]{"listen_start.ogg", "listen_stop.wav"}, null);
        check("listen_start.ogg".equals(m.file[SoundMap.LISTEN_START]) && "listen_stop.wav".equals(m.file[SoundMap.LISTEN_STOP]), "a pack can replace them");
    }

    private static void guards() throws Exception {
        section("2.38 guards");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        File d = new File(dir);
        String run = Tests232A.rd(new File(d, "VoiceRunner.java")), hub = Tests232A.rd(new File(d, "NoteHub.java"));
        check(run.contains("createSpeechRecognizer(") && !run.contains("startActivity"), "speech runs inside Visor, never the Google screen");
        boolean activity = false;
        for (File f : d.listFiles()) if (f.getName().endsWith(".java")) {
            String s = Tests232A.rd(f);
            activity |= s.contains("RecognizerIntent.ACTION_RECOGNIZE_SPEECH") && (s.contains("startActivityForResult") || s.contains("startActivity(i"));
        }
        check(!activity, "no file starts the recognizer as an activity");
        check(hub.contains("runner.start(") && hub.contains("voiceKeys(e, pad, down)") && hub.contains("dropReply();"), "the hub wires the reply");
        File deck = d.getParentFile().getParentFile().getParentFile().getParentFile();
        String mf = Tests232A.rd(new File(deck, "AndroidManifest.xml"));
        int a = mf.indexOf("RECORD_AUDIO\" />"), begin = mf.lastIndexOf("VISOR_NET:BEGIN", a), end = mf.indexOf("VISOR_NET:END", a);
        check(a > 0 && begin >= 0 && end > a && mf.lastIndexOf("VISOR_NET:END", a) < begin, "RECORD_AUDIO is inside the private block");
        String pub = mf.replaceAll("(?s)<!-- VISOR_NET:BEGIN.*?VISOR_NET:END -->", "");
        check(!pub.contains("uses-permission android:name=\"android.permission.RECORD_AUDIO\"") && !pub.contains("permission.INTERNET\" />"), "the public manifest has neither");
    }
}
