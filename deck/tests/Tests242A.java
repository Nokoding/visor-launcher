package com.nokoding.deck;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.42: smart sound pack import. The fixtures are real file names from Steam, Android 9, Windows and Wii U style sets. */
final class Tests242A {
    private Tests242A() {}

    static final String[] STEAM = {"deck_ui_navigation.wav", "deck_ui_default_activation.wav", "confirmation_negative.wav",
            "deck_ui_side_menu_fly_in.wav", "deck_ui_slider_up.wav"};
    static final String[] ANDROID = {"Effect_Tick.ogg", "KeypressStandard.ogg", "KeypressDelete.ogg", "KeypressReturn.ogg",
            "Lock.ogg", "Unlock.ogg", "camera_click.ogg", "VideoRecord.ogg"};
    static final String[] WINDOWS = {"Windows Navigation Start.wav", "Windows Notify System Generic.wav", "Windows Error.wav",
            "Windows Background.wav"};
    static final String[] WIIU = {"menu_cursor.wav", "menu_select.wav", "menu_back.wav"};

    static void run() throws Exception {
        tokens();
        fixtures();
        keywords();
        needed();
        saving();
        zips();
        wiring();
    }

    private static boolean is(SmartReview r, int ev, String file, int conf) {
        boolean ok = (file == null ? r.file(ev) == null : file.equals(r.file(ev))) && r.confidence(ev) == conf;
        if (!ok) System.out.println("    " + SoundMap.EVENTS[ev] + " is " + r.file(ev) + " " + SmartReview.MARKS[r.confidence(ev)]);
        return ok;
    }

    private static void table(String name, SmartReview r) {
        StringBuilder b = new StringBuilder("    " + name + ":");
        for (int i = 0; i < SoundMap.EVENTS.length; i++) {
            if (r.file(i) != null) b.append(' ').append(SoundMap.EVENTS[i]).append('=').append(r.file(i)).append('(').append(SmartReview.MARKS[r.confidence(i)]).append(')');
        }
        System.out.println(b);
    }

    private static void tokens() {
        section("2.42 names are split into words");
        check(SmartMatch.tokens("deck_ui_side_menu_fly_in.wav").equals(Arrays.asList("deck", "ui", "side", "menu", "fly", "in")), "underscores");
        check(SmartMatch.tokens("KeypressStandard.ogg").equals(Arrays.asList("keypress", "standard")), "camelCase");
        check(SmartMatch.tokens("Windows Navigation Start.wav").equals(Arrays.asList("windows", "navigation", "start")), "spaces");
        check(SmartMatch.tokens("sub/UIClick-02.final.WAV").equals(Arrays.asList("ui", "click", "final")), "folders, caps runs, dashes, dots and numbers");
        check(SmartMatch.tokens("123.wav").isEmpty() && SmartMatch.tokens(null).isEmpty(), "no words, no tokens");
    }

    private static void fixtures() {
        section("2.42 the fixtures");
        SmartReview s = SmartReview.of("Steam", STEAM, null);
        table("Steam", s);
        check(is(s, SoundMap.MOVE, STEAM[0], 2) && is(s, SoundMap.WHEEL_TICK, STEAM[0], 2) && is(s, SoundMap.SELECT, STEAM[1], 2) && is(s, SoundMap.ERROR, STEAM[2], 2)
                && is(s, SoundMap.FLYOUT_OPEN, STEAM[3], 2) && is(s, SoundMap.SLIDER_UP, STEAM[4], 2), "Steam names fill their sounds, HIGH");
        check(s.found() == 6 && is(s, SoundMap.BACK, null, 0) && is(s, SoundMap.MENU_OPEN, null, 0) && is(s, SoundMap.FLYOUT_CLOSE, null, 0), "and nothing else");

        SmartReview a = SmartReview.of("Android", ANDROID, null);
        table("Android", a);
        check(is(a, SoundMap.MOVE, "Effect_Tick.ogg", 1), "Effect_Tick is move, LOW");
        check(is(a, SoundMap.TYPE_TICK, "KeypressStandard.ogg", 2), "KeypressStandard is the typing tick, HIGH");
        check(is(a, SoundMap.BACK, "KeypressDelete.ogg", 1), "KeypressDelete is back, LOW");
        check(is(a, SoundMap.SELECT, "KeypressReturn.ogg", 2) && a.options[SoundMap.SELECT][2].equals("camera_click.ogg"), "KeypressReturn is select, HIGH, and camera_click is the next choice");
        check(is(a, SoundMap.LOCK_ON, "Lock.ogg", 1), "Lock is lock on, LOW");
        check(is(a, SoundMap.LISTEN_START, "VideoRecord.ogg", 1), "VideoRecord is listen start, LOW");
        check(SmartMatch.best(SmartMatch.score("Unlock.ogg")).length == 0, "Unlock matches nothing");
        check(a.found() == 6, "six sounds in all");

        SmartReview t = SmartReview.of("Tie", new String[]{"ok_two.wav", "ok_one.wav"}, null);
        check(is(t, SoundMap.SELECT, "ok_one.wav", 1), "two files with the same points: one is taken, marked LOW");

        SmartReview w = SmartReview.of("Windows", WINDOWS, null);
        table("Windows", w);
        check(is(w, SoundMap.MOVE, WINDOWS[0], 2) && is(w, SoundMap.NOTE, WINDOWS[1], 2) && is(w, SoundMap.ERROR, WINDOWS[2], 2), "navigation, notify and error");
        check(w.found() == 3 && is(w, SoundMap.LAUNCH, null, 0) && SmartMatch.best(SmartMatch.score(WINDOWS[3])).length == 0, "Start loses to Navigation and Background is left out");

        SmartReview u = SmartReview.of("WiiU", WIIU, null);
        table("Wii U", u);
        check(is(u, SoundMap.MOVE, "menu_cursor.wav", 2) && is(u, SoundMap.SELECT, "menu_select.wav", 2) && is(u, SoundMap.BACK, "menu_back.wav", 2), "cursor, select, back");
        check(u.found() == 3 && is(u, SoundMap.MENU_OPEN, null, 0), "menu in the name does not make them menu open");
    }

