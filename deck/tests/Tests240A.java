package com.nokoding.deck;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.40: DeckThemes sound packs, kept APKs, ROLL BACK, the settings file, the emergency key, the crash guard. Nothing here ran on a TV. */
final class Tests240A {
    private Tests240A() {}

    static void run() throws Exception {
        steam();
        zips();
        kept();
        rollback();
        backup();
        chord();
        crash();
    }

    private static SoundMap pack(String json, String... files) { return SoundMap.resolve("p", files, json); }

    private static void steam() {
        section("2.40 sound packs: the DeckThemes AudioLoader format");
        check(SteamSounds.NAMES.length == SoundMap.EVENTS.length && SoundMap.BUILTIN_VOL.length == SoundMap.EVENTS.length, "every event has a row and a volume");
        boolean all = true;
        for (String[] n : SteamSounds.NAMES) all &= n != null;
        check(all, "no row is missing");
        SoundMap m = pack("{\"name\":\"Neo\",\"author\":\"A\",\"version\":\"v1\",\"manifest_version\":2,\"mappings\":{\"deck_ui_navigation.wav\":[\"a.wav\",\"b.ogg\",\"gone.wav\"]}}", "a.wav", "b.ogg", "pack.json");
        check(m.name.equals("Neo") && m.author.equals("A") && m.version.equals("v1") && !m.legacy && !m.music, "name, author and version are read");
        check(Arrays.equals(m.files[SoundMap.MOVE], new String[]{"a.wav", "b.ogg"}) && m.file[SoundMap.MOVE].equals("a.wav"), "a mapping keeps every file that is there, for a random pick");
        check(m.file[SoundMap.SELECT] == null, "a sound the pack lacks keeps Visor's default");
        m = pack("{\"name\":\"Direct\"}", "deck_ui_default_activation.wav", "deck_ui_show_modal.ogg", "deck_ui_slider_up.wav", "deck_ui_who_knows.wav", "pack.json");
        check("deck_ui_default_activation.wav".equals(m.file[SoundMap.SELECT]) && "deck_ui_show_modal.ogg".equals(m.file[SoundMap.MENU_OPEN])
                && "deck_ui_slider_up.wav".equals(m.file[SoundMap.SLIDER_UP]) && m.found() == 4, "Steam file names work without a mapping, with any audio ending, and unknown names are ignored");
        check("deck_ui_show_modal.ogg".equals(m.file[SoundMap.FLYOUT_OPEN]), "show modal stands in for the flyout when there is no fly in sound");
        m = pack("{\"ignore\":[\"deck_ui_navigation.wav\"]}", "deck_ui_navigation.wav", "deck_ui_tile_scroll.wav");
        check(m.file[SoundMap.MOVE] == null && "deck_ui_tile_scroll.wav".equals(m.file[SoundMap.WHEEL_TICK]), "an ignored name keeps Visor's default");
        m = pack("{\"mappings\":{\"deck_ui_toast.wav\":[]}}", "deck_ui_toast.wav");
        check(m.file[SoundMap.NOTE] == null, "a mapping with no files is respected");
        m = pack("{\"mappings\":{\"listen_start.wav\":[\"in/x.wav\"],\"deck_ui_message_toast.wav\":[\"../x.wav\"]}}", "in/x.wav");
        check("in/x.wav".equals(m.file[SoundMap.LISTEN_START]) && m.file[SoundMap.NOTE] == null, "Visor only ids can be mapped, files may sit in a folder, and a path cannot leave the pack");
        m = pack("{\"name\":\"Old\",\"map\":{\"error\":\"boom.mp3\"},\"volume\":{\"move\":0.5}}", "boom.mp3", "move.wav");
        check(m.legacy && "boom.mp3".equals(m.file[SoundMap.ERROR]) && "move.wav".equals(m.file[SoundMap.MOVE]) && m.volume[SoundMap.MOVE] == 0.5f, "an old Visor pack loads as before");
        m = pack("{\"music\":true}", "menu_music.mp3");
        check(m.music && m.found() == 0, "a music pack fills no sound");
        check(SoundMap.packPath("a/b/c.wav") && !SoundMap.packPath("a/b/c/d.wav") && !SoundMap.packPath("/a.wav") && !SoundMap.packPath(".x/a.wav"), "the folder depth and dot rules");
        check(SteamSounds.stem("Deck_UI_Toast.M4A").equals("deck_ui_toast"), "the stem drops the ending");
    }

