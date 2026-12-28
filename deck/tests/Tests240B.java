package com.nokoding.deck;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.40: FLYOUT only, the mic icon hint, the home notes button and the wiring of the new parts. */
final class Tests240B {
    private Tests240B() {}

    private static String read(File f) throws Exception { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    static void run() throws Exception {
        section("2.40 FLYOUT is the only action style");
        NoteFlyout f = new NoteFlyout();
        check(f.stick(0.3f, 0f) == NoteFlyout.NONE && f.stick(0.8f, 0.1f) == NoteFlyout.RIGHT && f.stick(0.9f, 0f) == NoteFlyout.NONE, "one push of the stick is one direction");
        check(f.stick(0f, 0f) == NoteFlyout.NONE && f.stick(0f, -1f) == NoteFlyout.UP && f.stick(0.5f, 0f) == NoteFlyout.NONE && f.stick(0f, 0f) == NoteFlyout.NONE && f.stick(-0.7f, 0f) == NoteFlyout.LEFT,
                "it arms again only after the stick comes back");
        check(NoteGate.decide(NoteGate.L1, true, true, false, false, true, NoteGate.CENTER, false, true) == NoteGate.PREV
                && NoteGate.decide(NoteGate.R1, true, true, false, false, true, NoteGate.CENTER, false, true) == NoteGate.NEXT
                && NoteGate.decide(NoteGate.B, true, true, false, false, true, NoteGate.CENTER, false, true) == NoteGate.FLY_CANCEL, "gamepad flyout: L1 and R1 change note, B cancels");
        check(VoiceHint.line(null, "OK").equals("HOLD OK TO REPLY"), "the hint is plain text, HOLD OK TO REPLY");

        meters();

        section("2.40 deck_cmd and wiring");
        check(DeckCmd.parse("export_settings") == DeckCmd.EXPORT_SETTINGS && DeckCmd.parse("import_settings") == DeckCmd.IMPORT_SETTINGS && DeckCmd.parse("import_settings ") == DeckCmd.NONE, "the two settings commands");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        File src = new File(dir);
        File deck = new File(dir, "../../../..");
        String mf = read(new File(deck, "AndroidManifest.xml"));
        check(mf.contains("android:rollbackDataPolicy=\"retain\"") && !mf.contains("android:debuggable"), "a rollback keeps the settings, and the APK is not debuggable");
        boolean classic = false;
        for (File j : src.listFiles()) if (j.getName().endsWith(".java")) {
            String s = read(j);
            classic |= s.contains("\"ACTION STYLE\"") || s.contains("flyStyle") || s.contains("STYLE_CLASSIC");
        }
        check(!classic, "no trace of the CLASSIC style in the code");
        String hub = read(new File(src, "NoteHub.java"));
        check(hub.contains("\"noteAction\""), "a saved CLASSIC setting is moved to FLYOUT");
        check(SetupMap.screenOf("HOME NOTES BUTTON").equals("notes") && RowHelp.of("settings", "HOME NOTES BUTTON") != null
                && RowHelp.of("settings", "ROLL BACK") != null && RowHelp.of("settings", "PREVIOUS VERSION") != null, "the new rows have a place and a sentence");
        String home = read(new File(src, "HomeActivity.java"));
        String art = read(new File(src, "CcArt.java"));
        check(!art.contains("in[i].set(0f, now, 0, false);   //") && art.contains("MeterPlan.show("), "a new reading no longer restarts a meter's fade from nothing (the blink)");
        check(read(new File(src, "Closer.java")).contains("MeterPlan.closed()"), "every finished close refreshes the meters");
        check(home.contains("\"homeNotes\"") && home.contains("openNotesList") && home.contains("safeKey(e)") && home.contains("keepApk()"), "the home button, the emergency key and the kept APK are wired");
        check(read(new File(src, "PsService.java")).contains("safeKey("), "the emergency key works over other apps too");
    }

    private static void meters() {
        section("2.40 meters: every 5 seconds, no blink");
        check(MeterPlan.SLOW_MS == 5000 && MeterPlan.delay(true) == MeterPlan.FIRST_MS && MeterPlan.delay(false) == 5000 && MeterPlan.ANIM_MS == 400, "the rates");
        check(MeterPlan.keep(0.4f, -1f) == 0.4f && MeterPlan.keep(0.4f, 0.5f) == 0.5f && MeterPlan.keepTemp(50, MeterMath.NO_TEMP) == 50 && MeterPlan.keepTemp(50, 51) == 51, "a failed reading keeps the last value");
        KnobMath.Ease in = new KnobMath.Ease();
        MeterPlan.show(in, true, 1000, false);
        check(in.value(1000) == 0f && in.value(1300) == 1f, "a new meter fades in once");
        MeterPlan.show(in, true, 6000, false);
        check(in.value(6000) == 1f && !in.running(6000), "the next reading does not clear it (the 2.39 blink)");
        KnobMath.Ease level = new KnobMath.Ease();
        level.set(0.2f, 0, MeterPlan.ANIM_MS, false);
        level.set(0.8f, 5000, MeterPlan.ANIM_MS, false);
        check(level.value(5000) == 0.2f && level.value(5200) > 0.5f && level.value(5400) == 0.8f, "it glides from the old value to the new one, ease-out");
        level.set(0.3f, 10000, MeterPlan.ANIM_MS, true);
        check(level.value(10000) == 0.3f, "Reduce effects swaps at once");
        MeterPlan.Gate g = new MeterPlan.Gate();
        int gen = MeterPlan.generation();
        check(g.due(0, gen) && g.due(1000, gen) && !g.due(2000, gen) && !g.due(5000, gen) && g.due(5990, gen) && !g.due(7000, gen), "two readings at the start, then every 5 seconds");
        final int[] ran = {0};
        Runnable r = () -> ran[0]++;
        MeterPlan.listen(r);
        MeterPlan.closed();
        check(ran[0] == 1 && g.due(8000, MeterPlan.generation()), "a finished close reads right away");
        MeterPlan.unlisten(r);
        MeterPlan.closed();
        check(ran[0] == 1, "a stopped sampler is not called");
    }
}