    private static boolean goes(String name, int... want) {
        int[] got = SmartMatch.best(SmartMatch.score(name));
        if (!Arrays.equals(got, want)) System.out.println("    " + name + " -> " + Arrays.toString(got));
        return Arrays.equals(got, want);
    }

    private static void keywords() {
        section("2.42 the keyword table");
        check(goes("nav.wav", SoundMap.MOVE) && goes("hover.ogg", SoundMap.MOVE) && goes("tick.wav", SoundMap.MOVE) && goes("wheel_tick_2.wav", SoundMap.WHEEL_TICK), "move and wheel");
        check(goes("ok.wav", SoundMap.SELECT) && goes("Accept.wav", SoundMap.SELECT) && goes("cancel.wav", SoundMap.BACK) && goes("close.wav", SoundMap.BACK), "select and back");
        check(goes("open.wav", SoundMap.MENU_OPEN) && goes("show_modal.wav", SoundMap.MENU_OPEN) && goes("MenuClose.wav", SoundMap.MENU_CLOSE) && goes("hide.wav", SoundMap.MENU_CLOSE), "menus");
        check(goes("flyout_open.wav", SoundMap.FLYOUT_OPEN) && goes("drawer_close.wav", SoundMap.FLYOUT_CLOSE) && goes("panel fly out.wav", SoundMap.FLYOUT_CLOSE), "the flyout");
        check(goes("reticle.wav", SoundMap.LOCK_ON) && goes("boot.wav", SoundMap.LAUNCH) && goes("denied.wav", SoundMap.ERROR), "lock on, launch, error");
        check(goes("gamepad.wav", SoundMap.MODE_GAMEPAD) && goes("remote.wav", SoundMap.MODE_REMOTE) && goes("toggle.wav", SoundMap.TOGGLE), "modes and toggle");
        check(goes("success.wav", SoundMap.PACK_LOADED) && goes("achievement.wav", SoundMap.TEST_COMPLETE) && goes("typing.wav", SoundMap.TYPE_TICK) && goes("ping.wav", SoundMap.NOTE), "pack loaded, test complete, typing, note");
        check(goes("mic_start.wav", SoundMap.LISTEN_START) && goes("VoiceStop.wav", SoundMap.LISTEN_STOP) && goes("listen_off.wav", SoundMap.LISTEN_STOP), "voice reply");
        check(goes("volume_up.wav", SoundMap.SLIDER_UP) && goes("KnobDown.wav", SoundMap.SLIDER_DOWN), "the knobs");
        check(goes("volume.wav", SoundMap.SLIDER_UP, SoundMap.SLIDER_DOWN), "a knob sound with no direction fills both knobs");
        check(goes("side.wav") && goes("chiptune.wav") && goes("tick_back_ok.wav"), "a tie or no word is left out");
        boolean all = true;
        for (int i = 0; i < SoundMap.EVENTS.length; i++) all &= goes(SoundMap.EVENTS[i] + ".wav", i) || SmartReview.of("p", new String[]{SoundMap.EVENTS[i] + ".wav"}, null).file(i) != null;
        check(all, "every Visor id is reachable, by its own name at least");
        boolean words = true;
        String[] probe = {"navigation", "wheel", "select", "back", "open", "hide", "reticle", "launch", "error", "gamepad", "remote", "toggle",
                "loaded", "achievement", "typing", "flyout_open", "flyout_close", "toast", "mic_start", "mic_stop", "slider_up", "slider_down"};
        for (int i = 0; i < SoundMap.EVENTS.length; i++) words &= goes(probe[i] + "_x.wav", i);
        check(words && probe.length == SoundMap.EVENTS.length, "and every Visor id has its own keyword");
    }

