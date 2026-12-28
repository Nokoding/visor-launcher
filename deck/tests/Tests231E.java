package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.file.Files;

/** 2.23.1 stage 5: NOTE SOUND FILE (pure part: names, scan, resolve, row values). */
final class Tests231E {
    private Tests231E() {}

    static void run() {
        section("2.23.1 NOTE SOUND FILE");
        check(NoteSoundFile.audioName("ping.wav") && NoteSoundFile.audioName("Ping.OGG") && NoteSoundFile.audioName("a.mp3") && !NoteSoundFile.audioName("a.txt")
                && !NoteSoundFile.audioName(".hidden.wav") && !NoteSoundFile.audioName("../a.wav") && !NoteSoundFile.audioName("a/b.wav") && !NoteSoundFile.audioName(""), "audio names: three extensions, plain names only");
        String[] p = NoteSoundFile.parse("Arcade/note.wav");
        check(p != null && p[0].equals("Arcade") && p[1].equals("note.wav"), "a saved choice splits into pack and file");
        check(NoteSoundFile.parse("") == null && NoteSoundFile.parse(null) == null && NoteSoundFile.parse("note.wav") == null && NoteSoundFile.parse("a/b/c.wav") == null
                && NoteSoundFile.parse("../x/a.wav") == null && NoteSoundFile.parse("a/..") == null && NoteSoundFile.parse("a/b.exe") == null && NoteSoundFile.parse(".h/a.wav") == null, "bad choices are refused, no path tricks");
        try {
            File d = Files.createTempDirectory("packs").toFile();
            File a = new File(d, "Arcade"), b = new File(d, "zeta"), hid = new File(d, ".hidden");
            a.mkdirs(); b.mkdirs(); hid.mkdirs();
            Files.write(new File(a, "note.wav").toPath(), new byte[]{1, 2, 3});
            Files.write(new File(a, "move.ogg").toPath(), new byte[]{1});
            Files.write(new File(a, "pack.json").toPath(), new byte[]{1});
            Files.write(new File(a, "empty.wav").toPath(), new byte[0]);
            Files.write(new File(b, "Ding.mp3").toPath(), new byte[]{1, 2});
            Files.write(new File(hid, "x.wav").toPath(), new byte[]{1});
            Files.write(new File(d, "loose.wav").toPath(), new byte[]{1});
            File big = new File(a, "big.wav");
            Files.write(big.toPath(), new byte[(int) NoteSoundFile.MAX_BYTES + 1]);
            String[] list = NoteSoundFile.scan(d);
            check(java.util.Arrays.equals(list, new String[]{"Arcade/move.ogg", "Arcade/note.wav", "zeta/Ding.mp3"}), "the scan lists sound files in pack folders, sorted: " + java.util.Arrays.toString(list));
            check(NoteSoundFile.resolve(d, "Arcade/note.wav") != null && NoteSoundFile.resolve(d, "Arcade/big.wav") == null && NoteSoundFile.resolve(d, "Arcade/gone.wav") == null
                    && NoteSoundFile.resolve(d, "Arcade/empty.wav") == null && NoteSoundFile.resolve(d, "../x.wav") == null && NoteSoundFile.resolve(null, "Arcade/note.wav") == null, "resolve gives the file only when it is there, small and not empty");
            String[] ch = NoteSoundFile.choices(list);
            check(ch.length == 4 && ch[0].equals("DEFAULT") && ch[1].equals("ARCADE/MOVE.OGG"), "the row starts with DEFAULT");
            check(NoteSoundFile.indexOf(list, "Arcade/note.wav") == 2 && NoteSoundFile.indexOf(list, "") == 0 && NoteSoundFile.indexOf(list, "gone/a.wav") == 0 && NoteSoundFile.indexOf(list, null) == 0, "a saved choice finds its row, a missing one falls back to DEFAULT");
            check(NoteSoundFile.specAt(list, 0).isEmpty() && NoteSoundFile.specAt(list, 2).equals("Arcade/note.wav") && NoteSoundFile.specAt(list, 9).isEmpty(), "a row position gives the text to save");
            check(NoteSoundFile.scan(null).length == 0 && NoteSoundFile.scan(new File(d, "nothing")).length == 0, "no folder, no files");
        } catch (Exception e) {
            check(false, "temp folder test: " + e);
        }
    }
}
