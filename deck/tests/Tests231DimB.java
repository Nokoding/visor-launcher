package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.31 software dim, part 2: the remap actions. The source guards are added once the Android side exists. */
final class Tests231DimB {
    private Tests231DimB() {}

    static void run() {
        remap();
        guards();
    }

    private static String rd(java.io.File f) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Source guards: the overlay path and its safety flags, no new permission, no dashes in the new files, the rows. */
    static void guards() {
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            section("2.31 guard: docs for brightness and the clear animation");
            java.io.File repo = new java.io.File(dir).getParentFile().getParentFile().getParentFile().getParentFile().getParentFile();
            String bd = rd(new java.io.File(repo, "docs/brightness.md")), rm = rd(new java.io.File(repo, "README.md"));
            check(bd.contains("R1") && bd.contains("R3") && bd.contains("DIM FLOOR") && bd.contains("IDLE DIM TIME") && bd.contains("Not run on a TV"), "brightness.md has the gestures, the rows and the honesty note");
            check(rm.contains("docs/brightness.md") && rm.contains("CLEAR ANIMATION") && rm.contains("BRIGHTNESS AND NIGHT LIGHT"), "the README has the rows and links brightness.md");
            check(rd(new java.io.File(repo, "docs/notifications.md")).contains("## Clearing cards"), "notifications.md has the clearing section");
            section("2.31 guard: the dim uses the existing overlay path and asks for nothing new");
            java.io.File src = new java.io.File(dir);
            String ov = rd(new java.io.File(src, "DimOverlay.java")), ps = rd(new java.io.File(src, "PsService.java"));
            check(ov.contains("TYPE_ACCESSIBILITY_OVERLAY") && ov.contains("FLAG_NOT_TOUCHABLE") && ov.contains("FLAG_NOT_FOCUSABLE"), "the dim window is an accessibility overlay, not touchable, not focusable");
            check(!ov.contains("SYSTEM_ALERT_WINDOW") && !ov.contains("TYPE_APPLICATION_OVERLAY") && !ov.contains("TYPE_SYSTEM_ALERT"), "no other window type");
            check(ps.contains("startDim()") && ps.contains("DimHub.get(this).attachService") || ps.contains("hub.attachService(dimOv)"), "the service owns the layer");
            check(ps.contains("dimIn.onKey(dim, e)") && ps.contains("dim.activity()"), "the key filter feeds the gesture and the idle clock");
            java.io.File mf = new java.io.File(src, "../../../../AndroidManifest.xml");
            String m = rd(mf);
            check(!m.contains("SYSTEM_ALERT_WINDOW") && !m.contains("WRITE_SETTINGS\"") && !m.contains("MEDIA_CONTENT_CONTROL"), "the manifest has no overlay, settings or media permission added");
            String[] files = {"DimMath", "DimSteps", "DimFade", "DimIdle", "DimBusy", "DimSchedule", "DimConfig", "DimHoldGate", "DimStick", "DimDedupe", "DimHub", "DimView", "DimHudView",
                    "DimOverlay", "DimInDeck", "DimInput", "DimExtra", "DimMedia", "NightColor", "NightPlan", "NightLadder", "NightTest", "NightHost", "NightTestActivity"};
            String bad = "";
            for (String f : files) {
                String t = rd(new java.io.File(src, f + ".java"));
                if (t.indexOf('\u2014') >= 0 || t.indexOf('\u2013') >= 0) bad += " " + f;
            }
            check(bad.isEmpty(), "no em dash or en dash in the new classes:" + bad);
            String hub = rd(new java.io.File(src, "DimHub.java")), media = rd(new java.io.File(src, "DimMedia.java"));
            check(hub.contains("DimMath.safeStart") && hub.contains("void onScreen"), "the safety rule runs when the screen wakes");
            check(media.contains("DeckNoteService.class") && media.contains("isMusicActive"), "media is read with the listener component, with the audio check as the fallback");
            String home = rd(new java.io.File(src, "HomeActivity.java"));
            String[] rows = {"BRIGHTNESS", "IDLE DIM TIME", "IDLE DIM LEVEL", "DIM FLOOR", "DIM METHOD", "NIGHT LIGHT", "WARMTH", "NIGHT LIGHT SCHEDULE", "BEDTIME", "NIGHT LIGHT TEST", "DIM TEST", "RESET DIM"};
            String miss = "";
            for (String r : rows) if (!home.contains("Row(\"" + r + "\")") || RowHelp.of("bright", r) == null) miss += " " + r;
            check(miss.isEmpty(), "every dim row is in Setup and has a help sentence:" + miss);
            check(CcModel.byId("q.bright") != null && CcModel.byId("q.bright").kind == CcModel.SLIDER && CcModel.byId("q.night") == null, "the control center has the brightness slider, night light is its OK");
        } catch (Exception e) {
            check(false, "reading the sources failed: " + e);
        }
    }

    static void remap() {
        section("2.31 remap actions for brightness");
        check(RemapAction.COUNT == 34 && RemapAction.BRIGHT_UP == 31 && RemapAction.BRIGHT_DOWN == 32 && RemapAction.NIGHT_TOGGLE == 33, "three new actions at the end, old numbers unchanged");
        check(RemapAction.PERF_TOGGLE == 30 && RemapAction.EXIT_GAME == 29, "saved rules keep their numbers");
        check(RemapAction.id(31).equals("bright_up") && RemapAction.id(32).equals("bright_down") && RemapAction.id(33).equals("night"), "stable ids");
        check(RemapAction.byId("bright_up") == 31 && RemapAction.byId("bright_down") == 32 && RemapAction.byId("night") == 33, "ids round trip");
        check(RemapAction.name(31).equals("BRIGHTNESS UP") && RemapAction.name(32).equals("BRIGHTNESS DOWN") && RemapAction.name(33).equals("NIGHT LIGHT TOGGLE"), "names");
        boolean in = false;
        int[] pick = RemapAction.picker(false, false);
        int seen = 0;
        for (int a : pick) if (a >= 31 && a <= 33) seen++;
        check(seen == 3, "the picker offers all three");
        check(RemapAction.picker(true, true).length == RemapAction.COUNT && RemapAction.picker(false, false).length == RemapAction.COUNT - 7, "the picker count: every action, minus the deck key ones and the inputs one when they do not apply");
        check(RemapAction.needsService(31) && RemapAction.needsService(33) && !RemapAction.needsService(RemapAction.VOL_UP), "brightness actions need the service outside Visor");
        for (int a = 31; a <= 33; a++) {
            String h = RemapAction.help(a);
            check(h.length() >= 12 && h.length() <= 150 && h.endsWith(".") && h.indexOf('.') == h.length() - 1 && h.indexOf(';') < 0 && h.indexOf('—') < 0 && h.indexOf('–') < 0 && h.indexOf(" - ") < 0, "help of action " + a + " is one plain sentence");
            check(RemapAction.allowedFor(a, RemapKey.pack(103, 0, 0, 0)), "allowed for a normal button: " + a);
            check(!RemapAction.needsArg(a) && !RemapAction.deckKey(a), "no argument and not a deck key action: " + a);
        }
    }
}