    private static File zip(File dir, String name, String... entries) throws Exception {
        File f = new File(dir, name);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            for (String e : entries) {
                z.putNextEntry(new ZipEntry(e));
                z.write(e.endsWith("pack.json") ? "{\"name\":\"Z\"}".getBytes("UTF-8") : new byte[]{1, 2, 3});
                z.closeEntry();
            }
        }
        return f;
    }

    private static void zips() throws Exception {
        section("2.40 sound packs: a DeckThemes zip installs as it is");
        File dir = Files.createTempDirectory("deck240").toFile();
        File packs = new File(dir, "packs");
        check(packs.mkdirs(), "temp folder");
        PackZip.Result r = PackZip.extract(zip(dir, "a.zip", "repo-main/My Pack/pack.json", "repo-main/My Pack/nav/n.wav", "repo-main/My Pack/deck_ui_toast.wav", "repo-main/README.md", "repo-main/other.wav"), packs);
        check(r.ok && r.name.equals("My Pack") && new File(packs, "My Pack/nav/n.wav").isFile() && new File(packs, "My Pack/pack.json").isFile()
                && !new File(packs, "My Pack/other.wav").exists(), "the folder that holds pack.json is the pack, with its sub folders: " + r);
        r = PackZip.extract(zip(dir, "two.zip", "A/pack.json", "A/move.wav", "B/pack.json", "B/move.wav"), packs);
        check(!r.ok && r.error.equals("MORE THAN ONE PACK IN ZIP"), "two packs in one zip are refused");
        r = PackZip.extract(zip(dir, "bad.zip", "pack.json", "../evil.wav"), packs);
        check(!r.ok && !new File(dir, "evil.wav").exists(), "a path that leaves the folder still rejects the zip");
        PackZip.deleteTree(dir, dir.getParentFile());
    }

    private static void kept() {
        section("2.40 updates: exactly one previous APK is kept");
        check(KeepApks.name("2.40", 46).equals("deck-2.40-c46.apk") && KeepApks.code("deck-2.40-c46.apk") == 46 && KeepApks.version("deck-2.40-c46.apk").equals("2.40"), "the file name carries version and code");
        check(KeepApks.code("deck.apk") == -1 && KeepApks.code(null) == -1 && KeepApks.name("../x", 1).equals("deck-..-c1.apk") && !KeepApks.name("a/b", 2).contains("/"), "other names are not ours and a version cannot make a path");
        String[] files = {"deck-2.37-c43.apk", "deck-2.38-c44.apk", "deck-2.39-c45.apk", "deck-2.40-c46.apk", "incoming.apk"};
        check(KeepApks.previous(files, 46).equals("deck-2.39-c45.apk"), "the previous one is the newest older one");
        check(KeepApks.delete(files, 46).equals(Arrays.asList("deck-2.37-c43.apk", "deck-2.38-c44.apk", "incoming.apk")), "older ones and leftovers go");
        check(KeepApks.previous(new String[]{"deck-2.40-c46.apk"}, 46).isEmpty() && KeepApks.previous(null, 46).isEmpty(), "none kept yet");
    }

    private static void rollback() {
        section("2.40 ROLL BACK");
        check(RollbackPlan.CMD.equals("pm rollback-app com.nokoding.deck"), "the command");
        check(RollbackPlan.installCommand("/sdcard/a.apk", 5).equals("cat '/sdcard/a.apk' | pm install -r --enable-rollback -S 5"), "updates over Visor's adb switch rollback on");
        check(RollbackPlan.result(true, "Success") == RollbackPlan.DONE && RollbackPlan.result(true, "Failure [x]") == RollbackPlan.FAILED
                && RollbackPlan.result(false, "") == RollbackPlan.FAILED && RollbackPlan.result(false, "No available rollbacks for x") == RollbackPlan.NO_ROLLBACK, "the answer is judged honestly");
        String m = RollbackPlan.manual("deck-2.39-c45.apk");
        check(m.indexOf("enable com.google.android.apps.tv.launcherx") > 0 && m.indexOf("enable com.google.android.apps.tv.launcherx") < m.indexOf("adb uninstall")
                && m.indexOf("adb pull") < m.indexOf("adb uninstall") && m.contains("deck-files/update/deck-2.39-c45.apk") && m.contains("import_settings"),
                "by hand: save the files and turn Google TV home on before the uninstall");
        check(RollbackPlan.manual("").contains("NO OLD APK IS KEPT YET"), "with no kept APK it says so");
    }

    private static void backup() {
        section("2.40 the settings file");
        Map<String, Object> in = new LinkedHashMap<>();
        Set<String> set = new HashSet<>(Arrays.asList("a", "b"));
        in.put("flag", true);
        in.put("n", 3);
        in.put("big", 4L);
        in.put("f", 0.5f);
        in.put("s", "x");
        in.put("set", set);
        in.put("linkPairs", "secret");
        in.put("updToken", "secret");
        in.put("linkToken", "secret");
        String json = SettingsBackup.write(in);
        check(!json.contains("secret"), "tokens and pairing are never written");
        Map<String, Object> out = SettingsBackup.read(json);
        check(out != null && out.size() == 6 && Boolean.TRUE.equals(out.get("flag")) && Integer.valueOf(3).equals(out.get("n")) && Long.valueOf(4).equals(out.get("big"))
                && Float.valueOf(0.5f).equals(out.get("f")) && "x".equals(out.get("s")) && set.equals(out.get("set")), "every type comes back as it was");
        check(SettingsBackup.read("{}") == null && SettingsBackup.read("junk") == null && SettingsBackup.read(null) == null, "anything else is refused");
        check(SettingsBackup.read("{\"deckSettings\":1,\"values\":{\"linkPairs\":[\"s\",\"x\"],\"n\":[\"i\",\"no\"]}}") == null
                || SettingsBackup.read("{\"deckSettings\":1,\"values\":{\"linkPairs\":[\"s\",\"x\"]}}").isEmpty(), "a secret in a file is not imported");
    }

    private static void chord() {
        section("2.40 the emergency key");
        SafeChord c = new SafeChord();
        c.down(SafeChord.BACK, 0, 1000);
        check(!c.armed(), "Back alone does nothing");
        c.down(SafeChord.DOWN, 0, 1100);
        check(c.armed() && !c.due(1100 + SafeChord.HOLD_MS - 1) && c.due(1100 + SafeChord.HOLD_MS) && !c.due(1100 + SafeChord.HOLD_MS + 10), "Back and Down held 5 seconds, once");
        c.up(SafeChord.DOWN, 7000);
        check(!c.armed(), "letting go disarms it");
        c.reset();
        c.down(SafeChord.SELECT, 0, 0);
        c.down(SafeChord.START, 0, 0);
        check(!c.armed(), "two pad keys are not enough");
        c.down(SafeChord.L1, 0, 10);
        check(c.armed() && c.due(10 + SafeChord.HOLD_MS), "Select, Start and L1 on a gamepad");
        c.reset();
        boolean fired = false;
        for (int i = 0; i < SafeChord.TAPS; i++) { fired = c.down(SafeChord.BACK, 0, 100 + i * 300); c.up(SafeChord.BACK, 200 + i * 300); }
        check(fired, "Back pressed 8 times quickly");
        c.reset();
        fired = false;
        for (int i = 0; i < 20; i++) { fired |= c.down(SafeChord.BACK, 0, 10000 + i * 900); c.up(SafeChord.BACK, 10100 + i * 900); }
        check(!fired, "slow Back presses never open it");
        SafeChord r = new SafeChord();
        boolean rep = false;
        for (int i = 0; i < 30; i++) rep |= r.down(SafeChord.BACK, i, i * 50);
        check(!rep, "a held Back does not count as taps");
    }

    private static void crash() {
        section("2.40 two crashes at start");
        check(CrashGuard.afterCrash(0, 100) == 1 && CrashGuard.afterCrash(1, CrashGuard.START_MS) == 1 && CrashGuard.afterCrash(1, 0) == 2, "only a crash at start counts");
        check(CrashGuard.safe(2) && !CrashGuard.safe(1), "two in a row");
        check(CrashGuard.current(2, 45, 46) == 0 && CrashGuard.current(2, 46, 46) == 2, "a new version starts clean");
    }
}