    private static void needed() {
        section("2.42 which packs get the review");
        check(SmartReview.needed("a", ANDROID, null) && SmartReview.needed("w", WINDOWS, null) && SmartReview.needed("u", WIIU, null), "no pack.json and unknown names");
        check(!SmartReview.needed("s", STEAM, null) && !SmartReview.needed("d", new String[]{"move.wav", "listen_start.ogg", "deck_ui_misc_01.wav"}, null), "names Visor knows load as they are");
        check(SmartReview.needed("x", WIIU, "{\"name\":\"x\",\"sounds\":[]}") && SmartReview.needed("x", WIIU, "not json"), "a pack.json that gives Visor nothing");
        check(!SmartReview.needed("x", WIIU, "{\"manifest_version\":2,\"mappings\":{\"move.wav\":[\"menu_cursor.wav\"]}}"), "a working pack.json is left alone");
        check(!SmartReview.needed("x", WIIU, "{\"music\":true}") && !SmartReview.needed("x", new String[]{"readme.txt"}, null) && !SmartReview.needed("x", null, null), "music packs and empty folders");

        SmartReview r = SmartReview.of("u", WIIU, null);
        check(r.options[SoundMap.MOVE].length == 4 && r.options[SoundMap.MOVE][0] == null && r.options[SoundMap.MOVE][1].equals("menu_cursor.wav"), "BUILT-IN, the match, then every other file");
        check(r.options[SoundMap.LAUNCH].length == 4 && r.selected(SoundMap.LAUNCH) == 0, "a sound with no match still offers every file");
        r.select(SoundMap.LAUNCH, 2);
        check(r.file(SoundMap.LAUNCH) != null && r.confidence(SoundMap.LAUNCH) == SmartReview.LOW, "a file picked by hand is LOW");
        r.select(SoundMap.MOVE, 0);
        check(r.file(SoundMap.MOVE) == null && r.confidence(SoundMap.MOVE) == SmartReview.NONE && r.choices(SoundMap.MOVE)[0].equals("NONE  BUILT-IN")
                && r.choices(SoundMap.MOVE)[1].equals("HIGH  MENU_CURSOR.WAV"), "the marks on the row values");
        r.reset();
        check("menu_cursor.wav".equals(r.file(SoundMap.MOVE)) && r.file(SoundMap.LAUNCH) == null, "PUT IT BACK");
        int n = 0;
        boolean once = true;
        boolean[] seen = new boolean[SoundMap.EVENTS.length];
        for (int[] tab : SmartReview.TAB_EVENTS) for (int ev : tab) { once &= !seen[ev]; seen[ev] = true; n++; }
        check(once && n == SoundMap.EVENTS.length && SmartReview.TAB_EVENTS.length == SmartReview.TABS.length, "every Visor sound is on exactly one tab of the screen");
        boolean tabs = true;
        for (String t : SmartReview.TABS) tabs &= RowHelp.tab(t) != null;
        check(tabs && RowHelp.of("sndmatch", "MATCH SOUND") != null && RowHelp.of("install", "MATCH  Retro") != null, "the screen has its help sentences");
    }

    private static void put(File f, String text) throws Exception {
        try (OutputStream o = new FileOutputStream(f)) { o.write(text.getBytes(StandardCharsets.UTF_8)); }
    }

  private static SoundMap load(File dir) {
        return SoundMap.resolve(dir.getName(), SmartPacks.files(dir), SmartPacks.json(dir));
    }

    private static void saving() throws Exception {
        section("2.42 SAVE writes a pack.json");
        File packs = Files.createTempDirectory("deck242").toFile();
        File dir = new File(packs, "WiiU");
        dir.mkdirs();
        for (String f : WIIU) put(new File(dir, f), "x");
        put(new File(dir, "back.wav"), "x");
        check(SmartPacks.needs(dir) && SmartPacks.waiting(packs).equals(Arrays.asList("WiiU")), "a pushed folder waits");
        SmartPacks.offered(dir);
        check(SmartPacks.waiting(packs).isEmpty() && SmartPacks.needs(dir), "it is offered once, and still needs matching");
        SmartReview r = SmartPacks.review(dir);
        check("back.wav".equals(r.file(SoundMap.BACK)), "a file named after a Visor sound beats the words");
        r.select(SoundMap.BACK, 0);
        r.select(SoundMap.LAUNCH, 1);
        check(SmartPacks.save(dir, r), "saved");
        String json = SmartPacks.json(dir);
        check(json.contains("\"manifest_version\": 2") && json.contains("\"mappings\"") && json.contains("\"deck_picks\": true") && !new File(dir, "pack.json.orig").exists(), "the standard form");
        SoundMap m = load(dir);
        check("menu_cursor.wav".equals(m.file[SoundMap.MOVE]) && "menu_select.wav".equals(m.file[SoundMap.SELECT]) && m.file[SoundMap.LAUNCH] != null, "it loads with the choices");
        check(m.file[SoundMap.BACK] == null, "a sound set to BUILT-IN stays built in, even with back.wav in the folder");
        check(!SmartPacks.needs(dir) && SmartPacks.review(dir).file(SoundMap.BACK) == null && "menu_cursor.wav".equals(SmartPacks.review(dir).file(SoundMap.MOVE)), "opening it again shows what was saved");

        File odd = new File(packs, "Odd");
        odd.mkdirs();
        put(new File(odd, "menu_back.wav"), "x");
        put(new File(odd, "pack.json"), "{\"name\":\"Odd\",\"author\":\"me\",\"sounds\":1}");
        check(SmartPacks.needs(odd) && SmartPacks.save(odd, SmartPacks.review(odd)), "a pack with an unknown pack.json");
        check(new File(odd, "pack.json.orig").isFile() && SmartPacks.json(odd).contains("\"author\": \"me\"") && "menu_back.wav".equals(load(odd).file[SoundMap.BACK]), "keeps the old file and the author");

        File vl = new File(packs, "vl-a1b2c3d4e5f6");
        vl.mkdirs();
        put(new File(vl, "call.wav"), "x");
        check(!SmartPacks.needs(vl), "a Visor Link preset is never reviewed");

        File big = new File(packs, "Big");
        big.mkdirs();
        try (OutputStream o = new FileOutputStream(new File(big, "menu_back.wav"))) { o.write(new byte[(int) PackZip.MAX_FILE + 1]); }
        check(SmartPacks.files(big).length == 0 && !SmartPacks.needs(big), "a file the loader would skip is not offered");
    }

    private static void zip(File z, String... names) throws Exception {
        try (ZipOutputStream o = new ZipOutputStream(new FileOutputStream(z))) {
            for (String n : names) { o.putNextEntry(new ZipEntry(n)); o.write('x'); o.closeEntry(); }
        }
    }

    private static void zips() throws Exception {
        section("2.42 zips");
        File packs = Files.createTempDirectory("deck242z").toFile();
        File root = new File(packs, "Android9.zip"), nested = new File(packs, "Win.zip");
        zip(root, ANDROID);
        String[] in = new String[WINDOWS.length];
        for (int i = 0; i < in.length; i++) in[i] = "Media/" + WINDOWS[i];
        zip(nested, in);
        check(PackZip.scan(packs).size() == 2 && SmartPacks.waiting(packs).equals(Arrays.asList("Android9", "Media")), "both zip layouts install and wait for the review");
        File dir = new File(packs, "Android9");
        SmartReview r = SmartPacks.review(dir);
        r.select(SoundMap.MOVE, 0);
        check(SmartPacks.save(dir, r), "saved");
        check(PackZip.extract(root, packs).ok && !SmartPacks.needs(dir) && load(dir).file[SoundMap.MOVE] == null && load(dir).file[SoundMap.BACK] != null, "unpacking the same zip again keeps the choices");
        zip(root, "menu_back.wav");
        root.setLastModified(root.lastModified() + 5000);
        check(PackZip.extract(root, packs).ok && SmartPacks.json(dir) == null && SmartPacks.needs(dir) && SmartPacks.waiting(packs).contains("Android9"), "a changed zip is matched again");
    }

    private static void wiring() throws Exception {
        section("2.42 wiring");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        String home = new String(Files.readAllBytes(new File(dir, "HomeActivity.java").toPath()), StandardCharsets.UTF_8);
        check(home.contains("installZips(false, false,") && home.contains("installZips(true, true,") && home.contains("installZips(false, true,"), "launch only says so, reload_packs and RELOAD PACKS open the review");
        check(home.contains("openSoundMatch(match)") && home.contains("openSoundMatch(r.name)") && home.contains("openSoundMatch(pk)"), "scan, ZIP row and pack row reach the review");
        check(home.contains("new Panel(this, \"sndmatch\"") && home.contains("r.preview(") && home.contains("\"PUT IT BACK\"") && home.contains("SmartPacks.save(dir, review)"), "preview, PUT IT BACK and SAVE");
        String panel = new String(Files.readAllBytes(new File(dir, "Panel.java").toPath()), StandardCharsets.UTF_8);
        check(panel.contains("r.values != null && !r.keepOk) return change(1)"), "OK on a sound row plays it and does not step it");
    }
}
